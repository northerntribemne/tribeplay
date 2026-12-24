package kb.core

import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/** Jednostavan log u data/kb.log (rotira se na 2 MB). */
object Log {
    @Volatile private var file: File? = null
    private val fmt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")

    fun init(dir: File) {
        val f = File(dir, "kb.log")
        if (f.exists() && f.length() > 2_000_000) f.renameTo(File(dir, "kb.old.log").also { it.delete() })
        file = f
    }

    @Synchronized
    fun i(msg: String) {
        val line = "${LocalDateTime.now().format(fmt)}  $msg"
        println(line)
        runCatching { file?.appendText(line + "\n") }
    }

    /** Zadnjih [n] redova loga (i iz rotiranog kb.old.log) koji sadrže [filter]. */
    @Synchronized
    fun tail(filter: String, n: Int = 300): List<String> {
        val f = file ?: return emptyList()
        val old = File(f.parentFile, "kb.old.log")
        return (listOf(old, f).filter { it.isFile }.flatMap { runCatching { it.readLines() }.getOrDefault(emptyList()) })
            .filter { filter in it }.takeLast(n)
    }

    fun e(where: String, t: Throwable) = i("GREŠKA [$where] ${t::class.simpleName}: ${t.message}")
}
