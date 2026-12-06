package com.island.s26

import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.os.Handler
import android.os.Looper
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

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

/**
 * Letras sincronizadas de lrclib.net (gratis y sin cuenta). Solo se envía el título,
 * el artista y la duración de la canción; nada más.
 */
object Lyrics {
    private class Line(val ms: Long, val text: String)
    private val cache = HashMap<String, List<Line>>()
    private val loading = HashSet<String>()
    private val main = Handler(Looper.getMainLooper())

    private fun key(title: String, artist: String) = "$artist|$title"

    /** Línea que suena ahora (o null si no hay letra o aún se está buscando). */
    fun line(title: String, artist: String, durationMs: Long, posMs: Long): String? {
        if (title.isBlank()) return null
        val k = key(title, artist)
        val lines = cache[k]
        if (lines == null) { fetch(k, title, artist, durationMs); return null }
        if (lines.isEmpty()) return null
        val cur = lines.lastOrNull { it.ms <= posMs + 300 } ?: return "♪"
        return cur.text.ifBlank { "♪" }
    }

    private fun fetch(k: String, title: String, artist: String, durationMs: Long) {
        if (!loading.add(k)) return
        Thread {
            val result = runCatching {
                fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
                var q = "track_name=${enc(title)}&artist_name=${enc(artist)}"
                if (durationMs > 0) q += "&duration=${durationMs / 1000}"
                val c = URL("https://lrclib.net/api/get?$q").openConnection() as HttpURLConnection
                c.connectTimeout = 6000; c.readTimeout = 8000
                c.setRequestProperty("User-Agent", "DynamicIslandS26 (Android app)")
                try {
                    if (c.responseCode != 200) emptyList()
                    else parse(org.json.JSONObject(c.inputStream.bufferedReader().readText()).optString("syncedLyrics", ""))
                } finally { c.disconnect() }
            }
            main.post {
                loading.remove(k)
                // Si falló la red, no se guarda: se reintentará la próxima vez que abras el reproductor.
                result.getOrNull()?.let { cache[k] = it }
                if (cache.size > 60) cache.keys.firstOrNull()?.let { cache.remove(it) }
            }
        }.start()
    }

    private val TAG = Regex("\\[(\\d+):(\\d+)(?:[.:](\\d+))?]")

    private fun parse(lrc: String): List<Line> {
        val out = ArrayList<Line>()
        for (raw in lrc.lines()) {
            val tags = TAG.findAll(raw).toList()
            if (tags.isEmpty()) continue
            val text = raw.substring(tags.last().range.last + 1).trim()
            for (t in tags) {
                val (m, s, f) = t.destructured
                val frac = if (f.isEmpty()) 0 else (f.padEnd(3, '0').take(3).toIntOrNull() ?: 0)
                out.add(Line(m.toLong() * 60_000 + s.toLong() * 1000 + frac, text))
            }
        }
        return out.sortedBy { it.ms }
    }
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
