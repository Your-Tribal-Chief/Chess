package com.tribalchief.offlinearena.navigation

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tribalchief.offlinearena.core.ui.*
import com.tribalchief.offlinearena.domain.GameType
import com.tribalchief.offlinearena.games.carrom.coin
import com.tribalchief.offlinearena.games.carrom.striker
import com.tribalchief.offlinearena.games.chess.ChessArt.piece
import com.tribalchief.offlinearena.games.ludo.Dice3D
import com.tribalchief.offlinearena.games.ludo.Dice3D.dice
import com.tribalchief.offlinearena.games.ludo.LudoColors
import com.tribalchief.offlinearena.games.ludo.pawn
import com.tribalchief.offlinearena.games.pool.BallView
import com.tribalchief.offlinearena.games.pool.rememberBallRenderer
import com.tribalchief.offlinearena.games.tictactoe.mark
import kotlin.math.PI
import kotlin.math.min
import kotlin.math.sin

/** Five coloured arcs, one for each game, around a single floodlit centre. */
fun DrawScope.arenaMark(c: Offset, r: Float, turn: Float = 0f) {
    val w = r * 0.30f
    GameType.entries.forEachIndexed { i, g ->
        drawArc(Brush.linearGradient(listOf(lerp(g.tone.accent, Color.White, 0.25f), g.tone.accent), c - Offset(r, r), c + Offset(r, r)), -90f + i * 72f + 9f + turn * 360f, 54f, false, c - Offset(r - w / 2, r - w / 2), Size(2 * r - w, 2 * r - w), style = Stroke(w, cap = StrokeCap.Round))
    }
    drawCircle(Brush.radialGradient(listOf(Color.White, Arena.Emerald), c - Offset(r * 0.1f, r * 0.12f), r * 0.36f), r * 0.27f, c)
}

/** Still life of a game, drawn with the same artwork that is used on its board. */
@Composable
fun GameArt(game: GameType, modifier: Modifier = Modifier) {
    val t by Loop(5200)
    val ballPx = with(LocalDensity.current) { 46.dp.roundToPx() }
    val renderer = if (game == GameType.POOL) rememberBallRenderer(ballPx) else null
    val services = LocalServices.current
    val balls = remember(renderer) { renderer?.let { r -> listOf(8, 11, 3).map { BallView(it, r, services.surface(ballPx)).image } } }
    Canvas(modifier) {
        val s = min(size.width, size.height * 1.15f); val c = Offset(size.width / 2, size.height / 2)
        fun float(p: Float) = sin((t + p) * 2 * PI.toFloat())
        fun shadow(x: Float, y: Float, w: Float) = drawOval(Brush.radialGradient(listOf(Color.Black.copy(alpha = 0.5f), Color.Transparent), Offset(x, y), w), Offset(x - w, y - w * 0.35f), Size(w * 2, w * 0.7f))
        when (game) {
            GameType.CHESS -> {
                fun put(p: Char, x: Float, k: Float, f: Float) { val q = s * k; shadow(c.x + x * s, c.y + s * 0.38f, q * 0.42f); translate(c.x + x * s - q / 2, c.y + s * 0.40f - q * 0.94f - (float(f) + 1) * s * 0.012f) { piece(p, q) } }
                put('r', -0.33f, 0.52f, 0.2f); put('P', 0.36f, 0.42f, 0.7f); put('N', 0.17f, 0.66f, 0.45f); put('k', -0.10f, 0.84f, 0f)
            }
            GameType.LUDO -> {
                pawn(Offset(c.x - s * 0.30f, c.y + s * 0.30f), s * 0.50f, LudoColors[3], (float(0.1f) + 1) * 0.03f); pawn(Offset(c.x + s * 0.32f, c.y + s * 0.22f), s * 0.46f, LudoColors[2], (float(0.6f) + 1) * 0.03f)
                pawn(Offset(c.x - s * 0.02f, c.y + s * 0.05f), s * 0.42f, LudoColors[1], (float(0.35f) + 1) * 0.03f)
                shadow(c.x + s * 0.06f, c.y + s * 0.40f, s * 0.26f)
                dice(Offset(c.x + s * 0.06f, c.y + s * 0.21f - (float(0.8f) + 1) * s * 0.015f), s * 0.32f, Dice3D.orientation(1, 1f - 0.012f * (1 + float(0f)), 2), LudoColors[0])
            }
            GameType.CARROM -> {
                fun put(x: Float, y: Float, r: Float, tone: Color) { shadow(c.x + x * s + r * s * 0.2f, c.y + y * s + r * s * 0.5f, r * s * 1.2f); coin(Offset(c.x + x * s, c.y + y * s), r * s, tone) }
                put(-0.27f, -0.12f, 0.135f, Color(0xFFF6E7C6)); put(0.01f, -0.20f, 0.135f, Color(0xFFE02545)); put(0.29f, -0.10f, 0.135f, Color(0xFF2B2422))
                shadow(c.x + s * 0.03f, c.y + s * 0.27f, s * 0.24f); striker(Offset(c.x, c.y + s * 0.15f), s * 0.20f, t * 360f)
            }
            GameType.POOL -> balls?.let { b ->
                fun put(i: Int, x: Float, y: Float, d: Float) { val q = d * s; shadow(c.x + x * s + q * 0.12f, c.y + y * s + q * 0.45f, q * 0.62f); drawImage(b[i], androidx.compose.ui.unit.IntOffset.Zero, androidx.compose.ui.unit.IntSize(ballPx, ballPx), androidx.compose.ui.unit.IntOffset((c.x + x * s - q / 2).toInt(), (c.y + y * s - q / 2 - (float(i * 0.3f) + 1) * s * 0.01f).toInt()), androidx.compose.ui.unit.IntSize(q.toInt(), q.toInt()), filterQuality = androidx.compose.ui.graphics.FilterQuality.High) }
                put(1, -0.24f, -0.08f, 0.38f); put(2, 0.22f, -0.10f, 0.38f); put(0, 0f, 0.16f, 0.44f)
            }
            GameType.TICTACTOE -> {
                val k = s * 0.27f
                for (i in 0..8) {
                    val o = Offset(c.x + (i % 3 - 1) * k, c.y + (i / 3 - 1) * k)
                    drawRoundRect(Brush.linearGradient(listOf(Color(0xFF4A55B0), Color(0xFF242A66)), o - Offset(k / 2, k / 2), o + Offset(k / 2, k / 2)), o - Offset(k * 0.46f, k * 0.46f), Size(k * 0.92f, k * 0.92f), androidx.compose.ui.geometry.CornerRadius(k * 0.2f))
                    when (i) { 0, 4, 5 -> mark(true, o, k * 0.20f, 1f); 2, 3 -> mark(false, o, k * 0.20f, 1f); 8 -> mark(true, o, k * 0.20f, ((t * 3f) % 3f).coerceAtMost(1f)) }
                }
            }
        }
    }
}

@Composable
private fun entrance(index: Int): Float {
    val a = remember { Animatable(0f) }
    LaunchedEffect(Unit) { kotlinx.coroutines.delay(60L * index); a.animateTo(1f, spring(0.78f, Spring.StiffnessLow)) }
    return a.value
}

@Composable
private fun GameCard(game: GameType, index: Int, wide: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val e = entrance(index); val tone = game.tone; val shape = RoundedCornerShape(26.dp)
    Box(
        modifier.graphicsLayer { alpha = e.coerceIn(0f, 1f); translationY = (1 - e) * 60f }.pressable(label = "Play ${game.title}", onClick = onClick).clip(shape)
            .background(Brush.linearGradient(listOf(lerp(tone.glow, tone.deep, 0.15f), tone.deep), Offset.Zero, Offset.Infinite))
            .border(1.dp, Brush.verticalGradient(listOf(tone.accent.copy(alpha = 0.55f), tone.accent.copy(alpha = 0.08f))), shape),
    ) {
        Canvas(Modifier.fillMaxSize()) { val p = if (wide) Offset(size.width * 0.74f, size.height * 0.45f) else Offset(size.width * 0.5f, size.height * 0.32f); drawCircle(Brush.radialGradient(listOf(tone.accent.copy(alpha = 0.38f), Color.Transparent), p, size.height * 0.85f), size.height * 0.85f, p) }
        if (wide) Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(start = 20.dp), Arrangement.spacedBy(4.dp)) {
                Text(game.title, style = MaterialTheme.typography.displaySmall, color = Color.White)
                Text(game.tagline, style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = 0.78f))
                PlayPill(tone, Modifier.padding(top = 10.dp))
            }
            GameArt(game, Modifier.weight(1f).fillMaxHeight().padding(10.dp))
        } else Column(Modifier.fillMaxSize()) {
            GameArt(game, Modifier.weight(1f).fillMaxWidth().padding(top = 8.dp))
            Row(Modifier.padding(start = 14.dp, end = 10.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(game.title, style = MaterialTheme.typography.titleLarge, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(game.tagline, style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.75f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Box(Modifier.size(36.dp).clip(CircleShape).background(tone.accent), Alignment.Center) { Icon(ArenaIcons.Play, null, Modifier.size(17.dp), tint = lerp(tone.accent, Color.Black, 0.8f)) }
            }
        }
    }
}

@Composable
private fun PlayPill(tone: GameTone, modifier: Modifier) {
    Row(modifier.clip(CircleShape).background(tone.accent).padding(16.dp, 9.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
        val ink = lerp(tone.accent, Color.Black, 0.8f)
        Icon(ArenaIcons.Play, null, Modifier.size(15.dp), tint = ink); Text("Play", style = MaterialTheme.typography.labelLarge, color = ink)
    }
}

@Composable
private fun QuickAction(icon: ImageVector, text: String, tint: Color, modifier: Modifier, onClick: () -> Unit) {
    Column(modifier.pressable(label = text, onClick = onClick).panel(RoundedCornerShape(20.dp)).padding(vertical = 13.dp, horizontal = 4.dp), Arrangement.spacedBy(7.dp), Alignment.CenterHorizontally) {
        Icon(icon, null, Modifier.size(23.dp), tint = tint)
        Text(text, style = MaterialTheme.typography.labelSmall, color = Arena.Text, textAlign = TextAlign.Center, maxLines = 1)
    }
}

@Composable
fun HomeScreen(c: ArenaController) {
    val settings by c.services.settings.settings.collectAsState()
    val spin by Loop(40_000)
    ArenaBackground {
        BoxWithConstraints(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing), Alignment.TopCenter) {
            val wide = maxWidth > 620.dp
            Column(Modifier.widthIn(max = 980.dp).fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 10.dp), Arrangement.spacedBy(12.dp)) {
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                    Canvas(Modifier.size(42.dp).semantics { contentDescription = "Offline Arena" }) { arenaMark(center, size.width * 0.48f, spin) }
                    Column(Modifier.weight(1f)) {
                        Text("Offline Arena", style = MaterialTheme.typography.headlineSmall, color = Arena.Text, maxLines = 1)
                        Text("Five games, zero internet", style = MaterialTheme.typography.bodySmall, color = Arena.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    RoundIcon(ArenaIcons.Chart, "Match history", { c.open(Screen.History) }, size = 42.dp)
                    Box(Modifier.pressable(label = "Profile and settings") { c.open(Screen.Settings) }) { Avatar(settings.avatar, settings.playerName, 42.dp) }
                }
                val open = { g: GameType -> c.open(Screen.Setup(g)) }
                if (!wide) {
                    GameCard(GameType.CHESS, 0, true, Modifier.fillMaxWidth().height(176.dp)) { open(GameType.CHESS) }
                    listOf(GameType.LUDO to GameType.POOL, GameType.CARROM to GameType.TICTACTOE).forEachIndexed { i, (a, b) ->
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { GameCard(a, 1 + i * 2, false, Modifier.weight(1f).height(184.dp)) { open(a) }; GameCard(b, 2 + i * 2, false, Modifier.weight(1f).height(184.dp)) { open(b) } }
                    }
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        GameCard(GameType.CHESS, 0, true, Modifier.weight(2f).height(190.dp)) { open(GameType.CHESS) }
                        GameCard(GameType.LUDO, 1, false, Modifier.weight(1f).height(190.dp)) { open(GameType.LUDO) }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { listOf(GameType.POOL, GameType.CARROM, GameType.TICTACTOE).forEachIndexed { i, g -> GameCard(g, 2 + i, false, Modifier.weight(1f).height(184.dp)) { open(g) } } }
                }
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(9.dp)) {
                    QuickAction(ArenaIcons.Cpu, "Computer", Arena.Emerald, Modifier.weight(1f)) { c.open(Screen.Pick(false)) }
                    QuickAction(ArenaIcons.People, "Friends", Arena.Brass, Modifier.weight(1f)) { c.open(Screen.Pick(true)) }
                    QuickAction(ArenaIcons.Bluetooth, "Lobby", Color(0xFF7FB4FF), Modifier.weight(1f)) { c.open(Screen.Lobby(null)) }
                    QuickAction(ArenaIcons.Settings, "Settings", Arena.Coral, Modifier.weight(1f)) { c.open(Screen.Settings) }
                }
                Row(Modifier.fillMaxWidth().padding(top = 2.dp), Arrangement.Center) { Chip("Offline: no account, no ads, no tracking", icon = ArenaIcons.Check) }
            }
        }
    }
}

/** Choice of a game after picking a mode first. */
@Composable
fun PickScreen(c: ArenaController, online: Boolean) {
    ArenaBackground {
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing), horizontalAlignment = Alignment.CenterHorizontally) {
            ScreenHeader(if (online) "Play with friends" else "Play vs computer", { c.back() })
            Column(Modifier.widthIn(max = 640.dp).verticalScroll(rememberScrollState()).padding(16.dp, 4.dp), Arrangement.spacedBy(10.dp)) {
                GameType.entries.forEachIndexed { i, g ->
                    val e = entrance(i)
                    Row(
                        Modifier.fillMaxWidth().graphicsLayer { alpha = e.coerceIn(0f, 1f); translationX = (1 - e) * 80f }.pressable(label = g.title) { c.open(if (online) Screen.Lobby(g) else Screen.Setup(g)) }
                            .panel(RoundedCornerShape(22.dp), g.tone.deep, g.tone.accent.copy(alpha = 0.5f)).padding(8.dp), verticalAlignment = Alignment.CenterVertically,
                    ) {
                        GameArt(g, Modifier.size(104.dp, 84.dp))
                        Column(Modifier.weight(1f).padding(start = 12.dp)) {
                            Text(g.title, style = MaterialTheme.typography.titleLarge, color = Color.White)
                            Text(if (online) (if (g.maxPlayers > 2) (if (g == GameType.CARROM) "2 or 4 players" else "2 to ${g.maxPlayers} players") else "2 players") else g.tagline, style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = 0.75f))
                        }
                        Icon(ArenaIcons.Back, null, Modifier.padding(end = 10.dp).size(20.dp).graphicsLayer { rotationZ = 180f }, tint = g.tone.accent)
                    }
                }
            }
        }
    }
}
