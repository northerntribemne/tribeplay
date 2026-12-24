package kb.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

/**
 * IMDb ocjene preko OMDb-a (omdbapi.com, besplatan ključ = 1000 upita dnevno).
 * IMDb id daje TMDB (external_ids), ocjenu OMDb. Čuva se u tabeli imdb po TMDB id-u,
 * osvježava se jednom mjesečno; bez ključa se ništa ne radi i ocjena se ne prikazuje.
 */
class Imdb(private val repo: Repo, private val tmdb: Tmdb, private val settings: Settings) {
    @Volatile private var ratings: Map<String, Double>? = null

    private fun all(): Map<String, Double> = ratings ?: repo.imdbAll().also { ratings = it }

    /** Ocjena za "movie"/"show" + TMDB id, ili null. */
    fun of(type: String, tmdbId: Int?): Double? = tmdbId?.let { all()["$type:$it"] }

    class LimitException(msg: String) : Exception(msg)

    /** OMDb odgovor: ocjena (null = IMDb je nema) i broj glasova. Baca LimitException kad ključ ne valja ili je dnevna granica. */
    fun omdb(imdbId: String): Pair<Double?, Int?> {
        val key = settings.omdbKey
        val bytes = tmdb.fetchBytes("https://www.omdbapi.com/?i=$imdbId&apikey=$key") ?: throw LimitException("OMDb nije dostupan")
        val o = Json.parseToJsonElement(String(bytes, Charsets.UTF_8)).jsonObject
        if (o.str("Response") == "False") {
            val err = o.str("Error") ?: "greška"
            if (err.contains("limit", true) || err.contains("key", true)) throw LimitException(err)
            return null to null
        }
        return o.str("imdbRating")?.toDoubleOrNull() to o.str("imdbVotes")?.replace(",", "")?.toIntOrNull()
    }

    /** null = ključ radi. */
    fun verify(): String? = try {
        if (settings.omdbKey.isBlank()) "Ključ nije unesen" else { omdb("tt0111161"); null }
    } catch (e: LimitException) {
        if (e.message?.contains("key", true) == true) "OMDb ključ nije ispravan" else e.message
    } catch (e: Exception) { e.message ?: "Greška" }

    /** IMDb id preko TMDB-a. */
    fun imdbIdOf(type: String, tmdbId: Int): String? = runCatching {
        tmdb.get(if (type == "movie") "movie/$tmdbId/external_ids" else "tv/$tmdbId/external_ids").str("imdb_id")
    }.getOrNull()

    /** Dopuni ocjene koje fale ili su starije od mjesec dana (najviše [max] upita po prolazu). */
    fun refresh(max: Int = 300, progress: (Int, Int) -> Unit = { _, _ -> }) {
        if (settings.omdbKey.isBlank() || settings.tmdbKey.isBlank()) return
        val fetched = repo.imdbFetched()
        val rated = all()
        val now = System.currentTimeMillis()
        // sa ocjenom: osvježi jednom mjesečno; BEZ ocjene (novi film, još nema glasova): probaj ponovo svaka 2 dana
        val todo = (repo.movies().mapNotNull { it.tmdbId }.distinct().map { "movie" to it } +
            repo.shows().mapNotNull { it.tmdbId }.distinct().map { "show" to it })
            .filter { (t, id) -> (fetched["$t:$id"] ?: 0L) < now - (if ("$t:$id" in rated) 30L else 2L) * 86_400_000 }
            .take(max)
        if (todo.isEmpty()) return
        var n = 0
        for ((t, id) in todo) {
            progress(n++, todo.size)
            val imdbId = repo.imdbIdCached(t, id) ?: imdbIdOf(t, id)
            if (imdbId == null) { repo.saveImdb(t, id, null, null, null); continue }
            try {
                val (r, v) = omdb(imdbId)
                repo.saveImdb(t, id, imdbId, r, v)
            } catch (e: LimitException) {
                Log.i("IMDb ocjene: ${e.message} — nastavljam pri sljedećem skeniranju"); break
            } catch (e: Exception) {
                Log.e("imdb $t:$id", e)
            }
        }
        ratings = null
        Log.i("IMDb ocjene: obrađeno $n")
    }

    /**
     * Ocjena i za naslov kog nema u OVOJ biblioteci (npr. film na telefonu-serveru): iz keša, ili jednim upitom pa upiši.
     * Već probani (i bez ocjene) se ne traže ponovo. null = nema ocjene / nema ključa.
     */
    fun ensure(type: String, tmdbId: Int): Double? {
        of(type, tmdbId)?.let { return it }
        if (settings.omdbKey.isBlank() || settings.tmdbKey.isBlank()) return null
        if (repo.imdbFetched().containsKey("$type:$tmdbId")) return null
        val imdbId = repo.imdbIdCached(type, tmdbId) ?: imdbIdOf(type, tmdbId)
        if (imdbId == null) { repo.saveImdb(type, tmdbId, null, null, null); ratings = null; return null }
        return try {
            val (r, v) = omdb(imdbId)
            repo.saveImdb(type, tmdbId, imdbId, r, v); ratings = null; r
        } catch (e: Exception) { null }
    }

    /**
     * Pri otvaranju detalja: ako naslov još nema ocjenu, a posljednji pokušaj je stariji od 12 sati, pitaj odmah ponovo
     * (novi filmovi dobiju IMDb ocjenu tek kad skupe glasove). Vraća ocjenu ili null.
     */
    fun recheck(type: String, tmdbId: Int?): Double? {
        if (tmdbId == null) return null
        of(type, tmdbId)?.let { return it }
        if (settings.omdbKey.isBlank() || settings.tmdbKey.isBlank()) return null
        val last = repo.imdbFetched()["$type:$tmdbId"] ?: 0L
        if (System.currentTimeMillis() - last < 12L * 3_600_000) return null
        val imdbId = repo.imdbIdCached(type, tmdbId) ?: imdbIdOf(type, tmdbId)
        if (imdbId == null) { repo.saveImdb(type, tmdbId, null, null, null); return null }
        return try {
            val (r, v) = omdb(imdbId)
            repo.saveImdb(type, tmdbId, imdbId, r, v); ratings = null; r
        } catch (e: Exception) { null }
    }

    /** Za naslov van biblioteke (filmografija) — bez upisa u bazu. */
    fun forInfo(type: String, en: JsonObject, tmdbId: Int): Double? {
        if (settings.omdbKey.isBlank()) return null
        val imdbId = en.str("imdb_id") ?: en.obj("external_ids")?.str("imdb_id") ?: return null
        return runCatching { omdb(imdbId).first }.getOrNull()
    }
}
