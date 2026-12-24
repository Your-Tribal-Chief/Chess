package com.tribalchief.offlinearena.navigation

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.tribalchief.offlinearena.core.ui.*
import com.tribalchief.offlinearena.domain.Difficulty
import com.tribalchief.offlinearena.domain.GameType
import com.tribalchief.offlinearena.domain.RulesText
import com.tribalchief.offlinearena.games.chess.ChessThemes

@Composable
private fun Option(label: String, content: @Composable () -> Unit) = Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(7.dp)) { SectionLabel(label, Modifier.padding(start = 4.dp)); content() }

@Composable
fun SetupScreen(c: ArenaController, game: GameType) {
    val store = c.services.settings
    val settings by store.settings.collectAsState()
    val tone = game.tone
    var level by remember { mutableStateOf(store.settings.value.difficultyOf(game)) }
    var opponents by remember { mutableStateOf(3) }
    var side by remember { mutableStateOf(0) }
    var cpuFirst by remember { mutableStateOf(false) }

    val options = @Composable { m: Modifier ->
        Column(m, Arrangement.spacedBy(15.dp)) {
            Option("Computer strength") {
                Segmented(Difficulty.entries, level, { level = it }, accent = tone.accent) { it.label }
                Text(describe(game, level), Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.bodySmall, color = Arena.Muted)
            }
            when (game) {
                GameType.CHESS -> {
                    Option("Your pieces") { Segmented(listOf(0, 1, 2), side, { side = it }, accent = tone.accent) { listOf("White", "Black", "Random")[it] } }
                    Option("Board") { BoardThemes(settings.chessTheme) { t -> store.update { it.copy(chessTheme = t) } } }
                }
                GameType.LUDO -> Option("Opponents") { Segmented(listOf(1, 2, 3), opponents, { opponents = it }, accent = tone.accent) { if (it == 1) "1 computer" else "$it computers" } }
                GameType.TICTACTOE -> {
                    Option("Your mark") { Segmented(listOf(0, 1), side, { side = it }, accent = tone.accent) { if (it == 0) "X" else "O" } }
                    Option("Who starts") { Segmented(listOf(false, true), cpuFirst, { cpuFirst = it }, accent = tone.accent) { if (it) "Computer" else "You" } }
                }
                GameType.POOL -> {
                    Option("Who breaks") { Segmented(listOf(false, true), cpuFirst, { cpuFirst = it }, accent = tone.accent) { if (it) "Computer" else "You" } }
                    Option("Cloth") { Segmented(listOf(0, 1), settings.poolCloth, { v -> store.update { it.copy(poolCloth = v) } }, accent = if (settings.poolCloth == 0) Color(0xFF2FAE7C) else Color(0xFF4F9DE8)) { if (it == 0) "Green" else "Blue" } }
                }
                GameType.CARROM -> Unit
            }
            ArenaButton("Play vs computer", { c.startComputer(game, ComputerOptions(level, opponents, side, cpuFirst)) }, Modifier.fillMaxWidth().padding(top = 4.dp), ArenaIcons.Cpu, accent = tone.accent)
            ArenaButton("Play over Bluetooth", { c.open(Screen.Lobby(game)) }, Modifier.fillMaxWidth(), ArenaIcons.Bluetooth, ButtonKind.QUIET)
        }
    }
    ArenaBackground(tone) {
        BoxWithConstraints(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
            val wide = maxWidth > maxHeight
            Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                ScreenHeader(game.title, { c.back() }) { RoundIcon(ArenaIcons.Info, "Game rules", { c.open(Screen.Rules(game)) }) }
                if (wide) Row(Modifier.fillMaxSize().padding(horizontal = 24.dp), Arrangement.spacedBy(24.dp), Alignment.CenterVertically) {
                    GameArt(game, Modifier.weight(1f).fillMaxHeight(0.8f)); options(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(vertical = 8.dp))
                } else Column(Modifier.widthIn(max = 560.dp).verticalScroll(rememberScrollState()).padding(horizontal = 18.dp), Arrangement.spacedBy(10.dp), Alignment.CenterHorizontally) {
                    GameArt(game, Modifier.fillMaxWidth().height(210.dp))
                    Text(game.tagline, style = MaterialTheme.typography.bodyLarge, color = Arena.Muted, textAlign = TextAlign.Center)
                    options(Modifier.fillMaxWidth().padding(vertical = 8.dp))
                }
            }
        }
    }
}

private fun describe(g: GameType, d: Difficulty): String = when (g) {
    GameType.CHESS -> when (d) { Difficulty.EASY -> "Stockfish held back to beginner level"; Difficulty.MEDIUM -> "Stockfish at club player level, about 1900"; Difficulty.HARD -> "Stockfish at full strength. Expect to lose." }
    GameType.LUDO -> when (d) { Difficulty.EASY -> "Moves without a plan"; Difficulty.MEDIUM -> "Captures and looks for safe squares"; Difficulty.HARD -> "Weighs every roll that could come next" }
    GameType.TICTACTOE -> when (d) { Difficulty.EASY -> "Makes mistakes"; Difficulty.MEDIUM -> "Sees threats, but not every trap"; Difficulty.HARD -> "Cannot be beaten" }
    else -> when (d) { Difficulty.EASY -> "Simple shots, shaky aim"; Difficulty.MEDIUM -> "Steady aim, picks good chances"; Difficulty.HARD -> "Plays out dozens of shots before choosing" }
}

@Composable
fun BoardThemes(selected: Int, onSelect: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) {
        ChessThemes.forEachIndexed { i, t ->
            val on = i == selected; val shape = RoundedCornerShape(16.dp)
            Row(Modifier.weight(1f).pressable { onSelect(i) }.panel(shape, Arena.Floor).border(if (on) 2.dp else 0.dp, if (on) Arena.Emerald else Color.Transparent, shape).padding(8.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                Canvas(Modifier.size(40.dp)) {
                    drawRoundRect(t.frame, cornerRadius = androidx.compose.ui.geometry.CornerRadius(8.dp.toPx())); val k = size.width * 0.21f; val o = size.width * 0.08f
                    for (r in 0..3) for (f in 0..3) drawRect(Brush.linearGradient(listOf(if ((r + f) % 2 == 0) t.light else t.dark, if ((r + f) % 2 == 0) t.light else t.dark)), Offset(o + f * k, o + r * k), Size(k, k))
                }
                Text(if (i == 0) "Wooden" else "Emerald", style = MaterialTheme.typography.titleSmall, color = if (on) Arena.Text else Arena.Muted)
            }
        }
    }
}

@Composable
fun RulesScreen(game: GameType, onBack: () -> Unit) {
    ArenaBackground(game.tone) {
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing), horizontalAlignment = Alignment.CenterHorizontally) {
            ScreenHeader("${game.title} rules", onBack)
            Column(Modifier.widthIn(max = 640.dp).verticalScroll(rememberScrollState()).padding(18.dp, 4.dp), Arrangement.spacedBy(10.dp)) {
                RulesText.of(game).forEach { (h, t) ->
                    Column(Modifier.fillMaxWidth().panel(RoundedCornerShape(18.dp), Arena.Panel.copy(alpha = 0.85f)).padding(16.dp), Arrangement.spacedBy(5.dp)) {
                        Text(h, style = MaterialTheme.typography.titleMedium, color = game.tone.accent); Text(t, style = MaterialTheme.typography.bodyLarge, color = Arena.Text)
                    }
                }
                Box(Modifier.height(20.dp))
            }
        }
    }
}
