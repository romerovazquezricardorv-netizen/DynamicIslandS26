package com.island.s26

import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView

/** Pantalla de configuración: permisos + ajustes de tamaño y posición. */
class MainActivity : Activity() {

    private lateinit var prefs: Prefs
    private lateinit var status: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        val d = resources.displayMetrics.density
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((24 * d).toInt(), (64 * d).toInt(), (24 * d).toInt(), (24 * d).toInt())
            setBackgroundColor(Color.parseColor("#101012"))
        }
        fun text(s: String, size: Float = 15f, color: Int = Color.WHITE) =
            TextView(this).apply { text = s; textSize = size; setTextColor(color); setPadding(0, (8 * d).toInt(), 0, (4 * d).toInt()) }

        root.addView(text("Dynamic Island", 28f))
        status = text("", 14f, Color.LTGRAY)
        root.addView(status)

        root.addView(Button(this).apply {
            text = "1 · Permitir acceso a notificaciones"
            setOnClickListener { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
        })
        root.addView(Button(this).apply {
            text = "2 · Activar en Accesibilidad"
            setOnClickListener { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        })
        root.addView(text("En Accesibilidad: Apps instaladas → Dynamic Island → Activar.\n" +
            "Si sale “Ajuste restringido”: Ajustes → Aplicaciones → Dynamic Island → ⋮ → Permitir ajustes restringidos.",
            13f, Color.GRAY))

        fun slider(label: String, min: Int, max: Int, get: () -> Int, set: (Int) -> Unit) {
            val t = text("$label: ${get()}")
            root.addView(t)
            root.addView(SeekBar(this).apply {
                this.max = max - min; progress = get() - min
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar, p: Int, u: Boolean) {
                        set(p + min); t.text = "$label: ${p + min}"; notifyChanged()
                    }
                    override fun onStartTrackingTouch(s: SeekBar) = Unit
                    override fun onStopTrackingTouch(s: SeekBar) = Unit
                })
            })
        }
        root.addView(text("Ajustes", 20f))
        slider("Ancho (dp)", 40, 200, { prefs.idleWidth }, { prefs.idleWidth = it })
        slider("Alto (dp)", 20, 50, { prefs.idleHeight }, { prefs.idleHeight = it })
        slider("Mover arriba/abajo (dp)", -20, 30, { prefs.offsetY }, { prefs.offsetY = it })
        slider("Segundos de notificación", 2, 10, { prefs.notifSeconds }, { prefs.notifSeconds = it })
        root.addView(Switch(this).apply {
            text = "Mostrar píldora cuando no hay nada"
            setTextColor(Color.WHITE); isChecked = prefs.showIdle
            setOnCheckedChangeListener { _, v -> prefs.showIdle = v; notifyChanged() }
        })
        root.addView(Button(this).apply {
            text = "Probar notificación"
            setOnClickListener {
                IslandBus.post(IslandEvent.Notif(getDrawable(R.mipmap.ic_launcher), "¡Funciona! 🎉", "Esta es tu Dynamic Island en el S26", null))
            }
        })
        root.gravity = Gravity.TOP
        setContentView(ScrollView(this).apply { addView(root) })
    }

    override fun onResume() {
        super.onResume()
        val notif = Settings.Secure.getString(contentResolver, "enabled_notification_listeners")
            ?.contains(ComponentName(this, IslandNotificationService::class.java).flattenToString()) == true
        val a11y = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
            ?.contains(ComponentName(this, IslandAccessibilityService::class.java).flattenToString()) == true
        status.text = "Notificaciones: ${if (notif) "✅" else "❌"}    Accesibilidad: ${if (a11y) "✅" else "❌"}"
    }

    private fun notifyChanged() = sendBroadcast(Intent(Prefs.ACTION_CHANGED).setPackage(packageName))
}
