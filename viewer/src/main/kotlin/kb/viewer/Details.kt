package kb.viewer

import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kb.core.EpisodeDto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private fun fmt(ms: Long): String {
    val s = ms / 1000; val h = s / 3600; val m = (s % 3600) / 60
    return if (h > 0) "${h} h ${m} min" else "${m} min"
}

/** Zaglavlje: pozadinska slika, poster, naslov, podaci. */
@Composable
private fun Hero(st: VState, backdrop: String?, poster: String?, title: String, meta: List<String>, extra: @Composable ColumnScope.() -> Unit) {
    Box(Modifier.fillMaxWidth().height(360.dp)) {
        NetImage(st.api?.url(backdrop), Modifier.fillMaxSize())
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0x660D0F14), Color(0xCC0D0F14), C.bg))))
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(listOf(Color(0xEE0D0F14), Color.Transparent))))
        Row(Modifier.align(Alignment.BottomStart).padding(start = 40.dp, end = 40.dp, bottom = 10.dp), verticalAlignment = Alignment.Bottom) {
            NetImage(st.api?.url(poster), Modifier.width(190.dp).aspectRatio(2f / 3f).clip(R12).background(C.surfaceHi))
            Spacer(Modifier.width(28.dp))
            Column(Modifier.padding(bottom = 6.dp)) {
                Text(title, color = C.text, fontSize = 32.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(6.dp))
                Text(meta.joinToString("   ·   "), color = C.dim, fontSize = 14.sp)
                Spacer(Modifier.height(16.dp))
                extra()
            }
        }
    }
}

@Composable
private fun Info(label: String, value: String?) {
    if (value.isNullOrBlank()) return
    Row(Modifier.padding(bottom = 6.dp)) {
        Text(label, color = C.faint, fontSize = 13.sp, modifier = Modifier.width(110.dp))
        Text(value, color = C.dim, fontSize = 13.sp)
    }
}

@Composable
fun MovieScreen(st: VState, id: Long) = CompositionLocalProvider(LocalVState provides st) {
    val (m, err, retry) = rememberLoad(st.api, id) { it.movie(id) }
    val scope = rememberCoroutineScope()
    when {
        m != null -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            val meta = listOfNotNull(m.year?.toString(), m.runtime?.let { "$it min" }, m.rating?.takeIf { it > 0 }?.let { "TMDB %.1f".format(it) },
                m.imdb?.let { "IMDb %.1f".format(it) })
            Hero(st, m.backdrop, m.poster, m.title, meta) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    val resume = m.positionMs > 10_000 && !m.watched
                    Btn(if (resume) "Nastavi od ${fmt(m.positionMs)}" else "Gledaj", Icons.Outlined.PlayArrow, primary = true) { st.play("movie", m.id) }
                    if (resume) Btn("Od početka", Icons.Outlined.Replay) { st.play("movie", m.id, fromStart = true) }
                    Btn(if (m.watched) "Označi kao negledano" else "Označi kao odgledano", if (m.watched) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility) {
                        scope.launch { withContext(Dispatchers.IO) { st.api?.watched("m:${m.id}", !m.watched) }; st.refresh++ }
                    }
                }
                if (m.durationMs > 0 && m.positionMs > 10_000 && !m.watched) {
                    Spacer(Modifier.height(10.dp))
                    Box(Modifier.width(360.dp).clip(CircleShape)) { ProgressBar(m.positionMs.toFloat() / m.durationMs, Modifier) }
                }
            }
            Column(Modifier.padding(horizontal = 40.dp, vertical = 18.dp).widthIn(max = 900.dp)) {
                if (m.genres.isNotEmpty()) Text(m.genres.joinToString("  ·  "), color = C.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                m.tagline?.let { Spacer(Modifier.height(10.dp)); Text(it, color = C.dim, fontSize = 15.sp, fontWeight = FontWeight.Medium) }
                m.overview?.let { Spacer(Modifier.height(10.dp)); Text(it, color = C.text, fontSize = 15.sp, lineHeight = 23.sp) }
                Spacer(Modifier.height(18.dp))
                Info("Režija", m.director)
                Info("Uloge", m.cast.take(10).joinToString(", "))
                Info("Originalni naziv", m.originalTitle?.takeIf { it != m.title })
                Info("Titlovi", m.subtitles.joinToString(", ") { it.label }.ifBlank { null })
                Info("Fajl", m.fileName + "  ·  " + "%.1f GB".format(m.fileSize / 1e9))
            }
            Spacer(Modifier.height(30.dp))
        }
        err != null -> ErrorNote(err, retry)
        else -> Loading()
    }
}

@Composable
fun ShowScreen(st: VState, id: Long) = CompositionLocalProvider(LocalVState provides st) {
    val (s, err, retry) = rememberLoad(st.api, id) { it.show(id) }
    var season by remember(id) { mutableStateOf<Int?>(null) }
    when {
        s != null -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            val eps = s.seasons.sumOf { it.episodes.size }
            val meta = listOfNotNull(s.year?.toString(), "${s.seasons.count { it.number > 0 }} sez.", "$eps ep.",
                s.rating?.takeIf { it > 0 }?.let { "TMDB %.1f".format(it) }, s.imdb?.let { "IMDb %.1f".format(it) })
            Hero(st, s.backdrop, s.poster, s.title, meta) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    val nx = s.nextUp
                    if (nx != null) Btn((if (nx.positionMs > 10_000) "Nastavi " else "Gledaj ") + "S${nx.season} · E${nx.episode}", Icons.Outlined.PlayArrow, primary = true) {
                        st.play("episode", nx.id)
                    } else Btn("Gledaj od početka", Icons.Outlined.PlayArrow, primary = true) { st.play("show", s.id) }
                }
            }
            Column(Modifier.padding(horizontal = 40.dp, vertical = 14.dp)) {
                if (s.genres.isNotEmpty()) Text(s.genres.joinToString("  ·  "), color = C.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                s.overview?.let { Spacer(Modifier.height(10.dp)); Text(it, color = C.text, fontSize = 15.sp, lineHeight = 23.sp, modifier = Modifier.widthIn(max = 900.dp)) }
                Spacer(Modifier.height(20.dp))
                val list = s.seasons.sortedBy { if (it.number == 0) 999 else it.number }
                val cur = season ?: s.nextUp?.season ?: list.firstOrNull { it.number > 0 }?.number ?: list.firstOrNull()?.number
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    list.forEach { se ->
                        val sel = se.number == cur
                        Box(Modifier.clip(R8).background(if (sel) C.accent else C.surfaceHi).pointerHoverIcon(PointerIcon.Hand)
                            .clickable { season = se.number }.padding(horizontal = 14.dp, vertical = 8.dp)) {
                            Text(if (se.number == 0) "Specijali" else "Sezona ${se.number}", fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                                color = if (sel) C.onAccent else C.dim)
                        }
                    }
                }
                Spacer(Modifier.height(14.dp))
                list.firstOrNull { it.number == cur }?.episodes?.sortedBy { it.episode }?.forEach { e -> EpisodeRow(st, e, e.id == s.nextUp?.id) }
            }
            Spacer(Modifier.height(30.dp))
        }
        err != null -> ErrorNote(err, retry)
        else -> Loading()
    }
}

@Composable
private fun EpisodeRow(st: VState, e: EpisodeDto, next: Boolean) {
    val src = remember { MutableInteractionSource() }
    val hov by src.collectIsHoveredAsState()
    Row(
        Modifier.widthIn(max = 1000.dp).fillMaxWidth().padding(bottom = 6.dp).clip(R12)
            .background(if (hov) C.surfaceHi else Color.Transparent)
            .border(1.dp, if (next) C.accent.copy(alpha = 0.6f) else Color.Transparent, R12)
            .hoverable(src).pointerHoverIcon(PointerIcon.Hand).clickable(src, null) { st.play("episode", e.id) }.padding(10.dp),
        verticalAlignment = Alignment.Top
    ) {
        Box(Modifier.width(200.dp).aspectRatio(16f / 9f).clip(R8).background(C.surfaceHi)) {
            NetImage(st.api?.url(e.still), Modifier.fillMaxSize()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("S${e.season} · E${e.episode}", color = C.faint, fontSize = 13.sp) }
            }
            if (hov) Icon(Icons.Outlined.PlayCircle, null, Modifier.align(Alignment.Center).size(46.dp), tint = Color(0xE6FFFFFF))
            if (e.durationMs > 0 && e.positionMs > 10_000 && !e.watched) ProgressBar(e.positionMs.toFloat() / e.durationMs, Modifier.align(Alignment.BottomCenter))
        }
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${e.episode}. ${e.title ?: "Epizoda ${e.episode}"}", color = if (hov) C.accent else C.text, fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                if (next) Text("sljedeća", color = C.accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                if (e.watched) { Spacer(Modifier.width(8.dp)); Icon(Icons.Outlined.CheckCircle, "Odgledano", Modifier.size(20.dp), tint = C.ok) }
            }
            Text(listOfNotNull(e.airDate, e.runtime?.let { "$it min" }).joinToString("  ·  "), color = C.faint, fontSize = 12.sp)
            e.overview?.takeIf { it.isNotBlank() }?.let {
                Spacer(Modifier.height(5.dp))
                Text(it, color = C.dim, fontSize = 13.sp, lineHeight = 18.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
