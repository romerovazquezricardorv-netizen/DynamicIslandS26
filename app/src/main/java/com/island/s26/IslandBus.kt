package com.island.s26

import android.app.PendingIntent
import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import android.media.session.MediaController
import android.os.Handler
import android.os.Looper

/** Lo que la isla puede mostrar. */
sealed class IslandEvent {
    data class Notif(
        val icon: Drawable?,
        val title: String,
        val text: String,
        val intent: PendingIntent?,
    ) : IslandEvent()

    data class Media(
        val controller: MediaController,
        val title: String,
        val artist: String,
        val art: Bitmap?,
        val playing: Boolean,
    ) : IslandEvent()

    object MediaStopped : IslandEvent()
    data class Charging(val percent: Int) : IslandEvent()
}

/** Puente entre el servicio de notificaciones y el que dibuja la isla (mismo proceso). */
object IslandBus {
    private val main = Handler(Looper.getMainLooper())
    var listener: ((IslandEvent) -> Unit)? = null
    var lastMedia: IslandEvent.Media? = null

    fun post(e: IslandEvent) {
        if (e is IslandEvent.Media) lastMedia = e
        if (e is IslandEvent.MediaStopped) lastMedia = null
        main.post { listener?.invoke(e) }
    }
}
