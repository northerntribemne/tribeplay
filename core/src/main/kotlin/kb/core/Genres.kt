package kb.core

/**
 * TMDB za neke naslove nema prevod na naš jezik pa vrati engleske žanrove ("Thriller", "Crime"…).
 * Prevodi se pri čitanju iz baze, pa važi i za sve što je već upisano (bez ponovnog skeniranja).
 */
object Genres {
    private val MAP = mapOf(
        "action" to listOf("Akcioni"), "adventure" to listOf("Avanturistički"), "animation" to listOf("Crtani"),
        "comedy" to listOf("Komedija"), "crime" to listOf("Krimi"), "documentary" to listOf("Dokumentarni"),
        "drama" to listOf("Drama"), "family" to listOf("Porodični"), "fantasy" to listOf("Fantastika"),
        "history" to listOf("Istorijski"), "horror" to listOf("Horor"), "music" to listOf("Muzički"),
        "mystery" to listOf("Misterija"), "romance" to listOf("Ljubavni"), "science fiction" to listOf("Naučna fantastika"),
        "tv movie" to listOf("TV film"), "thriller" to listOf("Triler"), "war" to listOf("Ratni"), "western" to listOf("Vestern"),
        // TV žanrovi
        "action & adventure" to listOf("Akcioni", "Avanturistički"), "sci-fi & fantasy" to listOf("Naučna fantastika", "Fantastika"),
        "war & politics" to listOf("Ratni", "Politički"), "kids" to listOf("Dječiji"), "news" to listOf("Vijesti"),
        "reality" to listOf("Rijaliti"), "soap" to listOf("Sapunica"), "talk" to listOf("Tok-šou"),
    )

    fun local(list: List<String>): List<String> =
        if (list.none { it.lowercase() in MAP }) list
        else list.flatMap { MAP[it.lowercase()] ?: listOf(it) }.distinct()
}
