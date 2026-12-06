package com.island.s26

import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.os.Handler
import android.os.Looper

/** Linterna: encender/apagar y avisar a la isla (se muestra como actividad mientras está encendida). */
object Torch {
    var on = false
        private set
    private var camId: String? = null
    /** Niveles de brillo del flash (1 = solo encendido/apagado). */
    var maxLevel = 1
        private set
    var level = 1
        private set
    /** Avisa a la isla cuando cambia el brillo desde fuera (panel de Samsung). */
    var onLevelChanged: (() -> Unit)? = null
    private var registered = false

    private fun cm(ctx: Context) = ctx.getSystemService(Context.CAMERA_SERVICE) as CameraManager

    private val cb = object : CameraManager.TorchCallback() {
        override fun onTorchStrengthLevelChanged(id: String, newStrengthLevel: Int) {
            if (id != camId) return
            level = newStrengthLevel.coerceIn(1, maxLevel); onLevelChanged?.invoke()
        }

        override fun onTorchModeChanged(id: String, enabled: Boolean) {
            if (id != camId) return
            if (enabled == on) return
            on = enabled
            if (enabled) IslandState.put(LiveAct(
                "torch", "", Kind.TORCH, null, null, "Linterna", "Linterna", "Encendida",
                chrono = false, whenMs = System.currentTimeMillis(), countDown = false, intent = null, short = "On",
            )) else IslandState.remove("torch")
        }
    }

    fun register(ctx: Context) {
        if (registered) return
        runCatching {
            val m = cm(ctx)
            camId = m.cameraIdList.firstOrNull { m.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true }
            camId?.let { id ->
                if (android.os.Build.VERSION.SDK_INT >= 33) {
                    maxLevel = (m.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_STRENGTH_MAXIMUM_LEVEL) ?: 1).coerceAtLeast(1)
                    level = (m.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_STRENGTH_DEFAULT_LEVEL) ?: maxLevel).coerceIn(1, maxLevel)
                }
            }
            m.registerTorchCallback(cb, Handler(Looper.getMainLooper()))
            registered = true
        }
    }

    fun unregister(ctx: Context) {
        if (!registered) return
        runCatching { cm(ctx).unregisterTorchCallback(cb) }
        registered = false
    }

    /** Devuelve el nuevo estado (o null si no se pudo). */
    fun toggle(ctx: Context): Boolean? {
        val id = camId ?: return null
        val target = !on
        return runCatching { cm(ctx).setTorchMode(id, target); target }.getOrNull()
    }

    fun off(ctx: Context) { if (on) toggle(ctx) }

    /** Brillo 0..1 (0 = apagar). Si el teléfono no permite regular, solo enciende. */
    fun setFraction(ctx: Context, f: Float) {
        val id = camId ?: return
        if (f <= 0.02f) { if (on) runCatching { cm(ctx).setTorchMode(id, false) }; return }
        if (android.os.Build.VERSION.SDK_INT >= 33 && maxLevel > 1) {
            val l = Math.round(1 + f * (maxLevel - 1)).coerceIn(1, maxLevel)
            if (l == level && on) return
            level = l
            runCatching { cm(ctx).turnOnTorchWithStrengthLevel(id, l) }
        } else if (!on) runCatching { cm(ctx).setTorchMode(id, true) }
    }

    fun fraction(): Float = if (maxLevel > 1) (level - 1f) / (maxLevel - 1f) else 1f
}

/** Respuesta rápida pendiente (la notificación que se va a contestar). */
object Reply {
    var pending: Alert.Notif? = null
}

/** Siguiente alarma, para mostrarla al conectar el cargador por la noche. */
object NextAlarm {
    fun get(ctx: Context): Alert.Alarm? {
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as android.app.AlarmManager
        val t = am.nextAlarmClock?.triggerTime ?: return null
        val diff = t - System.currentTimeMillis()
        if (diff <= 0 || diff > 16 * 3600_000L) return null
        val fmt = android.text.format.DateFormat.getTimeFormat(ctx)
        val h = diff / 3600_000; val m = (diff % 3600_000) / 60_000
        val inText = if (h > 0) "en $h h $m min" else "en $m min"
        return Alert.Alarm(fmt.format(java.util.Date(t)), inText)
    }
}
