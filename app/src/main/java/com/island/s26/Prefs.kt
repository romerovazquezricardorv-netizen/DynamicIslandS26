package com.island.s26

import android.content.Context
import android.content.SharedPreferences

/** Ajustes guardados. Los tamaños van en dp. */
class Prefs(ctx: Context) {
    val sp: SharedPreferences = ctx.getSharedPreferences("island2", Context.MODE_PRIVATE)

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
        const val BLOCKED = "blocked"
        val ACCENTS = listOf(0, 0xFFFFFFFF.toInt(), 0xFF0A84FF.toInt(), 0xFF30D158.toInt(), 0xFFBF5AF2.toInt(), 0xFFFF375F.toInt(), 0xFFFF9F0A.toInt())
        val INTS = mapOf(W to 90, H to 28, AW to 90, AH to 28, X to 0, Y to 0, SECS to 4, ACCENT to 0)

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
        )
    }
}
