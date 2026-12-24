package com.tribalchief.offlinearena.games.chess

import com.tribalchief.offlinearena.domain.GameDefinition
import com.tribalchief.offlinearena.domain.GameOutcome
import com.tribalchief.offlinearena.domain.GameType
import com.tribalchief.offlinearena.domain.MatchSetup
import com.tribalchief.offlinearena.domain.Resolved
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.random.Random

@Serializable
data class MoveRecord(val uci: String, val san: String, val captured: Char = '.')

@Serializable
sealed interface ChessAction {
    @Serializable @SerialName("move") data class Move(val uci: String) : ChessAction
    @Serializable @SerialName("resign") data object Resign : ChessAction
    @Serializable @SerialName("offer") data object OfferDraw : ChessAction
    @Serializable @SerialName("accept") data object AcceptDraw : ChessAction
    @Serializable @SerialName("decline") data object DeclineDraw : ChessAction
}

@Serializable
data class ChessState(
    val fen: String = Position.START_FEN,
    val moves: List<MoveRecord> = emptyList(),
    /** Repetition keys since the last irreversible move, current position included. */
    val seen: List<String> = emptyList(),
    val drawOfferFrom: Int = -1,
    val outcome: GameOutcome? = null,
) {
    val position: Position by lazy(LazyThreadSafetyMode.PUBLICATION) { Position.fromFen(fen) }
    val lastMove: ChessMove? get() = moves.lastOrNull()?.let { ChessMove.parse(it.uci) }

    /** Pieces taken by the given side, most valuable first. */
    fun capturedBy(white: Boolean): List<Char> =
        moves.mapNotNull { r -> r.captured.takeIf { it != '.' && it.isUpperCase() != white } }.sortedByDescending { pieceValue(it) }

    /** Positive when white is ahead. */
    val materialBalance: Int get() = position.board.sumOf { if (it == '.') 0 else if (it.isUpperCase()) pieceValue(it) else -pieceValue(it) }
}

fun pieceValue(p: Char): Int = when (p.lowercaseChar()) { 'p' -> 1; 'n', 'b' -> 3; 'r' -> 5; 'q' -> 9; else -> 0 }

/** Seat 0 plays White, seat 1 plays Black. */
object ChessGame : GameDefinition<ChessState, ChessAction> {
    override val type = GameType.CHESS
    override val stateSerializer = ChessState.serializer()
    override val actionSerializer = ChessAction.serializer()

    override fun newGame(setup: MatchSetup) = ChessState(seen = listOf(Position.start().repetitionKey()))

    override fun turnSeat(state: ChessState) = if (state.outcome != null) -1 else if (state.position.whiteToMove) 0 else 1

    override fun outcome(state: ChessState) = state.outcome

    override fun resolve(state: ChessState, seat: Int, action: ChessAction, random: Random): Resolved<ChessState, ChessAction>? {
        if (state.outcome != null || seat !in 0..1) return null
        val next = when (action) {
            is ChessAction.Move -> {
                if (seat != turnSeat(state)) return null
                val move = ChessMove.parse(action.uci) ?: return null
                if (!state.position.isLegal(move)) return null
                afterMove(state, move)
            }
            ChessAction.Resign -> forfeit(state, seat, "${side(seat)} resigned")
            ChessAction.OfferDraw -> if (state.drawOfferFrom == seat) return null else state.copy(drawOfferFrom = seat)
            ChessAction.AcceptDraw -> if (state.drawOfferFrom != 1 - seat) return null else state.copy(outcome = GameOutcome(emptyList(), "Draw by agreement"))
            ChessAction.DeclineDraw -> if (state.drawOfferFrom != 1 - seat) return null else state.copy(drawOfferFrom = -1)
        }
        return Resolved(action, next)
    }

    private fun afterMove(state: ChessState, move: ChessMove): ChessState {
        val pos = state.position
        val cap = pos.captureSquare(move)
        val record = MoveRecord(move.uci, pos.san(move), if (cap >= 0) pos.pieceAt(cap) else '.')
        val next = pos.play(move)
        val key = next.repetitionKey()
        val seen = if (next.halfMoves == 0) listOf(key) else state.seen + key
        val mover = if (pos.whiteToMove) 0 else 1
        val outcome = when {
            next.legalMoves().isEmpty() -> if (next.inCheck()) GameOutcome(listOf(mover), "Checkmate") else GameOutcome(emptyList(), "Stalemate")
            next.insufficientMaterial() -> GameOutcome(emptyList(), "Insufficient material")
            next.halfMoves >= 100 -> GameOutcome(emptyList(), "Fifty-move rule")
            seen.count { it == key } >= 3 -> GameOutcome(emptyList(), "Threefold repetition")
            else -> null
        }
        return ChessState(next.fen(), state.moves + record, seen, -1, outcome)
    }

    override fun fallbackAction(state: ChessState, random: Random): ChessAction = ChessAction.Move(state.position.legalMoves().random(random).uci)

    override fun forfeit(state: ChessState, seat: Int, reason: String) = state.copy(outcome = GameOutcome(listOf(1 - seat), reason))

    override fun messageType(action: ChessAction) = when (action) {
        is ChessAction.Move -> if (action.uci.length == 5) "PROMOTION" else "MOVE"
        ChessAction.Resign -> "RESIGN"
        ChessAction.OfferDraw -> "DRAW_OFFER"
        ChessAction.AcceptDraw -> "DRAW_ACCEPT"
        ChessAction.DeclineDraw -> "GAME_ACTION"
    }

    fun side(seat: Int) = if (seat == 0) "White" else "Black"
}
