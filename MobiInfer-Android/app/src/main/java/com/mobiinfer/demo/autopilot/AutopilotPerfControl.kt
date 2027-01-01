package com.mobiinfer.demo.autopilot

import android.content.Context
import com.mobiinfer.demo.GgufMetadataReader
import com.mobiinfer.demo.ModelInfo
import com.mobiinfer.demo.ModelStorage
import org.json.JSONObject
import java.io.File

/**
 * Lossless runtime.json tuning used by performance mode and the optional
 * DDTree speculative experiment.
 *
 * The expert-cache window stays elastic; these fields only affect I/O
 * scheduling, prefetch/prefill warmup, and (when explicitly enabled) the
 * lossless speculative verification tree. Every value is backed up and restored
 * when the corresponding feature is turned off.
 */
internal object AutopilotPerfControl {
    private const val PREFS = "autopilot"
    private const val PREFIX = "perf_runtime_backup_"
    private const val DDTREE_KEY = "spec_ddtree"

    private val PERF_OVERRIDES = linkedMapOf(
        "io_threads" to 16,
        "lookahead_horizon" to 4,
        "prefill_warm_threads" to 8,
    )
    // Deeper DSpine tree when its GGUF block size supports 7 draft tokens.
    // This is still lossless verification; the runtime config is explicitly
    // reset to the original values when DDTree is disabled.
    private val DDTREE_DEEP_OVERRIDES = linkedMapOf(
        "draft_n_max" to 7,
        "spec_ddtree_rows" to 8,
    )
    private val ALL_KEYS: List<String> =
        PERF_OVERRIDES.keys.toList() + DDTREE_KEY + DDTREE_DEEP_OVERRIDES.keys

    fun apply(
        context: Context,
        model: ModelInfo,
        performanceMode: Boolean,
        ddtree: Boolean,
    ): Boolean {
        // Native MoE reads runtime.json from the directory of the main GGUF.
        val dir = File(ModelStorage.modelPath(context, model)).parentFile
            ?: return false
        val file = File(dir, "runtime.json")
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val backupKey = PREFIX + model.id
        val active = performanceMode || ddtree
        val deepDdtree = ddtree && supportsDeepDdtree(context, model)

        if (!active) {
            val raw = prefs.getString(backupKey, null) ?: return false
            val backup = runCatching { JSONObject(raw) }.getOrNull() ?: return false
            if (file.isFile) {
                val existing = runCatching { file.readText() }.getOrNull() ?: return false
                val root = runCatching { JSONObject(existing) }.getOrNull() ?: return false
                for (name in backup.keys()) restoreOriginal(root, name, backup)
                if (!writeFile(file, root)) return false
            }
            prefs.edit().remove(backupKey).apply()
            AutopilotLog.record(
                AutopilotDecision(
                    rule = "PERF_RUNTIME_RESTORE",
                    summary = "已移除性能模式/DDTree 写入的 runtime.json 覆盖",
                    reason = "相关开关关闭，恢复模型原始配置。",
                )
            )
            return true
        }

        val existing = if (file.isFile) runCatching { file.readText() }.getOrNull() else null
        if (file.isFile && existing == null) {
            AutopilotLog.record(
                AutopilotDecision(
                    rule = "PERF_RUNTIME_SKIP",
                    summary = "runtime.json 无法读取，跳过优化",
                    reason = "保留模型目录现状，避免写入损坏配置。",
                )
            )
            return false
        }
        val root = if (existing.isNullOrBlank()) JSONObject() else {
            runCatching { JSONObject(existing) }.getOrElse {
                AutopilotLog.record(
                    AutopilotDecision(
                        rule = "PERF_RUNTIME_SKIP",
                        summary = "runtime.json 解析失败，跳过优化",
                        reason = "解析错误：${it.message ?: it.javaClass.simpleName}",
                    )
                )
                return false
            }
        }
        val backup = prefs.getString(backupKey, null)?.let {
            runCatching { JSONObject(it) }.getOrNull()
        } ?: JSONObject()
        for (name in ALL_KEYS) {
            if (!backup.has(name)) {
                backup.put(name, if (root.has(name)) root.get(name) else JSONObject.NULL)
            }
        }

        var changed = false
        for (name in ALL_KEYS) {
            val desiredPresent = when {
                name == DDTREE_KEY -> ddtree
                DDTREE_DEEP_OVERRIDES.containsKey(name) -> deepDdtree
                performanceMode -> true
                else -> false
            }
            if (desiredPresent) {
                val value: Any = when {
                    name == DDTREE_KEY -> true
                    DDTREE_DEEP_OVERRIDES.containsKey(name) -> DDTREE_DEEP_OVERRIDES.getValue(name)
                    else -> PERF_OVERRIDES.getValue(name)
                }
                if (!root.has(name) || root.opt(name) != value) {
                    root.put(name, value)
                    changed = true
                }
            } else {
                val original = backup.opt(name)
                val shouldRemove = original == JSONObject.NULL
                val current = root.opt(name)
                if (shouldRemove) {
                    if (root.has(name)) {
                        root.remove(name)
                        changed = true
                    }
                } else if (!root.has(name) || current != original) {
                    root.put(name, original)
                    changed = true
                }
            }
        }

        if (changed) {
            if (!writeFile(file, root)) {
                AutopilotLog.record(
                    AutopilotDecision(
                        rule = "PERF_RUNTIME_SKIP",
                        summary = "runtime.json 写入失败，跳过优化",
                        reason = "模型目录不可写：${file.absolutePath}",
                    )
                )
                return false
            }
            AutopilotLog.record(
                AutopilotDecision(
                    rule = "PERF_RUNTIME_APPLIED",
                    summary = buildString {
                        append("io_threads=16, lookahead_horizon=4, prefill_warm_threads=8")
                        append(", spec_ddtree=").append(if (ddtree) "true" else "false")
                        if (deepDdtree) append(", draft_n_max=7, spec_ddtree_rows=8")
                    },
                    reason = "写入 ${file.absolutePath}；保留弹性专家缓存，应用无损 I/O/预热调优。" +
                        (if (ddtree) "DDTree 为显式实验开关，仅影响无损投机验证。" else "") +
                        "原值已备份，关闭后恢复。",
                )
            )
        }
        prefs.edit().putString(backupKey, backup.toString()).apply()
        return changed
    }

    private fun supportsDeepDdtree(context: Context, model: ModelInfo): Boolean {
        val draftName = model.draftFileName?.takeIf { it.isNotBlank() } ?: return false
        val candidates = buildList {
            runCatching { File(ModelStorage.modelDirFor(context, model), draftName) }
                .getOrNull()?.let(::add)
            runCatching { File(ModelStorage.modelPath(context, model)).parentFile }
                .getOrNull()?.let { add(File(it, draftName)) }
        }
        val meta = candidates.firstOrNull { it.isFile }?.let { GgufMetadataReader.read(it) } ?: return false
        if (meta.architecture != "dspine") return false
        return (meta.dspineBlockSize ?: 8) >= 8
    }

    private fun restoreOriginal(root: JSONObject, name: String, backup: JSONObject) {
        val original = backup.opt(name)
        if (original == JSONObject.NULL) root.remove(name) else root.put(name, original)
    }

    private fun writeFile(file: File, root: JSONObject): Boolean {
        if (root.length() == 0) {
            file.delete()
            return true
        }
        val tmp = File(file.parentFile, "runtime.json.autopilot-perf.tmp")
        if (runCatching { tmp.writeText(root.toString()) }.isFailure) {
            tmp.delete()
            return false
        }
        if (!tmp.renameTo(file)) {
            tmp.delete()
            return false
        }
        return true
    }
}
