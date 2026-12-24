package kb.core

import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetSocketAddress
import kotlin.concurrent.thread

/**
 * Otkrivanje servera za našu TV aplikaciju (nezavisno od DLNA porta 1900, koji drže i Windows/Emby).
 * TV pošalje broadcast "KB_DISCOVER" na UDP 8697, server odgovori "KB_SERVER|ime|port|verzija".
 */
class Discovery(private val name: () -> String, private val port: () -> Int, private val allow: (ip: String, deviceId: String?) -> Boolean = { _, _ -> true }) {
    @Volatile private var running = false
    private var sock: DatagramSocket? = null

    fun start() {
        if (running) return
        running = true
        thread(isDaemon = true, name = "kb-discovery") {
            try {
                val s = DatagramSocket(null as java.net.SocketAddress?)
                s.reuseAddress = true
                s.broadcast = true
                s.bind(InetSocketAddress(PORT))
                sock = s
                val buf = ByteArray(512)
                while (running) {
                    val p = DatagramPacket(buf, buf.size)
                    s.receive(p)
                    val msg = String(p.data, 0, p.length, Charsets.UTF_8).trim()
                    // "KB_DISCOVER" ili "KB_DISCOVER|<oznaka uređaja>" (novija TV aplikacija)
                    if (msg.startsWith("KB_DISCOVER") && allow(p.address.hostAddress, msg.substringAfter('|', "").trim().ifBlank { null })) {
                        val r = "KB_SERVER|${name().replace('|', '/')}|${port()}|$KB_VERSION".toByteArray(Charsets.UTF_8)
                        s.send(DatagramPacket(r, r.size, p.address, p.port))
                    }
                }
            } catch (e: Exception) {
                if (running) Log.e("discovery", e)
            }
        }
    }

    fun stop() {
        running = false
        runCatching { sock?.close() }
        sock = null
    }

    companion object {
        const val PORT = 8697
    }
}
