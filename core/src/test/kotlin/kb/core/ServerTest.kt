package kb.core

import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.nio.charset.Charset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Pravi server nad probnim fajlovima: skeniranje, API, strim sa Range, titlovi, DLNA Browse, SSDP. */
class ServerTest {
    private val http = OkHttpClient()

    private fun get(url: String, range: String? = null) = http.newCall(
        Request.Builder().url(url).apply { if (range != null) header("Range", range) }.build()
    ).execute()

    @Test
    fun endToEnd() {
        val root = File("build/e2e").apply { deleteRecursively(); mkdirs() }
        val movies = File(root, "Filmovi").apply { mkdirs() }
        val shows = File(root, "Serije").apply { mkdirs() }
        val film = File(movies, "Ko.to.tamo.peva.1980.DVDRip.avi").apply { writeBytes(ByteArray(100_000) { (it % 251).toByte() }) }
        // titl u windows-1250 sa našim slovima
        File(movies, "Ko.to.tamo.peva.1980.DVDRip.srt").writeBytes("1\r\n00:00:01,000 --> 00:00:02,000\r\nČuješ, šta ćeš đubre žuto\r\n".toByteArray(Charset.forName("windows-1250")))
        File(shows, "Grlom u jagode/Season 1").mkdirs()
        File(shows, "Grlom u jagode/Season 1/Grlom.u.jagode.S01E01.avi").writeBytes(ByteArray(5000))
        File(shows, "Grlom u jagode/Season 1/Grlom.u.jagode.S01E02.avi").writeBytes(ByteArray(5000))

        val core = KbCore(File(root, "data"))
        core.settings.port = 18696
        core.repo.addFolder(movies.absolutePath, FolderKind.MOVIES)
        core.repo.addFolder(shows.absolutePath, FolderKind.SHOWS)
        core.start()
        try {
            runBlocking { core.library.scan() }
            val st = core.library.status.value
            println("Status: $st")
            assertEquals(1, core.repo.movies().size)
            assertEquals("Ko to tamo peva", core.repo.movies()[0].parsedTitle)
            assertEquals(1, core.repo.shows().size)
            assertEquals(2, core.repo.allEpisodes().size)

            val base = "http://127.0.0.1:18696"
            val info = get("$base/api/info").body!!.string()
            println(info)
            assertTrue(info.contains("\"movies\":1"))

            val list = get("$base/api/movies").body!!.string()
            println(list)
            val id = Regex("\"id\":(\\d+)").find(list)!!.groupValues[1]

            val detail = get("$base/api/movies/$id").body!!.string()
            println(detail)
            assertTrue(detail.contains("Srpski") || detail.contains("\"label\""))

            // Range zahtjev → 206 sa tačnim bajtovima
            get("$base/api/stream/movie/$id", "bytes=1000-1999").use { r ->
                assertEquals(206, r.code)
                val b = r.body!!.bytes()
                assertEquals(1000, b.size)
                assertEquals((1000 % 251).toByte(), b[0])
                println("Range OK: ${r.header("Content-Range")} · ${r.header("Content-Type")} · ${r.header("contentFeatures.dlna.org")}")
            }

            val sub = get("$base/api/subs/movie/$id/0").body!!.string()
            println("Titl: $sub")
            assertTrue(sub.contains("Čuješ, šta ćeš đubre žuto"))

            // napredak gledanja + početni ekran
            http.newCall(
                Request.Builder().url("$base/api/progress")
                    .post("""{"key":"m:$id","positionMs":600000,"durationMs":5400000}""".toRequestBody("application/json".toMediaType()))
                    .build()
            ).execute().use { assertEquals(204, it.code) }
            val home = get("$base/api/home").body!!.string()
            println(home)
            assertTrue(home.contains("\"continueWatching\":[{"))

            val showId = core.repo.shows()[0].id
            val showJson = get("$base/api/shows/$showId").body!!.string()
            println(showJson)
            assertTrue(showJson.contains("\"nextUp\""))

            // DLNA
            val desc = get("$base/dlna/description.xml").body!!.string()
            assertTrue(desc.contains("MediaServer:1"))
            fun browse(oid: String): String {
                val body = """<?xml version="1.0"?><s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/"><s:Body><u:Browse xmlns:u="urn:schemas-upnp-org:service:ContentDirectory:1"><ObjectID>$oid</ObjectID><BrowseFlag>BrowseDirectChildren</BrowseFlag><Filter>*</Filter><StartingIndex>0</StartingIndex><RequestedCount>0</RequestedCount><SortCriteria></SortCriteria></u:Browse></s:Body></s:Envelope>"""
                return http.newCall(
                    Request.Builder().url("$base/dlna/cd/control")
                        .header("SOAPACTION", "\"urn:schemas-upnp-org:service:ContentDirectory:1#Browse\"")
                        .post(body.toRequestBody("text/xml; charset=utf-8".toMediaType())).build()
                ).execute().body!!.string()
            }
            val rootB = browse("0")
            println("DLNA root: $rootB")
            assertTrue(rootB.contains("Filmovi") && rootB.contains("<NumberReturned>2</NumberReturned>"))
            val mv = browse("movies")
            println("DLNA movies: $mv")
            assertTrue(mv.contains("/api/stream/movie/$id"))
            val season = browse("season:$showId:1")
            assertTrue(season.contains("<NumberReturned>2</NumberReturned>"))

            // SSDP M-SEARCH → odgovor sa LOCATION
            val ssdp = runCatching {
                DatagramSocket(java.net.InetSocketAddress(Net.lans().first().address, 0)).use { s ->
                    s.soTimeout = 3000
                    val msg = "M-SEARCH * HTTP/1.1\r\nHOST: 239.255.255.250:1900\r\nMAN: \"ssdp:discover\"\r\nMX: 1\r\nST: urn:schemas-upnp-org:device:MediaServer:1\r\n\r\n".toByteArray()
                    s.send(DatagramPacket(msg, msg.size, InetAddress.getByName("239.255.255.250"), 1900))
                    var found: String? = null
                    val end = System.currentTimeMillis() + 3000
                    while (found == null && System.currentTimeMillis() < end) {
                        val buf = ByteArray(2048)
                        val p = DatagramPacket(buf, buf.size)
                        s.receive(p)
                        val t = String(p.data, 0, p.length)
                        if (t.contains("X-KB-SERVER")) found = t
                    }
                    found
                }
            }.getOrNull()
            println("SSDP odgovor: ${ssdp ?: "(nema — provjeri zaštitni zid / SSDP servis)"}")

            // naše otkrivanje za TV aplikaciju
            val disc = DatagramSocket().use { s ->
                s.soTimeout = 2000
                val m = "KB_DISCOVER".toByteArray()
                s.send(DatagramPacket(m, m.size, InetAddress.getByName("127.0.0.1"), Discovery.PORT))
                val buf = ByteArray(512)
                val p = DatagramPacket(buf, buf.size)
                s.receive(p)
                String(p.data, 0, p.length, Charsets.UTF_8)
            }
            println("Discovery: $disc")
            // (ako na računaru radi i pravi server, on može odgovoriti prvi — zato samo provjera formata)
            assertTrue(disc.startsWith("KB_SERVER|"))
        } finally {
            core.stop()
        }
    }
}
