package com.island.s26

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.View
import kotlin.math.abs
import kotlin.math.sin

/** Mini ecualizador animado que se ve a la derecha cuando suena música. */
class WaveView(ctx: Context) : View(ctx) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF30D158.toInt()
        strokeCap = Paint.Cap.ROUND
    }
    var playing = true
        set(v) { field = v; invalidate() }
    var color: Int
        get() = paint.color
        set(v) { paint.color = v; invalidate() }

    private val start = System.currentTimeMillis()

    override fun onDraw(c: Canvas) {
        val bars = 4
        val gap = width / (bars * 2f)
        paint.strokeWidth = gap
        val t = (System.currentTimeMillis() - start) / 1000.0
        for (i in 0 until bars) {
            val x = gap + i * gap * 2 + gap / 2
            val amp = if (playing) 0.25 + 0.75 * abs(sin(t * (3.0 + i * 1.3) + i)) else 0.2
            val h = (height - gap) * amp.toFloat()
            c.drawLine(x, height / 2f - h / 2, x, height / 2f + h / 2, paint)
        }
        if (playing && isAttachedToWindow) postInvalidateOnAnimation()
    }
}
