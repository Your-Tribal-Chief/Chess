package com.tribalchief.offlinearena.games.pool

import com.tribalchief.offlinearena.core.physics.DiscSim
import com.tribalchief.offlinearena.core.physics.Pocket
import com.tribalchief.offlinearena.core.physics.Segment
import com.tribalchief.offlinearena.core.physics.SimEvent
import com.tribalchief.offlinearena.core.physics.SimEventKind
import com.tribalchief.offlinearena.core.physics.Surface
import com.tribalchief.offlinearena.domain.GameDefinition
import com.tribalchief.offlinearena.domain.GameOutcome
import com.tribalchief.offlinearena.domain.GameType
import com.tribalchief.offlinearena.domain.MatchSetup
import com.tribalchief.offlinearena.domain.Resolved
import kotlinx.serialization.Serializable
import kotlin.math.sqrt
import kotlin.random.Random

/** Table geometry. The unit is the width of the cloth; y grows towards the breaking player. */
object PoolTable {
    const val W = 1.0
    const val L = 1.9
    const val R = 0.0355
    const val HEAD_LINE = L * 0.75
    const val FOOT_Y = L * 0.27
    private const val CORNER = 0.096
    private const val SIDE = 0.073
    const val MAX_SPEED = 6.6

    val pockets = listOf(
        Pocket(-0.018, -0.018, 0.062), Pocket(W + 0.018, -0.018, 0.062),
        Pocket(-0.042, L / 2, 0.052), Pocket(W + 0.042, L / 2, 0.052),
        Pocket(-0.018, L + 0.018, 0.062), Pocket(W + 0.018, L + 0.018, 0.062),
    )

    /** Points a player aims at: the centre of each pocket mouth. */
    val mouths = listOf(
        0.030 to 0.030, W - 0.030 to 0.030, 0.0 to L / 2, W to L / 2, 0.030 to L - 0.030, W - 0.030 to L - 0.030,
    )

    private val cushions = buildList {
        for (y in listOf(0.0, L)) {
            val out = if (y == 0.0) -0.06 else 0.06
            add(Segment(CORNER, y, W - CORNER, y))
            add(Segment(CORNER, y, CORNER - 0.045, y + out)); add(Segment(W - CORNER, y, W - CORNER + 0.045, y + out))
        }
        for (x in listOf(0.0, W)) {
            val out = if (x == 0.0) -0.06 else 0.06
            add(Segment(x, CORNER, x, L / 2 - SIDE)); add(Segment(x, L / 2 + SIDE, x, L - CORNER))
            add(Segment(x, CORNER, x + out, CORNER - 0.045)); add(Segment(x, L - CORNER, x + out, L - CORNER + 0.045))
            add(Segment(x, L / 2 - SIDE, x + out, L / 2 - SIDE + 0.018)); add(Segment(x, L / 2 + SIDE, x + out, L / 2 + SIDE - 0.018))
        }
    }

    val surface = Surface(
        W, L, cushions, pockets, drag = 0.20, damping = 0.13, discBounce = 0.96, cushionBounce = 0.76, cushionGrip = 0.92, ballSliding = 1.5,
    )
}

@Serializable
data class PoolBall(val id: Int, val x: Double, val y: Double, val potted: Boolean = false)

/** Solids are 1-7, stripes 9-15. */
fun isSolid(id: Int) = id in 1..7
fun isStripe(id: Int) = id in 9..15

@Serializable
data class PoolState(
    /** Index equals the ball number; 0 is the cue ball. */
    val balls: List<PoolBall>,
    val turn: Int = 0,
    /** Seat that plays solids, -1 while the table is open. */
    val solidsSeat: Int = -1,
    val breakShot: Boolean = true,
    val ballInHand: Boolean = true,
    /** The cue ball must stay behind the head line (opening shot, or scratch on the break). */
    val behindLine: Boolean = true,
    val note: String = "Break shot",
    val foul: Boolean = false,
    val outcome: GameOutcome? = null,
) {
    fun isMine(seat: Int, id: Int): Boolean = when {
        id == 0 || id == 8 -> false
        solidsSeat < 0 -> true
        else -> isSolid(id) == (solidsSeat == seat)
    }

    fun remaining(seat: Int): List<Int> = if (solidsSeat < 0) emptyList() else balls.filter { !it.potted && isMine(seat, it.id) }.map { it.id }
    fun onEight(seat: Int) = solidsSeat >= 0 && remaining(seat).isEmpty()

    /** Balls the player on turn may hit first. */
    fun legalTargets(seat: Int = turn): List<Int> =
        if (onEight(seat)) listOf(8) else balls.filter { !it.potted && isMine(seat, it.id) }.map { it.id }

    fun canPlaceCue(x: Double, y: Double): Boolean {
        val r = PoolTable.R
        if (x < r || y < r || x > PoolTable.W - r || y > PoolTable.L - r) return false
        if (behindLine && y < PoolTable.HEAD_LINE) return false
        return balls.none { it.id != 0 && !it.potted && (it.x - x) * (it.x - x) + (it.y - y) * (it.y - y) < 4 * r * r }
    }
}

@Serializable
data class PoolShot(
    val dirX: Double,
    val dirY: Double,
    /** 0..1 */
    val power: Double,
    /** -1 (left) .. 1 (right) side spin. */
    val side: Double = 0.0,
    /** -1 (draw) .. 1 (follow). */
    val follow: Double = 0.0,
    val cueX: Double? = null,
    val cueY: Double? = null,
)

/**
 * Ruleset (based on the WPA rules, without calling pockets):
 *  - Break: a ball must be potted or at least four object balls must reach a cushion. An eight
 *    ball potted on the break is put back on its spot.
 *  - The table stays open after the break; the first legally potted ball assigns the groups.
 *  - Foul: scratch, no contact, touching a wrong ball first, or no ball reaching a cushion or
 *    pocket after contact. The opponent gets the cue ball in hand.
 *  - The eight ball wins only when the shooter's group was cleared before the shot and the shot is
 *    not a foul; potting it any other time loses the game.
 */
object PoolGame : GameDefinition<PoolState, PoolShot> {
    override val type = GameType.POOL
    override val stateSerializer = PoolState.serializer()
    override val actionSerializer = PoolShot.serializer()

    private val RACK = intArrayOf(1, 9, 2, 10, 8, 3, 4, 14, 7, 11, 12, 5, 13, 15, 6)

    override fun newGame(setup: MatchSetup): PoolState {
        val balls = Array(16) { PoolBall(it, 0.0, 0.0) }
        balls[0] = PoolBall(0, PoolTable.W / 2, PoolTable.L * 0.78)
        val d = PoolTable.R * 2 + 0.0004
        var k = 0
        for (row in 0..4) for (i in 0..row) {
            val id = RACK[k++]
            balls[id] = PoolBall(id, PoolTable.W / 2 + (i - row / 2.0) * d, PoolTable.FOOT_Y - row * d * 0.8660254)
        }
        return PoolState(balls.toList(), setup.startingSeat)
    }

    override fun turnSeat(state: PoolState) = if (state.outcome != null) -1 else state.turn
    override fun outcome(state: PoolState) = state.outcome

    fun isValid(state: PoolState, shot: PoolShot): Boolean {
        val len = shot.dirX * shot.dirX + shot.dirY * shot.dirY
        if (!len.isFinite() || len < 0.98 || len > 1.02) return false
        if (shot.power !in 0.02..1.0 || shot.side !in -1.0..1.0 || shot.follow !in -1.0..1.0) return false
        if (shot.cueX != null || shot.cueY != null) {
            if (!state.ballInHand || shot.cueX == null || shot.cueY == null || !state.canPlaceCue(shot.cueX, shot.cueY)) return false
        }
        return true
    }

    /** Simulation of [shot], ready to be stepped by the screen or run to rest by the rules. */
    fun simulate(state: PoolState, shot: PoolShot): DiscSim {
        val sim = DiscSim(PoolTable.surface, 16)
        for (b in state.balls) { sim.x[b.id] = b.x; sim.y[b.id] = b.y; sim.active[b.id] = !b.potted; sim.radius[b.id] = PoolTable.R }
        if (shot.cueX != null && shot.cueY != null) { sim.x[0] = shot.cueX; sim.y[0] = shot.cueY }
        sim.active[0] = true
        val v = speedFor(shot.power)
        sim.vx[0] = shot.dirX * v; sim.vy[0] = shot.dirY * v
        // Offset hit: follow of 0.8 makes the ball roll at once, negative values make it draw.
        val roll = v / PoolTable.R * shot.follow * 1.25
        sim.wx[0] = -shot.dirY * roll; sim.wy[0] = shot.dirX * roll
        sim.wz[0] = shot.side * v / PoolTable.R * 0.9
        return sim
    }

    fun speedFor(power: Double) = 0.25 + (PoolTable.MAX_SPEED - 0.25) * power * (0.38 + 0.62 * power)

    override fun resolve(state: PoolState, seat: Int, action: PoolShot, random: Random): Resolved<PoolState, PoolShot>? {
        if (state.outcome != null || seat != state.turn || !isValid(state, action)) return null
        val sim = simulate(state, action)
        sim.runToRest()
        return Resolved(action, judge(state, sim))
    }

    /** Applies the rules to a finished simulation. */
    fun judge(before: PoolState, sim: DiscSim): PoolState {
        val seat = before.turn
        val other = 1 - seat
        val firstHit = sim.events.firstOrNull { it.kind == SimEventKind.HIT && it.a == 0 }?.b ?: -1
        val contactIndex = sim.events.indexOfFirst { it.kind == SimEventKind.HIT && it.a == 0 }
        val potted = sim.events.filter { it.kind == SimEventKind.POCKET }.map(SimEvent::a)
        val scratch = 0 in potted
        val objects = potted.filter { it != 0 }
        val railAfter = contactIndex >= 0 && sim.events.drop(contactIndex + 1).any { it.kind == SimEventKind.CUSHION }

        val balls = before.balls.map { b ->
            if (b.potted) b else PoolBall(b.id, sim.x[b.id], sim.y[b.id], !sim.active[b.id])
        }.toMutableList()

        val foul: String? = when {
            scratch -> "Scratch"
            firstHit < 0 -> "No ball hit"
            before.breakShot -> if (objects.isEmpty() && sim.events.filter { it.kind == SimEventKind.CUSHION && it.a != 0 }.map { it.a }.distinct().size < 4) "Weak break" else null
            firstHit !in before.legalTargets(seat) -> if (firstHit == 8) "Hit the 8 ball first" else "Wrong ball first"
            objects.isEmpty() && !railAfter -> "No cushion after contact"
            else -> null
        }

        fun ready(turn: Int, note: String, solids: Int = before.solidsSeat): PoolState {
            if (foul != null) balls[0] = freeCueSpot(balls, before.breakShot)
            return PoolState(
                balls.toList(), turn, solids, breakShot = false, ballInHand = foul != null,
                behindLine = foul != null && before.breakShot, note = note, foul = foul != null,
            )
        }

        if (8 in objects) {
            if (before.breakShot) {
                balls[8] = spot(balls, 8)
                return if (foul != null) ready(other, "$foul · 8 ball respotted") else ready(seat, "8 ball respotted")
            }
            val won = foul == null && before.onEight(seat)
            val reason = when {
                won -> "8 ball potted"
                foul != null -> "$foul while potting the 8 ball"
                else -> "8 ball potted too early"
            }
            return PoolState(balls.toList(), seat, before.solidsSeat, false, false, false, reason, foul != null, GameOutcome(listOf(if (won) seat else other), reason))
        }
        if (foul != null) return ready(other, "Foul: $foul")
        if (before.breakShot) return if (objects.isEmpty()) ready(other, "Open table") else ready(seat, "Good break")
        if (before.solidsSeat < 0) {
            val first = objects.firstOrNull() ?: return ready(other, "Open table")
            val solids = if (isSolid(first)) seat else other
            return ready(seat, if (isSolid(first)) "You play solids" else "You play stripes", solids)
        }
        val own = objects.any { before.isMine(seat, it) }
        val next = ready(if (own) seat else other, if (own) "Potted" else if (objects.isEmpty()) "" else "Opponent's ball potted")
        return if (next.onEight(next.turn)) next.copy(note = "On the 8 ball") else next
    }

    private fun isFree(balls: List<PoolBall>, id: Int, x: Double, y: Double) = balls.none {
        it.id != id && !it.potted && (it.x - x) * (it.x - x) + (it.y - y) * (it.y - y) < 4.05 * PoolTable.R * PoolTable.R
    }

    private fun spot(balls: List<PoolBall>, id: Int): PoolBall {
        var y = PoolTable.FOOT_Y
        while (y > PoolTable.R && !isFree(balls, id, PoolTable.W / 2, y)) y -= 0.004
        return PoolBall(id, PoolTable.W / 2, y)
    }

    private fun freeCueSpot(balls: List<PoolBall>, behindLine: Boolean): PoolBall {
        val y0 = if (behindLine) PoolTable.L * 0.80 else PoolTable.L * 0.70
        for (ring in 0..30) for (sx in intArrayOf(0, 1, -1)) for (sy in intArrayOf(0, 1, -1)) {
            val x = PoolTable.W / 2 + sx * ring * 0.02
            val y = y0 + sy * ring * 0.012
            if (x !in PoolTable.R..PoolTable.W - PoolTable.R || y > PoolTable.L - PoolTable.R || (behindLine && y < PoolTable.HEAD_LINE)) continue
            if (isFree(balls, 0, x, y)) return PoolBall(0, x, y)
        }
        return PoolBall(0, PoolTable.W / 2, y0)
    }

    override fun fallbackAction(state: PoolState, random: Random): PoolShot {
        val cue = state.balls[0]
        val target = state.legalTargets().map { state.balls[it] }.random(random)
        val dx = target.x - cue.x; val dy = target.y - cue.y
        val d = sqrt(dx * dx + dy * dy)
        return PoolShot(dx / d, dy / d, 0.5)
    }

    override fun forfeit(state: PoolState, seat: Int, reason: String) = state.copy(outcome = GameOutcome(listOf(1 - seat), reason))
}
