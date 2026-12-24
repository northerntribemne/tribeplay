package com.kucnibioskop.tv.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import com.kucnibioskop.tv.Api
import com.kucnibioskop.tv.Discovery
import com.kucnibioskop.tv.Prefs
import com.kucnibioskop.tv.R
import kb.core.CardDto
import kb.core.HomeDto
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Stanje glavnog ekrana — živi iznad ekrana da bi se pri povratku vratio fokus i pozicija. */
class MainState {
    var tab by mutableIntStateOf(0)
    var home by mutableStateOf<HomeDto?>(null)
    var movies by mutableStateOf<List<CardDto>?>(null)
    var shows by mutableStateOf<List<CardDto>?>(null)
    var hero by mutableStateOf<CardDto?>(null)
    var pendingHero by mutableStateOf<CardDto?>(null)
    /** Mreža preko cijelog ekrana: traka i opis se sklone kad je fokus ispod prvog reda. */
    var collapsed by mutableStateOf(false)
    /** Filteri po kartici (1 = Filmovi, 2 = Serije). */
    val filters = mutableStateMapOf<Int, GridFilter>()
    var restoreKey: String? = null
    var query by mutableStateOf("")
    var results by mutableStateOf<List<CardDto>>(emptyList())
    var error by mutableStateOf<String?>(null)
    val column = LazyListState()
    val rows = HashMap<String, LazyListState>()
    val gridMovies = LazyGridState()
    val gridShows = LazyGridState()
    val gridSearch = LazyGridState()

    fun row(k: String) = rows.getOrPut(k) { LazyListState() }

    fun reset() {
        tab = 0; home = null; movies = null; shows = null; hero = null; restoreKey = null; error = null
        rows.clear()
    }
}

private val TABS = listOf("Početna", "Filmovi", "Serije", "Pretraga")

@Composable
fun MainScreen(api: Api, nav: Nav, s: MainState, prefs: Prefs, onServerMoved: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    var loading by remember { mutableStateOf(false) }
    val restore = remember { FocusRequester() }
    val first = remember { FocusRequester() }

    fun load() {
        loading = true
        scope.launch {
            val r = runCatching {
                s.home = api.home()
                // omiljeni glumci: uskladi TV i ovaj server (isti spisak na svakom serveru)
                if (runCatching { com.kucnibioskop.tv.FavSync.sync(api, prefs, s.home!!) }.getOrDefault(false)) s.home = api.home()
                if (s.tab == 1 || s.movies != null) s.movies = api.movies()
                if (s.tab == 2 || s.shows != null) s.shows = api.shows()
            }
            if (r.isFailure) {
                // server je možda dobio novu IP adresu — potraži ga po imenu
                val again = Discovery.scan(2000).firstOrNull { it.name == prefs.serverName } ?: Discovery.scan(1).firstOrNull()
                if (again != null && again.url != api.base) {
                    onServerMoved(again.url); loading = false; return@launch
                }
                s.error = "Server „${prefs.serverName ?: api.base}” nije dostupan."
            } else s.error = null
            loading = false
        }
    }

    // „Nazad" sa Filmova/Serija/Pretrage vraća na Početnu; tek sa Početne izlazi iz aplikacije
    androidx.activity.compose.BackHandler(enabled = s.tab != 0) {
        s.tab = 0
        s.restoreKey = null
    }

    LaunchedEffect(api, com.kucnibioskop.tv.DtoCache.changed.intValue) { load() }
    // pozadina se mijenja tek kad se fokus smiri (velika slika na svaki pomak = trzanje)
    LaunchedEffect(s.pendingHero) { val p = s.pendingHero ?: return@LaunchedEffect; delay(300); s.hero = p }
    LaunchedEffect(s.tab) {
        s.collapsed = false
        when (s.tab) {
            1 -> if (s.movies == null) s.movies = runCatching { api.movies() }.getOrNull()
            2 -> if (s.shows == null) s.shows = runCatching { api.shows() }.getOrNull()
        }
    }
    // vrati fokus na posljednju karticu (ili prvu) — samo pri ulasku na ekran / prvom učitavanju,
    // NE kad se pri promjeni kartice učita lista (to bi otelo fokus sa trake kartica)
    LaunchedEffect(s.home != null) {
        delay(80)
        if (runCatching { restore.requestFocus() }.isFailure) runCatching { first.requestFocus() }
    }

    fun open(c: CardDto, key: String) {
        s.restoreKey = key
        com.kucnibioskop.tv.DtoCache.cards["${c.type}:${c.id}"] = c
        when (c.type) {
            "movie" -> nav.push(Route.Movie(c.id))
            "show" -> nav.push(Route.Show(c.id))
            "episode" -> nav.push(Route.Play("episode", c.id))
        }
    }

    Box(Modifier.fillMaxSize()) {
        Backdrop(api.url(s.hero?.backdrop))
        Column(Modifier.fillMaxSize()) {
            // traka je JEDNA, uvijek na istom mjestu (lebdi iznad sadržaja, crta se ispod) —
            // da fokus ne nestane pri promjeni kartice; sadržaj ostavlja prostor za nju
            val topNav: @Composable () -> Unit = { Spacer(Modifier.height(NAV_H)) }
            if (s.tab !in 1..2) topNav()
            val err = s.error
            if (err != null && s.home == null) {
                ErrorState(err, onRetry = { load() }, onChange = { nav.push(Route.Connect) }, first)
                return@Column
            }
            when (s.tab) {
                0 -> {
                    val h = s.home
                    if (h == null) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Loading("Učitavam…") }
                    else HomeContent(api, s, h, restore, first, ::open) { pid -> nav.push(Route.Person(pid)) }
                }
                1 -> GridContent(api, s, 1, s.movies, s.gridMovies, "g1", restore, first, "Nema filmova", topNav, ::open)
                2 -> GridContent(api, s, 2, s.shows, s.gridShows, "g2", restore, first, "Nema serija", topNav, ::open)
                3 -> SearchContent(api, s, restore, first, ::open)
            }
        }
        androidx.compose.animation.AnimatedVisibility(!(s.collapsed && s.tab in 1..2), enter = fadeIn(), exit = fadeOut()) {
            Box(Modifier.fillMaxWidth().height(NAV_H)) {
                TopNav(s, prefs.serverName ?: "Server", onServer = { nav.push(Route.Connect) })
            }
        }
    }
}

private val NAV_H = 68.dp

/** Šta radi dugi pritisak OK na plakatu (glavni ekran: ponudi brisanje). */
val LocalLongPress = androidx.compose.runtime.compositionLocalOf<((CardDto) -> Unit)?> { null }

// ---------------------------------------------------------------------------

@Composable
private fun Backdrop(url: String?) {
    Box(Modifier.fillMaxSize()) {
        AnimatedContent(url, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "bd", modifier = Modifier.align(Alignment.TopEnd)) { u ->
            Box(Modifier.fillMaxWidth(0.74f).aspectRatio(16f / 9f)) {
                RemoteImage(u, Modifier.fillMaxSize())
            }
        }
        Box(
            Modifier.fillMaxSize().background(
                Brush.horizontalGradient(0f to K.bg, 0.30f to K.bg.copy(alpha = 0.92f), 0.62f to K.bg.copy(alpha = 0.35f), 1f to Color.Transparent)
            )
        )
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(0f to K.bg.copy(alpha = 0.75f), 0.16f to Color.Transparent, 0.38f to K.bg.copy(alpha = 0.25f), 0.62f to K.bg.copy(alpha = 0.92f), 0.75f to K.bg)
            )
        )
    }
}

@Composable
private fun TopNav(s: MainState, serverName: String, onServer: () -> Unit) {
    // Kartica se mijenja fokusom SAMO kad se krećeš lijevo/desno unutar trake.
    // Kad fokus uđe u traku spolja (odozdo, ili jer je nestao element u fokusu) → ide na trenutno izabranu karticu.
    val tabReqs = remember { List(TABS.size) { FocusRequester() } }
    // vrijeme posljednjeg ◀/▶ unutar trake — samo tada (≤ 400 ms) fokus mijenja karticu
    val lastSideKey = remember { longArrayOf(0L) }
    Row(
        Modifier.fillMaxWidth().padding(start = 48.dp, end = 48.dp, top = 22.dp, bottom = 4.dp)
            .onPreviewKeyEvent {
                if (it.type == androidx.compose.ui.input.key.KeyEventType.KeyDown &&
                    (it.key == androidx.compose.ui.input.key.Key.DirectionLeft || it.key == androidx.compose.ui.input.key.Key.DirectionRight)
                ) lastSideKey[0] = System.currentTimeMillis()
                false
            },
        verticalAlignment = Alignment.CenterVertically
    ) {
        Image(painterResource(R.mipmap.ic_launcher), null, Modifier.size(30.dp))
        Spacer(Modifier.width(28.dp))
        TABS.forEachIndexed { i, t ->
            val sel = s.tab == i
            FocusBox({ s.tab = i }, Modifier.focusRequester(tabReqs[i]), shape = CircleShape, focusedScale = 1.05f, borderWidth = 0.dp, onFocus = {
                when {
                    System.currentTimeMillis() - lastSideKey[0] < 400 -> s.tab = i
                    i != s.tab -> runCatching { tabReqs[s.tab].requestFocus() } // ušao spolja → na izabranu karticu
                }
            }) { focused ->
                Row(
                    Modifier.background(if (focused) K.text else Color.Transparent).padding(horizontal = 16.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (i == 3) {
                        Icon(Icons.Outlined.Search, null, Modifier.size(17.dp), tint = if (focused) K.onAccent else if (sel) K.text else K.faint)
                        Spacer(Modifier.width(6.dp))
                    }
                    Text(
                        t, fontSize = 16.sp, fontWeight = if (sel || focused) FontWeight.SemiBold else FontWeight.Normal,
                        color = when { focused -> K.onAccent; sel -> K.text; else -> K.faint }
                    )
                }
            }
            if (sel) Box(Modifier.offset(x = (-8).dp, y = 14.dp).size(5.dp).clip(CircleShape).background(K.accent))
            Spacer(Modifier.width(4.dp))
        }
        Spacer(Modifier.weight(1f))
        FocusBox(onServer, shape = CircleShape, focusedScale = 1.05f, borderWidth = 0.dp) { focused ->
            Row(
                Modifier.background(if (focused) K.text else Color(0xB3171B24)).padding(horizontal = 14.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(Modifier.size(7.dp).clip(CircleShape).background(if (s.error == null) K.ok else K.err))
                Spacer(Modifier.width(8.dp))
                Text(serverName, fontSize = 13.sp, color = if (focused) K.onAccent else K.dim, maxLines = 1)
            }
        }
    }
}

@Composable
private fun HeroInfo(api: Api, c: CardDto?, height: androidx.compose.ui.unit.Dp, compact: Boolean = false) {
    // zaglavlje je fiksne visine: dug naslov u 2 reda → opis kraći, da ne pređe preko reda ispod
    var titleLines by remember(c?.title) { mutableIntStateOf(1) }
    Box(Modifier.fillMaxWidth().height(height).clipToBounds().padding(start = 48.dp, top = if (compact) 6.dp else 18.dp)) {
        if (c == null) return@Box
        Column(Modifier.fillMaxWidth(0.55f)) {
            Text(
                c.title, color = K.text, fontSize = if (compact) 24.sp else 34.sp, fontWeight = FontWeight.Bold,
                maxLines = if (compact) 1 else 2, overflow = TextOverflow.Ellipsis, lineHeight = if (compact) 28.sp else 39.sp,
                onTextLayout = { titleLines = it.lineCount },
            )
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                c.imdb?.let {
                    // IMDb ocjena (OMDb) — žuta pločica
                    Row(
                        Modifier.clip(androidx.compose.foundation.shape.RoundedCornerShape(4.dp)).background(Color(0xFFF5C518)).padding(horizontal = 5.dp, vertical = 1.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("IMDb", color = Color.Black, fontSize = 11.sp, fontWeight = FontWeight.Black)
                        Spacer(Modifier.width(4.dp))
                        Text(fmtRating(it), color = Color.Black, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    }
                    Spacer(Modifier.width(12.dp))
                }
                c.rating?.let {
                    Icon(Icons.Filled.Star, null, Modifier.size(15.dp), tint = K.accent)
                    Spacer(Modifier.width(4.dp))
                    Text(fmtRating(it), color = K.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.width(14.dp))
                }
                listOfNotNull(c.year?.toString(), c.subtitle).forEach {
                    Text(it, color = K.dim, fontSize = 14.sp)
                    Spacer(Modifier.width(14.dp))
                }
                if (c.watched) Chip("Odgledano", K.ok, K.ok.copy(alpha = 0.15f))
            }
            if (!compact && !c.overview.isNullOrBlank()) {
                Spacer(Modifier.height(12.dp))
                Text(c.overview!!, color = K.dim, fontSize = 15.sp, lineHeight = 22.sp, maxLines = if (titleLines > 1) 1 else 3, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun HomeContent(
    api: Api, s: MainState, h: HomeDto, restore: FocusRequester, first: FocusRequester,
    open: (CardDto, String) -> Unit, onPerson: (Int) -> Unit,
) {
    if (s.hero == null) s.hero = h.continueWatching.firstOrNull() ?: h.recentMovies.firstOrNull() ?: h.recentShows.firstOrNull()
    val rows = buildList {
        if (h.continueWatching.isNotEmpty()) add(Triple("cw", "Nastavi gledanje", h.continueWatching))
        val extra = h.sections
        if (extra.isEmpty()) {   // stariji server bez dodatnih redova
            if (h.favorites.isNotEmpty()) add(Triple("fav", "Moji omiljeni", h.favorites))
            if (h.recentMovies.isNotEmpty()) add(Triple("rm", "Nedavno dodati filmovi", h.recentMovies))
            if (h.recentShows.isNotEmpty()) add(Triple("rs", "Serije", h.recentShows))
        } else {
            extra.firstOrNull { it.key == "new" }?.let { add(Triple(it.key, it.title, it.items)) }
            if (h.favorites.isNotEmpty()) add(Triple("fav", "Moji omiljeni", h.favorites))
            extra.filter { it.key != "new" }.forEach { add(Triple(it.key, it.title, it.items)) }
        }
    }
    Column(Modifier.fillMaxSize()) {
        HeroInfo(api, s.hero, 196.dp)
        if (rows.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("Biblioteka je prazna — dodaj foldere u aplikaciji na računaru.", color = K.dim, fontSize = 16.sp)
            }
            return
        }
        val horizontal = androidx.compose.foundation.gestures.LocalBringIntoViewSpec.current
        PivotScroll(0.11f) { // dovoljno da naslov reda („Nastavi gledanje"…) ostane vidljiv iznad kartica
        LazyColumn(state = s.column, contentPadding = PaddingValues(bottom = 300.dp)) {
            itemsIndexed(rows, key = { _, r -> r.first }) { ri, (rk, title, items) ->
                Column {
                    Text(title, color = K.text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 48.dp, top = 6.dp))
                    CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides horizontal) {
                    LazyRow(
                        state = s.row(rk),
                        contentPadding = PaddingValues(horizontal = 48.dp, vertical = 14.dp),
                        horizontalArrangement = Arrangement.spacedBy(18.dp),
                    ) {
                        itemsIndexed(items, key = { _, c -> c.type + c.id }) { i, c ->
                            val key = "$rk:${c.type}${c.id}"
                            val mod = when {
                                key == s.restoreKey -> Modifier.focusRequester(restore)
                                ri == 0 && i == 0 -> Modifier.focusRequester(first)
                                else -> Modifier
                            }
                            if (rk == "cw") WideCard(api, c, mod, onFocus = { s.pendingHero = c }) { open(c, key) }
                            else PosterCard(api, c, mod, onFocus = { s.pendingHero = c }) { open(c, key) }
                        }
                    }
                    }
                }
            }
            if (h.favoritePeople.isNotEmpty()) item(key = "favp") {
                Column {
                    Text("Omiljene osobe", color = K.text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 48.dp, top = 6.dp))
                    CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides horizontal) {
                        LazyRow(contentPadding = PaddingValues(horizontal = 48.dp, vertical = 14.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            itemsIndexed(h.favoritePeople, key = { _, p -> p.id }) { _, p -> PersonChip(api, p) { onPerson(p.id) } }
                        }
                    }
                }
            }
        }
        }
    }
}

/** Element u fokusu se poravna na vrh kontejnera (ispod [pad]); ako je već tamo — nema pomjeranja. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun TopAlignScroll(pad: androidx.compose.ui.unit.Dp, content: @Composable () -> Unit) {
    val padPx = with(androidx.compose.ui.platform.LocalDensity.current) { pad.toPx() }
    val spec = remember(padPx) {
        object : androidx.compose.foundation.gestures.BringIntoViewSpec {
            override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
                val d = offset - padPx
                return if (kotlin.math.abs(d) < 2f) 0f else d
            }
        }
    }
    CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides spec, content = content)
}

/**
 * Fiksna pozicija fokusa pri vertikalnom skrolovanju (kao Google TV / Netflix):
 * fokusirani red uvijek stoji na [pivot] dijelu visine — lista klizi, ne „skače".
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun PivotScroll(pivot: Float, content: @Composable () -> Unit) {
    val spec = remember(pivot) {
        object : androidx.compose.foundation.gestures.BringIntoViewSpec {
            override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float =
                offset - containerSize * pivot
        }
    }
    CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides spec, content = content)
}

@Composable
fun PosterCard(api: Api, c: CardDto, modifier: Modifier = Modifier, width: androidx.compose.ui.unit.Dp = 124.dp, onFocus: () -> Unit, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val lp = LocalLongPress.current
    Column(modifier.width(width).onFocusChanged { focused = it.hasFocus }) {
        FocusBox(onClick, Modifier.fillMaxWidth().aspectRatio(2f / 3f), onFocus = onFocus, onLongClick = lp?.let { f -> { f(c) } }) {
            Box(Modifier.fillMaxSize().background(K.surface)) {
                PosterFallback(c.title, Modifier.fillMaxSize())
                RemoteImage(api.url(c.poster), Modifier.fillMaxSize())
                if (c.watched) Box(
                    Modifier.align(Alignment.TopEnd).padding(6.dp).size(22.dp).clip(CircleShape).background(Color(0xCC0D0F14)),
                    contentAlignment = Alignment.Center
                ) { Icon(Icons.Outlined.Check, null, Modifier.size(14.dp), tint = K.ok) }
                c.progress?.let { ProgressBar(it, Modifier.align(Alignment.BottomCenter)) }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            c.title, color = if (focused) K.text else K.faint, fontSize = 13.sp,
            fontWeight = if (focused) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun WideCard(api: Api, c: CardDto, modifier: Modifier, onFocus: () -> Unit, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Column(modifier.width(240.dp).onFocusChanged { focused = it.hasFocus }) {
        FocusBox(onClick, Modifier.fillMaxWidth().aspectRatio(16f / 9f), onFocus = onFocus) {
            Box(Modifier.fillMaxSize().background(K.surface)) {
                PosterFallback(c.title, Modifier.fillMaxSize())
                RemoteImage(api.url(c.backdrop ?: c.poster), Modifier.fillMaxSize())
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.5f to Color.Transparent, 1f to Color(0xCC000000))))
                Row(Modifier.align(Alignment.BottomStart).padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(26.dp).clip(CircleShape).background(if (focused) K.accent else Color(0x99000000)), contentAlignment = Alignment.Center) {
                        Icon(Icons.Outlined.PlayArrow, null, Modifier.size(18.dp), tint = if (focused) K.onAccent else K.text)
                    }
                }
                c.progress?.let { ProgressBar(it, Modifier.align(Alignment.BottomCenter)) }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(c.title, color = if (focused) K.text else K.dim, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        c.subtitle?.let { Text(it, color = K.faint, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
    }
}

private const val GRID_COLS = 6
private val GRID_HEADER = 156.dp // traka + kratki opis (lebde iznad mreže)

/**
 * Mreža plakata. Gore/dolje upravljamo sami: lista se glatko pomjeri za tačno jedan red,
 * pa se tek onda prebaci fokus — nema dvostrukog skoka (dovuci-pa-podigni) i mreža nikad ne mijenja visinu.
 */
@Composable
private fun GridContent(
    api: Api, s: MainState, tab: Int, all: List<CardDto>?, state: LazyGridState, prefix: String,
    restore: FocusRequester, first: FocusRequester, emptyText: String,
    topNav: @Composable () -> Unit, open: (CardDto, String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val density = androidx.compose.ui.platform.LocalDensity.current
    val f = s.filters[tab] ?: GridFilter()
    val list = remember(all, f) { all?.let { applyFilter(it, f) } }
    var panel by remember { mutableStateOf<String?>(null) }
    val chipReq = remember { FocusRequester() }
    var focused by remember { mutableIntStateOf(0) }

    fun setFilter(nf: GridFilter) {
        s.filters[tab] = nf
        s.collapsed = false
        focused = 0
        // fokus u mrežu PRIJE zatvaranja panela (inače fokus nestane sa ekrana)
        scope.launch {
            state.scrollToItem(0); delay(80)
            if (runCatching { first.requestFocus() }.isFailure) runCatching { chipReq.requestFocus() }
            panel = null
        }
    }

    if (list == null || all == null) {
        Column(Modifier.fillMaxSize()) {
            topNav()
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Loading("Učitavam…") }
        }
        return
    }
    Box(Modifier.fillMaxSize()) {
        if (all.isEmpty()) {
            Column(Modifier.fillMaxSize()) {
                topNav()
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text(emptyText, color = K.dim, fontSize = 16.sp) }
            }
            return@Box
        }
        // zaglavlje (traka + opis + filteri) gore, mreža ispod — bez preklapanja i pretapanja
        Column(Modifier.fillMaxSize()) {
            topNav()
            Box(Modifier.fillMaxWidth().height(GRID_HEADER - NAV_H)) {
                HeroInfo(api, s.hero?.takeIf { h -> list.any { it.type == h.type && it.id == h.id } } ?: list.firstOrNull(), 84.dp, compact = true)
                Box(Modifier.align(Alignment.TopEnd).padding(end = 48.dp, top = 12.dp).focusRequester(chipReq)) {
                    FilterChips(f, list.size, all.size, onOpen = { panel = it }, onFav = { setFilter(f.copy(favOnly = !f.favOnly)) })
                }
            }
        if (list.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("Ništa ne odgovara izabranim filterima", color = K.dim, fontSize = 16.sp)
            }
        }
        // Android TV podrazumijevano dovlači fokusiranu karticu na ~30 % visine pri SVAKOM pomaku fokusa
        // (i lijevo/desno) → red se trese. Ovdje: red u fokusu je uvijek na vrhu mreže, isto kao gore/dolje.
        TopAlignScroll(14.dp) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(GRID_COLS),
            state = state,
            contentPadding = PaddingValues(start = 48.dp, end = 48.dp, top = 14.dp, bottom = 600.dp),
            horizontalArrangement = Arrangement.spacedBy(22.dp),
            verticalArrangement = Arrangement.spacedBy(22.dp),
            // gore/dolje: obična navigacija fokusa; TopAlignScroll glatko postavi red u fokusu na vrh
            modifier = Modifier.fillMaxSize(),
        ) {
            itemsIndexed(list, key = { _, c -> c.type + c.id }) { i, c ->
                val key = "$prefix:${c.type}${c.id}"
                var mod: Modifier = Modifier
                if (key == s.restoreKey) mod = mod.focusRequester(restore)
                if (i == 0) mod = mod.focusRequester(first)
                PosterCard(api, c, mod, onFocus = {
                    focused = i
                    s.pendingHero = c
                }) { open(c, key) }
            }
        }
        }
        }
        panel?.let { k ->
            FilterPanel(k, all, f, onPick = { setFilter(it) }, onClose = {
                scope.launch { runCatching { chipReq.requestFocus() }; panel = null }
            })
        }
    }
}

@Composable
private fun SearchContent(api: Api, s: MainState, restore: FocusRequester, first: FocusRequester, open: (CardDto, String) -> Unit) {
    val field = remember { FocusRequester() }
    val firstResult = remember { FocusRequester() }
    var ff by remember { mutableStateOf(false) }
    // iz polja za pretragu na rezultate (polje inače „guta" strelicu dolje)
    fun toResults(): Boolean {
        if (s.results.isEmpty()) return false
        return runCatching { firstResult.requestFocus() }.isSuccess
    }
    LaunchedEffect(s.query) {
        if (s.query.isBlank()) { s.results = emptyList(); return@LaunchedEffect }
        delay(350)
        s.results = runCatching { api.search(s.query) }.getOrDefault(emptyList())
    }
    Column(Modifier.fillMaxSize().padding(top = 18.dp)) {
        BasicTextField(
            value = s.query,
            onValueChange = { s.query = it },
            singleLine = true,
            textStyle = TextStyle(color = K.text, fontSize = 22.sp),
            cursorBrush = SolidColor(K.accent),
            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Search),
            keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSearch = { toResults() }),
            modifier = Modifier.padding(horizontal = 48.dp).width(520.dp).focusRequester(field).onFocusChanged { ff = it.isFocused }
                .onPreviewKeyEvent {
                    it.type == androidx.compose.ui.input.key.KeyEventType.KeyDown &&
                        it.key == androidx.compose.ui.input.key.Key.DirectionDown && toResults()
                },
            decorationBox = { inner ->
                Row(
                    Modifier.fillMaxWidth().clip(CircleShape).background(K.surface)
                        .border(2.dp, if (ff) K.accent else K.border, CircleShape).padding(horizontal = 20.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Outlined.Search, null, Modifier.size(24.dp), tint = K.faint)
                    Spacer(Modifier.width(12.dp))
                    Box(Modifier.weight(1f)) {
                        if (s.query.isEmpty()) Text("Naziv filma ili serije…", color = K.faint, fontSize = 22.sp)
                        inner()
                    }
                }
            }
        )
        Spacer(Modifier.height(10.dp))
        if (s.query.isNotBlank() && s.results.isEmpty()) {
            Text("Nema rezultata", color = K.faint, fontSize = 15.sp, modifier = Modifier.padding(start = 48.dp, top = 20.dp))
        }
        LazyVerticalGrid(
            columns = GridCells.Adaptive(124.dp),
            state = s.gridSearch,
            contentPadding = PaddingValues(start = 48.dp, end = 48.dp, top = 16.dp, bottom = 60.dp),
            horizontalArrangement = Arrangement.spacedBy(22.dp),
            verticalArrangement = Arrangement.spacedBy(22.dp),
        ) {
            itemsIndexed(s.results, key = { _, c -> c.type + c.id }) { i, c ->
                val key = "s:${c.type}${c.id}"
                val mod = when {
                    key == s.restoreKey -> Modifier.focusRequester(restore)
                    i == 0 -> Modifier.focusRequester(firstResult)
                    else -> Modifier
                }
                PosterCard(api, c, mod, onFocus = { s.pendingHero = c }) { open(c, key) }
            }
        }
    }
}

@Composable
private fun ErrorState(msg: String, onRetry: () -> Unit, onChange: () -> Unit, first: FocusRequester) {
    LaunchedEffect(Unit) { delay(100); runCatching { first.requestFocus() } }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(Icons.Outlined.CloudOff, null, Modifier.size(52.dp), tint = K.faint)
            Spacer(Modifier.height(16.dp))
            Text(msg, color = K.text, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
            Text("Upali Tribe Play na računaru (ili telefonu) pa pokušaj ponovo.", color = K.dim, fontSize = 15.sp)
            Spacer(Modifier.height(24.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                TvButton("Pokušaj ponovo", onRetry, Modifier.focusRequester(first), icon = Icons.Outlined.Refresh, primary = true)
                TvButton("Promijeni server", onChange, icon = Icons.Outlined.Dns)
            }
        }
    }
}
