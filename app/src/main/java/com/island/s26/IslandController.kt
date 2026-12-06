package com.island.s26

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper

/**
 * Decide qué muestra la isla, igual que en iPhone:
 *  - Llamada entrante → se expande sola.
 *  - Aviso (notificación, carga, silencio, auriculares) → aparece unos segundos.
 *  - Actividades en vivo (llamada, temporizador, navegación, música) → modo compacto;
 *    si hay dos, la segunda va en la burbuja.
 *  - Toque = abrir app · Pulsación larga = expandir · Deslizar arriba = cerrar.
 */
class IslandController(
    private val ctx: Context,
    private val prefs: Prefs,
    private val island: IslandView,
    private val bubble: BubbleView,
    private val host: Host,
) {
    interface Host {
        fun setIslandTouchable(t: Boolean)
        fun placeBubble(visible: Boolean, offsetFromCenter: Int)
        /** Efecto succión: una "ventana" negra con el icono entra (absorb) o sale (emit) de la isla. */
        fun ghost(color: Int, absorb: Boolean)
        /** Notificación discreta bajo la cámara (null = ocultar). */
        fun banner(a: Alert.Notif?, tap: () -> Unit, dismiss: () -> Unit, long: () -> Unit = {})
        /** Acciones del sistema (captura, bloquear, panel de ajustes rápidos). */
        fun globalAction(id: Int)
    }

    private val main = Handler(Looper.getMainLooper())
    private val env = Env(ctx, prefs, ::open, ::poke)
    private var current: Content? = null
    private var bubbleKey: String? = null
    private var expandedKey: String? = null
    private var alert: Alert? = null
    private var alertSeq = 0
    private var hidden = false
    private var ticking = false
    /** Actividad elegida al deslizar (va primero en la isla). */
    private var selKey: String? = null
    private var navDir = 0
    /** Panel rápido abierto (linterna, No molestar, ajustes). */
    private var quick = false

    private val tick = Runnable { ticking = false; render() }
    private val endAlert = Runnable { alert = null; render() }
    private val endBanner = Runnable { host.banner(null, {}, {}) }
    private val autoCollapse = Runnable { expandedKey = null; quick = false; render() }

    init {
        island.tapAction = ::onTap
        island.longAction = ::onLong
        island.swipeUpAction = ::dismiss
        island.swipeHAction = ::swipe
        // Tocar fuera solo cierra la isla expandida; las notificaciones se quedan aunque uses el teléfono
        // (se van solas al acabar su tiempo o deslizándolas hacia arriba).
        island.outsideAction = { if (expandedKey != null || quick) { expandedKey = null; quick = false; render() } }
        island.wantsDouble = { current?.key == "idle" && prefs.on("quick") }
        island.doubleAction = { toggleTorch() }
        bubble.tapAction = { secondary()?.let(::openItem) }
        bubble.longAction = { secondary()?.let { expandedKey = it.key; poke(); render() } }
        IslandState.onChange = { render() }
        IslandState.onAlert = { showAlert(it) }
        render()
    }

    fun destroy() {
        IslandState.onChange = null
        IslandState.onAlert = null
        AudioViz.stop()
        main.removeCallbacksAndMessages(null)
    }

    /**
     * App en primer plano. Como en iPhone: mientras estás dentro de Spotify no se ve su
     * actividad en la isla; al salir, la isla la "recoge" con una animación suave.
     */
    private var foreground: String? = null
    fun setForeground(pkg: String) {
        if (pkg == foreground) return
        val old = foreground
        val locked = (ctx.getSystemService(Context.KEYGUARD_SERVICE) as android.app.KeyguardManager).isKeyguardLocked
        val fx = prefs.on("suction") && !locked && !hidden && alert == null && expandedKey == null
        val raw = if (fx) itemsRaw() else emptyList()
        // Abrir una app que tiene actividad en la isla: sale de la isla.
        val opening = raw.firstOrNull { pkgOf(it) == pkg }
        if (opening != null && old != null) host.ghost(colorOf(opening), absorb = false)
        foreground = pkg
        render()
        // Cerrar esa app: se "succiona" de vuelta a la isla.
        val closing = if (old != null && old != pkg) raw.firstOrNull { pkgOf(it) == old } else null
        if (closing != null && opening == null) host.ghost(colorOf(closing), absorb = true)
    }

    /** Color del destello: el de la carátula o el de la actividad (naranja temporizador, verde llamada…). */
    private fun colorOf(i: Item): Int = when (i) {
        is Item.Media -> prefs.accent(i.m.color)
        is Item.Act -> Contents.kindIcon(i.a.kind).second
    }

    private fun pkgOf(i: Item) = when (i) { is Item.Media -> i.m.pkg; is Item.Act -> i.a.pkg }

    private fun itemsRaw(): List<Item> = items(ignoreForeground = true)

    fun setHidden(h: Boolean) { hidden = h; if (!h) { current = null; bubbleKey = null; render() } }

    private var lastPreview = 0L
    fun previewNotif() {
        val now = System.currentTimeMillis()
        if (now - lastPreview < 350) return
        lastPreview = now
        showAlert(Alert.Notif(runCatching { ctx.packageManager.getApplicationIcon(ctx.packageName) }.getOrNull(),
            "Dynamic Island", "Vista previa", "Así se verán tus mensajes", null))
    }

    fun previewFlash() {
        val now = System.currentTimeMillis()
        if (now - lastPreview < 500) return
        lastPreview = now
        host.ghost(Col.ORANGE, absorb = true)
    }

    fun onPrefsChanged() {
        current = null; bubbleKey = null
        render()
        island.flashOutline()
    }

    private fun items(ignoreForeground: Boolean = false): List<Item> {
        val list = ArrayList<Item>()
        for (a in IslandState.acts.values) {
            val on = when (a.kind) {
                Kind.INCOMING, Kind.CALL -> prefs.on("calls")
                Kind.TIMER, Kind.REC -> prefs.on("timers")
                Kind.LIVE -> prefs.on("live")
                Kind.NAV -> prefs.on("nav")
                Kind.PROGRESS -> prefs.on("downloads")
                Kind.TORCH -> prefs.on("quick")
            }
            if (on && list.none { it is Item.Act && it.a.kind == a.kind && it.a.pkg == a.pkg }) list.add(Item.Act(a))
        }
        IslandState.media?.let { m ->
            // En pausa no se muestra (salvo que lo actives o tengas el reproductor abierto en la isla).
            val keep = m.playing || expandedKey == "media" ||
                (prefs.on("pausedMusic") && System.currentTimeMillis() - m.pausedAt < 3 * 60_000)
            if (prefs.on("music") && keep) list.add(Item.Media(m))
        }
        val fg = foreground
        val locked = (ctx.getSystemService(Context.KEYGUARD_SERVICE) as android.app.KeyguardManager).isKeyguardLocked
        if (!ignoreForeground && fg != null && !locked && prefs.on("hideForeground")) {
            list.removeAll { i ->
                val pkg = when (i) { is Item.Media -> i.m.pkg; is Item.Act -> i.a.pkg }
                pkg == fg && !(i is Item.Act && (i.a.kind == Kind.INCOMING || i.a.kind == Kind.REC))
            }
        }
        val sorted = list.sortedBy { it.priority }
        // La que elegiste deslizando va primero (salvo una llamada entrante).
        val sel = sorted.firstOrNull { it.key == selKey }
        if (sel == null || sorted.first().let { it is Item.Act && it.a.kind == Kind.INCOMING }) return sorted
        return listOf(sel) + sorted.filter { it !== sel }
    }

    /** Deslizar la isla a los lados: cambia de actividad (como las tarjetas de la Now Bar). */
    private fun swipe(dir: Int): Boolean {
        val k = current?.key ?: return false
        if (k.startsWith("a:")) { dismiss(); return true }
        val list = items().sortedBy { it.priority }
        if (list.size < 2) return false
        val curKey = when {
            k.startsWith("e:") -> k.removePrefix("e:")
            else -> items().firstOrNull()?.key
        }
        val idx = list.indexOfFirst { it.key == curKey }.coerceAtLeast(0)
        val next = list[((idx + dir) % list.size + list.size) % list.size]
        if (next.key == curKey) return false
        selKey = next.key
        if (expandedKey != null) { expandedKey = next.key; poke() }
        navDir = dir
        render()
        return true
    }

    private fun secondary(): Item? = items().getOrNull(1)

    fun render() {
        if (hidden) return
        val items = items()
        if (expandedKey != null && items.none { it.key == expandedKey }) expandedKey = null
        val incoming = items.firstOrNull { it is Item.Act && it.a.kind == Kind.INCOMING }
        val al = alert
        val exp = items.firstOrNull { it.key == expandedKey }
        syncViz()

        val key: String
        val build: () -> Content
        when {
            incoming != null -> { key = "e:${incoming.key}"; build = { Contents.expanded(env, incoming) } }
            al != null -> { env.bubble = false; key = "a:$alertSeq"; build = { Contents.alert(env, al, "a:$alertSeq") } }
            exp != null -> { key = "e:${exp.key}"; build = { Contents.expanded(env, exp) } }
            quick -> { key = "q"; build = { Contents.quick(env, tiles()) } }
            items.isNotEmpty() -> {
                env.bubble = items.size > 1
                key = Contents.compactKey(items[0]) + if (env.bubble) ":b" else ""
                build = { Contents.compact(env, items[0], key) }
            }
            (locked || unlocking) && prefs.on("unlock") -> { key = "lock"; build = { Contents.locked(env) } }
            else -> { key = "idle"; build = { Contents.idle(env) } }
        }

        val cur = current
        val dir = navDir.also { navDir = 0 }
        val c = if (cur == null || cur.key != key) build().also { current = it; island.show(it, dir) } else cur.also { it.bind() }
        // Puntitos de página en modo expandido si hay varias actividades.
        val pageList = items.sortedBy { it.priority }
        if (exp != null && incoming == null && al == null && pageList.size > 1)
            island.setPages(pageList.size, pageList.indexOfFirst { it.key == exp.key })
        else island.setPages(0, 0)

        val visible = key != "idle" || prefs.on("showIdle")
        island.setShown(visible)
        host.setIslandTouchable(visible)

        // Burbuja para la segunda actividad (solo en modo compacto).
        val sec = if (key.startsWith("c:")) items.getOrNull(1) else null
        val offset = c.w / 2 + env.dp(9) + env.actH / 2
        if (sec?.key != bubbleKey) {
            bubbleKey = sec?.key
            bubble.show(sec?.let { Contents.bubble(env, it) })
        }
        host.placeBubble(sec != null, offset)

        if (items.isNotEmpty() && !ticking) {
            ticking = true
            main.postDelayed(tick, if (key == "e:media") 250L else 500L)
        }
    }

    private fun itemFor(key: String) = items().firstOrNull { it.key == key }

    private fun onTap() {
        val k = current?.key ?: return
        when {
            k == "idle" || k == "q" -> Unit
            k.startsWith("a:") -> { (alert as? Alert.Notif)?.let { open(it.intent, null) }; dismiss() }
            k.startsWith("e:") -> {
                val it = itemFor(k.removePrefix("e:")) ?: return
                openItem(it)
                if (!(it is Item.Act && it.a.kind == Kind.INCOMING)) { expandedKey = null; render() }
            }
            k.startsWith("c:") -> items().firstOrNull()?.let(::openItem)
        }
    }

    private fun onLong() {
        val k = current?.key ?: return
        when {
            k == "idle" -> if (prefs.on("quick")) { quick = true; poke(); render() } else openSettings()
            k == "q" -> { quick = false; render() }
            k.startsWith("a:") && (alert as? Alert.Notif)?.reply != null && prefs.on("reply") -> reply(alert as Alert.Notif)
            k.startsWith("c:") -> { expandedKey = items().firstOrNull()?.key; poke(); render() }
            else -> dismiss()
        }
    }

    private fun dismiss() {
        main.removeCallbacks(endAlert)
        alert = null
        expandedKey = null
        quick = false
        render()
    }

    private fun poke() {
        main.removeCallbacks(autoCollapse)
        if (expandedKey != null || quick) main.postDelayed(autoCollapse, if (quick) 5000 else 8000)
    }

    private fun showAlert(a: Alert) {
        val feature = when (a) {
            is Alert.Notif -> "notifs"
            is Alert.Charging, is Alert.LowBattery -> "battery"
            is Alert.Ringer -> "ringer"
            is Alert.Headphones -> "headphones"
            is Alert.Unlock -> "unlock"
            is Alert.Alarm -> "alarm"
            is Alert.Dnd, is Alert.Torch -> "quick"
            is Alert.Done -> if (a.app == ReplyActivity.SENT) "reply" else "downloads"
        }
        if (!prefs.on(feature)) return
        if (a is Alert.Notif && prefs.int(Prefs.N_STYLE) != 0) {
            // Estilo discreto: la isla no cambia; el mensaje sale pequeño debajo de la cámara.
            main.removeCallbacks(endBanner)
            host.banner(a, { open(a.intent, null); endBanner.run() }, { endBanner.run() },
                { if (a.reply != null && prefs.on("reply")) { endBanner.run(); reply(a) } })
            main.postDelayed(endBanner, prefs.notifSeconds * 1000L)
            return
        }
        // Con el panel abierto, los cambios que haces desde él no lo cierran.
        if (quick && (a is Alert.Ringer || a is Alert.Dnd || a is Alert.Torch)) { poke(); render(); return }
        // El candado no tapa un aviso más importante que ya se esté viendo.
        if (a is Alert.Unlock && (alert != null || items().any { it is Item.Act && it.a.kind == Kind.INCOMING })) return
        expandedKey = null
        quick = false
        alert = a
        alertSeq++
        main.removeCallbacks(endAlert)
        main.postDelayed(endAlert, when (a) {
            is Alert.Notif -> prefs.notifSeconds * 1000L
            is Alert.Unlock -> 1100L
            is Alert.Alarm -> 4500L
            is Alert.Charging -> 3200L
            else -> 2600L
        })
        render()
    }

    private fun openItem(i: Item) {
        when (i) {
            is Item.Media -> open(i.m.intent, i.m.pkg)
            is Item.Act -> if (i.a.kind == Kind.TORCH) toggleTorch() else open(i.a.intent, i.a.pkg)
        }
    }

    /** Pantalla bloqueada: candado cerrado; al desbloquear se abre (como Face ID). */
    private var locked = false
    /** El candado que ya se ve se abre ahí mismo (sin cambiar de vista), en cuanto se reconoce la huella o la cara. */
    private var unlocking = false
    private val endUnlock = Runnable { unlocking = false; render() }
    private fun lockView(): LockView? = (current?.takeIf { it.key == "lock" }?.view as? android.view.ViewGroup)?.let { g ->
        (0 until g.childCount).map { g.getChildAt(it) }.firstOrNull { it is LockView } as? LockView
    }

    /** Pantalla encendida/apagada con el teléfono bloqueado: el candado empieza (o deja) la transición. */
    fun setScreen(on: Boolean) {
        if (!locked) return
        if (on) lockView()?.anticipate() else lockView()?.relax()
    }

    fun setLocked(l: Boolean) {
        if (l == locked) return
        locked = l
        main.removeCallbacks(endUnlock)
        if (l) { unlocking = false; render(); return }
        val lock = lockView()
        if (lock != null) {
            unlocking = true
            lock.play()
            main.postDelayed(endUnlock, 800)
        } else showAlert(Alert.Unlock)
    }

    private fun closePanel() { quick = false; render() }

    private fun launch(i: Intent) {
        closePanel()
        runCatching { ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    private fun audio() = ctx.getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager

    private fun tiles(): List<Contents.Tile> {
        val am = audio()
        return listOf(
            Contents.Tile("Linterna", { R.drawable.ic_torch }, { Torch.on }, Col.YELLOW) { toggleTorch() },
            Contents.Tile("No molestar", { R.drawable.ic_moon }, { IslandNotificationService.dndOn }, Col.PURPLE) { toggleDnd() },
            Contents.Tile("Sonido", {
                when (am.ringerMode) {
                    android.media.AudioManager.RINGER_MODE_SILENT -> R.drawable.ic_bell_off
                    android.media.AudioManager.RINGER_MODE_VIBRATE -> R.drawable.ic_vibrate
                    else -> R.drawable.ic_bell
                }
            }, { am.ringerMode != android.media.AudioManager.RINGER_MODE_NORMAL }, Col.ORANGE) { cycleRinger() },
            Contents.Tile("Internet", { R.drawable.ic_wifi }, { false }, Col.BLUE) {
                launch(Intent(if (android.os.Build.VERSION.SDK_INT >= 29) android.provider.Settings.Panel.ACTION_INTERNET_CONNECTIVITY else android.provider.Settings.ACTION_WIFI_SETTINGS))
            },
            Contents.Tile("Volumen", { R.drawable.ic_speaker }, { false }, Col.BLUE) {
                closePanel()
                am.adjustStreamVolume(android.media.AudioManager.STREAM_MUSIC, android.media.AudioManager.ADJUST_SAME, android.media.AudioManager.FLAG_SHOW_UI)
            },
            Contents.Tile("Captura", { R.drawable.ic_screenshot }, { false }, Col.BLUE) {
                // Primero se cierra el panel para que no salga en la captura.
                closePanel()
                main.postDelayed({ host.globalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_TAKE_SCREENSHOT) }, 650)
            },
            Contents.Tile("Cámara", { R.drawable.ic_camera }, { false }, Col.BLUE) {
                launch(Intent(android.provider.MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA))
            },
            Contents.Tile("Bloquear", { R.drawable.ic_lock }, { false }, Col.BLUE) {
                closePanel()
                main.postDelayed({ host.globalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN) }, 250)
            },
            Contents.Tile("Panel", { R.drawable.ic_grid }, { false }, Col.BLUE) {
                closePanel()
                host.globalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS)
            },
            Contents.Tile("Ajustes", { R.drawable.ic_settings }, { false }, Col.BLUE) { closePanel(); openSettings() },
        )
    }

    /** Sonido → Vibración → Silencio → Sonido. */
    private fun cycleRinger() {
        val am = audio()
        val next = when (am.ringerMode) {
            android.media.AudioManager.RINGER_MODE_NORMAL -> android.media.AudioManager.RINGER_MODE_VIBRATE
            android.media.AudioManager.RINGER_MODE_VIBRATE -> android.media.AudioManager.RINGER_MODE_SILENT
            else -> android.media.AudioManager.RINGER_MODE_NORMAL
        }
        val ok = runCatching { am.ringerMode = next; true }.getOrDefault(false)
        // Sin permiso para "Silencio": salta directamente a Sonido.
        if (!ok) runCatching { am.ringerMode = android.media.AudioManager.RINGER_MODE_NORMAL }
    }

    private fun toggleTorch() {
        val on = Torch.toggle(ctx) ?: return
        if (!on) showAlert(Alert.Torch(false))
    }

    private fun toggleDnd() {
        if (!IslandNotificationService.toggleDnd()) openSettings()
    }

    /** Abre la caja para responder el mensaje sin salir de lo que estás haciendo. */
    private fun reply(a: Alert.Notif) {
        main.removeCallbacks(endAlert)
        alert = null
        render()
        Reply.pending = a
        runCatching {
            ctx.startActivity(Intent(ctx, ReplyActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION or Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS))
        }
    }

    /** Ecualizador real: solo escucha mientras suena música y lo tienes activado (con permiso). */
    private fun syncViz() {
        val want = prefs.on("visualizer") && IslandState.media?.playing == true &&
            ctx.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED
        if (want && !AudioViz.active) AudioViz.start() else if (!want && AudioViz.active) AudioViz.stop()
    }

    private fun open(pi: PendingIntent?, pkg: String?) {
        if (sendPending(ctx, pi)) return
        val launch = pkg?.let { ctx.packageManager.getLaunchIntentForPackage(it) } ?: return
        runCatching { ctx.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    private fun openSettings() {
        runCatching { ctx.startActivity(Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }
}
