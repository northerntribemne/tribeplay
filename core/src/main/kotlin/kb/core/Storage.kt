package kb.core

import java.io.File

/** Jedna memorija (disk / interna / SD kartica) na kojoj su folderi biblioteke. */
data class Vol(val label: String, val path: String, val total: Long, val free: Long, val libraryBytes: Long, val titles: Int)

object Storage {
    fun label(p: String): String = when {
        p.startsWith("/storage/emulated") || p.startsWith("/sdcard") || p.startsWith("/data/media") -> "Interna memorija"
        p.startsWith("/storage/") -> "SD kartica"
        p.length > 2 && p[1] == ':' -> p.substring(0, 2) + "\\"
        else -> "Memorija"
    }

    /** Memorije sa folderima biblioteke: ukupno, slobodno i koliko zauzimaju filmovi/serije. */
    fun volumes(repo: Repo): List<Vol> {
        val folders = repo.folders().map { File(it.path).absoluteFile }.filter { it.isDirectory }
        if (folders.isEmpty()) return emptyList()
        val movies = repo.movies()
        val eps = repo.allEpisodes()
        val groups = LinkedHashMap<String, MutableList<File>>()
        folders.forEach { f -> groups.getOrPut(label(f.path) + "|" + f.totalSpace) { mutableListOf() }.add(f) }
        return groups.values.map { fs ->
            val pref = fs.map { it.path.trimEnd('/', '\\') + File.separator }
            var bytes = 0L
            var n = 0
            movies.forEach { m -> if (pref.any { m.filePath.startsWith(it) }) { bytes += m.fileSize; n++ } }
            eps.forEach { e -> if (pref.any { e.filePath.startsWith(it) }) { bytes += e.fileSize; n++ } }
            val f0 = fs.first()
            Vol(label(f0.path), f0.path, f0.totalSpace, f0.usableSpace, bytes, n)
        }
    }
}
