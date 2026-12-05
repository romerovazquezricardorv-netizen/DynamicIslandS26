package com.island.s26

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.Outline
import android.graphics.RenderEffect
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.view.GestureDetector
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import kotlin.math.abs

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

/** La píldora negra: cambia de forma con muelles y cambia el contenido con desenfoque. */
@SuppressLint("ViewConstructor")
class IslandView(ctx: Context) : FrameLayout(ctx) {
    var tapAction: () -> Unit = {}
    var longAction: () -> Unit = {}
    var swipeUpAction: () -> Unit = {}
    var onWindowSize: (Int, Int) -> Unit = { _, _ -> }

    private val bg = GradientDrawable().apply { setColor(Color.BLACK) }
    private val maxRadius = ctx.dp(42).toFloat()
    private var radius = 0f
    private var w = 0f
    private var h = 0f
    private var tw = 0
    private var th = 0
    private val sw = Spring { w = it; applySize() }
    private val sh = Spring { h = it; applySize() }
    private var contentView: View? = null
    private var shownAlpha = 1f
    private var outlined = false
    private var initialized = false
    private val gd = gestures(this, { tapAction() }, { longAction() }, { swipeUpAction() })

    init {
        background = bg
        clipToOutline = true
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(v: View, o: Outline) { o.setRoundRect(0, 0, v.width, v.height, radius) }
        }
        layoutParams = LayoutParams(1, 1, Gravity.TOP or Gravity.CENTER_HORIZONTAL)
        sw.onEnd = { settled() }
        sh.onEnd = { settled() }
    }

    fun show(c: Content) {
        val growing = c.w.toFloat() * c.h > w * h
        for (s in listOf(sw, sh)) {
            s.stiffness = if (growing) 260f else 400f
            s.damping = if (growing) 0.66f else 0.84f
        }
        tw = c.w; th = c.h
        if (!initialized) {
            initialized = true
            onWindowSize(tw, th)
            sw.snap(tw.toFloat()); sh.snap(th.toFloat())
        } else {
            // Ventana algo más grande durante la animación para que el rebote no se corte.
            val slack = context.dp(12)
            onWindowSize((maxOf(w, tw.toFloat()) * 1.08f).toInt() + slack, (maxOf(h, th.toFloat()) * 1.12f).toInt() + slack)
            sw.animateTo(tw.toFloat()); sh.animateTo(th.toFloat())
        }
        swap(c)
    }

    private fun settled() { if (!sw.running && !sh.running) onWindowSize(tw, th) }

    private fun applySize() {
        val lp = layoutParams as LayoutParams
        lp.width = w.toInt().coerceAtLeast(1)
        lp.height = h.toInt().coerceAtLeast(1)
        radius = minOf(h / 2f, maxRadius).coerceAtLeast(0f)
        bg.cornerRadius = radius
        layoutParams = lp
        invalidateOutline()
    }

    private fun swap(c: Content) {
        val old = contentView
        if (old === c.view) return
        if (old != null) {
            old.animate().cancel()
            old.animate().alpha(0f).scaleX(0.85f).scaleY(0.85f).setStartDelay(0).setDuration(120)
                .withEndAction { removeView(old) }.start()
            blur(old, 0f, 16f, 120)
        }
        val v = c.view
        (v.parent as? ViewGroup)?.removeView(v)
        addView(v, LayoutParams(c.w, c.h, Gravity.TOP or Gravity.CENTER_HORIZONTAL))
        v.alpha = 0f; v.scaleX = 0.9f; v.scaleY = 0.9f
        v.pivotX = c.w / 2f
        v.pivotY = if (c.h > context.dp(60)) 0f else c.h / 2f
        v.animate().alpha(1f).scaleX(1f).scaleY(1f).setStartDelay(70).setDuration(300)
            .setInterpolator(DecelerateInterpolator()).start()
        blur(v, 18f, 0f, 340)
        contentView = v
    }

    private fun blur(v: View, from: Float, to: Float, ms: Long) {
        if (Build.VERSION.SDK_INT < 31) return
        ValueAnimator.ofFloat(from, to).apply {
            duration = ms
            addUpdateListener {
                val r = it.animatedValue as Float
                v.setRenderEffect(if (r < 0.5f) null else RenderEffect.createBlurEffect(r, r, Shader.TileMode.CLAMP))
            }
            start()
        }
    }

    fun setShown(visible: Boolean) {
        val a = if (visible) 1f else 0f
        if (a == shownAlpha) return
        shownAlpha = a
        if (!outlined) animate().alpha(a).setDuration(220).setInterpolator(LinearInterpolator()).start()
    }

    /** Mientras ajustas tamaño/posición, se ve con borde y semitransparente para alinearla con la cámara. */
    fun flashOutline() {
        outlined = true
        bg.setStroke(context.dp(1.5f), 0xDDFFFFFF.toInt())
        animate().alpha(0.7f).setDuration(120).setInterpolator(LinearInterpolator()).start()
        removeCallbacks(unflash)
        postDelayed(unflash, 2000)
    }

    private val unflash = Runnable {
        outlined = false
        bg.setStroke(0, Color.TRANSPARENT)
        animate().alpha(shownAlpha).setDuration(250).setInterpolator(LinearInterpolator()).start()
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val s = if (h < context.dp(60)) 0.92f else 0.97f
                animate().scaleX(s).scaleY(s).setDuration(140).setInterpolator(DecelerateInterpolator()).start()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                animate().scaleX(1f).scaleY(1f).setDuration(450).setInterpolator(OvershootInterpolator(2.5f)).start()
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
        alpha = 0f; scaleX = 0.3f; scaleY = 0.3f
    }

    fun show(v: View?) {
        if (v == null) {
            animate().alpha(0f).scaleX(0.3f).scaleY(0.3f).setDuration(180).setInterpolator(DecelerateInterpolator()).start()
            return
        }
        cur?.let { removeView(it) }
        cur = v
        addView(v, LayoutParams(-1, -1))
        animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(450).setInterpolator(OvershootInterpolator(1.8f)).start()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(ev: MotionEvent): Boolean = gd.onTouchEvent(ev)
}
