package com.island.s26

import android.app.PendingIntent
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.media.AudioManager
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/** Lo que necesitan los diseños: medidas, ajustes y acciones. */
class Env(
    val ctx: Context,
    val prefs: Prefs,
    val open: (PendingIntent?, String?) -> Unit,
    val poke: () -> Unit,
) {
    fun dp(v: Number) = ctx.dp(v)
    /** Siempre forma de píldora (nunca un círculo), como en iPhone. */
    val idleW get() = maxOf(dp(prefs.width), (idleH * 2.4f).toInt())
    val idleH get() = dp(prefs.height)
    /** Tamaño base con actividad (independiente del de reposo). */
    val actW get() = maxOf(dp(prefs.actWidth), (actH * 2.4f).toInt())
    val actH get() = dp(prefs.actHeight)
    /** Alto de referencia: la isla se centra verticalmente en él (sobre la cámara). */
    val baseH get() = maxOf(idleH, actH)
    /** Si la burbuja de la segunda actividad está visible (la isla debe dejarle sitio). */
    var bubble = false
    /** Ancho máximo en modo actividad para no tapar la hora, el wifi ni la batería. */
    fun maxCompactW(): Int {
        val sw = ctx.resources.displayMetrics.widthPixels
        var half = sw / 2 - dp(prefs.int(Prefs.EDGE))
        if (bubble) half -= actH + dp(9)
        return half * 2
    }
    val expW get() = ctx.resources.displayMetrics.widthPixels - dp(18)
}

/** Un diseño listo para la isla, con su tamaño final y cómo refrescarse. */
class Content(val key: String, val view: View, val w: Int, val h: Int, val bind: () -> Unit = {})

sealed class Item(val key: String, val priority: Int) {
    class Media(val m: MediaInfo) : Item("media", 5)
    class Act(val a: LiveAct) : Item(a.key, a.kind.priority)
}

/** Texto corto para el modo compacto: tiempo, o un texto breve (nunca frases largas). */
fun chronoText(a: LiveAct): String = when {
    !a.chrono && a.short.isNotEmpty() -> a.short
    !a.chrono -> a.title.trim().takeIf { it.length <= 8 } ?: ""
    a.countDown -> fmtTime(a.whenMs - System.currentTimeMillis() + 999)
    else -> fmtTime(System.currentTimeMillis() - a.whenMs)
}

object Contents {

    fun idle(e: Env) = Content("idle", View(e.ctx), e.idleW, e.idleH)

    fun kindIcon(k: Kind): Pair<Int, Int> = when (k) {
        Kind.INCOMING, Kind.CALL -> R.drawable.ic_phone to Col.GREEN
        Kind.TIMER -> R.drawable.ic_timer to Col.ORANGE
        Kind.NAV -> R.drawable.ic_nav to Col.BLUE
        Kind.REC -> R.drawable.ic_rec to Col.RED
        Kind.LIVE -> R.drawable.ic_bolt to Col.GREEN
        Kind.PROGRESS -> R.drawable.ic_download to Col.BLUE
        Kind.TORCH -> R.drawable.ic_torch to Col.YELLOW
    }

    // ------------------------------------------------------------ compacto

    private class M(e: Env) {
        val h = e.actH
        val pad = (h * 0.16f).toInt().coerceAtLeast(e.dp(3))
        val lead = h - pad * 2
    }

    fun compactKey(i: Item) = when (i) {
        is Item.Media -> "c:media"
        is Item.Act -> "c:${i.key}:${if (chronoText(i.a).length > 5) 1 else 0}"
    }

    /** Izquierda + derecha de la cámara, simétrico para que la cámara quede en el centro. */
    private fun frame(e: Env, key: String, lead: View, lw: Int, lh: Int, trail: View, tw: Int, th: Int, bind: () -> Unit): Content {
        val m = M(e)
        val side = maxOf(lw, tw) + m.pad + e.dp(6)
        val f = FrameLayout(e.ctx)
        f.addView(lead, FrameLayout.LayoutParams(lw, lh, Gravity.START or Gravity.CENTER_VERTICAL).apply { marginStart = m.pad })
        f.addView(trail, FrameLayout.LayoutParams(tw, th, Gravity.END or Gravity.CENTER_VERTICAL).apply { marginEnd = m.pad + e.dp(3) })
        bind()
        val minW = lw + tw + m.pad * 2 + e.dp(40)
        val w = minOf(e.actW + side * 2, e.maxCompactW()).coerceAtLeast(minOf(minW, e.actW + side * 2))
        return Content(key, f, w, m.h, bind)
    }

    private fun sideText(e: Env, color: Int, sample: String, end: Boolean): Pair<TextView, Int> {
        val m = M(e)
        val t = TextView(e.ctx).apply {
            setTextColor(color)
            setTextSize(TypedValue.COMPLEX_UNIT_PX, m.h * 0.46f)
            typeface = Typeface.DEFAULT_BOLD
            tabular()
            maxLines = 1
            includeFontPadding = false
            ellipsize = TextUtils.TruncateAt.END
            gravity = (if (end) Gravity.END else Gravity.START) or Gravity.CENTER_VERTICAL
            text = sample
        }
        val w = (t.paint.measureText(sample.replace(Regex("\\d"), "0")) + e.dp(2)).toInt()
            .coerceAtMost(e.dp(150))
        return t to w
    }

    private fun setArt(v: ImageView, m: MediaInfo) {
        val k: Any = m.art ?: "none"
        if (v.tag === k) return
        v.tag = k
        if (m.art != null) { v.setImageBitmap(m.art); v.clearColorFilter(); v.background = null; v.setPadding(0, 0, 0, 0) }
        else {
            v.setImageResource(R.drawable.ic_music); v.setColorFilter(Color.WHITE)
            v.background = roundBg(Col.FILL, 0f); val p = v.context.dp(4); v.setPadding(p, p, p, p)
        }
    }

    private fun artView(ctx: Context, r: Float) = ImageView(ctx).apply { scaleType = ImageView.ScaleType.CENTER_CROP; roundCorners(r) }

    fun compact(e: Env, i: Item, key: String = compactKey(i)): Content {
        val m = M(e)
        return when (i) {
            is Item.Media -> {
                val art = artView(e.ctx, m.lead * 0.3f)
                val wave = WaveView(e.ctx)
                frame(e, key, art, m.lead, m.lead, wave, (m.lead * 1.05f).toInt(), (m.lead * 0.72f).toInt()) {
                    IslandState.media?.let { md -> setArt(art, md); wave.color = e.prefs.accent(md.color); wave.playing = md.playing }
                }
            }
            is Item.Act -> if (i.a.kind == Kind.PROGRESS) {
                // Descarga: icono de la app + anillo que se va llenando.
                val icon = i.a.appIcon?.let { d -> ImageView(e.ctx).apply { setImageDrawable(d); roundCorners(m.lead * 0.28f) } }
                    ?: e.ctx.tinted(R.drawable.ic_download, Col.BLUE)
                val ring = RingView(e.ctx).apply { color = Col.BLUE }
                frame(e, key, icon, m.lead, m.lead, ring, m.lead, m.lead) {
                    IslandState.acts[i.key]?.let { ring.fraction = it.progress / 100f }
                }
            } else {
                val (res, tint) = kindIcon(i.a.kind)
                val icon = if ((i.a.kind == Kind.LIVE) && i.a.appIcon != null)
                    ImageView(e.ctx).apply { setImageDrawable(i.a.appIcon); roundCorners(m.lead * 0.28f) }
                else e.ctx.tinted(res, tint)
                val now = chronoText(i.a)
                val sample = if (!i.a.chrono) now else if (now.length > 5) "0:00:00" else "00:00"
                val (txt, measured) = sideText(e, tint, sample, end = true)
                val tw = if (now.isEmpty()) m.lead else measured
                frame(e, key, icon, m.lead, m.lead, txt, tw, m.h) {
                    IslandState.acts[i.key]?.let { txt.text = chronoText(it) }
                }
            }
        }
    }

    // ------------------------------------------------------------ burbuja

    fun bubble(e: Env, i: Item): View = when (i) {
        is Item.Media -> artView(e.ctx, 0f).apply { ovalClip(); IslandState.media?.let { setArt(this, it) } }
        is Item.Act -> if (i.a.kind == Kind.LIVE && i.a.appIcon != null) ImageView(e.ctx).apply {
            setImageDrawable(i.a.appIcon); val p = (e.actH * 0.18f).toInt(); setPadding(p, p, p, p)
        } else kindIcon(i.a.kind).let { (res, tint) ->
            e.ctx.tinted(res, tint).apply { val p = (e.actH * 0.22f).toInt(); setPadding(p, p, p, p) }
        }
    }

    // ------------------------------------------------------------ expandido

    fun expanded(e: Env, i: Item): Content = when (i) {
        is Item.Media -> expMedia(e)
        is Item.Act -> when (i.a.kind) {
            Kind.INCOMING -> expIncoming(e, i.key)
            Kind.CALL -> expCall(e, i.key)
            else -> expActivity(e, i.key)
        }
    }

    private fun lp(w: Int, h: Int, weight: Float = 0f) = LinearLayout.LayoutParams(w, h, weight)

    /** Nombre de la salida de audio (auriculares Bluetooth, etc.) como en el reproductor de Samsung. */
    private fun output(ctx: Context): Pair<Int, String> {
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val ext = setOf(
            android.media.AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, android.media.AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
            android.media.AudioDeviceInfo.TYPE_WIRED_HEADSET, android.media.AudioDeviceInfo.TYPE_USB_HEADSET, 26, 27,
        )
        val d = runCatching { am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).firstOrNull { it.type in ext } }.getOrNull()
        return if (d != null) R.drawable.ic_headphones to (d.productName?.toString()?.takeIf { it.isNotBlank() } ?: "Auriculares")
               else R.drawable.ic_speaker to "Este teléfono"
    }

    private val labels = HashMap<String, Pair<CharSequence, android.graphics.drawable.Drawable?>>()
    private fun appInfo(ctx: Context, pkg: String) = labels.getOrPut(pkg) {
        val pm = ctx.packageManager
        runCatching { pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)) }.getOrDefault("") to runCatching { pm.getApplicationIcon(pkg) }.getOrNull()
    }

    /** Reproductor como el de One UI (Now Bar / panel de Samsung): carátula de fondo, onda y salida de audio. */
    private fun expMediaSamsung(e: Env): Content {
        val ctx = e.ctx
        val h = e.dp(if (e.prefs.on("lyrics")) 238 else 212)
        val root = FrameLayout(ctx)
        val bg = ImageView(ctx).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        if (android.os.Build.VERSION.SDK_INT >= 31)
            bg.setRenderEffect(android.graphics.RenderEffect.createBlurEffect(70f, 70f, android.graphics.Shader.TileMode.CLAMP))
        root.addView(bg, FrameLayout.LayoutParams(-1, -1))
        root.addView(View(ctx).apply {
            background = android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(0x8C000000.toInt(), 0x73000000, 0xB3000000.toInt()),
            )
        }, FrameLayout.LayoutParams(-1, -1))

        val col = ctx.column().apply { setPadding(e.dp(20), e.dp(16), e.dp(20), e.dp(10)) }
        root.addView(col, FrameLayout.LayoutParams(-1, -1))

        // Fila superior: app + salida de audio.
        val top = ctx.row()
        val appIcon = ImageView(ctx)
        val appName = ctx.label(12f, 0xCCFFFFFF.toInt())
        top.addView(appIcon, lp(e.dp(16), e.dp(16)).apply { marginEnd = e.dp(6) })
        top.addView(appName, lp(0, -2, 1f))
        val (outRes, outName) = output(ctx)
        val chip = ctx.row().apply { background = roundBg(0x33FFFFFF, e.dp(13).toFloat()); setPadding(e.dp(8), e.dp(4), e.dp(10), e.dp(4)) }
        chip.addView(ctx.tinted(outRes, Color.WHITE), lp(e.dp(14), e.dp(14)).apply { marginEnd = e.dp(5) })
        chip.addView(ctx.label(12f).apply { text = outName; maxWidth = e.dp(130) })
        chip.setOnClickListener {
            runCatching { ctx.startActivity(android.content.Intent("com.android.settings.panel.action.MEDIA_OUTPUT").addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }
        }
        top.addView(chip)
        col.addView(top)

        // Título, artista y carátula.
        val mid = ctx.row()
        val texts = ctx.column()
        val title = ctx.label(18f, bold = true)
        val artist = ctx.label(14f, 0xB3FFFFFF.toInt())
        texts.addView(title); texts.addView(artist, lp(-2, -2).apply { topMargin = e.dp(2) })
        mid.addView(texts, lp(0, -2, 1f))
        val art = artView(ctx, e.dp(10).toFloat())
        mid.addView(art, lp(e.dp(50), e.dp(50)).apply { marginStart = e.dp(12) })
        col.addView(mid, lp(-1, -2).apply { topMargin = e.dp(12) })
        val lyric = lyricLabel(e)
        if (e.prefs.on("lyrics")) col.addView(lyric, lp(-1, -2).apply { topMargin = e.dp(6) })

        // Barra ondulada + tiempos.
        val seek = SeekView(ctx).apply { wavy = true }
        col.addView(seek, lp(-1, e.dp(26)).apply { topMargin = e.dp(8) })
        val times = ctx.row()
        val pos = ctx.label(11f, 0xB3FFFFFF.toInt()).apply { tabular() }
        val dur = ctx.label(11f, 0xB3FFFFFF.toInt()).apply { tabular(); gravity = Gravity.END }
        times.addView(pos, lp(0, -2, 1f)); times.addView(dur, lp(0, -2, 1f))
        col.addView(times)

        // Controles.
        val tc = { IslandState.media?.controller?.transportControls }
        val ctr = ctx.row(Gravity.CENTER)
        val prev = ctx.circleButton(R.drawable.ic_prev, Color.TRANSPARENT, Color.WHITE, 46, 10) { tc()?.skipToPrevious(); e.poke() }
        val play = ctx.circleButton(R.drawable.ic_pause, 0x33FFFFFF, Color.WHITE, 52, 13) {
            if (IslandState.media?.playing == true) tc()?.pause() else tc()?.play(); e.poke()
        }
        val next = ctx.circleButton(R.drawable.ic_next, Color.TRANSPARENT, Color.WHITE, 46, 10) { tc()?.skipToNext(); e.poke() }
        ctr.addView(prev); ctr.addView(ctx.space(e.dp(36))); ctr.addView(play); ctr.addView(ctx.space(e.dp(36))); ctr.addView(next)
        col.addView(ctr, lp(-1, -2))

        fun showTimes(p: Long, d: Long) { pos.text = fmtTime(p); dur.text = fmtTime(d) }
        seek.onDrag = { f -> e.poke(); val d = IslandState.media?.duration ?: 0L; showTimes((d * f).toLong(), d) }
        seek.onSeek = { f ->
            val md = IslandState.media
            if (md != null && md.duration > 0) md.controller?.transportControls?.seekTo((md.duration * f).toLong())
            e.poke()
        }

        val bind = {
            IslandState.media?.let { md ->
                setArt(art, md)
                if (bg.tag !== md.art) { bg.tag = md.art; bg.setImageBitmap(md.art); if (md.art == null) bg.setBackgroundColor(0xFF1C1C1E.toInt()) }
                val (n, ic) = appInfo(ctx, md.pkg)
                if (appName.text != n) appName.text = n
                if (appIcon.tag !== ic) { appIcon.tag = ic; appIcon.setImageDrawable(ic) }
                if (title.text != md.title) title.text = md.title
                if (artist.text != md.artist) artist.text = md.artist
                showLyric(e, lyric, md)
                seek.color = e.prefs.accent(Color.WHITE)
                seek.playing = md.playing
                play.setRes(if (md.playing) R.drawable.ic_pause else R.drawable.ic_play)
                val has = md.duration > 0
                seek.visibility = if (has) View.VISIBLE else View.INVISIBLE
                times.visibility = seek.visibility
                if (!seek.dragging && has) {
                    val p = md.currentPos().coerceIn(0L, md.duration)
                    seek.fraction = p.toFloat() / md.duration
                    showTimes(p, md.duration)
                }
            }
            Unit
        }
        bind()
        return Content("e:media", root, e.expW, h, bind)
    }

    private fun expMedia(e: Env): Content {
        if (e.prefs.on("samsungMusic")) return expMediaSamsung(e)
        val ctx = e.ctx
        val col = ctx.column().apply { setPadding(e.dp(20), e.dp(20), e.dp(20), e.dp(12)) }

        val top = ctx.row()
        val art = artView(ctx, e.dp(14).toFloat())
        top.addView(art, lp(e.dp(60), e.dp(60)).apply { marginEnd = e.dp(14) })
        val texts = ctx.column()
        val title = ctx.label(16f, bold = true)
        val artist = ctx.label(14f, Col.GRAY)
        texts.addView(title)
        texts.addView(artist, lp(-2, -2).apply { topMargin = e.dp(4) })
        top.addView(texts, lp(0, -2, 1f))
        val wave = WaveView(ctx)
        top.addView(wave, lp(e.dp(26), e.dp(22)).apply { marginStart = e.dp(10) })
        col.addView(top)
        val lyric = lyricLabel(e)
        if (e.prefs.on("lyrics")) col.addView(lyric, lp(-1, -2).apply { topMargin = e.dp(10) })

        val prog = ctx.row()
        val pos = ctx.label(11f, Col.GRAY).apply { tabular() }
        val rem = ctx.label(11f, Col.GRAY).apply { tabular(); gravity = Gravity.END }
        val seek = SeekView(ctx)
        prog.addView(pos, lp(e.dp(40), -2))
        prog.addView(seek, lp(0, e.dp(24), 1f).apply { marginStart = e.dp(6); marginEnd = e.dp(6) })
        prog.addView(rem, lp(e.dp(44), -2))
        col.addView(prog, lp(-1, -2).apply { topMargin = e.dp(12) })

        val tc = { IslandState.media?.controller?.transportControls }
        val ctr = ctx.row(Gravity.CENTER)
        val prev = ctx.circleButton(R.drawable.ic_prev, Color.TRANSPARENT, Color.WHITE, 48, 8) { tc()?.skipToPrevious(); e.poke() }
        val play = ctx.circleButton(R.drawable.ic_pause, Color.TRANSPARENT, Color.WHITE, 56, 6) {
            if (IslandState.media?.playing == true) tc()?.pause() else tc()?.play(); e.poke()
        }
        val next = ctx.circleButton(R.drawable.ic_next, Color.TRANSPARENT, Color.WHITE, 48, 8) { tc()?.skipToNext(); e.poke() }
        ctr.addView(prev); ctr.addView(ctx.space(e.dp(30))); ctr.addView(play); ctr.addView(ctx.space(e.dp(30))); ctr.addView(next)
        col.addView(ctr, lp(-1, -2).apply { topMargin = e.dp(4) })

        fun showTimes(p: Long, d: Long) { pos.text = fmtTime(p); rem.text = "-" + fmtTime(d - p) }
        seek.onDrag = { f -> e.poke(); val d = IslandState.media?.duration ?: 0L; showTimes((d * f).toLong(), d) }
        seek.onSeek = { f ->
            val md = IslandState.media
            if (md != null && md.duration > 0) md.controller?.transportControls?.seekTo((md.duration * f).toLong())
            e.poke()
        }

        val bind = {
            IslandState.media?.let { md ->
                setArt(art, md)
                if (title.text != md.title) title.text = md.title
                if (artist.text != md.artist) artist.text = md.artist
                showLyric(e, lyric, md)
                wave.color = e.prefs.accent(md.color)
                seek.color = e.prefs.accent(Color.WHITE)
                wave.playing = md.playing
                play.setRes(if (md.playing) R.drawable.ic_pause else R.drawable.ic_play)
                prog.visibility = if (md.duration > 0) View.VISIBLE else View.INVISIBLE
                if (!seek.dragging && md.duration > 0) {
                    val p = md.currentPos().coerceIn(0L, md.duration)
                    seek.fraction = p.toFloat() / md.duration
                    showTimes(p, md.duration)
                }
            }
            Unit
        }
        bind()
        return Content("e:media", col, e.expW, e.dp(if (e.prefs.on("lyrics")) 232 else 204), bind)
    }

    private fun lyricLabel(e: Env) = e.ctx.label(15f, bold = true).apply {
        maxLines = 2; ellipsize = TextUtils.TruncateAt.END; text = ""
    }

    /** Letra de la línea que suena (cambia con un fundido suave). */
    private fun showLyric(e: Env, v: TextView, md: MediaInfo) {
        if (!e.prefs.on("lyrics")) return
        val line = Lyrics.line(md.title, md.artist, md.duration, md.currentPos()) ?: ""
        v.setTextColor(e.prefs.accent(if (md.color == Color.WHITE) Col.LIGHT else md.color))
        if (v.text.toString() == line) return
        v.animate().cancel()
        v.animate().alpha(0f).translationY(-e.dp(4).toFloat()).setDuration(140).withEndAction {
            v.text = line; v.translationY = e.dp(4).toFloat()
            v.animate().alpha(1f).translationY(0f).setDuration(220).start()
        }.start()
    }

    private fun avatarView(e: Env) = ImageView(e.ctx).apply { scaleType = ImageView.ScaleType.CENTER_CROP; ovalClip() }

    private fun setAvatar(v: ImageView, a: LiveAct) {
        if (a.avatar != null) {
            if (v.tag !== a.avatar) { v.tag = a.avatar; v.setImageDrawable(a.avatar); v.clearColorFilter(); v.background = null; v.setPadding(0, 0, 0, 0) }
        } else if (v.tag != "default") {
            v.tag = "default"
            v.setImageResource(R.drawable.ic_phone); v.setColorFilter(Color.WHITE); v.background = circleBg(Col.FILL)
            val p = v.context.dp(12); v.setPadding(p, p, p, p)
        }
    }

    private fun expIncoming(e: Env, key: String): Content {
        val ctx = e.ctx
        val r = ctx.row().apply { setPadding(e.dp(14), 0, e.dp(14), 0) }
        val av = avatarView(e)
        r.addView(av, lp(e.dp(50), e.dp(50)).apply { marginEnd = e.dp(12) })
        val c = ctx.column()
        val sub = ctx.label(13f, Col.GRAY)
        val name = ctx.label(19f, bold = true)
        c.addView(sub); c.addView(name, lp(-2, -2).apply { topMargin = e.dp(3) })
        r.addView(c, lp(0, -2, 1f))
        val decline = ctx.circleButton(R.drawable.ic_call_end, Col.RED, Color.WHITE, 50, 12) {
            if (!sendPending(ctx, IslandState.acts[key]?.decline)) IslandState.remove(key)
        }
        val accept = ctx.circleButton(R.drawable.ic_phone, Col.GREEN, Color.WHITE, 50, 12) {
            val a = IslandState.acts[key]
            if (!sendPending(ctx, a?.answer)) { if (a?.intent != null) e.open(a.intent, a.pkg) else IslandState.remove(key) }
        }
        r.addView(decline); r.addView(ctx.space(e.dp(12))); r.addView(accept)
        val bind = {
            IslandState.acts[key]?.let { a -> sub.text = a.appName.ifBlank { "Llamada" }; name.text = a.title; setAvatar(av, a) }
            Unit
        }
        bind()
        return Content("e:$key", r, e.expW, e.dp(84), bind)
    }

    private fun expCall(e: Env, key: String): Content {
        val ctx = e.ctx
        val r = ctx.row().apply { setPadding(e.dp(14), 0, e.dp(14), 0) }
        val av = avatarView(e)
        r.addView(av, lp(e.dp(50), e.dp(50)).apply { marginEnd = e.dp(12) })
        val c = ctx.column()
        val name = ctx.label(18f, bold = true)
        val time = ctx.label(15f, Col.GREEN).apply { tabular() }
        c.addView(name); c.addView(time, lp(-2, -2).apply { topMargin = e.dp(3) })
        r.addView(c, lp(0, -2, 1f))
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        // Silenciar micrófono y altavoz: usa los botones de la app de teléfono; si no los da, el sistema.
        var muteOn = am.isMicrophoneMute
        @Suppress("DEPRECATION") var spkOn = am.isSpeakerphoneOn
        lateinit var mute: ImageView
        lateinit var spk: ImageView
        fun paint() {
            mute.background = circleBg(if (muteOn) Color.WHITE else Col.FILL); mute.setColorFilter(if (muteOn) Color.BLACK else Color.WHITE)
            spk.background = circleBg(if (spkOn) Color.WHITE else Col.FILL); spk.setColorFilter(if (spkOn) Color.BLACK else Color.WHITE)
        }
        mute = ctx.circleButton(R.drawable.ic_mic, Col.FILL, Color.WHITE, 44, 11) {
            muteOn = !muteOn
            if (!sendPending(ctx, IslandState.acts[key]?.mute)) runCatching { am.isMicrophoneMute = muteOn }
            paint(); e.poke()
        }
        spk = ctx.circleButton(R.drawable.ic_speaker, Col.FILL, Color.WHITE, 44, 11) {
            spkOn = !spkOn
            if (!sendPending(ctx, IslandState.acts[key]?.speaker)) runCatching { @Suppress("DEPRECATION") am.setSpeakerphoneOn(spkOn) }
            paint(); e.poke()
        }
        paint()
        val hang = ctx.circleButton(R.drawable.ic_call_end, Col.RED, Color.WHITE, 50, 12) {
            if (!sendPending(ctx, IslandState.acts[key]?.hangup)) IslandState.remove(key)
        }
        r.addView(mute); r.addView(ctx.space(e.dp(8))); r.addView(spk); r.addView(ctx.space(e.dp(10)))
        r.addView(hang)
        val bind = {
            IslandState.acts[key]?.let { a -> name.text = a.title; time.text = if (a.chrono) chronoText(a) else a.text; setAvatar(av, a) }
            Unit
        }
        bind()
        return Content("e:$key", r, e.expW, e.dp(84), bind)
    }

    private fun expActivity(e: Env, key: String): Content {
        val ctx = e.ctx
        val r = ctx.row().apply { setPadding(e.dp(16), 0, e.dp(18), 0) }
        val icon = ImageView(ctx).apply { roundCorners(e.dp(10).toFloat()) }
        r.addView(icon, lp(e.dp(44), e.dp(44)).apply { marginEnd = e.dp(12) })
        val c = ctx.column()
        val app = ctx.label(12f, Col.GRAY)
        val title = ctx.label(16f, bold = true)
        val text = ctx.label(13f, Col.LIGHT)
        val bar = SeekView(ctx).apply { interactive = false }
        c.addView(app); c.addView(title, lp(-2, -2).apply { topMargin = e.dp(2) }); c.addView(text, lp(-2, -2).apply { topMargin = e.dp(2) })
        c.addView(bar, lp(-1, e.dp(14)).apply { topMargin = e.dp(4) })
        r.addView(c, lp(0, -2, 1f))
        val big = ctx.label(30f).apply { tabular(); typeface = Typeface.create("sans-serif-light", Typeface.NORMAL) }
        r.addView(big, lp(-2, -2).apply { marginStart = e.dp(8) })
        val bind = {
            IslandState.acts[key]?.let { a ->
                if (a.appIcon == null) {
                    if (icon.tag != "k") { icon.tag = "k"; val (res, tint) = kindIcon(a.kind); icon.setImageResource(res); icon.setColorFilter(tint); val p = e.dp(8); icon.setPadding(p, p, p, p); icon.background = circleBg(Col.FILL) }
                } else if (icon.tag !== a.appIcon) { icon.tag = a.appIcon; icon.setImageDrawable(a.appIcon) }
                app.text = a.appName; title.text = a.title; text.text = a.text
                text.visibility = if (a.text.isBlank()) View.GONE else View.VISIBLE
                big.setTextColor(kindIcon(a.kind).second)
                val bigText = if (a.chrono) chronoText(a) else a.short
                big.visibility = if (bigText.isNotEmpty()) View.VISIBLE else View.GONE
                big.text = bigText
                bar.visibility = if (a.progress >= 0) View.VISIBLE else View.GONE
                bar.color = kindIcon(a.kind).second
                if (a.progress >= 0) bar.fraction = a.progress / 100f
            }
            Unit
        }
        bind()
        return Content("e:$key", r, e.expW, e.dp(96), bind)
    }

    // ------------------------------------------------------------ avisos

    fun alert(e: Env, a: Alert, key: String): Content = when (a) {
        is Alert.Notif -> notifCard(e, a, key)
        is Alert.Charging -> charging(e, key, a.pct)
        is Alert.Unlock -> unlock(e, key)
        is Alert.Alarm -> wide(e, key, R.drawable.ic_alarm, Col.ORANGE, a.time, a.inText, Col.ORANGE)
        is Alert.Dnd -> pill(e, key, R.drawable.ic_moon, Col.PURPLE, "No molestar", if (a.on) "Sí" else "No", if (a.on) Col.PURPLE else Col.GRAY)
        is Alert.Torch -> pill(e, key, R.drawable.ic_torch, if (a.on) Col.YELLOW else Col.FILL, "Linterna", if (a.on) "Sí" else "No", if (a.on) Col.YELLOW else Col.GRAY)
        is Alert.Done -> done(e, key, a)
        is Alert.LowBattery -> batteryAlert(e, key, "Batería baja", a.pct, Col.RED)
        is Alert.Ringer -> ringer(e, key, a.mode)
        is Alert.Headphones -> headphones(e, key, a.name)
    }

    private fun batteryAlert(e: Env, key: String, label: String, pct: Int, color: Int): Content {
        val m = M(e)
        val (left, lw) = sideText(e, Color.WHITE, label, end = false)
        left.typeface = Typeface.DEFAULT
        val (pctText, pw) = sideText(e, color, "$pct%", end = true)
        val bw = (m.h * 0.9f).toInt()
        val bat = BatteryView(e.ctx).apply { level = pct / 100f; this.color = color }
        val right = e.ctx.row(Gravity.END or Gravity.CENTER_VERTICAL)
        right.addView(pctText, lp(pw, -2).apply { marginEnd = e.dp(4) })
        right.addView(bat, lp(bw, (m.h * 0.44f).toInt()))
        return frame(e, key, left, lw, m.h, right, pw + e.dp(4) + bw, m.h) {}
    }

    /** Cargando, como iPhone: rayo, porcentaje y una pila que se llena con un brillo. */
    private fun charging(e: Env, key: String, pct: Int): Content {
        val m = M(e)
        val bolt = e.ctx.tinted(R.drawable.ic_bolt, Col.GREEN)
        val (left, lw) = sideText(e, Color.WHITE, "Cargando", end = false)
        left.typeface = Typeface.DEFAULT
        val l = e.ctx.row()
        l.addView(bolt, lp(m.lead, m.lead).apply { marginEnd = e.dp(3) })
        l.addView(left, lp(lw, -2))
        val (pctText, pw) = sideText(e, Col.GREEN, "$pct%", end = true)
        val bw = (m.h * 1.0f).toInt()
        val bat = BatteryView(e.ctx).apply { level = pct / 100f; color = Col.GREEN }
        val right = e.ctx.row(Gravity.END or Gravity.CENTER_VERTICAL)
        right.addView(pctText, lp(pw, -2).apply { marginEnd = e.dp(5) })
        right.addView(bat, lp(bw, (m.h * 0.48f).toInt()))
        bat.post { bat.animateFill() }
        bolt.scaleX = 0.3f; bolt.scaleY = 0.3f; bolt.alpha = 0f
        bolt.animate().scaleX(1f).scaleY(1f).alpha(1f).setStartDelay(120).setDuration(420)
            .setInterpolator(android.view.animation.OvershootInterpolator(1.6f)).start()
        return frame(e, key, l, m.lead + e.dp(3) + lw, m.h, right, pw + e.dp(5) + bw, m.h) {}
    }

    /** Al desbloquear: el candado se abre con un destello verde. */
    private fun unlock(e: Env, key: String): Content {
        val m = M(e)
        val lock = LockView(e.ctx)
        lock.play()
        return frame(e, key, lock, m.lead, m.lead, View(e.ctx), m.lead, m.lead) {}
    }

    /** Píldora con icono de color a la izquierda y texto/estado a la derecha. */
    private fun pill(e: Env, key: String, res: Int, bg: Int, label: String, state: String, stateColor: Int): Content {
        val m = M(e)
        val icon = e.ctx.tinted(res, if (bg == Col.YELLOW) Color.BLACK else Color.WHITE).apply {
            background = roundBg(bg, m.lead / 2f)
            val p = (m.lead * 0.2f).toInt(); setPadding(p, p, p, p)
        }
        val pw = (m.lead * 1.5f).toInt()
        val (txt, tw) = sideText(e, Color.WHITE, label, end = false)
        txt.typeface = Typeface.DEFAULT
        val l = e.ctx.row()
        l.addView(icon, lp(pw, m.lead).apply { marginEnd = e.dp(6) })
        l.addView(txt, lp(tw, -2))
        val (st, sw) = sideText(e, stateColor, state, end = true)
        return frame(e, key, l, pw + e.dp(6) + tw, m.lead, st, sw, m.h) {}
    }

    /** Icono + texto grande a la izquierda y texto pequeño a la derecha (p. ej. la alarma). */
    private fun wide(e: Env, key: String, res: Int, tint: Int, big: String, small: String, smallColor: Int): Content {
        val m = M(e)
        val icon = e.ctx.tinted(res, tint)
        val (txt, tw) = sideText(e, Color.WHITE, big, end = false)
        val l = e.ctx.row()
        l.addView(icon, lp(m.lead, m.lead).apply { marginEnd = e.dp(5) })
        l.addView(txt, lp(tw, -2))
        val (st, sw) = sideText(e, smallColor, small, end = true)
        st.typeface = Typeface.DEFAULT
        st.setTextSize(TypedValue.COMPLEX_UNIT_PX, m.h * 0.4f)
        return frame(e, key, l, m.lead + e.dp(5) + tw, m.lead, st, sw, m.h) {}
    }

    /** Descarga terminada: icono de la app y "Listo ✓" que aparece con un rebote suave. */
    private fun done(e: Env, key: String, a: Alert.Done): Content {
        val m = M(e)
        val icon = a.icon?.let { d -> ImageView(e.ctx).apply { setImageDrawable(d); roundCorners(m.lead * 0.28f) } }
            ?: e.ctx.tinted(R.drawable.ic_download, Col.BLUE)
        val (txt, tw) = sideText(e, Col.GREEN, if (a.app == ReplyActivity.SENT) "Enviado" else "Listo", end = true)
        val check = e.ctx.tinted(R.drawable.ic_check, Color.WHITE).apply {
            background = circleBg(Col.GREEN); val p = (m.lead * 0.16f).toInt(); setPadding(p, p, p, p)
        }
        val r = e.ctx.row(Gravity.END or Gravity.CENTER_VERTICAL)
        r.addView(txt, lp(tw, -2).apply { marginEnd = e.dp(5) })
        r.addView(check, lp(m.lead, m.lead))
        check.scaleX = 0f; check.scaleY = 0f
        check.animate().scaleX(1f).scaleY(1f).setStartDelay(150).setDuration(380)
            .setInterpolator(android.view.animation.OvershootInterpolator(2f)).start()
        return frame(e, key, icon, m.lead, m.lead, r, tw + e.dp(5) + m.lead, m.lead) {}
    }

    /** Un botón del panel rápido. */
    class Tile(val label: String, val res: () -> Int, val on: () -> Boolean, val onColor: Int, val act: () -> Unit)

    /** Panel rápido (pulsación larga con la isla en reposo): dos filas de accesos directos. */
    fun quick(e: Env, tiles: List<Tile>): Content {
        val ctx = e.ctx
        val grid = ctx.column().apply { setPadding(e.dp(10), e.dp(14), e.dp(10), e.dp(8)) }
        val perRow = 5
        val refresh = ArrayList<() -> Unit>()
        tiles.chunked(perRow).forEachIndexed { ri, chunk ->
            val r = ctx.row(Gravity.CENTER)
            for (t in chunk) {
                val c = ctx.column().apply { gravity = Gravity.CENTER_HORIZONTAL }
                lateinit var b: ImageView
                fun paint() {
                    val o = t.on()
                    b.setRes(t.res())
                    b.background = circleBg(if (o) t.onColor else Col.FILL)
                    b.setColorFilter(if (o && t.onColor == Col.YELLOW) Color.BLACK else Color.WHITE)
                }
                b = ctx.circleButton(t.res(), Col.FILL, Color.WHITE, 46, 12) { t.act(); e.poke(); b.postDelayed({ paint() }, 250) }
                paint()
                refresh.add(::paint)
                c.addView(b)
                c.addView(ctx.label(10f, Col.LIGHT).apply { text = t.label; gravity = Gravity.CENTER; maxLines = 1 }, lp(-2, -2).apply { topMargin = e.dp(4) })
                r.addView(c, lp(0, -2, 1f))
            }
            repeat(perRow - chunk.size) { r.addView(View(ctx), lp(0, 1, 1f)) }
            grid.addView(r, lp(-1, -2).apply { if (ri > 0) topMargin = e.dp(10) })
        }
        val rows = (tiles.size + perRow - 1) / perRow
        return Content("q", grid, minOf(e.expW, e.dp(340)), e.dp(22 + rows * 72 + (rows - 1) * 10)) { refresh.forEach { it() } }
    }

    /** Pantalla bloqueada: candado cerrado (se abre al desbloquear). */
    fun locked(e: Env): Content {
        val m = M(e)
        val lock = LockView(e.ctx)
        // Si la pantalla ya está encendida, el candado empieza a abrirse esperando la huella o la cara.
        lock.post { if ((e.ctx.getSystemService(Context.POWER_SERVICE) as android.os.PowerManager).isInteractive) lock.anticipate() }
        return frame(e, "lock", lock, m.lead, m.lead, View(e.ctx), m.lead, m.lead) {}
    }

    private fun ringer(e: Env, key: String, mode: Int): Content {
        val m = M(e)
        val (res, color, word) = when (mode) {
            AudioManager.RINGER_MODE_SILENT -> Triple(R.drawable.ic_bell_off, Col.RED, "Silencio")
            AudioManager.RINGER_MODE_VIBRATE -> Triple(R.drawable.ic_vibrate, Col.ORANGE, "Vibración")
            else -> Triple(R.drawable.ic_bell, Col.FILL, "Sonido")
        }
        val pill = e.ctx.tinted(res, Color.WHITE).apply {
            background = roundBg(color, m.lead / 2f)
            val p = (m.lead * 0.2f).toInt(); setPadding(p, p, p, p)
        }
        val pw = (m.lead * 1.5f).toInt()
        val (txt, tw) = sideText(e, if (mode == AudioManager.RINGER_MODE_NORMAL) Color.WHITE else color, word, end = true)
        return frame(e, key, pill, pw, m.lead, txt, tw, m.h) {}
    }

    private fun headphones(e: Env, key: String, name: String): Content {
        val ctx = e.ctx
        val r = ctx.row().apply { setPadding(e.dp(14), 0, e.dp(18), 0) }
        val icon = ctx.tinted(R.drawable.ic_headphones, Color.WHITE).apply {
            background = circleBg(Col.FILL); val p = e.dp(10); setPadding(p, p, p, p)
        }
        r.addView(icon, lp(e.dp(44), e.dp(44)).apply { marginEnd = e.dp(12) })
        val c = ctx.column()
        c.addView(ctx.label(16f, bold = true).apply { text = name })
        c.addView(ctx.label(13f, Col.GREEN).apply { text = "Conectado" }, lp(-2, -2).apply { topMargin = e.dp(3) })
        r.addView(c, lp(0, -2, 1f))
        return Content(key, r, minOf(e.expW, e.dp(320)), e.dp(68))
    }

    /** Aviso de mensaje compacto y discreto: icono, nombre y una línea de texto. */
    private fun notifCard(e: Env, a: Alert.Notif, key: String): Content {
        val ctx = e.ctx
        // La parte de arriba queda libre para la cámara; el texto va justo debajo, sin taparse.
        val cam = e.baseH
        val h = cam + e.dp(50)
        val r = ctx.row().apply { setPadding(e.dp(12), cam, e.dp(16), e.dp(4)) }
        val icon = ImageView(ctx).apply { setImageDrawable(a.icon); scaleType = ImageView.ScaleType.CENTER_CROP; ovalClip() }
        r.addView(icon, lp(e.dp(34), e.dp(34)).apply { marginEnd = e.dp(10) })
        val c = ctx.column()
        val top = ctx.row()
        top.addView(ctx.label(14f, bold = true).apply { text = a.title }, lp(0, -2, 1f))
        top.addView(ctx.label(11f, Col.GRAY).apply { text = a.app }, lp(-2, -2).apply { marginStart = e.dp(8) })
        c.addView(top)
        if (a.text.isNotBlank()) c.addView(ctx.label(13f, Col.LIGHT).apply { text = a.text }, lp(-2, -2).apply { topMargin = e.dp(1) })
        r.addView(c, lp(0, -2, 1f))
        return Content(key, r, minOf(e.expW, e.dp(320)), h)
    }
}
