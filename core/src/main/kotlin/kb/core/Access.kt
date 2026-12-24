package kb.core

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Ko smije da vidi i koristi ovaj server.
 * „Svi u mreži" (podrazumijevano) ili „Samo odobreni": tada svaki novi uređaj koji pokuša pristup
 * završi na spisku kao „čeka", a vlasnik ga štiklira. Neodobreni ne dobijaju ni odgovor na otkrivanje
 * (UDP / DLNA), a HTTP im vraća 403 — za njih server ne postoji.
 *
 * Uređaj se prepoznaje po oznaci koju šalje naša TV aplikacija (X-TP-Device), inače po IP adresi.
 */
class Access(private val repo: Repo) {
    @Serializable
    data class Dev(
        val key: String,            // "id:<android id>" ili "ip:<adresa>"
        val name: String,
        val ip: String,
        val allowed: Boolean,
        val lastSeen: Long,
        val custom: Boolean = false,  // ime dao vlasnik — ne mijenjaj automatski
    )

    private val json = Json { ignoreUnknownKeys = true }
    private val _list = MutableStateFlow(load())
    val list: StateFlow<List<Dev>> = _list
    private val _enabled = MutableStateFlow(repo.setting("access_mode") == "approved")
    val enabled: StateFlow<Boolean> = _enabled

    init {
        // uređaji dodati ranije sa opštim imenom — pokušaj bolje ime (ručno data imena se ne diraju)
        val generic = setOf("DLNA uređaj", "Uređaj (traži servere)", "Pregledač", "Uređaj")
        _list.value.filter { !it.custom && it.name in generic }.forEach { improveName(it.key, it.ip) }
    }

    private fun load(): List<Dev> = runCatching {
        json.decodeFromString<List<Dev>>(repo.setting("access_devices") ?: "[]").filter { d -> !(d.key.startsWith("ip:") && d.ip.any { it.isLetter() }) }  // stari unos sa imenom umjesto IP-a
    }.getOrDefault(emptyList())

    @Synchronized
    private fun save(l: List<Dev>) {
        _list.value = l.sortedWith(compareBy<Dev> { it.allowed }.thenByDescending { it.lastSeen })
        repo.setSetting("access_devices", json.encodeToString(kotlinx.serialization.builtins.ListSerializer(Dev.serializer()), _list.value))
    }

    fun setEnabled(v: Boolean) {
        repo.setSetting("access_mode", if (v) "approved" else "all"); _enabled.value = v
    }

    fun rename(key: String, name: String) {
        val n = name.trim().take(60)
        if (n.isEmpty()) return
        save(_list.value.map { if (it.key == key) it.copy(name = n, custom = true) else it })
    }

    /** Bolje ime za nov uređaj (u pozadini): drugi Tribe Play server → njegovo ime; Windows računar → ime od rutera. */
    private fun improveName(key: String, ip: String) {
        Thread {
            val better = runCatching { LanSweep.probe(ip, 8696, 400)?.name?.let { "$it (Tribe Play)" } }.getOrNull()
                ?: runCatching {
                    val h = java.net.InetAddress.getByName(ip).canonicalHostName
                    if (h == ip || h.isBlank()) null else h.substringBefore('.').let { "$it (računar)" }
                }.getOrNull()
                ?: return@Thread
            synchronized(this) {
                save(_list.value.map { if (it.key == key && !it.custom) it.copy(name = better) else it })
            }
        }.apply { isDaemon = true; name = "kb-access-name" }.start()
    }

    fun setAllowed(key: String, v: Boolean) = save(_list.value.map { if (it.key == key) it.copy(allowed = v) else it })
    fun remove(key: String) = save(_list.value.filter { it.key != key })

    private fun isLocal(ip: String) = ip == "127.0.0.1" || ip == "0:0:0:0:0:0:0:1" || ip == "::1" || ip in Net.lanAddresses()

    private val lastWrite = java.util.concurrent.ConcurrentHashMap<String, Long>()

    /** HTTP zahtjev: smije li? (bilježi uređaj; novi postaje „čeka" dok je zaštita uključena) */
    fun check(ip: String, agent: String?, deviceId: String?): Boolean {
        if (isLocal(ip)) return true
        val key = deviceId?.takeIf { it.isNotBlank() }?.let { "id:$it" } ?: "ip:$ip"
        val cur = _list.value
        val found = cur.firstOrNull { it.key == key } ?: if (deviceId == null) cur.firstOrNull { it.ip == ip && it.key.startsWith("id:") } else null
        val now = System.currentTimeMillis()
        if (found == null) {
            if (!_enabled.value) return true                       // zaštita isključena — ne pravimo spisak bez potrebe
            save(cur + Dev(key, nameOf(agent), ip, false, now))
            if (!Devices.isOurTv(agent ?: "")) improveName(key, ip)
            Log.i("Pristup: novi uređaj čeka odobrenje — ${nameOf(agent)} ($ip)")
            return false
        }
        // osvježi IP / vrijeme (rijetko upisuj u bazu)
        if (found.ip != ip || now - (lastWrite[found.key] ?: 0) > 60_000) {
            lastWrite[found.key] = now
            save(cur.filter { it.key == found.key || !(found.key.startsWith("id:") && it.key == "ip:$ip" && !it.allowed) }.map { if (it.key == found.key) it.copy(ip = ip, lastSeen = now, name = if (it.custom || agent.isNullOrBlank() || !Devices.isOurTv(agent)) it.name else nameOf(agent)) else it })
        }
        return !_enabled.value || found.allowed
    }

    /** UDP otkrivanje / DLNA: samo po IP adresi. */
    fun allowIp(ip: String): Boolean {
        if (!_enabled.value || isLocal(ip)) return true
        return _list.value.any { it.ip == ip && it.allowed }
    }

    /** UDP otkrivanje sa oznakom uređaja: odobren TV prolazi i kad mu ruter da novu IP adresu (adresa se tada osvježi). */
    fun allowDiscovery(ip: String, deviceId: String?): Boolean {
        if (!_enabled.value || isLocal(ip)) return true
        if (deviceId != null) {
            val d = _list.value.firstOrNull { it.key == "id:$deviceId" }
            if (d != null) {
                if (d.ip != ip) save(_list.value.filter { it.key == d.key || !(it.key == "ip:$ip" && !it.allowed) }
                    .map { if (it.key == d.key) it.copy(ip = ip, lastSeen = System.currentTimeMillis()) else it })
                return d.allowed
            }
        }
        return allowIp(ip)
    }

    /** Za otkrivanje: nepoznat IP se zabilježi kao „čeka" (da ga vlasnik vidi i odobri). */
    fun noteDiscovery(ip: String) {
        if (!_enabled.value || isLocal(ip)) return
        val cur = _list.value
        if (cur.none { it.ip == ip }) { save(cur + Dev("ip:$ip", "Uređaj (traži servere)", ip, false, System.currentTimeMillis())); improveName("ip:$ip", ip) }
    }

    companion object {
        fun nameOf(agent: String?): String {
            val a = agent ?: ""
            return when {
                a.contains("TribePlaySweep") || a.startsWith("okhttp", true) -> "Tribe Play (drugi računar/telefon)"
                else -> Devices.Device("", a, 0).name
            }
        }
    }
}
