package com.island.s26

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.MotionEvent
import android.view.View
import android.view.animation.PathInterpolator

/** Colores de los Ajustes de iPhone. */
object Ios {
    const val BG = 0xFFF2F2F7.toInt()
    const val CARD = 0xFFFFFFFF.toInt()
    const val SEP = 0xFFE3E3E8.toInt()
    const val TEXT = 0xFF000000.toInt()
    const val SUB = 0xFF8A8A8E.toInt()
    const val HEADER = 0xFF6D6D72.toInt()
    const val BLUE = 0xFF007AFF.toInt()
    const val GREEN = 0xFF34C759.toInt()
    const val RED = 0xFFFF3B30.toInt()
    const val ORANGE = 0xFFFF9500.toInt()
    const val PINK = 0xFFFF2D55.toInt()
    const val PURPLE = 0xFFAF52DE.toInt()
    const val INDIGO = 0xFF5856D6.toInt()
    const val GRAY = 0xFF8E8E93.toInt()
    const val TRACK_OFF = 0xFFE9E9EB.toInt()
    const val FILL = 0x1F767680
}

private val IOS_EASE = PathInterpolator(0.25f, 0.1f, 0.25f, 1f)

private fun blend(a: Int, b: Int, t: Float): Int {
    fun ch(s: Int) = ((a shr s and 0xFF) + ((b shr s and 0xFF) - (a shr s and 0xFF)) * t).toInt() shl s
    return ch(24) or ch(16) or ch(8) or ch(0)
}

/** El interruptor verde de iPhone. */
class IosSwitch(ctx: Context) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val knob = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        setShadowLayer(ctx.dp(2.5f).toFloat(), 0f, ctx.dp(1.5f).toFloat(), 0x33000000)
    }
    private var t = 0f
    private var press = 0f
    private var anim: ValueAnimator? = null
    var onChange: (Boolean) -> Unit = {}

    var checked = false
        set(v) {
            if (field == v) return
            field = v
            if (isAttachedToWindow && isLaidOut) animateTo(if (v) 1f else 0f) else { t = if (v) 1f else 0f; invalidate() }
        }

    init { setLayerType(LAYER_TYPE_SOFTWARE, null) }

    private fun animateTo(target: Float) {
        anim?.cancel()
        anim = ValueAnimator.ofFloat(t, target).apply {
            duration = 260; interpolator = IOS_EASE
            addUpdateListener { t = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    fun toggle() { checked = !checked; onChange(checked) }

    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(context.dp(51 + 6), context.dp(31 + 6))

    override fun onDraw(c: Canvas) {
        val pad = context.dp(3).toFloat()
        val w = width - pad * 2; val h = height - pad * 2
        p.color = blend(Ios.TRACK_OFF, Ios.GREEN, t)
        c.drawRoundRect(pad, pad, pad + w, pad + h, h / 2, h / 2, p)
        val inset = context.dp(2).toFloat()
        val kh = h - inset * 2
        val kw = kh + context.dp(7) * press // se estira al pulsar, como en iOS
        val left = pad + inset + (w - inset * 2 - kw) * t
        c.drawRoundRect(left, pad + inset, left + kw, pad + inset + kh, kh / 2, kh / 2, knob)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> pressTo(1f)
            MotionEvent.ACTION_UP -> { pressTo(0f); toggle() }
            MotionEvent.ACTION_CANCEL -> pressTo(0f)
        }
        return true
    }

    private fun pressTo(v: Float) {
        ValueAnimator.ofFloat(press, v).apply {
            duration = 180; interpolator = IOS_EASE
            addUpdateListener { press = it.animatedValue as Float; invalidate() }
            start()
        }
    }
}

/** Deslizador de iPhone: pista fina azul y bola blanca con sombra. */
class IosSlider(ctx: Context) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val knob = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        setShadowLayer(ctx.dp(3).toFloat(), 0f, ctx.dp(1.5f).toFloat(), 0x30000000)
    }
    var min = 0
    var max = 100
    var value = 0
        set(v) { field = v.coerceIn(min, max); invalidate() }
    var onChange: (Int) -> Unit = {}

    init { setLayerType(LAYER_TYPE_SOFTWARE, null) }

    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(MeasureSpec.getSize(w), context.dp(36))

    private val kr get() = context.dp(13.5f).toFloat()

    override fun onDraw(c: Canvas) {
        val cy = height / 2f
        val th = context.dp(4).toFloat()
        val l = kr + context.dp(1); val r = width - kr - context.dp(1)
        val f = if (max > min) (value - min).toFloat() / (max - min) else 0f
        val x = l + (r - l) * f
        p.color = Ios.TRACK_OFF
        c.drawRoundRect(l - th, cy - th / 2, r + th, cy + th / 2, th / 2, th / 2, p)
        p.color = Ios.BLUE
        c.drawRoundRect(l - th, cy - th / 2, x, cy + th / 2, th / 2, th / 2, p)
        c.drawCircle(x, cy, kr, knob)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                val l = kr; val r = width - kr
                val f = ((e.x - l) / (r - l)).coerceIn(0f, 1f)
                val v = min + Math.round(f * (max - min))
                if (v != value) { value = v; onChange(v) }
            }
        }
        return true
    }
}
