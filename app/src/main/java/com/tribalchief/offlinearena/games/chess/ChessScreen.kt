package com.tribalchief.offlinearena.games.chess

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tribalchief.offlinearena.core.ui.*
import com.tribalchief.offlinearena.domain.MatchSession
import com.tribalchief.offlinearena.games.chess.ChessArt.piece
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

class BoardColors(val light: Color, val dark: Color, val frame: Color, val frameDark: Color, val text: Color, val grain: Boolean)

val ChessThemes = listOf(
    BoardColors(Color(0xFFEBCF9F), Color(0xFFA8693C), Color(0xFF5A3220), Color(0xFF2E160D), Color(0xFFE5BE86), true),
    BoardColors(Color(0xFFE6EFE4), Color(0xFF2F8567), Color(0xFF12473A), Color(0xFF072620), Color(0xFFA9DCC5), false),
)

@Composable
fun ChessScreen(session: MatchSession<ChessState, ChessAction>, info: FrameInfo) {
    val view by session.view.collectAsState()
    val services = LocalServices.current
    val settings by services.settings.settings.collectAsState()
    val me = session.viewSeat
    val state = view.shown
    val whiteBottom = me == 0
    var confirmResign by remember { mutableStateOf(false) }
    val balance = state.materialBalance
    val turn = ChessGame.turnSeat(state)

    @Composable
    fun plate(seat: Int) {
        val lead = if (seat == 0) balance else -balance
        PlayerPanel(
            view.seats[seat], turn == seat && view.outcome == null, info.type.tone.accent, if (seat == me) settings.avatar else 5, Modifier.fillMaxWidth(),
            thinking = view.thinking && turn == seat,
            status = when { turn != seat -> ChessGame.side(seat); state.position.inCheck() -> "Check!"; seat == me && view.seats[seat].kind == com.tribalchief.offlinearena.domain.SeatKind.LOCAL -> "Your move"; view.thinking -> "Thinking"; else -> "To move" },
        ) { Captured(state.capturedBy(seat == 0), lead) }
    }

    GameFrame(
        info, 1f,
        actions = listOfNotNull(
            if (!info.online) MenuAction("Undo move", ArenaIcons.Undo, view.canUndo) { session.undo() } else null,
            if (info.online) MenuAction("Offer a draw", ArenaIcons.Handshake, view.outcome == null && state.drawOfferFrom < 0) { session.act(ChessAction.OfferDraw, me) } else null,
            MenuAction("Resign", ArenaIcons.Flag, view.outcome == null, danger = true) { confirmResign = true },
        ),
        opponents = { plate(1 - me) },
        self = { plate(me) },
        controls = {
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                MoveHistory(state.moves, Modifier.weight(1f))
                if (!info.online) RoundIcon(ArenaIcons.Undo, "Undo move", { session.undo() }, enabled = view.canUndo)
                RoundIcon(ArenaIcons.Flag, "Resign", { confirmResign = true }, enabled = view.outcome == null)
            }
        },
    ) {
        ChessBoard(
            state, view.transition, whiteBottom, ChessThemes[settings.chessTheme.coerceIn(0, 1)], session.canAct(view), view.round,
            onMove = { session.act(ChessAction.Move(it.uci)) }, onAnimated = { session.finishTransition(it) },
        )
    }

    if (confirmResign) ArenaDialog("Resign this game?", "Your opponent wins the match.", "Resign", { confirmResign = false; session.act(ChessAction.Resign, me) }, { confirmResign = false }, danger = true)
    if (state.drawOfferFrom == 1 - me && view.outcome == null && info.online) {
        ArenaDialog("Draw offered", "${view.seats[1 - me].name} offers a draw.", "Accept", { session.act(ChessAction.AcceptDraw, me) }, { session.act(ChessAction.DeclineDraw, me) }, cancel = "Play on")
    }
}

@Composable
private fun Captured(pieces: List<Char>, lead: Int) {
    val px = with(LocalDensity.current) { 18.dp.roundToPx() }
    val art = remember(px) { ChessArt.render(px) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (pieces.isNotEmpty()) Canvas(Modifier.size((pieces.size * 9 + 18).dp, 26.dp)) {
            drawRoundRect(Brush.verticalGradient(listOf(Color(0xFFC79A66), Color(0xFFA9774A))), cornerRadius = CornerRadius(9.dp.toPx()))
            pieces.forEachIndexed { i, p -> art[p]?.let { drawImage(it, topLeft = Offset((i * 9 + 4).dp.toPx(), 4.dp.toPx())) } }
        }
        if (lead > 0) Text("+$lead", Modifier.padding(start = 6.dp), style = MaterialTheme.typography.labelMedium, color = Arena.Emerald)
    }
}

@Composable
private fun MoveHistory(moves: List<MoveRecord>, modifier: Modifier) {
    val list = rememberLazyListState()
    val rows = moves.chunked(2)
    LaunchedEffect(moves.size) { if (rows.isNotEmpty()) list.animateScrollToItem(rows.size - 1) }
    LazyRow(modifier.height(44.dp).panel(RoundedCornerShape(14.dp), Arena.Floor), list, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        if (rows.isEmpty()) item { Text("Moves appear here", style = MaterialTheme.typography.bodySmall, color = Arena.Muted) }
        itemsIndexed(rows) { i, r ->
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                Text("${i + 1}.", style = MaterialTheme.typography.bodySmall, color = Arena.Muted)
                r.forEachIndexed { k, m -> Text(m.san, style = MaterialTheme.typography.labelMedium, color = if (i == rows.size - 1 && k == r.size - 1) Arena.Brass else Arena.Text) }
            }
        }
    }
}

/** Wood or enamel board with frame and coordinates, painted once per size and theme. */
private fun bakeBoard(px: Int, c: BoardColors, whiteBottom: Boolean, tm: TextMeasurer, style: TextStyle): ImageBitmap = bake(px, px) {
    val m = px * FRAME
    val cell = (px - 2 * m) / 8
    val rnd = Random(11)
    val corner = CornerRadius(px * 0.028f)
    drawRoundRect(Brush.linearGradient(listOf(lerp(c.frame, Color.White, 0.18f), c.frame, c.frameDark), Offset.Zero, Offset(px.toFloat(), px.toFloat())), cornerRadius = corner)
    if (c.grain) repeat(46) { val y = rnd.nextFloat() * px; drawLine(c.frameDark.copy(alpha = 0.10f + rnd.nextFloat() * 0.16f), Offset(0f, y), Offset(px.toFloat(), y + (rnd.nextFloat() - 0.5f) * px * 0.03f), 1f + rnd.nextFloat() * 2f) }
    drawRoundRect(Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.28f), Color.Transparent, Color.Black.copy(alpha = 0.35f))), Offset(1f, 1f), Size(px - 2f, px - 2f), corner, style = Stroke(px * 0.004f))
    drawRect(Color.Black.copy(alpha = 0.45f), Offset(m - px * 0.007f, m - px * 0.007f), Size(px - 2 * m + px * 0.014f, px - 2 * m + px * 0.014f))
    for (r in 0..7) for (f in 0..7) {
        val light = (r + f) % 2 == 0
        val base = if (light) c.light else c.dark
        val o = Offset(m + f * cell, m + r * cell)
        val v = (rnd.nextFloat() - 0.5f) * 0.09f
        val tint = if (v > 0) lerp(base, Color.White, v) else lerp(base, Color.Black, -v)
        drawRect(Brush.linearGradient(listOf(lerp(tint, Color.White, 0.09f), tint, lerp(tint, Color.Black, 0.07f)), o, o + Offset(cell, cell)), o, Size(cell + 0.6f, cell + 0.6f))
        if (c.grain) clipRect(o.x, o.y, o.x + cell, o.y + cell) {
            val bend = (rnd.nextFloat() - 0.5f) * cell * 0.5f
            repeat(9) {
                val x = o.x + rnd.nextFloat() * cell * 1.2f - cell * 0.1f
                val p = Path().apply { moveTo(x, o.y); quadraticTo(x + bend, o.y + cell / 2, x + (rnd.nextFloat() - 0.5f) * cell * 0.2f, o.y + cell) }
                drawPath(p, (if (light) Color(0xFF9A6A34) else Color(0xFF4E2712)).copy(alpha = 0.07f + rnd.nextFloat() * 0.13f), style = Stroke(cell * (0.008f + rnd.nextFloat() * 0.03f)))
            }
        }
    }
    // Light falling in from the upper left.
    drawRect(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.13f), Color.Transparent, Color.Black.copy(alpha = 0.16f)), Offset(px * 0.25f, px * 0.15f), px * 1.15f), Offset(m, m), Size(px - 2 * m, px - 2 * m))
    for (i in 0..7) {
        val file = tm.measure("${if (whiteBottom) 'a' + i else 'h' - i}", style); val rank = tm.measure("${if (whiteBottom) 8 - i else i + 1}", style)
        drawText(file, c.text, Offset(m + (i + 0.5f) * cell - file.size.width / 2f, px - m / 2 - file.size.height / 2f))
        drawText(rank, c.text, Offset(m / 2 - rank.size.width / 2f, m + (i + 0.5f) * cell - rank.size.height / 2f))
    }
}

private const val FRAME = 0.044f

@Composable
fun ChessBoard(
    state: ChessState, transition: com.tribalchief.offlinearena.domain.Transition<ChessState, ChessAction>?, whiteBottom: Boolean, colors: BoardColors,
    interactive: Boolean, round: Int, onMove: (ChessMove) -> Unit, onAnimated: (Long) -> Unit,
) {
    val sound = LocalServices.current.sound
    val fx = rememberEffects()
    val tm = rememberTextMeasurer()
    val display = LocalFonts.current.display
    var selected by remember { mutableStateOf<Int?>(null) }
    var dragAt by remember { mutableStateOf<Offset?>(null) }
    var promotion by remember { mutableStateOf<ChessMove?>(null) }
    val glide = remember { Animatable(0f) }
    val dots = remember { Animatable(0f) }
    val deal = remember { Animatable(0f) }
    val topple = remember { Animatable(0f) }
    val pulse by Pulse(620)
    val pos = state.position
    val targets = remember(selected, state) { selected?.let { pos.legalMoves(it) } ?: emptyList() }

    LaunchedEffect(round) { selected = null; topple.snapTo(0f); deal.snapTo(0f); deal.animateTo(1f, tween(900)) }
    LaunchedEffect(selected) { dots.snapTo(0f); if (selected != null) dots.animateTo(1f, spring(0.6f, Spring.StiffnessMedium)) }
    LaunchedEffect(state.outcome) { if (state.outcome?.reason == "Checkmate") topple.animateTo(1f, spring(0.45f, Spring.StiffnessLow)) else topple.snapTo(0f) }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val px = constraints.maxWidth
        val m = px * FRAME
        val cell = (px - 2 * m) / 8
        val art = remember(px) { ChessArt.render((cell * 1.0f).roundToInt().coerceAtLeast(8)) }
        val textSize = with(LocalDensity.current) { (m * 0.56f).toSp() }
        val board = remember(px, colors, whiteBottom) { bakeBoard(px, colors, whiteBottom, tm, TextStyle(fontFamily = display, fontWeight = FontWeight.Bold, fontSize = textSize)) }
        fun corner(sq: Int): Offset { val f = sq and 7; val r = sq shr 3; return if (whiteBottom) Offset(m + f * cell, m + (7 - r) * cell) else Offset(m + (7 - f) * cell, m + r * cell) }
        fun squareAt(o: Offset): Int? { val c = ((o.x - m) / cell).toInt(); val r = ((o.y - m) / cell).toInt(); if (o.x < m || o.y < m || c !in 0..7 || r !in 0..7) return null; return if (whiteBottom) (7 - r) * 8 + c else r * 8 + 7 - c }

        LaunchedEffect(transition?.id) {
            val t = transition ?: return@LaunchedEffect
            val action = t.action
            if (action is ChessAction.Move) {
                val mv = ChessMove.parse(action.uci)!!
                val before = t.before.position
                val dragged = dragAt != null
                selected = null; dragAt = null
                glide.snapTo(if (dragged) 0.92f else 0f)
                val dist = hypot(((mv.from and 7) - (mv.to and 7)).toFloat(), ((mv.from shr 3) - (mv.to shr 3)).toFloat())
                val victim = before.captureSquare(mv)
                glide.animateTo(1f, tween(if (dragged) 90 else (230 + 45 * dist).toInt(), easing = FastOutSlowInEasing))
                val c = corner(mv.to) + Offset(cell / 2, cell / 2)
                if (victim >= 0) {
                    val v = corner(victim) + Offset(cell / 2, cell / 2)
                    val shade = if (before.pieceAt(victim).isUpperCase()) Color(0xFFF7E8C8) else Color(0xFF4A3D39)
                    fx.burst(v.x / px, v.y / px, shade, 20, 0.62f, 0.012f)
                    fx.burst(v.x / px, v.y / px, Arena.Brass, 9, 0.75f, 0.007f)
                    fx.ring(v.x / px, v.y / px, Color.White.copy(alpha = 0.8f), 0.03f, 0.115f)
                } else fx.ring(c.x / px, c.y / px, Color.White.copy(alpha = 0.45f), 0.03f, 0.075f, 0.32f)
                sound.play(if (t.after.position.inCheck()) Sound.CHECK else if (victim >= 0) Sound.CHESS_CAPTURE else Sound.CHESS_MOVE, pitch = 0.94f + Random.nextFloat() * 0.12f)
                sound.tick(victim >= 0)
            }
            onAnimated(t.id)
        }

        val act by rememberUpdatedState(interactive)
        val current by rememberUpdatedState(state)
        fun tryMove(from: Int, to: Int): Boolean {
            val options = current.position.legalMoves(from).filter { it.to == to }
            if (options.isEmpty()) return false
            if (options.size > 1) { promotion = options.first() } else onMove(options.first())
            return true
        }
        Canvas(
            Modifier.fillMaxSize().semantics { contentDescription = "Chess board" }.pointerInput(whiteBottom, px) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    if (!act) return@awaitEachGesture
                    val sq = squareAt(down.position) ?: return@awaitEachGesture
                    val p = current.position
                    val own = p.pieceAt(sq).let { it != '.' && it.isUpperCase() == p.whiteToMove }
                    val was = selected
                    if (was != null && !own) { if (!tryMove(was, sq)) selected = null; return@awaitEachGesture }
                    if (!own) return@awaitEachGesture
                    selected = sq
                    if (was != sq) sound.tick()
                    var dragging = false
                    while (true) {
                        val e = awaitPointerEvent()
                        val ch = e.changes.firstOrNull { it.id == down.id } ?: break
                        if (!ch.pressed) {
                            if (dragging) { val to = squareAt(ch.position); if (to == null || to == sq || !tryMove(sq, to)) dragAt = null else if (promotion != null) dragAt = null }
                            else if (was == sq) selected = null
                            break
                        }
                        if (!dragging && (ch.position - down.position).getDistance() > viewConfiguration.touchSlop) dragging = true
                        if (dragging) { dragAt = ch.position; ch.consume() }
                    }
                }
            },
        ) {
            drawRoundRect(Color.Black.copy(alpha = 0.45f), Offset(px * 0.012f, px * 0.022f), Size(px * 0.976f, px * 0.99f), CornerRadius(px * 0.03f))
            drawImage(board)
            val moving = (transition?.action as? ChessAction.Move)?.let { ChessMove.parse(it.uci) }
            val basePos = transition?.before?.position ?: pos
            val last = moving ?: state.lastMove
            if (last != null) for ((sq, a) in listOf(last.from to 0.34f, last.to to 0.52f)) drawRect(Color(0xFFF6D65B).copy(alpha = a), corner(sq), Size(cell, cell))

            // Check warning around the king.
            if (moving == null && pos.inCheck()) {
                val c = corner(pos.kingSquare(pos.whiteToMove)) + Offset(cell / 2, cell / 2)
                drawCircle(Brush.radialGradient(listOf(Color(0xFFFF2D2D).copy(alpha = 0.95f), Color(0xFFFF2D2D).copy(alpha = 0.25f + 0.35f * pulse), Color.Transparent), c, cell * (0.72f + 0.14f * pulse)), cell * 0.95f, c)
            }
            selected?.let { sq ->
                val o = corner(sq)
                drawRect(Arena.Emerald.copy(alpha = 0.42f), o, Size(cell, cell))
                drawRect(Arena.Emerald, o + Offset(1.5f, 1.5f), Size(cell - 3f, cell - 3f), style = Stroke(cell * 0.045f))
            }
            targets.distinctBy { it.to }.forEach { t ->
                val c = corner(t.to) + Offset(cell / 2, cell / 2)
                if (pos.captureSquare(t) >= 0) drawCircle(Arena.Emerald.copy(alpha = 0.85f), cell * 0.44f * dots.value, c, style = Stroke(cell * 0.075f))
                else { drawCircle(Color.Black.copy(alpha = 0.18f), cell * 0.17f * dots.value, c + Offset(0f, cell * 0.02f)); drawCircle(Arena.Emerald.copy(alpha = 0.92f), cell * 0.145f * dots.value, c) }
            }
            dragAt?.let { d -> squareAt(d)?.let { t -> if (targets.any { it.to == t }) drawRect(Color.White.copy(alpha = 0.75f), corner(t), Size(cell, cell), style = Stroke(cell * 0.06f)) } }

            val t = glide.value
            val castleRook: Pair<Int, Int>? = moving?.takeIf { basePos.isCastling(it) }?.let { if (it.to > it.from) it.from + 3 to it.from + 1 else it.from - 4 to it.from - 1 }
            val victim = moving?.let { basePos.captureSquare(it) } ?: -1
            for (row in 0..7) for (col in 0..7) {
                val sq = if (whiteBottom) (7 - row) * 8 + col else row * 8 + 7 - col
                val p = basePos.pieceAt(sq)
                if (p == '.' || sq == moving?.from || sq == castleRook?.first || (sq == selected && dragAt != null)) continue
                val o = corner(sq)
                if (sq == victim) { val k = ((t - 0.72f) / 0.28f).coerceIn(0f, 1f); sprite(art, p, o, cell, 1f - 0.4f * k, 0f, 1f - k); continue }
                // Pieces drop onto the board in a wave when a game starts.
                val d = ((deal.value * 1.9f) - (col + row) * 0.06f).coerceIn(0f, 1f); val e = 1 - (1 - d) * (1 - d) * (1 - d)
                val loser = state.outcome != null && moving == null && topple.value > 0f && p == (if (pos.whiteToMove) 'K' else 'k')
                if (loser) rotate(82f * topple.value, o + Offset(cell * 0.72f, cell * 0.9f)) { sprite(art, p, o, cell, 1f, 0f, 1f) }
                else sprite(art, p, o, cell, 1f, (if (sq == selected) 0.07f else 0f) + (1 - e) * 0.9f, e)
            }
            if (castleRook != null) { val a = corner(castleRook.first); val b = corner(castleRook.second); sprite(art, basePos.pieceAt(castleRook.first), a + (b - a) * t, cell, 1f, 0.05f * sin(PI.toFloat() * t), 1f) }
            if (moving != null) {
                val a = corner(moving.from); val b = corner(moving.to)
                val knight = basePos.pieceAt(moving.from).lowercaseChar() == 'n'
                for (k in 5 downTo 1) { val g = t - k * 0.055f; if (g > 0 && t < 1f) sprite(art, basePos.pieceAt(moving.from), a + (b - a) * g, cell, 1f, lift(g, knight), 0.10f, shadow = false) }
                sprite(art, basePos.pieceAt(moving.from), a + (b - a) * t, cell, 1f + 0.10f * sin(PI.toFloat() * t), lift(t, knight), 1f)
            }
            dragAt?.let { d -> selected?.let { sq -> sprite(art, pos.pieceAt(sq), d - Offset(cell / 2, cell * 0.72f), cell, 1.32f, 0.16f, 1f) } }
            with(fx) { paint(px.toFloat()) }
        }
    }

    promotion?.let { p -> PromotionDialog(pos.whiteToMove, { promotion = null; selected = null }) { c -> promotion = null; onMove(p.copy(promotion = c)) } }
}

private fun lift(t: Float, knight: Boolean) = (if (knight) 0.62f else 0.15f) * sin(PI.toFloat() * t.coerceIn(0f, 1f))

/** One piece with its soft shadow. [lift] is the height above the board in cells. */
private fun DrawScope.sprite(art: Map<Char, ImageBitmap>, p: Char, at: Offset, cell: Float, scale: Float, lift: Float, alpha: Float, shadow: Boolean = true) {
    val image = art[p] ?: return
    if (shadow) {
        val w = cell * (0.66f + 0.10f * lift) * scale
        val c = at + Offset(cell / 2 + cell * 0.05f + cell * 0.10f * lift, cell * 0.895f)
        drawOval(Brush.radialGradient(listOf(Color.Black.copy(alpha = 0.50f * alpha * (1 - 0.45f * abs(lift).coerceAtMost(1f))), Color.Transparent), c, w * 0.55f), Offset(c.x - w * 0.55f, c.y - w * 0.18f), Size(w * 1.1f, w * 0.36f))
    }
    translate(at.x, at.y - lift * cell) { scale(scale, scale, Offset(cell / 2, cell * 0.8f)) { drawImage(image, topLeft = Offset((cell - image.width) / 2, (cell - image.height) / 2 - cell * 0.02f), alpha = alpha) } }
}

@Composable
private fun PromotionDialog(white: Boolean, onDismiss: () -> Unit, onPick: (Char) -> Unit) {
    val names = mapOf('q' to "Queen", 'r' to "Rook", 'b' to "Bishop", 'n' to "Knight")
    Modal(onDismiss) {
        androidx.compose.foundation.layout.Column(Modifier.panel(RoundedCornerShape(26.dp)).padding(20.dp), Arrangement.spacedBy(14.dp), Alignment.CenterHorizontally) {
            Text("Promote your pawn", style = MaterialTheme.typography.headlineSmall, color = Arena.Text)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                names.forEach { (c, name) ->
                    androidx.compose.foundation.layout.Column(Modifier.pressable(label = name) { onPick(c) }.panel(RoundedCornerShape(16.dp), Color(0xFF8E5C38), Color(0xFFD9A876)).padding(6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Canvas(Modifier.size(56.dp)) { piece(if (white) c.uppercaseChar() else c, size.width) }
                        Text(name, style = MaterialTheme.typography.labelSmall, color = Color(0xFFFFEFD9))
                    }
                }
            }
        }
    }
}
