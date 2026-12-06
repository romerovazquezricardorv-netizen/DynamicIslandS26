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
                      else if (AudioViz.active) 0.14f + 0.86f * AudioViz.levels[i]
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
 * Candado como Face ID. Al encender la pantalla ya empieza la transición: el arco se
 * despega un poco y "respira" con un halo blanco (esperando la huella o la cara). Al
 * reconocerte, sigue desde ese punto sin cortes: sube, gira y se pone verde.
 */
class LockView(ctx: Context) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    var opened = false
        private set
    /** Cuánto se ha despegado el arco (0..1). */
    private var lift = 0f
    /** Giro del arco y paso a verde (0..1). */
    private var turn = 0f
    private var glow = 0f
    private var halo = 0f
    var color = Color.WHITE
    private var waiting: android.animation.Animator? = null

    private fun anim(from: Float, to: Float, ms: Long, interp: android.animation.TimeInterpolator, f: (Float) -> Unit) =
        android.animation.ValueAnimator.ofFloat(from, to).apply {
            duration = ms; interpolator = interp
            addUpdateListener { f(it.animatedValue as Float); invalidate() }
        }

    /** Pantalla encendida y aún bloqueada: el candado empieza a abrirse y espera. */
    fun anticipate() {
        if (opened || waiting != null) return
        val ease = android.view.animation.PathInterpolator(0.3f, 0f, 0.2f, 1f)
        val start = anim(lift, 0.28f, 420, ease) { lift = it; halo = it / 0.28f * 0.55f }
        val breathe = anim(0.28f, 0.18f, 900, android.view.animation.PathInterpolator(0.45f, 0f, 0.55f, 1f)) {
            lift = it; halo = 0.3f + (it - 0.18f) / 0.1f * 0.25f
        }.apply { repeatMode = android.animation.ValueAnimator.REVERSE; repeatCount = android.animation.ValueAnimator.INFINITE }
        waiting = android.animation.AnimatorSet().apply { playSequentially(start, breathe); start() }
    }

    /** Pantalla apagada: vuelve a cerrado. */
    fun relax() {
        waiting?.cancel(); waiting = null
        if (opened) return
        lift = 0f; halo = 0f; invalidate()
    }

    fun play() {
        if (opened) return
        opened = true
        waiting?.cancel(); waiting = null
        val from = lift; val h0 = halo
        anim(0f, 1f, 460, android.view.animation.PathInterpolator(0.2f, 0.8f, 0.2f, 1f)) { f ->
            lift = from + (1f - from) * f
            turn = f
            halo = h0 * (1f - f)
            glow = if (f < 0.45f) f / 0.45f else (1f - f) / 0.55f
        }.start()
    }

    override fun onDetachedFromWindow() { waiting?.cancel(); waiting = null; super.onDetachedFromWindow() }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        val bw = w * 0.62f; val bh = h * 0.42f
        val bl = (w - bw) / 2; val bt = h * 0.5f
        p.style = Paint.Style.FILL
        // Halo blanco suave mientras espera la huella o la cara.
        if (halo > 0.01f) {
            p.shader = android.graphics.RadialGradient(w / 2, h * 0.55f, w * 0.62f, intArrayOf(Color.argb((halo * 70).toInt(), 255, 255, 255), 0x00FFFFFF), null, android.graphics.Shader.TileMode.CLAMP)
            c.drawCircle(w / 2, h * 0.55f, w * 0.62f, p)
            p.shader = null
        }
        // Destello verde al abrirse.
        if (glow > 0f) {
            p.shader = android.graphics.RadialGradient(w / 2, h * 0.6f, w * 0.6f, intArrayOf(Color.argb((glow * 150).toInt(), 0x34, 0xC7, 0x59), 0x0034C759), null, android.graphics.Shader.TileMode.CLAMP)
            c.drawCircle(w / 2, h * 0.6f, w * 0.6f, p)
            p.shader = null
        }
        val col = blendTo(color, Col.GREEN, turn)
        // Cuerpo.
        p.color = col
        c.drawRoundRect(bl, bt, bl + bw, bt + bh, bh * 0.22f, bh * 0.22f, p)
        // Arco: se despega, sube y gira desde la izquierda.
        p.style = Paint.Style.STROKE; p.strokeWidth = w * 0.1f; p.strokeCap = Paint.Cap.ROUND
        val aw = bw * 0.62f
        c.save()
        c.translate(0f, -h * 0.12f * lift)
        c.rotate(-28f * turn, bl + bw / 2 - aw / 2, bt)
        val top = bt - h * 0.32f
        c.drawArc(w / 2 - aw / 2, top, w / 2 + aw / 2, top + aw, 180f, 180f, false, p)
        c.drawLine(w / 2 - aw / 2, top + aw / 2, w / 2 - aw / 2, bt, p)
        c.drawLine(w / 2 + aw / 2, top + aw / 2, w / 2 + aw / 2, bt - h * 0.06f * turn, p)
        c.restore()
    }

    private fun blendTo(a: Int, b: Int, t: Float): Int {
        fun ch(s: Int) = ((((a shr s) and 0xFF) + ((((b shr s) and 0xFF) - ((a shr s) and 0xFF)) * t)).toInt() and 0xFF) shl s
        return (0xFF shl 24) or ch(16) or ch(8) or ch(0)
    }
}

/**
 * Ecualizador real: escucha la salida de audio (no graba nada) y calcula 5 bandas.
 * Necesita el permiso de micrófono; si no lo hay, la onda sigue siendo la animada.
 */
object AudioViz {
    val levels = FloatArray(5)
    @Volatile var active = false
        private set
    private var viz: android.media.audiofx.Visualizer? = null
    private val peak = FloatArray(5) { 1f }

    fun start() {
        if (viz != null) return
        runCatching {
            val v = android.media.audiofx.Visualizer(0)
            v.enabled = false
            v.captureSize = android.media.audiofx.Visualizer.getCaptureSizeRange()[1].coerceAtMost(512)
            v.setDataCaptureListener(object : android.media.audiofx.Visualizer.OnDataCaptureListener {
                override fun onWaveFormDataCapture(v: android.media.audiofx.Visualizer?, w: ByteArray?, rate: Int) = Unit
                override fun onFftDataCapture(v: android.media.audiofx.Visualizer?, fft: ByteArray?, rate: Int) { if (fft != null) feed(fft) }
            }, android.media.audiofx.Visualizer.getMaxCaptureRate() / 2, false, true)
            v.enabled = true
            viz = v
            active = true
        }.onFailure { stop() }
    }

    fun stop() {
        active = false
        runCatching { viz?.enabled = false; viz?.release() }
        viz = null
        levels.fill(0f)
    }

    private val edges = intArrayOf(1, 3, 6, 12, 24, 48)

    private fun feed(fft: ByteArray) {
        val n = fft.size / 2
        for (b in 0 until 5) {
            var sum = 0f; var cnt = 0
            for (k in edges[b] until minOf(edges[b + 1], n)) {
                val re = fft[2 * k].toFloat(); val im = fft[2 * k + 1].toFloat()
                sum += kotlin.math.sqrt(re * re + im * im); cnt++
            }
            val m = if (cnt > 0) sum / cnt else 0f
            peak[b] = maxOf(m, peak[b] * 0.995f, 4f)
            val target = (m / peak[b]).coerceIn(0f, 1f)
            levels[b] = if (target > levels[b]) target else levels[b] * 0.82f + target * 0.18f
        }
    }
}
