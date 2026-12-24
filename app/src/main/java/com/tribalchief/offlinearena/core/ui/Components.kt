package com.tribalchief.offlinearena.core.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Dark floor with two slow floodlights in the colours of the current game. */
@Composable
fun ArenaBackground(tone: GameTone? = null, modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val a by animateColorAsState(tone?.glow ?: Arena.EmeraldDeep, tween(700))
    val b by animateColorAsState(tone?.deep ?: Color(0xFF17333B), tween(700))
    val drift by rememberInfiniteTransition().animateFloat(0f, 1f, infiniteRepeatable(tween(26_000, easing = LinearEasing)))
    Box(
        modifier.fillMaxSize().background(Arena.Ink).drawBehind {
            val t = drift * 2 * PI.toFloat()
            val r = size.maxDimension
            val p = Offset(size.width * (0.15f + 0.12f * sin(t)), size.height * (-0.04f + 0.05f * cos(t)))
            drawCircle(Brush.radialGradient(listOf(a.copy(alpha = 0.42f), Color.Transparent), p, r * 0.62f), r * 0.62f, p)
            val q = Offset(size.width * (1.0f + 0.10f * cos(t)), size.height * (0.82f + 0.06f * sin(t)))
            drawCircle(Brush.radialGradient(listOf(b.copy(alpha = 0.85f), Color.Transparent), q, r * 0.60f), r * 0.60f, q)
        },
        content = content,
    )
}

/** Scales down a little while pressed. */
@Composable
fun Modifier.pressable(enabled: Boolean = true, role: Role = Role.Button, label: String? = null, onClick: () -> Unit): Modifier {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val s by animateFloatAsState(if (pressed) 0.95f else 1f, spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessMedium))
    val sound = LocalServices.current.sound
    return this.graphicsLayer { scaleX = s; scaleY = s }
        .clickable(source, null, enabled, label, role) { sound.play(Sound.TAP, 0.5f); sound.tick(); onClick() }
}

fun Modifier.panel(shape: Shape = RoundedCornerShape(20.dp), fill: Color = Arena.Panel, line: Color = Arena.Line): Modifier =
    clip(shape).background(Brush.verticalGradient(listOf(lerp(fill, Color.White, 0.045f), fill))).border(1.dp, Brush.verticalGradient(listOf(line, line.copy(alpha = 0.35f))), shape)

enum class ButtonKind { PRIMARY, QUIET, DANGER }

/** Raised button with a visible lower edge, like a key on a scoreboard. */
@Composable
fun ArenaButton(
    text: String, onClick: () -> Unit, modifier: Modifier = Modifier, icon: ImageVector? = null,
    kind: ButtonKind = ButtonKind.PRIMARY, enabled: Boolean = true, accent: Color = Arena.Emerald,
) {
    val face = when (kind) { ButtonKind.PRIMARY -> accent; ButtonKind.QUIET -> Arena.PanelHigh; ButtonKind.DANGER -> Arena.Coral }
    val ink = when (kind) { ButtonKind.PRIMARY -> lerp(accent, Color.Black, 0.82f); ButtonKind.QUIET -> Arena.Text; ButtonKind.DANGER -> Color(0xFF2B0503) }
    val alpha = if (enabled) 1f else 0.38f
    Row(
        modifier.defaultMinSize(minHeight = 50.dp).graphicsLayer { this.alpha = alpha }.pressable(enabled, onClick = onClick).drawBehind {
            val r = CornerRadius(16.dp.toPx()); val lip = 3.dp.toPx()
            drawRoundRect(lerp(face, Color.Black, 0.45f), Offset(0f, lip), Size(size.width, size.height - lip), r)
            drawRoundRect(Brush.verticalGradient(listOf(lerp(face, Color.White, 0.18f), face)), Offset.Zero, Size(size.width, size.height - lip), r)
        }.padding(horizontal = 18.dp).padding(bottom = 3.dp),
        Arrangement.spacedBy(9.dp, Alignment.CenterHorizontally), Alignment.CenterVertically,
    ) {
        if (icon != null) Icon(icon, null, Modifier.size(20.dp), tint = ink)
        Text(text, style = MaterialTheme.typography.labelLarge, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun RoundIcon(icon: ImageVector, label: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, tint: Color = Arena.Text, size: Dp = 44.dp) {
    Box(
        modifier.size(size).graphicsLayer { alpha = if (enabled) 1f else 0.35f }.pressable(enabled, label = label, onClick = onClick)
            .semantics { contentDescription = label }.panel(CircleShape, Arena.PanelHigh),
        Alignment.Center,
    ) { Icon(icon, null, Modifier.size(size * 0.48f), tint = tint) }
}

/** Two to four options side by side with a sliding highlight. */
@Composable
fun <T> Segmented(options: List<T>, selected: T, onSelect: (T) -> Unit, modifier: Modifier = Modifier, accent: Color = Arena.Emerald, label: (T) -> String) {
    val index by animateFloatAsState(options.indexOf(selected).coerceAtLeast(0).toFloat(), spring(0.75f, Spring.StiffnessMediumLow))
    Row(
        modifier.fillMaxWidth().panel(RoundedCornerShape(16.dp), Arena.Floor).padding(4.dp).drawBehind {
            val w = size.width / options.size
            drawRoundRect(Brush.verticalGradient(listOf(lerp(accent, Color.White, 0.15f), accent)), Offset(index * w, 0f), Size(w, size.height), CornerRadius(12.dp.toPx()))
        },
    ) {
        options.forEach { o ->
            val on = o == selected
            val c by animateColorAsState(if (on) lerp(accent, Color.Black, 0.82f) else Arena.Muted)
            Box(Modifier.weight(1f).defaultMinSize(minHeight = 44.dp).clip(RoundedCornerShape(12.dp)).pressable(role = Role.Tab) { onSelect(o) }, Alignment.Center) {
                Text(label(o), style = MaterialTheme.typography.titleSmall, color = c, maxLines = 1)
            }
        }
    }
}

@Composable
fun Chip(text: String, modifier: Modifier = Modifier, color: Color = Arena.Emerald, icon: ImageVector? = null) {
    Row(modifier.clip(CircleShape).background(color.copy(alpha = 0.14f)).padding(horizontal = 10.dp, vertical = 5.dp), Arrangement.spacedBy(5.dp), Alignment.CenterVertically) {
        if (icon != null) Icon(icon, null, Modifier.size(13.dp), tint = color)
        Text(text, style = MaterialTheme.typography.labelSmall, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun ThinkingDots(color: Color, modifier: Modifier = Modifier) {
    val t by rememberInfiniteTransition().animateFloat(0f, 1f, infiniteRepeatable(tween(1100, easing = LinearEasing)))
    Canvas(modifier.size(26.dp, 12.dp)) {
        for (i in 0..2) {
            val k = (sin((t - i * 0.16f) * 2 * PI.toFloat()) + 1) / 2
            drawCircle(color.copy(alpha = 0.35f + 0.65f * k), size.height * (0.17f + 0.10f * k), Offset(size.width * (0.18f + 0.32f * i), size.height * (0.62f - 0.26f * k)))
        }
    }
}

/** Local avatars: eight simple crests, no photos and no accounts. */
val AvatarColors = listOf(
    Color(0xFF2FE0A0) to Color(0xFF0B6E66), Color(0xFFFFB45E) to Color(0xFFC2452D), Color(0xFF8FA8FF) to Color(0xFF4A3FB8), Color(0xFFFF8FA3) to Color(0xFF9A2C6E),
    Color(0xFF6FE3FF) to Color(0xFF1D5FA8), Color(0xFFF7DE7A) to Color(0xFFA86A17), Color(0xFFC4F07A) to Color(0xFF3E8A3C), Color(0xFFD9DEE4) to Color(0xFF55646F),
)

@Composable
fun Avatar(index: Int, initial: String, size: Dp, modifier: Modifier = Modifier, tint: Color? = null) {
    val (a, b) = if (tint != null) lerp(tint, Color.White, 0.3f) to lerp(tint, Color.Black, 0.35f) else AvatarColors[index.mod(AvatarColors.size)]
    Box(modifier.size(size).clip(CircleShape).background(Brush.linearGradient(listOf(a, b))).drawBehind {
        drawCircle(Color.White.copy(alpha = 0.18f), this.size.width * 0.5f, Offset(this.size.width * 0.25f, this.size.height * 0.02f))
    }, Alignment.Center) {
        Text(initial.take(1).uppercase(), style = MaterialTheme.typography.titleLarge.copy(fontSize = MaterialTheme.typography.titleLarge.fontSize * (size.value / 40f)), color = Color.White)
    }
}

@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier, style = MaterialTheme.typography.titleSmall, color = Arena.Muted)
}

@Composable
fun Pulse(period: Int = 1200): androidx.compose.runtime.State<Float> =
    rememberInfiniteTransition().animateFloat(0f, 1f, infiniteRepeatable(tween(period), RepeatMode.Reverse))

@Composable
fun Loop(period: Int): androidx.compose.runtime.State<Float> =
    rememberInfiniteTransition().animateFloat(0f, 1f, infiniteRepeatable(tween(period, easing = LinearEasing)))

@Composable
fun ScreenHeader(title: String, onBack: () -> Unit, modifier: Modifier = Modifier, trailing: @Composable RowScope.() -> Unit = {}) {
    Row(modifier.fillMaxWidth().padding(PaddingValues(16.dp, 10.dp)), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        RoundIcon(ArenaIcons.Back, "Back", onBack)
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        trailing()
    }
}
