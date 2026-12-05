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
    private lateinit var island: IslandView
    private lateinit var bubble: BubbleView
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

    // Ventana de DIBUJO: fija (ancho de pantalla), nunca se mueve ni cambia de tamaño y no recibe toques.
    private lateinit var stage: android.widget.FrameLayout
    private lateinit var goo: GooView
    private lateinit var lpStage: WLP
    // Ventanas de TOQUE: invisibles, del tamaño de la isla / la burbuja. Si Android anima su
    // movimiento no se nota, porque no se ven.
    private lateinit var islandPad: View
    private lateinit var bubblePad: View
    private lateinit var lpPad: WLP
    private lateinit var lpBubblePad: WLP
    private var islandRect = android.graphics.RectF()
    private var islandTouchable = true
    private var stageTop = 0
    private lateinit var ghost: GhostView

    @android.annotation.SuppressLint("ClickableViewAccessibility")
    override fun onServiceConnected() {
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        prefs = Prefs(this)

        island = IslandView(this)
        bubble = BubbleView(this)
        goo = GooView(this, island, bubble)
        ghost = GhostView(this, island).apply { visibility = View.GONE }
        stage = android.widget.FrameLayout(this).apply {
            clipChildren = false
            addView(island, android.widget.FrameLayout.LayoutParams(-1, -1))
            addView(goo, android.widget.FrameLayout.LayoutParams(-1, -1))
            addView(bubble, android.widget.FrameLayout.LayoutParams(dp(prefs.actHeight), dp(prefs.actHeight), Gravity.TOP or Gravity.START))
            addView(ghost, android.widget.FrameLayout.LayoutParams(-1, -1))
        }
        lpStage = overlayParams(touchable = false).apply {
            width = WLP.MATCH_PARENT
            // Toda la pantalla: la gota puede salir de cualquier icono (la ventana no recibe toques).
            height = if (Build.VERSION.SDK_INT >= 30) wm.currentWindowMetrics.bounds.height() else resources.displayMetrics.heightPixels
        }
        wm.addView(stage, lpStage)

        // Toques de la isla → se reenvían a la vista dibujada, en sus coordenadas.
        islandPad = View(this).apply {
            setOnTouchListener { _, ev ->
                val e = android.view.MotionEvent.obtain(ev)
                e.offsetLocation(islandRect.left, islandRect.top)
                island.dispatchTouchEvent(e)
                e.recycle()
                true
            }
        }
        lpPad = overlayParams(touchable = true).apply { flags = flags or WLP.FLAG_WATCH_OUTSIDE_TOUCH }
        wm.addView(islandPad, lpPad)

        bubblePad = View(this).apply {
            setOnTouchListener { _, ev -> bubble.dispatchTouchEvent(ev); true }
        }
        lpBubblePad = overlayParams(touchable = false)
        wm.addView(bubblePad, lpBubblePad)

        island.onTargetRect = { r -> islandRect = r; placeIslandPad() }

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

    private fun overlayParams(touchable: Boolean) = WLP(
        1, 1,
        WLP.TYPE_ACCESSIBILITY_OVERLAY,
        WLP.FLAG_NOT_FOCUSABLE or WLP.FLAG_LAYOUT_IN_SCREEN or WLP.FLAG_LAYOUT_NO_LIMITS or
            (if (touchable) 0 else WLP.FLAG_NOT_TOUCHABLE),
        PixelFormat.TRANSLUCENT,
    ).apply {
        gravity = Gravity.TOP or Gravity.START
        layoutInDisplayCutoutMode = if (Build.VERSION.SDK_INT >= 30) WLP.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                                    else WLP.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        if (Build.VERSION.SDK_INT >= 30) setFitInsetsTypes(0)
        // Sin animaciones de ventana del sistema.
        windowAnimations = 0
        runCatching {
            val f = WLP::class.java.getField("privateFlags")
            f.setInt(this, f.getInt(this) or 0x40) // PRIVATE_FLAG_NO_MOVE_ANIMATION
        }
    }

    private fun dp(v: Number) = (this as Context).dp(v)

    /** Coloca la isla sobre la cámara (solo se mueve el dibujo, no la ventana). */
    private fun position() {
        val ah = dp(prefs.actHeight)
        val h = maxOf(dp(prefs.height), ah)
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
        stageTop = (centerY - h / 2f + dp(prefs.offsetY)).toInt().coerceAtLeast(0)
        island.translationX = (dx + dp(prefs.offsetX)).toFloat()
        island.baseH = h.toFloat()
        bubble.translationY = (h - ah) / 2f
        if (lpStage.y != stageTop) { lpStage.y = stageTop; update(stage, lpStage) }
        val blp = bubble.layoutParams as android.widget.FrameLayout.LayoutParams
        if (blp.width != ah) { blp.width = ah; blp.height = ah; bubble.layoutParams = blp }
        placeIslandPad()
        placeBubble(bubbleShown, bubbleOffset, force = true)
    }

    private fun placeIslandPad() {
        lpPad.x = (islandRect.left + island.translationX).toInt()
        lpPad.y = stageTop + islandRect.top.toInt()
        lpPad.width = islandRect.width().toInt().coerceAtLeast(1)
        lpPad.height = islandRect.height().toInt().coerceAtLeast(1)
        setPadTouchable(islandPad, lpPad, islandTouchable && !hiddenByLandscape)
        update(islandPad, lpPad)
    }

    private fun update(v: View, lp: WLP) { runCatching { wm.updateViewLayout(v, lp) } }

    private fun setPadTouchable(v: View, lp: WLP, t: Boolean) {
        lp.flags = if (t) lp.flags and WLP.FLAG_NOT_TOUCHABLE.inv() else lp.flags or WLP.FLAG_NOT_TOUCHABLE
    }

    override fun setIslandTouchable(t: Boolean) {
        if (t == islandTouchable) return
        islandTouchable = t
        placeIslandPad()
    }

    override fun placeBubble(visible: Boolean, offsetFromCenter: Int) = placeBubble(visible, offsetFromCenter, false)

    override fun ghost(icon: android.graphics.drawable.Drawable?, absorb: Boolean, pkg: String) {
        if (hiddenByLandscape) return
        val sw = resources.displayMetrics.widthPixels.toFloat()
        val sh = screenH().toFloat()
        // Al cerrar, Samsung guarda la app en su icono: la gota sale justo de ahí hacia la isla.
        val r = iconBounds(pkg)
        val from = if (r != null && r.width() > 0) android.graphics.RectF(r).apply { offset(0f, -stageTop.toFloat()) }
                   else dp(60).toFloat().let { s -> android.graphics.RectF(sw / 2 - s / 2, sh * 0.5f - s / 2 - stageTop, sw / 2 + s / 2, sh * 0.5f + s / 2 - stageTop) }
        ghost.run(icon, from, absorb)
    }

    private fun screenH() = if (Build.VERSION.SDK_INT >= 30) wm.currentWindowMetrics.bounds.height() else resources.displayMetrics.heightPixels

    /** Busca el icono de la app en la pantalla de inicio (por su nombre) y devuelve dónde está. */
    private fun iconBounds(pkg: String): android.graphics.Rect? = runCatching {
        val label = packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString().trim()
        if (label.isEmpty()) return@runCatching null
        val root = rootInActiveWindow ?: return@runCatching null
        val queue = ArrayDeque<android.view.accessibility.AccessibilityNodeInfo>()
        queue.add(root)
        var best: android.graphics.Rect? = null
        var seen = 0
        while (queue.isNotEmpty() && seen < 600) {
            val n = queue.removeFirst(); seen++
            val t = (n.text ?: n.contentDescription)?.toString()?.trim()
            if (t != null && (t.equals(label, true) || t.startsWith("$label,", true) || t.startsWith("$label ", true))) {
                val b = android.graphics.Rect(); n.getBoundsInScreen(b)
                if (b.width() > dp(24) && b.height() > dp(24) && n.isVisibleToUser) {
                    // El nodo suele incluir el nombre debajo: nos quedamos con el cuadrado del icono.
                    val s = minOf(b.width(), b.height(), dp(64))
                    best = android.graphics.Rect(b.centerX() - s / 2, b.top + dp(4), b.centerX() + s / 2, b.top + dp(4) + s)
                    break
                }
            }
            for (i in 0 until n.childCount) n.getChild(i)?.let { queue.add(it) }
        }
        best
    }.getOrNull()

    private fun placeBubble(visible: Boolean, offsetFromCenter: Int, force: Boolean) {
        if (bubbleShown) goo.kick(700)
        if (!force && visible == bubbleShown && offsetFromCenter == bubbleOffset) return
        val wasShown = bubbleShown
        bubbleShown = visible
        bubbleOffset = offsetFromCenter
        val size = dp(prefs.actHeight)
        val center = resources.displayMetrics.widthPixels / 2f + island.translationX
        val x = center + offsetFromCenter - size / 2f
        // Posición "dentro" de la isla: de ahí sale y ahí vuelve la gota.
        val inside = center + offsetFromCenter - size * 1.6f
        val ease = android.view.animation.PathInterpolator(0.2f, 0f, 0f, 1f)
        bubble.animate().cancel()
        when {
            force -> { bubble.translationX = if (visible) x else inside; bubble.alpha = if (visible) 1f else 0f }
            visible && !wasShown -> {
                // Aparece: nace pegada a la isla y se separa como una gota.
                bubble.translationX = inside
                bubble.alpha = 1f
                bubble.animate().translationX(x).setStartDelay(60).setDuration(700).setInterpolator(ease).start()
                goo.kick(1000)
            }
            !visible && wasShown -> {
                // Desaparece: vuelve hacia la isla y se funde con ella.
                bubble.animate().translationX(inside).setStartDelay(0).setDuration(420).setInterpolator(ease)
                    .withEndAction { bubble.alpha = 0f; bubble.clear() }.start()
                goo.kick(600)
            }
            else -> {
                bubble.animate().translationX(x).setStartDelay(0).setDuration(420).setInterpolator(ease).start()
                goo.kick(600)
            }
        }
        lpBubblePad.x = x.toInt(); lpBubblePad.y = stageTop + bubble.translationY.toInt()
        lpBubblePad.width = size; lpBubblePad.height = size
        setPadTouchable(bubblePad, lpBubblePad, visible && !hiddenByLandscape)
        update(bubblePad, lpBubblePad)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        main.postDelayed({ position(); applyOrientation() }, 300)
    }

    private fun applyOrientation() {
        val hide = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE && prefs.on("hideLandscape")
        if (hide == hiddenByLandscape) return
        hiddenByLandscape = hide
        stage.visibility = if (hide) View.GONE else View.VISIBLE
        placeIslandPad()
        placeBubble(bubbleShown, bubbleOffset, force = true)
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
        if (pkg == lastPkg) return
        lastPkg = pkg
        controller?.setForeground(pkg)
    }
    override fun onInterrupt() = Unit

    override fun onDestroy() {
        controller?.destroy()
        runCatching { prefs.sp.unregisterOnSharedPreferenceChangeListener(prefListener) }
        runCatching { unregisterReceiver(receiver) }
        runCatching { (getSystemService(AUDIO_SERVICE) as AudioManager).unregisterAudioDeviceCallback(audioCb) }
        runCatching { wm.removeView(stage) }
        runCatching { wm.removeView(islandPad) }
        runCatching { wm.removeView(bubblePad) }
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
