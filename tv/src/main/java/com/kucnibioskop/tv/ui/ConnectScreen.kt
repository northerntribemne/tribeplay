package com.kucnibioskop.tv.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import com.kucnibioskop.tv.Api
import com.kucnibioskop.tv.Discovery
import com.kucnibioskop.tv.Prefs
import com.kucnibioskop.tv.R
import kotlinx.coroutines.launch

/** Pronalaženje servera na mreži (automatski) ili ručni unos adrese. */
@Composable
fun ConnectScreen(prefs: Prefs, canGoBack: Boolean, onConnected: (url: String, name: String) -> Unit) {
    val scope = rememberCoroutineScope()
    var searching by remember { mutableStateOf(true) }
    var found by remember { mutableStateOf<List<Discovery.Found>>(emptyList()) }
    var manual by remember { mutableStateOf(false) }
    var address by remember { mutableStateOf(prefs.serverUrl?.removePrefix("http://") ?: "") }
    var error by remember { mutableStateOf<String?>(null) }
    var connecting by remember { mutableStateOf(false) }
    val firstFocus = remember { FocusRequester() }
    val fieldFocus = remember { FocusRequester() }

    fun connect(url: String) {
        connecting = true; error = null
        scope.launch {
            val r = runCatching { Api(url).info() }
            connecting = false
            r.onSuccess { onConnected(url, it.name) }
                .onFailure { error = "Server na $url ne odgovara. Da li je upaljen na računaru?" }
        }
    }

    fun search() {
        searching = true; error = null
        scope.launch {
            found = Discovery.scan()
            searching = false
            // prvo pokretanje: tačno jedan server → poveži se odmah
            if (found.size == 1 && prefs.serverUrl == null) connect(found[0].url)
        }
    }

    LaunchedEffect(Unit) { search() }
    LaunchedEffect(searching, found, manual) {
        if (!searching) runCatching { (if (manual) fieldFocus else firstFocus).requestFocus() }
    }

    Box(
        Modifier.fillMaxSize().background(Brush.radialGradient(listOf(Color(0xFF1E2333), K.bg), radius = 1400f)),
        contentAlignment = Alignment.Center
    ) {
        Column(Modifier.width(520.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            if (found.size <= 3) {
                Image(painterResource(R.mipmap.ic_launcher), null, Modifier.size(72.dp))
                Spacer(Modifier.height(16.dp))
            }
            Text("Tribe Play", color = K.text, fontSize = 30.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            Text(
                when {
                    connecting -> "Povezujem se…"
                    searching -> "Tražim server na kućnoj mreži…"
                    found.isEmpty() -> "Server nije pronađen"
                    else -> "Izaberi server"
                },
                color = K.dim, fontSize = 16.sp
            )
            Spacer(Modifier.height(if (found.size <= 3) 28.dp else 16.dp))

            if (searching || connecting) {
                Loading()
            } else {
                // lista se skroluje kad je servera više (pomjeranjem daljinskim gore/dolje); ispod nje ostaju dugmad
                LazyColumn(
                    Modifier.fillMaxWidth().heightIn(max = 300.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    itemsIndexed(found, key = { _, f -> f.url }) { i, f ->
                        FocusBox(
                            { connect(f.url) },
                            Modifier.fillMaxWidth().then(if (i == 0) Modifier.focusRequester(firstFocus) else Modifier),
                            shape = R12, focusedScale = 1.0f
                        ) { focused ->
                            Row(
                                Modifier.fillMaxWidth().background(if (focused) K.surfaceHi else K.surface).padding(18.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Outlined.Dns, null, Modifier.size(28.dp), tint = K.accent)
                                Spacer(Modifier.width(16.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(f.name, color = K.text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                                    Text(f.url.removePrefix("http://"), color = K.faint, fontSize = 13.sp)
                                }
                                Icon(Icons.Outlined.ChevronRight, null, Modifier.size(24.dp), tint = if (focused) K.accent else K.faint)
                            }
                        }
                    }
                }
                if (found.size > 4) Text("${found.size} servera — pomjeraj gore/dolje za ostale",
                    color = K.faint, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))
                Spacer(Modifier.height(10.dp))
                if (found.isEmpty() && !manual) {
                    Text(
                        "Provjeri da je Tribe Play upaljen na računaru i da su računar i TV na istoj mreži.",
                        color = K.faint, fontSize = 14.sp, modifier = Modifier.padding(bottom = 18.dp)
                    )
                }
                if (manual) {
                    var ff by remember { mutableStateOf(false) }
                    BasicTextField(
                        value = address,
                        onValueChange = { address = it.trim() },
                        singleLine = true,
                        textStyle = TextStyle(color = K.text, fontSize = 18.sp),
                        cursorBrush = SolidColor(K.accent),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                        keyboardActions = KeyboardActions(onGo = { connect(normalize(address)) }),
                        modifier = Modifier.fillMaxWidth().focusRequester(fieldFocus).onFocusChanged { ff = it.isFocused },
                        decorationBox = { inner ->
                            Box(
                                Modifier.fillMaxWidth().clip(R10).background(K.surface)
                                    .border(2.dp, if (ff) K.accent else K.border, R10).padding(16.dp)
                            ) {
                                if (address.isEmpty()) Text("npr. 192.168.1.100:8696", color = K.faint, fontSize = 18.sp)
                                inner()
                            }
                        }
                    )
                    Spacer(Modifier.height(14.dp))
                }
                error?.let {
                    Text(it, color = K.err, fontSize = 14.sp, modifier = Modifier.padding(bottom = 14.dp))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (manual) {
                        TvButton("Poveži", { connect(normalize(address)) }, icon = Icons.Outlined.Link, primary = true)
                    } else {
                        TvButton(
                            "Traži ponovo", { search() }, icon = Icons.Outlined.Refresh,
                            modifier = if (found.isEmpty()) Modifier.focusRequester(firstFocus) else Modifier
                        )
                        TvButton("Unesi adresu", { manual = true }, icon = Icons.Outlined.Keyboard)
                    }
                }
            }
        }
    }
}

private fun normalize(a: String): String {
    var s = a.trim().removePrefix("http://").removeSuffix("/")
    if (!s.contains(':')) s += ":8696"
    return "http://$s"
}
