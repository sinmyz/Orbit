package com.mobiinfer.demo

import android.content.Context
import java.io.File

enum class FileAccessMode {
    WORKSPACE,
    FULL,
}

object WorkspaceStore {
    private const val PREFS = "orbit_workspace"
    private const val KEY_PATH = "workspace_path"
    private const val KEY_MODE = "file_access_mode"

    fun root(context: Context): File {
        val custom = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_PATH, null)?.trim().orEmpty()
        return if (custom.isNotEmpty()) File(custom) else File(context.filesDir, "workspace")
    }

    fun setRoot(context: Context, path: String) {
        val cleaned = path.trim()
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (cleaned.isEmpty()) prefs.edit().remove(KEY_PATH).apply()
        else prefs.edit().putString(KEY_PATH, cleaned).apply()
    }

    fun mode(context: Context): FileAccessMode {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_MODE, FileAccessMode.WORKSPACE.name)
        return FileAccessMode.entries.firstOrNull { it.name == raw } ?: FileAccessMode.WORKSPACE
    }

    fun setMode(context: Context, mode: FileAccessMode) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_MODE, mode.name)
            .apply()
    }

    fun rootLabel(context: Context): String = root(context).absolutePath

    fun modeLabelRes(mode: FileAccessMode): Int = when (mode) {
        FileAccessMode.WORKSPACE -> R.string.workspace_mode_workspace
        FileAccessMode.FULL -> R.string.workspace_mode_full
    }
}
