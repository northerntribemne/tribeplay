package com.kucnibioskop.tv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Search
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import com.kucnibioskop.tv.Api
import com.kucnibioskop.tv.DtoCache
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** „Ispravi prepoznavanje": ukucaj naslov (i godinu), izaberi tačan rezultat sa TMDB-a. */
@Composable
fun FixScreen(api: Api, r: Route.Fix, nav: Nav) {
    val scope = rememberCoroutineScope()
    var q by remember { mutableStateOf(r.title) }
    var year by remember { mutableStateOf(r.year?.toString() ?: "") }
    var results by remember { mutableStateOf<List<Api.FixHit>?>(null) }
    var loading by remember { mutableStateOf(false) }
    var applying by remember { mutableStateOf<Int?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val firstResult = remember { FocusRequester() }
    val field = remember { FocusRequester() }

    fun search() {
        if (q.isBlank()) return
        loading = true; error = null
        scope.launch {
            runCatching { api.fixSearch(r.type, q.trim(), year.trim().toIntOrNull()) }
                .onSuccess { results = it; if (it.isEmpty()) error = "Nema rezultata — probaj drugi naziv ili bez godine" }
                .onFailure {
                    error = if (it.message?.contains("404") == true)
                        "Ovaj server još nema ispravku prepoznavanja — ažuriraj Tribe Play server na njemu."
                    else it.message ?: "Pretraga nije uspjela"
                }
            loading = false
            if (!results.isNullOrEmpty()) { delay(80); runCatching { firstResult.requestFocus() } }
        }
    }

    fun apply(h: Api.FixHit) {
        if (applying != null) return
        applying = h.id; error = null
        scope.launch {
            val e = api.fixApply(r.type, r.id, h.id)
            applying = null
            if (e == null) {
                if (r.type == "movie") DtoCache.movies.remove(r.id) else DtoCache.shows.remove(r.id)
                DtoCache.cards.remove("${r.type}:${r.id}")
                DtoCache.changed.intValue++
                nav.pop()
            } else error = e
        }
    }

    LaunchedEffect(Unit) { search(); delay(120); if (results.isNullOrEmpty()) runCatching { field.requestFocus() } }

    Column(Modifier.fillMaxSize().background(K.bg).padding(start = 56.dp, end = 56.dp, top = 40.dp)) {
        Text(if (r.type == "movie") "Ispravi film" else "Ispravi seriju", color = K.text, fontSize = 30.sp, fontWeight = FontWeight.Bold)
        Text(r.file ?: r.title, color = K.faint, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(18.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Field(q, { q = it }, "Naslov", Modifier.width(520.dp).focusRequester(field), KeyboardType.Text) { search() }
            Spacer(Modifier.width(12.dp))
            Field(year, { v -> year = v.filter { it.isDigit() }.take(4) }, "Godina", Modifier.width(140.dp), KeyboardType.Number) { search() }
            Spacer(Modifier.width(12.dp))
            TvButton(if (loading) "Tražim…" else "Traži", { search() }, icon = Icons.Outlined.Search, primary = true)
        }
        error?.let { Text(it, color = K.err, fontSize = 15.sp, modifier = Modifier.padding(top = 12.dp)) }
        Spacer(Modifier.height(16.dp))
        val list = results.orEmpty()
        LazyColumn(contentPadding = PaddingValues(bottom = 40.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            itemsIndexed(list, key = { _, h -> h.id }) { i, h ->
                var focused by remember { mutableStateOf(false) }
                FocusBox({ apply(h) }, Modifier.fillMaxWidth(0.85f).then(if (i == 0) Modifier.focusRequester(firstResult) else Modifier)
                    .onFocusChanged { focused = it.hasFocus }) {
                    Row(Modifier.fillMaxWidth().background(if (focused) K.surfaceHi else K.surface).padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.width(62.dp).height(93.dp).clip(RoundedCornerShape(6.dp)).background(K.surfaceHi)) {
                            PosterFallback(h.title, Modifier.fillMaxSize())
                            RemoteImage(h.poster, Modifier.fillMaxSize())
                        }
                        Spacer(Modifier.width(16.dp))
                        Column(Modifier.weight(1f)) {
                            Text(h.title + (h.year?.let { "  ($it)" } ?: ""), color = K.text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (h.originalTitle != null && h.originalTitle != h.title)
                                Text(h.originalTitle, color = K.faint, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Spacer(Modifier.height(4.dp))
                            Text(h.overview ?: "", color = K.dim, fontSize = 13.sp, lineHeight = 18.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                        if (applying == h.id) { Spacer(Modifier.width(12.dp)); Loading() }
                    }
                }
            }
        }
    }
}

@Composable
private fun Field(value: String, onChange: (String) -> Unit, hint: String, modifier: Modifier, type: KeyboardType, onGo: () -> Unit) {
    var f by remember { mutableStateOf(false) }
    BasicTextField(
        value = value, onValueChange = onChange, singleLine = true,
        textStyle = TextStyle(color = K.text, fontSize = 20.sp),
        cursorBrush = SolidColor(K.accent),
        keyboardOptions = KeyboardOptions(keyboardType = type, imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { onGo() }),
        modifier = modifier.onFocusChanged { f = it.isFocused },
        decorationBox = { inner ->
            Box(
                Modifier.fillMaxWidth().clip(CircleShape).background(K.surface)
                    .border(2.dp, if (f) K.accent else K.border, CircleShape).padding(horizontal = 18.dp, vertical = 11.dp)
            ) {
                if (value.isEmpty()) Text(hint, color = K.faint, fontSize = 20.sp)
                inner()
            }
        }
    )
}
