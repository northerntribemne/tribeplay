package kb.core

import java.io.File
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

/** Pronalazi titlove pored video fajla i čita ih kao UTF-8 (naši titlovi su često u windows-1250). */
object Subs {
    val EXT = setOf("srt", "vtt", "ass", "ssa")
    private val SUB_DIRS = setOf("subs", "sub", "subtitles", "titlovi", "titl", "prevod", "prevodi")

    data class Found(val file: File, val lang: String, val label: String) {
        val format: String get() = file.extension.lowercase()
        val mime: String
            get() = when (format) {
                "vtt" -> "text/vtt"
                "ass", "ssa" -> "text/x-ssa"
                else -> "application/x-subrip"
            }
    }

    private val LANGS = linkedMapOf(
        "sr" to "Srpski", "srp" to "Srpski", "srb" to "Srpski", "scc" to "Srpski", "ser" to "Srpski",
        "hr" to "Hrvatski", "hrv" to "Hrvatski", "cro" to "Hrvatski", "scr" to "Hrvatski",
        "bs" to "Bosanski", "bos" to "Bosanski",
        "me" to "Crnogorski", "cnr" to "Crnogorski", "cg" to "Crnogorski", "mne" to "Crnogorski",
        "sh" to "Srpskohrvatski", "hbs" to "Srpskohrvatski",
        "sl" to "Slovenački", "slv" to "Slovenački", "mk" to "Makedonski", "mkd" to "Makedonski",
        "en" to "English", "eng" to "English", "de" to "Deutsch", "ger" to "Deutsch", "deu" to "Deutsch",
        "it" to "Italiano", "ita" to "Italiano", "fr" to "Français", "fre" to "Français", "es" to "Español",
        "spa" to "Español", "ru" to "Русский", "rus" to "Русский",
    )

    fun find(video: File): List<Found> {
        val dir = video.parentFile ?: return emptyList()
        val base = video.nameWithoutExtension.lowercase()
        val siblings = dir.listFiles() ?: return emptyList()
        val videosInDir = siblings.count { it.isFile && NameParser.isVideo(it) }
        val candidates = ArrayList<File>()
        siblings.filter { it.isFile && it.extension.lowercase() in EXT }.forEach { f ->
            val n = f.nameWithoutExtension.lowercase()
            if (n == base || n.startsWith("$base.") || n.startsWith("$base ") || n.startsWith("${base}_") || videosInDir == 1) candidates.add(f)
        }
        siblings.filter { it.isDirectory && it.name.lowercase() in SUB_DIRS }.forEach { d ->
            d.listFiles()?.filter { it.isFile && it.extension.lowercase() in EXT }?.forEach { f ->
                val n = f.nameWithoutExtension.lowercase()
                if (videosInDir == 1 || n.startsWith(base)) candidates.add(f)
            }
        }
        return candidates.distinct().sortedBy { it.name.lowercase() }.map { f ->
            val lang = detectLang(f.nameWithoutExtension.lowercase().removePrefix(base))
            Found(f, lang?.first ?: "und", lang?.second ?: "Titl")
        }
    }

    private fun detectLang(rest: String): Pair<String, String>? {
        val tokens = rest.split('.', '_', '-', ' ', '[', ']', '(', ')').filter { it.isNotBlank() }
        for (t in tokens.reversed()) {
            LANGS[t]?.let { return t to it }
            when {
                t.startsWith("srp") || t.startsWith("serb") -> return "sr" to "Srpski"
                t.startsWith("hrv") || t.startsWith("croat") -> return "hr" to "Hrvatski"
                t.startsWith("engl") -> return "en" to "English"
                t.startsWith("bos") -> return "bs" to "Bosanski"
            }
        }
        return null
    }

    /** Čita titl kao tekst: UTF-8 (sa ili bez BOM) ili, ako to nije, windows-1250. */
    fun readText(f: File): String {
        var bytes = f.readBytes()
        if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) {
            bytes = bytes.copyOfRange(3, bytes.size)
        }
        if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) {
            return String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
        }
        return try {
            Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes)).toString()
        } catch (e: CharacterCodingException) {
            val cp1251Likely = bytes.count { (it.toInt() and 0xFF) >= 0xC0 } > bytes.size / 8
            String(bytes, Charset.forName(if (cp1251Likely) "windows-1251" else "windows-1250"))
        }
    }

    /** Titl u WebVTT formatu — jedini koji browser (npr. Hisense VIDAA) zna da prikaže. */
    fun toVtt(text: String, format: String): String {
        if (format == "vtt") return text
        val nl = "\n"
        val sb = StringBuilder("WEBVTT\n\n")
        if (format == "ass" || format == "ssa") {
            fun t(x: String): String {
                val p = x.trim().split(':', '.')
                if (p.size < 4) return "00:00:00.000"
                return "%02d:%02d:%02d.%03d".format(p[0].toInt(), p[1].toInt(), p[2].toInt(), p[3].padEnd(3, '0').take(3).toInt())
            }
            text.lineSequence().filter { it.startsWith("Dialogue:") }.forEach { line ->
                val f = line.substringAfter(':').split(',', limit = 10)
                if (f.size < 10) return@forEach
                val body = f[9].replace(Regex("""\{[^}]*\}"""), "").replace("\\N", nl).replace("\\n", nl).trim()
                if (body.isNotEmpty()) runCatching { sb.append(t(f[1])).append(" --> ").append(t(f[2])).append(nl).append(body).append(nl).append(nl) }
            }
            return sb.toString()
        }
        // SRT: zarez u vremenu → tačka, numeracija smije ostati
        val ts = Regex("""(\d{1,2}:\d{2}:\d{2}),(\d{3})""")
        text.replace("\r\n", nl).replace('\r', '\n').lineSequence().forEach { l ->
            sb.append(if ("-->" in l) ts.replace(l) { m -> m.groupValues[1].padStart(8, '0') + "." + m.groupValues[2] } else l).append(nl)
        }
        return sb.toString()
    }
}
