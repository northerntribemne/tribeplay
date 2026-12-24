package kb.viewer

import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.*
import java.awt.Dimension
import java.io.File

const val VERSION = kb.core.KB_VERSION

fun main() {
    // „ć" u korisničkom imenu lomi skiko kad se raspakuje u %USERPROFILE%\.skiko
    if (System.getProperty("skiko.library.path") == null && System.getProperty("skiko.data.path") == null) {
        val d = File(System.getenv("ProgramData") ?: "C:\\ProgramData", "TribePlayPlejer\\skiko").apply { mkdirs() }
        System.setProperty("skiko.data.path", d.absolutePath)
    }
    application {
        val icon = remember {
            val b = Thread.currentThread().contextClassLoader.getResourceAsStream("icon.png")!!.use { it.readBytes() }
            BitmapPainter(org.jetbrains.skia.Image.makeFromEncoded(b).toComposeImageBitmap())
        }
        val st = rememberWindowState(width = 1280.dp, height = 800.dp, position = WindowPosition(Alignment.Center))
        Window(onCloseRequest = ::exitApplication, state = st, title = "Tribe Play Plejer $VERSION", icon = icon) {
            LaunchedEffect(Unit) { window.minimumSize = Dimension(900, 600) }
            ViewerApp()
        }
    }
}
