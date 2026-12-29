package kb.core

import java.io.File
import java.util.Locale
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * Izbor zvuka za web plejer. Browser na televizoru uzme prvi zvuk iz fajla (npr. italijanski) i ne nudi izbor,
 * zato server u zaglavlju koje šalje sakrije sve zvukove osim izabranog (fajl na disku se ne dira).
 * Oznaka zvuka je „jezik.redni broj u tom jeziku" (eng.0) — važi za cijelu seriju i kad epizode nemaju isti raspored.
 */
class WebAudio(private val repo: Repo, private val tmdb: Tmdb) {
    data class Option(val sel: String, val label: String, val current: Boolean)

    fun options(kind: String?, id: Long, file: File): List<Option> {
        val tr = MkvSubs.audio(file)
        val cur = pick(kind, id, tr, null)
        return tr.map { Option(sel(tr, it), label(tr, it), it === cur) }
    }

    /** Bajtovi koje treba izmijeniti da browser vidi samo jedan zvuk. [want] = oznaka; „file" = kako je u fajlu. */
    fun patches(kind: String?, id: Long, file: File, want: String?): List<Pair<Long, Byte>> {
        val tr = MkvSubs.audio(file)
        if (tr.size < 2 || want == "file") return emptyList()
        val keep = pick(kind, id, tr, want) ?: return emptyList()
        // A_EAC3 → X_EAC3: nepoznat kodek, plejer preskoči trag (isto kao za ugrađene titlove)
        return tr.filter { it !== keep && it.codecPos >= 0 }.map { it.codecPos to 'X'.code.toByte() }
    }

    /** Zapamti izbor (za cijelu seriju, odnosno film) — važi za sve televizore. */
    fun save(kind: String?, id: Long, file: File, want: String): Boolean {
        val tr = MkvSubs.audio(file)
        if (tr.none { sel(tr, it) == want }) return false
        repo.saveAudioPref(title(kind, id)?.key ?: return false, want)
        return true
    }

    private class Title(val key: String, val type: String, val tmdbId: Int?)

    private fun title(kind: String?, id: Long): Title? = when (kind) {
        "movie" -> repo.movie(id)?.let { Title(key("movie", it.tmdbId, id), "movie", it.tmdbId) }
        "episode" -> repo.episode(id)?.let { e -> Title(key("show", repo.show(e.showId)?.tmdbId, e.showId), "show", repo.show(e.showId)?.tmdbId) }
        else -> null
    }

    private fun key(type: String, tmdbId: Int?, id: Long) = if (tmdbId != null) "$type:t$tmdbId" else "$type:$id"

    private fun pick(kind: String?, id: Long, tr: List<MkvSubs.Track>, want: String?): MkvSubs.Track? {
        if (tr.size < 2) return tr.firstOrNull()
        fun find(s: String?) = s?.let { x -> tr.firstOrNull { sel(tr, it) == x } }
        find(want)?.let { return it }
        val t = title(kind, id)
        find(t?.let { repo.audioPref(it.key) })?.let { return it }
        val real = tr.filter { !commentary(it) }.ifEmpty { tr }
        // bez oznake „podrazumijevan" MKV podrazumijeva da jeste, pa se gleda prvi takav
        val def = real.firstOrNull { it.default } ?: real.first()
        if (norm(def.language) in OURS || real.all { norm(it.language) == norm(def.language) }) return def
        fun byLang(l: String?) = l?.let { x -> real.filter { norm(it.language) == x }.let { m -> m.firstOrNull { it.default } ?: m.firstOrNull() } }
        return byLang(t?.let { original(it) }) ?: byLang("eng") ?: def
    }

    /** Originalni jezik naslova sa TMDB-a (pamti se). Ne čeka duže od 2,5 s da film ne kasni kad nema interneta. */
    private fun original(t: Title): String? {
        val tid = t.tmdbId ?: return null
        repo.originalLang(t.type, tid)?.let { return norm(it) }
        val f = FutureTask { runCatching { tmdb.get(if (t.type == "movie") "movie/$tid" else "tv/$tid").str("original_language") }.getOrNull() }
        thread(isDaemon = true, name = "kb-olang") { f.run() }
        val l = runCatching { f.get(2500, TimeUnit.MILLISECONDS) }.getOrNull() ?: return null
        repo.saveOriginalLang(t.type, tid, l)
        return norm(l)
    }

    companion object {
        private val OURS = setOf("srp", "hrv", "bos", "cnr")
        private val COMMENT = Regex("(?i)comment|komentar|descri|opis za")
        private val ALIAS = mapOf(
            "fre" to "fra", "ger" to "deu", "chi" to "zho", "cn" to "zho", "cze" to "ces", "dut" to "nld", "gre" to "ell", "rum" to "ron",
            "slo" to "slk", "mac" to "mkd", "alb" to "sqi", "ice" to "isl", "per" to "fas", "scc" to "srp", "scr" to "hrv",
        )
        private val NAMES = mapOf(
            "eng" to "Engleski", "ita" to "Italijanski", "srp" to "Srpski", "hrv" to "Hrvatski", "bos" to "Bosanski", "cnr" to "Crnogorski",
            "slv" to "Slovenački", "mkd" to "Makedonski", "sqi" to "Albanski", "deu" to "Njemački", "fra" to "Francuski", "spa" to "Španski",
            "por" to "Portugalski", "rus" to "Ruski", "ukr" to "Ukrajinski", "pol" to "Poljski", "ces" to "Češki", "slk" to "Slovački",
            "hun" to "Mađarski", "ron" to "Rumunski", "bul" to "Bugarski", "ell" to "Grčki", "tur" to "Turski", "nld" to "Holandski",
            "swe" to "Švedski", "nor" to "Norveški", "nob" to "Norveški", "dan" to "Danski", "fin" to "Finski", "isl" to "Islandski",
            "jpn" to "Japanski", "kor" to "Korejski", "zho" to "Kineski", "hin" to "Hindski", "ara" to "Arapski", "heb" to "Hebrejski", "fas" to "Persijski",
        )

        /** Jezik kao tri slova (en / eng / en-US → eng; fre → fra). */
        fun norm(l: String): String {
            val x = l.lowercase().substringBefore('-').trim()
            ALIAS[x]?.let { return it }
            return if (x.length == 2) runCatching { Locale(x).isO3Language }.getOrNull()?.ifBlank { null } ?: x else x.ifBlank { "und" }
        }

        private fun commentary(t: MkvSubs.Track) = t.name?.let { COMMENT.containsMatchIn(it) } == true

        fun sel(all: List<MkvSubs.Track>, t: MkvSubs.Track): String {
            val l = norm(t.language).filter { it.isLetterOrDigit() }
            return "$l.${all.takeWhile { it !== t }.count { norm(it.language) == norm(t.language) }}"
        }

        fun label(all: List<MkvSubs.Track>, t: MkvSubs.Track): String {
            val l = norm(t.language)
            val n = NAMES[l] ?: "Zvuk ${all.indexOfFirst { it === t } + 1}"
            val more = when {
                commentary(t) -> "komentar"
                all.count { norm(it.language) == l } > 1 || l !in NAMES -> t.name?.takeIf { it.isNotBlank() } ?: t.codec.removePrefix("A_")
                else -> null
            }
            return if (more == null) n else "$n ($more)"
        }
    }
}
