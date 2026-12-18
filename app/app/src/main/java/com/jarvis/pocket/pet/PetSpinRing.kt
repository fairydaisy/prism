package com.jarvis.pocket.pet

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.View

/**
 * 一个 22dp 的开口圆环，转起来当「正在嚼」的进度指示器。
 */
class PetSpinRing(ctx: Context) : View(ctx) {

    private val stroke = 3f * ctx.resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = stroke
        strokeCap = Paint.Cap.ROUND
        color = 0xFF5060A0.toInt()
    }
    private var angle = 0f
    private val tick = object : Runnable {
        override fun run() {
            angle = (angle + 10f) % 360f
            invalidate()
            postDelayed(this, 16)
        }
    }

    fun startSpin() {
        removeCallbacks(tick)
        post(tick)
    }

    fun stopSpin() = removeCallbacks(tick)

    override fun onDraw(c: Canvas) {
        val r = Math.min(width, height) / 2f - stroke
        if (r <= 0f) return
        c.drawArc(stroke, stroke, width - stroke, height - stroke, angle, 280f, false, paint)
    }
}
