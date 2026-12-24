package com.tribalchief.offlinearena.games.tictactoe

import com.tribalchief.offlinearena.domain.Difficulty
import com.tribalchief.offlinearena.domain.GameAi
import com.tribalchief.offlinearena.domain.GameDefinition
import com.tribalchief.offlinearena.domain.GameOutcome
import com.tribalchief.offlinearena.domain.GameType
import com.tribalchief.offlinearena.domain.MatchSetup
import com.tribalchief.offlinearena.domain.Resolved
import kotlinx.serialization.Serializable
import kotlin.random.Random

@Serializable
data class TicTacToeState(
    /** Seat number per cell, -1 when empty. */
    val cells: List<Int> = List(9) { -1 },
    val turn: Int = 0,
    val outcome: GameOutcome? = null,
) {
    val winningLine: List<Int>? get() = LINES.firstOrNull { l -> cells[l[0]] >= 0 && l.all { cells[it] == cells[l[0]] } }

    companion object {
        val LINES = listOf(
            listOf(0, 1, 2), listOf(3, 4, 5), listOf(6, 7, 8), listOf(0, 3, 6),
            listOf(1, 4, 7), listOf(2, 5, 8), listOf(0, 4, 8), listOf(2, 4, 6),
        )
    }
}

@Serializable
data class PlaceMark(val cell: Int)

object TicTacToeGame : GameDefinition<TicTacToeState, PlaceMark> {
    override val type = GameType.TICTACTOE
    override val stateSerializer = TicTacToeState.serializer()
    override val actionSerializer = PlaceMark.serializer()

    override fun newGame(setup: MatchSetup) = TicTacToeState(turn = setup.startingSeat)
    override fun turnSeat(state: TicTacToeState) = if (state.outcome != null) -1 else state.turn
    override fun outcome(state: TicTacToeState) = state.outcome

    override fun resolve(state: TicTacToeState, seat: Int, action: PlaceMark, random: Random): Resolved<TicTacToeState, PlaceMark>? {
        if (state.outcome != null || seat != state.turn || state.cells.getOrNull(action.cell) != -1) return null
        val next = TicTacToeState(state.cells.toMutableList().also { it[action.cell] = seat }, 1 - seat)
        val outcome = when {
            next.winningLine != null -> GameOutcome(listOf(seat), "Three in a row")
            next.cells.none { it < 0 } -> GameOutcome(emptyList(), "Board full")
            else -> null
        }
        return Resolved(action, next.copy(outcome = outcome))
    }

    override fun fallbackAction(state: TicTacToeState, random: Random) = PlaceMark(state.cells.indices.filter { state.cells[it] < 0 }.random(random))
    override fun forfeit(state: TicTacToeState, seat: Int, reason: String) = state.copy(outcome = GameOutcome(listOf(1 - seat), reason))
}

/** Minimax with alpha-beta pruning. Hard searches the whole tree, so it can never lose. */
class TicTacToeAi(private val random: Random = Random.Default) : GameAi<TicTacToeState, PlaceMark> {
    override suspend fun choose(state: TicTacToeState, seat: Int, difficulty: Difficulty): PlaceMark {
        val board = state.cells.toIntArray()
        val free = board.indices.filter { board[it] < 0 }
        val depth = when (difficulty) {
            Difficulty.EASY -> { if (random.nextFloat() < 0.45f) return PlaceMark(free.random(random)); 1 }
            Difficulty.MEDIUM -> 3
            Difficulty.HARD -> 9
        }
        val scored = free.map { c ->
            board[c] = seat
            val s = -search(board, 1 - seat, depth - 1, -100, 100)
            board[c] = -1
            c to s
        }
        val best = scored.maxOf { it.second }
        return PlaceMark(scored.filter { it.second == best }.random(random).first)
    }

    private fun search(b: IntArray, seat: Int, depth: Int, alphaIn: Int, beta: Int): Int {
        val left = b.count { it < 0 }
        for (l in TicTacToeState.LINES) if (b[l[0]] >= 0 && b[l[0]] == b[l[1]] && b[l[0]] == b[l[2]]) return -(10 + left)
        if (left == 0 || depth <= 0) return 0
        var alpha = alphaIn
        for (c in 0..8) {
            if (b[c] >= 0) continue
            b[c] = seat
            val s = -search(b, 1 - seat, depth - 1, -beta, -alpha)
            b[c] = -1
            if (s > alpha) alpha = s
            if (alpha >= beta) break
        }
        return alpha
    }
}
