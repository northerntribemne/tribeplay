package kb.desktop.ui

import kb.player.TribePlayer

import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kb.core.*
import kb.desktop.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

private val DRAWER_W = 620.dp

@Composable
private fun Drawer(content: @Composable ColumnScope.() -> Unit) {
    val scroll = rememberScrollState()
    Box(
        Modifier.width(DRAWER_W).fillMaxHeight().shadow(24.dp).background(C.surface)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
    ) {
        Column(Modifier.fillMaxSize().verticalScroll(scroll), content = content)
        VerticalScrollbar(
            rememberScrollbarAdapter(scroll), Modifier.align(Alignment.CenterEnd).fillMaxHeight().padding(4.dp),
            style = ScrollbarStyle(8.dp, 6.dp, CircleShape, 300, C.surfaceTop, C.borderHi),
        )
    }
}

/** Zaglavlje: pozadinska slika koja se pretapa u panel, plakat preko nje i naslov. */
@Composable
private fun Hero(s: AppState, backdrop: String?, poster: String?, title: String, original: String?, metaLine: List<String>, rating: Double?, imdb: Double? = null) {
    Box(Modifier.fillMaxWidth().height(330.dp)) {
        KbImage(backdrop, 1280, Modifier.fillMaxWidth().height(260.dp)) {
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(C.surfaceTop, C.surface))))
        }
        Box(
            Modifier.fillMaxWidth().height(260.dp)
                .background(Brush.verticalGradient(0f to Color(0x33171B24), 0.55f to Color(0x99171B24), 1f to C.surface))
        )
        IconBtn(Icons.Outlined.Close, { s.selection = null }, Modifier.align(Alignment.TopEnd).padding(14.dp), tint = C.text, bg = Color(0x990D0F14))
        Row(Modifier.align(Alignment.BottomStart).padding(horizontal = 28.dp), verticalAlignment = Alignment.Bottom) {
            Box(Modifier.width(128.dp).aspectRatio(2f / 3f).shadow(16.dp, R10).clip(R10).border(1.dp, C.borderHi, R10)) {
                KbImage(poster, 300, Modifier.fillMaxSize()) { PosterPlaceholder(title, Modifier.fillMaxSize(), small = true) }
            }
            Spacer(Modifier.width(20.dp))
            Column(Modifier.padding(bottom = 6.dp)) {
                Text(title, fontSize = 24.sp, fontWeight = FontWeight.Bold, color = C.text, lineHeight = 29.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
                if (original != null && NameParser.norm(original) != NameParser.norm(title)) {
                    Spacer(Modifier.height(2.dp))
                    Text(original, fontSize = 13.sp, color = C.faint, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (imdb != null) {
                        // IMDb pločica: žuta kao na IMDb-u (isto kao u TV aplikaciji)
                        Row(
                            Modifier.clip(R6).background(Color(0xFFF5C518)).padding(horizontal = 7.dp, vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("IMDb", fontSize = 11.sp, fontWeight = FontWeight.Black, color = Color.Black)
                            Spacer(Modifier.width(5.dp))
                            Text(Fmt.rating(imdb), fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color.Black)
                        }
                        Spacer(Modifier.width(8.dp))
                    }
                    if (rating != null) {
                        Row(
                            Modifier.clip(R6).background(C.accentSoft).padding(horizontal = 7.dp, vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Filled.Star, null, Modifier.size(13.dp), tint = C.accent)
                            Spacer(Modifier.width(4.dp))
                            Text(Fmt.rating(rating), fontSize = 12.sp, fontWeight = FontWeight.Bold, color = C.accent)
                        }
                        Spacer(Modifier.width(10.dp))
                    }
                    Text(metaLine.joinToString("  ·  "), fontSize = 13.sp, color = C.dim, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
private fun Genres(g: List<String>) {
    Spacer(Modifier.height(18.dp))
    if (g.isEmpty()) return
    Row(Modifier.padding(horizontal = 28.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        g.forEach { Tag(it) }
    }
    Spacer(Modifier.height(18.dp))
}

@Composable
private fun Overview(text: String?, tagline: String? = null) {
    Column(Modifier.padding(horizontal = 28.dp)) {
        if (!tagline.isNullOrBlank()) {
            Text(tagline, fontSize = 14.sp, fontStyle = FontStyle.Italic, color = C.dim)
            Spacer(Modifier.height(10.dp))
        }
        Text(
            text ?: "Nema opisa.",
            fontSize = 14.sp, lineHeight = 22.sp, color = if (text == null) C.faint else C.text.copy(alpha = 0.92f)
        )
    }
}

@Composable
private fun Info(label: String, value: String?) {
    if (value.isNullOrBlank()) return
    Row(Modifier.padding(horizontal = 28.dp, vertical = 4.dp)) {
        Text(label, Modifier.width(92.dp), fontSize = 13.sp, color = C.faint)
        Text(value, fontSize = 13.sp, color = C.dim, lineHeight = 19.sp)
    }
}

/** IMDb ocjena: iz baze; ako je nema, odmah se pita OMDb (novi naslovi dobiju ocjenu tek kad skupe glasove). */
@Composable
private fun rememberImdb(s: AppState, type: String, tmdbId: Int?): Double? {
    if (tmdbId == null) return null
    val r by produceState(s.core.imdb.of(type, tmdbId), type, tmdbId) {
        if (value == null) value = withContext(Dispatchers.IO) { runCatching { s.core.imdb.recheck(type, tmdbId) }.getOrNull() }
    }
    return r
}

@Composable
private fun FileBox(path: String, size: Long) {
    val f = File(path)
    val subs = remember(path) { Subs.find(f) }
    Column(
        Modifier.padding(horizontal = 28.dp).fillMaxWidth().clip(R10).background(C.bg).border(1.dp, C.border, R10).padding(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.VideoFile, null, Modifier.size(18.dp), tint = C.faint)
            Spacer(Modifier.width(10.dp))
            Text(f.name, Modifier.weight(1f), fontSize = 13.sp, color = C.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.width(8.dp))
            Text(Fmt.size(size), fontSize = 12.sp, color = C.faint)
        }
        Spacer(Modifier.height(4.dp))
        Text(f.parent ?: "", Modifier.padding(start = 28.dp), fontSize = 12.sp, color = C.faint, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(10.dp))
        Row(Modifier.padding(start = 28.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.Subtitles, null, Modifier.size(15.dp), tint = if (subs.isEmpty()) C.faint else C.ok)
            Spacer(Modifier.width(8.dp))
            if (subs.isEmpty()) Text("Nema titlova pored fajla", fontSize = 12.sp, color = C.faint)
            else Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                subs.take(5).forEach { Tag("${it.label} · ${it.format}", C.ok, C.okSoft) }
            }
        }
    }
}

@Composable
fun MovieDetail(s: AppState, id: Long) {
    val m = s.movies.firstOrNull { it.id == id } ?: return
    val key = movieKey(m.id)
    val pr = s.progress[key]
    Drawer {
        Hero(
            s, m.backdrop, m.poster, m.displayTitle, m.originalTitle,
            listOfNotNull(m.displayYear?.toString(), m.runtime?.let { Fmt.runtime(it) }, m.director?.let { "režija: $it" }),
            m.rating, rememberImdb(s, "movie", m.tmdbId),
        )
        Genres(m.genres)
        if (m.matchState == MatchState.NOT_FOUND) NotFoundNote(s, Selection.OfMovie(m.id))
        Overview(m.overview, m.tagline)
        Spacer(Modifier.height(20.dp))
        Info("Uloge", m.cast.take(8).joinToString(", "))
        Info("Režija", m.director)
        Spacer(Modifier.height(20.dp))
        if (pr != null && (pr.inProgress || pr.watched)) {
            Row(Modifier.padding(horizontal = 28.dp), verticalAlignment = Alignment.CenterVertically) {
                if (pr.watched) {
                    Icon(Icons.Outlined.CheckCircle, null, Modifier.size(16.dp), tint = C.ok)
                    Spacer(Modifier.width(8.dp))
                    Text("Odgledano", fontSize = 13.sp, color = C.ok)
                } else {
                    Text("Odgledano ${(pr.fraction * 100).toInt()}%", fontSize = 13.sp, color = C.dim)
                    Spacer(Modifier.width(12.dp))
                    ProgressLine(pr.fraction, Modifier.weight(1f).clip(CircleShape), 5.dp)
                }
            }
            Spacer(Modifier.height(18.dp))
        }
        FileBox(m.filePath, m.fileSize)
        Spacer(Modifier.height(18.dp))
        @OptIn(ExperimentalLayoutApi::class)
        FlowRow(Modifier.padding(horizontal = 28.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            // pusti u ugrađenom plejeru (VLC) — isti kao na laptopu
            Btn("Gledaj", { TribePlayer.open("http://127.0.0.1:${s.port}", "movie", m.id) }, icon = Icons.Outlined.PlayArrow, kind = BtnKind.PRIMARY)
            Btn("Ispravi prepoznavanje", { s.fixTarget = Selection.OfMovie(m.id) }, icon = Icons.Outlined.Edit)
            Btn(
                if (pr?.watched == true) "Označi kao negledano" else "Označi kao odgledano",
                { s.setWatched(key, pr?.watched != true) },
                icon = if (pr?.watched == true) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
            )
            if (s.sendEnabled) Btn("Pošalji na…", { s.sendTarget = Selection.OfMovie(m.id) }, icon = Icons.Outlined.Send)
            Btn("Otvori folder", { openInExplorer(m.filePath) }, icon = Icons.Outlined.FolderOpen, kind = BtnKind.GHOST)
        }
        Spacer(Modifier.height(36.dp))
    }
}

@Composable
private fun NotFoundNote(s: AppState, sel: Selection) {
    Row(
        Modifier.padding(horizontal = 28.dp).padding(bottom = 18.dp).fillMaxWidth().clip(R10)
            .background(C.warn.copy(alpha = 0.10f)).border(1.dp, C.warn.copy(alpha = 0.3f), R10).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Outlined.ErrorOutline, null, Modifier.size(18.dp), tint = C.warn)
        Spacer(Modifier.width(10.dp))
        Text("TMDB nije prepoznao ovaj naslov iz imena fajla.", Modifier.weight(1f), fontSize = 13.sp, color = C.warn)
        Btn("Pronađi ručno", { s.fixTarget = sel }, kind = BtnKind.PRIMARY, icon = Icons.Outlined.Search)
    }
}

@Composable
fun ShowDetail(s: AppState, id: Long) {
    val sh = s.shows.firstOrNull { it.id == id } ?: return
    val episodes by produceState(emptyList<Episode>(), id, s.movies, s.shows) {
        value = withContext(Dispatchers.IO) { s.core.repo.episodes(id) }
    }
    val seasons = remember(episodes) { episodes.map { it.season }.distinct().sorted() }
    var season by remember(id) { mutableStateOf<Int?>(null) }
    val current = season ?: seasons.firstOrNull { it > 0 } ?: seasons.firstOrNull()
    Drawer {
        Hero(
            s, sh.backdrop, sh.poster, sh.displayTitle, sh.originalTitle,
            listOfNotNull(
                sh.displayYear?.toString(),
                plural(sh.seasonCount, "sezona", "sezone", "sezona"),
                plural(sh.episodeCount, "epizoda", "epizode", "epizoda"),
            ),
            sh.rating, rememberImdb(s, "show", sh.tmdbId),
        )
        Genres(sh.genres)
        if (sh.matchState == MatchState.NOT_FOUND) NotFoundNote(s, Selection.OfShow(sh.id))
        Overview(sh.overview)
        Spacer(Modifier.height(16.dp))
        Info("Uloge", sh.cast.take(8).joinToString(", "))
        Info("Folder", sh.folderPath.substringBefore("::"))
        Spacer(Modifier.height(16.dp))
        Row(Modifier.padding(horizontal = 28.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Btn("Gledaj", { TribePlayer.open("http://127.0.0.1:${s.port}", "show", sh.id) }, icon = Icons.Outlined.PlayArrow, kind = BtnKind.PRIMARY)
            Btn("Ispravi prepoznavanje", { s.fixTarget = Selection.OfShow(sh.id) }, icon = Icons.Outlined.Edit)
            if (s.sendEnabled) Btn("Pošalji na…", { s.sendTarget = Selection.OfShow(sh.id) }, icon = Icons.Outlined.Send)
            Btn("Otvori folder", { openInExplorer(sh.folderPath.substringBefore("::")) }, icon = Icons.Outlined.FolderOpen, kind = BtnKind.GHOST)
        }
        Spacer(Modifier.height(26.dp))
        if (seasons.size > 1) {
            Row(
                Modifier.padding(horizontal = 28.dp).horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                seasons.forEach { n ->
                    val sel = n == current
                    Box(
                        Modifier.clip(R8).background(if (sel) C.accent else C.surfaceHi).clickable { season = n }.hand()
                            .padding(horizontal = 14.dp, vertical = 8.dp)
                    ) {
                        Text(if (n == 0) "Specijali" else "Sezona $n", fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold, color = if (sel) C.onAccent else C.dim)
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
        } else if (current != null) {
            SectionLabel(if (current == 0) "Specijali" else "Sezona $current", Modifier.padding(horizontal = 28.dp))
            Spacer(Modifier.height(10.dp))
        }
        episodes.filter { it.season == current }.forEach { EpisodeRow(s, it) }
        Spacer(Modifier.height(30.dp))
    }
}

@Composable
private fun EpisodeRow(s: AppState, e: Episode) {
    val key = episodeKey(e.id)
    val pr = s.progress[key]
    Row(
        Modifier.padding(horizontal = 18.dp).fillMaxWidth().clip(R10).clickable { TribePlayer.open("http://127.0.0.1:${s.port}", "episode", e.id) }.hand().padding(10.dp),
        verticalAlignment = Alignment.Top
    ) {
        Box(Modifier.width(150.dp).aspectRatio(16f / 9f).clip(R8).background(C.surfaceHi)) {
            KbImage(e.still, 300, Modifier.fillMaxSize()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(e.code, fontSize = 12.sp, color = C.faint, fontWeight = FontWeight.SemiBold)
                }
            }
            if (pr?.inProgress == true) ProgressLine(pr.fraction, Modifier.align(Alignment.BottomCenter), 3.dp)
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "${e.episode}. ${e.title ?: "Epizoda ${e.episode}"}", Modifier.weight(1f),
                    fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = C.text, maxLines = 1, overflow = TextOverflow.Ellipsis
                )
                IconBtn(
                    if (pr?.watched == true) Icons.Outlined.CheckCircle else Icons.Outlined.RadioButtonUnchecked,
                    { s.setWatched(key, pr?.watched != true) }, size = 28.dp,
                    tint = if (pr?.watched == true) C.ok else C.faint,
                )
            }
            Text(
                listOfNotNull(Fmt.date(e.airDate), e.runtime?.let { Fmt.runtime(it) }, Fmt.size(e.fileSize)).joinToString("  ·  "),
                fontSize = 12.sp, color = C.faint
            )
            if (!e.overview.isNullOrBlank()) {
                Spacer(Modifier.height(5.dp))
                Text(e.overview!!, fontSize = 12.sp, color = C.dim, lineHeight = 17.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
