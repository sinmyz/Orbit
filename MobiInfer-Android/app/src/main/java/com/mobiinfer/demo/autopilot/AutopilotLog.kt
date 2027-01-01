package com.mobiinfer.demo.autopilot

import android.util.Log
import com.mobiinfer.demo.CriticalLog

internal object AutopilotLog {
    private const val TAG = "Autopilot"
    private const val MAX_RECENT = 200
    private val recent = ArrayDeque<String>()

    @Synchronized
    fun record(decision: AutopilotDecision) {
        val line = decision.format()
        if (recent.size >= MAX_RECENT) recent.removeFirst()
        recent.addLast(line)
        runCatching { CriticalLog.log("autopilot", line) }
        runCatching { Log.i(TAG, line) }
    }

    @Synchronized
    fun recent(limit: Int = 50): List<String> =
        recent.takeLast(limit.coerceAtLeast(1))
}
