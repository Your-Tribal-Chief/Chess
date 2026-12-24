package com.tribalchief.offlinearena.games.carrom

import com.tribalchief.offlinearena.core.physics.DiscSim
import com.tribalchief.offlinearena.core.physics.Pocket
import com.tribalchief.offlinearena.core.physics.Segment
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

/** Board geometry. The unit is the inner side length of the board (74 cm on a real one). */
object CarromBoard {
    const val COIN = 0.0225
    const val STRIKER = 0.0295
    const val POCKET = 0.0405
    const val BASE_Y = 0.845
    const val BASE_HALF = 0.295
    const val MAX_SPEED = 4.6
    const val STRIKER_INDEX = 19

    val surface = Surface(
        1.0, 1.0,
        listOf(Segment(0.0, 0.0, 1.0, 0.0), Segment(1.0, 0.0, 1.0, 1.0), Segment(1.0, 1.0, 0.0, 1.0), Segment(0.0, 1.0, 0.0, 0.0)),
        listOf(Pocket(POCKET, POCKET, POCKET), Pocket(1 - POCKET, POCKET, POCKET), Pocket(1 - POCKET, 1 - POCKET, POCKET), Pocket(POCKET, 1 - POCKET, POCKET)),
        drag = 0.42, damping = 0.42, discBounce = 0.92, cushionBounce = 0.72, cushionGrip = 0.94,
    )

    /**
     * Rotates a point from a player's own view (player at the bottom) to board coordinates.
     * Sides: 0 bottom, 1 right, 2 top, 3 left.
     */
    fun toBoard(side: Int, x: Double, y: Double): Pair<Double, Double> = when (side) {
        0 -> x to y; 1 -> y to 1 - x; 2 -> 1 - x to 1 - y; else -> 1 - y to x
    }

    fun toView(side: Int, x: Double, y: Double): Pair<Double, Double> = toBoard((4 - side) % 4, x, y)

    fun dirToBoard(side: Int, x: Double, y: Double): Pair<Double, Double> = when (side) {
        0 -> x to y; 1 -> y to -x; 2 -> -x to -y; else -> -y to x
    }

    fun dirToView(side: Int, x: Double, y: Double): Pair<Double, Double> = dirToBoard((4 - side) % 4, x, y)

    fun sideOf(seat: Int, players: Int) = if (players == 2) seat * 2 else seat
}

/** 0 is the queen, 1-9 are white, 10-18 are black. */
@Serializable
data class CarromPiece(val id: Int, val x: Double, val y: Double, val potted: Boolean = false)

fun teamOfPiece(id: Int): Int = when (id) { 0 -> -1; in 1..9 -> 0; else -> 1 }

@Serializable
data class CarromState(
    val players: Int,
    val pieces: List<CarromPiece>,
    val turn: Int = 0,
    /** Team that covered the queen, -1 while she is still in play. */
    val queenTeam: Int = -1,
    /** The player on turn has pocketed the queen and must cover her with this stroke. */
    val queenPending: Boolean = false,
    /** Penalty coins each team still owes. */
    val due: List<Int> = listOf(0, 0),
    val note: String = "White breaks",
    val foul: Boolean = false,
    val points: List<Int> = listOf(0, 0),
    val outcome: GameOutcome? = null,
) {
    fun team(seat: Int) = seat % 2
    fun left(team: Int) = pieces.count { !it.potted && teamOfPiece(it.id) == team }
    fun pottedBy(team: Int) = 9 - left(team)
    val side: Int get() = CarromBoard.sideOf(turn, players)

    /** Can the striker stand at [slot] (-1..1 along the player's baseline)? */
    fun canPlace(slot: Double): Boolean {
        if (slot !in -1.0..1.0) return false
        val (sx, sy) = strikerSpot(slot)
        val reach = CarromBoard.COIN + CarromBoard.STRIKER
        return pieces.none { !it.potted && (it.x - sx) * (it.x - sx) + (it.y - sy) * (it.y - sy) < reach * reach }
    }

    fun strikerSpot(slot: Double) = CarromBoard.toBoard(side, 0.5 + slot * CarromBoard.BASE_HALF, CarromBoard.BASE_Y)
}

/** Aim is given in the shooter's own view, with the shooter sitting at the bottom. */
@Serializable
data class CarromShot(val slot: Double, val dirX: Double, val dirY: Double, val power: Double)

/**
 * Ruleset (single board, based on the ICF laws):
 *  - Seat 0 and partner play White, the others Black. White breaks.
 *  - Pocketing an own coin earns another stroke. Opponent coins stay down and end the turn.
 *  - The queen may be taken once the team has pocketed at least one own coin, and has to be
 *    covered by an own coin in the same or the very next stroke; otherwise she returns.
 *  - Pocketing the striker is a foul: own coins from that stroke return together with one penalty
 *    coin (owed if none is available yet) and the turn ends.
 *  - A team may not pocket its last coin while the queen is uncovered: the coin returns with a
 *    penalty and the turn ends.
 *  - The first team with all nine coins down wins and scores one point for each opponent coin left,
 *    plus three when it also covered the queen.
 */
object CarromGame : GameDefinition<CarromState, CarromShot> {
    override val type = GameType.CARROM
    override val stateSerializer = CarromState.serializer()
    override val actionSerializer = CarromShot.serializer()

    override fun newGame(setup: MatchSetup): CarromState {
        val spots = centreSpots()
        val pieces = ArrayList<CarromPiece>()
        pieces.add(CarromPiece(0, 0.5, 0.5))
        var white = 1; var black = 10
        // Inner ring alternates; in the outer ring the six corners are white and the edges black.
        for (i in 1..18) {
            val isWhite = i % 2 == 1
            val (x, y) = spots[i]
            pieces.add(CarromPiece(if (isWhite) white++ else black++, x, y))
        }
        return CarromState(setup.players, pieces.sortedBy { it.id })
    }

    /** Centre spot followed by two hexagonal rings around it. */
    private fun centreSpots(): List<Pair<Double, Double>> {
        val d = CarromBoard.COIN * 2 + 0.0003
        val h = 0.8660254037844386
        val unit = listOf(1.0 to 0.0, 0.5 to h, -0.5 to h, -1.0 to 0.0, -0.5 to -h, 0.5 to -h)
        val out = ArrayList<Pair<Double, Double>>()
        out.add(0.5 to 0.5)
        unit.forEach { out.add(0.5 + it.first * d to 0.5 + it.second * d) }
        for (i in 0..5) {
            val a = unit[i]; val b = unit[(i + 1) % 6]
            out.add(0.5 + a.first * 2 * d to 0.5 + a.second * 2 * d)
            out.add(0.5 + (a.first + b.first) * d to 0.5 + (a.second + b.second) * d)
        }
        return out
    }

    override fun turnSeat(state: CarromState) = if (state.outcome != null) -1 else state.turn
    override fun outcome(state: CarromState) = state.outcome

    fun isValid(state: CarromState, shot: CarromShot): Boolean {
        val len = shot.dirX * shot.dirX + shot.dirY * shot.dirY
        return len.isFinite() && len in 0.98..1.02 && shot.dirY <= 0.02 && shot.power in 0.02..1.0 && state.canPlace(shot.slot)
    }

    fun speedFor(power: Double) = 0.35 + (CarromBoard.MAX_SPEED - 0.35) * power * (0.5 + 0.5 * power)

    fun simulate(state: CarromState, shot: CarromShot): DiscSim {
        val sim = DiscSim(CarromBoard.surface, 20)
        for (p in state.pieces) { sim.x[p.id] = p.x; sim.y[p.id] = p.y; sim.active[p.id] = !p.potted; sim.radius[p.id] = CarromBoard.COIN }
        val s = CarromBoard.STRIKER_INDEX
        val (sx, sy) = state.strikerSpot(shot.slot)
        val (dx, dy) = CarromBoard.dirToBoard(state.side, shot.dirX, shot.dirY)
        val v = speedFor(shot.power)
        sim.x[s] = sx; sim.y[s] = sy; sim.radius[s] = CarromBoard.STRIKER; sim.mass[s] = 2.6
        sim.vx[s] = dx * v; sim.vy[s] = dy * v
        return sim
    }

    override fun resolve(state: CarromState, seat: Int, action: CarromShot, random: Random): Resolved<CarromState, CarromShot>? {
        if (state.outcome != null || seat != state.turn || !isValid(state, action)) return null
        val sim = simulate(state, action)
        sim.runToRest()
        return Resolved(action, judge(state, sim))
    }

    fun judge(before: CarromState, sim: DiscSim): CarromState {
        val order = sim.events.filter { it.kind == SimEventKind.POCKET }.map { it.a }
        val pieces = before.pieces.map { p -> if (p.potted) p else CarromPiece(p.id, sim.x[p.id], sim.y[p.id], !sim.active[p.id]) }.toMutableList()
        return judge(before, pieces, order.filter { it != CarromBoard.STRIKER_INDEX }, CarromBoard.STRIKER_INDEX in order)
    }

    /** Rules only; [fallen] lists the pieces pocketed in this stroke. */
    fun judge(before: CarromState, settled: List<CarromPiece>, fallen: List<Int>, strikerFell: Boolean): CarromState {
        val me = before.team(before.turn)
        val foe = 1 - me
        val pieces = settled.toMutableList()
        val own = fallen.filter { teamOfPiece(it) == me }
        val foes = fallen.any { teamOfPiece(it) == foe }
        val queenFell = 0 in fallen
        val due = before.due.toMutableList()
        val queenWasOpen = before.queenTeam < 0
        fun left(team: Int) = pieces.count { !it.potted && teamOfPiece(it.id) == team }
        fun giveBack(id: Int) { pieces[id] = place(pieces, id) }
        fun penalty() {
            val coin = pieces.lastOrNull { it.potted && teamOfPiece(it.id) == me }
            if (coin != null) giveBack(coin.id) else due[me]++
        }
        fun end(turn: Int, note: String, queenTeam: Int, pending: Boolean = false, foul: Boolean = false) =
            CarromState(before.players, pieces.toList(), turn, queenTeam, pending, due.toList(), note, foul)
        val nextSeat = (before.turn + 1) % before.players

        // Opponent finished by our stroke: they win, whatever the queen does.
        if (left(foe) == 0) return finish(before, pieces, foe, before.queenTeam, "Last opponent coin pocketed")

        if (strikerFell) {
            own.forEach(::giveBack)
            penalty()
            if (queenWasOpen && (queenFell || before.queenPending)) giveBack(0)
            return end(nextSeat, "Foul: striker pocketed", before.queenTeam, foul = true)
        }

        var queenTeam = before.queenTeam
        var pending = false
        var note = ""
        if (queenWasOpen) {
            if (before.queenPending) {
                if (own.isNotEmpty()) { queenTeam = me; note = "Queen covered" } else {
                    giveBack(0)
                    return end(nextSeat, "Queen not covered", -1)
                }
            } else if (queenFell) {
                val mayTake = before.pottedBy(me) + own.size > 0
                when {
                    !mayTake -> { giveBack(0); return end(nextSeat, "Pocket a coin before the queen", -1) }
                    own.isNotEmpty() -> { queenTeam = me; note = "Queen covered" }
                    else -> { pending = true; note = "Now cover the queen" }
                }
            }
        }

        if (left(me) == 0) {
            if (queenTeam >= 0) return finish(before, pieces, me, queenTeam, "All coins pocketed")
            own.forEach(::giveBack)
            penalty()
            if (pieces[0].potted) giveBack(0)
            return end(nextSeat, "Foul: the queen must be covered first", -1, foul = true)
        }

        // Pay owed penalty coins as soon as there is something to pay with.
        while (due[me] > 0 && pieces.any { it.potted && teamOfPiece(it.id) == me }) { due[me]--; penalty(); note = "Penalty coin returned" }

        val again = own.isNotEmpty() || pending
        if (note.isEmpty()) note = when { own.isNotEmpty() -> "Pocketed"; foes -> "Opponent's coin pocketed"; else -> "" }
        return end(if (again) before.turn else nextSeat, note, queenTeam, pending)
    }

    private fun finish(before: CarromState, pieces: List<CarromPiece>, winner: Int, queenTeam: Int, reason: String): CarromState {
        val left = pieces.count { !it.potted && teamOfPiece(it.id) == 1 - winner }
        val score = left + if (queenTeam == winner) 3 else 0
        val seats = (0 until before.players).filter { before.team(it) == winner }
        return CarromState(
            before.players, pieces.toList(), before.turn, queenTeam, false, before.due, reason, false,
            List(2) { if (it == winner) score else 0 }, GameOutcome(seats, "$reason · $score points"),
        )
    }

    /** Puts a returned piece on the free spot closest to the centre. */
    private fun place(pieces: List<CarromPiece>, id: Int): CarromPiece {
        val gap = 4.0 * CarromBoard.COIN * CarromBoard.COIN
        fun free(x: Double, y: Double) = pieces.none { it.id != id && !it.potted && (it.x - x) * (it.x - x) + (it.y - y) * (it.y - y) < gap }
        centreSpots().firstOrNull { free(it.first, it.second) }?.let { return CarromPiece(id, it.first, it.second) }
        for (ring in 1..60) for (k in 0..23) {
            val a = 2 * Math.PI * k / 24
            val x = 0.5 + StrictMath.cos(a) * ring * 0.007; val y = 0.5 + StrictMath.sin(a) * ring * 0.007
            if (free(x, y)) return CarromPiece(id, x, y)
        }
        return CarromPiece(id, 0.5, 0.5)
    }

    override fun fallbackAction(state: CarromState, random: Random): CarromShot {
        val slot = (-10..10).map { it / 10.0 }.filter(state::canPlace).random(random)
        val dx = -slot * CarromBoard.BASE_HALF; val dy = 0.5 - CarromBoard.BASE_Y
        val d = sqrt(dx * dx + dy * dy)
        return CarromShot(slot, dx / d, dy / d, 0.7)
    }

    override fun forfeit(state: CarromState, seat: Int, reason: String): CarromState =
        state.copy(outcome = GameOutcome((0 until state.players).filter { it % 2 != seat % 2 }, reason))
}
