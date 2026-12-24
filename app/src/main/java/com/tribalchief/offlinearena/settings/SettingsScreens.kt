package com.tribalchief.offlinearena.settings

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.tribalchief.offlinearena.core.ui.*
import com.tribalchief.offlinearena.domain.GameType
import com.tribalchief.offlinearena.navigation.BoardThemes
import com.tribalchief.offlinearena.navigation.GameArt
import java.text.DateFormat
import java.util.Date

@Composable
private fun Group(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
        SectionLabel(title, Modifier.padding(start = 6.dp))
        Column(Modifier.fillMaxWidth().panel(RoundedCornerShape(22.dp)).padding(16.dp), Arrangement.spacedBy(14.dp), content = content)
    }
}

@Composable
private fun Toggle(icon: ImageVector, title: String, text: String, on: Boolean, onChange: (Boolean) -> Unit) {
    val k by animateFloatAsState(if (on) 1f else 0f)
    Row(Modifier.fillMaxWidth().pressable(role = Role.Switch, label = title) { onChange(!on) }, Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(24.dp), tint = Arena.Emerald)
        Column(Modifier.weight(1f)) { Text(title, style = MaterialTheme.typography.titleMedium, color = Arena.Text); Text(text, style = MaterialTheme.typography.bodySmall, color = Arena.Muted) }
        Canvas(Modifier.size(50.dp, 30.dp)) {
            val r = size.height / 2
            drawRoundRect(lerp(Arena.Line, Arena.EmeraldDeep, k), cornerRadius = CornerRadius(r)); drawCircle(lerp(Arena.Muted, Color.White, k), r * 0.74f, Offset(r + (size.width - 2 * r) * k, r))
        }
    }
}

@Composable
fun SettingsScreen(onBack: () -> Unit) {
    val services = LocalServices.current
    val s by services.settings.settings.collectAsState()
    var name by remember { mutableStateOf(services.settings.settings.value.playerName) }
    var licences by remember { mutableStateOf(false) }
    val set = services.settings::update
    ArenaBackground {
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing), horizontalAlignment = Alignment.CenterHorizontally) {
            ScreenHeader("Settings", onBack)
            Column(Modifier.widthIn(max = 600.dp).verticalScroll(rememberScrollState()).padding(18.dp, 4.dp), Arrangement.spacedBy(18.dp)) {
                Group("Player") {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        Avatar(s.avatar, name.ifBlank { "P" }, 56.dp)
                        BasicTextField(
                            name, { v -> name = v.filter { !it.isISOControl() }.take(18); set { it.copy(playerName = name.trim().ifEmpty { "Player" }) } },
                            Modifier.weight(1f).panel(RoundedCornerShape(14.dp), Arena.Floor).padding(14.dp), singleLine = true,
                            textStyle = MaterialTheme.typography.titleMedium.copy(color = Arena.Text), cursorBrush = SolidColor(Arena.Emerald),
                            decorationBox = { inner -> if (name.isEmpty()) Text("Your name", style = MaterialTheme.typography.titleMedium, color = Arena.Muted); inner() },
                        )
                    }
                    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                        AvatarColors.indices.forEach { i -> Box(Modifier.pressable(label = "Avatar ${i + 1}") { set { it.copy(avatar = i) } }.border(2.dp, if (i == s.avatar) Arena.Text else Color.Transparent, CircleShape).padding(4.dp)) { Avatar(i, "", 27.dp) } }
                    }
                    Text("Friends see this name over Bluetooth. It is stored only on this phone.", style = MaterialTheme.typography.bodySmall, color = Arena.Muted)
                }
                Group("Feel") {
                    Toggle(ArenaIcons.Sound, "Sound effects", "Moves, dice, cushions and pockets", s.sound) { v -> set { it.copy(sound = v) } }
                    Toggle(ArenaIcons.Haptic, "Haptic feedback", "Short vibrations on touches and hits", s.haptics) { v -> set { it.copy(haptics = v) } }
                }
                Group("Chess board") { BoardThemes(s.chessTheme) { t -> set { it.copy(chessTheme = t) } } }
                Group("Pool cloth") { Segmented(listOf(0, 1), s.poolCloth, { v -> set { it.copy(poolCloth = v) } }, accent = if (s.poolCloth == 0) Color(0xFF2FAE7C) else Color(0xFF4F9DE8)) { if (it == 0) "Green" else "Blue" } }
                Group("About") {
                    Text("Offline Arena works without internet, has no ads, no account and no tracking.", style = MaterialTheme.typography.bodyMedium, color = Arena.Text)
                    ArenaButton("Licences", { licences = true }, Modifier.fillMaxWidth(), ArenaIcons.Info, ButtonKind.QUIET)
                }
                Box(Modifier.height(16.dp))
            }
        }
    }
    if (licences) ArenaDialog(
        "Licences",
        "Chess is played by Stockfish 16, © 2004–2023 The Stockfish developers, free software under the GNU General Public License version 3. Its unmodified source code and the licence text are part of this app's repository at github.com/Your-Tribal-Chief/Chess, and this app is distributed under the same licence.\n\nThe evaluation network nn-5af11540bbfe is published under CC0.\n\nRed Hat Display and Red Hat Text are used under the SIL Open Font License 1.1.",
        "Close", { licences = false }, { licences = false }, cancel = "",
    )
}

@Composable
fun HistoryScreen(onBack: () -> Unit) {
    val services = LocalServices.current
    val matches by services.history.matches.collectAsState(emptyList())
    var clear by remember { mutableStateOf(false) }
    ArenaBackground {
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing), horizontalAlignment = Alignment.CenterHorizontally) {
            ScreenHeader("Match history", onBack) { if (matches.isNotEmpty()) RoundIcon(ArenaIcons.Close, "Clear history", { clear = true }) }
            LazyColumn(Modifier.widthIn(max = 640.dp).padding(horizontal = 18.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                item {
                    Column(Modifier.fillMaxWidth().panel(RoundedCornerShape(22.dp)).padding(16.dp), Arrangement.spacedBy(12.dp)) {
                        GameType.entries.forEach { g ->
                            val own = matches.filter { it.game == g }
                            val w = own.count { it.result == MatchResult.WIN }; val d = own.count { it.result == MatchResult.DRAW }; val l = own.size - w - d
                            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                                    Text(g.title, style = MaterialTheme.typography.titleSmall, color = Arena.Text)
                                    Text(if (own.isEmpty()) "Not played yet" else "$w won · $d drawn · $l lost", style = MaterialTheme.typography.bodySmall, color = Arena.Muted)
                                }
                                Canvas(Modifier.fillMaxWidth().height(8.dp)) {
                                    val r = CornerRadius(size.height / 2); drawRoundRect(Arena.Line, cornerRadius = r)
                                    if (own.isNotEmpty()) { val a = size.width * w / own.size; val b = size.width * d / own.size
                                        drawRoundRect(Arena.Coral, cornerRadius = r); if (w + d > 0) drawRoundRect(Arena.Muted, Offset.Zero, Size(a + b, size.height), r); if (w > 0) drawRoundRect(Arena.Emerald, Offset.Zero, Size(a, size.height), r) }
                                }
                            }
                        }
                    }
                }
                if (matches.isEmpty()) item { Text("Finished matches will be listed here.", Modifier.padding(12.dp), style = MaterialTheme.typography.bodyLarge, color = Arena.Muted) }
                items(matches) { m ->
                    val tint = when (m.result) { MatchResult.WIN -> Arena.Emerald; MatchResult.DRAW -> Arena.Muted; MatchResult.LOSS -> Arena.Coral }
                    Row(Modifier.fillMaxWidth().panel(RoundedCornerShape(18.dp)).padding(10.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                        GameArt(m.game, Modifier.size(58.dp, 50.dp))
                        Column(Modifier.weight(1f)) { Text(m.opponent, style = MaterialTheme.typography.titleMedium, color = Arena.Text, maxLines = 1); Text("${m.reason} · ${DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(m.time))}", style = MaterialTheme.typography.bodySmall, color = Arena.Muted, maxLines = 1) }
                        Chip(when (m.result) { MatchResult.WIN -> "Won"; MatchResult.DRAW -> "Draw"; MatchResult.LOSS -> "Lost" }, color = tint)
                    }
                }
                item { Box(Modifier.height(20.dp)) }
            }
        }
    }
    if (clear) ArenaDialog("Clear match history?", "All results and statistics on this phone are deleted.", "Clear", { clear = false; services.history.clear() }, { clear = false }, danger = true)
}
