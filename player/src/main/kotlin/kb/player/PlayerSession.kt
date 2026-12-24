package kb.player

import androidx.compose.runtime.*
import androidx.compose.ui.awt.ComposeDialog
import kb.core.EpisodeDto
import kb.core.SubDto
import kotlinx.coroutines.*
import uk.co.caprica.vlcj.player.base.MediaPlayer
import uk.co.caprica.vlcj.player.base.MediaPlayerEventAdapter
import uk.co.caprica.vlcj.player.embedded.EmbeddedMediaPlayer
import java.awt.*
import java.awt.event.*
import java.awt.image.BufferedImage
import java.util.Locale
import javax.swing.JFrame
import javax.swing.SwingUtilities
import kotlin.math.abs
import kotlin.math.roundToInt

/** Ulaz u plejer: otvara (ili zamjenjuje) prozor plejera. */
object TribePlayer {
    private var cur: PlayerSession? = null

    /** kind: movie | episode | show (serija → sljedeća za gledanje, inače prva epizoda) */
    fun open(base: String, kind: String, id: Long, fromStart: Boolean = false, onClosed: () -> Unit = {}) {
        SwingUtilities.invokeLater {
            cur?.close()
            runCatching {
                cur = PlayerSession(PlayerApi(base)) { cur = null; onClosed() }.also { it.start(kind, id, fromStart) }
            }.onFailure {
                cur = null
                javax.swing.JOptionPane.showMessageDialog(null, "Plejer ne može da se pokrene:\n${it.message}", "Tribe Play", javax.swing.JOptionPane.ERROR_MESSAGE)
            }
        }
    }
}

/** Šta se pušta. */
internal data class PlayInfo(
    val key: String, val kind: String, val id: Long,
    val title: String, val subtitle: String?, val url: String,
    val subs: List<SubDto>, val startMs: Long,
    val next: EpisodeDto?, val nextLabel: String?,
)

/** Izbor titla: 0 isključen, 1 tekst sa servera (crta plejer), 2 traka iz fajla (crta VLC, npr. slikovni titl). */
internal data class SubOpt(val label: String, val type: Int, val url: String? = null, val vlcId: Int = -1, val lang: String = "", val def: Boolean = false)
internal data class AudioOpt(val label: String, val id: Int)

/** Popuni/Razvuci sami pronađu i odsijeku crne trake utisnute u sliku (pa uvećaju / razvuku preko ekrana). */
internal val VIDEO_MODES = listOf("Original", "Popuni", "Razvuci")

internal class PlayerSession(val api: PlayerApi, private val onClosed: () -> Unit) {
    val frame = JFrame("Tribe Play")
    private val canvas = Canvas()
    private lateinit var overlay: ComposeDialog
    private lateinit var mp: EmbeddedMediaPlayer
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var closed = false

    // ---------- stanje za prikaz ----------
    var info by mutableStateOf<PlayInfo?>(null)
    var error by mutableStateOf<String?>(null)
    var position by mutableLongStateOf(0L)
    var duration by mutableLongStateOf(0L)
    var playing by mutableStateOf(false)
    var buffering by mutableStateOf(true)
    var controls by mutableStateOf(true)
    var lastInput by mutableLongStateOf(System.currentTimeMillis())
    var full by mutableStateOf(true)
    /** otvoren panel: subs | audio | style */
    var panel by mutableStateOf<String?>(null)
    var panelIndex by mutableIntStateOf(0)
    var subOpts by mutableStateOf(listOf(SubOpt("Isključeni", 0)))
    var subSel by mutableIntStateOf(0)
    var cueText by mutableStateOf<String?>(null)
    var audioOpts by mutableStateOf<List<AudioOpt>>(emptyList())
    var audioSel by mutableIntStateOf(-1)
    var videoMode by mutableIntStateOf(PlayerPrefs.videoMode.let { if (it == 3) 1 else if (it == 4) 2 else it }.coerceIn(0, VIDEO_MODES.lastIndex))
    var subColor by mutableIntStateOf(PlayerPrefs.subColor.coerceIn(0, SubStyle.colors.lastIndex))
    var subSize by mutableIntStateOf(PlayerPrefs.subSize.coerceIn(0, SubStyle.sizes.lastIndex))
    var subBg by mutableIntStateOf(PlayerPrefs.subBg.coerceIn(0, SubStyle.backgrounds.lastIndex))
    var volume by mutableIntStateOf(PlayerPrefs.volume.coerceIn(0, 150))
    var muted by mutableStateOf(false)
    var countdown by mutableStateOf<Int?>(null)
    var toast by mutableStateOf<String?>(null)
    private var toastJob: Job? = null

    private var cues: List<Cue> = emptyList()
    private var embCount = 0
    private var windowed = Rectangle(0, 0, 0, 0)
    // „bez traka": izmjerene ugrađene crne trake (udio širine/visine)
    private var barX = 0.0
    private var barY = 0.0
    private var barsReady = false
    private var barsJob: Job? = null
    private var loadJob: Job? = null
    private var lastReport = 0L
    // glatko vrijeme za titl (VLC javlja vrijeme u skokovima)
    private var vlcT = -1L
    private var vlcWall = 0L

    // =====================================================================
    fun start(kind: String, id: Long, fromStart: Boolean) {
        val screen = runCatching { MouseInfo.getPointerInfo().device.defaultConfiguration.bounds }.getOrNull()
            ?: GraphicsEnvironment.getLocalGraphicsEnvironment().defaultScreenDevice.defaultConfiguration.bounds
        windowed = Rectangle(screen.x + screen.width / 8, screen.y + screen.height / 8, screen.width * 3 / 4, screen.height * 3 / 4)

        frame.isUndecorated = true
        frame.background = Color.BLACK
        frame.contentPane.background = Color.BLACK
        frame.contentPane.layout = BorderLayout()
        canvas.background = Color.BLACK
        frame.contentPane.add(canvas, BorderLayout.CENTER)
        runCatching { frame.iconImage = javax.imageio.ImageIO.read(javaClass.classLoader.getResourceAsStream("icon.png")) }
        frame.defaultCloseOperation = JFrame.DO_NOTHING_ON_CLOSE
        frame.addWindowListener(object : WindowAdapter() {
            override fun windowClosing(e: WindowEvent) = close()
            override fun windowActivated(e: WindowEvent) { if (::overlay.isInitialized && overlay.isVisible) overlay.toFront() }
            override fun windowDeiconified(e: WindowEvent) { syncOverlay() }
        })
        frame.bounds = screen
        frame.isVisible = true

        val factory = Vlc.factory()
        mp = factory.mediaPlayers().newEmbeddedMediaPlayer()
        mp.videoSurface().set(factory.videoSurfaces().newVideoSurface(canvas))
        mp.input().enableKeyInputHandling(false)
        mp.input().enableMouseInputHandling(false)
        mp.events().addMediaPlayerEventListener(object : MediaPlayerEventAdapter() {
            // VLC javlja sa svoje niti — ne smije se odavde zvati VLC → prebaci na Swing nit
            override fun playing(m: MediaPlayer) = ui { playing = true; buffering = false; onStarted() }
            override fun paused(m: MediaPlayer) = ui { playing = false }
            override fun stopped(m: MediaPlayer) = ui { playing = false }
            override fun buffering(m: MediaPlayer, newCache: Float) = ui { buffering = newCache < 100f }
            override fun videoOutput(m: MediaPlayer, newCount: Int) = ui { if (newCount > 0) applyMode() }
            override fun finished(m: MediaPlayer) = ui { onFinished() }
            override fun error(m: MediaPlayer) = ui { error = "Ne mogu da pustim ovaj fajl." }
        })

        overlay = ComposeDialog(frame, Dialog.ModalityType.MODELESS).apply {
            isUndecorated = true
            isTransparent = true
            background = Color(0, 0, 0, 0)
            setContent { PlayerOverlay(this@PlayerSession) }
        }
        frame.addComponentListener(object : ComponentAdapter() {
            override fun componentMoved(e: ComponentEvent) = syncOverlay()
            override fun componentResized(e: ComponentEvent) { syncOverlay(); applyMode() }
        })
        // cio ekran: iznad trake zadataka dok je plejer aktivan; kad korisnik ode u drugi program, pusti ga preko
        // tastatura ide sloju sa kontrolama; ako fokus ipak dobije prozor sa videom (traka zadataka, Alt+Tab) — proslijedi i vrati fokus
        KeyboardFocusManager.getCurrentKeyboardFocusManager().addKeyEventDispatcher(keyDispatcher)
        frame.addWindowFocusListener(object : WindowAdapter() {
            override fun windowGainedFocus(e: WindowEvent) {
                SwingUtilities.invokeLater { if (!closed) { overlay.toFront(); overlay.requestFocus() } }
            }
        })
        val focusL = object : WindowFocusListener {
            override fun windowGainedFocus(e: WindowEvent) = setTop(full)
            override fun windowLostFocus(e: WindowEvent) { if (e.oppositeWindow == null) setTop(false) }
        }
        frame.addWindowFocusListener(focusL)
        overlay.addWindowFocusListener(focusL)
        syncOverlay()
        overlay.isVisible = true
        setTop(true)
        frame.toFront(); overlay.toFront(); overlay.requestFocus()

        // osvježavanje vremena, titla, skrivanje kontrola, javljanje napretka
        scope.launch {
            while (isActive) {
                tick()
                delay(80)
            }
        }
        load(kind, id, fromStart)
    }

    /** Svi tasteri dok je fokus u prozoru plejera (video ili sloj kontrola), bez obzira na fokus unutar Compose-a. */
    private val keyDispatcher = KeyEventDispatcher { e ->
        val w = SwingUtilities.getWindowAncestor(e.component) ?: (e.component as? Window)
        if (closed || (w !== frame && w !== overlay && e.component !== frame)) return@KeyEventDispatcher false
        if (e.id == KeyEvent.KEY_PRESSED) onKey(e.keyCode, e.isShiftDown)
        true
    }

    private fun setTop(v: Boolean) {
        if (frame.isAlwaysOnTop != v) frame.isAlwaysOnTop = v
        if (::overlay.isInitialized && overlay.isAlwaysOnTop != v) overlay.isAlwaysOnTop = v
    }

    private fun ui(f: () -> Unit) = SwingUtilities.invokeLater { if (!closed) f() }

    private fun syncOverlay() {
        if (!::overlay.isInitialized) return
        overlay.bounds = frame.bounds
    }

    // ---------- učitavanje ----------
    fun load(kind: String, id: Long, fromStart: Boolean) {
        loadJob?.cancel()
        error = null; countdown = null; buffering = true; cueText = null; cues = emptyList()
        barsReady = false; barX = 0.0; barY = 0.0; barsJob?.cancel(); appliedKey = ""
        loadJob = scope.launch {
            val r = withContext(Dispatchers.IO) {
                runCatching {
                    if (kind == "movie") {
                        val m = api.movie(id)
                        PlayInfo("m:${m.id}", "movie", m.id, m.title, m.year?.toString(), api.url(m.streamUrl)!!, m.subtitles,
                            if (fromStart) 0 else m.positionMs, null, null) to api.embSubs("movie", m.id)
                    } else {
                        val epId = if (kind == "show") {
                            val s = api.show(id)
                            (s.nextUp ?: s.seasons.filter { it.number > 0 }.flatMap { it.episodes }.firstOrNull()
                                ?: s.seasons.flatMap { it.episodes }.first()).id
                        } else id
                        val e = api.episode(epId)
                        val show = runCatching { api.show(e.showId) }.getOrNull()
                        val all = show?.seasons?.flatMap { it.episodes }?.filter { it.season > 0 } ?: emptyList()
                        val idx = all.indexOfFirst { it.id == e.id }
                        val nx = if (idx >= 0) all.getOrNull(idx + 1) else null
                        PlayInfo("e:${e.id}", "episode", e.id, show?.title ?: "Epizoda",
                            "S${e.season} · E${e.episode}" + (e.title?.let { "  $it" } ?: ""),
                            api.url(e.streamUrl)!!, e.subtitles, if (fromStart) 0 else e.positionMs,
                            nx, nx?.let { "S${it.season} · E${it.episode}" + (it.title?.let { t -> "  $t" } ?: "") }) to api.embSubs("episode", e.id)
                    }
                }
            }
            r.onFailure { error = "Ne mogu da učitam podatke sa servera."; buffering = false }
            val (pi, emb) = r.getOrNull() ?: return@launch
            info = pi
            frame.title = pi.title + (pi.subtitle?.let { " · $it" } ?: "")
            // titlovi: spoljni (pored fajla) pa ugrađeni tekstualni iz MKV-a — sve crta plejer
            val opts = ArrayList<SubOpt>()
            opts.add(SubOpt("Isključeni", 0))
            pi.subs.forEach { s -> opts.add(SubOpt(s.label.ifBlank { langName(s.language) }, 1, s.url + (if ('?' in s.url) "&" else "?") + "vtt=1", lang = s.language)) }
            emb.forEach { s -> opts.add(SubOpt((s.label.ifBlank { langName(s.language) }) + " · ugrađeni", 1, s.url, lang = s.language, def = s.default)) }
            embCount = emb.size
            subOpts = opts
            val pick = when {
                pi.subs.isNotEmpty() -> 1
                else -> opts.indexOfFirst { it.type == 1 && it.lang.lowercase() in PREF_LANGS }.takeIf { it > 0 }
                    ?: opts.indexOfFirst { it.type == 1 && it.def }.takeIf { it > 0 } ?: 0
            }
            audioOpts = emptyList(); audioSel = -1
            val opt = if (pi.startMs > 5_000) arrayOf(":start-time=" + String.format(Locale.US, "%.2f", pi.startMs / 1000.0)) else emptyArray()
            mp.media().play(pi.url, *opt)
            selectSub(pick)
            if (videoMode >= 1) startBars()
        }
    }

    private fun onStarted() {
        mp.audio().setVolume(volume)
        mp.audio().setMute(muted)
        refreshTracks()
        applyMode()
        // VLC sam uključi podrazumijevani ugrađeni titl → ugasi ga ako titl crta plejer
        scope.launch { repeat(3) { enforceSpu(); delay(700) } }
    }

    private fun enforceSpu() {
        val o = subOpts.getOrNull(subSel) ?: return
        val want = if (o.type == 2) o.vlcId else -1
        if (mp.subpictures().track() != want) mp.subpictures().setTrack(want)
    }

    private fun refreshTracks() {
        val a = mp.audio().trackDescriptions().filter { it.id() >= 0 }
        audioOpts = a.mapIndexed { i, t -> AudioOpt(cleanTrack(t.description(), "Zvuk ${i + 1}"), t.id()) }
        audioSel = mp.audio().track()
        // trake titla iz fajla koje plejer ne zna da pročita kao tekst (slikovni PGS/VobSub) → nudi ih preko VLC-a
        val spu = mp.subpictures().trackDescriptions().filter { it.id() >= 0 }
        if (spu.size > embCount) {
            val base = subOpts.filter { it.type != 2 }
            subOpts = base + spu.mapIndexed { i, t -> SubOpt(cleanTrack(t.description(), "Titl ${i + 1}") + " · iz fajla", 2, vlcId = t.id()) }
        }
    }

    // ---------- radnje ----------
    fun selectSub(i: Int) {
        val o = subOpts.getOrNull(i) ?: return
        subSel = i
        cues = emptyList(); cueText = null
        when (o.type) {
            0, 1 -> if (::mp.isInitialized && mp.status().isPlayable) mp.subpictures().setTrack(-1)
            2 -> mp.subpictures().setTrack(o.vlcId)
        }
        if (o.type == 1 && o.url != null) scope.launch {
            val c = withContext(Dispatchers.IO) { runCatching { Vtt.parse(api.text(o.url)) }.getOrNull() }
            if (subSel == i) {
                if (c == null) flash("Titl nije mogao da se učita") else cues = c
            }
        }
    }

    fun selectAudio(id: Int) { mp.audio().setTrack(id); audioSel = id }

    fun togglePlay() {
        if (error != null) return
        if (mp.status().isPlaying) mp.controls().pause() else mp.controls().play()
        poke()
    }

    fun seekBy(ms: Long) {
        val d = mp.status().length().takeIf { it > 0 } ?: return
        seekTo((mp.status().time() + ms).coerceIn(0, d - 1000))
    }

    fun seekTo(ms: Long) {
        mp.controls().setTime(ms)
        position = ms; vlcT = ms; vlcWall = System.currentTimeMillis()
        poke()
    }

    fun volumeBy(d: Int) {
        volume = (volume + d).coerceIn(0, 150); muted = false
        mp.audio().setVolume(volume); mp.audio().setMute(false)
        PlayerPrefs.volume = volume
        flash("Jačina $volume %")
    }

    fun toggleMute() { muted = !muted; mp.audio().setMute(muted); flash(if (muted) "Zvuk isključen" else "Zvuk uključen") }

    fun setMode(m: Int) {
        videoMode = m; PlayerPrefs.videoMode = m
        barsJob?.cancel(); barsReady = false
        if (m >= 1) startBars()
        applyMode()
        flash("Slika: " + VIDEO_MODES[m])
    }

    fun setStyle(color: Int = subColor, size: Int = subSize, bg: Int = subBg) {
        subColor = color; subSize = size; subBg = bg
        PlayerPrefs.subColor = color; PlayerPrefs.subSize = size; PlayerPrefs.subBg = bg
    }

    fun toggleFull() {
        if (full) {
            frame.bounds = windowed
        } else {
            windowed = frame.bounds
            frame.bounds = frame.graphicsConfiguration.bounds
        }
        full = !full
        setTop(full)
        poke()
    }

    fun moveWindow(x: Int, y: Int) { if (!full) frame.setLocation(x, y) }
    fun resizeWindow(w: Int, h: Int) { if (!full) frame.setSize(w.coerceAtLeast(480), h.coerceAtLeast(270)) }

    fun playNext() {
        val nx = info?.next ?: return
        report(final = true)
        countdown = null
        load("episode", nx.id, true)
    }

    fun restart() { seekTo(0); if (!mp.status().isPlaying) mp.controls().play() }

    fun poke() { lastInput = System.currentTimeMillis(); controls = true }

    fun flash(msg: String) {
        toast = msg
        toastJob?.cancel()
        toastJob = scope.launch { delay(1600); toast = null }
    }

    private fun onFinished() {
        val pi = info ?: return
        val dur = duration.coerceAtLeast(1)
        Thread { api.progress(pi.key, dur, dur) }.start()
        playing = false
        if (pi.next != null) {
            countdown = 10
            scope.launch {
                while (true) {
                    delay(1000)
                    val c = countdown ?: break
                    if (c <= 1) { playNext(); break } else countdown = c - 1
                }
            }
        } else close()
    }

    private fun tick() {
        if (!::mp.isInitialized || closed) return
        val now = System.currentTimeMillis()
        val t = mp.status().time()
        val len = mp.status().length()
        if (t != vlcT) { vlcT = t; vlcWall = now }
        val smooth = if (mp.status().isPlaying && vlcT >= 0) vlcT + (now - vlcWall).coerceAtMost(1000) else vlcT
        position = smooth.coerceAtLeast(0)
        if (len > 0) duration = len
        cueText = if (cues.isEmpty()) null else Vtt.at(cues, smooth)
        if (controls && playing && panel == null && countdown == null && now - lastInput > 3500) controls = false
        if (playing && now - lastReport > 10_000) report()
        // VLC ponekad javi „slika spremna" prije nego što zna dimenzije (nova epizoda) → provjeri i primijeni režim slike
        if (now - lastModeCheck > 500) {
            lastModeCheck = now
            val d = mp.video().videoDimension()
            if (d != null && d.width > 0) {
                val k = "$videoMode|${d.width}x${d.height}|${canvas.width}x${canvas.height}|$barsReady|$barX|$barY|${info?.key}"
                if (k != appliedKey) applyMode()
            }
        }
    }
    private var lastModeCheck = 0L

    fun report(final: Boolean = false) {
        val pi = info ?: return
        if (!::mp.isInitialized || NO_REPORT) return
        val pos = mp.status().time()
        val dur = mp.status().length().takeIf { it > 0 } ?: return
        if (pos < 10_000 && !final) return
        lastReport = System.currentTimeMillis()
        Thread { api.progress(pi.key, pos, dur) }.apply { isDaemon = !final }.start()
    }

    // ---------- slika: original / popuni / razvuci / bez traka ----------
    /** šta je posljednje primijenjeno (režim, izvor, prozor, trake) — da tick primijeni ponovo kad se nešto promijeni */
    private var appliedKey = ""

    fun applyMode() {
        if (!::mp.isInitialized) return
        val d = mp.video().videoDimension() ?: return
        val w = canvas.width; val h = canvas.height
        if (w <= 0 || h <= 0 || d.width <= 0 || d.height <= 0) return
        appliedKey = "$videoMode|${d.width}x${d.height}|${w}x$h|$barsReady|$barX|$barY|${info?.key}"
        val a = w.toDouble() / h
        var cx = 0.0; var cy = 0.0; var cw = d.width.toDouble(); var ch = d.height.toDouble()
        val m = videoMode       // dok mjeri trake: popuni/razvuci bez traka (barX/barY = 0), poslije sa izmjerenim
        if (m >= 1) { cx = barX * d.width; cy = barY * d.height; cw = d.width - 2 * cx; ch = d.height - 2 * cy }
        val cropAspect = m == 1
        val stretch = m == 2
        if (cropAspect) {
            if (cw / ch > a) { val nw = ch * a; cx += (cw - nw) / 2; cw = nw } else { val nh = cw / a; cy += (ch - nh) / 2; ch = nh }
        }
        // ivice „lijevo+gore+desno+dolje" (oblik „ŠxV+X+Y" VLC 3 pogrešno prikaže: od širine oduzme pomak)
        val l = cx.roundToInt(); val t = cy.roundToInt()
        val r = (d.width - cx - cw).roundToInt().coerceAtLeast(0); val b = (d.height - cy - ch).roundToInt().coerceAtLeast(0)
        val crop = if (l + t + r + b > 1) "$l+$t+$r+$b" else null
        // razvuci: odnos stranica cijelog kadra takav da isječeni dio tačno popuni prozor
        val ar = if (stretch) { val r = a * ch * d.width / (cw * d.height); "${(r * 1000).roundToInt()}:1000" } else null
        mp.video().setCropGeometry(crop)
        mp.video().setAspectRatio(ar)
        if (NO_REPORT) System.err.println("slika: mod=$m izvor=${d.width}x${d.height} prozor=${w}x$h trake=$barX/$barY crop=$crop ar=$ar → vlc crop=${mp.video().cropGeometry()} ar=${mp.video().aspectRatio()} sar=${runCatching { mp.media().info().videoTracks().firstOrNull()?.let { "${it.sampleAspectRatio()}/${it.sampleAspectRatioBase()} ${it.width()}x${it.height()}" } }.getOrNull()}")
    }

    private fun startBars() {
        barsJob?.cancel()
        barsJob = scope.launch {
            val hx = HashMap<Double, Int>(); val hy = HashMap<Double, Int>()
            var fails = 0
            fun mode(h: Map<Double, Int>) = h.maxByOrNull { it.value }?.takeIf { it.value >= 3 }?.key
            while (isActive && !barsReady) {
                delay(1200)
                if (!mp.status().isPlaying) continue
                val img = withContext(Dispatchers.IO) { runCatching { mp.snapshots().get(192, 108) }.getOrNull() }
                val m = img?.let { withContext(Dispatchers.Default) { measureBars(it) } }
                if (NO_REPORT) System.err.println("trake: slika=${img?.let { "${it.width}x${it.height}" }} mjera=$m")
                // mračna scena (špica) → čekaj svjetliji kadar; dotle popuni bez odsijecanja traka
                if (m == null) { fails++; continue }
                hx[m.first] = (hx[m.first] ?: 0) + 1; hy[m.second] = (hy[m.second] ?: 0) + 1
                val mx = mode(hx); val my = mode(hy)
                if (mx != null && my != null) { barX = mx; barY = my; barsReady = true; applyMode() }
            }
        }
    }

    // ---------- tastatura ----------
    fun onKey(code: Int, shift: Boolean): Boolean {
        poke()
        countdown?.let {
            when (code) {
                KeyEvent.VK_ENTER, KeyEvent.VK_SPACE -> playNext()
                KeyEvent.VK_ESCAPE, KeyEvent.VK_BACK_SPACE -> { countdown = null; close() }
            }
            return true
        }
        if (error != null) {
            if (code == KeyEvent.VK_ESCAPE || code == KeyEvent.VK_ENTER || code == KeyEvent.VK_BACK_SPACE) close()
            return true
        }
        panel?.let { p ->
            val n = when (p) { "subs" -> subOpts.size; "audio" -> audioOpts.size; else -> 3 }
            when (code) {
                KeyEvent.VK_UP -> panelIndex = (panelIndex - 1).coerceAtLeast(0)
                KeyEvent.VK_DOWN -> panelIndex = (panelIndex + 1).coerceAtMost(n - 1)
                KeyEvent.VK_LEFT, KeyEvent.VK_RIGHT -> if (p == "style") styleStep(panelIndex, if (code == KeyEvent.VK_LEFT) -1 else 1)
                    else if (code == KeyEvent.VK_LEFT) panel = null
                KeyEvent.VK_ENTER, KeyEvent.VK_SPACE -> when (p) {
                    "subs" -> { selectSub(panelIndex); panel = null }
                    "audio" -> { audioOpts.getOrNull(panelIndex)?.let { selectAudio(it.id) }; panel = null }
                    else -> styleStep(panelIndex, 1)
                }
                KeyEvent.VK_ESCAPE, KeyEvent.VK_BACK_SPACE -> panel = null
                else -> return handleMain(code, shift)
            }
            return true
        }
        return handleMain(code, shift)
    }

    fun styleStep(row: Int, d: Int) {
        fun step(cur: Int, size: Int) = ((cur + d) % size + size) % size
        when (row) {
            0 -> setStyle(color = step(subColor, SubStyle.colors.size))
            1 -> setStyle(size = step(subSize, SubStyle.sizes.size))
            else -> setStyle(bg = step(subBg, SubStyle.backgrounds.size))
        }
    }

    fun openPanel(p: String) {
        if (panel == p) { panel = null; return }
        panel = p
        panelIndex = when (p) {
            "subs" -> subSel
            "audio" -> audioOpts.indexOfFirst { it.id == audioSel }.coerceAtLeast(0)
            else -> 0
        }
        poke()
    }

    private fun handleMain(code: Int, shift: Boolean): Boolean {
        when (code) {
            KeyEvent.VK_SPACE, KeyEvent.VK_ENTER, KeyEvent.VK_K -> togglePlay()
            KeyEvent.VK_LEFT, KeyEvent.VK_J -> seekBy(if (shift) -60_000 else -10_000)
            KeyEvent.VK_RIGHT, KeyEvent.VK_L -> seekBy(if (shift) 60_000 else 30_000)
            KeyEvent.VK_UP -> volumeBy(5)
            KeyEvent.VK_DOWN -> volumeBy(-5)
            KeyEvent.VK_M -> toggleMute()
            KeyEvent.VK_F, KeyEvent.VK_F11 -> toggleFull()
            KeyEvent.VK_S, KeyEvent.VK_T -> openPanel("subs")
            KeyEvent.VK_A -> openPanel("audio")
            KeyEvent.VK_I -> openPanel("style")
            KeyEvent.VK_B, KeyEvent.VK_Z -> setMode((videoMode + 1) % VIDEO_MODES.size)
            KeyEvent.VK_N -> if (info?.next != null) playNext()
            KeyEvent.VK_HOME -> restart()
            KeyEvent.VK_ESCAPE -> if (full) toggleFull() else close()
            KeyEvent.VK_BACK_SPACE -> close()
            else -> return false
        }
        return true
    }

    // ---------- zatvaranje ----------
    fun close() {
        if (closed) return
        report(final = true)
        closed = true
        KeyboardFocusManager.getCurrentKeyboardFocusManager().removeKeyEventDispatcher(keyDispatcher)
        scope.cancel()
        frame.isVisible = false
        if (::overlay.isInitialized) overlay.isVisible = false
        Thread {
            runCatching { mp.controls().stop() }
            runCatching { mp.release() }
            SwingUtilities.invokeLater {
                runCatching { overlay.dispose() }
                frame.dispose()
                onClosed()
            }
        }.apply { name = "kb-player-close" }.start()
    }
}

/** proba: ne diraj napredak gledanja na serveru */
private val NO_REPORT = System.getenv("TP_NOREPORT") != null

private val PREF_LANGS =setOf("sr", "srp", "scc", "hr", "hrv", "scr", "bs", "bos", "me", "cnr", "sh", "hbs")

internal fun langName(code: String?): String = when (code?.lowercase()) {
    null, "", "und" -> "Nepoznat jezik"
    "sr", "srp", "scc" -> "Srpski"; "hr", "hrv", "scr" -> "Hrvatski"; "bs", "bos" -> "Bosanski"
    "me", "cnr" -> "Crnogorski"; "sh", "hbs" -> "Srpskohrvatski"
    "en", "eng" -> "Engleski"; "de", "ger", "deu" -> "Njemački"; "fr", "fre", "fra" -> "Francuski"
    "it", "ita" -> "Italijanski"; "es", "spa" -> "Španski"; "ru", "rus" -> "Ruski"; "sl", "slv" -> "Slovenački"
    "mk", "mac", "mkd" -> "Makedonski"; "pt", "por" -> "Portugalski"; "pl", "pol" -> "Poljski"
    else -> code.uppercase()
}

/** „Track 2 - [English]" → „English"; „Dolby 5.1 - [Engleski]" → „Dolby 5.1 · Engleski". */
private fun cleanTrack(desc: String?, fallback: String): String {
    var s = desc?.trim().orEmpty()
    s = s.replace(Regex("""^Track\s*\d+\s*-?\s*""", RegexOption.IGNORE_CASE), "")
    s = s.replace(Regex("""\s*-\s*\[([^\]]+)]"""), " · $1").replace(Regex("""^\[([^\]]+)]$"""), "$1").trim(' ', '·', '-')
    return s.ifBlank { fallback }
}

/** Ugrađene crne trake u sličici kadra: (lijevo/desno, gore/dolje) kao udio, ili null kad je kadar sav taman. */
private fun measureBars(img: BufferedImage): Pair<Double, Double>? {
    val w = img.width; val h = img.height
    val px = img.getRGB(0, 0, w, h, null, 0, w)
    fun lit(i: Int): Boolean { val c = px[i]; return ((c shr 16 and 255) + (c shr 8 and 255) + (c and 255)) > 60 }
    fun darkRow(y: Int) = (0 until w).count { lit(y * w + it) } <= w * 0.02
    fun darkCol(x: Int) = (0 until h).count { lit(it * w + x) } <= h * 0.02
    var t = 0; while (t < h / 2 && darkRow(t)) t++
    if (t >= h * 0.4) return null
    var b = 0; while (b < h / 2 && darkRow(h - 1 - b)) b++
    var l = 0; while (l < w / 2 && darkCol(l)) l++
    var r = 0; while (r < w / 2 && darkCol(w - 1 - r)) r++
    fun q(v: Int, n: Int) = Math.round(v.toDouble() / n * 100) / 100.0
    return q(minOf(l, r), w) to q(minOf(t, b), h)
}
