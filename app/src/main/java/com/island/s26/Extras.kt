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
    private var registered = false

    private fun cm(ctx: Context) = ctx.getSystemService(Context.CAMERA_SERVICE) as CameraManager

    private val cb = object : CameraManager.TorchCallback() {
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
