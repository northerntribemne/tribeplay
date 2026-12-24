package kb.core

import io.ktor.http.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import java.io.File
import java.net.*
import java.text.SimpleDateFormat
import java.util.*
import kotlin.concurrent.thread

private const val DEVICE_TYPE = "urn:schemas-upnp-org:device:MediaServer:1"
private const val CD_TYPE = "urn:schemas-upnp-org:service:ContentDirectory:1"
private const val CM_TYPE = "urn:schemas-upnp-org:service:ConnectionManager:1"

/** SSDP: javlja se na mreži kao DLNA media server (Hisense „Media" ga tako nalazi; TV aplikacija takođe). */
class Ssdp(private val uuid: String, private val port: () -> Int, private val allow: (String) -> Boolean = { true }) {
    private val group = InetAddress.getByName("239.255.255.250")
    @Volatile private var running = false
    private var sock: MulticastSocket? = null
    private val types get() = listOf("upnp:rootdevice", "uuid:$uuid", DEVICE_TYPE, CD_TYPE, CM_TYPE)

    fun start() {
        if (running) return
        running = true
        thread(isDaemon = true, name = "ssdp-rx") { rxLoop() }
        thread(isDaemon = true, name = "ssdp-notify") {
            Thread.sleep(800)
            while (running) {
                notify("ssdp:alive")
                repeat(30) { if (running) Thread.sleep(1000) }
            }
        }
        Log.i("DLNA (SSDP) pokrenut")
    }

    fun stop() {
        if (!running) return
        running = false
        runCatching { notify("ssdp:byebye") }
        runCatching { sock?.close() }
        sock = null
    }

    private fun usn(t: String) = if (t == "uuid:$uuid") t else "uuid:$uuid::$t"
    private fun location(ip: String) = "http://$ip:${port()}/dlna/description.xml"

    private fun rxLoop() {
        try {
            val s = MulticastSocket(null as SocketAddress?)
            s.reuseAddress = true
            s.bind(InetSocketAddress(1900))
            sock = s
            Net.lans().map { it.iface }.distinct().forEach { ni ->
                runCatching { s.joinGroup(InetSocketAddress(group, 1900), ni) }
            }
            val buf = ByteArray(4096)
            while (running) {
                val p = DatagramPacket(buf, buf.size)
                s.receive(p)
                val msg = String(p.data, 0, p.length, Charsets.UTF_8)
                if (msg.startsWith("M-SEARCH", ignoreCase = true)) handleSearch(msg, p.address, p.port)
            }
        } catch (e: Exception) {
            if (running) Log.e("ssdp", e)
        }
    }

    private fun header(msg: String, name: String): String? = msg.lineSequence()
        .firstOrNull { it.startsWith("$name:", ignoreCase = true) }?.substringAfter(':')?.trim()

    private fun handleSearch(msg: String, addr: InetAddress, port: Int) {
        if (!allow(addr.hostAddress)) return                 // neodobren uređaj — server za njega ne postoji
        val st = header(msg, "ST") ?: return
        val targets = when {
            st == "ssdp:all" -> types
            st in types -> listOf(st)
            else -> return
        }
        val ip = Net.localAddressFor(addr)
        DatagramSocket().use { out ->
            for (t in targets) {
                val resp = "HTTP/1.1 200 OK\r\n" +
                    "CACHE-CONTROL: max-age=1800\r\n" +
                    "DATE: ${httpDate()}\r\n" +
                    "EXT:\r\n" +
                    "LOCATION: ${location(ip)}\r\n" +
                    "SERVER: $SERVER_HDR\r\n" +
                    "ST: $t\r\n" +
                    "USN: ${usn(t)}\r\n" +
                    "X-KB-SERVER: $KB_VERSION\r\n" +
                    "Content-Length: 0\r\n\r\n"
                val b = resp.toByteArray()
                runCatching { out.send(DatagramPacket(b, b.size, addr, port)) }
            }
        }
    }

    private fun notify(nts: String) {
        for (lan in Net.lans()) {
            runCatching {
                MulticastSocket(InetSocketAddress(lan.address, 0)).use { ms ->
                    ms.timeToLive = 4
                    for (t in types) {
                        val m = "NOTIFY * HTTP/1.1\r\n" +
                            "HOST: 239.255.255.250:1900\r\n" +
                            "CACHE-CONTROL: max-age=1800\r\n" +
                            "LOCATION: ${location(lan.address.hostAddress)}\r\n" +
                            "NT: $t\r\n" +
                            "NTS: $nts\r\n" +
                            "SERVER: $SERVER_HDR\r\n" +
                            "USN: ${usn(t)}\r\n" +
                            "X-KB-SERVER: $KB_VERSION\r\n\r\n"
                        val b = m.toByteArray()
                        ms.send(DatagramPacket(b, b.size, group, 1900))
                    }
                }
            }
        }
    }

    companion object {
        val SERVER_HDR = "${System.getProperty("os.name")}/${System.getProperty("os.version")} UPnP/1.0 TribePlay/$KB_VERSION"
        fun httpDate(): String = SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss 'GMT'", Locale.US)
            .apply { timeZone = TimeZone.getTimeZone("GMT") }.format(Date())
    }
}

// =====================================================================
// HTTP dio DLNA-a: opis uređaja + ContentDirectory (Browse)
// =====================================================================

internal fun Route.dlnaRoutes(core: KbCore) {
    val xml = ContentType.parse("text/xml; charset=\"utf-8\"")

    get("/dlna/description.xml") { call.respondText(descriptionXml(core), xml) }
    get("/dlna/cd.xml") { call.respondText(CD_SCPD, xml) }
    get("/dlna/cm.xml") { call.respondText(CM_SCPD, xml) }
    get("/dlna/icon.png") {
        val bytes = Ssdp::class.java.getResourceAsStream("/dlna-icon.png")?.use { it.readBytes() }
            ?: return@get call.respond(HttpStatusCode.NotFound)
        call.respondBytes(bytes, ContentType.Image.PNG)
    }

    post("/dlna/cd/control") {
        val action = call.request.headers["SOAPACTION"]?.trim('"')?.substringAfter('#') ?: ""
        val body = call.receiveText()
        val base = "http://${call.request.host()}:${call.request.port()}"
        val resp = when (action) {
            "Browse" -> {
                val r = Didl(core, base).browse(
                    objectId = tag(body, "ObjectID") ?: "0",
                    metadata = tag(body, "BrowseFlag") == "BrowseMetadata",
                    start = tag(body, "StartingIndex")?.toIntOrNull() ?: 0,
                    count = tag(body, "RequestedCount")?.toIntOrNull() ?: 0,
                )
                soap(
                    "BrowseResponse", CD_TYPE,
                    "<Result>${esc(r.didl)}</Result><NumberReturned>${r.returned}</NumberReturned>" +
                        "<TotalMatches>${r.total}</TotalMatches><UpdateID>${core.library.changes.value % 100000}</UpdateID>"
                )
            }
            "GetSystemUpdateID" -> soap("GetSystemUpdateIDResponse", CD_TYPE, "<Id>${core.library.changes.value % 100000}</Id>")
            "GetSearchCapabilities" -> soap("GetSearchCapabilitiesResponse", CD_TYPE, "<SearchCaps></SearchCaps>")
            "GetSortCapabilities" -> soap("GetSortCapabilitiesResponse", CD_TYPE, "<SortCaps></SortCaps>")
            "X_GetFeatureList" -> soap("X_GetFeatureListResponse", CD_TYPE, "<FeatureList></FeatureList>")
            else -> null
        }
        if (resp == null) call.respondText(SOAP_FAULT, xml, HttpStatusCode.InternalServerError)
        else call.respondText(resp, xml)
    }

    post("/dlna/cm/control") {
        val action = call.request.headers["SOAPACTION"]?.trim('"')?.substringAfter('#') ?: ""
        val resp = when (action) {
            "GetProtocolInfo" -> soap(
                "GetProtocolInfoResponse", CM_TYPE,
                "<Source>${esc(PROTOCOLS.joinToString(",") { "http-get:*:$it:*" })}</Source><Sink></Sink>"
            )
            "GetCurrentConnectionIDs" -> soap("GetCurrentConnectionIDsResponse", CM_TYPE, "<ConnectionIDs>0</ConnectionIDs>")
            "GetCurrentConnectionInfo" -> soap(
                "GetCurrentConnectionInfoResponse", CM_TYPE,
                "<RcsID>-1</RcsID><AVTransportID>-1</AVTransportID><ProtocolInfo></ProtocolInfo>" +
                    "<PeerConnectionManager></PeerConnectionManager><PeerConnectionID>-1</PeerConnectionID>" +
                    "<Direction>Output</Direction><Status>OK</Status>"
            )
            else -> null
        }
        if (resp == null) call.respondText(SOAP_FAULT, xml, HttpStatusCode.InternalServerError)
        else call.respondText(resp, xml)
    }

    for (svc in listOf("cd", "cm")) {
        route("/dlna/$svc/event") {
            method(HttpMethod("SUBSCRIBE")) {
                handle {
                    call.response.header("SID", "uuid:${UUID.randomUUID()}")
                    call.response.header("TIMEOUT", "Second-1800")
                    call.respond(HttpStatusCode.OK)
                }
            }
            method(HttpMethod("UNSUBSCRIBE")) { handle { call.respond(HttpStatusCode.OK) } }
        }
    }
}

private val PROTOCOLS = listOf(
    "video/x-matroska", "video/mp4", "video/x-msvideo", "video/mp2t", "video/mpeg", "video/webm",
    "video/quicktime", "video/x-ms-wmv", "image/jpeg", "image/png", "text/srt",
)

private fun tag(body: String, name: String): String? =
    Regex("""<(?:\w+:)?$name(?:\s[^>]*)?>(.*?)</(?:\w+:)?$name>""", RegexOption.DOT_MATCHES_ALL)
        .find(body)?.groupValues?.get(1)?.let { unesc(it.trim()) }

internal fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
    .replace("\"", "&quot;").replace("'", "&apos;")

private fun unesc(s: String) = s.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"")
    .replace("&apos;", "'").replace("&amp;", "&")

private fun soap(name: String, ns: String, inner: String) =
    """<?xml version="1.0" encoding="utf-8"?><s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/"><s:Body><u:$name xmlns:u="$ns">$inner</u:$name></s:Body></s:Envelope>"""

private const val SOAP_FAULT =
    """<?xml version="1.0" encoding="utf-8"?><s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/"><s:Body><s:Fault><faultcode>s:Client</faultcode><faultstring>UPnPError</faultstring><detail><UPnPError xmlns="urn:schemas-upnp-org:control-1-0"><errorCode>401</errorCode><errorDescription>Invalid Action</errorDescription></UPnPError></detail></s:Fault></s:Body></s:Envelope>"""

private fun descriptionXml(core: KbCore) = """<?xml version="1.0" encoding="utf-8"?>
<root xmlns="urn:schemas-upnp-org:device-1-0" xmlns:dlna="urn:schemas-dlna-org:device-1-0" xmlns:sec="http://www.sec.co.kr/dlna">
<specVersion><major>1</major><minor>0</minor></specVersion>
<device>
<dlna:X_DLNADOC>DMS-1.50</dlna:X_DLNADOC>
<deviceType>$DEVICE_TYPE</deviceType>
<friendlyName>${esc(core.settings.serverName)}</friendlyName>
<manufacturer>Tribe Play</manufacturer>
<modelName>Tribe Play</modelName>
<modelDescription>Tribe Play media server</modelDescription>
<modelNumber>$KB_VERSION</modelNumber>
<serialNumber>1</serialNumber>
<UDN>uuid:${core.settings.uuid}</UDN>
<sec:ProductCap>smi,DCM10,getMediaInfo.sec,getCaptionInfo.sec</sec:ProductCap>
<iconList><icon><mimetype>image/png</mimetype><width>120</width><height>120</height><depth>24</depth><url>/dlna/icon.png</url></icon></iconList>
<serviceList>
<service><serviceType>$CD_TYPE</serviceType><serviceId>urn:upnp-org:serviceId:ContentDirectory</serviceId><SCPDURL>/dlna/cd.xml</SCPDURL><controlURL>/dlna/cd/control</controlURL><eventSubURL>/dlna/cd/event</eventSubURL></service>
<service><serviceType>$CM_TYPE</serviceType><serviceId>urn:upnp-org:serviceId:ConnectionManager</serviceId><SCPDURL>/dlna/cm.xml</SCPDURL><controlURL>/dlna/cm/control</controlURL><eventSubURL>/dlna/cm/event</eventSubURL></service>
</serviceList>
</device>
</root>"""

private fun arg(name: String, dir: String, v: String) =
    "<argument><name>$name</name><direction>$dir</direction><relatedStateVariable>$v</relatedStateVariable></argument>"

private fun sv(name: String, type: String, events: Boolean = false, allowed: List<String> = emptyList()) =
    "<stateVariable sendEvents=\"${if (events) "yes" else "no"}\"><name>$name</name><dataType>$type</dataType>" +
        (if (allowed.isEmpty()) "" else "<allowedValueList>${allowed.joinToString("") { "<allowedValue>$it</allowedValue>" }}</allowedValueList>") +
        "</stateVariable>"

private val CD_SCPD = """<?xml version="1.0" encoding="utf-8"?><scpd xmlns="urn:schemas-upnp-org:service-1-0"><specVersion><major>1</major><minor>0</minor></specVersion><actionList>""" +
    "<action><name>Browse</name><argumentList>" +
    arg("ObjectID", "in", "A_ARG_TYPE_ObjectID") + arg("BrowseFlag", "in", "A_ARG_TYPE_BrowseFlag") +
    arg("Filter", "in", "A_ARG_TYPE_Filter") + arg("StartingIndex", "in", "A_ARG_TYPE_Index") +
    arg("RequestedCount", "in", "A_ARG_TYPE_Count") + arg("SortCriteria", "in", "A_ARG_TYPE_SortCriteria") +
    arg("Result", "out", "A_ARG_TYPE_Result") + arg("NumberReturned", "out", "A_ARG_TYPE_Count") +
    arg("TotalMatches", "out", "A_ARG_TYPE_Count") + arg("UpdateID", "out", "A_ARG_TYPE_UpdateID") +
    "</argumentList></action>" +
    "<action><name>GetSearchCapabilities</name><argumentList>" + arg("SearchCaps", "out", "SearchCapabilities") + "</argumentList></action>" +
    "<action><name>GetSortCapabilities</name><argumentList>" + arg("SortCaps", "out", "SortCapabilities") + "</argumentList></action>" +
    "<action><name>GetSystemUpdateID</name><argumentList>" + arg("Id", "out", "SystemUpdateID") + "</argumentList></action>" +
    "</actionList><serviceStateTable>" +
    sv("A_ARG_TYPE_ObjectID", "string") + sv("A_ARG_TYPE_BrowseFlag", "string", allowed = listOf("BrowseMetadata", "BrowseDirectChildren")) +
    sv("A_ARG_TYPE_Filter", "string") + sv("A_ARG_TYPE_Index", "ui4") + sv("A_ARG_TYPE_Count", "ui4") +
    sv("A_ARG_TYPE_SortCriteria", "string") + sv("A_ARG_TYPE_Result", "string") + sv("A_ARG_TYPE_UpdateID", "ui4") +
    sv("SearchCapabilities", "string") + sv("SortCapabilities", "string") + sv("SystemUpdateID", "ui4", events = true) +
    "</serviceStateTable></scpd>"

private val CM_SCPD = """<?xml version="1.0" encoding="utf-8"?><scpd xmlns="urn:schemas-upnp-org:service-1-0"><specVersion><major>1</major><minor>0</minor></specVersion><actionList>""" +
    "<action><name>GetProtocolInfo</name><argumentList>" + arg("Source", "out", "SourceProtocolInfo") + arg("Sink", "out", "SinkProtocolInfo") + "</argumentList></action>" +
    "<action><name>GetCurrentConnectionIDs</name><argumentList>" + arg("ConnectionIDs", "out", "CurrentConnectionIDs") + "</argumentList></action>" +
    "</actionList><serviceStateTable>" +
    sv("SourceProtocolInfo", "string", events = true) + sv("SinkProtocolInfo", "string", events = true) +
    sv("CurrentConnectionIDs", "string", events = true) +
    "</serviceStateTable></scpd>"

/** Gradi DIDL-Lite stablo: Filmovi / Serije → serija → sezona → epizode. */
private class Didl(private val core: KbCore, private val base: String) {
    data class Result(val didl: String, val returned: Int, val total: Int)

    private val repo get() = core.repo

    fun browse(objectId: String, metadata: Boolean, start: Int, count: Int): Result {
        if (metadata) {
            val one = meta(objectId) ?: ""
            return Result(wrap(one), if (one.isEmpty()) 0 else 1, if (one.isEmpty()) 0 else 1)
        }
        val all = children(objectId)
        val slice = all.drop(start).let { if (count > 0) it.take(count) else it }
        return Result(wrap(slice.joinToString("")), slice.size, all.size)
    }

    private fun wrap(inner: String) =
        """<DIDL-Lite xmlns="urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/" xmlns:dc="http://purl.org/dc/elements/1.1/" xmlns:upnp="urn:schemas-upnp-org:metadata-1-0/upnp/" xmlns:dlna="urn:schemas-dlna-org:metadata-1-0/" xmlns:sec="http://www.sec.co.kr/">$inner</DIDL-Lite>"""

    private fun container(id: String, parent: String, title: String, childCount: Int, art: String? = null) =
        """<container id="${esc(id)}" parentID="${esc(parent)}" restricted="1" childCount="$childCount" searchable="0">""" +
            "<dc:title>${esc(title)}</dc:title><upnp:class>object.container.storageFolder</upnp:class>" +
            (art?.let { """<upnp:albumArtURI dlna:profileID="JPEG_TN">${esc("$base/img/$it")}</upnp:albumArtURI>""" } ?: "") +
            "</container>"

    private fun item(id: String, parent: String, title: String, file: File, size: Long, cls: String, art: String?, streamPath: String, subsPath: String?): String {
        val mime = MediaServer.videoMime(file)
        val url = "$base$streamPath"
        val sub = subsPath?.let { "$base$it" }
        return """<item id="${esc(id)}" parentID="${esc(parent)}" restricted="1">""" +
            "<dc:title>${esc(title)}</dc:title><upnp:class>$cls</upnp:class>" +
            (art?.let { """<upnp:albumArtURI dlna:profileID="JPEG_TN">${esc("$base/img/$it")}</upnp:albumArtURI>""" } ?: "") +
            (sub?.let { """<sec:CaptionInfoEx sec:type="srt">${esc(it)}</sec:CaptionInfoEx>""" } ?: "") +
            """<res protocolInfo="http-get:*:$mime:${MediaServer.DLNA_FEATURES}" size="$size">${esc(url)}</res>""" +
            (sub?.let { """<res protocolInfo="http-get:*:text/srt:*">${esc(it)}</res>""" } ?: "") +
            "</item>"
    }

    private fun movieItem(m: Movie, parent: String): String {
        val f = File(m.filePath)
        val t = m.displayTitle + (m.displayYear?.let { " ($it)" } ?: "")
        val sub = if (Subs.find(f).isNotEmpty()) "/api/subs/movie/${m.id}/0" else null
        return item("m:${m.id}", parent, t, f, m.fileSize, "object.item.videoItem.movie", m.poster, "/api/stream/movie/${m.id}", sub)
    }

    private fun episodeItem(e: Episode, parent: String): String {
        val f = File(e.filePath)
        val t = "${e.episode}. " + (e.title ?: "Epizoda ${e.episode}")
        val sub = if (Subs.find(f).isNotEmpty()) "/api/subs/episode/${e.id}/0" else null
        return item("e:${e.id}", parent, t, f, e.fileSize, "object.item.videoItem", e.still, "/api/stream/episode/${e.id}", sub)
    }

    private fun sortedMovies() = repo.movies().sortedBy { NameParser.norm(it.displayTitle) }
    private fun sortedShows() = repo.shows().sortedBy { NameParser.norm(it.displayTitle) }

    private fun children(id: String): List<String> = when {
        id == "0" -> listOf(
            container("movies", "0", "Filmovi", repo.movies().size),
            container("shows", "0", "Serije", repo.shows().size),
        )
        id == "movies" -> sortedMovies().map { movieItem(it, "movies") }
        id == "shows" -> sortedShows().map { s ->
            container("show:${s.id}", "shows", s.displayTitle, s.seasonCount, s.poster)
        }
        id.startsWith("show:") -> {
            val sid = id.removePrefix("show:").toLongOrNull() ?: 0
            val s = repo.show(sid)
            repo.episodes(sid).groupBy { it.season }.toSortedMap().map { (n, eps) ->
                container("season:$sid:$n", id, if (n == 0) "Specijali" else "Sezona $n", eps.size, s?.poster)
            }
        }
        id.startsWith("season:") -> {
            val parts = id.split(':')
            val sid = parts.getOrNull(1)?.toLongOrNull() ?: 0
            val n = parts.getOrNull(2)?.toIntOrNull() ?: 0
            repo.episodes(sid).filter { it.season == n }.map { episodeItem(it, id) }
        }
        else -> emptyList()
    }

    private fun meta(id: String): String? = when {
        id == "0" -> """<container id="0" parentID="-1" restricted="1" childCount="2" searchable="0"><dc:title>${esc(core.settings.serverName)}</dc:title><upnp:class>object.container.storageFolder</upnp:class></container>"""
        id == "movies" -> container("movies", "0", "Filmovi", repo.movies().size)
        id == "shows" -> container("shows", "0", "Serije", repo.shows().size)
        id.startsWith("show:") -> repo.show(id.removePrefix("show:").toLongOrNull() ?: 0)?.let {
            container(id, "shows", it.displayTitle, it.seasonCount, it.poster)
        }
        id.startsWith("season:") -> {
            val p = id.split(':')
            container(id, "show:${p.getOrNull(1)}", "Sezona ${p.getOrNull(2)}", 0)
        }
        id.startsWith("m:") -> repo.movie(id.drop(2).toLongOrNull() ?: 0)?.let { movieItem(it, "movies") }
        id.startsWith("e:") -> repo.episode(id.drop(2).toLongOrNull() ?: 0)?.let { episodeItem(it, "season:${it.showId}:${it.season}") }
        else -> null
    }
}
