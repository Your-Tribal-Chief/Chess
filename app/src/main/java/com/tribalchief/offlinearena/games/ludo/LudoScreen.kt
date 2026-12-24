package com.tribalchief.offlinearena.games.ludo

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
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
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.tribalchief.offlinearena.core.ui.*
import com.tribalchief.offlinearena.domain.MatchSession
import com.tribalchief.offlinearena.domain.Transition
import com.tribalchief.offlinearena.games.ludo.Dice3D.dice
import com.tribalchief.offlinearena.games.ludo.Dice3D.diceShadow
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

val LudoColors = listOf(Color(0xFFF2485B), Color(0xFF1FBF75), Color(0xFFFFB81F), Color(0xFF2F8DF5))
val LudoNames = listOf("Red", "Green", "Yellow", "Blue")

/** Board geometry on a 15 x 15 grid, with red in the lower left corner. */
object LudoLayout {
    private val quarter = listOf(6 to 13, 6 to 12, 6 to 11, 6 to 10, 6 to 9, 5 to 8, 4 to 8, 3 to 8, 2 to 8, 1 to 8, 0 to 8, 0 to 7, 0 to 6)

    /** Turns a cell by [n] quarter turns clockwise: red's corner to green's, to yellow's, to blue's. */
    private fun turn(c: Pair<Int, Int>, n: Int): Pair<Int, Int> { var (x, y) = c; repeat(n) { val t = x; x = 14 - y; y = t }; return x to y }

    val track: List<Pair<Int, Int>> = (0..3).flatMap { n -> quarter.map { turn(it, n) } }
    fun homeColumn(color: Int, step: Int) = turn(7 to 13 - step, color)

    private fun spin(x: Float, y: Float, n: Int): Offset { var a = x; var b = y; repeat(n) { val t = a; a = 15 - b; b = t }; return Offset(a, b) }

    /** Moves the board so that [viewColor] sits in the lower left corner. */
    fun view(p: Offset, viewColor: Int): Offset = spin(p.x, p.y, (4 - viewColor) % 4)

    fun yard(color: Int, token: Int): Offset { val c = spin(3f, 12f, color); return Offset(c.x + (if (token % 2 == 0) -1f else 1f), c.y + (if (token < 2) -1f else 1f)) }

    /** Centre of a token on the board, in cells. */
    fun place(color: Int, token: Int, progress: Int): Offset = when {
        progress < 0 -> yard(color, token)
        progress <= LudoRules.LAST_TRACK -> track[LudoRules.trackIndex(color, progress)].let { Offset(it.first + 0.5f, it.second + 0.5f) }
        progress < LudoRules.HOME -> homeColumn(color, progress - LudoRules.LAST_TRACK - 1).let { Offset(it.first + 0.5f, it.second + 0.5f) }
        else -> spin(6.9f + token * 0.40f, 8.55f, color).let { val b = spin(7.5f, 8.45f, color); Offset(b.x + (it.x - spin(7.5f, 8.55f, color).x), b.y + (it.y - spin(7.5f, 8.55f, color).y)) }
    }
}

@Composable
fun LudoScreen(session: MatchSession<LudoState, LudoAction>, info: FrameInfo) {
    val view by session.view.collectAsState()
    val settings by LocalServices.current.settings.settings.collectAsState()
    val state = view.shown
    val me = session.viewSeat
    val color = state.colors[me]
    val turn = LudoGame.turnSeat(state)

    @Composable
    fun plate(seat: Int, modifier: Modifier, compact: Boolean) {
        val c = LudoColors[state.colors[seat]]
        PlayerPanel(
            view.seats[seat], turn == seat, c, if (seat == me) settings.avatar else seat, modifier, compact = compact, tint = c,
            status = if (seat in state.out) "Left" else if (compact) null else if (turn != seat) LudoNames[state.colors[seat]] else if (state.dice == 0) "Tap the dice" else "Choose a token",
        ) { HomePips(state.homeCount(seat), c, compact) }
    }

    GameFrame(
        info, 1f, emptyList(),
        opponents = {
            val others = state.tokens.indices.filter { it != me }
            Opponents(others) { seat, m -> plate(seat, m, others.size > 1) }
        },
        self = { plate(me, Modifier.fillMaxWidth(), LocalWide.current) },
        controls = { DiceTray(state, view.transition, session.canAct(view) && state.dice == 0, { session.act(LudoAction.Roll()) }, { session.finishTransition(it) }) },
    ) {
        LudoBoard(state, view.transition, color, session.canAct(view), { session.act(LudoAction.MoveToken(it)) }, { session.finishTransition(it) })
    }
}

@Composable
private fun HomePips(n: Int, color: Color, compact: Boolean) {
    Canvas(Modifier.size(if (compact) 46.dp else 76.dp, if (compact) 11.dp else 18.dp)) {
        for (i in 0..3) {
            val c = Offset(size.width * (0.13f + 0.247f * i), size.height / 2)
            val r = size.height * 0.38f
            if (i < n) { drawCircle(color, r, c); drawCircle(Color.White.copy(alpha = 0.6f), r * 0.35f, c - Offset(r * 0.3f, r * 0.3f)) } else drawCircle(color.copy(alpha = 0.45f), r, c, style = Stroke(1.5.dp.toPx()))
        }
    }
}

@Composable
private fun DiceTray(state: LudoState, transition: Transition<LudoState, LudoAction>?, canRoll: Boolean, onRoll: () -> Unit, onRolled: (Long) -> Unit) {
    val services = LocalServices.current
    val t = remember { Animatable(1f) }
    var face by remember { mutableStateOf(if (state.dice > 0) state.dice else 6) }
    var seed by remember { mutableStateOf(1) }
    val pulse by Pulse(700)
    val roller = LudoColors[state.colors[state.turn]]
    val roll = transition?.action as? LudoAction.Roll
    LaunchedEffect(transition?.id) {
        if (roll == null) return@LaunchedEffect
        face = roll.value; seed = transition.id.toInt()
        services.sound.play(Sound.DICE)
        t.snapTo(0f)
        t.animateTo(1f, tween(900, easing = LinearEasing))
        services.sound.tick(roll.value == 6)
        // Leave time to read a roll that cannot be used.
        delay(if (transition.after.dice == 0) 620 else 160)
        onRolled(transition.id)
    }
    val die = @Composable {
        Canvas(Modifier.size(132.dp, 92.dp).pressable(canRoll, label = "Roll the dice", onClick = onRoll).semantics { contentDescription = "Dice showing $face" }) {
            val c = Offset(size.width / 2, size.height * 0.60f)
            val rx = size.width * 0.46f; val ry = size.height * 0.34f
            // Felt-lined tray in the colour of the player on turn.
            drawOval(Color.Black.copy(alpha = 0.4f), Offset(c.x - rx, c.y - ry + 5.dp.toPx()), Size(rx * 2, ry * 2))
            drawOval(Brush.verticalGradient(listOf(lerp(roller, Color.White, 0.25f), lerp(roller, Color.Black, 0.45f)), c.y - ry, c.y + ry), Offset(c.x - rx, c.y - ry), Size(rx * 2, ry * 2))
            drawOval(Brush.radialGradient(listOf(lerp(roller, Color.Black, 0.35f), lerp(roller, Color.Black, 0.72f)), c, rx), Offset(c.x - rx * 0.90f, c.y - ry * 0.86f), Size(rx * 1.8f, ry * 1.72f))
            if (canRoll) drawOval(Color.White.copy(alpha = 0.25f + 0.55f * pulse), Offset(c.x - rx - pulse * 5.dp.toPx(), c.y - ry - pulse * 3.dp.toPx()), Size(rx * 2 + pulse * 10.dp.toPx(), ry * 2 + pulse * 6.dp.toPx()), style = Stroke(2.dp.toPx()))
            val side = size.height * 0.42f
            val v = t.value
            val h = Dice3D.bounce(v) + if (canRoll && v == 1f) 0.10f * pulse else 0f
            val x = c.x - (1 - v) * (1 - v) * size.width * 0.30f
            diceShadow(Offset(x, c.y + side * 0.42f), side, h)
            dice(Offset(x, c.y - side * 0.10f - h * side), side * (1 + 0.12f * h), Dice3D.orientation(face, v, seed), roller)
        }
    }
    val words = @Composable { side: Alignment.Horizontal ->
        Column(Modifier.width(150.dp), Arrangement.spacedBy(2.dp), side) {
            val rolling = roll != null
            Text(
                when { rolling -> "Rolling"; canRoll -> "Tap to roll"; state.dice > 0 -> "Rolled ${state.dice}"; else -> "Waiting" },
                style = MaterialTheme.typography.titleLarge, color = Arena.Text,
            )
            Text(
                when { rolling -> "Good luck"; canRoll -> if (state.sixes > 0) "A six! Roll again" else "A six brings a token out"; state.dice > 0 -> "Pick a glowing token"; else -> "${LudoNames[state.colors[state.turn]]} is next" },
                style = MaterialTheme.typography.bodySmall, color = Arena.Muted,
            )
        }
    }
    if (LocalWide.current) Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) { die(); words(Alignment.CenterHorizontally) }
    else Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) { die(); words(Alignment.Start) }
}

private fun star(c: Offset, r: Float, inner: Float = 0.48f) = Path().apply {
    for (i in 0..9) { val a = -PI.toFloat() / 2 + i * PI.toFloat() / 5; val q = if (i % 2 == 0) r else r * inner; val p = Offset(c.x + cos(a) * q, c.y + sin(a) * q); if (i == 0) moveTo(p.x, p.y) else lineTo(p.x, p.y) }
    close()
}

private const val EDGE = 0.030f

private fun bakeLudo(px: Int, viewColor: Int): ImageBitmap = bake(px, px) {
    val m = px * EDGE; val cell = (px - 2 * m) / 15
    fun at(p: Offset) = LudoLayout.view(p, viewColor).let { Offset(m + it.x * cell, m + it.y * cell) }
    val full = CornerRadius(px * 0.05f)
    drawRoundRect(Brush.linearGradient(listOf(Color(0xFF6A3A6E), Color(0xFF35183F), Color(0xFF1C0B26)), Offset.Zero, Offset(px.toFloat(), px.toFloat())), cornerRadius = full)
    drawRoundRect(Brush.linearGradient(listOf(Color(0xFFFFD9A0), Color(0xFF8A5A3A), Color(0xFFE8B878)), Offset.Zero, Offset(px.toFloat(), px.toFloat())), Offset(px * 0.006f, px * 0.006f), Size(px * 0.988f, px * 0.988f), CornerRadius(px * 0.046f), style = Stroke(px * 0.005f))
    drawRoundRect(Color(0xFF210E2C), Offset(m * 0.72f, m * 0.72f), Size(px - m * 1.44f, px - m * 1.44f), CornerRadius(px * 0.036f))

    fun tile(col: Int, row: Int, fill: Color) {
        val c = at(Offset(col + 0.5f, row + 0.5f)); val s = cell * 0.92f; val o = c - Offset(s / 2, s / 2); val r = CornerRadius(cell * 0.20f)
        drawRoundRect(lerp(fill, Color.Black, 0.45f), o + Offset(0f, cell * 0.045f), Size(s, s), r)
        drawRoundRect(Brush.verticalGradient(listOf(lerp(fill, Color.White, 0.30f), fill), o.y, o.y + s), o, Size(s, s), r)
    }
    val ivory = Color(0xFFF8EFE2)
    LudoLayout.track.forEachIndexed { i, (c, r) ->
        val start = LudoRules.START.indexOf(i)
        tile(c, r, if (start >= 0) LudoColors[start] else ivory)
        if (i in LudoRules.SAFE) {
            val p = at(Offset(c + 0.5f, r + 0.5f))
            if (start >= 0) drawPath(star(p, cell * 0.33f), Color.White.copy(alpha = 0.95f))
            else { drawPath(star(p, cell * 0.34f), Color(0xFFE3CDB0)); drawPath(star(p, cell * 0.34f), Color(0xFFB08E68), style = Stroke(cell * 0.05f, join = StrokeJoin.Round)) }
        }
    }
    for (c in 0..3) {
        for (s in 0..4) LudoLayout.homeColumn(c, s).let { tile(it.first, it.second, LudoColors[c]) }
        // Yard
        val centre = at(LudoLayout.yard(c, 0).let { Offset(it.x + 1f, it.y + 1f) })
        val base = LudoColors[c]
        val o = centre - Offset(cell * 2.9f, cell * 2.9f); val s = Size(cell * 5.8f, cell * 5.8f)
        drawRoundRect(lerp(base, Color.Black, 0.55f), o + Offset(0f, cell * 0.10f), s, CornerRadius(cell * 0.85f))
        drawRoundRect(Brush.linearGradient(listOf(lerp(base, Color.White, 0.28f), base, lerp(base, Color.Black, 0.22f)), o, o + Offset(s.width, s.height)), o, s, CornerRadius(cell * 0.85f))
        drawRoundRect(Color.White.copy(alpha = 0.35f), o + Offset(cell * 0.06f, cell * 0.06f), Size(s.width - cell * 0.12f, s.height - cell * 0.12f), CornerRadius(cell * 0.80f), style = Stroke(cell * 0.05f))
        val io = centre - Offset(cell * 2.05f, cell * 2.05f); val iz = Size(cell * 4.1f, cell * 4.1f)
        drawRoundRect(Color.Black.copy(alpha = 0.22f), io - Offset(0f, cell * 0.06f), iz, CornerRadius(cell * 0.72f))
        drawRoundRect(Brush.verticalGradient(listOf(Color(0xFFF2E6D6), Color(0xFFFFFAF2)), io.y, io.y + iz.height), io, iz, CornerRadius(cell * 0.70f))
        for (t in 0..3) {
            val w = at(LudoLayout.yard(c, t))
            drawCircle(Brush.verticalGradient(listOf(lerp(base, Color.Black, 0.40f), lerp(base, Color.White, 0.35f)), w.y - cell * 0.62f, w.y + cell * 0.62f), cell * 0.66f, w)
            drawCircle(Brush.verticalGradient(listOf(lerp(base, Color.Black, 0.25f), base), w.y - cell * 0.55f, w.y + cell * 0.55f), cell * 0.56f, w)
        }
    }
    // Home: four facets meeting at a medal.
    val mid = at(Offset(7.5f, 7.5f)); val h = cell * 1.5f
    for (c in 0..3) {
        val a = at(LudoLayout.homeColumn(c, 4).let { Offset(it.first + 0.5f, it.second + 0.5f) }); val d = Offset((a.x - mid.x) / (cell * 2), (a.y - mid.y) / (cell * 2)); val n = Offset(-d.y, d.x)
        val p = Path().apply { moveTo(mid.x, mid.y); (mid + d * h + n * h).let { lineTo(it.x, it.y) }; (mid + d * h - n * h).let { lineTo(it.x, it.y) }; close() }
        drawPath(p, Brush.linearGradient(listOf(lerp(LudoColors[c], Color.White, 0.25f), lerp(LudoColors[c], Color.Black, 0.15f)), mid, mid + d * h))
        drawPath(p, Color(0xFF210E2C), style = Stroke(cell * 0.07f, join = StrokeJoin.Round))
    }
    drawCircle(Color(0xFF210E2C), cell * 0.50f, mid)
    drawCircle(Brush.verticalGradient(listOf(Color(0xFFFFE7A8), Color(0xFFD9942B)), mid.y - cell * 0.4f, mid.y + cell * 0.4f), cell * 0.42f, mid)
    drawPath(star(mid, cell * 0.30f), Color(0xFF8A4F12))
    drawRoundRect(Brush.linearGradient(listOf(Color.White.copy(alpha = 0.14f), Color.Transparent, Color.Black.copy(alpha = 0.14f)), Offset.Zero, Offset(px.toFloat(), px.toFloat())), cornerRadius = full)
}

/** Turned wooden pawn. [at] is the point where it touches the board. */
fun DrawScope.pawn(at: Offset, unit: Float, color: Color, lift: Float = 0f, squash: Float = 0f, tilt: Float = 0f, alpha: Float = 1f) {
    val sh = unit * (0.44f + 0.12f * lift)
    drawOval(Brush.radialGradient(listOf(Color.Black.copy(alpha = 0.55f * alpha / (1 + lift)), Color.Transparent), at + Offset(unit * 0.07f * (1 + lift), unit * 0.05f), sh * 1.25f), Offset(at.x - sh * 1.25f + unit * 0.07f, at.y - sh * 0.55f), Size(sh * 2.5f, sh * 1.2f))
    val o = at - Offset(0f, lift * unit)
    rotate(tilt, o - Offset(0f, unit * 0.5f)) {
        scale(1 + squash * 0.5f, 1 - squash, o) {
            val dark = lerp(color, Color.Black, 0.42f); val lit = lerp(color, Color.White, 0.55f)
            val body = Brush.horizontalGradient(0f to lerp(color, Color.Black, 0.12f), 0.3f to lit, 0.62f to color, 1f to dark, startX = o.x - unit * 0.40f, endX = o.x + unit * 0.40f)
            fun disc(y: Float, w: Float, hh: Float, b: Brush) = drawOval(b, Offset(o.x - w * unit, o.y + (y - hh) * unit), Size(w * 2 * unit, hh * 2 * unit), alpha)
            disc(0.02f, 0.41f, 0.19f, Brush.verticalGradient(listOf(dark, lerp(color, Color.Black, 0.6f)), o.y - unit * 0.1f, o.y + unit * 0.2f))
            disc(-0.05f, 0.39f, 0.165f, body)
            val cone = Path().apply {
                moveTo(o.x - 0.29f * unit, o.y - 0.09f * unit)
                quadraticTo(o.x - 0.13f * unit, o.y - 0.30f * unit, o.x - 0.12f * unit, o.y - 0.66f * unit)
                lineTo(o.x + 0.12f * unit, o.y - 0.66f * unit)
                quadraticTo(o.x + 0.13f * unit, o.y - 0.30f * unit, o.x + 0.29f * unit, o.y - 0.09f * unit)
                quadraticTo(o.x, o.y + 0.05f * unit, o.x - 0.29f * unit, o.y - 0.09f * unit); close()
            }
            drawPath(cone, body, alpha)
            disc(-0.64f, 0.20f, 0.075f, body)
            val head = o - Offset(0f, unit * 0.84f); val r = unit * 0.265f
            drawCircle(Brush.radialGradient(0f to Color.White, 0.22f to lit, 0.62f to color, 1f to dark, center = head - Offset(r * 0.35f, r * 0.42f), radius = r * 1.5f), r, head, alpha)
            drawCircle(Color.White.copy(alpha = 0.85f * alpha), r * 0.16f, head - Offset(r * 0.38f, r * 0.45f))
        }
    }
}

@Composable
private fun LudoBoard(state: LudoState, transition: Transition<LudoState, LudoAction>?, viewColor: Int, canAct: Boolean, onToken: (Int) -> Unit, onAnimated: (Long) -> Unit) {
    val sound = LocalServices.current.sound
    val fx = rememberEffects()
    val bob by Pulse(520)
    val spin by Loop(950)
    // Tokens that are in the air: position in cells, height, tilt.
    val flying = remember { mutableStateMapOf<Pair<Int, Int>, FloatArray>() }
    val step = remember { Animatable(0f) }

    LaunchedEffect(transition?.id) {
        val t = transition ?: return@LaunchedEffect
        val action = t.action as? LudoAction.MoveToken ?: return@LaunchedEffect
        val before = t.before; val seat = t.seat; val color = before.colors[seat]
        val key = seat to action.token
        val from = before.tokens[seat][action.token]
        val to = if (from < 0) 0 else from + before.dice
        val path = if (from < 0) listOf(-1, 0) else (from..to).toList()
        path.zipWithNext().forEachIndexed { i, (a, b) ->
            val p = LudoLayout.place(color, action.token, a); val q = LudoLayout.place(color, action.token, b)
            step.snapTo(0f)
            step.animateTo(1f, tween(if (from < 0) 430 else 165, easing = LinearEasing)) {
                val v = value
                val squash = if (v > 0.86f) (v - 0.86f) * 1.5f else if (v < 0.12f) (0.12f - v) * 1.2f else -0.10f * sin(PI.toFloat() * v)
                flying[key] = floatArrayOf(p.x + (q.x - p.x) * v, p.y + (q.y - p.y) * v, (if (from < 0) 1.5f else 0.62f) * sin(PI.toFloat() * v), 0f, squash)
            }
            sound.play(Sound.STEP, 0.8f, 0.9f + i * 0.07f)
            val e = LudoLayout.view(q, viewColor)
            fx.ring((e.x) / 15, (e.y + 0.1f) / 15, Color.White.copy(alpha = 0.5f), 0.012f, 0.035f, 0.28f)
        }
        val end = LudoLayout.place(color, action.token, to); val ev = LudoLayout.view(end, viewColor)
        val victims = before.victims(seat, to)
        if (victims.isNotEmpty()) {
            sound.play(Sound.KNOCK); sound.tick(true)
            victims.forEach { (s, _) -> fx.burst(ev.x / 15, ev.y / 15, LudoColors[before.colors[s]], 22, 0.55f, 0.012f) }
            fx.ring(ev.x / 15, ev.y / 15, Color.White, 0.03f, 0.14f)
            step.snapTo(0f)
            step.animateTo(1f, tween(620, easing = FastOutSlowInEasing)) {
                victims.forEach { (s, k) ->
                    val a = LudoLayout.place(before.colors[s], k, before.tokens[s][k]); val b = LudoLayout.yard(before.colors[s], k); val v = value
                    flying[s to k] = floatArrayOf(a.x + (b.x - a.x) * v, a.y + (b.y - a.y) * v, 2.6f * sin(PI.toFloat() * v), 720f * v, 0f)
                }
            }
        }
        if (to == LudoRules.HOME) {
            sound.play(Sound.WIN, 0.6f, 1.2f); sound.tick(true)
            fx.burst(ev.x / 15, ev.y / 15, LudoColors[color], 24, 0.75f, 0.013f); fx.burst(ev.x / 15, ev.y / 15, Arena.Brass, 18, 0.9f, 0.010f)
            fx.ring(ev.x / 15, ev.y / 15, Arena.Brass, 0.03f, 0.20f, 0.6f)
            delay(260)
        }
        onAnimated(t.id)
        flying.clear()
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val px = constraints.maxWidth
        val m = px * EDGE; val cell = (px - 2 * m) / 15
        val board = remember(px, viewColor) { bakeLudo(px, viewColor) }
        val shown by rememberUpdatedState(state)
        val act by rememberUpdatedState(canAct)
        fun at(p: Offset) = LudoLayout.view(p, viewColor).let { Offset(m + it.x * cell, m + it.y * cell) }

        /** Where every token stands, with tokens on one square fanned out. */
        fun spots(s: LudoState): Map<Pair<Int, Int>, Pair<Offset, Float>> {
            val all = s.tokens.indices.filter { it !in s.out }.flatMap { a -> (0..3).map { a to it } }
            val groups = all.groupBy { (a, k) -> val g = s.tokens[a][k]; if (g < 0 || g == LudoRules.HOME) "$a/$k" else LudoLayout.place(s.colors[a], k, g).toString() }
            return groups.values.flatMap { g -> g.mapIndexed { i, key ->
                val c = at(LudoLayout.place(s.colors[key.first], key.second, s.tokens[key.first][key.second]))
                val home = s.tokens[key.first][key.second] == LudoRules.HOME
                val k = if (g.size == 1) (if (home) 0.62f else 1f) else if (g.size == 2) 0.84f else 0.70f
                key to ((if (g.size == 1) c else c + Offset((i - (g.size - 1) / 2f) * cell * 0.92f / g.size, (if (g.size > 2 && i % 2 == 1) -0.18f else 0.06f) * cell)) to k)
            } }.toMap()
        }

        Canvas(Modifier.fillMaxSize().semantics { contentDescription = "Ludo board" }.pointerInput(viewColor, px) {
            detectTapGestures { p ->
                if (!act) return@detectTapGestures
                val s = shown; val places = spots(s)
                s.movable().minByOrNull { k -> places[s.turn to k]!!.first.let { hypot(it.x - p.x, it.y - cell * 0.4f - p.y) } }?.let { k ->
                    val o = places[s.turn to k]!!.first
                    if (hypot(o.x - p.x, o.y - cell * 0.4f - p.y) < cell * 1.5f) onToken(k)
                }
            }
        }) {
            drawRoundRect(Color.Black.copy(alpha = 0.45f), Offset(px * 0.012f, px * 0.022f), Size(px * 0.976f, px * 0.99f), CornerRadius(px * 0.05f))
            drawImage(board)
            if (state.outcome == null) {
                val c = at(LudoLayout.yard(state.colors[state.turn], 0).let { Offset(it.x + 1f, it.y + 1f) })
                drawRoundRect(Color.White.copy(alpha = 0.25f + 0.65f * bob), c - Offset(cell * 2.9f, cell * 2.9f), Size(cell * 5.8f, cell * 5.8f), CornerRadius(cell * 0.85f), style = Stroke(cell * 0.12f))
            }
            val source = transition?.before ?: state
            val movable = if (canAct) state.movable() else emptyList()
            val places = spots(source)
            places.entries.sortedBy { it.value.first.y }.forEach { (key, v) ->
                if (key in flying) return@forEach
                val (o, k) = v; val c = LudoColors[source.colors[key.first]]
                val hot = key.first == state.turn && key.second in movable
                if (hot) {
                    val base = o + Offset(0f, cell * 0.30f * k)
                    // Light pool under the token with a ring running outwards.
                    val w = cell * (0.66f + 0.30f * spin); val f = w * 0.58f
                    drawOval(Brush.radialGradient(listOf(Color.White, Color.White.copy(alpha = 0.62f)), base, cell * 0.72f), base - Offset(cell * 0.68f, cell * 0.40f), Size(cell * 1.36f, cell * 0.80f))
                    drawOval(Color.White, base - Offset(cell * 0.68f, cell * 0.40f), Size(cell * 1.36f, cell * 0.80f), style = Stroke(cell * 0.06f))
                    drawOval(Color.White.copy(alpha = 1f - spin), base - Offset(w, f), Size(w * 2, f * 2), style = Stroke(cell * 0.08f))
                }
                pawn(o + Offset(0f, cell * 0.30f * k), cell * 1.14f * k, c, if (hot) 0.16f * bob else 0f)
            }
            flying.entries.sortedBy { it.value[1] }.forEach { (key, f) ->
                pawn(at(Offset(f[0], f[1])) + Offset(0f, cell * 0.30f), cell * 1.22f, LudoColors[source.colors[key.first]], f[2], f[4], f[3])
            }
            withInset(m) { with(fx) { paint(cell * 15) } }
        }
    }
}

private inline fun DrawScope.withInset(m: Float, block: DrawScope.() -> Unit) { drawContext.transform.translate(m, m); block(); drawContext.transform.translate(-m, -m) }
