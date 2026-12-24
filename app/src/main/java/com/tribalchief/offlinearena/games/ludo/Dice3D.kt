package com.tribalchief.offlinearena.games.ludo

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/** Row-major 3x3 rotation matrix. x points right, y down and z towards the viewer. */
class Rot(val m: FloatArray) {
    operator fun times(o: Rot) = Rot(FloatArray(9) { i -> val r = i / 3; val c = i % 3; m[r * 3] * o.m[c] + m[r * 3 + 1] * o.m[3 + c] + m[r * 3 + 2] * o.m[6 + c] })
    fun apply(x: Float, y: Float, z: Float) = floatArrayOf(m[0] * x + m[1] * y + m[2] * z, m[3] * x + m[4] * y + m[5] * z, m[6] * x + m[7] * y + m[8] * z)

    companion object {
        val Identity = Rot(floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f))
        fun axis(x: Float, y: Float, z: Float, angle: Float): Rot {
            val l = kotlin.math.sqrt(x * x + y * y + z * z); val a = x / l; val b = y / l; val c = z / l
            val co = cos(angle); val s = sin(angle); val k = 1 - co
            return Rot(floatArrayOf(co + a * a * k, a * b * k - c * s, a * c * k + b * s, b * a * k + c * s, co + b * b * k, b * c * k - a * s, c * a * k - b * s, c * b * k + a * s, co + c * c * k))
        }
    }
}

/** A real cube with six faces, projected and shaded by hand. */
object Dice3D {
    private const val Q = (PI / 2).toFloat()

    // Normal, right and down vector of every face; opposite faces add up to seven.
    private class Face(val value: Int, val n: FloatArray, val u: FloatArray, val v: FloatArray)
    private fun f(vararg a: Int) = FloatArray(a.size) { a[it].toFloat() }
    private val faces = listOf(
        Face(1, f(0, 0, 1), f(1, 0, 0), f(0, 1, 0)), Face(6, f(0, 0, -1), f(-1, 0, 0), f(0, 1, 0)),
        Face(2, f(1, 0, 0), f(0, 0, -1), f(0, 1, 0)), Face(5, f(-1, 0, 0), f(0, 0, 1), f(0, 1, 0)),
        Face(3, f(0, -1, 0), f(1, 0, 0), f(0, 0, 1)), Face(4, f(0, 1, 0), f(1, 0, 0), f(0, 0, -1)),
    )

    /** Rotation that brings [value] to the front. */
    private fun front(value: Int): Rot = when (value) {
        1 -> Rot.Identity
        6 -> Rot.axis(0f, 1f, 0f, 2 * Q)
        2 -> Rot.axis(0f, 1f, 0f, -Q)
        5 -> Rot.axis(0f, 1f, 0f, Q)
        3 -> Rot.axis(1f, 0f, 0f, -Q)
        else -> Rot.axis(1f, 0f, 0f, Q)
    }

    private val rest = Rot.axis(1f, 0f, 0f, -0.36f) * Rot.axis(0f, 1f, 0f, 0.42f)

    /** Orientation while rolling: [t] runs from 0 to 1 and ends with [value] in front. */
    fun orientation(value: Int, t: Float, seed: Int): Rot {
        val left = (1 - t) * (1 - t) * (1 - t)
        val ax = 0.6f + (seed * 7 % 5) * 0.2f; val ay = if (seed % 2 == 0) 1f else -0.8f
        return rest * Rot.axis(ax, ay, 0.35f, left * 5.2f * PI.toFloat()) * front(value)
    }

    fun DrawScope.dice(center: Offset, side: Float, r: Rot, tint: Color, body: Color = Color(0xFFFFFCF5)) {
        val h = side / 2
        fun project(p: FloatArray): Offset { val k = 1f / (1f - p[2] * 0.16f); return Offset(center.x + p[0] * h * k, center.y + p[1] * h * k) }
        for (face in faces) {
            val n = r.apply(face.n[0], face.n[1], face.n[2])
            if (n[2] <= 0.03f) continue
            fun at(a: Float, b: Float): Offset = project(r.apply(face.n[0] + face.u[0] * a + face.v[0] * b, face.n[1] + face.u[1] * a + face.v[1] * b, face.n[2] + face.u[2] * a + face.v[2] * b))
            val light = (0.30f + 0.70f * (n[2] * 0.72f - n[1] * 0.62f - n[0] * 0.30f)).coerceIn(0f, 1f)
            val shade = lerp(lerp(body, tint, 0.45f), body, light).let { lerp(Color(0xFF3A2B33), it, 0.55f + 0.45f * light) }
            val quad = Path().apply { val a = at(-1f, -1f); moveTo(a.x, a.y); for ((x, y) in listOf(1f to -1f, 1f to 1f, -1f to 1f)) at(x, y).let { lineTo(it.x, it.y) }; close() }
            val edge = lerp(shade, Color.Black, 0.10f)
            drawPath(quad, edge)
            drawPath(quad, edge, style = Stroke(side * 0.10f, join = StrokeJoin.Round))
            val c = 0.30f
            val soft = Path().apply {
                at(-1f + c, -1f).let { moveTo(it.x, it.y) }
                for ((p, q, z) in listOf(Triple(1f - c to -1f, 1f to -1f, 1f to -1f + c), Triple(1f to 1f - c, 1f to 1f, 1f - c to 1f), Triple(-1f + c to 1f, -1f to 1f, -1f to 1f - c), Triple(-1f to -1f + c, -1f to -1f, -1f + c to -1f))) {
                    val a = at(p.first, p.second); val b = at(q.first, q.second); val e = at(z.first, z.second)
                    lineTo(a.x, a.y); quadraticTo(b.x, b.y, e.x, e.y)
                }
                close()
            }
            drawPath(soft, Brush.linearGradient(listOf(lerp(shade, Color.White, 0.45f * light), shade), at(-1f, -1f), at(1f, 1f)))
            for ((px, py) in pips(face.value)) {
                val rad = if (face.value == 1) 0.27f else 0.185f
                fun disc(s: Float, dx: Float) = Path().apply { for (i in 0..14) { val a = i * 2 * PI.toFloat() / 15; at(px + dx + cos(a) * s, py + dx + sin(a) * s).let { if (i == 0) moveTo(it.x, it.y) else lineTo(it.x, it.y) } }; close() }
                drawPath(disc(rad * 1.12f, 0.02f), Color.White.copy(alpha = 0.7f * light))
                drawPath(disc(rad, 0f), if (face.value == 1) tint else Color(0xFF2B1D2A))
                drawPath(disc(rad * 0.45f, -rad * 0.30f), Color.White.copy(alpha = 0.22f))
            }
        }
    }

    private fun pips(v: Int): List<Pair<Float, Float>> {
        val d = 0.5f
        return when (v) {
            1 -> listOf(0f to 0f)
            2 -> listOf(-d to -d, d to d)
            3 -> listOf(-d to -d, 0f to 0f, d to d)
            4 -> listOf(-d to -d, d to -d, -d to d, d to d)
            5 -> listOf(-d to -d, d to -d, 0f to 0f, -d to d, d to d)
            else -> listOf(-d to -d, d to -d, -d to 0f, d to 0f, -d to d, d to d)
        }
    }

    /** Height of the bouncing die, in die sides. */
    fun bounce(t: Float): Float = (1 - t) * (1 - t) * 1.35f * abs(cos(t * PI.toFloat() * 2.5f))

    fun DrawScope.diceShadow(center: Offset, side: Float, height: Float) {
        val w = side * (1.05f + height * 0.35f)
        drawOval(Brush.radialGradient(listOf(Color.Black.copy(alpha = 0.55f / (1 + height * 1.4f)), Color.Transparent), center, w * 0.72f), Offset(center.x - w * 0.72f, center.y - w * 0.24f), Size(w * 1.44f, w * 0.48f))
    }
}
