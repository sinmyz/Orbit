package com.mobiinfer.demo

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import com.google.android.material.color.MaterialColors

/** DSH-style context ring with a plus sign in the middle. */
class ContextRingPlusView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : View(context, attrs, defStyleAttr) {
    private var usage: Float = 0f
    private val density = resources.displayMetrics.density
    private val ringWidth = 3.2f * density
    private val plusWidth = 2.4f * density
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = ringWidth
    }
    private val plusPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = plusWidth
    }
    private val oval = RectF()

    fun setUsage(usedTokens: Int, capacityTokens: Int) {
        usage = if (capacityTokens <= 0) 0f else {
            (usedTokens.toFloat() / capacityTokens.toFloat()).coerceIn(0f, 1f)
        }
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        val inset = ringWidth / 2f + 2f * density
        val radius = minOf(cx, cy) - inset
        if (radius <= 0f) return
        oval.set(cx - radius, cy - radius, cx + radius, cy + radius)

        ringPaint.color = MaterialColors.getColor(
            this,
            com.google.android.material.R.attr.colorOutlineVariant,
            Color.argb(60, 128, 128, 128),
        )
        canvas.drawArc(oval, 0f, 360f, false, ringPaint)

        if (usage > 0f) {
            ringPaint.color = MaterialColors.getColor(
                this,
                com.google.android.material.R.attr.colorPrimary,
                Color.rgb(99, 130, 90),
            )
            canvas.drawArc(oval, -90f, 360f * usage, false, ringPaint)
        }

        plusPaint.color = MaterialColors.getColor(
            this,
            com.google.android.material.R.attr.colorOnSurfaceVariant,
            Color.DKGRAY,
        )
        val arm = radius * 0.34f
        canvas.drawLine(cx - arm, cy, cx + arm, cy, plusPaint)
        canvas.drawLine(cx, cy - arm, cx, cy + arm, plusPaint)
    }
}
