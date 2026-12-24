package com.kucnibioskop.tv.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import kb.core.CardDto
import kotlinx.coroutines.delay

/** Filter mreže: žanr, decenija (1960 = „prije 1970."), redoslijed, samo omiljeni. */
data class GridFilter(
    val genre: String? = null,
    val decade: Int? = null,
    val sort: String = "az", // az | added | year | rating
    val favOnly: Boolean = false,
) {
    val active: Boolean get() = genre != null || decade != null || favOnly
}

private val SORTS = listOf("az" to "A – Ž", "added" to "Nedavno dodato", "year" to "Godina (novije prvo)", "rating" to "Ocjena")

private fun decadeOf(year: Int?): Int? = year?.let { if (it < 1970) 1960 else it / 10 * 10 }
private fun decadeLabel(d: Int) = if (d <= 1960) "Prije 1970." else "${d}-te"

fun applyFilter(list: List<CardDto>, f: GridFilter): List<CardDto> {
    var l = list.asSequence()
    f.genre?.let { g -> l = l.filter { g in it.genres } }
    f.decade?.let { d -> l = l.filter { decadeOf(it.year) == d } }
    if (f.favOnly) l = l.filter { it.favorite }
    return when (f.sort) {
        "added" -> l.sortedByDescending { it.added }
        "year" -> l.sortedByDescending { it.year ?: 0 }
        "rating" -> l.sortedByDescending { it.rating ?: 0.0 }
        else -> l // server već šalje po nazivu
    }.toList()
}

/** Red „čipova" za filtere (desno u zaglavlju mreže). */
@Composable
fun FilterChips(f: GridFilter, shown: Int, total: Int, onOpen: (String) -> Unit, onFav: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (f.active) Text("$shown od $total", color = K.faint, fontSize = 13.sp, modifier = Modifier.padding(end = 6.dp))
        FilterChip(Icons.Outlined.Category, f.genre ?: "Svi žanrovi", f.genre != null) { onOpen("genre") }
        FilterChip(Icons.Outlined.CalendarMonth, f.decade?.let { decadeLabel(it) } ?: "Sve godine", f.decade != null) { onOpen("decade") }
        FilterChip(Icons.Outlined.SwapVert, SORTS.first { it.first == f.sort }.second, false) { onOpen("sort") }
        FilterChip(if (f.favOnly) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder, "Omiljeni", f.favOnly, onFav)
    }
}

@Composable
private fun FilterChip(icon: ImageVector, label: String, active: Boolean, onClick: () -> Unit) {
    FocusBox(onClick, shape = CircleShape, focusedScale = 1.06f, borderWidth = 0.dp) { focused ->
        Row(
            Modifier.background(
                when {
                    focused -> K.text
                    active -> K.accent.copy(alpha = 0.22f)
                    else -> Color(0xB3171B24)
                }
            ).padding(horizontal = 14.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, null, Modifier.size(16.dp), tint = if (focused) K.onAccent else if (active) K.accent else K.dim)
            Spacer(Modifier.width(7.dp))
            Text(label, color = if (focused) K.onAccent else if (active) K.accentHi else K.dim, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
    }
}

/** Bočni panel sa izborom (žanr / godine / redoslijed). Pravi fokus — strelice i OK. */
@Composable
fun FilterPanel(kind: String, list: List<CardDto>, f: GridFilter, onPick: (GridFilter) -> Unit, onClose: () -> Unit) {
    BackHandler { onClose() }
    data class Opt(val label: String, val count: Int?, val selected: Boolean, val apply: () -> GridFilter)
    val opts: List<Opt> = remember(kind, list, f) {
        when (kind) {
            "genre" -> listOf(Opt("Svi žanrovi", list.size, f.genre == null) { f.copy(genre = null) }) +
                list.flatMap { it.genres }.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }
                    .map { (g, n) -> Opt(g, n, f.genre == g) { f.copy(genre = g) } }
            "decade" -> listOf(Opt("Sve godine", list.size, f.decade == null) { f.copy(decade = null) }) +
                list.mapNotNull { decadeOf(it.year) }.groupingBy { it }.eachCount().entries.sortedByDescending { it.key }
                    .map { (d, n) -> Opt(decadeLabel(d), n, f.decade == d) { f.copy(decade = d) } }
            else -> SORTS.map { (k, l) -> Opt(l, null, f.sort == k) { f.copy(sort = k) } }
        }
    }
    val title = when (kind) { "genre" -> "Žanr"; "decade" -> "Godine"; else -> "Redoslijed" }
    val sel = remember { FocusRequester() }
    val listState = rememberLazyListState()
    val selIndex = opts.indexOfFirst { it.selected }.coerceAtLeast(0)
    LaunchedEffect(kind) {
        listState.scrollToItem((selIndex - 3).coerceAtLeast(0))
        delay(60); runCatching { sel.requestFocus() }
    }
    Box(Modifier.fillMaxSize().background(Color(0x99000000)), contentAlignment = Alignment.CenterEnd) {
        Column(Modifier.fillMaxHeight().width(360.dp).background(Color(0xF7171B24)).padding(top = 36.dp, bottom = 24.dp)) {
            Text(title, color = K.text, fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 28.dp))
            Spacer(Modifier.height(14.dp))
            LazyColumn(state = listState, contentPadding = PaddingValues(horizontal = 20.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                itemsIndexed(opts) { i, o ->
                    FocusBox(
                        { onPick(o.apply()) },
                        Modifier.fillMaxWidth().then(if (i == selIndex) Modifier.focusRequester(sel) else Modifier),
                        shape = R10, focusedScale = 1.02f, borderWidth = 0.dp,
                    ) { focused ->
                        Row(
                            Modifier.fillMaxWidth().background(if (focused) K.text else Color.Transparent).padding(horizontal = 14.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(Modifier.width(26.dp)) {
                                if (o.selected) Icon(Icons.Outlined.Check, null, Modifier.size(18.dp), tint = if (focused) K.onAccent else K.accent)
                            }
                            Text(o.label, Modifier.weight(1f), color = if (focused) K.onAccent else K.text, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            o.count?.let { Text("$it", color = if (focused) K.onAccent.copy(alpha = 0.7f) else K.faint, fontSize = 14.sp) }
                        }
                    }
                }
            }
        }
    }
}
