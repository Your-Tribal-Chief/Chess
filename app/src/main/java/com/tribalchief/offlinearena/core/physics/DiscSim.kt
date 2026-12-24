package com.tribalchief.offlinearena.core.physics

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** Straight cushion piece from (ax, ay) to (bx, by). */
class Segment(val ax: Double, val ay: Double, val bx: Double, val by: Double)

class Pocket(val x: Double, val y: Double, val radius: Double)

class Surface(
    val width: Double,
    val height: Double,
    val cushions: List<Segment>,
    val pockets: List<Pocket>,
    /** Deceleration of a free sliding or rolling disc, in units/s². */
    val drag: Double,
    /** Extra slowdown proportional to speed, per second. */
    val damping: Double,
    val discBounce: Double,
    val cushionBounce: Double,
    val cushionGrip: Double,
    /** When set, discs are balls: they slide first, then roll, and react to spin. */
    val ballSliding: Double? = null,
)

enum class SimEventKind { HIT, CUSHION, POCKET }

/** [a] and [b] are disc indices; for a pocket event [b] is the pocket index. */
data class SimEvent(val kind: SimEventKind, val a: Int, val b: Int, val strength: Double, val x: Double, val y: Double, val time: Double)

/**
 * Deterministic 2D simulation of round discs on a table.
 *
 * It advances in fixed steps of [DT] and splits a step into equal parts when something moves fast,
 * so nothing can tunnel through a disc or a cushion. Contacts are rewound to the exact moment of
 * impact before they are resolved, which keeps the direction of a cut shot independent of the
 * step size. Only +, -, *, / and sqrt are used: those are exactly specified by IEEE 754, so two
 * phones normally compute the same shot. The Bluetooth host is still the only authority.
 */
class DiscSim(val surface: Surface, val count: Int) {
    val x = DoubleArray(count)
    val y = DoubleArray(count)
    val vx = DoubleArray(count)
    val vy = DoubleArray(count)

    /** Angular velocity, used only for balls. */
    val wx = DoubleArray(count)
    val wy = DoubleArray(count)
    val wz = DoubleArray(count)
    val radius = DoubleArray(count) { 0.03 }
    val mass = DoubleArray(count) { 1.0 }
    val active = BooleanArray(count) { true }
    val events = ArrayList<SimEvent>()
    var time = 0.0; private set
    private val minRadius by lazy { radius.min() }

    fun isMoving(i: Int) = active[i] && (vx[i] != 0.0 || vy[i] != 0.0 || (surface.ballSliding != null && (wx[i] != 0.0 || wy[i] != 0.0)))

    val moving: Boolean get() { for (i in 0 until count) if (isMoving(i)) return true; return false }

    /** Runs until everything rests. The time limit only guards against bad input. */
    fun runToRest(maxSeconds: Double = 30.0) {
        val limit = time + maxSeconds
        while (moving && time < limit) step()
        for (i in 0 until count) halt(i)
    }

    private fun halt(i: Int) { vx[i] = 0.0; vy[i] = 0.0; wx[i] = 0.0; wy[i] = 0.0; wz[i] = 0.0 }

    fun step() {
        var top = 0.0
        for (i in 0 until count) if (active[i]) top = max(top, vx[i] * vx[i] + vy[i] * vy[i])
        val parts = max(1, ceil(sqrt(top) * DT / (minRadius * 0.3)).toInt())
        val dt = DT / parts
        repeat(parts) { advance(dt) }
        time += DT
    }

    private fun advance(dt: Double) {
        for (i in 0 until count) {
            if (!isMoving(i)) continue
            if (surface.ballSliding != null) rollFriction(i, dt) else slideFriction(i, dt)
            x[i] += vx[i] * dt
            y[i] += vy[i] * dt
        }
        for (i in 0 until count) if (active[i] && isMoving(i)) { if (!pocket(i)) cushions(i) }
        for (i in 0 until count) {
            if (!active[i]) continue
            for (j in i + 1 until count) if (active[j] && (isMoving(i) || isMoving(j))) collide(i, j, dt)
        }
    }

    private fun slideFriction(i: Int, dt: Double) {
        val v = sqrt(vx[i] * vx[i] + vy[i] * vy[i])
        val nv = v - (surface.drag + surface.damping * v) * dt
        if (nv <= 0.002) halt(i) else { val k = nv / v; vx[i] *= k; vy[i] *= k }
    }

    private fun rollFriction(i: Int, dt: Double) {
        val r = radius[i]
        val slide = surface.ballSliding!!
        // Velocity of the point touching the cloth.
        val ux = vx[i] - r * wy[i]
        val uy = vy[i] + r * wx[i]
        val u = sqrt(ux * ux + uy * uy)
        if (u > 3.5 * slide * dt) {
            val fx = -slide * ux / u
            val fy = -slide * uy / u
            vx[i] += fx * dt; vy[i] += fy * dt
            val k = 2.5 / r * dt
            wx[i] += fy * k; wy[i] -= fx * k
        } else {
            val v = sqrt(vx[i] * vx[i] + vy[i] * vy[i])
            val nv = v - (surface.drag + surface.damping * v) * dt
            if (nv <= 0.004) halt(i) else {
                val k = nv / v
                vx[i] *= k; vy[i] *= k
                wx[i] = -vy[i] / r; wy[i] = vx[i] / r
            }
        }
        val decay = 6.0 * dt
        wz[i] = if (abs(wz[i]) <= decay) 0.0 else wz[i] - (if (wz[i] > 0) decay else -decay)
    }

    private fun pocket(i: Int): Boolean {
        for ((k, p) in surface.pockets.withIndex()) {
            val dx = x[i] - p.x; val dy = y[i] - p.y
            if (dx * dx + dy * dy < p.radius * p.radius) {
                events.add(SimEvent(SimEventKind.POCKET, i, k, sqrt(vx[i] * vx[i] + vy[i] * vy[i]), x[i], y[i], time))
                active[i] = false
                halt(i)
                return true
            }
        }
        return false
    }

    private fun cushions(i: Int) {
        val r = radius[i]
        if (x[i] > r && x[i] < surface.width - r && y[i] > r && y[i] < surface.height - r) return
        for (s in surface.cushions) {
            val ex = s.bx - s.ax; val ey = s.by - s.ay
            val t = min(1.0, max(0.0, ((x[i] - s.ax) * ex + (y[i] - s.ay) * ey) / (ex * ex + ey * ey)))
            val dx = x[i] - (s.ax + ex * t); val dy = y[i] - (s.ay + ey * t)
            val d2 = dx * dx + dy * dy
            if (d2 >= r * r || d2 == 0.0) continue
            val d = sqrt(d2)
            val nx = dx / d; val ny = dy / d
            x[i] += nx * (r - d); y[i] += ny * (r - d)
            val vn = vx[i] * nx + vy[i] * ny
            if (vn >= 0) continue
            val tx = -ny; val ty = nx
            val vt = vx[i] * tx + vy[i] * ty
            val nt = vt * surface.cushionGrip - wz[i] * r * 0.45
            val out = -vn * surface.cushionBounce
            vx[i] = nx * out + tx * nt
            vy[i] = ny * out + ty * nt
            wz[i] *= 0.55
            events.add(SimEvent(SimEventKind.CUSHION, i, -1, -vn, x[i], y[i], time))
        }
        // Last safety net: nothing may ever leave the table except through a pocket.
        val m = 0.12
        if (x[i] < -m || y[i] < -m || x[i] > surface.width + m || y[i] > surface.height + m) {
            x[i] = min(surface.width - r, max(r, x[i])); y[i] = min(surface.height - r, max(r, y[i])); halt(i)
        }
    }

    private fun collide(i: Int, j: Int, dt: Double) {
        val reach = radius[i] + radius[j]
        val dx = x[j] - x[i]; val dy = y[j] - y[i]
        val d2 = dx * dx + dy * dy
        if (d2 >= reach * reach) return
        val rvx = vx[j] - vx[i]; val rvy = vy[j] - vy[i]
        val a = rvx * rvx + rvy * rvy
        val b = dx * rvx + dy * rvy
        var back = 0.0
        if (b < 0 && a > 0) {
            // Rewind to first contact: |d - rv * back| == reach.
            val disc = b * b - a * (d2 - reach * reach)
            back = min(dt, max(0.0, (b + sqrt(max(0.0, disc))) / a))
        }
        x[i] -= vx[i] * back; y[i] -= vy[i] * back
        x[j] -= vx[j] * back; y[j] -= vy[j] * back
        var nx = x[j] - x[i]; var ny = y[j] - y[i]
        val d = sqrt(nx * nx + ny * ny)
        if (d == 0.0) { nx = 1.0; ny = 0.0 } else { nx /= d; ny /= d }
        val vn = rvx * nx + rvy * ny
        val mi = mass[i]; val mj = mass[j]
        if (vn < 0) {
            val p = -(1 + surface.discBounce) * vn / (1 / mi + 1 / mj)
            vx[i] -= p / mi * nx; vy[i] -= p / mi * ny
            vx[j] += p / mj * nx; vy[j] += p / mj * ny
            if (-vn > 0.01) events.add(SimEvent(SimEventKind.HIT, i, j, -vn, x[i] + nx * radius[i], y[i] + ny * radius[i], time))
        }
        x[i] += vx[i] * back; y[i] += vy[i] * back
        x[j] += vx[j] * back; y[j] += vy[j] * back
        // Remove whatever overlap is left (resting clusters).
        val ox = x[j] - x[i]; val oy = y[j] - y[i]
        val od = sqrt(ox * ox + oy * oy)
        if (od < reach) {
            val k = if (od == 0.0) 0.0 else (reach - od) / od / (mi + mj)
            x[i] -= ox * k * mj; y[i] -= oy * k * mj
            x[j] += ox * k * mi; y[j] += oy * k * mi
        }
    }

    companion object { const val DT = 1.0 / 240 }
}

/** Distance from point (px, py) to the segment (ax, ay)-(bx, by). */
fun distanceToSegment(px: Double, py: Double, ax: Double, ay: Double, bx: Double, by: Double): Double {
    val ex = bx - ax; val ey = by - ay
    val l2 = ex * ex + ey * ey
    val t = if (l2 == 0.0) 0.0 else min(1.0, max(0.0, ((px - ax) * ex + (py - ay) * ey) / l2))
    val dx = px - ax - ex * t; val dy = py - ay - ey * t
    return sqrt(dx * dx + dy * dy)
}
