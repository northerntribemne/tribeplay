package com.kucnibioskop.tv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import com.kucnibioskop.tv.Api
import com.kucnibioskop.tv.DtoCache
import kb.core.CreditDto
import kb.core.PersonDto
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private fun fmtDate(iso: String?): String? {
    if (iso == null || iso.length < 10) return iso
    val p = iso.take(10).split('-')
    return "${p[2].trimStart('0')}. ${p[1].trimStart('0')}. ${p[0]}."
}

/** Glumac / režiser: slika, biografija, šta ima u biblioteci i cijela filmografija. */
@Composable
fun PersonScreen(api: Api, id: Int, nav: Nav) {
    var p by remember { mutableStateOf<PersonDto?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val first = remember { FocusRequester() }
    val prefsFav = com.kucnibioskop.tv.Prefs(androidx.compose.ui.platform.LocalContext.current)

    LaunchedEffect(id) {
        runCatching { api.person(id) }.onSuccess { p = it }.onFailure { error = "Podaci o osobi nisu dostupni" }
    }
    val person = p ?: return Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        if (error == null) Loading("Učitavam…") else Text(error!!, color = K.text, fontSize = 18.sp)
    }
    LaunchedEffect(person.id) { delay(60); runCatching { first.requestFocus() } }
    val scroll = rememberScrollState()

    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF1A1F2C), K.bg)))) {
        Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(top = 44.dp, bottom = 40.dp)) {
            Row(Modifier.padding(horizontal = 56.dp)) {
                Box(
                    Modifier.size(170.dp).clip(CircleShape).background(K.surfaceHi).border(3.dp, K.accent.copy(alpha = 0.6f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        person.name.split(' ').mapNotNull { it.firstOrNull()?.toString() }.take(2).joinToString(""),
                        color = K.faint, fontSize = 40.sp, fontWeight = FontWeight.Bold
                    )
                    RemoteImage(api.url(person.image), Modifier.fillMaxSize())
                }
                Spacer(Modifier.width(36.dp))
                Column(Modifier.weight(1f)) {
                    Text(person.name, color = K.text, fontSize = 36.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(8.dp))
                    val meta = listOfNotNull(
                        person.department,
                        person.birthday?.let { b -> "rođen/a " + fmtDate(b) + (person.deathday?.let { " — umro/la ${fmtDate(it)}" } ?: "") },
                        person.place,
                    )
                    Text(meta.joinToString("   ·   "), color = K.dim, fontSize = 15.sp, maxLines = 2)
                    Spacer(Modifier.height(16.dp))
                    TvButton(
                        if (person.favorite) "U omiljenima" else "Dodaj u omiljene",
                        {
                            scope.launch {
                                api.favorite("p:${person.id}", !person.favorite)
                                prefsFav.setFavPerson(person.id, !person.favorite)
                                p = person.copy(favorite = !person.favorite)
                            }
                        },
                        Modifier.focusRequester(first),
                        // fokus na vrhu (dugme ispod slike) → prikaži cijelo zaglavlje, ne samo dugme
                        onFocus = { scope.launch { scroll.animateScrollTo(0) } },
                        icon = if (person.favorite) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                        tint = if (person.favorite) K.err else null,
                    )
                    Spacer(Modifier.height(16.dp))
                    if (!person.biography.isNullOrBlank()) {
                        Text(person.biography!!, color = K.dim, fontSize = 15.sp, lineHeight = 22.sp, maxLines = 6, overflow = TextOverflow.Ellipsis)
                    }
                }
            }

            if (person.library.isNotEmpty()) {
                Spacer(Modifier.height(30.dp))
                Text("U tvojoj biblioteci", color = K.text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 56.dp))
                LazyRow(contentPadding = PaddingValues(horizontal = 56.dp, vertical = 14.dp), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                    itemsIndexed(person.library, key = { _, c -> c.type + c.id }) { _, c ->
                        PosterCard(api, c, onFocus = {}) {
                            DtoCache.cards["${c.type}:${c.id}"] = c
                            nav.push(if (c.type == "movie") Route.Movie(c.id) else Route.Show(c.id))
                        }
                    }
                }
            }

            if (person.filmography.isNotEmpty()) {
                Spacer(Modifier.height(20.dp))
                Text("Filmografija", color = K.text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 56.dp))
                Text("Jantarna oznaka = imaš u biblioteci", color = K.faint, fontSize = 12.sp, modifier = Modifier.padding(start = 56.dp, top = 2.dp))
                LazyRow(contentPadding = PaddingValues(horizontal = 56.dp, vertical = 14.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    itemsIndexed(person.filmography, key = { _, c -> c.type + c.tmdbId }) { _, c ->
                        CreditCard(c) {
                            val lid = c.libraryId
                            nav.push(when {
                                lid == null -> Route.TmdbInfo(c.type, c.tmdbId, c.title)
                                c.type == "movie" -> Route.Movie(lid)
                                else -> Route.Show(lid)
                            })
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CreditCard(c: CreditDto, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val inLib = c.libraryId != null
    Column(Modifier.width(108.dp).onFocusChanged { focused = it.hasFocus }) {
        FocusBox(onClick, Modifier.fillMaxWidth().aspectRatio(2f / 3f)) {
            Box(Modifier.fillMaxSize().background(K.surface)) {
                PosterFallback(c.title, Modifier.fillMaxSize())
                RemoteImage(c.poster, Modifier.fillMaxSize())
                if (!inLib) Box(Modifier.fillMaxSize().background(Color(0x55000000)))
                if (inLib) Text(
                    "U biblioteci", Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(K.accent).padding(vertical = 3.dp),
                    color = K.onAccent, fontSize = 11.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(c.title, color = if (focused) K.text else K.dim, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(listOfNotNull(c.year?.toString(), c.role).joinToString(" · "), color = K.faint, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
