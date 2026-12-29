package kb.core

import java.io.File

/** Spaja sve djelove servera. Isti kôd se koristi na desktopu i (kasnije) na Android telefonu. */
class KbCore(val dataDir: File) {
    init {
        dataDir.mkdirs()
        // sqlite-jdbc raspakuje nativnu biblioteku — držimo je pod data folderom (ne u %TEMP% sa „ć")
        System.setProperty("org.sqlite.tmpdir", File(dataDir, "tmp").apply { mkdirs() }.absolutePath)
        Log.init(dataDir)
    }

    val db = Db(File(dataDir, "biblioteka.db"))
    val repo = Repo(db)
    val settings = Settings(repo)
    val imagesDir = File(dataDir, "images").apply { mkdirs() }
    val tmdb = Tmdb { settings.tmdbKey }
    val imdb = Imdb(repo, tmdb, settings)
    val library = Library(repo, tmdb, settings, imagesDir, imdb)
    val webAudio = WebAudio(repo, tmdb)
    val devices = Devices()
    /** Zahtjevi koji su u toku (gledanje, slanje…) — telefon u štedljivom režimu spava kad ih nema. */
    val activeRequests = java.util.concurrent.atomic.AtomicInteger(0)
    @Volatile var onActivity: ((Int) -> Unit)? = null
    val access = Access(repo)
    val transfer = Transfer(this)
    val server = MediaServer(this)
    private var ssdp: Ssdp? = null
    private val discovery = Discovery({ settings.serverName }, { settings.port }, { ip, id -> access.allowDiscovery(ip, id).also { if (!it) access.noteDiscovery(ip) } })

    init {
        // preimenovanje aplikacije (18.11.2026): „Kućni bioskop…" → „Tribe Play…" (lično ime servera ostaje)
        val old = "Kućni bioskop"
        val n = settings.serverName
        if (n.startsWith(old)) settings.serverName = "Tribe Play" + n.removePrefix(old)
    }

    fun start() {
        Log.i("Tribe Play $KB_VERSION — podaci: ${dataDir.absolutePath}")
        server.start(settings.port)
        discovery.start()
        if (settings.dlna) startDlna()
    }

    fun startDlna() {
        if (ssdp == null) ssdp = Ssdp(settings.uuid, { settings.port }) { ip -> access.allowIp(ip) }.also { it.start() }
    }

    fun stopDlna() {
        ssdp?.stop(); ssdp = null
    }

    val dlnaRunning: Boolean get() = ssdp != null

    fun restartServer() {
        stopDlna()
        server.start(settings.port)
        if (settings.dlna) startDlna()
    }

    /** Ugasi mrežne dijelove (HTTP, DLNA, otkrivanje), a bazu ostavi otvorenu — za telefon. */
    fun stopServices() {
        discovery.stop()
        stopDlna()
        server.stop()
    }

    val running: Boolean get() = server.state.value is ServerState.Running

    fun stop() {
        discovery.stop()
        stopDlna()
        server.stop()
        db.close()
    }
}
