package kb.core

import java.sql.ResultSet

/** Osoba (glumac, režiser, kreator) — ključ je TMDB id. */
data class PersonRow(
    val tmdbId: Int,
    val name: String,
    val profile: String?,
    val bio: String? = null,
    val birthday: String? = null,
    val deathday: String? = null,
    val place: String? = null,
    val knownFor: String? = null,
    val bioDone: Boolean = false,
)

/** Uloga osobe u filmu ("m") ili seriji ("s"). job: cast | director | creator */
data class CreditRow(val media: String, val mediaId: Long, val person: Int, val job: String, val role: String?, val ord: Int)

private fun personOf(r: ResultSet, o: Int = 0) = PersonRow(
    tmdbId = r.getInt(o + 1), name = r.getString(o + 2) ?: "", profile = r.getString(o + 3), bio = r.getString(o + 4),
    birthday = r.getString(o + 5), deathday = r.getString(o + 6), place = r.getString(o + 7),
    knownFor = r.getString(o + 8), bioDone = r.getInt(o + 9) == 1,
)

private const val P_COLS = "p.tmdb_id,p.name,p.profile,p.bio,p.birthday,p.deathday,p.place,p.known_for,p.bio_done"

fun Repo.saveCredits(media: String, mediaId: Long, list: List<Pair<PersonRow, CreditRow>>) {
    db.tx {
        db.exec("DELETE FROM credits WHERE media=? AND media_id=?", media, mediaId)
        for ((p, c) in list) {
            db.exec(
                """INSERT INTO people(tmdb_id,name,profile) VALUES(?,?,?)
                   ON CONFLICT(tmdb_id) DO UPDATE SET name=excluded.name, profile=COALESCE(excluded.profile, people.profile)""",
                p.tmdbId, p.name, p.profile
            )
            db.exec(
                "INSERT OR REPLACE INTO credits(media,media_id,person,job,role,ord) VALUES(?,?,?,?,?,?)",
                media, mediaId, c.person, c.job, c.role, c.ord
            )
        }
        db.exec("UPDATE ${if (media == "m") "movies" else "shows"} SET credits_done=1 WHERE id=?", mediaId)
    }
}

/** Ljudi u filmu/seriji: prvo režija/kreatori, pa glumci po redu. */
fun Repo.credits(media: String, mediaId: Long): List<Pair<PersonRow, CreditRow>> = db.query(
    """SELECT $P_COLS, c.media,c.media_id,c.person,c.job,c.role,c.ord FROM credits c JOIN people p ON p.tmdb_id=c.person
       WHERE c.media=? AND c.media_id=? ORDER BY CASE c.job WHEN 'cast' THEN 1 ELSE 0 END, c.ord""",
    media, mediaId
) { r -> personOf(r) to CreditRow(r.getString(10), r.getLong(11), r.getInt(12), r.getString(13), r.getString(14), r.getInt(15)) }

fun Repo.person(tmdbId: Int): PersonRow? =
    db.query("SELECT $P_COLS FROM people p WHERE p.tmdb_id=?", tmdbId) { personOf(it) }.firstOrNull()

fun Repo.people(ids: Collection<Int>): List<PersonRow> =
    if (ids.isEmpty()) emptyList()
    else db.query("SELECT $P_COLS FROM people p WHERE p.tmdb_id IN (${ids.joinToString(",")})") { personOf(it) }

fun Repo.savePersonBio(id: Int, bio: String?, birthday: String?, deathday: String?, place: String?, knownFor: String?) {
    db.exec(
        "UPDATE people SET bio=?,birthday=?,deathday=?,place=?,known_for=?,bio_done=1 WHERE tmdb_id=?",
        bio, birthday, deathday, place, knownFor, id
    )
}

fun Repo.personCredits(tmdbId: Int): List<CreditRow> =
    db.query("SELECT media,media_id,person,job,role,ord FROM credits WHERE person=?", tmdbId) {
        CreditRow(it.getString(1), it.getLong(2), it.getInt(3), it.getString(4), it.getString(5), it.getInt(6))
    }

/** Filmovi/serije sa TMDB id-jem kojima još fale uloge. */
fun Repo.needCredits(): List<Triple<String, Long, Int>> =
    db.query("SELECT 'm',id,tmdb_id FROM movies WHERE tmdb_id IS NOT NULL AND COALESCE(credits_done,0)=0") {
        Triple(it.getString(1), it.getLong(2), it.getInt(3))
    } + db.query("SELECT 's',id,tmdb_id FROM shows WHERE tmdb_id IS NOT NULL AND COALESCE(credits_done,0)=0") {
        Triple(it.getString(1), it.getLong(2), it.getInt(3))
    }

fun Repo.resetCredits(media: String, id: Long) =
    db.exec("UPDATE ${if (media == "m") "movies" else "shows"} SET credits_done=0 WHERE id=?", id)

// ---------- omiljeni ----------

fun Repo.favorites(): List<Pair<String, Long>> =
    db.query("SELECT key, added_at FROM favorites ORDER BY added_at DESC") { it.getString(1) to it.getLong(2) }

fun Repo.favoriteKeys(): Set<String> = db.query("SELECT key FROM favorites") { it.getString(1) }.toSet()

fun Repo.setFavorite(key: String, fav: Boolean) {
    if (fav) db.exec("INSERT OR IGNORE INTO favorites(key,added_at) VALUES(?,?)", key, System.currentTimeMillis())
    else db.exec("DELETE FROM favorites WHERE key=?", key)
}
