package com.tribalchief.offlinearena.navigation

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tribalchief.offlinearena.core.net.ClientPhase
import com.tribalchief.offlinearena.core.net.LobbyInfo
import com.tribalchief.offlinearena.core.ui.*
import com.tribalchief.offlinearena.domain.GameType

private val Blue = Color(0xFF7FB4FF)

@Composable
fun LobbyScreen(c: ArenaController, preset: GameType?) {
    val bt = c.services.bluetooth
    val status by bt.status.collectAsState()
    var game by remember { mutableStateOf(preset ?: GameType.CHESS) }
    var players by remember { mutableStateOf(game.playerCounts.first()) }
    LaunchedEffect(Unit) { bt.refresh() }
    ArenaBackground(GameTone(Blue, Color(0xFF10233F), Color(0xFF2C5DA8))) {
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing), horizontalAlignment = Alignment.CenterHorizontally) {
            ScreenHeader("Bluetooth lobby", { c.back() }) { Chip(if (status == BluetoothStatus.READY) "Ready" else "Not ready", color = if (status == BluetoothStatus.READY) Arena.Emerald else Arena.Coral, icon = ArenaIcons.Bluetooth) }
            Column(Modifier.widthIn(max = 600.dp).verticalScroll(rememberScrollState()).padding(18.dp, 4.dp), Arrangement.spacedBy(14.dp)) {
                if (status != BluetoothStatus.READY) StatusCard(status) { bt.resolveStatus() }
                else AnimatedContent(c.lobby, contentKey = { it::class }) { mode ->
                    when (mode) {
                        LobbyMode.Choose -> Choose(c, game, players, { game = it; players = it.playerCounts.first() }, { players = it })
                        is LobbyMode.Hosting -> { val info by mode.host.lobby.collectAsState(); Waiting(c, info, 0, null) }
                        is LobbyMode.Joining -> {
                            val phase by mode.client.phase.collectAsState()
                            when (val p = phase) {
                                is ClientPhase.Lobby -> Waiting(c, p.info, p.seat) { mode.client.setReady(it) }
                                else -> Connecting(mode.device) { c.closeLobby() }
                            }
                        }
                    }
                }
            }
        }
    }
    c.lobbyError?.let { ArenaDialog("Could not connect", it, "OK", { c.lobbyError = null }, { c.lobbyError = null }, cancel = "") }
}

@Composable
private fun Radar(modifier: Modifier, icon: ImageVector) {
    val t by Loop(2600)
    Box(modifier, Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) { for (i in 0..2) { val k = (t + i / 3f) % 1f; drawCircle(Blue.copy(alpha = (1 - k) * 0.55f), size.minDimension / 2 * (0.25f + 0.75f * k), Offset(size.width / 2, size.height / 2), style = Stroke(2.dp.toPx())) }; drawCircle(Blue.copy(alpha = 0.18f), size.minDimension * 0.17f) }
        Icon(icon, null, Modifier.size(34.dp), tint = Blue)
    }
}

@Composable
private fun StatusCard(status: BluetoothStatus, onFix: () -> Unit) {
    val (title, text, action) = when (status) {
        BluetoothStatus.UNAVAILABLE -> Triple("No Bluetooth here", "This device has no Bluetooth, so multiplayer is not available. All games still work against the computer.", null)
        BluetoothStatus.OFF -> Triple("Bluetooth is off", "Turn it on to connect to phones next to you. No internet or Wi-Fi is used.", "Turn on Bluetooth")
        BluetoothStatus.NEEDS_PERMISSION -> Triple("Allow nearby devices", "The app needs this permission to find your friend's phone and connect to it. It is used for nothing else.", "Allow")
        BluetoothStatus.PERMISSION_BLOCKED -> Triple("Permission is blocked", "Android no longer asks. Open the app settings and allow Nearby devices (or Location on Android 11 and older).", "Open app settings")
        BluetoothStatus.NEEDS_LOCATION -> Triple("Turn on location", "Android 11 and older only finds nearby Bluetooth phones while location is on. The app does not read your position.", "Open location settings")
        BluetoothStatus.READY -> Triple("", "", null)
    }
    Column(Modifier.fillMaxWidth().panel(RoundedCornerShape(24.dp)).padding(22.dp), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
        Radar(Modifier.size(150.dp), ArenaIcons.Bluetooth)
        Text(title, style = MaterialTheme.typography.headlineSmall, color = Arena.Text, textAlign = TextAlign.Center)
        Text(text, style = MaterialTheme.typography.bodyLarge, color = Arena.Muted, textAlign = TextAlign.Center)
        if (action != null) ArenaButton(action, onFix, Modifier.fillMaxWidth(), accent = Blue)
    }
}

@Composable
private fun Choose(c: ArenaController, game: GameType, players: Int, onGame: (GameType) -> Unit, onPlayers: (Int) -> Unit) {
    val bt = c.services.bluetooth
    val devices by bt.devices.collectAsState(); val scanning by bt.scanning.collectAsState()
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Column(Modifier.fillMaxWidth().panel(RoundedCornerShape(24.dp)).padding(16.dp), Arrangement.spacedBy(12.dp)) {
            Heading(ArenaIcons.Host, "Host a game", "Others join you. Your phone runs the match.")
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(7.dp)) {
                GameType.entries.forEach { g ->
                    Column(Modifier.weight(1f).pressable(label = g.title) { onGame(g) }.panel(RoundedCornerShape(16.dp), if (g == game) g.tone.deep else Arena.Floor, if (g == game) g.tone.accent else Arena.Line).padding(vertical = 7.dp), Arrangement.spacedBy(4.dp), Alignment.CenterHorizontally) {
                        GameArt(g, Modifier.size(46.dp, 40.dp)); Text(if (g == GameType.POOL) "Pool" else if (g == GameType.TICTACTOE) "Tic Tac" else g.title, style = MaterialTheme.typography.labelSmall, color = if (g == game) Color.White else Arena.Muted, maxLines = 1)
                    }
                }
            }
            if (game.playerCounts.size > 1) Segmented(game.playerCounts, players, onPlayers, accent = game.tone.accent) { "$it players" }
            ArenaButton("Host ${game.title}", { c.host(game, players) }, Modifier.fillMaxWidth(), ArenaIcons.Host, accent = game.tone.accent)
        }
        Column(Modifier.fillMaxWidth().panel(RoundedCornerShape(24.dp)).padding(16.dp), Arrangement.spacedBy(10.dp)) {
            Heading(ArenaIcons.Phone, "Join a game", "Choose the phone that is hosting.")
            devices.forEach { d ->
                Row(Modifier.fillMaxWidth().pressable(label = "Join ${d.name}") { c.join(d) }.panel(RoundedCornerShape(16.dp), Arena.Floor).padding(12.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                    Icon(ArenaIcons.Phone, null, Modifier.size(22.dp), tint = Blue)
                    Column(Modifier.weight(1f)) { Text(d.name, style = MaterialTheme.typography.titleMedium, color = Arena.Text, maxLines = 1, overflow = TextOverflow.Ellipsis); Text(if (d.paired) "Paired" else "Nearby", style = MaterialTheme.typography.bodySmall, color = Arena.Muted) }
                    Text("Join", style = MaterialTheme.typography.titleSmall, color = Blue)
                }
            }
            if (devices.isEmpty()) Text("No phones yet. Search for nearby phones, or pair them once in Android's Bluetooth settings.", style = MaterialTheme.typography.bodyMedium, color = Arena.Muted)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ArenaButton(if (scanning) "Stop searching" else "Search nearby", { if (scanning) bt.stopScan() else bt.startScan() }, Modifier.weight(1f), ArenaIcons.Search, ButtonKind.QUIET)
                if (scanning) ThinkingDots(Blue)
            }
        }
    }
}

@Composable
private fun Heading(icon: ImageVector, title: String, text: String) {
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(26.dp), tint = Blue)
        Column { Text(title, style = MaterialTheme.typography.titleLarge, color = Arena.Text); Text(text, style = MaterialTheme.typography.bodySmall, color = Arena.Muted) }
    }
}

@Composable
private fun Connecting(device: String, onCancel: () -> Unit) {
    Column(Modifier.fillMaxWidth().panel(RoundedCornerShape(24.dp)).padding(22.dp), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
        Radar(Modifier.size(170.dp), ArenaIcons.Phone)
        Text("Connecting to $device", style = MaterialTheme.typography.headlineSmall, color = Arena.Text, textAlign = TextAlign.Center)
        Text("Accept the pairing request if one appears on either phone.", style = MaterialTheme.typography.bodyMedium, color = Arena.Muted, textAlign = TextAlign.Center)
        ArenaButton("Cancel", onCancel, Modifier.fillMaxWidth(), kind = ButtonKind.QUIET)
    }
}

/** Shared waiting room. [onReady] is null for the host. */
@Composable
private fun Waiting(c: ArenaController, info: LobbyInfo, seat: Int, onReady: ((Boolean) -> Unit)?) {
    val tone = info.game.tone
    val settings by c.services.settings.settings.collectAsState()
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth().panel(RoundedCornerShape(24.dp), tone.deep, tone.accent.copy(alpha = 0.6f)).padding(12.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            GameArt(info.game, Modifier.size(110.dp, 90.dp))
            Column { Text(info.game.title, style = MaterialTheme.typography.headlineSmall, color = Color.White); Text("${info.connectedCount} of ${info.capacity} connected", style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = 0.8f)) }
        }
        info.slots.forEach { s ->
            Row(Modifier.fillMaxWidth().panel(RoundedCornerShape(18.dp), if (s.seat == seat) Arena.PanelHigh else Arena.Panel).padding(12.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                if (s.connected) Avatar(if (s.seat == seat) settings.avatar else s.seat + 1, s.name ?: "?", 40.dp) else Radar(Modifier.size(40.dp), ArenaIcons.Bluetooth)
                Column(Modifier.weight(1f)) {
                    Text(if (s.connected) (s.name ?: "Player") + (if (s.seat == seat) " (you)" else "") else "Waiting for a player", style = MaterialTheme.typography.titleMedium, color = if (s.connected) Arena.Text else Arena.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(role(info.game, s.seat, info.capacity), style = MaterialTheme.typography.bodySmall, color = Arena.Muted)
                }
                if (s.connected) Chip(if (s.seat == 0) "Host" else if (s.ready) "Ready" else "Not ready", color = if (s.ready) Arena.Emerald else Arena.Muted, icon = if (s.ready) ArenaIcons.Check else null)
            }
        }
        if (onReady == null) {
            ArenaButton("Start game", { c.startHosted() }, Modifier.fillMaxWidth(), ArenaIcons.Play, enabled = info.everyoneReady, accent = tone.accent)
            if (info.connectedCount < info.capacity) {
                Text("New phones can only find you while you are visible.", Modifier.fillMaxWidth(), style = MaterialTheme.typography.bodySmall, color = Arena.Muted, textAlign = TextAlign.Center)
                ArenaButton("Make this phone visible", { c.services.bluetooth.makeDiscoverable() }, Modifier.fillMaxWidth(), ArenaIcons.Search, ButtonKind.QUIET)
            }
        } else {
            val ready = info.slots.getOrNull(seat)?.ready == true
            ArenaButton(if (ready) "Not ready yet" else "I'm ready", { onReady(!ready) }, Modifier.fillMaxWidth(), if (ready) null else ArenaIcons.Check, if (ready) ButtonKind.QUIET else ButtonKind.PRIMARY, accent = tone.accent)
            if (ready) Text("Waiting for the host to start", Modifier.fillMaxWidth(), style = MaterialTheme.typography.bodySmall, color = Arena.Muted, textAlign = TextAlign.Center)
        }
        ArenaButton("Disconnect", { c.closeLobby() }, Modifier.fillMaxWidth(), ArenaIcons.Close, ButtonKind.QUIET)
    }
}

private fun role(g: GameType, seat: Int, players: Int): String = when (g) {
    GameType.CHESS -> if (seat == 0) "White" else "Black"
    GameType.LUDO -> com.tribalchief.offlinearena.games.ludo.LudoNames[com.tribalchief.offlinearena.games.ludo.LudoRules.colors(players)[seat]]
    GameType.CARROM -> if (seat % 2 == 0) "White" + (if (players == 4) " team" else "") else "Black" + (if (players == 4) " team" else "")
    GameType.POOL -> if (seat == 0) "Breaks first" else "Second"
    GameType.TICTACTOE -> if (seat == 0) "Plays X" else "Plays O"
}
