package com.island.s26

import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.media.AudioManager
import android.os.BatteryManager
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** Ajustes con el aspecto de los Ajustes de iPhone. Cada cambio se aplica al momento sobre la isla. */
class MainActivity : Activity() {

    private lateinit var prefs: Prefs
    private lateinit var notifRow: TextView
    private lateinit var a11yRow: TextView
    private val refreshers = ArrayList<() -> Unit>()

    /** Icono y color de cada función, como los cuadraditos de colores de iPhone. */
    private val featureIcons = mapOf(
        "notifs" to (R.drawable.ic_bell to Ios.RED),
        "music" to (R.drawable.ic_music to Ios.PINK),
        "samsungMusic" to (R.drawable.ic_speaker to Ios.INDIGO),
        "pausedMusic" to (R.drawable.ic_pause to Ios.GRAY),
        "calls" to (R.drawable.ic_phone to Ios.GREEN),
        "timers" to (R.drawable.ic_timer to Ios.ORANGE),
        "live" to (R.drawable.ic_bolt to Ios.GREEN),
        "nav" to (R.drawable.ic_nav to Ios.BLUE),
        "battery" to (R.drawable.ic_bolt to Ios.GREEN),
        "ringer" to (R.drawable.ic_bell_off to Ios.RED),
        "headphones" to (R.drawable.ic_headphones to Ios.BLUE),
        "showIdle" to (R.drawable.ic_rec to Ios.GRAY),
        "hideForeground" to (R.drawable.ic_next to Ios.PURPLE),
        "suction" to (R.drawable.ic_prev to Ios.INDIGO),
        "hideLandscape" to (R.drawable.ic_play to Ios.GRAY),
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        window.decorView.setBackgroundColor(Ios.BG)
        window.statusBarColor = Ios.BG
        window.navigationBarColor = Ios.BG
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            val f = android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
            window.insetsController?.setSystemBarsAppearance(f, f)
        }
        val root = column().apply { setPadding(dp(16), dp(52), dp(16), dp(48)) }

        root.addView(label(34f, Ios.TEXT, bold = true).apply { text = "Dynamic Island" }, lp(-1, -2).apply { marginStart = dp(4) })
        root.addView(label(15f, Ios.SUB).apply {
            maxLines = 4
            text = "Toca para abrir la app · Mantén pulsado para expandir · Desliza a los lados para cambiar de actividad · Desliza hacia arriba para cerrar."
        }, lp(-1, -2).apply { topMargin = dp(4); marginStart = dp(4) })

        section(root, "Permisos")
        card(root).apply {
            notifRow = navRow(this, R.drawable.ic_bell, Ios.RED, "Acceso a notificaciones") { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
            divider(this, true)
            a11yRow = navRow(this, R.drawable.ic_rec, Ios.BLUE, "Accesibilidad") { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        }

        section(root, "Isla en reposo")
        card(root).apply {
            slider(this, "Ancho", Prefs.W, 30, 240)
            divider(this)
            slider(this, "Alto", Prefs.H, 14, 64)
        }
        footer(root, "Cuando no hay ninguna actividad. No cambia el tamaño de la isla con música, temporizador, etc.")

        section(root, "Isla con actividad")
        card(root).apply {
            slider(this, "Ancho", Prefs.AW, 30, 240)
            divider(this)
            slider(this, "Alto", Prefs.AH, 14, 64)
        }

        section(root, "Posición")
        card(root).apply {
            slider(this, "Horizontal", Prefs.X, -100, 100)
            divider(this)
            slider(this, "Vertical", Prefs.Y, -40, 100)
        }
        footer(root, "Mientras ajustas, la isla se ve con borde blanco para alinearla con la cámara.")

        section(root, "Funciones")
        card(root).apply {
            Prefs.FEATURES.forEachIndexed { i, f ->
                if (i > 0) divider(this, true)
                toggle(this, f)
            }
        }

        section(root, "Notificaciones")
        card(root).apply {
            segmented(this, "Estilo", Prefs.N_STYLE, listOf("Isla", "Mini", "Texto"))
            divider(this)
            slider(this, "Bajar debajo de la cámara", Prefs.N_Y, 0, 160)
            divider(this)
            slider(this, "Mover ← →", Prefs.N_X, -150, 150)
            divider(this)
            slider(this, "Ancho", Prefs.N_W, 140, 400)
            divider(this)
            slider(this, "Tamaño del texto", Prefs.N_TEXT, 9, 20)
            divider(this)
            segmented(this, "Fondo", Prefs.N_BG, listOf("Sólido", "Blur", "Transparente"))
            divider(this)
            colorChips(this, "Color del fondo", Prefs.N_COLOR, Prefs.NOTIF_COLORS)
            divider(this)
            slider(this, "Intensidad del blur", Prefs.N_BLUR, 0, 60)
            divider(this)
            slider(this, "Opacidad del color (%)", Prefs.N_ALPHA, 0, 100)
            divider(this)
            slider(this, "Segundos en pantalla", Prefs.SECS, 2, 10)
            divider(this)
            navRow(this, R.drawable.ic_bell, Ios.ORANGE, "Elegir apps") { startActivity(Intent(this@MainActivity, AppsActivity::class.java)) }
        }
        footer(root, "Blur: difumina lo que hay detrás (tu fondo o la app), como el cristal de iPhone; con poca opacidad se ve más el blur. Mini: una pastilla pequeña bajo la cámara, sin la isla. Texto: solo las letras. Isla: la tarjeta negra como en iPhone. Al mover cualquier ajuste verás una vista previa.")

        section(root, "Destello al abrir y cerrar apps")
        card(root).apply {
            segmented(this, "Tipo", Prefs.FLASH, listOf("Brillo + onda", "Onda", "Brillo", "Pulso"))
            divider(this)
            slider(this, "Alcance de la onda", Prefs.FLASH_SIZE, 6, 70)
            divider(this)
            segmented(this, "Color", Prefs.FLASH_COLOR, listOf("Actividad", "Blanco", "Acento"))
        }
        footer(root, "Se activa o desactiva en Funciones. Al cambiar algo verás el destello en la isla.")

        section(root, "Animaciones")
        card(root).apply {
            segmented(this, "Velocidad", Prefs.SPEED, listOf("Lenta", "Normal", "Rápida"))
        }

        section(root, "Color de la música")
        card(root).apply { accentPicker(this) }
        footer(root, "Automático toma el color de la carátula, como en iPhone.")

        section(root, "Probar")
        card(root).apply {
            val tests = listOf<Pair<String, () -> Unit>>(
                "Notificación" to {
                    IslandState.alert(Alert.Notif(getDrawable(R.mipmap.ic_launcher), "Dynamic Island", "¡Hola! 👋", "Así se ven tus notificaciones", null))
                },
                "Carga" to { IslandState.alert(Alert.Charging(batteryPct())) },
                "Silencio" to { IslandState.alert(Alert.Ringer(AudioManager.RINGER_MODE_SILENT)) },
                "Auriculares" to { IslandState.alert(Alert.Headphones("Mis auriculares")) },
                "Temporizador" to {
                    IslandState.put(demoAct("demo_timer", Kind.TIMER, "Temporizador", System.currentTimeMillis() + 60_000, countDown = true))
                    IslandState.removeLater("demo_timer", 60_000)
                },
                "Llamada" to {
                    IslandState.put(demoAct("demo_call", Kind.INCOMING, "Llamada de prueba", System.currentTimeMillis(), countDown = false))
                    IslandState.removeLater("demo_call", 10_000)
                },
            )
            tests.forEachIndexed { i, (name, fn) ->
                if (i > 0) divider(this)
                buttonRow(this, name, Ios.BLUE, fn)
            }
        }

        section(root, "Diagnóstico")
        card(root).apply {
            buttonRow(this, "Ver notificaciones detectadas", Ios.BLUE) { showDiag() }
        }
        footer(root, "Si el temporizador u otra app no sale en la isla: ponlo en marcha, vuelve aquí, toca esto y mándale una captura a quien te ayuda.")
        footer(root, "Pantalla siempre activa (AOD): Android no deja que ninguna app dibuje sobre ella. La isla aparece en la pantalla de bloqueo al encenderla.")

        card(root).apply {
            buttonRow(this, "Restablecer ajustes", Ios.RED, center = true) { prefs.reset(); refreshers.forEach { it() } }
        }.also { (it.layoutParams as LinearLayout.LayoutParams).topMargin = dp(32) }

        setContentView(ScrollView(this).apply {
            setBackgroundColor(Ios.BG)
            isFillViewport = true
            addView(root)
        })
    }

    override fun onResume() {
        super.onResume()
        setStatus(notifRow, isEnabled("enabled_notification_listeners", IslandNotificationService::class.java))
        setStatus(a11yRow, isEnabled(Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, IslandAccessibilityService::class.java))
    }

    private fun isEnabled(setting: String, cls: Class<*>) =
        Settings.Secure.getString(contentResolver, setting)?.contains(ComponentName(this, cls).flattenToString()) == true

    private fun setStatus(t: TextView, on: Boolean) {
        t.text = if (on) "Activado" else "Desactivado"
        t.setTextColor(if (on) Ios.SUB else Ios.RED)
    }

    private fun showDiag() {
        val txt = Diag.text()
        val tv = label(12f, Ios.TEXT).apply {
            maxLines = 400; text = txt; setTextIsSelectable(true)
            typeface = android.graphics.Typeface.MONOSPACE
            setPadding(dp(20), dp(12), dp(20), dp(12))
        }
        android.app.AlertDialog.Builder(this)
            .setTitle("Notificaciones permanentes")
            .setView(ScrollView(this).apply { addView(tv) })
            .setPositiveButton("Copiar") { _, _ ->
                (getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager)
                    .setPrimaryClip(android.content.ClipData.newPlainText("diagnóstico", txt))
            }
            .setNegativeButton("Cerrar", null)
            .show()
    }

    private fun demoAct(key: String, kind: Kind, title: String, whenMs: Long, countDown: Boolean) = LiveAct(
        key = key, pkg = packageName, kind = kind, appIcon = getDrawable(R.mipmap.ic_launcher), avatar = null,
        appName = "Dynamic Island", title = title, text = if (kind == Kind.TIMER) "Prueba de 1 minuto" else "",
        chrono = kind == Kind.TIMER, whenMs = whenMs, countDown = countDown, intent = null,
    )

    private fun batteryPct() = (getSystemService(BATTERY_SERVICE) as BatteryManager).getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)

    // ------------------------------------------------------------ piezas de la UI (estilo iOS)

    private fun lp(w: Int, h: Int, weight: Float = 0f) = LinearLayout.LayoutParams(w, h, weight)

    private fun section(root: LinearLayout, title: String) {
        root.addView(label(13f, Ios.HEADER).apply { text = title.uppercase() }, lp(-1, -2).apply { topMargin = dp(30); bottomMargin = dp(7); marginStart = dp(16) })
    }

    private fun footer(root: LinearLayout, text: String) {
        root.addView(label(13f, Ios.HEADER).apply { this.text = text; maxLines = 5 }, lp(-1, -2).apply { topMargin = dp(7); marginStart = dp(16); marginEnd = dp(16) })
    }

    private fun card(root: LinearLayout) = column().apply {
        background = roundBg(Ios.CARD, dp(12).toFloat())
        clipToOutline = true
        root.addView(this, lp(-1, -2))
    }

    /** Separador fino; con icono empieza después del cuadradito, como en iOS. */
    private fun divider(card: LinearLayout, afterIcon: Boolean = false) {
        card.addView(View(this).apply { setBackgroundColor(Ios.SEP) }, lp(-1, 1).apply { marginStart = dp(if (afterIcon) 58 else 16) })
    }

    private fun iconSquare(res: Int, color: Int) = tinted(res, Color.WHITE).apply {
        background = roundBg(color, dp(7).toFloat())
        val p = dp(5); setPadding(p, p, p, p)
    }

    private fun pressable(v: View) {
        v.isClickable = true
        v.background = android.graphics.drawable.RippleDrawable(ColorStateList.valueOf(0x14000000), null, android.graphics.drawable.ColorDrawable(Color.WHITE))
    }

    private fun accentPicker(card: LinearLayout) {
        val r = row(Gravity.CENTER).apply { setPadding(dp(10), dp(14), dp(10), dp(14)) }
        val chips = ArrayList<View>()
        fun mark() = chips.forEachIndexed { i, v ->
            val sel = prefs.int(Prefs.ACCENT) == i
            v.animate().scaleX(if (sel) 1f else 0.82f).scaleY(if (sel) 1f else 0.82f).setDuration(200).start()
            v.foreground = if (sel) android.graphics.drawable.GradientDrawable().apply {
                shape = android.graphics.drawable.GradientDrawable.OVAL; setStroke(dp(3), Color.WHITE)
            } else null
            v.elevation = if (sel) dp(3).toFloat() else 0f
        }
        Prefs.ACCENTS.forEachIndexed { i, c ->
            val v = if (i == 0) label(10f, Color.WHITE, bold = true).apply {
                text = "AUTO"; gravity = Gravity.CENTER
                background = android.graphics.drawable.GradientDrawable(
                    android.graphics.drawable.GradientDrawable.Orientation.TL_BR,
                    intArrayOf(0xFFFF9F0A.toInt(), 0xFFBF5AF2.toInt(), 0xFF0A84FF.toInt()),
                ).apply { shape = android.graphics.drawable.GradientDrawable.OVAL }
            } else View(this).apply {
                background = circleBg(c).apply { if (c == Color.WHITE) setStroke(dp(1), Ios.SEP) }
            }
            v.outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
            v.setOnClickListener { prefs.setInt(Prefs.ACCENT, i); mark() }
            chips.add(v)
            r.addView(v, lp(dp(36), dp(36)).apply { setMargins(dp(5), 0, dp(5), 0) })
        }
        refreshers.add(::mark)
        mark()
        card.addView(r)
    }

    private fun navRow(card: LinearLayout, icon: Int, color: Int, title: String, onClick: () -> Unit): TextView {
        val r = row().apply { setPadding(dp(14), 0, dp(14), 0); minimumHeight = dp(48); setOnClickListener { onClick() } }
        pressable(r)
        r.addView(iconSquare(icon, color), lp(dp(29), dp(29)).apply { marginEnd = dp(15) })
        r.addView(label(17f, Ios.TEXT).apply { text = title }, lp(0, -2, 1f))
        val status = label(17f, Ios.SUB)
        r.addView(status)
        r.addView(label(20f, 0xFFC4C4C7.toInt()).apply { text = "›" }, lp(-2, -2).apply { marginStart = dp(8) })
        card.addView(r, lp(-1, dp(48)))
        return status
    }

    private fun buttonRow(card: LinearLayout, title: String, color: Int, onClick: () -> Unit) = buttonRow(card, title, color, false, onClick)

    private fun buttonRow(card: LinearLayout, title: String, color: Int, center: Boolean, onClick: () -> Unit) {
        val t = label(17f, color).apply {
            text = title
            gravity = (if (center) Gravity.CENTER else Gravity.START) or Gravity.CENTER_VERTICAL
            setPadding(dp(16), 0, dp(16), 0)
            setOnClickListener { onClick() }
        }
        pressable(t)
        card.addView(t, lp(-1, dp(48)))
    }

    private fun toggle(card: LinearLayout, f: Prefs.Feature) {
        val r = row().apply { setPadding(dp(14), dp(6), dp(10), dp(6)); minimumHeight = dp(48) }
        val (res, color) = featureIcons[f.key] ?: (R.drawable.ic_rec to Ios.GRAY)
        r.addView(iconSquare(res, color), lp(dp(29), dp(29)).apply { marginEnd = dp(15) })
        r.addView(label(17f, Ios.TEXT).apply { text = f.label; maxLines = 2 }, lp(0, -2, 1f))
        val sw = IosSwitch(this).apply {
            checked = prefs.on(f.key)
            onChange = { prefs.setOn(f.key, it) }
        }
        r.setOnClickListener { sw.toggle() }
        refreshers.add { sw.checked = prefs.on(f.key) }
        r.addView(sw)
        card.addView(r)
    }

    private fun slider(card: LinearLayout, title: String, key: String, min: Int, max: Int) {
        val box = column().apply { setPadding(dp(16), dp(12), dp(12), dp(6)) }
        val head = row()
        head.addView(label(17f, Ios.TEXT).apply { text = title }, lp(0, -2, 1f))
        val value = label(17f, Ios.SUB).apply { tabular() }
        head.addView(value, lp(-2, -2).apply { marginEnd = dp(10) })
        // Stepper − | + de iOS.
        val step = row().apply { background = roundBg(Ios.FILL, dp(8).toFloat()) }
        fun half(t: String, d: Int) = label(20f, Ios.TEXT).apply {
            text = t; gravity = Gravity.CENTER
            setOnClickListener { prefs.setInt(key, (prefs.int(key) + d).coerceIn(min, max)) }
        }.also { pressableClear(it) }
        step.addView(half("−", -1), lp(dp(46), dp(32)))
        step.addView(View(this).apply { setBackgroundColor(0x33000000) }, lp(1, dp(18)))
        step.addView(half("+", 1), lp(dp(46), dp(32)))
        head.addView(step)
        box.addView(head)

        val s = IosSlider(this).apply { this.min = min; this.max = max }
        s.onChange = { prefs.setInt(key, it) }
        box.addView(s, lp(-1, -2).apply { topMargin = dp(4) })
        fun refresh() { val v = prefs.int(key); value.text = v.toString(); s.value = v }
        refresh()
        refreshers.add(::refresh)
        val l = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, k -> if (k == key || k == null) refresh() }
        listeners.add(l)
        prefs.sp.registerOnSharedPreferenceChangeListener(l)
        card.addView(box)
    }

    private val listeners = ArrayList<android.content.SharedPreferences.OnSharedPreferenceChangeListener>()

    /** Fila de círculos de colores para elegir uno. */
    private fun colorChips(card: LinearLayout, title: String, key: String, colors: List<Int>) {
        val box = column().apply { setPadding(dp(16), dp(12), dp(12), dp(12)) }
        box.addView(label(17f, Ios.TEXT).apply { text = title })
        val r = row(Gravity.START or Gravity.CENTER_VERTICAL)
        val chips = colors.mapIndexed { i, c ->
            View(this).apply {
                background = circleBg(c).apply { setStroke(dp(1), 0x22000000) }
                outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
                setOnClickListener { prefs.setInt(key, i) }
            }.also { r.addView(it, lp(dp(30), dp(30)).apply { setMargins(dp(3), 0, dp(6), 0) }) }
        }
        fun refresh() {
            chips.forEachIndexed { i, v ->
                val sel = prefs.int(key) == i
                v.foreground = if (sel) android.graphics.drawable.GradientDrawable().apply {
                    shape = android.graphics.drawable.GradientDrawable.OVAL; setStroke(dp(3), Ios.BLUE)
                } else null
                v.animate().scaleX(if (sel) 1.1f else 0.92f).scaleY(if (sel) 1.1f else 0.92f).setDuration(180).start()
            }
        }
        refresh(); refreshers.add(::refresh)
        val l = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, k -> if (k == key || k == null) refresh() }
        listeners.add(l); prefs.sp.registerOnSharedPreferenceChangeListener(l)
        box.addView(android.widget.HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(r) }, lp(-1, -2).apply { topMargin = dp(10) })
        card.addView(box)
    }

    /** Control segmentado de iOS: varias opciones en una barra gris con la elegida en blanco. */
    private fun segmented(card: LinearLayout, title: String, key: String, options: List<String>) {
        val box = column().apply { setPadding(dp(16), dp(12), dp(16), dp(12)) }
        box.addView(label(17f, Ios.TEXT).apply { text = title })
        val bar = row().apply { background = roundBg(Ios.FILL, dp(9).toFloat()); setPadding(dp(2), dp(2), dp(2), dp(2)) }
        val segs = options.mapIndexed { i, o ->
            label(13f, Ios.TEXT).apply {
                text = o; gravity = Gravity.CENTER
                setOnClickListener { prefs.setInt(key, i) }
            }.also { bar.addView(it, lp(0, dp(30), 1f)) }
        }
        fun refresh() {
            val v = prefs.int(key)
            segs.forEachIndexed { i, t ->
                val sel = i == v
                t.background = if (sel) roundBg(Color.WHITE, dp(7).toFloat()) else null
                t.elevation = if (sel) dp(1).toFloat() else 0f
                t.typeface = android.graphics.Typeface.create("sans-serif", if (sel) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL)
            }
        }
        refresh()
        refreshers.add(::refresh)
        val l = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, k -> if (k == key || k == null) refresh() }
        listeners.add(l)
        prefs.sp.registerOnSharedPreferenceChangeListener(l)
        box.addView(bar, lp(-1, -2).apply { topMargin = dp(10) })
        card.addView(box)
    }

    override fun onDestroy() {
        listeners.forEach { prefs.sp.unregisterOnSharedPreferenceChangeListener(it) }
        super.onDestroy()
    }

    private fun pressableClear(v: View) {
        v.isClickable = true
        v.background = android.graphics.drawable.RippleDrawable(ColorStateList.valueOf(0x1A000000), null, android.graphics.drawable.ColorDrawable(Color.WHITE))
    }
}
