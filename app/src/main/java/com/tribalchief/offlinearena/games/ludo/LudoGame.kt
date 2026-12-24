package com.tribalchief.offlinearena.games.ludo

import com.tribalchief.offlinearena.domain.Difficulty
import com.tribalchief.offlinearena.domain.GameAi
import com.tribalchief.offlinearena.domain.GameDefinition
import com.tribalchief.offlinearena.domain.GameOutcome
import com.tribalchief.offlinearena.domain.GameType
import com.tribalchief.offlinearena.domain.MatchSetup
import com.tribalchief.offlinearena.domain.Resolved
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.random.Random

/**
 * Ruleset used by every mode:
 *  - A six brings a token from the yard to its starting square.
 *  - A six, a capture, or bringing a token home grants another roll.
 *  - Three sixes in a row: the third six is void and the turn passes.
 *  - Landing on a single opponent token outside the safe squares sends it back to its yard.
 *  - Two tokens of one colour on the same open square form a block; opponents may pass it but not
 *    land on it.
 *  - The home triangle must be reached with an exact roll.
 *  - The first player with all four tokens home wins.
 */
object LudoRules {
    const val YARD = -1
    const val LAST_TRACK = 50
    const val HOME = 56
    const val TRACK = 52

    /** Offset of each colour's start on the shared track: red, green, yellow, blue. */
    val START = intArrayOf(0, 13, 26, 39)
    val SAFE = setOf(0, 8, 13, 21, 26, 34, 39, 47)

    /** Shared track index for a token, or -1 in the yard, home column or home. */
    fun trackIndex(color: Int, progress: Int): Int = if (progress in 0..LAST_TRACK) (START[color] + progress) % TRACK else -1

    /** Colours in play. Two players sit opposite each other. */
    fun colors(players: Int): List<Int> = when (players) { 2 -> listOf(0, 2); 3 -> listOf(0, 1, 2); else -> listOf(0, 1, 2, 3) }
}

@Serializable
data class LudoState(
    val colors: List<Int>,
    /** Progress of the four tokens of every seat. */
    val tokens: List<List<Int>>,
    val turn: Int = 0,
    /** Rolled value waiting for a move, 0 when the player has to roll. */
    val dice: Int = 0,
    val sixes: Int = 0,
    val out: List<Int> = emptyList(),
    val outcome: GameOutcome? = null,
) {
    val players: Int get() = colors.size

    fun canMove(seat: Int, token: Int, roll: Int): Boolean {
        val p = tokens[seat][token]
        if (roll !in 1..6 || p == LudoRules.HOME) return false
        if (p == LudoRules.YARD) return roll == 6
        val target = p + roll
        if (target > LudoRules.HOME) return false
        return !blockedFor(seat, target)
    }

    private fun blockedFor(seat: Int, target: Int): Boolean {
        val t = LudoRules.trackIndex(colors[seat], target)
        if (t < 0 || t in LudoRules.SAFE) return false
        return tokens.indices.any { s -> s != seat && tokens[s].count { LudoRules.trackIndex(colors[s], it) == t } >= 2 }
    }

    fun movable(): List<Int> = if (dice == 0 || outcome != null) emptyList() else (0..3).filter { canMove(turn, it, dice) }

    /** Opponent tokens (seat, token) sent home when [seat] lands on [progress]. */
    fun victims(seat: Int, progress: Int): List<Pair<Int, Int>> {
        val t = LudoRules.trackIndex(colors[seat], progress)
        if (t < 0 || t in LudoRules.SAFE) return emptyList()
        return tokens.indices.filter { it != seat }.flatMap { s ->
            tokens[s].indices.filter { LudoRules.trackIndex(colors[s], tokens[s][it]) == t }.map { s to it }
        }
    }

    fun homeCount(seat: Int) = tokens[seat].count { it == LudoRules.HOME }
}

@Serializable
sealed interface LudoAction {
    /** [value] is always chosen by the authority; whatever a client sends is ignored. */
    @Serializable @SerialName("roll") data class Roll(val value: Int = 0) : LudoAction
    @Serializable @SerialName("token") data class MoveToken(val token: Int) : LudoAction
}

object LudoGame : GameDefinition<LudoState, LudoAction> {
    override val type = GameType.LUDO
    override val stateSerializer = LudoState.serializer()
    override val actionSerializer = LudoAction.serializer()

    override fun newGame(setup: MatchSetup): LudoState {
        val colors = LudoRules.colors(setup.players)
        return LudoState(colors, List(colors.size) { List(4) { LudoRules.YARD } }, setup.startingSeat)
    }

    override fun turnSeat(state: LudoState) = if (state.outcome != null) -1 else state.turn
    override fun outcome(state: LudoState) = state.outcome

    override fun resolve(state: LudoState, seat: Int, action: LudoAction, random: Random): Resolved<LudoState, LudoAction>? {
        if (state.outcome != null || seat != state.turn) return null
        return when (action) {
            is LudoAction.Roll -> {
                if (state.dice != 0) return null
                val value = random.nextInt(1, 7)
                Resolved(LudoAction.Roll(value), afterRoll(state, value))
            }
            is LudoAction.MoveToken -> {
                if (state.dice == 0 || action.token !in 0..3 || !state.canMove(seat, action.token, state.dice)) return null
                Resolved(action, afterMove(state, action.token))
            }
        }
    }

    fun afterRoll(state: LudoState, value: Int): LudoState {
        val sixes = if (value == 6) state.sixes + 1 else 0
        if (sixes == 3) return pass(state)
        val rolled = state.copy(dice = value, sixes = sixes)
        return if (rolled.movable().isEmpty()) {
            if (value == 6) rolled.copy(dice = 0) else pass(state)
        } else rolled
    }

    fun afterMove(state: LudoState, token: Int): LudoState {
        val seat = state.turn
        val from = state.tokens[seat][token]
        val to = if (from == LudoRules.YARD) 0 else from + state.dice
        val victims = state.victims(seat, to)
        val tokens = state.tokens.map { it.toMutableList() }
        tokens[seat][token] = to
        victims.forEach { (s, t) -> tokens[s][t] = LudoRules.YARD }
        val moved = state.copy(tokens = tokens, dice = 0)
        if (tokens[seat].all { it == LudoRules.HOME }) return moved.copy(outcome = GameOutcome(listOf(seat), "All four tokens home"))
        val again = state.dice == 6 || victims.isNotEmpty() || to == LudoRules.HOME
        return if (again) moved.copy(sixes = if (state.dice == 6) state.sixes else 0) else pass(moved)
    }

    private fun pass(state: LudoState): LudoState {
        var next = state.turn
        do next = (next + 1) % state.players while (next in state.out && next != state.turn)
        return state.copy(turn = next, dice = 0, sixes = 0)
    }

    override fun fallbackAction(state: LudoState, random: Random): LudoAction =
        if (state.dice == 0) LudoAction.Roll() else LudoAction.MoveToken(state.movable().random(random))

    override fun forfeit(state: LudoState, seat: Int, reason: String): LudoState {
        if (seat in state.out) return state
        val out = state.out + seat
        val left = state.tokens.indices.filter { it !in out }
        val cleared = state.copy(out = out, tokens = state.tokens.mapIndexed { i, t -> if (i == seat) List(4) { LudoRules.YARD } else t })
        if (left.size == 1) return cleared.copy(outcome = GameOutcome(left, reason))
        return if (state.turn == seat) pass(cleared) else cleared
    }

    override fun messageType(action: LudoAction) = if (action is LudoAction.Roll) "GAME_ACTION" else "MOVE"
}

/**
 * Easy moves mostly at random. Medium scores each move with rules of thumb. Hard compares full
 * positions and averages over every dice roll the next players could answer with.
 */
class LudoAi(private val random: Random = Random.Default) : GameAi<LudoState, LudoAction> {
    override suspend fun choose(state: LudoState, seat: Int, difficulty: Difficulty): LudoAction {
        if (state.dice == 0) return LudoAction.Roll()
        val options = state.movable()
        if (options.size == 1) return LudoAction.MoveToken(options[0])
        val token = when (difficulty) {
            Difficulty.EASY -> options.random(random)
            Difficulty.MEDIUM -> options.maxBy { heuristic(state, seat, it) }
            Difficulty.HARD -> options.maxBy { lookahead(state, seat, it) }
        }
        return LudoAction.MoveToken(token)
    }

    private fun heuristic(s: LudoState, seat: Int, token: Int): Double {
        val from = s.tokens[seat][token]
        val to = if (from == LudoRules.YARD) 0 else from + s.dice
        var score = to * 0.05
        score += s.victims(seat, to).sumOf { (v, t) -> 6.0 + s.tokens[v][t] * 0.15 }
        if (from == LudoRules.YARD) score += 4.0
        if (to == LudoRules.HOME) score += 5.0
        if (to > LudoRules.LAST_TRACK && from <= LudoRules.LAST_TRACK) score += 3.0
        val track = LudoRules.trackIndex(s.colors[seat], to)
        if (track in LudoRules.SAFE) score += 2.0
        val after = LudoGame.afterMove(s, token)
        score += (risk(s, seat, token) - risk(after, seat, token)) * (2 + maxOf(from, 0) * 0.12)
        return score
    }

    /** Chance that a token is hit before its owner moves again, per approaching opponent. */
    private fun risk(s: LudoState, seat: Int, token: Int): Double {
        val t = LudoRules.trackIndex(s.colors[seat], s.tokens[seat][token])
        if (t < 0 || t in LudoRules.SAFE) return 0.0
        if (s.tokens[seat].count { LudoRules.trackIndex(s.colors[seat], it) == t } >= 2) return 0.0
        var miss = 1.0
        for (o in s.tokens.indices) if (o != seat && o !in s.out) for (p in s.tokens[o]) {
            if (p == LudoRules.YARD) {
                val gap = (t - LudoRules.START[s.colors[o]] + LudoRules.TRACK) % LudoRules.TRACK
                if (gap in 1..6) miss *= 1 - 1.0 / 36
                continue
            }
            val from = LudoRules.trackIndex(s.colors[o], p)
            if (from < 0) continue
            val gap = (t - from + LudoRules.TRACK) % LudoRules.TRACK
            if (gap == 0 || p + gap > LudoRules.LAST_TRACK) continue
            if (gap <= 6) miss *= 1 - 1.0 / 6 else if (gap <= 12) miss *= 1 - 1.0 / 36
        }
        return 1 - miss
    }

    private fun evaluate(s: LudoState, me: Int): Double {
        s.outcome?.let { return if (me in it.winners) 1000.0 else -1000.0 }
        var total = 0.0
        for (seat in s.tokens.indices) {
            if (seat in s.out) continue
            var v = 0.0
            s.tokens[seat].forEachIndexed { i, p ->
                v += when {
                    p == LudoRules.YARD -> -6.0
                    p == LudoRules.HOME -> 78.0
                    p > LudoRules.LAST_TRACK -> 62.0 + (p - LudoRules.LAST_TRACK)
                    else -> {
                        val t = LudoRules.trackIndex(s.colors[seat], p)
                        val block = s.tokens[seat].count { LudoRules.trackIndex(s.colors[seat], it) == t } >= 2
                        p + (if (t in LudoRules.SAFE) 3.0 else 0.0) + (if (block) 2.5 else 0.0) - risk(s, seat, i) * (p + 8)
                    }
                }
            }
            total += if (seat == me) v else -v / (s.players - 1 - s.out.size).coerceAtLeast(1) * 0.9
        }
        return total
    }

    private fun lookahead(s: LudoState, me: Int, token: Int): Double {
        val after = LudoGame.afterMove(s, token)
        if (after.outcome != null) return 1000.0
        if (after.turn == me) return 4.0 + expect(after, me, 1)
        return expect(after, me, 2)
    }

    private fun expect(s: LudoState, me: Int, depth: Int): Double {
        if (depth == 0 || s.outcome != null) return evaluate(s, me)
        var sum = 0.0
        for (d in 1..6) {
            val rolled = LudoGame.afterRoll(s, d)
            val moves = if (rolled.dice != 0) rolled.movable() else emptyList()
            sum += if (moves.isEmpty()) evaluate(rolled, me) else {
                // The player to move is assumed to pick what is best for himself.
                val best = moves.map { LudoGame.afterMove(rolled, it) }.maxBy { evaluate(it, s.turn) }
                if (depth > 1) expect(best, me, depth - 1) else evaluate(best, me)
            }
        }
        return sum / 6
    }
}
