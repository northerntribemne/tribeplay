package com.kucnibioskop.tv.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.kucnibioskop.tv.Api
import com.kucnibioskop.tv.Prefs

sealed interface Route {
    data object Connect : Route
    data object Main : Route
    data class Movie(val id: Long) : Route
    data class Show(val id: Long) : Route
    data class Play(val kind: String, val id: Long, val fromStart: Boolean = false) : Route
    data class Person(val id: Int) : Route
    /** Naslov iz filmografije koji nije u biblioteci (TMDB detalji). */
    data class TmdbInfo(val type: String, val id: Int, val title: String) : Route
    data class Fix(val type: String, val id: Long, val title: String, val year: Int?, val file: String?) : Route
}

class Nav(start: Route) {
    val stack = mutableStateListOf(start)
    val top: Route get() = stack.last()
    fun push(r: Route) { stack.add(r) }
    fun pop() { if (stack.size > 1) stack.removeAt(stack.lastIndex) }
    fun replaceTop(r: Route) { stack[stack.lastIndex] = r }
    fun reset(r: Route) { stack.clear(); stack.add(r) }
}

/** Korijen aplikacije: veza sa serverom + jednostavan stek ekrana. */
@Composable
fun AppRoot(prefs: Prefs) {
    KbTvTheme {
        var api by remember { mutableStateOf(prefs.serverUrl?.let { Api(it) }) }
        val nav = remember { Nav(if (api == null) Route.Connect else Route.Main) }
        val main = remember { MainState() }

        BackHandler(enabled = nav.stack.size > 1) { nav.pop() }

        // Android TV podrazumijevano drži fokusiranu karticu na ~30 % ekrana → red/lista se pomjera pri SVAKOM koraku.
        // U cijeloj aplikaciji: pomjeri samo kad element izađe iz vidnog polja, i to tačno do ivice.
        MinimalScroll(40.dp) {
        Box(Modifier.fillMaxSize().background(K.bg)) {
            val a = api
            when (val r = nav.top) {
                Route.Connect -> ConnectScreen(
                    prefs = prefs,
                    canGoBack = nav.stack.size > 1,
                    onConnected = { url, name ->
                        prefs.serverUrl = url
                        prefs.serverName = name
                        api = Api(url)
                        main.reset()
                        nav.reset(Route.Main)
                    },
                )
                Route.Main -> if (a != null) MainScreen(a, nav, main, prefs, onServerMoved = { url ->
                    prefs.serverUrl = url; api = Api(url)
                }) else LaunchedEffect(Unit) { nav.reset(Route.Connect) }
                is Route.Movie -> if (a != null) MovieScreen(a, r.id, nav)
                is Route.Show -> if (a != null) ShowScreen(a, r.id, nav)
                is Route.Play -> if (a != null) key(r) { PlayerScreen(a, r, nav, prefs) }
                is Route.Person -> if (a != null) key(r) { PersonScreen(a, r.id, nav) }
                is Route.TmdbInfo -> if (a != null) key(r) { TmdbInfoScreen(a, r, nav) }
                is Route.Fix -> if (a != null) key(r) { FixScreen(a, r, nav) }
            }
        }
        }
    }
}

/** Pomjeri listu samo kad element izađe iz vidnog polja (sa [pad] razmaka od ivice); inače ništa. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun MinimalScroll(pad: androidx.compose.ui.unit.Dp, content: @Composable () -> Unit) {
    val padPx = with(androidx.compose.ui.platform.LocalDensity.current) { pad.toPx() }
    val spec = remember(padPx) {
        object : androidx.compose.foundation.gestures.BringIntoViewSpec {
            override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
                val p = minOf(padPx, (containerSize - size).coerceAtLeast(0f) / 2f)
                return when {
                    offset < p -> offset - p                                   // izašao lijevo/gore
                    offset + size > containerSize - p -> offset + size - (containerSize - p) // izašao desno/dolje
                    else -> 0f                                                  // vidljiv → miruj
                }
            }
        }
    }
    CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides spec, content = content)
}
