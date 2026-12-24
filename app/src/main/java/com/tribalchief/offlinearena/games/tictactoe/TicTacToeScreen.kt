package com.tribalchief.offlinearena.games.tictactoe

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.tribalchief.offlinearena.core.ui.*
import com.tribalchief.offlinearena.domain.MatchSession
import com.tribalchief.offlinearena.domain.SeatKind
import com.tribalchief.offlinearena.domain.Transition

val MarkX = Color(0xFF5CE1FF)
val MarkO = Color(0xFFFF7AB8)

/** Draws the mark of [x] into a box, [t] of its stroke already on the board. */
fun DrawScope.mark(x: Boolean, c: Offset, r: Float, t: Float, alpha: Float = 1f) {
    val color = if (x) MarkX else MarkO
    fun layer(w: Float, tone: Color) {
        if (x) {
            val a = (t * 2).coerceAtMost(1f); val b = (t * 2 - 1).coerceIn(0f, 1f)
            if (a > 0) drawLine(tone, c + Offset(-r, -r), c + Offset(-r + 2 * r * a, -r + 2 * r * a), w, StrokeCap.Round)
            if (b > 0) drawLine(tone, c + Offset(r, -r), c + Offset(r - 2 * r * b, -r + 2 * r * b), w, StrokeCap.Round)
        } else if (t > 0) drawArc(tone, -90f, 360f * t, false, c - Offset(r * 1.08f, r * 1.08f), Size(r * 2.16f, r * 2.16f), style = Stroke(w, cap = StrokeCap.Round))
    }
    layer(r * 0.95f, color.copy(alpha = 0.10f * alpha)); layer(r * 0.70f, color.copy(alpha = 0.18f * alpha)); layer(r * 0.42f, lerp(color, Color.Black, 0.12f).copy(alpha = alpha)); layer(r * 0.16f, lerp(color, Color.White, 0.75f).copy(alpha = alpha))
}

@Composable
fun TicTacToeScreen(session: MatchSession<TicTacToeState, PlaceMark>, info: FrameInfo, seatOfX: Int, score: List<Int>) {
    val view by session.view.collectAsState()
    val settings by LocalServices.current.settings.settings.collectAsState()
    val state = view.shown; val me = session.viewSeat; val turn = TicTacToeGame.turnSeat(state)

    @Composable
    fun plate(seat: Int) {
        val x = seat == seatOfX
        PlayerPanel(
            view.seats[seat], turn == seat, if (x) MarkX else MarkO, if (seat == me) settings.avatar else 6, Modifier.fillMaxWidth(), thinking = view.thinking && turn == seat,
            status = if (turn == seat) (if (view.seats[seat].kind == SeatKind.LOCAL) "Your turn" else "To play") else "Plays ${if (x) "X" else "O"}",
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Canvas(Modifier.size(22.dp)) { mark(x, center, size.width * 0.32f, 1f) }
                Text("${score.getOrElse(seat) { 0 }}", style = MaterialTheme.typography.headlineMedium, color = Arena.Text)
            }
        }
    }
    GameFrame(info, 1f, emptyList(), { plate(1 - me) }, { plate(me) }, controls = {
        Text(if (score.size > 2 && score[2] > 0) "${score[2]} drawn so far" else "First to line up three wins", style = MaterialTheme.typography.bodyMedium, color = Arena.Muted)
    }) { Grid(state, view.transition, seatOfX, session.canAct(view), view.round, { session.act(PlaceMark(it)) }) { session.finishTransition(it) } }
}

@Composable
private fun Grid(state: TicTacToeState, transition: Transition<TicTacToeState, PlaceMark>?, seatOfX: Int, canAct: Boolean, round: Int, onCell: (Int) -> Unit, onAnimated: (Long) -> Unit) {
    val sound = LocalServices.current.sound; val fx = rememberEffects()
    val stroke = remember { Animatable(0f) }; val win = remember { Animatable(0f) }; val deal = remember { Animatable(0f) }; val press = remember { Animatable(0f) }
    var pressed by remember { mutableStateOf(-1) }
    val pulse by Pulse(800)
    LaunchedEffect(round) { win.snapTo(0f); deal.snapTo(0f); deal.animateTo(1f, spring(0.62f, Spring.StiffnessLow)) }
    LaunchedEffect(transition?.id) {
        val t = transition ?: return@LaunchedEffect
        stroke.snapTo(0f); press.snapTo(1f)
        sound.play(Sound.MARK, pitch = if (t.seat == seatOfX) 1.05f else 0.85f); sound.tick()
        val c = Offset((t.action.cell % 3 + 0.5f) / 3, (t.action.cell / 3 + 0.5f) / 3); val tone = if (t.seat == seatOfX) MarkX else MarkO
        stroke.animateTo(1f, tween(300, easing = FastOutSlowInEasing))
        fx.ring(c.x, c.y, tone.copy(alpha = 0.8f), 0.06f, 0.18f); fx.burst(c.x, c.y, tone, 12, 0.5f, 0.007f, 0.3f)
        t.after.winningLine?.let { l ->
            sound.tick(true); win.animateTo(1f, tween(480, easing = FastOutSlowInEasing))
            l.forEach { fx.burst((it % 3 + 0.5f) / 3, (it / 3 + 0.5f) / 3, tone, 16, 0.7f, 0.010f, 0.5f, 0.8f) }
            kotlinx.coroutines.delay(420)
        }
        onAnimated(t.id)
    }
    LaunchedEffect(press.value == 1f) { if (press.value == 1f) press.animateTo(0f, spring(0.4f, Spring.StiffnessMediumLow)) }
    val act by rememberUpdatedState(canAct); val tap by rememberUpdatedState(onCell)
    Canvas(Modifier.fillMaxSize().semantics { contentDescription = "Tic tac toe grid" }.pointerInput(Unit) { detectTapGestures { p -> if (act) { pressed = (p.y / (size.height / 3f)).toInt().coerceIn(0, 2) * 3 + (p.x / (size.width / 3f)).toInt().coerceIn(0, 2); tap(pressed) } } }) {
        val cell = size.width / 3; val gap = cell * 0.045f
        val placed = transition?.action?.cell ?: -1
        val shown = transition?.after ?: state; val line = shown.winningLine
        for (i in 0..8) {
            val o = Offset(i % 3 * cell + gap, i / 3 * cell + gap); val s = Size(cell - 2 * gap, cell - 2 * gap); val c = o + Offset(s.width / 2, s.height / 2)
            val d = ((deal.value * 1.6f) - i * 0.07f).coerceAtLeast(0f).coerceAtMost(1.06f)
            val k = d * (if (i == placed) 1f - 0.08f * press.value else 1f)
            scale(k, k, c) {
                val r = CornerRadius(cell * 0.18f); val lit = line != null && i in line && win.value > 0f
                val seat = shown.cells[i]; val tone = if (seat == seatOfX) MarkX else MarkO
                drawRoundRect(Color.Black.copy(alpha = 0.45f), o + Offset(0f, cell * 0.035f), s, r)
                drawRoundRect(Brush.linearGradient(listOf(Color(0xFF3C4593), Color(0xFF23285F), Color(0xFF191C47)), o, o + Offset(s.width, s.height)), o, s, r)
                if (lit) drawRoundRect(tone.copy(alpha = 0.10f + 0.20f * win.value * (0.6f + 0.4f * pulse)), o, s, r)
                if (canAct && seat < 0) drawRoundRect(Color.White.copy(alpha = 0.03f + 0.05f * pulse), o, s, r)
                drawRoundRect(Brush.linearGradient(listOf(Color.White.copy(alpha = 0.40f), Color.Transparent, Color.White.copy(alpha = 0.10f)), o, o + Offset(s.width, s.height)), o, s, r, style = Stroke(cell * 0.012f))
                if (seat >= 0) mark(seat == seatOfX, c, cell * 0.22f * (if (lit) 1f + 0.08f * pulse * win.value else 1f), if (i == placed) stroke.value else 1f, if (line != null && i !in line) 1f - 0.65f * win.value else 1f)
            }
        }
        if (line != null && win.value > 0f) {
            fun m(i: Int) = Offset((i % 3 + 0.5f) * cell, (i / 3 + 0.5f) * cell)
            val a = m(line[0]); val b = m(line[2]); val dir = (b - a) / (b - a).getDistance(); val s = a - dir * cell * 0.34f; val e = b + dir * cell * 0.34f; val now = s + (e - s) * win.value
            for ((w, al) in listOf(0.17f to 0.16f, 0.10f to 0.30f, 0.045f to 1f)) drawLine(Color.White.copy(alpha = al), s, now, cell * w, StrokeCap.Round)
        }
        with(fx) { paint(size.width) }
    }
}
