package kb.core

import java.io.File

/** Prepoznaje naslov/godinu filma i sezonu/epizodu iz imena fajla i foldera. */
object NameParser {
    val VIDEO_EXT = setOf("mkv", "mp4", "avi", "m4v", "mov", "wmv", "ts", "m2ts", "webm", "mpg", "mpeg", "flv", "divx")

    data class MovieGuess(val title: String, val year: Int?)
    data class EpisodeGuess(val show: String?, val season: Int, val episode: Int)

    private val YEAR = Regex("""(?<![0-9])(19[0-9]{2}|20[0-9]{2})(?![0-9])""")
    // ] i } eksplicitno escape-ovani: Android (ICU) regex ih inače odbija, Java na desktopu ne
    private val BRACKETS = Regex("""\[[^\]]*\]|\{[^}]*\}""")
    private val TAGS = Regex(
        """(?i)(?<![a-z0-9])(2160p|1080p|1080i|720p|576p|480p|4k|uhd|hdr10\+?|hdr|bluray|blu-ray|bdrip|brrip|""" +
            """bdremux|remux|web-?dl|webrip|hdtv|hdrip|dvdrip|dvdscr|xvid|divx|x264|x265|h ?264|h ?265|hevc|""" +
            """10bit|aac|ac3|eac3|dts|truehd|atmos|ddp?5 1|proper|repack|unrated|remastered|yify|yts|rarbg)(?![a-z0-9]).*$"""
    )
    private val GENERIC = Regex("""(?i)^(movie|film|video|sample|cd ?\d|disc ?\d|dvd ?\d|part ?\d|\d{1,2})$""")
    private val SAMPLE = Regex("""(?i)(^|[ ._-])sample([ ._-]|$)""")

    private val SE = Regex("""(?i)(?<![a-z0-9])s(\d{1,2})[ ._-]?e(\d{1,3})""")
    private val NX = Regex("""(?i)(?<![0-9a-z])(\d{1,2})x(\d{2,3})(?![0-9])""")
    private val SEASON_DIR = Regex("""(?i)^(?:season|sezona|serija|staffel|saison|s)[ ._-]*(\d{1,2})$""")
    private val EP_ONLY = Regex("""(?i)(?:^|[ ._-])(?:e|ep|episode|epizoda)[ ._-]?(\d{1,3})(?![0-9])""")
    private val LEAD_NUM = Regex("""^(\d{1,3})(?![0-9])""")

    fun isVideo(f: File) = f.extension.lowercase() in VIDEO_EXT
    fun isSample(f: File) = SAMPLE.containsMatchIn(f.nameWithoutExtension) && f.length() < 300L * 1024 * 1024

    fun isSeasonDir(name: String) = SEASON_DIR.matches(name.trim())

    /** Čisti separator-šum: tačke/donje crte u razmake, višak razmaka i zagrada. */
    fun tidy(s: String): String = s
        .replace(Regex("""\(\s*\)"""), " ")
        .replace(Regex("""\s+"""), " ")
        .trim()
        .trim('-', ' ', '(', '[', '{', ',', '.', '_', '–')
        .trim()

    fun parseMovieName(raw: String): MovieGuess {
        var s = BRACKETS.replace(raw, " ")
        s = s.replace('_', ' ').replace('.', ' ')
        val years = YEAR.findAll(s).toList()
        val y = years.lastOrNull { it.range.first > 0 }
        val title: String
        val year: Int?
        if (y != null) {
            title = tidy(s.substring(0, y.range.first))
            year = y.value.toInt()
        } else {
            title = tidy(TAGS.replace(s, ""))
            year = null
        }
        return if (title.isEmpty() && y != null) MovieGuess(y.value, null) else MovieGuess(title, year)
    }

    fun parseMovie(file: File): MovieGuess {
        val fromFile = parseMovieName(file.nameWithoutExtension)
        val parent = file.parentFile?.name
        if (parent != null && parent.isNotBlank()) {
            val fromDir = parseMovieName(parent)
            val generic = fromFile.title.length < 2 || GENERIC.matches(fromFile.title)
            if (generic || (fromFile.year == null && fromDir.year != null)) return fromDir
        }
        return fromFile
    }

    private fun showPart(name: String, end: Int): String? {
        val part = name.substring(0, end).replace('.', ' ').replace('_', ' ')
        val cleaned = tidy(BRACKETS.replace(part, " ").replace(YEAR, " "))
        return cleaned.ifBlank { null }
    }

    fun parseEpisode(file: File): EpisodeGuess? {
        val name = file.nameWithoutExtension
        SE.find(name)?.let {
            return EpisodeGuess(showPart(name, it.range.first), it.groupValues[1].toInt(), it.groupValues[2].toInt())
        }
        NX.find(name)?.let {
            return EpisodeGuess(showPart(name, it.range.first), it.groupValues[1].toInt(), it.groupValues[2].toInt())
        }
        val dirSeason = file.parentFile?.name?.trim()?.let { SEASON_DIR.find(it) }?.groupValues?.get(1)?.toInt()
        val epOnly = EP_ONLY.find(name)
        if (dirSeason != null) {
            val ep = epOnly?.groupValues?.get(1)?.toInt()
                ?: LEAD_NUM.find(name.trim())?.groupValues?.get(1)?.toInt()
            if (ep != null) return EpisodeGuess(null, dirSeason, ep)
        }
        if (epOnly != null) {
            return EpisodeGuess(showPart(name, epOnly.range.first), 1, epOnly.groupValues[1].toInt())
        }
        return null
    }

    fun looksLikeEpisode(name: String) = SE.containsMatchIn(name) || NX.containsMatchIn(name)

    private val SHOWS_DIR = Regex("""(?i)(^|[ ._-])(tv|serij|serie|series|shows?|epizod)""")

    /**
     * Pogađa tip foldera: ime (TV Shows, Serije…) ili većina video fajlova sa S01E01.
     * Brzo — gleda najviše ~150 fajlova.
     */
    fun guessKind(dir: File): FolderKind {
        if (SHOWS_DIR.containsMatchIn(dir.name)) return FolderKind.SHOWS
        var videos = 0
        var eps = 0
        for (f in dir.walkTopDown().maxDepth(4)) {
            if (!f.isFile || !isVideo(f)) continue
            videos++
            if (looksLikeEpisode(f.nameWithoutExtension) || f.parentFile?.name?.let { isSeasonDir(it) } == true) eps++
            if (videos >= 150) break
        }
        return if (videos > 0 && eps * 2 > videos) FolderKind.SHOWS else FolderKind.MOVIES
    }

    /** Normalizacija za poređenje naslova (bez dijakritike, interpunkcije, velikih slova). */
    fun norm(s: String): String {
        val t = java.text.Normalizer.normalize(Translit.toLatin(s).lowercase(), java.text.Normalizer.Form.NFD)
            .replace(Regex("""\p{M}"""), "")
            .replace("đ", "dj").replace("&", "and")
        return t.replace(Regex("""[^a-z0-9]+"""), " ").trim()
    }
}
