package com.island.s26

import android.app.Activity
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.Switch

/** Elige qué apps pueden mostrar sus notificaciones en la isla. */
class AppsActivity : Activity() {

    private val BG = 0xFFF4EEE3.toInt()
    private val CARD = 0xFFFFFCF6.toInt()
    private val DIV = 0xFFE8DFD1.toInt()
    private val TEXT = 0xFF2B241D.toInt()
    private val SUB = 0xFF8B8176.toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = Prefs(this)
        window.decorView.setBackgroundColor(BG)
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            val f = android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
            window.insetsController?.setSystemBarsAppearance(f, f)
        }
        val root = column().apply { setPadding(dp(16), dp(56), dp(16), dp(40)) }
        root.addView(label(30f, TEXT, bold = true).apply { text = "Elegir apps" })
        root.addView(label(14f, SUB).apply {
            maxLines = 3; text = "Las apps apagadas no mostrarán sus notificaciones en la isla (la música, llamadas y temporizadores siguen funcionando)."
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6); bottomMargin = dp(20) })
        val card = column().apply { background = roundBg(CARD, dp(16).toFloat()) }
        val loading = ProgressBar(this).apply { indeterminateTintList = ColorStateList.valueOf(SUB) }
        card.addView(loading, LinearLayout.LayoutParams(-1, dp(80)))
        root.addView(card, LinearLayout.LayoutParams(-1, -2))
        setContentView(ScrollView(this).apply { setBackgroundColor(BG); addView(root) })

        Thread {
            val pm = packageManager
            val apps = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
                .map { it.activityInfo.packageName }.distinct().filter { it != packageName }
                .map { pkg -> Triple(pkg, runCatching { pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString() }.getOrDefault(pkg), runCatching { pm.getApplicationIcon(pkg) }.getOrNull()) }
                .sortedBy { it.second.lowercase() }
            runOnUiThread {
                card.removeView(loading)
                val blocked = prefs.blocked()
                apps.forEachIndexed { i, (pkg, name, icon) ->
                    if (i > 0) card.addView(View(this).apply { setBackgroundColor(DIV) }, LinearLayout.LayoutParams(-1, 1).apply { marginStart = dp(64) })
                    val r = row().apply { setPadding(dp(14), dp(8), dp(12), dp(8)) }
                    r.addView(ImageView(this).apply { setImageDrawable(icon) }, LinearLayout.LayoutParams(dp(36), dp(36)).apply { marginEnd = dp(14) })
                    r.addView(label(16f, TEXT).apply { text = name }, LinearLayout.LayoutParams(0, -2, 1f))
                    r.addView(Switch(this).apply {
                        thumbTintList = ColorStateList.valueOf(Color.WHITE)
                        trackTintList = ColorStateList(arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()), intArrayOf(Col.GREEN, 0xFFDCD3C5.toInt()))
                        isChecked = pkg !in blocked
                        setOnCheckedChangeListener { _, v -> prefs.setAllowed(pkg, v) }
                    })
                    r.gravity = Gravity.CENTER_VERTICAL
                    card.addView(r)
                }
            }
        }.start()
    }
}
