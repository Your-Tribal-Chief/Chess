package com.tribalchief.offlinearena.core.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/** Renders a drawing once so it can be blitted every frame. */
fun bake(width: Int, height: Int, draw: DrawScope.() -> Unit): ImageBitmap {
    val image = ImageBitmap(width.coerceAtLeast(1), height.coerceAtLeast(1))
    CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(image), Size(width.toFloat(), height.toFloat()), draw)
    return image
}

/** Short-lived sparks and rings in board coordinates. */
class EffectField {
    private class Spark(var x: Float, var y: Float, var vx: Float, var vy: Float, val size: Float, val color: Color, val life: Float, var age: Float = 0f, val gravity: Float)
    private class Ring(val x: Float, val y: Float, val from: Float, val to: Float, val color: Color, val life: Float, var age: Float = 0f)

    private val sparks = ArrayList<Spark>()
    private val rings = ArrayList<Ring>()

    /** Read inside a draw block to repaint while something is alive. */
    var tick by mutableLongStateOf(0L); private set
    val alive get() = sparks.isNotEmpty() || rings.isNotEmpty()

    fun burst(x: Float, y: Float, color: Color, count: Int = 14, speed: Float = 1f, size: Float = 0.02f, gravity: Float = 1.6f, life: Float = 0.55f) {
        repeat(count) {
            val a = Random.nextFloat() * 2 * PI.toFloat(); val v = speed * (0.35f + Random.nextFloat() * 0.65f)
            sparks.add(Spark(x, y, cos(a) * v, sin(a) * v, size * (0.5f + Random.nextFloat() * 0.6f), color, life * (0.6f + Random.nextFloat() * 0.4f), gravity = gravity))
        }
        tick++
    }

    fun ring(x: Float, y: Float, color: Color, from: Float, to: Float, life: Float = 0.45f) { rings.add(Ring(x, y, from, to, color, life)); tick++ }

    fun advance(dt: Float) {
        if (!alive) return
        sparks.forEach { it.age += dt; it.x += it.vx * dt; it.y += it.vy * dt; it.vy += it.gravity * dt; it.vx *= 1 - 1.8f * dt; it.vy *= 1 - 1.8f * dt }
        sparks.removeAll { it.age >= it.life }
        rings.forEach { it.age += dt }
        rings.removeAll { it.age >= it.life }
        tick++
    }

    /** [unit] converts board units to pixels. */
    fun DrawScope.paint(unit: Float) {
        tick
        rings.forEach { r ->
            val t = (r.age / r.life).coerceIn(0f, 1f); val e = 1 - (1 - t) * (1 - t)
            drawCircle(r.color.copy(alpha = r.color.alpha * (1 - t)), (r.from + (r.to - r.from) * e) * unit, Offset(r.x * unit, r.y * unit), style = Stroke((1 - t) * 0.10f * (r.to) * unit + 1f))
        }
        sparks.forEach { s -> val t = s.age / s.life; drawCircle(s.color.copy(alpha = (1 - t * t).coerceIn(0f, 1f)), s.size * unit * (1 - t * 0.6f), Offset(s.x * unit, s.y * unit)) }
    }
}

/** Keeps an [EffectField] moving; idles without touching the frame clock when nothing is alive. */
@Composable
fun rememberEffects(): EffectField {
    val field = remember { EffectField() }
    val wake = field.tick
    LaunchedEffect(wake == 0L, field.alive) {
        var last = withFrameNanos { it }
        while (field.alive) withFrameNanos { now -> field.advance(((now - last) / 1e9f).coerceIn(0f, 0.05f)); last = now }
    }
    return field
}

/** Paper confetti falling over the whole screen for a few seconds. */
@Composable
fun Confetti(colors: List<Color>, modifier: Modifier = Modifier) {
    class Bit(val x: Float, val delay: Float, val speed: Float, val sway: Float, val spin: Float, val w: Float, val color: Color)
    val bits = remember { val r = Random(7); List(90) { Bit(r.nextFloat(), r.nextFloat() * 1.6f, 0.28f + r.nextFloat() * 0.30f, r.nextFloat() * 6f, 200f + r.nextFloat() * 500f, 5f + r.nextFloat() * 6f, colors[it % colors.size]) } }
    var start by remember { mutableLongStateOf(0L) }
    var now by remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) { start = withFrameNanos { it }; now = start; while (now - start < 6_500_000_000L) now = withFrameNanos { it } }
    Canvas(modifier.fillMaxSize()) {
        val t = (now - start) / 1e9f
        bits.forEach { b ->
            val y = (t - b.delay) * b.speed
            if (y < -0.05f || y > 1.1f) return@forEach
            val px = (b.x + 0.035f * sin(t * 2.2f + b.sway)) * size.width; val py = y * size.height - 20f
            val w = b.w * density; val flip = abs(cos(t * 5f + b.sway))
            rotate(t * b.spin, Offset(px, py)) { drawRect(b.color.copy(alpha = min(1f, (1.1f - y) * 4)), Offset(px - w / 2, py - w * 0.3f * flip), Size(w, w * 0.6f * flip + 1f)) }
        }
    }
}

/** Radial light behind a winner. */
fun DrawScope.sunburst(center: Offset, radius: Float, color: Color, turn: Float, rays: Int = 14) {
    for (i in 0 until rays) rotate(turn * 360f + i * 360f / rays, center) {
        drawPath(androidx.compose.ui.graphics.Path().apply {
            moveTo(center.x, center.y); val w = radius * 0.10f
            lineTo(center.x - w, center.y - radius); lineTo(center.x + w, center.y - radius); close()
        }, Brush.radialGradient(listOf(color.copy(alpha = 0.30f), Color.Transparent), center, radius))
    }
}
