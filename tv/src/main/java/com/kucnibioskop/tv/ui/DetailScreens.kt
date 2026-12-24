package com.kucnibioskop.tv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.focusable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.focusProperties
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import com.kucnibioskop.tv.Api
import com.kucnibioskop.tv.DtoCache
import com.kucnibioskop.tv.kbLog
import kb.core.EpisodeDto
import kb.core.MovieDto
import kb.core.ShowDto
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Pozadina detalja: slika desno, pretapanje u tamno ulijevo i nadolje. */
@Composable
private fun DetailBackdrop(url: String?) {
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.align(Alignment.TopEnd).fillMaxWidth(0.78f).aspectRatio(16f / 9f)) { RemoteImage(url, Modifier.fillMaxSize()) }
        Box(
            Modifier.fillMaxSize().background(
                Brush.horizontalGradient(0f to K.bg, 0.32f to K.bg.copy(alpha = 0.94f), 0.6f to K.bg.copy(alpha = 0.45f), 1f to Color.Transparent)
            )
        )
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.45f to Color.Transparent, 0.82f to K.bg)))
    }
}

@Composable
private fun MetaRow(rating: Double?, parts: List<String>, imdb: Double? = null, genres: List<String> = emptyList()) {
    Column {
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (imdb != null) {
            // IMDb oznaka: žuta pločica kao na IMDb-u
            Row(
                Modifier.clip(androidx.compose.foundation.shape.RoundedCornerShape(4.dp)).background(Color(0xFFF5C518)).padding(horizontal = 6.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("IMDb", color = Color.Black, fontSize = 12.sp, fontWeight = FontWeight.Black)
                Spacer(Modifier.width(5.dp))
                Text(fmtRating(imdb), color = Color.Black, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.width(10.dp))
        }
        if (rating != null) {
            Row(
                Modifier.clip(CircleShape).background(K.accent.copy(alpha = 0.18f)).padding(horizontal = 9.dp, vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Filled.Star, null, Modifier.size(14.dp), tint = K.accent)
                Spacer(Modifier.width(4.dp))
                Text(fmtRating(rating), color = K.accent, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.width(14.dp))
        }
        Text(parts.joinToString("   ·   "), color = K.dim, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    // žanrovi u svom redu — da stanu svi, a ne da ih red sa godinom i trajanjem odsiječe
    if (genres.isNotEmpty()) {
        Spacer(Modifier.height(8.dp))
        Text(genres.distinct().joinToString("  ·  "), color = K.text.copy(alpha = 0.75f), fontSize = 15.sp, lineHeight = 21.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
    }
}

/** Fokus bilo gdje u ovom elementu (npr. red dugmadi Pusti/Nastavi) → strana se vrati na vrh (naslov, ocjene, opis). */
@Composable
private fun Modifier.topOnFocus(page: ScrollState): Modifier {
    val sc = rememberCoroutineScope()
    return onFocusChanged { if (it.hasFocus && page.value > 0) sc.launch { page.animateScrollTo(0) } }
}

/**
 * Naslov je UVIJEK posljednja stanica fokusa na putu gore — fokus je nevidljiv (bez okvira),
 * služi samo da se strana vrati na vrh.
 */
@Composable
private fun TitleText(text: String, fontSize: Int, lineHeight: Int, page: ScrollState) {
    val scope = rememberCoroutineScope()
    Text(text, color = K.text, fontSize = fontSize.sp, fontWeight = FontWeight.Bold, lineHeight = lineHeight.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
        modifier = Modifier.onFocusChanged { if (it.isFocused) scope.launch { page.animateScrollTo(0) } }.focusable())
}

/**
 * Opis skraćen na [maxLines]. Ako ne stane cijeli, SAM TEKST dobija fokus (narandžasti okvir) i OK otvara pun opis;
 * ako stane — nije fokusabilan i fokus ga preskače. Bez dugmeta, a visina je uvijek ista, da ništa ispod ne skače.
 */
@Composable
private fun Overview(text: String, title: String, maxLines: Int, fontSize: Int = 16, lineHeight: Int = 24,
                     page: androidx.compose.foundation.ScrollState? = null, minLines: Int = 1) {
    val scope = rememberCoroutineScope()
    var cut by remember(text) { mutableStateOf(false) }
    var open by remember { mutableStateOf(false) }
    var focused by remember { mutableStateOf(false) }
    val shape = androidx.compose.foundation.shape.RoundedCornerShape(10.dp)
    // okvir je uvijek tu (proziran kad nije u fokusu), a pomak ulijevo drži tekst poravnat sa naslovom
    Box(
        Modifier.offset(x = (-10).dp).clip(shape)
            .border(2.dp, if (focused) K.accent else Color.Transparent, shape)
            .focusProperties { canFocus = cut }
            .onFocusChanged {
                focused = it.isFocused
                // iznad opisa nema ničeg fokusabilnog — vrati stranicu na vrh (naslov, ocjene)
                if (it.isFocused) scope.launch { page?.animateScrollTo(0) }
            }
            .clickable(interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, indication = null) { if (cut) open = true }
            .padding(horizontal = 10.dp, vertical = 6.dp)
    ) {
        Text(text, color = if (focused) K.text else K.dim, fontSize = fontSize.sp, lineHeight = lineHeight.sp,
            minLines = minLines, maxLines = maxLines, overflow = TextOverflow.Ellipsis,
            onTextLayout = { cut = it.hasVisualOverflow })
    }
    if (open) FullTextDialog(title, text) { open = false }
}

@Composable
private fun FullTextDialog(title: String, text: String, onDismiss: () -> Unit) {
    val close = remember { FocusRequester() }
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss, properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier.width(860.dp).heightIn(max = 600.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(18.dp)).background(K.surface).padding(32.dp)
                // strelice gore/dolje pomjeraju dugačak tekst (fokus je na dugmetu Zatvori)
                .onPreviewKeyEvent { e ->
                    if (e.type != androidx.compose.ui.input.key.KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    when (e.key) {
                        androidx.compose.ui.input.key.Key.DirectionDown -> { scope.launch { scroll.animateScrollBy(220f) }; true }
                        androidx.compose.ui.input.key.Key.DirectionUp -> { scope.launch { scroll.animateScrollBy(-220f) }; true }
                        else -> false
                    }
                }
        ) {
            Text(title, color = K.text, fontSize = 24.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(16.dp))
            Column(Modifier.weight(1f, fill = false).verticalScroll(scroll)) {
                Text(text, color = K.text.copy(alpha = 0.88f), fontSize = 19.sp, lineHeight = 29.sp)
            }
            Spacer(Modifier.height(22.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                TvButton("Zatvori", onDismiss, Modifier.focusRequester(close), Icons.Outlined.Close)
                if (scroll.maxValue > 0) {
                    Spacer(Modifier.width(16.dp))
                    Text("▲ ▼  pomjeraj tekst", color = K.faint, fontSize = 14.sp)
                }
            }
        }
    }
    LaunchedEffect(Unit) { delay(80); runCatching { close.requestFocus() } }
}

@Composable
private fun LoadingOrError(error: String?, onBack: () -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        if (error == null) Loading("Učitavam…")
        else Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(error, color = K.text, fontSize = 18.sp)
            Spacer(Modifier.height(18.dp))
            val f = remember { FocusRequester() }
            LaunchedEffect(Unit) { delay(60); runCatching { f.requestFocus() } }
            TvButton("Nazad", onBack, Modifier.focusRequester(f), icon = Icons.Outlined.ArrowBack)
        }
    }
}

// ======================================================================
// Film
// ======================================================================

@Composable
fun MovieScreen(api: Api, id: Long, nav: Nav) {
    // odmah prikaži ono što već znamo (keš ili kartica sa koje je otvoreno), pa dopuni sa servera
    var m by remember {
        mutableStateOf(
            DtoCache.movies[id] ?: DtoCache.cards["movie:$id"]?.let { c ->
                MovieDto(id = c.id, title = c.title, year = c.year, overview = c.overview, rating = c.rating,
                    poster = c.poster, backdrop = c.backdrop, streamUrl = "", fileName = "", fileSize = 0)
            }
        )
    }
    var fresh by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val primary = remember { FocusRequester() }

    LaunchedEffect(id, DtoCache.changed.intValue) {
        val t0 = System.currentTimeMillis()
        runCatching { api.movie(id) }
            .onSuccess { m = it; fresh = true; DtoCache.movies[id] = it; kbLog("detalji filma: ${System.currentTimeMillis() - t0} ms") }
            .onFailure { if (m == null) error = "Film nije dostupan" }
    }
    val mv = m ?: return LoadingOrError(error) { nav.pop() }
    var askDelete by remember { mutableStateOf(false) }
    if (askDelete) DeleteDialog(api, "movie", mv.id, mv.title, { askDelete = false }) {
        DtoCache.movies.remove(mv.id); DtoCache.cards.remove("movie:${mv.id}"); DtoCache.changed.intValue++; nav.pop()
    }
    LaunchedEffect(fresh) { if (fresh) { delay(30); runCatching { primary.requestFocus() } } }

    Box(Modifier.fillMaxSize()) {
        DetailBackdrop(api.url(mv.backdrop))
        val pageScroll = rememberScrollState()
        Column(Modifier.fillMaxSize().verticalScroll(pageScroll).padding(top = 48.dp, bottom = 40.dp)) {
        Column(Modifier.fillMaxWidth(0.58f).padding(start = 56.dp)) {
            TitleText(mv.title, 38, 44, pageScroll)
            if (mv.originalTitle != null && mv.originalTitle != mv.title) {
                Text(mv.originalTitle!!, color = K.faint, fontSize = 15.sp, maxLines = 1)
            }
            Spacer(Modifier.height(14.dp))
            MetaRow(mv.rating, listOfNotNull(mv.year?.toString(), mv.runtime?.let { fmtRuntime(it) }), mv.imdb, mv.genres)
            if (!mv.tagline.isNullOrBlank()) {
                Spacer(Modifier.height(16.dp))
                Text(mv.tagline!!, color = K.text.copy(alpha = 0.8f), fontSize = 16.sp, fontStyle = FontStyle.Italic)
            }
            Spacer(Modifier.height(14.dp))
            Overview(mv.overview ?: "Nema opisa.", mv.title, 5, page = pageScroll)
            Spacer(Modifier.height(16.dp))
            if (mv.people.isEmpty()) {
                if (mv.cast.isNotEmpty()) InfoLine("Uloge", mv.cast.take(5).joinToString(", "))
                mv.director?.let { InfoLine("Režija", it) }
            }
            Spacer(Modifier.height(30.dp))

            if (mv.positionMs > 0 && mv.durationMs > 0) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.width(360.dp).padding(bottom = 14.dp)) {
                    ProgressBar(mv.positionMs.toFloat() / mv.durationMs, Modifier.weight(1f).clip(CircleShape), 5.dp, Color(0x33FFFFFF))
                    Spacer(Modifier.width(12.dp))
                    Text("još ${fmtTime(mv.durationMs - mv.positionMs)}", color = K.dim, fontSize = 13.sp)
                }
            }
            if (!fresh) Box(Modifier.height(40.dp), contentAlignment = Alignment.CenterStart) { Loading() }
            // red dugmadi smije biti širi od kolone sa tekstom — inače raširen natpis u fokusu
            // gura/sabija sljedeće dugme (srce) i ono postaje nedostupno
            else Row(
                Modifier.topOnFocus(pageScroll).wrapContentWidth(Alignment.Start, unbounded = true),
                horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically
            ) {
                if (mv.positionMs > 0) {
                    TvButton("Nastavi od ${fmtTime(mv.positionMs)}", { nav.push(Route.Play("movie", mv.id)) }, Modifier.focusRequester(primary), Icons.Outlined.PlayArrow, primary = true)
                    TvButton("Od početka", { nav.push(Route.Play("movie", mv.id, fromStart = true)) }, icon = Icons.Outlined.Replay)
                } else {
                    TvButton("Pusti", { nav.push(Route.Play("movie", mv.id, fromStart = true)) }, Modifier.focusRequester(primary), Icons.Outlined.PlayArrow, primary = true)
                }
                TvButton(
                    "Odgledano", // ○ / ✓ ikona pokazuje stanje (puni natpis se ne bi uklopio uz tri dugmeta)
                    {
                        scope.launch {
                            api.watched("m:${mv.id}", !mv.watched)
                            m = mv.copy(watched = !mv.watched, positionMs = 0)
                        }
                    },
                    icon = if (mv.watched) Icons.Outlined.CheckCircle else Icons.Outlined.RadioButtonUnchecked,
                    compact = true,
                )
                TvButton("Ispravi prepoznavanje", { nav.push(Route.Fix("movie", mv.id, mv.title, mv.year, mv.fileName.ifBlank { null })) },
                    icon = Icons.Outlined.Edit, compact = true)
                TvButton("Obriši", { askDelete = true }, icon = Icons.Outlined.DeleteOutline, compact = true, tint = K.err)
                TvButton(
                    "Omiljeno",
                    {
                        scope.launch {
                            api.favorite("m:${mv.id}", !mv.favorite)
                            m = mv.copy(favorite = !mv.favorite)
                            DtoCache.movies[mv.id] = m!!
                        }
                    },
                    icon = if (mv.favorite) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                    compact = true,
                    tint = if (mv.favorite) K.err else null,
                )
            }
            Spacer(Modifier.height(14.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Subtitles, null, Modifier.size(16.dp), tint = if (mv.subtitles.isEmpty()) K.faint else K.ok)
                Spacer(Modifier.width(8.dp))
                Text(
                    if (mv.subtitles.isEmpty()) "Bez spoljnih titlova" else "Titlovi: " + mv.subtitles.joinToString(", ") { it.label },
                    color = K.faint, fontSize = 13.sp
                )
            }
        }
        PeopleRow(api, mv.people, nav)
        }
    }
}

/** Red glumaca/režisera — krugovi sa slikom; klik → ekran osobe. */
@Composable
fun PeopleRow(api: Api, people: List<kb.core.PersonRefDto>, nav: Nav, title: String = "Glumci i ekipa") {
    if (people.isEmpty()) return
    Spacer(Modifier.height(30.dp))
    Text(title, color = K.text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 56.dp))
    LazyRow(contentPadding = PaddingValues(horizontal = 56.dp, vertical = 14.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        itemsIndexed(people, key = { _, p -> "${p.id}:${p.job}" }) { _, p -> PersonChip(api, p) { nav.push(Route.Person(p.id)) } }
    }
}

@Composable
fun PersonChip(api: Api, p: kb.core.PersonRefDto, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Column(Modifier.width(104.dp).onFocusChanged { focused = it.hasFocus }, horizontalAlignment = Alignment.CenterHorizontally) {
        FocusBox(onClick, Modifier.size(84.dp), shape = CircleShape, focusedScale = 1.1f) {
            Box(Modifier.fillMaxSize().background(K.surfaceHi), contentAlignment = Alignment.Center) {
                Text(p.name.split(' ').mapNotNull { it.firstOrNull()?.toString() }.take(2).joinToString(""), color = K.faint, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                RemoteImage(api.url(p.image), Modifier.fillMaxSize())
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(p.name, color = if (focused) K.text else K.dim, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        p.role?.let { r ->
            val role = r.replace(Regex("^(Self|Himself|Herself)\\b"), "Lično")
                .replace("(archive footage)", "(arhivski snimak)").replace("(voice)", "(glas)")
            Text(role, color = K.faint, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun InfoLine(label: String, value: String) {
    Row(Modifier.padding(vertical = 2.dp)) {
        Text(label, color = K.faint, fontSize = 14.sp, modifier = Modifier.width(70.dp))
        Text(value, color = K.dim, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

// ======================================================================
// Serija
// ======================================================================

@Composable
fun ShowScreen(api: Api, id: Long, nav: Nav) {
    var sh by remember { mutableStateOf<ShowDto?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var season by rememberSaveable(id) { mutableStateOf<Int?>(null) }
    var focusedEp by remember { mutableStateOf<EpisodeDto?>(null) }
    val primary = remember { FocusRequester() }
    val scope = rememberCoroutineScope()

    LaunchedEffect(id, DtoCache.changed.intValue) {
        if (sh == null) sh = DtoCache.shows[id]
        val t0 = System.currentTimeMillis()
        runCatching { api.show(id) }
            .onSuccess { sh = it; DtoCache.shows[id] = it; kbLog("detalji serije: ${System.currentTimeMillis() - t0} ms") }
            .onFailure { if (sh == null) error = "Serija nije dostupna" }
    }
    val s = sh ?: return LoadingOrError(error) { nav.pop() }
    var askDelete by remember { mutableStateOf(false) }
    if (askDelete) DeleteDialog(api, "show", s.id, s.title, { askDelete = false }) {
        DtoCache.shows.remove(s.id); DtoCache.cards.remove("show:${s.id}"); DtoCache.changed.intValue++; nav.pop()
    }
    val next = s.nextUp
    val current = season ?: next?.season ?: s.seasons.firstOrNull { it.number > 0 }?.number ?: s.seasons.firstOrNull()?.number
    val eps = s.seasons.firstOrNull { it.number == current }?.episodes ?: emptyList()
    LaunchedEffect(s.id) { delay(60); runCatching { primary.requestFocus() } }

    Box(Modifier.fillMaxSize()) {
        DetailBackdrop(api.url(s.backdrop))
        val pageScroll = rememberScrollState()
        Column(Modifier.fillMaxSize().verticalScroll(pageScroll).padding(top = 44.dp, bottom = 30.dp)) {
            Column(Modifier.fillMaxWidth(0.6f).padding(start = 56.dp)) {
                TitleText(s.title, 36, 42, pageScroll)
                Spacer(Modifier.height(12.dp))
                MetaRow(
                    imdb = s.imdb,
                    rating = s.rating,
                    parts =
                    listOfNotNull(
                        s.year?.toString(),
                        plural(s.seasons.count { it.number > 0 }.coerceAtLeast(1), "sezona", "sezone", "sezona"),
                    ),
                    genres = s.genres,
                )
                Spacer(Modifier.height(14.dp))
                val ep = focusedEp
                if (ep != null) {
                    Text("S${ep.season} · E${ep.episode}  ${ep.title ?: ""}", color = K.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    Spacer(Modifier.height(6.dp))
                    // opis epizode se mijenja sa svakom sličicom u fokusu — uvijek iste visine (3 reda), da red epizoda ne skače
                    Overview(ep.overview ?: s.overview ?: "", "${s.title} · S${ep.season} E${ep.episode}" + (ep.title?.let { " · $it" } ?: ""), 3, 15, 22, page = pageScroll, minLines = 3)
                } else {
                    Overview(s.overview ?: "Nema opisa.", s.title, 4, page = pageScroll)
                }
                Spacer(Modifier.height(22.dp))
                Row(Modifier.topOnFocus(pageScroll).wrapContentWidth(Alignment.Start, unbounded = true), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (next != null) {
                        val label = (if (next.positionMs > 0) "Nastavi" else "Pusti") + " S${next.season} · E${next.episode}"
                        TvButton(label, { nav.push(Route.Play("episode", next.id)) }, Modifier.focusRequester(primary), Icons.Outlined.PlayArrow, primary = true,
                            onFocus = { focusedEp = next })
                    } else if (eps.isNotEmpty()) {
                        TvButton("Pusti ponovo od početka", { nav.push(Route.Play("episode", s.seasons.first().episodes.first().id, true)) },
                            Modifier.focusRequester(primary), Icons.Outlined.Replay, primary = true)
                    }
                    TvButton("Ispravi prepoznavanje", { nav.push(Route.Fix("show", s.id, s.title, s.year, null)) },
                        icon = Icons.Outlined.Edit, compact = true)
                    TvButton("Obriši", { askDelete = true }, icon = Icons.Outlined.DeleteOutline, compact = true, tint = K.err)
                    TvButton(
                        "Omiljeno",
                        {
                            scope.launch {
                                api.favorite("s:${s.id}", !s.favorite)
                                sh = s.copy(favorite = !s.favorite)
                                DtoCache.shows[s.id] = sh!!
                            }
                        },
                        icon = if (s.favorite) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                        compact = true,
                        tint = if (s.favorite) K.err else null,
                    )
                }
            }
            Spacer(Modifier.height(26.dp))
            if (s.seasons.size > 1) {
                LazyRow(contentPadding = PaddingValues(horizontal = 56.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    itemsIndexed(s.seasons, key = { _, x -> x.number }) { _, x ->
                        val sel = x.number == current
                        FocusBox({ season = x.number }, shape = CircleShape, focusedScale = 1.06f, borderWidth = 0.dp, onFocus = { season = x.number }) { f ->
                            Text(
                                x.name,
                                Modifier.background(if (f) K.text else if (sel) Color(0x40FFFFFF) else Color(0x18FFFFFF)).padding(horizontal = 16.dp, vertical = 7.dp),
                                color = if (f) K.onAccent else if (sel) K.text else K.dim, fontSize = 14.sp, fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
                Spacer(Modifier.height(6.dp))
            }
            val rowState = rememberLazyListState()
            LaunchedEffect(current) {
                val idx = eps.indexOfFirst { it.id == next?.id }
                if (idx > 0) rowState.scrollToItem((idx - 1).coerceAtLeast(0)) else rowState.scrollToItem(0)
            }
            LazyRow(
                state = rowState,
                contentPadding = PaddingValues(horizontal = 56.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(18.dp)
            ) {
                itemsIndexed(eps, key = { _, e -> e.id }) { _, e ->
                    EpisodeCard(api, e, onFocus = { focusedEp = e }) { nav.push(Route.Play("episode", e.id)) }
                }
            }
            PeopleRow(api, s.people, nav)
        }
    }
}

@Composable
private fun EpisodeCard(api: Api, e: EpisodeDto, onFocus: () -> Unit, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Column(Modifier.width(220.dp).onFocusChanged { focused = it.hasFocus }) {
        FocusBox(onClick, Modifier.fillMaxWidth().aspectRatio(16f / 9f), onFocus = onFocus) {
            Box(Modifier.fillMaxSize().background(K.surfaceHi)) {
                Text("E${e.episode}", Modifier.align(Alignment.Center), color = K.faint, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                RemoteImage(api.url(e.still), Modifier.fillMaxSize())
                if (e.watched) Box(
                    Modifier.align(Alignment.TopEnd).padding(6.dp).size(22.dp).clip(CircleShape).background(Color(0xCC0D0F14)),
                    contentAlignment = Alignment.Center
                ) { Icon(Icons.Outlined.Check, null, Modifier.size(14.dp), tint = K.ok) }
                if (e.positionMs > 0 && e.durationMs > 0) ProgressBar(e.positionMs.toFloat() / e.durationMs, Modifier.align(Alignment.BottomCenter))
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            "${e.episode}. ${e.title ?: "Epizoda ${e.episode}"}", color = if (focused) K.text else K.dim, fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis
        )
        Text(listOfNotNull(e.runtime?.let { fmtRuntime(it) }, e.airDate?.take(4)).joinToString(" · "), color = K.faint, fontSize = 12.sp)
    }
}


/** Potvrda brisanja: fokus počinje na „Otkaži" (da OK slučajno ne obriše). */
@Composable
internal fun DeleteDialog(api: Api, type: String, id: Long, title: String, onDismiss: () -> Unit, onDeleted: () -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val server = remember { com.kucnibioskop.tv.Prefs(ctx).serverName ?: "server" }
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf<String?>(null) }
    val cancel = remember { FocusRequester() }
    androidx.compose.ui.window.Dialog(onDismissRequest = { if (!busy) onDismiss() }) {
        Column(
            Modifier.width(560.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(18.dp)).background(K.surface).padding(28.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.DeleteOutline, null, Modifier.size(28.dp), tint = K.err)
                Spacer(Modifier.width(12.dp))
                Text("Obrisati „$title”?", color = K.text, fontSize = 22.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.height(12.dp))
            Text(
                (if (type == "show") "Brišu se sve epizode serije" else "Briše se film") +
                    " (i titlovi) sa servera „$server”. Na telefonu/tabletu trajno, na računaru u Kantu za otpatke.",
                color = K.dim, fontSize = 15.sp, lineHeight = 21.sp
            )
            err?.let { Spacer(Modifier.height(12.dp)); Text(it, color = K.err, fontSize = 15.sp) }
            Spacer(Modifier.height(24.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                TvButton("Otkaži", { if (!busy) onDismiss() }, Modifier.focusRequester(cancel))
                TvButton(if (busy) "Brišem…" else "Obriši", {
                    if (busy) return@TvButton
                    busy = true; err = null
                    scope.launch {
                        val e = api.delete(type, id)
                        busy = false
                        if (e == null) { onDismiss(); onDeleted() } else err = e
                    }
                }, icon = Icons.Outlined.DeleteOutline, tint = K.err)
            }
        }
    }
    LaunchedEffect(Unit) { delay(80); runCatching { cancel.requestFocus() } }
}


// ======================================================================
// Naslov van biblioteke (iz filmografije) — samo podaci sa TMDB-a
// ======================================================================

@Composable
fun TmdbInfoScreen(api: Api, r: Route.TmdbInfo, nav: Nav) {
    var d by remember { mutableStateOf<kb.core.TmdbInfoDto?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val back = remember { FocusRequester() }
    LaunchedEffect(r) {
        runCatching { api.tmdbInfo(r.type, r.id) }.onSuccess { d = it }.onFailure { error = "Podaci nisu dostupni: ${r.title}" }
    }
    val t = d ?: return LoadingOrError(error) { nav.pop() }
    LaunchedEffect(t.tmdbId) { delay(60); runCatching { back.requestFocus() } }
    Box(Modifier.fillMaxSize()) {
        DetailBackdrop(t.backdrop)
        val pageScroll = rememberScrollState()
        Column(Modifier.fillMaxSize().verticalScroll(pageScroll).padding(top = 48.dp, bottom = 40.dp)) {
            Column(Modifier.fillMaxWidth(0.58f).padding(start = 56.dp)) {
                TitleText(t.title, 38, 44, pageScroll)
                if (t.originalTitle != null && t.originalTitle != t.title) Text(t.originalTitle!!, color = K.faint, fontSize = 15.sp, maxLines = 1)
                Spacer(Modifier.height(14.dp))
                MetaRow(imdb = t.imdb, rating = t.rating, parts = listOfNotNull(
                    t.year?.toString(),
                    t.runtime?.let { fmtRuntime(it) },
                    t.seasons?.let { "$it " + if (it == 1) "sezona" else if (it in 2..4) "sezone" else "sezona" },
                ), genres = t.genres)
                if (!t.tagline.isNullOrBlank()) {
                    Spacer(Modifier.height(16.dp))
                    Text(t.tagline!!, color = K.text.copy(alpha = 0.8f), fontSize = 16.sp, fontStyle = FontStyle.Italic)
                }
                Spacer(Modifier.height(14.dp))
                Overview(t.overview ?: "Nema opisa.", t.title, 6, page = pageScroll)
                Spacer(Modifier.height(22.dp))
                Row(Modifier.topOnFocus(pageScroll), verticalAlignment = Alignment.CenterVertically) {
                    TvButton("Nazad", { nav.pop() }, Modifier.focusRequester(back), Icons.Outlined.ArrowBack)
                    Spacer(Modifier.width(16.dp))
                    Icon(Icons.Outlined.Info, null, Modifier.size(16.dp), tint = K.faint)
                    Spacer(Modifier.width(8.dp))
                    Text("Nije u tvojoj biblioteci", color = K.faint, fontSize = 14.sp)
                }
            }
            PeopleRow(api, t.people, nav)
        }
    }
}
