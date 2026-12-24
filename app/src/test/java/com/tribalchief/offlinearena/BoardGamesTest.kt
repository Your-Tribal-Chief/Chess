package com.tribalchief.offlinearena

import com.tribalchief.offlinearena.domain.*
import com.tribalchief.offlinearena.games.ludo.*
import com.tribalchief.offlinearena.games.tictactoe.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class TicTacToeTest {
    private val rnd = Random(3)
    private fun play(vararg cells: Int): TicTacToeState {
        var s = TicTacToeGame.newGame(MatchSetup(GameType.TICTACTOE, 2))
        for (c in cells) s = TicTacToeGame.resolve(s, s.turn, PlaceMark(c), rnd)!!.state
        return s
    }
    @Test fun validAndInvalidMoves() {
        val s = play(4)
        assertNull(TicTacToeGame.resolve(s, 1, PlaceMark(4), rnd)); assertNull(TicTacToeGame.resolve(s, 0, PlaceMark(0), rnd)); assertNull(TicTacToeGame.resolve(s, 1, PlaceMark(9), rnd))
    }
    @Test fun winAndDraw() {
        assertEquals(listOf(0), play(0, 3, 1, 4, 2).outcome!!.winners)
        assertTrue(play(0, 1, 2, 4, 3, 5, 7, 6, 8).outcome!!.isDraw)
        assertNull(TicTacToeGame.resolve(play(0, 3, 1, 4, 2), 1, PlaceMark(8), rnd))
    }
    @Test fun restartUsesChosenStarter() = assertEquals(1, TicTacToeGame.newGame(MatchSetup(GameType.TICTACTOE, 2, 1)).turn)

    /** Walks through every possible human reply. */
    @Test fun hardNeverLoses() = runBlocking {
        val ai = TicTacToeAi(Random(5)); var games = 0
        suspend fun walk(s: TicTacToeState, aiSeat: Int) {
            s.outcome?.let { games++; assertFalse("AI lost: ${s.cells}", it.winners == listOf(1 - aiSeat)); return }
            if (s.turn == aiSeat) walk(TicTacToeGame.resolve(s, aiSeat, ai.choose(s, aiSeat, Difficulty.HARD), rnd)!!.state, aiSeat)
            else for (c in 0..8) if (s.cells[c] < 0) walk(TicTacToeGame.resolve(s, s.turn, PlaceMark(c), rnd)!!.state, aiSeat)
        }
        for (seat in 0..1) for (start in 0..1) walk(TicTacToeState(turn = start), seat)
        assertTrue(games > 200)
    }
}

class LudoTest {
    private val rnd = Random(3)
    private fun state(vararg t: List<Int>, turn: Int = 0, dice: Int = 0, sixes: Int = 0) = LudoState(LudoRules.colors(t.size), t.toList(), turn, dice, sixes)
    private val yard = List(4) { -1 }

    @Test fun sixIsNeededToEnter() {
        val s = state(yard, yard)
        for (d in 1..5) assertEquals("no move passes the turn", 1, LudoGame.afterRoll(s, d).turn)
        val six = LudoGame.afterRoll(s, 6)
        assertEquals(listOf(0, 1, 2, 3), six.movable())
        val entered = LudoGame.resolve(six, 0, LudoAction.MoveToken(2), rnd)!!.state
        assertEquals(0, entered.tokens[0][2]); assertEquals("a six rolls again", 0, entered.turn); assertEquals(0, entered.dice)
    }
    @Test fun movesByDiceAndPassesTurn() {
        val s = LudoGame.afterMove(state(listOf(3, -1, -1, -1), yard, dice = 4), 0)
        assertEquals(7, s.tokens[0][0]); assertEquals(1, s.turn)
    }
    @Test fun captureSendsHomeAndGrantsTurn() {
        // Red at 24 + 4 = track 28; yellow (start 26) with progress 2 stands on track 28.
        val s = LudoGame.afterMove(state(listOf(24, -1, -1, -1), listOf(2, 5, -1, -1), dice = 4), 0)
        assertEquals(-1, s.tokens[1][0]); assertEquals(5, s.tokens[1][1]); assertEquals(0, s.turn)
    }
    @Test fun safeSquaresProtect() {
        // Track 34 is safe: red progress 34, yellow progress 8.
        val s = LudoGame.afterMove(state(listOf(30, -1, -1, -1), listOf(8, -1, -1, -1), dice = 4), 0)
        assertEquals(34, s.tokens[0][0]); assertEquals(8, s.tokens[1][0]); assertEquals(1, s.turn)
    }
    @Test fun blocksCannotBeLandedOn() {
        val s = state(listOf(24, 10, -1, -1), listOf(2, 2, -1, -1), dice = 4)
        assertEquals(listOf(1), s.movable()); assertTrue(s.canMove(0, 0, 5))
    }
    @Test fun exactRollHome() {
        val s = state(listOf(53, 40, -1, -1), yard, dice = 4)
        assertFalse(s.canMove(0, 0, 4)); assertTrue(s.canMove(0, 0, 3))
        val h = LudoGame.afterMove(state(listOf(53, 40, -1, -1), yard, dice = 3), 0)
        assertEquals(56, h.tokens[0][0]); assertEquals("reaching home rolls again", 0, h.turn)
    }
    @Test fun thirdSixIsVoid() { val s = LudoGame.afterRoll(state(listOf(3, -1, -1, -1), yard, sixes = 2), 6); assertEquals(1, s.turn); assertEquals(0, s.dice) }
    @Test fun winner() {
        val s = LudoGame.afterMove(state(listOf(56, 56, 56, 50), yard, dice = 6), 3)
        assertEquals(listOf(0), s.outcome!!.winners); assertEquals(-1, LudoGame.turnSeat(s))
    }
    @Test fun clientCannotChooseDiceOrMoveOutOfTurn() {
        val s = state(yard, yard)
        val rolls = (1..200).map { (LudoGame.resolve(s, 0, LudoAction.Roll(6), Random(it))!!.action as LudoAction.Roll).value }.toSet()
        assertEquals((1..6).toSet(), rolls)
        assertNull(LudoGame.resolve(s, 1, LudoAction.Roll(), rnd)); assertNull(LudoGame.resolve(s, 0, LudoAction.MoveToken(0), rnd))
        assertNull("no second roll", LudoGame.resolve(state(listOf(3, -1, -1, -1), yard, dice = 2), 0, LudoAction.Roll(), rnd))
    }
    @Test fun leaverIsSkipped() {
        val s = LudoGame.forfeit(state(yard, yard, yard, turn = 1), 1, "left")
        assertEquals(2, s.turn); assertNull(s.outcome); assertEquals(0, LudoGame.afterRoll(s, 1).turn)
        assertEquals(listOf(0), LudoGame.forfeit(s, 2, "left").outcome!!.winners)
    }
    private fun match(levels: List<Difficulty>, seed: Int): Int = runBlocking {
        val r = Random(seed); val ai = LudoAi(r)
        var s = LudoGame.newGame(MatchSetup(GameType.LUDO, levels.size, seed % levels.size)); var n = 0
        while (s.outcome == null) { val a = ai.choose(s, s.turn, levels[s.turn]); s = LudoGame.resolve(s, s.turn, a, r)?.state ?: error("illegal $a"); check(n++ < 5000) }
        s.outcome!!.winners[0]
    }
    @Test fun fourPlayerMatchesFinish() { repeat(10) { match(List(4) { Difficulty.HARD }, it) } }
    @Test fun harderLevelsWinMoreOften() {
        val hard = (0 until 300).count { match(listOf(Difficulty.HARD, Difficulty.EASY), it) == 0 }
        val medium = (0 until 300).count { match(listOf(Difficulty.HARD, Difficulty.MEDIUM), it) == 0 }
        println("ludo hard vs easy $hard/300, hard vs medium $medium/300")
        assertTrue("hard vs easy $hard/300", hard > 185); assertTrue("hard vs medium $medium/300", medium > 140)
    }
}
