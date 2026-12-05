package com.island.s26

import android.app.Notification
import android.content.ComponentName
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/** Escucha notificaciones nuevas y la sesión de música activa (Spotify, YouTube Music, etc.). */
class IslandNotificationService : NotificationListenerService() {

    private var msm: MediaSessionManager? = null
    private var controller: MediaController? = null

    private val sessionsListener = MediaSessionManager.OnActiveSessionsChangedListener { list ->
        pickController(list ?: emptyList())
    }

    private val mediaCallback = object : MediaController.Callback() {
        override fun onMetadataChanged(metadata: MediaMetadata?) = publishMedia()
        override fun onPlaybackStateChanged(state: PlaybackState?) = publishMedia()
        override fun onSessionDestroyed() { controller = null; IslandBus.post(IslandEvent.MediaStopped) }
    }

    override fun onListenerConnected() {
        msm = getSystemService(MEDIA_SESSION_SERVICE) as MediaSessionManager
        val me = ComponentName(this, IslandNotificationService::class.java)
        msm?.addOnActiveSessionsChangedListener(sessionsListener, me)
        pickController(msm?.getActiveSessions(me) ?: emptyList())
    }

    override fun onListenerDisconnected() {
        msm?.removeOnActiveSessionsChangedListener(sessionsListener)
        controller?.unregisterCallback(mediaCallback)
    }

    private fun pickController(list: List<MediaController>) {
        val best = list.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING } ?: list.firstOrNull()
        if (best?.sessionToken == controller?.sessionToken) return
        controller?.unregisterCallback(mediaCallback)
        controller = best
        if (best == null) { IslandBus.post(IslandEvent.MediaStopped); return }
        best.registerCallback(mediaCallback)
        publishMedia()
    }

    private fun publishMedia() {
        val c = controller ?: return
        val md = c.metadata ?: return
        val state = c.playbackState?.state
        if (state == PlaybackState.STATE_STOPPED || state == PlaybackState.STATE_NONE) {
            IslandBus.post(IslandEvent.MediaStopped); return
        }
        val art: Bitmap? = md.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
            ?: md.getBitmap(MediaMetadata.METADATA_KEY_ART)
        IslandBus.post(
            IslandEvent.Media(
                controller = c,
                title = md.getString(MediaMetadata.METADATA_KEY_TITLE) ?: "",
                artist = md.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: "",
                art = art,
                playing = state == PlaybackState.STATE_PLAYING,
            )
        )
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        val n = sbn.notification
        if (sbn.isOngoing) return                                   // música, descargas, etc.
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return // resumen de grupo duplicado
        if (sbn.packageName == packageName) return
        val ex = n.extras
        val title = ex.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: return
        val text = (ex.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: ex.getCharSequence(Notification.EXTRA_TEXT))
            ?.toString() ?: ""
        val icon = runCatching {
            (n.getLargeIcon() ?: n.smallIcon)?.loadDrawable(this)
        }.getOrNull() ?: runCatching { packageManager.getApplicationIcon(sbn.packageName) }.getOrNull()
        IslandBus.post(IslandEvent.Notif(icon, title, text, n.contentIntent))
    }
}
