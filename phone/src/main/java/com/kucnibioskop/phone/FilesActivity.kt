package com.kucnibioskop.phone

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.StatFs
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * „Fajlovi" — jednostavan upravljač fajlovima za server-telefon (zamjena za Google Files):
 * pregled memorije, kopiranje/premještanje/brisanje/preimenovanje, novi folder, formatiranje kartice (preko podešavanja)
 * i lista filmova i serija iz biblioteke sa brisanjem — preko lokalnog Tribe Play servera (127.0.0.1:8696).
 * U ISTOM paketu kao server: samo tako na Androidu 6–10 smije da piše u serverov folder na SD kartici (Android/data/…).
 */
private object F {
    val bg = Color(0xFF0D0F14); val surface = Color(0xFF171B24); val surfaceHi = Color(0xFF232937)
    val text = Color(0xFFECEFF4); val dim = Color(0xFFA3ABBA); val faint = Color(0xFF6B7385)
    val accent = Color(0xFF5AA9F4); val sel = Color(0xFF1E3550); val err = Color(0xFFE5655B); val ok = Color(0xFF4CC38A)
    val folder = Color(0xFFF4C040)
}

/** Posao nad fajlovima ide i kad se ekran zatvori (dugo kopiranje filma). */
private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

class FilesActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = F.accent, onPrimary = Color.White, background = F.bg, surface = F.surface,
                    onSurface = F.text, onBackground = F.text, surfaceVariant = F.surfaceHi,
                )
            ) { FilesApp() }
        }
    }
}

private class Vol(val name: String, val dir: File, val icon: ImageVector, val note: String? = null)

private fun fmt(b: Long): String = when {
    b >= 1L shl 30 -> String.format(Locale.US, "%.1f GB", b / (1L shl 30).toDouble()).replace('.', ',')
    b >= 1L shl 20 -> String.format(Locale.US, "%.0f MB", b / (1L shl 20).toDouble())
    b >= 1L shl 10 -> String.format(Locale.US, "%.0f KB", b / 1024.0)
    else -> "$b B"
}

private val dateFmt = SimpleDateFormat("dd.MM.yyyy. HH:mm", Locale.ROOT)

private fun dirSize(f: File): Long = if (f.isFile) f.length() else f.walkTopDown().filter { it.isFile }.sumOf { it.length() }

/** Kopira fajl ili folder; [prog] dobija ukupno kopirane bajtove. Vraća null ili poruku greške. */
private fun copyInto(src: File, destDir: File, prog: (Long) -> Unit, cancel: () -> Boolean): String? {
    var dest = File(destDir, src.name)
    if (dest.canonicalPath == src.canonicalPath || dest.canonicalPath.startsWith(src.canonicalPath + File.separator))
        return "Ne može se kopirati folder sam u sebe"
    if (dest.exists()) { // ne prepisuj: „Ime (2).ext"
        val base = src.nameWithoutExtension; val ext = if (src.isFile && src.extension.isNotEmpty()) "." + src.extension else ""
        var i = 2; while (File(destDir, "$base ($i)$ext").exists()) i++
        dest = File(destDir, if (src.isFile) "$base ($i)$ext" else "${src.name} ($i)")
    }
    var done = 0L
    val buf = ByteArray(1 shl 20)
    for (f in src.walkTopDown()) {
        if (cancel()) return "Prekinuto"
        val t = File(dest, f.relativeTo(src).path)
        if (f.isDirectory) { if (!t.isDirectory && !t.mkdirs()) return "Ne mogu da napravim folder ${t.name} (nema dozvole za pisanje ovdje)" ; continue }
        t.parentFile?.mkdirs()
        try {
            f.inputStream().use { i ->
                t.outputStream().use { o ->
                    while (true) {
                        if (cancel()) { o.close(); t.delete(); return "Prekinuto" }
                        val n = i.read(buf); if (n < 0) break
                        o.write(buf, 0, n); done += n; prog(done)
                    }
                }
            }
            t.setLastModified(f.lastModified())
        } catch (e: Exception) {
            t.delete()
            return if (e.message?.contains("ENOSPC") == true) "Nema dovoljno mjesta" else "Ne mogu da upišem ${f.name}: ${e.message}"
        }
    }
    return null
}

private class Clip(val files: List<File>, val move: Boolean)

private class Job(val title: String, val total: Long) {
    var done by mutableLongStateOf(0L)
    var cancel = false
}

@Composable
private fun FilesApp() {
    val ctx = LocalContext.current
    var tab by remember { mutableIntStateOf(0) }
    var perm by remember { mutableStateOf(hasStorage(ctx)) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { perm = hasStorage(ctx) }
    LaunchedEffect(Unit) { perm = hasStorage(ctx) }

    Column(Modifier.fillMaxSize().background(F.bg).systemBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp)) {
            TabBtn("Fajlovi", Icons.Outlined.Folder, tab == 0, Modifier.weight(1f)) { tab = 0 }
            TabBtn("Filmovi i serije", Icons.Outlined.Movie, tab == 1, Modifier.weight(1f)) { tab = 1 }
        }
        if (!perm) {
            Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Treba dozvola za pristup fajlovima", color = F.text, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(16.dp))
                Button({
                    if (Build.VERSION.SDK_INT >= 30) runCatching {
                        ctx.startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:" + ctx.packageName)))
                    } else launcher.launch(arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE))
                }) { Text("Dozvoli", fontSize = 18.sp) }
            }
            // poslije podešavanja (Android 11+) provjeri ponovo
            val owner = androidx.compose.ui.platform.LocalLifecycleOwner.current
            DisposableEffect(owner) {
                val o = androidx.lifecycle.LifecycleEventObserver { _, e -> if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME) perm = hasStorage(ctx) }
                owner.lifecycle.addObserver(o); onDispose { owner.lifecycle.removeObserver(o) }
            }
            return@Column
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when (tab) {
                0 -> Browser()
                else -> Library()
            }
        }
    }
}

private fun hasStorage(ctx: android.content.Context): Boolean =
    if (Build.VERSION.SDK_INT >= 30) Environment.isExternalStorageManager()
    else ContextCompat.checkSelfPermission(ctx, Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED

@Composable
private fun TabBtn(label: String, icon: ImageVector, on: Boolean, m: Modifier, onClick: () -> Unit) {
    Row(
        m.padding(4.dp).clip(RoundedCornerShape(10.dp)).background(if (on) F.sel else F.surface).clickable(onClick = onClick).padding(vertical = 12.dp),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = if (on) F.accent else F.dim); Spacer(Modifier.width(8.dp))
        Text(label, color = if (on) F.text else F.dim, fontSize = 16.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal)
    }
}

// ---------------------------------------------------------------- fajlovi

@Composable
private fun Browser() {
    val ctx = LocalContext.current
    val vols = remember {
        val l = mutableListOf(Vol("Interna memorija", Environment.getExternalStorageDirectory(), Icons.Outlined.PhoneAndroid))
        ctx.getExternalFilesDirs(null).drop(1).filterNotNull().forEach { d ->
            val i = d.path.indexOf("/Android/data/")
            if (i > 0) {
                l += Vol("SD kartica", File(d.path.substring(0, i)), Icons.Outlined.SdCard,
                    if (Build.VERSION.SDK_INT in 23..29) "Android ovdje dozvoljava samo čitanje — pisanje u folder ispod" else null)
                l += Vol("Tribe Play na SD kartici", d, Icons.Outlined.Movie, "Ovdje se može pisati (Filmovi, Serije)")
            }
        }
        l
    }
    var dir by remember { mutableStateOf<File?>(null) }
    var items by remember { mutableStateOf<List<File>>(emptyList()) }
    var sel by remember { mutableStateOf(setOf<File>()) }
    var clip by remember { mutableStateOf<Clip?>(null) }
    var job by remember { mutableStateOf<Job?>(null) }
    var msg by remember { mutableStateOf<String?>(null) }
    var askDelete by remember { mutableStateOf(false) }
    var askName by remember { mutableStateOf<Pair<String, File?>?>(null) } // (naslov, fajl za preimenovanje ili null = novi folder)
    var askFormat by remember { mutableStateOf(false) }
    var reload by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(dir, reload) {
        val d = dir
        items = if (d == null) emptyList() else withContext(Dispatchers.IO) {
            (d.listFiles()?.toList() ?: emptyList()).sortedWith(compareBy<File>({ !it.isDirectory }, { it.name.lowercase() }))
        }
        sel = sel.filter { it in items }.toSet()
    }
    fun rescan() { ioScope.launch { runCatching { srv("POST", "/api/library/rescan") } } }
    fun up() { val d = dir ?: return; dir = if (vols.any { it.dir == d }) null else d.parentFile }

    BackHandler(enabled = sel.isNotEmpty() || dir != null) { if (sel.isNotEmpty()) sel = emptySet() else up() }

    Column(Modifier.fillMaxSize()) {
        // putanja
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            if (dir != null) IconButton({ up() }) { Icon(Icons.Outlined.ArrowUpward, "Gore", tint = F.text) }
            val d = dir
            val label = if (d == null) "Memorija" else {
                val v = vols.filter { d.path.startsWith(it.dir.path) }.maxByOrNull { it.dir.path.length }
                if (v == null) d.path else v.name + d.path.removePrefix(v.dir.path).ifEmpty { "" }.replace("/", " › ").let { if (it.isEmpty()) "" else it }
            }
            Text(label, color = F.text, fontSize = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(start = 4.dp))
            if (d != null && sel.isEmpty()) IconButton({ askName = "Novi folder" to null }) { Icon(Icons.Outlined.CreateNewFolder, "Novi folder", tint = F.accent) }
        }

        Box(Modifier.weight(1f)) {
            if (dir == null) {
                LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(vols) { v -> VolCard(v) { dir = v.dir } }
                    if (vols.any { it.icon == Icons.Outlined.SdCard }) item {
                        OutlinedButton({ askFormat = true }, Modifier.fillMaxWidth().padding(top = 8.dp)) {
                            Icon(Icons.Outlined.CleaningServices, null); Spacer(Modifier.width(8.dp)); Text("Formatiraj SD karticu…", fontSize = 16.sp)
                        }
                    } else item {
                        Text("SD kartica nije ubačena.", color = F.faint, fontSize = 14.sp, modifier = Modifier.padding(8.dp))
                        OutlinedButton({ askFormat = true }, Modifier.fillMaxWidth()) { Text("Podešavanja memorije…", fontSize = 16.sp) }
                    }
                }
            } else if (items.isEmpty()) {
                Text("Folder je prazan", color = F.faint, fontSize = 16.sp, modifier = Modifier.align(Alignment.Center))
            } else {
                LazyColumn(Modifier.fillMaxSize()) {
                    items(items, key = { it.path }) { f ->
                        val on = f in sel
                        FileRow(f, on,
                            onClick = {
                                if (sel.isNotEmpty()) sel = if (on) sel - f else sel + f
                                else if (f.isDirectory) dir = f
                                else sel = setOf(f)
                            },
                            onCheck = { sel = if (on) sel - f else sel + f })
                    }
                }
            }
        }

        // donja traka
        val c = clip
        if (sel.isNotEmpty()) {
            Column(Modifier.fillMaxWidth().background(F.surface).padding(8.dp)) {
                Text("Izabrano: ${sel.size}", color = F.dim, fontSize = 13.sp, modifier = Modifier.padding(start = 6.dp, bottom = 4.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    BarBtn(Icons.Outlined.ContentCopy, "Kopiraj") { clip = Clip(sel.toList(), false); sel = emptySet() }
                    BarBtn(Icons.Outlined.DriveFileMove, "Premjesti") { clip = Clip(sel.toList(), true); sel = emptySet() }
                    if (sel.size == 1) BarBtn(Icons.Outlined.Edit, "Preimenuj") { askName = "Preimenuj" to sel.first() }
                    BarBtn(Icons.Outlined.Delete, "Obriši", F.err) { askDelete = true }
                    BarBtn(Icons.Outlined.SelectAll, "Sve") { sel = items.toSet() }
                }
            }
        } else if (c != null) {
            Row(Modifier.fillMaxWidth().background(F.surface).padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text((if (c.move) "Premjesti: " else "Kopiraj: ") + (if (c.files.size == 1) c.files[0].name else "${c.files.size} stavki"),
                    color = F.text, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                TextButton({ clip = null }) { Text("Otkaži", color = F.dim) }
                Button({
                    val target = dir ?: return@Button
                    clip = null
                    scope.launch {
                        val total = withContext(Dispatchers.IO) { c.files.sumOf { dirSize(it) } }
                        val free = runCatching { StatFs(target.path).availableBytes }.getOrDefault(Long.MAX_VALUE)
                        val sameVol = c.move && c.files.all { volOf(vols, it) == volOf(vols, target) }
                        if (!sameVol && total > free) { msg = "Nema dovoljno mjesta: treba ${fmt(total)}, slobodno ${fmt(free)}"; return@launch }
                        val j = Job(if (c.move) "Premještam…" else "Kopiram…", total); job = j
                        val err = withContext(Dispatchers.IO) {
                            var base = 0L
                            for (f in c.files) {
                                if (c.move && File(target, f.name).let { !it.exists() && f.renameTo(it) }) { base += dirSize(File(target, f.name)); j.done = base; continue }
                                val e = copyInto(f, target, { j.done = base + it }, { j.cancel })
                                if (e != null) return@withContext e
                                base += dirSize(f)
                                if (c.move && !f.deleteRecursively()) return@withContext "Kopirano, ali ne mogu da obrišem original ${f.name}"
                            }
                            null
                        }
                        job = null; msg = err ?: (if (c.move) "Premješteno" else "Kopirano"); reload++; rescan()
                    }
                }, enabled = dir != null) { Text("Zalijepi ovdje", fontSize = 16.sp) }
            }
        }
    }

    job?.let { j ->
        AlertDialog({}, confirmButton = {}, dismissButton = { TextButton({ j.cancel = true }) { Text("Prekini") } },
            title = { Text(j.title) },
            text = {
                Column {
                    LinearProgressIndicator({ if (j.total > 0) (j.done.toFloat() / j.total).coerceIn(0f, 1f) else 0f }, Modifier.fillMaxWidth())
                    Spacer(Modifier.height(10.dp)); Text("${fmt(j.done)} od ${fmt(j.total)}", color = F.dim)
                }
            })
    }
    if (askDelete) {
        val list = sel.toList()
        AlertDialog({ askDelete = false },
            title = { Text("Obrisati?") },
            text = { Text((if (list.size == 1) "„${list[0].name}”" else "${list.size} stavki") + " će biti trajno obrisano. Ovo se ne može vratiti.") },
            confirmButton = {
                TextButton({
                    askDelete = false
                    scope.launch {
                        val bad = withContext(Dispatchers.IO) { list.filterNot { it.deleteRecursively() } }
                        msg = if (bad.isEmpty()) "Obrisano" else "Ne mogu da obrišem: ${bad.joinToString { it.name }}" + noWriteHint(vols, bad.first())
                        sel = emptySet(); reload++; rescan()
                    }
                }) { Text("Obriši", color = F.err) }
            },
            dismissButton = { TextButton({ askDelete = false }) { Text("Ne") } })
    }
    askName?.let { (title, target) ->
        var name by remember(target) { mutableStateOf(target?.name ?: "") }
        AlertDialog({ askName = null },
            title = { Text(title) },
            text = { OutlinedTextField(name, { name = it }, singleLine = true, label = { Text("Ime") }) },
            confirmButton = {
                TextButton({
                    val n = name.trim(); val d = dir
                    askName = null
                    if (n.isEmpty() || d == null || n.contains('/')) return@TextButton
                    val ok = if (target == null) File(d, n).mkdir() else File(d, n).let { !it.exists() && target.renameTo(it) }
                    msg = if (ok) null else "Nije uspjelo" + noWriteHint(vols, d)
                    sel = emptySet(); reload++; if (ok && target != null) rescan()
                }) { Text("U redu") }
            },
            dismissButton = { TextButton({ askName = null }) { Text("Otkaži") } })
    }
    if (askFormat) {
        AlertDialog({ askFormat = false },
            title = { Text("Formatiranje kartice") },
            text = {
                Text("Android ne dozvoljava aplikacijama da same formatiraju karticu, pa otvaram podešavanja memorije.\n\n" +
                    "Tamo: SD kartica → ⋮ (gore desno) → Podešavanja memorije → Formatiraj.\n\n" +
                    "Izaberi „prenosiva memorija” (ne „interna”), da kartica radi i u drugim uređajima. Sve na kartici se briše.")
            },
            confirmButton = {
                TextButton({
                    askFormat = false
                    val tries = listOf(Settings.ACTION_MEMORY_CARD_SETTINGS, Settings.ACTION_INTERNAL_STORAGE_SETTINGS, Settings.ACTION_SETTINGS)
                    for (a in tries) if (runCatching { ctx.startActivity(Intent(a)) }.isSuccess) break
                }) { Text("Otvori podešavanja") }
            },
            dismissButton = { TextButton({ askFormat = false }) { Text("Otkaži") } })
    }
    msg?.let { m ->
        LaunchedEffect(m) { kotlinx.coroutines.delay(4000); if (msg == m) msg = null }
        Box(Modifier.fillMaxSize().padding(bottom = 90.dp), contentAlignment = Alignment.BottomCenter) {
            Text(m, color = F.text, fontSize = 15.sp,
                modifier = Modifier.padding(16.dp).clip(RoundedCornerShape(10.dp)).background(Color(0xEE2A3142)).clickable { msg = null }.padding(14.dp))
        }
    }
}

private fun volOf(vols: List<Vol>, f: File): Vol? = vols.filter { f.path.startsWith(it.dir.path) }.minByOrNull { it.dir.path.length }

private fun noWriteHint(vols: List<Vol>, f: File): String {
    val sd = vols.firstOrNull { it.icon == Icons.Outlined.SdCard } ?: return ""
    val app = vols.firstOrNull { it.name.startsWith("Tribe Play") }
    return if (Build.VERSION.SDK_INT <= 29 && f.path.startsWith(sd.dir.path) && (app == null || !f.path.startsWith(app.dir.path)))
        "\n(na SD kartici Android ovoj aplikaciji dozvoljava pisanje samo u „Tribe Play na SD kartici”)" else ""
}

@Composable
private fun VolCard(v: Vol, onClick: () -> Unit) {
    val st = remember(v.dir) { runCatching { StatFs(v.dir.path) }.getOrNull() }
    val total = st?.totalBytes ?: 0L; val free = st?.availableBytes ?: 0L
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(F.surface).clickable(onClick = onClick).padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(v.icon, null, tint = F.accent, modifier = Modifier.size(30.dp)); Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(v.name, color = F.text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                if (total > 0) Text("Slobodno ${fmt(free)} od ${fmt(total)}", color = F.dim, fontSize = 14.sp)
            }
        }
        if (total > 0) {
            Spacer(Modifier.height(10.dp))
            LinearProgressIndicator({ (1f - free.toFloat() / total).coerceIn(0f, 1f) }, Modifier.fillMaxWidth().height(6.dp),
                color = if (free < total / 10) F.err else F.accent, trackColor = F.surfaceHi)
        }
        v.note?.let { Spacer(Modifier.height(6.dp)); Text(it, color = F.faint, fontSize = 12.sp) }
    }
}

@Composable
private fun FileRow(f: File, on: Boolean, onClick: () -> Unit, onCheck: () -> Unit) {
    val isDir = f.isDirectory
    val info = remember(f) {
        if (isDir) (f.list()?.size ?: 0).let { "$it stavki" } + " · " + dateFmt.format(Date(f.lastModified()))
        else fmt(f.length()) + " · " + dateFmt.format(Date(f.lastModified()))
    }
    val ext = f.extension.lowercase()
    val icon = when {
        isDir -> Icons.Outlined.Folder
        ext in setOf("mkv", "mp4", "avi", "m4v", "mov", "wmv", "ts", "webm", "mpg", "mpeg") -> Icons.Outlined.Movie
        ext in setOf("srt", "vtt", "ass", "ssa", "sub", "txt", "nfo") -> Icons.Outlined.Subtitles
        ext in setOf("jpg", "jpeg", "png", "webp", "gif") -> Icons.Outlined.Image
        ext == "apk" -> Icons.Outlined.Android
        else -> Icons.Outlined.Description
    }
    Row(Modifier.fillMaxWidth().background(if (on) F.sel else Color.Transparent).clickable(onClick = onClick).padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = if (isDir) F.folder else F.dim, modifier = Modifier.size(30.dp)); Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(f.name, color = F.text, fontSize = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(info, color = F.faint, fontSize = 12.sp)
        }
        Checkbox(on, { onCheck() })
    }
}

@Composable
private fun BarBtn(icon: ImageVector, label: String, tint: Color = F.text, onClick: () -> Unit) {
    Column(Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onClick).padding(horizontal = 8.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(icon, label, tint = tint); Text(label, color = tint, fontSize = 12.sp)
    }
}

// ---------------------------------------------------------------- filmovi i serije

private class LibItem(val type: String, val id: Long, val title: String, val year: Int?, val size: Long, val count: Int)

/** Poziv lokalnog Tribe Play servera; vraća (kod, tijelo). */
private fun srv(method: String, path: String): Pair<Int, String> {
    val c = java.net.URL("http://127.0.0.1:8696$path").openConnection() as java.net.HttpURLConnection
    c.requestMethod = method; c.connectTimeout = 3000; c.readTimeout = 120000
    return try {
        val code = c.responseCode
        code to ((if (code < 400) c.inputStream else c.errorStream)?.bufferedReader()?.readText() ?: "")
    } finally { c.disconnect() }
}

private fun loadLibrary(): List<LibItem>? = runCatching {
    val (code, body) = srv("GET", "/api/library/list")
    if (code != 200) return null
    val a = org.json.JSONObject(body).getJSONArray("items")
    (0 until a.length()).map { i ->
        val o = a.getJSONObject(i)
        LibItem(o.getString("type"), o.getLong("id"), o.getString("title"), if (o.isNull("year")) null else o.getInt("year"), o.optLong("size"), o.optInt("count", 1))
    }.sortedBy { it.title.lowercase() }
}.getOrNull()

// ---------------------------------------------------------------- slanje na drugi server (računar)

/** Jedno slanje naslova na drugi Tribe Play server (računar): video + titlovi, sa folderom filma/serije. */
private class SendJob(val title: String, val peer: kb.core.Peer, val files: List<Pair<File, String>>, val kind: kb.core.FolderKind) {
    val total = files.sumOf { it.first.length() }
    var done by mutableLongStateOf(0L)
    var speed by mutableLongStateOf(0L)
    var state by mutableIntStateOf(0)          // 0 čeka, 1 šalje, 2 gotovo, 3 greška
    var note by mutableStateOf("Čeka na red")
    @Volatile var cancel = false
}

/** Red slanja — radi i kad se ekran zatvori (servis servera drži Wi-Fi i procesor budnim). */
private object Sends {
    val jobs = mutableStateListOf<SendJob>()
    @Volatile var peers: List<kb.core.Peer>? = null
    private var running = false

    fun add(j: SendJob) { jobs += j; pump() }

    private fun pump() {
        synchronized(this) { if (running) return; running = true }
        ioScope.launch {
            while (true) {
                val j = synchronized(this@Sends) { jobs.firstOrNull { it.state == 0 } ?: run { running = false; null } } ?: break
                runCatching { process(j) }.onFailure { j.state = 3; j.note = it.message ?: "Greška" }
            }
        }
    }

    private fun process(j: SendJob) {
        val t = core?.transfer ?: run { j.state = 3; j.note = "Server nije pokrenut"; return }
        j.state = 1; j.note = "Provjeravam ${j.peer.name}…"
        val have = j.files.filter { (f, rel) -> t.peerHas(j.peer, j.kind, rel, f.length()) }.map { it.second }.toSet()
        val need = j.files.filter { it.second !in have }.sumOf { it.first.length() }
        if (need == 0L) { j.done = j.total; j.state = 2; j.note = "Već postoji na ${j.peer.name} — ništa nije slato"; return }
        val info = t.peerInfo(j.peer)
        if (info != null) {
            val free = if (j.kind == kb.core.FolderKind.MOVIES) info.freeMovies else info.freeShows
            val err = when {
                !info.accept -> "${j.peer.name} ne prima fajlove (isključeno u njegovim podešavanjima)"
                free == null -> "${j.peer.name} nema folder za ${if (j.kind == kb.core.FolderKind.MOVIES) "filmove" else "serije"}"
                free < need + 200L * 1024 * 1024 -> "Nema mjesta na ${j.peer.name}: treba ${fmt(need)}, slobodno ${fmt(free)}"
                else -> null
            }
            if (err != null) { j.state = 3; j.note = err; return }
        }
        var base = j.files.filter { it.second in have }.sumOf { it.first.length() }
        j.done = base
        val start = System.nanoTime(); val startBytes = base
        for ((f, rel) in j.files) {
            if (rel in have) continue
            if (j.cancel) { j.state = 3; j.note = "Prekinuto"; return }
            j.note = "Šaljem na ${j.peer.name}: ${f.name}"
            val e = t.send(j.peer, f, j.kind, rel, { j.cancel }) { b ->
                j.done = base + b
                val s = (System.nanoTime() - start) / 1e9
                if (s > 1) j.speed = ((j.done - startBytes) / s).toLong()
            }
            if (e != null) { j.state = 3; j.note = if (j.cancel) "Prekinuto" else "Greška: $e"; return }
            base += f.length(); j.done = base
        }
        j.state = 2
        j.note = "Poslato na ${j.peer.name}" + if (have.isNotEmpty()) " (dio je već postojao)" else ""
    }

    @Volatile var core: kb.core.KbCore? = null
}

/** Koliko bajtova tog naslova fali na [p] (null = ne odgovara). */
private fun missingOn(t: kb.core.Transfer, p: kb.core.Peer, kind: kb.core.FolderKind, files: List<Pair<File, String>>): Long? = runCatching {
    files.filterNot { (f, rel) -> t.peerHas(p, kind, rel, f.length()) }.sumOf { it.first.length() }
}.getOrNull()

@Composable
private fun SendDialog(item: LibItem, onDismiss: () -> Unit, onSent: (String) -> Unit) {
    val ctx = LocalContext.current
    val core = remember { Engine.get(ctx).also { Sends.core = it } }
    val t = core.transfer
    val kind = if (item.type == "movie") kb.core.FolderKind.MOVIES else kb.core.FolderKind.SHOWS
    var files by remember { mutableStateOf<List<Pair<File, String>>?>(null) }
    var peers by remember { mutableStateOf(Sends.peers) }
    var searching by remember { mutableStateOf(true) }
    val status = remember { mutableStateMapOf<String, String?>() }     // ip → problem (null = može), bez ključa = provjerava
    var round by remember { mutableIntStateOf(0) }

    LaunchedEffect(round) {
        searching = true
        val fl = files ?: withContext(Dispatchers.IO) { t.titleFiles(item.type, item.id) }.also { files = it }
        val found = withContext(Dispatchers.IO) { kb.core.Transfer.findPeers(withBlocked = true) }
        Sends.peers = found; peers = found; searching = false
        status.clear()
        found.forEach { p ->
            if (p.blocked) { status[p.ip] = "Nije odobren: na računaru „${p.name}” otvori Pristup i odobri „${core.settings.serverName}”, pa Traži ponovo"; return@forEach }
            launch(Dispatchers.IO) {
                val miss = missingOn(t, p, kind, fl)
                val info = t.peerInfo(p)
                val free = info?.let { if (kind == kb.core.FolderKind.MOVIES) it.freeMovies else it.freeShows }
                status[p.ip] = when {
                    miss == null || info == null -> "Ne odgovara"
                    miss == 0L -> "Već postoji na tom uređaju"
                    !info.accept -> "Ne prima fajlove"
                    free == null -> "Nema folder za ${if (kind == kb.core.FolderKind.MOVIES) "filmove" else "serije"}"
                    free < miss + 200L * 1024 * 1024 -> "Nema mjesta (treba ${fmt(miss)}, slobodno ${fmt(free)})"
                    else -> "ok:" + (if (miss < fl.sumOf { it.first.length() }) "dio već postoji · šalje se ${fmt(miss)} · " else "") + "slobodno ${fmt(free)}"
                }
            }
        }
    }

    AlertDialog(onDismiss,
        title = { Text("Pošalji „${item.title}”") },
        text = {
            Column {
                val fl = files
                Text(if (fl == null) "…" else "${fl.size} ${if (fl.size == 1) "fajl" else "fajlova"} · ${fmt(fl.sumOf { it.first.length() })}", color = F.dim, fontSize = 14.sp)
                Spacer(Modifier.height(12.dp))
                val ps = peers
                if (fl != null && fl.isEmpty()) Text("Fajlovi ovog naslova nisu pronađeni na uređaju.", color = F.err)
                else if (ps.isNullOrEmpty()) {
                    if (searching) Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(22.dp)); Spacer(Modifier.width(12.dp)); Text("Tražim računare u mreži…", color = F.dim)
                    } else Text("Nijedan Tribe Play server nije pronađen. Na računaru mora biti pokrenut Tribe Play.", color = F.dim)
                } else ps.forEach { p ->
                    val st = status[p.ip]
                    val ok = st?.startsWith("ok:") == true && fl != null
                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp).clip(RoundedCornerShape(10.dp))
                        .background(if (ok) F.surfaceHi else F.surface)
                        .clickable(enabled = ok) {
                            Sends.add(SendJob(item.title, p, fl!!, kind)); onSent("Šaljem „${item.title}” na ${p.name}")
                        }.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.Computer, null, tint = if (ok) F.accent else F.faint); Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(p.name, color = if (ok) F.text else F.dim, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                            Text(when { st == null -> "provjeravam…"; ok -> st.removePrefix("ok:"); else -> st },
                                color = if (ok || st == null) F.faint else F.err, fontSize = 12.sp)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onDismiss) { Text("Zatvori") } },
        dismissButton = { if (!searching) TextButton({ round++ }) { Text("Traži ponovo") } })
}

@Composable
private fun SendJobsPanel() {
    if (Sends.jobs.isEmpty()) return
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
        Sends.jobs.toList().forEach { j ->
            Column(Modifier.fillMaxWidth().padding(vertical = 3.dp).clip(RoundedCornerShape(10.dp)).background(F.surface).padding(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(when (j.state) { 2 -> Icons.Outlined.CheckCircle; 3 -> Icons.Outlined.ErrorOutline; else -> Icons.Outlined.Upload }, null,
                        tint = when (j.state) { 2 -> F.ok; 3 -> F.err; else -> F.accent }, modifier = Modifier.size(22.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("${j.title} → ${j.peer.name}", color = F.text, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    if (j.state <= 1) TextButton({ j.cancel = true; if (j.state == 0) { j.state = 3; j.note = "Prekinuto" } }) { Text("Prekini", color = F.err, fontSize = 13.sp) }
                    else IconButton({ Sends.jobs.remove(j) }, Modifier.size(32.dp)) { Icon(Icons.Outlined.Close, "Ukloni", tint = F.dim) }
                }
                if (j.state == 1) {
                    LinearProgressIndicator({ if (j.total > 0) (j.done.toFloat() / j.total).coerceIn(0f, 1f) else 0f }, Modifier.fillMaxWidth().padding(vertical = 4.dp))
                    Text("${fmt(j.done)} od ${fmt(j.total)}" + (if (j.speed > 0) " · ${fmt(j.speed)}/s" else ""), color = F.dim, fontSize = 12.sp)
                }
                Text(j.note, color = if (j.state == 3) F.err else F.faint, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun Library() {
    var sendItem by remember { mutableStateOf<LibItem?>(null) }
    var list by remember { mutableStateOf<List<LibItem>?>(null) }
    var offline by remember { mutableStateOf(false) }
    var filter by remember { mutableIntStateOf(0) }   // 0 sve, 1 filmovi, 2 serije
    var bySize by remember { mutableStateOf(false) }
    var ask by remember { mutableStateOf<LibItem?>(null) }
    var msg by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var reload by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(reload) { val l = withContext(Dispatchers.IO) { loadLibrary() }; offline = l == null; list = l ?: emptyList() }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            listOf("Sve", "Filmovi", "Serije").forEachIndexed { i, s ->
                FilterChip(filter == i, { filter = i }, { Text(s, fontSize = 15.sp) }, Modifier.padding(end = 6.dp))
            }
            Spacer(Modifier.weight(1f))
            TextButton({ bySize = !bySize }) { Text(if (bySize) "Po veličini" else "Po imenu", fontSize = 14.sp) }
        }
        val l = list
        if (l == null) { Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }; return@Column }
        val shown = l.filter { filter == 0 || (filter == 1 && it.type == "movie") || (filter == 2 && it.type == "show") }
            .let { if (bySize) it.sortedByDescending { x -> x.size } else it }
        Text("${shown.size} naslova · ${fmt(shown.sumOf { it.size })}", color = F.dim, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
        SendJobsPanel()
        if (offline) {
            Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Tribe Play server nije pokrenut", color = F.text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(8.dp)); Text("Otvori Tribe Play server i pokreni ga, pa pokušaj ponovo.", color = F.dim, fontSize = 15.sp)
                Spacer(Modifier.height(16.dp)); Button({ list = null; reload++ }) { Text("Pokušaj ponovo", fontSize = 16.sp) }
            }
            return@Column
        }
        if (shown.isEmpty()) { Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("Nema ničega", color = F.faint, fontSize = 16.sp) }; return@Column }
        LazyColumn(Modifier.fillMaxSize()) {
            items(shown, key = { it.type + it.id }) { it ->
                Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 4.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(if (it.type == "movie") Icons.Outlined.Movie else Icons.Outlined.Tv, null, tint = F.dim, modifier = Modifier.size(28.dp))
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(it.title + (it.year?.let { y -> " ($y)" } ?: ""), color = F.text, fontSize = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text((if (it.type == "show") "Serija · ${it.count} ep. · " else "Film · ") + fmt(it.size), color = F.faint, fontSize = 12.sp)
                    }
                    IconButton({ sendItem = it }) { Icon(Icons.Outlined.Upload, "Pošalji na računar", tint = F.accent) }
                    IconButton({ ask = it }) { Icon(Icons.Outlined.Delete, "Obriši", tint = F.err) }
                }
            }
        }
    }
    sendItem?.let { si -> SendDialog(si, { sendItem = null }) { m -> sendItem = null; msg = m } }
    ask?.let { it ->
        AlertDialog({ ask = null },
            title = { Text("Obrisati?") },
            text = { Text("„${it.title}” (${fmt(it.size)}) — fajlovi i titlovi se trajno brišu sa ovog uređaja. Ovo se ne može vratiti.") },
            confirmButton = {
                TextButton({
                    ask = null; busy = true
                    scope.launch {
                        val e = withContext(Dispatchers.IO) {
                            runCatching { srv("DELETE", "/api/library/${it.type}/${it.id}").let { (c, b) -> if (c == 200) null else b.ifBlank { "Greška $c" } } }
                                .getOrElse { "Server ne odgovara — je li Tribe Play server pokrenut?" }
                        }
                        busy = false; msg = e ?: "Obrisano: ${it.title}"; reload++
                    }
                }) { Text("Obriši", color = F.err) }
            },
            dismissButton = { TextButton({ ask = null }) { Text("Ne") } })
    }
    if (busy) AlertDialog({}, confirmButton = {}, text = { Row(verticalAlignment = Alignment.CenterVertically) { CircularProgressIndicator(); Spacer(Modifier.width(16.dp)); Text("Brišem…") } })
    msg?.let { m ->
        LaunchedEffect(m) { kotlinx.coroutines.delay(4000); if (msg == m) msg = null }
        Box(Modifier.fillMaxSize().padding(bottom = 30.dp), contentAlignment = Alignment.BottomCenter) {
            Text(m, color = F.text, fontSize = 15.sp,
                modifier = Modifier.padding(16.dp).clip(RoundedCornerShape(10.dp)).background(Color(0xEE2A3142)).clickable { msg = null }.padding(14.dp))
        }
    }
}
