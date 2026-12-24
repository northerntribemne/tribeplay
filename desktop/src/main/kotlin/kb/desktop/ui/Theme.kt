package kb.desktop.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/** Paleta: tamna „sala" sa toplim jantarnim akcentom (kao svjetlo platna). */
object C {
    val bg = Color(0xFF0D0F14)
    val panel = Color(0xFF11141B)
    val surface = Color(0xFF171B24)
    val surfaceHi = Color(0xFF1E232E)
    val surfaceTop = Color(0xFF262C39)
    val border = Color(0xFF252B37)
    val borderHi = Color(0xFF343C4C)
    val text = Color(0xFFECEFF4)
    val dim = Color(0xFFA3ABBA)
    val faint = Color(0xFF6B7385)
    val accent = Color(0xFFF4A940)
    val accentHi = Color(0xFFFFC266)
    val accentSoft = Color(0x26F4A940)
    val onAccent = Color(0xFF1C1307)
    val ok = Color(0xFF4CC38A)
    val okSoft = Color(0x224CC38A)
    val warn = Color(0xFFE8B04A)
    val err = Color(0xFFE5655B)
    val errSoft = Color(0x22E5655B)
    val scrim = Color(0xB3060709)
}

@Composable
fun KbTheme(content: @Composable () -> Unit) {
    val scheme = darkColorScheme(
        primary = C.accent, onPrimary = C.onAccent, secondary = C.accent, onSecondary = C.onAccent,
        background = C.bg, onBackground = C.text, surface = C.surface, onSurface = C.text,
        surfaceVariant = C.surfaceHi, onSurfaceVariant = C.dim, outline = C.border, outlineVariant = C.border,
        error = C.err, surfaceContainer = C.surfaceHi, surfaceContainerHigh = C.surfaceTop,
        surfaceContainerLow = C.surface, surfaceContainerHighest = C.surfaceTop,
    )
    val t = Typography(
        headlineMedium = TextStyle(fontSize = 26.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.3).sp, color = C.text),
        titleLarge = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = C.text),
        titleMedium = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = C.text),
        bodyLarge = TextStyle(fontSize = 14.sp, lineHeight = 21.sp, color = C.text),
        bodyMedium = TextStyle(fontSize = 13.sp, lineHeight = 19.sp, color = C.dim),
        labelLarge = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
        labelMedium = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Medium, color = C.dim),
        labelSmall = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.6.sp, color = C.faint),
    )
    MaterialTheme(colorScheme = scheme, typography = t, content = content)
}
