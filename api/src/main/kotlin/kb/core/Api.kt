package kb.core

import kotlinx.serialization.Serializable

// DTO-ovi koje server šalje TV aplikaciji. URL-ovi su relativni (klijent dodaje http://ip:port).

@Serializable
data class ServerInfoDto(
    val name: String,
    val version: String,
    val movies: Int,
    val shows: Int,
    val episodes: Int,
)

@Serializable
data class CardDto(
    val type: String, // movie | show | episode
    val id: Long,
    val title: String,
    val subtitle: String? = null,
    val year: Int? = null,
    val poster: String? = null,
    val backdrop: String? = null,
    val rating: Double? = null,
    /** IMDb ocjena (OMDb), ako server ima ključ */
    val imdb: Double? = null,
    val progress: Float? = null,
    val watched: Boolean = false,
    val showId: Long? = null,
    val overview: String? = null,
    val genres: List<String> = emptyList(),
    val added: Long = 0,
    val favorite: Boolean = false,
    // za Google TV „Continue watching" (traka napretka)
    val positionMs: Long = 0,
    val durationMs: Long = 0,
)

@Serializable
data class HomeDto(
    val continueWatching: List<CardDto>,
    val recentMovies: List<CardDto>,
    val recentShows: List<CardDto>,
    val favorites: List<CardDto> = emptyList(),
    val favoritePeople: List<PersonRefDto> = emptyList(),
    /** Dodatni redovi: Tek dodato, Slično, Najbolje ocijenjeno, Nisi gledao, Nedavno odgledano, žanrovi… */
    val sections: List<HomeSection> = emptyList(),
)

@Serializable
data class HomeSection(val key: String, val title: String, val items: List<CardDto>)

/** Osoba u spisku (uloga u filmu, omiljeni). image: /img/p_ID.jpg */
@Serializable
data class PersonRefDto(val id: Int, val name: String, val role: String? = null, val job: String = "cast", val image: String? = null)

/** Stavka filmografije sa TMDB-a; libraryId != null znači da je naslov u tvojoj biblioteci. */
@Serializable
data class CreditDto(
    val type: String, // movie | show
    val tmdbId: Int,
    val title: String,
    val year: Int? = null,
    val poster: String? = null,
    val role: String? = null,
    val libraryId: Long? = null,
)

@Serializable
data class PersonDto(
    val id: Int,
    val name: String,
    val image: String? = null,
    val biography: String? = null,
    val birthday: String? = null,
    val deathday: String? = null,
    val place: String? = null,
    val department: String? = null,
    val favorite: Boolean = false,
    val library: List<CardDto> = emptyList(),
    val filmography: List<CreditDto> = emptyList(),
)

/** Detalji naslova sa TMDB-a (iz filmografije, a nije u biblioteci). Slike su TMDB adrese. */
@Serializable
data class TmdbInfoDto(
    val type: String,
    val tmdbId: Int,
    val title: String,
    val originalTitle: String? = null,
    val year: Int? = null,
    val overview: String? = null,
    val tagline: String? = null,
    val genres: List<String> = emptyList(),
    val rating: Double? = null,
    val runtime: Int? = null,
    val seasons: Int? = null,
    val episodes: Int? = null,
    val status: String? = null,
    val poster: String? = null,
    val backdrop: String? = null,
    val director: String? = null,
    val people: List<PersonRefDto> = emptyList(),
    val imdb: Double? = null,
)

@Serializable
data class FavoriteDto(val key: String, val favorite: Boolean)

@Serializable
data class SubDto(val index: Int, val language: String, val label: String, val format: String, val url: String)

@Serializable
data class MovieDto(
    val id: Long,
    val title: String,
    val originalTitle: String? = null,
    val year: Int? = null,
    val overview: String? = null,
    val tagline: String? = null,
    val genres: List<String> = emptyList(),
    val cast: List<String> = emptyList(),
    val director: String? = null,
    val rating: Double? = null,
    val imdb: Double? = null,
    val runtime: Int? = null,
    val poster: String? = null,
    val backdrop: String? = null,
    val streamUrl: String,
    val subtitles: List<SubDto> = emptyList(),
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val watched: Boolean = false,
    val fileName: String,
    val fileSize: Long,
    val people: List<PersonRefDto> = emptyList(),
    val favorite: Boolean = false,
)

@Serializable
data class EpisodeDto(
    val id: Long,
    val showId: Long,
    val season: Int,
    val episode: Int,
    val title: String? = null,
    val overview: String? = null,
    val still: String? = null,
    val airDate: String? = null,
    val runtime: Int? = null,
    val streamUrl: String,
    val subtitles: List<SubDto> = emptyList(),
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val watched: Boolean = false,
)

@Serializable
data class SeasonDto(val number: Int, val name: String, val episodes: List<EpisodeDto>)

@Serializable
data class ShowDto(
    val id: Long,
    val title: String,
    val originalTitle: String? = null,
    val year: Int? = null,
    val overview: String? = null,
    val genres: List<String> = emptyList(),
    val cast: List<String> = emptyList(),
    val rating: Double? = null,
    val imdb: Double? = null,
    val poster: String? = null,
    val backdrop: String? = null,
    val status: String? = null,
    val seasons: List<SeasonDto>,
    val nextUp: EpisodeDto? = null,
    val people: List<PersonRefDto> = emptyList(),
    val favorite: Boolean = false,
)

@Serializable
data class ProgressDto(val key: String, val positionMs: Long, val durationMs: Long)

@Serializable
data class WatchedDto(val key: String, val watched: Boolean)
