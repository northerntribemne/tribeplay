package kb.desktop.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kb.core.Peer
import kb.core.Transfer
import kb.core.plural
import kb.desktop.AppState
import kb.desktop.Fmt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * „Pregled i brisanje": naslovi na ovom računaru ILI na drugom Tribe Play serveru (telefon, tablet) — veličina, IMDb ocjena,
 * filter „IMDb ispod 5" (šta odmah brisati) i brisanje (pojedinačno ili označeno).
 * Na drugom serveru brisanje mora biti dozvoljeno tamo („Upravljanje sa drugih uređaja").
 */
private const val LOW = 5.0

private enum class Kind(val label: String) { ALL("Sve"), MOVIES("Filmovi"), SHOWS("Serije") }
private enum class Order(val label: String) { IMDB("IMDb ocjena"), SIZE("Veličina"), TITLE("Naziv") }

@Composable
fun CleanupScreen(s: AppState) {
    val scope = rememberCoroutineScope()
    var source by remember { mutableStateOf<Peer?>(null) }        // null = ovaj računar
    var items by remember { mutableStateOf<List<Transfer.LibItem>?>(null) }
    var allowDelete by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    val ratings = remember { mutableStateMapOf<String, Double?>() }
    var kind by remember { mutableStateOf(Kind.ALL) }
    var lowOnly by remember { mutableStateOf(false) }
    var order by remember { mutableStateOf(Order.IMDB) }
    val picked = remember { mutableStateListOf<String>() }
    var confirm by remember { mutableStateOf<List<Transfer.LibItem>?>(null) }
    var busy by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableIntStateOf(0) }

    LaunchedEffect(Unit) { s.sender.findPeers() }
    // učitaj spisak (ovaj računar ili drugi server), pa dopuni IMDb ocjene koje ovaj računar još nema
    LaunchedEffect(source, reload) {
        items = null; error = null; picked.clear()
        val src = source
        val res = withContext(Dispatchers.IO) {
            if (src == null) true to s.core.transfer.libraryList() else s.core.transfer.peerLibrary(src)
        }
        if (res == null) { error = "${src?.name ?: "Server"} ne odgovara (${src?.ip}). Je li upaljen i na mreži?"; items = emptyList(); return@LaunchedEffect }
        allowDelete = res.first
        items = res.second
        res.second.forEach { i -> i.tmdbId?.let { ratings[i.type + ":" + it] = s.core.imdb.of(i.type, it) } }
        val missing = res.second.filter { i -> i.tmdbId != null && ratings[i.type + ":" + i.tmdbId] == null }.take(150)
        for (i in missing) {
            val r = withContext(Dispatchers.IO) { runCatching { s.core.imdb.ensure(i.type, i.tmdbId!!) }.getOrNull() }
            if (r != null) ratings[i.type + ":" + i.tmdbId] = r
        }
    }

    fun rating(i: Transfer.LibItem): Double? = i.tmdbId?.let { ratings[i.type + ":" + it] }
    fun key(i: Transfer.LibItem) = i.type + i.id
    // sa drugog servera se označava i za kopiranje (i kad brisanje nije dozvoljeno)
    val canPick = allowDelete || source != null

    /** Kopiraj izabrane naslove sa drugog servera u folder na ovom računaru (zadržava folder filma/serije). */
    fun copyFromPeer(list: List<Transfer.LibItem>) {
        val src = source ?: return
        val ch = javax.swing.JFileChooser(s.core.repo.setting("copy_from_dir")?.let { java.io.File(it) }).apply {
            fileSelectionMode = javax.swing.JFileChooser.DIRECTORIES_ONLY
            dialogTitle = "Kopiraj sa ${src.name} u folder"
        }
        if (ch.showDialog(null, "Kopiraj ovdje") != javax.swing.JFileChooser.APPROVE_OPTION) return
        val dir = ch.selectedFile
        s.core.repo.setSetting("copy_from_dir", dir.absolutePath)
        scope.launch {
            var bad = 0
            for (i in list) {
                val files = withContext(Dispatchers.IO) { s.core.transfer.peerFiles(src, i.type, i.id) }
                if (files.isNullOrEmpty()) { bad++; continue }
                s.sender.enqueueDownload(i.title + (i.year?.let { " ($it)" } ?: ""), src, i.type, i.id, files, dir)
            }
            picked.clear()
            s.say(if (bad == 0) "Kopiram " + plural(list.size, "naslov", "naslova", "naslova") + " sa ${src.name} u ${dir.path}"
                else if (bad == list.size) "${src.name} ne daje fajlove — ažuriraj Tribe Play server na tom uređaju"
                else "Kopiram ${list.size - bad}, za $bad ${src.name} nije dao fajlove")
        }
    }

    val all = items.orEmpty()
    val shown = all.filter {
        (kind == Kind.ALL || (kind == Kind.MOVIES && it.type == "movie") || (kind == Kind.SHOWS && it.type == "show")) &&
            (!lowOnly || (rating(it)?.let { r -> r < LOW } == true))
    }.let { l ->
        when (order) {
            Order.IMDB -> l.sortedWith(compareBy<Transfer.LibItem> { rating(it) ?: 99.0 }.thenBy { it.title.lowercase() })
            Order.SIZE -> l.sortedByDescending { it.size }
            Order.TITLE -> l.sortedBy { it.title.lowercase() }
        }
    }
    val lowAll = all.filter { rating(it)?.let { r -> r < LOW } == true }

    Column(Modifier.fillMaxSize().padding(horizontal = 32.dp, vertical = 26.dp)) {
        Text("Pregled i brisanje", fontSize = 24.sp, fontWeight = FontWeight.Bold, color = C.text)
        Spacer(Modifier.height(4.dp))
        Text("Filmovi i serije na ovom računaru i na drugim Tribe Play serverima — sa IMDb ocjenom, da odmah vidiš šta ne vrijedi čuvati.",
            fontSize = 13.sp, color = C.dim)
        Spacer(Modifier.height(18.dp))

        // izvor
        Row(verticalAlignment = Alignment.CenterVertically) {
            Pill("Ovaj računar", source == null) { source = null }
            s.sender.peers.forEach { p -> Spacer(Modifier.width(8.dp)); Pill("${p.name} · ${p.ip}", source?.ip == p.ip) { source = p } }
            Spacer(Modifier.width(10.dp))
            if (s.sender.searching) CircularProgressIndicator(Modifier.size(14.dp), color = C.accent, strokeWidth = 2.dp)
            else Text("Traži servere", Modifier.clickable { s.sender.findPeers() }.hand(), fontSize = 12.sp, color = C.accent)
        }
        Spacer(Modifier.height(12.dp))
        // filteri
        Row(verticalAlignment = Alignment.CenterVertically) {
            Kind.entries.forEach { k -> Pill(k.label, kind == k) { kind = k }; Spacer(Modifier.width(6.dp)) }
            Spacer(Modifier.width(10.dp))
            Pill("IMDb ispod 5" + if (lowAll.isNotEmpty()) " (${lowAll.size})" else "", lowOnly, danger = true) { lowOnly = !lowOnly }
            Spacer(Modifier.weight(1f))
            Text("Poredaj:", fontSize = 12.sp, color = C.faint); Spacer(Modifier.width(6.dp))
            Order.entries.forEach { o -> Text(o.label, Modifier.clickable { order = o }.hand().padding(horizontal = 6.dp), fontSize = 12.sp,
                color = if (order == o) C.accent else C.dim, fontWeight = if (order == o) FontWeight.SemiBold else FontWeight.Normal) }
        }
        Spacer(Modifier.height(12.dp))

        // zbir + masovno brisanje
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(plural(shown.size, "naslov", "naslova", "naslova") + " · " + Fmt.size(shown.sumOf { it.size }) +
                (if (lowOnly && shown.isNotEmpty()) " — toliko se oslobađa ako ih obrišeš" else ""),
                Modifier.weight(1f), fontSize = 13.sp, color = C.dim)
            if (shown.isNotEmpty() && canPick) {
                val allPicked = shown.all { key(it) in picked }
                Text(if (allPicked) "Poništi izbor" else "Označi sve prikazane", Modifier.clickable {
                    if (allPicked) picked.removeAll(shown.map(::key)) else shown.map(::key).forEach { if (it !in picked) picked += it }
                }.hand().padding(horizontal = 10.dp), fontSize = 12.sp, color = C.accent)
            }
            if (picked.isNotEmpty() && source != null) {
                Btn("Kopiraj na računar (${picked.size})", { copyFromPeer(all.filter { key(it) in picked }) }, icon = Icons.Outlined.Download)
                Spacer(Modifier.width(8.dp))
            }
            if (picked.isNotEmpty() && allowDelete) Btn("Obriši označeno (${picked.size})", { confirm = all.filter { key(it) in picked } }, icon = Icons.Outlined.DeleteOutline, kind = BtnKind.DANGER)
        }
        if (source != null && !allowDelete && items != null && error == null) {
            Spacer(Modifier.height(10.dp))
            Panel(padding = 14.dp) {
                Text("${source?.name} ne dozvoljava brisanje sa drugih uređaja. Na njemu, u aplikaciji Tribe Play server, uključi „Upravljanje sa drugih uređaja”, pa osvježi.",
                    fontSize = 12.sp, color = C.warn, lineHeight = 17.sp)
                Spacer(Modifier.height(8.dp))
                Text("Osvježi", Modifier.clickable { reload++ }.hand(), fontSize = 12.sp, color = C.accent)
            }
        }
        Spacer(Modifier.height(10.dp))

        Box(Modifier.weight(1f).fillMaxWidth().clip(R14).background(C.surface).border(1.dp, C.border, R14)) {
            when {
                items == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = C.accent) }
                error != null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(error!!, fontSize = 14.sp, color = C.dim); Spacer(Modifier.height(10.dp))
                        Btn("Pokušaj ponovo", { reload++ }, icon = Icons.Outlined.Refresh)
                    }
                }
                shown.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(if (lowOnly) "Nema naslova sa IMDb ocjenom ispod 5" else "Nema naslova", fontSize = 14.sp, color = C.faint)
                }
                else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 6.dp)) {
                    items(shown, key = { key(it) }) { i ->
                        val r = rating(i)
                        val on = key(i) in picked
                        Row(Modifier.fillMaxWidth().background(if (on) (if (source != null) C.surfaceHi else C.errSoft) else Color.Transparent).padding(horizontal = 14.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            if (canPick) Checkbox(on, { if (on) picked.remove(key(i)) else picked += key(i) },
                                colors = CheckboxDefaults.colors(checkedColor = if (source != null) C.accent else C.err, uncheckedColor = C.faint))
                            Icon(if (i.type == "movie") Icons.Outlined.Movie else Icons.Outlined.Tv, null, Modifier.size(18.dp), tint = C.faint)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(i.title + (i.year?.let { " ($it)" } ?: ""), fontSize = 14.sp, color = C.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text((if (i.type == "show") "Serija · " + plural(i.count, "epizoda", "epizode", "epizoda") else "Film") + " · " + Fmt.size(i.size),
                                    fontSize = 12.sp, color = C.faint)
                            }
                            Box(Modifier.width(90.dp), contentAlignment = Alignment.CenterEnd) {
                                if (r != null) Text("IMDb " + "%.1f".format(r).replace('.', ','), Modifier.clip(R8)
                                    .background(if (r < LOW) C.errSoft else C.surfaceHi).padding(horizontal = 8.dp, vertical = 3.dp),
                                    fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = if (r < LOW) C.err else if (r >= 7) C.ok else C.dim)
                                else Text("IMDb —", fontSize = 12.sp, color = C.faint)
                            }
                            Spacer(Modifier.width(8.dp))
                            if (source != null) IconBtn(Icons.Outlined.Download, { copyFromPeer(listOf(i)) })
                            if (allowDelete) IconBtn(Icons.Outlined.DeleteOutline, { confirm = listOf(i) }, tint = C.err)
                        }
                    }
                }
            }
        }
    }

    confirm?.let { list ->
        Box(Modifier.fillMaxSize().background(C.scrim).clickable(remember { MutableInteractionSource() }, null) { confirm = null }, contentAlignment = Alignment.Center) {
            Column(Modifier.width(520.dp).clip(R14).background(C.surface).border(1.dp, C.borderHi, R14)
                .clickable(remember { MutableInteractionSource() }, null) {}.padding(24.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(40.dp).clip(CircleShape).background(C.errSoft), contentAlignment = Alignment.Center) {
                        Icon(Icons.Outlined.DeleteOutline, null, Modifier.size(22.dp), tint = C.err)
                    }
                    Spacer(Modifier.width(14.dp))
                    Text("Obrisati " + plural(list.size, "naslov", "naslova", "naslova") + (source?.let { " sa ${it.name}" } ?: "") + "?",
                        fontSize = 18.sp, fontWeight = FontWeight.Bold, color = C.text)
                }
                Spacer(Modifier.height(14.dp))
                Column(Modifier.heightIn(max = 220.dp).verticalScroll(rememberScrollState())) {
                    list.forEach { t -> Text("• " + t.title + (rating(t)?.let { r -> "  (IMDb " + "%.1f".format(r).replace('.', ',') + ")" } ?: ""),
                        fontSize = 13.sp, color = C.dim, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                }
                Spacer(Modifier.height(12.dp))
                Text("Ukupno " + Fmt.size(list.sumOf { it.size }) + ". " + if (source == null)
                    "Fajlovi (i titlovi) idu u Kantu za otpatke; na mrežnom ili USB disku se brišu trajno."
                else "Na ${source?.name} se fajlovi i titlovi brišu TRAJNO — tamo nema Kante za otpatke.",
                    fontSize = 12.sp, color = C.faint, lineHeight = 17.sp)
                Spacer(Modifier.height(18.dp))
                Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                    Btn("Otkaži", { confirm = null }, kind = BtnKind.GHOST)
                    Spacer(Modifier.width(10.dp))
                    Btn("Obriši", {
                        confirm = null
                        val src = source
                        scope.launch {
                            var ok = 0; val errs = mutableListOf<String>()
                            list.forEachIndexed { n, i ->
                                busy = "Brišem ${n + 1} / ${list.size}: ${i.title}"
                                val e = withContext(Dispatchers.IO) {
                                    if (src == null) s.core.transfer.deleteTitle(i.type, i.id, s.core.transfer.remover ?: { f -> if (f.isDirectory) f.deleteRecursively() else f.delete() })
                                    else s.core.transfer.peerDelete(src, i.type, i.id)
                                }
                                if (e == null) ok++ else errs += "${i.title}: $e"
                            }
                            busy = null
                            s.say(if (errs.isEmpty()) "Obrisano: " + plural(ok, "naslov", "naslova", "naslova") else "Obrisano $ok, greške: ${errs.joinToString("; ").take(160)}")
                            reload++
                        }
                    }, icon = Icons.Outlined.DeleteOutline, kind = BtnKind.DANGER)
                }
            }
        }
    }
    busy?.let { msg ->
        Box(Modifier.fillMaxSize().background(C.scrim), contentAlignment = Alignment.Center) { Text(msg, fontSize = 15.sp, color = C.text) }
    }
}

@Composable
private fun Pill(label: String, on: Boolean, danger: Boolean = false, onClick: () -> Unit) {
    val col = if (danger) C.err else C.accent
    Text(label, Modifier.clip(CircleShape).background(if (on) col.copy(alpha = 0.18f) else C.surfaceHi)
        .border(1.dp, if (on) col else C.border, CircleShape).clickable(onClick = onClick).hand().padding(horizontal = 14.dp, vertical = 7.dp),
        fontSize = 13.sp, color = if (on) col else C.dim, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal)
}
