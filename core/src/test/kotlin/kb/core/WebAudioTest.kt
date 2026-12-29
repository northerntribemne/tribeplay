package kb.core

import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Izbor zvuka za web plejer nad malim MKV zaglavljem napravljenim u testu. */
class WebAudioTest {
    private fun el(id: Long, vararg body: ByteArray): ByteArray {
        val o = ByteArrayOutputStream()
        var n = 3; while (n > 0 && (id shr (n * 8)) == 0L) n--
        for (i in n downTo 0) o.write((id shr (i * 8)).toInt() and 0xFF)
        val size = body.sumOf { it.size }
        o.write(0x40 or (size shr 8)); o.write(size and 0xFF)
        body.forEach { o.write(it) }
        return o.toByteArray()
    }

    private fun track(num: Int, type: Int, codec: String, lang: String, name: String? = null, def: Int = 0) = el(
        0xAE, el(0xD7, byteArrayOf(num.toByte())), el(0x83, byteArrayOf(type.toByte())), el(0x86, codec.toByteArray()),
        el(0x22B59C, lang.toByteArray()), el(0x88, byteArrayOf(def.toByte())), name?.let { el(0x536E, it.toByteArray()) } ?: ByteArray(0),
    )

    private fun mkv(f: File, vararg tracks: ByteArray) = f.apply {
        writeBytes(el(0x1A45DFA3) + el(0x18538067, el(0x1654AE6B, *tracks), el(0x1F43B675, el(0xE7, byteArrayOf(0)))))
    }

    @Test
    fun izborZvuka() {
        val dir = File("build/zvuk").apply { deleteRecursively(); mkdirs() }
        val core = KbCore(File(dir, "data"))
        try {
            val video = track(1, 1, "V_MPEG4/ISO/AVC", "und")
            val f = mkv(File(dir, "a.mkv"), video, track(2, 2, "A_EAC3", "ita", def = 1), track(3, 2, "A_EAC3", "eng", "Commentary"),
                track(4, 2, "A_EAC3", "eng"), track(5, 17, "S_TEXT/UTF8", "srp"))
            val id = core.repo.insertMovie(f.path, f.length(), "a", null)
            val w = core.webAudio
            fun view(p: List<Pair<Long, Byte>>): String {
                val b = f.readBytes(); p.forEach { (at, v) -> b[at.toInt()] = v }
                return Regex("[AX]_EAC3").findAll(String(b, Charsets.ISO_8859_1)).joinToString(" ") { it.value }
            }

            assertEquals(1, MkvSubs.tracks(f).size)
            assertEquals(listOf("ita.0", "eng.0", "eng.1"), w.options("movie", id, f).map { it.sel })
            assertEquals("Italijanski", w.options("movie", id, f)[0].label)
            assertEquals("Engleski (komentar)", w.options("movie", id, f)[1].label)
            // bez podataka sa TMDB-a: engleski, ali ne komentar
            assertEquals("eng.1", w.options("movie", id, f).single { it.current }.sel)
            assertEquals("X_EAC3 X_EAC3 A_EAC3", view(w.patches("movie", id, f, null)))
            assertEquals("A_EAC3 X_EAC3 X_EAC3", view(w.patches("movie", id, f, "ita.0")))
            assertTrue(w.patches("movie", id, f, "file").isEmpty())
            // zapamćen izbor
            assertFalse(w.save("movie", id, f, "fra.0"))
            assertTrue(w.save("movie", id, f, "ita.0"))
            assertEquals("ita.0", w.options("movie", id, f).single { it.current }.sel)

            // naš jezik (sinhronizacija) ostaje kad je podrazumijevan
            val g = mkv(File(dir, "b.mkv"), video, track(2, 2, "A_AC3", "srp", def = 1), track(3, 2, "A_AC3", "eng"))
            val gid = core.repo.insertMovie(g.path, g.length(), "b", null)
            assertEquals("srp.0", w.options("movie", gid, g).single { it.current }.sel)

            // originalni jezik ima prednost nad engleskim
            core.repo.saveOriginalLang("movie", 7, "it")
            assertEquals("ita", WebAudio.norm(core.repo.originalLang("movie", 7)!!))
            assertEquals("fra", WebAudio.norm("fre")); assertEquals("eng", WebAudio.norm("en-US")); assertEquals("zho", WebAudio.norm("cn"))

            val one = mkv(File(dir, "c.mkv"), video, track(2, 2, "A_AC3", "ita"))
            assertTrue(w.patches("movie", core.repo.insertMovie(one.path, one.length(), "c", null), one, null).isEmpty())
        } finally { core.stop() }
    }
}
