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
private fun gestures(v: View, tap: () -> Unit, long: () -> Unit, swipeUp: () -> Unit) =
    GestureDetector(v.context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent) = true
        override fun onSingleTapUp(e: MotionEvent): Boolean { tap(); return true }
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
    private val gd = gestures(this, { tapAction() }, { longAction() }, { swipeUpAction() })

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
    }

    /** Borde derecho de la píldora y su alto, en coordenadas de la ventana (para el efecto gota). */
    fun pillRight(): Float = translationX + (width + drawW()) / 2f
    fun pillHeight(): Float = drawH()

    private fun drawW() = curW * (1f + 0.10f * bump)
    private fun drawH() = curH * (1f + 0.24f * bump)
    private fun radius() = minOf(drawH() / 2f, maxRadius)

    /** Alto de referencia: las píldoras más bajas que esto se centran verticalmente (sobre la cámara). */
    var baseH = 0f
        set(v) { if (field != v) { field = v; refresh(); contentView?.let { relayout(it) } } }
    private fun topFor(h: Float) = ((baseH - h) / 2f).coerceAtLeast(0f)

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
        spring.stiffness = if (growing) 210f else 240f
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
    fun pulse(amount: Float) {
        if (!initialized) return
        bumpAnim?.cancel()
        bumpAnim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 900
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
        super.dispatchDraw(canvas)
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
            canvas.drawRoundRect(rect.left + i, rect.top + i, rect.right - i, rect.bottom - i, r, r, stroke)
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
 * Efecto "succión" con fusión tipo gota (metaball), como en iPhone:
 *  - Al cerrar una app con actividad: una mancha negra con su icono sube, se une a la isla con
 *    un cuello líquido y es absorbida por ella. Nada se desvanece: termina fundida con la píldora.
 *  - Al abrirla: una gota se estira hacia abajo desde la isla, el cuello se rompe y la gota
 *    se encoge hasta desaparecer.
 */
@SuppressLint("ViewConstructor")
class GhostView(ctx: Context, private val island: IslandView) : View(ctx) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK }
    private val blob = RectF()
    private val path = android.graphics.Path()
    private val clip = android.graphics.Path()
    private var big = RectF()
    private var start = RectF()
    private var icon: android.graphics.drawable.Drawable? = null
    private var absorb = true
    private var p = 0f
    private var anim: ValueAnimator? = null
    private val bounds = android.graphics.Rect()

    fun run(icon: android.graphics.drawable.Drawable?, big: RectF, absorb: Boolean) {
        anim?.cancel()
        this.icon = icon?.constantState?.newDrawable()?.mutate() ?: icon
        this.absorb = absorb
        this.big = big
        start = island.pillRect()
        visibility = VISIBLE
        anim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = if (absorb) 600 else 520
            interpolator = LinearInterpolator()
            addUpdateListener { p = it.animatedValue as Float; invalidate() }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(a: Animator) { if (anim === a) { visibility = GONE; this@GhostView.icon = null } }
            })
            start()
        }
    }

    private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t
    private val easeInOut = PathInterpolator(0.45f, 0f, 0.15f, 1f)
    private val easeOut = PathInterpolator(0.2f, 0f, 0f, 1f)

    override fun onDraw(c: Canvas) {
        val pill = island.pillRect()
        if (absorb) drawAbsorb(c, pill) else drawEmit(c, pill)
    }

    private val easeY = PathInterpolator(0.55f, 0f, 0.3f, 1f)   // arranca suave y acelera hacia la isla
    private val easeX = PathInterpolator(0.25f, 0f, 0.1f, 1f)   // se centra antes: trayectoria curva
    private val easeM = PathInterpolator(0.3f, 0f, 0.2f, 1f)

    /**
     * Cerrar app: el icono se despega de su sitio, se vuelve una gota negra que vuela estirándose
     * y, al acercarse, un cuello líquido la une con la isla y se funde en ella.
     */
    private fun drawAbsorb(c: Canvas, pill: RectF) {
        val start = big
        val ty = easeY.getInterpolation(p)
        val tx = easeX.getInterpolation(p)
        val m = easeM.getInterpolation(((p - 0.74f) / 0.26f).coerceIn(0f, 1f))
        val s0 = start.width()
        val s = lerp(s0, pill.height() * 1.15f, Math.pow(p.toDouble(), 1.5).toFloat())
        // Se alarga en la dirección del movimiento, como una gota al ser succionada.
        val e = (sin(PI * minOf(p / 0.85f, 1f)).toFloat()) * 0.32f
        val w = s * (1f - e * 0.55f); val h = s * (1f + e)
        val cx = lerp(start.centerX(), pill.centerX(), tx)
        val cy = lerp(start.centerY(), pill.centerY(), ty)
        val drop = RectF(cx - w / 2, cy - h / 2, cx + w / 2, cy + h / 2)
        blob.set(lerp(drop.left, pill.left, m), lerp(drop.top, pill.top, m), lerp(drop.right, pill.right, m), lerp(drop.bottom, pill.bottom, m))
        val dropRad = lerp(s0 * 0.23f, minOf(w, h) / 2f, (p / 0.3f).coerceIn(0f, 1f))
        val rad = lerp(dropRad, pill.height() / 2f, m).coerceAtMost(minOf(blob.width(), blob.height()) / 2f)
        val black = (p / 0.32f).coerceIn(0f, 1f)
        paint.alpha = (255 * black).toInt()
        if (paint.alpha > 0) {
            c.drawRoundRect(blob, rad, rad, paint)
            val gap = blob.top - pill.bottom
            val reach = context.dp(100).toFloat()
            if (gap > 0f && gap < reach) {
                val k = 1f - gap / reach
                neck(c, pill, blob, rad, Math.pow(k.toDouble(), 1.5).toFloat() * minOf(blob.width(), pill.height()) * 0.9f)
            }
        }
        // El icono de la app se ve al principio (encima del real) y se vuelve parte de la gota.
        val ia = 1f - ((p - 0.12f) / 0.36f).coerceIn(0f, 1f)
        drawIcon(c, minOf(blob.width(), blob.height()) * lerp(1f, 0.7f, p.coerceAtMost(0.5f) * 2f), ia)
    }

    private fun drawEmit(c: Canvas, pill: RectF) {
        paint.alpha = 255
        // 0-0,55: la gota se estira hacia abajo; 0,55-1: cae un poco y se encoge hasta cero.
        val d = pill.height() * 1.35f
        val drop = context.dp(64).toFloat()
        val a = easeInOut.getInterpolation((p / 0.55f).coerceIn(0f, 1f))
        val b = easeOut.getInterpolation(((p - 0.55f) / 0.45f).coerceIn(0f, 1f))
        val size = lerp(d, 0f, b)
        val cy = lerp(start.centerY(), pill.bottom + drop, a) + context.dp(18) * b
        val w = lerp(start.width() * 0.7f, size, a).let { if (b > 0f) size else it }
        val h = lerp(start.height(), size, a).let { if (b > 0f) size else it }
        if (w < 1f || h < 1f) return
        blob.set(pill.centerX() - w / 2, cy - h / 2, pill.centerX() + w / 2, cy + h / 2)
        c.drawRoundRect(blob, h / 2, h / 2, paint)
        val gap = blob.top - pill.bottom
        val reach = context.dp(34).toFloat()
        if (gap > 0f && gap < reach) {
            val k = 1f - gap / reach
            val th = k * k * k * minOf(w, pill.height()) * 0.8f
            if (th > 1f) neck(c, pill, blob, h / 2, th)
        }
        drawIcon(c, size * 0.62f, 1f)
    }

    /**
     * Puente líquido (metaball) entre la píldora [a] (arriba) y la mancha [b] (abajo).
     * [th] = grosor en la cintura; los extremos se abren en curvas suaves que se funden con cada forma.
     */
    private fun neck(c: Canvas, a: RectF, b: RectF, brad: Float, thIn: Float) {
        val dp = context.resources.displayMetrics.density
        val gap = b.top - a.bottom
        val flare = minOf(gap * 0.9f + thIn * 0.3f, 46f * dp)
        val th = minOf(thIn, maxOf(a.width() - a.height(), a.width() * 0.6f), maxOf(b.width() - 2 * brad, b.width() * 0.7f)).coerceAtLeast(0f)
        if (th < 1f) return
        val wa = minOf(th / 2 + flare, maxOf(a.width() / 2 - a.height() / 2, th / 2))
        val wb = minOf(th / 2 + flare, maxOf(b.width() / 2 - brad, th / 2))
        val y0 = a.bottom; val y1 = b.top; val ym = (y0 + y1) / 2f
        val acx = a.centerX(); val bcx = b.centerX(); val mx = (acx + bcx) / 2f
        path.reset()
        // Lado izquierdo de arriba abajo, luego el derecho de abajo arriba.
        path.moveTo(acx - wa, a.centerY())
        side(-1f, acx, bcx, mx, wa, wb, th, y0, y1, ym, a.centerY(), b.top + brad, forward = true)
        side(1f, acx, bcx, mx, wa, wb, th, y0, y1, ym, a.centerY(), b.top + brad, forward = false)
        path.close()
        c.drawPath(path, paint)
    }

    private fun side(sg: Float, acx: Float, bcx: Float, mx: Float, wa: Float, wb: Float, th: Float,
                     y0: Float, y1: Float, ym: Float, aMid: Float, bIn: Float, forward: Boolean) {
        val p0x = acx + sg * wa; val wx = mx + sg * th / 2; val p3x = bcx + sg * wb
        if (forward) {
            path.lineTo(p0x, y0 - 1)
            path.cubicTo(lerp(p0x, wx, 0.55f), y0, wx, lerp(y0, ym, 0.35f), wx, ym)
            path.cubicTo(wx, lerp(ym, y1, 0.65f), lerp(p3x, wx, 0.55f), y1, p3x, y1 + 1)
            path.lineTo(p3x, bIn)
        } else {
            path.lineTo(p3x, bIn)
            path.lineTo(p3x, y1 + 1)
            path.cubicTo(lerp(p3x, wx, 0.55f), y1, wx, lerp(ym, y1, 0.65f), wx, ym)
            path.cubicTo(wx, lerp(y0, ym, 0.35f), lerp(p0x, wx, 0.55f), y0, p0x, y0 - 1)
            path.lineTo(p0x, aMid)
        }
    }

    private fun drawIcon(c: Canvas, s: Float, alpha: Float) {
        val d = icon ?: return
        if (s < 2f || alpha <= 0.01f) return
        bounds.set((blob.centerX() - s / 2).toInt(), (blob.centerY() - s / 2).toInt(), (blob.centerX() + s / 2).toInt(), (blob.centerY() + s / 2).toInt())
        d.bounds = bounds
        d.alpha = (255 * alpha).toInt()
        c.save()
        clip.reset()
        clip.addRoundRect(RectF(bounds), s * 0.24f, s * 0.24f, android.graphics.Path.Direction.CW)
        c.clipPath(clip)
        d.draw(c)
        c.restore()
    }
}
