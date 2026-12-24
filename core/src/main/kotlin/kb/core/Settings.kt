package kb.core

import java.util.UUID

/** Podešavanja trajno u bazi. */
class Settings(private val repo: Repo) {
    private fun g(k: String, d: String) = repo.setting(k) ?: d
    private fun s(k: String, v: String) = repo.setSetting(k, v)

    var tmdbKey: String
        get() = g("tmdb_key", "")
        set(v) = s("tmdb_key", v.trim())

    /** OMDb ključ (omdbapi.com) za IMDb ocjene; prazno = bez IMDb ocjena. */
    var omdbKey: String
        get() = g("omdb_key", "")
        set(v) = s("omdb_key", v.trim())

    /** "sr" = opisi na našem jeziku (srpski/hrvatski/bosanski, latinica), "en" = engleski. */
    var language: String
        get() = g("language", "sr")
        set(v) = s("language", v)

    /** "en" = engleski naslovi, "local" = prevedeni, "original" = originalni. */
    var titleMode: String
        get() = g("title_mode", "en")
        set(v) = s("title_mode", v)

    var port: Int
        get() = g("port", "8696").toIntOrNull() ?: 8696
        set(v) = s("port", v.toString())

    var serverName: String
        get() = g("server_name", "Tribe Play")
        set(v) = s("server_name", v.trim().ifBlank { "Tribe Play" })

    var dlna: Boolean
        get() = g("dlna", "1") == "1"
        set(v) = s("dlna", if (v) "1" else "0")

    var closeToTray: Boolean
        get() = g("close_to_tray", "1") == "1"
        set(v) = s("close_to_tray", if (v) "1" else "0")

    /** Da li drugi računari/telefoni smiju slati fajlove na ovaj server (PUT /api/upload). */
    var acceptUploads: Boolean
        get() = g("accept_uploads", "1") == "1"
        set(v) = s("accept_uploads", if (v) "1" else "0")

    var autoScanMinutes: Int
        get() = g("auto_scan_min", "60").toIntOrNull() ?: 60
        set(v) = s("auto_scan_min", v.toString())

    val uuid: String
        get() = repo.setting("uuid") ?: UUID.randomUUID().toString().also { repo.setSetting("uuid", it) }
}
