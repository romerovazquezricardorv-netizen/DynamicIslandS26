package com.island.s26

import android.app.ActivityOptions
import android.app.PendingIntent
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

object Col {
    val GREEN = 0xFF30D158.toInt()
    val YELLOW = 0xFFFFD60A.toInt()
    val PURPLE = 0xFFBF5AF2.toInt()
    val ORANGE = 0xFFFF9F0A.toInt()
    val BLUE = 0xFF0A84FF.toInt()
    val RED = 0xFFFF453A.toInt()
    val GRAY = 0xFF8E8E93.toInt()
    val LIGHT = 0xFFD1D1D6.toInt()
    val CARD = 0xFF1C1C1E.toInt()
    val FILL = 0xFF2C2C2E.toInt()
}

fun Context.dp(v: Number): Int = (v.toFloat() * resources.displayMetrics.density + 0.5f).toInt()

fun Context.label(sp: Float, color: Int = Color.WHITE, bold: Boolean = false): TextView = TextView(this).apply {
    setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
    setTextColor(color)
    maxLines = 1
    ellipsize = TextUtils.TruncateAt.END
    includeFontPadding = false
    typeface = Typeface.create("sans-serif", if (bold) Typeface.BOLD else Typeface.NORMAL)
}

fun TextView.tabular() { fontFeatureSettings = "tnum" }

fun View.roundCorners(r: Float) {
    outlineProvider = object : ViewOutlineProvider() {
        override fun getOutline(v: View, o: Outline) { o.setRoundRect(0, 0, v.width, v.height, r) }
    }
    clipToOutline = true
}

fun View.ovalClip() {
    outlineProvider = object : ViewOutlineProvider() {
        override fun getOutline(v: View, o: Outline) { o.setOval(0, 0, v.width, v.height) }
    }
    clipToOutline = true
}

fun circleBg(color: Int) = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(color) }
fun roundBg(color: Int, r: Float) = GradientDrawable().apply { setColor(color); cornerRadius = r }

fun Context.tinted(res: Int, tint: Int) = ImageView(this).apply { setImageResource(res); setColorFilter(tint) }

/** Cambia el icono solo si es distinto (evita trabajo en cada tic). */
fun ImageView.setRes(res: Int) { if (tag != res) { tag = res; setImageResource(res) } }

fun Context.row(g: Int = Gravity.CENTER_VERTICAL) = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = g }
fun Context.column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
fun Context.space(w: Int, h: Int = 1) = View(this).apply { layoutParams = LinearLayout.LayoutParams(w, h) }

fun Context.circleButton(res: Int, bg: Int, fg: Int, sizeDp: Int, padDp: Int, onClick: () -> Unit) = ImageView(this).apply {
    setRes(res)
    setColorFilter(fg)
    background = circleBg(bg)
    val p = dp(padDp)
    setPadding(p, p, p, p)
    layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp))
    isClickable = true
    setOnClickListener {
        animate().scaleX(0.82f).scaleY(0.82f).setDuration(80).withEndAction {
            animate().scaleX(1f).scaleY(1f).setDuration(220).start()
        }.start()
        onClick()
    }
}

fun fmtTime(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    val h = s / 3600
    val m = (s % 3600) / 60
    val sec = s % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
}

/** Color vivo de la carátula, para tintar el ecualizador como en iPhone. */
fun vibrantColor(src: Bitmap?): Int {
    if (src == null) return Color.WHITE
    return runCatching {
        val soft = if (src.config == Bitmap.Config.HARDWARE) src.copy(Bitmap.Config.ARGB_8888, false) else src
        val b = Bitmap.createScaledBitmap(soft, 16, 16, true)
        val hsv = FloatArray(3)
        var best = 0
        var bestScore = 0.18f
        for (x in 0 until 16) for (y in 0 until 16) {
            val px = b.getPixel(x, y)
            Color.colorToHSV(px, hsv)
            val score = hsv[1] * hsv[2]
            if (hsv[2] > 0.3f && score > bestScore) { bestScore = score; best = px }
        }
        if (best == 0) Color.WHITE else {
            Color.colorToHSV(best, hsv)
            hsv[1] = hsv[1].coerceAtLeast(0.45f)
            hsv[2] = hsv[2].coerceAtLeast(0.92f)
            Color.HSVToColor(hsv)
        }
    }.getOrDefault(Color.WHITE)
}

/** Lanza el PendingIntent de una notificación desde segundo plano. */
fun sendPending(ctx: Context, pi: PendingIntent?): Boolean {
    if (pi == null) return false
    return runCatching {
        val o = ActivityOptions.makeBasic()
        if (Build.VERSION.SDK_INT >= 34) {
            @Suppress("DEPRECATION")
            o.setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
        }
        pi.send(ctx, 0, null, null, null, null, o.toBundle())
        true
    }.getOrDefault(false)
}
