package kb.core

import io.ktor.http.ContentType
import io.ktor.http.content.OutgoingContent
import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.jvm.javaio.toByteReadChannel
import java.io.File
import java.io.InputStream
import java.io.RandomAccessFile

/**
 * Fajl kakav jeste, osim nekoliko izmijenjenih bajtova (samo u odgovoru, ne na disku).
 * Podržava Range zahtjeve (premotavanje) preko PartialContent-a.
 */
class PatchedFileContent(private val file: File, override val contentType: ContentType, patches: List<Pair<Long, Byte>>) :
    OutgoingContent.ReadChannelContent() {
    private val patches = patches.sortedBy { it.first }
    private val len = file.length()
    override val contentLength: Long get() = len

    override fun readFrom(): ByteReadChannel = readFrom(0 until len)

    override fun readFrom(range: LongRange): ByteReadChannel =
        RangeStream(file, range.first, minOf(range.last, len - 1), patches).toByteReadChannel()

    private class RangeStream(file: File, start: Long, private val endIncl: Long, private val patches: List<Pair<Long, Byte>>) : InputStream() {
        private val raf = RandomAccessFile(file, "r").apply { seek(start) }
        private var pos = start

        override fun read(): Int {
            val b = ByteArray(1)
            return if (read(b, 0, 1) <= 0) -1 else b[0].toInt() and 0xFF
        }

        override fun read(b: ByteArray, off: Int, n: Int): Int {
            if (pos > endIncl) return -1
            val want = minOf(n.toLong(), endIncl - pos + 1).toInt()
            val got = raf.read(b, off, want)
            if (got <= 0) return -1
            for ((p, v) in patches) if (p >= pos && p < pos + got) b[off + (p - pos).toInt()] = v
            pos += got
            return got
        }

        override fun close() = raf.close()
    }
}
