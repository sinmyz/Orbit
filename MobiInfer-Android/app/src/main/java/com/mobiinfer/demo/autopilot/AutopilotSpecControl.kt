package com.mobiinfer.demo.autopilot

import android.content.Context
import com.mobiinfer.demo.ModelInfo
import com.mobiinfer.demo.ModelPrefsStore
import com.mobiinfer.demo.ModelStorage
import java.io.File

internal object AutopilotSpecControl {
    private const val PREFS = "autopilot"
    private const val PREFIX = "spec_autopilot_disabled_"

    fun isDisabledByAutopilot(context: Context, model: ModelInfo): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(PREFIX + model.id, false)

    fun disableSpec(context: Context, model: ModelInfo): Boolean {
        val dir = File(ModelStorage.modelPath(context, model)).parentFile ?: return false
        val file = File(dir, "runtime.json")
        val existing = if (file.isFile) runCatching { file.readText() }.getOrNull() else null
        if (file.isFile && existing == null) {
            AutopilotLog.record(
                AutopilotDecision(
                    rule = "SPEC_LOW_ACCEPTANCE",
                    summary = "未切换 specMode：runtime.json 无法读取",
                    reason = "保留当前配置，避免损坏模型目录。",
                )
            )
            return false
        }
        val result = RuntimeJsonSpecOverride.disable(existing)
        if (result.error != null) {
            AutopilotLog.record(
                AutopilotDecision(
                    rule = "SPEC_LOW_ACCEPTANCE",
                    summary = "未切换 specMode：runtime.json 解析失败",
                    reason = "解析错误：${result.error}",
                )
            )
            return false
        }
        if (result.blockedByUser) {
            AutopilotLog.record(
                AutopilotDecision(
                    rule = "SPEC_LOW_ACCEPTANCE",
                    summary = "未切换 specMode：runtime.json 已固定 dspark=true",
                    reason = "保留用户/基准覆盖，不静默改写显式配置。",
                )
            )
            return false
        }
        if (result.changed) {
            val tmp = File(dir, "runtime.json.autopilot.tmp")
            if (!runCatching { tmp.writeText(result.content!!) }.isSuccess) {
                AutopilotLog.record(
                    AutopilotDecision(
                        rule = "SPEC_LOW_ACCEPTANCE",
                        summary = "未切换 specMode：runtime.json 写入失败",
                        reason = "模型目录不可写：${file.absolutePath}",
                    )
                )
                return false
            }
            if (!tmp.renameTo(file)) {
                tmp.delete()
                AutopilotLog.record(
                    AutopilotDecision(
                        rule = "SPEC_LOW_ACCEPTANCE",
                        summary = "未切换 specMode：runtime.json 替换失败",
                        reason = "模型目录：${file.absolutePath}",
                    )
                )
                return false
            }
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean(PREFIX + model.id, true)
            .apply()
        ModelPrefsStore.prefs(context).edit()
            .putBoolean(ModelPrefsStore.KEY_RUNTIME_RELOAD, true)
            .apply()
        AutopilotLog.record(
            AutopilotDecision(
                rule = "SPEC_LOW_ACCEPTANCE",
                summary = "投机采样接受率偏低，已临时关闭以保 Decode 稳态",
                reason = "runtime.json dspark=false，下一轮模型重载生效；本决策可在设置页覆盖。",
            )
        )
        return true
    }

    fun enableSpec(context: Context, model: ModelInfo): Boolean {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val key = PREFIX + model.id
        if (!prefs.getBoolean(key, false)) return false
        val dir = File(ModelStorage.modelPath(context, model)).parentFile ?: return false
        val file = File(dir, "runtime.json")
        val existing = if (file.isFile) runCatching { file.readText() }.getOrNull() else null
        val result = RuntimeJsonSpecOverride.enable(existing, removeDspark = true)
        if (result.error != null || result.blockedByUser) return false
        if (result.changed) {
            val tmp = File(dir, "runtime.json.autopilot.tmp")
            if (!runCatching { tmp.writeText(result.content!!) }.isSuccess) return false
            if (!tmp.renameTo(file)) {
                tmp.delete()
                return false
            }
        }
        prefs.edit().putBoolean(key, false).apply()
        ModelPrefsStore.prefs(context).edit()
            .putBoolean(ModelPrefsStore.KEY_RUNTIME_RELOAD, true)
            .apply()
        AutopilotLog.record(
            AutopilotDecision(
                rule = "SPEC_USER_OVERRIDE",
                summary = "已恢复投机采样（specMode 跟随模型默认）",
                reason = "移除 Autopilot 写入的 runtime.json dspark=false，下一轮模型重载生效。",
            )
        )
        return true
    }
}
