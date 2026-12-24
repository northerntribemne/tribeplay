package kb.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.awt.MouseInfo
import java.awt.Point
import java.awt.Toolkit
import java.awt.image.BufferedImage
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Boje kao u TV aplikaciji. */
private object K {
    val text = Color(0xFFECEFF4)
    val dim = Color(0xFFA3ABBA)
    val faint = Color(0xFF8A92A3)
    val accent = Color(0xFFF4A940)
    val onAccent = Color(0xFF1C1307)
    val panel = Color(0xF2171B24)
    val err = Color(0xFFE5655B)
}
private val R10 = RoundedCornerShape(10.dp)

private val blankCursor by lazy {
    PointerIcon(Toolkit.getDefaultToolkit().createCustomCursor(BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB), Point(0, 0), "prazno"))
}

internal fun fmtTime(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    val h = s / 3600; val m = (s % 3600) / 60; val sec = s % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
}

@Composable
internal fun PlayerOverlay(s: PlayerSession) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    val hideCursor = !s.controls && s.panel == null && s.countdown == null && s.error == null

    BoxWithConstraints(
        Modifier.fillMaxSize()
            // skoro providno, ali ne potpuno: prozor tako prima miš i preko videa
            .background(Color(0x02000000))
            .focusRequester(focus).focusable()
            .onPreviewKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                s.onKey((e.nativeKeyEvent as? java.awt.event.KeyEvent)?.keyCode ?: return@onPreviewKeyEvent false, e.isShiftPressed)
            }
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val e = awaitPointerEvent()
                        when (e.type) {
                            PointerEventType.Move -> s.poke()
                            PointerEventType.Scroll -> {
                                val dy = e.changes.firstOrNull()?.scrollDelta?.y ?: 0f
                                if (dy != 0f) s.volumeBy(if (dy < 0) 5 else -5)
                            }
                        }
                    }
                }
            }
            .pointerInput(Unit) {
                detectTapGestures(
                    onDoubleTap = { s.toggleFull() },
                    onTap = { if (s.panel != null) s.panel = null else s.togglePlay(); focus.requestFocus() },
                )
            }
            .pointerHoverIcon(if (hideCursor) blankCursor else PointerIcon.Default)
    ) {
        val h = maxHeight
        // ---------- titl ----------
        s.cueText?.let { t ->
            val fs = (h.value * SubStyle.sizes[s.subSize].second).sp
            val color = Color(SubStyle.colors[s.subColor].second)
            val bg = Color(SubStyle.backgrounds[s.subBg].second)
            Box(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                    .padding(bottom = if (s.controls) 170.dp else h * 0.07f, start = 40.dp, end = 40.dp),
                contentAlignment = Alignment.BottomCenter
            ) {
                Box(Modifier.background(bg, RoundedCornerShape(4.dp)).padding(horizontal = 10.dp, vertical = 2.dp)) {
                    if (s.subBg == 0) Text(t, color = Color.Black, fontSize = fs, textAlign = TextAlign.Center, lineHeight = fs * 1.18f,
                        fontWeight = FontWeight.SemiBold,
                        style = TextStyle(drawStyle = Stroke(width = fs.value * 0.16f, join = androidx.compose.ui.graphics.StrokeJoin.Round)))
                    Text(t, color = color, fontSize = fs, textAlign = TextAlign.Center, lineHeight = fs * 1.18f, fontWeight = FontWeight.SemiBold)
                }
            }
        }

        if (s.buffering && s.error == null) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = K.accent, strokeWidth = 3.dp, modifier = Modifier.size(46.dp))
        }

        val pi = s.info
        AnimatedVisibility(s.controls && pi != null && s.error == null && s.countdown == null, enter = fadeIn(), exit = fadeOut()) {
            if (pi != null) Controls(s, pi)
        }

        when (s.panel) {
            "subs" -> TrackPanel("Titlovi", s.subOpts.map { it.label }, s.subSel, s.panelIndex,
                onPick = { s.selectSub(it); s.panel = null }, onClose = { s.panel = null })
            "audio" -> TrackPanel("Zvuk", s.audioOpts.map { it.label }, s.audioOpts.indexOfFirst { it.id == s.audioSel }, s.panelIndex,
                onPick = { i -> s.audioOpts.getOrNull(i)?.let { s.selectAudio(it.id) }; s.panel = null }, onClose = { s.panel = null })
            "style" -> StylePanel(s)
        }

        s.toast?.let {
            Text(it, color = K.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.align(Alignment.TopCenter).padding(top = 70.dp).clip(CircleShape)
                    .background(Color(0xCC000000)).padding(horizontal = 16.dp, vertical = 8.dp))
        }

        s.countdown?.let { c ->
            Box(Modifier.fillMaxSize().background(Color(0xCC000000)), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("Sljedeća epizoda za $c", color = K.dim, fontSize = 18.sp)
                    Spacer(Modifier.height(10.dp))
                    Text(pi?.nextLabel ?: "", color = K.text, fontSize = 28.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(24.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Pill(Icons.Outlined.PlayArrow, "Pusti odmah (Enter)", primary = true) { s.playNext() }
                        Spacer(Modifier.width(12.dp))
                        Pill(Icons.Outlined.Close, "Prekini (Esc)") { s.countdown = null; s.close() }
                    }
                }
            }
        }

        s.error?.let {
            Box(Modifier.fillMaxSize().background(Color(0xE6000000)), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Outlined.ErrorOutline, null, Modifier.size(48.dp), tint = K.err)
                    Spacer(Modifier.height(14.dp))
                    Text(it, color = K.text, fontSize = 18.sp)
                    Spacer(Modifier.height(18.dp))
                    Pill(Icons.Outlined.Close, "Zatvori") { s.close() }
                }
            }
        }

        // prozor (nije cio ekran): ugao za mijenjanje veličine
        if (!s.full) Box(
            Modifier.align(Alignment.BottomEnd).size(22.dp)
                .pointerHoverIcon(PointerIcon(java.awt.Cursor(java.awt.Cursor.SE_RESIZE_CURSOR)))
                .pointerInput(Unit) {
                    var start = Point(); var size = java.awt.Dimension()
                    detectDragGestures(onDragStart = { start = MouseInfo.getPointerInfo().location; size = s.frame.size }) { c, _ ->
                        c.consume()
                        val p = MouseInfo.getPointerInfo().location
                        s.resizeWindow(size.width + p.x - start.x, size.height + p.y - start.y)
                    }
                }
        )
    }
}

@Composable
private fun Controls(s: PlayerSession, pi: PlayInfo) {
    Box(Modifier.fillMaxSize()) {
        // gornja traka: naslov, cio ekran, zatvori — u prozoru se za nju prozor i pomjera
        Box(
            Modifier.fillMaxWidth().height(130.dp)
                .background(Brush.verticalGradient(listOf(Color(0xCC000000), Color.Transparent)))
                .pointerInput(s.full) {
                    if (s.full) return@pointerInput
                    var start = Point(); var loc = Point()
                    detectDragGestures(onDragStart = { start = MouseInfo.getPointerInfo().location; loc = s.frame.location }) { c, _ ->
                        c.consume()
                        val p = MouseInfo.getPointerInfo().location
                        s.moveWindow(loc.x + p.x - start.x, loc.y + p.y - start.y)
                    }
                }
        ) {
            Column(Modifier.padding(start = 40.dp, top = 26.dp, end = 160.dp)) {
                Text(pi.title, color = K.text, fontSize = 24.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                pi.subtitle?.let { Text(it, color = K.dim, fontSize = 15.sp, maxLines = 1) }
            }
            Row(Modifier.align(Alignment.TopEnd).padding(top = 22.dp, end = 24.dp)) {
                RoundBtn(if (s.full) Icons.Outlined.FullscreenExit else Icons.Outlined.Fullscreen, if (s.full) "Prozor (F)" else "Cio ekran (F)") { s.toggleFull() }
                Spacer(Modifier.width(8.dp))
                RoundBtn(Icons.Outlined.Close, "Zatvori (Backspace)") { s.close() }
            }
        }

        Column(
            Modifier.align(Alignment.BottomStart).fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xE6000000))))
                .padding(start = 40.dp, end = 40.dp, top = 50.dp, bottom = 26.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                RoundBtn(if (s.playing) Icons.Outlined.Pause else Icons.Outlined.PlayArrow, if (s.playing) "Pauza (razmak)" else "Pusti (razmak)", big = true) { s.togglePlay() }
                Spacer(Modifier.width(14.dp))
                Text(fmtTime(s.position), color = K.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.width(14.dp))
                SeekBar(s, Modifier.weight(1f))
                Spacer(Modifier.width(14.dp))
                Text(fmtTime(s.duration), color = K.dim, fontSize = 15.sp)
            }
            Spacer(Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (s.duration > 0) {
                    val end = SimpleDateFormat("HH:mm", Locale.GERMANY).format(Date(System.currentTimeMillis() + (s.duration - s.position)))
                    Text("Završava se u $end", color = K.faint, fontSize = 13.sp, modifier = Modifier.padding(start = 62.dp))
                }
                Spacer(Modifier.weight(1f))
                Text("◀ −10 s  ·  +30 s ▶  ·  ▲▼ jačina  ·  dvoklik: cio ekran", color = K.faint, fontSize = 12.sp)
            }
            Spacer(Modifier.height(14.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Pill(Icons.Outlined.Replay10, "−10 s") { s.seekBy(-10_000) }
                Pill(Icons.Outlined.Forward30, "+30 s") { s.seekBy(30_000) }
                Pill(Icons.Outlined.Subtitles, "Titlovi (S)", sel = s.panel == "subs") { s.openPanel("subs") }
                Pill(Icons.Outlined.FormatSize, "Izgled titla (I)", sel = s.panel == "style") { s.openPanel("style") }
                Pill(Icons.Outlined.Audiotrack, "Zvuk (A)", sel = s.panel == "audio") { s.openPanel("audio") }
                Pill(Icons.Outlined.AspectRatio, "Slika: " + VIDEO_MODES[s.videoMode] + " (B)") { s.setMode((s.videoMode + 1) % VIDEO_MODES.size) }
                if (pi.next != null) Pill(Icons.Outlined.SkipNext, "Sljedeća (N)") { s.playNext() }
                Pill(Icons.Outlined.Replay, "Od početka") { s.restart() }
                Spacer(Modifier.weight(1f))
                Pill(if (s.muted || s.volume == 0) Icons.Outlined.VolumeOff else Icons.Outlined.VolumeUp,
                    if (s.muted) "Isključen (M)" else "${s.volume} %") { s.toggleMute() }
            }
        }
    }
}

@Composable
private fun SeekBar(s: PlayerSession, modifier: Modifier) {
    var drag by remember { mutableStateOf<Float?>(null) }
    val src = remember { MutableInteractionSource() }
    val hovered by src.collectIsHoveredAsState()
    val dur = s.duration
    BoxWithConstraints(
        modifier.height(26.dp).hoverable(src)
            .pointerHoverIcon(PointerIcon.Hand)
            .pointerInput(dur) {
                detectTapGestures { o -> if (dur > 0) s.seekTo((o.x / size.width * dur).toLong().coerceIn(0, dur - 1000)) }
            }
            .pointerInput(dur) {
                detectHorizontalDragGestures(
                    onDragStart = { o -> drag = (o.x / size.width).coerceIn(0f, 1f); s.poke() },
                    onDragEnd = { drag?.let { f -> if (dur > 0) s.seekTo((f * dur).toLong().coerceIn(0, dur - 1000)) }; drag = null },
                    onDragCancel = { drag = null },
                ) { c, _ -> c.consume(); drag = (c.position.x / size.width).coerceIn(0f, 1f); s.poke() }
            },
        contentAlignment = Alignment.CenterStart
    ) {
        val f = drag ?: if (dur > 0) (s.position.toFloat() / dur).coerceIn(0f, 1f) else 0f
        val thick = if (hovered || drag != null) 8.dp else 5.dp
        Box(Modifier.fillMaxWidth().height(thick).clip(CircleShape).background(Color(0x40FFFFFF))) {
            Box(Modifier.fillMaxWidth(f).fillMaxHeight().clip(CircleShape).background(K.accent))
        }
        drag?.let { d ->
            Text(fmtTime((d * dur).toLong()), color = K.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.offset(x = (maxWidth * d - 24.dp).coerceAtLeast(0.dp), y = (-22).dp)
                    .clip(R10).background(Color(0xCC000000)).padding(horizontal = 6.dp, vertical = 2.dp))
        }
    }
}

@Composable
private fun Pill(icon: ImageVector, label: String, sel: Boolean = false, primary: Boolean = false, onClick: () -> Unit) {
    val src = remember { MutableInteractionSource() }
    val hovered by src.collectIsHoveredAsState()
    val bg = when { primary -> K.accent; sel || hovered -> K.text; else -> Color(0x33FFFFFF) }
    val fg = if (primary || sel || hovered) K.onAccent else K.text
    Row(
        Modifier.clip(CircleShape).background(bg).hoverable(src).pointerHoverIcon(PointerIcon.Hand)
            .clickable(interactionSource = src, indication = null, onClick = onClick)
            .padding(horizontal = 13.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, Modifier.size(18.dp), tint = fg)
        Spacer(Modifier.width(7.dp))
        Text(label, color = fg, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun RoundBtn(icon: ImageVector, hint: String, big: Boolean = false, onClick: () -> Unit) {
    val src = remember { MutableInteractionSource() }
    val hovered by src.collectIsHoveredAsState()
    // natpis u posebnom oblačiću (ne mijenja veličinu dugmeta — inače dugme „bježi" ispod miša i treperi)
    androidx.compose.foundation.TooltipArea(
        tooltip = {
            Text(hint, color = K.text, fontSize = 12.sp, maxLines = 1, softWrap = false,
                modifier = Modifier.clip(R10).background(Color(0xE6000000)).padding(horizontal = 8.dp, vertical = 3.dp))
        },
        delayMillis = 500,
        tooltipPlacement = androidx.compose.foundation.TooltipPlacement.ComponentRect(
            anchor = Alignment.BottomCenter, alignment = Alignment.BottomCenter, offset = androidx.compose.ui.unit.DpOffset(0.dp, 6.dp)),
    ) {
        Box(
            Modifier.size(if (big) 46.dp else 40.dp).clip(CircleShape).background(if (hovered) K.text else Color(0x33FFFFFF))
                .hoverable(src).pointerHoverIcon(PointerIcon.Hand)
                .clickable(interactionSource = src, indication = null, onClick = onClick),
            contentAlignment = Alignment.Center
        ) { Icon(icon, hint, Modifier.size(if (big) 28.dp else 22.dp), tint = if (hovered) K.onAccent else K.text) }
    }
}

@Composable
private fun TrackPanel(title: String, items: List<String>, selected: Int, index: Int, onPick: (Int) -> Unit, onClose: () -> Unit) {
    Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { onClose() } }, contentAlignment = Alignment.CenterEnd) {
        Column(
            Modifier.fillMaxHeight().width(380.dp).background(K.panel).pointerInput(Unit) { detectTapGestures { } }
                .padding(vertical = 36.dp, horizontal = 22.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, color = K.text, fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                RoundBtn(Icons.Outlined.Close, "Zatvori (Esc)", onClick = onClose)
            }
            Spacer(Modifier.height(16.dp))
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                if (items.isEmpty()) Text("Nema dostupnih", color = K.faint, fontSize = 15.sp)
                items.forEachIndexed { i, label ->
                    val src = remember { MutableInteractionSource() }
                    val hovered by src.collectIsHoveredAsState()
                    val f = i == index || hovered
                    Row(
                        Modifier.fillMaxWidth().clip(R10).background(if (f) K.text else Color.Transparent)
                            .hoverable(src).pointerHoverIcon(PointerIcon.Hand)
                            .clickable(interactionSource = src, indication = null) { onPick(i) }
                            .padding(horizontal = 14.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(Modifier.width(26.dp)) {
                            if (i == selected) Icon(Icons.Outlined.Check, null, Modifier.size(18.dp), tint = if (f) K.onAccent else K.accent)
                        }
                        Text(label, color = if (f) K.onAccent else K.text, fontSize = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    Spacer(Modifier.height(4.dp))
                }
            }
            Spacer(Modifier.height(10.dp))
            Text("▲▼ izbor  ·  Enter potvrdi  ·  Esc zatvori", color = K.faint, fontSize = 12.sp)
        }
    }
}

@Composable
private fun StylePanel(s: PlayerSession) {
    Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { s.panel = null } }) {
        Column(
            Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(400.dp).background(K.panel)
                .pointerInput(Unit) { detectTapGestures { } }
                .padding(vertical = 36.dp, horizontal = 24.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Izgled titla", color = K.text, fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                RoundBtn(Icons.Outlined.Close, "Zatvori (Esc)") { s.panel = null }
            }
            Spacer(Modifier.height(18.dp))
            val rows = listOf(
                "Boja" to SubStyle.colors[s.subColor].first,
                "Veličina" to SubStyle.sizes[s.subSize].first,
                "Pozadina" to SubStyle.backgrounds[s.subBg].first,
            )
            rows.forEachIndexed { i, (label, value) ->
                val f = i == s.panelIndex
                Row(
                    Modifier.fillMaxWidth().clip(R10).background(if (f) Color(0x33FFFFFF) else Color(0x14FFFFFF))
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(label, color = K.dim, fontSize = 15.sp, modifier = Modifier.weight(1f))
                    RoundBtn(Icons.Outlined.ChevronLeft, "Prethodna") { s.panelIndex = i; s.styleStep(i, -1) }
                    Text(value, color = K.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center,
                        modifier = Modifier.width(130.dp))
                    RoundBtn(Icons.Outlined.ChevronRight, "Sljedeća") { s.panelIndex = i; s.styleStep(i, 1) }
                }
                Spacer(Modifier.height(8.dp))
            }
            Spacer(Modifier.weight(1f))
            Text("▲▼ red  ·  ◀▶ promijeni  ·  Esc zatvori", color = K.faint, fontSize = 12.sp)
        }
        // uzorak (vidi se i kad trenutno nema titla)
        if (s.cueText == null) {
            val c = Color(SubStyle.colors[s.subColor].second)
            val bgc = Color(SubStyle.backgrounds[s.subBg].second)
            Text(
                "Ovako izgleda titl — Čuješ, šta ćeš?",
                Modifier.align(Alignment.BottomCenter).padding(end = 400.dp, bottom = 60.dp).background(bgc).padding(horizontal = 10.dp, vertical = 2.dp),
                color = c, fontSize = 30.sp, fontWeight = FontWeight.SemiBold,
                style = TextStyle(shadow = if (s.subBg == 0) androidx.compose.ui.graphics.Shadow(Color.Black, blurRadius = 6f) else null),
            )
        }
    }
}
