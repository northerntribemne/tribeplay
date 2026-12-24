package kb.player

import kb.core.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.prefs.Preferences

/** Podešavanja plejera (Windows registar, HKCU\Software\JavaSoft\Prefs\tribeplay\player) — ista za server i za laptop. */
object PlayerPrefs {
    private val p: Preferences = Preferences.userRoot().node("tribeplay/player")
    var subColor: Int get() = p.getInt("subColor", 0); set(v) = p.putInt("subColor", v)
    var subSize: Int get() = p.getInt("subSize", 1); set(v) = p.putInt("subSize", v)
    var subBg: Int get() = p.getInt("subBg", 0); set(v) = p.putInt("subBg", v)
    var videoMode: Int get() = p.getInt("videoMode", 0); set(v) = p.putInt("videoMode", v)
    var volume: Int get() = p.getInt("volume", 100); set(v) = p.putInt("volume", v)

    /** Stalna oznaka ovog računara (server po njoj prepoznaje odobrene uređaje i kad se IP promijeni). */
    val deviceId: String by lazy {
        p.get("deviceId", null) ?: ("pc-" + java.util.UUID.randomUUID().toString().take(13)).also { p.put("deviceId", it); p.flush() }
    }
}

/** Mogućnosti izgleda titla (iste kao na TV-u). */
object SubStyle {
    val colors = listOf("Bijela" to 0xFFFFFFFF, "Žuta" to 0xFFFFE14D, "Siva" to 0xFFCFCFCF)
    /** udio visine slike */
    val sizes = listOf("Mala" to 0.045f, "Srednja" to 0.058f, "Velika" to 0.070f, "Vrlo velika" to 0.084f)
    val backgrounds = listOf("Bez (obrub)" to 0x00000000L, "Providna traka" to 0x99000000L, "Crna traka" to 0xFF000000L)
}

val PLAYER_UA: String = "TribePlayPlejer/1.0 (" + (runCatching { java.net.InetAddress.getLocalHost().hostName }.getOrNull() ?: "Windows") + ")"

/** Ugrađeni tekstualni titl iz MKV-a (server ga daje kao VTT). */
@Serializable
data class EmbSubDto(val index: Int, val language: String = "und", val label: String = "", val default: Boolean = false, val url: String)

/** Klijent za Tribe Play server (isti API kao TV aplikacija). */
class PlayerApi(base: String) {
    val base = base.trimEnd('/')

    companion object {
        val json = Json { ignoreUnknownKeys = true; explicitNulls = false; coerceInputValues = true; encodeDefaults = true }
        val http: OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .addInterceptor { c ->
                c.proceed(c.request().newBuilder().header("User-Agent", PLAYER_UA).header("X-TP-Device", PlayerPrefs.deviceId).build())
            }
            .build()
    }

    fun url(path: String?): String? = path?.let { if (it.startsWith("http")) it else base + it }

    fun text(path: String): String =
        http.newCall(Request.Builder().url(url(path)!!).build()).execute().use { r ->
            if (!r.isSuccessful) throw IOException("Server je odgovorio greškom ${r.code}")
            r.body!!.string()
        }

    inline fun <reified T> get(path: String): T = json.decodeFromString<T>(text(path))

    private fun post(path: String, body: String) = runCatching {
        http.newCall(Request.Builder().url(base + path).post(body.toRequestBody("application/json".toMediaType())).build()).execute().close()
    }

    fun info(): ServerInfoDto = get("/api/info")
    fun home(): HomeDto = get("/api/home")
    fun movies(): List<CardDto> = get("/api/movies")
    fun shows(): List<CardDto> = get("/api/shows")
    fun movie(id: Long): MovieDto = get("/api/movies/$id")
    fun show(id: Long): ShowDto = get("/api/shows/$id")
    fun episode(id: Long): EpisodeDto = get("/api/episodes/$id")
    fun search(q: String): List<CardDto> = get("/api/search?q=" + java.net.URLEncoder.encode(q, "UTF-8"))
    fun embSubs(kind: String, id: Long): List<EmbSubDto> = runCatching { get<List<EmbSubDto>>("/api/embsubs/$kind/$id") }.getOrDefault(emptyList())
    fun progress(key: String, pos: Long, dur: Long) = post("/api/progress", json.encodeToString(ProgressDto(key, pos, dur)))
    fun watched(key: String, w: Boolean) = post("/api/watched", json.encodeToString(WatchedDto(key, w)))
    fun favorite(key: String, fav: Boolean) = post("/api/favorite", json.encodeToString(FavoriteDto(key, fav)))
    fun person(id: Int): PersonDto = get("/api/person/$id")
}

/** Titl u vremenu. */
class Cue(val start: Long, val end: Long, val text: String)

object Vtt {
    private val TS = Regex("""(?:(\d+):)?(\d{1,2}):(\d{2})[.,](\d{1,3})\s*-->\s*(?:(\d+):)?(\d{1,2}):(\d{2})[.,](\d{1,3})""")
    private val TAG = Regex("""<[^>]*>|\{\\[^}]*}""")

    fun parse(s: String): List<Cue> {
        val out = ArrayList<Cue>()
        val lines = s.replace("\r", "").split('\n')
        var i = 0
        while (i < lines.size) {
            val m = TS.find(lines[i]); if (m == null) { i++; continue }
            val g = m.groupValues
            fun ms(h: String, mm: String, ss: String, f: String) =
                ((h.toLongOrNull() ?: 0) * 3600 + mm.toLong() * 60 + ss.toLong()) * 1000 + f.padEnd(3, '0').toLong()
            val st = ms(g[1], g[2], g[3], g[4]); val en = ms(g[5], g[6], g[7], g[8])
            i++
            val sb = StringBuilder()
            while (i < lines.size && lines[i].isNotBlank()) { if (sb.isNotEmpty()) sb.append('\n'); sb.append(lines[i]); i++ }
            val t = sb.toString().replace(TAG, "").replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
                .replace("&nbsp;", " ").replace("\\N", "\n").trim()
            if (t.isNotEmpty()) out.add(Cue(st, en, t))
        }
        out.sortBy { it.start }
        return out
    }

    /** Tekst aktivan u trenutku t (može ih biti više odjednom). */
    fun at(cues: List<Cue>, t: Long): String? {
        if (cues.isEmpty()) return null
        var lo = 0; var hi = cues.lastIndex; var last = -1
        while (lo <= hi) { val mid = (lo + hi) ushr 1; if (cues[mid].start <= t) { last = mid; lo = mid + 1 } else hi = mid - 1 }
        if (last < 0) return null
        val act = ArrayList<String>()
        var k = last
        while (k >= 0 && last - k < 12) { val c = cues[k]; if (c.end > t) act.add(0, c.text); k-- }
        return act.takeIf { it.isNotEmpty() }?.joinToString("\n")
    }
}
