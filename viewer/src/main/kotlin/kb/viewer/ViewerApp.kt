package kb.viewer

import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kb.core.*
import kb.player.PlayerApi
import kb.player.TribePlayer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Request

/** Paleta kao u Tribe Play aplikacijama: tamna „sala" sa jantarnim akcentom. */
object C {
    val bg = Color(0xFF0D0F14)
    val panel = Color(0xFF11141B)
    val surface = Color(0xFF171B24)
    val surfaceHi = Color(0xFF1E232E)
    val border = Color(0xFF252B37)
    val text = Color(0xFFECEFF4)
    val dim = Color(0xFFA3ABBA)
    val faint = Color(0xFF6B7385)
    val accent = Color(0xFFF4A940)
    val onAccent = Color(0xFF1C1307)
    val ok = Color(0xFF4CC38A)
    val warn = Color(0xFFE8B04A)
    val err = Color(0xFFE5655B)
}
val R8 = RoundedCornerShape(8.dp)
val R12 = RoundedCornerShape(12.dp)

sealed class Scr {
    object Servers : Scr()
    object Home : Scr()
    object Movies : Scr()
    object Shows : Scr()
    object Search : Scr()
    data class Movie(val id: Long) : Scr()
    data class Show(val id: Long) : Scr()
}

class VState {
    var api by mutableStateOf<PlayerApi?>(null)
    var serverName by mutableStateOf("")
    var screen by mutableStateOf<Scr>(Scr.Servers)
    val back = mutableStateListOf<Scr>()
    /** povećava se kad se plejer zatvori → liste se ponovo učitaju (napredak gledanja) */
    var refresh by mutableIntStateOf(0)
    var searchText by mutableStateOf("")

    fun go(s: Scr) { if (s != screen) { back.add(screen); screen = s } }
    fun tab(s: Scr) { back.clear(); screen = s }
    fun pop() { if (back.isNotEmpty()) screen = back.removeAt(back.lastIndex) }

    fun connect(f: Found) {
        api = PlayerApi(f.url); serverName = f.name
        ViewerPrefs.serverUrl = f.url; ViewerPrefs.serverName = f.name
        back.clear(); screen = Scr.Home
    }

    fun play(kind: String, id: Long, fromStart: Boolean = false) {
        val a = api ?: return
        TribePlayer.open(a.base, kind, id, fromStart) { refresh++ }
    }
}

// ---------------------------------------------------------------- slike
object Img {
    private val cache = object : LinkedHashMap<String, ImageBitmap>(64, 0.75f, true) {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<String, ImageBitmap>?) = size > 350
    }
    fun cached(url: String) = synchronized(cache) { cache[url] }
    suspend fun load(url: String): ImageBitmap? = cached(url) ?: withContext(Dispatchers.IO) {
        runCatching {
            PlayerApi.http.newCall(Request.Builder().url(url).build()).execute().use { r ->
                if (!r.isSuccessful) return@use null
                org.jetbrains.skia.Image.makeFromEncoded(r.body!!.bytes()).toComposeImageBitmap()
            }
        }.getOrNull()?.also { synchronized(cache) { cache[url] = it } }
    }
}

@Composable
fun NetImage(url: String?, modifier: Modifier, scale: ContentScale = ContentScale.Crop, placeholder: @Composable () -> Unit = {}) {
    val img by produceState(url?.let { Img.cached(it) }, url) { if (url != null && value == null) value = Img.load(url) }
    Box(modifier) {
        val i = img
        if (i != null) Image(i, null, Modifier.fillMaxSize(), contentScale = scale) else placeholder()
    }
}

// ---------------------------------------------------------------- aplikacija
@Composable
fun ViewerApp() {
    val st = remember { VState() }
    // posljednji server: ako je dostupan, odmah na početnu
    LaunchedEffect(Unit) {
        val url = ViewerPrefs.serverUrl ?: return@LaunchedEffect
        val ok = withContext(Dispatchers.IO) { runCatching { PlayerApi(url).info() }.getOrNull() }
        if (ok != null && st.screen == Scr.Servers) st.connect(Found(ok.name, url, ok.version))
    }
    MaterialTheme(colorScheme = darkColorScheme(primary = C.accent, onPrimary = C.onAccent, background = C.bg, surface = C.surface, onSurface = C.text)) {
        Column(
            Modifier.fillMaxSize().background(C.bg).onPreviewKeyEvent { e ->
                if (e.type == KeyEventType.KeyDown && (e.key == Key.Escape || (e.key == Key.DirectionLeft && e.isAltPressed)) && st.back.isNotEmpty()) { st.pop(); true } else false
            }
        ) {
            TopBar(st)
            Box(Modifier.weight(1f).fillMaxWidth()) {
                when (val s = st.screen) {
                    Scr.Servers -> ServersScreen(st)
                    Scr.Home -> HomeScreen(st)
                    Scr.Movies -> GridScreen(st, "movie")
                    Scr.Shows -> GridScreen(st, "show")
                    Scr.Search -> SearchScreen(st)
                    is Scr.Movie -> MovieScreen(st, s.id)
                    is Scr.Show -> ShowScreen(st, s.id)
                }
            }
        }
    }
}

@Composable
private fun TopBar(st: VState) {
    Row(
        Modifier.fillMaxWidth().background(C.panel).padding(horizontal = 18.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (st.back.isNotEmpty()) {
            IconPill(Icons.Outlined.ArrowBack, "Nazad") { st.pop() }
            Spacer(Modifier.width(12.dp))
        }
        Column {
            Text("Tribe Play Plejer", color = C.text, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            Text("verzija $VERSION", color = C.faint, fontSize = 11.sp)
        }
        Spacer(Modifier.width(28.dp))
        if (st.api != null) {
            Tab("Početna", Icons.Outlined.Home, st.screen == Scr.Home) { st.tab(Scr.Home) }
            Tab("Filmovi", Icons.Outlined.Movie, st.screen == Scr.Movies) { st.tab(Scr.Movies) }
            Tab("Serije", Icons.Outlined.Tv, st.screen == Scr.Shows) { st.tab(Scr.Shows) }
            Tab("Pretraga", Icons.Outlined.Search, st.screen == Scr.Search) { st.tab(Scr.Search) }
        }
        Spacer(Modifier.weight(1f))
        Tab(if (st.api != null) "Server: ${st.serverName}" else "Izaberi server", Icons.Outlined.Dns, st.screen == Scr.Servers) { st.tab(Scr.Servers) }
    }
}

@Composable
private fun Tab(label: String, icon: ImageVector, sel: Boolean, onClick: () -> Unit) {
    val src = remember { MutableInteractionSource() }
    val hov by src.collectIsHoveredAsState()
    Row(
        Modifier.padding(horizontal = 3.dp).clip(R8)
            .background(if (sel) C.accent.copy(alpha = 0.16f) else if (hov) C.surfaceHi else Color.Transparent)
            .hoverable(src).pointerHoverIcon(PointerIcon.Hand).clickable(src, null, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, Modifier.size(18.dp), tint = if (sel) C.accent else C.dim)
        Spacer(Modifier.width(7.dp))
        Text(label, color = if (sel) C.accent else C.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

@Composable
fun IconPill(icon: ImageVector, label: String, onClick: () -> Unit) {
    val src = remember { MutableInteractionSource() }
    val hov by src.collectIsHoveredAsState()
    Row(
        Modifier.clip(CircleShape).background(if (hov) C.surfaceHi else C.surface).hoverable(src)
            .pointerHoverIcon(PointerIcon.Hand).clickable(src, null, onClick = onClick).padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, Modifier.size(18.dp), tint = C.text)
        Spacer(Modifier.width(6.dp))
        Text(label, color = C.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
fun Btn(label: String, icon: ImageVector?, primary: Boolean = false, onClick: () -> Unit) {
    val src = remember { MutableInteractionSource() }
    val hov by src.collectIsHoveredAsState()
    val bg = if (primary) (if (hov) Color(0xFFFFC266) else C.accent) else (if (hov) C.surfaceHi else C.surface)
    Row(
        Modifier.clip(R8).background(bg).border(1.dp, if (primary) Color.Transparent else C.border, R8).hoverable(src)
            .pointerHoverIcon(PointerIcon.Hand).clickable(src, null, onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (icon != null) { Icon(icon, null, Modifier.size(18.dp), tint = if (primary) C.onAccent else C.text); Spacer(Modifier.width(8.dp)) }
        Text(label, color = if (primary) C.onAccent else C.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
fun Loading(msg: String = "Učitavam…") {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            CircularProgressIndicator(color = C.accent, strokeWidth = 3.dp, modifier = Modifier.size(38.dp))
            Spacer(Modifier.height(12.dp))
            Text(msg, color = C.dim, fontSize = 14.sp)
        }
    }
}

@Composable
fun ErrorNote(msg: String, onRetry: () -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(Icons.Outlined.CloudOff, null, Modifier.size(44.dp), tint = C.err)
            Spacer(Modifier.height(12.dp))
            Text(msg, color = C.text, fontSize = 15.sp)
            Spacer(Modifier.height(14.dp))
            Btn("Pokušaj ponovo", Icons.Outlined.Refresh, primary = true, onClick = onRetry)
        }
    }
}

/** Učitaj nešto sa servera (ponovo kad se promijeni ključ ili posle gledanja). */
@Composable
fun <T> rememberLoad(vararg keys: Any?, block: (PlayerApi) -> T): Triple<T?, String?, () -> Unit> {
    val st = LocalVState.current
    var data by remember(*keys) { mutableStateOf<T?>(null) }
    var err by remember(*keys) { mutableStateOf<String?>(null) }
    var n by remember { mutableIntStateOf(0) }
    LaunchedEffect(*keys, st.refresh, n) {
        val a = st.api ?: return@LaunchedEffect
        err = null
        withContext(Dispatchers.IO) { runCatching { block(a) } }
            .onSuccess { data = it }
            .onFailure { if (data == null) err = if ((it.message ?: "").contains("403")) "Server „${st.serverName}” još nije odobrio ovaj računar." else "Server nije dostupan." }
    }
    return Triple(data, err) { n++ }
}

val LocalVState = staticCompositionLocalOf { VState() }

// ---------------------------------------------------------------- serveri
@Composable
private fun ServersScreen(st: VState) {
    var list by remember { mutableStateOf<List<Found>?>(null) }
    var n by remember { mutableIntStateOf(0) }
    var manual by remember { mutableStateOf("") }
    var manualErr by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(n) { list = null; list = withContext(Dispatchers.IO) { Discovery.scan() } }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 48.dp, vertical = 32.dp)) {
        Text("Serveri u mreži", color = C.text, fontSize = 26.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(6.dp))
        Text("Tribe Play serveri u kućnoj mreži (računari i telefoni). Izaberi sa kog gledaš.", color = C.dim, fontSize = 14.sp)
        Spacer(Modifier.height(22.dp))
        val l = list
        if (l == null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(color = C.accent, strokeWidth = 3.dp, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(12.dp))
                Text("Tražim servere…", color = C.dim, fontSize = 15.sp)
            }
        } else if (l.isEmpty()) {
            Text("Nijedan server nije pronađen. Provjeri da je računar na istoj mreži kao server i da server radi.", color = C.warn, fontSize = 14.sp)
        }
        l?.forEach { f ->
            val cur = st.api?.base == f.url
            val src = remember { MutableInteractionSource() }
            val hov by src.collectIsHoveredAsState()
            Row(
                Modifier.padding(bottom = 10.dp).widthIn(max = 760.dp).fillMaxWidth().clip(R12)
                    .background(if (hov && !f.blocked) C.surfaceHi else C.surface)
                    .border(1.dp, if (cur) C.accent else C.border, R12)
                    .hoverable(src).then(if (f.blocked) Modifier else Modifier.pointerHoverIcon(PointerIcon.Hand).clickable(src, null) { st.connect(f) })
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(if (f.blocked) Icons.Outlined.Lock else Icons.Outlined.Dns, null, Modifier.size(28.dp), tint = if (f.blocked) C.warn else C.accent)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(f.name, color = C.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    Text(f.url.removePrefix("http://") + (if (f.version.isNotBlank()) "  ·  verzija ${f.version}" else ""), color = C.faint, fontSize = 12.sp)
                    if (f.blocked) {
                        Spacer(Modifier.height(4.dp))
                        Text("Nije odobren: na serveru „${f.name}” otvori Pristup i odobri ovaj računar, pa Traži ponovo.", color = C.warn, fontSize = 13.sp)
                    }
                }
                if (cur) Text("povezan", color = C.ok, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                else if (!f.blocked) Icon(Icons.Outlined.ChevronRight, null, tint = C.dim)
            }
        }
        Spacer(Modifier.height(12.dp))
        Btn("Traži ponovo", Icons.Outlined.Refresh) { n++ }
        Spacer(Modifier.height(30.dp))
        Text("Ručno (ako ga pretraga ne nađe)", color = C.dim, fontSize = 13.sp)
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(280.dp).clip(R8).background(C.surface).border(1.dp, C.border, R8).padding(horizontal = 12.dp, vertical = 10.dp)) {
                if (manual.isEmpty()) Text("npr. 192.168.1.100", color = C.faint, fontSize = 14.sp)
                BasicTextField(manual, { manual = it; manualErr = null }, singleLine = true, cursorBrush = SolidColor(C.accent),
                    textStyle = TextStyle(color = C.text, fontSize = 14.sp), modifier = Modifier.fillMaxWidth())
            }
            Spacer(Modifier.width(10.dp))
            Btn("Poveži", Icons.Outlined.Link, primary = true) {
                val a = manual.trim().removePrefix("http://").trimEnd('/')
                if (a.isEmpty()) return@Btn
                val url = "http://" + (if (':' in a) a else "$a:8696")
                scope.launch {
                    val info = withContext(Dispatchers.IO) { runCatching { PlayerApi(url).info() } }
                    info.onSuccess { st.connect(Found(it.name, url, it.version)) }
                        .onFailure { manualErr = if ((it.message ?: "").contains("403")) "Server postoji, ali ovaj računar nije odobren." else "Na toj adresi nema Tribe Play servera." }
                }
            }
        }
        manualErr?.let { Spacer(Modifier.height(6.dp)); Text(it, color = C.err, fontSize = 13.sp) }
    }
}

// ---------------------------------------------------------------- početna
@Composable
private fun HomeScreen(st: VState) = CompositionLocalProvider(LocalVState provides st) {
    val (home, err, retry) = rememberLoad(st.api) { it.home() }
    when {
        home != null -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 22.dp)) {
            if (home.continueWatching.isNotEmpty()) item { Row("Nastavi gledanje", home.continueWatching, st, wide = true) }
            if (home.favorites.isNotEmpty()) item { Row("Omiljeno", home.favorites, st) }
            if (home.recentMovies.isNotEmpty()) item { Row("Novi filmovi", home.recentMovies, st) }
            if (home.recentShows.isNotEmpty()) item { Row("Nove serije i epizode", home.recentShows, st) }
            home.sections.filter { it.items.isNotEmpty() }.forEach { s -> item(s.key) { Row(s.title, s.items, st) } }
        }
        err != null -> ErrorNote(err, retry)
        else -> Loading()
    }
}

@Composable
private fun Row(title: String, items: List<CardDto>, st: VState, wide: Boolean = false) {
    Column(Modifier.padding(bottom = 24.dp)) {
        Text(title, color = C.text, fontSize = 19.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 32.dp, bottom = 10.dp))
        LazyRow(contentPadding = PaddingValues(horizontal = 32.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            items(items, key = { "${it.type}:${it.id}" }) { c -> if (wide) WideCard(c, st) else PosterCard(c, st, 150.dp) }
        }
    }
}

fun open(st: VState, c: CardDto) {
    when (c.type) {
        "movie" -> st.go(Scr.Movie(c.id))
        "show" -> st.go(Scr.Show(c.id))
        "episode" -> st.play("episode", c.id)
    }
}

@Composable
fun PosterCard(c: CardDto, st: VState, w: Dp) {
    val src = remember { MutableInteractionSource() }
    val hov by src.collectIsHoveredAsState()
    val api = st.api
    Column(Modifier.width(w).hoverable(src).pointerHoverIcon(PointerIcon.Hand).clickable(src, null) { open(st, c) }) {
        Box(Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(R8).background(C.surfaceHi)
            .border(2.dp, if (hov) C.accent else Color.Transparent, R8)) {
            NetImage(api?.url(c.poster), Modifier.fillMaxSize()) {
                Box(Modifier.fillMaxSize().padding(10.dp), contentAlignment = Alignment.Center) {
                    Text(c.title, color = C.dim, fontSize = 13.sp, maxLines = 4)
                }
            }
            if (c.watched) Icon(Icons.Outlined.CheckCircle, null, Modifier.align(Alignment.TopEnd).padding(6.dp).size(20.dp).background(Color(0x99000000), CircleShape), tint = C.ok)
            c.progress?.takeIf { it > 0f && !c.watched }?.let { p -> ProgressBar(p, Modifier.align(Alignment.BottomCenter)) }
        }
        Spacer(Modifier.height(6.dp))
        Text(c.title, color = if (hov) C.accent else C.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(listOfNotNull(c.subtitle ?: c.year?.toString(), c.rating?.takeIf { it > 0 }?.let { "★ %.1f".format(it) }).joinToString("  ·  "),
            color = C.faint, fontSize = 12.sp, maxLines = 1)
    }
}

@Composable
private fun WideCard(c: CardDto, st: VState) {
    val src = remember { MutableInteractionSource() }
    val hov by src.collectIsHoveredAsState()
    val api = st.api
    Column(Modifier.width(280.dp).hoverable(src).pointerHoverIcon(PointerIcon.Hand).clickable(src, null) {
        // nastavi odmah (film ili epizoda)
        if (c.type == "movie" || c.type == "episode") st.play(c.type, c.id) else open(st, c)
    }) {
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(R8).background(C.surfaceHi).border(2.dp, if (hov) C.accent else Color.Transparent, R8)) {
            NetImage(api?.url(c.backdrop ?: c.poster), Modifier.fillMaxSize())
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xCC000000)))))
            Icon(Icons.Outlined.PlayCircle, null, Modifier.align(Alignment.Center).size(if (hov) 54.dp else 44.dp), tint = Color(0xE6FFFFFF))
            c.progress?.let { ProgressBar(it, Modifier.align(Alignment.BottomCenter)) }
        }
        Spacer(Modifier.height(6.dp))
        Text(c.title, color = if (hov) C.accent else C.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        c.subtitle?.let { Text(it, color = C.faint, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
    }
}

@Composable
fun ProgressBar(p: Float, modifier: Modifier) {
    Box(modifier.fillMaxWidth().height(4.dp).background(Color(0x66000000))) {
        Box(Modifier.fillMaxWidth(p.coerceIn(0f, 1f)).fillMaxHeight().background(C.accent))
    }
}

// ---------------------------------------------------------------- filmovi / serije / pretraga
@Composable
private fun GridScreen(st: VState, type: String) = CompositionLocalProvider(LocalVState provides st) {
    var sort by remember(type) { mutableIntStateOf(0) }
    val (list, err, retry) = rememberLoad(st.api, type) { if (type == "movie") it.movies() else it.shows() }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.padding(start = 32.dp, top = 20.dp, end = 32.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(if (type == "movie") "Filmovi" else "Serije", color = C.text, fontSize = 24.sp, fontWeight = FontWeight.Bold)
            list?.let { Text("  ${it.size}", color = C.faint, fontSize = 16.sp) }
            Spacer(Modifier.weight(1f))
            listOf("Novo dodato", "Naziv", "Godina", "Ocjena").forEachIndexed { i, s -> Tab(s, Icons.Outlined.Sort, sort == i) { sort = i } }
        }
        when {
            list != null -> {
                val sorted = remember(list, sort) {
                    when (sort) {
                        0 -> list.sortedByDescending { it.added }
                        1 -> list.sortedBy { it.title.lowercase() }
                        2 -> list.sortedByDescending { it.year ?: 0 }
                        else -> list.sortedByDescending { it.rating ?: 0.0 }
                    }
                }
                LazyVerticalGrid(GridCells.Adaptive(150.dp), Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 32.dp, end = 32.dp, top = 8.dp, bottom = 32.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
                    items(sorted, key = { "${it.type}:${it.id}" }) { c -> PosterCard(c, st, 150.dp) }
                }
            }
            err != null -> ErrorNote(err, retry)
            else -> Loading()
        }
    }
}

@Composable
private fun SearchScreen(st: VState) = CompositionLocalProvider(LocalVState provides st) {
    var res by remember { mutableStateOf<List<CardDto>?>(null) }
    val fr = remember { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(Unit) { runCatching { fr.requestFocus() } }
    LaunchedEffect(st.searchText) {
        val q = st.searchText.trim()
        if (q.length < 2) { res = null; return@LaunchedEffect }
        delay(300)
        val a = st.api ?: return@LaunchedEffect
        res = withContext(Dispatchers.IO) { runCatching { a.search(q) }.getOrNull() }
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 32.dp, vertical = 20.dp)) {
        Row(Modifier.widthIn(max = 640.dp).fillMaxWidth().clip(R12).background(C.surface).border(1.dp, C.border, R12).padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.Search, null, tint = C.dim)
            Spacer(Modifier.width(10.dp))
            Box(Modifier.weight(1f)) {
                if (st.searchText.isEmpty()) Text("Naziv filma, serije ili glumca…", color = C.faint, fontSize = 16.sp)
                BasicTextField(st.searchText, { st.searchText = it }, singleLine = true, cursorBrush = SolidColor(C.accent),
                    textStyle = TextStyle(color = C.text, fontSize = 16.sp), modifier = Modifier.fillMaxWidth().focusRequester(fr))
            }
        }
        Spacer(Modifier.height(18.dp))
        val r = res
        if (r != null && r.isEmpty()) Text("Ništa nije pronađeno.", color = C.dim, fontSize = 14.sp)
        if (r != null) LazyVerticalGrid(GridCells.Adaptive(150.dp), Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 32.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            items(r, key = { "${it.type}:${it.id}" }) { c -> PosterCard(c, st, 150.dp) }
        }
    }
}
