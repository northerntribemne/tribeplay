package kb.desktop.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

val R6 = RoundedCornerShape(6.dp)
val R8 = RoundedCornerShape(8.dp)
val R10 = RoundedCornerShape(10.dp)
val R14 = RoundedCornerShape(14.dp)

fun Modifier.hand() = pointerHoverIcon(PointerIcon.Hand)

/** Kartica-površina sa tankim okvirom. */
@Composable
fun Panel(modifier: Modifier = Modifier, padding: Dp = 20.dp, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.clip(R14).background(C.surface).border(1.dp, C.border, R14).padding(padding),
        content = content
    )
}

enum class BtnKind { PRIMARY, SECONDARY, GHOST, DANGER }

@Composable
fun Btn(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    kind: BtnKind = BtnKind.SECONDARY,
    enabled: Boolean = true,
    busy: Boolean = false,
) {
    val src = remember { MutableInteractionSource() }
    val hover by src.collectIsHoveredAsState()
    val (bg, fg, bd) = when (kind) {
        BtnKind.PRIMARY -> Triple(if (hover) C.accentHi else C.accent, C.onAccent, Color.Transparent)
        BtnKind.SECONDARY -> Triple(if (hover) C.surfaceTop else C.surfaceHi, C.text, C.borderHi)
        BtnKind.GHOST -> Triple(if (hover) C.surfaceHi else Color.Transparent, C.dim, Color.Transparent)
        BtnKind.DANGER -> Triple(if (hover) C.errSoft else Color.Transparent, C.err, C.err.copy(alpha = 0.4f))
    }
    val bgA by animateColorAsState(bg)
    Row(
        modifier
            .height(36.dp)
            .clip(R8)
            .background(if (enabled) bgA else C.surfaceHi)
            .border(1.dp, if (enabled) bd else C.border, R8)
            .hoverable(src)
            .clickable(interactionSource = src, indication = null, enabled = enabled && !busy, onClick = onClick)
            .hand()
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        val c = if (enabled) fg else C.faint
        if (busy) {
            CircularProgressIndicator(Modifier.size(15.dp), color = c, strokeWidth = 2.dp)
            Spacer(Modifier.width(8.dp))
        } else if (icon != null) {
            Icon(icon, null, Modifier.size(17.dp), tint = c)
            Spacer(Modifier.width(8.dp))
        }
        Text(text, color = c, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

@Composable
fun IconBtn(icon: ImageVector, onClick: () -> Unit, modifier: Modifier = Modifier, tint: Color = C.dim, size: Dp = 34.dp, bg: Color = Color.Transparent) {
    val src = remember { MutableInteractionSource() }
    val hover by src.collectIsHoveredAsState()
    Box(
        modifier.size(size).clip(CircleShape).background(if (hover) C.surfaceTop else bg)
            .hoverable(src).clickable(interactionSource = src, indication = null, onClick = onClick).hand(),
        contentAlignment = Alignment.Center
    ) { Icon(icon, null, Modifier.size(size * 0.53f), tint = if (hover) C.text else tint) }
}

@Composable
fun Field(
    value: String,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    leading: ImageVector? = null,
    trailing: (@Composable () -> Unit)? = null,
    mono: Boolean = false,
    visual: VisualTransformation = VisualTransformation.None,
    onEnter: (() -> Unit)? = null,
) {
    var focused by remember { mutableStateOf(false) }
    BasicTextField(
        value = value,
        onValueChange = onChange,
        singleLine = true,
        visualTransformation = visual,
        textStyle = TextStyle(color = C.text, fontSize = 13.sp, fontFamily = if (mono) androidx.compose.ui.text.font.FontFamily.Monospace else null),
        cursorBrush = SolidColor(C.accent),
        modifier = modifier
            .onFocusChangedCompat { focused = it }
            .onEnterKey(onEnter),
        decorationBox = { inner ->
            Row(
                Modifier.height(38.dp).clip(R8).background(C.bg)
                    .border(1.dp, if (focused) C.accent.copy(alpha = 0.7f) else C.borderHi, R8)
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (leading != null) {
                    Icon(leading, null, Modifier.size(17.dp), tint = C.faint)
                    Spacer(Modifier.width(8.dp))
                }
                Box(Modifier.weight(1f)) {
                    if (value.isEmpty()) Text(placeholder, color = C.faint, fontSize = 13.sp, maxLines = 1)
                    inner()
                }
                trailing?.invoke()
            }
        }
    )
}

@Composable
fun <T> Segmented(options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit, modifier: Modifier = Modifier) {
    Row(modifier.clip(R8).background(C.bg).border(1.dp, C.borderHi, R8).padding(3.dp)) {
        options.forEach { (v, label) ->
            val sel = v == selected
            val bg by animateColorAsState(if (sel) C.surfaceTop else Color.Transparent)
            Box(
                Modifier.clip(R6).background(bg).clickable { onSelect(v) }.hand().padding(horizontal = 14.dp, vertical = 7.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(label, fontSize = 13.sp, fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal, color = if (sel) C.text else C.dim)
            }
        }
    }
}

@Composable
fun Switch(checked: Boolean, onChange: (Boolean) -> Unit) {
    val track by animateColorAsState(if (checked) C.accent else C.surfaceTop)
    Box(
        Modifier.size(40.dp, 22.dp).clip(CircleShape).background(track).clickable { onChange(!checked) }.hand().padding(3.dp),
        contentAlignment = if (checked) Alignment.CenterEnd else Alignment.CenterStart
    ) { Box(Modifier.size(16.dp).clip(CircleShape).background(if (checked) C.onAccent else C.dim)) }
}

@Composable
fun Tag(text: String, color: Color = C.dim, bg: Color = C.surfaceHi, icon: ImageVector? = null) {
    Row(
        Modifier.clip(R6).background(bg).padding(horizontal = 8.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (icon != null) {
            Icon(icon, null, Modifier.size(13.dp), tint = color); Spacer(Modifier.width(4.dp))
        }
        Text(text, color = color, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}

@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(text.uppercase(), modifier, style = androidx.compose.material3.MaterialTheme.typography.labelSmall)
}

@Composable
fun Dot(color: Color, size: Dp = 8.dp) = Box(Modifier.size(size).clip(CircleShape).background(color))

/** Zamjena za plakat kad slike nema: tonirani gradijent sa naslovom. */
@Composable
fun PosterPlaceholder(title: String, modifier: Modifier = Modifier, small: Boolean = false) {
    val hue = (title.hashCode() and 0x7fffffff) % 360
    val top = Color.hsl(hue.toFloat(), 0.28f, 0.22f)
    val bottom = Color.hsl(((hue + 40) % 360).toFloat(), 0.30f, 0.11f)
    Box(modifier.background(Brush.verticalGradient(listOf(top, bottom))), contentAlignment = Alignment.Center) {
        Text(
            title,
            Modifier.padding(if (small) 6.dp else 14.dp),
            color = C.text.copy(alpha = 0.85f),
            fontSize = if (small) 10.sp else 15.sp,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
            lineHeight = if (small) 12.sp else 19.sp,
            maxLines = 4,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun ProgressLine(fraction: Float, modifier: Modifier = Modifier, height: Dp = 4.dp) {
    Box(modifier.fillMaxWidth().height(height).background(Color(0x99000000))) {
        Box(Modifier.fillMaxWidth(fraction.coerceIn(0f, 1f)).fillMaxHeight().background(C.accent))
    }
}
