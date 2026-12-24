package kb.core

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okio.BufferedSink
import java.io.File
import java.io.InputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** Drugi Tribe Play server na mreži (npr. telefon), pronađen UDP broadcast-om. */
/** [blocked] = taj server radi u režimu „Samo odobreni" i ovaj uređaj još nije odobren. */
data class Peer(val name: String, val ip: String, val port: Int, val version: String, val blocked: Boolean = false)

/**
 * Prenos fajlova između Tribe Play servera.
 * Prijem: PUT /api/upload?kind=movie|show&rel=<putanja>&size=N → fajl ide u folder biblioteke tog tipa.
 * Slanje: [send] strimuje fajl sa diska (bez učitavanja u memoriju) i javlja napredak.
 */
class Transfer(private val core: KbCore) {

    /** Gdje da se naprave folderi kad biblioteka nema folder tog tipa (telefon: /sdcard/Movies/TribePlay). */
    @Volatile var defaultBase: File? = null

    // ------------------------------------------------------------ prijem

    private val active = AtomicInteger(0)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var scanJob: Job? = null

    sealed class Result {
        data class Ok(val file: File) : Result()
        data class Exists(val file: File) : Result()
        data class Error(val code: Int, val message: String) : Result()
    }

    /** Odredišni folder biblioteke za tip; ako ga nema, napravi ga pod [defaultBase] i dodaj u biblioteku. */
    @Synchronized
    fun targetRoot(kind: FolderKind): File? {
        val folders = core.repo.folders()
        // samo folderi u koje se smije pisati (SD kartica na Androidu 6–9 je aplikacijama samo za čitanje)
        fun ok(f: File) = f.isDirectory && f.canWrite()
        folders.filter { it.kind == kind }.map { File(it.path) }.filter(::ok).maxByOrNull { it.usableSpace }?.let { return it }
        // serija bez foldera za serije → u folder filmova (miješani folder prepoznaje epizode po imenu)
        if (kind == FolderKind.SHOWS) folders.map { File(it.path) }.filter(::ok).maxByOrNull { it.usableSpace }?.let { return it }
        val base = defaultBase ?: return null
        val dir = File(base, if (kind == FolderKind.MOVIES) "Filmovi" else "Serije")
        if (!dir.isDirectory && !dir.mkdirs()) return null
        if (folders.none { File(it.path).absoluteFile == dir.absoluteFile }) core.repo.addFolder(dir.absolutePath, kind)
        core.library.notifyChanged()
        return dir
    }

    fun freeSpace(kind: FolderKind): Long? = targetRoot(kind)?.usableSpace

    /** Sigurna relativna putanja: bez „..", apsolutnih putanja i nedozvoljenih znakova. */
    private fun safeRel(rel: String): String? {
        val parts = rel.replace('\\', '/').split('/')
            .map { p -> p.trim().replace(BAD_CHARS, "_").trimEnd('.', ' ') }
            .filter { it.isNotEmpty() && it != "." && it != ".." }
        if (parts.isEmpty()) return null
        return parts.joinToString(File.separator)
    }

    /** Već postoji isti fajl (ime + veličina)? Pošiljalac pita prije slanja da ne šalje uzalud. */
    fun exists(kind: FolderKind, rel: String, size: Long): Boolean = duplicate(kind, rel, size) != null

    /**
     * Isti fajl bilo gdje na ovom serveru: ista putanja u BILO KOM folderu biblioteke (ne samo onom sa najviše mjesta —
     * kad postoje i interna memorija i SD kartica), ili isto ime + veličina bilo gdje u biblioteci.
     */
    fun duplicate(kind: FolderKind, rel: String, size: Long): File? {
        if (size < 0) return null
        val r = safeRel(rel) ?: return null
        core.repo.folders().map { File(File(it.path), r) }.firstOrNull { it.isFile && it.length() == size }?.let { return it }
        return runCatching { core.repo.findFile(File(r).name, size) }.getOrNull()
    }

    /**
     * Folder u kome već postoji prvi dio putanje („The Chosen" iz „The Chosen/Season 04/…") — direktno u folderu
     * biblioteke ili jedan nivo niže („Filmovi/TV Shows/The Chosen"). Samo ako se u njega smije pisati i ima mjesta.
     */
    private fun existingBase(r: String, size: Long): File? {
        val parts = r.split(File.separatorChar)
        if (parts.size < 2) return null
        val first = parts.first()
        for (f in core.repo.folders()) {
            val root = File(f.path)
            if (!root.isDirectory) continue
            val bases = listOf(root) + (root.listFiles()?.filter { it.isDirectory && !it.name.startsWith(".") } ?: emptyList())
            for (base in bases) {
                val d = File(base, first)
                if (!d.isDirectory || !d.canWrite() || base.usableSpace < size + 200L * 1024 * 1024) continue
                return base
            }
        }
        return null
    }

    fun receive(kind: FolderKind, rel: String, size: Long, body: InputStream): Result {
        if (!core.settings.acceptUploads) return Result.Error(403, "Primanje fajlova je isključeno na ovom serveru")
        val r = safeRel(rel) ?: return Result.Error(400, "Neispravno ime fajla")
        // serija/film već ima svoj folder negdje u biblioteci → dopuni BAŠ njega (ne pravi drugi folder na drugom disku)
        val root = existingBase(r, size) ?: targetRoot(kind) ?: return Result.Error(409, "Nema foldera za ${if (kind == FolderKind.MOVIES) "filmove" else "serije"}")
        val dest = File(root, r)
        if (!dest.canonicalPath.startsWith(root.canonicalPath + File.separator)) return Result.Error(400, "Neispravna putanja")
        if (dest.isFile && size >= 0 && dest.length() == size) return Result.Exists(dest)
        duplicate(kind, rel, size)?.let { return Result.Exists(it) }
        if (size > 0 && root.usableSpace < size + 200L * 1024 * 1024) return Result.Error(507, "Nema dovoljno prostora (slobodno ${root.usableSpace / (1L shl 20)} MB)")
        dest.parentFile?.mkdirs()
        val part = File(dest.path + ".part")
        active.incrementAndGet()
        try {
            part.outputStream().buffered(1 shl 17).use { out -> body.copyTo(out, 1 shl 17) }
            if (size >= 0 && part.length() != size) {
                part.delete()
                return Result.Error(400, "Prenos prekinut (${part.length()} od $size bajtova)")
            }
            if (dest.exists()) dest.delete()
            if (!part.renameTo(dest)) { part.delete(); return Result.Error(500, "Ne mogu da sačuvam fajl") }
            Log.i("Primljen fajl: ${dest.absolutePath}")
            return Result.Ok(dest)
        } catch (e: Exception) {
            part.delete()
            Log.e("upload", e)
            return Result.Error(500, e.message ?: "Greška pri prijemu")
        } finally {
            active.decrementAndGet()
            scheduleScan()
        }
    }

    /** Skeniraj tek kad se prenos smiri (više fajlova zaredom → jedno skeniranje). */
    @Synchronized
    private fun scheduleScan() {
        scanJob?.cancel()
        scanJob = scope.launch {
            delay(4000)
            while (active.get() > 0 || core.library.status.value.running) delay(2000)
            core.library.scan()
        }
    }

    // ------------------------------------------------------------ brisanje (samo Android serveri)

    /** Da li se sa mreže (stranica /upload) smiju brisati filmovi. Desktop: ne; telefon/tablet: da. */
    /** Podrazumijevano: desktop NE (tvoji filmovi), telefon/tablet DA. Vlasnik mijenja prekidačem (pamti se). */
    @Volatile var defaultAllowDelete = false
    var allowDelete: Boolean
        get() = core.repo.setting("remote_delete")?.let { it == "1" } ?: defaultAllowDelete
        set(v) = core.repo.setSetting("remote_delete", if (v) "1" else "0")

    /**
     * Upravljanje sa drugih uređaja (browser, drugi računar — npr. centralni računar): brisanje filmova na OVOM uređaju.
     * Podrazumijevano isključeno svuda — svaki server po pravilu radi samo sa svojim fajlovima.
     */
    var allowManage: Boolean
        get() = core.repo.setting("remote_manage") == "1"
        set(v) = core.repo.setSetting("remote_manage", if (v) "1" else "0")

    /** Kako se briše fajl kad briše TV/browser (desktop: u Kantu za otpatke). */
    @Volatile var remover: ((File) -> Boolean)? = null

    data class LibItem(val type: String, val id: Long, val title: String, val year: Int?, val size: Long, val poster: String?, val count: Int, val tmdbId: Int? = null)

    fun libraryList(): List<LibItem> {
        val ms = core.repo.movies().map { LibItem("movie", it.id, it.displayTitle, it.displayYear, it.fileSize, it.poster, 1, it.tmdbId) }
        val eps = core.repo.allEpisodes().groupBy { it.showId }
        val ss = core.repo.shows().map { sh ->
            val e = eps[sh.id].orEmpty()
            LibItem("show", sh.id, sh.displayTitle, sh.displayYear, e.sumOf { it.fileSize }, sh.poster, e.size, sh.tmdbId)
        }
        return (ms + ss).sortedBy { it.title.lowercase() }
    }

    /**
     * Fajlovi naslova za kopiranje na drugi uređaj: video + titlovi pored njega, sa relativnom putanjom
     * („Film (2010)/film.mkv", „Serija/Season 01/…") — folder filma/serije se zadržava.
     */
    fun titleFiles(type: String, id: Long): List<Pair<File, String>> {
        val roots = core.repo.folders().map { File(it.path).absoluteFile.normalize() }
        return when (type) {
            "movie" -> {
                val v = core.repo.movie(id)?.filePath?.let(::File) ?: return emptyList()
                val parent = v.parentFile
                val prefix = if (parent != null && parent.absoluteFile.normalize() !in roots) parent.name + "/" else ""
                (listOf(v) + companions(v)).map { it to prefix + it.name }
            }
            "show" -> {
                val sh = core.repo.show(id) ?: return emptyList()
                val folder = sh.folderPath.takeIf { "::" !in it }?.let(::File)
                val name = folder?.name ?: (sh.displayTitle + (sh.displayYear?.let { " ($it)" } ?: ""))
                core.repo.episodes(id).sortedWith(compareBy({ it.season }, { it.episode })).flatMap { e ->
                    val v = File(e.filePath)
                    (listOf(v) + companions(v)).map { f ->
                        val rel = if (folder != null && f.absolutePath.startsWith(folder.absolutePath + File.separator))
                            folder.toPath().relativize(f.toPath()).toString().replace('\\', '/')
                        else "Season %02d/%s".format(e.season, f.name)
                        f to "$name/$rel"
                    }
                }.distinctBy { it.second }
            }
            else -> emptyList()
        }.filter { it.first.isFile }
    }

    /** Briše fajlove (i titlove pored njih) pa prazne foldere do korijena biblioteke. Vraća null ili poruku greške. */
    fun delete(type: String, id: Long, fromTv: Boolean = false): String? {
        if (fromTv && !allowDelete) return "Brisanje sa televizora je isključeno na ovom serveru"
        if (!fromTv && !allowManage) return "Ovaj uređaj ne dozvoljava brisanje sa drugih uređaja (podešavanje „Upravljanje sa drugih uređaja”)"
        return deleteTitle(type, id, remover ?: { if (it.isDirectory) it.deleteRecursively() else it.delete() })
    }

    /**
     * Briše film ili seriju: fajlove (+ titlove pored njih), prazne foldere i zapis u biblioteci.
     * [remove] = kako se briše fajl (na desktopu: u Kantu za otpatke). Vraća null ili poruku greške.
     */
    fun deleteTitle(type: String, id: Long, remove: (File) -> Boolean): String? {
        val roots = core.repo.folders().map { File(it.path).canonicalFile }
        fun inLib(f: File) = roots.any { r -> f.canonicalPath.startsWith(r.path + File.separator) }
        val files: List<File> = when (type) {
            "movie" -> listOfNotNull(core.repo.movie(id)?.filePath?.let(::File))
            "show" -> core.repo.episodes(id).map { File(it.filePath) }
            else -> return "Nepoznat tip"
        }
        if (files.isEmpty()) return "Nije pronađeno"
        // fajla više nema (npr. bio na staroj SD kartici) → nema šta brisati sa diska, samo zapis u biblioteci
        val gone = files.filter { !it.exists() }
        if (gone.size == files.size) return dropRecords(type, id, "fajlova nema na disku")
        if (files.any { it.exists() && !inLib(it) }) return "Fajl nije u folderu biblioteke"
        // naslov ima svoj folder (Film (2010)\…, Serija\Season 01\…) bez drugih videa → briši cijeli folder (i .nfo, slike…)
        val own: File? = run {
            val cand = when (type) {
                "movie" -> files.first().parentFile
                else -> core.repo.show(id)?.folderPath?.takeIf { "::" !in it }?.let(::File)
            } ?: return@run null
            if (!inLib(cand) || roots.any { it == cand.canonicalFile }) return@run null
            val mine = files.map { it.canonicalPath }.toSet()
            val others = cand.walkTopDown().any { it.isFile && it.extension.lowercase() in VIDEO_EXT && it.canonicalPath !in mine }
            if (others) null else cand
        }
        if (own != null) {
            if (!remove(own)) return "Ne mogu da obrišem folder ${own.name}"
            own.parentFile?.let { p -> var d: File? = p; while (d != null && inLib(d) && d.listFiles()?.isEmpty() == true) { d.delete(); d = d.parentFile } }
        }
        val dirs = mutableSetOf<File>()
        // serija spojena iz više foldera: fajlovi van „svog" foldera se brišu pojedinačno
        val ownPath = own?.canonicalPath?.let { it + File.separator }
        for (v in files) {
            if (!v.exists() || (ownPath != null && v.canonicalPath.startsWith(ownPath))) continue
            (listOf(v) + companions(v)).forEach { f -> if (f.exists() && !remove(f)) return "Ne mogu da obrišem ${f.name}" }
            v.parentFile?.let { dirs += it }
        }
        // prazni folderi (sezone, folder filma/serije) — ne diraj korijen biblioteke
        for (d in dirs.sortedByDescending { it.path.length }) {
            var cur: File? = d
            while (cur != null && inLib(cur) && cur.listFiles()?.isEmpty() == true) {
                cur.delete(); cur = cur.parentFile
            }
        }
        return dropRecords(type, id, "${files.size} fajlova")
    }

    /** Briše zapis naslova iz biblioteke (fajlovi su već obrisani ili ih nema). */
    private fun dropRecords(type: String, id: Long, note: String): String? {
        when (type) {
            "movie" -> core.repo.deleteMovie(id)
            else -> { core.repo.episodes(id).forEach { core.repo.deleteEpisode(it.id) }; core.repo.deleteEmptyShows() }
        }
        core.library.notifyChanged()
        Log.i("Obrisano: $type $id ($note)")
        return null
    }

    // ------------------------------------------------------------ slanje

    private val http = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        // stalna oznaka uređaja (telefon-server: Android ID) — drugi server ga prepozna i kad mu ruter da novu IP adresu
        .addInterceptor { ch ->
            val id = LanSweep.deviceId
            ch.proceed(if (id.isBlank()) ch.request() else ch.request().newBuilder().header("X-TP-Device", id).build())
        }
        .build()

    /** Pošalji jedan fajl; [onBytes] dobija ukupno poslato. Vraća null ako je ok, inače poruku greške. */
    fun send(peer: Peer, file: File, kind: FolderKind, rel: String, cancelled: () -> Boolean, onBytes: (Long) -> Unit): String? {
        val q = "kind=${if (kind == FolderKind.MOVIES) "movie" else "show"}&size=${file.length()}&rel=" +
            URLEncoder.encode(rel.replace('\\', '/'), "UTF-8").replace("+", "%20")
        val body = object : RequestBody() {
            override fun contentType() = "application/octet-stream".toMediaType()
            override fun contentLength() = file.length()
            override fun writeTo(sink: BufferedSink) {
                val buf = ByteArray(1 shl 17)
                var sent = 0L
                var last = 0L
                file.inputStream().use { inp ->
                    while (true) {
                        if (cancelled()) throw java.io.IOException("Otkazano")
                        val n = inp.read(buf)
                        if (n < 0) break
                        sink.write(buf, 0, n)
                        sent += n
                        val now = System.nanoTime()
                        if (now - last > 200_000_000) { onBytes(sent); last = now }
                    }
                }
                onBytes(sent)
            }
        }
        val req = Request.Builder().url("http://${peer.ip}:${peer.port}/api/upload?$q").put(body).build()
        return try {
            http.newCall(req).execute().use { r ->
                if (r.isSuccessful) null else (r.body?.string()?.take(200)?.ifBlank { null } ?: "Greška ${r.code}")
            }
        } catch (e: Exception) {
            if (cancelled()) "Otkazano" else (e.message ?: "Veza prekinuta")
        }
    }

    /** true ako prijemnik već ima taj fajl. */
    fun peerHas(peer: Peer, kind: FolderKind, rel: String, size: Long): Boolean = runCatching {
        val q = "kind=${if (kind == FolderKind.MOVIES) "movie" else "show"}&size=$size&rel=" +
            URLEncoder.encode(rel.replace('\\', '/'), "UTF-8").replace("+", "%20")
        http.newCall(Request.Builder().url("http://${peer.ip}:${peer.port}/api/upload/check?$q").build()).execute().use {
            it.isSuccessful && it.body?.string() == "exists"
        }
    }.getOrDefault(false)

    /** Pitaj server ima li mjesta / prima li fajlove. */
    fun peerInfo(peer: Peer): UploadInfo? = runCatching {
        http.newCall(Request.Builder().url("http://${peer.ip}:${peer.port}/api/upload/info").build()).execute().use { r ->
            if (!r.isSuccessful) return null
            val o = kotlinx.serialization.json.Json.parseToJsonElement(r.body!!.string()) as kotlinx.serialization.json.JsonObject
            fun l(k: String) = (o[k] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toLongOrNull()
            UploadInfo(
                accept = (o["accept"] as? kotlinx.serialization.json.JsonPrimitive)?.content == "true",
                freeMovies = l("freeMovies"), freeShows = l("freeShows"),
            )
        }
    }.getOrNull()

    data class UploadInfo(val accept: Boolean, val freeMovies: Long?, val freeShows: Long?)

    /** Biblioteka drugog servera: (smije li se brisati sa drugih uređaja, naslovi). null = server ne odgovara. */
    fun peerLibrary(peer: Peer): Pair<Boolean, List<LibItem>>? = runCatching {
        http.newCall(Request.Builder().url("http://${peer.ip}:${peer.port}/api/library/list").build()).execute().use { r ->
            if (!r.isSuccessful) return null
            val o = kotlinx.serialization.json.Json.parseToJsonElement(r.body!!.string()) as kotlinx.serialization.json.JsonObject
            fun kotlinx.serialization.json.JsonObject.s(k: String) = (this[k] as? kotlinx.serialization.json.JsonPrimitive)?.takeIf { it !is kotlinx.serialization.json.JsonNull }?.content
            val allow = o.s("allowDelete") == "true"
            val items = (o["items"] as? kotlinx.serialization.json.JsonArray).orEmpty().mapNotNull { e ->
                val x = e as? kotlinx.serialization.json.JsonObject ?: return@mapNotNull null
                LibItem(x.s("type") ?: return@mapNotNull null, x.s("id")?.toLongOrNull() ?: return@mapNotNull null, x.s("title") ?: "",
                    x.s("year")?.toIntOrNull(), x.s("size")?.toLongOrNull() ?: 0L, null, x.s("count")?.toIntOrNull() ?: 1, x.s("tmdbId")?.toIntOrNull())
            }
            allow to items
        }
    }.getOrNull()

    /** Spisak fajlova naslova na drugom serveru: (relativna putanja, veličina). null = server ne odgovara / starija verzija. */
    fun peerFiles(peer: Peer, type: String, id: Long): List<Pair<String, Long>>? = runCatching {
        http.newCall(Request.Builder().url("http://${peer.ip}:${peer.port}/api/library/files/$type/$id").build()).execute().use { r ->
            if (!r.isSuccessful) return null
            val a = kotlinx.serialization.json.Json.parseToJsonElement(r.body!!.string()) as kotlinx.serialization.json.JsonArray
            a.map { e ->
                val o = e as kotlinx.serialization.json.JsonObject
                (o["rel"] as kotlinx.serialization.json.JsonPrimitive).content to (o["size"] as kotlinx.serialization.json.JsonPrimitive).content.toLong()
            }
        }
    }.getOrNull()

    /** Preuzmi n-ti fajl naslova sa drugog servera u [out] (preko .part). null = ok, inače poruka. */
    fun download(peer: Peer, type: String, id: Long, n: Int, out: File, cancelled: () -> Boolean, onBytes: (Long) -> Unit): String? {
        val part = File(out.path + ".part")
        return try {
            http.newCall(Request.Builder().url("http://${peer.ip}:${peer.port}/api/library/file/$type/$id/$n").build()).execute().use { r ->
                if (!r.isSuccessful) return r.body?.string()?.take(200)?.ifBlank { null } ?: "Greška ${r.code}"
                out.parentFile?.mkdirs()
                val len = r.body?.contentLength() ?: -1
                val buf = ByteArray(1 shl 17); var got = 0L; var last = 0L
                r.body!!.byteStream().use { inp -> part.outputStream().buffered(1 shl 17).use { o ->
                    while (true) {
                        if (cancelled()) throw java.io.IOException("Otkazano")
                        val k = inp.read(buf); if (k < 0) break
                        o.write(buf, 0, k); got += k
                        val now = System.nanoTime(); if (now - last > 200_000_000) { onBytes(got); last = now }
                    }
                } }
                onBytes(got)
                if (len >= 0 && part.length() != len) { part.delete(); return "Prenos prekinut (${part.length()} od $len bajtova)" }
                if (out.exists()) out.delete()
                if (!part.renameTo(out)) { part.delete(); return "Ne mogu da sačuvam ${out.name}" }
                null
            }
        } catch (e: Exception) {
            part.delete()
            if (cancelled()) "Otkazano" else (e.message ?: "Veza prekinuta")
        }
    }

    /** Briše naslov na drugom serveru. null = obrisano, inače poruka. */
    fun peerDelete(peer: Peer, type: String, id: Long): String? = runCatching {
        http.newCall(Request.Builder().url("http://${peer.ip}:${peer.port}/api/library/$type/$id").delete().build()).execute().use { r ->
            if (r.isSuccessful) null else (r.body?.string()?.takeIf { it.isNotBlank() } ?: "Greška ${r.code}")
        }
    }.getOrElse { "Server ne odgovara" }

    companion object {
        private val BAD_CHARS = Regex("""[<>:"|?*\x00-\x1F]""")

        /** Pronađi druge Tribe Play servere (bez sebe). */
        fun findPeers(timeoutMs: Int = 1500, withBlocked: Boolean = false): List<Peer> {
            val mine = Net.lanAddresses().toSet() + "127.0.0.1"
            val found = LinkedHashMap<String, Peer>()
            runCatching {
                DatagramSocket().use { s ->
                    s.broadcast = true
                    s.soTimeout = 300
                    val msg = "KB_DISCOVER".toByteArray()
                    val targets = buildSet {
                        add(InetAddress.getByName("255.255.255.255"))
                        Net.lans().forEach { lan ->
                            lan.iface.interfaceAddresses.firstOrNull { it.address == lan.address }?.broadcast?.let { add(it) }
                        }
                    }
                    targets.forEach { runCatching { s.send(DatagramPacket(msg, msg.size, it, Discovery.PORT)) } }
                    val end = System.currentTimeMillis() + timeoutMs
                    val buf = ByteArray(512)
                    while (System.currentTimeMillis() < end) {
                        val p = DatagramPacket(buf, buf.size)
                        try { s.receive(p) } catch (_: java.net.SocketTimeoutException) { continue }
                        val parts = String(p.data, 0, p.length, Charsets.UTF_8).split('|')
                        val ip = p.address.hostAddress
                        if (parts.size >= 3 && parts[0] == "KB_SERVER" && ip !in mine) {
                            found[ip] = Peer(parts[1], ip, parts[2].toIntOrNull() ?: 8696, parts.getOrElse(3) { "" })
                        }
                    }
                }
            }
            // zaključani telefoni/tableti ne odgovaraju na broadcast → potraži ih direktno po mreži
            runCatching {
                LanSweep.find(8696, skip = found.keys + mine, withBlocked = withBlocked).forEach { h ->
                    found[h.ip] = Peer(h.name, h.ip, h.port, h.version, h.blocked)
                }
            }
            return found.values.toList()
        }

        /** Titlovi pored videa (isto ime, .srt/.ass/…): šalju se zajedno sa filmom. */
        fun companions(video: File): List<File> {
            val base = video.nameWithoutExtension.lowercase()
            return video.parentFile?.listFiles()?.filter {
                it.isFile && it != video && it.extension.lowercase() in SUB_EXT && it.name.lowercase().startsWith(base)
            }.orEmpty()
        }

        private val SUB_EXT = setOf("srt", "ass", "ssa", "sub", "vtt", "idx")
        val VIDEO_EXT = setOf("mkv", "mp4", "avi", "m4v", "mov", "wmv", "ts", "m2ts", "webm", "mpg", "mpeg", "flv", "vob")
    }
}
