package kb.core

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** „Ko vidi server": svi / samo odobreni; novi uređaj čeka; prepoznavanje po oznaci i po IP-u. */
class AccessTest {
    @Test
    fun approvedOnly() {
        val dir = File("build/access-test").apply { deleteRecursively(); mkdirs() }
        val repo = Repo(Db(File(dir, "t.db")))
        val a = Access(repo)

        // podrazumijevano: svi vide, spisak se ne pravi
        assertTrue(a.check("192.168.1.50", "TribePlayTV/1.0 (TCL 55C)", "tcl1"))
        assertTrue(a.allowIp("192.168.1.50"))
        assertEquals(0, a.list.value.size)

        a.setEnabled(true)
        // TCL TV (sa oznakom) — novi → čeka, odbijen
        assertFalse(a.check("192.168.1.50", "TribePlayTV/1.0 (TCL 55C)", "tcl1"))
        assertEquals(1, a.list.value.size)
        assertFalse(a.list.value[0].allowed)
        assertFalse(a.allowIp("192.168.1.50"))
        // Hisense browser (bez oznake) — novi → čeka
        assertFalse(a.check("192.168.1.14", "Mozilla/5.0 (X11; Linux armv7l) Chrome/111", null))
        assertEquals(2, a.list.value.size)

        // odobri TCL
        a.setAllowed("id:tcl1", true)
        assertTrue(a.check("192.168.1.50", "TribePlayTV/1.0 (TCL 55C)", "tcl1"))
        assertTrue(a.allowIp("192.168.1.50"))                           // UDP otkrivanje / DLNA
        assertTrue(a.check("192.168.1.50", "ExoPlayer", null))          // strim bez oznake → po IP-u odobrenog TV-a
        // TV dobio novu IP adresu → i dalje prepoznat po oznaci
        assertTrue(a.check("192.168.1.77", "TribePlayTV/1.0 (TCL 55C)", "tcl1"))
        assertEquals("192.168.1.77", a.list.value.first { it.key == "id:tcl1" }.ip)
        // Hisense i dalje blokiran
        assertFalse(a.check("192.168.1.14", "Mozilla/5.0", null))
        assertFalse(a.allowIp("192.168.1.14"))
        // lokalno uvijek smije
        assertTrue(a.check("127.0.0.1", null, null))

        // spisak preživi restart
        val b = Access(Repo(Db(File(dir, "t.db"))))
        assertTrue(b.enabled.value)
        assertTrue(b.check("192.168.1.77", "TribePlayTV/1.0 (TCL 55C)", "tcl1"))
        assertFalse(b.check("192.168.1.14", "Mozilla/5.0", null))

        // isključi zaštitu → opet svi
        b.setEnabled(false)
        assertTrue(b.check("192.168.1.14", "Mozilla/5.0", null))
    }
}
