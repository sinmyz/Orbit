package com.mobiinfer.demo.autopilot

import android.content.ComponentCallbacks2
import android.content.Context
import android.os.SystemClock
import com.mobiinfer.demo.ImageIdleReleaseController
import com.mobiinfer.demo.LlamaEngine
import com.mobiinfer.demo.ModelInfo
import com.mobiinfer.demo.ModelPrefsStore
import com.mobiinfer.demo.ServerFirstChatBridge
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

internal object AutopilotRuntime {
    private const val PREFS = "autopilot"
    private const val KEY_SEEDED = "budget_policy_seeded_v1"
    private const val KEY_PERF_MODE = "performance_mode_8000"
    private const val KEY_PERF_MODE_RESET = "performance_mode_reset_v45"
    private const val KEY_PERF_MODE_V46 = "performance_mode_default_v46"
    private const val KEY_SPEC_DDTREE = "spec_ddtree_experiment"
    private const val KEY_STATIC_WINDOW = "static_window_phase_reuse_experiment"

    @Volatile
    private var initialized = false

    @Volatile
    private var deviceProfile: AutopilotDeviceProfile? = null

    @Volatile
    private var lastAcceptance: SpecAcceptanceWindow? = null

    @Volatile
    private var zramAlertLogged = false

    private val specTracker = SpeculativeAcceptanceTracker()
    private val thermalGate = SessionThermalGate()
    private val zramGuard = ZramGuard()
    private val watchScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var watchJob: Job? = null

    fun initialize(context: Context) {
        if (initialized) return
        synchronized(this) {
            if (initialized) return
            initialized = true
        }
        val profile = runCatching { DeviceProfiler.capture(context) }.getOrNull() ?: return
        deviceProfile = profile
        AutopilotLog.record(
            AutopilotDecision(
                rule = "DEVICE_PROFILE",
                summary = "soc=${profile.soc.ifBlank { "unknown" }}, hexagonVersion=${profile.hexagonVersion ?: "unknown"}, " +
                    "totalRamGb=${AutopilotPolicy.totalRamGb(profile.totalRamMb)}, " +
                    "availableRamMb=${profile.availableRamMb}, " +
                    "prime=${profile.primeCores}, performance=${profile.performanceCores}, efficiency=${profile.efficiencyCores}, " +
                    "bigCoreMask=0x${profile.bigCoreMask.toString(16)}, dmaHeap=${profile.dmaHeapAvailable}, " +
                    "thermalZone=${profile.thermalZone ?: "none"}" +
                    (profile.thermalTempC?.let { ", tempC=${"%.1f".format(it)}" } ?: ""),
                reason = "设备画像仅在进程启动时探测一次并缓存；不把 ZRAM 虚拟内存计入预算。",
            )
        )
        applyMemoryPolicy(context, profile)
        val threads = AutopilotPolicy.threadPlan(profile)
        AutopilotLog.record(
            AutopilotDecision(
                rule = "THREAD_POLICY",
                summary = "prefillThreads=${threads.prefillThreads}, decodeThreads=${threads.decodeThreads}, " +
                    "affinityMask=0x${threads.affinityMask.toString(16)}",
                reason = "绑定大核、不碰小核；当前 native 以 4 线程运行并启用非小核亲和，Prefill 6 线程仅作为受控覆盖项记录。",
            )
        )
    }

    private fun applyMemoryPolicy(context: Context, profile: AutopilotDeviceProfile) {
        val maxBudget = runCatching { ModelPrefsStore.getMaxMemoryBudgetMb(context) }.getOrDefault(0)
        val plan = AutopilotPolicy.memoryPlan(profile, maxBudget)
        if (plan == null) {
            AutopilotLog.record(
                AutopilotDecision(
                    rule = "MEM_BUDGET_SKIPPED",
                    summary = "hexagonVersion=${profile.hexagonVersion ?: "unknown"}，不匹配 v79 策略",
                    reason = "保持现有预算与弹性设置。",
                )
            )
            return
        }
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (prefs.getBoolean(KEY_SEEDED, false)) {
            val elastic = runCatching { ModelPrefsStore.isElasticResizeEnabled(context) }.getOrDefault(false)
            val budget = runCatching { ModelPrefsStore.getMemoryBudgetMb(context) }.getOrDefault(0)
            AutopilotLog.record(
                AutopilotDecision(
                    rule = plan.rule,
                    summary = "已应用：elastic=$elastic, memoryBudgetMb=$budget（策略目标 ${plan.requestedBudgetMb}）",
                    reason = "保留用户后续在设置页的覆盖值；Autopilot 只在首次迁移时写入默认策略。",
                )
            )
            return
        }
        if (plan.memoryBudgetMb < ModelPrefsStore.MIN_MEMORY_BUDGET_MB ||
            plan.memoryBudgetMb % ModelPrefsStore.MEMORY_BUDGET_STEP_MB != 0
        ) {
            prefs.edit().putBoolean(KEY_SEEDED, true).apply()
            AutopilotLog.record(
                AutopilotDecision(
                    rule = plan.rule,
                    summary = "未应用：budget=${plan.memoryBudgetMb} 不是有效档位（MAX=$maxBudget）",
                    reason = plan.reason,
                )
            )
            return
        }
        val applied = runCatching {
            ModelPrefsStore.setElasticResizeEnabled(context, plan.elasticResize)
            ModelPrefsStore.setMemoryBudgetMb(context, plan.memoryBudgetMb)
            true
        }.getOrDefault(false)
        prefs.edit().putBoolean(KEY_SEEDED, true).apply()
        AutopilotLog.record(
            AutopilotDecision(
                rule = plan.rule,
                summary = "totalRamGb=${AutopilotPolicy.totalRamGb(profile.totalRamMb)}, " +
                    "hexagonVersion=${profile.hexagonVersion} → elastic=${plan.elasticResize}, " +
                    "memoryBudgetMb=${plan.memoryBudgetMb}" + if (applied) "" else "（写入失败）",
                reason = plan.reason,
            )
        )
    }


    /**
     * v79 12GB performance mode. Keeps the original elastic expert-cache
     * resize feature: the requested 8000 MB ceiling is still clamped by the
     * native planner using live MemAvailable, so it never pins a static 8 GB
     * allocation. Additional runtime.json tuning raises I/O lookahead/prefill
     * prewarm threads. The old v41 duplicate-load marker is consumed.
     */
    fun applySafePerformanceBudget(context: Context, model: ModelInfo) {
        val profile = deviceProfile ?: runCatching { DeviceProfiler.capture(context) }.getOrNull()?.also {
            deviceProfile = it
        } ?: return
        val hexagon = profile.hexagonVersion ?: return
        if (hexagon > 79) return
        if (AutopilotPolicy.totalRamGb(profile.totalRamMb) > 12) return
        val performanceMode = isPerformanceModeEnabled(context)
        applyCpuPoll(performanceMode)
        // Apply auxiliary tuning (I/O threads, lookahead, prefill warm threads)
        // through the model's own runtime.json. The expert cache itself stays
        // elastic: the native planner still caps the dynamic window by actual
        // available memory, so this mode does not force a static 8 GB allocation.
        runCatching { AutopilotPerfControl.apply(context, model, performanceMode, isSpecDdtreeEnabled(context)) }
        if (performanceMode) {
            // Reclaim idle UI/image caches and Java garbage before the native
            // planner reads MemAvailable. Nothing is disabled; systems reload
            // on demand, and active image/API work is respected by the controller.
            runCatching {
                ImageIdleReleaseController.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW)
            }
            runCatching { System.gc() }
        }
        if (!performanceMode) return

        val maxBudget = runCatching { ModelPrefsStore.getMaxMemoryBudgetMb(context) }.getOrDefault(0)
        if (maxBudget <= ModelPrefsStore.MIN_MEMORY_BUDGET_MB) return
        val requested = runCatching { ModelPrefsStore.getEffectiveMemoryBudgetMb(context, model) }.getOrDefault(0)
        val staticSelectedContext = runCatching { LlamaEngine.getContextSize(context) }.getOrDefault(0)
        if (isStaticWindowExperimentEnabled(context) && staticSelectedContext in 1 until 65536) {
            // Lossless allocator experiment: use the same safe 3800 floor as the
            // native clamp but disable dynamic resize, which lets the native
            // phase_reuse path overlap prefill/decode banks. It does not reduce
            // context, precision, or features; turning the switch off restores
            // the elastic path on the next load.
            val staticTarget = minOf(ModelPrefsStore.MIN_MEMORY_BUDGET_MB, maxBudget)
            val elasticNow = runCatching { ModelPrefsStore.isElasticResizeEnabled(context, model) }.getOrDefault(true)
            if (requested == staticTarget && !elasticNow) {
                ModelPrefsStore.consumeRuntimeReloadPending(context)
                return
            }
            val applied = runCatching {
                ModelPrefsStore.setElasticResizeEnabled(context, false)
                ModelPrefsStore.setMemoryBudgetMb(context, staticTarget)
                ModelPrefsStore.consumeRuntimeReloadPending(context)
                true
            }.getOrDefault(false)
            AutopilotLog.record(
                AutopilotDecision(
                    rule = "STATIC_WINDOW_EXPERIMENT",
                    summary = "requested=${requested}MB → static=$staticTarget MB, elastic=false" +
                        if (applied) "" else "（部分写入失败）",
                    reason = "用户开启静态窗口+phase_reuse 实验：保持 128K、精度与全部功能，仅切换缓存分配策略；" +
                        "与原弹性 3800MB 同等内存安全级别。关闭开关后下一次加载恢复弹性。",
                )
            )
            return
        }
        if (isStaticWindowExperimentEnabled(context)) {
            AutopilotLog.record(
                AutopilotDecision(
                    rule = "STATIC_WINDOW_SKIPPED",
                    summary = "selected ctx=${staticSelectedContext}, static window requires <64K",
                    reason = "按用户限制，静态窗口只在选中上下文低于 64K 时启用；当前使用原弹性缓存。",
                )
            )
        }
        // Keep the user's slider if it is already above 8000; only raise a lower
        // value to the v79 12GB recommendation. The native elastic window still
        // decides how much of this is physically resident.
        val target = maxOf(8000, requested).coerceAtMost(maxBudget)
        val elastic = runCatching { ModelPrefsStore.isElasticResizeEnabled(context, model) }.getOrDefault(true)
        if (requested == target && elastic) {
            ModelPrefsStore.consumeRuntimeReloadPending(context)
            return
        }
        val applied = runCatching {
            // The original product feature: keep elastic expert-cache growth. Do
            // not pin a static 8000 MB window like v41/v44 did.
            ModelPrefsStore.setElasticResizeEnabled(context, true)
            ModelPrefsStore.setMemoryBudgetMb(context, target)
            ModelPrefsStore.consumeRuntimeReloadPending(context)
            true
        }.getOrDefault(false)
        AutopilotLog.record(
            AutopilotDecision(
                rule = "PERF_MODE_ENFORCED",
                summary = "requested=${requested}MB → budget=$target MB, elastic=true, " +
                    "io_threads=16, lookahead_horizon=4, prefill_warm_threads=8" +
                    if (applied) "" else "（部分写入失败）",
                reason = "用户性能模式：保留原弹性专家缓存扩缩容，由 native 按 MemAvailable 动态回落；" +
                    "额外启用 I/O 线程、lookahead 与 prefill 预热线程优化。不强制静态 8000MB，避免 v44 的加载失败。",
            )
        )
    }

    /**
     * Native llama.cpp cpu_poll defaults to 0 (yield). With the HTP backend the
     * CPU threads mostly wait for NPU completion, so a yield can add wakeup
     * latency. Performance mode asks the native layer to busy-poll (50) by
     * setting the debug property before model load. This is best-effort: modern
     * Android may reject app writes to debug.* properties; failure is logged and
     * does not affect loading.
     */
    fun applyCpuPoll(performanceMode: Boolean) {
        val value = if (performanceMode) "50" else "0"
        val ok = runCatching {
            val clazz = Class.forName("android.os.SystemProperties")
            val method = clazz.getDeclaredMethod("set", String::class.java, String::class.java)
            method.isAccessible = true
            method.invoke(null, "debug.mobiinfer.cpu_poll", value)
            true
        }.getOrDefault(false)
        if (performanceMode) {
            AutopilotLog.record(
                AutopilotDecision(
                    rule = if (ok) "CPU_POLL_ENABLED" else "CPU_POLL_UNAVAILABLE",
                    summary = "debug.mobiinfer.cpu_poll=$value " + if (ok) "已写入" else "写入被系统拒绝",
                    reason = "性能模式尝试让 native 线程忙等轮询以减少 NPU 唤醒延迟；不改变模型、上下文或功能。",
                )
            )
        }
    }

    fun isPerformanceModeEnabled(context: Context): Boolean {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        // v45 reset the v44 auto-on state; v46 now re-enables performance mode
        // with elastic resize kept intact (the native planner protects memory).
        if (!prefs.getBoolean(KEY_PERF_MODE_RESET, false)) {
            prefs.edit()
                .putBoolean(KEY_PERF_MODE, false)
                .putBoolean(KEY_PERF_MODE_RESET, true)
                .apply()
        }
        if (!prefs.getBoolean(KEY_PERF_MODE_V46, false)) {
            val profile = deviceProfile ?: runCatching { DeviceProfiler.capture(context) }.getOrNull()
            val eligible = profile != null &&
                (profile.hexagonVersion ?: Int.MAX_VALUE) <= 79 &&
                AutopilotPolicy.totalRamGb(profile.totalRamMb) <= 12
            prefs.edit()
                .putBoolean(KEY_PERF_MODE, eligible)
                .putBoolean(KEY_PERF_MODE_V46, true)
                .apply()
        }
        return prefs.getBoolean(KEY_PERF_MODE, false)
    }

    fun isStaticWindowExperimentEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_STATIC_WINDOW, false)

    fun setStaticWindowExperimentEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_STATIC_WINDOW, enabled)
            .apply()
    }

    fun isSpecDdtreeEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_SPEC_DDTREE, false)

    fun setSpecDdtreeEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_SPEC_DDTREE, enabled)
            .apply()
    }

    fun setPerformanceModeEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_PERF_MODE, enabled)
            .apply()
    }

    fun currentProfile(): AutopilotDeviceProfile? = deviceProfile

    fun lastAcceptanceWindow(): SpecAcceptanceWindow? = lastAcceptance

    fun onTurnMetrics(
        context: Context,
        metrics: ServerFirstChatBridge.TurnPerformanceMetrics?,
    ) {
        val m = metrics ?: return
        if (m.draftN <= 0) return
        val window = specTracker.record(m.draftN, m.draftNAccepted)
        lastAcceptance = window
        if (!window.shouldDisable) return
        val model = runCatching { LlamaEngine.getSelectedModel(context) }.getOrNull() ?: return
        if (AutopilotSpecControl.isDisabledByAutopilot(context, model)) return
        AutopilotLog.record(
            AutopilotDecision(
                rule = "SPEC_ACCEPTANCE",
                summary = "draft acceptance=${"%.1f".format(window.rate * 100)}% " +
                    "(${window.acceptedTokens}/${window.draftTokens} draft tokens, window=${window.draftTokens})",
                reason = "低于 45% 阈值且样本达到 64；自动关闭投机采样以保 Decode 稳态。",
            )
        )
        runCatching { AutopilotSpecControl.disableSpec(context, model) }
    }

    /**
     * Pre-session thermal gate. Returns the actually waited duration. A missing
     * NPU/CDSP zone is treated as unknown rather than inferred from a board
     * thermistor; the logged device profile records that fallback.
     */
    suspend fun awaitThermalClearance(context: Context): Long {
        val reading = runCatching { DeviceProfiler.readThermalReading(context) }.getOrNull() ?: return 0L
        var now = SystemClock.elapsedRealtime()
        var decision = thermalGate.onReading(now, reading.second)
        if (decision.verdict != ThermalGateVerdict.WAIT) return 0L
        AutopilotLog.record(
            AutopilotDecision(
                rule = "THERMAL_GATE",
                summary = "设备偏热，冷却中：${reading.first}=${"%.1f".format(reading.second)}°C",
                reason = "超过 38°C 门限，延迟启动推理，等待降至 36°C 以下或达到 30s 上限。",
            )
        )
        while (true) {
            delay(500L)
            now = SystemClock.elapsedRealtime()
            val temp = runCatching { DeviceProfiler.readThermalReading(context)?.second }.getOrNull()
            decision = thermalGate.onReading(now, temp)
            if (decision.verdict != ThermalGateVerdict.WAIT) break
        }
        AutopilotLog.record(
            AutopilotDecision(
                rule = "THERMAL_GATE",
                summary = "放行推理，已等待 ${decision.waitedMs}ms",
                reason = "温度回落或达到最大等待时间；不降低线程数。",
            )
        )
        return decision.waitedMs
    }

    /**
     * During-inference MemAvailable watch. The current JNI exposes no runtime
     * prefetch/active-window actuator when Elastic Resize is off; this records
     * the pressure event and flips the guard state so a future engine hook can
     * consume it without inventing a log line for an action that did not run.
     */
    fun onInferenceStarted(context: Context) {
        val application = context.applicationContext
        if (watchJob?.isActive == true) return
        zramGuard.reset()
        zramAlertLogged = false
        watchJob = watchScope.launch {
            while (isActive) {
                val available = runCatching { DeviceProfiler.readMemAvailableMb() }.getOrDefault(0)
                if (available > 0) {
                    val action = zramGuard.observe(
                        ZramSample(
                            availableMb = available,
                            swapFreeMb = runCatching { DeviceProfiler.readSwapFreeMb() }.getOrNull(),
                        )
                    )
                    if (action != ZramAction.NONE && !zramAlertLogged) {
                        zramAlertLogged = true
                        AutopilotLog.record(
                            AutopilotDecision(
                                rule = "ZRAM_GUARD",
                                summary = "MemAvailable=${available}MB 连续低于 ${AutopilotPolicy.ZRAM_LOW_MB}MB",
                                reason = "已进入降载判定；当前 JNI 未暴露弹性关闭时的运行时 prefetch/window 入口，" +
                                    "本轮只记录，不伪造“已降载”日志。",
                            )
                        )
                    }
                }
                delay(500L)
            }
        }
    }

    fun onInferenceFinished() {
        watchJob?.cancel()
        watchJob = null
        zramGuard.reset()
    }
}
