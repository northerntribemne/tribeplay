package kb.core

import java.io.File
import java.io.RandomAccessFile
import java.util.concurrent.ConcurrentHashMap

/**
 * Tekstualni titlovi UGRAĐENI u MKV (SRT/ASS/WebVTT), bez ffmpeg-a — sopstveni EBML čitač.
 * Browser (Hisense VIDAA) ne zna da ih pročita iz videa, pa ih server izvuče i pošalje kao WebVTT.
 * Slikovni titlovi (PGS/VobSub sa Blu-ray/DVD) se ne mogu pretvoriti u tekst i preskaču se.
 */
object MkvSubs {
    data class Track(val index: Int, val number: Long, val codec: String, val language: String, val name: String?, val default: Boolean, val forced: Boolean, val codecPos: Long = -1) {
        val label: String
            get() {
                val lang = LANG[language.lowercase()] ?: language.ifBlank { "Nepoznat" }
                val extra = listOfNotNull(name?.takeIf { it.isNotBlank() && !it.equals(lang, true) }, if (forced) "forsirani" else null)
                return if (extra.isEmpty()) lang else "$lang (${extra.joinToString(", ")})"
            }
    }

    private val LANG = mapOf(
        "srp" to "Srpski", "scc" to "Srpski", "sr" to "Srpski", "hrv" to "Hrvatski", "scr" to "Hrvatski", "hr" to "Hrvatski",
        "bos" to "Bosanski", "bs" to "Bosanski", "cnr" to "Crnogorski", "slv" to "Slovenački", "sl" to "Slovenački",
        "mkd" to "Makedonski", "mac" to "Makedonski", "eng" to "English", "en" to "English", "ger" to "Deutsch", "deu" to "Deutsch",
        "fre" to "Français", "fra" to "Français", "ita" to "Italiano", "spa" to "Español", "rus" to "Русский", "und" to "Nepoznat",
    )

    private val TEXT_CODECS = setOf("S_TEXT/UTF8", "S_TEXT/ASS", "S_TEXT/SSA", "S_TEXT/WEBVTT", "S_TEXT/ASCII")

    // ---------------------------------------------------------------- EBML čitač

    private class Reader(f: File) : AutoCloseable {
        val raf = RandomAccessFile(f, "r")
        val len = raf.length()
        private val buf = ByteArray(8192)
        private var bufStart = 0L
        private var bufLen = 0
        var pos = 0L

        private fun fill() {
            raf.seek(pos); bufStart = pos
            bufLen = maxOf(0, raf.read(buf, 0, buf.size))
        }

        fun byte(): Int {
            if (pos < bufStart || pos >= bufStart + bufLen) { fill(); if (bufLen == 0) throw java.io.EOFException() }
            return buf[(pos++ - bufStart).toInt()].toInt() and 0xFF
        }

        fun bytes(n: Int): ByteArray = ByteArray(n) { byte().toByte() }

        /** ID elementa (sa bitovima dužine, kao u specifikaciji). */
        fun id(): Long {
            val b = byte()
            var l = 1; var m = 0x80
            while (l <= 4 && b and m == 0) { l++; m = m shr 1 }
            if (l > 4) return -1
            var v = b.toLong()
            repeat(l - 1) { v = (v shl 8) or byte().toLong() }
            return v
        }

        /** Veličina elementa; -1 = nepoznata. */
        fun size(): Long {
            val b = byte()
            var l = 1; var m = 0x80
            while (l <= 8 && b and m == 0) { l++; m = m shr 1 }
            if (l > 8) return -1
            var v = (b and (m - 1)).toLong()
            var allOnes = v == (m - 1).toLong()
            repeat(l - 1) { val x = byte(); if (x != 0xFF) allOnes = false; v = (v shl 8) or x.toLong() }
            return if (allOnes) -1 else v
        }

        fun uint(n: Long): Long { var v = 0L; repeat(n.toInt()) { v = (v shl 8) or byte().toLong() }; return v }
        fun str(n: Long): String = String(bytes(n.toInt()), Charsets.UTF_8).trimEnd('\u0000')
        override fun close() = raf.close()
    }

    private const val SEGMENT = 0x18538067L
    private const val INFO = 0x1549A966L
    private const val TIMESCALE = 0x2AD7B1L
    private const val TRACKS = 0x1654AE6BL
    private const val TRACK_ENTRY = 0xAEL
    private const val CLUSTER = 0x1F43B675L
    private const val CLUSTER_TC = 0xE7L
    private const val SIMPLE_BLOCK = 0xA3L
    private const val BLOCK_GROUP = 0xA0L
    private const val BLOCK = 0xA1L
    private const val BLOCK_DUR = 0x9BL

    private data class Info(val tracks: List<Track>, val audio: List<Track>, val segStart: Long, val segEnd: Long, val firstCluster: Long, val scale: Long)

    private fun parseTrack(r: Reader, end: Long, idx: Int): Track? {
        var num = 0L; var type = 0L; var codec = ""; var lang = "eng"; var ietf: String? = null; var name: String? = null
        var def = true; var forced = false; var codecPos = -1L
        while (r.pos < end) {
            val id = r.id(); val sz = r.size(); val e = r.pos + sz
            when (id) {
                0xD7L -> num = r.uint(sz)
                0x83L -> type = r.uint(sz)
                0x86L -> { codecPos = r.pos; codec = r.str(sz) }
                0x22B59CL -> lang = r.str(sz)
                0x22B59DL -> ietf = r.str(sz)
                0x536EL -> name = r.str(sz)
                0x88L -> def = r.uint(sz) != 0L
                0x55AAL -> forced = r.uint(sz) != 0L
            }
            r.pos = e
        }
        val text = type == 17L && codec in TEXT_CODECS
        if (!text && type != 2L) return null
        return Track(idx, num, codec, (ietf?.substringBefore('-') ?: lang), name, def, forced, codecPos)
    }

    private fun readInfo(f: File): Info? = Reader(f).use { r ->
        if (r.id() != 0x1A45DFA3L) return null
        val hdr = r.size()
        r.pos += hdr
        if (r.id() != SEGMENT) return null
        val sz = r.size()
        val segStart = r.pos
        val segEnd = if (sz < 0) r.len else minOf(r.len, segStart + sz)
        val tracks = mutableListOf<Track>()
        val audio = mutableListOf<Track>()
        var scale = 1_000_000L
        var firstCluster = -1L
        var gotTracks = false
        while (r.pos < segEnd) {
            val at = r.pos
            val id = r.id(); val s = r.size()
            if (id == CLUSTER) { if (firstCluster < 0) firstCluster = at; if (gotTracks) break; if (s < 0) break; r.pos += s; continue }
            if (s < 0) break
            val e = r.pos + s
            when (id) {
                INFO -> while (r.pos < e) { val i = r.id(); val z = r.size(); val ee = r.pos + z; if (i == TIMESCALE) scale = r.uint(z); r.pos = ee }
                TRACKS -> {
                    gotTracks = true
                    var n = 0
                    while (r.pos < e) { val i = r.id(); val z = r.size(); val ee = r.pos + z
                        if (i == TRACK_ENTRY) parseTrack(r, ee, n)?.let { t -> (if (t.codec in TEXT_CODECS) tracks else audio).let { l -> l += t.copy(index = l.size) } }
                        n++; r.pos = ee }
                }
            }
            r.pos = e
        }
        Info(tracks, audio, segStart, segEnd, firstCluster, scale)
    }

    // ---------------------------------------------------------------- javni dio

    private val NONE = emptyList<Track>() to emptyList<Track>()
    private val trackCache = ConcurrentHashMap<String, Pair<List<Track>, List<Track>>>()

    /** Tekstualni titlovi u MKV-u (brzo — čita samo zaglavlje). */
    fun tracks(f: File): List<Track> = both(f).first

    /** Zvukovi u MKV-u, redom kao u fajlu. */
    fun audio(f: File): List<Track> = both(f).second

    private fun both(f: File): Pair<List<Track>, List<Track>> {
        if (!f.name.lowercase().endsWith(".mkv") && !f.name.lowercase().endsWith(".webm")) return NONE
        val key = "${f.path}|${f.length()}|${f.lastModified()}"
        return trackCache.getOrPut(key) { runCatching { readInfo(f)?.let { it.tracks to it.audio } }.onFailure { Log.e("mkv tracks", it) }.getOrNull() ?: NONE }
    }

    /**
     * Za web plejer: TV (Hisense) sam crta podrazumijevani ugrađeni titl iz MKV-a, a stranica crta svoj → dva titla
     * jedan preko drugog. Zato se u zaglavlju koje se šalje browser-u CodecID tekstualnih titlova promijeni
     * "S_TEXT/…" → "X_TEXT/…" (ista dužina, fajl na disku se ne dira): TV ne zna taj kodek i preskoči trag.
     * Vraća (pozicija u fajlu, novi bajt).
     */
    fun hidePatches(f: File): List<Pair<Long, Byte>> = tracks(f).filter { it.codecPos >= 0 }.map { it.codecPos to 'X'.code.toByte() }

    private val locks = ConcurrentHashMap<String, Any>()

    /** WebVTT za titl [index]; izvlači sve titlove fajla u jednom prolazu i čuva ih u [cacheDir]. */
    fun vtt(f: File, index: Int, cacheDir: File): String? {
        val tr = tracks(f)
        if (index !in tr.indices) return null
        val base = "${(f.path + f.length() + f.lastModified()).hashCode().toUInt()}"
        val out = File(cacheDir, "$base-$index.vtt")
        if (out.isFile) return out.readText()
        synchronized(locks.getOrPut(base) { Any() }) {
            if (out.isFile) return out.readText()
            val t0 = System.currentTimeMillis()
            val all = extract(f, tr)
            cacheDir.mkdirs()
            tr.forEach { t -> File(cacheDir, "$base-${t.index}.vtt").writeText(all[t.number] ?: "WEBVTT\n\n") }
            Log.i("Izvučeni ugrađeni titlovi (${tr.size}) iz ${f.name} za ${(System.currentTimeMillis() - t0) / 1000} s")
        }
        return out.takeIf { it.isFile }?.readText()
    }

    private class Cue(val start: Long, var end: Long, val text: String)

    private fun extract(f: File, tracks: List<Track>): Map<Long, String> {
        val info = readInfo(f) ?: return emptyMap()
        val byNum = tracks.associateBy { it.number }
        val cues = HashMap<Long, MutableList<Cue>>()
        val nsPerUnit = info.scale
        Reader(f).use { r ->
            r.pos = if (info.firstCluster >= 0) info.firstCluster else info.segStart
            while (r.pos < info.segEnd) {
                val id = runCatching { r.id() }.getOrNull() ?: break
                val sz = r.size()
                if (id != CLUSTER) { if (sz < 0) break; r.pos += sz; continue }
                val cEnd = if (sz < 0) info.segEnd else r.pos + sz
                var clusterTc = 0L
                while (r.pos < cEnd) {
                    val at = r.pos
                    val cid = r.id(); val csz = r.size()
                    if (cid == CLUSTER) { r.pos = at; break }  // klaster nepoznate veličine — počinje sljedeći
                    if (csz < 0) break
                    val e = r.pos + csz
                    when (cid) {
                        CLUSTER_TC -> clusterTc = r.uint(csz)
                        SIMPLE_BLOCK -> readBlock(r, e, clusterTc, null, byNum, nsPerUnit, cues)
                        BLOCK_GROUP -> {
                            var bStart = -1L; var bEnd = -1L; var dur: Long? = null
                            while (r.pos < e) { val i = r.id(); val z = r.size(); val ee = r.pos + z
                                if (i == BLOCK) { bStart = r.pos; bEnd = ee } else if (i == BLOCK_DUR) dur = r.uint(z)
                                r.pos = ee }
                            if (bStart >= 0) { r.pos = bStart; readBlock(r, bEnd, clusterTc, dur, byNum, nsPerUnit, cues) }
                        }
                    }
                    r.pos = e
                }
                if (r.pos < cEnd && sz >= 0) r.pos = cEnd
            }
        }
        return cues.mapValues { (num, list) ->
            list.sortBy { it.start }
            for (i in list.indices) if (list[i].end <= list[i].start)
                list[i].end = minOf(list[i].start + 4000, list.getOrNull(i + 1)?.start ?: (list[i].start + 4000))
            val ass = byNum[num]?.codec?.let { it == "S_TEXT/ASS" || it == "S_TEXT/SSA" } == true
            buildString {
                append("WEBVTT\n\n")
                list.forEach { c ->
                    val text = if (ass) assText(c.text) else c.text.replace("\r", "").trim()
                    if (text.isNotBlank()) append(ts(c.start)).append(" --> ").append(ts(c.end)).append('\n').append(text).append("\n\n")
                }
            }
        }
    }

    private fun readBlock(r: Reader, end: Long, clusterTc: Long, dur: Long?, byNum: Map<Long, Track>, nsPerUnit: Long, cues: HashMap<Long, MutableList<Cue>>) {
        val trackNum = r.size()  // broj traga je EBML varint (kao veličina)
        if (trackNum !in byNum) return
        val rel = ((r.byte() shl 8) or r.byte()).toShort().toLong()
        r.byte() // flags (titlovi nemaju lacing)
        val n = (end - r.pos).toInt()
        if (n <= 0 || n > 1_000_000) return
        val text = String(r.bytes(n), Charsets.UTF_8).trimEnd('\u0000')
        val startMs = (clusterTc + rel) * nsPerUnit / 1_000_000
        val endMs = if (dur != null) startMs + dur * nsPerUnit / 1_000_000 else -1
        cues.getOrPut(trackNum) { mutableListOf() }.add(Cue(startMs, endMs, text))
    }

    /** ASS blok: ReadOrder,Layer,Style,Name,MarginL,MarginR,MarginV,Effect,Text → samo tekst. */
    private fun assText(raw: String): String {
        val t = raw.split(',', limit = 9).let { if (it.size == 9) it[8] else raw }
        return t.replace(Regex("""\{[^}]*\}"""), "").replace("\\N", "\n").replace("\\n", "\n").replace("\\h", " ").trim()
    }

    private fun ts(ms: Long): String {
        val h = ms / 3_600_000; val m = ms / 60_000 % 60; val s = ms / 1000 % 60; val x = ms % 1000
        return "%02d:%02d:%02d.%03d".format(h, m, s, x)
    }
}
