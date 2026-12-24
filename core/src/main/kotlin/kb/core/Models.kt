package kb.core

enum class FolderKind { MOVIES, SHOWS }

/** PENDING = čeka TMDB, NOT_FOUND = nije pronađeno, MANUAL = korisnik ručno ispravio (ne diramo automatski). */
enum class MatchState { PENDING, MATCHED, NOT_FOUND, MANUAL }

data class LibFolder(val id: Long, val path: String, val kind: FolderKind)

data class Movie(
    val id: Long,
    val filePath: String,
    val fileSize: Long,
    val addedAt: Long,
    val parsedTitle: String,
    val parsedYear: Int?,
    val tmdbId: Int?,
    val title: String,
    val originalTitle: String?,
    val year: Int?,
    val overview: String?,
    val tagline: String?,
    val genres: List<String>,
    val cast: List<String>,
    val director: String?,
    val rating: Double?,
    val runtime: Int?,
    val poster: String?,
    val backdrop: String?,
    val matchState: MatchState,
) {
    val displayTitle: String get() = title.ifBlank { parsedTitle }
    val displayYear: Int? get() = year ?: parsedYear
}

data class Show(
    val id: Long,
    val folderPath: String,
    val addedAt: Long,
    val parsedTitle: String,
    val parsedYear: Int?,
    val tmdbId: Int?,
    val title: String,
    val originalTitle: String?,
    val year: Int?,
    val overview: String?,
    val genres: List<String>,
    val cast: List<String>,
    val rating: Double?,
    val poster: String?,
    val backdrop: String?,
    val status: String?,
    val matchState: MatchState,
    val episodeCount: Int = 0,
    val seasonCount: Int = 0,
    val lastAdded: Long = 0,
) {
    val displayTitle: String get() = title.ifBlank { parsedTitle }
    val displayYear: Int? get() = year ?: parsedYear
}

data class Episode(
    val id: Long,
    val showId: Long,
    val season: Int,
    val episode: Int,
    val filePath: String,
    val fileSize: Long,
    val addedAt: Long,
    val title: String?,
    val overview: String?,
    val still: String?,
    val airDate: String?,
    val runtime: Int?,
) {
    val code: String get() = "S%02dE%02d".format(season, episode)
}

data class Progress(
    val key: String,
    val positionMs: Long,
    val durationMs: Long,
    val updatedAt: Long,
    val watched: Boolean,
) {
    val fraction: Float get() = if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
    val inProgress: Boolean get() = !watched && positionMs > 30_000
}

fun movieKey(id: Long) = "m:$id"
fun episodeKey(id: Long) = "e:$id"

data class MovieMeta(
    val tmdbId: Int,
    val title: String,
    val originalTitle: String?,
    val year: Int?,
    val overview: String?,
    val tagline: String?,
    val genres: List<String>,
    val cast: List<String>,
    val director: String?,
    val rating: Double?,
    val runtime: Int?,
    val poster: String?,
    val backdrop: String?,
)

data class ShowMeta(
    val tmdbId: Int,
    val title: String,
    val originalTitle: String?,
    val year: Int?,
    val overview: String?,
    val genres: List<String>,
    val cast: List<String>,
    val rating: Double?,
    val poster: String?,
    val backdrop: String?,
    val status: String?,
)

data class EpisodeMeta(
    val title: String?,
    val overview: String?,
    val still: String?,
    val airDate: String?,
    val runtime: Int?,
)
