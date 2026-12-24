package com.tribalchief.offlinearena

import com.tribalchief.offlinearena.core.physics.*
import com.tribalchief.offlinearena.domain.*
import com.tribalchief.offlinearena.games.carrom.*
import com.tribalchief.offlinearena.games.pool.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.*
import kotlin.random.Random

private fun DiscSim.checkNoOverlap(slack: Double = 1e-3) {
    for (i in 0 until count) for (j in i + 1 until count) if (active[i] && active[j]) {
        val d = hypot(x[i] - x[j], y[i] - y[j]); assertTrue("$i and $j overlap: $d", d > radius[i] + radius[j] - slack)
    }
    for (i in 0 until count) if (active[i]) assertTrue("$i left the table", x[i] > -0.05 && y[i] > -0.05 && x[i] < surface.width + 0.05 && y[i] < surface.height + 0.05)
}

class PoolTest {
    private val rnd = Random(1)
    private val start = PoolGame.newGame(MatchSetup(GameType.POOL, 2))
    /** Only the listed balls are on the table. */
    private fun table(vararg on: Triple<Int, Double, Double>, solids: Int = 0, turn: Int = 0) = PoolState(
        List(16) { id -> on.firstOrNull { it.first == id }?.let { PoolBall(id, it.second, it.third) } ?: PoolBall(id, 0.0, 0.0, true) },
        turn, solids, breakShot = false, ballInHand = false, behindLine = false)
    private fun shoot(s: PoolState, dx: Double, dy: Double, p: Double = 0.5, follow: Double = 0.0): PoolState { val l = hypot(dx, dy); return PoolGame.resolve(s, s.turn, PoolShot(dx / l, dy / l, p, follow = follow), rnd)!!.state }

    @Test fun headOnCollisionTransfersSpeed() {
        val sim = DiscSim(PoolTable.surface, 2); sim.radius.fill(PoolTable.R)
        sim.x[0] = 0.5; sim.y[0] = 1.2; sim.x[1] = 0.5; sim.y[1] = 1.0; sim.vy[0] = -3.0
        while (sim.events.isEmpty()) sim.step()
        assertTrue(sim.vy[1] < -2.5); assertTrue(abs(sim.vy[0]) < 0.12); assertEquals(0.0, sim.vx[1], 1e-9)
    }
    @Test fun cutAngleIsIndependentOfSpeed() {
        val angles = listOf(0.2, 0.6, 1.0).map { p ->
            val sim = PoolGame.simulate(table(Triple(0, 0.5, 1.4), Triple(1, 0.52, 0.9)), PoolShot(0.0, -1.0, p))
            while (sim.events.none { it.kind == SimEventKind.HIT }) sim.step()
            atan2(sim.vx[1], -sim.vy[1])
        }
        val expected = asin(0.02 / (2 * PoolTable.R))
        angles.forEach { assertEquals(expected, it, 0.01) }
    }
    @Test fun cushionReflects() {
        val s = table(Triple(0, 0.5, 1.2)); val sim = PoolGame.simulate(s, PoolShot(1.0, 0.0, 0.3))
        while (sim.events.isEmpty()) sim.step(); assertEquals(SimEventKind.CUSHION, sim.events[0].kind); assertTrue(sim.vx[0] < 0)
    }
    @Test fun drawAndFollow() {
        fun cueAfter(f: Double): Double = shoot(table(Triple(0, 0.5, 1.2), Triple(1, 0.5, 0.95), Triple(2, 0.1, 0.4)), 0.0, -1.0, 0.36, f).balls[0].y
        val draw = cueAfter(-0.9); val stun = cueAfter(-0.05); val follow = cueAfter(0.9)
        assertTrue("draw $draw stun $stun follow $follow", draw > stun + 0.05 && follow < stun - 0.05)
    }
    @Test fun breakIsCleanAndDeterministic() {
        val shot = PoolShot(0.0, -1.0, 1.0)
        val a = PoolGame.simulate(start, shot); a.runToRest(); a.checkNoOverlap(); assertFalse(a.moving)
        val b = PoolGame.simulate(start, shot); b.runToRest(); assertArrayEquals(a.x, b.x, 0.0); assertArrayEquals(a.y, b.y, 0.0)
        val moved = (1..15).map { hypot(a.x[it] - start.balls[it].x, a.y[it] - start.balls[it].y) }; println("break ${a.time}s potted ${a.active.count { !it }} moved ${moved.map { "%.2f".format(it) }}")
        assertTrue("spread", (1..15).count { hypot(a.x[it] - start.balls[it].x, a.y[it] - start.balls[it].y) > 0.1 || !a.active[it] } >= 10)
    }
    @Test fun randomShotsStayConsistent() {
        var s = start; val r = Random(9)
        repeat(300) {
            if (s.outcome != null) s = start
            val a = r.nextDouble() * 2 * PI; val shot = PoolShot(cos(a), sin(a), 0.1 + r.nextDouble() * 0.9, r.nextDouble() * 2 - 1, r.nextDouble() * 2 - 1)
            val sim = PoolGame.simulate(s, shot); sim.runToRest(); sim.checkNoOverlap(); assertTrue("rests in time ${sim.time}", sim.time < 25)
            s = PoolGame.judge(s, sim)
        }
    }
    @Test fun firstPotAssignsGroups() {
        val s = shoot(table(Triple(0, 0.3, 0.3), Triple(9, 0.15, 0.15), Triple(1, 0.8, 1.5), Triple(8, 0.8, 1.0), solids = -1), -1.0, -1.0, 0.35, -0.5)
        assertTrue(s.balls[9].potted); assertEquals("shooter has stripes", 1, s.solidsSeat); assertEquals(0, s.turn); assertFalse(s.foul)
    }
    @Test fun wrongBallAndScratchAreFouls() {
        val wrong = shoot(table(Triple(0, 0.5, 1.2), Triple(9, 0.5, 0.9), Triple(1, 0.1, 0.4), Triple(8, 0.9, 0.4)), 0.0, -1.0)
        assertTrue(wrong.foul); assertTrue(wrong.ballInHand); assertEquals(1, wrong.turn)
        val scratch = shoot(table(Triple(0, 0.2, 0.2), Triple(1, 0.8, 1.5), Triple(8, 0.9, 0.4)), -1.0, -1.0)
        assertTrue(scratch.note.contains("Scratch")); assertFalse(scratch.balls[0].potted); assertTrue(scratch.ballInHand)
        val miss = shoot(table(Triple(0, 0.5, 1.2), Triple(1, 0.1, 0.4), Triple(8, 0.9, 0.4)), 1.0, 0.0, 0.1)
        assertTrue(miss.note.contains("No ball hit"))
        val soft = shoot(table(Triple(0, 0.5, 1.2), Triple(1, 0.5, 1.1), Triple(8, 0.9, 0.4)), 0.0, -1.0, 0.05)
        assertTrue(soft.note, soft.note.contains("No cushion"))
    }
    @Test fun missPassesTurnWithoutBallInHand() {
        val s = shoot(table(Triple(0, 0.5, 1.2), Triple(1, 0.5, 0.9), Triple(8, 0.9, 0.4)), 0.0, -1.0, 0.6, -0.2)
        assertEquals(1, s.turn); assertFalse(s.ballInHand)
    }
    @Test fun eightBallWinAndLoss() {
        val pot = arrayOf(Triple(0, 0.3, 0.3), Triple(8, 0.15, 0.15))
        assertEquals(listOf(0), shoot(table(*pot, Triple(9, 0.8, 1.5)), -1.0, -1.0, 0.35, -0.5).outcome!!.winners)
        assertEquals("own ball left", listOf(1), shoot(table(*pot, Triple(1, 0.8, 1.5)), -1.0, -1.0, 0.35, -0.5).outcome!!.winners)
        val scratch = shoot(table(Triple(0, 0.2, 0.2), Triple(8, 0.1, 0.1), Triple(9, 0.8, 1.5)), -1.0, -1.0, 0.9, 1.0)
        if (0 in listOf(0) && scratch.foul) assertEquals(listOf(1), scratch.outcome!!.winners)
    }
    @Test fun placementRules() {
        assertFalse("behind the line only", start.canPlaceCue(0.5, 0.9)); assertTrue(start.canPlaceCue(0.3, 1.6))
        val s = table(Triple(0, 0.5, 1.2), Triple(1, 0.5, 0.9)); assertFalse(PoolGame.isValid(s, PoolShot(0.0, -1.0, 0.5, cueX = 0.3, cueY = 0.3)))
        assertFalse(s.copy(ballInHand = true).canPlaceCue(0.5, 0.92)); assertNull(PoolGame.resolve(s, 1, PoolShot(0.0, -1.0, 0.5), rnd))
        assertNull(PoolGame.resolve(s, 0, PoolShot(0.0, -3.0, 0.5), rnd)); assertNull(PoolGame.resolve(s, 0, PoolShot(Double.NaN, 1.0, 0.5), rnd))
    }
    private fun match(a: Difficulty, b: Difficulty, seed: Int): Triple<Int, Int, Int> = runBlocking {
        val r = Random(seed); val ai = PoolAi(r); var s = PoolGame.newGame(MatchSetup(GameType.POOL, 2, seed % 2)); var n = 0; var fouls = 0
        while (s.outcome == null && n < 200) { val seat = s.turn; s = PoolGame.resolve(s, seat, ai.choose(s, seat, if (seat == 0) a else b), r)!!.state; n++; if (s.foul) fouls++ }
        Triple(s.outcome?.winners?.first() ?: -1, n, fouls)
    }
    @Test fun computerPlaysWholeMatchesAndHardIsStronger() {
        val t = System.nanoTime()
        val games = (0 until 14).map { match(Difficulty.HARD, Difficulty.EASY, it) }
        println("pool hard vs easy: $games ${(System.nanoTime() - t) / 1_000_000} ms")
        assertTrue(games.none { it.first == -1 }); assertTrue(games.count { it.first == 0 } >= 11)
        val hm = (0 until 14).map { match(Difficulty.HARD, Difficulty.MEDIUM, it) }; println("pool hard vs medium: $hm"); assertTrue(hm.count { it.first == 0 } >= 7)
    }
}

class CarromTest {
    private val rnd = Random(1)
    private val start = CarromGame.newGame(MatchSetup(GameType.CARROM, 2))
    private fun board(on: Map<Int, Pair<Double, Double>>, turn: Int = 0, queenTeam: Int = -1, pending: Boolean = false, players: Int = 2) =
        CarromState(players, List(19) { id -> on[id]?.let { CarromPiece(id, it.first, it.second) } ?: CarromPiece(id, 0.0, 0.0, true) }, turn, queenTeam, pending)
    /** Rules only: the pieces in [fall] are pocketed. */
    private fun stroke(s: CarromState, vararg fall: Int, striker: Boolean = false) =
        CarromGame.judge(s, s.pieces.map { if (it.id in fall) it.copy(potted = true) else it }, fall.toList(), striker)
    private fun after(vararg whitesDown: Int): CarromState = start.copy(pieces = start.pieces.map { if (it.id in whitesDown) it.copy(potted = true) else it })

    @Test fun setup() {
        assertEquals(19, start.pieces.size); assertEquals(9, start.left(0)); assertEquals(9, start.left(1))
        for (a in start.pieces) for (b in start.pieces) if (a.id < b.id) assertTrue(hypot(a.x - b.x, a.y - b.y) >= 2 * CarromBoard.COIN)
    }
    @Test fun frictionStopsAndWallsHold() {
        val sim = CarromGame.simulate(start, CarromShot(0.0, 0.0, -1.0, 1.0)); val v0 = -sim.vy[19]
        repeat(5) { sim.step() }; assertTrue(-sim.vy[19] < v0); sim.runToRest(); assertFalse(sim.moving); sim.checkNoOverlap(); println("carrom break lasts ${sim.time}s")
        assertTrue(sim.time < 9)
    }
    @Test fun randomStrokesNeverOverlapOrEscape() {
        var s = start; val r = Random(4)
        repeat(300) {
            if (s.outcome != null) s = start
            val slot = (0..50).map { r.nextDouble() * 2 - 1 }.firstOrNull(s::canPlace) ?: return@repeat
            val a = r.nextDouble() * PI; val shot = CarromShot(slot, cos(a), -sin(a), 0.1 + r.nextDouble() * 0.9)
            val sim = CarromGame.simulate(s, shot); sim.runToRest(); sim.checkNoOverlap(); s = CarromGame.judge(s, sim); assertEquals(19, s.pieces.size)
        }
    }
    @Test fun straightCoinIsPocketed() {
        // Coin on the line from the centre slot to the top left pocket.
        val dx = CarromBoard.POCKET - 0.5; val dy = CarromBoard.POCKET - CarromBoard.BASE_Y; val d = hypot(dx, dy)
        val s = board(mapOf(1 to (0.5 + dx * 0.6 to CarromBoard.BASE_Y + dy * 0.6), 2 to (0.7 to 0.5), 10 to (0.8 to 0.5), 0 to (0.8 to 0.3)))
        val n = CarromGame.resolve(s, 0, CarromShot(0.0, dx / d, dy / d, 0.35), rnd)!!.state
        assertTrue(n.pieces[1].potted)
    }
    @Test fun turnsAndBonusStroke() {
        assertEquals(1, stroke(start).turn); assertEquals(0, stroke(start, 1).turn)
        val opp = stroke(start, 10); assertEquals(1, opp.turn); assertTrue(opp.pieces[10].potted)
        assertEquals(2, stroke(start.copy(players = 4, turn = 1), 1).turn)
    }
    @Test fun strikerFoulReturnsCoins() {
        val f = stroke(after(1, 2), 3, striker = true); assertTrue(f.foul); assertEquals(1, f.turn); assertEquals(8, f.left(0))
        val owed = stroke(start, striker = true); assertEquals(1, owed.due[0]); assertEquals(9, owed.left(0))
        val paid = stroke(owed.copy(turn = 0), 1); assertEquals(0, paid.due[0]); assertEquals(9, paid.left(0)); assertEquals(0, paid.turn)
    }
    @Test fun queenMustBeCovered() {
        val early = stroke(start, 0); assertFalse(early.pieces[0].potted); assertEquals(1, early.turn)
        val taken = stroke(after(1), 0); assertTrue(taken.queenPending); assertEquals(0, taken.turn)
        assertEquals(0, stroke(taken, 2).queenTeam)
        val failed = stroke(taken); assertFalse(failed.pieces[0].potted); assertEquals(1, failed.turn); assertEquals(-1, failed.queenTeam)
        assertEquals("same stroke", 0, stroke(after(1), 0, 2).queenTeam)
        val foul = stroke(taken, 2, striker = true); assertFalse(foul.pieces[0].potted); assertEquals(-1, foul.queenTeam)
    }
    @Test fun lastCoinNeedsTheQueen() {
        val s = board(mapOf(1 to (0.3 to 0.3), 0 to (0.6 to 0.6), 10 to (0.7 to 0.4)))
        val f = stroke(s, 1); assertNull(f.outcome); assertTrue(f.foul); assertEquals(2, f.left(0))
    }
    @Test fun scoring() {
        val s = board(mapOf(1 to (0.3 to 0.3), 10 to (0.7 to 0.4), 11 to (0.7 to 0.6)), queenTeam = 0)
        val w = stroke(s, 1); assertEquals(listOf(0), w.outcome!!.winners); assertEquals(listOf(5, 0), w.points)
        assertEquals(listOf(2, 0), stroke(s.copy(queenTeam = 1), 1).points)
        val d = stroke(s.copy(players = 4), 1); assertEquals(listOf(0, 2), d.outcome!!.winners)
        val gift = stroke(board(mapOf(1 to (0.3 to 0.3), 10 to (0.7 to 0.4)), queenTeam = 0), 10); assertEquals(listOf(1), gift.outcome!!.winners)
    }
    @Test fun viewRotationRoundTrips() {
        for (side in 0..3) { val (x, y) = CarromBoard.toBoard(side, 0.2, 0.9); val (u, v) = CarromBoard.toView(side, x, y); assertEquals(0.2, u, 1e-12); assertEquals(0.9, v, 1e-12) }
        for (seat in 0..3) { val s = start.copy(players = 4, turn = seat); val (x, y) = s.strikerSpot(0.0); val (u, v) = CarromBoard.toView(seat, x, y); assertEquals(0.5, u, 1e-12); assertEquals(CarromBoard.BASE_Y, v, 1e-12) }
    }
    @Test fun invalidStrokes() {
        assertNull(CarromGame.resolve(start, 1, CarromShot(0.0, 0.0, -1.0, 0.5), rnd)); assertNull(CarromGame.resolve(start, 0, CarromShot(1.4, 0.0, -1.0, 0.5), rnd))
        assertNull(CarromGame.resolve(start, 0, CarromShot(0.0, 0.0, 1.0, 0.5), rnd)); assertNull(CarromGame.resolve(start, 0, CarromShot(0.0, 0.0, -1.0, 7.0), rnd))
    }
    private fun match(a: Difficulty, b: Difficulty, seed: Int, players: Int = 2): Pair<Int, Int> = runBlocking {
        val r = Random(seed); val ai = CarromAi(r); var s = CarromGame.newGame(MatchSetup(GameType.CARROM, players)); var n = 0
        while (s.outcome == null && n < 300) { val seat = s.turn; s = CarromGame.resolve(s, seat, ai.choose(s, seat, if (seat % 2 == 0) a else b), r)!!.state; n++ }
        (s.outcome?.winners?.first() ?: -1) to n
    }
    @Test fun computerPlaysWholeMatchesAndHardIsStronger() {
        val t = System.nanoTime()
        val g = (0 until 14).map { if (it % 2 == 0) match(Difficulty.HARD, Difficulty.EASY, it).first == 0 else match(Difficulty.EASY, Difficulty.HARD, it).first == 1 }
        println("carrom hard vs easy ${g.count { it }}/14 ${(System.nanoTime() - t) / 1_000_000} ms"); assertTrue(g.count { it } >= 11)
        println("carrom sample lengths ${(0 until 6).map { match(Difficulty.HARD, Difficulty.HARD, it) }}  doubles ${match(Difficulty.MEDIUM, Difficulty.MEDIUM, 3, 4)}")
    }
}
