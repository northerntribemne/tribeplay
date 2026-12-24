package kb.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import java.io.File

data class ScanStatus(
    val running: Boolean = false,
    val phase: String = "",
    val done: Int = 0,
    val total: Int = 0,
    val lastMessage: String? = null,
    val error: String? = null,
)

/** Skeniranje foldera i povezivanje sa TMDB-om. */
class Library(
    private val repo: Repo,
    private val tmdb: Tmdb,
    private val settings: Settings,
    private val images: File,
    private val imdb: Imdb? = null,
) {
    private val _status = MutableStateFlow(ScanStatus())
    val status: StateFlow<ScanStatus> = _status
    private val _changes = MutableStateFlow(0L)
    /** Broj koji raste pri svakoj promjeni biblioteke — UI na to osvježava prikaz. */
    val changes: StateFlow<Long> = _changes
    private val mutex = Mutex()

    fun notifyChanged() { _changes.value = _changes.value + 1 }

    private fun st(phase: String, done: Int = 0, total: Int = 0) {
        _status.value = _status.value.copy(running = true, phase = phase, done = done, total = total, error = null)
    }

    // ======================================================================
    // Skeniranje
    // ======================================================================

    suspend fun scan(): Unit = withContext(Dispatchers.IO) {
        if (!mutex.tryLock()) return@withContext
        try {
            st("Tražim fajlove…")
            val (newMovies, newEps, removed) = scanFiles()
            notifyChanged()
            val err = matchPendingInternal()
            runCatching { repo.mergeShowsByTmdb().let { if (it > 0) Log.i("Spojeno serija: $it") } }.onFailure { Log.e("merge", it) }
            repairImages()
            runCatching { imdb?.refresh { d, t -> st("IMDb ocjene…", d, t) } }.onFailure { Log.e("imdb", it) }
            val parts = buildList {
                if (newMovies > 0) add("${plural(newMovies, "novi film", "nova filma", "novih filmova")}")
                if (newEps > 0) add("${plural(newEps, "nova epizoda", "nove epizode", "novih epizoda")}")
                if (removed > 0) add("$removed uklonjeno")
            }
            _status.value = ScanStatus(
                running = false,
                lastMessage = if (parts.isEmpty()) "Biblioteka je ažurna" else parts.joinToString(", "),
                error = err,
            )
        } catch (e: Exception) {
            Log.e("scan", e)
            _status.value = ScanStatus(running = false, error = e.message ?: "Greška pri skeniranju")
        } finally {
            mutex.unlock()
            notifyChanged()
        }
    }

    /** Briše zapise čijih fajlova nema (skeniranje ih čuva dok je folder nedostupan — za izvađenu karticu). */
    fun pruneMissing(): Int {
        var n = 0
        for ((path, id) in repo.moviePaths()) if (!File(path).exists()) { repo.deleteMovie(id); n++ }
        for ((path, id) in repo.episodePaths()) if (!File(path).exists()) { repo.deleteEpisode(id); n++ }
        if (n > 0) { repo.deleteEmptyShows(); Log.i("Uklonjeno zapisa bez fajla: $n"); notifyChanged() }
        return n
    }

    private data class ScanCounts(val movies: Int, val eps: Int, val removed: Int)

    private fun walkVideos(root: File): Sequence<File> = root.walkTopDown()
        .onEnter { d -> d == root || (!d.name.startsWith(".") && d.name !in SKIP_DIRS) }
        .filter { it.isFile && NameParser.isVideo(it) && !NameParser.isSample(it) }

    private fun scanFiles(): ScanCounts {
        val folders = repo.folders()
        val available = folders.filter { File(it.path).isDirectory }
        val unavailableRoots = folders.filter { it !in available }.map { prefix(it.path) }
        var newMovies = 0
        var newEps = 0
        var removed = 0

        val knownEps = repo.episodePaths()
        val seenEps = HashSet<String>()

        fun addEpisode(file: File, guess: NameParser.EpisodeGuess, key: String, name: String) {
            val showId = repo.showIdByFolder(key) ?: run {
                val g = NameParser.parseMovieName(name)
                val t = g.title.ifBlank { name }
                repo.showIdByTitle(t, g.year) ?: repo.insertShow(key, t, g.year)
            }
            repo.insertEpisode(showId, guess.season, guess.episode, file.absolutePath, file.length())
            newEps++
        }

        // ---- filmovi (u folderu sa filmovima: fajl tipa S01E01 ide u serije — pomiješan folder radi) ----
        val knownMovies = repo.moviePaths()
        val seenMovies = HashSet<String>()
        for (f in available.filter { it.kind == FolderKind.MOVIES }) {
            val root = File(f.path)
            for (file in walkVideos(root)) {
                val p = file.absolutePath
                val ep = if (NameParser.looksLikeEpisode(file.nameWithoutExtension)) NameParser.parseEpisode(file) else null
                if (ep != null) {
                    seenEps.add(p)
                    if (p !in knownEps) {
                        val (key, name) = showIdentityUp(root, file, ep) ?: continue
                        addEpisode(file, ep, key, name)
                    }
                    continue
                }
                seenMovies.add(p)
                if (p !in knownMovies) {
                    val g = NameParser.parseMovie(file)
                    repo.insertMovie(p, file.length(), g.title, g.year)
                    newMovies++
                }
            }
        }
        for ((path, id) in knownMovies) {
            if (path !in seenMovies && unavailableRoots.none { path.startsWith(it, ignoreCase = true) }) {
                repo.deleteMovie(id); removed++
            }
        }

        // ---- serije ----
        for (f in available.filter { it.kind == FolderKind.SHOWS }) {
            val root = File(f.path)
            for (file in walkVideos(root)) {
                val p = file.absolutePath
                seenEps.add(p)
                if (p in knownEps) continue
                val guess = NameParser.parseEpisode(file) ?: continue
                val (key, name) = showIdentity(root, file, guess) ?: continue
                addEpisode(file, guess, key, name)
            }
        }
        for ((path, id) in knownEps) {
            if (path !in seenEps && unavailableRoots.none { path.startsWith(it, ignoreCase = true) }) {
                repo.deleteEpisode(id); removed++
            }
        }
        repo.deleteEmptyShows()
        return ScanCounts(newMovies, newEps, removed)
    }

    /** Ključ i ime serije: folder prvog nivoa ispod korijena (ili sam korijen ako je to folder jedne serije). */
    private fun showIdentity(root: File, file: File, g: NameParser.EpisodeGuess): Pair<String, String>? {
        val rel = file.absolutePath.removePrefix(root.absolutePath).trimStart('/', '\\').split('/', '\\').filter { it.isNotEmpty() }
        return if (rel.size >= 2) {
            val first = rel[0]
            if (NameParser.isSeasonDir(first)) root.absolutePath to root.name
            else File(root, first).absolutePath to first
        } else {
            val name = g.show ?: return null
            "${root.absolutePath}::${NameParser.norm(name)}" to name
        }
    }

    /**
     * Serija za epizodu nađenu u pomiješanom folderu: idi naviše od fajla —
     * „…/Serija/Season 01/ep.mkv" → Serija; „…/Serija/ep.mkv" → Serija; fajl direktno u korijenu → ime iz fajla.
     */
    private fun showIdentityUp(root: File, file: File, g: NameParser.EpisodeGuess): Pair<String, String>? {
        var dir = file.parentFile ?: return null
        if (NameParser.isSeasonDir(dir.name)) dir = dir.parentFile ?: return null
        val rootPath = root.absoluteFile.normalize()
        return if (dir.absoluteFile.normalize() == rootPath || !dir.absolutePath.startsWith(rootPath.path)) {
            val name = g.show ?: return null
            "${root.absolutePath}::${NameParser.norm(name)}" to name
        } else dir.absolutePath to dir.name
    }

    private fun prefix(path: String) = path.trimEnd('\\', '/') + File.separator

    // ======================================================================
    // TMDB povezivanje
    // ======================================================================

    suspend fun matchPending() = withContext(Dispatchers.IO) {
        if (!mutex.tryLock()) return@withContext
        try {
            val err = matchPendingInternal()
            repairImages()
            _status.value = ScanStatus(running = false, lastMessage = "Podaci osvježeni", error = err)
        } finally {
            mutex.unlock(); notifyChanged()
        }
    }

    /** Vraća poruku greške (npr. nema ključa) ili null. */
    private fun matchPendingInternal(): String? {
        if (settings.tmdbKey.isBlank()) return "Unesi TMDB ključ u Podešavanjima da bi se skinuli plakati i opisi"
        val movies = repo.moviesByState(MatchState.PENDING)
        val shows = repo.showsByState(MatchState.PENDING)
        val needEps = repo.shows().filter {
            it.tmdbId != null && it.matchState != MatchState.PENDING && repo.seasonsNeedingMeta(it.id).isNotEmpty()
        }
        val total = movies.size + shows.size + needEps.size
        var done = 0
        try {
            for (m in movies) {
                st("Preuzimam podatke o filmovima…", done, total)
                matchMovie(m)
                done++
                if (done % 5 == 0) notifyChanged()
            }
            for (s in shows) {
                st("Preuzimam podatke o serijama…", done, total)
                matchShow(s)
                done++
                notifyChanged()
            }
            for (s in needEps) {
                st("Preuzimam podatke o epizodama…", done, total)
                fetchSeasons(s.id, s.tmdbId!!)
                done++
            }
            // glumci, režiseri, kreatori (i za ranije prepoznate naslove)
            val todo = repo.needCredits()
            todo.forEachIndexed { i, (media, id, tmdbId) ->
                st("Preuzimam glumce i režisere…", i, todo.size)
                try {
                    fetchCredits(media, id, tmdbId)
                } catch (e: TmdbException) {
                    if (e.message?.contains("ključ") == true) throw e
                    // nema podataka na TMDB-u — ne pokušavaj ponovo stalno
                    repo.saveCredits(media, id, emptyList())
                }
            }
        } catch (e: TmdbException) {
            if (e.message?.contains("ključ") == true) return e.message
            Log.e("match", e)
        }
        return null
    }

    private fun matchMovie(m: Movie) {
        try {
            val t = m.parsedTitle
            val y = m.parsedYear
            var hits = tmdb.searchMovies(t, y)
            if (hits.isEmpty() && y != null) hits = tmdb.searchMovies("$t $y", null)
            if (hits.isEmpty() && y != null) hits = tmdb.searchMovies(t, null)
            val alt = t.replace(" - ", ": ")
            if (hits.isEmpty() && alt != t) hits = tmdb.searchMovies(alt, y).ifEmpty { tmdb.searchMovies(alt, null) }
            val best = pick(hits, t, y)
            if (best == null) repo.setMovieState(m.id, MatchState.NOT_FOUND)
            else repo.saveMovieMeta(m.id, fetchMovieMeta(best.id), MatchState.MATCHED)
        } catch (e: TmdbException) {
            if (e.message?.contains("ključ") == true) throw e
            Log.e("movie ${m.parsedTitle}", e)
            repo.setMovieState(m.id, MatchState.NOT_FOUND)
        }
    }

    private fun matchShow(s: Show) {
        try {
            val t = s.parsedTitle
            val y = s.parsedYear
            var hits = tmdb.searchShows(t, y)
            if (hits.isEmpty() && y != null) hits = tmdb.searchShows(t, null)
            // „Alien - Earth" na disku = „Alien: Earth" na TMDB-u
            val alt = t.replace(" - ", ": ")
            if (hits.isEmpty() && alt != t) hits = tmdb.searchShows(alt, y).ifEmpty { tmdb.searchShows(alt, null) }
            if (hits.isEmpty() && alt != t) hits = tmdb.searchShows(t.replace(" - ", " "), null)
            val best = pick(hits, t, y)
            if (best == null) {
                repo.setShowState(s.id, MatchState.NOT_FOUND)
            } else {
                repo.saveShowMeta(s.id, fetchShowMeta(best.id), MatchState.MATCHED)
                repo.resetEpisodeMeta(s.id)
                fetchSeasons(s.id, best.id)
            }
        } catch (e: TmdbException) {
            if (e.message?.contains("ključ") == true) throw e
            Log.e("show ${s.parsedTitle}", e)
            repo.setShowState(s.id, MatchState.NOT_FOUND)
        }
    }

    private fun pick(hits: List<Tmdb.Hit>, title: String, year: Int?): Tmdb.Hit? {
        if (hits.isEmpty()) return null
        val nt = NameParser.norm(title)
        fun same(h: Tmdb.Hit) = NameParser.norm(h.title) == nt || NameParser.norm(h.originalTitle ?: "") == nt
        val top = hits.take(10)
        if (year != null) {
            top.firstOrNull { same(it) && it.year == year }?.let { return it }
            top.firstOrNull { same(it) && it.year != null && kotlin.math.abs(it.year - year) <= 1 }?.let { return it }
            top.firstOrNull { it.year == year }?.let { return it }
        }
        top.filter { same(it) }.maxByOrNull { it.popularity }?.let { return it }
        return top.first()
    }

    /** Ručna ispravka (korisnik izabrao tačan rezultat). */
    suspend fun fixMovie(movieId: Long, tmdbId: Int) = withContext(Dispatchers.IO) {
        repo.saveMovieMeta(movieId, fetchMovieMeta(tmdbId), MatchState.MANUAL)
        runCatching { fetchCredits("m", movieId, tmdbId) }
        notifyChanged()
    }

    suspend fun fixShow(showId: Long, tmdbId: Int) = withContext(Dispatchers.IO) {
        repo.saveShowMeta(showId, fetchShowMeta(tmdbId), MatchState.MANUAL)
        repo.resetEpisodeMeta(showId)
        fetchSeasons(showId, tmdbId)
        runCatching { fetchCredits("s", showId, tmdbId) }
        notifyChanged()
    }

    // ======================================================================
    // Osobe: uloge, biografija, filmografija
    // ======================================================================

    fun fetchCredits(media: String, id: Long, tmdbId: Int) {
        val out = ArrayList<Pair<PersonRow, CreditRow>>()
        fun add(o: kotlinx.serialization.json.JsonObject, job: String, role: String?, ord: Int) {
            val pid = o.int("id") ?: return
            val name = o.str("name") ?: return
            out.add(PersonRow(pid, name, o.str("profile_path")) to CreditRow(media, id, pid, job, role, ord))
        }
        if (media == "m") {
            val c = tmdb.get("movie/$tmdbId/credits", "language" to "en-US")
            c.arr("crew").filter { it.str("job") == "Director" }.distinctBy { it.int("id") }
                .forEachIndexed { i, o -> add(o, "director", "Režija", i) }
            c.arr("cast").take(18).forEachIndexed { i, o -> add(o, "cast", o.str("character"), i) }
        } else {
            val d = tmdb.get("tv/$tmdbId", "language" to "en-US")
            d.arr("created_by").forEachIndexed { i, o -> add(o, "creator", "Kreator", i) }
            val c = tmdb.get("tv/$tmdbId/aggregate_credits", "language" to "en-US")
            c.arr("cast").take(18).forEachIndexed { i, o ->
                add(o, "cast", o.arr("roles").firstOrNull()?.str("character"), i)
            }
        }
        repo.saveCredits(media, id, out.distinctBy { it.second.person to it.second.job })
    }

    /** Biografija (naš jezik → engleski), jednom pa se pamti. */
    fun personDetails(tmdbId: Int): PersonRow? {
        val p = repo.person(tmdbId)
        if (p != null && p.bioDone) return p
        return try {
            val en = tmdb.get("person/$tmdbId", "language" to "en-US")
            val loc = localized({ tmdb.get("person/$tmdbId", "language" to it) }) { it.str("biography") != null }
            repo.db.exec(
                "INSERT INTO people(tmdb_id,name,profile) VALUES(?,?,?) ON CONFLICT(tmdb_id) DO NOTHING",
                tmdbId, en.str("name") ?: "", en.str("profile_path")
            )
            val dept = when (en.str("known_for_department")) {
                "Acting" -> "Gluma"; "Directing" -> "Režija"; "Writing" -> "Scenario"
                "Production" -> "Produkcija"; "Sound" -> "Muzika"; "Camera" -> "Kamera"; else -> en.str("known_for_department")
            }
            repo.savePersonBio(
                tmdbId, lat(loc?.str("biography")) ?: en.str("biography"), en.str("birthday"), en.str("deathday"),
                en.str("place_of_birth"), dept
            )
            repo.person(tmdbId)
        } catch (e: Exception) {
            Log.e("person $tmdbId", e)
            p
        }
    }

    data class FilmCredit(val type: String, val tmdbId: Int, val title: String, val year: Int?, val poster: String?, val role: String?, val popularity: Double)

    private val filmCache = java.util.concurrent.ConcurrentHashMap<Int, Pair<Long, List<FilmCredit>>>()

    /** Cijela filmografija sa TMDB-a (keš 1 dan u memoriji). */
    fun filmography(tmdbId: Int): List<FilmCredit> {
        filmCache[tmdbId]?.let { (t, l) -> if (System.currentTimeMillis() - t < 86_400_000) return l }
        val c = try {
            tmdb.get("person/$tmdbId/combined_credits", "language" to "en-US")
        } catch (e: Exception) {
            Log.e("filmography $tmdbId", e); return emptyList()
        }
        val all = LinkedHashMap<String, FilmCredit>()
        fun add(o: kotlinx.serialization.json.JsonObject, role: String?) {
            val type = when (o.str("media_type")) { "movie" -> "movie"; "tv" -> "show"; else -> return }
            val id = o.int("id") ?: return
            if (type == "show" && (o.arr("genre_ids").isEmpty() && o.str("poster_path") == null)) return
            // talk show / pojavljivanja kao gost — preskoči
            if (role != null && Regex("(?i)\\b(self|himself|herself|host|narrator \\(voice\\))\\b").containsMatchIn(role)) return
            val key = "$type:$id"
            val prev = all[key]
            val r = listOfNotNull(prev?.role, role?.takeIf { it.isNotBlank() }).distinct().joinToString(" · ").ifBlank { null }
            all[key] = FilmCredit(
                type, id, o.str("title") ?: o.str("name") ?: return,
                (o.str("release_date") ?: o.str("first_air_date"))?.take(4)?.toIntOrNull(),
                o.str("poster_path"), r, o.dbl("popularity") ?: 0.0,
            )
        }
        c.arr("cast").forEach { add(it, it.str("character")) }
        c.arr("crew").filter { it.str("job") in setOf("Director", "Creator") }.forEach {
            add(it, if (it.str("job") == "Director") "Režija" else "Kreator")
        }
        val list = all.values.filter { it.poster != null }
            .sortedWith(compareByDescending<FilmCredit> { it.year ?: 0 }.thenByDescending { it.popularity })
            .take(80)
        filmCache[tmdbId] = System.currentTimeMillis() to list
        return list
    }

    private val infoCache = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, TmdbInfoDto>>()

    /** Detalji naslova koji nije u biblioteci (za filmografiju). Ništa se ne snima na disk. */
    fun tmdbInfo(type: String, id: Int): TmdbInfoDto? {
        val ck = "$type:$id"
        infoCache[ck]?.let { (t, d) -> if (System.currentTimeMillis() - t < 86_400_000) return d }
        val path = if (type == "movie") "movie/$id" else "tv/$id"
        val en = try { tmdb.get(path, "language" to "en-US", "append_to_response" to "credits,external_ids") } catch (e: Exception) {
            Log.e("tmdbInfo $ck", e); return null
        }
        val loc = synchronized(this) { localized({ tmdb.get(path, "language" to it) }) { it.str("overview") != null }.also { l -> lastInfoGenres = genresOf(l, en) } }
        val isMovie = type == "movie"
        val tKey = if (isMovie) "title" else "name"
        val title = when (settings.titleMode) {
            "local" -> lat(loc?.str(tKey)) ?: en.str(tKey)
            "original" -> en.str("original_$tKey")
            else -> en.str(tKey)
        } ?: return null
        val credits = en.obj("credits")
        fun im(p: String?, size: String) = p?.let { "https://image.tmdb.org/t/p/$size$it" }
        val people = (credits?.arr("crew")?.filter { it.str("job") == "Director" }?.take(2)?.mapNotNull { c ->
            PersonRefDto(c.int("id") ?: return@mapNotNull null, c.str("name") ?: return@mapNotNull null, null, "director", im(c.str("profile_path"), "w185"))
        } ?: emptyList()) + (en.arr("created_by").take(2).mapNotNull { c ->
            PersonRefDto(c.int("id") ?: return@mapNotNull null, c.str("name") ?: return@mapNotNull null, null, "director", im(c.str("profile_path"), "w185"))
        }) + (credits?.arr("cast")?.take(15)?.mapNotNull { c ->
            PersonRefDto(c.int("id") ?: return@mapNotNull null, c.str("name") ?: return@mapNotNull null, c.str("character"), "cast", im(c.str("profile_path"), "w185"))
        } ?: emptyList())
        val d = TmdbInfoDto(
            type = type, tmdbId = id, title = title,
            originalTitle = en.str("original_$tKey"),
            year = (en.str("release_date") ?: en.str("first_air_date"))?.take(4)?.toIntOrNull(),
            overview = lat(loc?.str("overview")) ?: en.str("overview"),
            tagline = lat(loc?.str("tagline")) ?: en.str("tagline"),
            genres = lastInfoGenres,
            rating = en.dbl("vote_average")?.takeIf { it > 0 },
            runtime = en.int("runtime")?.takeIf { it > 0 },
            seasons = en.int("number_of_seasons"), episodes = en.int("number_of_episodes"),
            status = en.str("status"),
            poster = im(en.str("poster_path"), "w500"), backdrop = im(en.str("backdrop_path"), "w1280"),
            director = credits?.arr("crew")?.firstOrNull { it.str("job") == "Director" }?.str("name"),
            people = people.distinctBy { it.id to it.job },
            imdb = imdb?.forInfo(type, en, id),
        )
        infoCache[ck] = System.currentTimeMillis() to d
        return d
    }
    private var lastInfoGenres: List<String> = emptyList()

    /** Prepoznati naslovi bez plakata (npr. slika nije mogla da se skine) — pokušaj ponovo. */
    private fun repairImages() {
        val ms = repo.movies().filter { it.tmdbId != null && it.poster == null }
        val ss = repo.shows().filter { it.tmdbId != null && it.poster == null }
        if (ms.isEmpty() && ss.isEmpty()) return
        st("Preuzimam slike…")
        ms.forEach { m -> runCatching { repo.saveMovieMeta(m.id, fetchMovieMeta(m.tmdbId!!), m.matchState) } }
        ss.forEach { sh -> runCatching { repo.saveShowMeta(sh.id, fetchShowMeta(sh.tmdbId!!), sh.matchState) } }
        notifyChanged()
    }

    /** Ponovo preuzima podatke za sve (npr. kad se promijeni jezik). */
    suspend fun refreshAll() = withContext(Dispatchers.IO) {
        if (!mutex.tryLock()) return@withContext
        try {
            val ms = repo.movies().filter { it.tmdbId != null }
            val ss = repo.shows().filter { it.tmdbId != null }
            val total = ms.size + ss.size
            var done = 0
            for (m in ms) {
                st("Osvježavam podatke…", done++, total)
                runCatching { repo.saveMovieMeta(m.id, fetchMovieMeta(m.tmdbId!!), m.matchState) }
                if (done % 5 == 0) notifyChanged()
            }
            for (s in ss) {
                st("Osvježavam podatke…", done++, total)
                runCatching {
                    repo.saveShowMeta(s.id, fetchShowMeta(s.tmdbId!!), s.matchState)
                    repo.resetEpisodeMeta(s.id)
                    fetchSeasons(s.id, s.tmdbId)
                }
                notifyChanged()
            }
            _status.value = ScanStatus(running = false, lastMessage = "Svi podaci osvježeni")
        } finally {
            mutex.unlock(); notifyChanged()
        }
    }

    suspend fun retryNotFound() {
        withContext(Dispatchers.IO) { repo.resetNotFound() }
        matchPending()
    }

    // ---------- preuzimanje detalja ----------

    private val localChain = listOf("sr-RS", "hr-HR", "bs-BA")

    /** Prvi lokalizovani odgovor koji ima opis, ili null (engleski se tada koristi). */
    private fun localized(fetch: (String) -> JsonObject, hasText: (JsonObject) -> Boolean): JsonObject? {
        if (settings.language == "en") return null
        lastLocal = null
        for (lang in localChain) {
            val o = runCatching { fetch(lang) }.getOrNull() ?: continue
            if (lastLocal == null) lastLocal = o
            if (hasText(o)) return o
        }
        return null
    }

    /** Prvi lokalizovani odgovor i kad nema opisa — žanrovi su na TMDB-u uvijek prevedeni. */
    private var lastLocal: JsonObject? = null

    private fun genresOf(loc: JsonObject?, en: JsonObject): List<String> =
        (loc ?: lastLocal?.takeIf { settings.language != "en" } ?: en).arr("genres").mapNotNull { lat(it.str("name")) }.let { if (settings.language == "en") it else Genres.local(it) }

    private fun lat(s: String?) = s?.let { Translit.toLatin(it) }

    private fun img(path: String?, size: String, name: String): String? {
        if (path == null) return null
        return if (tmdb.download(path, size, File(images, name))) name else null
    }

    private fun fetchMovieMeta(id: Int): MovieMeta {
        val en = tmdb.get("movie/$id", "language" to "en-US", "append_to_response" to "credits")
        val loc = localized({ tmdb.get("movie/$id", "language" to it) }) { it.str("overview") != null }
        val title = when (settings.titleMode) {
            "local" -> lat(loc?.str("title")) ?: en.str("title")
            "original" -> en.str("original_title")
            else -> en.str("title")
        } ?: ""
        val credits = en.obj("credits")
        return MovieMeta(
            tmdbId = id,
            title = title,
            originalTitle = en.str("original_title"),
            year = en.str("release_date")?.take(4)?.toIntOrNull(),
            overview = lat(loc?.str("overview")) ?: en.str("overview"),
            tagline = lat(loc?.str("tagline")) ?: en.str("tagline"),
            genres = genresOf(loc, en),
            cast = credits?.arr("cast")?.take(10)?.mapNotNull { it.str("name") } ?: emptyList(),
            director = credits?.arr("crew")?.firstOrNull { it.str("job") == "Director" }?.str("name"),
            rating = en.dbl("vote_average")?.takeIf { it > 0 },
            runtime = en.int("runtime")?.takeIf { it > 0 },
            poster = img(en.str("poster_path"), "w500", "mp_$id.jpg"),
            backdrop = img(en.str("backdrop_path"), "w1280", "mb_$id.jpg"),
        )
    }

    private fun fetchShowMeta(id: Int): ShowMeta {
        val en = tmdb.get("tv/$id", "language" to "en-US", "append_to_response" to "credits")
        val loc = localized({ tmdb.get("tv/$id", "language" to it) }) { it.str("overview") != null }
        val title = when (settings.titleMode) {
            "local" -> lat(loc?.str("name")) ?: en.str("name")
            "original" -> en.str("original_name")
            else -> en.str("name")
        } ?: ""
        return ShowMeta(
            tmdbId = id,
            title = title,
            originalTitle = en.str("original_name"),
            year = en.str("first_air_date")?.take(4)?.toIntOrNull(),
            overview = lat(loc?.str("overview")) ?: en.str("overview"),
            genres = genresOf(loc, en),
            cast = en.obj("credits")?.arr("cast")?.take(10)?.mapNotNull { it.str("name") } ?: emptyList(),
            rating = en.dbl("vote_average")?.takeIf { it > 0 },
            poster = img(en.str("poster_path"), "w500", "sp_$id.jpg"),
            backdrop = img(en.str("backdrop_path"), "w1280", "sb_$id.jpg"),
            status = en.str("status"),
        )
    }

    private val placeholderName = Regex("""(?i)^(Епизода|Epizoda|Episode|Folge|Épisode)\s*\d+$""")

    private fun fetchSeasons(showId: Long, tmdbId: Int) {
        for (season in repo.seasonsNeedingMeta(showId)) {
            val en = try {
                tmdb.get("tv/$tmdbId/season/$season", "language" to "en-US")
            } catch (e: TmdbException) {
                if (e.message?.contains("ključ") == true) throw e
                repo.markSeasonDone(showId, season); continue
            }
            val loc = localized({ tmdb.get("tv/$tmdbId/season/$season", "language" to it) }) { o ->
                o.arr("episodes").any { it.str("overview") != null }
            }
            val locEps = loc?.arr("episodes")?.associateBy { it.int("episode_number") } ?: emptyMap()
            for (e in en.arr("episodes")) {
                val n = e.int("episode_number") ?: continue
                val l = locEps[n]
                val locName = lat(l?.str("name"))?.takeIf { !placeholderName.matches(it) }
                val name = if (settings.titleMode == "local") locName ?: e.str("name") else e.str("name") ?: locName
                repo.saveEpisodeMeta(
                    showId, season, n,
                    EpisodeMeta(
                        title = name,
                        overview = lat(l?.str("overview")) ?: e.str("overview"),
                        still = img(e.str("still_path"), "w300", "es_${tmdbId}_${season}_$n.jpg"),
                        airDate = e.str("air_date"),
                        runtime = e.int("runtime")?.takeIf { it > 0 },
                    )
                )
            }
            repo.markSeasonDone(showId, season)
        }
    }

    companion object {
        private val SKIP_DIRS = setOf("\$RECYCLE.BIN", "System Volume Information", "@eaDir", "#recycle", "Extras", "Featurettes")
    }
}

/** 1 film, 2 filma, 5 filmova (11–14 → filmova). */
fun plural(n: Int, one: String, few: String, many: String): String {
    val m10 = n % 10
    val m100 = n % 100
    val w = when {
        m10 == 1 && m100 != 11 -> one
        m10 in 2..4 && m100 !in 12..14 -> few
        else -> many
    }
    return "$n $w"
}
