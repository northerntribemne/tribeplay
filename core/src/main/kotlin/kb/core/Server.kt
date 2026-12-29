package kb.core

import io.ktor.http.*
import io.ktor.serialization.kotlinx.json.*
import io.ktor.server.application.*
import io.ktor.server.cio.*
import io.ktor.server.engine.*
import io.ktor.server.http.content.*
import io.ktor.server.plugins.autohead.*
import io.ktor.server.plugins.contentnegotiation.*
import io.ktor.server.plugins.origin
import io.ktor.server.plugins.partialcontent.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.json.Json
import java.io.File

sealed class ServerState {
    data object Stopped : ServerState()
    data class Running(val port: Int) : ServerState()
    data class Failed(val message: String) : ServerState()
}

/** HTTP server: JSON API za TV aplikaciju, strim fajlova, slike, titlovi i DLNA. */
class MediaServer(private val core: KbCore) {
    private var engine: EmbeddedServer<*, *>? = null
    private val _state = MutableStateFlow<ServerState>(ServerState.Stopped)
    val state: StateFlow<ServerState> = _state
    private val repo get() = core.repo

    private val json = Json { encodeDefaults = true; explicitNulls = false; ignoreUnknownKeys = true }

    @Synchronized
    fun start(port: Int) {
        stop()
        try {
            val e = embeddedServer(CIO, port = port, host = "0.0.0.0") { module() }
            e.start(wait = false)
            engine = e
            _state.value = ServerState.Running(port)
            Log.i("Server pokrenut na portu $port")
        } catch (t: Throwable) {
            Log.e("server start", t)
            _state.value = ServerState.Failed(
                if (t is java.net.BindException) "Port $port je zauzet" else (t.message ?: "Server nije pokrenut")
            )
        }
    }

    @Synchronized
    fun stop() {
        engine?.let { runCatching { it.stop(300, 1500) } }
        engine = null
        _state.value = ServerState.Stopped
    }

    private fun Application.module() {
        install(ContentNegotiation) { json(json) }
        install(PartialContent)
        install(AutoHeadResponse)
        intercept(ApplicationCallPipeline.Setup) {
            // kratke provjere (pretraga servera po mreži, slobodan prostor) ne bude telefon u štedljivom režimu
            if (call.request.path() in PASSIVE) { proceed(); return@intercept }
            core.onActivity?.invoke(core.activeRequests.incrementAndGet())
            try { proceed() } finally { core.onActivity?.invoke(core.activeRequests.decrementAndGet()) }
        }
        intercept(ApplicationCallPipeline.Monitoring) {
            val ua = call.request.headers[HttpHeaders.UserAgent]
            if (!core.access.check(call.request.origin.remoteAddress, ua, call.request.headers["X-TP-Device"])) {
                call.respondText("Ovaj uređaj nije odobren na Tribe Play serveru „${core.settings.serverName}”.", status = HttpStatusCode.Forbidden)
                finish()
                return@intercept
            }
            core.devices.touch(call.request.origin.remoteAddress, ua)
        }
        routing {
            get("/") { call.respondText("Tribe Play server radi (v$KB_VERSION).", ContentType.Text.Plain) }
            get("/api/info") { call.respond(info()) }
            get("/api/home") { call.respond(home()) }
            get("/api/movies") { call.respond(movieCards()) }
            get("/api/shows") { call.respond(showCards()) }
            get("/api/movies/{id}") {
                val dto = call.parameters["id"]?.toLongOrNull()?.let { movieDto(it) }
                    ?: return@get call.respond(HttpStatusCode.NotFound)
                call.respond(dto)
            }
            get("/api/shows/{id}") {
                val dto = call.parameters["id"]?.toLongOrNull()?.let { showDto(it) }
                    ?: return@get call.respond(HttpStatusCode.NotFound)
                call.respond(dto)
            }
            get("/api/episodes/{id}") {
                val ep = call.parameters["id"]?.toLongOrNull()?.let { repo.episode(it) }
                    ?: return@get call.respond(HttpStatusCode.NotFound)
                call.respond(episodeDto(ep, repo.progressAll()))
            }
            get("/api/search") {
                val q = NameParser.norm(call.request.queryParameters["q"] ?: "")
                if (q.isBlank()) return@get call.respond(emptyList<CardDto>())
                val p = repo.progressAll()
                val m = repo.movies().filter { NameParser.norm(it.displayTitle).contains(q) || NameParser.norm(it.originalTitle ?: "").contains(q) }
                    .map { movieCard(it, p) }
                val s = repo.shows().filter { NameParser.norm(it.displayTitle).contains(q) || NameParser.norm(it.originalTitle ?: "").contains(q) }
                    .map { showCard(it) }
                call.respond((m + s).take(60))
            }
            post("/api/progress") {
                val p = call.receive<ProgressDto>()
                repo.saveProgress(p.key, p.positionMs, p.durationMs)
                core.library.notifyChanged()
                call.respond(HttpStatusCode.NoContent)
            }
            post("/api/watched") {
                val w = call.receive<WatchedDto>()
                repo.setWatched(w.key, w.watched)
                core.library.notifyChanged()
                call.respond(HttpStatusCode.NoContent)
            }
            get("/api/stream/{kind}/{id}") { stream(call) }
            get("/api/subs/{kind}/{id}/{idx}") {
                val file = mediaFile(call.parameters["kind"], call.parameters["id"]?.toLongOrNull())
                    ?: return@get call.respond(HttpStatusCode.NotFound)
                val sub = Subs.find(file).getOrNull(call.parameters["idx"]?.toIntOrNull() ?: -1)
                    ?: return@get call.respond(HttpStatusCode.NotFound)
                if (call.request.queryParameters["vtt"] != null) {
                    call.respondText(Subs.toVtt(Subs.readText(sub.file), sub.format), ContentType.parse("text/vtt").withCharset(Charsets.UTF_8))
                    return@get
                }
                val ct = ContentType.parse(sub.mime).withCharset(Charsets.UTF_8)
                call.respondText(Subs.readText(sub.file), ct)
            }
            // ugrađeni tekstualni titlovi iz MKV-a (za browser na TV-u)
            get("/api/fix/search") {
                val q = call.request.queryParameters
                val text = q["q"]?.trim().orEmpty()
                if (text.isEmpty()) return@get call.respondText("[]", ContentType.Application.Json)
                val year = q["year"]?.toIntOrNull()
                val show = q["type"] == "show"
                val r = withContext(Dispatchers.IO) {
                    runCatching {
                        val t = core.tmdb
                        val hits = if (show) t.searchShows(text, year) else t.searchMovies(text, year)
                        if (hits.isEmpty() && year != null) (if (show) t.searchShows(text, null) else t.searchMovies(text, null)) else hits
                    }
                }
                r.onFailure { return@get call.respondText(it.message ?: "Greška pretrage", status = HttpStatusCode.BadRequest) }
                val arr = kotlinx.serialization.json.buildJsonArray {
                    r.getOrThrow().take(20).forEach { h ->
                        add(kotlinx.serialization.json.buildJsonObject {
                            put("id", kotlinx.serialization.json.JsonPrimitive(h.id))
                            put("title", kotlinx.serialization.json.JsonPrimitive(h.title))
                            put("originalTitle", kotlinx.serialization.json.JsonPrimitive(h.originalTitle))
                            put("year", kotlinx.serialization.json.JsonPrimitive(h.year))
                            put("overview", kotlinx.serialization.json.JsonPrimitive(h.overview))
                            put("poster", kotlinx.serialization.json.JsonPrimitive(h.posterUrl))
                        })
                    }
                }
                call.respondText(arr.toString(), ContentType.Application.Json)
            }
            post("/api/fix") {
                val q = call.request.queryParameters
                val id = q["id"]?.toLongOrNull() ?: return@post call.respond(HttpStatusCode.BadRequest)
                val tmdbId = q["tmdbId"]?.toIntOrNull() ?: return@post call.respond(HttpStatusCode.BadRequest)
                val r = runCatching { if (q["type"] == "show") core.library.fixShow(id, tmdbId) else core.library.fixMovie(id, tmdbId) }
                if (r.isSuccess) call.respondText("ok") else call.respondText(r.exceptionOrNull()?.message ?: "Greška", status = HttpStatusCode.BadRequest)
            }
            get("/api/storage") {
                val vols = withContext(Dispatchers.IO) { Storage.volumes(repo) }
                call.respondText(
                    kotlinx.serialization.json.buildJsonArray {
                        vols.forEach { v ->
                            add(kotlinx.serialization.json.buildJsonObject {
                                put("label", kotlinx.serialization.json.JsonPrimitive(v.label))
                                put("total", kotlinx.serialization.json.JsonPrimitive(v.total))
                                put("free", kotlinx.serialization.json.JsonPrimitive(v.free))
                                put("libraryBytes", kotlinx.serialization.json.JsonPrimitive(v.libraryBytes))
                                put("titles", kotlinx.serialization.json.JsonPrimitive(v.titles))
                            })
                        }
                    }.toString(), ContentType.Application.Json
                )
            }
            get("/api/peers") {
                val peers = withContext(Dispatchers.IO) { Transfer.findPeers(1200) }
                val me = Net.localAddressFor(java.net.InetAddress.getByName(call.request.origin.remoteAddress.takeIf { it != "localhost" } ?: "127.0.0.1"))
                fun j(n: String, ip: String, port: Int, self: Boolean) =
                    "{\"name\":\"${n.replace("\\", "").replace("\"", "'")}\",\"ip\":\"$ip\",\"port\":$port,\"self\":$self}"
                val all = listOf(j(core.settings.serverName, me, core.settings.port, true)) + peers.map { j(it.name, it.ip, it.port, false) }
                call.respondText(all.joinToString(",", "[", "]"), ContentType.Application.Json)
            }
            get("/api/embsubs/{kind}/{id}") {
                val kind = call.parameters["kind"]; val id = call.parameters["id"]
                val file = mediaFile(kind, id?.toLongOrNull()) ?: return@get call.respond(HttpStatusCode.NotFound)
                val list = withContext(Dispatchers.IO) { MkvSubs.tracks(file) }
                call.respondText(
                    list.joinToString(",", "[", "]") { t ->
                        "{\"index\":${t.index},\"language\":\"${t.language.replace("\"", "")}\",\"label\":\"${t.label.replace("\\", "").replace("\"", "'")}\"," +
                            "\"default\":${t.default},\"url\":\"/api/embsub/$kind/$id/${t.index}\"}"
                    }, ContentType.Application.Json
                )
            }
            // zvukovi u fajlu za web plejer; POST ?sel=eng.0 pamti izbor za film, odnosno cijelu seriju
            get("/api/audio/{kind}/{id}") {
                val kind = call.parameters["kind"]; val id = call.parameters["id"]?.toLongOrNull()
                val file = mediaFile(kind, id) ?: return@get call.respond(HttpStatusCode.NotFound)
                val list = withContext(Dispatchers.IO) { core.webAudio.options(kind, id!!, file) }
                call.respondText(kotlinx.serialization.json.buildJsonArray {
                    list.forEach { o -> add(kotlinx.serialization.json.buildJsonObject {
                        put("sel", kotlinx.serialization.json.JsonPrimitive(o.sel))
                        put("label", kotlinx.serialization.json.JsonPrimitive(o.label))
                        put("current", kotlinx.serialization.json.JsonPrimitive(o.current))
                    }) }
                }.toString(), ContentType.Application.Json)
            }
            post("/api/audio/{kind}/{id}") {
                val kind = call.parameters["kind"]; val id = call.parameters["id"]?.toLongOrNull()
                val file = mediaFile(kind, id) ?: return@post call.respond(HttpStatusCode.NotFound)
                val ok = withContext(Dispatchers.IO) { core.webAudio.save(kind, id!!, file, call.request.queryParameters["sel"] ?: "") }
                call.respond(if (ok) HttpStatusCode.NoContent else HttpStatusCode.BadRequest)
            }
            get("/api/embsub/{kind}/{id}/{idx}") {
                val file = mediaFile(call.parameters["kind"], call.parameters["id"]?.toLongOrNull()) ?: return@get call.respond(HttpStatusCode.NotFound)
                val idx = call.parameters["idx"]?.toIntOrNull() ?: -1
                val vtt = withContext(Dispatchers.IO) { runCatching { MkvSubs.vtt(file, idx, File(core.dataDir, "subcache")) }.onFailure { Log.e("embsub", it) }.getOrNull() }
                    ?: return@get call.respond(HttpStatusCode.NotFound)
                call.respondText(vtt, ContentType.parse("text/vtt").withCharset(Charsets.UTF_8))
            }
            get("/api/tmdb/{type}/{id}") {
                val type = call.parameters["type"]?.takeIf { it == "movie" || it == "show" } ?: return@get call.respond(HttpStatusCode.NotFound)
                val tid = call.parameters["id"]?.toIntOrNull() ?: return@get call.respond(HttpStatusCode.NotFound)
                val dto = withContext(Dispatchers.IO) { core.library.tmdbInfo(type, tid) } ?: return@get call.respond(HttpStatusCode.NotFound)
                call.respond(dto)
            }
            get("/api/person/{id}") {
                val pid = call.parameters["id"]?.toIntOrNull() ?: return@get call.respond(HttpStatusCode.NotFound)
                val dto = withContext(Dispatchers.IO) { personDto(pid) } ?: return@get call.respond(HttpStatusCode.NotFound)
                call.respond(dto)
            }
            post("/api/favorite") {
                val f = call.receive<FavoriteDto>()
                if (f.favorite && f.key.startsWith("p:")) withContext(Dispatchers.IO) { runCatching { f.key.drop(2).toIntOrNull()?.let { core.library.personDetails(it) } } }
                repo.setFavorite(f.key, f.favorite)
                core.library.notifyChanged()
                call.respond(HttpStatusCode.NoContent)
            }
            get("/img/{name}") {
                val n = call.parameters["name"] ?: ""
                val f = File(core.imagesDir, n)
                if (!SAFE_NAME.matches(n)) return@get call.respond(HttpStatusCode.NotFound)
                // slike osoba se skidaju tek kad ih neko zatraži (p_<tmdbId>.jpg)
                if (!f.isFile) PERSON_IMG.matchEntire(n)?.let { m ->
                    val path = repo.person(m.groupValues[1].toInt())?.profile
                    if (path != null) withContext(Dispatchers.IO) { core.tmdb.download(path, "w185", f) }
                }
                if (!f.isFile) return@get call.respond(HttpStatusCode.NotFound)
                call.response.header(HttpHeaders.CacheControl, "public, max-age=2592000")
                call.respondFile(f)
            }
            // ---- prijem fajlova (slanje sa računara ili iz browser-a) ----
            get("/tv") {
                Log.i("TV web: ${call.request.origin.remoteAddress} — ${call.request.headers[HttpHeaders.UserAgent]}")
                call.response.header(HttpHeaders.CacheControl, "no-store")
                call.respondText(TV_PAGE.replace("{{NAME}}", esc(core.settings.serverName)), ContentType.Text.Html)
            }
            // čitanje onoga što su TV browseri javili (npr. LG webOS fullscreen) — i sa telefona-servera, bez kabla
            get("/api/clientlog") {
                val lines = withContext(Dispatchers.IO) { Log.tail("TV web log", call.request.queryParameters["n"]?.toIntOrNull()?.coerceIn(1, 2000) ?: 300) }
                call.respondText(lines.joinToString("\n"), ContentType.Text.Plain)
            }
            post("/api/clientlog") {
                val t = runCatching { call.receiveText() }.getOrDefault("").take(2000)
                Log.i("TV web log ${call.request.origin.remoteAddress}: $t")
                call.respond(HttpStatusCode.NoContent)
            }
            get("/upload") { call.respondText(UPLOAD_PAGE.replace("{{NAME}}", esc(core.settings.serverName)), ContentType.Text.Html) }
            get("/api/upload/info") {
                val t = core.transfer
                val (fm, fs) = withContext(Dispatchers.IO) { t.freeSpace(FolderKind.MOVIES) to t.freeSpace(FolderKind.SHOWS) }
                call.respondText(
                    "{\"accept\":${core.settings.acceptUploads},\"freeMovies\":${fm ?: "null"},\"freeShows\":${fs ?: "null"}," +
                        "\"name\":\"${core.settings.serverName.replace("\\", "").replace("\"", "'")}\"}",
                    ContentType.Application.Json
                )
            }
            get("/api/upload/check") {
                val q = call.request.queryParameters
                val kind = if (q["kind"] == "show") FolderKind.SHOWS else FolderKind.MOVIES
                val has = withContext(Dispatchers.IO) { core.transfer.exists(kind, q["rel"] ?: "", q["size"]?.toLongOrNull() ?: -1) }
                call.respondText(if (has) "exists" else "missing")
            }
            get("/api/library/list") {
                val items = withContext(Dispatchers.IO) { core.transfer.libraryList() }
                val arr = kotlinx.serialization.json.buildJsonObject {
                    put("allowDelete", kotlinx.serialization.json.JsonPrimitive(core.transfer.allowManage))
                    put("items", kotlinx.serialization.json.buildJsonArray {
                        items.forEach { i ->
                            add(kotlinx.serialization.json.buildJsonObject {
                                put("type", kotlinx.serialization.json.JsonPrimitive(i.type)); put("id", kotlinx.serialization.json.JsonPrimitive(i.id))
                                put("title", kotlinx.serialization.json.JsonPrimitive(i.title)); put("year", kotlinx.serialization.json.JsonPrimitive(i.year))
                                put("size", kotlinx.serialization.json.JsonPrimitive(i.size)); put("count", kotlinx.serialization.json.JsonPrimitive(i.count))
                                put("poster", kotlinx.serialization.json.JsonPrimitive(i.poster?.let { "/img/$it" }))
                                put("tmdbId", kotlinx.serialization.json.JsonPrimitive(i.tmdbId))
                                put("imdb", kotlinx.serialization.json.JsonPrimitive(core.imdb.of(i.type, i.tmdbId)))
                            })
                        }
                    })
                }
                call.respondText(arr.toString(), ContentType.Application.Json)
            }
            // kopiranje naslova na drugi uređaj (desktop „Pregled i brisanje" → Kopiraj na računar)
            get("/api/library/files/{type}/{id}") {
                val id = call.parameters["id"]?.toLongOrNull() ?: return@get call.respond(HttpStatusCode.BadRequest)
                val files = withContext(Dispatchers.IO) { core.transfer.titleFiles(call.parameters["type"] ?: "", id) }
                val arr = kotlinx.serialization.json.buildJsonArray {
                    files.forEach { (f, rel) -> add(kotlinx.serialization.json.buildJsonObject {
                        put("rel", kotlinx.serialization.json.JsonPrimitive(rel)); put("size", kotlinx.serialization.json.JsonPrimitive(f.length()))
                    }) }
                }
                call.respondText(arr.toString(), ContentType.Application.Json)
            }
            get("/api/library/file/{type}/{id}/{n}") {
                val id = call.parameters["id"]?.toLongOrNull() ?: return@get call.respond(HttpStatusCode.BadRequest)
                val n = call.parameters["n"]?.toIntOrNull() ?: return@get call.respond(HttpStatusCode.BadRequest)
                // samo po rednom broju iz spiska gore — nikad proizvoljna putanja
                val f = withContext(Dispatchers.IO) { core.transfer.titleFiles(call.parameters["type"] ?: "", id).getOrNull(n)?.first }
                    ?: return@get call.respond(HttpStatusCode.NotFound, "Fajl nije pronađen")
                call.respond(LocalFileContent(f, ContentType.Application.OctetStream))
            }
            delete("/api/library/{type}/{id}") {
                val id = call.parameters["id"]?.toLongOrNull() ?: return@delete call.respond(HttpStatusCode.BadRequest)
                val type = call.parameters["type"] ?: ""
                // sa samog uređaja (127.0.0.1 — npr. app „Fajlovi" na telefonu-serveru) briše vlasnik: bez provjere dozvola
                val local = call.request.origin.remoteAddress.let { it == "127.0.0.1" || it == "::1" || it == "0:0:0:0:0:0:0:1" || it == "localhost" }
                val err = withContext(Dispatchers.IO) {
                    if (local) core.transfer.deleteTitle(type, id, core.transfer.remover ?: { f -> if (f.isDirectory) f.deleteRecursively() else f.delete() })
                    else core.transfer.delete(type, id, Devices.isOurTv(call.request.headers[HttpHeaders.UserAgent] ?: ""))
                }
                if (err == null) call.respondText("ok") else call.respondText(err, status = HttpStatusCode.Forbidden)
            }
            // ukloni iz biblioteke filmove/epizode čijih fajlova više nema (npr. stara SD kartica) — samo sa samog uređaja
            post("/api/library/prune") {
                val local = call.request.origin.remoteAddress.let { it == "127.0.0.1" || it == "::1" || it == "0:0:0:0:0:0:0:1" || it == "localhost" }
                if (!local) return@post call.respond(HttpStatusCode.Forbidden)
                val n = withContext(Dispatchers.IO) { core.library.pruneMissing() }
                call.respondText(n.toString())
            }
            // „Fajlovi" javlja da je mijenjao fajlove → ponovo pregledaj biblioteku (samo sa samog uređaja)
            post("/api/library/rescan") {
                val local = call.request.origin.remoteAddress.let { it == "127.0.0.1" || it == "::1" || it == "0:0:0:0:0:0:0:1" || it == "localhost" }
                if (!local) return@post call.respond(HttpStatusCode.Forbidden)
                withContext(Dispatchers.IO) { runCatching { core.library.scan() } }
                call.respondText("ok")
            }
            put("/api/upload") {
                val q = call.request.queryParameters
                val kind = if (q["kind"] == "show") FolderKind.SHOWS else FolderKind.MOVIES
                val rel = q["rel"] ?: return@put call.respond(HttpStatusCode.BadRequest, "Nema imena fajla")
                val size = q["size"]?.toLongOrNull() ?: call.request.headers[HttpHeaders.ContentLength]?.toLongOrNull() ?: -1L
                val stream = call.receiveStream()
                when (val r = withContext(Dispatchers.IO) { core.transfer.receive(kind, rel, size, stream) }) {
                    is Transfer.Result.Ok -> call.respondText("ok", status = HttpStatusCode.Created)
                    is Transfer.Result.Exists -> call.respondText("exists", status = HttpStatusCode.OK)
                    is Transfer.Result.Error -> call.respondText(r.message, status = HttpStatusCode.fromValue(r.code))
                }
            }
            dlnaRoutes(core)
        }
    }

    // ---------------- strim ----------------

    private suspend fun stream(call: ApplicationCall) {
        val kind = call.parameters["kind"]
        val id = call.parameters["id"]?.toLongOrNull()
        val file = mediaFile(kind, id)
        if (file == null || !file.isFile) return call.respond(HttpStatusCode.NotFound)
        val title = when (kind) {
            "movie" -> repo.movie(id!!)?.displayTitle
            else -> repo.episode(id!!)?.let { ep -> "${repo.show(ep.showId)?.displayTitle ?: ""} ${ep.code}" }
        }
        core.devices.touch(call.request.origin.remoteAddress, call.request.headers[HttpHeaders.UserAgent], title)
        call.response.header("transferMode.dlna.org", "Streaming")
        call.response.header("contentFeatures.dlna.org", DLNA_FEATURES)
        call.response.header(HttpHeaders.AcceptRanges, "bytes")
        // web plejer (/tv) crta titl sam → TV ne smije da crta svoj (ni spoljni preko CaptionInfo, ni ugrađeni iz MKV-a)
        val web = call.request.queryParameters["web"] != null
        if (!web) Subs.find(file).firstOrNull()?.let {
            call.response.header("CaptionInfo.sec", "http://${call.request.host()}:${call.request.port()}/api/subs/$kind/$id/0")
        }
        val type = ContentType.parse(videoMime(file))
        val patches = if (web) withContext(Dispatchers.IO) {
            MkvSubs.hidePatches(file) + core.webAudio.patches(kind, id!!, file, call.request.queryParameters["audio"])
        } else emptyList()
        call.respond(if (patches.isEmpty()) LocalFileContent(file, type) else PatchedFileContent(file, type, patches))
    }

    fun mediaFile(kind: String?, id: Long?): File? {
        if (id == null) return null
        return when (kind) {
            "movie" -> repo.movie(id)?.filePath
            "episode" -> repo.episode(id)?.filePath
            else -> null
        }?.let { File(it) }
    }

    // ---------------- DTO ----------------

    private fun img(n: String?) = n?.let { "/img/$it" }

    private fun info() = ServerInfoDto(
        name = core.settings.serverName,
        version = KB_VERSION,
        movies = repo.movies().size,
        shows = repo.shows().size,
        episodes = repo.allEpisodes().size,
    )

    private fun movieCard(m: Movie, p: Map<String, Progress>, fav: Set<String> = emptySet(), role: String? = null): CardDto {
        val pr = p[movieKey(m.id)]
        return CardDto(
            type = "movie", id = m.id, title = m.displayTitle, year = m.displayYear, subtitle = role,
            poster = img(m.poster), backdrop = img(m.backdrop), rating = m.rating, imdb = core.imdb.of("movie", m.tmdbId),
            progress = pr?.takeIf { it.inProgress }?.fraction, watched = pr?.watched == true,
            overview = m.overview, genres = m.genres, added = m.addedAt, favorite = "m:${m.id}" in fav,
            positionMs = pr?.takeIf { it.inProgress }?.positionMs ?: 0,
            durationMs = pr?.durationMs ?: (m.runtime?.let { it * 60_000L } ?: 0),
        )
    }

    private fun showCard(s: Show, fav: Set<String> = emptySet(), role: String? = null) = CardDto(
        type = "show", id = s.id, title = s.displayTitle, year = s.displayYear,
        subtitle = role ?: plural(s.seasonCount, "sezona", "sezone", "sezona"),
        poster = img(s.poster), backdrop = img(s.backdrop), rating = s.rating, imdb = core.imdb.of("show", s.tmdbId), overview = s.overview,
        genres = s.genres, added = s.lastAdded, favorite = "s:${s.id}" in fav,
    )

    private fun movieCards(): List<CardDto> {
        val p = repo.progressAll()
        val fav = repo.favoriteKeys()
        return repo.movies().sortedBy { NameParser.norm(it.displayTitle) }.map { movieCard(it, p, fav) }
    }

    private fun showCards(): List<CardDto> {
        val fav = repo.favoriteKeys()
        return repo.shows().sortedBy { NameParser.norm(it.displayTitle) }.map { showCard(it, fav) }
    }

    private fun personImg(p: PersonRow) = if (p.profile != null) "/img/p_${p.tmdbId}.jpg" else null

    private fun peopleOf(media: String, id: Long): List<PersonRefDto> = repo.credits(media, id).map { (p, c) ->
        PersonRefDto(p.tmdbId, p.name, c.role?.takeIf { it.isNotBlank() }, c.job, personImg(p))
    }

    private fun personDto(tmdbId: Int): PersonDto? {
        val p = core.library.personDetails(tmdbId) ?: return null
        val prog = repo.progressAll()
        val fav = repo.favoriteKeys()
        val moviesById = repo.movies().associateBy { it.id }
        val showsById = repo.shows().associateBy { it.id }
        // u biblioteci: iz naše tabele uloga
        val lib = repo.personCredits(tmdbId)
            .groupBy { it.media to it.mediaId }
            .mapNotNull { (k, cs) ->
                val role = cs.mapNotNull { it.role?.takeIf { r -> r.isNotBlank() } }.distinct().joinToString(" · ").ifBlank { null }
                when (k.first) {
                    "m" -> moviesById[k.second]?.let { movieCard(it, prog, fav, role) }
                    else -> showsById[k.second]?.let { showCard(it, fav, role) }
                }
            }
            .sortedByDescending { it.year ?: 0 }
        // filmografija sa TMDB-a, uz oznaku šta imamo
        val byTmdbMovie = moviesById.values.filter { it.tmdbId != null }.associateBy { it.tmdbId!! }
        val byTmdbShow = showsById.values.filter { it.tmdbId != null }.associateBy { it.tmdbId!! }
        val films = core.library.filmography(tmdbId).map { f ->
            CreditDto(
                f.type, f.tmdbId, f.title, f.year, f.poster?.let { "https://image.tmdb.org/t/p/w185$it" }, f.role,
                if (f.type == "movie") byTmdbMovie[f.tmdbId]?.id else byTmdbShow[f.tmdbId]?.id,
            )
        }
        return PersonDto(
            id = p.tmdbId, name = p.name, image = personImg(p), biography = p.bio, birthday = p.birthday,
            deathday = p.deathday, place = p.place, department = p.knownFor, favorite = "p:$tmdbId" in fav,
            library = lib, filmography = films,
        )
    }

    private fun subs(file: File, kind: String, id: Long) = Subs.find(file).mapIndexed { i, s ->
        SubDto(i, s.lang, s.label, s.format, "/api/subs/$kind/$id/$i")
    }

    private fun movieDto(id: Long): MovieDto? {
        val m = repo.movie(id) ?: return null
        val p = repo.progressAll()[movieKey(id)]
        val f = File(m.filePath)
        return MovieDto(
            id = m.id, title = m.displayTitle, originalTitle = m.originalTitle, year = m.displayYear,
            overview = m.overview, tagline = m.tagline, genres = m.genres, cast = m.cast, director = m.director,
            rating = m.rating, imdb = core.imdb.of("movie", m.tmdbId), runtime = m.runtime, poster = img(m.poster), backdrop = img(m.backdrop),
            streamUrl = "/api/stream/movie/$id", subtitles = subs(f, "movie", id),
            positionMs = p?.takeIf { it.inProgress }?.positionMs ?: 0, durationMs = p?.durationMs ?: 0,
            watched = p?.watched == true, fileName = f.name, fileSize = m.fileSize,
            people = peopleOf("m", id), favorite = "m:$id" in repo.favoriteKeys(),
        )
    }

    private fun episodeDto(e: Episode, p: Map<String, Progress>, withSubs: Boolean = true): EpisodeDto {
        val pr = p[episodeKey(e.id)]
        return EpisodeDto(
            id = e.id, showId = e.showId, season = e.season, episode = e.episode, title = e.title,
            overview = e.overview, still = img(e.still), airDate = e.airDate, runtime = e.runtime,
            streamUrl = "/api/stream/episode/${e.id}",
            subtitles = if (withSubs) subs(File(e.filePath), "episode", e.id) else emptyList(),
            positionMs = pr?.takeIf { it.inProgress }?.positionMs ?: 0, durationMs = pr?.durationMs ?: 0,
            watched = pr?.watched == true,
        )
    }

    private fun showDto(id: Long): ShowDto? {
        val s = repo.show(id) ?: return null
        val p = repo.progressAll()
        val eps = repo.episodes(id).distinctBy { it.season to it.episode }
        val seasons = eps.groupBy { it.season }.toSortedMap().map { (n, list) ->
            SeasonDto(n, if (n == 0) "Specijali" else "Sezona $n", list.map { episodeDto(it, p) })
        }
        return ShowDto(
            id = s.id, title = s.displayTitle, originalTitle = s.originalTitle, year = s.displayYear,
            overview = s.overview, genres = s.genres, cast = s.cast, rating = s.rating, imdb = core.imdb.of("show", s.tmdbId), poster = img(s.poster),
            backdrop = img(s.backdrop), status = s.status, seasons = seasons,
            nextUp = nextUp(eps, p)?.let { episodeDto(it, p) },
            people = peopleOf("s", id), favorite = "s:$id" in repo.favoriteKeys(),
        )
    }

    /** Sljedeća epizoda za gledanje: započeta, ili prva poslije posljednje odgledane. */
    private fun nextUp(eps: List<Episode>, p: Map<String, Progress>): Episode? {
        val ordered = eps.filter { it.season > 0 }.ifEmpty { eps }
        ordered.filter { p[episodeKey(it.id)]?.inProgress == true }
            .maxByOrNull { p[episodeKey(it.id)]!!.updatedAt }?.let { return it }
        val lastWatched = ordered.indexOfLast { p[episodeKey(it.id)]?.watched == true }
        return ordered.drop(lastWatched + 1).firstOrNull { p[episodeKey(it.id)]?.watched != true }
    }

    private fun home(): HomeDto {
        val p = repo.progressAll()
        val movies = repo.movies().associateBy { it.id }
        val shows = repo.shows().associateBy { it.id }
        val allEps = repo.allEpisodes()
        val epById = allEps.associateBy { it.id }
        val epsByShow = allEps.groupBy { it.showId }.mapValues { (_, l) -> l.sortedWith(compareBy({ it.season }, { it.episode })) }

        data class Cw(val at: Long, val card: CardDto)
        val cw = ArrayList<Cw>()
        val showsInCw = HashSet<Long>()
        for (pr in p.values.sortedByDescending { it.updatedAt }) {
            if (pr.key.startsWith("m:") && pr.inProgress) {
                val m = movies[pr.key.drop(2).toLongOrNull()] ?: continue
                cw.add(Cw(pr.updatedAt, movieCard(m, p)))
            } else if (pr.key.startsWith("e:")) {
                val e = epById[pr.key.drop(2).toLongOrNull()] ?: continue
                if (!showsInCw.add(e.showId)) continue
                val s = shows[e.showId] ?: continue
                val target = if (pr.inProgress) e else {
                    val list = epsByShow[e.showId] ?: continue
                    val idx = list.indexOfFirst { it.id == e.id }
                    list.drop(idx + 1).firstOrNull { p[episodeKey(it.id)]?.watched != true } ?: continue
                }
                val tp = p[episodeKey(target.id)]
                cw.add(
                    Cw(
                        pr.updatedAt,
                        CardDto(
                            type = "episode", id = target.id, title = s.displayTitle,
                            subtitle = "S${target.season} · E${target.episode}" + (target.title?.let { " · $it" } ?: ""),
                            poster = img(s.poster), backdrop = img(target.still ?: s.backdrop),
                            progress = tp?.takeIf { it.inProgress }?.fraction, showId = s.id, overview = target.overview,
                            positionMs = tp?.takeIf { it.inProgress }?.positionMs ?: 0,
                            durationMs = tp?.durationMs?.takeIf { it > 0 } ?: (target.runtime?.let { it * 60_000L } ?: 0),
                        )
                    )
                )
            }
        }
        val fav = repo.favorites()
        val favKeys = fav.map { it.first }.toSet()
        val favItems = fav.mapNotNull { (k, _) ->
            when {
                k.startsWith("m:") -> movies[k.drop(2).toLongOrNull()]?.let { movieCard(it, p, favKeys) }
                k.startsWith("s:") -> shows[k.drop(2).toLongOrNull()]?.let { showCard(it, favKeys) }
                else -> null
            }
        }
        val favPeopleIds = fav.mapNotNull { (k, _) -> if (k.startsWith("p:")) k.drop(2).toIntOrNull() else null }
        val ppl = repo.people(favPeopleIds).associateBy { it.tmdbId }
        val favPeople = favPeopleIds.mapNotNull { ppl[it] }.map { PersonRefDto(it.tmdbId, it.name, it.knownFor, "fav", personImg(it)) }
        // ---------- dodatni redovi ----------
        data class Item(val card: CardDto, val genres: List<String>, val rating: Double?, val added: Long, val watched: Boolean, val touched: Boolean)
        val touchedShows = p.keys.filter { it.startsWith("e:") }.mapNotNull { epById[it.drop(2).toLongOrNull()]?.showId }.toSet()
        val items = movies.values.map { m ->
            val pr = p[movieKey(m.id)]
            Item(movieCard(m, p, favKeys), m.genres, m.rating, m.addedAt, pr?.watched == true, pr != null)
        } + shows.values.map { sh ->
            Item(showCard(sh, favKeys), sh.genres, sh.rating, sh.lastAdded, false, sh.id in touchedShows)
        }
        val sections = ArrayList<HomeSection>()
        fun add(key: String, title: String, l: List<CardDto>) { if (l.isNotEmpty()) sections += HomeSection(key, title, l) }
        add("new", "Tek dodato", items.sortedByDescending { it.added }.take(30).map { it.card })
        // slično onome što gledaš: žanrovi posljednjih gledanih naslova
        val recentKeys = p.values.sortedByDescending { it.updatedAt }.mapNotNull { pr ->
            when {
                pr.key.startsWith("m:") -> "movie" to pr.key.drop(2).toLongOrNull()
                pr.key.startsWith("e:") -> "show" to epById[pr.key.drop(2).toLongOrNull()]?.showId
                else -> null
            }
        }.filter { it.second != null }.distinct().take(8)
        val weight = HashMap<String, Int>()
        recentKeys.forEach { (t, id) ->
            val g = if (t == "movie") movies[id]?.genres else shows[id]?.genres
            g?.forEach { weight[it] = (weight[it] ?: 0) + 1 }
        }
        if (weight.isNotEmpty()) add("similar", "Slično onome što gledaš",
            items.filter { !it.touched }.map { it to it.genres.sumOf { g -> weight[g] ?: 0 } }.filter { it.second > 0 }
                .sortedWith(compareByDescending<Pair<Item, Int>> { it.second }.thenByDescending { it.first.rating ?: 0.0 })
                .take(20).map { it.first.card })
        add("top", "Najbolje ocijenjeno", items.filter { (it.rating ?: 0.0) > 0 }.sortedByDescending { it.rating }.take(30).map { it.card })
        val day = System.currentTimeMillis() / 86_400_000L     // isti izbor cijeli dan, sutra drugi
        add("unwatched", "Još nisi gledao", items.filter { !it.touched }.shuffled(kotlin.random.Random(day)).take(20).map { it.card })
        add("watched", "Nedavno odgledano", p.values.filter { it.watched }.sortedByDescending { it.updatedAt }.mapNotNull { pr ->
            when {
                pr.key.startsWith("m:") -> movies[pr.key.drop(2).toLongOrNull()]?.let { movieCard(it, p, favKeys) }
                pr.key.startsWith("e:") -> epById[pr.key.drop(2).toLongOrNull()]?.let { e -> shows[e.showId]?.let { showCard(it, favKeys) } }
                else -> null
            }
        }.distinctBy { it.type + it.id }.take(20))
        // žanrovi: po jedan red, najzastupljeniji prvi
        val genreCount = HashMap<String, Int>()
        items.forEach { it.genres.forEach { g -> genreCount[g] = (genreCount[g] ?: 0) + 1 } }
        genreCount.entries.filter { it.value >= 3 }.sortedByDescending { it.value }.take(12).forEach { (g, _) ->
            add("g:$g", g, items.filter { g in it.genres }.sortedWith(compareByDescending<Item> { it.rating ?: 0.0 }.thenByDescending { it.added }).take(30).map { it.card })
        }

        return HomeDto(
            sections = sections,
            continueWatching = cw.sortedByDescending { it.at }.take(20).map { it.card },
            recentMovies = movies.values.sortedByDescending { it.addedAt }.take(30).map { movieCard(it, p, favKeys) },
            recentShows = shows.values.sortedByDescending { it.lastAdded }.take(30).map { showCard(it, favKeys) },
            favorites = favItems,
            favoritePeople = favPeople,
        )
    }

    companion object {
        private val SAFE_NAME = Regex("""^[A-Za-z0-9_.-]+$""")
        /** Zahtjevi koji ne računaju kao „neko koristi server" (štedljivi režim na telefonu). */
        private val PASSIVE = setOf(
            "/api/info", "/api/upload/info", "/api/upload/check", "/api/storage", "/api/peers",
            // DLNA uređaji u mreži periodično provjeravaju opis servera — to nije gledanje
            "/dlna/description.xml", "/dlna/cd.xml", "/dlna/cm.xml", "/dlna/icon.png", "/dlna/cm/control", "/dlna/cd/event", "/dlna/cm/event",
            // pretraživanje DLNA foldera: neki uređaji (npr. telefon sa media aplikacijom) to rade svake 2 minute same od sebe
            "/dlna/cd/control",
        )
        private val PERSON_IMG = Regex("""^p_(\d+)\.jpg$""")
        const val DLNA_FEATURES = "DLNA.ORG_OP=01;DLNA.ORG_CI=0;DLNA.ORG_FLAGS=01700000000000000000000000000000"

        fun videoMime(f: File): String = when (f.extension.lowercase()) {
            "mkv" -> "video/x-matroska"
            "mp4", "m4v" -> "video/mp4"
            "avi", "divx" -> "video/x-msvideo"
            "ts", "m2ts" -> "video/mp2t"
            "webm" -> "video/webm"
            "mov" -> "video/quicktime"
            "wmv" -> "video/x-ms-wmv"
            "mpg", "mpeg" -> "video/mpeg"
            "flv" -> "video/x-flv"
            else -> "application/octet-stream"
        }
    }
}
