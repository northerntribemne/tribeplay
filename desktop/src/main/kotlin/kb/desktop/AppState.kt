package kb.desktop

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kb.core.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collectLatest
import java.io.File

enum class Screen { MOVIES, SHOWS, UNMATCHED, CLEANUP, FOLDERS, DEVICES, SETTINGS }
enum class Sort(val label: String) { ADDED("Nedavno dodato"), TITLE("Naziv"), YEAR("Godina"), RATING("Ocjena") }

sealed class Selection {
    data class OfMovie(val id: Long) : Selection()
    data class OfShow(val id: Long) : Selection()
}

/** Stanje desktop aplikacije; čita iz jezgra i osvježava se kad se biblioteka promijeni. */
class AppState(val core: KbCore, private val scope: CoroutineScope) {
    var movies by mutableStateOf<List<Movie>>(emptyList()); private set
    var shows by mutableStateOf<List<Show>>(emptyList()); private set
    var folders by mutableStateOf<List<LibFolder>>(emptyList()); private set
    var progress by mutableStateOf<Map<String, Progress>>(emptyMap()); private set
    var loaded by mutableStateOf(false); private set

    var screen by mutableStateOf(Screen.MOVIES)
    var selection by mutableStateOf<Selection?>(null)
    var fixTarget by mutableStateOf<Selection?>(null)
    var sendTarget by mutableStateOf<Selection?>(null)
    /** Slanje na druge Tribe Play servere (meni, sandučić) — nema ga u verziji iz instalera. */
    val sendEnabled = !AppDirs.installed
    // označavanje za brisanje (ključevi „m<id>" / „s<id>")
    var picking by mutableStateOf(false)
    val picked = androidx.compose.runtime.mutableStateListOf<String>()
    var confirmDelete by mutableStateOf(false)
    var visibleKeys by mutableStateOf<List<String>>(emptyList())
    var deleting by mutableStateOf<String?>(null)

    /** Na šta se odnosi desni klik: svi označeni (ako je kliknuti među njima) ili samo kliknuti. */
    fun targetsFor(key: String): List<String> = if (picking && key in picked) picked.toList() else listOf(key)

    private fun filesOf(key: String): Triple<String, FolderKind, List<Pair<File, String>>>? {
        val id = key.drop(1).toLong()
        return if (key[0] == 'm') movies.firstOrNull { it.id == id }?.let { Triple(it.displayTitle, FolderKind.MOVIES, sender.movieFiles(it)) }
        else shows.firstOrNull { it.id == id }?.let { Triple(it.displayTitle, FolderKind.SHOWS, sender.showFiles(it)) }
    }

    fun sendKeys(keys: List<String>, p: Peer) {
        scope.launch(Dispatchers.IO) {
            keys.forEach { k -> filesOf(k)?.let { (t, kind, files) -> sender.enqueue(t, p, kind, files) } }
            say(if (keys.size == 1) "Šaljem na ${p.name}" else "Šaljem ${keys.size} naslova na ${p.name}")
        }
    }

    var lastCopyDir by mutableStateOf(core.repo.setting("copy_dir"))
        private set

    fun copyKeys(keys: List<String>) {
        val ch = javax.swing.JFileChooser(lastCopyDir?.let { File(it) }).apply {
            fileSelectionMode = javax.swing.JFileChooser.DIRECTORIES_ONLY
            dialogTitle = if (keys.size == 1) "Kopiraj u folder" else "Kopiraj ${keys.size} naslova u folder"
        }
        if (ch.showDialog(null, "Kopiraj ovdje") != javax.swing.JFileChooser.APPROVE_OPTION) return
        val dir = ch.selectedFile
        core.repo.setSetting("copy_dir", dir.absolutePath); lastCopyDir = dir.absolutePath
        copyKeysTo(keys, dir)
    }

    fun copyKeysTo(keys: List<String>, dir: File) {
        scope.launch(Dispatchers.IO) {
            keys.forEach { k -> filesOf(k)?.let { (t, kind, files) -> sender.enqueueCopy(t, kind, files, dir) } }
            say("Kopiram u ${dir.path}")
        }
    }

    fun deleteKeys(keys: List<String>) {
        picked.clear(); picked.addAll(keys); confirmDelete = true
    }

    fun togglePick(key: String) { if (key in picked) picked.remove(key) else picked.add(key) }
    fun stopPicking() { picking = false; picked.clear() }

    /** Veličina označenog (bajtovi). */
    fun pickedSize(): Long = picked.toList().sumOf { k ->
        val id = k.drop(1).toLong()
        if (k[0] == 'm') movies.firstOrNull { it.id == id }?.fileSize ?: 0L
        else core.repo.episodes(id).sumOf { it.fileSize }
    }

    /** Briše označeno: u Kantu za otpatke gdje može, inače trajno. */
    fun deletePicked() {
        val keys = picked.toList()
        confirmDelete = false
        scope.launch(Dispatchers.IO) {
            var ok = 0
            val errs = mutableListOf<String>()
            val desk = runCatching { java.awt.Desktop.getDesktop() }.getOrNull()
            val trash: (File) -> Boolean = { f ->
                val t = runCatching { desk?.isSupported(java.awt.Desktop.Action.MOVE_TO_TRASH) == true && desk.moveToTrash(f) }.getOrDefault(false)
                t || (if (f.isDirectory) f.deleteRecursively() else f.delete())
            }
            keys.forEachIndexed { i, k ->
                val id = k.drop(1).toLong()
                val title = if (k[0] == 'm') movies.firstOrNull { it.id == id }?.displayTitle else shows.firstOrNull { it.id == id }?.displayTitle
                deleting = "Brišem ${i + 1} / ${keys.size}: ${title ?: ""}"
                val err = core.transfer.deleteTitle(if (k[0] == 'm') "movie" else "show", id, trash)
                if (err == null) ok++ else errs += "${title ?: k}: $err"
            }
            deleting = null
            picked.clear(); picking = false
            reload()
            say(if (errs.isEmpty()) "Obrisano: ${plural(ok, "naslov", "naslova", "naslova")}" else "Obrisano $ok, greške: ${errs.joinToString("; ").take(160)}")
        }
    }
    val sender = Sender(core, scope)
    var query by mutableStateOf("")
    var sort by mutableStateOf(Sort.ADDED)
    var toast by mutableStateOf<String?>(null)

    // podešavanja kao reaktivno stanje
    var tmdbKey by mutableStateOf(core.settings.tmdbKey); private set
    var language by mutableStateOf(core.settings.language); private set
    var titleMode by mutableStateOf(core.settings.titleMode); private set
    var serverName by mutableStateOf(core.settings.serverName); private set
    var port by mutableStateOf(core.settings.port); private set
    var dlna by mutableStateOf(core.settings.dlna); private set
    var closeToTray by mutableStateOf(core.settings.closeToTray); private set
    var autostart by mutableStateOf(WinAutostart.isEnabled()); private set

    val unmatchedCount: Int
        get() = movies.count { it.matchState == MatchState.NOT_FOUND } + shows.count { it.matchState == MatchState.NOT_FOUND }

    fun start() {
        scope.launch { core.library.changes.collectLatest { reload() } }
        if (sendEnabled) sender.startOutbox()
        // brisanje sa TV-a / iz browser-a ide u Kantu za otpatke (ako je vlasnik dozvolio)
        core.transfer.remover = { f ->
            val desk = runCatching { java.awt.Desktop.getDesktop() }.getOrNull()
            val t = runCatching { desk?.isSupported(java.awt.Desktop.Action.MOVE_TO_TRASH) == true && desk.moveToTrash(f) }.getOrDefault(false)
            t || (if (f.isDirectory) f.deleteRecursively() else f.delete())
        }
        // automatsko skeniranje: odmah po pokretanju i periodično
        scope.launch {
            delay(1500)
            while (isActive) {
                if (core.repo.folders().isNotEmpty()) core.library.scan()
                delay(core.settings.autoScanMinutes.coerceAtLeast(10) * 60_000L)
            }
        }
    }

    suspend fun reload() {
        val data = withContext(Dispatchers.IO) {
            listOf(core.repo.movies(), core.repo.shows(), core.repo.folders(), core.repo.progressAll())
        }
        @Suppress("UNCHECKED_CAST")
        run {
            movies = data[0] as List<Movie>
            shows = data[1] as List<Show>
            folders = data[2] as List<LibFolder>
            progress = data[3] as Map<String, Progress>
            loaded = true
        }
    }

    fun reloadBlocking() = runBlocking { reload() }

    fun scan() { scope.launch { core.library.scan() } }
    fun retryNotFound() { scope.launch { core.library.retryNotFound() } }
    fun refreshAll() { scope.launch { core.library.refreshAll() } }

    fun say(msg: String) {
        toast = msg
        scope.launch { delay(3500); if (toast == msg) toast = null }
    }

    // ---------- folderi ----------
    fun addFolder(path: String, kind: FolderKind): String? {
        val f = File(path.trim().trim('"'))
        if (!f.isDirectory) return "Folder ne postoji"
        val p = f.absolutePath
        if (folders.any { File(it.path).absolutePath.equals(p, true) }) return "Folder je već dodat"
        core.repo.addFolder(p, kind)
        core.library.notifyChanged()
        scan()
        return null
    }

    /** Promjena tipa: sljedeće skeniranje samo prebaci fajlove (filmovi nestanu, pojave se serije, i obrnuto). */
    fun setFolderKind(id: Long, kind: FolderKind) {
        core.repo.setFolderKind(id, kind)
        core.library.notifyChanged()
        scan()
        say(if (kind == FolderKind.SHOWS) "Folder je sada „Serije” — skeniram…" else "Folder je sada „Filmovi” — skeniram…")
    }

    fun removeFolder(id: Long) {
        core.repo.removeFolder(id)
        core.library.notifyChanged()
        scan()
    }

    // ---------- gledanje ----------
    fun setWatched(key: String, watched: Boolean) {
        core.repo.setWatched(key, watched)
        core.library.notifyChanged()
    }

    // ---------- podešavanja ----------
    fun saveTmdbKey(k: String) {
        core.settings.tmdbKey = k; tmdbKey = core.settings.tmdbKey
    }

    fun saveLanguage(v: String) { core.settings.language = v; language = v }
    fun saveTitleMode(v: String) { core.settings.titleMode = v; titleMode = v }
    fun saveCloseToTray(v: Boolean) { core.settings.closeToTray = v; closeToTray = v }

    fun saveServer(name: String, newPort: Int) {
        core.settings.serverName = name
        core.settings.port = newPort
        serverName = core.settings.serverName
        port = core.settings.port
        scope.launch(Dispatchers.IO) { core.restartServer() }
    }

    fun saveDlna(v: Boolean) {
        core.settings.dlna = v; dlna = v
        scope.launch(Dispatchers.IO) { if (v) core.startDlna() else core.stopDlna() }
    }

    fun saveAutostart(v: Boolean) {
        val ok = WinAutostart.set(v)
        autostart = WinAutostart.isEnabled()
        if (!ok) say("Nije uspjelo podešavanje automatskog pokretanja")
    }
}
