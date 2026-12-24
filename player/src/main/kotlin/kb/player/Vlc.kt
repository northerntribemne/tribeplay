package kb.player

import com.sun.jna.NativeLibrary
import uk.co.caprica.vlcj.factory.MediaPlayerFactory
import uk.co.caprica.vlcj.factory.discovery.NativeDiscovery
import uk.co.caprica.vlcj.factory.discovery.strategy.NativeDiscoveryStrategy
import java.io.File

/**
 * libVLC: prvo kopija uz aplikaciju (instaler nosi folder „vlc"), pa instalirani VLC.
 * Jedna fabrika za cio život programa (učitavanje dodataka traje).
 */
object Vlc {
    fun dir(): File? = listOfNotNull(
        System.getProperty("compose.application.resources.dir")?.let { File(it, "vlc") },
        System.getenv("TP_VLC")?.let { File(it) },
        File("C:/Program Files/VideoLAN/VLC"),
    ).firstOrNull { File(it, "libvlc.dll").isFile }

    @Volatile private var f: MediaPlayerFactory? = null

    @Synchronized
    fun factory(): MediaPlayerFactory {
        f?.let { return it }
        val d = dir() ?: throw IllegalStateException("Nije pronađen VLC (libvlc.dll).")
        val strategy = object : NativeDiscoveryStrategy {
            override fun supported() = true
            override fun discover(): String = d.absolutePath
            override fun onFound(path: String): Boolean { NativeLibrary.addSearchPath("libvlc", path); NativeLibrary.addSearchPath("libvlccore", path); return true }
            override fun onSetPluginPath(path: String) = true   // Windows: dodaci se nalaze sami, pored libvlccore.dll
        }
        val args = listOf(
            "--quiet", "--no-video-title-show", "--no-osd", "--no-snapshot-preview", "--no-stats",
            "--no-sub-autodetect-file",          // titlove bira i crta plejer
            "--network-caching=1500", "--http-reconnect",
            "--avcodec-hw=any",
            "--http-user-agent=$PLAYER_UA",
        )
        return MediaPlayerFactory(NativeDiscovery(strategy), args).also { f = it }
    }
}
