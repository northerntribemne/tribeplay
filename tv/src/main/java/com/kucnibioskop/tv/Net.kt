package com.kucnibioskop.tv

import android.content.Context
import android.os.Build
import kb.core.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit

val USER_AGENT = "TribePlayTV/1.0 (${Build.MANUFACTURER} ${Build.MODEL})"

/** Stalna oznaka ovog TV-a (Android ID) — server po njoj prepoznaje odobrene uređaje i kad se IP promijeni. */
@Volatile var DEVICE_ID: String = ""

/** Klijent za Tribe Play server. */
class Api(val base: String) {
    companion object {
        val json = Json { ignoreUnknownKeys = true; explicitNulls = false; coerceInputValues = true; encodeDefaults = true }
        val http: OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .addInterceptor { c -> c.proceed(c.request().newBuilder().header("User-Agent", USER_AGENT).header("X-TP-Device", DEVICE_ID).build()) }
            .build()
    }

    fun url(path: String?): String? = path?.let { if (it.startsWith("http")) it else base + it }

    internal suspend inline fun <reified T> get(path: String): T = withContext(Dispatchers.IO) {
        http.newCall(Request.Builder().url(base + path).build()).execute().use { r ->
            if (!r.isSuccessful) throw IOException("Server je odgovorio greškom ${r.code}")
            json.decodeFromString<T>(r.body!!.string())
        }
    }

    private suspend fun post(path: String, body: String) = withContext(Dispatchers.IO) {
        runCatching {
            http.newCall(
                Request.Builder().url(base + path).post(body.toRequestBody("application/json".toMediaType())).build()
            ).execute().close()
        }
    }

    suspend fun info(): ServerInfoDto = get("/api/info")
    suspend fun home(): HomeDto = get("/api/home")
    suspend fun movies(): List<CardDto> = get("/api/movies")
    suspend fun shows(): List<CardDto> = get("/api/shows")
    suspend fun movie(id: Long): MovieDto = get("/api/movies/$id")
    suspend fun show(id: Long): ShowDto = get("/api/shows/$id")
    suspend fun episode(id: Long): EpisodeDto = get("/api/episodes/$id")
    suspend fun search(q: String): List<CardDto> = get("/api/search?q=" + java.net.URLEncoder.encode(q, "UTF-8"))

    suspend fun progress(key: String, pos: Long, dur: Long) =
        post("/api/progress", json.encodeToString(ProgressDto(key, pos, dur)))

    suspend fun watched(key: String, w: Boolean) =
        post("/api/watched", json.encodeToString(WatchedDto(key, w)))

    suspend fun person(id: Int): PersonDto = get("/api/person/$id")
    suspend fun tmdbInfo(type: String, id: Int): TmdbInfoDto = get("/api/tmdb/$type/$id")

    @kotlinx.serialization.Serializable
    data class FixHit(val id: Int, val title: String, val originalTitle: String? = null, val year: Int? = null,
                      val overview: String? = null, val poster: String? = null)

    /** Pretraga TMDB-a preko servera (ključ je na serveru). */
    suspend fun fixSearch(type: String, q: String, year: Int?): List<FixHit> =
        get("/api/fix/search?type=$type&q=" + java.net.URLEncoder.encode(q, "UTF-8") + (year?.let { "&year=$it" } ?: ""))

    /** Ručno poveži naslov sa TMDB-om. null = uspjelo. */
    suspend fun fixApply(type: String, id: Long, tmdbId: Int): String? = withContext(Dispatchers.IO) {
        runCatching {
            http.newCall(Request.Builder().url("$base/api/fix?type=$type&id=$id&tmdbId=$tmdbId").post(ByteArray(0).toRequestBody(null)).build())
                .execute().use { r -> if (r.isSuccessful) null else (r.body?.string()?.take(200) ?: "Greška ${r.code}") }
        }.getOrElse { it.message ?: "Server nije dostupan" }
    }

    /** Obriši film/seriju sa servera (fajlove). null = uspjelo, inače poruka servera. */
    suspend fun delete(type: String, id: Long): String? = withContext(Dispatchers.IO) {
        runCatching {
            http.newCall(Request.Builder().url("$base/api/library/$type/$id").delete().build()).execute().use { r ->
                if (r.isSuccessful) null else (r.body?.string()?.takeIf { it.isNotBlank() && it.length < 200 } ?: "Greška ${r.code}")
            }
        }.getOrElse { it.message ?: "Server nije dostupan" }
    }

    suspend fun favorite(key: String, fav: Boolean) =
        post("/api/favorite", json.encodeToString(FavoriteDto(key, fav)))
}

/** Pronalazi servere na mreži: broadcast "KB_DISCOVER" na UDP 8697. */
object Discovery {
    data class Found(val name: String, val url: String, val version: String)

    private fun broadcasts(): List<InetAddress> = runCatching {
        NetworkInterface.getNetworkInterfaces().toList()
            .filter { it.isUp && !it.isLoopback }
            .flatMap { ni -> ni.interfaceAddresses.mapNotNull { it.broadcast } }
    }.getOrDefault(emptyList()) + InetAddress.getByName("255.255.255.255")

    suspend fun scan(timeoutMs: Long = 2600): List<Found> = withContext(Dispatchers.IO) {
        val out = LinkedHashMap<String, Found>()
        runCatching {
            DatagramSocket().use { s ->
                s.broadcast = true
                s.soTimeout = 300
                val msg = ("KB_DISCOVER|" + DEVICE_ID).toByteArray()
                LanSweep.deviceId = DEVICE_ID
                val targets = broadcasts().distinct()
                val end = System.currentTimeMillis() + timeoutMs
                var nextSend = 0L
                while (System.currentTimeMillis() < end) {
                    if (System.currentTimeMillis() >= nextSend) {
                        targets.forEach { a -> runCatching { s.send(DatagramPacket(msg, msg.size, a, 8697)) } }
                        nextSend = System.currentTimeMillis() + 800
                    }
                    try {
                        val buf = ByteArray(512)
                        val p = DatagramPacket(buf, buf.size)
                        s.receive(p)
                        val parts = String(p.data, 0, p.length, Charsets.UTF_8).split('|')
                        if (parts.size >= 3 && parts[0] == "KB_SERVER") {
                            val url = "http://${p.address.hostAddress}:${parts[2]}"
                            out[url] = Found(parts[1], url, parts.getOrElse(3) { "" })
                        }
                    } catch (_: SocketTimeoutException) {
                    }
                }
            }
        }
        // zaključan telefon/tablet ne čuje broadcast — potraži servere direktno po kućnoj mreži
        val seen = out.keys.map { it.removePrefix("http://").substringBefore(':') }.toSet()
        runCatching {
            LanSweep.find(8696, skip = seen).forEach { h ->
                val url = "http://${h.ip}:${h.port}"
                out[url] = Found(h.name, url, h.version)
            }
        }
        out.values.toList()
    }
}

/** Trajno pamćenje: posljednji server. */
class Prefs(ctx: Context) {
    private val p = ctx.getSharedPreferences("kb", Context.MODE_PRIVATE)

    /** Omiljene osobe (TMDB id) — čuvaju se na TV-u, pa su iste na svakom serveru. */
    var favPeople: Set<String>
        get() = p.getStringSet("fav_people", emptySet())!!.toSet()
        set(v) = p.edit().putStringSet("fav_people", v).apply()
    /** Uklonjene sa omiljenih (da ih drugi server ne vrati). */
    var favPeopleRemoved: Set<String>
        get() = p.getStringSet("fav_people_removed", emptySet())!!.toSet()
        set(v) = p.edit().putStringSet("fav_people_removed", v).apply()

    fun setFavPerson(id: Int, fav: Boolean) {
        val k = id.toString()
        if (fav) { favPeople = favPeople + k; favPeopleRemoved = favPeopleRemoved - k }
        else { favPeople = favPeople - k; favPeopleRemoved = favPeopleRemoved + k }
    }
    var serverUrl: String?
        get() = p.getString("server_url", null)
        set(v) = p.edit().putString("server_url", v).apply()
    var serverName: String?
        get() = p.getString("server_name", null)
        set(v) = p.edit().putString("server_name", v).apply()

    // izgled titla (indeksi u SubStyle listama)
    var subColor: Int
        get() = p.getInt("sub_color", 0)
        set(v) = p.edit().putInt("sub_color", v).apply()
    var subSize: Int
        get() = p.getInt("sub_size", 1)
        set(v) = p.edit().putInt("sub_size", v).apply()
    var subBg: Int
        get() = p.getInt("sub_bg", 0)
        set(v) = p.edit().putInt("sub_bg", v).apply()

    /** Slika filma: 0 original (crne trake), 1 popuni ekran (odsiječe ivice), 2 razvuci. */
    var videoMode: Int
        get() = p.getInt("video_mode", 0)
        set(v) = p.edit().putInt("video_mode", v).apply()
}

/**
 * Keš podataka u memoriji: detalji se prikažu odmah (iz kartice na koju je kliknuto),
 * a plejer ne mora ponovo da pita server za ono što je ekran detalja već učitao.
 */
object DtoCache {
    /** Povećava se kad se nešto obriše — glavni ekran tada ponovo učita liste. */
    val changed = androidx.compose.runtime.mutableIntStateOf(0)
    val cards = HashMap<String, CardDto>()      // "movie:5", "show:3"
    val movies = HashMap<Long, MovieDto>()
    val shows = HashMap<Long, ShowDto>()
    fun episode(id: Long): Pair<EpisodeDto, ShowDto>? {
        for (s in shows.values) s.seasons.forEach { se -> se.episodes.firstOrNull { it.id == id }?.let { return it to s } }
        return null
    }
}

/** Mjerenje vremena u logcat (tag KB). */
fun kbLog(msg: String) = android.util.Log.i("KB", msg)

/** Mogućnosti izgleda titla. */
object SubStyle {
    val colors = listOf("Bijela" to 0xFFFFFFFF.toInt(), "Žuta" to 0xFFFFE14D.toInt(), "Siva" to 0xFFCFCFCF.toInt())
    val sizes = listOf("Mala" to 0.045f, "Srednja" to 0.058f, "Velika" to 0.070f, "Vrlo velika" to 0.084f)
    val backgrounds = listOf("Bez (obrub)" to 0x00000000, "Providna traka" to 0x99000000.toInt(), "Crna traka" to 0xFF000000.toInt())
}


/**
 * Omiljeni glumci zajednički za sve servere: TV je „izvor istine".
 * Pri učitavanju početne: pošalji serveru ono što TV ima a on nema, ukloni sa servera ono što je na TV-u uklonjeno,
 * a ono što server ima (npr. dodato sa drugog TV-a) zapamti na TV-u.
 */
object FavSync {
    /** true = server je promijenjen, početnu treba ponovo učitati. */
    suspend fun sync(api: Api, prefs: Prefs, h: HomeDto): Boolean {
        val server = h.favoritePeople.map { it.id.toString() }.toSet()
        val local = prefs.favPeople
        val removed = prefs.favPeopleRemoved
        var changed = false
        (local - server).forEach { api.favorite("p:$it", true); changed = true }
        (server intersect removed).forEach { api.favorite("p:$it", false); changed = true }
        val learned = server - local - removed
        if (learned.isNotEmpty()) prefs.favPeople = local + learned
        return changed
    }
}
