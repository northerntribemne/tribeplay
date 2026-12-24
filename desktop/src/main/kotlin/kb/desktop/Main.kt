package kb.desktop

import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.*
import kb.core.KbCore
import kb.core.Log
import kb.desktop.ui.App
import kb.desktop.ui.ImageCache
import java.awt.Dimension
import java.awt.GraphicsEnvironment
import java.awt.Toolkit
import java.io.File
import java.io.RandomAccessFile
import javax.swing.JOptionPane
import javax.swing.UIManager

/**
 * Veličina prikaza: na manjem ekranu (laptop) cio interfejs srazmjerno manji da stane čitav (min 70 %).
 * Projektovano za 1320×860 dp; na velikom ekranu ostaje 100 %.
 * Ručno: uiscale.txt u folderu podataka (procenat 50–150, 0 = automatski) ili UI_SCALE; proba: UI_SIM=1920x1080@150.
 */
fun uiFaktor(dataDir: File): Float {
    val rucno = (System.getenv("UI_SCALE") ?: runCatching { File(dataDir, "uiscale.txt").readText().trim() }.getOrNull())
        ?.toIntOrNull() ?: 0
    if (rucno in 50..150) return rucno / 100f
    val (w, h) = runCatching {
        val sim = System.getenv("UI_SIM")
        if (!sim.isNullOrBlank()) {
            val p = sim.lowercase().replace('@', 'x').split('x').map { it.trim().toFloat() }
            val s = (p.getOrNull(2) ?: 100f) / 100f
            (p[0] / s).toInt() to (p[1] / s - 48).toInt()          // 48 = traka zadataka
        } else {
            val gc = GraphicsEnvironment.getLocalGraphicsEnvironment().defaultScreenDevice.defaultConfiguration
            val b = gc.bounds
            val ins = Toolkit.getDefaultToolkit().getScreenInsets(gc)
            (b.width - ins.left - ins.right) to (b.height - ins.top - ins.bottom)
        }
    }.getOrDefault(1320 to 860)
    return minOf(1f, (h - 4) / 860f, (w - 4) / 1320f).coerceAtLeast(0.7f)
}

fun loadIcon(): Painter {
    val bytes = Thread.currentThread().contextClassLoader.getResourceAsStream("icon.png")!!.use { it.readBytes() }
    return BitmapPainter(org.jetbrains.skia.Image.makeFromEncoded(bytes).toComposeImageBitmap())
}

fun main(args: Array<String>) {
    val dataDir = AppDirs.dataDir().apply { mkdirs() }
    // „ć" u korisničkom imenu lomi skiko kad se raspakuje u %USERPROFILE%\.skiko
    if (System.getProperty("skiko.library.path") == null && System.getProperty("skiko.data.path") == null) {
        System.setProperty("skiko.data.path", File(dataDir, "skiko").absolutePath)
    }

    // samo jedna instanca (server drži port)
    val lock = runCatching { RandomAccessFile(File(dataDir, ".lock"), "rw").channel.tryLock() }.getOrNull()
    if (lock == null) {
        JOptionPane.showMessageDialog(null, "Tribe Play je već pokrenut — ikonica je pored sata.", "Tribe Play", JOptionPane.INFORMATION_MESSAGE)
        return
    }
    runCatching { UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName()) }
    runCatching { WinAutostart.migrate() }

    val core = KbCore(dataDir)
    ImageCache.imagesDir = core.imagesDir
    core.start()
    val startHidden = "--tray" in args
    val f = uiFaktor(dataDir)

    application {
        val scope = rememberCoroutineScope()
        val state = remember { AppState(core, scope).also { it.start() } }
        val icon = remember { loadIcon() }
        var visible by remember { mutableStateOf(!startHidden) }
        var notified by remember { mutableStateOf(false) }
        val tray = rememberTrayState()
        val windowState = rememberWindowState(width = (1320 * f).dp, height = (860 * f).dp, position = WindowPosition(Alignment.Center))

        fun quit() {
            Log.i("Izlaz")
            core.stop()
            exitApplication()
        }

        Tray(
            icon = icon,
            state = tray,
            tooltip = "Tribe Play — server radi",
            onAction = { visible = true; windowState.isMinimized = false },
            menu = {
                Item("Otvori Tribe Play", onClick = { visible = true; windowState.isMinimized = false })
                Item("Skeniraj biblioteku", onClick = { state.scan() })
                Separator()
                Item("Izlaz (ugasi server)", onClick = { quit() })
            }
        )

        Window(
            onCloseRequest = {
                if (state.closeToTray) {
                    visible = false
                    if (!notified) {
                        notified = true
                        tray.sendNotification(
                            Notification("Tribe Play radi u pozadini", "Televizori i dalje vide server. Klikni ikonicu pored sata da ga otvoriš.")
                        )
                    }
                } else quit()
            },
            visible = visible,
            state = windowState,
            title = "Tribe Play ${kb.core.KB_VERSION}",
            icon = icon,
        ) {
            LaunchedEffect(Unit) { window.minimumSize = Dimension((1060 * f).toInt(), (700 * f).toInt()) }
            // manji ekran: ista gustina × faktor → svi dp/sp (i dijalozi u prozoru) srazmjerno manji
            val d = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(d.density * f, d.fontScale)) {
                App(state, icon)
            }
        }
    }
}
