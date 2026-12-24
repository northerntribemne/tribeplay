package kb.desktop.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kb.core.Tmdb
import kb.desktop.AppState
import kb.desktop.Selection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Ručno povezivanje sa TMDB-om: pretraga po naslovu (i godini), klik na tačan rezultat. */
@Composable
fun FixDialog(s: AppState, target: Selection) {
    val isMovie = target is Selection.OfMovie
    val movie = (target as? Selection.OfMovie)?.let { t -> s.movies.firstOrNull { it.id == t.id } }
    val show = (target as? Selection.OfShow)?.let { t -> s.shows.firstOrNull { it.id == t.id } }
    val fileLabel = movie?.filePath?.let { File(it).name } ?: show?.folderPath?.substringBefore("::")?.let { File(it).name } ?: ""
    var q by remember(target) { mutableStateOf(movie?.parsedTitle ?: show?.parsedTitle ?: "") }
    var year by remember(target) { mutableStateOf((movie?.parsedYear ?: show?.parsedYear)?.toString() ?: "") }
    var results by remember(target) { mutableStateOf<List<Tmdb.Hit>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var applying by remember { mutableStateOf<Int?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    fun search() {
        if (q.isBlank()) return
        loading = true; error = null
        scope.launch {
            val r = withContext(Dispatchers.IO) {
                runCatching {
                    val y = year.trim().toIntOrNull()
                    val hits = if (isMovie) s.core.tmdb.searchMovies(q.trim(), y) else s.core.tmdb.searchShows(q.trim(), y)
                    if (hits.isEmpty() && y != null) (if (isMovie) s.core.tmdb.searchMovies(q.trim(), null) else s.core.tmdb.searchShows(q.trim(), null)) else hits
                }
            }
            loading = false
            r.onSuccess { results = it; if (it.isEmpty()) error = "Nema rezultata" }.onFailure { error = it.message }
        }
    }

    fun apply(h: Tmdb.Hit) {
        applying = h.id; error = null
        scope.launch {
            val r = runCatching {
                if (movie != null) s.core.library.fixMovie(movie.id, h.id)
                else if (show != null) s.core.library.fixShow(show.id, h.id)
            }
            applying = null
            r.onSuccess { s.fixTarget = null; s.say("Povezano: ${h.title}") }.onFailure { error = it.message }
        }
    }

    LaunchedEffect(target) { if (s.tmdbKey.isNotBlank()) search() }

    Box(
        Modifier.fillMaxSize().background(C.scrim)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { if (applying == null) s.fixTarget = null },
        contentAlignment = Alignment.Center
    ) {
        Column(
            Modifier.width(660.dp).heightIn(max = 640.dp).shadow(30.dp, R14).clip(R14).background(C.surface)
                .border(1.dp, C.borderHi, R14)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                .padding(24.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(if (isMovie) "Ispravi film" else "Ispravi seriju", fontSize = 19.sp, fontWeight = FontWeight.Bold, color = C.text)
                    Spacer(Modifier.height(3.dp))
                    Text(fileLabel, fontSize = 12.sp, color = C.faint, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                IconBtn(Icons.Outlined.Close, { s.fixTarget = null })
            }
            Spacer(Modifier.height(18.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Field(q, { q = it }, Modifier.weight(1f), placeholder = "Naslov", leading = Icons.Outlined.Search, onEnter = { search() })
                Spacer(Modifier.width(8.dp))
                Field(year, { v -> year = v.filter { it.isDigit() }.take(4) }, Modifier.width(90.dp), placeholder = "Godina", onEnter = { search() })
                Spacer(Modifier.width(8.dp))
                Btn("Traži", { search() }, kind = BtnKind.PRIMARY, busy = loading)
            }
            Spacer(Modifier.height(14.dp))
            if (s.tmdbKey.isBlank()) {
                Text("Prvo unesi TMDB ključ u Podešavanjima.", fontSize = 13.sp, color = C.warn)
            }
            error?.let { Text(it, fontSize = 13.sp, color = C.warn, modifier = Modifier.padding(vertical = 6.dp)) }
            LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                items(results, key = { it.id }) { h -> ResultRow(h, applying == h.id, applying == null) { apply(h) } }
            }
        }
    }
}

@Composable
private fun ResultRow(h: Tmdb.Hit, busy: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val src = remember { MutableInteractionSource() }
    val hover by src.collectIsHoveredAsState()
    Row(
        Modifier.fillMaxWidth().clip(R10).background(if (hover) C.surfaceHi else C.surface)
            .hoverable(src).clickable(interactionSource = src, indication = null, enabled = enabled, onClick = onClick).hand()
            .padding(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.width(48.dp).aspectRatio(2f / 3f).clip(R6).background(C.surfaceHi)) {
            KbImage(h.posterUrl, 96, Modifier.fillMaxSize()) { PosterPlaceholder(h.title, Modifier.fillMaxSize(), small = true) }
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(h.title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = C.text, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false))
                h.year?.let { Spacer(Modifier.width(8.dp)); Text("$it", fontSize = 13.sp, color = C.faint) }
            }
            if (h.originalTitle != null && h.originalTitle != h.title) {
                Text(h.originalTitle!!, fontSize = 12.sp, color = C.faint, maxLines = 1)
            }
            Spacer(Modifier.height(3.dp))
            Text(h.overview ?: "", fontSize = 12.sp, color = C.dim, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 16.sp)
        }
        Spacer(Modifier.width(10.dp))
        if (busy) CircularProgressIndicator(Modifier.size(18.dp), color = C.accent, strokeWidth = 2.dp)
        else if (hover) Icon(Icons.Outlined.Link, null, Modifier.size(18.dp), tint = C.accent)
    }
}
