package com.tribalchief.offlinearena.games.pool

import com.tribalchief.offlinearena.core.physics.distanceToSegment
import com.tribalchief.offlinearena.domain.Difficulty
import com.tribalchief.offlinearena.domain.GameAi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlin.coroutines.coroutineContext
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Finds pots geometrically (ghost ball, cut angle, clear lanes), then plays the promising ones out
 * in the real physics engine and judges the result with the real rules. Harder levels look at more
 * shots, value the position left for the next shot, play safe when nothing is on, and aim with a
 * steadier hand.
 */
class PoolAi(private val random: Random = Random.Default) : GameAi<PoolState, PoolShot> {
    private class Level(val candidates: Int, val variants: Int, val spread: Double, val positional: Boolean, val safety: Boolean)

    private data class Lane(val shot: PoolShot, val ease: Double)

    override suspend fun choose(state: PoolState, seat: Int, difficulty: Difficulty): PoolShot {
        val level = when (difficulty) {
            Difficulty.EASY -> Level(4, 1, 0.026, positional = false, safety = false)
            Difficulty.MEDIUM -> Level(10, 2, 0.0100, positional = false, safety = false)
            Difficulty.HARD -> Level(22, 6, 0.0030, positional = true, safety = true)
        }
        val planned = when {
            state.breakShot -> breakShot(state, seat, difficulty)
            else -> plan(state, seat, level)
        }
        return wobble(planned, level.spread)
    }

    private suspend fun breakShot(state: PoolState, seat: Int, difficulty: Difficulty): PoolShot {
        val head = state.balls[1]
        val options = listOf(0.5, 0.34, 0.66, 0.42, 0.58).map { cx ->
            val cy = PoolTable.L * 0.79
            aim(cx, cy, head.x, head.y, if (difficulty == Difficulty.EASY) 0.8 else 1.0).copy(cueX = cx, cueY = cy)
        }
        if (difficulty == Difficulty.EASY) return options.first()
        return evaluateAll(state, seat, options, false).maxBy { it.second }.first
    }

    private suspend fun plan(state: PoolState, seat: Int, level: Level): PoolShot {
        val spots = if (state.ballInHand) cueSpots(state) else listOf(null)
        val lanes = spots.flatMap { lanes(state, seat, it) }.sortedByDescending { it.ease }.take(level.candidates)
        val shots = lanes.flatMap { variants(it, level.variants) }
        val scored = evaluateAll(state, seat, shots, level.positional).toMutableList()
        val best = scored.maxByOrNull { it.second }
        if (best != null && best.second >= POT_THRESHOLD) return best.first
        val safe = evaluateAll(state, seat, exploratory(state, seat, if (level.safety) 72 else 24), level.positional || level.safety)
        return (scored + safe).maxBy { it.second }.first
    }

    private suspend fun evaluateAll(state: PoolState, seat: Int, shots: List<PoolShot>, positional: Boolean): List<Pair<PoolShot, Double>> = coroutineScope {
        shots.chunked(8).map { part ->
            async { part.map { ensureActive(); it to score(state, seat, it, positional) } }
        }.awaitAll().flatten()
    }

    private fun score(state: PoolState, seat: Int, shot: PoolShot, positional: Boolean): Double {
        if (!PoolGame.isValid(state, shot)) return -1e6
        val sim = PoolGame.simulate(state, shot)
        sim.runToRest(14.0)
        val after = PoolGame.judge(state, sim)
        after.outcome?.let { return if (seat in it.winners) 1000.0 else -1000.0 }
        val potted = after.balls.count { b -> b.potted && !state.balls[b.id].potted && after.isMine(seat, b.id) }
        val given = after.balls.count { b -> b.potted && !state.balls[b.id].potted && b.id in 1..15 && !after.isMine(seat, b.id) }
        var s = potted * 22.0 - given * 9.0
        if (after.foul) return s - 60.0
        if (after.turn == seat) {
            s += 40.0
            if (positional) s += bestEase(after, seat) * 26.0
        } else if (positional) s -= bestEase(after, 1 - seat) * 30.0
        return s
    }

    private fun bestEase(state: PoolState, seat: Int): Double {
        val seen = if (state.turn == seat) state else state.copy(turn = seat)
        return lanes(seen, seat, null).maxOfOrNull { it.ease } ?: 0.0
    }

    /** Every direct pot from the cue position [from] (or from where the cue ball lies). */
    private fun lanes(state: PoolState, seat: Int, from: Pair<Double, Double>?): List<Lane> {
        val cx = from?.first ?: state.balls[0].x
        val cy = from?.second ?: state.balls[0].y
        val r = PoolTable.R
        val out = ArrayList<Lane>()
        for (id in state.legalTargets(seat)) {
            val b = state.balls[id]
            for ((k, m) in PoolTable.mouths.withIndex()) {
                val px = m.first - b.x; val py = m.second - b.y
                val pd = sqrt(px * px + py * py)
                if (pd < 1e-6) continue
                val ux = px / pd; val uy = py / pd
                if (k == 2 || k == 3) { if (kotlin.math.abs(ux) < 0.55) continue }
                val gx = b.x - ux * 2 * r; val gy = b.y - uy * 2 * r
                val ax = gx - cx; val ay = gy - cy
                val ad = sqrt(ax * ax + ay * ay)
                if (ad < 1e-6) continue
                val cut = (ax * ux + ay * uy) / ad
                if (cut < 0.18) continue
                if (gx < r || gy < r || gx > PoolTable.W - r || gy > PoolTable.L - r) continue
                val blocked = state.balls.any { o ->
                    o.id != 0 && o.id != id && !o.potted &&
                        (distanceToSegment(o.x, o.y, cx, cy, gx, gy) < 2 * r * 0.995 || distanceToSegment(o.x, o.y, b.x, b.y, m.first, m.second) < 2 * r * 0.98)
                }
                if (blocked) continue
                val ease = cut * cut / (1 + 0.8 * ad + 1.5 * pd)
                val speed = sqrt(2 * 0.38 * (pd + 0.25)) / cut + 0.35 * ad
                val power = powerFor(speed * 1.25).coerceIn(0.12, 0.95)
                out.add(Lane(PoolShot(ax / ad, ay / ad, power, cueX = from?.first, cueY = from?.second), ease))
            }
        }
        return out
    }

    private fun powerFor(speed: Double): Double {
        var lo = 0.0; var hi = 1.0
        repeat(20) { val m = (lo + hi) / 2; if (PoolGame.speedFor(m) < speed) lo = m else hi = m }
        return hi
    }

    private fun variants(l: Lane, n: Int): List<PoolShot> {
        val s = l.shot
        val all = listOf(s, s.copy(power = (s.power * 1.4).coerceAtMost(1.0)), s.copy(follow = -0.7), s.copy(follow = 0.7),
            s.copy(power = (s.power * 1.35).coerceAtMost(1.0), follow = -0.8), s.copy(power = (s.power * 0.8).coerceAtLeast(0.1)))
        return all.take(n)
    }

    private fun cueSpots(state: PoolState): List<Pair<Double, Double>> {
        val out = ArrayList<Pair<Double, Double>>()
        val r = PoolTable.R
        for (id in state.legalTargets()) for (m in PoolTable.mouths) {
            val b = state.balls[id]
            val dx = b.x - m.first; val dy = b.y - m.second
            val d = sqrt(dx * dx + dy * dy)
            if (d < 1e-6) continue
            for (gap in doubleArrayOf(0.16, 0.30)) {
                val x = b.x + dx / d * (gap + 2 * r); val y = b.y + dy / d * (gap + 2 * r)
                if (state.canPlaceCue(x, y)) out.add(x to y)
            }
        }
        if (out.isEmpty()) out.add(state.balls[0].x to state.balls[0].y)
        return out
    }

    private fun exploratory(state: PoolState, seat: Int, n: Int): List<PoolShot> {
        val cue = state.balls[0]
        val at = if (state.ballInHand) cue.x to cue.y else null
        val out = ArrayList<PoolShot>()
        // Thin and full hits on every legal ball at a few speeds, then a fan of kick shots.
        for (id in state.legalTargets(seat)) {
            val b = state.balls[id]
            for (off in doubleArrayOf(0.0, 0.9, -0.9)) for (p in doubleArrayOf(0.28, 0.5)) {
                val dx = b.x - cue.x; val dy = b.y - cue.y
                val d = sqrt(dx * dx + dy * dy)
                val tx = b.x - dy / d * off * PoolTable.R; val ty = b.y + dx / d * off * PoolTable.R
                out.add(aim(cue.x, cue.y, tx, ty, p).copy(cueX = at?.first, cueY = at?.second))
            }
        }
        for (i in 0 until n) {
            val a = 2 * Math.PI * i / n
            out.add(PoolShot(cos(a), sin(a), 0.45, cueX = at?.first, cueY = at?.second))
        }
        return out
    }

    private fun aim(fx: Double, fy: Double, tx: Double, ty: Double, power: Double): PoolShot {
        val dx = tx - fx; val dy = ty - fy
        val d = sqrt(dx * dx + dy * dy).coerceAtLeast(1e-9)
        return PoolShot(dx / d, dy / d, power)
    }

    /** Human-like aiming error. [spread] is in radians. */
    private fun wobble(s: PoolShot, spread: Double): PoolShot {
        val a = (random.nextDouble() + random.nextDouble() - 1.0) * spread
        val c = cos(a); val n = sin(a)
        val x = s.dirX * c - s.dirY * n; val y = s.dirX * n + s.dirY * c
        val len = sqrt(x * x + y * y)
        val p = (s.power * (1 + (random.nextDouble() - 0.5) * spread * 6)).coerceIn(0.05, 1.0)
        return s.copy(dirX = x / len, dirY = y / len, power = p)
    }

    private companion object { const val POT_THRESHOLD = 45.0 }
}
