package kb.desktop

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kb.core.*
import kotlinx.coroutines.*
import java.io.File

/** Jedna stavka za slanje (film ili cijela serija) na drugi Tribe Play server. */
class SendJob(val title: String, val peer: Peer?, val kind: FolderKind, val files: List<Pair<File, String>>, val onDone: (() -> Unit)? = null, val dest: File? = null,
              /** poziva se za svaki uspješno poslat fajl (sandučić ga tada briše lokalno) */
              val onFileDone: ((File) -> Unit)? = null,
              /** preuzimanje SA drugog servera ([peer]) u [dest]: tip+id i (relativna putanja, veličina) po redu kao na serveru */
              val remote: Pair<String, Long>? = null, val remoteFiles: List<Pair<String, Long>>? = null) {
    /** Gdje ide: ime servera ili folder. */
    val target: String get() = if (remoteFiles != null) "${dest?.path} (sa ${peer?.name})" else peer?.name ?: dest?.path ?: ""
    val total = remoteFiles?.sumOf { it.second } ?: files.sumOf { it.first.length() }
    val fileCount get() = remoteFiles?.size ?: files.size
    var sent by mutableStateOf(0L)
    var current by mutableStateOf("")
    var speed by mutableStateOf(0.0)          // bajtova u sekundi
    var state by mutableStateOf(State.WAITING)
    var error by mutableStateOf<String?>(null)
    var skipped by mutableStateOf(0)
    @Volatile var cancel = false

    enum class State { WAITING, SENDING, DONE, FAILED, CANCELLED }
    val fraction get() = if (total > 0) (sent.toDouble() / total).toFloat() else 0f
}

/** Red slanja: šalje jedan po jedan, u pozadini, dok aplikacija radi. */
class Sender(private val core: KbCore, private val scope: CoroutineScope) {
    val jobs = mutableStateListOf<SendJob>()
    var peers by mutableStateOf<List<Peer>>(emptyList()); private set
    var searching by mutableStateOf(false); private set
    private var worker: Job? = null

    fun findPeers() {
        if (searching) return
        searching = true
        scope.launch {
            val found = withContext(Dispatchers.IO) { Transfer.findPeers(1800) }
            peers = found.sortedBy { it.name.lowercase() }
            searching = false
        }
    }

    suspend fun info(p: Peer) = withContext(Dispatchers.IO) { core.transfer.peerInfo(p) }

    /** Bajtova koje prijemnik još NEMA (0 = sve već postoji). */
    suspend fun missingBytes(p: Peer, kind: FolderKind, files: List<Pair<File, String>>) = withContext(Dispatchers.IO) {
        files.filter { (f, rel) -> !core.transfer.peerHas(p, kind, rel, f.length()) }.sumOf { it.first.length() }
    }

    // ---------- šta se šalje ----------

    fun movieFiles(m: Movie): List<Pair<File, String>> {
        val video = File(m.filePath)
        val parent = video.parentFile
        val roots = core.repo.folders().map { File(it.path).absoluteFile.normalize() }
        // film u svom folderu („Film (2010)/film.mkv") zadrži folder — on pomaže prepoznavanju
        val prefix = if (parent != null && parent.absoluteFile.normalize() !in roots) parent.name + "/" else ""
        return (listOf(video) + Transfer.companions(video)).map { it to prefix + it.name }
    }

    fun showFiles(sh: Show): List<Pair<File, String>> {
        val eps = core.repo.episodes(sh.id).sortedWith(compareBy({ it.season }, { it.episode }))
        val folder = sh.folderPath.takeIf { "::" !in it }?.let { File(it) }
        val name = folder?.name ?: (sh.displayTitle + (sh.displayYear?.let { " ($it)" } ?: ""))
        return eps.flatMap { e ->
            val v = File(e.filePath)
            (listOf(v) + Transfer.companions(v)).map { f ->
                val rel = if (folder != null && f.absolutePath.startsWith(folder.absolutePath + File.separator))
                    folder.toPath().relativize(f.toPath()).toString().replace('\\', '/')
                else "Season %02d/%s".format(e.season, f.name)
                f to "$name/$rel"
            }
        }.distinctBy { it.second }
    }

    fun enqueue(title: String, peer: Peer, kind: FolderKind, files: List<Pair<File, String>>, onDone: (() -> Unit)? = null,
                onFileDone: ((File) -> Unit)? = null) {
        val paths = files.map { it.first.path }.toSet()
        jobs.removeAll { it.state == SendJob.State.DONE || it.state == SendJob.State.CANCELLED ||
            (it.state == SendJob.State.FAILED && it.files.any { f -> f.first.path in paths }) }
        jobs.add(SendJob(title, peer, kind, files.filter { it.first.isFile }, onDone, onFileDone = onFileDone))
        startWorker()
    }

    /** „Očisti završene": skloni gotove, otkazane i neuspjele (neuspjeli iz sandučića ostaju preskočeni). */
    fun clearFinished() {
        jobs.filter { it.state != SendJob.State.SENDING && it.state != SendJob.State.WAITING }.forEach { dismiss(it) }
    }

    /** Gotovo se samo skloni sa spiska poslije pola minuta. */
    private fun autoRemove(j: SendJob) {
        scope.launch { delay(30_000); if (j.state == SendJob.State.DONE) jobs.remove(j) }
    }

    fun cancel(j: SendJob) {
        j.files.forEach { ignoreIfOutbox(it.first) }
        j.cancel = true
        if (j.state == SendJob.State.WAITING) j.state = SendJob.State.CANCELLED
    }

    fun dismiss(j: SendJob) {
        if (j.state == SendJob.State.SENDING) return
        if (j.state != SendJob.State.DONE) j.files.forEach { ignoreIfOutbox(it.first) }
        jobs.remove(j)
    }

    private fun startWorker() {
        if (worker?.isActive == true) return
        worker = scope.launch(Dispatchers.IO) {
            while (true) {
                val j = jobs.firstOrNull { it.state == SendJob.State.WAITING } ?: break
                run(j)
            }
        }
    }

    /** Kopiraj fajlove u izabrani folder (zadržava folder filma/serije). */
    fun enqueueCopy(title: String, kind: FolderKind, files: List<Pair<File, String>>, dest: File) {
        jobs.removeAll { it.state == SendJob.State.DONE || it.state == SendJob.State.CANCELLED }
        jobs.add(SendJob(title, null, kind, files.filter { it.first.isFile }, null, dest))
        startWorker()
    }

    private fun runCopy(j: SendJob, dest: File) {
        j.state = SendJob.State.SENDING
        var base = 0L
        val t0 = System.nanoTime()
        val buf = ByteArray(1 shl 20)
        for ((file, rel) in j.files) {
            if (j.cancel) { j.state = SendJob.State.CANCELLED; return }
            j.current = rel.substringAfterLast('/')
            val out = File(dest, rel)
            val size = file.length()
            if (out.isFile && out.length() == size) { j.skipped++; base += size; j.sent = base; continue }
            out.parentFile?.mkdirs()
            val part = File(out.path + ".part")
            try {
                file.inputStream().use { inp -> part.outputStream().use { o ->
                    var done = 0L; var last = 0L
                    while (true) {
                        if (j.cancel) throw java.io.IOException("Otkazano")
                        val n = inp.read(buf); if (n < 0) break
                        o.write(buf, 0, n); done += n
                        val now = System.nanoTime()
                        if (now - last > 200_000_000) {
                            last = now; j.sent = base + done
                            val secs = (now - t0) / 1e9; if (secs > 0.5) j.speed = j.sent / secs
                        }
                    }
                } }
                if (out.exists()) out.delete()
                if (!part.renameTo(out)) throw java.io.IOException("Ne mogu da sačuvam ${out.name}")
            } catch (e: Exception) {
                part.delete()
                if (j.cancel) { j.state = SendJob.State.CANCELLED; return }
                j.error = e.message ?: "Greška pri kopiranju"; j.state = SendJob.State.FAILED; return
            }
            base += size; j.sent = base
        }
        j.current = ""; j.state = SendJob.State.DONE; autoRemove(j)
        Log.i("Kopirano u ${dest.path}: ${j.title} (${j.files.size} fajlova)")
    }

    /** Kopiraj naslov SA drugog servera u folder na ovom računaru. */
    fun enqueueDownload(title: String, peer: Peer, type: String, id: Long, files: List<Pair<String, Long>>, dest: File) {
        jobs.removeAll { it.state == SendJob.State.DONE || it.state == SendJob.State.CANCELLED }
        jobs.add(SendJob(title, peer, if (type == "movie") FolderKind.MOVIES else FolderKind.SHOWS, emptyList(), null, dest,
            remote = type to id, remoteFiles = files))
        startWorker()
    }

    private fun runDownload(j: SendJob) {
        val peer = j.peer!!; val dest = j.dest!!; val (type, id) = j.remote!!; val files = j.remoteFiles!!
        j.state = SendJob.State.SENDING
        // prvo: šta već postoji u folderu i ima li mjesta za ostatak
        val need = files.filterNot { (rel, size) -> File(dest, rel).let { it.isFile && it.length() == size } }.sumOf { it.second }
        if (need > 0 && dest.usableSpace < need + 200L * 1024 * 1024) {
            j.error = "Nema mjesta na ${dest.path}: treba ${gb(need)}, slobodno ${gb(dest.usableSpace)}"; j.state = SendJob.State.FAILED; return
        }
        var base = 0L
        val t0 = System.nanoTime()
        files.forEachIndexed { n, (rel, size) ->
            if (j.cancel) { j.state = SendJob.State.CANCELLED; return }
            j.current = rel.substringAfterLast('/')
            val out = File(dest, rel)
            if (out.isFile && out.length() == size) { j.skipped++; base += size; j.sent = base; return@forEachIndexed }
            val err = core.transfer.download(peer, type, id, n, out, { j.cancel }) { b ->
                j.sent = base + b
                val secs = (System.nanoTime() - t0) / 1e9
                if (secs > 0.5) j.speed = j.sent / secs
            }
            if (j.cancel) { j.state = SendJob.State.CANCELLED; return }
            if (err != null) { j.error = err; j.state = SendJob.State.FAILED; Log.i("Kopiranje sa ${peer.name} nije uspjelo: $rel — $err"); return }
            base += size; j.sent = base
        }
        j.current = ""; j.state = SendJob.State.DONE; autoRemove(j)
        Log.i("Kopirano sa ${peer.name} u ${dest.path}: ${j.title} (${files.size} fajlova)")
    }

    private fun run(j: SendJob) {
        if (j.remoteFiles != null) { runDownload(j); return }
        j.dest?.let { runCopy(j, it); return }
        val peer = j.peer ?: return
        j.state = SendJob.State.SENDING
        // PRIJE slanja: šta prijemnik već ima i ima li mjesta za ostatak (inače bi greška stigla tek usred prenosa)
        j.current = "provjeravam ${peer.name}…"
        val have = j.files.filter { (f, rel) -> core.transfer.peerHas(peer, j.kind, rel, f.length()) }.map { it.first.path }.toSet()
        if (j.cancel) { j.state = SendJob.State.CANCELLED; return }
        val need = j.files.filter { it.first.path !in have }.sumOf { it.first.length() }
        if (need > 0) {
            val inf = core.transfer.peerInfo(peer)
            val free = inf?.let { if (j.kind == FolderKind.MOVIES) it.freeMovies else it.freeShows }
            val problem = when {
                inf == null -> null    // starija verzija bez /api/upload/info — prijemnik će sam odbiti ako nema mjesta
                !inf.accept -> "${peer.name} ne prima fajlove (isključeno u podešavanjima)"
                free == null -> "${peer.name} nema folder za ${if (j.kind == FolderKind.MOVIES) "filmove" else "serije"}"
                free < need + 200L * 1024 * 1024 -> "Nema mjesta na ${peer.name}: treba ${gb(need)}, slobodno ${gb(free)}"
                else -> null
            }
            if (problem != null) {
                j.current = ""; j.error = problem; j.state = SendJob.State.FAILED
                j.files.forEach { ignoreIfOutbox(it.first) }; Log.i("Slanje odbijeno: ${j.title} — $problem"); return
            }
        }
        var base = 0L
        val t0 = System.nanoTime()
        for ((file, rel) in j.files) {
            if (j.cancel) { j.state = SendJob.State.CANCELLED; return }
            j.current = rel.substringAfterLast('/')
            val size = file.length()
            if (file.path in have) {
                j.skipped++; base += size; j.sent = base; runCatching { j.onFileDone?.invoke(file) }; continue
            }
            val err = core.transfer.send(peer, file, j.kind, rel, { j.cancel }) { b ->
                j.sent = base + b
                val secs = (System.nanoTime() - t0) / 1e9
                if (secs > 0.5) j.speed = j.sent / secs
            }
            if (j.cancel) { j.state = SendJob.State.CANCELLED; return }
            if (err != null) { j.error = err; j.state = SendJob.State.FAILED; ignoreIfOutbox(file); Log.i("Slanje nije uspjelo: $rel — $err"); return }
            base += size; j.sent = base
            runCatching { j.onFileDone?.invoke(file) }
        }
        j.current = ""
        j.state = SendJob.State.DONE
        autoRemove(j)
        runCatching { j.onDone?.invoke() }
        Log.i("Poslato na ${peer.name}: ${j.title} (${j.files.size} fajlova)")
    }

    private fun gb(b: Long) = if (b >= 1L shl 30) "%.1f GB".format(b / (1L shl 30).toDouble()).replace('.', ',') else "${b / (1L shl 20)} MB"

    // ------------------------------------------------------------------ sandučić za slanje
    // <folder>\<ime servera>\Filmovi|Serije\… → automatski na taj server, pa se lokalna kopija briše.
    // Zgodno kao izlazni folder u MKV editoru (Windows ne da upis na DLNA/telefon).

    var outboxDir by mutableStateOf(File(core.repo.setting("outbox_dir") ?: defaultOutbox()))
        private set

    /** Pravi folder „Video" korisnika (može biti premješten van profila) + „Tribe Play slanje". */
    private fun defaultOutbox(): String {
        val videos = runCatching {
            val p = ProcessBuilder("reg", "query", "HKCU\\Software\\Microsoft\\Windows\\CurrentVersion\\Explorer\\Shell Folders", "/v", "My Video")
                .redirectErrorStream(true).start()
            val out = p.inputStream.bufferedReader(java.nio.charset.Charset.defaultCharset()).readText(); p.waitFor()
            out.lineSequence().firstOrNull { "REG_SZ" in it }?.substringAfter("REG_SZ")?.trim()?.takeIf { File(it).isDirectory }
        }.getOrNull() ?: File(System.getProperty("user.home"), "Videos").path
        return File(videos, "Tribe Play slanje").absolutePath
    }

    fun setOutbox(dir: File) {
        core.repo.setSetting("outbox_dir", dir.absolutePath); outboxDir = dir
    }

    fun outboxFor(p: Peer): File = File(outboxDir, safeName(p.name))
    private fun safeName(n: String) = n.replace(Regex("""[<>:"/\\|?*]"""), "_").trim().ifBlank { "server" }

    private val inflight = java.util.Collections.synchronizedSet(mutableSetOf<String>())

    // fajlovi iz sandučića koje ne treba ponovo slati (greška, otkazano ili zatvoreno sa X) — pamti se i poslije restarta
    private fun fkey(f: File) = "${f.path}|${f.length()}|${f.lastModified()}"
    private val ignored = java.util.Collections.synchronizedSet(
        (core.repo.setting("outbox_ignored") ?: "").lines().filter { it.isNotBlank() }.toMutableSet()
    )
    var ignoredCount by mutableStateOf(ignored.size); private set
    private fun saveIgnored() { core.repo.setSetting("outbox_ignored", ignored.joinToString("\n")); ignoredCount = ignored.size }
    private fun ignoreIfOutbox(f: File) {
        if (f.path.startsWith(outboxDir.path) && f.isFile) { ignored += fkey(f); saveIgnored() }
    }
    /** „Pokušaj ponovo": preskočeni fajlovi iz sandučića opet idu na slanje. */
    fun retryIgnored() { ignored.clear(); saveIgnored(); inflight.clear(); seen.clear() }
    private val seen = HashMap<String, Pair<Long, Long>>()   // putanja → (veličina, od kad je takva)
    private val SKIP = Regex("""(?i)\.(part|tmp|temp|crdownload|!qb|partial|bak)$""")

    /** Fajl je gotov kad mu se veličina ne mijenja 15 s i niko ga ne drži otvorenog (preimenovanje uspije). */
    private fun ready(f: File): Boolean {
        val now = System.currentTimeMillis()
        val prev = seen[f.path]
        if (prev == null || prev.first != f.length()) { seen[f.path] = f.length() to now; return false }
        if (now - prev.second < 15_000) return false
        val probe = File(f.path + ".tpcheck")
        if (!f.renameTo(probe)) return false
        probe.renameTo(f)
        return f.isFile
    }

    fun startOutbox() {
        scope.launch(Dispatchers.IO) {
            var lastFind = 0L
            while (isActive) {
                runCatching {
                    if (System.currentTimeMillis() - lastFind > 60_000) {
                        lastFind = System.currentTimeMillis()
                        val found = Transfer.findPeers(1500)
                        if (found.isNotEmpty() || peers.isEmpty()) peers = found.sortedBy { it.name.lowercase() }
                    }
                    for (p in peers) {
                        val box = outboxFor(p)
                        for ((sub, kind) in listOf("Filmovi" to FolderKind.MOVIES, "Serije" to FolderKind.SHOWS)) {
                            val root = File(box, sub).apply { mkdirs() }
                            val ready = root.walkTopDown().filter { it.isFile && !SKIP.containsMatchIn(it.name) && !it.name.endsWith(".tpcheck") }
                                .filter { f -> f.path !in inflight && fkey(f) !in ignored && ready(f) }.toList()
                            // grupiši po prvom folderu ispod Filmovi/Serije (cijela serija/film = jedan red u prenosima)
                            ready.groupBy { f -> root.toPath().relativize(f.toPath()).let { r -> if (r.nameCount > 1) r.getName(0).toString() else f.name } }
                                .forEach { (group, fs) ->
                                    val list = fs.sortedBy { it.path }.map { f -> f to root.toPath().relativize(f.toPath()).toString().replace('\\', '/') }
                                    inflight += fs.map { it.path }
                                    val title = if (fs.size == 1) fs[0].name else "$group (${fs.size} fajlova)"
                                    enqueue(title, p, kind, list, onDone = {
                                        fs.forEach { inflight -= it.path }
                                    }) { f ->
                                        // poslato → obriši lokalno i prazne foldere (ne i Filmovi/Serije)
                                        f.delete(); seen.remove(f.path); inflight -= f.path
                                        var d = f.parentFile
                                        while (d != null && d != root && d.listFiles()?.isEmpty() == true) { d.delete(); d = d.parentFile }
                                    }
                                }
                        }
                    }
                    // neuspjelo/otkazano ostaje „preskočeno" dok ne klikneš „Pokušaj ponovo" (nema slanja u krug)
                    jobs.filter { it.state == SendJob.State.FAILED || it.state == SendJob.State.CANCELLED }
                        .flatMap { it.files }.forEach { inflight -= it.first.path }
                }.onFailure { Log.e("sanducic", it) }
                delay(10_000)
            }
        }
    }
}
