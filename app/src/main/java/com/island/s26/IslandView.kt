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
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.roundToInt

/** Gestos comunes: toque, pulsación larga y deslizar hacia arriba. */
private fun gestures(v: View, tap: () -> Unit, long: () -> Unit, swipeUp: () -> Unit) =
    GestureDetector(v.context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent) = true
        override fun onSingleTapUp(e: MotionEvent): Boolean { tap(); return true }
        override fun onLongPress(e: MotionEvent) {
            v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            long()
        }
        override fun onFling(e1: MotionEvent?, e2: MotionEvent, vx: Float, vy: Float): Boolean {
            if (vy < -500 && abs(vy) > abs(vx)) { swipeUp(); return true }
            return false
        }
    })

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
    var onWindowSize: (Int, Int) -> Unit = { _, _ -> }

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
                o.setRoundRect(rect.left.roundToInt(), 0, rect.right.roundToInt(), rect.bottom.roundToInt(), radius())
            }
        }
        spring.onEnd = { settled() }
    }

    private fun drawW() = curW * (1f + 0.10f * bump)
    private fun drawH() = curH * (1f + 0.24f * bump)
    private fun radius() = minOf(drawH() / 2f, maxRadius)

    private fun computeRect() {
        val dw = drawW()
        val l = (width - dw) / 2f
        rect.set(l, 0f, l + dw, drawH())
    }

    private fun refresh() { invalidateOutline(); invalidate() }

    /** Pide a la ventana espacio para la animación (una sola vez, no en cada fotograma). */
    private fun roomFor(w: Float, h: Float) {
        val slack = context.dp(8)
        onWindowSize((w * 1.12f).toInt() + slack, (h * 1.3f).toInt() + slack)
    }

    private fun settled() {
        if (!spring.running && bumpAnim == null) onWindowSize(w1.roundToInt(), h1.roundToInt())
    }

    fun show(c: Content) {
        val first = !initialized
        initialized = true
        w0 = curW; h0 = curH
        w1 = c.w.toFloat(); h1 = c.h.toFloat()
        val growing = w1 * h1 > w0 * h0
        spring.stiffness = if (growing) 230f else 300f
        spring.damping = if (growing) 0.76f else 0.94f
        if (first) {
            onWindowSize(c.w, c.h)
            spring.snap(1f)
        } else {
            roomFor(maxOf(w0, w1), maxOf(h0, h1))
            spring.snap(0f)
            spring.animateTo(1f)
        }
        swap(c, first)
    }

    private fun swap(c: Content, instant: Boolean) {
        val old = contentView
        if (old === c.view) return
        if (old != null) {
            old.animate().cancel()
            old.animate().alpha(0f).scaleX(0.96f).scaleY(0.96f).setStartDelay(0).setDuration(90)
                .setInterpolator(LinearInterpolator()).withEndAction { removeView(old) }.start()
        }
        val v = c.view
        (v.parent as? ViewGroup)?.removeView(v)
        addView(v, LayoutParams(c.w, c.h, Gravity.TOP or Gravity.CENTER_HORIZONTAL))
        contentView = v
        if (instant) return
        v.alpha = 0f
        v.scaleX = 0.94f; v.scaleY = 0.94f
        v.pivotX = c.w / 2f
        v.pivotY = if (c.h > context.dp(60)) 0f else c.h / 2f
        v.animate().alpha(1f).scaleX(1f).scaleY(1f).setStartDelay(110).setDuration(260).setInterpolator(EASE).start()
    }

    /**
     * Efecto "succión": la isla se hincha y vuelve con un pequeño rebote,
     * como cuando una app entra o sale de ella en iPhone.
     */
    fun pulse(amount: Float) {
        if (!initialized) return
        roomFor(curW, curH)
        bumpAnim?.cancel()
        bumpAnim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 560
            interpolator = LinearInterpolator()
            addUpdateListener {
                val t = it.animatedFraction
                val shape = if (t < 0.26f) {
                    val u = t / 0.26f
                    1f - (1f - u) * (1f - u)
                } else {
                    val u = (t - 0.26f) / 0.74f
                    (exp(-4.0 * u) * cos(1.5 * PI * u)).toFloat()
                }
                bump = amount * shape
                refresh()
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(a: Animator) {
                    if (bumpAnim !== a) return
                    bumpAnim = null; bump = 0f; refresh(); settled()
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
        if (outlined) {
            computeRect()
            val i = stroke.strokeWidth / 2
            val r = radius() - i
            canvas.drawRoundRect(rect.left + i, rect.top + i, rect.right - i, rect.bottom - i, r, r, stroke)
        }
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_OUTSIDE) { outsideAction(); return true }
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
            computeRect()
            if (!rect.contains(ev.x, ev.y)) { outsideAction(); return true }
            pivotX = width / 2f
            pivotY = curH / 2f
            val s = if (curH < context.dp(60)) 0.94f else 0.98f
            animate().scaleX(s).scaleY(s).setDuration(120).setInterpolator(DecelerateInterpolator()).start()
        }
        if (ev.actionMasked == MotionEvent.ACTION_UP || ev.actionMasked == MotionEvent.ACTION_CANCEL) {
            animate().scaleX(1f).scaleY(1f).setDuration(380).setInterpolator(PathInterpolator(0.3f, 1.35f, 0.5f, 1f)).start()
        }
        return super.dispatchTouchEvent(ev)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(ev: MotionEvent): Boolean = gd.onTouchEvent(ev)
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
        alpha = 0f; scaleX = 0.4f; scaleY = 0.4f
    }

    fun show(v: View?) {
        if (v == null) {
            animate().alpha(0f).scaleX(0.4f).scaleY(0.4f).setDuration(200).setInterpolator(EASE).start()
            return
        }
        cur?.let { removeView(it) }
        cur = v
        addView(v, LayoutParams(-1, -1))
        animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(420).setInterpolator(PathInterpolator(0.3f, 1.3f, 0.5f, 1f)).start()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(ev: MotionEvent): Boolean = gd.onTouchEvent(ev)
}
