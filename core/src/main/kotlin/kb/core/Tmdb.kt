package kb.core

import kotlinx.serialization.json.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit

class TmdbException(msg: String) : Exception(msg)

/** Klijent za themoviedb.org. Prima v3 API ključ (32 znaka) ili v4 token (počinje sa eyJ). */
class Tmdb(private val key: () -> String) {
    val http: OkHttpClient = OkHttpClient.Builder()
        .apply { ExtraRoots.trust()?.let { (f, tm) -> sslSocketFactory(f, tm) } }
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()
    private val json = Json { ignoreUnknownKeys = true }

    data class Hit(
        val id: Int,
        val title: String,
        val originalTitle: String?,
        val year: Int?,
        val overview: String?,
        val poster: String?,
        val popularity: Double,
    ) {
        val posterUrl: String? get() = poster?.let { "https://image.tmdb.org/t/p/w154$it" }
    }

    fun get(path: String, vararg params: Pair<String, String?>): JsonObject {
        val k = key().trim()
        if (k.isEmpty()) throw TmdbException("TMDB ključ nije unesen (Podešavanja)")
        val b = "https://api.themoviedb.org/3/$path".toHttpUrl().newBuilder()
        params.forEach { (n, v) -> if (v != null) b.addQueryParameter(n, v) }
        val bearer = k.startsWith("eyJ")
        if (!bearer) b.addQueryParameter("api_key", k)
        val req = Request.Builder().url(b.build()).header("Accept", "application/json")
            .apply { if (bearer) header("Authorization", "Bearer $k") }
            .build()
        repeat(4) { attempt ->
            http.newCall(req).execute().use { r ->
                when {
                    r.code == 429 -> Thread.sleep(1200L * (attempt + 1))
                    r.code == 401 -> throw TmdbException("TMDB ključ nije ispravan")
                    r.code == 404 -> throw TmdbException("Nije pronađeno na TMDB-u")
                    !r.isSuccessful -> throw TmdbException("TMDB greška ${r.code}")
                    else -> return json.parseToJsonElement(r.body!!.string()).jsonObject
                }
            }
        }
        throw TmdbException("TMDB je trenutno preopterećen, probaj kasnije")
    }

    /** Provjera ključa — vraća null ako je ok, inače poruku greške. */
    fun verify(): String? = try {
        get("configuration"); null
    } catch (e: Exception) {
        e.message ?: "Greška"
    }

    fun searchMovies(q: String, year: Int?, lang: String = "en-US"): List<Hit> =
        get("search/movie", "query" to q, "year" to year?.toString(), "language" to lang, "include_adult" to "false")
            .arr("results").map { hit(it, "title", "original_title", "release_date") }

    fun searchShows(q: String, year: Int?, lang: String = "en-US"): List<Hit> =
        get("search/tv", "query" to q, "first_air_date_year" to year?.toString(), "language" to lang, "include_adult" to "false")
            .arr("results").map { hit(it, "name", "original_name", "first_air_date") }

    private fun hit(o: JsonObject, t: String, ot: String, date: String) = Hit(
        id = o.int("id") ?: 0,
        title = o.str(t) ?: "",
        originalTitle = o.str(ot),
        year = o.str(date)?.take(4)?.toIntOrNull(),
        overview = o.str("overview"),
        poster = o.str("poster_path"),
        popularity = o.dbl("popularity") ?: 0.0,
    )

    /** Skida sliku sa TMDB CDN-a u [dest]; vraća true ako slika postoji. */
    fun download(tmdbPath: String, size: String, dest: File): Boolean {
        if (dest.exists() && dest.length() > 0) return true
        val req = Request.Builder().url("https://image.tmdb.org/t/p/$size$tmdbPath").build()
        return try {
            http.newCall(req).execute().use { r ->
                if (!r.isSuccessful) return false
                dest.parentFile?.mkdirs()
                val tmp = File(dest.path + ".part")
                r.body!!.byteStream().use { inp -> tmp.outputStream().use { inp.copyTo(it) } }
                tmp.renameTo(dest)
            }
        } catch (e: Exception) {
            false
        }
    }

    /** Za prikaz rezultata pretrage — sirovi bajtovi slike. */
    fun fetchBytes(url: String): ByteArray? = try {
        http.newCall(Request.Builder().url(url).build()).execute().use { r ->
            if (r.isSuccessful) r.body!!.bytes() else null
        }
    } catch (e: Exception) {
        null
    }
}

internal fun JsonObject.str(k: String): String? = (this[k] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
internal fun JsonObject.int(k: String): Int? = (this[k] as? JsonPrimitive)?.intOrNull
internal fun JsonObject.dbl(k: String): Double? = (this[k] as? JsonPrimitive)?.doubleOrNull
internal fun JsonObject.obj(k: String): JsonObject? = this[k] as? JsonObject
internal fun JsonObject.arr(k: String): List<JsonObject> =
    (this[k] as? JsonArray)?.mapNotNull { it as? JsonObject } ?: emptyList()
