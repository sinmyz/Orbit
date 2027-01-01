package com.mobiinfer.demo.autopilot

import org.json.JSONObject

/**
 * Minimal, auditable runtime.json edits used to switch speculative decoding off
 * without touching native code. The embedded MoE runtime reads `dspark` when a
 * model is loaded; an existing user/benchmark value is never overwritten.
 */
internal object RuntimeJsonSpecOverride {
    data class Result(
        val content: String?,
        val changed: Boolean,
        val alreadyDisabled: Boolean = false,
        val blockedByUser: Boolean = false,
        val error: String? = null,
    )

    fun disable(existing: String?): Result {
        val raw = existing?.trim().orEmpty()
        if (raw.isEmpty()) {
            return Result(
                content = JSONObject().put("dspark", false).toString(),
                changed = true,
            )
        }
        return try {
            val root = JSONObject(raw)
            if (root.has("dspark")) {
                if (!root.optBoolean("dspark", true)) {
                    Result(content = existing, changed = false, alreadyDisabled = true)
                } else {
                    Result(content = existing, changed = false, blockedByUser = true)
                }
            } else {
                root.put("dspark", false)
                Result(content = root.toString(), changed = true)
            }
        } catch (t: Throwable) {
            Result(content = existing, changed = false, error = t.message ?: t.javaClass.simpleName)
        }
    }

    fun enable(existing: String?, removeDspark: Boolean): Result {
        val raw = existing?.trim().orEmpty()
        if (raw.isEmpty()) return Result(content = existing, changed = false)
        return try {
            val root = JSONObject(raw)
            if (!root.has("dspark")) {
                Result(content = existing, changed = false)
            } else if (root.optBoolean("dspark", true)) {
                Result(content = existing, changed = false, blockedByUser = true)
            } else if (!removeDspark) {
                Result(content = existing, changed = false, blockedByUser = true)
            } else {
                root.remove("dspark")
                Result(content = root.toString(), changed = true)
            }
        } catch (t: Throwable) {
            Result(content = existing, changed = false, error = t.message ?: t.javaClass.simpleName)
        }
    }
}
