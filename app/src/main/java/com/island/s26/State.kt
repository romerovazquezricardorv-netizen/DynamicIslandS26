package com.island.s26

import android.app.PendingIntent
import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import android.media.session.MediaController
import android.os.Handler
import android.os.Looper
import android.os.SystemClock

/** Registro para diagnóstico: las últimas notificaciones permanentes que vio la app. */
object Diag {
    val log = ArrayDeque<String>()
    fun add(s: String) { synchronized(log) { log.addFirst(s); while (log.size > 12) log.removeLast() } }
    fun text(): String = synchronized(log) { if (log.isEmpty()) "Aún no se ha visto ninguna notificación permanente." else log.joinToString("\n\n") }
}

/** Actividades en vivo (como las "Live Activities" del iPhone), por prioridad. */
enum class Kind(val priority: Int) { INCOMING(0), CALL(1), REC(2), TIMER(3), LIVE(4), NAV(5), PROGRESS(6), TORCH(7) }

data class LiveAct(
    val key: String,
    val pkg: String,
    val kind: Kind,
    val appIcon: Drawable?,
    val avatar: Drawable?,
    val appName: String,
    val title: String,
    val text: String,
    val chrono: Boolean,
    val whenMs: Long,
    val countDown: Boolean,
    val intent: PendingIntent?,
    val answer: PendingIntent? = null,
    val decline: PendingIntent? = null,
    val hangup: PendingIntent? = null,
    /** Texto corto para el modo compacto ("5 min", "2 - 1", "45%"). */
    val short: String = "",
    /** Progreso 0..100, o -1 si no tiene. */
    val progress: Int = -1,
    /** Botones de la llamada (si la app de teléfono los ofrece). */
    val mute: PendingIntent? = null,
    val speaker: PendingIntent? = null,
)

data class MediaInfo(
    val controller: MediaController?,
    val pkg: String,
    val title: String,
    val artist: String,
    val art: Bitmap?,
    val color: Int,
    val playing: Boolean,
    val pausedAt: Long,
    val duration: Long,
    val position: Long,
    val posTime: Long,
    val speed: Float,
    val intent: PendingIntent?,
) {
    fun currentPos(): Long =
        if (playing) position + ((SystemClock.elapsedRealtime() - posTime) * speed).toLong() else position
}

/** Avisos breves que aparecen y se van solos. */
sealed class Alert {
    data class Notif(
        val icon: Drawable?, val app: String, val title: String, val text: String, val intent: PendingIntent?,
        /** Acción "Responder" de la notificación (WhatsApp, Instagram…), si tiene. */
        val reply: android.app.Notification.Action? = null,
    ) : Alert()
    object Unlock : Alert()
    data class Alarm(val time: String, val inText: String) : Alert()
    data class Dnd(val on: Boolean) : Alert()
    data class Torch(val on: Boolean) : Alert()
    data class Done(val icon: Drawable?, val app: String) : Alert()
    data class Charging(val pct: Int) : Alert()
    data class LowBattery(val pct: Int) : Alert()
    data class Ringer(val mode: Int) : Alert()
    data class Headphones(val name: String) : Alert()
}

/** Estado compartido entre los servicios y la isla (todo en el hilo principal). */
object IslandState {
    private val main = Handler(Looper.getMainLooper())
    val acts = LinkedHashMap<String, LiveAct>()
    var media: MediaInfo? = null
        private set
    var onChange: (() -> Unit)? = null
    var onAlert: ((Alert) -> Unit)? = null

    fun put(a: LiveAct) { main.post { acts[a.key] = a; onChange?.invoke() } }
    fun remove(key: String) { main.post { if (acts.remove(key) != null) onChange?.invoke() } }
    fun removeLater(key: String, ms: Long) { main.postDelayed({ remove(key) }, ms) }
    fun setMedia(m: MediaInfo?) { main.post { media = m; onChange?.invoke() } }
    fun alert(a: Alert) { main.post { onAlert?.invoke(a) } }
}
