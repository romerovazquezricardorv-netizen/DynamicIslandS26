package com.island.s26

import android.content.Context

/** Ajustes guardados (en dp). Valores por defecto pensados para el agujero central del S26. */
class Prefs(ctx: Context) {
    private val sp = ctx.getSharedPreferences("island", Context.MODE_PRIVATE)

    var offsetY: Int
        get() = sp.getInt("offsetY", 0); set(v) = sp.edit().putInt("offsetY", v).apply()
    var idleWidth: Int
        get() = sp.getInt("idleWidth", 96); set(v) = sp.edit().putInt("idleWidth", v).apply()
    var idleHeight: Int
        get() = sp.getInt("idleHeight", 30); set(v) = sp.edit().putInt("idleHeight", v).apply()
    var showIdle: Boolean
        get() = sp.getBoolean("showIdle", true); set(v) = sp.edit().putBoolean("showIdle", v).apply()
    var notifSeconds: Int
        get() = sp.getInt("notifSeconds", 4); set(v) = sp.edit().putInt("notifSeconds", v).apply()

    companion object {
        const val ACTION_CHANGED = "com.island.s26.PREFS_CHANGED"
    }
}
