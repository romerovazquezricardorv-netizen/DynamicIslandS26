package com.island.s26

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.SystemClock
import android.view.Choreographer
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt

/** Animación con física de muelle (como las de iOS): se puede redirigir a mitad de camino. */
class Spring(private val onUpdate: (Float) -> Unit) : Choreographer.FrameCallback {
    var value = 0f
        private set
    private var target = 0f
    private var velocity = 0f
    private var last = 0L
    var running = false
        private set
    var stiffness = 380f
    var damping = 0.75f
    var onEnd: (() -> Unit)? = null
    /** Margen para dar por terminada la animación, en las unidades del valor. */
    var precision = 0.5f

    fun snap(v: Float) {
        value = v; target = v; velocity = 0f
        if (running) { Choreographer.getInstance().removeFrameCallback(this); running = false }
        onUpdate(v)
    }

    fun animateTo(t: Float) {
        target = t
        if (!running) { running = true; last = 0L; Choreographer.getInstance().postFrameCallback(this) }
    }

    override fun doFrame(now: Long) {
        if (last == 0L) { last = now; Choreographer.getInstance().postFrameCallback(this); return }
        val dt = ((now - last) / 1e9f).coerceIn(0.001f, 0.034f)
        last = now
        val c = 2f * damping * sqrt(stiffness)
        val steps = 8
        val h = dt / steps
        repeat(steps) {
            val a = -stiffness * (value - target) - c * velocity
            velocity += a * h
            value += velocity * h
        }
        if (abs(value - target) < precision && abs(velocity) < precision * 16f) {
            value = target; velocity = 0f; running = false
            onUpdate(value); onEnd?.invoke(); return
        }
        onUpdate(value)
        Choreographer.getInstance().postFrameCallback(this)
    }
}

/** Ecualizador de música animado. */
class WaveView(ctx: Context) : View(ctx) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND; color = Color.WHITE }
    private val speeds = floatArrayOf(5.1f, 7.3f, 4.2f, 6.6f, 5.7f)
    private val t0 = SystemClock.uptimeMillis()

    var color: Int
        get() = paint.color
        set(v) { if (paint.color != v) { paint.color = v; invalidate() } }
    var playing = true
        set(v) { if (field != v) { field = v; invalidate() } }

    override fun onDraw(c: Canvas) {
        val n = 5
        val step = width / n.toFloat()
        paint.strokeWidth = step * 0.55f
        val t = (SystemClock.uptimeMillis() - t0) / 1000f
        for (i in 0 until n) {
            val amp = if (playing) 0.25f + 0.75f * abs(sin(t * speeds[i] + i * 1.7f)) * (0.6f + 0.4f * abs(sin(t * 1.3f + i)))
                      else 0.1f
            val half = (height - paint.strokeWidth) * amp / 2f
            val x = step * i + step / 2
            c.drawLine(x, height / 2f - half, x, height / 2f + half, paint)
        }
        if (playing) postInvalidateOnAnimation()
    }
}

/** Barra de progreso de la canción que se puede arrastrar. */
class SeekView(ctx: Context) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val d = resources.displayMetrics.density
    var color = Color.WHITE
    var fraction = 0f
        set(v) { field = v.coerceIn(0f, 1f); invalidate() }
    var dragging = false
        private set
    var onSeek: ((Float) -> Unit)? = null
    var onDrag: ((Float) -> Unit)? = null
    /** false = solo muestra progreso (no se puede arrastrar). */
    var interactive = true

    /** Estilo One UI: la parte reproducida es una onda que se mueve mientras suena. */
    var wavy = false
    var playing = false
        set(v) { if (field != v) { field = v; invalidate() } }
    private var amp = 0f
    private var phase = 0f
    private var lastT = 0L
    private val path = android.graphics.Path()

    override fun onDraw(c: Canvas) {
        if (wavy) { drawWavy(c); return }
        val th = (if (dragging) 10f else 6f) * d
        val top = height / 2f - th / 2
        p.color = 0x40FFFFFF
        c.drawRoundRect(0f, top, width.toFloat(), top + th, th / 2, th / 2, p)
        p.color = color
        c.drawRoundRect(0f, top, (width * fraction).coerceAtLeast(th), top + th, th / 2, th / 2, p)
    }

    private fun drawWavy(c: Canvas) {
        val now = SystemClock.uptimeMillis()
        val dt = if (lastT == 0L) 0f else ((now - lastT) / 1000f).coerceAtMost(0.05f)
        lastT = now
        val targetAmp = if (playing && !dragging) 1f else 0f
        amp += (targetAmp - amp) * (dt * 8f).coerceAtMost(1f)
        if (playing) phase += dt * 6f
        val cy = height / 2f
        val sw = 3f * d
        val x = width * fraction
        val gap = 6f * d
        p.style = Paint.Style.STROKE; p.strokeCap = Paint.Cap.ROUND; p.strokeWidth = sw
        // Lo que falta: línea recta tenue.
        p.color = 0x4DFFFFFF
        if (x + gap < width - sw) c.drawLine(x + gap, cy, width - sw / 2, cy, p)
        // Lo reproducido: onda.
        p.color = color
        val end = (x - gap).coerceAtLeast(sw / 2)
        if (end > sw / 2) {
            path.reset()
            val a = 3.2f * d * amp
            val k = (2 * Math.PI / (22f * d)).toFloat()
            var px = sw / 2
            path.moveTo(px, cy + a * sin(px * k - phase))
            while (px < end) { px = minOf(px + 2f, end); path.lineTo(px, cy + a * sin(px * k - phase)) }
            c.drawPath(path, p)
        }
        // Marcador vertical (como en One UI).
        p.style = Paint.Style.FILL
        val th = (if (dragging) 22f else 16f) * d
        c.drawRoundRect(x - 2f * d, cy - th / 2, x + 2f * d, cy + th / 2, 2f * d, 2f * d, p)
        if (amp > 0.01f || playing) postInvalidateOnAnimation() else lastT = 0L
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (!interactive) return false
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { dragging = true; parent?.requestDisallowInterceptTouchEvent(true); fraction = e.x / width; onDrag?.invoke(fraction) }
            MotionEvent.ACTION_MOVE -> { fraction = e.x / width; onDrag?.invoke(fraction) }
            MotionEvent.ACTION_UP -> { dragging = false; fraction = e.x / width; onSeek?.invoke(fraction) }
            MotionEvent.ACTION_CANCEL -> { dragging = false; invalidate() }
        }
        return true
    }
}

/** Icono de batería dibujado. */
class BatteryView(ctx: Context) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    var level = 1f
    var color = Col.GREEN

    override fun onDraw(c: Canvas) {
        val bodyW = width * 0.9f
        val r = height * 0.28f
        val sw = height * 0.1f
        p.style = Paint.Style.STROKE; p.strokeWidth = sw; p.color = 0x80FFFFFF.toInt()
        c.drawRoundRect(sw / 2, sw / 2, bodyW - sw / 2, height - sw / 2, r, r, p)
        p.style = Paint.Style.FILL; p.color = color
        val pad = sw * 1.8f
        c.drawRoundRect(pad, pad, pad + (bodyW - pad * 2) * level.coerceIn(0.08f, 1f), height - pad, r * 0.6f, r * 0.6f, p)
        p.color = 0x80FFFFFF.toInt()
        c.drawRoundRect(bodyW + sw * 0.5f, height * 0.33f, width.toFloat(), height * 0.67f, sw, sw, p)
    }
}
