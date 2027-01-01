package com.mobiinfer.demo.autopilot

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import com.mobiinfer.demo.HexagonArch
import com.mobiinfer.demo.ModelPrefsStore
import java.io.File
import java.util.Locale

internal object DeviceProfiler {
    private val cpuDirRegex = Regex("cpu[0-9]+")
    private val npuZoneHints = listOf("npu", "cdsp", "spss", "htp")

    fun capture(context: Context, nowMs: Long = System.currentTimeMillis()): AutopilotDeviceProfile {
        val mem = readMemInfo()
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val mi = ActivityManager.MemoryInfo()
        runCatching { am?.getMemoryInfo(mi) }
        val totalMb = if (mi.totalMem > 0L) {
            (mi.totalMem / 1_000_000L).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        } else {
            mem["MemTotal"]?.div(1024L)?.toInt() ?: 0
        }
        val availableMb = mem["MemAvailable"]?.div(1024L)?.toInt()
            ?.takeIf { it > 0 }
            ?: (mi.availMem / 1_000_000L).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        val soc = readSoc()
        val hexagon = HexagonArch.fromSocModel(soc)?.version
        val topology = readCpuTopology()
        val thermal = selectThermalZone(context)
        return AutopilotDeviceProfile(
            soc = soc,
            hexagonVersion = hexagon,
            totalRamMb = totalMb,
            availableRamMb = availableMb,
            primeCores = topology.prime,
            performanceCores = topology.performance,
            efficiencyCores = topology.efficiency,
            bigCoreMask = topology.bigMask,
            thermalZone = thermal?.name,
            thermalTempC = thermal?.tempC,
            dmaHeapAvailable = File("/dev/dma_heap").exists(),
            capturedAtMs = nowMs,
        )
    }

    fun readMemAvailableMb(): Int = readMemInfo()["MemAvailable"]?.div(1024L)?.toInt() ?: 0

    fun readSwapFreeMb(): Long? = readMemInfo()["SwapFree"]?.div(1024L)

    fun readThermalReading(context: Context? = null): Pair<String, Double>? {
        val selected = selectThermalZone(context)
        return selected?.let { it.name to it.tempC }
    }

    private data class ThermalZone(val name: String, val tempC: Double)

    private data class Topology(
        val prime: Int,
        val performance: Int,
        val efficiency: Int,
        val bigMask: Long,
    )

    private fun readSoc(): String {
        val buildSoc = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) Build.SOC_MODEL else ""
        if (!buildSoc.isNullOrBlank() && !buildSoc.equals("unknown", true)) return buildSoc
        return runCatching { ModelPrefsStore.currentSocModel() }.getOrDefault("")
    }

    private fun readCpuTopology(): Topology {
        val freqs = mutableListOf<Pair<Int, Long>>()
        val cpuRoot = File("/sys/devices/system/cpu")
        cpuRoot.listFiles { file -> file.isDirectory && cpuDirRegex.matches(file.name) }?.forEach { dir ->
            val index = dir.name.removePrefix("cpu").toIntOrNull() ?: return@forEach
            val maxFreq = File(dir, "cpufreq/cpuinfo_max_freq").let { file ->
                runCatching { file.readText().trim().toLong() }.getOrNull()
            } ?: 0L
            if (maxFreq > 0L) freqs.add(index to maxFreq)
        }
        if (freqs.isEmpty()) {
            val count = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)
            val mask = if (count >= 64) -1L else (1L shl count) - 1L
            return Topology(prime = 2, performance = 6, efficiency = 0, bigMask = mask)
        }
        val max = freqs.maxOf { it.second }
        val big = freqs.filter { it.second.toDouble() >= max.toDouble() * 0.75 }
        val prime = big.count { it.second.toDouble() >= max.toDouble() * 0.90 }
        var mask = 0L
        big.forEach { (index, _) -> if (index in 0..62) mask = mask or (1L shl index) }
        return Topology(
            prime = prime,
            performance = (big.size - prime).coerceAtLeast(0),
            efficiency = (freqs.size - big.size).coerceAtLeast(0),
            bigMask = mask,
        )
    }

    private fun selectThermalZone(context: Context?): ThermalZone? {
        val root = File("/sys/class/thermal")
        val zones = root.listFiles { file -> file.isDirectory && file.name.startsWith("thermal_zone") }
            ?.mapNotNull { dir ->
                val name = runCatching { File(dir, "type").readText().trim() }.getOrNull()
                    ?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val rawTemp = runCatching { File(dir, "temp").readText().trim().toLong() }.getOrNull()
                    ?: return@mapNotNull null
                val tempC = if (rawTemp > 1000L) rawTemp / 1000.0 else rawTemp.toDouble()
                if (!tempC.isFinite() || tempC < -40.0 || tempC > 150.0) return@mapNotNull null
                ThermalZone(name, tempC)
            }.orEmpty()
        if (zones.isEmpty()) return null

        val override = runCatching {
            context?.getSharedPreferences("autopilot", Context.MODE_PRIVATE)
                ?.getString("thermal_zone_override", null)
        }.getOrNull()?.trim().orEmpty()
        if (override.isNotEmpty()) {
            zones.firstOrNull { it.name.equals(override, ignoreCase = true) }?.let { return it }
        }
        val preferred = zones.filter { zone ->
            val low = zone.name.lowercase(Locale.US)
            npuZoneHints.any { hint -> low.contains(hint) }
        }
        return preferred.maxByOrNull { it.tempC }
    }

    private fun readMemInfo(): Map<String, Long> {
        val result = mutableMapOf<String, Long>()
        runCatching {
            File("/proc/meminfo").forEachLine { line ->
                val key = line.substringBefore(':').trim()
                if (key.isEmpty()) return@forEachLine
                val value = line.substringAfter(':').trim().substringBefore(' ').toLongOrNull()
                if (value != null) result[key] = value
            }
        }
        return result
    }
}
