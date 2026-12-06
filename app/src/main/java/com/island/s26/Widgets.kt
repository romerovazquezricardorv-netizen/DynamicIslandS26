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
            val amp = if (!playing) 0.1f
                      else 0.25f + 0.75f * abs(sin(t * speeds[i] + i * 1.7f)) * (0.6f + 0.4f * abs(sin(t * 1.3f + i)))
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

/** Icono de batería dibujado. Con [animateFill] se llena desde 0 con un brillo que la recorre (al cargar). */
class BatteryView(ctx: Context) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    var level = 1f
    var color = Col.GREEN
    private var shown = 1f
    private var shine = -1f

    fun animateFill() {
        android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 1400
            interpolator = android.view.animation.PathInterpolator(0.25f, 0f, 0.1f, 1f)
            addUpdateListener {
                val f = it.animatedValue as Float
                shown = (f / 0.7f).coerceAtMost(1f)
                shine = if (f > 0.55f) (f - 0.55f) / 0.45f else -1f
                invalidate()
            }
            start()
        }
        shown = 0f
    }

    override fun onDraw(c: Canvas) {
        val bodyW = width * 0.9f
        val r = height * 0.28f
        val sw = height * 0.1f
        p.style = Paint.Style.STROKE; p.strokeWidth = sw; p.color = 0x80FFFFFF.toInt()
        c.drawRoundRect(sw / 2, sw / 2, bodyW - sw / 2, height - sw / 2, r, r, p)
        p.style = Paint.Style.FILL; p.color = color
        val pad = sw * 1.8f
        val fillR = pad + (bodyW - pad * 2) * (level * shown).coerceIn(0.08f, 1f)
        c.drawRoundRect(pad, pad, fillR, height - pad, r * 0.6f, r * 0.6f, p)
        if (shine in 0f..1f) {
            // Brillo que recorre la carga.
            val x = pad + (fillR - pad) * shine
            val w = height * 0.9f
            p.shader = android.graphics.LinearGradient(x - w, 0f, x + w, 0f, intArrayOf(0x00FFFFFF, 0x99FFFFFF.toInt(), 0x00FFFFFF), null, android.graphics.Shader.TileMode.CLAMP)
            c.drawRoundRect(pad, pad, fillR, height - pad, r * 0.6f, r * 0.6f, p)
            p.shader = null
        }
        p.color = 0x80FFFFFF.toInt()
        c.drawRoundRect(bodyW + sw * 0.5f, height * 0.33f, width.toFloat(), height * 0.67f, sw, sw, p)
    }
}

/** Anillo de progreso (descargas). */
class RingView(ctx: Context) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    var color = Col.BLUE
    var fraction = 0f
        set(v) { field = v.coerceIn(0f, 1f); invalidate() }
    override fun onDraw(c: Canvas) {
        val sw = minOf(width, height) * 0.16f
        p.strokeWidth = sw
        val r = minOf(width, height) / 2f - sw
        val cx = width / 2f; val cy = height / 2f
        p.color = 0x33FFFFFF
        c.drawCircle(cx, cy, r, p)
        p.color = color
        c.drawArc(cx - r, cy - r, cx + r, cy + r, -90f, 360f * fraction, false, p)
    }
}



/**
 * Control de la linterna dentro de la isla (como el de iPhone y el brillo de Samsung):
 * linterna abajo, haz de luz que se abre y brilla más según la intensidad, y un arco de
 * puntos con el nivel. Arrastra arriba/abajo para subir o bajar el brillo; toca para apagar.
 */
class TorchView(ctx: Context) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val d = resources.displayMetrics.density
    /** Nivel pedido (0..1) y el que se dibuja, que lo sigue con suavidad. */
    var target = 1f
        private set
    private var shown = 0f
    var on = true
        set(v) { field = v; kick() }
    var steps = 10
    var onLevel: (Float) -> Unit = {}
    var onToggle: () -> Unit = {}
    var onTouch: () -> Unit = {}
    private var downY = 0f
    private var downLevel = 0f
    private var moved = false
    private var lastStep = -1

    fun setLevel(f: Float) { target = f.coerceIn(0f, 1f); kick() }

    private var anim: android.animation.ValueAnimator? = null
    private fun kick() {
        val to = if (on) target else 0f
        anim?.cancel()
        anim = android.animation.ValueAnimator.ofFloat(shown, to).apply {
            duration = 320; interpolator = android.view.animation.PathInterpolator(0.2f, 0.9f, 0.3f, 1f)
            addUpdateListener { shown = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); shown = 0f; kick() }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        val cx = w / 2f
        val headY = h * 0.60f            // boca de la linterna
        val f = shown
        // Haz de luz: un cono que se abre y se ilumina con el nivel.
        if (f > 0.01f) {
            val reach = h * (0.30f + 0.28f * f)
            val spread = w * (0.16f + 0.30f * f)
            val path = android.graphics.Path().apply {
                moveTo(cx - w * 0.07f, headY)
                lineTo(cx - spread, headY - reach)
                quadTo(cx, headY - reach - h * 0.10f, cx + spread, headY - reach)
                lineTo(cx + w * 0.07f, headY)
                close()
            }
            p.style = Paint.Style.FILL
            p.shader = android.graphics.RadialGradient(cx, headY, reach * 1.05f,
                intArrayOf(Color.argb((235 * f).toInt().coerceAtLeast(40), 255, 255, 255), Color.argb((150 * f).toInt(), 0xC9, 0xB6, 0xFF), 0x00B9A6FF),
                floatArrayOf(0f, 0.45f, 1f), android.graphics.Shader.TileMode.CLAMP)
            c.drawPath(path, p)
            // Resplandor en la boca de la linterna.
            p.shader = android.graphics.RadialGradient(cx, headY, w * 0.32f,
                intArrayOf(Color.argb((200 * f).toInt(), 255, 255, 255), 0x00FFFFFF), null, android.graphics.Shader.TileMode.CLAMP)
            c.drawCircle(cx, headY, w * 0.32f, p)
            p.shader = null
        }
        // Arco de puntos: el nivel de brillo.
        val n = steps.coerceIn(2, 14)
        val arcR = w * 0.40f
        val arcCy = headY + arcR * 0.10f - h * 0.02f
        val lit = (target * n + 0.001f).toInt()
        for (i in 0 until n) {
            val a = Math.toRadians((205.0 + 130.0 * i / (n - 1)))
            val x = cx + arcR * kotlin.math.cos(a).toFloat()
            val y = arcCy - h * 0.20f + arcR * 0.55f * kotlin.math.sin(a).toFloat()
            val isLit = on && i < lit
            p.color = if (isLit) Color.WHITE else 0x40FFFFFF
            c.drawCircle(x, y, if (isLit) 2.2f * d else 1.6f * d, p)
        }
        // Linterna: cabeza y mango.
        val bodyW = w * 0.13f
        p.color = if (on) Color.WHITE else 0xFF8E8E93.toInt()
        val head = android.graphics.Path().apply {
            moveTo(cx - bodyW * 0.95f, headY)
            lineTo(cx + bodyW * 0.95f, headY)
            lineTo(cx + bodyW * 0.55f, headY + h * 0.09f)
            lineTo(cx - bodyW * 0.55f, headY + h * 0.09f)
            close()
        }
        c.drawPath(head, p)
        c.drawRoundRect(cx - bodyW * 0.55f, headY + h * 0.10f, cx + bodyW * 0.55f, headY + h * 0.33f, bodyW * 0.25f, bodyW * 0.25f, p)
        // Botón del mango.
        p.color = if (on) Col.PURPLE else 0xFF3A3A3C.toInt()
        c.drawCircle(cx, headY + h * 0.17f, bodyW * 0.18f, p)
    }

    @android.annotation.SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                downY = e.y; downLevel = if (on) target else 0f; moved = false
                lastStep = (target * steps).toInt()
            }
            MotionEvent.ACTION_MOVE -> {
                val dy = downY - e.y
                if (!moved && kotlin.math.abs(dy) > 6 * d) moved = true
                if (moved) {
                    val f = (downLevel + dy / (height * 0.75f)).coerceIn(0f, 1f)
                    val step = Math.round(f * steps)
                    target = f
                    if (!on && f > 0.02f) on = true
                    if (step != lastStep) {
                        lastStep = step
                        performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
                        onLevel(f)
                    }
                    kick(); onTouch()
                }
            }
            MotionEvent.ACTION_UP -> {
                if (!moved) onToggle() else onLevel(target)
                onTouch()
            }
        }
        return true
    }
}
