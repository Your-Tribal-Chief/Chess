package com.tribalchief.offlinearena.domain

import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlin.random.Random

/** The five games of the arena. [maxPlayers] is also the Bluetooth capacity, host included. */
@Serializable
enum class GameType(
    val title: String,
    val tagline: String,
    val minPlayers: Int,
    val maxPlayers: Int,
) {
    CHESS("Chess", "Strategy and intelligence", 2, 2),
    LUDO("Ludo", "Roll, race and win", 2, 4),
    CARROM("Carrom", "Precision and skill", 2, 4),
    POOL("8-Ball Pool", "Aim and pocket", 2, 2),
    TICTACTOE("Tic Tac Toe", "Think ahead", 2, 2);

    /** Player counts that make a valid match (carrom is singles or doubles, never three). */
    val playerCounts: List<Int>
        get() = if (this == CARROM) listOf(2, 4) else (minPlayers..maxPlayers).toList()
}

@Serializable
enum class Difficulty(val label: String) { EASY("Easy"), MEDIUM("Medium"), HARD("Hard") }

@Serializable
data class MatchSetup(val game: GameType, val players: Int, val startingSeat: Int = 0)

/** Finished match. An empty [winners] list means a draw. */
@Serializable
data class GameOutcome(val winners: List<Int>, val reason: String) {
    val isDraw: Boolean get() = winners.isEmpty()
}

/** Result of applying an action: the action with every random part filled in, plus the new state. */
data class Resolved<S, A>(val action: A, val state: S)

/**
 * Pure rules of a game. Implementations hold no mutable state, so the same object is used by the
 * local match, by the Bluetooth host (which is the only authority) and by the tests.
 */
interface GameDefinition<S : Any, A : Any> {
    val type: GameType
    val stateSerializer: KSerializer<S>
    val actionSerializer: KSerializer<A>

    fun newGame(setup: MatchSetup): S

    /** Seat that has to act next, or -1 when the match is over. */
    fun turnSeat(state: S): Int

    fun outcome(state: S): GameOutcome?

    /** Validates and applies [action]. Returns null when the action is illegal for [seat]. */
    fun resolve(state: S, seat: Int, action: A, random: Random): Resolved<S, A>?

    /** Any legal action; used only if an AI ever answers with something illegal. */
    fun fallbackAction(state: S, random: Random): A

    /** State after [seat] gives up or leaves for good. */
    fun forfeit(state: S, seat: Int, reason: String): S

    /** Name of the wire message used for [action]. */
    fun messageType(action: A): String = "MOVE"
}

interface GameAi<S : Any, A : Any> {
    suspend fun choose(state: S, seat: Int, difficulty: Difficulty): A
    fun release() {}
}
