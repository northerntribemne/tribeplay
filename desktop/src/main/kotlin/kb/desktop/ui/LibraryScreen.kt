package kb.desktop.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Sort
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kb.core.*
import kb.desktop.*

private data class GridItem(
    val sel: Selection,
    val key: String,
    val title: String,
    val meta: String,
    val rating: Double?,
    val poster: String?,
    val progress: Float?,
    val watched: Boolean,
    val unmatched: Boolean,
    val sortTitle: String,
    val year: Int,
    val added: Long,
)

@Composable
fun LibraryScreen(s: AppState) {
    val scan by s.core.library.status.collectAsState()
    val items = remember(s.movies, s.shows, s.progress, s.screen, s.query, s.sort) { buildItems(s) }
    val total = when (s.screen) {
        Screen.MOVIES -> s.movies.size
        Screen.SHOWS -> s.shows.size
        else -> s.unmatchedCount
    }
    LaunchedEffect(s.screen) { s.stopPicking() }
    val onboarding = s.loaded && (s.folders.isEmpty() || s.tmdbKey.isBlank() && s.movies.isEmpty() && s.shows.isEmpty())
    Column(Modifier.fillMaxSize()) {
        TopBar(s, scan, total, tools = !onboarding)
        when {
            !s.loaded -> {}
            onboarding -> Onboarding(s)
            items.isEmpty() && s.query.isNotBlank() -> Empty(Icons.Outlined.SearchOff, "Ništa ne odgovara pretrazi „${s.query}”", null)
            items.isEmpty() && s.screen == Screen.UNMATCHED -> Empty(Icons.Outlined.TaskAlt, "Sve je prepoznato", "Nema filmova ni serija bez podataka.")
            items.isEmpty() && scan.running -> Empty(Icons.Outlined.HourglassTop, "Skeniram foldere…", "Prvi rezultati stižu za koji trenutak.")
            items.isEmpty() -> Empty(
                if (s.screen == Screen.SHOWS) Icons.Outlined.Tv else Icons.Outlined.Movie,
                if (s.screen == Screen.SHOWS) "Još nema serija" else "Još nema filmova",
                if (s.screen == Screen.SHOWS) "Dodaj folder sa serijama u „Folderi”." else "Dodaj folder sa filmovima u „Folderi”.",
            )
            else -> Grid(s, items)
        }
    }
}

private fun buildItems(s: AppState): List<GridItem> {
    val p = s.progress
    val movieItems = { list: List<Movie> ->
        list.map { m ->
            val pr = p[movieKey(m.id)]
            GridItem(
                Selection.OfMovie(m.id), "m${m.id}", m.displayTitle,
                listOfNotNull(m.displayYear?.toString(), m.runtime?.let { Fmt.runtime(it) }).joinToString(" · "),
                m.rating, m.poster, pr?.takeIf { it.inProgress }?.fraction, pr?.watched == true,
                m.matchState == MatchState.NOT_FOUND, NameParser.norm(m.displayTitle), m.displayYear ?: 0, m.addedAt,
            )
        }
    }
    val showItems = { list: List<Show> ->
        list.map { sh ->
            GridItem(
                Selection.OfShow(sh.id), "s${sh.id}", sh.displayTitle,
                listOfNotNull(sh.displayYear?.toString(), plural(sh.episodeCount, "epizoda", "epizode", "epizoda")).joinToString(" · "),
                sh.rating, sh.poster, null, false, sh.matchState == MatchState.NOT_FOUND,
                NameParser.norm(sh.displayTitle), sh.displayYear ?: 0, sh.lastAdded,
            )
        }
    }
    var items = when (s.screen) {
        Screen.MOVIES -> movieItems(s.movies)
        Screen.SHOWS -> showItems(s.shows)
        else -> movieItems(s.movies.filter { it.matchState == MatchState.NOT_FOUND }) +
            showItems(s.shows.filter { it.matchState == MatchState.NOT_FOUND })
    }
    val q = NameParser.norm(s.query)
    if (q.isNotBlank()) items = items.filter { it.sortTitle.contains(q) }
    return when (s.sort) {
        Sort.ADDED -> items.sortedByDescending { it.added }
        Sort.TITLE -> items.sortedBy { it.sortTitle }
        Sort.YEAR -> items.sortedByDescending { it.year }
        Sort.RATING -> items.sortedByDescending { it.rating ?: 0.0 }
    }
}

@Composable
private fun TopBar(s: AppState, scan: ScanStatus, total: Int, tools: Boolean) {
    val title = when (s.screen) {
        Screen.MOVIES -> "Filmovi"
        Screen.SHOWS -> "Serije"
        else -> "Neprepoznato"
    }
    val countText = when (s.screen) {
        Screen.MOVIES -> plural(total, "film", "filma", "filmova")
        Screen.SHOWS -> plural(total, "serija", "serije", "serija")
        else -> "bez podataka sa TMDB-a"
    }
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().padding(start = 32.dp, end = 28.dp, top = 24.dp, bottom = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(title, style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.width(14.dp))
            Text(countText, fontSize = 14.sp, color = C.faint, modifier = Modifier.padding(top = 5.dp))
            Spacer(Modifier.weight(1f))
            if (!tools) return@Row
            if (s.picking) { PickBar(s); return@Row }
            Field(
                s.query, { s.query = it }, Modifier.width(250.dp), placeholder = "Pretraži…", leading = Icons.Outlined.Search,
                trailing = if (s.query.isNotEmpty()) ({ IconBtn(Icons.Outlined.Close, { s.query = "" }, size = 24.dp) }) else null,
            )
            Spacer(Modifier.width(10.dp))
            SortMenu(s)
            Spacer(Modifier.width(10.dp))
            Btn("Označi", { s.picking = true }, icon = Icons.Outlined.Checklist, kind = BtnKind.SECONDARY)
            Spacer(Modifier.width(10.dp))
            if (s.screen == Screen.UNMATCHED) {
                Btn("Potraži ponovo", { s.retryNotFound() }, icon = Icons.Outlined.Refresh, busy = scan.running)
            } else {
                Btn(if (scan.running) "Skeniram…" else "Skeniraj", { s.scan() }, icon = Icons.Outlined.Refresh, kind = BtnKind.PRIMARY, busy = scan.running)
            }
        }
        ScanLine(scan)
    }
}

@Composable
private fun SortMenu(s: AppState) {
    var open by remember { mutableStateOf(false) }
    Box {
        Btn(s.sort.label, { open = true }, icon = Icons.AutoMirrored.Outlined.Sort, kind = BtnKind.SECONDARY)
        DropdownMenu(open, { open = false }, containerColor = C.surfaceTop) {
            Sort.entries.forEach { o ->
                DropdownMenuItem(
                    text = { Text(o.label, fontSize = 13.sp, color = if (o == s.sort) C.accent else C.text) },
                    onClick = { s.sort = o; open = false },
                    leadingIcon = { if (o == s.sort) Icon(Icons.Outlined.Check, null, Modifier.size(16.dp), tint = C.accent) else Spacer(Modifier.size(16.dp)) },
                )
            }
        }
    }
}

@Composable
private fun ScanLine(scan: ScanStatus) {
    Box(Modifier.fillMaxWidth().height(34.dp).padding(horizontal = 32.dp)) {
        when {
            scan.running -> Column(Modifier.align(Alignment.CenterStart).fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(scan.phase, fontSize = 12.sp, color = C.dim)
                    if (scan.total > 0) Text("  ${scan.done} / ${scan.total}", fontSize = 12.sp, color = C.faint)
                }
                Spacer(Modifier.height(6.dp))
                if (scan.total > 0) LinearProgressIndicator(
                    progress = { scan.done.toFloat() / scan.total }, Modifier.fillMaxWidth().height(3.dp).clip(CircleShape),
                    color = C.accent, trackColor = C.surfaceHi, drawStopIndicator = {},
                ) else LinearProgressIndicator(Modifier.fillMaxWidth().height(3.dp).clip(CircleShape), color = C.accent, trackColor = C.surfaceHi)
            }
            scan.error != null -> Row(Modifier.align(Alignment.CenterStart), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.ErrorOutline, null, Modifier.size(15.dp), tint = C.warn)
                Spacer(Modifier.width(6.dp))
                Text(scan.error!!, fontSize = 12.sp, color = C.warn)
            }
            scan.lastMessage != null -> Row(Modifier.align(Alignment.CenterStart), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.CheckCircle, null, Modifier.size(14.dp), tint = C.faint)
                Spacer(Modifier.width(6.dp))
                Text(scan.lastMessage!!, fontSize = 12.sp, color = C.faint)
            }
        }
    }
}

@Composable
private fun Grid(s: AppState, items: List<GridItem>) {
    val state = rememberLazyGridState()
    Box(Modifier.fillMaxSize()) {
        LazyVerticalGrid(
            columns = GridCells.Adaptive(158.dp),
            state = state,
            contentPadding = PaddingValues(start = 32.dp, end = 32.dp, top = 6.dp, bottom = 40.dp),
            horizontalArrangement = Arrangement.spacedBy(22.dp),
            verticalArrangement = Arrangement.spacedBy(26.dp),
        ) {
            items(items, key = { it.key }) { item ->
                ContextMenuArea(items = { cardMenu(s, item) }) {
                    PosterCard(item, picking = s.picking, picked = item.key in s.picked) { if (s.picking) s.togglePick(item.key) else s.selection = item.sel }
                }
            }
        }
        LaunchedEffect(items) { s.visibleKeys = items.map { it.key } }
        VerticalScrollbar(
            rememberScrollbarAdapter(state),
            Modifier.align(Alignment.CenterEnd).fillMaxHeight().padding(vertical = 6.dp, horizontal = 4.dp),
            style = ScrollbarStyle(8.dp, 6.dp, CircleShape, 300, C.surfaceTop, C.borderHi),
        )
    }
}

@Composable
private fun PosterCard(it: GridItem, picking: Boolean = false, picked: Boolean = false, onClick: () -> Unit) {
    val src = remember { MutableInteractionSource() }
    val hover by src.collectIsHoveredAsState()
    val scale by animateFloatAsState(if (hover) 1.03f else 1f)
    val border by animateColorAsState(if (picked) C.accent else if (hover) C.accent.copy(alpha = 0.85f) else C.border)
    Column(Modifier.hoverable(src).clickable(interactionSource = src, indication = null, onClick = onClick).hand()) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(2f / 3f)
                .graphicsLayer { scaleX = scale; scaleY = scale }
                .clip(R10).background(C.surface).border(if (picked) 3.dp else 1.dp, border, R10)
        ) {
            KbImage(it.poster, 360, Modifier.fillMaxSize()) { PosterPlaceholder(it.title, Modifier.fillMaxSize()) }
            if (picking) {
                if (picked) Box(Modifier.fillMaxSize().background(Color(0x55000000)))
                Box(
                    Modifier.align(Alignment.TopStart).padding(8.dp).size(26.dp).clip(CircleShape)
                        .background(if (picked) C.accent else Color(0xCC0D0F14)).border(2.dp, if (picked) C.accent else C.text.copy(alpha = 0.7f), CircleShape),
                    contentAlignment = Alignment.Center
                ) { if (picked) Icon(Icons.Outlined.Check, null, Modifier.size(17.dp), tint = C.onAccent) }
            }
            if (it.watched) Box(
                Modifier.align(Alignment.TopEnd).padding(8.dp).size(24.dp).clip(CircleShape).background(Color(0xCC0D0F14)),
                contentAlignment = Alignment.Center
            ) { Icon(Icons.Outlined.Check, null, Modifier.size(15.dp), tint = C.ok) }
            if (it.unmatched && !picking) Box(Modifier.align(Alignment.TopStart).padding(8.dp)) {
                Tag("Nije prepoznato", C.warn, Color(0xE60D0F14))
            }
            it.progress?.let { f -> ProgressLine(f, Modifier.align(Alignment.BottomCenter)) }
        }
        Spacer(Modifier.height(10.dp))
        Text(it.title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = if (hover) C.accentHi else C.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(2.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(it.meta, fontSize = 12.sp, color = C.faint, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
            it.rating?.let { r ->
                Spacer(Modifier.width(8.dp))
                Icon(Icons.Filled.Star, null, Modifier.size(12.dp), tint = C.accent)
                Spacer(Modifier.width(3.dp))
                Text(Fmt.rating(r), fontSize = 12.sp, color = C.dim)
            }
        }
    }
}

@Composable
fun Empty(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, sub: String?) {
    Box(Modifier.fillMaxSize().padding(bottom = 60.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.size(64.dp).clip(CircleShape).background(C.surface), contentAlignment = Alignment.Center) {
                Icon(icon, null, Modifier.size(30.dp), tint = C.faint)
            }
            Spacer(Modifier.height(16.dp))
            Text(title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = C.text)
            if (sub != null) {
                Spacer(Modifier.height(6.dp))
                Text(sub, fontSize = 13.sp, color = C.faint)
            }
        }
    }
}

/** Prvo pokretanje: tri koraka, svaki sa dugmetom. */
@Composable
private fun Onboarding(s: AppState) {
    Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 640.dp).padding(top = 30.dp, bottom = 40.dp, start = 24.dp, end = 24.dp)) {
            Text("Dobrodošao u Tribe Play", fontSize = 24.sp, fontWeight = FontWeight.Bold, color = C.text)
            Spacer(Modifier.height(8.dp))
            Text(
                "Tri koraka i filmovi su na televizorima — sa plakatima, opisima i pamćenjem dokle si gledao.",
                fontSize = 14.sp, color = C.dim, lineHeight = 21.sp
            )
            Spacer(Modifier.height(26.dp))
            Step(1, "TMDB ključ", "Za plakate, opise i glumce (besplatno, themoviedb.org).", s.tmdbKey.isNotBlank()) {
                Btn(if (s.tmdbKey.isBlank()) "Unesi ključ" else "Izmijeni", { s.screen = Screen.SETTINGS }, icon = Icons.Outlined.Key,
                    kind = if (s.tmdbKey.isBlank()) BtnKind.PRIMARY else BtnKind.SECONDARY)
            }
            Spacer(Modifier.height(12.dp))
            Step(2, "Folderi sa filmovima i serijama", "Izaberi gdje ti stoje fajlovi — posebno filmove, posebno serije.", s.folders.isNotEmpty()) {
                Btn("Dodaj folder", { s.screen = Screen.FOLDERS }, icon = Icons.Outlined.CreateNewFolder,
                    kind = if (s.tmdbKey.isNotBlank() && s.folders.isEmpty()) BtnKind.PRIMARY else BtnKind.SECONDARY)
            }
            Spacer(Modifier.height(12.dp))
            Step(3, "Poveži televizor", "Android TV / Google TV: instaliraj APK aplikaciju. VIDAA i webOS: otvori web plejer u browser-u televizora.", false) {
                Btn("Kako?", { s.screen = Screen.DEVICES }, icon = Icons.Outlined.Cast)
            }
        }
    }
}

@Composable
private fun Step(n: Int, title: String, sub: String, done: Boolean, action: @Composable () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(R14).background(C.surface).border(1.dp, if (done) C.ok.copy(alpha = 0.35f) else C.border, R14).padding(18.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier.size(34.dp).clip(CircleShape).background(if (done) C.okSoft else C.accentSoft),
            contentAlignment = Alignment.Center
        ) {
            if (done) Icon(Icons.Outlined.Check, null, Modifier.size(18.dp), tint = C.ok)
            else Text("$n", fontWeight = FontWeight.Bold, color = C.accent, fontSize = 14.sp)
        }
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = C.text)
            Spacer(Modifier.height(3.dp))
            Text(sub, fontSize = 13.sp, color = C.dim, lineHeight = 18.sp)
        }
        Spacer(Modifier.width(16.dp))
        action()
    }
}

/** Traka u režimu označavanja: broj, veličina, označi sve, obriši. */
@Composable
private fun RowScope.PickBar(s: AppState) {
    val size by produceState(0L, s.picked.toList()) { value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { s.pickedSize() } }
    Text(
        if (s.picked.isEmpty()) "Klikni naslove koje želiš da obrišeš" else "Označeno: ${s.picked.size} · ${Fmt.size(size)}",
        fontSize = 14.sp, color = if (s.picked.isEmpty()) C.faint else C.text, fontWeight = FontWeight.SemiBold
    )
    Spacer(Modifier.width(14.dp))
    val all = s.picked.isNotEmpty() && s.picked.size == s.visibleKeys.size
    Btn(if (all) "Poništi sve" else "Označi sve", {
        if (all) s.picked.clear() else { s.picked.clear(); s.picked.addAll(s.visibleKeys) }
    }, icon = Icons.Outlined.DoneAll, kind = BtnKind.GHOST)
    Spacer(Modifier.width(10.dp))
    Btn("Obriši sa diska", { s.confirmDelete = true }, icon = Icons.Outlined.DeleteOutline, kind = BtnKind.DANGER, enabled = s.picked.isNotEmpty())
    Spacer(Modifier.width(10.dp))
    Btn("Gotovo", { s.stopPicking() }, kind = BtnKind.SECONDARY)
}

/** Potvrda brisanja. */
@Composable
fun DeleteDialog(s: AppState) {
    val titles = remember(s.picked.toList()) {
        s.picked.mapNotNull { k ->
            val id = k.drop(1).toLong()
            if (k[0] == 'm') s.movies.firstOrNull { it.id == id }?.displayTitle else s.shows.firstOrNull { it.id == id }?.let { it.displayTitle + " (serija)" }
        }
    }
    val size by produceState(0L) { value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { s.pickedSize() } }
    Box(
        Modifier.fillMaxSize().background(C.scrim)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { s.confirmDelete = false },
        contentAlignment = Alignment.Center
    ) {
        Column(
            Modifier.width(520.dp).clip(R14).background(C.surface).border(1.dp, C.borderHi, R14)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}.padding(24.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(40.dp).clip(CircleShape).background(C.errSoft), contentAlignment = Alignment.Center) {
                    Icon(Icons.Outlined.DeleteOutline, null, Modifier.size(22.dp), tint = C.err)
                }
                Spacer(Modifier.width(14.dp))
                Text("Obrisati " + plural(titles.size, "naslov", "naslova", "naslova") + " sa diska?", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = C.text)
            }
            Spacer(Modifier.height(14.dp))
            Column(Modifier.heightIn(max = 220.dp).verticalScroll(rememberScrollState())) {
                titles.forEach { t -> Text("• " + t, fontSize = 13.sp, color = C.dim, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            }
            Spacer(Modifier.height(12.dp))
            Text("Ukupno " + Fmt.size(size) + ". Fajlovi (i titlovi, i folder naslova ako u njemu nema drugih filmova) idu u Kantu za otpatke. " +
                "Na mrežnom ili USB disku Kanta ne postoji — tamo se brišu trajno.", fontSize = 12.sp, color = C.faint, lineHeight = 17.sp)
            Spacer(Modifier.height(20.dp))
            Row {
                Spacer(Modifier.weight(1f))
                Btn("Otkaži", { s.confirmDelete = false }, kind = BtnKind.GHOST)
                Spacer(Modifier.width(10.dp))
                Btn("Obriši", { s.deletePicked() }, icon = Icons.Outlined.DeleteOutline, kind = BtnKind.DANGER)
            }
        }
    }
}

/** Meni na desni klik: pošalji na server, kopiraj u folder, otvori folder, obriši. */
private fun cardMenu(s: AppState, item: GridItem): List<ContextMenuItem> {
    val keys = s.targetsFor(item.key)
    val many = if (keys.size > 1) " (${keys.size})" else ""
    val list = mutableListOf<ContextMenuItem>()
    if (s.sendEnabled) {
        s.sender.peers.forEach { p -> list += ContextMenuItem("Pošalji na ${p.name}$many") { s.sendKeys(keys, p) } }
        if (s.sender.peers.isEmpty()) list += ContextMenuItem("Pošalji na… (nema telefona/tableta na mreži)") { s.sender.findPeers() }
    }
    list += ContextMenuItem("Kopiraj u folder…$many") { s.copyKeys(keys) }
    s.lastCopyDir?.let { d -> list += ContextMenuItem("Kopiraj u ${java.io.File(d).name}$many") { s.copyKeysTo(keys, java.io.File(d)) } }
    if (keys.size == 1) list += ContextMenuItem("Otvori folder") {
        val id = item.key.drop(1).toLong()
        val path = if (item.key[0] == 'm') s.movies.firstOrNull { it.id == id }?.filePath else s.shows.firstOrNull { it.id == id }?.folderPath?.substringBefore("::")
        path?.let { openInExplorer(it) }
    }
    list += ContextMenuItem("Obriši sa diska…$many") { s.deleteKeys(keys) }
    return list
}
