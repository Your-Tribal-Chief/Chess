package com.tribalchief.offlinearena.games.pool

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import com.tribalchief.offlinearena.core.ui.PixelSurface
import com.tribalchief.offlinearena.core.ui.bake
import com.tribalchief.offlinearena.games.ludo.Rot
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

val BallColors = listOf(
    Color(0xFFFFFBEF), Color(0xFFFFC61A), Color(0xFF1C55E0), Color(0xFFE8252B), Color(0xFF6A2BB8), Color(0xFFFF7A14), Color(0xFF0E8A4A), Color(0xFF8E1B2E),
    Color(0xFF17171C), Color(0xFFFFC61A), Color(0xFF1C55E0), Color(0xFFE8252B), Color(0xFF6A2BB8), Color(0xFFFF7A14), Color(0xFF0E8A4A), Color(0xFF8E1B2E),
)

/**
 * Paints pool balls as real spheres. Every pixel is turned back into the ball's own coordinates,
 * so the number patches and stripes roll with the physics instead of being a flat sticker.
 */
class BallRenderer(val size: Int, tm: TextMeasurer, style: TextStyle) {
    private val nx = FloatArray(size * size)
    private val ny = FloatArray(size * size)
    private val nz = FloatArray(size * size)
    private val light = FloatArray(size * size)
    private val shine = FloatArray(size * size)
    private val cover = FloatArray(size * size)
    private val digits: List<FloatArray>
    private val buffer = IntArray(size * size)

    init {
        val r = size / 2f
        val lx = -0.42f; val ly = -0.56f; val lz = 0.71f
        for (y in 0 until size) for (x in 0 until size) {
            val i = y * size + x
            val dx = (x + 0.5f - r) / (r - 0.6f); val dy = (y + 0.5f - r) / (r - 0.6f)
            val d = sqrt(dx * dx + dy * dy)
            cover[i] = ((1f - d) * (r - 0.6f) + 0.5f).coerceIn(0f, 1f)
            val k = if (d > 0.999f) 0.999f / d else 1f
            nx[i] = dx * k; ny[i] = dy * k; nz[i] = sqrt(max(0f, 1f - nx[i] * nx[i] - ny[i] * ny[i]))
            val diff = max(0f, nx[i] * lx + ny[i] * ly + nz[i] * lz)
            // Green light bounces back from the cloth along the lower edge.
            light[i] = 0.34f + 0.74f * diff
            val hz = 2 * diff * nz[i] - lz
            shine[i] = max(0f, hz).pow(38f) * 0.95f + 0.22f * max(0f, 1f - abs(nx[i] + 0.38f) * 2.6f - abs(ny[i] + 0.55f) * 3.4f)
        }
        digits = (0..15).map { n ->
            if (n == 0) FloatArray(0) else {
                val map = bake(GLYPH, GLYPH) {
                    val t = tm.measure("$n", style)
                    val k = min(GLYPH * 0.80f / t.size.height, GLYPH * 0.80f / t.size.width) * 1.06f
                    drawContext.transform.translate(GLYPH / 2f, GLYPH / 2f); drawContext.transform.scale(k, k, Offset.Zero)
                    drawText(t, Color.Black, Offset(-t.size.width / 2f, -t.size.height / 2f))
                }.toPixelMap()
                FloatArray(GLYPH * GLYPH) { map[it % GLYPH, it / GLYPH].alpha }
            }
        }
    }

    fun paint(id: Int, r: Rot, out: PixelSurface) {
        val m = r.m
        val base = BallColors[id].toArgb(); val br = base shr 16 and 255; val bg = base shr 8 and 255; val bb = base and 255
        val striped = isStripe(id)
        for (i in buffer.indices) {
            val c = cover[i]
            if (c <= 0f) { buffer[i] = 0; continue }
            // Inverse rotation: the transpose of m.
            val px = m[0] * nx[i] + m[3] * ny[i] + m[6] * nz[i]
            val py = m[1] * nx[i] + m[4] * ny[i] + m[7] * nz[i]
            val pz = m[2] * nx[i] + m[5] * ny[i] + m[8] * nz[i]
            var cr: Float; var cg: Float; var cb: Float
            val white = if (id == 0) 1f else if (striped) ((abs(py) - 0.60f) * 22f + 0.5f).coerceIn(0f, 1f) else 0f
            cr = br + (253 - br) * white; cg = bg + (248 - bg) * white; cb = bb + (234 - bb) * white
            if (id == 0) {
                // Six red dots make the spin of the cue ball visible.
                val dot = max(max(abs(px), abs(py)), abs(pz))
                val k = ((dot - 0.978f) * 120f).coerceIn(0f, 1f)
                cr += (214 - cr) * k; cg += (40 - cg) * k; cb += (48 - cb) * k
            } else {
                val patch = ((abs(pz) - PATCH) * 34f).coerceIn(0f, 1f)
                if (patch > 0f) {
                    cr += (255 - cr) * patch; cg += (253 - cg) * patch; cb += (246 - cb) * patch
                    val u = (if (pz > 0) px else -px) / SPREAD * 0.5f + 0.5f; val v = py / SPREAD * 0.5f + 0.5f
                    val ink = sample(digits[id], u, v)
                    cr += (20 - cr) * ink; cg += (18 - cg) * ink; cb += (22 - cb) * ink
                }
            }
            val l = light[i]; val s = shine[i] * 255f; val a = c
            val fr = min(255f, cr * l + s) * a; val fg = min(255f, cg * l + s) * a; val fb = min(255f, cb * l + s) * a
            buffer[i] = ((a * 255f).toInt() shl 24) or (fr.toInt() shl 16) or (fg.toInt() shl 8) or fb.toInt()
        }
        out.write(buffer)
    }

    private fun sample(g: FloatArray, u: Float, v: Float): Float {
        val x = u * GLYPH - 0.5f; val y = v * GLYPH - 0.5f
        val x0 = x.toInt(); val y0 = y.toInt()
        if (x < 0 || y < 0 || x0 >= GLYPH - 1 || y0 >= GLYPH - 1) return 0f
        val fx = x - x0; val fy = y - y0; val i = y0 * GLYPH + x0
        return (g[i] * (1 - fx) + g[i + 1] * fx) * (1 - fy) + (g[i + GLYPH] * (1 - fx) + g[i + GLYPH + 1] * fx) * fy
    }

    private companion object {
        const val GLYPH = 64
        /** The number patch covers everything within about 41 degrees of its pole. */
        const val PATCH = 0.75f
        const val SPREAD = 0.60f
    }
}

/** Orientation of one ball together with the image it is painted into. */
class BallView(val id: Int, private val renderer: BallRenderer, private val surface: PixelSurface, turned: Boolean = false) {
    // On a table lying on its side the drawing is turned by 90 degrees; undo that for the numbers.
    private val target = if (turned) Rot.axis(0f, 0f, 1f, -(kotlin.math.PI / 2).toFloat()) * restRotation(id) else restRotation(id)
    private var rot = target
    private var dirty = true
    val image: ImageBitmap get() { if (dirty) { renderer.paint(id, rot, surface); dirty = false }; return surface.image }

    /** Rolls by an angular velocity over [dt] seconds. */
    fun roll(wx: Double, wy: Double, wz: Double, dt: Double) {
        val w = sqrt(wx * wx + wy * wy + wz * wz)
        if (w * dt < 1e-5) return
        rot = Rot.axis((wx / w).toFloat(), (wy / w).toFloat(), (wz / w).toFloat(), (w * dt).toFloat()) * rot
        dirty = true
    }

    /** Eases the number patch back to the top so it can be read; [k] is the share of the way. */
    fun settle(k: Float) {
        val d = target * Rot(FloatArray(9) { rot.m[(it % 3) * 3 + it / 3] })
        val cosA = ((d.m[0] + d.m[4] + d.m[8] - 1f) / 2f).coerceIn(-1f, 1f)
        val angle = kotlin.math.acos(cosA)
        if (angle < 0.004f) return
        var ax = d.m[7] - d.m[5]; var ay = d.m[2] - d.m[6]; var az = d.m[3] - d.m[1]
        if (ax * ax + ay * ay + az * az < 1e-6f) { ax = 1f; ay = 0.2f; az = 0f }
        rot = Rot.axis(ax, ay, az, angle * k) * rot
        dirty = true
    }

    companion object {
        /** Slightly different tilt for every ball, always with a readable number. */
        fun restRotation(id: Int): Rot = Rot.axis(1f, 0f, 0f, ((id * 5 % 7) - 3) * 0.045f) * Rot.axis(0f, 1f, 0f, ((id * 3 % 7) - 3) * 0.05f) * Rot.axis(0f, 0f, 1f, ((id * 11 % 9) - 4) * 0.07f)
    }
}
