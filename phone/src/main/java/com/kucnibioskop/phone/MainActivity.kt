package com.kucnibioskop.phone

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.PowerManager
import android.provider.DocumentsContract
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kb.core.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private object C {
    val bg = Color(0xFF0D0F14); val surface = Color(0xFF171B24); val surfaceHi = Color(0xFF1F2430)
    val border = Color(0xFF272D3A); val text = Color(0xFFECEFF4); val dim = Color(0xFFA3ABBA); val faint = Color(0xFF6B7385)
    val accent = Color(0xFFF4A940); val onAccent = Color(0xFF1C1307); val ok = Color(0xFF4CC38A); val err = Color(0xFFE5655B)
    val warn = Color(0xFFE8B04A)
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val core = Engine.get(this)
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = C.accent, onPrimary = C.onAccent, background = C.bg, surface = C.surface,
                    onSurface = C.text, onBackground = C.text, surfaceVariant = C.surfaceHi, outline = C.border,
                )
            ) { Screen(core) }
        }
    }
}

/** SAF stablo → prava putanja: primary:Movies → /storage/emulated/0/Movies, 1A2B-3C4D:Filmovi → /storage/1A2B-3C4D/Filmovi */
private fun treeToPath(uri: Uri): String? = runCatching {
    val id = DocumentsContract.getTreeDocumentId(uri)
    val vol = id.substringBefore(':')
    val rel = id.substringAfter(':', "")
    val base = if (vol.equals("primary", true)) Environment.getExternalStorageDirectory().path else "/storage/$vol"
    if (rel.isEmpty()) base else "$base/$rel"
}.getOrNull()

private fun allFilesOk(ctx: Context) =
    if (Build.VERSION.SDK_INT >= 30) Environment.isExternalStorageManager()
    else listOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE)
        .all { ContextCompat.checkSelfPermission(ctx, it) == PackageManager.PERMISSION_GRANTED }

private fun batteryOk(ctx: Context) =
    (ctx.getSystemService(Context.POWER_SERVICE) as PowerManager).isIgnoringBatteryOptimizations(ctx.packageName)

private fun notifOk(ctx: Context) = Build.VERSION.SDK_INT < 33 ||
    ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

@Composable
private fun Screen(core: KbCore) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val serverState by core.server.state.collectAsState()
    val scan by core.library.status.collectAsState()
    val changes by core.library.changes.collectAsState()
    val devices by core.devices.list.collectAsState()

    var folders by remember { mutableStateOf<List<LibFolder>>(emptyList()) }
    var counts by remember { mutableStateOf(Triple(0, 0, 0)) }
    LaunchedEffect(changes) {
        withContext(Dispatchers.IO) {
            folders = core.repo.folders()
            counts = Triple(core.repo.movies().size, core.repo.shows().size, core.repo.allEpisodes().size)
        }
    }
    // stanje dozvola (korisnik ih mijenja u sistemskim podešavanjima pa se vrati)
    var perms by remember { mutableStateOf(listOf(false, false, false)) }
    LaunchedEffect(Unit) { while (true) { perms = listOf(allFilesOk(ctx), batteryOk(ctx), notifOk(ctx)); delay(1200) } }

    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    val readLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {}
    var addError by remember { mutableStateOf<String?>(null) }
    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        val path = uri?.let { treeToPath(it) } ?: return@rememberLauncherForActivityResult
        scope.launch(Dispatchers.IO) {
            val dir = File(path)
            if (!dir.isDirectory) { addError = "Ne mogu da pročitam folder — dozvoli „Pristup svim fajlovima”"; return@launch }
            addError = null
            core.repo.addFolder(dir.absolutePath, NameParser.guessKind(dir))
            core.library.notifyChanged()
            core.library.scan()
        }
    }

    val running = serverState is ServerState.Running
    val ip = remember(serverState) { Net.lanAddresses().firstOrNull() ?: "—" }

    Column(
        Modifier.fillMaxSize().background(C.bg).verticalScroll(rememberScrollState())
            .statusBarsPadding().navigationBarsPadding().padding(16.dp)
    ) {
        // ---------- zaglavlje ----------
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 8.dp)) {
            Image(painterResource(R.mipmap.ic_launcher), null, Modifier.size(44.dp))
            Spacer(Modifier.width(12.dp))
            Column {
                Text("Tribe Play", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = C.text)
                Text("server na telefonu", fontSize = 13.sp, color = C.faint)
            }
        }
        Spacer(Modifier.height(12.dp))

        // ---------- status ----------
        Card {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(12.dp).clip(CircleShape).background(if (running) C.ok else if (serverState is ServerState.Failed) C.err else C.faint))
                Spacer(Modifier.width(10.dp))
                Text(
                    when (val s = serverState) {
                        is ServerState.Running -> "Server radi"
                        is ServerState.Failed -> "Greška: ${s.message}"
                        else -> "Server je zaustavljen"
                    },
                    fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = C.text, modifier = Modifier.weight(1f)
                )
            }
            if (running) {
                Spacer(Modifier.height(8.dp))
                Text("http://$ip:${core.settings.port}", fontFamily = FontFamily.Monospace, color = C.dim, fontSize = 14.sp)
                Text("Na mreži kao „${core.settings.serverName}”", color = C.faint, fontSize = 12.sp)
            }
            Spacer(Modifier.height(14.dp))
            Button(
                onClick = {
                    if (running) ServerService.stop(ctx)
                    else {
                        if (!notifOk(ctx) && Build.VERSION.SDK_INT >= 33) notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        ServerService.start(ctx)
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                colors = if (running) ButtonDefaults.buttonColors(containerColor = C.surfaceHi, contentColor = C.text) else ButtonDefaults.buttonColors(),
            ) {
                Icon(if (running) Icons.Outlined.Stop else Icons.Outlined.PlayArrow, null)
                Spacer(Modifier.width(8.dp))
                Text(if (running) "Zaustavi server" else "Pokreni server", fontWeight = FontWeight.SemiBold)
            }
        }

        // ---------- da server radi stalno (MIUI/HyperOS) ----------
        Spacer(Modifier.height(12.dp))
        Card {
            Text("Da server radi stalno", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = C.text)
            Text("Neki telefoni agresivno gase aplikacije u pozadini — ovo jednom podesi.", fontSize = 12.sp, color = C.faint)
            Spacer(Modifier.height(8.dp))
            Check("Pristup svim fajlovima", "da server vidi filmove u svim folderima", perms[0]) {
                if (Build.VERSION.SDK_INT >= 30) ctx.startActivity(
                    Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${ctx.packageName}"))
                ) else readLauncher.launch(arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE))
            }
            Check("Baterija bez ograničenja", "da sistem ne ugasi server", perms[1]) {
                ctx.startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${ctx.packageName}")))
            }
            Check("Obavještenja", "vidiš da server radi i možeš ga zaustaviti", perms[2]) {
                if (Build.VERSION.SDK_INT >= 33) notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
            if (Build.MANUFACTURER.lowercase() in setOf("xiaomi", "redmi", "poco")) Check("Autostart", "da se server upali poslije restarta telefona", null) {
                val miui = Intent().setComponent(ComponentName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity"))
                runCatching { ctx.startActivity(miui) }.onFailure {
                    ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}")))
                }
            }
            Text("Savjet: u nedavnim aplikacijama povuci ovu aplikaciju dolje i „zaključaj” je (ikona katanca).",
                fontSize = 12.sp, color = C.faint, modifier = Modifier.padding(top = 6.dp))
        }

        // ---------- štedljivi režim ----------
        Spacer(Modifier.height(12.dp))
        Card {
            var saver by remember { mutableStateOf(Engine.prefs(ctx).getBoolean("saver", true)) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Štedljivi režim", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = C.text)
                    Text(
                        if (saver) "Telefon spava kad niko ne gleda, a budi se kad ga televizor pozove (prvi film krene sekundu-dvije kasnije). Skeniranje svakih 6 sati, DLNA radi samo dok je budan."
                        else "Telefon je stalno budan: najbrži odziv, ali najveća potrošnja baterije.",
                        fontSize = 12.sp, color = C.faint
                    )
                }
                Switch(saver, { saver = it; Engine.prefs(ctx).edit().putBoolean("saver", it).apply(); if (running) ServerService.start(ctx) })
            }
        }

        // ---------- biblioteka ----------
        Spacer(Modifier.height(12.dp))
        Card {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Biblioteka", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = C.text, modifier = Modifier.weight(1f))
                OutlinedButton(onClick = { scope.launch { core.library.scan() } }, enabled = !scan.running) {
                    Icon(Icons.Outlined.Refresh, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                    Text(if (scan.running) "Skeniram…" else "Skeniraj")
                }
            }
            Text(
                "${plural(counts.first, "film", "filma", "filmova")} · ${plural(counts.second, "serija", "serije", "serija")} · ${plural(counts.third, "epizoda", "epizode", "epizoda")}",
                color = C.dim, fontSize = 14.sp
            )
            when {
                scan.running -> {
                    Spacer(Modifier.height(8.dp))
                    Text(scan.phase + if (scan.total > 0) "  ${scan.done}/${scan.total}" else "", fontSize = 12.sp, color = C.dim)
                    LinearProgressIndicator(
                        progress = { if (scan.total > 0) scan.done.toFloat() / scan.total else 0f },
                        modifier = Modifier.fillMaxWidth().padding(top = 6.dp), color = C.accent,
                    )
                }
                scan.error != null -> Text(scan.error!!, fontSize = 12.sp, color = C.warn, modifier = Modifier.padding(top = 6.dp))
                scan.lastMessage != null -> Text(scan.lastMessage!!, fontSize = 12.sp, color = C.faint, modifier = Modifier.padding(top = 6.dp))
            }
        }

        // ---------- prostor ----------
        Spacer(Modifier.height(12.dp))
        Card {
            val vols by produceState(emptyList<kb.core.Vol>(), changes) {
                while (true) { value = withContext(Dispatchers.IO) { kb.core.Storage.volumes(core.repo) }; delay(8000) }
            }
            Text("Prostor", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = C.text)
            if (vols.isEmpty()) Text("Nema foldera sa filmovima.", fontSize = 12.sp, color = C.faint, modifier = Modifier.padding(top = 6.dp))
            vols.forEach { v ->
                val used = (v.total - v.free).coerceAtLeast(0)
                Column(Modifier.fillMaxWidth().padding(top = 12.dp)) {
                    Row {
                        Text(v.label, color = C.text, fontSize = 14.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                        Text("slobodno " + gbText(v.free) + " od " + gbText(v.total), color = C.dim, fontSize = 13.sp)
                    }
                    LinearProgressIndicator(
                        progress = { if (v.total > 0) used.toFloat() / v.total else 0f },
                        modifier = Modifier.fillMaxWidth().padding(top = 6.dp), color = if (v.total > 0 && v.free < v.total / 10) C.err else C.accent,
                    )
                    Text("Filmovi i serije: " + gbText(v.libraryBytes) + " (" + plural(v.titles, "fajl", "fajla", "fajlova") + ")", color = C.faint, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
                }
            }
        }

        // ---------- folderi ----------
        Spacer(Modifier.height(12.dp))
        Card {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Folderi", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = C.text, modifier = Modifier.weight(1f))
                Button(onClick = { pickFolder.launch(null) }) {
                    Icon(Icons.Outlined.CreateNewFolder, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Dodaj")
                }
            }
            addError?.let { Text(it, color = C.err, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp)) }
            if (folders.isEmpty()) Text("Dodaj folder sa filmovima ili serijama (tip se prepoznaje sam).",
                color = C.faint, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
            folders.forEach { f ->
                Spacer(Modifier.height(8.dp))
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(C.bg).padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(if (f.kind == FolderKind.MOVIES) Icons.Outlined.Movie else Icons.Outlined.Tv, null, tint = C.accent)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(f.path.substringAfterLast('/'), color = C.text, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(f.path, color = C.faint, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    TextButton(onClick = {
                        scope.launch(Dispatchers.IO) {
                            core.repo.setFolderKind(f.id, if (f.kind == FolderKind.MOVIES) FolderKind.SHOWS else FolderKind.MOVIES)
                            core.library.notifyChanged(); core.library.scan()
                        }
                    }) { Text(if (f.kind == FolderKind.MOVIES) "Filmovi" else "Serije") }
                    IconButton(onClick = {
                        scope.launch(Dispatchers.IO) { core.repo.removeFolder(f.id); core.library.notifyChanged(); core.library.scan() }
                    }) { Icon(Icons.Outlined.Delete, null, tint = C.faint) }
                }
            }
        }

        // ---------- ime servera ----------
        Spacer(Modifier.height(12.dp))
        Card {
            Text("Ime servera", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = C.text)
            Text("Pod ovim imenom ga vide televizori i drugi uređaji.", fontSize = 12.sp, color = C.faint)
            var current by remember { mutableStateOf(core.settings.serverName) }
            var name by remember { mutableStateOf(current) }
            var saved by remember { mutableStateOf(false) }
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                name, { name = it.take(40); saved = false }, Modifier.fillMaxWidth(), singleLine = true,
                placeholder = { Text("npr. Tribe Play (dnevna soba)") },
            )
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Button(onClick = {
                    core.settings.serverName = name.trim()
                    Engine.prefs(ctx).edit().putBoolean("name_set", true).apply()
                    current = core.settings.serverName; name = current; saved = true
                }, enabled = name.isNotBlank() && name.trim() != current) { Text("Sačuvaj") }
                Spacer(Modifier.width(10.dp))
                if (saved) Text("✓ Sačuvano", color = C.ok, fontSize = 13.sp)
            }
        }

        // ---------- ko vidi server ----------
        Spacer(Modifier.height(12.dp))
        Card {
            val on by core.access.enabled.collectAsState()
            val devs by core.access.list.collectAsState()
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Ko vidi server", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = C.text)
                    Text(if (on) "Samo štiklirani uređaji. Novi se pojave kao „čeka”." else "Svi u kućnoj mreži.", fontSize = 12.sp, color = C.faint)
                }
                Switch(on, { core.access.setEnabled(it) })
            }
            var del by remember { mutableStateOf(core.transfer.allowDelete) }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 10.dp)) {
                Column(Modifier.weight(1f)) {
                    Text("Brisanje sa televizora", color = C.text, fontSize = 14.sp)
                    Text(if (del) "TV smije da obriše film ili seriju (trajno)." else "Isključeno.", color = C.faint, fontSize = 12.sp)
                }
                Switch(del, { core.transfer.allowDelete = it; del = it })
            }
            var manage by remember { mutableStateOf(core.transfer.allowManage) }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 10.dp)) {
                Column(Modifier.weight(1f)) {
                    Text("Upravljanje sa drugih uređaja", color = C.text, fontSize = 14.sp)
                    Text(if (manage) "Drugi računar u mreži smije da briše filmove na ovom uređaju." else "Isključeno: filmovima upravljaš samo ti, ovdje.", color = C.faint, fontSize = 12.sp)
                }
                Switch(manage, { core.transfer.allowManage = it; manage = it })
            }
            if (on) {
                if (devs.isEmpty()) Text("Otvori Tribe Play na TV-u — uređaj će se pojaviti ovdje.", fontSize = 12.sp, color = C.faint, modifier = Modifier.padding(top = 8.dp))
                devs.forEach { d ->
                    Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(d.name, color = C.text, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(d.ip + " · " + if (d.allowed) "odobren" else "čeka odobrenje", color = if (d.allowed) C.faint else C.warn, fontSize = 11.sp)
                        }
                        var editing by remember(d.key) { mutableStateOf(false) }
                        IconButton(onClick = { editing = true }) { Icon(Icons.Outlined.Edit, null, tint = C.faint) }
                        Switch(d.allowed, { v -> core.access.setAllowed(d.key, v) })
                        IconButton(onClick = { core.access.remove(d.key) }) { Icon(Icons.Outlined.Delete, null, tint = C.faint) }
                        if (editing) {
                            var nn by remember(d.key) { mutableStateOf(d.name) }
                            AlertDialog(
                                onDismissRequest = { editing = false },
                                title = { Text("Ime uređaja") },
                                text = { OutlinedTextField(nn, { nn = it.take(60) }, singleLine = true) },
                                confirmButton = { TextButton(onClick = { core.access.rename(d.key, nn); editing = false }) { Text("Sačuvaj") } },
                                dismissButton = { TextButton(onClick = { editing = false }) { Text("Otkaži") } },
                            )
                        }
                    }
                }
            }
        }

        // ---------- primanje fajlova ----------
        Spacer(Modifier.height(12.dp))
        Card {
            var accept by remember { mutableStateOf(core.settings.acceptUploads) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Primanje fajlova", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = C.text)
                    Text("Šalji filmove sa računara preko mreže — idu pravo u biblioteku.", fontSize = 12.sp, color = C.faint)
                }
                Switch(accept, { accept = it; core.settings.acceptUploads = it })
            }
            Text("Adrese za slanje i brisanje filmova su u kartici „Adrese” ispod.", fontSize = 12.sp, color = C.faint, modifier = Modifier.padding(top = 8.dp))
        }

        // ---------- adrese (kopiraj / otvori) ----------
        if (running) {
            Spacer(Modifier.height(12.dp))
            Card {
                Text("Adrese", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = C.text)
                Text("Iz browser-a na računaru ili TV-u. Kopiraj ili otvori.", fontSize = 12.sp, color = C.faint)
                val base = "http://$ip:${core.settings.port}"
                LinkRow("Server (adresa u aplikaciji na TV-u)", base, false)
                LinkRow("Web plejer (VIDAA i webOS televizori, browser)", "$base/tv", true)
                LinkRow("Pošalji filmove (upload)", "$base/upload", true)
                LinkRow("Biblioteka — brisanje filmova", "$base/upload#biblioteka", true)
            }
        }

        // ---------- TMDB ----------
        Spacer(Modifier.height(12.dp))
        Card {
            Text("TMDB ključ", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = C.text)
            Text("Za plakate i opise (isti ključ kao na računaru).", fontSize = 12.sp, color = C.faint)
            var key by remember { mutableStateOf(core.settings.tmdbKey) }
            var result by remember { mutableStateOf<String?>(null) }
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                key, { key = it.trim(); result = null }, Modifier.fillMaxWidth(), singleLine = true,
                visualTransformation = PasswordVisualTransformation(), placeholder = { Text("Zalijepi ključ") },
                keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
            )
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Button(onClick = {
                    scope.launch {
                        core.settings.tmdbKey = key
                        result = withContext(Dispatchers.IO) { core.tmdb.verify() } ?: "✓ Ključ radi"
                        if (result!!.startsWith("✓")) { core.repo.resetNotFound(); core.library.scan() }
                    }
                }, enabled = key.isNotBlank()) { Text("Sačuvaj i provjeri") }
                Spacer(Modifier.width(10.dp))
                result?.let { Text(it, color = if (it.startsWith("✓")) C.ok else C.err, fontSize = 13.sp) }
            }
        }

        // ---------- OMDb (IMDb ocjene) ----------
        Spacer(Modifier.height(12.dp))
        Card {
            Text("IMDb ocjene (OMDb ključ)", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = C.text)
            Text("Neobavezno — besplatan ključ sa omdbapi.com (isti kao na računaru).", fontSize = 12.sp, color = C.faint)
            var okey by remember { mutableStateOf(core.settings.omdbKey) }
            var oresult by remember { mutableStateOf<String?>(null) }
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                okey, { okey = it.trim(); oresult = null }, Modifier.fillMaxWidth(), singleLine = true,
                visualTransformation = PasswordVisualTransformation(), placeholder = { Text("Zalijepi ključ") },
                keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
            )
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Button(onClick = {
                    scope.launch {
                        core.settings.omdbKey = okey
                        oresult = if (okey.isBlank()) "Ključ uklonjen" else withContext(Dispatchers.IO) { core.imdb.verify() } ?: "✓ Ključ radi"
                        if (oresult!!.startsWith("✓")) core.library.scan()
                    }
                }) { Text("Sačuvaj i provjeri") }
                Spacer(Modifier.width(10.dp))
                oresult?.let { Text(it, color = if (it.startsWith("✓")) C.ok else C.err, fontSize = 13.sp) }
            }
        }

        // ---------- uređaji ----------
        if (devices.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
            Card {
                Text("Uređaji", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = C.text)
                devices.take(6).forEach { d ->
                    Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.Tv, null, tint = C.dim, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        // naslov ispod imena — u istom redu je dugačak naslov gnječio ime u kolonu slovo-po-slovo
                        Column(Modifier.weight(1f)) {
                            Text("${d.name} · ${d.ip}", color = C.dim, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            d.playing?.let { Text("▶ $it", color = C.accent, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(24.dp))
        Text("Tribe Play $KB_VERSION · podaci u memoriji aplikacije", color = C.faint, fontSize = 11.sp)
        Text("Podatke o filmovima obezbjeđuje TMDB. Ovaj proizvod koristi TMDB API, ali ga TMDB ne podržava niti potvrđuje.", color = C.faint, fontSize = 11.sp)
    }
}

@Composable
private fun Card(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(C.surface)
            .border(1.dp, C.border, RoundedCornerShape(14.dp)).padding(16.dp),
        content = content
    )
}

/** Red provjere: ✓ (urađeno) / ! (treba) / › (ne može se provjeriti — samo otvori podešavanje). */
@Composable
private fun Check(title: String, sub: String, ok: Boolean?, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable(onClick = onClick).padding(vertical = 10.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        val (icon, tint) = when (ok) {
            true -> Icons.Outlined.CheckCircle to C.ok
            false -> Icons.Outlined.ErrorOutline to C.warn
            null -> Icons.Outlined.ChevronRight to C.dim
        }
        Icon(icon, null, tint = tint)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = C.text, fontSize = 15.sp)
            Text(sub, color = C.faint, fontSize = 12.sp)
        }
        if (ok == false) Text("Podesi", color = C.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    }
}


/** Adresa sa dugmadima Kopiraj i Otvori. */
@Composable
private fun LinkRow(label: String, url: String, canOpen: Boolean) {
    val ctx = LocalContext.current
    val clip = androidx.compose.ui.platform.LocalClipboardManager.current
    var copied by remember(url) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(top = 10.dp)) {
        Text(label, fontSize = 11.sp, color = C.faint)
        Text(url, fontFamily = FontFamily.Monospace, color = C.accent, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Row {
            TextButton(onClick = { clip.setText(androidx.compose.ui.text.AnnotatedString(url)); copied = true }) { Text(if (copied) "✓ Kopirano" else "Kopiraj") }
            if (canOpen) TextButton(onClick = {
                runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            }) { Text("Otvori") }
        }
    }
}


private fun gbText(b: Long): String = when {
    b >= 1L shl 30 -> String.format(java.util.Locale.US, "%.1f GB", b / (1L shl 30).toDouble()).replace('.', ',')
    b >= 1L shl 20 -> (b / (1L shl 20)).toString() + " MB"
    else -> (b / 1024).toString() + " KB"
}
