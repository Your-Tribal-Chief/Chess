package com.tribalchief.offlinearena

import com.tribalchief.offlinearena.domain.*
import com.tribalchief.offlinearena.games.chess.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import kotlin.random.Random

class ChessTest {
    private val rnd = Random(1)
    private fun perft(p: Position, d: Int): Long = if (d == 0) 1 else p.legalMoves().sumOf { perft(p.play(it), d - 1) }
    private fun play(vararg moves: String, from: ChessState = ChessGame.newGame(MatchSetup(GameType.CHESS, 2))): ChessState {
        var s = from
        for (m in moves) s = ChessGame.resolve(s, ChessGame.turnSeat(s), ChessAction.Move(m), rnd)?.state ?: error("illegal $m in ${s.fen}")
        return s
    }
    private fun at(fen: String) = ChessState(fen, seen = listOf(Position.fromFen(fen).repetitionKey()))

    // Reference node counts published on the chess programming wiki.
    @Test fun perftStart() { val p = Position.start(); assertEquals(20, perft(p, 1)); assertEquals(400, perft(p, 2)); assertEquals(8902, perft(p, 3)) }
    @Test fun perftKiwipete() { val p = Position.fromFen("r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq - 0 1"); assertEquals(48, perft(p, 1)); assertEquals(2039, perft(p, 2)); assertEquals(97862, perft(p, 3)) }
    @Test fun perftEndgame() { val p = Position.fromFen("8/2p5/3p4/KP5r/1R3p1k/8/4P1P1/8 w - - 0 1"); assertEquals(14, perft(p, 1)); assertEquals(191, perft(p, 2)); assertEquals(2812, perft(p, 3)); assertEquals(43238, perft(p, 4)) }
    @Test fun perftPromotions() { val p = Position.fromFen("r3k2r/Pppp1ppp/1b3nbN/nP6/BBP1P3/q4N2/Pp1P2PP/R2Q1RK1 w kq - 0 1"); assertEquals(6, perft(p, 1)); assertEquals(264, perft(p, 2)); assertEquals(9467, perft(p, 3)) }

    @Test fun fenRoundTrip() { for (f in listOf(Position.START_FEN, "r3k2r/8/8/8/8/8/8/R3K2R b Kq - 3 17")) assertEquals(f, Position.fromFen(f).fen()) }

    @Test fun illegalMovesAreRejected() {
        val s = ChessGame.newGame(MatchSetup(GameType.CHESS, 2))
        for (m in listOf("e2e5", "e7e5", "a1a3", "zz", "e1e2", "g1g3")) assertNull(m, ChessGame.resolve(s, 0, ChessAction.Move(m), rnd))
        assertNull("black may not move first", ChessGame.resolve(s, 1, ChessAction.Move("e7e5"), rnd))
        assertNull(ChessGame.resolve(s, 1, ChessAction.Move("e2e4"), rnd))
    }

    @Test fun castlingBothSides() {
        val s = at("r3k2r/8/8/8/8/8/8/R3K2R w KQkq - 0 1")
        val k = play("e1g1", from = s); assertEquals('R', k.position.pieceAt(squareOf("f1"))); assertEquals("O-O", k.moves.last().san)
        val q = play("e1c1", from = s); assertEquals('R', q.position.pieceAt(squareOf("d1")))
        assertFalse(Position.fromFen("r3k2r/8/8/8/5r2/8/8/R3K2R w KQkq - 0 1").isLegal(ChessMove.parse("e1g1")!!))
        assertFalse(Position.fromFen("r3k2r/8/8/8/4r3/8/8/R3K2R w KQkq - 0 1").isLegal(ChessMove.parse("e1c1")!!))
        assertFalse(play("h1h2", "a8b8", "h2h1", "b8a8", from = s).position.isLegal(ChessMove.parse("e1g1")!!))
    }

    @Test fun enPassantOnlyAtOnce() {
        val s = play("e2e4", "a7a6", "e4e5", "d7d5")
        val t = play("e5d6", from = s)
        assertEquals('.', t.position.pieceAt(squareOf("d5"))); assertEquals('p', t.moves.last().captured)
        assertFalse(play("h2h3", "h7h6", from = s).position.isLegal(ChessMove.parse("e5d6")!!))
    }

    @Test fun promotionToEveryPiece() {
        val s = at("8/P6k/8/8/8/8/8/K7 w - - 0 1")
        for (c in "qrbn") assertEquals(c.uppercaseChar(), play("a7a8$c", from = s).position.pieceAt(56))
        assertNull(ChessGame.resolve(s, 0, ChessAction.Move("a7a8"), rnd))
    }

    @Test fun checkmateStalemateAndCheck() {
        val mate = play("f2f3", "e7e5", "g2g4", "d8h4")
        assertEquals(listOf(1), mate.outcome!!.winners); assertEquals("Qh4#", mate.moves.last().san)
        assertTrue(play("a4e8", from = at("7k/8/6K1/8/Q7/8/8/8 w - - 0 1")).outcome!!.winners == listOf(0))
        assertEquals("Stalemate", play("b1b6", from = at("k7/8/2K5/8/8/8/8/1Q6 w - - 0 1")).outcome!!.reason)
        assertTrue(play("e2e4", "f7f6", "d1h5").position.inCheck())
    }

    @Test fun draws() {
        assertEquals("Insufficient material", play("a1b2", from = at("7k/8/8/8/8/8/1n6/K7 w - - 0 1")).outcome!!.reason)
        assertEquals("Fifty-move rule", play("a1a2", from = at("7k/8/8/8/8/8/8/R3K3 w - - 99 80")).outcome!!.reason)
        val rep = arrayOf("g1f3", "g8f6", "f3g1", "f6g8")
        assertNull(play(*rep).outcome); assertEquals("Threefold repetition", play(*rep, *rep).outcome!!.reason)
        assertNull(play("a1a2", from = at("7k/8/8/8/8/8/8/R3K3 w - - 9 80")).outcome)
    }

    @Test fun resignAndDrawOffers() {
        val s = play("e2e4")
        assertEquals(listOf(1), ChessGame.resolve(s, 0, ChessAction.Resign, rnd)!!.state.outcome!!.winners)
        val o = ChessGame.resolve(s, 0, ChessAction.OfferDraw, rnd)!!.state
        assertNull(ChessGame.resolve(o, 0, ChessAction.AcceptDraw, rnd))
        assertTrue(ChessGame.resolve(o, 1, ChessAction.AcceptDraw, rnd)!!.state.outcome!!.isDraw)
        assertEquals("a move withdraws the offer", -1, play("e7e5", from = o).drawOfferFrom)
    }

    @Test fun sanDisambiguation() {
        assertEquals("Nbd2", Position.fromFen("4k3/8/8/8/8/5N2/8/1N2K3 w - - 0 1").let { it.san(ChessMove.parse("b1d2")!!) })
        assertEquals("R1a3", Position.fromFen("4k3/8/8/R7/8/8/8/R3K3 w - - 0 1").let { it.san(ChessMove.parse("a1a3")!!) })
    }

    private fun engine(): StockfishEngine {
        val bin = System.getenv("STOCKFISH_BIN"); val net = System.getenv("STOCKFISH_NET")
        assumeTrue("Set STOCKFISH_BIN to run the engine tests", bin != null && File(bin).canExecute())
        return StockfishEngine(listOf(bin!!), threads = 1) { net?.let(::File) }
    }

    @Test fun stockfishFindsMateAndAnswersLegally() = runBlocking {
        val e = engine(); val ai = StockfishAi(e)
        val s = play("f2f3", "e7e5", "g2g4")
        assertEquals(ChessAction.Move("d8h4"), ai.choose(s, 1, Difficulty.HARD))
        assertTrue(e.name, e.name.startsWith("Stockfish"))
        var g = ChessGame.newGame(MatchSetup(GameType.CHESS, 2))
        repeat(12) { val seat = ChessGame.turnSeat(g); g = ChessGame.resolve(g, seat, ai.choose(g, seat, if (it % 2 == 0) Difficulty.EASY else Difficulty.MEDIUM), rnd)!!.state }
        assertEquals(12, g.moves.size)
        ai.release()
    }

    @Test fun stockfishHardBeatsEasy() = runBlocking {
        val hard = StockfishAi(engine()); val easy = StockfishAi(engine())
        var g = ChessGame.newGame(MatchSetup(GameType.CHESS, 2))
        while (g.outcome == null && g.moves.size < 160) {
            val seat = ChessGame.turnSeat(g)
            val a = if (seat == 1) hard.choose(g, seat, Difficulty.MEDIUM) else easy.choose(g, seat, Difficulty.EASY)
            g = ChessGame.resolve(g, seat, a, rnd)!!.state
        }
        assertTrue("medium should be clearly ahead: ${g.outcome} ${g.materialBalance}", g.outcome?.winners == listOf(1) || g.materialBalance < -4)
        hard.release(); easy.release()
    }

    @Test fun stockfishSearchCanBeCancelled() = runBlocking {
        val ai = StockfishAi(engine())
        val s = play("e2e4")
        val r = kotlinx.coroutines.withTimeoutOrNull(300) { ai.choose(s, 1, Difficulty.HARD) }
        assertNull(r)
        assertTrue(ChessGame.resolve(s, 1, ai.choose(s, 1, Difficulty.EASY), rnd) != null)
        ai.release()
    }
}
