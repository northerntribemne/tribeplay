package kb.viewer

import kb.core.LanSweep
import kb.player.PlayerPrefs
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.SocketTimeoutException
import java.util.prefs.Preferences

/** Server u mreži. blocked = postoji, ali ovaj računar još nije odobren („Samo odobreni"). */
data class Found(val name: String, val url: String, val version: String, val blocked: Boolean = false)

/** Pronalazi Tribe Play servere: broadcast „KB_DISCOVER" na UDP 8697 + kucanje na 8696 po kućnoj mreži. */
object Discovery {
    private fun broadcasts(): List<InetAddress> = runCatching {
        NetworkInterface.getNetworkInterfaces().toList()
            .filter { it.isUp && !it.isLoopback }
            .flatMap { ni -> ni.interfaceAddresses.mapNotNull { it.broadcast } }
    }.getOrDefault(emptyList()) + InetAddress.getByName("255.255.255.255")

    fun scan(timeoutMs: Long = 2500): List<Found> {
        val id = PlayerPrefs.deviceId
        LanSweep.deviceId = id
        val out = LinkedHashMap<String, Found>()
        runCatching {
            DatagramSocket().use { s ->
                s.broadcast = true
                s.soTimeout = 300
                val msg = ("KB_DISCOVER|$id").toByteArray()
                val targets = broadcasts().distinct()
                val end = System.currentTimeMillis() + timeoutMs
                var nextSend = 0L
                while (System.currentTimeMillis() < end) {
                    if (System.currentTimeMillis() >= nextSend) {
                        targets.forEach { a -> runCatching { s.send(DatagramPacket(msg, msg.size, a, 8697)) } }
                        nextSend = System.currentTimeMillis() + 800
                    }
                    try {
                        val buf = ByteArray(512)
                        val p = DatagramPacket(buf, buf.size)
                        s.receive(p)
                        val parts = String(p.data, 0, p.length, Charsets.UTF_8).split('|')
                        if (parts.size >= 3 && parts[0] == "KB_SERVER") {
                            val url = "http://${p.address.hostAddress}:${parts[2]}"
                            out[url] = Found(parts[1], url, parts.getOrElse(3) { "" })
                        }
                    } catch (_: SocketTimeoutException) {
                    }
                }
            }
        }
        // server na ovom istom računaru
        runCatching { LanSweep.probe("127.0.0.1", 8696, 600, true) }.getOrNull()?.let { h ->
            val own = LanSweep.ownAddresses()
            if (out.keys.none { k -> own.any { k.contains("//$it:") } }) out["http://127.0.0.1:8696"] = Found(h.name, "http://127.0.0.1:8696", h.version)
        }
        // telefon/tablet sa zaključanim ekranom ne čuje broadcast; neodobreni ne odgovaraju na UDP — kucni direktno
        val seen = out.keys.map { it.removePrefix("http://").substringBefore(':') }.toSet()
        runCatching {
            LanSweep.find(8696, skip = seen, withBlocked = true).forEach { h ->
                val url = "http://${h.ip}:${h.port}"
                out[url] = Found(h.name, url, h.version, h.blocked)
            }
        }
        return out.values.sortedWith(compareBy<Found> { it.blocked }.thenBy { it.name.lowercase() })
    }
}

object ViewerPrefs {
    private val p: Preferences = Preferences.userRoot().node("tribeplay/viewer")
    var serverUrl: String? get() = p.get("serverUrl", null); set(v) { if (v == null) p.remove("serverUrl") else p.put("serverUrl", v) }
    var serverName: String? get() = p.get("serverName", null); set(v) { if (v == null) p.remove("serverName") else p.put("serverName", v) }
}
