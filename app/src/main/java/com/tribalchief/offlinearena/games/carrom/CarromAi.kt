package com.tribalchief.offlinearena.games.carrom

import com.tribalchief.offlinearena.core.physics.distanceToSegment
import com.tribalchief.offlinearena.domain.Difficulty
import com.tribalchief.offlinearena.domain.GameAi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Lists direct pots for every striker position, plays the best ones out in the physics engine and
 * keeps the stroke whose real result is worth most. When nothing can be potted it looks for a
 * stroke that loosens own coins without helping the opponent.
 */
class CarromAi(private val random: Random = Random.Default) : GameAi<CarromState, CarromShot> {
    private class Level(val candidates: Int, val powers: DoubleArray, val spread: Double, val explore: Int)
    private class Lane(val shot: CarromShot, val ease: Double)

    override suspend fun choose(state: CarromState, seat: Int, difficulty: Difficulty): CarromShot {
        val level = when (difficulty) {
            Difficulty.EASY -> Level(4, doubleArrayOf(1.1), 0.030, 6)
            Difficulty.MEDIUM -> Level(14, doubleArrayOf(1.0, 1.3), 0.013, 14)
            Difficulty.HARD -> Level(36, doubleArrayOf(0.85, 1.1, 1.5), 0.0045, 48)
        }
        val opening = state.pieces.none { it.potted } && state.pieces[0].let { it.x == 0.5 && it.y == 0.5 }
        val shots = ArrayList<CarromShot>()
        if (!opening) lanes(state).sortedByDescending { it.ease }.take(level.candidates).forEach { l ->
            level.powers.forEach { p -> shots.add(l.shot.copy(power = (l.shot.power * p).coerceIn(0.08, 1.0))) }
        }
        var best = evaluate(state, shots).maxByOrNull { it.second }
        if (best == null || best.second < 8.0) {
            val more = evaluate(state, explore(state, level.explore, opening))
            best = (more + listOfNotNull(best)).maxByOrNull { it.second }
        }
        return wobble(state, best?.first ?: CarromGame.fallbackAction(state, random), level.spread)
    }

    private suspend fun evaluate(state: CarromState, shots: List<CarromShot>) = coroutineScope {
        shots.filter { CarromGame.isValid(state, it) }.chunked(6).map { part ->
            async { part.map { ensureActive(); it to score(state, it) } }
        }.awaitAll().flatten()
    }

    private fun score(state: CarromState, shot: CarromShot): Double {
        val me = state.team(state.turn)
        val sim = CarromGame.simulate(state, shot)
        sim.runToRest(12.0)
        val after = CarromGame.judge(state, sim)
        after.outcome?.let { return if (state.turn in it.winners) 1000.0 else -1000.0 }
        var s = (after.pottedBy(me) - state.pottedBy(me)) * 12.0 - (after.pottedBy(1 - me) - state.pottedBy(1 - me)) * 10.0
        if (after.queenTeam == me && state.queenTeam < 0) s += 24.0
        if (after.queenPending) s += 9.0
        if (after.foul) s -= 22.0
        s -= (after.due[me] - state.due[me]) * 8.0
        // Own coins close to pockets are chances, opponent coins there are dangers.
        for (p in after.pieces) if (!p.potted) {
            val near = CarromBoard.surface.pockets.minOf { sqrt((it.x - p.x) * (it.x - p.x) + (it.y - p.y) * (it.y - p.y)) }
            val pull = (0.30 - near).coerceAtLeast(0.0) * 7.0
            when (teamOfPiece(p.id)) { me -> s += pull; 1 - me -> s -= pull * 0.7 }
        }
        return s
    }

    private fun lanes(state: CarromState): List<Lane> {
        val me = state.team(state.turn)
        val side = state.side
        val view = state.pieces.filter { !it.potted }.map { p -> CarromBoard.toView(side, p.x, p.y).let { CarromPiece(p.id, it.first, it.second) } }
        val queenOk = state.queenTeam < 0 && !state.queenPending && state.pottedBy(me) > 0
        val rc = CarromBoard.COIN; val rs = CarromBoard.STRIKER
        val out = ArrayList<Lane>()
        val slots = (-12..12).map { it / 12.0 }.filter(state::canPlace)
        for (p in view) {
            if (teamOfPiece(p.id) != me && !(p.id == 0 && queenOk)) continue
            for (hole in CarromBoard.surface.pockets) {
                val dx = hole.x - p.x; val dy = hole.y - p.y
                val d = sqrt(dx * dx + dy * dy)
                if (d < 1e-6) continue
                val ux = dx / d; val uy = dy / d
                if (view.any { it.id != p.id && distanceToSegment(it.x, it.y, p.x, p.y, hole.x, hole.y) < 2 * rc * 0.97 }) continue
                val gx = p.x - ux * (rc + rs); val gy = p.y - uy * (rc + rs)
                if (gx < rs || gy < rs || gx > 1 - rs || gy > 1 - rs) continue
                for (slot in slots) {
                    val sx = 0.5 + slot * CarromBoard.BASE_HALF; val sy = CarromBoard.BASE_Y
                    val ax = gx - sx; val ay = gy - sy
                    val a = sqrt(ax * ax + ay * ay)
                    if (a < 1e-6 || ay / a > 0.0) continue
                    val cut = (ax * ux + ay * uy) / a
                    if (cut < 0.25) continue
                    if (view.any { it.id != p.id && distanceToSegment(it.x, it.y, sx, sy, gx, gy) < (rc + rs) * 0.99 }) continue
                    val speed = (sqrt(2 * 0.62 * (d + 0.12)) / (1.37 * cut) + 0.5 * a) * 1.1
                    val bonus = if (p.id == 0) 1.25 else 1.0
                    out.add(Lane(CarromShot(slot, ax / a, ay / a, powerFor(speed).coerceIn(0.1, 1.0)), bonus * cut * cut / (1 + a + 1.6 * d)))
                }
            }
        }
        return out
    }

    private fun powerFor(speed: Double): Double {
        var lo = 0.0; var hi = 1.0
        repeat(20) { val m = (lo + hi) / 2; if (CarromGame.speedFor(m) < speed) lo = m else hi = m }
        return hi
    }

    private fun explore(state: CarromState, n: Int, opening: Boolean): List<CarromShot> {
        val me = state.team(state.turn)
        val side = state.side
        val aims = state.pieces.filter { !it.potted && (opening || teamOfPiece(it.id) == me) }.map { CarromBoard.toView(side, it.x, it.y) }
        val slots = (-12..12).map { it / 12.0 }.filter(state::canPlace)
        val out = ArrayList<CarromShot>()
        repeat(n * 3) {
            val slot = slots.random(random)
            val (tx, ty) = aims.random(random)
            // Half of the strokes come off the far cushion.
            val bank = !opening && it % 2 == 0
            val sx = 0.5 + slot * CarromBoard.BASE_HALF; val sy = CarromBoard.BASE_Y
            val dx = tx - sx; val dy = (if (bank) 2 * CarromBoard.STRIKER - ty else ty) - sy
            val d = sqrt(dx * dx + dy * dy)
            if (d > 1e-6 && dy < 0) out.add(CarromShot(slot, dx / d, dy / d, if (opening) 0.75 + random.nextDouble() * 0.25 else 0.35 + random.nextDouble() * 0.5))
        }
        return out.take(n)
    }

    private fun wobble(state: CarromState, s: CarromShot, spread: Double): CarromShot {
        val a = (random.nextDouble() + random.nextDouble() - 1.0) * spread
        val c = cos(a); val n = sin(a)
        val x = s.dirX * c - s.dirY * n; val y = s.dirX * n + s.dirY * c
        val len = sqrt(x * x + y * y)
        val t = s.copy(dirX = x / len, dirY = y / len, power = (s.power * (1 + (random.nextDouble() - 0.5) * spread * 5)).coerceIn(0.05, 1.0))
        return if (CarromGame.isValid(state, t)) t else s
    }
}
