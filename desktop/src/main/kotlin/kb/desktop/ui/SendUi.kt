package kb.desktop.ui

import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kb.core.FolderKind
import kb.core.Peer
import kb.core.Transfer
import kb.core.plural
import kb.desktop.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** „Pošalji na…": izbor drugog Tribe Play servera (telefon, tablet…) za film ili seriju. */
@Composable
fun SendDialog(s: AppState, target: Selection) {
    val snd = s.sender
    val movie = (target as? Selection.OfMovie)?.let { t -> s.movies.firstOrNull { it.id == t.id } }
    val show = (target as? Selection.OfShow)?.let { t -> s.shows.firstOrNull { it.id == t.id } }
    val title = movie?.displayTitle ?: show?.displayTitle ?: return
    val kind = if (movie != null) FolderKind.MOVIES else FolderKind.SHOWS
    val files by produceState<List<Pair<File, String>>?>(null, target) {
        value = withContext(Dispatchers.IO) { movie?.let { snd.movieFiles(it) } ?: show?.let { snd.showFiles(it) } ?: emptyList() }
    }
    val total = files?.sumOf { it.first.length() } ?: 0L
    val infos = remember { mutableStateMapOf<String, Transfer.UploadInfo?>() }
    LaunchedEffect(Unit) { snd.findPeers() }
    // koliko od ovoga prijemnik NEMA (bajtova); 0 = već je sve tamo
    val missing = remember { mutableStateMapOf<String, Long>() }
    LaunchedEffect(snd.peers, files) {
        snd.peers.forEach { p ->
            if (p.ip !in infos) infos[p.ip] = snd.info(p)
            val f = files
            if (f != null && p.ip !in missing) missing[p.ip] = snd.missingBytes(p, kind, f)
        }
    }

    fun close() { s.sendTarget = null }

    Box(
        Modifier.fillMaxSize().background(C.scrim)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { close() },
        contentAlignment = Alignment.Center
    ) {
        Column(
            Modifier.width(520.dp).shadow(30.dp, R14).clip(R14).background(C.surface).border(1.dp, C.borderHi, R14)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                .padding(24.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Pošalji na…", fontSize = 19.sp, fontWeight = FontWeight.Bold, color = C.text)
                    Spacer(Modifier.height(3.dp))
                    val f = files
                    Text(
                        if (f == null) title else "$title · ${plural(f.count { it.first.extension.lowercase() !in SUBS }, "fajl", "fajla", "fajlova")} · ${Fmt.size(total)}",
                        fontSize = 12.sp, color = C.faint, maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                }
                IconBtn(Icons.Outlined.Close, { close() })
            }
            Spacer(Modifier.height(18.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                SectionLabel("Tribe Play serveri na mreži", Modifier.weight(1f))
                if (snd.searching) CircularProgressIndicator(Modifier.size(14.dp), color = C.accent, strokeWidth = 2.dp)
                else Text("Traži ponovo", Modifier.clickable { infos.clear(); snd.findPeers() }.hand(), fontSize = 12.sp, color = C.accent)
            }
            Spacer(Modifier.height(10.dp))
            if (snd.peers.isEmpty() && !snd.searching) {
                Text(
                    "Nijedan drugi server nije pronađen. Na telefonu otvori Tribe Play server i pritisni „Pokreni server”.",
                    fontSize = 13.sp, color = C.dim
                )
            }
            snd.peers.forEach { p ->
                val inf = infos[p.ip]
                val free = if (kind == FolderKind.MOVIES) inf?.freeMovies else inf?.freeShows
                val need = missing[p.ip] ?: total
                val problem = when {
                    p.ip !in infos -> null
                    missing[p.ip] == 0L -> "Već postoji na tom uređaju"
                    inf == null -> "Starija verzija — ažuriraj Tribe Play na tom uređaju"
                    !inf.accept -> "Primanje fajlova je isključeno na tom uređaju"
                    free == null -> "Nema foldera za ${if (kind == FolderKind.MOVIES) "filmove" else "serije"}"
                    free < need + 200L * 1024 * 1024 -> "Nema dovoljno mjesta (treba ${Fmt.size(need)}, slobodno ${Fmt.size(free)})"
                    else -> null
                }
                val ok = files != null && inf != null && p.ip in missing && problem == null
                PeerRow(p, free, problem, ok) {
                    s.sender.enqueue(title, p, kind, files!!)
                    s.say("Šaljem „$title” na ${p.name}" + if (need < total) " (dio već postoji — šaljem samo ostatak)" else "")
                    close()
                }
            }
        }
    }
}

private val SUBS = setOf("srt", "ass", "ssa", "sub", "vtt", "idx")

@Composable
private fun PeerRow(p: Peer, free: Long?, problem: String?, enabled: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(bottom = 8.dp).clip(R10).background(C.surfaceHi).border(1.dp, C.border, R10)
            .then(if (enabled) Modifier.clickable(onClick = onClick).hand() else Modifier)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(if (p.name.contains("telefon", true)) Icons.Outlined.PhoneAndroid else Icons.Outlined.Dns, null, Modifier.size(22.dp), tint = C.accent)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(p.name, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = C.text)
            Text(
                problem ?: (p.ip + (free?.let { " · slobodno ${Fmt.size(it)}" } ?: "")),
                fontSize = 12.sp, color = if (problem != null) C.warn else C.faint
            )
        }
        if (enabled) Icon(Icons.Outlined.Send, null, Modifier.size(18.dp), tint = C.dim)
    }
}

/** Plutajuća kartica dolje desno: tok slanja. */
@Composable
fun TransfersPanel(s: AppState, modifier: Modifier) {
    val jobs = s.sender.jobs
    var collapsed by remember { mutableStateOf(false) }
    AnimatedVisibility(jobs.isNotEmpty(), modifier.padding(20.dp), enter = fadeIn() + slideInVertically { it / 2 }, exit = fadeOut()) {
        Column(
            Modifier.width(380.dp).shadow(20.dp, R14).clip(R14).background(C.surfaceTop).border(1.dp, C.borderHi, R14).padding(14.dp)
        ) {
            val all = jobs.toList()
            val active = all.count { it.state == SendJob.State.SENDING }
            val waiting = all.count { it.state == SendJob.State.WAITING }
            val done = all.count { it.state == SendJob.State.DONE }
            val failed = all.count { it.state == SendJob.State.FAILED }
            val finished = all.size - active - waiting
            // zaglavlje: zbir + sklopi/raširi + očisti završene
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Prenosi", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = C.text)
                Spacer(Modifier.width(8.dp))
                Text(
                    listOfNotNull(
                        active.takeIf { it > 0 }?.let { "$it u toku" }, waiting.takeIf { it > 0 }?.let { "$it čeka" },
                        done.takeIf { it > 0 }?.let { "$it gotovo" }, failed.takeIf { it > 0 }?.let { "$it greška" },
                    ).joinToString(" · "),
                    fontSize = 11.sp, color = if (failed > 0) C.err else C.faint, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis
                )
                if (finished > 0) {
                    Text("Očisti završene", fontSize = 11.sp, color = C.accent, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.clip(CircleShape).clickable { s.sender.clearFinished() }.padding(horizontal = 6.dp, vertical = 3.dp))
                }
                IconBtn(if (collapsed) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, { collapsed = !collapsed }, size = 28.dp)
            }
            if (collapsed) {
                // sklopljeno: samo traka ukupnog napretka aktivnog posla
                all.firstOrNull { it.state == SendJob.State.SENDING }?.let { j ->
                    Spacer(Modifier.height(6.dp))
                    ProgressLine(j.fraction, Modifier.fillMaxWidth().clip(CircleShape), 4.dp)
                }
            } else {
                Spacer(Modifier.height(10.dp))
                // aktivni i neuspjeli gore, gotovi na dnu; spisak ima granicu visine i klizi
                val order = all.sortedBy { when (it.state) { SendJob.State.SENDING -> 0; SendJob.State.FAILED -> 1; SendJob.State.WAITING -> 2; else -> 3 } }
                Column(Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState())) {
                    order.forEachIndexed { i, j ->
                        if (i > 0) Spacer(Modifier.height(12.dp))
                        JobRow(s, j)
                    }
                }
            }
        }
    }
}

@Composable
private fun JobRow(s: AppState, j: SendJob) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        val (icon, tint) = when (j.state) {
            SendJob.State.DONE -> Icons.Outlined.CheckCircle to C.ok
            SendJob.State.FAILED -> Icons.Outlined.ErrorOutline to C.err
            SendJob.State.CANCELLED -> Icons.Outlined.Block to C.faint
            else -> Icons.Outlined.Upload to C.accent
        }
        Icon(icon, null, Modifier.size(18.dp), tint = tint)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(j.title, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = C.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val line = when (j.state) {
                SendJob.State.WAITING -> "čeka · → ${j.target}"
                SendJob.State.SENDING -> "${(j.fraction * 100).toInt()}% · ${Fmt.size(j.sent)} od ${Fmt.size(j.total)}" +
                    (if (j.speed > 0) " · ${Fmt.size(j.speed.toLong())}/s" else "") + eta(j)
                SendJob.State.DONE -> if (j.dest == null && j.skipped > 0 && j.skipped == j.fileCount) "već postoji na ${j.target} — ništa nije slato"
                    else (if (j.dest != null) "kopirano u ${j.target}" else "poslato na ${j.target}") + if (j.skipped > 0) " · ${j.skipped} već postojalo" else ""
                SendJob.State.FAILED -> j.error ?: "greška"
                SendJob.State.CANCELLED -> "otkazano"
            }
            Text(line, fontSize = 11.sp, color = if (j.state == SendJob.State.FAILED) C.err else C.faint, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        val active = j.state == SendJob.State.SENDING || j.state == SendJob.State.WAITING
        IconBtn(Icons.Outlined.Close, { if (active) s.sender.cancel(j) else s.sender.dismiss(j) }, size = 28.dp)
    }
    if (j.state == SendJob.State.SENDING) {
        Spacer(Modifier.height(6.dp))
        ProgressLine(j.fraction, Modifier.fillMaxWidth().clip(CircleShape), 4.dp)
        if (j.current.isNotEmpty()) Text(j.current, fontSize = 10.sp, color = C.faint, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 3.dp))
    }
}

private fun eta(j: SendJob): String {
    if (j.speed < 1) return ""
    val sec = ((j.total - j.sent) / j.speed).toLong()
    return when {
        sec < 60 -> " · još ${sec}s"
        sec < 3600 -> " · još ${sec / 60} min"
        else -> " · još ${sec / 3600} h ${sec % 3600 / 60} min"
    }
}
