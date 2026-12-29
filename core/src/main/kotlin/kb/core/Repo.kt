package kb.core

import java.sql.ResultSet

/** Svi upiti nad bazom na jednom mjestu. */
class Repo(val db: Db) {

    // ---------- folderi ----------
    fun folders(): List<LibFolder> =
        db.query("SELECT id,path,kind FROM folders ORDER BY kind,path") {
            LibFolder(it.getLong(1), it.getString(2), FolderKind.valueOf(it.getString(3)))
        }

    fun addFolder(path: String, kind: FolderKind) {
        db.exec("INSERT OR IGNORE INTO folders(path,kind) VALUES(?,?)", path, kind)
    }

    fun updateFolderPath(id: Long, path: String) {
        db.exec("UPDATE folders SET path=? WHERE id=?", path, id)
    }

    fun setFolderKind(id: Long, kind: FolderKind) {
        db.exec("UPDATE folders SET kind=? WHERE id=?", kind, id)
    }

    fun removeFolder(id: Long) {
        db.exec("DELETE FROM folders WHERE id=?", id)
    }

    /** Fajl ili folder premješten na disku: prepiši putanje u bazi (filmovi, epizode, serije) — id-evi i napredak ostaju. */
    fun movePaths(old: String, new: String) {
        val o = old.trimEnd('/', '\\'); val n = new.trimEnd('/', '\\'); val sep = if (o.contains('\\')) "\\" else "/"
        for ((t, c) in listOf("movies" to "file_path", "episodes" to "file_path", "shows" to "folder_path")) {
            db.exec("UPDATE $t SET $c=? WHERE $c=?", n, o)
            db.exec("UPDATE $t SET $c=? || substr($c, ?) WHERE substr($c, 1, ?)=?", n, o.length + 1, o.length + 1, o + sep)
        }
    }

    // ---------- podešavanja ----------
    fun setting(key: String): String? =
        db.query("SELECT value FROM settings WHERE key=?", key) { it.getString(1) }.firstOrNull()

    fun setSetting(key: String, value: String?) {
        if (value == null) db.exec("DELETE FROM settings WHERE key=?", key)
        else db.exec(
            "INSERT INTO settings(key,value) VALUES(?,?) ON CONFLICT(key) DO UPDATE SET value=excluded.value",
            key, value
        )
    }

    // ---------- IMDb ocjene ----------
    fun imdbAll(): Map<String, Double> =
        db.query("SELECT media,tmdb_id,rating FROM imdb WHERE rating IS NOT NULL") { "${it.getString(1)}:${it.getInt(2)}" to it.getDouble(3) }.toMap()
    fun imdbFetched(): Map<String, Long> =
        db.query("SELECT media,tmdb_id,fetched_at FROM imdb") { "${it.getString(1)}:${it.getInt(2)}" to it.getLong(3) }.toMap()
    fun imdbIdCached(media: String, tmdbId: Int): String? =
        db.query("SELECT imdb_id FROM imdb WHERE media=? AND tmdb_id=?", media, tmdbId) { it.getString(1) }.firstOrNull()
    fun saveImdb(media: String, tmdbId: Int, imdbId: String?, rating: Double?, votes: Int?) {
        db.exec(
            "INSERT INTO imdb(media,tmdb_id,imdb_id,rating,votes,fetched_at) VALUES(?,?,?,?,?,?) " +
                "ON CONFLICT(media,tmdb_id) DO UPDATE SET imdb_id=excluded.imdb_id,rating=excluded.rating,votes=excluded.votes,fetched_at=excluded.fetched_at",
            media, tmdbId, imdbId, rating, votes, System.currentTimeMillis()
        )
    }

    // ---------- filmovi ----------
    private val mCols = "id,file_path,file_size,added_at,parsed_title,parsed_year,tmdb_id,title,original_title," +
        "year,overview,tagline,genres,cast_list,director,rating,runtime,poster,backdrop,match_state"

    private fun movieOf(r: ResultSet) = Movie(
        id = r.getLong(1), filePath = r.getString(2), fileSize = r.getLong(3), addedAt = r.getLong(4),
        parsedTitle = r.getString(5) ?: "", parsedYear = r.intOrNull(6), tmdbId = r.intOrNull(7),
        title = r.getString(8) ?: "", originalTitle = r.getString(9), year = r.intOrNull(10),
        overview = r.getString(11), tagline = r.getString(12), genres = Genres.local(splitList(r.getString(13))),
        cast = splitList(r.getString(14)), director = r.getString(15), rating = r.doubleOrNull(16),
        runtime = r.intOrNull(17), poster = r.getString(18), backdrop = r.getString(19),
        matchState = MatchState.valueOf(r.getString(20) ?: "PENDING"),
    )

    fun movies(): List<Movie> = db.query("SELECT $mCols FROM movies") { movieOf(it) }
    fun movie(id: Long): Movie? = db.query("SELECT $mCols FROM movies WHERE id=?", id) { movieOf(it) }.firstOrNull()
    fun moviesByState(s: MatchState) = db.query("SELECT $mCols FROM movies WHERE match_state=?", s) { movieOf(it) }
    /** Isti fajl (ime + veličina) već u biblioteci, u bilo kom folderu (interna memorija, SD kartica…)? */
    fun findFile(name: String, size: Long): java.io.File? =
        (db.query("SELECT file_path FROM movies WHERE file_size=?", size) { it.getString(1) } +
            db.query("SELECT file_path FROM episodes WHERE file_size=?", size) { it.getString(1) })
            .map { java.io.File(it) }
            .firstOrNull { it.name.equals(name, ignoreCase = true) && it.isFile && it.length() == size }

    fun moviePaths(): Map<String, Long> =
        db.query("SELECT file_path,id FROM movies") { it.getString(1) to it.getLong(2) }.toMap()

    fun insertMovie(path: String, size: Long, title: String, year: Int?): Long = db.insert(
        "INSERT INTO movies(file_path,file_size,added_at,parsed_title,parsed_year,title,match_state) VALUES(?,?,?,?,?,?,?)",
        path, size, System.currentTimeMillis(), title, year, title, MatchState.PENDING
    )

    fun saveMovieMeta(id: Long, m: MovieMeta, state: MatchState) {
        db.exec(
            """UPDATE movies SET tmdb_id=?,title=?,original_title=?,year=?,overview=?,tagline=?,genres=?,
               cast_list=?,director=?,rating=?,runtime=?,poster=?,backdrop=?,match_state=? WHERE id=?""",
            m.tmdbId, m.title, m.originalTitle, m.year, m.overview, m.tagline, joinList(m.genres),
            joinList(m.cast), m.director, m.rating, m.runtime, m.poster, m.backdrop, state, id
        )
    }

    fun setMovieState(id: Long, s: MatchState) = db.exec("UPDATE movies SET match_state=? WHERE id=?", s, id)
    fun resetNotFound() {
        db.exec("UPDATE movies SET match_state='PENDING' WHERE match_state='NOT_FOUND'")
        db.exec("UPDATE shows SET match_state='PENDING' WHERE match_state='NOT_FOUND'")
    }

    fun deleteMovie(id: Long) {
        db.exec("DELETE FROM movies WHERE id=?", id)
        db.exec("DELETE FROM progress WHERE key=?", movieKey(id))
    }

    // ---------- serije ----------
    private val sCols = "s.id,s.folder_path,s.added_at,s.parsed_title,s.parsed_year,s.tmdb_id,s.title,s.original_title," +
        "s.year,s.overview,s.genres,s.cast_list,s.rating,s.poster,s.backdrop,s.status,s.match_state," +
        "(SELECT COUNT(*) FROM episodes e WHERE e.show_id=s.id)," +
        "(SELECT COUNT(DISTINCT season) FROM episodes e WHERE e.show_id=s.id)," +
        "(SELECT MAX(added_at) FROM episodes e WHERE e.show_id=s.id)"

    private fun showOf(r: ResultSet) = Show(
        id = r.getLong(1), folderPath = r.getString(2), addedAt = r.getLong(3), parsedTitle = r.getString(4) ?: "",
        parsedYear = r.intOrNull(5), tmdbId = r.intOrNull(6), title = r.getString(7) ?: "",
        originalTitle = r.getString(8), year = r.intOrNull(9), overview = r.getString(10),
        genres = Genres.local(splitList(r.getString(11))), cast = splitList(r.getString(12)), rating = r.doubleOrNull(13),
        poster = r.getString(14), backdrop = r.getString(15), status = r.getString(16),
        matchState = MatchState.valueOf(r.getString(17) ?: "PENDING"),
        episodeCount = r.getInt(18), seasonCount = r.getInt(19), lastAdded = r.getLong(20),
    )

    fun shows(): List<Show> = db.query("SELECT $sCols FROM shows s") { showOf(it) }
    fun show(id: Long): Show? = db.query("SELECT $sCols FROM shows s WHERE s.id=?", id) { showOf(it) }.firstOrNull()
    fun showsByState(st: MatchState) = db.query("SELECT $sCols FROM shows s WHERE s.match_state=?", st) { showOf(it) }
    fun showIdByFolder(key: String): Long? =
        db.query("SELECT id FROM shows WHERE folder_path=?", key) { it.getLong(1) }.firstOrNull()

    fun insertShow(key: String, title: String, year: Int?): Long = db.insert(
        "INSERT INTO shows(folder_path,added_at,parsed_title,parsed_year,title,match_state) VALUES(?,?,?,?,?,?)",
        key, System.currentTimeMillis(), title, year, title, MatchState.PENDING
    )

    fun saveShowMeta(id: Long, m: ShowMeta, state: MatchState) {
        db.exec(
            """UPDATE shows SET tmdb_id=?,title=?,original_title=?,year=?,overview=?,genres=?,cast_list=?,
               rating=?,poster=?,backdrop=?,status=?,match_state=? WHERE id=?""",
            m.tmdbId, m.title, m.originalTitle, m.year, m.overview, joinList(m.genres), joinList(m.cast),
            m.rating, m.poster, m.backdrop, m.status, state, id
        )
    }

    fun setShowState(id: Long, s: MatchState) = db.exec("UPDATE shows SET match_state=? WHERE id=?", s, id)

    /** Ista serija već upisana iz drugog foldera (npr. „TV Shows/The Chosen" i „Serije/The Chosen")? */
    fun showIdByTitle(title: String, year: Int?): Long? =
        db.query("SELECT id, parsed_year FROM shows WHERE lower(parsed_title)=lower(?) ORDER BY id", title) { it.getLong(1) to it.getObject(2) as? Number }
            .firstOrNull { (_, y) -> year == null || y == null || y.toInt() == year }?.first

    /** Spaja serije sa istim TMDB id-jem u jednu (najstariju). Vraća broj spojenih. */
    fun mergeShowsByTmdb(): Int {
        var n = 0
        val groups = db.query("SELECT tmdb_id FROM shows WHERE tmdb_id IS NOT NULL AND tmdb_id>0 GROUP BY tmdb_id HAVING COUNT(*)>1") { it.getLong(1) }
        for (t in groups) {
            val ids = db.query("SELECT id FROM shows WHERE tmdb_id=? ORDER BY id", t) { it.getLong(1) }
            val keep = ids.first()
            for (o in ids.drop(1)) { db.exec("UPDATE episodes SET show_id=? WHERE show_id=?", keep, o); n++ }
        }
        if (n > 0) deleteEmptyShows()
        return n
    }

    fun deleteEmptyShows() {
        db.exec("DELETE FROM shows WHERE id NOT IN (SELECT DISTINCT show_id FROM episodes)")
    }

    // ---------- epizode ----------
    private val eCols = "id,show_id,season,episode,file_path,file_size,added_at,title,overview,still,air_date,runtime"

    private fun epOf(r: ResultSet) = Episode(
        id = r.getLong(1), showId = r.getLong(2), season = r.getInt(3), episode = r.getInt(4),
        filePath = r.getString(5), fileSize = r.getLong(6), addedAt = r.getLong(7), title = r.getString(8),
        overview = r.getString(9), still = r.getString(10), airDate = r.getString(11), runtime = r.intOrNull(12),
    )

    fun episodes(showId: Long): List<Episode> =
        db.query("SELECT $eCols FROM episodes WHERE show_id=? ORDER BY season,episode,file_path", showId) { epOf(it) }

    fun allEpisodes(): List<Episode> = db.query("SELECT $eCols FROM episodes") { epOf(it) }
    fun episode(id: Long): Episode? = db.query("SELECT $eCols FROM episodes WHERE id=?", id) { epOf(it) }.firstOrNull()
    fun episodePaths(): Map<String, Long> =
        db.query("SELECT file_path,id FROM episodes") { it.getString(1) to it.getLong(2) }.toMap()

    fun insertEpisode(showId: Long, season: Int, ep: Int, path: String, size: Long): Long = db.insert(
        "INSERT INTO episodes(show_id,season,episode,file_path,file_size,added_at) VALUES(?,?,?,?,?,?)",
        showId, season, ep, path, size, System.currentTimeMillis()
    )

    /** Sezone serije kojima fale podaci (meta_done=0). */
    fun seasonsNeedingMeta(showId: Long): List<Int> =
        db.query("SELECT DISTINCT season FROM episodes WHERE show_id=? AND meta_done=0", showId) { it.getInt(1) }

    fun saveEpisodeMeta(showId: Long, season: Int, ep: Int, m: EpisodeMeta) {
        db.exec(
            "UPDATE episodes SET title=?,overview=?,still=?,air_date=?,runtime=?,meta_done=1 WHERE show_id=? AND season=? AND episode=?",
            m.title, m.overview, m.still, m.airDate, m.runtime, showId, season, ep
        )
    }

    fun markSeasonDone(showId: Long, season: Int) =
        db.exec("UPDATE episodes SET meta_done=1 WHERE show_id=? AND season=?", showId, season)

    fun resetEpisodeMeta(showId: Long) =
        db.exec("UPDATE episodes SET meta_done=0, title=NULL, overview=NULL, still=NULL WHERE show_id=?", showId)

    fun deleteEpisode(id: Long) {
        db.exec("DELETE FROM episodes WHERE id=?", id)
        db.exec("DELETE FROM progress WHERE key=?", episodeKey(id))
    }

    // ---------- zvuk u web plejeru ----------
    fun audioPref(key: String): String? = db.query("SELECT sel FROM audio_pref WHERE key=?", key) { it.getString(1) }.firstOrNull()
    fun saveAudioPref(key: String, sel: String) =
        db.exec("INSERT INTO audio_pref(key,sel) VALUES(?,?) ON CONFLICT(key) DO UPDATE SET sel=excluded.sel", key, sel)
    fun originalLang(media: String, tmdbId: Int): String? =
        db.query("SELECT lang FROM original_lang WHERE media=? AND tmdb_id=?", media, tmdbId) { it.getString(1) }.firstOrNull()
    fun saveOriginalLang(media: String, tmdbId: Int, lang: String) =
        db.exec("INSERT INTO original_lang(media,tmdb_id,lang) VALUES(?,?,?) ON CONFLICT(media,tmdb_id) DO UPDATE SET lang=excluded.lang", media, tmdbId, lang)

    // ---------- napredak gledanja ----------
    private fun progOf(r: ResultSet) = Progress(r.getString(1), r.getLong(2), r.getLong(3), r.getLong(4), r.getInt(5) == 1)

    fun progressAll(): Map<String, Progress> =
        db.query("SELECT key,position_ms,duration_ms,updated_at,watched FROM progress") { progOf(it) }.associateBy { it.key }

    fun saveProgress(key: String, positionMs: Long, durationMs: Long) {
        val watched = durationMs > 0 && (positionMs >= durationMs * 0.92 || durationMs - positionMs < 120_000)
        db.exec(
            """INSERT INTO progress(key,position_ms,duration_ms,updated_at,watched) VALUES(?,?,?,?,?)
               ON CONFLICT(key) DO UPDATE SET position_ms=excluded.position_ms, duration_ms=excluded.duration_ms,
               updated_at=excluded.updated_at, watched=excluded.watched""",
            key, if (watched) 0L else positionMs, durationMs, System.currentTimeMillis(), watched
        )
    }

    fun setWatched(key: String, watched: Boolean) {
        if (watched) db.exec(
            """INSERT INTO progress(key,position_ms,duration_ms,updated_at,watched) VALUES(?,0,0,?,1)
               ON CONFLICT(key) DO UPDATE SET position_ms=0, updated_at=excluded.updated_at, watched=1""",
            key, System.currentTimeMillis()
        ) else db.exec("DELETE FROM progress WHERE key=?", key)
    }
}
