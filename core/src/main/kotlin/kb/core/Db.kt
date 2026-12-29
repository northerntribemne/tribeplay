package kb.core

import java.io.File
import java.sql.Connection
import java.sql.DriverManager
import java.sql.PreparedStatement
import java.sql.ResultSet

/** Tanki omotač oko SQLite (JDBC). Jedna konekcija, sve sinhronizovano. */
class Db(file: File) {
    private val conn: Connection

    init {
        file.parentFile?.mkdirs()
        Class.forName("org.sqlite.JDBC")
        conn = DriverManager.getConnection("jdbc:sqlite:" + file.absolutePath)
        conn.createStatement().use { st ->
            st.execute("PRAGMA journal_mode=WAL")
            st.execute("PRAGMA synchronous=NORMAL")
            SCHEMA.forEach { st.execute(it) }
            // dodate kolone u starim bazama (greška = kolona već postoji)
            MIGRATIONS.forEach { runCatching { st.execute(it) } }
        }
    }

    private fun bind(ps: PreparedStatement, args: Array<out Any?>) {
        args.forEachIndexed { i, a ->
            val n = i + 1
            when (a) {
                null -> ps.setObject(n, null)
                is Int -> ps.setInt(n, a)
                is Long -> ps.setLong(n, a)
                is Double -> ps.setDouble(n, a)
                is Float -> ps.setDouble(n, a.toDouble())
                is Boolean -> ps.setInt(n, if (a) 1 else 0)
                is Enum<*> -> ps.setString(n, a.name)
                else -> ps.setString(n, a.toString())
            }
        }
    }

    @Synchronized
    fun exec(sql: String, vararg args: Any?): Int =
        conn.prepareStatement(sql).use { bind(it, args); it.executeUpdate() }

    @Synchronized
    fun insert(sql: String, vararg args: Any?): Long {
        conn.prepareStatement(sql).use { bind(it, args); it.executeUpdate() }
        return conn.createStatement().use { s ->
            s.executeQuery("SELECT last_insert_rowid()").use { r -> r.next(); r.getLong(1) }
        }
    }

    @Synchronized
    fun <T> query(sql: String, vararg args: Any?, map: (ResultSet) -> T): List<T> =
        conn.prepareStatement(sql).use { ps ->
            bind(ps, args)
            ps.executeQuery().use { rs ->
                val out = ArrayList<T>()
                while (rs.next()) out.add(map(rs))
                out
            }
        }

    @Synchronized
    fun <T> tx(block: () -> T): T {
        val prev = conn.autoCommit
        conn.autoCommit = false
        try {
            val r = block()
            conn.commit()
            return r
        } catch (e: Throwable) {
            conn.rollback()
            throw e
        } finally {
            conn.autoCommit = prev
        }
    }

    @Synchronized
    fun close() = runCatching { conn.close() }

    companion object {
        private val SCHEMA = listOf(
            """CREATE TABLE IF NOT EXISTS folders(
                id INTEGER PRIMARY KEY, path TEXT UNIQUE NOT NULL, kind TEXT NOT NULL)""",
            """CREATE TABLE IF NOT EXISTS movies(
                id INTEGER PRIMARY KEY, file_path TEXT UNIQUE NOT NULL, file_size INTEGER, added_at INTEGER,
                parsed_title TEXT, parsed_year INTEGER, tmdb_id INTEGER, title TEXT, original_title TEXT,
                year INTEGER, overview TEXT, tagline TEXT, genres TEXT, cast_list TEXT, director TEXT,
                rating REAL, runtime INTEGER, poster TEXT, backdrop TEXT, match_state TEXT)""",
            """CREATE TABLE IF NOT EXISTS shows(
                id INTEGER PRIMARY KEY, folder_path TEXT UNIQUE NOT NULL, added_at INTEGER,
                parsed_title TEXT, parsed_year INTEGER, tmdb_id INTEGER, title TEXT, original_title TEXT,
                year INTEGER, overview TEXT, genres TEXT, cast_list TEXT, rating REAL, poster TEXT,
                backdrop TEXT, status TEXT, match_state TEXT)""",
            """CREATE TABLE IF NOT EXISTS episodes(
                id INTEGER PRIMARY KEY, show_id INTEGER NOT NULL, season INTEGER, episode INTEGER,
                file_path TEXT UNIQUE NOT NULL, file_size INTEGER, added_at INTEGER, title TEXT,
                overview TEXT, still TEXT, air_date TEXT, runtime INTEGER, meta_done INTEGER DEFAULT 0)""",
            "CREATE INDEX IF NOT EXISTS ix_ep_show ON episodes(show_id, season, episode)",
            """CREATE TABLE IF NOT EXISTS progress(
                key TEXT PRIMARY KEY, position_ms INTEGER, duration_ms INTEGER, updated_at INTEGER, watched INTEGER)""",
            "CREATE TABLE IF NOT EXISTS settings(key TEXT PRIMARY KEY, value TEXT)",
            // osobe (TMDB id) i njihove uloge u našim filmovima/serijama
            """CREATE TABLE IF NOT EXISTS people(
                tmdb_id INTEGER PRIMARY KEY, name TEXT, profile TEXT, bio TEXT, birthday TEXT, deathday TEXT,
                place TEXT, known_for TEXT, bio_done INTEGER DEFAULT 0)""",
            """CREATE TABLE IF NOT EXISTS credits(
                media TEXT NOT NULL, media_id INTEGER NOT NULL, person INTEGER NOT NULL, job TEXT NOT NULL,
                role TEXT, ord INTEGER, PRIMARY KEY(media, media_id, person, job))""",
            "CREATE INDEX IF NOT EXISTS ix_credits_person ON credits(person)",
            // omiljeni: ključ m:ID (film), s:ID (serija), p:TMDB (osoba)
            "CREATE TABLE IF NOT EXISTS favorites(key TEXT PRIMARY KEY, added_at INTEGER)",
            // IMDb ocjene (OMDb) po TMDB id-u: media = movie | show
            """CREATE TABLE IF NOT EXISTS imdb(
                media TEXT NOT NULL, tmdb_id INTEGER NOT NULL, imdb_id TEXT, rating REAL, votes INTEGER,
                fetched_at INTEGER, PRIMARY KEY(media, tmdb_id))""",
            // web plejer: izabrani zvuk po naslovu i originalni jezik sa TMDB-a
            "CREATE TABLE IF NOT EXISTS audio_pref(key TEXT PRIMARY KEY, sel TEXT NOT NULL)",
            "CREATE TABLE IF NOT EXISTS original_lang(media TEXT NOT NULL, tmdb_id INTEGER NOT NULL, lang TEXT NOT NULL, PRIMARY KEY(media, tmdb_id))",
        )
        private val MIGRATIONS = listOf(
            "ALTER TABLE movies ADD COLUMN credits_done INTEGER DEFAULT 0",
            "ALTER TABLE shows ADD COLUMN credits_done INTEGER DEFAULT 0",
        )
    }
}

internal fun ResultSet.intOrNull(i: Int): Int? = getInt(i).let { if (wasNull()) null else it }
internal fun ResultSet.doubleOrNull(i: Int): Double? = getDouble(i).let { if (wasNull()) null else it }
internal fun splitList(s: String?): List<String> = s?.split('|')?.filter { it.isNotBlank() } ?: emptyList()
internal fun joinList(l: List<String>): String = l.joinToString("|") { it.replace('|', '/') }
