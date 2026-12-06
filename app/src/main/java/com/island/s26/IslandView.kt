package com.island.s26

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.RectF
import android.view.GestureDetector
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin

/** Gestos comunes: toque, pulsación larga y deslizar hacia arriba. */
private fun gestures(
    v: View, tap: () -> Unit, long: () -> Unit, swipeUp: () -> Unit,
    /** Si devuelve true, se espera un posible doble toque antes de contar el toque simple. */
    wantsDouble: () -> Boolean = { false }, double: () -> Unit = {},
) =
    GestureDetector(v.context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent) = true
        override fun onSingleTapUp(e: MotionEvent): Boolean { if (!wantsDouble()) tap(); return true }
        override fun onSingleTapConfirmed(e: MotionEvent): Boolean { if (wantsDouble()) tap(); return true }
        override fun onDoubleTap(e: MotionEvent): Boolean { if (wantsDouble()) { tick(v.context); double() }; return true }
        override fun onLongPress(e: MotionEvent) {
            tick(v.context)
            long()
        }
        override fun onFling(e1: MotionEvent?, e2: MotionEvent, vx: Float, vy: Float): Boolean {
            if (vy < -500 && abs(vy) > abs(vx)) { swipeUp(); return true }
            return false
        }
    })

/** Vibración breve y seca (solo al mantener pulsada la isla). */
private fun tick(ctx: Context) {
    runCatching {
        val vib = if (android.os.Build.VERSION.SDK_INT >= 31)
            (ctx.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as android.os.VibratorManager).defaultVibrator
        else @Suppress("DEPRECATION") (ctx.getSystemService(Context.VIBRATOR_SERVICE) as android.os.Vibrator)
        vib.vibrate(android.os.VibrationEffect.createPredefined(android.os.VibrationEffect.EFFECT_CLICK))
    }
}

/** Curva suave tipo iOS para fundidos. */
private val EASE = PathInterpolator(0.2f, 0f, 0f, 1f)

/**
 * La píldora negra.
 *
 * La ventana no cambia de tamaño en cada fotograma: la píldora se recorta (outline)
 * dentro de la vista, así la animación va fluida. Ancho y alto se mueven con UN solo
 * muelle, para que la forma no se deforme.
 */
@SuppressLint("ViewConstructor")
class IslandView(ctx: Context) : FrameLayout(ctx) {
    var tapAction: () -> Unit = {}
    var longAction: () -> Unit = {}
    var swipeUpAction: () -> Unit = {}
    var outsideAction: () -> Unit = {}
    /** Doble toque (solo cuando wantsDouble() es true, p. ej. con la isla en reposo). */
    var wantsDouble: () -> Boolean = { false }
    var doubleAction: () -> Unit = {}
    /** Deslizar a los lados: +1 = siguiente (dedo a la izquierda), -1 = anterior. Devuelve si cambió algo. */
    var swipeHAction: (Int) -> Boolean = { false }
    var onTargetRect: (RectF) -> Unit = {}

    private val maxRadius = ctx.dp(40).toFloat()
    private var w0 = 0f; private var h0 = 0f
    private var w1 = 0f; private var h1 = 0f
    private var curW = 0f; private var curH = 0f
    private var bump = 0f
    private var bumpAnim: ValueAnimator? = null
    private val spring = Spring { p ->
        curW = w0 + (w1 - w0) * p
        curH = h0 + (h1 - h0) * p
        refresh()
    }
    private var contentView: View? = null
    private var shownAlpha = 1f
    private var outlined = false
    private var initialized = false
    private val rect = RectF()
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; color = 0xDDFFFFFF.toInt(); strokeWidth = ctx.dp(1.5f).toFloat()
    }
    private val gd = gestures(this, { tapAction() }, { longAction() }, { swipeUpAction() }, { wantsDouble() }, { doubleAction() })

    init {
        setBackgroundColor(Color.BLACK)
        clipToOutline = true
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(v: View, o: Outline) {
                computeRect()
                o.setRoundRect(rect.left.roundToInt(), rect.top.roundToInt(), rect.right.roundToInt(), rect.bottom.roundToInt(), radius())
            }
        }
        spring.precision = 0.001f
        setWillNotDraw(false)
    }

    /** Borde derecho de la píldora y su alto, en coordenadas de la ventana (para el efecto gota). */
    fun pillRight(): Float = translationX + (width + drawW()) / 2f
    fun pillHeight(): Float = drawH()

    private fun drawW() = curW * (1f + 0.10f * bump)
    private fun drawH() = curH * (1f + 0.24f * bump)
    private fun radius() = if (notch) minOf(drawH() * 0.42f, maxRadius) else minOf(drawH() / 2f, maxRadius)

    /**
     * Isla vieja (muesca del iPhone 14): pegada al borde de arriba, esquinas de abajo
     * redondeadas y las "orejitas" curvas que la unen a la pantalla.
     */
    var notch = false
        set(v) {
            if (field == v) return
            field = v
            clipToOutline = !v
            if (v) background = null else setBackgroundColor(Color.BLACK)
            contentView?.let { relayout(it) }
            refresh()
        }
    private val notchPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK }
    private val notchPath = android.graphics.Path()
    private val bodyPath = android.graphics.Path()

    private fun buildNotch() {
        computeRect()
        val l = rect.left; val r = rect.right; val b = rect.bottom
        val rb = radius().coerceAtMost(rect.width() / 2f)
        val ear = minOf(context.dp(7).toFloat(), rect.height() / 2f)
        bodyPath.reset()
        bodyPath.moveTo(l, -1f)
        bodyPath.lineTo(r, -1f)
        bodyPath.lineTo(r, b - rb)
        bodyPath.arcTo(r - 2 * rb, b - 2 * rb, r, b, 0f, 90f, false)
        bodyPath.lineTo(l + rb, b)
        bodyPath.arcTo(l, b - 2 * rb, l + 2 * rb, b, 90f, 90f, false)
        bodyPath.close()
        notchPath.reset()
        notchPath.moveTo(l - ear, 0f)
        notchPath.quadTo(l, 0f, l, ear)
        notchPath.lineTo(l, b - rb)
        notchPath.arcTo(l, b - 2 * rb, l + 2 * rb, b, 180f, -90f, false)
        notchPath.lineTo(r - rb, b)
        notchPath.arcTo(r - 2 * rb, b - 2 * rb, r, b, 90f, -90f, false)
        notchPath.lineTo(r, ear)
        notchPath.quadTo(r, 0f, r + ear, 0f)
        notchPath.close()
    }

    /** Alto de referencia: las píldoras más bajas que esto se centran verticalmente (sobre la cámara). */
    var baseH = 0f
        set(v) { if (field != v) { field = v; refresh(); contentView?.let { relayout(it) } } }
    private fun topFor(h: Float) = if (notch) 0f else ((baseH - h) / 2f).coerceAtLeast(0f)

    private fun relayout(v: View) {
        val lp = v.layoutParams as? LayoutParams ?: return
        val t = topFor(lp.height.toFloat()).roundToInt()
        if (lp.topMargin != t) { lp.topMargin = t; v.layoutParams = lp }
    }

    private fun computeRect() {
        val dw = drawW()
        val dh = drawH()
        val l = (width - dw) / 2f
        val t = topFor(dh)
        rect.set(l, t, l + dw, t + dh)
    }

    /** Píldora actual en coordenadas de la ventana (para el efecto succión). */
    fun pillRect(): RectF { computeRect(); return RectF(rect).apply { offset(translationX, 0f) } }
    /** Píldora final (a la que va la animación), en coordenadas de la ventana. */
    fun targetPillRect(): RectF = targetRect().apply { offset(translationX, 0f) }

    private fun refresh() { invalidateOutline(); invalidate() }

    /** Rectángulo final de la píldora (para la ventana de toques), en coordenadas de esta vista. */
    private fun targetRect(): RectF {
        val sw = if (width > 0) width else resources.displayMetrics.widthPixels
        val l = (sw - w1) / 2f
        val t = topFor(h1)
        return RectF(l, t, l + w1, t + h1)
    }

    /** Velocidad de las animaciones (0,7 lenta · 1 normal · 1,35 rápida). */
    var speed = 1f

    private var pages = 0
    private var page = 0
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG)

    /** Puntitos de página cuando hay varias actividades (modo tarjetas). */
    fun setPages(n: Int, i: Int) {
        if (n == pages && i == page) return
        pages = n; page = i; invalidate()
    }

    fun show(c: Content, dir: Int = 0) {
        val first = !initialized
        initialized = true
        w0 = curW; h0 = curH
        w1 = c.w.toFloat(); h1 = c.h.toFloat()
        // Ritmo medido en el vídeo del iPhone: ~0,35 s, curva suave, sin rebote visible.
        val growing = w1 * h1 > w0 * h0
        spring.stiffness = (if (growing) 210f else 240f) * speed * speed
        spring.damping = if (growing) 0.88f else 0.96f
        onTargetRect(targetRect())
        if (first) {
            spring.snap(1f)
            swap(c, true, 0)
            return
        }
        // La ventana es fija y nunca se mueve: solo cambia el dibujo, así Android no mete
        // sus propias animaciones de ventana (eso era el "rebote" lateral).
        spring.snap(0f)
        spring.animateTo(1f)
        swap(c, false, dir)
    }

    private fun swap(c: Content, instant: Boolean, dir: Int) {
        val old = contentView
        if (old === c.view) return
        val shift = context.dp(70).toFloat()
        if (old != null) {
            old.animate().cancel()
            if (dir != 0) {
                // Tarjetas: la actual se va hacia atrás y al lado.
                old.animate().alpha(0f).scaleX(0.86f).scaleY(0.86f).translationX(-dir * shift).setStartDelay(0).setDuration(300)
                    .setInterpolator(EASE).withEndAction { removeView(old) }.start()
            } else {
                old.animate().alpha(0f).scaleX(0.97f).scaleY(0.97f).setStartDelay(0).setDuration(140)
                    .setInterpolator(LinearInterpolator()).withEndAction { removeView(old) }.start()
            }
        }
        val v = c.view
        (v.parent as? ViewGroup)?.removeView(v)
        addView(v, LayoutParams(c.w, c.h, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = topFor(c.h.toFloat()).roundToInt() })
        contentView = v
        if (instant) return
        v.alpha = 0f
        v.pivotX = c.w / 2f
        v.pivotY = if (c.h > context.dp(60)) 0f else c.h / 2f
        if (dir != 0) {
            // La nueva entra desde el lado del dedo.
            v.translationX = dir * shift
            v.scaleX = 0.94f; v.scaleY = 0.94f
            v.animate().alpha(1f).scaleX(1f).scaleY(1f).translationX(0f).setStartDelay(40).setDuration(420).setInterpolator(EASE).start()
        } else {
            v.translationX = 0f
            v.scaleX = 0.96f; v.scaleY = 0.96f
            v.animate().alpha(1f).scaleX(1f).scaleY(1f).setStartDelay(90).setDuration(340).setInterpolator(EASE).start()
        }
        // Como en iOS: el contenido entra desenfocado y se enfoca mientras la isla llega a su tamaño.
        if (android.os.Build.VERSION.SDK_INT >= 31) {
            ValueAnimator.ofFloat(14f, 0f).apply {
                startDelay = 90
                duration = 380
                interpolator = EASE
                addUpdateListener {
                    val r = it.animatedValue as Float
                    v.setRenderEffect(if (r < 0.6f) null else android.graphics.RenderEffect.createBlurEffect(r, r, android.graphics.Shader.TileMode.DECAL))
                }
                start()
            }
        }
    }

    /**
     * Efecto "succión": la isla se hincha y vuelve con un pequeño rebote,
     * como cuando una app entra o sale de ella en iPhone.
     */
    fun pulse(amount: Float, ms: Long = 900) {
        if (!initialized) return
        bumpAnim?.cancel()
        bumpAnim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = ms
            interpolator = LinearInterpolator()
            addUpdateListener {
                // Se hincha y vuelve con una sola curva suave, sin temblores.
                val t = it.animatedFraction
                val shape = sin(PI * t).toFloat().let { s -> s * s }
                bump = amount * 0.8f * shape
                refresh()
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(a: Animator) {
                    if (bumpAnim !== a) return
                    bumpAnim = null; bump = 0f; refresh()
                }
            })
            start()
        }
    }

    fun setShown(visible: Boolean) {
        val a = if (visible) 1f else 0f
        if (a == shownAlpha) return
        shownAlpha = a
        if (!outlined) animate().alpha(a).setDuration(220).setInterpolator(LinearInterpolator()).start()
    }

    /** Mientras ajustas tamaño/posición: borde blanco y semitransparente para alinearla con la cámara. */
    fun flashOutline() {
        outlined = true
        invalidate()
        animate().alpha(0.7f).setDuration(120).setInterpolator(LinearInterpolator()).start()
        removeCallbacks(unflash)
        postDelayed(unflash, 2000)
    }

    private val unflash = Runnable {
        outlined = false
        invalidate()
        animate().alpha(shownAlpha).setDuration(250).setInterpolator(LinearInterpolator()).start()
    }

    override fun dispatchDraw(canvas: Canvas) {
        if (notch) {
            buildNotch()
            if (rect.width() > 1f && alpha > 0f) canvas.drawPath(notchPath, notchPaint)
            canvas.save()
            canvas.clipPath(bodyPath)
            super.dispatchDraw(canvas)
            canvas.restore()
        } else super.dispatchDraw(canvas)
        if (pages > 1 && curH > context.dp(70)) {
            computeRect()
            val r = context.dp(2.5f).toFloat()
            val gap = context.dp(9).toFloat()
            val cy = rect.bottom - context.dp(7)
            var x = rect.centerX() - (pages - 1) * gap / 2f
            val a = ((curH - context.dp(70)) / context.dp(30)).coerceIn(0f, 1f)
            for (i in 0 until pages) {
                dot.color = Color.WHITE; dot.alpha = ((if (i == page) 230 else 90) * a).toInt()
                canvas.drawCircle(x, cy, r, dot); x += gap
            }
        }
        if (outlined) {
            computeRect()
            val i = stroke.strokeWidth / 2
            val r = radius() - i
            if (notch) { buildNotch(); canvas.drawPath(notchPath, stroke) }
            else canvas.drawRoundRect(rect.left + i, rect.top + i, rect.right - i, rect.bottom - i, r, r, stroke)
        }
    }

    private val slop = android.view.ViewConfiguration.get(ctx).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var dragging = false
    private var vt: android.view.VelocityTracker? = null

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_MOVE && !dragging) {
            val dx = ev.x - downX; val dy = ev.y - downY
            if (abs(dx) > slop * 1.5f && abs(dx) > abs(dy) * 1.4f) { dragging = true; return true }
        }
        return dragging
    }

    private fun dragTo(dx: Float) {
        // Sigue al dedo con resistencia, como una tarjeta.
        val v = contentView ?: return
        val damped = dx * 0.45f
        v.translationX = damped
        val k = (abs(damped) / width.coerceAtLeast(1)).coerceAtMost(0.3f)
        v.alpha = 1f - k * 1.2f
        v.scaleX = 1f - k * 0.25f; v.scaleY = v.scaleX
    }

    private fun endDrag(dx: Float) {
        dragging = false
        vt?.computeCurrentVelocity(1000)
        val vx = vt?.xVelocity ?: 0f
        vt?.recycle(); vt = null
        val go = abs(dx) > context.dp(36) || abs(vx) > 900f
        val dir = if ((if (abs(dx) > context.dp(10)) dx else vx) < 0) 1 else -1
        if (go && swipeHAction(dir)) return
        contentView?.animate()?.translationX(0f)?.alpha(1f)?.scaleX(1f)?.scaleY(1f)?.setStartDelay(0)?.setDuration(380)?.setInterpolator(EASE)?.start()
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_OUTSIDE) { outsideAction(); return true }
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
            computeRect()
            if (!rect.contains(ev.x, ev.y)) { outsideAction(); return true }
            downX = ev.x; downY = ev.y; dragging = false
            vt?.recycle(); vt = android.view.VelocityTracker.obtain()
            pivotX = width / 2f
            pivotY = rect.centerY()
            val s = if (curH < context.dp(60)) 0.95f else 0.985f
            animate().scaleX(s).scaleY(s).setDuration(180).setInterpolator(EASE).start()
        }
        if (ev.actionMasked == MotionEvent.ACTION_UP || ev.actionMasked == MotionEvent.ACTION_CANCEL) {
            animate().scaleX(1f).scaleY(1f).setDuration(320).setInterpolator(EASE).start()
        }
        vt?.addMovement(ev)
        return super.dispatchTouchEvent(ev)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(ev: MotionEvent): Boolean {
        val dx = ev.x - downX
        when (ev.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                if (!dragging && abs(dx) > slop * 1.5f && abs(dx) > abs(ev.y - downY) * 1.4f) {
                    dragging = true
                    gd.onTouchEvent(MotionEvent.obtain(ev).apply { action = MotionEvent.ACTION_CANCEL })
                }
                if (dragging) { dragTo(dx); return true }
            }
            MotionEvent.ACTION_UP -> if (dragging) { endDrag(dx); return true }
            MotionEvent.ACTION_CANCEL -> if (dragging) { vt?.clear(); endDrag(0f); return true }
        }
        return gd.onTouchEvent(ev)
    }
}

/** El circulito al lado de la isla cuando hay dos actividades a la vez (como en iPhone). */
@SuppressLint("ViewConstructor")
class BubbleView(ctx: Context) : FrameLayout(ctx) {
    var tapAction: () -> Unit = {}
    var longAction: () -> Unit = {}
    private var cur: View? = null
    private val gd = gestures(this, { tapAction() }, { longAction() }, {})

    init {
        background = circleBg(Color.BLACK)
        ovalClip()
        alpha = 0f
    }

    /** Cambia el icono. La entrada/salida (efecto gota) la anima el servicio. */
    fun show(v: View?) {
        if (v == null) return
        cur?.let { removeView(it) }
        cur = v
        v.alpha = 0f
        addView(v, LayoutParams(-1, -1))
        v.animate().alpha(1f).setStartDelay(120).setDuration(260).setInterpolator(EASE).start()
    }

    fun clear() { cur?.let { removeView(it) }; cur = null }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(ev: MotionEvent): Boolean = gd.onTouchEvent(ev)
}

/**
 * Efecto "gota" (metaball) entre la isla y la burbuja: mientras están cerca, un cuello negro
 * las une y se estira hasta romperse, como en iPhone.
 */
@SuppressLint("ViewConstructor")
class GooView(ctx: Context, private val island: IslandView, private val bubble: BubbleView) : View(ctx) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK }
    private val path = android.graphics.Path()
    private var until = 0L

    /** Redibuja durante un rato (mientras dura la animación). */
    fun kick(ms: Long) {
        until = maxOf(until, android.os.SystemClock.uptimeMillis() + ms)
        postInvalidateOnAnimation()
    }

    override fun onDraw(c: Canvas) {
        if (android.os.SystemClock.uptimeMillis() < until) postInvalidateOnAnimation()
        if (bubble.alpha < 0.01f || bubble.visibility != VISIBLE) return
        val r = bubble.width / 2f
        if (r <= 0f || island.pillHeight() > r * 2.6f) return
        val x0 = island.pillRight()
        val cx = bubble.translationX + r
        val cy = bubble.translationY + r
        val gap = (cx - r) - x0
        // El cuello se rompe ANTES de llegar a la separación final (9dp), así en reposo
        // la burbuja queda totalmente suelta, como en iPhone.
        val reach = context.dp(7).toFloat()
        if (gap >= reach) return
        // Grosor del cuello: grueso cuando están pegadas, se adelgaza hasta romperse.
        val k = 1f - (gap.coerceAtLeast(0f) / reach)
        val t = k * k * k * r * 1.5f
        if (t < 1f) return
        val mid = (x0 + cx - r) / 2f
        path.reset()
        path.moveTo(x0 - r * 0.6f, cy - r * 0.8f)
        path.quadTo(mid, cy - t / 2f, cx, cy - r * 0.95f)
        path.lineTo(cx, cy + r * 0.95f)
        path.quadTo(mid, cy + t / 2f, x0 - r * 0.6f, cy + r * 0.8f)
        path.close()
        c.drawPath(path, paint)
    }
}

/**
 * "Destello de fusión" (al cerrar o abrir una app con actividad):
 * la isla se ilumina por dentro con un brillo rápido y una onda de luz del color de la
 * actividad sale de su borde y se disuelve, mientras la píldora se hincha un poco y vuelve.
 */
@SuppressLint("ViewConstructor")
class GhostView(ctx: Context, private val island: IslandView) : View(ctx) {
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val r = RectF()
    private var color = Color.WHITE
    private var absorb = true
    private var p = 0f
    private var anim: ValueAnimator? = null

    private var type = 0
    private var reachDp = 26f

    /** [type]: 0 brillo + onda, 1 solo onda, 2 solo brillo, 3 solo pulso. [reach]: alcance de la onda en dp. */
    fun run(color: Int, absorb: Boolean, type: Int = 0, reach: Int = 26) {
        anim?.cancel()
        this.color = color
        this.absorb = absorb
        this.type = type
        this.reachDp = reach.toFloat()
        visibility = VISIBLE
        island.pulse((if (absorb) 0.42f else 0.28f) * (if (type == 3) 1.3f else 1f), 560)
        if (type == 3) { visibility = GONE; return }
        anim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 720
            interpolator = LinearInterpolator()
            addUpdateListener { p = it.animatedValue as Float; invalidate() }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(a: Animator) { if (anim === a) visibility = GONE }
            })
            start()
        }
    }

    private val out = PathInterpolator(0.1f, 0.6f, 0.2f, 1f)

    override fun onDraw(c: Canvas) {
        val pill = island.pillRect()
        val dp = context.resources.displayMetrics.density
        // Brillo interior (destello): sube rapidísimo y se apaga suave.
        val flash = if (type == 1) 0f else if (p < 0.08f) p / 0.08f else (1f - (p - 0.08f) / 0.5f).coerceIn(0f, 1f)
        if (flash > 0f) {
            val rad = pill.height() / 2f
            fill.shader = android.graphics.RadialGradient(
                pill.centerX(), pill.centerY(), maxOf(pill.width(), 1f) * 0.6f,
                intArrayOf(withAlpha(Color.WHITE, 0.55f * flash), withAlpha(color, 0.35f * flash), withAlpha(color, 0f)),
                floatArrayOf(0f, 0.45f, 1f), android.graphics.Shader.TileMode.CLAMP,
            )
            c.drawRoundRect(pill, rad, rad, fill)
        }
        // Onda de luz: al absorber sale hacia fuera; al abrir la app, entra hacia la isla.
        val t = out.getInterpolation(p)
        if (type == 2) return
        val travel = reachDp * dp
        val fade = (1f - p).let { it * it }
        for (k in 0 until 5) {
            val o = if (absorb) travel * t + k * 2.2f * dp else travel * (1f - t) + k * 2.2f * dp
            r.set(pill.left - o, pill.top - o * 0.8f, pill.right + o, pill.bottom + o * 0.8f)
            ring.strokeWidth = (3.2f - k * 0.5f) * dp
            ring.color = withAlpha(if (k == 0) blendWhite(color) else color, fade * (0.85f - k * 0.16f))
            val rad = r.height() / 2f
            c.drawRoundRect(r, rad, rad, ring)
        }
    }

    private fun withAlpha(c: Int, a: Float) = (c and 0x00FFFFFF) or ((255 * a.coerceIn(0f, 1f)).toInt() shl 24)
    private fun blendWhite(c: Int): Int {
        fun ch(s: Int) = (((c shr s) and 0xFF) + (255 - ((c shr s) and 0xFF)) / 2) shl s
        return ch(16) or ch(8) or ch(0) or (0xFF shl 24)
    }
}

/**
 * Notificación discreta debajo de la cámara (sin tapar con la isla).
 * Estilo 1 = pastilla oscura pequeña · 2 = solo texto con sombra.
 */
@SuppressLint("ViewConstructor")
class BannerView(ctx: Context) : FrameLayout(ctx) {
    var tapAction: () -> Unit = {}
    var dismissAction: () -> Unit = {}
    var longAction: () -> Unit = {}
    var onShown: () -> Unit = {}
    var showing = false
        private set
    private val gd = gestures(this, { tapAction() }, { longAction() }, { dismissAction() })

    init { alpha = 0f; visibility = GONE; clipToPadding = false }

    /** Dónde está la isla respecto al aviso (para salir de ella y volver a ella). */
    private var fromDy = 0f
    private var fromW = 0f
    private var fromH = 0f
    private var anim: android.animation.ValueAnimator? = null
    private var restY = 0f
    private var pending: (() -> Unit)? = null

    /**
     * Sale de la isla: empieza con su forma (estrecho, negro, a la altura de la cámara),
     * baja flotando y se estira hasta el aviso alargado. Si ya hay uno, el anterior
     * vuelve a la isla y sale el nuevo.
     */
    fun show(a: Alert.Notif, style: Int, textSp: Float, bgAlpha: Int, islandDy: Float, islandW: Float, islandH: Float) {
        fromDy = islandDy; fromW = islandW; fromH = islandH
        if (showing) {
            pending = { build(a, style, textSp, bgAlpha) }
            retract(fast = true)
            return
        }
        build(a, style, textSp, bgAlpha)
    }

    private fun build(a: Alert.Notif, style: Int, textSp: Float, bgAlpha: Int) {
        removeAllViews()
        val d = context.resources.displayMetrics.density
        val iconSize = (textSp * 2.6f * d).toInt()
        val row = context.row().apply { setPadding((9 * d).toInt(), (8 * d).toInt(), (14 * d).toInt(), (8 * d).toInt()) }
        val icon = android.widget.ImageView(context).apply {
            setImageDrawable(a.icon); scaleType = android.widget.ImageView.ScaleType.CENTER_CROP; ovalClip()
        }
        row.addView(icon, android.widget.LinearLayout.LayoutParams(iconSize, iconSize).apply { marginEnd = (10 * d).toInt() })
        val col = context.column()
        val shadow = style == 2
        fun txt(t: String, sp: Float, bold: Boolean, color: Int) = context.label(sp, color, bold).apply {
            text = t; if (shadow) setShadowLayer(4 * d, 0f, 1 * d, 0xCC000000.toInt())
        }
        val head = context.row()
        head.addView(txt(a.title, textSp + 0.5f, true, Color.WHITE), android.widget.LinearLayout.LayoutParams(0, -2, 1f))
        head.addView(txt(a.app, textSp - 1.5f, false, if (shadow) Color.WHITE else Col.GRAY).apply { maxLines = 1 },
            android.widget.LinearLayout.LayoutParams(-2, -2).apply { marginStart = (8 * d).toInt() })
        col.addView(head)
        if (a.text.isNotBlank()) col.addView(txt(a.text, textSp, false, if (shadow) Color.WHITE else 0xFFD1D1D6.toInt()))
        row.addView(col, android.widget.LinearLayout.LayoutParams(0, -2, 1f))
        background = if (style == 2) null else roundBg(Color.argb(bgAlpha * 255 / 100, 0, 0, 0), 22 * d)
        addView(row, LayoutParams(-1, -2))
        showing = true
        visibility = VISIBLE
        alpha = 0f
        // Se mide primero para saber de qué tamaño parte desde la isla.
        post {
            onShown()
            restY = translationY
            pivotX = width / 2f; pivotY = 0f
            val sx0 = (fromW / width.coerceAtLeast(1)).coerceIn(0.15f, 1f)
            val sy0 = (fromH / height.coerceAtLeast(1)).coerceIn(0.15f, 1f)
            val dy0 = fromDy - fromH / 2f
            row.alpha = 0f
            anim?.cancel()
            anim = android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 560
                interpolator = PathInterpolator(0.22f, 1f, 0.36f, 1f)
                addUpdateListener {
                    val t = it.animatedValue as Float
                    scaleX = sx0 + (1f - sx0) * t
                    scaleY = sy0 + (1f - sy0) * t
                    translationY = restY + dy0 * (1f - t)
                    alpha = (t * 4f).coerceAtMost(1f)
                    row.alpha = ((t - 0.35f) / 0.5f).coerceIn(0f, 1f)
                }
                start()
            }
            // Flota suavemente bajo la isla mientras se ve.
            postDelayed(floatLoop, 600)
        }
    }

    private val floatLoop = object : Runnable {
        override fun run() {
            if (!showing || anim?.isRunning == true) return
            val d = context.resources.displayMetrics.density
            animate().translationY(restY + 1.5f * d).setDuration(1400).setInterpolator(EASE).withEndAction {
                if (showing) animate().translationY(restY).setDuration(1400).setInterpolator(EASE).withEndAction { postDelayed(this, 0) }.start()
            }.start()
        }
    }

    fun hide() {
        if (!showing) return
        pending = null
        retract(fast = false)
    }

    /** Vuelve a la isla: se encoge hacia arriba con su forma y se funde dentro. */
    private fun retract(fast: Boolean) {
        showing = false
        removeCallbacks(floatLoop)
        animate().cancel()
        anim?.cancel()
        val row = if (childCount > 0) getChildAt(0) else null
        val sx1 = (fromW / width.coerceAtLeast(1)).coerceIn(0.15f, 1f)
        val sy1 = (fromH / height.coerceAtLeast(1)).coerceIn(0.15f, 1f)
        val dy1 = fromDy - fromH / 2f
        val y0 = translationY; val sx0 = scaleX; val sy0 = scaleY
        anim = android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
            duration = if (fast) 240 else 380
            interpolator = PathInterpolator(0.5f, 0f, 0.75f, 0.6f)
            addUpdateListener {
                val t = it.animatedValue as Float
                scaleX = sx0 + (sx1 - sx0) * t
                scaleY = sy0 + (sy1 - sy0) * t
                translationY = y0 + (restY + dy1 - y0) * t
                row?.alpha = (1f - t * 2.2f).coerceAtLeast(0f)
                alpha = if (t > 0.75f) (1f - t) / 0.25f else 1f
            }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(an: android.animation.Animator) {
                    if (anim !== an) return
                    translationY = restY; scaleX = 1f; scaleY = 1f
                    removeAllViews()
                    val next = pending; pending = null
                    if (next != null) next() else visibility = GONE
                }
            })
            start()
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(ev: MotionEvent): Boolean = gd.onTouchEvent(ev)
}
