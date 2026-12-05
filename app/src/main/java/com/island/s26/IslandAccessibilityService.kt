package com.island.s26

import android.accessibilityservice.AccessibilityService
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.WindowManager.LayoutParams as WLP
import android.view.accessibility.AccessibilityEvent
import android.view.inputmethod.InputMethodManager

/** Dibuja la isla y la burbuja por encima de todo, y escucha batería, modo silencio y auriculares. */
class IslandAccessibilityService : AccessibilityService(), IslandController.Host {

    private lateinit var wm: WindowManager
    private lateinit var prefs: Prefs
    private lateinit var islandBox: IslandView
    private lateinit var island: IslandView
    private lateinit var bubble: BubbleView
    private lateinit var lpI: WLP
    private lateinit var lpB: WLP
    private var controller: IslandController? = null
    private val main = Handler(Looper.getMainLooper())
    private var bubbleShown = false
    private var bubbleOffset = 0
    private var hiddenByLandscape = false
    private var lowShown = false
    private var audioReady = false
    private var lastHeadphones = 0L

    private val prefListener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
        position()
        applyOrientation()
        controller?.onPrefsChanged()
    }

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            when (i.action) {
                Intent.ACTION_POWER_CONNECTED -> IslandState.alert(Alert.Charging(batteryPct()))
                Intent.ACTION_BATTERY_CHANGED -> {
                    val level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                    val scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
                    if (level < 0) return
                    val pct = level * 100 / scale.coerceAtLeast(1)
                    val plugged = i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
                    if (plugged || pct > 25) lowShown = false
                    else if (pct <= 20 && !lowShown) {
                        lowShown = true
                        if (!isInitialStickyBroadcast) IslandState.alert(Alert.LowBattery(pct))
                    }
                }
                AudioManager.RINGER_MODE_CHANGED_ACTION -> if (!isInitialStickyBroadcast) {
                    IslandState.alert(Alert.Ringer(i.getIntExtra(AudioManager.EXTRA_RINGER_MODE, AudioManager.RINGER_MODE_NORMAL)))
                }
            }
        }
    }

    private val audioCb = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>) {
            if (!audioReady) return
            val d = added.firstOrNull { it.isSink && it.type in HEADSET_TYPES } ?: return
            val now = SystemClock.elapsedRealtime()
            if (now - lastHeadphones < 4000) return
            lastHeadphones = now
            val name = d.productName?.toString()?.takeIf { it.isNotBlank() && it != Build.MODEL } ?: "Auriculares"
            IslandState.alert(Alert.Headphones(name))
        }
    }

    override fun onServiceConnected() {
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        prefs = Prefs(this)

        island = IslandView(this)
        islandBox = island
        lpI = overlayParams().apply { flags = flags or WLP.FLAG_WATCH_OUTSIDE_TOUCH }
        island.onWindowSize = { w, h ->
            // Misma paridad que la pantalla para que la píldora quede centrada al píxel.
            val sw = resources.displayMetrics.widthPixels
            lpI.width = w + (sw - w).mod(2); lpI.height = h
            update(islandBox, lpI)
        }
        wm.addView(islandBox, lpI)

        bubble = BubbleView(this)
        lpB = overlayParams().apply { flags = flags or WLP.FLAG_NOT_TOUCHABLE }
        wm.addView(bubble, lpB)

        position()
        controller = IslandController(this, prefs, island, bubble, this)
        prefs.sp.registerOnSharedPreferenceChangeListener(prefListener)

        val f = IntentFilter().apply {
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_BATTERY_CHANGED)
            addAction(AudioManager.RINGER_MODE_CHANGED_ACTION)
        }
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(receiver, f, RECEIVER_NOT_EXPORTED) else registerReceiver(receiver, f)

        (getSystemService(AUDIO_SERVICE) as AudioManager).registerAudioDeviceCallback(audioCb, main)
        main.postDelayed({ audioReady = true }, 2000)
        applyOrientation()
    }

    private fun overlayParams() = WLP(
        1, 1,
        WLP.TYPE_ACCESSIBILITY_OVERLAY,
        WLP.FLAG_NOT_FOCUSABLE or WLP.FLAG_LAYOUT_IN_SCREEN or WLP.FLAG_LAYOUT_NO_LIMITS,
        PixelFormat.TRANSLUCENT,
    ).apply {
        gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
        layoutInDisplayCutoutMode = if (Build.VERSION.SDK_INT >= 30) WLP.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                                    else WLP.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        if (Build.VERSION.SDK_INT >= 30) setFitInsetsTypes(0)
    }

    private fun dp(v: Number) = (this as Context).dp(v)

    /** Centra la isla sobre la cámara y aplica los ajustes de posición. */
    private fun position() {
        val h = dp(prefs.height)
        var centerY = dp(18).toFloat()
        var dx = 0
        if (Build.VERSION.SDK_INT >= 30) {
            val m = wm.currentWindowMetrics
            val hole = m.windowInsets.displayCutout?.boundingRectTop
            if (hole != null && !hole.isEmpty) {
                centerY = hole.exactCenterY()
                dx = (hole.exactCenterX() - m.bounds.width() / 2f).toInt()
            }
        }
        lpI.y = (centerY - h / 2f + dp(prefs.offsetY)).toInt().coerceAtLeast(0)
        lpI.x = dx + dp(prefs.offsetX)
        lpB.width = h; lpB.height = h
        lpB.y = lpI.y
        lpB.x = lpI.x + bubbleOffset
        update(islandBox, lpI)
        update(bubble, lpB)
    }

    private fun update(v: View, lp: WLP) { runCatching { wm.updateViewLayout(v, lp) } }

    private fun setTouchable(v: View, lp: WLP, t: Boolean) {
        val f = if (t) lp.flags and WLP.FLAG_NOT_TOUCHABLE.inv() else lp.flags or WLP.FLAG_NOT_TOUCHABLE
        if (f != lp.flags) { lp.flags = f; update(v, lp) }
    }

    override fun setIslandTouchable(t: Boolean) = setTouchable(islandBox, lpI, t && !hiddenByLandscape)

    override fun placeBubble(visible: Boolean, offsetFromCenter: Int) {
        if (visible == bubbleShown && offsetFromCenter == bubbleOffset) return
        bubbleShown = visible
        bubbleOffset = offsetFromCenter
        lpB.x = lpI.x + offsetFromCenter
        update(bubble, lpB)
        setTouchable(bubble, lpB, visible && !hiddenByLandscape)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        main.postDelayed({ position(); applyOrientation() }, 300)
    }

    private fun applyOrientation() {
        val hide = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE && prefs.on("hideLandscape")
        if (hide == hiddenByLandscape) return
        hiddenByLandscape = hide
        val vis = if (hide) View.GONE else View.VISIBLE
        islandBox.visibility = vis
        bubble.visibility = vis
        if (hide) { setTouchable(islandBox, lpI, false); setTouchable(bubble, lpB, false) }
        controller?.setHidden(hide)
    }

    private fun batteryPct() = (getSystemService(BATTERY_SERVICE) as BatteryManager).getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)

    private var lastPkg: String? = null
    private val homePkgs by lazy {
        packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0)
            .map { it.activityInfo.packageName }.toSet()
    }
    private val keyboardPkgs by lazy {
        runCatching { (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).enabledInputMethodList.map { it.packageName }.toSet() }
            .getOrDefault(emptySet())
    }

    /** Detecta cuando abres o cierras una app para el efecto "succión". */
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString() ?: return
        if (pkg == packageName || pkg == "com.android.systemui" || pkg in keyboardPkgs) return
        val prev = lastPkg
        lastPkg = pkg
        if (prev == null || prev == pkg || !prefs.on("appAnim")) return
        val toHome = pkg in homePkgs
        val fromHome = prev in homePkgs
        if (toHome && !fromHome) controller?.absorb()
        else if (fromHome && !toHome) controller?.release()
    }
    override fun onInterrupt() = Unit

    override fun onDestroy() {
        controller?.destroy()
        runCatching { prefs.sp.unregisterOnSharedPreferenceChangeListener(prefListener) }
        runCatching { unregisterReceiver(receiver) }
        runCatching { (getSystemService(AUDIO_SERVICE) as AudioManager).unregisterAudioDeviceCallback(audioCb) }
        runCatching { wm.removeView(islandBox) }
        runCatching { wm.removeView(bubble) }
        super.onDestroy()
    }

    companion object {
        private val HEADSET_TYPES = setOf(
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
            AudioDeviceInfo.TYPE_WIRED_HEADSET,
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
            AudioDeviceInfo.TYPE_USB_HEADSET,
            26, // TYPE_BLE_HEADSET
        )
    }
}
