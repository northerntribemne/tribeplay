package kb.desktop

import java.io.File
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale

/** Gdje su podaci: pored TribePlay.exe (data\), ili -Dkb.data=…, ili ./data pri razvoju. */
object AppDirs {
    fun dataDir(): File {
        System.getProperty("kb.data")?.let { return File(it) }
        System.getProperty("jpackage.app-path")?.let { exe ->
            val dir = File(exe).absoluteFile.parentFile
            // instalirano u Program Files (nije upisivo) → C:\ProgramData\TribePlay (bez korisničkog imena — „ć" lomi skiko)
            val pf = listOfNotNull(System.getenv("ProgramFiles"), System.getenv("ProgramFiles(x86)")).map { File(it).absolutePath.lowercase() }
            if (pf.any { dir.absolutePath.lowercase().startsWith(it) }) {
                return File(System.getenv("ProgramData") ?: "C:\\ProgramData", "TribePlay")
            }
            return dir.resolve("data")
        }
        return File(System.getProperty("user.dir"), "data")
    }

    fun exePath(): String? = System.getProperty("jpackage.app-path")

    /** Instalirano u Program Files (verzija iz TribePlaySetup) — bez slanja na druge servere. */
    val installed: Boolean by lazy {
        val exe = exePath() ?: return@lazy false
        val pf = listOfNotNull(System.getenv("ProgramFiles"), System.getenv("ProgramFiles(x86)")).map { File(it).absolutePath.lowercase() }
        pf.any { File(exe).absolutePath.lowercase().startsWith(it) }
    }
}

/** Pokretanje sa Windowsom preko HKCU\...\Run (samo za trenutnog korisnika). */
object WinAutostart {
    private const val KEY = "HKCU\\Software\\Microsoft\\Windows\\CurrentVersion\\Run"
    private const val NAME = "TribePlay"

    private fun run(vararg cmd: String): Pair<Int, String> = try {
        val p = ProcessBuilder(*cmd).redirectErrorStream(true).start()
        val out = p.inputStream.bufferedReader().readText()
        p.waitFor() to out
    } catch (e: Exception) {
        -1 to ""
    }

    /** Uključeno samo ako unos postoji i pokazuje na .exe (prazan unos iz stare verzije se ne računa). */
    fun isEnabled(): Boolean {
        val r = run("reg", "query", KEY, "/v", NAME)
        return r.first == 0 && r.second.contains(".exe", ignoreCase = true)
    }

    fun set(enabled: Boolean): Boolean {
        if (!enabled) return run("reg", "delete", KEY, "/v", NAME, "/f").first == 0 || !isEnabled()
        val exe = AppDirs.exePath() ?: return false
        // `reg add /d "\"exe\" --tray"` kroz Javu gubi navodnike (u registar ode prazna vrijednost) —
        // zato se upisuje preko .reg fajla (UTF-16), koji ne zavisi od navodnika u komandnoj liniji
        fun esc(x: String) = x.replace("\\", "\\\\").replace("\"", "\\\"")
        val text = "Windows Registry Editor Version 5.00\r\n\r\n" +
            "[HKEY_CURRENT_USER\\Software\\Microsoft\\Windows\\CurrentVersion\\Run]\r\n" +
            "\"$NAME\"=\"${esc("\"$exe\" --tray")}\"\r\n"
        val file = File(AppDirs.dataDir().apply { mkdirs() }, "autostart.reg")
        return try {
            file.writeBytes(byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + text.toByteArray(Charsets.UTF_16LE))
            run("reg", "import", file.absolutePath).first == 0 && isEnabled()
        } finally {
            file.delete()
        }
    }

    /** Preimenovanje: stari unos „KucniBioskop" (pokazuje na nepostojeći exe) → novi „TribePlay". */
    fun migrate() {
        if (run("reg", "query", KEY, "/v", "KucniBioskop").first != 0) return
        run("reg", "delete", KEY, "/v", "KucniBioskop", "/f")
        set(true)
    }
}

object Fmt {
    private val sym = DecimalFormatSymbols(Locale("sr", "ME")).apply { decimalSeparator = ','; groupingSeparator = '.' }
    private val one = DecimalFormat("0.0", sym)

    fun size(bytes: Long): String = when {
        bytes >= 1L shl 30 -> one.format(bytes / (1L shl 30).toDouble()) + " GB"
        bytes >= 1L shl 20 -> (bytes / (1L shl 20)).toString() + " MB"
        else -> (bytes / 1024).toString() + " KB"
    }

    fun rating(r: Double) = one.format(r)

    fun runtime(min: Int): String = if (min >= 60) "${min / 60} h ${min % 60} min" else "$min min"

    fun date(iso: String?): String? {
        if (iso == null || iso.length < 10) return iso
        val (y, m, d) = iso.take(10).split('-')
        return "${d.trimStart('0')}. ${m.trimStart('0')}. $y."
    }

    fun ago(ts: Long): String {
        val s = (System.currentTimeMillis() - ts) / 1000
        return when {
            s < 15 -> "upravo sada"
            s < 60 -> "prije $s s"
            s < 3600 -> "prije ${s / 60} min"
            s < 86400 -> "prije ${s / 3600} h"
            else -> "prije ${s / 86400} d"
        }
    }
}

fun openUrl(url: String) {
    runCatching { java.awt.Desktop.getDesktop().browse(java.net.URI(url)) }
        .onFailure { runCatching { Runtime.getRuntime().exec(arrayOf("rundll32", "url.dll,FileProtocolHandler", url)) } }
}

fun openInExplorer(path: String) {
    runCatching { Runtime.getRuntime().exec(arrayOf("explorer.exe", "/select,", path)) }
}
