package kb.core

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.util.concurrent.ConcurrentHashMap

object Net {
    private val VIRTUAL = Regex("(?i)virtual|vethernet|vmware|vbox|hyper-v|wsl|bluetooth|loopback|tap-|tun|docker|zerotier|tailscale")

    data class Lan(val iface: NetworkInterface, val address: Inet4Address)

    /** Stvarni LAN adapteri (bez virtuelnih), IPv4. */
    fun lans(): List<Lan> = runCatching {
        NetworkInterface.getNetworkInterfaces().toList()
            .filter { it.isUp && !it.isLoopback && !it.isVirtual && it.supportsMulticast() }
            .filter { !VIRTUAL.containsMatchIn(it.displayName ?: "") && !VIRTUAL.containsMatchIn(it.name) }
            .flatMap { ni -> ni.inetAddresses.toList().filterIsInstance<Inet4Address>().map { Lan(ni, it) } }
            .sortedBy { if (it.address.isSiteLocalAddress) 0 else 1 }
    }.getOrDefault(emptyList())

    fun lanAddresses(): List<String> = lans().map { it.address.hostAddress }.distinct()

    /** Adresa ovog računara koju vidi [remote] (ruta prema njemu). */
    fun localAddressFor(remote: InetAddress): String = runCatching {
        DatagramSocket().use { s ->
            s.connect(InetSocketAddress(remote, 9))
            s.localAddress.hostAddress
        }
    }.getOrNull()?.takeIf { it != "0.0.0.0" } ?: lanAddresses().firstOrNull() ?: "127.0.0.1"
}

/** Uređaji koji su se javili serveru (TV, telefon…). */
class Devices {
    data class Device(
        val ip: String,
        val agent: String,
        val lastSeen: Long,
        val playing: String? = null,
        val playingAt: Long = 0,
    ) {
        val name: String
            get() = when {
                isOurTv(agent) -> agent.substringAfter("(", "").substringBefore(")").ifBlank { "TV aplikacija" }
                agent.contains("hisense", true) || agent.contains("vidaa", true) -> "Hisense TV"
                agent.contains("tcl", true) -> "TCL TV"
                agent.contains("samsung", true) || agent.contains("tizen", true) -> "Samsung TV"
                agent.contains("lg", true) && agent.contains("webos", true) -> "LG TV"
                agent.contains("vlc", true) -> "VLC"
                agent.contains("dlna", true) || agent.contains("upnp", true) -> "DLNA uređaj"
                agent.contains("Mozilla", true) -> "Pregledač"
                agent.isBlank() -> "Uređaj"
                else -> agent.take(40)
            }
    }

    companion object {
        /** naša TV aplikacija (novo ime TribePlayTV, staro KucniBioskopTV) */
        fun isOurTv(ua: String) = ua.contains("TribePlayTV", true) || ua.contains("KucniBioskopTV", true)
    }

    private val map = ConcurrentHashMap<String, Device>()
    private val _list = MutableStateFlow<List<Device>>(emptyList())
    val list: StateFlow<List<Device>> = _list

    fun touch(ip: String, agent: String?, playing: String? = null) {
        if (ip == "127.0.0.1" || ip == "0:0:0:0:0:0:0:1") return
        val now = System.currentTimeMillis()
        val old = map[ip]
        val ua = agent?.takeIf { it.isNotBlank() } ?: old?.agent ?: ""
        val keepUa = if (old != null && isOurTv(old.agent) && !isOurTv(ua)) old.agent else ua
        val d = Device(ip, keepUa, now, playing ?: old?.playing, if (playing != null) now else old?.playingAt ?: 0)
        map[ip] = d
        if (old == null || playing != null || now - old.lastSeen > 5_000) publish()
    }

    private fun publish() {
        _list.value = map.values.sortedByDescending { it.lastSeen }
    }
}
