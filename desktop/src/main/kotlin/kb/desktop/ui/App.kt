package kb.desktop.ui

import androidx.compose.animation.*
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kb.core.ServerState
import kb.core.Net
import kb.desktop.AppState
import kb.desktop.Screen
import kb.desktop.Selection

@Composable
fun App(s: AppState, logo: Painter) {
    KbTheme {
        Row(Modifier.fillMaxSize().background(C.bg)) {
            Sidebar(s, logo)
            Box(Modifier.weight(1f).fillMaxHeight()) {
                when (s.screen) {
                    Screen.MOVIES, Screen.SHOWS, Screen.UNMATCHED -> LibraryScreen(s)
                    Screen.CLEANUP -> CleanupScreen(s)
                    Screen.FOLDERS -> FoldersScreen(s)
                    Screen.DEVICES -> DevicesScreen(s)
                    Screen.SETTINGS -> SettingsScreen(s)
                }
                DetailOverlay(s)
                s.fixTarget?.let { FixDialog(s, it) }
                s.sendTarget?.let { SendDialog(s, it) }
                if (s.confirmDelete) DeleteDialog(s)
                s.deleting?.let { msg ->
                    Box(Modifier.fillMaxSize().background(C.scrim), contentAlignment = Alignment.Center) {
                        Text(msg, fontSize = 15.sp, color = C.text)
                    }
                }
                TransfersPanel(s, Modifier.align(Alignment.BottomEnd))
                Toast(s.toast, Modifier.align(Alignment.BottomCenter))
            }
        }
    }
}

@Composable
private fun Sidebar(s: AppState, logo: Painter) {
    val serverState by s.core.server.state.collectAsState()
    Column(
        Modifier.width(236.dp).fillMaxHeight().background(C.panel)
            .padding(horizontal = 14.dp, vertical = 18.dp)
    ) {
        Row(Modifier.padding(start = 6.dp, bottom = 26.dp), verticalAlignment = Alignment.CenterVertically) {
            Image(logo, null, Modifier.size(34.dp))
            Spacer(Modifier.width(11.dp))
            Column {
                Text("Tribe Play", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = C.text)
                Text("media server", fontSize = 11.sp, color = C.faint)
            }
        }
        SectionLabel("Biblioteka", Modifier.padding(start = 10.dp, bottom = 6.dp))
        NavItem(Icons.Outlined.Movie, "Filmovi", s.movies.size.takeIf { it > 0 }?.toString(), s.screen == Screen.MOVIES) { s.screen = Screen.MOVIES }
        NavItem(Icons.Outlined.Tv, "Serije", s.shows.size.takeIf { it > 0 }?.toString(), s.screen == Screen.SHOWS) { s.screen = Screen.SHOWS }
        if (s.unmatchedCount > 0 || s.screen == Screen.UNMATCHED) {
            NavItem(Icons.AutoMirrored.Outlined.HelpOutline, "Neprepoznato", s.unmatchedCount.toString(), s.screen == Screen.UNMATCHED, badge = C.warn) {
                s.screen = Screen.UNMATCHED
            }
        }
        NavItem(Icons.Outlined.DeleteSweep, "Pregled i brisanje", null, s.screen == Screen.CLEANUP) { s.screen = Screen.CLEANUP }
        Spacer(Modifier.height(18.dp))
        SectionLabel("Server", Modifier.padding(start = 10.dp, bottom = 6.dp))
        NavItem(Icons.Outlined.FolderOpen, "Folderi", s.folders.size.takeIf { it > 0 }?.toString(), s.screen == Screen.FOLDERS) { s.screen = Screen.FOLDERS }
        val devCount = s.core.devices.list.collectAsState().value.count { System.currentTimeMillis() - it.lastSeen < 10 * 60_000 }
        NavItem(Icons.Outlined.Cast, "Uređaji", devCount.takeIf { it > 0 }?.toString(), s.screen == Screen.DEVICES) { s.screen = Screen.DEVICES }
        NavItem(Icons.Outlined.Settings, "Podešavanja", null, s.screen == Screen.SETTINGS) { s.screen = Screen.SETTINGS }

        Spacer(Modifier.weight(1f))
        ServerCard(s, serverState)
    }
}

@Composable
private fun NavItem(icon: ImageVector, label: String, count: String?, selected: Boolean, badge: Color? = null, onClick: () -> Unit) {
    val src = remember { MutableInteractionSource() }
    val hover by src.collectIsHoveredAsState()
    val bg = when {
        selected -> C.surfaceHi
        hover -> C.surface
        else -> Color.Transparent
    }
    Row(
        Modifier.fillMaxWidth().height(38.dp).clip(R8).background(bg)
            .hoverable(src).clickable(interactionSource = src, indication = null, onClick = onClick).hand()
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.width(3.dp).height(16.dp).clip(CircleShape).background(if (selected) C.accent else Color.Transparent))
        Spacer(Modifier.width(9.dp))
        Icon(icon, null, Modifier.size(19.dp), tint = if (selected) C.accent else C.dim)
        Spacer(Modifier.width(12.dp))
        Text(label, Modifier.weight(1f), fontSize = 14.sp, color = if (selected) C.text else C.dim,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
        if (count != null) {
            Text(
                count,
                Modifier.clip(R6).background(badge?.copy(alpha = 0.16f) ?: Color.Transparent).padding(horizontal = 6.dp, vertical = 1.dp),
                fontSize = 12.sp, color = badge ?: C.faint, fontWeight = FontWeight.Medium
            )
        }
    }
    Spacer(Modifier.height(2.dp))
}

@Composable
private fun ServerCard(s: AppState, st: ServerState) {
    val (color, title) = when (st) {
        is ServerState.Running -> C.ok to "Server radi"
        is ServerState.Failed -> C.err to "Server ne radi"
        ServerState.Stopped -> C.faint to "Server zaustavljen"
    }
    val ip = remember { Net.lanAddresses().firstOrNull() ?: "—" }
    Column(
        Modifier.fillMaxWidth().clip(R10).background(C.surface).border(1.dp, C.border, R10)
            .clickable { s.screen = Screen.DEVICES }.hand().padding(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Dot(color)
            Spacer(Modifier.width(8.dp))
            Text(title, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = C.text)
        }
        Spacer(Modifier.height(6.dp))
        when (st) {
            is ServerState.Running -> {
                Text("$ip:${st.port}", fontSize = 12.sp, color = C.dim, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace)
                Spacer(Modifier.height(2.dp))
                Text(if (s.dlna) "DLNA vidljiv kao „${s.serverName}”" else "DLNA isključen", fontSize = 11.sp, color = C.faint, maxLines = 2)
            }
            is ServerState.Failed -> Text(st.message, fontSize = 12.sp, color = C.err)
            ServerState.Stopped -> Text("—", fontSize = 12.sp, color = C.faint)
        }
    }
}

@Composable
private fun DetailOverlay(s: AppState) {
    val sel = s.selection
    var last by remember { mutableStateOf<Selection?>(null) }
    if (sel != null) last = sel
    AnimatedVisibility(sel != null, enter = fadeIn(), exit = fadeOut()) {
        Box(Modifier.fillMaxSize().background(C.scrim).clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { s.selection = null })
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterEnd) {
        AnimatedVisibility(
            sel != null,
            enter = slideInHorizontally { it / 5 } + fadeIn(),
            exit = slideOutHorizontally { it / 5 } + fadeOut(),
        ) {
            when (val l = last) {
                is Selection.OfMovie -> MovieDetail(s, l.id)
                is Selection.OfShow -> ShowDetail(s, l.id)
                null -> {}
            }
        }
    }
}

@Composable
private fun Toast(msg: String?, modifier: Modifier) {
    var last by remember { mutableStateOf("") }
    if (msg != null) last = msg
    AnimatedVisibility(msg != null, modifier.padding(bottom = 28.dp), enter = fadeIn() + slideInVertically { it / 2 }, exit = fadeOut()) {
        Row(
            Modifier.clip(R10).background(C.surfaceTop).border(1.dp, C.borderHi, R10).padding(horizontal = 18.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Outlined.CheckCircle, null, Modifier.size(18.dp), tint = C.accent)
            Spacer(Modifier.width(10.dp))
            Text(last, fontSize = 13.sp, color = C.text)
        }
    }
}
