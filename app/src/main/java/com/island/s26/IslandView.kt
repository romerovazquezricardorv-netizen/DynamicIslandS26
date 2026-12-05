package com.island.s26

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewOutlineProvider
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/**
 * La píldora negra. Estados:
 *  IDLE            → píldora pequeña alrededor de la cámara
 *  MEDIA_COMPACT   → carátula a la izquierda, ecualizador a la derecha
 *  CHARGING        → rayo + porcentaje (3 s)
 *  NOTIF           → se expande con icono, título y texto
 *  MEDIA_EXPANDED  → tarjeta de música con controles
 */
@SuppressLint("ViewConstructor")
class IslandView(ctx: Context, private val prefs: Prefs) : FrameLayout(ctx) {

    private enum class Mode { IDLE, MEDIA_COMPACT, CHARGING, NOTIF, MEDIA_EXPANDED }

    var onTouchableChanged: ((Boolean) -> Unit)? = null

    private val d = resources.displayMetrics.density
    private fun dp(v: Number) = (v.toFloat() * d).toInt()
    private val screenW get() = resources.displayMetrics.widthPixels

    private var mode = Mode.IDLE
    private var media: IslandEvent.Media? = null
    private var notif: IslandEvent.Notif? = null
    private var sizeAnim: ValueAnimator? = null
    private val collapseRunnable = Runnable { goBase() }

    private val bg = GradientDrawable().apply { setColor(Color.BLACK) }
    private var radius = 0f

    // ---- Compacto ----
    private val compactLeft = ImageView(ctx).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
    private val compactRightText = TextView(ctx).apply {
        setTextColor(0xFF30D158.toInt()); textSize = 13f; typeface = Typeface.DEFAULT_BOLD
    }
    private val compactWave = WaveView(ctx)
    private val compact = FrameLayout(ctx)

    // ---- Notificación ----
    private val notifIcon = ImageView(ctx)
    private val notifTitle = label(15f, true)
    private val notifText = label(13f, false, 0xFFB0B0B0.toInt())
    private val notifLayout = LinearLayout(ctx)

    // ---- Música expandida ----
    private val mArt = ImageView(ctx).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
    private val mTitle = label(15f, true)
    private val mArtist = label(13f, false, 0xFFB0B0B0.toInt())
    private val mWave = WaveView(ctx)
    private val mPlay = button(R.drawable.ic_pause, 44)
    private val mediaLayout = LinearLayout(ctx)

    init {
        background = bg
        clipToOutline = true
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(v: View, o: Outline) = o.setRoundRect(0, 0, v.width, v.height, radius)
        }
        elevation = dp(6).toFloat()

        // compacto: izquierda / derecha, dejando el hueco de la cámara en medio
        val side = dp(22)
        compact.addView(compactLeft, LayoutParams(side, side, Gravity.START or Gravity.CENTER_VERTICAL).apply { marginStart = dp(8) })
        compact.addView(compactRightText, LayoutParams(-2, -2, Gravity.END or Gravity.CENTER_VERTICAL).apply { marginEnd = dp(12) })
        compact.addView(compactWave, LayoutParams(dp(20), dp(16), Gravity.END or Gravity.CENTER_VERTICAL).apply { marginEnd = dp(12) })
        addView(compact, LayoutParams(-1, -1))

        // notificación
        notifLayout.orientation = LinearLayout.HORIZONTAL
        notifLayout.gravity = Gravity.CENTER_VERTICAL
        notifLayout.setPadding(dp(14), dp(10), dp(16), dp(10))
        notifLayout.addView(notifIcon, LinearLayout.LayoutParams(dp(40), dp(40)).apply { marginEnd = dp(12) })
        val texts = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        texts.addView(notifTitle); texts.addView(notifText)
        notifLayout.addView(texts, LinearLayout.LayoutParams(0, -2, 1f))
        addView(notifLayout, LayoutParams(-1, -1))

        // música expandida
        mediaLayout.orientation = LinearLayout.VERTICAL
        mediaLayout.setPadding(dp(18), dp(16), dp(18), dp(12))
        val top = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        mArt.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(v: View, o: Outline) = o.setRoundRect(0, 0, v.width, v.height, dp(12).toFloat())
        }
        mArt.clipToOutline = true
        top.addView(mArt, LinearLayout.LayoutParams(dp(56), dp(56)).apply { marginEnd = dp(12) })
        val mt = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        mt.addView(mTitle); mt.addView(mArtist)
        top.addView(mt, LinearLayout.LayoutParams(0, -2, 1f))
        top.addView(mWave, LinearLayout.LayoutParams(dp(26), dp(22)))
        mediaLayout.addView(top)
        val controls = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        val prev = button(R.drawable.ic_prev, 36)
        val next = button(R.drawable.ic_next, 36)
        prev.setOnClickListener { media?.controller?.transportControls?.skipToPrevious(); postponeCollapse() }
        next.setOnClickListener { media?.controller?.transportControls?.skipToNext(); postponeCollapse() }
        mPlay.setOnClickListener {
            val m = media ?: return@setOnClickListener
            if (m.playing) m.controller.transportControls.pause() else m.controller.transportControls.play()
            postponeCollapse()
        }
        val gap = { View(ctx) }
        controls.addView(prev); controls.addView(gap(), LinearLayout.LayoutParams(dp(36), 1))
        controls.addView(mPlay); controls.addView(gap(), LinearLayout.LayoutParams(dp(36), 1))
        controls.addView(next)
        mediaLayout.addView(controls, LinearLayout.LayoutParams(-1, 0, 1f))
        addView(mediaLayout, LayoutParams(-1, -1))

        // gestos: toque y pulsación larga sobre la píldora
        val gd = GestureDetector(ctx, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent) = true
            override fun onSingleTapUp(e: MotionEvent): Boolean { onTap(); return true }
            override fun onLongPress(e: MotionEvent) {
                performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
                if (mode == Mode.IDLE && media != null) setMode(Mode.MEDIA_EXPANDED) else goBase()
            }
        })
        setOnTouchListener { _, ev -> gd.onTouchEvent(ev) }

        showOnly(null)
        layoutParams = LayoutParams(dp(prefs.idleWidth), dp(prefs.idleHeight))
        setRadius(dp(prefs.idleHeight) / 2f)
        alpha = if (prefs.showIdle) 1f else 0f
    }

    // ------------------------------------------------------------------ API

    fun handle(e: IslandEvent) {
        when (e) {
            is IslandEvent.Notif -> { notif = e; setMode(Mode.NOTIF) }
            is IslandEvent.Media -> {
                val firstTime = media == null
                media = e
                bindMedia()
                when {
                    mode == Mode.MEDIA_EXPANDED -> Unit
                    mode == Mode.NOTIF || mode == Mode.CHARGING -> Unit // vuelve a la música al terminar
                    firstTime -> setMode(Mode.MEDIA_EXPANDED)          // nueva canción → se abre un momento
                    else -> setMode(Mode.MEDIA_COMPACT)
                }
            }
            IslandEvent.MediaStopped -> { media = null; if (mode == Mode.MEDIA_COMPACT || mode == Mode.MEDIA_EXPANDED) goBase() }
            is IslandEvent.Charging -> {
                compactLeft.setImageResource(R.drawable.ic_bolt)
                compactLeft.setColorFilter(0xFF30D158.toInt())
                compactRightText.text = "${e.percent}%"
                setMode(Mode.CHARGING)
            }
        }
    }

    fun refreshPrefs() { if (mode == Mode.IDLE) setMode(Mode.IDLE, force = true) }

    // -------------------------------------------------------------- estados

    private fun onTap() {
        when (mode) {
            Mode.NOTIF -> { runCatching { notif?.intent?.send() }; goBase() }
            Mode.MEDIA_COMPACT -> setMode(Mode.MEDIA_EXPANDED)
            Mode.MEDIA_EXPANDED -> goBase()
            Mode.IDLE -> if (media != null) setMode(Mode.MEDIA_EXPANDED)
            Mode.CHARGING -> goBase()
        }
    }

    private fun goBase() = setMode(if (media != null) Mode.MEDIA_COMPACT else Mode.IDLE)

    private fun postponeCollapse() {
        removeCallbacks(collapseRunnable); postDelayed(collapseRunnable, 6000)
    }

    private fun setMode(m: Mode, force: Boolean = false) {
        if (m == mode && !force && m != Mode.NOTIF && m != Mode.CHARGING) return
        mode = m
        removeCallbacks(collapseRunnable)
        val idleW = dp(prefs.idleWidth)
        val idleH = dp(prefs.idleHeight)
        val wide = screenW - dp(20)

        when (m) {
            Mode.IDLE -> {
                showOnly(null)
                animateTo(idleW, idleH, idleH / 2f)
                animate().alpha(if (prefs.showIdle) 1f else 0f).setDuration(250).start()
                onTouchableChanged?.invoke(prefs.showIdle)
                return
            }
            Mode.MEDIA_COMPACT -> {
                bindMedia()
                showOnly(compact); compactWave.visibility = VISIBLE; compactRightText.visibility = GONE
                animateTo(idleW + dp(110), idleH, idleH / 2f)
            }
            Mode.CHARGING -> {
                showOnly(compact); compactWave.visibility = GONE; compactRightText.visibility = VISIBLE
                animateTo(idleW + dp(110), idleH, idleH / 2f)
                postDelayed(collapseRunnable, 3000)
            }
            Mode.NOTIF -> {
                val n = notif ?: return goBase()
                notifIcon.setImageDrawable(n.icon)
                notifTitle.text = n.title
                notifText.text = n.text
                showOnly(notifLayout)
                animateTo(wide, dp(72), dp(36).toFloat())
                postDelayed(collapseRunnable, prefs.notifSeconds * 1000L)
            }
            Mode.MEDIA_EXPANDED -> {
                bindMedia()
                showOnly(mediaLayout)
                animateTo(wide, dp(160), dp(40).toFloat())
                postDelayed(collapseRunnable, 6000)
            }
        }
        animate().alpha(1f).setDuration(150).start()
        onTouchableChanged?.invoke(true)
    }

    private fun bindMedia() {
        val m = media ?: return
        if (mode != Mode.CHARGING) {
            compactLeft.clearColorFilter()
            if (m.art != null) compactLeft.setImageBitmap(m.art)
            else { compactLeft.setImageResource(R.drawable.ic_music); compactLeft.setColorFilter(Color.WHITE) }
            compactLeft.outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(v: View, o: Outline) = o.setOval(0, 0, v.width, v.height)
            }
            compactLeft.clipToOutline = true
        }
        if (m.art != null) mArt.setImageBitmap(m.art) else mArt.setImageResource(R.drawable.ic_music)
        mTitle.text = m.title
        mArtist.text = m.artist
        mPlay.setImageResource(if (m.playing) R.drawable.ic_pause else R.drawable.ic_play)
        compactWave.playing = m.playing
        mWave.playing = m.playing
    }

    private fun showOnly(v: View?) {
        for (child in listOf(compact, notifLayout, mediaLayout)) {
            if (child === v) {
                child.visibility = VISIBLE
                child.alpha = 0f
                child.animate().alpha(1f).setStartDelay(120).setDuration(200).start()
            } else {
                child.animate().cancel()
                child.visibility = GONE
            }
        }
        if (v !== compact) compactLeft.clipToOutline = false
    }

    // ----------------------------------------------------------- animación

    private fun animateTo(w: Int, h: Int, r: Float) {
        sizeAnim?.cancel()
        val lp = layoutParams
        val w0 = lp.width; val h0 = lp.height; val r0 = radius
        val shrinking = w < w0
        sizeAnim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = if (shrinking) 380 else 480
            interpolator = OvershootInterpolator(if (shrinking) 0.6f else 1.1f)
            addUpdateListener {
                val f = it.animatedValue as Float
                lp.width = (w0 + (w - w0) * f).toInt().coerceAtLeast(1)
                lp.height = (h0 + (h - h0) * f).toInt().coerceAtLeast(1)
                setRadius(r0 + (r - r0) * f.coerceIn(0f, 1f))
                layoutParams = lp
            }
            start()
        }
    }

    private fun setRadius(r: Float) {
        radius = r; bg.cornerRadius = r; invalidateOutline()
    }

    // ------------------------------------------------------------- helpers

    private fun label(size: Float, bold: Boolean, color: Int = Color.WHITE) = TextView(context).apply {
        textSize = size; setTextColor(color); maxLines = 1; ellipsize = TextUtils.TruncateAt.END
        if (bold) typeface = Typeface.DEFAULT_BOLD
    }

    private fun button(res: Int, sizeDp: Int) = ImageView(context).apply {
        setImageResource(res)
        layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp))
        setPadding(dp(4), dp(4), dp(4), dp(4))
        isClickable = true
    }
}
