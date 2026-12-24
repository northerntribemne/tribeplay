@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package com.kucnibioskop.tv.ui

import android.content.Context
import android.net.Uri
import android.view.KeyEvent as AKeyEvent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.*
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.PlayerView
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import com.kucnibioskop.tv.Api
import com.kucnibioskop.tv.DtoCache
import com.kucnibioskop.tv.kbLog
import com.kucnibioskop.tv.Prefs
import com.kucnibioskop.tv.SubStyle
import com.kucnibioskop.tv.USER_AGENT
import kb.core.EpisodeDto
import kb.core.SubDto
import kotlinx.coroutines.*
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Šta se pušta: sve što plejer treba, bez obzira na film/epizodu. */
private data class PlayInfo(
    val key: String,
    val title: String,
    val subtitle: String?,
    val url: String,
    val subs: List<SubDto>,
    val startMs: Long,
    val next: EpisodeDto?,
    val nextLabel: String?,
)

private enum class Zone { BAR, BUTTONS }

/** Prikaz slike: original sa crnim trakama / popuni ekran (odsiječe ivice) / razvuci. */
private val VIDEO_MODES = listOf(
    "Original" to androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FIT,
    // Popuni / Razvuci: crne trake UGRAĐENE u fajl plejer izmjeri iz kadra i odsiječe, pa sliku uveća (proporcionalno)
    // ili razvuče preko ekrana. Veličinu okvira slike postavljamo sami (FILL = okvir ne mijenja mjere po proporciji videa).
    "Popuni" to androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FILL,
    "Razvuci" to androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FILL,
)

/** Ugrađene crne trake u sličici kadra: (lijevo/desno, gore/dolje) kao udio širine/visine, ili null kad je kadar sav taman. */
private fun measureBars(bmp: android.graphics.Bitmap): Pair<Double, Double>? {
    val w = bmp.width; val h = bmp.height
    val px = IntArray(w * h); bmp.getPixels(px, 0, w, 0, 0, w, h)
    // PixelCopy na TCL TV-u vraća POBRKANE boje (crno ispadne tamnozeleno 24/55/0), pa ne tražimo „tamno",
    // nego jednoliku ivicu: traka = red/kolona čiji su pikseli skoro svi iste boje kao ugao slike.
    fun dist(a: Int, b: Int) = kotlin.math.abs((a shr 16 and 255) - (b shr 16 and 255)) + kotlin.math.abs((a shr 8 and 255) - (b shr 8 and 255)) + kotlin.math.abs((a and 255) - (b and 255))
    val ref = px[0]
    fun darkish(c: Int) = (c shr 16 and 255) + (c shr 8 and 255) + (c and 255) < 160   // traka nije svijetla ni u pobrkanim bojama
    if (!darkish(ref) && !darkish(px[w * h - 1])) return 0.0 to 0.0
    fun barRow(y: Int, r: Int) = (0 until w).count { dist(px[y * w + it], r) > 30 } <= w * 0.02
    fun barCol(x: Int, r: Int) = (0 until h).count { dist(px[it * w + x], r) > 30 } <= h * 0.02
    val refBR = px[w * h - 1]
    val okA = darkish(ref); val okB = darkish(refBR)
    var t = 0; while (okA && t < h / 2 && barRow(t, ref)) t++
    if (t >= h * 0.4) return null                                       // sav kadar jednolik (mrak/špica)
    var b = 0; while (okB && b < h / 2 && barRow(h - 1 - b, refBR)) b++
    var l = 0; while (okA && l < w / 2 && barCol(l, ref)) l++
    var r = 0; while (okB && r < w / 2 && barCol(w - 1 - r, refBR)) r++
    if (l >= w * 0.4) return null
    // kopija kadra zna biti pomjerena par piksela → traka se vidi samo s jedne strane; trake su uvijek simetrične
    fun q(v: Int, n: Int) = Math.round(v.toDouble() / n * 100) / 100.0
    return q(maxOf(l, r), w) to q(maxOf(t, b), h)
}

private data class TrackOpt(val label: String, val group: Tracks.Group?, val index: Int)

private fun buildPlayer(ctx: Context): ExoPlayer {
    val renderers = DefaultRenderersFactory(ctx)
        .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
        .setEnableDecoderFallback(true)
    val http = DefaultHttpDataSource.Factory()
        .setUserAgent(USER_AGENT)
        .setDefaultRequestProperties(mapOf("X-TP-Device" to com.kucnibioskop.tv.DEVICE_ID))
        .setConnectTimeoutMs(8_000)
        .setReadTimeoutMs(20_000)
        .setAllowCrossProtocolRedirects(true)
    // start već poslije 1 s bafera (LAN je brz), poslije zastoja 2 s
    val load = DefaultLoadControl.Builder().setBufferDurationsMs(20_000, 90_000, 1_000, 2_000).build()
    return ExoPlayer.Builder(ctx, renderers)
        .setMediaSourceFactory(DefaultMediaSourceFactory(ctx).setDataSourceFactory(http))
        .setLoadControl(load)
        .build().apply {
            trackSelectionParameters = trackSelectionParameters.buildUpon()
                .setPreferredTextLanguages("sr", "hr", "bs", "me", "sh", "cnr")
                .build()
        }
}

private fun subMime(format: String) = when (format) {
    "vtt" -> MimeTypes.TEXT_VTT
    "ass", "ssa" -> MimeTypes.TEXT_SSA
    else -> MimeTypes.APPLICATION_SUBRIP
}

private fun trackLabel(f: Format, fallback: String): String {
    val parts = listOfNotNull(
        f.label?.takeIf { it.isNotBlank() } ?: langName(f.language),
        when (f.channelCount) { 1 -> "mono"; 2 -> "stereo"; 6 -> "5.1"; 8 -> "7.1"; else -> null },
        f.sampleMimeType?.substringAfter('/')?.uppercase()?.takeIf { f.channelCount > 0 }
            ?.replace("X-MATROSKA", "")?.replace("MP4A-LATM", "AAC")?.takeIf { it.isNotBlank() },
    )
    return parts.joinToString(" · ").ifBlank { fallback }
}

private fun applySubStyle(v: PlayerView?, color: Int, size: Int, bg: Int) {
    val sv = v?.subtitleView ?: return
    val bgColor = SubStyle.backgrounds[bg].second
    sv.setStyle(
        CaptionStyleCompat(
            SubStyle.colors[color].second, bgColor, android.graphics.Color.TRANSPARENT,
            if (bg == 0) CaptionStyleCompat.EDGE_TYPE_OUTLINE else CaptionStyleCompat.EDGE_TYPE_NONE,
            android.graphics.Color.BLACK, null
        )
    )
    sv.setFractionalTextSize(SubStyle.sizes[size].second)
}

@Composable
fun PlayerScreen(api: Api, route: Route.Play, nav: Nav, prefs: Prefs) {
    val ctx = LocalContext.current
    var subColor by remember { mutableIntStateOf(prefs.subColor.coerceIn(0, SubStyle.colors.lastIndex)) }
    var subSize by remember { mutableIntStateOf(prefs.subSize.coerceIn(0, SubStyle.sizes.lastIndex)) }
    var subBg by remember { mutableIntStateOf(prefs.subBg.coerceIn(0, SubStyle.backgrounds.lastIndex)) }
    var styleOpen by remember { mutableStateOf(false) }
    var styleRow by remember { mutableIntStateOf(0) }
    var playerView by remember { mutableStateOf<PlayerView?>(null) }
    var videoMode by remember { mutableIntStateOf(prefs.videoMode.let { if (it == 3) 1 else if (it == 4) 2 else it }.coerceIn(0, VIDEO_MODES.lastIndex)) }
    var vSize by remember { mutableStateOf(VideoSize.UNKNOWN) }
    var barX by remember { mutableStateOf(0.0) }
    var barY by remember { mutableStateOf(0.0) }
    LaunchedEffect(videoMode, playerView) {
        playerView?.resizeMode = VIDEO_MODES[videoMode].second
        prefs.videoMode = videoMode
    }
    LaunchedEffect(subColor, subSize, subBg, playerView) {
        applySubStyle(playerView, subColor, subSize, subBg)
        prefs.subColor = subColor; prefs.subSize = subSize; prefs.subBg = subBg
    }
    val scope = rememberCoroutineScope()
    val player = remember { buildPlayer(ctx) }
    var info by remember { mutableStateOf<PlayInfo?>(null) }
    var error by remember { mutableStateOf<String?>(null) }

    var position by remember { mutableLongStateOf(0L) }
    var duration by remember { mutableLongStateOf(0L) }
    var playing by remember { mutableStateOf(false) }
    var buffering by remember { mutableStateOf(true) }
    var overlay by remember { mutableStateOf(true) }
    var lastInput by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var zone by remember { mutableStateOf(Zone.BAR) }
    var btnIndex by remember { mutableIntStateOf(0) }
    var picker by remember { mutableStateOf<Int?>(null) } // C.TRACK_TYPE_TEXT / AUDIO
    var pickerIndex by remember { mutableIntStateOf(0) }
    var tracks by remember { mutableStateOf(Tracks.EMPTY) }
    var countdown by remember { mutableStateOf<Int?>(null) }
    val focus = remember { FocusRequester() }

    // ---------- učitavanje ----------
    val t0 = remember { System.currentTimeMillis() }
    LaunchedEffect(route) {
        runCatching {
            if (route.kind == "movie") {
                // ekran detalja je upravo učitao film — ne pitaj server ponovo
                val m = DtoCache.movies[route.id] ?: api.movie(route.id)
                PlayInfo(
                    "m:${m.id}", m.title, m.year?.toString(), api.url(m.streamUrl)!!, m.subtitles,
                    if (route.fromStart) 0 else m.positionMs, null, null
                )
            } else {
                // epizoda uvijek svježa (pozicija), serija iz keša ako je ekran serije već učitao
                val e = api.episode(route.id)
                val show = DtoCache.shows[e.showId] ?: runCatching { api.show(e.showId) }.getOrNull()
                val all = show?.seasons?.flatMap { it.episodes }?.filter { it.season > 0 } ?: emptyList()
                val idx = all.indexOfFirst { it.id == e.id }
                val nx = if (idx >= 0) all.getOrNull(idx + 1) else null
                PlayInfo(
                    "e:${e.id}", show?.title ?: "Epizoda",
                    "S${e.season} · E${e.episode}" + (e.title?.let { "  $it" } ?: ""),
                    api.url(e.streamUrl)!!, e.subtitles, if (route.fromStart) 0 else e.positionMs,
                    nx, nx?.let { "S${it.season} · E${it.episode}" + (it.title?.let { t -> "  $t" } ?: "") },
                )
            }
        }.onSuccess { pi ->
            kbLog("plejer: podaci ${System.currentTimeMillis() - t0} ms")
            info = pi
            val item = MediaItem.Builder()
                .setUri(pi.url)
                .setSubtitleConfigurations(pi.subs.mapIndexed { i, s ->
                    MediaItem.SubtitleConfiguration.Builder(Uri.parse(api.url(s.url)))
                        .setMimeType(subMime(s.format))
                        .setLanguage(s.language.takeIf { it != "und" })
                        .setLabel(s.label)
                        .setSelectionFlags(if (i == 0) C.SELECTION_FLAG_DEFAULT else 0)
                        .build()
                })
                .build()
            player.setMediaItem(item, pi.startMs)
            player.prepare()
            player.playWhenReady = true
        }.onFailure { error = "Ne mogu da učitam podatke sa servera." }
    }

    fun report(final: Boolean = false) {
        val pi = info ?: return
        val pos = player.currentPosition
        val dur = player.duration.takeIf { it > 0 } ?: return
        if (pos < 10_000 && !final) return
        val job: suspend () -> Unit = { api.progress(pi.key, pos, dur) }
        if (final) CoroutineScope(Dispatchers.IO).launch { job() } else scope.launch { job() }
    }

    fun playNext() {
        val nx = info?.next ?: return
        countdown = null
        nav.replaceTop(Route.Play("episode", nx.id, fromStart = true))
    }

    // ---------- slušalac plejera ----------
    DisposableEffect(player) {
        val l = object : Player.Listener {
            override fun onRenderedFirstFrame() {
                kbLog("plejer: prva slika ${System.currentTimeMillis() - t0} ms")
            }
            override fun onPlaybackStateChanged(state: Int) {
                buffering = state == Player.STATE_BUFFERING
                if (state == Player.STATE_READY) kbLog("plejer: spreman ${System.currentTimeMillis() - t0} ms")
                if (state == Player.STATE_ENDED) {
                    val pi = info
                    if (pi != null) {
                        val dur = player.duration.coerceAtLeast(1)
                        scope.launch { api.progress(pi.key, dur, dur) }
                        if (pi.next != null) countdown = 10 else nav.pop()
                    }
                }
            }
            override fun onIsPlayingChanged(isPlaying: Boolean) { playing = isPlaying }
            override fun onTracksChanged(t: Tracks) { tracks = t }
            override fun onVideoSizeChanged(v: VideoSize) { vSize = v }
            override fun onPlayerError(e: PlaybackException) {
                error = "Ne mogu da pustim ovaj fajl (${e.errorCodeName})."
            }
        }
        player.addListener(l)
        onDispose {
            player.removeListener(l)
            report(final = true)
            player.release()
        }
    }

    // ---------- „Bez traka": mjerenje ugrađenih crnih traka (sličica kadra svakih 1,5 s) ----------
    LaunchedEffect(videoMode, playerView, info) {
        barX = 0.0; barY = 0.0
        if (videoMode < 1) return@LaunchedEffect
        val sv = playerView?.videoSurfaceView as? android.view.SurfaceView ?: return@LaunchedEffect
        val bmp = android.graphics.Bitmap.createBitmap(192, 108, android.graphics.Bitmap.Config.ARGB_8888)
        val hx = HashMap<Double, Int>(); val hy = HashMap<Double, Int>()
        var fails = 0; var measured = false; var guessed = false; var samples = 0; var dark = 0
        fun mode(h: Map<Double, Int>) = h.maxByOrNull { it.value }?.takeIf { it.value >= 3 }?.key
        // kopija kadra je skupa (naročito 4K HDR) → mjeri samo dok se trake ne potvrde, pa prestani
        while (isActive && !guessed && !(measured && samples >= 8)) {
            delay(1500)
            if (!player.isPlaying || !sv.holder.surface.isValid) continue
            val ok = suspendCancellableCoroutine<Boolean> { cont ->
                try {
                    android.view.PixelCopy.request(sv, bmp, { r -> cont.resumeWith(Result.success(r == android.view.PixelCopy.SUCCESS)) },
                        android.os.Handler(android.os.Looper.getMainLooper()))
                } catch (e: Exception) { cont.resumeWith(Result.success(false)) }
            }
            val m = if (ok) withContext(Dispatchers.Default) { measureBars(bmp) } else null
            if (ok && m == null) { if (++dark % 5 == 1) kbLog("bez traka: mračan kadar ($dark)"); continue }   // špica/mračna scena → čekaj
            if (m == null) {
                // TV uopšte ne da sliku kadra → za 16:9 fajl pretpostavi bioskopski 2,39:1
                val v = vSize
                if (++fails % 4 == 1) kbLog("bez traka: TV ne daje sliku kadra ($fails)")
                if (fails >= 8 && !measured && !guessed && v.height > 0 &&
                    kotlin.math.abs(v.width * v.pixelWidthHeightRatio / v.height - 16f / 9f) < 0.06f) {
                    guessed = true; barX = 0.0; barY = (1 - (16.0 / 9) / 2.39) / 2
                    kbLog("bez traka: ne mogu izmjeriti, uzimam 2,39:1")
                }
                continue
            }
            samples++
            hx[m.first] = (hx[m.first] ?: 0) + 1; hy[m.second] = (hy[m.second] ?: 0) + 1
            val mx = mode(hx); val my = mode(hy)
            if (mx != null && my != null && (!measured || mx != barX || my != barY)) {
                measured = true; barX = mx; barY = my
                kbLog("bez traka: izmjereno x=$mx y=$my (mod ${VIDEO_MODES[videoMode].first}, video ${vSize.width}x${vSize.height}, uzoraka $samples)")
            }
        }
    }
    LaunchedEffect(videoMode, barX, barY, vSize, playerView) {
        val pv = playerView ?: return@LaunchedEffect
        val cf = pv.findViewById<android.view.View>(androidx.media3.ui.R.id.exo_content_frame) ?: return@LaunchedEffect
        val subs = pv.subtitleView
        // Uvećanje preko VELIČINE okvira (veći od ekrana, centriran, višak odsječen), NE preko scaleX/scaleY:
        // transformacija tjera TV da video crta kroz GPU — 4K HDR (10-bit) to ne stigne → slika uspori, titl kasni.
        // Veći okvir TV crta direktno (isto kao „Popuni"). Titl je dijete okvira → dobija tačno mjere ekrana, centriran.
        val match = android.view.ViewGroup.LayoutParams.MATCH_PARENT
        fun apply(w: Int, h: Int, sw: Int, sh: Int) {
            cf.scaleX = 1f; cf.scaleY = 1f; subs?.scaleX = 1f; subs?.scaleY = 1f
            cf.layoutParams = android.widget.FrameLayout.LayoutParams(w, h, android.view.Gravity.CENTER)
            subs?.layoutParams = android.widget.FrameLayout.LayoutParams(sw, sh, android.view.Gravity.CENTER)
        }
        if (videoMode < 1 || vSize.width == 0 || vSize.height == 0) { apply(match, match, match, match); return@LaunchedEffect }
        while (pv.width == 0) delay(100)
        val W = pv.width.toFloat(); val H = pv.height.toFloat()
        val vr = vSize.width * vSize.pixelWidthHeightRatio / vSize.height
        val fw = minOf(W, H * vr); val fh = fw / vr
        var sx = W / (fw * (1 - 2 * barX.toFloat())); var sy = H / (fh * (1 - 2 * barY.toFloat()))
        if (videoMode == 1) { val k = maxOf(sx, sy); sx = k; sy = k }   // popuni: proporcije ostaju, višak se odsiječe
        sx = sx.coerceIn(1f, 3f); sy = sy.coerceIn(1f, 3f)
        kbLog("slika: ${VIDEO_MODES[videoMode].first} video ${vSize.width}x${vSize.height} ekran ${W.toInt()}x${H.toInt()} trake $barX/$barY → ${"%.2f".format(sx)}×${"%.2f".format(sy)}")
        apply(Math.round(fw * sx), Math.round(fh * sy), Math.round(minOf(W, fw * sx)), Math.round(minOf(H, fh * sy)))
    }

    // aplikacija ode u pozadinu (Home, drugi ulaz, druga aplikacija) → pauziraj i zapamti poziciju; inače zvuk ide dalje
    val lifecycle = androidx.compose.ui.platform.LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, player) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, ev ->
            if (ev == androidx.lifecycle.Lifecycle.Event.ON_STOP) {
                if (player.isPlaying || player.playWhenReady) report(final = true)
                player.playWhenReady = false
                overlay = true; lastInput = System.currentTimeMillis()
            }
        }
        lifecycle.addObserver(obs)
        onDispose { lifecycle.removeObserver(obs) }
    }

    // osvježavanje vremena + periodično javljanje napretka
    LaunchedEffect(Unit) {
        var tick = 0
        while (isActive) {
            position = player.currentPosition
            duration = player.duration.coerceAtLeast(0)
            if (++tick % 40 == 0 && player.isPlaying) report()
            if (overlay && playing && picker == null && System.currentTimeMillis() - lastInput > 4500) overlay = false
            delay(250)
        }
    }
    LaunchedEffect(countdown) {
        val c = countdown ?: return@LaunchedEffect
        if (c <= 0) playNext() else { delay(1000); if (countdown == c) countdown = c - 1 }
    }
    LaunchedEffect(Unit) { delay(100); runCatching { focus.requestFocus() } }
    // dok su kontrole na ekranu, titl ide iznad njih (inače pada preko dugmadi)
    LaunchedEffect(overlay, playerView) { playerView?.subtitleView?.setBottomPaddingFraction(if (overlay) 0.30f else 0.07f) }

    val buttons = buildList {
        add(Triple("subs", Icons.Outlined.Subtitles, "Titlovi"))
        add(Triple("style", Icons.Outlined.FormatSize, "Izgled titla"))
        add(Triple("audio", Icons.Outlined.Audiotrack, "Zvuk"))
        add(Triple("fit", Icons.Outlined.AspectRatio, "Slika: " + VIDEO_MODES[videoMode].first))
        if (info?.next != null) add(Triple("next", Icons.Outlined.SkipNext, "Sljedeća"))
        add(Triple("restart", Icons.Outlined.Replay, "Od početka"))
    }

    fun options(type: Int): List<TrackOpt> {
        val list = ArrayList<TrackOpt>()
        if (type == C.TRACK_TYPE_TEXT) list.add(TrackOpt("Isključeni", null, -1))
        var n = 1
        tracks.groups.filter { it.type == type }.forEach { g ->
            for (i in 0 until g.length) {
                if (!g.isTrackSupported(i)) continue
                list.add(TrackOpt(trackLabel(g.getTrackFormat(i), if (type == C.TRACK_TYPE_TEXT) "Titl ${n}" else "Zvuk ${n}"), g, i))
                n++
            }
        }
        return list
    }

    fun selectedIndex(type: Int, opts: List<TrackOpt>): Int {
        val i = opts.indexOfFirst { it.group != null && it.group.isTrackSelected(it.index) }
        return if (i >= 0) i else 0
    }

    fun choose(type: Int, o: TrackOpt) {
        val b = player.trackSelectionParameters.buildUpon()
        if (o.group == null) b.setTrackTypeDisabled(type, true)
        else b.setTrackTypeDisabled(type, false).setOverrideForType(TrackSelectionOverride(o.group.mediaTrackGroup, o.index))
        player.trackSelectionParameters = b.build()
    }

    fun seekBy(ms: Long) {
        val d = player.duration.takeIf { it > 0 } ?: return
        player.seekTo((player.currentPosition + ms).coerceIn(0, d - 1000))
        position = player.currentPosition
    }

    fun activate(id: String) {
        when (id) {
            "subs" -> { picker = C.TRACK_TYPE_TEXT; pickerIndex = selectedIndex(C.TRACK_TYPE_TEXT, options(C.TRACK_TYPE_TEXT)) }
            "audio" -> { picker = C.TRACK_TYPE_AUDIO; pickerIndex = selectedIndex(C.TRACK_TYPE_AUDIO, options(C.TRACK_TYPE_AUDIO)) }
            "style" -> { styleOpen = true; styleRow = 0 }
            "fit" -> videoMode = (videoMode + 1) % VIDEO_MODES.size
            "next" -> { report(final = true); playNext() }
            "restart" -> player.seekTo(0)
        }
    }

    fun onKey(e: KeyEvent): Boolean {
        val down = e.type == KeyEventType.KeyDown
        val k = e.key
        val isBack = k == Key.Back || k == Key.Escape
        val isOk = k == Key.DirectionCenter || k == Key.Enter || k == Key.NumPadEnter
        if (!down) return isBack || isOk || k in listOf(Key.DirectionLeft, Key.DirectionRight, Key.DirectionUp, Key.DirectionDown)
        lastInput = System.currentTimeMillis()
        val repeat = e.nativeKeyEvent.repeatCount

        // odbrojavanje za sljedeću epizodu
        if (countdown != null) {
            when {
                isOk -> playNext()
                isBack -> { countdown = null; nav.pop() }
            }
            return true
        }
        if (error != null) {
            if (isBack || isOk) nav.pop()
            return true
        }
        // izgled titla: ▲▼ red, ◀▶ vrijednost (primjenjuje se odmah)
        if (styleOpen) {
            fun step(cur: Int, size: Int, d: Int) = ((cur + d) % size + size) % size
            val d = when (k) { Key.DirectionLeft -> -1; Key.DirectionRight -> 1; else -> 0 }
            when {
                k == Key.DirectionUp -> styleRow = (styleRow - 1).coerceAtLeast(0)
                k == Key.DirectionDown -> styleRow = (styleRow + 1).coerceAtMost(2)
                d != 0 || isOk -> {
                    val dd = if (d == 0) 1 else d
                    when (styleRow) {
                        0 -> subColor = step(subColor, SubStyle.colors.size, dd)
                        1 -> subSize = step(subSize, SubStyle.sizes.size, dd)
                        else -> subBg = step(subBg, SubStyle.backgrounds.size, dd)
                    }
                }
                isBack -> styleOpen = false
            }
            return true
        }
        // izbor titla/zvuka
        picker?.let { type ->
            val opts = options(type)
            when {
                k == Key.DirectionUp -> pickerIndex = (pickerIndex - 1).coerceAtLeast(0)
                k == Key.DirectionDown -> pickerIndex = (pickerIndex + 1).coerceAtMost(opts.lastIndex)
                isOk -> { opts.getOrNull(pickerIndex)?.let { choose(type, it) }; picker = null }
                isBack || k == Key.DirectionLeft -> picker = null
            }
            return true
        }
        when (k) {
            Key.MediaPlayPause -> { if (player.isPlaying) player.pause() else player.play(); overlay = true; return true }
            Key.MediaPlay -> { player.play(); return true }
            Key.MediaPause -> { player.pause(); overlay = true; return true }
            Key.MediaFastForward -> { seekBy(30_000); overlay = true; return true }
            Key.MediaRewind -> { seekBy(-10_000); overlay = true; return true }
        }
        if (!overlay) {
            when {
                isBack -> { report(final = true); nav.pop() }
                k == Key.DirectionLeft -> { seekBy(-10_000); overlay = true; zone = Zone.BAR }
                k == Key.DirectionRight -> { seekBy(30_000); overlay = true; zone = Zone.BAR }
                isOk -> { if (player.isPlaying) player.pause() else player.play(); overlay = true; zone = Zone.BAR }
                else -> { overlay = true; zone = Zone.BAR }
            }
            return true
        }
        when (zone) {
            Zone.BAR -> when {
                isBack -> overlay = false
                isOk -> if (player.isPlaying) player.pause() else player.play()
                k == Key.DirectionLeft -> seekBy(if (repeat > 8) -60_000 else -10_000)
                k == Key.DirectionRight -> seekBy(if (repeat > 8) 60_000 else 30_000)
                k == Key.DirectionDown -> { zone = Zone.BUTTONS; btnIndex = 0 }
                k == Key.DirectionUp -> overlay = false
            }
            Zone.BUTTONS -> when {
                isBack || k == Key.DirectionUp -> zone = Zone.BAR
                k == Key.DirectionLeft -> btnIndex = (btnIndex - 1).coerceAtLeast(0)
                k == Key.DirectionRight -> btnIndex = (btnIndex + 1).coerceAtMost(buttons.lastIndex)
                isOk -> buttons.getOrNull(btnIndex)?.let { activate(it.first) }
            }
        }
        return true
    }

    Box(
        Modifier.fillMaxSize().background(Color.Black)
            .focusRequester(focus).focusable()
            .onPreviewKeyEvent { onKey(it) }
    ) {
        AndroidView(
            factory = { c ->
                PlayerView(c).apply {
                    useController = false
                    keepScreenOn = true
                    this.player = player
                    subtitleView?.apply {
                        setBottomPaddingFraction(0.07f)
                        setApplyEmbeddedStyles(false)
                    }
                    applySubStyle(this, subColor, subSize, subBg)
                    playerView = this
                }
            },
            modifier = Modifier.fillMaxSize()
        )

        if (buffering && error == null) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Loading() }

        val pi = info
        AnimatedVisibility(overlay && pi != null && error == null && countdown == null && !styleOpen, enter = fadeIn(), exit = fadeOut()) {
            if (pi != null) Overlay(pi, position, duration, playing, zone, btnIndex, buttons)
        }

        if (styleOpen) SubStylePanel(subColor, subSize, subBg, styleRow)

        picker?.let { type ->
            val opts = options(type)
            TrackPicker(if (type == C.TRACK_TYPE_TEXT) "Titlovi" else "Zvuk", opts, pickerIndex, selectedIndex(type, opts))
        }

        countdown?.let { c ->
            Box(Modifier.fillMaxSize().background(Color(0xCC000000)), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("Sljedeća epizoda za $c", color = K.dim, fontSize = 18.sp)
                    Spacer(Modifier.height(10.dp))
                    Text(info?.nextLabel ?: "", color = K.text, fontSize = 28.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(24.dp))
                    Row(
                        Modifier.clip(CircleShape).background(K.accent).padding(horizontal = 26.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Outlined.PlayArrow, null, Modifier.size(22.dp), tint = K.onAccent)
                        Spacer(Modifier.width(8.dp))
                        Text("OK — pusti odmah", color = K.onAccent, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    }
                    Spacer(Modifier.height(12.dp))
                    Text("Nazad — prekini", color = K.faint, fontSize = 14.sp)
                }
            }
        }

        error?.let {
            Box(Modifier.fillMaxSize().background(Color(0xE6000000)), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Outlined.ErrorOutline, null, Modifier.size(48.dp), tint = K.err)
                    Spacer(Modifier.height(14.dp))
                    Text(it, color = K.text, fontSize = 18.sp)
                    Spacer(Modifier.height(8.dp))
                    Text("Pritisni OK ili Nazad za povratak.", color = K.faint, fontSize = 14.sp)
                }
            }
        }
    }
}

@Composable
private fun Overlay(pi: PlayInfo, pos: Long, dur: Long, playing: Boolean, zone: Zone, btnIndex: Int, buttons: List<Triple<String, ImageVector, String>>) {
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxWidth().height(150.dp).background(Brush.verticalGradient(listOf(Color(0xCC000000), Color.Transparent))))
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(230.dp).background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xE6000000)))))
        Column(Modifier.padding(start = 56.dp, top = 36.dp)) {
            Text(pi.title, color = K.text, fontSize = 26.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            pi.subtitle?.let { Text(it, color = K.dim, fontSize = 16.sp, maxLines = 1) }
        }
        Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(horizontal = 56.dp, vertical = 34.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(if (playing) Icons.Outlined.Pause else Icons.Outlined.PlayArrow, null, Modifier.size(28.dp), tint = K.text)
                Spacer(Modifier.width(14.dp))
                Text(fmtTime(pos), color = K.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.width(14.dp))
                val f = if (dur > 0) pos.toFloat() / dur else 0f
                Box(Modifier.weight(1f).height(if (zone == Zone.BAR) 8.dp else 5.dp).clip(CircleShape).background(Color(0x40FFFFFF))) {
                    Box(Modifier.fillMaxWidth(f.coerceIn(0f, 1f)).fillMaxHeight().clip(CircleShape).background(if (zone == Zone.BAR) K.accent else K.text))
                }
                Spacer(Modifier.width(14.dp))
                Text(fmtTime(dur), color = K.dim, fontSize = 15.sp)
            }
            Spacer(Modifier.height(6.dp))
            Row {
                if (dur > 0) {
                    val end = SimpleDateFormat("HH:mm", Locale.GERMANY).format(Date(System.currentTimeMillis() + (dur - pos)))
                    Text("Završava se u $end", color = K.faint, fontSize = 13.sp, modifier = Modifier.padding(start = 42.dp))
                }
                Spacer(Modifier.weight(1f))
                if (zone == Zone.BAR) Text("◀ −10 s   ·   +30 s ▶   ·   ▼ opcije", color = K.faint, fontSize = 13.sp)
            }
            Spacer(Modifier.height(18.dp))
            // svi u jednom redu: kratki natpisi, bez prelamanja teksta
            Row(Modifier.wrapContentWidth(Alignment.Start, unbounded = true), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                buttons.forEachIndexed { i, (_, icon, label) ->
                    val sel = zone == Zone.BUTTONS && i == btnIndex
                    Row(
                        Modifier.clip(CircleShape).background(if (sel) K.text else Color(0x33FFFFFF)).padding(horizontal = 14.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(icon, null, Modifier.size(18.dp), tint = if (sel) K.onAccent else K.text)
                        Spacer(Modifier.width(7.dp))
                        Text(label, color = if (sel) K.onAccent else K.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
                    }
                }
            }
        }
    }
}

/** Panel „Izgled titla" sa pregledom uživo (pravi titl se mijenja odmah, i ovaj uzorak dolje). */
@Composable
private fun SubStylePanel(color: Int, size: Int, bg: Int, row: Int) {
    Box(Modifier.fillMaxSize()) {
        Column(
            Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(380.dp).background(Color(0xF2171B24))
                .padding(vertical = 40.dp, horizontal = 26.dp)
        ) {
            Text("Izgled titla", color = K.text, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(20.dp))
            val rows = listOf(
                "Boja" to SubStyle.colors[color].first,
                "Veličina" to SubStyle.sizes[size].first,
                "Pozadina" to SubStyle.backgrounds[bg].first,
            )
            rows.forEachIndexed { i, (label, value) ->
                val f = i == row
                Row(
                    Modifier.fillMaxWidth().clip(R10).background(if (f) K.text else Color(0x14FFFFFF))
                        .padding(horizontal = 16.dp, vertical = 13.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(label, color = if (f) K.onAccent else K.dim, fontSize = 15.sp, modifier = Modifier.weight(1f))
                    Text(if (f) "◀  $value  ▶" else value, color = if (f) K.onAccent else K.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                }
                Spacer(Modifier.height(8.dp))
            }
            Spacer(Modifier.weight(1f))
            Text("▲▼ izbor  ·  ◀▶ promijeni  ·  Nazad zatvori", color = K.faint, fontSize = 12.sp)
        }
        // uzorak pri dnu, preko videa (vidi se i kad trenutno nema titla)
        val c = Color(SubStyle.colors[color].second)
        val bgc = Color(SubStyle.backgrounds[bg].second)
        Text(
            "Ovako izgleda titl — Čuješ, šta ćeš?",
            Modifier.align(Alignment.BottomCenter).padding(end = 380.dp, bottom = 40.dp).background(bgc).padding(horizontal = 10.dp, vertical = 2.dp),
            color = c,
            fontSize = (SubStyle.sizes[size].second * 540).sp,
            style = androidx.compose.ui.text.TextStyle(
                shadow = if (bg == 0) androidx.compose.ui.graphics.Shadow(Color.Black, blurRadius = 6f) else null
            ),
        )
    }
}

@Composable
private fun TrackPicker(title: String, opts: List<TrackOpt>, index: Int, selected: Int) {
    Box(Modifier.fillMaxSize().background(Color(0x99000000)), contentAlignment = Alignment.CenterEnd) {
        Column(
            Modifier.fillMaxHeight().width(340.dp).background(Color(0xF2171B24)).padding(vertical = 40.dp, horizontal = 24.dp)
        ) {
            Text(title, color = K.text, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(18.dp))
            if (opts.isEmpty()) Text("Nema dostupnih", color = K.faint, fontSize = 15.sp)
            opts.forEachIndexed { i, o ->
                val f = i == index
                Row(
                    Modifier.fillMaxWidth().clip(R10).background(if (f) K.text else Color.Transparent)
                        .border(0.dp, Color.Transparent, R10).padding(horizontal = 14.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(Modifier.width(26.dp)) {
                        if (i == selected) Icon(Icons.Outlined.Check, null, Modifier.size(18.dp), tint = if (f) K.onAccent else K.accent)
                    }
                    Text(o.label, color = if (f) K.onAccent else K.text, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Spacer(Modifier.height(4.dp))
            }
            Spacer(Modifier.weight(1f))
            Text("▲▼ izbor  ·  OK potvrdi  ·  Nazad zatvori", color = K.faint, fontSize = 12.sp)
        }
    }
}
