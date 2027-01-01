package com.mobiinfer.demo.autopilot

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal enum class SpecMode {
    NONE,
    DFLASH2,
    DFLASHSPINE,
}

internal data class AutopilotDeviceProfile(
    val soc: String,
    val hexagonVersion: Int?,
    val totalRamMb: Int,
    val availableRamMb: Int,
    val primeCores: Int,
    val performanceCores: Int,
    val efficiencyCores: Int,
    val bigCoreMask: Long,
    val thermalZone: String?,
    val thermalTempC: Double?,
    val dmaHeapAvailable: Boolean,
    val capturedAtMs: Long,
)

internal data class AutopilotBudgetPlan(
    val elasticResize: Boolean,
    val memoryBudgetMb: Int,
    val requestedBudgetMb: Int,
    val rule: String,
    val reason: String,
)

internal data class AutopilotThreadPlan(
    val prefillThreads: Int,
    val decodeThreads: Int,
    val affinityMask: Long,
)

internal data class AutopilotDecision(
    val rule: String,
    val summary: String,
    val reason: String,
    val timestampMs: Long = System.currentTimeMillis(),
) {
    fun format(): String {
        val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US).format(Date(timestampMs))
        return "$stamp | $rule | $summary | $reason"
    }
}

internal data class SpecAcceptanceWindow(
    val draftTokens: Int,
    val acceptedTokens: Int,
    val rate: Double,
    val shouldDisable: Boolean,
)

internal enum class ZramAction {
    NONE,
    REDUCE_PREFETCH,
    SHRINK_WINDOW,
}

internal data class ZramSample(
    val availableMb: Int,
    val swapFreeMb: Long?,
)

internal enum class ThermalGateVerdict {
    READY,
    WAIT,
    READY_AFTER_WAIT,
}

internal data class ThermalGateDecision(
    val verdict: ThermalGateVerdict,
    val waitedMs: Long,
)

internal object AutopilotPolicy {
    const val V79_12GB_BUDGET_MB = 8000
    const val V79_16GB_BUDGET_MB = 10800
    const val ZRAM_LOW_MB = 1200
    const val ZRAM_CONSECUTIVE_SAMPLES = 3
    const val THERMAL_START_C = 38.0
    const val THERMAL_RELEASE_C = 36.0
    const val THERMAL_WATCH_C = 40.0
    const val THERMAL_WAIT_MIN_MS = 15_000L
    const val THERMAL_WAIT_MAX_MS = 30_000L
    const val SPEC_MIN_DRAFT_TOKENS = 64
    const val SPEC_MIN_ACCEPTANCE = 0.45
    const val PREFILL_THREADS = 6
    const val DECODE_THREADS = 4

    /**
     * Android reports usable RAM below the marketing number (e.g. 12 GB devices
     * usually report ~11.2-11.7 GB). Keep the bucket boundaries in decimal MB
     * instead of dividing by 1024 so the logged tier matches the marketed tier.
     */
    fun totalRamGb(totalRamMb: Int): Int = when {
        totalRamMb <= 0 -> 0
        totalRamMb <= 9500 -> 8
        totalRamMb <= 12500 -> 12
        totalRamMb <= 17000 -> 16
        totalRamMb <= 24500 -> 24
        else -> 32
    }

    fun memoryPlan(
        profile: AutopilotDeviceProfile,
        maxBudgetMb: Int,
    ): AutopilotBudgetPlan? {
        val hexagon = profile.hexagonVersion ?: return null
        if (hexagon > 79) return null
        val ramGb = totalRamGb(profile.totalRamMb)
        val requested = if (ramGb <= 12) V79_12GB_BUDGET_MB else V79_16GB_BUDGET_MB
        val max = maxBudgetMb.takeIf { it > 0 } ?: requested
        val applied = minOf(requested, max)
        val rule = if (ramGb <= 12) "MEM_BUDGET_12GB_V79" else "MEM_BUDGET_16GB_V79"
        val reason = if (ramGb <= 12) {
            "12GB+v79：关闭弹性缓存，预算 8000MB；" +
                "8000 满足 phase_reuse 与投机阈值，同时避免把推理进程推入 ZRAM。" +
                if (applied != requested) " 设备上限 ${max}MB，已钳制。" else ""
        } else {
            "16GB+v79：关闭弹性缓存，预算 10800MB；" +
                "该档位不是 12GB 的 8000MB 策略。" +
                if (applied != requested) " 设备上限 ${max}MB，已钳制。" else ""
        }
        return AutopilotBudgetPlan(
            elasticResize = false,
            memoryBudgetMb = applied,
            requestedBudgetMb = requested,
            rule = rule,
            reason = reason,
        )
    }

    fun threadPlan(profile: AutopilotDeviceProfile): AutopilotThreadPlan {
        val fallbackMask = 0xFFL
        return AutopilotThreadPlan(
            prefillThreads = PREFILL_THREADS,
            decodeThreads = DECODE_THREADS,
            affinityMask = profile.bigCoreMask.takeIf { it != 0L } ?: fallbackMask,
        )
    }
}

/**
 * Rolling acceptance window over the most recent draft tokens. The embedded
 * server reports aggregate draft_n / draft_n_accepted per request, so the
 * window keeps complete requests and never invents per-step attribution.
 */
internal class SpeculativeAcceptanceTracker(
    private val targetDraftTokens: Int = AutopilotPolicy.SPEC_MIN_DRAFT_TOKENS,
    private val threshold: Double = AutopilotPolicy.SPEC_MIN_ACCEPTANCE,
) {
    private data class Chunk(val draft: Int, val accepted: Int)

    private val chunks = ArrayDeque<Chunk>()
    private var draftTokens = 0
    private var acceptedTokens = 0

    fun reset() {
        chunks.clear()
        draftTokens = 0
        acceptedTokens = 0
    }

    fun record(draftN: Int, acceptedN: Int): SpecAcceptanceWindow {
        if (draftN <= 0) return snapshot()
        val accepted = acceptedN.coerceIn(0, draftN)
        chunks.addLast(Chunk(draftN, accepted))
        draftTokens += draftN
        acceptedTokens += accepted
        // Keep at least the newest request even when it alone is wider than the
        // target, otherwise one long turn would produce an empty window.
        while (chunks.size > 1 && draftTokens - chunks.first().draft >= targetDraftTokens) {
            val removed = chunks.removeFirst()
            draftTokens -= removed.draft
            acceptedTokens -= removed.accepted
        }
        return snapshot()
    }

    private fun snapshot(): SpecAcceptanceWindow {
        val rate = if (draftTokens > 0) acceptedTokens.toDouble() / draftTokens.toDouble() else 0.0
        return SpecAcceptanceWindow(
            draftTokens = draftTokens,
            acceptedTokens = acceptedTokens,
            rate = rate,
            shouldDisable = draftTokens >= targetDraftTokens && rate < threshold,
        )
    }
}

internal class ZramGuard(
    private val lowMb: Int = AutopilotPolicy.ZRAM_LOW_MB,
    private val consecutiveSamples: Int = AutopilotPolicy.ZRAM_CONSECUTIVE_SAMPLES,
) {
    private var lowStreak = 0
    private var active = false

    fun observe(sample: ZramSample): ZramAction {
        if (sample.availableMb < lowMb) {
            lowStreak += 1
        } else {
            lowStreak = 0
            active = false
            return ZramAction.NONE
        }
        if (lowStreak < consecutiveSamples || active) return ZramAction.NONE
        active = true
        return ZramAction.REDUCE_PREFETCH
    }

    fun reset() {
        lowStreak = 0
        active = false
    }
}

internal class SessionThermalGate(
    private val startC: Double = AutopilotPolicy.THERMAL_START_C,
    private val releaseC: Double = AutopilotPolicy.THERMAL_RELEASE_C,
    private val minWaitMs: Long = AutopilotPolicy.THERMAL_WAIT_MIN_MS,
    private val maxWaitMs: Long = AutopilotPolicy.THERMAL_WAIT_MAX_MS,
) {
    private var waitingSinceMs: Long? = null

    /**
     * `tempC == null` means no NPU/CDSP thermal zone is exposed; the gate is a
     * no-op rather than guessing from a board thermistor.
     */
    fun onReading(nowMs: Long, tempC: Double?): ThermalGateDecision {
        if (tempC == null || !tempC.isFinite()) {
            waitingSinceMs = null
            return ThermalGateDecision(ThermalGateVerdict.READY, 0L)
        }
        val waitingSince = waitingSinceMs
        if (waitingSince == null) {
            if (tempC <= startC) return ThermalGateDecision(ThermalGateVerdict.READY, 0L)
            waitingSinceMs = nowMs
            return ThermalGateDecision(ThermalGateVerdict.WAIT, 0L)
        }
        val waited = (nowMs - waitingSince).coerceAtLeast(0L)
        if (tempC <= releaseC) {
            waitingSinceMs = null
            return ThermalGateDecision(ThermalGateVerdict.READY_AFTER_WAIT, waited)
        }
        if (waited >= maxWaitMs) {
            waitingSinceMs = null
            return ThermalGateDecision(ThermalGateVerdict.READY_AFTER_WAIT, waited)
        }
        if (waited >= minWaitMs && tempC <= startC) {
            waitingSinceMs = null
            return ThermalGateDecision(ThermalGateVerdict.READY_AFTER_WAIT, waited)
        }
        return ThermalGateDecision(ThermalGateVerdict.WAIT, waited)
    }

    fun reset() {
        waitingSinceMs = null
    }
}
