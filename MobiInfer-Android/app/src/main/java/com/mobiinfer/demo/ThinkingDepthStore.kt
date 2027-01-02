package com.mobiinfer.demo

import android.content.Context

/** Controls how much hidden reasoning the model is asked to produce. */
enum class ThinkingDepth {
    OFF,
    LOW,
    HIGH,
    MAX,
}

object ThinkingDepthStore {
    private const val PREFS = "thinking_depth"
    private const val KEY = "depth"

    fun get(context: Context): ThinkingDepth {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null)
        if (raw != null) return ThinkingDepth.entries.firstOrNull { it.name == raw } ?: ThinkingDepth.OFF
        return if (LlamaEngine.getEnableThinking(context)) ThinkingDepth.HIGH else ThinkingDepth.OFF
    }

    fun set(context: Context, depth: ThinkingDepth) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY, depth.name)
            .apply()
        LlamaEngine.setEnableThinkingPref(context, depth != ThinkingDepth.OFF)
    }

    fun labelRes(depth: ThinkingDepth): Int = when (depth) {
        ThinkingDepth.OFF -> R.string.thinking_depth_off
        ThinkingDepth.LOW -> R.string.thinking_depth_low
        ThinkingDepth.HIGH -> R.string.thinking_depth_high
        ThinkingDepth.MAX -> R.string.thinking_depth_max
    }

    fun instruction(depth: ThinkingDepth): String? = when (depth) {
        ThinkingDepth.OFF -> null
        ThinkingDepth.LOW -> "Reasoning effort: low. Keep hidden reasoning brief and prioritize a fast, direct answer."
        ThinkingDepth.HIGH -> "Reasoning effort: high. Think carefully, check key steps, and then answer clearly."
        ThinkingDepth.MAX -> "Reasoning effort: maximum. Explore alternatives, verify edge cases, and check the final answer before responding."
    }

    fun appendInstruction(prompt: String, context: Context): String {
        val depth = get(context)
        val hint = instruction(depth) ?: return prompt
        if (!LlamaEngine.getSelectedModel(context).supportsThinking) return prompt
        return if (prompt.isBlank()) hint else "$prompt\n\n$hint"
    }
}
