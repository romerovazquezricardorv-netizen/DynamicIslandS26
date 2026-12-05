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
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView

/** Ajustes al estilo iOS. Cada cambio se aplica al momento sobre la isla. */
class MainActivity : Activity() {

    private lateinit var prefs: Prefs

    // Paleta beige clara
    private val BG = 0xFFF4EEE3.toInt()
    private val CARD = 0xFFFFFCF6.toInt()
    private val FILL = 0xFFEDE4D6.toInt()
    private val DIV = 0xFFE8DFD1.toInt()
    private val TEXT = 0xFF2B241D.toInt()
    private val SUB = 0xFF8B8176.toInt()
    private val ACCENT = 0xFFA87B4F.toInt()
    private lateinit var notifRow: TextView
    private lateinit var a11yRow: TextView
    private val refreshers = ArrayList<() -> Unit>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        window.decorView.setBackgroundColor(BG)
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            window.insetsController?.setSystemBarsAppearance(
                android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS,
                android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS,
            )
        }
        val root = column().apply { setPadding(dp(16), dp(56), dp(16), dp(40)) }

        root.addView(label(34f, TEXT, bold = true).apply { text = "Dynamic Island" })
        root.addView(label(14f, SUB).apply {
            maxLines = 4
            text = "Toca la isla para abrir la app · Mantén pulsado para expandir · Desliza hacia arriba para cerrar · Mantén pulsada la isla vacía para volver aquí."
        }, lp(-1, -2).apply { topMargin = dp(6) })

        // Permisos
        section(root, "PERMISOS")
        card(root).apply {
            notifRow = navRow(this, "Acceso a notificaciones") { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
            divider(this)
            a11yRow = navRow(this, "Accesibilidad") { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        }

        // Tamaño y posición
        section(root, "TAMAÑO Y POSICIÓN")
        card(root).apply {
            stepper(this, "Ancho", Prefs.W, 30, 240)
            divider(this)
            stepper(this, "Alto", Prefs.H, 14, 64)
            divider(this)
            stepper(this, "Mover ← →", Prefs.X, -100, 100)
            divider(this)
            stepper(this, "Mover ↑ ↓", Prefs.Y, -40, 100)
        }
        footer(root, "Mientras ajustas, la isla se ve con borde blanco y semitransparente para que la alinees con la cámara.")

        // Funciones
        section(root, "FUNCIONES")
        card(root).apply {
            Prefs.FEATURES.forEachIndexed { i, f ->
                if (i > 0) divider(this)
                toggle(this, f)
            }
        }

        section(root, "NOTIFICACIONES")
        card(root).apply {
            stepper(this, "Segundos en pantalla", Prefs.SECS, 2, 10)
            divider(this)
            navRow(this, "Elegir apps") { startActivity(android.content.Intent(this@MainActivity, AppsActivity::class.java)) }
                .apply { text = "›"; textSize = 22f }
        }

        section(root, "COLOR DE LA MÚSICA")
        card(root).apply { accentPicker(this) }
        footer(root, "Automático toma el color de la carátula, como en iPhone. La isla siempre es negra para tapar la cámara.")
        footer(root, "Pantalla siempre activa (AOD): Android no deja que ninguna app dibuje sobre ella, ni siquiera con accesibilidad. La isla sí aparece en la pantalla de bloqueo en cuanto la enciendes.")

        // Pruebas
        section(root, "PROBAR")
        card(root).apply {
            setPadding(dp(10), dp(10), dp(10), dp(10))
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
            tests.chunked(2).forEach { pair ->
                val r = row()
                pair.forEach { (name, fn) ->
                    r.addView(pill(name, onClick = fn), lp(0, dp(44), 1f).apply { setMargins(dp(4), dp(4), dp(4), dp(4)) })
                }
                addView(r, lp(-1, -2))
            }
        }
        footer(root, "Con el temporizador de prueba activo, pon música para ver la burbuja de la segunda actividad.")

        root.addView(pill("Restablecer ajustes", Col.RED) {
            prefs.reset(); refreshers.forEach { it() }
        }, lp(-1, dp(48)).apply { topMargin = dp(24) })

        setContentView(ScrollView(this).apply {
            setBackgroundColor(BG)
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
        t.text = if (on) "Activado ✓" else "Activar ›"
        t.setTextColor(if (on) Col.GREEN else ACCENT)
    }

    private fun demoAct(key: String, kind: Kind, title: String, whenMs: Long, countDown: Boolean) = LiveAct(
        key = key, pkg = packageName, kind = kind, appIcon = getDrawable(R.mipmap.ic_launcher), avatar = null,
        appName = "Dynamic Island", title = title, text = if (kind == Kind.TIMER) "Prueba de 1 minuto" else "",
        chrono = kind == Kind.TIMER, whenMs = whenMs, countDown = countDown, intent = null,
    )

    private fun batteryPct() = (getSystemService(BATTERY_SERVICE) as BatteryManager).getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)

    // ------------------------------------------------------------ piezas de la UI

    private fun lp(w: Int, h: Int, weight: Float = 0f) = LinearLayout.LayoutParams(w, h, weight)

    private fun section(root: LinearLayout, title: String) {
        root.addView(label(13f, SUB).apply { text = title }, lp(-1, -2).apply { topMargin = dp(28); bottomMargin = dp(8); marginStart = dp(16) })
    }

    private fun footer(root: LinearLayout, text: String) {
        root.addView(label(13f, SUB).apply { this.text = text; maxLines = 4 }, lp(-1, -2).apply { topMargin = dp(8); marginStart = dp(16); marginEnd = dp(16) })
    }

    private fun card(root: LinearLayout) = column().apply {
        background = roundBg(CARD, dp(16).toFloat())
        elevation = dp(1).toFloat()
        root.addView(this, lp(-1, -2))
    }

    private fun divider(card: LinearLayout) {
        card.addView(View(this).apply { setBackgroundColor(DIV) }, lp(-1, 1).apply { marginStart = dp(16) })
    }

    private fun accentPicker(card: LinearLayout) {
        val r = row(Gravity.CENTER).apply { setPadding(dp(10), dp(14), dp(10), dp(14)) }
        val chips = ArrayList<View>()
        fun mark() = chips.forEachIndexed { i, v ->
            v.animate().scaleX(if (prefs.int(Prefs.ACCENT) == i) 1.15f else 0.9f).scaleY(if (prefs.int(Prefs.ACCENT) == i) 1.15f else 0.9f).setDuration(180).start()
            v.alpha = if (prefs.int(Prefs.ACCENT) == i) 1f else 0.55f
        }
        Prefs.ACCENTS.forEachIndexed { i, c ->
            val v = if (i == 0) label(11f, TEXT, bold = true).apply {
                text = "AUTO"; gravity = Gravity.CENTER
                background = android.graphics.drawable.GradientDrawable(
                    android.graphics.drawable.GradientDrawable.Orientation.TL_BR,
                    intArrayOf(0xFFFF9F0A.toInt(), 0xFFBF5AF2.toInt(), 0xFF0A84FF.toInt()),
                ).apply { shape = android.graphics.drawable.GradientDrawable.OVAL }
                setTextColor(Color.WHITE)
            } else View(this).apply {
                background = circleBg(c).apply { if (c == Color.WHITE) setStroke(dp(1), DIV) }
            }
            v.setOnClickListener { prefs.setInt(Prefs.ACCENT, i); mark() }
            chips.add(v)
            r.addView(v, lp(dp(36), dp(36)).apply { setMargins(dp(5), 0, dp(5), 0) })
        }
        refreshers.add(::mark)
        mark()
        card.addView(r)
    }

    private fun navRow(card: LinearLayout, title: String, onClick: () -> Unit): TextView {
        val r = row().apply { setPadding(dp(16), dp(14), dp(16), dp(14)); isClickable = true; setOnClickListener { onClick() } }
        r.addView(label(17f, TEXT).apply { text = title }, lp(0, -2, 1f))
        val status = label(16f, ACCENT)
        r.addView(status)
        card.addView(r)
        return status
    }

    private fun toggle(card: LinearLayout, f: Prefs.Feature) {
        val r = row().apply { setPadding(dp(16), dp(8), dp(12), dp(8)) }
        r.addView(label(16f, TEXT).apply { text = f.label; maxLines = 2 }, lp(0, -2, 1f))
        val sw = Switch(this).apply {
            thumbTintList = ColorStateList.valueOf(Color.WHITE)
            trackTintList = ColorStateList(arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()), intArrayOf(Col.GREEN, 0xFFDCD3C5.toInt()))
            isChecked = prefs.on(f.key)
            setOnCheckedChangeListener { _, v -> prefs.setOn(f.key, v) }
        }
        refreshers.add { sw.isChecked = prefs.on(f.key) }
        r.addView(sw)
        card.addView(r)
    }

    private fun stepper(card: LinearLayout, title: String, key: String, min: Int, max: Int) {
        val box = column().apply { setPadding(dp(16), dp(12), dp(12), dp(8)) }
        val head = row()
        head.addView(label(16f, TEXT).apply { text = title }, lp(0, -2, 1f))
        val value = label(16f, SUB).apply { tabular() }
        head.addView(value)
        box.addView(head)

        val ctl = row()
        val seek = SeekBar(this).apply {
            this.max = max - min
            progressTintList = ColorStateList.valueOf(ACCENT)
            progressBackgroundTintList = ColorStateList.valueOf(0xFFD9CFBF.toInt())
            thumbTintList = ColorStateList.valueOf(ACCENT)
        }
        fun refresh() {
            val v = prefs.int(key)
            value.text = v.toString()
            if (seek.progress != v - min) seek.progress = v - min
        }
        fun set(v: Int) { prefs.setInt(key, v.coerceIn(min, max)); refresh() }
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar, p: Int, fromUser: Boolean) { if (fromUser) set(p + min) }
            override fun onStartTrackingTouch(s: SeekBar) = Unit
            override fun onStopTrackingTouch(s: SeekBar) = Unit
        })
        ctl.addView(round("−") { set(prefs.int(key) - 1) })
        ctl.addView(seek, lp(0, -2, 1f))
        ctl.addView(round("+") { set(prefs.int(key) + 1) })
        box.addView(ctl, lp(-1, -2).apply { topMargin = dp(6) })
        refresh()
        refreshers.add(::refresh)
        card.addView(box)
    }

    private fun round(t: String, onClick: () -> Unit) = label(22f, TEXT).apply {
        text = t
        gravity = Gravity.CENTER
        background = circleBg(FILL)
        layoutParams = lp(dp(40), dp(40))
        isClickable = true
        setOnClickListener { onClick() }
    }

    private fun pill(t: String, color: Int = TEXT, onClick: () -> Unit) = label(15f, color).apply {
        text = t
        gravity = Gravity.CENTER
        background = roundBg(FILL, dp(12).toFloat())
        isClickable = true
        setOnClickListener {
            animate().scaleX(0.95f).scaleY(0.95f).setDuration(80).withEndAction { animate().scaleX(1f).scaleY(1f).setDuration(150).start() }.start()
            onClick()
        }
    }
}
