package com.kucnibioskop.tv.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import androidx.tv.material3.darkColorScheme
import coil3.compose.AsyncImage
import java.util.Locale

/** Ista paleta kao desktop: tamna sala, jantarni akcenat. */
object K {
    val bg = Color(0xFF0D0F14)
    val surface = Color(0xFF171B24)
    val surfaceHi = Color(0xFF222835)
    val border = Color(0xFF2A3140)
    val text = Color(0xFFF1F3F7)
    val dim = Color(0xFFB4BBC8)
    val faint = Color(0xFF7A8293)
    val accent = Color(0xFFF4A940)
    val accentHi = Color(0xFFFFC266)
    val onAccent = Color(0xFF1C1307)
    val ok = Color(0xFF4CC38A)
    val err = Color(0xFFE5655B)
}

val R8 = RoundedCornerShape(8.dp)
val R10 = RoundedCornerShape(10.dp)
val R12 = RoundedCornerShape(12.dp)

@Composable
fun KbTvTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = K.accent, onPrimary = K.onAccent, background = K.bg, onBackground = K.text,
            surface = K.surface, onSurface = K.text, surfaceVariant = K.surfaceHi, onSurfaceVariant = K.dim,
            border = K.border, error = K.err,
        ),
        content = content,
    )
}

/**
 * Osnovni element za daljinski: fokus = blago uvećanje + jantarni okvir + sjenka.
 * clickable reaguje na OK/Enter na daljinskom.
 */
@Composable
fun FocusBox(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    shape: Shape = R10,
    focusedScale: Float = 1.07f,
    borderWidth: Dp = 3.dp,
    onFocus: () -> Unit = {},
    /** dugi pritisak OK na daljinskom (null = nema) */
    onLongClick: (() -> Unit)? = null,
    content: @Composable BoxScope.(focused: Boolean) -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val longFired = remember { booleanArrayOf(false, false) }   // [0] OK je pritisnut, [1] dugi pritisak već okinut
    val long by rememberUpdatedState(onLongClick)
    val click by rememberUpdatedState(onClick)
    // Fokus = SAMO narandžasti okvir (bez uvećanja, sjaja i animacija — korisnik: „to pravi skakanje").
    // Lanac modifikatora je uvijek isti (bez .then(if …)), da se čvor fokusa nikad ne pravi ponovo.
    @Suppress("UNUSED_VARIABLE") val unusedScale = focusedScale
    Box(
        modifier
            .clip(shape)
            .border(borderWidth.coerceAtLeast(1.dp), if (focused && borderWidth > 0.dp) K.accent else Color.Transparent, shape)
            .onFocusChanged { focused = it.isFocused; if (it.isFocused) onFocus() }
            // dugi OK: držanje šalje ponovljene KeyDown događaje (repeatCount > 0) — tada okini onLongClick, a kratki klik tek na KeyUp
            .onPreviewKeyEvent { e ->
                val l = long ?: return@onPreviewKeyEvent false
                val k = e.nativeKeyEvent.keyCode
                if (k != android.view.KeyEvent.KEYCODE_DPAD_CENTER && k != android.view.KeyEvent.KEYCODE_ENTER && k != android.view.KeyEvent.KEYCODE_NUMPAD_ENTER) return@onPreviewKeyEvent false
                when (e.nativeKeyEvent.action) {
                    android.view.KeyEvent.ACTION_DOWN -> {
                        if (e.nativeKeyEvent.repeatCount == 0) { longFired[0] = true; longFired[1] = false }
                        else if (longFired[0] && !longFired[1] && e.nativeKeyEvent.repeatCount >= 2) { longFired[1] = true; l() }
                    }
                    android.view.KeyEvent.ACTION_UP -> {
                        if (longFired[0] && !longFired[1]) click()
                        longFired[0] = false; longFired[1] = false
                    }
                }
                true
            }
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick),
    ) { content(focused) }
}

/** Dugme za TV: neaktivno tamno, u fokusu svijetlo (bijelo/jantar) sa tamnim tekstom. */
@Composable
fun TvButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    primary: Boolean = false,
    onFocus: () -> Unit = {},
    /** samo ikona dok nije u fokusu (štedi mjesto u redu dugmadi) */
    compact: Boolean = false,
    tint: Color? = null,
) {
    FocusBox(onClick, modifier, shape = CircleShape, focusedScale = 1.06f, borderWidth = 0.dp, onFocus = onFocus) { focused ->
        val bg by animateColorAsState(
            when {
                focused && primary -> K.accent
                focused -> K.text
                else -> Color(0x33FFFFFF)
            }, label = "bg"
        )
        val fg = if (focused) K.onAccent else K.text
        val iconOnly = compact && !focused && icon != null
        Row(
            Modifier.background(bg).height(40.dp).padding(horizontal = if (iconOnly) 10.dp else 20.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (icon != null) {
                Icon(icon, null, Modifier.size(20.dp), tint = tint ?: fg)
                if (!iconOnly) Spacer(Modifier.width(8.dp))
            }
            if (!iconOnly) Text(text, color = fg, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
    }
}

@Composable
fun RemoteImage(url: String?, modifier: Modifier = Modifier, contentScale: ContentScale = ContentScale.Crop) {
    if (url == null) return
    AsyncImage(model = url, contentDescription = null, modifier = modifier, contentScale = contentScale)
}

@Composable
fun PosterFallback(title: String, modifier: Modifier = Modifier) {
    val hue = (title.hashCode() and 0x7fffffff) % 360
    Box(
        modifier.background(
            Brush.verticalGradient(listOf(Color.hsl(hue.toFloat(), 0.28f, 0.22f), Color.hsl(((hue + 40) % 360).toFloat(), 0.3f, 0.11f)))
        ),
        contentAlignment = Alignment.Center
    ) {
        Text(
            title, Modifier.padding(10.dp), color = K.text.copy(alpha = 0.85f), fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, maxLines = 4, overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun ProgressBar(fraction: Float, modifier: Modifier = Modifier, height: Dp = 4.dp, track: Color = Color(0x88000000)) {
    Box(modifier.fillMaxWidth().height(height).background(track)) {
        Box(Modifier.fillMaxWidth(fraction.coerceIn(0f, 1f)).fillMaxHeight().background(K.accent))
    }
}

@Composable
fun Chip(text: String, color: Color = K.dim, bg: Color = Color(0x26FFFFFF)) {
    Text(
        text, Modifier.clip(RoundedCornerShape(6.dp)).background(bg).padding(horizontal = 8.dp, vertical = 3.dp),
        color = color, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1
    )
}

/** Tri tačke koje pulsiraju (za učitavanje). */
@Composable
fun Loading(text: String? = null, modifier: Modifier = Modifier) {
    var t by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(320); t++ } }
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            repeat(3) { i ->
                Box(Modifier.size(10.dp).clip(CircleShape).background(if (t % 3 == i) K.accent else K.surfaceHi))
            }
        }
        if (text != null) {
            Spacer(Modifier.height(14.dp))
            Text(text, color = K.dim, fontSize = 15.sp)
        }
    }
}

fun fmtTime(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    val h = s / 3600
    val m = (s % 3600) / 60
    val sec = s % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
}

fun fmtRuntime(min: Int): String = if (min >= 60) "${min / 60} h ${min % 60} min" else "$min min"

fun fmtRating(r: Double): String = String.format(Locale.GERMANY, "%.1f", r)

fun plural(n: Int, one: String, few: String, many: String): String {
    val m10 = n % 10
    val m100 = n % 100
    return "$n " + when {
        m10 == 1 && m100 != 11 -> one
        m10 in 2..4 && m100 !in 12..14 -> few
        else -> many
    }
}

/** Naziv jezika latinicom (hrvatska lokalizacija daje latinična imena). */
fun langName(code: String?): String? {
    if (code.isNullOrBlank() || code == "und") return null
    val n = Locale(code).getDisplayLanguage(Locale("hr"))
    return if (n.isBlank() || n == code) code.uppercase() else n.replaceFirstChar { it.uppercase() }
}
