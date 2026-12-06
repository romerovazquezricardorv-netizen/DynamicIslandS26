package com.island.s26

import android.content.Context
import android.content.SharedPreferences

/** Ajustes guardados. Los tamaños van en dp. */
class Prefs(ctx: Context) {
    val sp: SharedPreferences = ctx.getSharedPreferences("island2", Context.MODE_PRIVATE)

    init {
        // Una vez: los mensajes pasan a ser más alargados.
        if (!sp.contains("migW1")) {
            val e = sp.edit().putBoolean("migW1", true)
            if (sp.contains(N_W)) e.putInt(N_W, (sp.getInt(N_W, 250) + 60).coerceAtMost(400))
            e.apply()
        }
    }

    fun int(k: String): Int = sp.getInt(k, INTS[k] ?: 0)
    fun setInt(k: String, v: Int) = sp.edit().putInt(k, v).apply()
    fun on(k: String): Boolean = sp.getBoolean(k, FEATURES.firstOrNull { it.key == k }?.def ?: true)
    fun setOn(k: String, v: Boolean) = sp.edit().putBoolean(k, v).apply()
    fun reset() = sp.edit().clear().apply()

    /** Apps cuyas notificaciones NO se muestran en la isla. */
    fun blocked(): Set<String> = sp.getStringSet(BLOCKED, emptySet()) ?: emptySet()
    fun setAllowed(pkg: String, allowed: Boolean) {
        val s = blocked().toMutableSet()
        if (allowed) s.remove(pkg) else s.add(pkg)
        sp.edit().putStringSet(BLOCKED, s).apply()
    }

    /** Color de acento de la música: 0 = automático (del disco). */
    fun accent(auto: Int): Int = ACCENTS.getOrNull(int(ACCENT))?.takeIf { int(ACCENT) > 0 } ?: auto

    /** Forma: 0 = isla nueva (píldora, iPhone 14 Pro+) · 1 = isla vieja (muesca pegada arriba, iPhone 14). */
    val notch: Boolean get() = int(SHAPE) == 1

    /** Cambia de forma guardando los tamaños de cada una por separado. */
    fun setShape(v: Int) {
        val old = int(SHAPE)
        if (v == old) return
        val e = sp.edit()
        for (k in listOf(W, H, AW, AH)) e.putInt("s${old}_$k", int(k))
        val defs = if (v == 1) mapOf(W to 150, H to 30, AW to 170, AH to 30) else mapOf(W to 90, H to 28, AW to 90, AH to 28)
        for ((k, d) in defs) e.putInt(k, sp.getInt("s${v}_$k", d))
        e.putInt(SHAPE, v)
        e.apply()
    }

    val width: Int get() = int(W)
    val height: Int get() = int(H)
    val actWidth: Int get() = int(AW)
    val actHeight: Int get() = int(AH)
    val offsetX: Int get() = int(X)
    val offsetY: Int get() = int(Y)
    val notifSeconds: Int get() = int(SECS)

    data class Feature(val key: String, val label: String, val def: Boolean = true)

    companion object {
        const val W = "width"
        const val H = "height"
        const val AW = "actW"
        const val AH = "actH"
        const val X = "offX"
        const val Y = "offY"
        const val SECS = "notifSecs"
        const val ACCENT = "accent"
        // Destello
        const val FLASH = "flashType"      // 0 brillo+onda, 1 solo onda, 2 solo brillo, 3 pulso suave
        const val FLASH_SIZE = "flashSize" // alcance de la onda (dp)
        const val FLASH_COLOR = "flashColor" // 0 de la actividad, 1 blanco, 2 color de acento
        // Animación
        const val SPEED = "animSpeed"      // 0 lenta, 1 normal, 2 rápida
        // Notificaciones
        const val N_STYLE = "notifStyle"   // 0 isla, 1 mini, 2 solo texto
        const val N_Y = "notifY"
        const val N_X = "notifX"
        const val N_W = "notifW"
        const val N_TEXT = "notifText"
        const val N_ALPHA = "notifAlpha"
        const val EDGE = "edgeMargin"
        const val SHAPE = "islandShape"     // margen lateral libre para la hora y los iconos (dp)
        const val BLOCKED = "blocked"
        val ACCENTS = listOf(0, 0xFFFFFFFF.toInt(), 0xFF0A84FF.toInt(), 0xFF30D158.toInt(), 0xFFBF5AF2.toInt(), 0xFFFF375F.toInt(), 0xFFFF9F0A.toInt())
        val INTS = mapOf(SHAPE to 0, EDGE to 74, FLASH to 0, FLASH_SIZE to 26, FLASH_COLOR to 0, SPEED to 1, N_STYLE to 1, N_Y to 6, N_X to 0, N_W to 320, N_TEXT to 12, N_ALPHA to 88, W to 90, H to 28, AW to 90, AH to 28, X to 0, Y to 0, SECS to 4, ACCENT to 0)

        val FEATURES = listOf(
            Feature("notifs", "Notificaciones"),
            Feature("music", "Música"),
            Feature("samsungMusic", "Reproductor estilo Samsung (One UI)"),
            Feature("pausedMusic", "Mostrar la música en pausa", def = false),
            Feature("calls", "Llamadas"),
            Feature("timers", "Temporizadores y cronómetros"),
            Feature("live", "Pedidos, viajes y marcadores en vivo"),
            Feature("nav", "Navegación (Maps)"),
            Feature("battery", "Carga y batería baja"),
            Feature("ringer", "Modo silencio / vibración"),
            Feature("headphones", "Auriculares conectados"),
            Feature("showIdle", "Mostrar la isla cuando está vacía"),
            Feature("hideForeground", "Ocultar la actividad de la app abierta (como iPhone)"),
            Feature("suction", "Destello de fusión al abrir y cerrar apps"),
            Feature("hideLandscape", "Ocultar en horizontal (vídeos, juegos)"),
            Feature("reply", "Responder mensajes desde la isla (mantén pulsado)"),
            Feature("quick", "Doble toque: linterna · Mantener: panel rápido"),
            Feature("alarm", "Próxima alarma al cargar de noche"),
            Feature("downloads", "Descargas y progreso"),
        )
    }
}
