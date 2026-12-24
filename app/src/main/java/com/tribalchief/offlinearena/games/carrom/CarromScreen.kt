package com.tribalchief.offlinearena.games.carrom

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.tribalchief.offlinearena.core.physics.DiscSim
import com.tribalchief.offlinearena.core.physics.SimEventKind
import com.tribalchief.offlinearena.core.ui.*
import com.tribalchief.offlinearena.domain.MatchSession
import com.tribalchief.offlinearena.domain.SeatKind
import com.tribalchief.offlinearena.domain.Transition
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

private const val FRAME = 0.085f
private val White = Color(0xFFF6E7C6)
private val Black = Color(0xFF2B2422)
private val Queen = Color(0xFFE02545)

/** Local striker position and sling. */
@Stable
class CarromAim {
    var slot by mutableStateOf(0f)
    /** Unit direction of the stroke in the player's own view; null while not aiming. */
    var dir by mutableStateOf<Offset?>(null)
    var power by mutableStateOf(0f)
}

@Composable
fun CarromScreen(session: MatchSession<CarromState, CarromShot>, info: FrameInfo) {
    val view by session.view.collectAsState()
    val settings by LocalServices.current.settings.settings.collectAsState()
    val state = view.shown
    val me = session.viewSeat
    val turn = CarromGame.turnSeat(state)
    val mine = session.canAct(view)
    val aim = remember { CarromAim() }
    LaunchedEffect(state, mine) {
        aim.dir = null; aim.power = 0f
        if (!state.canPlace(aim.slot.toDouble())) aim.slot = (0..40).map { it * 0.05f }.flatMap { listOf(it, -it) }.firstOrNull { state.canPlace(it.toDouble()) } ?: 0f
    }

    @Composable
    fun plate(seat: Int, modifier: Modifier, compact: Boolean) {
        val team = state.team(seat)
        PlayerPanel(
            view.seats[seat], turn == seat, info.type.tone.accent, if (seat == me) settings.avatar else seat + 1, modifier, thinking = view.thinking && turn == seat && !compact, compact = compact,
            status = if (compact) null else if (turn == seat) state.note.ifEmpty { if (view.seats[seat].kind == SeatKind.LOCAL) "Your stroke" else "To play" } else if (team == 0) "White" else "Black",
        ) { CoinTray(state, team, compact) }
    }

    GameFrame(
        info, 1f, emptyList(),
        opponents = {
            val others = (0 until state.players).filter { it != me }
            Opponents(others) { seat, m -> plate(seat, m, others.size > 1) }
        },
        self = { plate(me, Modifier.fillMaxWidth(), LocalWide.current) },
        controls = { StrikerSlider(state, aim, mine) },
        resultExtra = state.outcome?.let { if (state.points.sum() > 0) "White ${state.points[0]} · Black ${state.points[1]}" else null },
    ) {
        CarromTable(state, view.transition, aim, mine, CarromBoard.sideOf(me, state.players), info.localSeats, { session.act(it) }) { session.finishTransition(it) }
    }
}

@Composable
private fun CoinTray(state: CarromState, team: Int, compact: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
        Canvas(Modifier.size(if (compact) 40.dp else 96.dp, if (compact) 14.dp else 26.dp)) {
            val c = if (team == 0) White else Black
            val n = state.pottedBy(team)
            if (compact) { coin(Offset(size.height / 2, size.height / 2), size.height * 0.46f, c); if (state.queenTeam == team) coin(Offset(size.height * 1.7f, size.height / 2), size.height * 0.46f, Queen) }
            else {
                val r = size.height * 0.42f
                for (i in 0 until 9) { val p = Offset(r + i * (size.width - 2 * r) / 8, size.height / 2); if (i < n) coin(p, r, c) else drawCircle(Color.White.copy(alpha = 0.10f), r * 0.35f, p) }
                if (state.queenTeam == team) coin(Offset(size.width - r, size.height / 2), r, Queen)
            }
        }
        Text("${state.pottedBy(team)}/9", style = MaterialTheme.typography.labelMedium, color = Arena.Text)
    }
}

/** Slide the striker along the baseline; aiming happens on the board itself. */
@Composable
private fun StrikerSlider(state: CarromState, aim: CarromAim, mine: Boolean) {
    val on by rememberUpdatedState(mine)
    val current by rememberUpdatedState(state)
    val sound = LocalServices.current.sound
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally) {
        Canvas(Modifier.fillMaxWidth().height(46.dp).graphicsLayer { alpha = if (mine) 1f else 0.4f }.semantics { contentDescription = "Striker position" }.pointerInput(Unit) {
            awaitEachGesture {
                val d = awaitFirstDown(); if (!on) return@awaitEachGesture
                var x = d.position.x
                while (true) {
                    val r = size.height / 2f
                    val v = ((x - r) / (size.width - 2 * r) * 2 - 1).coerceIn(-1f, 1f)
                    // Snap to the nearest free spot so the striker never overlaps a coin.
                    val free = (0..60).asSequence().flatMap { sequenceOf(v + it * 0.02f, v - it * 0.02f) }.firstOrNull { current.canPlace(it.toDouble()) }
                    if (free != null) { if ((free * 12).toInt() != (aim.slot * 12).toInt()) sound.tick(); aim.slot = free }
                    val e = awaitPointerEvent(); val c = e.changes.firstOrNull { it.id == d.id } ?: break
                    c.consume(); if (!c.pressed || !on) break; x = c.position.x
                }
            }
        }) {
            val r = size.height / 2; val h = size.height * 0.36f
            drawRoundRect(Brush.verticalGradient(listOf(Color(0xFF1E0E06), Color(0xFF6B3A1C))), Offset(0f, r - h / 2), Size(size.width, h), CornerRadius(h / 2))
            for (i in 0..12) drawCircle(Color(0xFFF4CF7E).copy(alpha = 0.35f), 1.5.dp.toPx(), Offset(r + i * (size.width - 2 * r) / 12, r))
            striker(Offset(r + (aim.slot + 1) / 2 * (size.width - 2 * r), r), r * 0.92f)
        }
        Text(if (!mine) "Wait for your turn" else if (aim.dir == null) "Slide to place the striker, then pull back on the board" else "Let go to shoot  ${(aim.power * 100).toInt()}%", style = MaterialTheme.typography.bodySmall, color = Arena.Muted, textAlign = TextAlign.Center)
    }
}

/** Carved wooden coin seen from above. */
fun DrawScope.coin(c: Offset, r: Float, color: Color, alpha: Float = 1f) {
    val dark = lerp(color, Color.Black, 0.45f); val lit = lerp(color, Color.White, if (color == Black) 0.28f else 0.5f)
    drawCircle(dark, r, c + Offset(0f, r * 0.10f), alpha)
    drawCircle(Brush.linearGradient(listOf(lit, color, dark), c - Offset(r, r), c + Offset(r, r)), r, c, alpha)
    drawCircle(Brush.linearGradient(listOf(dark, color, lit), c - Offset(r * 0.8f, r * 0.8f), c + Offset(r * 0.8f, r * 0.8f)), r * 0.76f, c, alpha)
    drawCircle(Brush.linearGradient(listOf(lit, color), c - Offset(r * 0.6f, r * 0.6f), c + Offset(r * 0.6f, r * 0.6f)), r * 0.68f, c, alpha)
    drawCircle(dark.copy(alpha = 0.65f * alpha), r * 0.46f, c, style = Stroke(r * 0.07f))
    drawCircle(dark.copy(alpha = 0.55f * alpha), r * 0.22f, c, style = Stroke(r * 0.07f))
}

fun DrawScope.striker(c: Offset, r: Float, spin: Float = 0f) {
    drawCircle(Color(0xFF0E4A78), r, c + Offset(0f, r * 0.09f))
    drawCircle(Brush.linearGradient(listOf(Color(0xFFE9FAFF), Color(0xFF6CC4F2), Color(0xFF1B6FAE)), c - Offset(r, r), c + Offset(r, r)), r, c)
    drawCircle(Brush.radialGradient(listOf(Color.White, Color(0xFFE4F4FB), Color(0xFFA9D6EC)), c - Offset(r * 0.25f, r * 0.3f), r), r * 0.74f, c)
    rotate(spin, c) { for (i in 0..5) rotate(i * 60f, c) { drawPath(Path().apply { moveTo(c.x, c.y - r * 0.62f); lineTo(c.x + r * 0.13f, c.y - r * 0.22f); lineTo(c.x - r * 0.13f, c.y - r * 0.22f); close() }, Color(0xFF1B6FAE)) } }
    drawCircle(Color(0xFFE02545), r * 0.17f, c)
}

private fun bakeCarrom(px: Int): ImageBitmap = bake(px, px) {
    val u = px / (1f + 2 * FRAME); val o = FRAME * u; val rnd = Random(21)
    fun p(x: Double, y: Double) = Offset(o + x.toFloat() * u, o + y.toFloat() * u)
    val all = Size(px.toFloat(), px.toFloat())
    drawRoundRect(Brush.linearGradient(listOf(Color(0xFF7C3F1D), Color(0xFF4A200C), Color(0xFF260E04)), Offset.Zero, Offset(all.width, all.height)), cornerRadius = CornerRadius(u * 0.05f))
    repeat(120) { val y = rnd.nextFloat() * px; drawLine((if (rnd.nextBoolean()) Color(0xFF1A0802) else Color(0xFFC07844)).copy(alpha = 0.05f + rnd.nextFloat() * 0.11f), Offset(px * 0.01f, y), Offset(px * 0.99f, y + (rnd.nextFloat() - 0.5f) * u * 0.02f), 1f + rnd.nextFloat() * 2f) }
    drawRoundRect(Brush.verticalGradient(listOf(Color(0xFFE8AC74).copy(alpha = 0.75f), Color.Transparent, Color.Black.copy(alpha = 0.6f))), Offset(2f, 2f), Size(px - 4f, px - 4f), CornerRadius(u * 0.048f), style = Stroke(u * 0.008f))
    // Mitred corners of the frame.
    for ((a, b) in listOf(Offset(0f, 0f) to Offset(o, o), Offset(all.width, 0f) to Offset(all.width - o, o), Offset(0f, all.height) to Offset(o, all.height - o), Offset(all.width, all.height) to Offset(all.width - o, all.height - o))) drawLine(Color.Black.copy(alpha = 0.35f), a, b, u * 0.004f)
    drawRect(Color(0xFF1D0A03), Offset(o - u * 0.012f, o - u * 0.012f), Size(u * 1.024f, u * 1.024f))
    val bed = Size(u, u); val at = Offset(o, o)
    drawRect(Brush.radialGradient(listOf(Color(0xFFF9DFAE), Color(0xFFEFC98C), Color(0xFFD8A562)), p(0.45, 0.4), u * 0.85f), at, bed)
    drawContext.canvas.save(); drawContext.canvas.clipRect(o, o, o + u, o + u)
    repeat(90) {
        val x = o + rnd.nextFloat() * u; val bend = (rnd.nextFloat() - 0.5f) * u * 0.06f
        drawPath(Path().apply { moveTo(x, o); cubicTo(x + bend, o + u * 0.3f, x - bend, o + u * 0.7f, x + bend * 0.4f, o + u) }, Color(0xFF8E5622).copy(alpha = 0.04f + rnd.nextFloat() * 0.09f), style = Stroke(u * (0.001f + rnd.nextFloat() * 0.005f)))
    }
    drawContext.canvas.restore()
    drawRect(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.42f), Color.Transparent), o, o + u * 0.030f), at, Size(u, u * 0.030f))
    drawRect(Brush.horizontalGradient(listOf(Color.Black.copy(alpha = 0.32f), Color.Transparent), o, o + u * 0.024f), at, Size(u * 0.024f, u))
    val ink = Color(0xFF3B1B0B); val red = Color(0xFFB3202F)
    val half = CarromBoard.BASE_HALF; val y = CarromBoard.BASE_Y; val gap = CarromBoard.STRIKER
    for (k in 0..3) rotate(k * 90f, p(0.5, 0.5)) {
        for (d in listOf(-gap, gap)) drawLine(ink, p(0.5 - half, y + d), p(0.5 + half, y + d), u * (if (d > 0) 0.0055f else 0.0030f))
        for (s in listOf(-1, 1)) {
            val c = p(0.5 + s * half, y); val r = gap.toFloat() * u
            drawCircle(Brush.linearGradient(listOf(Color(0xFFE8475A), red, Color(0xFF7C0F1C)), c - Offset(r, r), c + Offset(r, r)), r * 0.80f, c); drawCircle(ink, r, c, style = Stroke(u * 0.0045f))
        }
        // Corner arrow with its arc.
        val a = p(0.155, 0.845); val b = p(0.285, 0.715)
        drawLine(ink, a, b, u * 0.0035f)
        drawPath(Path().apply { moveTo(a.x - u * 0.016f, a.y + u * 0.016f); lineTo(a.x + u * 0.020f, a.y + u * 0.004f); lineTo(a.x - u * 0.004f, a.y - u * 0.020f); close() }, ink)
        drawArc(ink, -225f, 270f, false, b - Offset(u * 0.024f, u * 0.024f) + Offset(u * 0.017f, -u * 0.017f), Size(u * 0.048f, u * 0.048f), style = Stroke(u * 0.0035f, cap = StrokeCap.Round))
    }
    val c = p(0.5, 0.5)
    drawCircle(ink, u * 0.118f, c, style = Stroke(u * 0.006f)); drawCircle(ink, u * 0.106f, c, style = Stroke(u * 0.002f))
    for (k in 0..7) rotate(k * 45f, c) {
        val tip = Offset(c.x, c.y - u * 0.068f)
        for ((s, col) in listOf(-1 to red, 1 to ink)) drawPath(Path().apply { moveTo(tip.x, tip.y); lineTo(c.x, c.y); lineTo(c.x + s * u * 0.024f, c.y - u * 0.042f); close() }, col.copy(alpha = 0.82f))
    }
    drawCircle(Color(0xFFF1D29B), u * 0.0235f, c); drawCircle(red, u * 0.0235f, c, style = Stroke(u * 0.005f))
    for (h in CarromBoard.surface.pockets) {
        val q = p(h.x, h.y); val r = h.radius.toFloat() * u
        drawCircle(Brush.linearGradient(listOf(Color(0xFF6A3514), Color(0xFFF3C98B)), q - Offset(r, r), q + Offset(r, r)), r * 1.10f, q)
        drawCircle(Brush.radialGradient(listOf(Color(0xFF050302), Color(0xFF0B0604), Color(0xFF2B150A)), q + Offset(r * 0.15f, r * 0.2f), r * 1.05f), r, q)
        for (i in -2..2) { drawLine(Color.White.copy(alpha = 0.08f), q + Offset(i * r * 0.35f, -r * 0.7f), q + Offset(i * r * 0.35f, r * 0.7f), u * 0.0018f); drawLine(Color.White.copy(alpha = 0.08f), q + Offset(-r * 0.7f, i * r * 0.35f), q + Offset(r * 0.7f, i * r * 0.35f), u * 0.0018f) }
    }
}

private class Falling(val id: Int, val x: Double, val y: Double, val px: Double, val py: Double, var age: Double = 0.0)

@Composable
private fun CarromTable(state: CarromState, transition: Transition<CarromState, CarromShot>?, aim: CarromAim, mine: Boolean, viewSide: Int, localSeats: List<Int>, onShoot: (CarromShot) -> Unit, onAnimated: (Long) -> Unit) {
    val sound = LocalServices.current.sound
    val fx = rememberEffects()
    val nudge = remember { Animatable(0f) }
    val back = remember { Animatable(1f) }
    val glow by Pulse(650)
    var sim by remember { mutableStateOf<DiscSim?>(null) }
    var frame by remember { mutableLongStateOf(0L) }
    var ghost by remember { mutableStateOf<Float?>(null) }
    var spin by remember { mutableStateOf(0f) }
    val falling = remember { ArrayList<Falling>() }
    val trail = remember { ArrayDeque<Offset>() }
    // Coins that glide back to the centre after a foul: id to its start point.
    val returning = remember { HashMap<Int, Offset>() }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val px = constraints.maxWidth; val u = px / (1f + 2 * FRAME); val o = FRAME * u
        val board = remember(px) { bakeCarrom(px) }
        fun v(x: Double, y: Double): Offset = CarromBoard.toView(viewSide, x, y).let { Offset(it.first.toFloat(), it.second.toFloat()) }
        fun screen(p: Offset) = Offset(o + p.x * u, o + p.y * u)

        LaunchedEffect(transition?.id) {
            val t = transition ?: return@LaunchedEffect
            val shot = t.action; val before = t.before
            if (t.seat !in localSeats) {
                // Show where the opponent places the striker and how he aims.
                val from = ghost ?: 0f
                nudge.snapTo(0f); nudge.animateTo(1f, tween(380, easing = FastOutSlowInEasing)) { ghost = from + (shot.slot.toFloat() - from) * value }
                aim.dir = Offset(shot.dirX.toFloat(), shot.dirY.toFloat()); aim.power = shot.power.toFloat(); delay(420)
            }
            ghost = shot.slot.toFloat()
            nudge.snapTo(0f); nudge.animateTo(1f, tween(110)); nudge.animateTo(0f, tween(60, easing = FastOutLinearInEasing))
            aim.dir = null; aim.power = 0f
            val s = CarromGame.simulate(before, shot); falling.clear(); trail.clear(); sim = s
            sound.play(Sound.CARROM_HIT, 0.4f + 0.6f * shot.power.toFloat()); sound.tick(shot.power > 0.6)
            val k = CarromBoard.STRIKER_INDEX
            v(s.x[k], s.y[k]).let { fx.ring(it.x, it.y, Color.White.copy(alpha = 0.6f), 0.03f, 0.075f, 0.25f) }
            var seen = 0; var last = withFrameNanos { it }; var acc = 0.0; var calm = 0.0
            while (true) {
                val now = withFrameNanos { it }; val dt = ((now - last) / 1e9).coerceIn(0.0, 0.05); last = now
                acc += dt
                while (acc >= DiscSim.DT && s.moving) { s.step(); acc -= DiscSim.DT }
                if (!s.moving) acc = 0.0
                spin += (hypot(s.vx[k], s.vy[k]) * dt * 420).toFloat()
                var heard = 0
                while (seen < s.events.size) {
                    val e = s.events[seen++]; val q = (e.strength / 2.6).toFloat().coerceIn(0.05f, 1f); val at = v(e.x, e.y)
                    when (e.kind) {
                        SimEventKind.HIT -> { if (heard++ < 3) sound.play(Sound.CARROM_COIN, q, 0.9f + Random.nextFloat() * 0.2f); if (e.strength > 0.8) fx.burst(at.x, at.y, Color(0xFFFFE9B8), (4 + 9 * q).toInt(), 0.25f + 0.45f * q, 0.0055f, 0f, 0.3f) }
                        SimEventKind.CUSHION -> { if (heard++ < 3) sound.play(Sound.WALL, q * 0.8f); if (e.strength > 0.6) fx.ring(at.x, at.y, Color.White.copy(alpha = 0.35f * q), 0.015f, 0.05f, 0.22f) }
                        SimEventKind.POCKET -> {
                            val h = CarromBoard.surface.pockets[e.b]; val c = v(h.x, h.y); falling.add(Falling(e.a, e.x, e.y, h.x, h.y)); sound.play(Sound.POCKET); sound.tick(true)
                            val tone = when { e.a == k -> Arena.Coral; e.a == 0 -> Queen; teamOfPiece(e.a) == 0 -> White; else -> Color(0xFF9B8A80) }
                            fx.ring(c.x, c.y, tone, 0.035f, 0.13f, 0.5f); fx.burst(c.x, c.y, tone, if (e.a == 0) 30 else 16, 0.6f, 0.009f, 0f, 0.5f)
                        }
                    }
                }
                falling.forEach { it.age += dt }
                if (s.active[k] && s.isMoving(k)) { trail.addLast(v(s.x[k], s.y[k])); if (trail.size > 12) trail.removeFirst() } else if (trail.isNotEmpty()) trail.removeFirst()
                if (!s.moving && falling.all { it.age > 0.42 }) calm += dt
                frame = now
                if (calm > 0.22) break
            }
            // Pieces the rules put back glide from the pocket to the middle.
            returning.clear()
            t.after.pieces.forEach { p -> if (!p.potted && !s.active[p.id]) falling.firstOrNull { it.id == p.id }?.let { returning[p.id] = v(it.px, it.py) } ?: run { returning[p.id] = Offset(0.5f, 1.05f) } }
            falling.clear(); trail.clear()
            if (returning.isNotEmpty()) back.snapTo(0f)
            onAnimated(t.id); sim = null; ghost = null
            if (returning.isNotEmpty()) { back.animateTo(1f, spring(0.72f, Spring.StiffnessLow)); returning.clear() }
        }

        val act by rememberUpdatedState(mine); val current by rememberUpdatedState(state); val shoot by rememberUpdatedState(onShoot)
        Canvas(Modifier.fillMaxSize().semantics { contentDescription = "Carrom board" }.pointerInput(px) {
            awaitEachGesture {
                val d = awaitFirstDown(); if (!act) return@awaitEachGesture
                val home = Offset(o + (0.5f + aim.slot * CarromBoard.BASE_HALF.toFloat()) * u, o + CarromBoard.BASE_Y.toFloat() * u)
                val placing = (d.position - home).getDistance() > u * 0.12f && kotlin.math.abs(d.position.y - home.y) < u * 0.06f
                while (true) {
                    val e = awaitPointerEvent(); val c = e.changes.firstOrNull { it.id == d.id } ?: break
                    c.consume(); if (!act) break
                    if (placing) { val s = (((c.position.x - o) / u - 0.5f) / CarromBoard.BASE_HALF.toFloat()).coerceIn(-1f, 1f); if (current.canPlace(s.toDouble())) aim.slot = s; if (!c.pressed) break else continue }
                    // Sling: the stroke goes opposite to the pull.
                    val pull = d.position - c.position; val len = pull.getDistance()
                    val power = ((len - u * 0.03f) / (u * 0.38f)).coerceIn(0f, 1f)
                    if (power > 0f) { var n = pull / len; if (n.y > 0f) n = Offset(if (n.x < 0) -1f else 1f, 0f); aim.dir = n; aim.power = power } else { aim.dir = null; aim.power = 0f }
                    if (!c.pressed) {
                        val n = aim.dir
                        if (n != null && power > 0.03f) { val l = sqrt((n.x * n.x + n.y * n.y).toDouble()); shoot(CarromShot(aim.slot.toDouble(), n.x / l, n.y / l, power.toDouble())) }
                        aim.dir = null; aim.power = 0f
                        break
                    }
                }
            }
        }) {
            drawRoundRect(Color.Black.copy(alpha = 0.5f), Offset(px * 0.012f, px * 0.025f), Size(px * 0.976f, px * 0.99f), CornerRadius(u * 0.05f))
            drawImage(board)
            frame
            val s = sim; val shown = transition?.before ?: state
            val rc = CarromBoard.COIN.toFloat() * u; val rs = CarromBoard.STRIKER.toFloat() * u
            val side = shown.side
            // Baseline of the player on turn.
            if (state.outcome == null && s == null) rotate(((side - viewSide + 4) % 4) * -90f, screen(Offset(0.5f, 0.5f))) {
                val w = CarromBoard.BASE_HALF.toFloat() - 0.031f
                drawRect(Color(0xFF12A070).copy(alpha = 0.10f + 0.24f * glow), screen(Offset(0.5f - w, CarromBoard.BASE_Y.toFloat() - 0.028f)), Size(w * 2 * u, 0.056f * u))
            }
            trail.forEachIndexed { i, p -> drawCircle(Color(0xFFBDE8FF).copy(alpha = 0.022f * i), rs * (0.4f + 0.05f * i), screen(p)) }
            falling.forEach { f ->
                val a = (f.age / 0.36).coerceIn(0.0, 1.0).toFloat(); if (a >= 1f) return@forEach
                val e = 1 - (1 - a) * (1 - a); val p = screen(v(f.x + (f.px - f.x) * e, f.y + (f.py - f.y) * e))
                if (f.id == CarromBoard.STRIKER_INDEX) striker(p, rs * (1 - 0.4f * a), spin) else coin(p, rc * (1 - 0.4f * a), colorOf(f.id), 1 - a * a)
                drawCircle(Color.Black.copy(alpha = 0.5f * a), rs * (1 - 0.35f * a), p)
            }
            val local = mine && s == null
            val slot = if (local) aim.slot else ghost ?: 0f
            val spot = shown.strikerSpot(slot.toDouble()).let { v(it.first, it.second) }
            val dir = aim.dir?.let { n -> CarromBoard.dirToBoard(side, n.x.toDouble(), n.y.toDouble()).let { CarromBoard.dirToView(viewSide, it.first, it.second) }.let { Offset(it.first.toFloat(), it.second.toFloat()) } }
            if (s == null && dir != null) aimGuide(shown, spot, dir, aim.power, viewSide, u, o)
            fun shade(p: Offset, r: Float) = drawCircle(Brush.radialGradient(listOf(Color.Black.copy(alpha = 0.50f), Color.Black.copy(alpha = 0.22f), Color.Transparent), p + Offset(r * 0.28f, r * 0.38f), r * 1.22f), r * 1.22f, p + Offset(r * 0.28f, r * 0.38f))
            for (p in shown.pieces) {
                if (if (s != null) !s.active[p.id] else p.potted) continue
                val home = if (s != null) v(s.x[p.id], s.y[p.id]) else v(p.x, p.y)
                val from = returning[p.id]
                val at = screen(if (s == null && transition == null && from != null) from + (home - from) * back.value else home)
                shade(at, rc); coin(at, rc, colorOf(p.id))
                if (p.id == 0) drawCircle(Color.White.copy(alpha = 0.35f + 0.4f * glow), rc * 0.10f, at)
            }
            if (s != null) { val k = CarromBoard.STRIKER_INDEX; if (s.active[k]) screen(v(s.x[k], s.y[k])).let { shade(it, rs); striker(it, rs, spin) } }
            else if (state.outcome == null) {
                val pullBack = if (dir != null && local) dir * (-0.045f * aim.power) else if (dir != null) dir * (-0.045f * nudge.value) else Offset.Zero
                val at = screen(spot + pullBack)
                if (local) drawCircle(Color.White.copy(alpha = 0.3f + 0.4f * glow), rs * (1.35f + 0.18f * glow), at, style = Stroke(rs * 0.10f))
                shade(at, rs); striker(at, rs, spin)
            }
            drawContext.transform.translate(o, o); with(fx) { paint(u) }; drawContext.transform.translate(-o, -o)
        }
    }
}

private fun colorOf(id: Int) = when (teamOfPiece(id)) { 0 -> White; 1 -> Black; else -> Queen }

private fun DrawScope.aimGuide(state: CarromState, from: Offset, d: Offset, power: Float, viewSide: Int, u: Float, o: Float) {
    fun screen(p: Offset) = Offset(o + p.x * u, o + p.y * u)
    val rs = CarromBoard.STRIKER.toFloat(); val rc = CarromBoard.COIN.toFloat(); val reach = rs + rc
    var best = 9f; var target: Offset? = null
    if (d.x > 1e-6f) best = min(best, (1 - rs - from.x) / d.x); if (d.x < -1e-6f) best = min(best, (rs - from.x) / d.x)
    if (d.y > 1e-6f) best = min(best, (1 - rs - from.y) / d.y); if (d.y < -1e-6f) best = min(best, (rs - from.y) / d.y)
    for (p in state.pieces) {
        if (p.potted) continue
        val c = CarromBoard.toView(viewSide, p.x, p.y).let { Offset(it.first.toFloat(), it.second.toFloat()) }
        val f = c - from; val along = f.x * d.x + f.y * d.y; if (along <= 0) continue
        val q = reach * reach - (f.x * f.x + f.y * f.y - along * along); if (q <= 0) continue
        val t = along - sqrt(q); if (t in 0f..best) { best = t; target = c }
    }
    val g = from + d * best; val tone = powerColor(power)
    // Power fan behind the striker.
    val a = (atan2(-d.y, -d.x) * 180 / PI).toFloat()
    drawArc(Brush.radialGradient(listOf(tone.copy(alpha = 0.55f), Color.Transparent), screen(from), u * (0.06f + 0.20f * power)), a - 16f, 32f, true, screen(from) - Offset(u * (0.06f + 0.20f * power), u * (0.06f + 0.20f * power)), Size(2 * u * (0.06f + 0.20f * power), 2 * u * (0.06f + 0.20f * power)))
    drawLine(Color(0xFF1C0B04).copy(alpha = 0.85f), screen(from + d * rs * 1.2f), screen(g - d * rs), u * 0.0065f, StrokeCap.Round, PathEffect.dashPathEffect(floatArrayOf(u * 0.026f, u * 0.015f)))
    val head = screen(from + d * (rs * 1.4f + 0.05f + 0.10f * power)); rotate((atan2(d.y, d.x) * 180 / PI).toFloat(), head) { drawPath(Path().apply { moveTo(head.x + u * 0.034f, head.y); lineTo(head.x - u * 0.012f, head.y - u * 0.020f); lineTo(head.x, head.y); lineTo(head.x - u * 0.012f, head.y + u * 0.020f); close() }, tone) }
    drawCircle(Color.White.copy(alpha = 0.30f), rs * u * 0.95f, screen(g)); drawCircle(Color(0xFF1C0B04).copy(alpha = 0.8f), rs * u * 0.95f, screen(g), style = Stroke(u * 0.005f))
    target?.let { c ->
        val n = (c - g) / reach; val full = d.x * n.x + d.y * n.y
        drawLine(Color(0xFFB3202F), screen(c + n * rc), screen(c + n * (rc + 0.05f + 0.18f * full)), u * 0.0085f, StrokeCap.Round)
        val t = d - n * full; val l = t.getDistance(); if (l > 0.06f) drawLine(Color(0xFF1C0B04).copy(alpha = 0.6f), screen(g + t / l * rs), screen(g + t / l * (rs + 0.10f * l)), u * 0.005f, StrokeCap.Round)
    }
}
