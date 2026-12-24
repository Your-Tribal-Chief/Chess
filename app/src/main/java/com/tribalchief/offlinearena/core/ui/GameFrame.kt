package com.tribalchief.offlinearena.core.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tribalchief.offlinearena.domain.GameOutcome
import com.tribalchief.offlinearena.domain.GameType
import com.tribalchief.offlinearena.domain.MatchView
import com.tribalchief.offlinearena.domain.Seat
import com.tribalchief.offlinearena.domain.SeatKind

class MenuAction(val label: String, val icon: ImageVector, val enabled: Boolean = true, val danger: Boolean = false, val onClick: () -> Unit)

/** What the frame around a board has to know about the running match. */
class FrameInfo(
    val type: GameType,
    val view: MatchView<*, *>,
    val online: Boolean,
    val isHost: Boolean,
    val localSeats: List<Int>,
    val subtitle: String,
    val onLeave: () -> Unit,
    /** True while the player is asked whether to leave. */
    val leaving: Boolean = false,
    val onAskLeave: (Boolean) -> Unit = {},
    val onNewGame: () -> Unit,
    val onRules: () -> Unit,
    val onDismissNotice: () -> Unit,
    val onRetryAi: () -> Unit,
)

/**
 * Common stage of all games: header, opponents above the board, the local player and the controls
 * below it. In landscape the panels move to the sides so the board keeps the full height.
 */
@Composable
fun GameFrame(
    info: FrameInfo,
    /** Width divided by height of the board. */
    aspect: Float,
    actions: List<MenuAction>,
    opponents: @Composable () -> Unit,
    self: @Composable () -> Unit,
    controls: @Composable () -> Unit,
    resultExtra: String? = null,
    board: @Composable BoxScope.() -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    var paused by remember { mutableStateOf(false) }
    var hideResult by remember(info.view.round) { mutableStateOf(false) }
    val tone = info.type.tone
    ArenaBackground(tone) {
        BoxWithConstraints(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
            val wide = maxWidth > maxHeight
            androidx.compose.runtime.CompositionLocalProvider(LocalWide provides wide) { if (!wide) Column(Modifier.fillMaxSize()) {
                FrameHeader(info) { menu = true }
                Box(Modifier.padding(horizontal = 12.dp)) { opponents() }
                BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp), Alignment.Center) {
                    val w = minOf(maxWidth, maxHeight * aspect)
                    Box(Modifier.size(w, w / aspect), content = board)
                }
                Box(Modifier.padding(horizontal = 12.dp)) { self() }
                Box(Modifier.fillMaxWidth().padding(12.dp), Alignment.Center) { controls() }
            } else Row(Modifier.fillMaxSize().padding(horizontal = 6.dp)) {
                Column(Modifier.width(if (aspect < 0.8f) 226.dp else 250.dp).fillMaxHeight()) {
                    FrameHeader(info) { menu = true }
                    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 8.dp), Arrangement.spacedBy(8.dp)) { opponents(); self() }
                }
                val flip = aspect < 0.8f
                BoxWithConstraints(Modifier.weight(1f).fillMaxHeight().padding(6.dp), Alignment.Center) {
                    val shown = if (flip) 1 / aspect else aspect
                    val w = minOf(maxWidth, maxHeight * shown)
                    Box(Modifier.size(w, w / shown), content = board)
                }
                Column(Modifier.width(if (aspect < 0.8f) 164.dp else 210.dp).fillMaxHeight().padding(8.dp), Arrangement.Center, Alignment.CenterHorizontally) { controls() }
            } }
            NoticeBar(info, Modifier.align(Alignment.TopCenter).padding(top = 58.dp, start = 20.dp, end = 20.dp))
        }
        val outcome = info.view.outcome
        AnimatedVisibility(outcome != null && !hideResult, enter = fadeIn(tween(450, 350)), exit = fadeOut()) {
            if (outcome != null) ResultOverlay(info, outcome, resultExtra) { hideResult = true }
        }
        if (outcome != null && hideResult) Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(14.dp), Alignment.BottomCenter) {
            ArenaButton("Show result", { hideResult = false }, icon = ArenaIcons.Trophy, accent = tone.accent)
        }
        MenuSheet(menu, info, actions, { menu = false }) { menu = false; paused = true }
        AnimatedVisibility(paused, enter = fadeIn(), exit = fadeOut()) {
            Column(Modifier.fillMaxSize().background(Arena.Ink.copy(alpha = 0.92f)).clickable(remember { MutableInteractionSource() }, null) { }, Arrangement.spacedBy(18.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
                Icon(ArenaIcons.Pause, null, Modifier.size(54.dp), tint = tone.accent)
                Text("Paused", style = MaterialTheme.typography.headlineMedium, color = Arena.Text)
                ArenaButton("Resume", { paused = false }, icon = ArenaIcons.Play, accent = tone.accent)
            }
        }
    }
}

@Composable
private fun FrameHeader(info: FrameInfo, onMenu: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(12.dp, 8.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        RoundIcon(ArenaIcons.Back, "Leave game", { if (info.view.outcome == null) info.onAskLeave(true) else info.onLeave() }, size = 42.dp)
        Column(Modifier.weight(1f)) {
            Text(info.type.title, style = if (LocalWide.current) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge, color = Arena.Text, maxLines = 1, softWrap = false)
            Text(info.subtitle, style = MaterialTheme.typography.bodySmall, color = Arena.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (info.online) {
            val ok = !info.view.connectionLost && info.view.seats.all { it.connected }
            Chip(if (ok) "Connected" else "Reconnecting", color = if (ok) Arena.Emerald else Arena.Coral, icon = ArenaIcons.Bluetooth)
        }
        RoundIcon(ArenaIcons.Menu, "Game menu", onMenu, size = 42.dp)
    }
    if (info.leaving) ArenaDialog("Leave this game?", if (info.online) "The other players will be told that you left." else "The current match will not be saved.", "Leave", { info.onAskLeave(false); info.onLeave() }, { info.onAskLeave(false) }, danger = true)
}

@Composable
private fun NoticeBar(info: FrameInfo, modifier: Modifier) {
    val text = info.view.notice
    AnimatedVisibility(text != null, modifier, enter = slideInVertically { -it } + fadeIn(), exit = slideOutVertically { -it } + fadeOut()) {
        Row(Modifier.panel(RoundedCornerShape(16.dp), Color(0xFF3A2020), Arena.Coral.copy(alpha = 0.6f)).padding(14.dp, 10.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            Text(text ?: "", Modifier.weight(1f, fill = false), style = MaterialTheme.typography.bodyMedium, color = Arena.Text)
            if (!info.online) Text("Try again", Modifier.pressable(onClick = info.onRetryAi).padding(6.dp), style = MaterialTheme.typography.titleSmall, color = Arena.Coral)
            else if (!info.view.connectionLost) Text("OK", Modifier.pressable(onClick = info.onDismissNotice).padding(6.dp), style = MaterialTheme.typography.titleSmall, color = Arena.Coral)
        }
    }
}

@Composable
private fun MenuSheet(open: Boolean, info: FrameInfo, actions: List<MenuAction>, onClose: () -> Unit, onPause: () -> Unit) {
    AnimatedVisibility(open, enter = fadeIn(), exit = fadeOut()) {
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.6f)).clickable(remember { MutableInteractionSource() }, null, onClick = onClose))
    }
    Box(Modifier.fillMaxSize(), Alignment.BottomCenter) {
        AnimatedVisibility(open, enter = slideInVertically(spring(0.82f, Spring.StiffnessMediumLow)) { it }, exit = slideOutVertically { it }) {
            Column(
                Modifier.widthIn(max = 520.dp).fillMaxWidth().panel(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)).clickable(remember { MutableInteractionSource() }, null) { }
                    .windowInsetsPadding(WindowInsets.safeDrawing).padding(18.dp).verticalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp),
            ) {
                Text(info.type.title, Modifier.padding(6.dp, 4.dp), style = MaterialTheme.typography.headlineSmall, color = Arena.Text)
                val finishedForClient = !info.online || info.isHost || info.view.outcome != null
                val all = listOfNotNull(
                    if (!info.online) MenuAction("Pause", ArenaIcons.Pause, info.view.outcome == null, onClick = onPause) else null,
                ) + actions + listOf(
                    MenuAction("New game", ArenaIcons.Restart, finishedForClient) { onClose(); info.onNewGame() },
                    MenuAction("Game rules", ArenaIcons.Info) { onClose(); info.onRules() },
                    MenuAction("Return to home", ArenaIcons.Home) { onClose(); info.onLeave() },
                )
                all.forEach { a ->
                    Row(
                        Modifier.fillMaxWidth().graphicsLayer { alpha = if (a.enabled) 1f else 0.35f }.pressable(a.enabled) { if (a.label != "Pause") onClose(); a.onClick() }.padding(6.dp, 11.dp),
                        Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
                    ) {
                        Icon(a.icon, null, Modifier.size(22.dp), tint = if (a.danger) Arena.Coral else info.type.tone.accent)
                        Text(a.label, style = MaterialTheme.typography.titleMedium, color = if (a.danger) Arena.Coral else Arena.Text)
                    }
                }
            }
        }
    }
}

@Composable
fun Modal(onDismiss: () -> Unit, content: @Composable () -> Unit) =
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss, properties = androidx.compose.ui.window.DialogProperties(), content = content)

@Composable
fun ArenaDialog(title: String, body: String, confirm: String, onConfirm: () -> Unit, onDismiss: () -> Unit, danger: Boolean = false, cancel: String = "Cancel", extra: @Composable () -> Unit = {}) {
    Modal(onDismiss) {
        Column(Modifier.widthIn(max = 380.dp).panel(RoundedCornerShape(26.dp)).padding(22.dp), Arrangement.spacedBy(12.dp)) {
            Text(title, style = MaterialTheme.typography.headlineSmall, color = Arena.Text)
            if (body.isNotEmpty()) Text(body, style = MaterialTheme.typography.bodyLarge, color = Arena.Muted)
            extra()
            Row(Modifier.fillMaxWidth().padding(top = 6.dp), Arrangement.spacedBy(10.dp)) {
                if (cancel.isNotEmpty()) ArenaButton(cancel, onDismiss, Modifier.weight(1f), kind = ButtonKind.QUIET)
                ArenaButton(confirm, onConfirm, Modifier.weight(1f), kind = if (danger) ButtonKind.DANGER else ButtonKind.PRIMARY)
            }
        }
    }
}

/** True when the panels stand beside the board instead of above and below it. */
val LocalWide = androidx.compose.runtime.compositionLocalOf { false }

/** Opponents next to each other, or stacked when the panels stand beside the board. */
@Composable
fun Opponents(seats: List<Int>, item: @Composable (Int, Modifier) -> Unit) {
    if (LocalWide.current) Column(verticalArrangement = Arrangement.spacedBy(6.dp)) { seats.forEach { item(it, Modifier.fillMaxWidth()) } }
    else Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) { seats.forEach { item(it, Modifier.weight(1f)) } }
}

/** Name plate with a running light while the player is on turn. */
@Composable
fun PlayerPanel(
    seat: Seat, active: Boolean, color: Color, avatar: Int, modifier: Modifier = Modifier, thinking: Boolean = false, status: String? = null,
    compact: Boolean = false, tint: Color? = null, content: @Composable () -> Unit = {},
) {
    val sweep by Loop(2600)
    val glow by animateFloatAsState(if (active) 1f else 0f, tween(350))
    val line by animateColorAsState(if (active) color.copy(alpha = 0.7f) else Arena.Line, tween(350))
    val size = if (compact) 34.dp else 42.dp
    Row(
        modifier.graphicsLayer { alpha = if (seat.connected) 1f else 0.5f }.drawBehind {
            if (glow > 0f) drawRoundRect(Brush.radialGradient(listOf(color.copy(alpha = 0.35f * glow), Color.Transparent), Offset(size.toPx(), this.size.height / 2), this.size.width * 0.6f), cornerRadius = androidx.compose.ui.geometry.CornerRadius(20.dp.toPx()))
        }.panel(RoundedCornerShape(18.dp), Arena.Panel.copy(alpha = 0.82f), line).padding(if (compact) 7.dp else 9.dp),
        Arrangement.spacedBy(if (compact) 8.dp else 11.dp), Alignment.CenterVertically,
    ) {
        Box(Modifier.size(size), Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                if (glow > 0f) rotate(sweep * 360f) {
                    drawArc(Brush.sweepGradient(listOf(Color.Transparent, color)), 0f, 330f, false, style = Stroke(3.dp.toPx(), cap = StrokeCap.Round), alpha = glow)
                }
            }
            if (seat.kind == SeatKind.AI) Box(Modifier.size(size - 8.dp).clip(CircleShape).background(Brush.linearGradient(listOf(Arena.Line, Arena.Floor))), Alignment.Center) { Icon(ArenaIcons.Cpu, null, Modifier.size(size * 0.5f), tint = color) }
            else Avatar(avatar, seat.name, size - 8.dp, tint = tint)
        }
        Column(Modifier.weight(1f), Arrangement.spacedBy(1.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(seat.name, Modifier.weight(1f, fill = false), style = if (compact) MaterialTheme.typography.titleSmall else MaterialTheme.typography.titleMedium, color = Arena.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (thinking) ThinkingDots(color)
            }
            if (status != null) AnimatedContent(status, transitionSpec = { (fadeIn() + slideInVertically { it / 2 }) togetherWith fadeOut() }) { Text(it, style = MaterialTheme.typography.bodySmall, color = if (active) color else Arena.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            if (compact) content()
        }
        if (!compact) content()
    }
}

@Composable
private fun ResultOverlay(info: FrameInfo, outcome: GameOutcome, extra: String?, onHide: () -> Unit) {
    val won = outcome.winners.any { it in info.localSeats }
    val color = when { outcome.isDraw -> Arena.Muted; won -> Arena.Brass; else -> Arena.Coral }
    val pop = remember { Animatable(0f) }
    LaunchedEffect(Unit) { pop.animateTo(1f, spring(0.55f, Spring.StiffnessLow)) }
    val turn by Loop(24_000)
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Arena.Ink.copy(alpha = 0.72f), Arena.Ink.copy(alpha = 0.94f)))).clickable(remember { MutableInteractionSource() }, null) { }, Alignment.Center) {
        if (won) Confetti(listOf(Arena.Brass, Arena.Emerald, info.type.tone.accent, Color.White, Arena.Coral))
        Column(Modifier.widthIn(max = 380.dp).padding(26.dp).verticalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) {
            Box(Modifier.size(170.dp).graphicsLayer { scaleX = pop.value; scaleY = pop.value }, Alignment.Center) {
                Canvas(Modifier.fillMaxSize()) {
                    if (won) sunburst(center, size.minDimension * 0.62f, color, turn)
                    drawCircle(Brush.radialGradient(listOf(color.copy(alpha = 0.35f), Color.Transparent)))
                    drawCircle(Brush.verticalGradient(listOf(Arena.PanelHigh, Arena.Panel)), size.minDimension * 0.29f)
                    drawCircle(color, size.minDimension * 0.29f, style = Stroke(3.dp.toPx()))
                }
                Icon(if (outcome.isDraw) ArenaIcons.Handshake else if (won) ArenaIcons.Trophy else ArenaIcons.Flag, null, Modifier.size(52.dp), tint = color)
            }
            val title = when {
                outcome.isDraw -> "Draw"
                won -> "You win!"
                else -> "${outcome.winners.mapNotNull { info.view.seats.getOrNull(it)?.name }.joinToString(" & ")} wins"
            }
            Text(title, style = MaterialTheme.typography.displaySmall, color = Arena.Text, textAlign = TextAlign.Center)
            Text(outcome.reason, style = MaterialTheme.typography.bodyLarge, color = Arena.Muted, textAlign = TextAlign.Center)
            if (extra != null) Text(extra, style = MaterialTheme.typography.titleMedium, color = color, textAlign = TextAlign.Center)
            Spacer(Modifier.height(10.dp))
            ArenaButton(if (info.online && !info.isHost) "Ask for a rematch" else "Play again", info.onNewGame, Modifier.fillMaxWidth(), ArenaIcons.Restart, accent = info.type.tone.accent, enabled = !info.view.connectionLost)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ArenaButton("View board", onHide, Modifier.weight(1f), kind = ButtonKind.QUIET)
                ArenaButton("Home", info.onLeave, Modifier.weight(1f), ArenaIcons.Home, ButtonKind.QUIET)
            }
        }
    }
}
