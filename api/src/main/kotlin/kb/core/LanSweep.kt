package kb.core

import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Rezervno traženje Tribe Play servera: kratko kucanje na port 8696 svih adresa u kućnoj mreži (/24).
 * Potrebno jer zaključani Android (npr. Vivax, Android 6) odbacuje broadcast „KB_DISCOVER",
 * a na običan HTTP i dalje odgovara. Traje ~2–3 s. (Telefoni sa uštedom Wi-Fi-ja otpočnu vezu i za ~0,5 s, zato kratak timeout ne valja.)
 */
object LanSweep {
    data class Hit(val ip: String, val port: Int, val name: String, val version: String, val blocked: Boolean = false)

    /** Vlastite IPv4 adrese u privatnim mrežama (192.168.x, 10.x, 172.16–31.x). */
    fun ownAddresses(): List<String> = runCatching {
        NetworkInterface.getNetworkInterfaces().toList()
            .filter { it.isUp && !it.isLoopback && !it.isVirtual }
            .flatMap { ni -> ni.inetAddresses.toList().filterIsInstance<Inet4Address>() }
            .filter { it.isSiteLocalAddress }
            .map { it.hostAddress }
    }.getOrDefault(emptyList())

    /** Oznaka uređaja (TV: Android ID) — šalje se uz probu, da server u režimu „Samo odobreni" prepozna TV i kad mu se IP promijeni. */
    @Volatile var deviceId: String = ""

    /** [withBlocked]: i serveri koji ovaj uređaj još nisu odobrili (403 „Samo odobreni") — da se zna da postoje. */
    fun find(port: Int = 8696, skip: Set<String> = emptySet(), connectMs: Int = 1200, withBlocked: Boolean = false): List<Hit> {
        val own = ownAddresses()
        val prefixes = own.map { it.substringBeforeLast('.') }.distinct()
        if (prefixes.isEmpty()) return emptyList()
        val targets = prefixes.flatMap { p -> (1..254).map { "$p.$it" } }.filter { it !in own && it !in skip }
        val pool = Executors.newFixedThreadPool(128) { r -> Thread(r, "kb-sweep").apply { isDaemon = true } }
        return try {
            pool.invokeAll(targets.map { ip -> Callable { probe(ip, port, connectMs, withBlocked) } }, 8, TimeUnit.SECONDS)
                .mapNotNull { f -> runCatching { if (f.isCancelled) null else f.get() }.getOrNull() }
        } finally {
            pool.shutdownNow()
        }
    }

    private val NAME = Regex(""""name"\s*:\s*"((?:[^"\\]|\\.)*)"""")
    private val VER = Regex(""""version"\s*:\s*"([^"]*)"""")

    /** Otvori port i pitaj /api/info; null ako tu nije Tribe Play. */
    fun probe(ip: String, port: Int, connectMs: Int = 1200, withBlocked: Boolean = false): Hit? = runCatching {
        Socket().use { s ->
            s.connect(InetSocketAddress(ip, port), connectMs)
            s.soTimeout = 1500
            s.getOutputStream().write(("GET /api/info HTTP/1.0\r\nHost: $ip\r\nUser-Agent: TribePlaySweep\r\n" + (if (deviceId.isNotBlank()) "X-TP-Device: $deviceId\r\n" else "") + "\r\n").toByteArray())
            val txt = s.getInputStream().readBytes().toString(Charsets.UTF_8)
            if (withBlocked && txt.startsWith("HTTP/1.") && " 403" in txt.substringBefore('\n') && "odobren" in txt) {
                val n = Regex("„([^”]+)”").find(txt.substringAfter("\r\n\r\n"))?.groupValues?.get(1) ?: ip
                return Hit(ip, port, n, "", blocked = true)
            }
            if (!txt.startsWith("HTTP/1.") || " 200" !in txt.substringBefore('\n')) return null
            val body = txt.substringAfter("\r\n\r\n")
            val name = NAME.find(body)?.groupValues?.get(1)?.replace("\\\"", "\"") ?: return null
            Hit(ip, port, name, VER.find(body)?.groupValues?.get(1) ?: "")
        }
    }.onFailure { e ->
        if (e !is java.net.SocketTimeoutException && e !is java.net.ConnectException && e !is java.net.NoRouteToHostException)
            System.err.println("LANSWEEP $ip ${e.javaClass.simpleName}: ${e.message}")
    }.getOrNull()
}
