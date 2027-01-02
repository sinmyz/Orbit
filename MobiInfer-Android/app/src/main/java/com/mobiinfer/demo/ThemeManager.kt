package com.mobiinfer.demo

import android.app.Application
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.view.View
import android.widget.GridLayout
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.color.DynamicColors
import com.google.android.material.color.DynamicColorsOptions
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/**
 * Application-wide theme. The default seed reproduces Orbit's neutral Material
 * look; wallpaper mode uses Android 12+ Material You colors; custom mode
 * derives a Material scheme from a chosen seed color.
 */
internal object ThemeManager {
    private const val PREFS = "orbit_theme"
    private const val KEY_MODE = "mode"
    private const val KEY_COLOR = "color"
    private const val DEFAULT_SEED = 0xFF0F1115.toInt()

    enum class Mode { DEFAULT, WALLPAPER, CUSTOM }

    fun mode(context: Context): Mode {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_MODE, Mode.DEFAULT.name)
        return Mode.entries.firstOrNull { it.name == raw } ?: Mode.DEFAULT
    }

    fun color(context: Context): Int =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getInt(KEY_COLOR, DEFAULT_SEED)

    fun labelRes(mode: Mode): Int = when (mode) {
        Mode.DEFAULT -> R.string.theme_mode_default
        Mode.WALLPAPER -> R.string.theme_mode_wallpaper
        Mode.CUSTOM -> R.string.theme_mode_custom
    }

    fun apply(application: Application) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        val mode = mode(application)
        runCatching {
            when (mode) {
                Mode.DEFAULT -> DynamicColors.applyToActivitiesIfAvailable(
                    application,
                    DynamicColorsOptions.Builder()
                        .setContentBasedSource(DEFAULT_SEED)
                        .build(),
                )
                Mode.WALLPAPER -> DynamicColors.applyToActivitiesIfAvailable(application)
                Mode.CUSTOM -> DynamicColors.applyToActivitiesIfAvailable(
                    application,
                    DynamicColorsOptions.Builder()
                        .setContentBasedSource(color(application))
                        .build(),
                )
            }
        }
    }

    fun choose(activity: AppCompatActivity) {
        if (!DynamicColors.isDynamicColorAvailable()) {
            Toast.makeText(activity, R.string.theme_unavailable, Toast.LENGTH_LONG).show()
            return
        }
        val labels = arrayOf(
            activity.getString(R.string.theme_mode_default),
            activity.getString(R.string.theme_mode_wallpaper),
            activity.getString(R.string.theme_mode_custom),
        )
        MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.theme_title)
            .setSingleChoiceItems(labels, mode(activity).ordinal) { dialog, which ->
                dialog.dismiss()
                when (Mode.entries[which]) {
                    Mode.DEFAULT -> setMode(activity, Mode.DEFAULT)
                    Mode.WALLPAPER -> setMode(activity, Mode.WALLPAPER)
                    Mode.CUSTOM -> showColorPicker(activity)
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun showColorPicker(activity: AppCompatActivity) {
        val colors = intArrayOf(
            0xFF6750A4.toInt(), 0xFF0B57D0.toInt(), 0xFF006A6A.toInt(), 0xFF386A20.toInt(),
            0xFF8B5000.toInt(), 0xFF9A4050.toInt(), 0xFF4A5C92.toInt(), 0xFF7D5260.toInt(),
            0xFF00677A.toInt(), 0xFF6E3E00.toInt(), 0xFF4D5F00.toInt(), 0xFF5C4D7D.toInt(),
        )
        val density = activity.resources.displayMetrics.density
        val grid = GridLayout(activity).apply {
            columnCount = 4
            setPadding((12 * density).toInt(), (8 * density).toInt(), (12 * density).toInt(), (8 * density).toInt())
        }
        colors.forEach { color ->
            val swatch = View(activity).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(color)
                    setStroke((2 * density).toInt(), Color.WHITE)
                }
                contentDescription = String.format("#%06X", color and 0xFFFFFF)
                setOnClickListener {
                    setTheme(activity, Mode.CUSTOM, color)
                }
            }
            val size = (56 * density).toInt()
            grid.addView(swatch, GridLayout.LayoutParams().apply {
                width = size
                height = size
                setMargins((6 * density).toInt(), (6 * density).toInt(), (6 * density).toInt(), (6 * density).toInt())
            })
        }
        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.theme_pick_color)
            .setView(grid)
            .setNegativeButton(R.string.cancel, null)
            .show()
        // Access the current dialog via the swatches' click handlers after show.
        for (i in 0 until grid.childCount) {
            grid.getChildAt(i).setOnClickListener {
                dialog.dismiss()
                setTheme(activity, Mode.CUSTOM, colors[i])
            }
        }
    }

    private fun setMode(activity: AppCompatActivity, mode: Mode) {
        activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_MODE, mode.name)
            .apply()
        restart(activity)
    }

    private fun setTheme(activity: AppCompatActivity, mode: Mode, color: Int) {
        activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_MODE, mode.name)
            .putInt(KEY_COLOR, color)
            .apply()
        restart(activity)
    }

    private fun restart(activity: AppCompatActivity) {
        apply(activity.application)
        val intent = Intent(activity, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        }
        activity.startActivity(intent)
        activity.finishAffinity()
    }
}
