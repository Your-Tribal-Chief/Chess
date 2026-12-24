package com.tribalchief.offlinearena.games.pool

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.geometry.Rect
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
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

private const val RAIL = 0.100f

/** Aim of the local player; shared by the table and the controls. */
@Stable
class PoolAim {
    var angle by mutableStateOf(-PI / 2)
    var power by mutableStateOf(0f)
    var side by mutableStateOf(0f)
    var follow by mutableStateOf(0f)
    /** Where the cue ball will be placed when it is in hand. */
    var cue by mutableStateOf<Pair<Double, Double>?>(null)
}

@Composable
fun rememberBallRenderer(px: Int): BallRenderer {
    val tm = rememberTextMeasurer()
    val display = LocalFonts.current.display
    return remember(px) { BallRenderer(px, tm, TextStyle(fontFamily = display, fontWeight = FontWeight.Black, fontSize = 30.sp)) }
}

@Composable
fun PoolScreen(session: MatchSession<PoolState, PoolShot>, info: FrameInfo) {
    val view by session.view.collectAsState()
    val settings by LocalServices.current.settings.settings.collectAsState()
    val state = view.shown
    val me = session.viewSeat
    val turn = PoolGame.turnSeat(state)
    val aim = remember { PoolAim() }
    val mine = session.canAct(view)

    LaunchedEffect(state, mine) {
        aim.power = 0f; aim.side = 0f; aim.follow = 0f
        aim.cue = if (state.ballInHand) state.balls[0].x to state.balls[0].y else null
        val from = state.balls[0]
        // Start by pointing at the nearest ball that may be hit.
        val target = if (state.breakShot) state.balls[1] else state.legalTargets().map { state.balls[it] }.minByOrNull { hypot(it.x - from.x, it.y - from.y) }
        if (target != null) aim.angle = atan2(target.y - from.y, target.x - from.x)
    }

    @Composable
    fun plate(seat: Int, modifier: Modifier) {
        PlayerPanel(
            view.seats[seat], turn == seat && view.transition == null, info.type.tone.accent, if (seat == me) settings.avatar else 2, modifier, compact = true, thinking = view.thinking && turn == seat,
            status = when {
                turn == seat && state.note.isNotEmpty() -> state.note
                turn == seat -> if (view.seats[seat].kind == SeatKind.LOCAL) "Your shot" else "To play"
                state.solidsSeat < 0 -> "Open table"
                state.onEight(seat) -> "On the 8 ball"
                else -> if (state.solidsSeat == seat) "Solids" else "Stripes"
            },
        ) { BallTray(state, seat) }
    }

    val fire: (Float) -> Unit = { p ->
        val c = aim.cue
        session.act(PoolShot(cos(aim.angle), sin(aim.angle), p.toDouble().coerceIn(0.03, 1.0), aim.side.toDouble(), aim.follow.toDouble(), c?.first, c?.second))
    }
    GameFrame(
        info, (1f + 2 * RAIL) / (PoolTable.L.toFloat() + 2 * RAIL), emptyList(),
        opponents = {
            // Both players share one row, which leaves the height to the table.
            if (LocalWide.current) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { plate(1 - me, Modifier.fillMaxWidth()); plate(me, Modifier.fillMaxWidth()) }
            else Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) { plate(me, Modifier.weight(1f)); plate(1 - me, Modifier.weight(1f)) }
        },
        self = {},
        controls = {
            if (LocalWide.current) Column(verticalArrangement = Arrangement.spacedBy(14.dp), horizontalAlignment = Alignment.CenterHorizontally) { SpinPad(aim, mine); PowerBar(mine, aim.power, { aim.power = it }, fire, Modifier.fillMaxWidth(), "Pull to shoot") }
            else Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { SpinPad(aim, mine); PowerBar(mine, aim.power, { aim.power = it }, fire, Modifier.weight(1f)) }
        },
    ) { PoolBoard(state, view.transition, aim, mine, view.outcome == null, settings.poolCloth, info.localSeats) { session.finishTransition(it) } }
}

@Composable
private fun BallTray(state: PoolState, seat: Int) {
    val px = with(LocalDensity.current) { 16.dp.roundToPx() }
    val renderer = rememberBallRenderer(px)
    val services = LocalServices.current
    val images = remember(px) { (1..15).associateWith { id -> services.surface(px).also { renderer.paint(id, BallView.restRotation(id), it) }.image } }
    val ids = if (state.solidsSeat < 0) emptyList() else state.remaining(seat).ifEmpty { listOf(8) }
    Canvas(Modifier.padding(top = 3.dp).fillMaxWidth().height(20.dp)) {
        val r = size.height * 0.5f; val step = min(17.dp.toPx(), (size.width - 4.dp.toPx()) / 7)
        drawRoundRect(Color.Black.copy(alpha = 0.32f), cornerRadius = CornerRadius(r))
        ids.forEachIndexed { i, id -> images[id]?.let { drawImage(it, topLeft = Offset(2.dp.toPx() + i * step, 2.dp.toPx())) } }
        for (i in ids.size until 7) drawCircle(Color.White.copy(alpha = 0.10f), 3.dp.toPx(), Offset(2.dp.toPx() + (i + 0.5f) * step, r))
    }
}

/** Cue ball seen from behind: drag the dot to choose where the tip strikes. */
@Composable
private fun SpinPad(aim: PoolAim, enabled: Boolean) {
    val on by rememberUpdatedState(enabled)
    Canvas(Modifier.size(56.dp).semantics { contentDescription = "Cue ball spin" }.pointerInput(Unit) {
        awaitEachGesture {
            val d = awaitFirstDown()
            if (!on) return@awaitEachGesture
            var p = d.position
            while (true) {
                val c = Offset(size.width / 2f, size.height / 2f); val r = size.width * 0.36f
                var x = (p.x - c.x) / r; var y = (p.y - c.y) / r; val l = hypot(x, y); if (l > 1f) { x /= l; y /= l }
                if (hypot(x, y) < 0.16f) { x = 0f; y = 0f }
                aim.side = x; aim.follow = -y
                val e = awaitPointerEvent(); val ch = e.changes.firstOrNull { it.id == d.id } ?: break
                ch.consume(); if (!ch.pressed) break; p = ch.position
            }
        }
    }) {
        val r = size.minDimension / 2; val a = if (enabled) 1f else 0.45f
        drawCircle(Brush.radialGradient(listOf(Color.White, Color(0xFFF1EBDC), Color(0xFFA9A08C)), center - Offset(r * 0.3f, r * 0.35f), r * 1.5f), r * 0.96f, alpha = a)
        drawLine(Color.Black.copy(alpha = 0.13f), Offset(center.x, r * 0.3f), Offset(center.x, size.height - r * 0.3f), 1.dp.toPx()); drawLine(Color.Black.copy(alpha = 0.13f), Offset(r * 0.3f, center.y), Offset(size.width - r * 0.3f, center.y), 1.dp.toPx())
        val p = center + Offset(aim.side * r * 0.62f, -aim.follow * r * 0.62f)
        drawCircle(Color(0xFFD7263D), r * 0.19f, p, alpha = a); drawCircle(Color.White.copy(alpha = 0.6f * a), r * 0.06f, p - Offset(r * 0.06f, r * 0.06f))
    }
}

private class Cloth(val light: Color, val mid: Color, val dark: Color, val cushion: Color)
private val Cloths = listOf(
    Cloth(Color(0xFF2FAE7C), Color(0xFF138058), Color(0xFF07432F), Color(0xFF1E9A6D)),
    Cloth(Color(0xFF3C93E0), Color(0xFF1B62B4), Color(0xFF0A2C63), Color(0xFF2B7CD0)),
)

/** Rails, cloth, pockets and markings, painted once in portrait orientation. */
private fun bakeTable(w: Int, h: Int, cloth: Cloth): ImageBitmap = bake(w, h) {
    val u = w / (1f + 2 * RAIL); val o = RAIL * u; val rnd = Random(5)
    fun p(x: Double, y: Double) = Offset(o + x.toFloat() * u, o + y.toFloat() * u)
    val W = PoolTable.W; val L = PoolTable.L
    val outer = CornerRadius(u * 0.085f)
    drawRoundRect(Brush.linearGradient(listOf(Color(0xFF8A4B27), Color(0xFF55270F), Color(0xFF2C1207)), Offset.Zero, Offset(w.toFloat(), h.toFloat())), cornerRadius = outer)
    val frame = Path().apply { addRoundRect(androidx.compose.ui.geometry.RoundRect(Rect(Offset.Zero, size), outer)) }
    drawContext.canvas.save(); drawContext.canvas.clipPath(frame)
    repeat(150) {
        val y = rnd.nextFloat() * h; val a = 0.05f + rnd.nextFloat() * 0.13f; val c = if (rnd.nextBoolean()) Color(0xFF1E0A02) else Color(0xFFCB8350)
        drawLine(c.copy(alpha = a), Offset(0f, y), Offset(w.toFloat(), y + (rnd.nextFloat() - 0.5f) * u * 0.05f), 1f + rnd.nextFloat() * u * 0.004f)
    }
    drawContext.canvas.restore()
    drawRoundRect(Brush.verticalGradient(listOf(Color(0xFFE3A777).copy(alpha = 0.7f), Color.Transparent, Color.Black.copy(alpha = 0.6f))), Offset(u * 0.006f, u * 0.006f), Size(w - u * 0.012f, h - u * 0.012f), CornerRadius(u * 0.08f), style = Stroke(u * 0.007f))
    // Bed
    val bed = u * 0.052f
    drawRoundRect(Color.Black.copy(alpha = 0.55f), Offset(o - bed - u * 0.006f, o - bed - u * 0.006f), Size(w - 2 * (o - bed) + u * 0.012f, h - 2 * (o - bed) + u * 0.012f), CornerRadius(u * 0.03f))
    drawRect(cloth.dark, Offset(o - bed, o - bed), Size(w - 2 * (o - bed), h - 2 * (o - bed)))
    val felt = Offset(o, o); val fs = Size(w - 2 * o, h - 2 * o)
    drawRect(Brush.radialGradient(listOf(cloth.light, cloth.mid, lerp(cloth.mid, cloth.dark, 0.62f)), Offset(w * 0.5f, h * 0.42f), h * 0.62f), felt, fs)
    repeat(5200) { val a = rnd.nextFloat(); drawCircle((if (a > 0.5f) Color.White else Color.Black).copy(alpha = 0.022f + rnd.nextFloat() * 0.03f), u * 0.0016f + rnd.nextFloat() * u * 0.0014f, Offset(o + rnd.nextFloat() * fs.width, o + rnd.nextFloat() * fs.height)) }
    // Markings
    val head = p(0.0, PoolTable.HEAD_LINE)
    drawLine(Color.White.copy(alpha = 0.22f), head, p(W, PoolTable.HEAD_LINE), u * 0.004f)
    drawArc(Color.White.copy(alpha = 0.16f), 0f, 180f, false, p(0.5 - 0.14, PoolTable.HEAD_LINE - 0.14), Size(u * 0.28f, u * 0.28f), style = Stroke(u * 0.004f))
    for (q in listOf(p(W / 2, PoolTable.FOOT_Y), p(W / 2, PoolTable.HEAD_LINE))) drawCircle(Color.White.copy(alpha = 0.35f), u * 0.007f, q)
    // Shadow of the cushions on the cloth
    drawRect(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.45f), Color.Transparent), o, o + u * 0.045f), felt, Size(fs.width, u * 0.045f))
    drawRect(Brush.horizontalGradient(listOf(Color.Black.copy(alpha = 0.38f), Color.Transparent), o, o + u * 0.035f), felt, Size(u * 0.035f, fs.height))
    // Pocket shelves first, cushions over them
    val holes = listOf(p(-0.012, -0.012), p(W + 0.012, -0.012), p(-0.034, L / 2), p(W + 0.034, L / 2), p(-0.012, L + 0.012), p(W + 0.012, L + 0.012))
    val c = 0.096; val s = 0.073; val d = 0.050
    fun cushion(vararg q: Pair<Double, Double>, lit: Boolean) {
        val path = Path().apply { q.forEachIndexed { i, (x, y) -> val a = p(x, y); if (i == 0) moveTo(a.x, a.y) else lineTo(a.x, a.y) }; close() }
        val a = p(q[0].first, q[0].second); val b = p(q[3].first, q[3].second)
        val horizontal = kotlin.math.abs(q[0].second - q[1].second) < 1e-9
        val nose = if (horizontal) Offset(0f, a.y) to Offset(0f, b.y) else Offset(a.x, 0f) to Offset(b.x, 0f)
        drawPath(path, Brush.linearGradient(listOf(lerp(cloth.cushion, Color.White, if (lit) 0.34f else 0.10f), cloth.cushion, lerp(cloth.cushion, Color.Black, 0.42f)), nose.first, nose.second))
        drawLine(Color.White.copy(alpha = if (lit) 0.40f else 0.16f), a, p(q[1].first, q[1].second), u * 0.004f)
    }
    cushion(c to 0.0, W - c to 0.0, W - c + 0.036 to -d, c - 0.036 to -d, lit = false)
    cushion(c to L, W - c to L, W - c + 0.036 to L + d, c - 0.036 to L + d, lit = true)
    for ((x, out, lit) in listOf(Triple(0.0, -d, false), Triple(W, W + d, true))) {
        cushion(x to c, x to L / 2 - s, out to L / 2 - s + 0.014, out to c - 0.036, lit = lit)
        cushion(x to L / 2 + s, x to L - c, out to L - c + 0.036, out to L / 2 + s - 0.014, lit = lit)
    }
    holes.forEachIndexed { i, q ->
        val r = u * (if (i == 2 || i == 3) 0.056f else 0.062f)
        drawCircle(Brush.linearGradient(listOf(Color(0xFFF7D98A), Color(0xFF9C6A22), Color(0xFFE9BE65), Color(0xFF6B4311)), q - Offset(r, r), q + Offset(r, r)), r * 1.14f, q)
        drawCircle(Color(0xFF1A0D05), r * 1.0f, q)
        drawCircle(Brush.radialGradient(listOf(Color.Black, Color(0xFF020202), Color(0xFF20160F)), q + Offset(r * 0.12f, r * 0.2f), r), r * 0.95f, q)
    }
    // Diamond sights
    fun sight(x: Float, y: Float) { val r = u * 0.0095f; val q = Path().apply { moveTo(x, y - r * 1.4f); lineTo(x + r, y); lineTo(x, y + r * 1.4f); lineTo(x - r, y); close() }; drawPath(q, Brush.linearGradient(listOf(Color(0xFFFFFBEF), Color(0xFFCDB98A)), Offset(x - r, y - r), Offset(x + r, y + r))) }
    val e = (RAIL * 0.24f) * u
    for (i in 1..3) { sight(o + u * i / 4f, e); sight(o + u * i / 4f, h - e) }
    for (i in 1..7) if (i != 4) { val y = o + (L.toFloat() * i / 8f) * u; sight(e, y); sight(w - e, y) }
}

/** What the cue ball meets first along the aim line. */
private class Sight(val x: Double, val y: Double, val target: Int, val ox: Double, val oy: Double)

private fun sight(s: PoolState, cx: Double, cy: Double, dx: Double, dy: Double): Sight {
    val r = PoolTable.R
    var best = 10.0; var hit = -1
    if (dx > 1e-9) best = min(best, (PoolTable.W - r - cx) / dx); if (dx < -1e-9) best = min(best, (r - cx) / dx)
    if (dy > 1e-9) best = min(best, (PoolTable.L - r - cy) / dy); if (dy < -1e-9) best = min(best, (r - cy) / dy)
    for (b in s.balls) {
        if (b.id == 0 || b.potted) continue
        val fx = b.x - cx; val fy = b.y - cy
        val along = fx * dx + fy * dy; if (along <= 0) continue
        val off = fx * fx + fy * fy - along * along; val q = 4 * r * r - off; if (q <= 0) continue
        val t = along - sqrt(q); if (t in 0.0..best) { best = t; hit = b.id }
    }
    val x = cx + dx * best; val y = cy + dy * best
    val o = if (hit >= 0) s.balls[hit].let { ((it.x - x) / (2 * r)) to ((it.y - y) / (2 * r)) } else 0.0 to 0.0
    return Sight(x, y, hit, o.first, o.second)
}

private class Sinking(val id: Int, val x: Double, val y: Double, val px: Double, val py: Double, var age: Double = 0.0)

@Composable
private fun PoolBoard(state: PoolState, transition: Transition<PoolState, PoolShot>?, aim: PoolAim, mine: Boolean, running: Boolean, cloth: Int, localSeats: List<Int>, onAnimated: (Long) -> Unit) {
    val services = LocalServices.current
    val sound = services.sound
    val fx = rememberEffects()
    val pull = remember { Animatable(0f) }
    val cueAlpha = remember { Animatable(1f) }
    val shake = remember { Animatable(0f) }
    var sim by remember { mutableStateOf<DiscSim?>(null) }
    var frame by remember { mutableLongStateOf(0L) }
    val sinking = remember { ArrayList<Sinking>() }
    val trail = remember { ArrayDeque<Offset>() }
    val glow by Pulse(700)

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val flip = constraints.maxWidth > constraints.maxHeight
        val pw = if (flip) constraints.maxHeight else constraints.maxWidth
        val ph = if (flip) constraints.maxWidth else constraints.maxHeight
        val u = pw / (1f + 2 * RAIL); val o = RAIL * u
        val r = PoolTable.R.toFloat() * u
        val table = remember(pw, ph, cloth) { bakeTable(pw, ph, Cloths[cloth.coerceIn(0, 1)]) }
        val ballPx = (r * 2).roundToInt().coerceIn(16, 96)
        val renderer = rememberBallRenderer(ballPx)
        val balls = remember(ballPx, flip) { List(16) { BallView(it, renderer, services.surface(ballPx), flip) } }

        LaunchedEffect(transition?.id) {
            val t = transition ?: return@LaunchedEffect
            val shot = t.action
            aim.angle = atan2(shot.dirY, shot.dirX)
            if (shot.cueX != null && shot.cueY != null) aim.cue = shot.cueX to shot.cueY
            val back = 0.05f + 0.20f * shot.power.toFloat()
            cueAlpha.snapTo(1f)
            if (t.seat !in localSeats) { delay(320); pull.animateTo(back, tween(420, easing = FastOutSlowInEasing)); delay(90) } else { pull.snapTo(back) }
            pull.animateTo(-0.012f, tween(85, easing = FastOutLinearInEasing))
            sound.play(Sound.CUE, 0.35f + 0.65f * shot.power.toFloat()); sound.tick(shot.power > 0.6)
            val s = PoolGame.simulate(t.before, shot)
            trail.clear(); sinking.clear(); sim = s
            val sx = s.x[0].toFloat(); val sy = s.y[0].toFloat()
            fx.ring(sx, sy, Color.White.copy(alpha = 0.6f), 0.03f, 0.08f, 0.25f)
            var seen = 0; var last = withFrameNanos { it }; var acc = 0.0; var hidden = 0f; var calm = 0.0; var heard = 0
            while (true) {
                val now = withFrameNanos { it }
                val dt = ((now - last) / 1e9).coerceIn(0.0, 0.05); last = now
                hidden += dt.toFloat(); if (hidden < 0.35f) { cueAlpha.snapTo(1f - hidden / 0.35f); pull.snapTo(-0.012f + hidden * 0.25f) } else if (cueAlpha.value != 0f) cueAlpha.snapTo(0f)
                acc += dt
                while (acc >= DiscSim.DT && s.moving) { s.step(); acc -= DiscSim.DT; for (i in 0..15) if (s.isMoving(i)) balls[i].roll(s.wx[i], s.wy[i], s.wz[i], DiscSim.DT) }
                if (!s.moving) acc = 0.0
                heard = 0
                while (seen < s.events.size) {
                    val e = s.events[seen++]; val k = (e.strength / 3.2).toFloat().coerceIn(0.05f, 1f)
                    when (e.kind) {
                        SimEventKind.HIT -> { if (heard++ < 3) sound.play(Sound.BALL, k, 0.92f + Random.nextFloat() * 0.16f); if (e.strength > 0.9) fx.burst(e.x.toFloat(), e.y.toFloat(), Color(0xFFFFF3C8), (4 + 8 * k).toInt(), 0.25f + 0.5f * k, 0.0055f, 0f, 0.28f); if (e.strength > 3.2 && shake.value == 0f) shake.snapTo(1f) }
                        SimEventKind.CUSHION -> { if (heard++ < 3) sound.play(Sound.WALL, k * 0.7f); if (e.strength > 0.7) fx.ring(e.x.toFloat(), e.y.toFloat(), Color.White.copy(alpha = 0.30f * k), 0.02f, 0.06f + 0.04f * k, 0.25f) }
                        SimEventKind.POCKET -> {
                            val p = PoolTable.surface.pockets[e.b]; sound.play(Sound.POCKET); sound.tick(true)
                            sinking.add(Sinking(e.a, e.x, e.y, p.x, p.y)); val c = if (e.a == 0) Arena.Coral else BallColors[e.a].let { if (e.a == 8) Color.White else it }
                            fx.ring(p.x.toFloat(), p.y.toFloat(), c, 0.05f, 0.16f, 0.5f); fx.burst(p.x.toFloat(), p.y.toFloat(), c, 16, 0.55f, 0.009f, 0f, 0.5f)
                        }
                    }
                }
                sinking.forEach { it.age += dt }
                if (shake.value > 0f) shake.snapTo((shake.value - dt.toFloat() * 3.4f).coerceAtLeast(0f))
                if (s.active[0] && s.isMoving(0)) { trail.addLast(Offset(s.x[0].toFloat(), s.y[0].toFloat())); if (trail.size > 14) trail.removeFirst() } else if (trail.isNotEmpty()) trail.removeFirst()
                if (!s.moving && sinking.all { it.age > 0.45 }) { calm += dt; val k = (dt * 9).toFloat().coerceAtMost(1f); balls.forEach { it.settle(k) } }
                frame = now
                if (calm > 0.48) break
            }
            balls.forEach { it.settle(1f) }
            sinking.clear(); trail.clear()
            onAnimated(t.id)
            sim = null; pull.snapTo(0f)
            cueAlpha.animateTo(1f, tween(260))
        }

        val act by rememberUpdatedState(mine); val current by rememberUpdatedState(state)
        fun toTable(p: Offset): Pair<Double, Double> = if (flip) ((p.y - o) / u).toDouble() to PoolTable.L - ((p.x - o) / u) else ((p.x - o) / u).toDouble() to ((p.y - o) / u).toDouble()
        Canvas(Modifier.fillMaxSize().semantics { contentDescription = "Pool table" }.pointerInput(flip, pw) {
            awaitEachGesture {
                val down = awaitFirstDown()
                if (!act) return@awaitEachGesture
                val (x0, y0) = toTable(down.position)
                val cue = aim.cue
                val placing = cue != null && hypot(x0 - cue.first, y0 - cue.second) < 0.09
                var moved = false
                val base = aim.cue ?: current.balls[0].let { it.x to it.y }
                var prev = atan2(y0 - base.second, x0 - base.first)
                while (true) {
                    val e = awaitPointerEvent(); val c = e.changes.firstOrNull { it.id == down.id } ?: break
                    val (x, y) = toTable(c.position)
                    if ((c.position - down.position).getDistance() > viewConfiguration.touchSlop) moved = true
                    if (!act) break
                    if (placing) { if (moved && current.canPlaceCue(x, y)) aim.cue = x to y }
                    else {
                        val a = atan2(y - base.second, x - base.first)
                        // Turning around the cue ball gives fine control far away from it.
                        if (moved && hypot(x - base.first, y - base.second) > 0.05) { var d = a - prev; if (d > PI) d -= 2 * PI; if (d < -PI) d += 2 * PI; aim.angle += d }
                        prev = a
                        if (!c.pressed && !moved) aim.angle = a
                    }
                    c.consume()
                    if (!c.pressed) break
                }
            }
        }) {
            val wobble = if (shake.value > 0f) Offset(sin(frame / 9e6f) * shake.value * u * 0.010f, cos(frame / 7e6f) * shake.value * u * 0.010f) else Offset.Zero
            withTransform({ translate(wobble.x, wobble.y); if (flip) { translate(size.width, 0f); rotate(90f, Offset.Zero) } }) {
                drawRoundRect(Color.Black.copy(alpha = 0.5f), Offset(pw * 0.015f, pw * 0.03f), Size(pw * 0.97f, ph * 0.995f), CornerRadius(u * 0.09f))
                drawImage(table)
                frame
                val s = sim
                val shownBalls = (transition?.before ?: state).balls
                fun posOf(id: Int): Offset? = if (s != null) (if (s.active[id]) Offset(o + s.x[id].toFloat() * u, o + s.y[id].toFloat() * u) else null)
                else if (id == 0 && aim.cue != null && (mine || transition != null)) aim.cue!!.let { Offset(o + it.first.toFloat() * u, o + it.second.toFloat() * u) }
                else shownBalls[id].let { if (it.potted) null else Offset(o + it.x.toFloat() * u, o + it.y.toFloat() * u) }

                trail.forEachIndexed { i, p -> drawCircle(Color.White.copy(alpha = 0.018f * i), r * (0.35f + 0.045f * i), Offset(o + p.x * u, o + p.y * u)) }
                sinking.forEach { k ->
                    val a = (k.age / 0.38).coerceIn(0.0, 1.0).toFloat(); val e = 1 - (1 - a) * (1 - a)
                    val x = o + (k.x + (k.px - k.x) * e).toFloat() * u; val y = o + (k.y + (k.py - k.y) * e).toFloat() * u; val q = r * (1 - 0.45f * a)
                    if (a < 1f) drawImage(balls[k.id].image, IntOffset.Zero, IntSize(ballPx, ballPx), IntOffset((x - q).roundToInt(), (y - q).roundToInt()), IntSize((q * 2).roundToInt(), (q * 2).roundToInt()), alpha = 1 - a * a)
                    if (a < 1f) drawCircle(Color.Black.copy(alpha = 0.55f * a), q, Offset(x, y))
                }
                val aiming = s == null && running && (mine || transition != null)
                val cuePos = posOf(0)
                val dx = cos(aim.angle); val dy = sin(aim.angle)
                if (aiming && cuePos != null) guide(state = transition?.before ?: state, cuePos, dx, dy, u, o, r, transition == null)
                for (id in 0..15) posOf(id)?.let { p -> drawOval(Brush.radialGradient(listOf(Color.Black.copy(alpha = 0.55f), Color.Black.copy(alpha = 0.25f), Color.Transparent), p + Offset(r * 0.38f, r * 0.48f), r * 1.25f), Offset(p.x + r * 0.38f - r * 1.25f, p.y + r * 0.48f - r * 1.25f), Size(r * 2.5f, r * 2.5f)) }
                if (mine && s == null && aim.cue != null && cuePos != null) {
                    drawCircle(Color.White.copy(alpha = 0.25f + 0.45f * glow), r * (1.45f + 0.25f * glow), cuePos, style = Stroke(r * 0.13f))
                    for (k in 0..3) rotate(k * 90f, cuePos) { val y = cuePos.y - r * (2.15f + 0.2f * glow); drawPath(Path().apply { moveTo(cuePos.x - r * 0.35f, y); lineTo(cuePos.x, y - r * 0.38f); lineTo(cuePos.x + r * 0.35f, y) }, Color.White.copy(alpha = 0.9f), style = Stroke(r * 0.14f, cap = StrokeCap.Round)) }
                }
                for (id in 15 downTo 0) posOf(id)?.let { p -> drawImage(balls[id].image, IntOffset.Zero, IntSize(ballPx, ballPx), IntOffset((p.x - r).roundToInt(), (p.y - r).roundToInt()), IntSize((r * 2).roundToInt(), (r * 2).roundToInt())) }
                if (running && cueAlpha.value > 0f && (aiming || s != null)) {
                    val at = cuePos.takeIf { s == null } ?: transition?.let { t -> val c = t.action; Offset(o + (c.cueX ?: t.before.balls[0].x).toFloat() * u, o + (c.cueY ?: t.before.balls[0].y).toFloat() * u) }
                    if (at != null) cueStick(at, aim.angle, r, u, if (mine) 0.05f * aim.power * 4f + 0.012f else pull.value + 0.012f, cueAlpha.value)
                }
                drawContext.transform.translate(o, o); with(fx) { paint(u) }; drawContext.transform.translate(-o, -o)
            }
        }
    }
}

private fun DrawScope.guide(state: PoolState, cue: Offset, dx: Double, dy: Double, u: Float, o: Float, r: Float, strong: Boolean) {
    val hit = sight(state, ((cue.x - o) / u).toDouble(), ((cue.y - o) / u).toDouble(), dx, dy)
    val g = Offset(o + hit.x.toFloat() * u, o + hit.y.toFloat() * u); val d = Offset(dx.toFloat(), dy.toFloat())
    val a = if (strong) 1f else 0.5f
    drawLine(Color.White.copy(alpha = 0.85f * a), cue + d * r * 1.1f, g - d * r, u * 0.0055f, StrokeCap.Round, PathEffect.dashPathEffect(floatArrayOf(u * 0.028f, u * 0.016f)))
    val ok = hit.target < 0 || state.breakShot || hit.target in state.legalTargets()
    val tint = if (ok) Color.White else Arena.Coral
    drawCircle(tint.copy(alpha = 0.20f * a), r * 0.94f, g); drawCircle(tint.copy(alpha = 0.95f * a), r * 0.94f, g, style = Stroke(u * 0.0055f))
    if (!ok) { val q = r * 0.42f; drawLine(tint, g - Offset(q, q), g + Offset(q, q), u * 0.007f, StrokeCap.Round); drawLine(tint, g + Offset(-q, q), g + Offset(q, -q), u * 0.007f, StrokeCap.Round) }
    if (hit.target >= 0) {
        val n = Offset(hit.ox.toFloat(), hit.oy.toFloat()); val full = d.x * n.x + d.y * n.y
        val c = g + n * r * 2f
        val shade = if (!ok) Arena.Coral else BallColors[hit.target].let { if (hit.target == 8) Color.White else lerp(it, Color.White, 0.35f) }
        drawLine(shade.copy(alpha = a), c + n * r, c + n * (r + u * (0.05f + 0.20f * full)), u * 0.008f, StrokeCap.Round)
        val t = d - n * full; val tl = t.getDistance()
        if (tl > 0.05f) drawLine(Color.White.copy(alpha = 0.6f * a), g + t / tl * r, g + t / tl * (r + u * 0.13f * tl), u * 0.0055f, StrokeCap.Round)
    }
}

private fun DrawScope.cueStick(cue: Offset, angle: Double, r: Float, u: Float, gap: Float, alpha: Float) {
    rotate((angle * 180 / PI).toFloat() + 180f, cue) {
        // Drawn to the right of the ball, then turned behind it.
        val x0 = cue.x + r + gap * u; val len = u * 0.92f; val a0 = r * 0.17f; val a1 = r * 0.46f
        fun part(from: Float, to: Float, b: Brush, shadow: Boolean = false) {
            val f = a0 + (a1 - a0) * from; val t = a0 + (a1 - a0) * to; val dy = if (shadow) r * 0.55f else 0f; val xs = if (shadow) r * 0.3f else 0f
            drawPath(Path().apply { moveTo(x0 + len * from + xs, cue.y - f + dy); lineTo(x0 + len * to + xs, cue.y - t + dy); lineTo(x0 + len * to + xs, cue.y + t + dy); lineTo(x0 + len * from + xs, cue.y + f + dy); close() }, b, alpha)
        }
        fun round(c: List<Color>) = Brush.verticalGradient(c, cue.y - a1, cue.y + a1)
        part(0f, 1f, Brush.horizontalGradient(listOf(Color.Black.copy(alpha = 0.40f), Color.Black.copy(alpha = 0.22f)), x0, x0 + len), true)
        part(0f, 0.012f, round(listOf(Color(0xFF7FC4F0), Color(0xFF2D77B0))))
        part(0.012f, 0.035f, round(listOf(Color.White, Color(0xFFCFC7B4))))
        part(0.035f, 0.60f, round(listOf(Color(0xFFFBE3B4), Color(0xFFE5BC7C), Color(0xFFA8743A))))
        part(0.60f, 0.625f, round(listOf(Color(0xFFFFE9AE), Color(0xFFB37D28))))
        part(0.625f, 0.80f, round(listOf(Color(0xFF3FB491), Color(0xFF0C5A46), Color(0xFF04261E))))
        part(0.80f, 0.82f, round(listOf(Color(0xFFFFE9AE), Color(0xFFB37D28))))
        part(0.82f, 1f, round(listOf(Color(0xFF7A3B1E), Color(0xFF40190A), Color(0xFF1B0803))))
    }
}
