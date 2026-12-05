package com.island.s26

import android.accessibilityservice.AccessibilityService
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.PixelFormat
import android.os.BatteryManager
import android.os.Build
import android.view.Gravity
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.widget.FrameLayout

/** Dibuja la isla en una ventana de accesibilidad, por encima de la barra de estado. */
class IslandAccessibilityService : AccessibilityService() {

    private lateinit var wm: WindowManager
    private lateinit var prefs: Prefs
    private var container: FrameLayout? = null
    private var island: IslandView? = null
    private lateinit var lp: WindowManager.LayoutParams

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            when (i.action) {
                Intent.ACTION_POWER_CONNECTED -> {
                    val bm = getSystemService(BATTERY_SERVICE) as BatteryManager
                    IslandBus.post(IslandEvent.Charging(bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)))
                }
                Prefs.ACTION_CHANGED -> { positionWindow(); island?.refreshPrefs() }
            }
        }
    }

    override fun onServiceConnected() {
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        prefs = Prefs(this)

        val iv = IslandView(this, prefs)
        // Contenedor WRAP_CONTENT: la ventana mide lo mismo que la píldora,
        // así los toques fuera de ella llegan normal a las apps.
        val box = FrameLayout(this).apply { clipChildren = false; addView(iv) }
        lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) setFitInsetsTypes(0)
        }
        iv.onTouchableChanged = { touchable ->
            val f = if (touchable) lp.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
                    else lp.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
            if (f != lp.flags) { lp.flags = f; runCatching { wm.updateViewLayout(box, lp) } }
        }
        wm.addView(box, lp)
        container = box; island = iv
        positionWindow()

        IslandBus.listener = { iv.handle(it) }
        IslandBus.lastMedia?.let { iv.handle(it) }

        val f = IntentFilter().apply { addAction(Intent.ACTION_POWER_CONNECTED); addAction(Prefs.ACTION_CHANGED) }
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(receiver, f, RECEIVER_EXPORTED)
        else registerReceiver(receiver, f)
    }

    /** Centra la píldora verticalmente sobre la cámara (agujero de la pantalla). */
    private fun positionWindow() {
        val box = container ?: return
        val d = resources.displayMetrics.density
        val idleH = prefs.idleHeight * d
        val cutout = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R)
            wm.currentWindowMetrics.windowInsets.displayCutout else null
        val hole = cutout?.boundingRectTop
        val top = if (hole != null && !hole.isEmpty) hole.centerY() - idleH / 2f else 10 * d
        lp.y = (top + prefs.offsetY * d).toInt().coerceAtLeast(0)
        runCatching { wm.updateViewLayout(box, lp) }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit
    override fun onInterrupt() = Unit

    override fun onDestroy() {
        IslandBus.listener = null
        runCatching { unregisterReceiver(receiver) }
        container?.let { runCatching { wm.removeView(it) } }
        super.onDestroy()
    }
}
