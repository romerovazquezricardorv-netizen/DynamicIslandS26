package com.island.s26

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Person
import android.content.ComponentName
import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Build
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/** Lee notificaciones, llamadas, temporizadores, navegación y la música que suena. */
class IslandNotificationService : NotificationListenerService() {

    private var msm: MediaSessionManager? = null
    private var controller: MediaController? = null
    private var pausedAt = 0L
    private var lastArt: Bitmap? = null
    private var lastColor = 0
    private val seen = HashSet<String>()
    private val appIcons = HashMap<String, Drawable?>()
    private val appNames = HashMap<String, String>()

    // ------------------------------------------------------------ música

    private val sessionsListener = MediaSessionManager.OnActiveSessionsChangedListener { list ->
        pickController(list.orEmpty())
    }

    private val mediaCallback = object : MediaController.Callback() {
        override fun onMetadataChanged(metadata: MediaMetadata?) = publishMedia()
        override fun onPlaybackStateChanged(state: PlaybackState?) = publishMedia()
        override fun onSessionDestroyed() {
            controller = null
            IslandState.setMedia(null)
            refreshSessions()
        }
    }

    private fun me() = ComponentName(this, IslandNotificationService::class.java)

    private fun refreshSessions() {
        runCatching { pickController(msm?.getActiveSessions(me()).orEmpty()) }
    }

    override fun onListenerConnected() {
        instance = this
        msm = getSystemService(MEDIA_SESSION_SERVICE) as MediaSessionManager
        runCatching { msm?.addOnActiveSessionsChangedListener(sessionsListener, me()) }
        refreshSessions()
        runCatching { activeNotifications }.getOrNull()?.forEach { handle(it, null, initial = true) }
    }

    override fun onInterruptionFilterChanged(filter: Int) {
        val on = filter != INTERRUPTION_FILTER_ALL && filter != INTERRUPTION_FILTER_UNKNOWN
        if (on != dndOn) { dndOn = on; IslandState.alert(Alert.Dnd(on)) }
    }

    override fun onListenerDisconnected() {
        if (instance === this) instance = null
        runCatching { msm?.removeOnActiveSessionsChangedListener(sessionsListener) }
        controller?.unregisterCallback(mediaCallback)
    }

    private fun pickController(list: List<MediaController>) {
        val best = list.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING } ?: list.firstOrNull()
        if (best?.sessionToken == controller?.sessionToken && controller != null) return
        controller?.unregisterCallback(mediaCallback)
        controller = best
        pausedAt = 0L
        if (best == null) { IslandState.setMedia(null); return }
        best.registerCallback(mediaCallback)
        publishMedia()
    }

    private fun publishMedia() {
        val c = controller ?: return IslandState.setMedia(null)
        val md = c.metadata
        val st = c.playbackState
        if (md == null || st == null || st.state in setOf(PlaybackState.STATE_NONE, PlaybackState.STATE_STOPPED, PlaybackState.STATE_ERROR)) {
            IslandState.setMedia(null); return
        }
        val playing = st.state == PlaybackState.STATE_PLAYING || st.state == PlaybackState.STATE_BUFFERING
        if (playing) pausedAt = 0L else if (pausedAt == 0L) pausedAt = System.currentTimeMillis()
        val art = md.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
            ?: md.getBitmap(MediaMetadata.METADATA_KEY_ART)
            ?: md.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)
        if (art !== lastArt) { lastArt = art; lastColor = vibrantColor(art) }
        IslandState.setMedia(
            MediaInfo(
                controller = c,
                pkg = c.packageName,
                title = md.getString(MediaMetadata.METADATA_KEY_TITLE) ?: "",
                artist = md.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: md.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST) ?: "",
                art = art,
                color = lastColor,
                playing = playing,
                pausedAt = pausedAt,
                duration = md.getLong(MediaMetadata.METADATA_KEY_DURATION),
                position = st.position,
                posTime = st.lastPositionUpdateTime,
                speed = if (st.playbackSpeed == 0f) 1f else st.playbackSpeed,
                intent = c.sessionActivity,
            )
        )
    }

    // ------------------------------------------------------------ notificaciones

    override fun onNotificationPosted(sbn: StatusBarNotification, rankingMap: RankingMap?) = handle(sbn, rankingMap, initial = false)

    private val clockBase = HashMap<String, Long>()
    private val clockVal = HashMap<String, String>()

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        clockBase.remove(sbn.key); clockVal.remove(sbn.key)
        // Una descarga que se quita casi completa = terminada: "Listo ✓".
        IslandState.acts[sbn.key]?.let { a ->
            if (a.kind == Kind.PROGRESS && a.progress >= 85) IslandState.alert(Alert.Done(a.appIcon, a.appName))
        }
        seen.remove(sbn.key)
        IslandState.remove(sbn.key)
    }

    private fun handle(sbn: StatusBarNotification, ranking: RankingMap?, initial: Boolean) {
        if (sbn.packageName == packageName) return
        val n = sbn.notification ?: return
        val ex = n.extras
        if ((ex.getString(Notification.EXTRA_TEMPLATE) ?: "").contains("MediaStyle")) return

        val act = runCatching { liveAct(sbn) }.getOrNull()
        if (act != null) { seen.add(sbn.key); IslandState.put(act); return }
        IslandState.remove(sbn.key)

        val firstTime = seen.add(sbn.key)
        if (initial || sbn.isOngoing) return
        if (sbn.packageName in Prefs(this).blocked()) return
        if ((n.flags and Notification.FLAG_GROUP_SUMMARY) != 0) return
        if (!firstTime && (n.flags and Notification.FLAG_ONLY_ALERT_ONCE) != 0) return
        if (ranking != null) {
            val r = Ranking()
            if (ranking.getRanking(sbn.key, r)) {
                // Respeta "No molestar" y las notificaciones silenciosas.
                if (!r.matchesInterruptionFilter() || r.importance < NotificationManager.IMPORTANCE_DEFAULT) return
            }
        }
        val title = (ex.getCharSequence(Notification.EXTRA_TITLE) ?: ex.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE))
            ?.toString() ?: return
        val text = (ex.getCharSequence(Notification.EXTRA_TEXT) ?: ex.getCharSequence(Notification.EXTRA_BIG_TEXT))?.toString() ?: ""
        val avatar = runCatching { n.getLargeIcon()?.loadDrawable(this) }.getOrNull()
        val reply = n.actions.orEmpty().firstOrNull { act -> act.remoteInputs?.any { it.allowFreeFormInput } == true }
        IslandState.alert(Alert.Notif(avatar ?: appIcon(sbn.packageName), appName(sbn.packageName), title, text, n.contentIntent, reply))
    }

    private fun liveAct(sbn: StatusBarNotification): LiveAct? {
        val n = sbn.notification
        val ex = n.extras
        val cat = n.category
        val callType = ex.getInt("android.callType", 0)
        val chrono = ex.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER)
        val actions = n.actions.orEmpty()
        fun action(rx: Regex) = actions.firstOrNull { rx.containsMatchIn(it.title?.toString()?.lowercase() ?: "") }?.actionIntent
        val answerExtra = ex.pi("android.answerIntent")
        val answer = answerExtra ?: action(ANSWER)
        val decline = ex.pi("android.declineIntent") ?: action(DECLINE)
        val hangup = ex.pi("android.hangUpIntent") ?: decline

        val rawTitle = ex.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: ""
        val rawText = ex.getCharSequence(Notification.EXTRA_TEXT)?.toString() ?: ""
        // Todos los textos que puede traer la notificación (Samsung pone el tiempo en sitios distintos).
        val extraText = listOfNotNull(
            ex.getCharSequence(Notification.EXTRA_SUB_TEXT), ex.getCharSequence(Notification.EXTRA_INFO_TEXT),
            ex.getCharSequence(Notification.EXTRA_BIG_TEXT), ex.getCharSequence(Notification.EXTRA_SUMMARY_TEXT),
            ex.getCharSequence(Notification.EXTRA_TITLE_BIG), ex.getCharSequence("android.shortCriticalText"),
            n.tickerText,
        ).joinToString(" ") + " " + (ex.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)?.joinToString(" ") ?: "")
        if (sbn.isOngoing) Diag.add(
            "${sbn.packageName}\ncat=${cat} canal=${n.channelId} crono=$chrono abajo=${ex.getBoolean(Notification.EXTRA_CHRONOMETER_COUNT_DOWN)}\n" +
            "título=\"$rawTitle\" texto=\"$rawText\"\nextra=\"${extraText.trim()}\"\nacciones=${actions.joinToString { it.title ?: "" }}\n" +
            "when=${(n.`when` - System.currentTimeMillis()) / 1000}s vista=${if (n.contentView != null || n.bigContentView != null) "propia" else "estándar"}"
        )
        val kind = when {
            cat == Notification.CATEGORY_CALL && (sbn.isOngoing || callType != 0) ->
                if (callType == 1 || callType == 3 || answerExtra != null || (callType == 0 && !chrono && answer != null)) Kind.INCOMING
                else Kind.CALL
            !sbn.isOngoing -> return null
            // La cámara y la galería dejan notificaciones con contador al guardar fotos/vídeos: no son actividades.
            isCameraLike(sbn.packageName) -> return null
            // Grabación de pantalla: punto rojo + tiempo (lo contamos nosotros si no trae cronómetro).
            isRecorder(sbn) -> Kind.REC
            cat == Notification.CATEGORY_NAVIGATION -> Kind.NAV
            cat == Notification.CATEGORY_STOPWATCH || chrono -> Kind.TIMER
            // Reloj de Samsung: su temporizador no usa cronómetro estándar; leemos el tiempo del texto.
            sbn.packageName in CLOCK_PKGS && TIME.containsMatchIn("$rawTitle $rawText $extraText") -> Kind.TIMER
            // Reloj de Samsung sin tiempo en texto (usa una vista propia): igual es su temporizador/cronómetro.
            sbn.packageName in CLOCK_PKGS && CLOCK_HINT.containsMatchIn("$rawTitle $rawText ${n.channelId} ${actions.joinToString(" ") { it.title ?: "" }}".lowercase()) -> Kind.TIMER
            // Pedidos y viajes (Uber, Rappi, DiDi…), marcadores y "Live Updates" de Android 16.
            isLive(sbn) -> Kind.LIVE
            // Descargas / subidas / instalaciones con barra de progreso (Play Store, Chrome, Drive…).
            ex.getInt(Notification.EXTRA_PROGRESS_MAX, 0) > 0 && !ex.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE) &&
                isTransfer(sbn.packageName, "$rawTitle $rawText") -> Kind.PROGRESS
            else -> return null
        }
        val person = ex.person("android.callPerson")?.name?.toString()
        val title = person ?: rawTitle
        val text = rawText
        val both = "$rawTitle $rawText $extraText"
        val max = ex.getInt(Notification.EXTRA_PROGRESS_MAX, 0)
        val progress = if (max > 0 && !ex.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE)) ex.getInt(Notification.EXTRA_PROGRESS) * 100 / max else -1
        val short = when (kind) {
            Kind.TIMER -> if (chrono) "" else TIME.find(both)?.value ?: ""
            Kind.LIVE -> ETA.find(both)?.let { "${it.groupValues[1]} min" }
                ?: (if (sbn.packageName.startsWithAny(SPORTS_PKGS)) SCORE.find(both)?.let { "${it.groupValues[1]}-${it.groupValues[2]}" } else null)
                ?: (if (progress >= 0) "$progress%" else "")
            Kind.PROGRESS -> if (progress >= 0) "$progress%" else ""
            else -> ""
        }
        val avatar = runCatching { n.getLargeIcon()?.loadDrawable(this) }.getOrNull()

        // Reloj de Samsung: su notificación trae el tiempo como texto y casi no se actualiza.
        // Calculamos nosotros el inicio/fin para que la isla cuente en vivo cada segundo.
        var liveChrono = chrono
        var whenMs = n.`when`
        var countDown = ex.getBoolean(Notification.EXTRA_CHRONOMETER_COUNT_DOWN)
        var shortTxt = short
        if (kind == Kind.REC && !chrono) {
            // Sin cronómetro: contamos desde que apareció la grabación.
            whenMs = clockBase.getOrPut(sbn.key) { System.currentTimeMillis() }
            liveChrono = true; countDown = false; shortTxt = ""
        }
        if (kind == Kind.TIMER && !chrono) {
            val m = TIME.find(both)
            if (m == null) {
                // Sin texto de tiempo: si "when" apunta al futuro es el fin del temporizador; si no, el inicio.
                val now = System.currentTimeMillis()
                val w = n.`when`
                if (w > now + 1500 && w - now < 24 * 3600_000L) { whenMs = w; countDown = true; liveChrono = true }
                else { whenMs = clockBase.getOrPut(sbn.key) { if (w in (now - 24 * 3600_000L)..now) w else now }; countDown = false; liveChrono = true }
                shortTxt = ""
            }
            if (m != null) {
                val parts = m.value.split(":").map { it.toLong() }
                val secs = if (parts.size == 3) parts[0] * 3600 + parts[1] * 60 + parts[2] else parts[0] * 60 + parts[1]
                val ctxt = (both + " " + (n.channelId ?: "") + " " + actions.joinToString(" ") { it.title?.toString() ?: "" }).lowercase()
                val down = TIMER_WORDS.containsMatchIn(ctxt) && !STOPWATCH_WORDS.containsMatchIn(ctxt)
                val paused = PAUSED_WORDS.containsMatchIn(ctxt)
                val now = System.currentTimeMillis()
                if (!paused) {
                    val key = sbn.key
                    val prev = clockBase[key]
                    // Samsung a veces vuelve a publicar la notificación con el mismo texto viejo:
                    // si el valor no cambió, seguimos contando desde la base que ya teníamos.
                    val base = if (down) now + secs * 1000 else now - secs * 1000
                    val stale = clockVal[key] == m.value
                    clockVal[key] = m.value
                    whenMs = if (prev != null && (stale || kotlin.math.abs(prev - base) < 2500)) prev else base
                    clockBase[key] = whenMs
                    liveChrono = true
                    countDown = down
                    shortTxt = ""
                } else {
                    clockBase.remove(sbn.key); clockVal.remove(sbn.key)
                    shortTxt = fmtTime(secs * 1000)
                }
            }
        }
        return LiveAct(
            key = sbn.key, pkg = sbn.packageName, kind = kind,
            appIcon = appIcon(sbn.packageName), avatar = avatar, appName = appName(sbn.packageName),
            title = title, text = text, chrono = liveChrono, whenMs = whenMs,
            countDown = countDown,
            intent = n.contentIntent ?: n.fullScreenIntent,
            answer = answer, decline = decline, hangup = hangup,
            mute = if (kind == Kind.CALL) action(MUTE) else null,
            speaker = if (kind == Kind.CALL) action(SPEAKER) else null,
            short = shortTxt, progress = progress,
        )
    }

    private fun isCameraLike(pkg: String): Boolean {
        val p = pkg.lowercase()
        return "camera" in p || "gallery" in p || p == "com.samsung.android.app.sharelive" || "quickshare" in p
    }

    private fun isLive(sbn: StatusBarNotification): Boolean {
        val n = sbn.notification
        val promoted = (n.flags and 0x40000) != 0 || n.extras.getBoolean("android.requestPromotedOngoing")
        val pkg = sbn.packageName
        if (promoted || pkg.startsWithAny(LIVE_PKGS)) return true
        if (pkg.startsWithAny(SPORTS_PKGS)) {
            val t = "${n.extras.getCharSequence(Notification.EXTRA_TITLE)} ${n.extras.getCharSequence(Notification.EXTRA_TEXT)}"
            return SCORE.containsMatchIn(t)
        }
        return false
    }

    /**
     * Solo descargas, instalaciones y envíos de archivos (tiendas, navegadores, Quick Share,
     * Bluetooth, gestores de archivos). Las barras de redes sociales (Instagram subiendo una
     * foto, etc.) no cuentan.
     */
    private fun isTransfer(pkg: String, text: String): Boolean {
        if (pkg.startsWithAny(SOCIAL_PKGS)) return false
        if (pkg.startsWithAny(TRANSFER_PKGS)) return true
        return TRANSFER_WORDS.containsMatchIn(text.lowercase())
    }

    /** Grabadora de pantalla (Samsung y otras): se muestra como punto rojo + tiempo, igual que en iPhone. */
    private fun isRecorder(sbn: StatusBarNotification): Boolean {
        val p = sbn.packageName.lowercase()
        val t = (sbn.notification.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: "").lowercase()
        return "screenrecord" in p || "smartcapture" in p || "screen record" in t || "grabación de pantalla" in t || "grabando" in t
    }

    private fun appIcon(pkg: String) = appIcons.getOrPut(pkg) { runCatching { packageManager.getApplicationIcon(pkg) }.getOrNull() }

    private fun appName(pkg: String) = appNames.getOrPut(pkg) {
        runCatching { packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString() }.getOrDefault(pkg)
    }

    companion object {
        @Volatile var instance: IslandNotificationService? = null
        var dndOn = false

        /** Activa/desactiva "No molestar" (los servicios de notificaciones pueden hacerlo sin permisos extra). */
        fun toggleDnd(): Boolean {
            val s = instance ?: return false
            val on = s.currentInterruptionFilter != INTERRUPTION_FILTER_ALL
            runCatching { s.requestInterruptionFilter(if (on) INTERRUPTION_FILTER_ALL else INTERRUPTION_FILTER_PRIORITY) }
            return true
        }

        private val TRANSFER_PKGS = listOf(
            "com.android.vending", "com.sec.android.app.samsungapps", "com.android.providers.downloads",
            "com.android.chrome", "com.sec.android.app.sbrowser", "org.mozilla.", "com.opera.", "com.microsoft.emmx", "com.brave.",
            "com.samsung.android.app.sharelive", "com.samsung.android.privateshare", "com.google.android.gms",
            "com.android.bluetooth", "com.samsung.android.bluetooth", "com.sec.android.app.myfiles",
            "com.google.android.apps.nbu.files", "com.google.android.apps.docs", "com.sec.android.easyMover",
            "com.android.packageinstaller", "com.google.android.packageinstaller", "com.samsung.android.scloud",
        )
        private val SOCIAL_PKGS = listOf(
            "com.instagram.", "com.facebook.", "com.zhiliaoapp.musically", "com.ss.android.ugc", "com.snapchat.",
            "com.twitter.", "com.whatsapp", "org.telegram.", "com.pinterest", "com.threads", "com.reddit.",
        )
        private val TRANSFER_WORDS = Regex("descarg|download|instal|transfer|enviando archivo|recibiendo archivo|sending file|receiving file")

        private val ANSWER = Regex("answer|contestar|responder|aceptar|atender")
        private val DECLINE = Regex("decline|rechazar|colgar|finalizar|terminar|end|hang")
        private val CLOCK_HINT = Regex("timer|temporizador|stopwatch|cron[oó]metro|parcial|lap|pausar|reanudar|restante")
        private val MUTE = Regex("mute|silenciar|micr[oó]fono|silencio")
        private val SPEAKER = Regex("speaker|altavoz|altavoces")
        private val TIMER_WORDS = Regex("timer|temporizador|restante|remaining")
        private val STOPWATCH_WORDS = Regex("stopwatch|cron[oó]metro|parcial|lap")
        private val PAUSED_WORDS = Regex("reanudar|resume|continuar|pausad|paused")
        private val TIME = Regex("\\b\\d{1,2}:\\d{2}(:\\d{2})?\\b")
        private val ETA = Regex("(\\d{1,3})\\s*min", RegexOption.IGNORE_CASE)
        private val SCORE = Regex("\\b(\\d{1,3})\\s*[-–]\\s*(\\d{1,3})\\b")
        private val CLOCK_PKGS = setOf("com.sec.android.app.clockpackage", "com.google.android.deskclock")
        private val LIVE_PKGS = listOf(
            "com.ubercab", "com.grability.rappi", "com.rappi", "com.didiglobal", "com.xiaojukeji", "com.cabify",
            "com.mercadolibre", "sinet.startup.inDriver", "com.dd.doordash", "com.pedidosya", "br.com.brainweb.ifood",
            "com.global.foodpanda", "com.amazon.mShop", "com.waze",
        )
        private val SPORTS_PKGS = listOf(
            "com.espn", "com.onefootball", "com.mobilefootie", "com.fotmob", "com.sofascore", "com.livescore",
            "com.google.android.googlequicksearchbox", "com.theathletic",
        )
        private fun String.startsWithAny(list: List<String>) = list.any { startsWith(it) }
    }
}

@Suppress("DEPRECATION")
private fun Bundle.pi(k: String): PendingIntent? = runCatching {
    if (Build.VERSION.SDK_INT >= 33) getParcelable(k, PendingIntent::class.java) else getParcelable<PendingIntent>(k)
}.getOrNull()

@Suppress("DEPRECATION")
private fun Bundle.person(k: String): Person? = runCatching {
    if (Build.VERSION.SDK_INT >= 33) getParcelable(k, Person::class.java) else getParcelable<Person>(k)
}.getOrNull()
