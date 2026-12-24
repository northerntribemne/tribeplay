package kb.desktop.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kb.core.*
import kb.desktop.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import javax.swing.JFileChooser

@Composable
private fun Page(title: String, sub: String?, actions: @Composable RowScope.() -> Unit = {}, content: @Composable ColumnScope.() -> Unit) {
    val scroll = rememberScrollState()
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(start = 32.dp, end = 32.dp, top = 24.dp, bottom = 40.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.headlineMedium)
                    if (sub != null) {
                        Spacer(Modifier.height(4.dp))
                        Text(sub, fontSize = 14.sp, color = C.faint)
                    }
                }
                actions()
            }
            Spacer(Modifier.height(24.dp))
            Column(Modifier.widthIn(max = 860.dp), content = content)
        }
        VerticalScrollbar(
            rememberScrollbarAdapter(scroll), Modifier.align(Alignment.CenterEnd).fillMaxHeight().padding(4.dp),
            style = ScrollbarStyle(8.dp, 6.dp, CircleShape, 300, C.surfaceTop, C.borderHi),
        )
    }
}

@Composable
private fun IconBubble(icon: ImageVector, tint: androidx.compose.ui.graphics.Color = C.accent, bg: androidx.compose.ui.graphics.Color = C.accentSoft) {
    Box(Modifier.size(40.dp).clip(R10).background(bg), contentAlignment = Alignment.Center) {
        Icon(icon, null, Modifier.size(21.dp), tint = tint)
    }
}

// ======================================================================
// Folderi
// ======================================================================

@Composable
fun FoldersScreen(s: AppState) {
    var adding by remember { mutableStateOf(false) }
    Page(
        "Folderi",
        "Odakle server čita filmove i serije. Podfolderi se pretražuju automatski.",
        actions = { if (!adding) Btn("Dodaj folder", { adding = true }, icon = Icons.Outlined.CreateNewFolder, kind = BtnKind.PRIMARY) }
    ) {
        if (adding || s.folders.isEmpty()) {
            AddFolderPanel(s, onDone = { adding = false }, canCancel = s.folders.isNotEmpty())
            Spacer(Modifier.height(16.dp))
        }
        val counts = remember(s.movies, s.shows, s.folders) {
            s.folders.associate { f ->
                val pre = f.path.trimEnd('\\', '/') + File.separator
                f.id to if (f.kind == FolderKind.MOVIES) s.movies.count { it.filePath.startsWith(pre, true) }
                else s.shows.count { it.folderPath.startsWith(f.path, true) }
            }
        }
        // epizode (S01E01) koje su završile u folderu označenom kao Filmovi
        val episodeLike = remember(s.movies, s.folders) {
            s.folders.filter { it.kind == FolderKind.MOVIES }.associate { f ->
                val pre = f.path.trimEnd('\\', '/') + File.separator
                f.id to s.movies.count { it.filePath.startsWith(pre, true) && NameParser.looksLikeEpisode(File(it.filePath).nameWithoutExtension) }
            }
        }
        s.folders.forEach { f ->
            FolderRow(f, counts[f.id] ?: 0, episodeLike[f.id] ?: 0, onKind = { s.setFolderKind(f.id, it) }) { s.removeFolder(f.id) }
            Spacer(Modifier.height(10.dp))
        }
        if (s.folders.isNotEmpty()) {
            Spacer(Modifier.height(18.dp))
            Tips()
        }
    }
}

@Composable
private fun AddFolderPanel(s: AppState, onDone: () -> Unit, canCancel: Boolean) {
    var path by remember { mutableStateOf("") }
    var kind by remember { mutableStateOf(FolderKind.MOVIES) }
    var err by remember { mutableStateOf<String?>(null) }
    var guessed by remember { mutableStateOf(false) }
    // čim je putanja pravi folder, sam pogodi da li su filmovi ili serije
    LaunchedEffect(path) {
        val d = File(path.trim().trim('"'))
        guessed = false
        if (path.isNotBlank() && withContext(Dispatchers.IO) { d.isDirectory }) {
            kind = withContext(Dispatchers.IO) { NameParser.guessKind(d) }
            guessed = true
        }
    }
    Panel {
        Text("Novi folder", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(14.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Field(path, { path = it; err = null }, Modifier.weight(1f), placeholder = "npr. D:\\Filmovi", leading = Icons.Outlined.Folder)
            Spacer(Modifier.width(8.dp))
            Btn("Pretraži…", {
                val ch = JFileChooser(path.ifBlank { null }).apply {
                    fileSelectionMode = JFileChooser.DIRECTORIES_ONLY
                    dialogTitle = "Izaberi folder"
                }
                if (ch.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) path = ch.selectedFile.absolutePath
            }, icon = Icons.Outlined.FolderOpen)
        }
        Spacer(Modifier.height(14.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Sadržaj:", fontSize = 13.sp, color = C.dim)
            Spacer(Modifier.width(12.dp))
            Segmented(listOf(FolderKind.MOVIES to "Filmovi", FolderKind.SHOWS to "Serije"), kind, { kind = it })
            if (guessed) {
                Spacer(Modifier.width(10.dp))
                Text("prepoznato automatski", fontSize = 12.sp, color = C.faint)
            }
            Spacer(Modifier.weight(1f))
            if (canCancel) {
                Btn("Otkaži", onDone, kind = BtnKind.GHOST)
                Spacer(Modifier.width(8.dp))
            }
            Btn("Dodaj", {
                err = s.addFolder(path, kind)
                if (err == null) { path = ""; onDone(); s.say("Folder dodat — skeniram…") }
            }, kind = BtnKind.PRIMARY, icon = Icons.Outlined.Add, enabled = path.isNotBlank())
        }
        err?.let {
            Spacer(Modifier.height(10.dp))
            Text(it, fontSize = 13.sp, color = C.err)
        }
    }
}

@Composable
private fun FolderRow(f: LibFolder, count: Int, episodeLike: Int, onKind: (FolderKind) -> Unit, onRemove: () -> Unit) {
    val ok = remember(f.path) { File(f.path).isDirectory }
    var confirm by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().clip(R14).background(C.surface).border(1.dp, if (episodeLike > 0) C.warn.copy(alpha = 0.45f) else C.border, R14)) {
    Row(
        Modifier.fillMaxWidth().padding(16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconBubble(if (f.kind == FolderKind.MOVIES) Icons.Outlined.Movie else Icons.Outlined.Tv)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(f.path, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = C.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (f.kind == FolderKind.MOVIES) plural(count, "film", "filma", "filmova") else plural(count, "serija", "serije", "serija"),
                    fontSize = 12.sp, color = C.dim
                )
                Spacer(Modifier.width(10.dp))
                if (ok) Tag("dostupan", C.ok, C.okSoft) else Tag("nije dostupan (disk isključen?)", C.err, C.errSoft)
            }
        }
        if (confirm) {
            Text("Ukloniti iz biblioteke?", fontSize = 13.sp, color = C.dim)
            Spacer(Modifier.width(10.dp))
            Btn("Ne", { confirm = false }, kind = BtnKind.GHOST)
            Spacer(Modifier.width(6.dp))
            Btn("Ukloni", onRemove, kind = BtnKind.DANGER)
        } else {
            Segmented(listOf(FolderKind.MOVIES to "Filmovi", FolderKind.SHOWS to "Serije"), f.kind, { if (it != f.kind) onKind(it) })
            Spacer(Modifier.width(8.dp))
            IconBtn(Icons.Outlined.Delete, { confirm = true })
        }
    }
    if (episodeLike > 0) {
        Row(
            Modifier.fillMaxWidth().background(C.warn.copy(alpha = 0.08f)).padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Outlined.ErrorOutline, null, Modifier.size(17.dp), tint = C.warn)
            Spacer(Modifier.width(10.dp))
            Text(
                "Ovdje ima ${plural(episodeLike, "epizoda", "epizode", "epizoda")} serija (S01E01…) — izgleda da je ovo folder sa serijama.",
                Modifier.weight(1f), fontSize = 13.sp, color = C.warn
            )
            Btn("Prebaci na Serije", { onKind(FolderKind.SHOWS) }, kind = BtnKind.PRIMARY, icon = Icons.Outlined.Tv)
        }
    }
    }
}

@Composable
private fun Tips() {
    Panel(padding = 18.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.Lightbulb, null, Modifier.size(18.dp), tint = C.accent)
            Spacer(Modifier.width(8.dp))
            Text("Kako da se sve prepozna", style = MaterialTheme.typography.titleMedium)
        }
        Spacer(Modifier.height(12.dp))
        val mono = FontFamily.Monospace
        TipLine("Filmovi", "Naziv (godina).mkv  ili  Naziv (godina)\\film.mkv", mono)
        TipLine("Serije", "Serija\\Season 1\\Serija S01E01.mkv  (radi i Sezona 1, 1x01)", mono)
        TipLine("Titlovi", "isto ime kao film: Film.srt  ili  Film.sr.srt — naša slova se sama sređuju", mono)
        Spacer(Modifier.height(6.dp))
        Text("Fajlovi se ne mijenjaju niti premještaju — server ih samo čita.", fontSize = 12.sp, color = C.faint)
    }
}

@Composable
private fun TipLine(label: String, text: String, mono: FontFamily) {
    Row(Modifier.padding(vertical = 4.dp)) {
        Text(label, Modifier.width(80.dp), fontSize = 13.sp, color = C.faint)
        Text(text, fontSize = 12.sp, color = C.dim, fontFamily = mono)
    }
}

// ======================================================================
// Uređaji
// ======================================================================

@Composable
fun DevicesScreen(s: AppState) {
    val devices by s.core.devices.list.collectAsState()
    val st by s.core.server.state.collectAsState()
    val ips = remember { Net.lanAddresses() }
    val clip = LocalClipboardManager.current
    var tick by remember { mutableStateOf(0) }
    LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(5000); tick++ } }

    Page("Uređaji", "Televizori i drugi uređaji koji koriste server.") {
        Panel {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconBubble(Icons.Outlined.Dns, if (st is ServerState.Running) C.ok else C.err, if (st is ServerState.Running) C.okSoft else C.errSoft)
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        when (val x = st) {
                            is ServerState.Running -> "Server radi"
                            is ServerState.Failed -> "Server ne radi — ${x.message}"
                            else -> "Server zaustavljen"
                        }, style = MaterialTheme.typography.titleMedium
                    )
                    Spacer(Modifier.height(4.dp))
                    Text("Ime na mreži: „${s.serverName}”", fontSize = 13.sp, color = C.dim)
                }
                Btn("Restartuj", { s.saveServer(s.serverName, s.port) }, icon = Icons.Outlined.RestartAlt)
            }
            if (st is ServerState.Running) {
                Spacer(Modifier.height(16.dp))
                ips.forEach { ip ->
                    val base = "http://$ip:${s.port}"
                    LinkRow("Server (adresa u aplikaciji na TV-u)", base, null, s, clip)
                    LinkRow("Web plejer (VIDAA i webOS televizori, browser)", "$base/tv", "$base/tv", s, clip)
                    LinkRow("Pošalji filmove (upload)", "$base/upload", "$base/upload", s, clip)
                    LinkRow("Biblioteka — brisanje filmova", "$base/upload#biblioteka", "$base/upload#biblioteka", s, clip)
                    Spacer(Modifier.height(4.dp))
                }
            }
        }
        StoragePanel(s)
        AccessPanel(s)
        if (s.sendEnabled) {
        // ---------- drugi Tribe Play serveri (telefon, tablet) ----------
        LaunchedEffect(Unit) { while (true) { s.sender.findPeers(); kotlinx.coroutines.delay(30_000) } }
        Spacer(Modifier.height(22.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            SectionLabel("Drugi Tribe Play serveri", Modifier.weight(1f))
            if (s.sender.searching) androidx.compose.material3.CircularProgressIndicator(Modifier.size(14.dp), color = C.accent, strokeWidth = 2.dp)
            else Text("Osvježi", Modifier.clickable { s.sender.findPeers() }.hand(), fontSize = 12.sp, color = C.accent)
        }
        Spacer(Modifier.height(10.dp))
        // sandučić: folder iz kog se fajlovi sami šalju na telefon/tablet
        Panel {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconBubble(Icons.Outlined.Outbox)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text("Folder za slanje", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = C.text)
                    Text(s.sender.outboxDir.absolutePath, fontSize = 12.sp, color = C.dim, fontFamily = FontFamily.Monospace, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Btn("Promijeni", {
                    val ch = JFileChooser(s.sender.outboxDir.takeIf { it.isDirectory } ?: s.sender.outboxDir.parentFile).apply {
                        fileSelectionMode = JFileChooser.DIRECTORIES_ONLY; dialogTitle = "Folder za slanje"
                    }
                    if (ch.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) s.sender.setOutbox(ch.selectedFile)
                }, icon = Icons.Outlined.Edit, kind = BtnKind.GHOST)
            }
            Spacer(Modifier.height(8.dp))
            Text(
                "Sve što staviš (ili sačuvaš iz MKV editora) u …\\<server>\\Filmovi ili …\\<server>\\Serije samo ode na taj server " +
                    "čim fajl bude gotov — i ovdje se obriše. Foldere za svaki server pravi Tribe Play.",
                fontSize = 12.sp, color = C.faint, lineHeight = 17.sp
            )
            if (s.sender.ignoredCount > 0) {
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Preskočeno (greška ili zatvoreno): ${s.sender.ignoredCount} — ne šalje se samo ponovo.", Modifier.weight(1f), fontSize = 12.sp, color = C.warn)
                    Btn("Pokušaj ponovo", { s.sender.retryIgnored() }, icon = Icons.Outlined.Refresh, kind = BtnKind.SECONDARY)
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        if (s.sender.peers.isEmpty()) {
            Panel {
                Text(
                    if (s.sender.searching) "Tražim na mreži…" else "Nijedan telefon ili tablet sa Tribe Play serverom nije pronađen.",
                    fontSize = 13.sp, color = C.faint
                )
            }
        }
        s.sender.peers.forEach { p ->
            val base = "http://${p.ip}:${p.port}/upload"
            Row(
                Modifier.fillMaxWidth().clip(R10).background(C.surface).border(1.dp, C.border, R10).padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconBubble(Icons.Outlined.PhoneAndroid, C.accent, C.accentSoft)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(p.name, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = C.text)
                    Text("${p.ip}:${p.port}", fontSize = 12.sp, color = C.faint, fontFamily = FontFamily.Monospace)
                }
                Btn("Folder", { val d = s.sender.outboxFor(p).apply { File(this, "Filmovi").mkdirs(); File(this, "Serije").mkdirs() }
                    runCatching { java.awt.Desktop.getDesktop().open(d) } }, icon = Icons.Outlined.FolderOpen, kind = BtnKind.GHOST)
                Spacer(Modifier.width(8.dp))
                Btn("Biblioteka", { openUrl("$base#biblioteka") }, icon = Icons.Outlined.VideoLibrary)
                Spacer(Modifier.width(8.dp))
                Btn("Pošalji fajlove", { openUrl(base) }, icon = Icons.Outlined.Upload, kind = BtnKind.PRIMARY)
            }
            Spacer(Modifier.height(8.dp))
        }
        }
        Spacer(Modifier.height(22.dp))
        SectionLabel("Viđeni uređaji")
        Spacer(Modifier.height(10.dp))
        if (devices.isEmpty()) {
            Text("Još se nijedan uređaj nije javio. Otvori server na televizoru i pojaviće se ovdje.", fontSize = 13.sp, color = C.faint)
        }
        key(tick) {
            devices.forEach { d ->
                val active = System.currentTimeMillis() - d.lastSeen < 2 * 60_000
                Row(
                    Modifier.fillMaxWidth().clip(R10).background(C.surface).border(1.dp, C.border, R10).padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Outlined.Tv, null, Modifier.size(22.dp), tint = if (active) C.accent else C.faint)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(d.name, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = C.text)
                        Text("${d.ip} · ${Fmt.ago(d.lastSeen)}", fontSize = 12.sp, color = C.faint)
                    }
                    if (d.playing != null && System.currentTimeMillis() - d.playingAt < 4 * 3600_000) {
                        Tag("▶ ${d.playing}", if (active) C.accent else C.dim, if (active) C.accentSoft else C.surfaceHi)
                    }
                    Spacer(Modifier.width(10.dp))
                    Dot(if (active) C.ok else C.faint)
                }
                Spacer(Modifier.height(8.dp))
            }
        }
        Spacer(Modifier.height(22.dp))
        SectionLabel("Kako povezati televizor")
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            HowTo(
                Modifier.weight(1f), "Android TV · Google TV", Icons.Outlined.Apps,
                listOf("Instaliraj APK aplikacije „Tribe Play” na televizor.", "Otvori je — server se pronalazi sam.", "Plakati, serije i „Nastavi gledanje” rade odmah.")
            )
            HowTo(
                Modifier.weight(1f), "VIDAA · webOS", Icons.Outlined.Cast,
                listOf("Otvori internet browser na televizoru.", "Upiši adresu web plejera (vidi gore, „Web plejer”).", "Sačuvaj stranicu među omiljene — ostalo radi daljinskim.")
            )
        }
        Spacer(Modifier.height(14.dp))
        Text("Ako TV ne vidi server: Windows zaštitni zid mora dozvoliti „Tribe Play” na privatnoj mreži.", fontSize = 12.sp, color = C.faint)
    }
}

@Composable
private fun HowTo(modifier: Modifier, title: String, icon: ImageVector, steps: List<String>) {
    Panel(modifier, padding = 18.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconBubble(icon)
            Spacer(Modifier.width(12.dp))
            Text(title, style = MaterialTheme.typography.titleMedium)
        }
        Spacer(Modifier.height(14.dp))
        steps.forEachIndexed { i, t ->
            Row(Modifier.padding(vertical = 4.dp)) {
                Text("${i + 1}", Modifier.width(18.dp), fontSize = 13.sp, color = C.accent, fontWeight = FontWeight.Bold)
                Text(t, fontSize = 13.sp, color = C.dim, lineHeight = 19.sp)
            }
        }
    }
}

// ======================================================================
// Podešavanja
// ======================================================================

@Composable
private fun SettingRow(title: String, sub: String?, control: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 16.dp)) {
            Text(title, fontSize = 14.sp, color = C.text, fontWeight = FontWeight.Medium)
            if (sub != null) {
                Spacer(Modifier.height(2.dp))
                Text(sub, fontSize = 12.sp, color = C.faint, lineHeight = 17.sp)
            }
        }
        control()
    }
}

@Composable
private fun Divider() = Box(Modifier.fillMaxWidth().height(1.dp).background(C.border))

@Composable
fun SettingsScreen(s: AppState) {
    val scope = rememberCoroutineScope()
    var key by remember { mutableStateOf(s.tmdbKey) }
    var show by remember { mutableStateOf(false) }
    var checking by remember { mutableStateOf(false) }
    var keyResult by remember { mutableStateOf<String?>(null) }
    var keyOk by remember { mutableStateOf<Boolean?>(null) }
    var name by remember { mutableStateOf(s.serverName) }
    var portText by remember { mutableStateOf(s.port.toString()) }

    Page("Podešavanja", null) {
        // ---------- TMDB ----------
        Panel {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconBubble(Icons.Outlined.Key)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text("TMDB ključ", style = MaterialTheme.typography.titleMedium)
                    Text("API Key (32 znaka) ili API Read Access Token (eyJ…) sa themoviedb.org → Settings → API",
                        fontSize = 12.sp, color = C.faint)
                }
            }
            Spacer(Modifier.height(16.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Field(
                    key, { key = it.trim(); keyOk = null; keyResult = null }, Modifier.weight(1f),
                    placeholder = "Zalijepi ključ ovdje", mono = true,
                    visual = if (show) VisualTransformation.None else PasswordVisualTransformation(),
                    trailing = { IconBtn(if (show) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility, { show = !show }, size = 26.dp) },
                )
                Spacer(Modifier.width(8.dp))
                Btn("Sačuvaj i provjeri", {
                    checking = true
                    s.saveTmdbKey(key)
                    scope.launch {
                        val err = withContext(Dispatchers.IO) { s.core.tmdb.verify() }
                        checking = false
                        keyOk = err == null
                        keyResult = err ?: "Ključ radi"
                        if (err == null && (s.movies.isNotEmpty() || s.shows.isNotEmpty())) {
                            s.core.repo.resetNotFound(); s.scan()
                        }
                    }
                }, kind = BtnKind.PRIMARY, busy = checking, enabled = key.isNotBlank())
            }
            keyResult?.let {
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(if (keyOk == true) Icons.Outlined.CheckCircle else Icons.Outlined.ErrorOutline, null, Modifier.size(16.dp),
                        tint = if (keyOk == true) C.ok else C.err)
                    Spacer(Modifier.width(6.dp))
                    Text(it, fontSize = 13.sp, color = if (keyOk == true) C.ok else C.err)
                }
            }
        }
        Spacer(Modifier.height(16.dp))
        OmdbPanel(s)
        Spacer(Modifier.height(16.dp))

        // ---------- podaci ----------
        Panel(padding = 20.dp) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconBubble(Icons.Outlined.Translate)
                Spacer(Modifier.width(14.dp))
                Text("Podaci o filmovima", style = MaterialTheme.typography.titleMedium)
            }
            Spacer(Modifier.height(8.dp))
            SettingRow("Jezik opisa", "Naš jezik: srpski, hrvatski ili bosanski prevod (uvijek latinica); ako ga nema — engleski.") {
                Segmented(listOf("sr" to "Naš jezik", "en" to "English"), s.language, { s.saveLanguage(it) })
            }
            Divider()
            SettingRow("Naslovi", "Kako se prikazuju imena filmova i serija.") {
                Segmented(listOf("en" to "Engleski", "local" to "Prevedeni", "original" to "Originalni"), s.titleMode, { s.saveTitleMode(it) })
            }
            Divider()
            SettingRow("Osvježi sve podatke", "Ponovo preuzima opise i slike — poslije promjene jezika ili naslova.") {
                Btn("Osvježi", { s.refreshAll(); s.say("Osvježavam podatke…") }, icon = Icons.Outlined.Refresh)
            }
        }
        Spacer(Modifier.height(16.dp))

        // ---------- server ----------
        Panel(padding = 20.dp) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconBubble(Icons.Outlined.Dns)
                Spacer(Modifier.width(14.dp))
                Text("Server", style = MaterialTheme.typography.titleMedium)
            }
            Spacer(Modifier.height(8.dp))
            SettingRow("Ime servera", "Kako ga televizori vide na mreži.") {
                Field(name, { name = it }, Modifier.width(220.dp))
            }
            Divider()
            SettingRow("Port", "Mijenjaj samo ako je 8696 zauzet.") {
                Field(portText, { v -> portText = v.filter { it.isDigit() }.take(5) }, Modifier.width(100.dp), mono = true)
            }
            val dirty = name.trim() != s.serverName || portText != s.port.toString()
            if (dirty) {
                Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalArrangement = Arrangement.End) {
                    Btn("Sačuvaj i restartuj server", {
                        val p = portText.toIntOrNull()?.takeIf { it in 1024..65535 } ?: 8696
                        s.saveServer(name, p); portText = p.toString(); s.say("Server restartovan")
                    }, kind = BtnKind.PRIMARY)
                }
            }
            Divider()
            SettingRow("DLNA", "Da server vide i uređaji bez Tribe Play aplikacije (DLNA / UPnP).") {
                Switch(s.dlna) { s.saveDlna(it) }
            }
        }
        Spacer(Modifier.height(16.dp))

        // ---------- Windows ----------
        Panel(padding = 20.dp) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconBubble(Icons.Outlined.DesktopWindows)
                Spacer(Modifier.width(14.dp))
                Text("Windows", style = MaterialTheme.typography.titleMedium)
            }
            Spacer(Modifier.height(8.dp))
            SettingRow("Pokreni sa Windowsom", if (AppDirs.exePath() == null) "Dostupno u instaliranoj verziji." else "Server se pali sam, skriven pored sata.") {
                Switch(s.autostart) { s.saveAutostart(it) }
            }
            Divider()
            SettingRow("Zatvaranje prozora", "Prozor se sklanja pored sata, a server radi dalje. Izlaz je u meniju ikonice.") {
                Switch(s.closeToTray) { s.saveCloseToTray(it) }
            }
        }
        Spacer(Modifier.height(20.dp))
        Text(
            "Tribe Play $KB_VERSION · podaci: ${s.core.dataDir.absolutePath}",
            fontSize = 12.sp, color = C.faint
        )
        Spacer(Modifier.height(4.dp))
        Text("Podatke o filmovima obezbjeđuje TMDB. Ovaj proizvod koristi TMDB API, ali ga TMDB ne podržava niti potvrđuje.", fontSize = 11.sp, color = C.faint)
    }
}


/** „Ko vidi ovaj server": svi u mreži ili samo odobreni uređaji. */
@Composable
private fun AccessPanel(s: AppState) {
    val on by s.core.access.enabled.collectAsState()
    val devs by s.core.access.list.collectAsState()
    Spacer(Modifier.height(22.dp))
    SectionLabel("Ko vidi ovaj server")
    Spacer(Modifier.height(10.dp))
    Panel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconBubble(if (on) Icons.Outlined.Lock else Icons.Outlined.LockOpen, if (on) C.accent else C.dim, if (on) C.accentSoft else C.surfaceHi)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(if (on) "Samo odobreni uređaji" else "Svi u kućnoj mreži", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = C.text)
                Text(
                    if (on) "Novi uređaj se pojavi ovdje kao „čeka” — štikliraj ga da vidi server. Ostali ga uopšte ne vide."
                    else "Svaki TV, telefon i računar u mreži vidi ovaj server.",
                    fontSize = 12.sp, color = C.faint
                )
            }
            Switch(on, { s.core.access.setEnabled(it) })
        }
        var del by remember { mutableStateOf(s.core.transfer.allowDelete) }
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconBubble(Icons.Outlined.DeleteOutline, if (del) C.err else C.dim, if (del) C.errSoft else C.surfaceHi)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text("Brisanje sa televizora", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = C.text)
                Text(if (del) "Televizor koji koristi ovaj server smije da obriše film ili seriju — fajlovi idu u Kantu za otpatke."
                    else "Sa televizora se ne može brisati. Briši ovdje (Označi → Obriši sa diska).", fontSize = 12.sp, color = C.faint)
            }
            Switch(del, { s.core.transfer.allowDelete = it; del = it })
        }
        var manage by remember { mutableStateOf(s.core.transfer.allowManage) }
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconBubble(Icons.Outlined.AdminPanelSettings, if (manage) C.err else C.dim, if (manage) C.errSoft else C.surfaceHi)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text("Upravljanje sa drugih uređaja", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = C.text)
                Text(if (manage) "Drugi računar u mreži (npr. centralni) smije da briše filmove na ovom uređaju preko web stranice."
                    else "Isključeno: filmovima na ovom uređaju upravljaš samo ti, ovdje.", fontSize = 12.sp, color = C.faint)
            }
            Switch(manage, { s.core.transfer.allowManage = it; manage = it })
        }
        if (on) {
            if (devs.isEmpty()) Text("Još nijedan uređaj. Otvori Tribe Play na televizoru — pojaviće se ovdje.",
                fontSize = 12.sp, color = C.faint, modifier = Modifier.padding(top = 12.dp))
            devs.forEach { d ->
                Spacer(Modifier.height(8.dp))
                Row(
                    Modifier.fillMaxWidth().clip(R8).background(C.bg).border(1.dp, if (d.allowed) C.border else C.warn.copy(alpha = 0.35f), R8)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(if (d.name.contains("TV", true)) Icons.Outlined.Tv else Icons.Outlined.Devices, null, Modifier.size(18.dp), tint = if (d.allowed) C.ok else C.warn)
                    Spacer(Modifier.width(10.dp))
                    var editing by remember(d.key) { mutableStateOf(false) }
                    var newName by remember(d.key) { mutableStateOf(d.name) }
                    Column(Modifier.weight(1f)) {
                        if (editing) {
                            Field(newName, { newName = it.take(60) }, Modifier.fillMaxWidth(), placeholder = "Ime uređaja",
                                onEnter = { s.core.access.rename(d.key, newName); editing = false })
                        } else {
                            Text(d.name, fontSize = 13.sp, color = C.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(d.ip + " · " + (if (d.allowed) "odobren" else "čeka odobrenje") + " · " + Fmt.ago(d.lastSeen), fontSize = 11.sp, color = C.faint)
                        }
                    }
                    if (editing) {
                        IconBtn(Icons.Outlined.Check, { s.core.access.rename(d.key, newName); editing = false }, size = 28.dp, tint = C.ok)
                    } else {
                        IconBtn(Icons.Outlined.Edit, { newName = d.name; editing = true }, size = 28.dp)
                    }
                    Spacer(Modifier.width(4.dp))
                    Switch(d.allowed, { v -> s.core.access.setAllowed(d.key, v) })
                    Spacer(Modifier.width(4.dp))
                    IconBtn(Icons.Outlined.Close, { s.core.access.remove(d.key) }, size = 28.dp)
                }
            }
        }
    }
}


/** Red sa adresom: naziv, adresa, dugme Kopiraj i (ako ima) Otvori u browser-u. */
@Composable
private fun LinkRow(label: String, url: String, open: String?, s: AppState, clip: androidx.compose.ui.platform.ClipboardManager) {
    Column(
        Modifier.fillMaxWidth().padding(bottom = 6.dp).clip(R8).background(C.bg).border(1.dp, C.border, R8)
            .padding(start = 14.dp, end = 8.dp, top = 6.dp, bottom = 6.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(label, fontSize = 11.sp, color = C.faint)
                Text(url, fontSize = 13.sp, color = C.text, fontFamily = FontFamily.Monospace, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            IconBtn(Icons.Outlined.ContentCopy, { clip.setText(AnnotatedString(url)); s.say("Adresa kopirana") }, size = 30.dp)
            if (open != null) IconBtn(Icons.Outlined.OpenInNew, { openUrl(open) }, size = 30.dp, tint = C.accent)
        }
    }
}


/** Prostor na memorijama gdje su filmovi i serije: ukupno, slobodno i koliko zauzima biblioteka. */
@Composable
private fun StoragePanel(s: AppState) {
    val vols by produceState(emptyList<Vol>(), s.movies, s.shows) {
        while (true) { value = withContext(Dispatchers.IO) { Storage.volumes(s.core.repo) }; kotlinx.coroutines.delay(8000) }
    }
    Spacer(Modifier.height(22.dp))
    SectionLabel("Prostor")
    Spacer(Modifier.height(10.dp))
    Panel {
        if (vols.isEmpty()) Text("Nema dodanih foldera.", fontSize = 13.sp, color = C.faint)
        vols.forEachIndexed { i, v ->
            if (i > 0) Spacer(Modifier.height(16.dp))
            val used = (v.total - v.free).coerceAtLeast(0)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(v.label, Modifier.weight(1f), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = C.text)
                Text("slobodno " + Fmt.size(v.free) + " od " + Fmt.size(v.total), fontSize = 13.sp, color = C.dim)
            }
            Spacer(Modifier.height(8.dp))
            ProgressLine(if (v.total > 0) used.toFloat() / v.total else 0f, Modifier.fillMaxWidth().clip(CircleShape), 6.dp)
            Spacer(Modifier.height(6.dp))
            Text("Filmovi i serije: " + Fmt.size(v.libraryBytes) + " · " + plural(v.titles, "fajl", "fajla", "fajlova"), fontSize = 12.sp, color = C.faint)
        }
    }
}


/** OMDb ključ za IMDb ocjene (besplatno: omdbapi.com → API Key → FREE, 1000 upita dnevno). */
@Composable
private fun OmdbPanel(s: AppState) {
    val scope = rememberCoroutineScope()
    var key by remember { mutableStateOf(s.core.settings.omdbKey) }
    var show by remember { mutableStateOf(false) }
    var checking by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<String?>(null) }
    var ok by remember { mutableStateOf<Boolean?>(null) }
    Panel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconBubble(Icons.Outlined.Star)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text("IMDb ocjene (OMDb ključ)", style = MaterialTheme.typography.titleMedium)
                Text("Neobavezno. Besplatan ključ sa omdbapi.com (API Key → FREE, stiže mejlom). Bez ključa se prikazuje samo TMDB ocjena.",
                    fontSize = 12.sp, color = C.faint)
            }
        }
        Spacer(Modifier.height(16.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Field(
                key, { key = it.trim(); ok = null; result = null }, Modifier.weight(1f),
                placeholder = "OMDb ključ (8 znakova)", mono = true,
                visual = if (show) VisualTransformation.None else PasswordVisualTransformation(),
                trailing = { IconBtn(if (show) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility, { show = !show }, size = 26.dp) },
            )
            Spacer(Modifier.width(8.dp))
            Btn("Sačuvaj i provjeri", {
                checking = true
                s.core.settings.omdbKey = key
                scope.launch {
                    val err = if (key.isBlank()) null else withContext(Dispatchers.IO) { s.core.imdb.verify() }
                    checking = false
                    ok = err == null
                    result = err ?: if (key.isBlank()) "Ključ uklonjen" else "Ključ radi — ocjene se preuzimaju u pozadini"
                    if (err == null && key.isNotBlank()) s.scan()
                }
            }, kind = BtnKind.PRIMARY, busy = checking)
        }
        result?.let {
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(if (ok == true) Icons.Outlined.CheckCircle else Icons.Outlined.ErrorOutline, null, Modifier.size(16.dp),
                    tint = if (ok == true) C.ok else C.err)
                Spacer(Modifier.width(6.dp))
                Text(it, fontSize = 13.sp, color = if (ok == true) C.ok else C.err)
            }
        }
    }
}
