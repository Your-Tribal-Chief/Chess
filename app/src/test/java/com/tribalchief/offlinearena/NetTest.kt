@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package com.tribalchief.offlinearena

import com.tribalchief.offlinearena.core.net.*
import com.tribalchief.offlinearena.domain.*
import com.tribalchief.offlinearena.games.carrom.*
import com.tribalchief.offlinearena.games.chess.*
import com.tribalchief.offlinearena.games.ludo.*
import com.tribalchief.offlinearena.games.pool.*
import com.tribalchief.offlinearena.games.tictactoe.*
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.test.*
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

/** Two ends of an in-memory connection. */
private class TestWire(override val peer: String, val inbox: Channel<String>, val outbox: Channel<String>) : Wire {
    override suspend fun readLine() = inbox.receiveCatching().getOrNull()
    override suspend fun writeLine(line: String) = outbox.trySend(line).isSuccess
    override fun close() { inbox.close(); outbox.close() }
}
private fun wirePair(): Pair<TestWire, TestWire> { val a = Channel<String>(Channel.UNLIMITED); val b = Channel<String>(Channel.UNLIMITED); return TestWire("host", a, b) to TestWire("client", b, a) }

class ProtocolTest {
    private val msg = NetMessage(game = GameType.CHESS, session = "s", sender = 1, type = MessageType.MOVE, seq = 4, payload = JsonPrimitive("x\ny"))
    @Test fun roundTripIsOneLine() { val line = Codec.encode(msg); assertFalse('\n' in line); assertEquals(Decoded.Ok(msg), Codec.decode(line)) }
    @Test fun rejectsBadInput() {
        for (l in listOf("", "hello", "{}", "[1]", "{\"v\":1}", Codec.encode(msg).replace("MOVE", "HACK"), Codec.encode(msg.copy(v = 9)), Codec.encode(msg.copy(seq = 0)), Codec.encode(msg.copy(sender = 7)), "x".repeat(MAX_LINE + 1)))
            assertTrue(l.take(40), Codec.decode(l) is Decoded.Bad)
    }
    @Test fun sequence() { val g = SequenceGate(); assertEquals(listOf("ACCEPT", "ACCEPT", "DUPLICATE", "DUPLICATE", "GAP", "DUPLICATE", "ACCEPT"), listOf<Long>(1, 2, 2, 1, 5, 4, 6).map { g.check(it).name }) }
    @Test fun everyStateSurvivesJson() {
        fun <S : Any, A : Any> check(d: GameDefinition<S, A>, players: Int) { val s = d.newGame(MatchSetup(d.type, players)); assertEquals(s, ArenaJson.decodeFromString(d.stateSerializer, ArenaJson.encodeToString(d.stateSerializer, s))) }
        check(ChessGame, 2); check(LudoGame, 4); check(CarromGame, 4); check(PoolGame, 2); check(TicTacToeGame, 2)
    }
}

class MultiplayerTest {
    /** One phone: network client plus match session, finishing every animation at once. */
    private class Phone<S : Any, A : Any>(val scope: CoroutineScope, val def: GameDefinition<S, A>, val net: NetClient) {
        var session: MatchSession<S, A>? = null
        val seat get() = (net.phase.value as ClientPhase.Playing).seat
        fun begin() {
            val p = net.phase.value as ClientPhase.Playing
            session = session(scope, def, net, p.start.names.mapIndexed { i, n -> Seat(n, if (i == p.seat) SeatKind.LOCAL else SeatKind.REMOTE) }, ArenaJson.decodeFromJsonElement(def.stateSerializer, p.start.state))
        }
    }
    private class Table<S : Any, A : Any>(val scope: TestScope, val def: GameDefinition<S, A>, val players: Int) {
        val job = SupervisorJob()
        val bg = CoroutineScope(scope.coroutineContext + job)
        val host = NetHost(def.type, players, "Host", bg, { scope.testScheduler.currentTime }, 20_000, Random(1))
        val wires = ArrayList<Pair<TestWire, TestWire>>()
        val phones = (1 until players).map { i -> Phone(bg, def, NetClient("P$i", bg, { scope.testScheduler.currentTime }) { val (a, b) = wirePair(); wires.add(a to b); host.accept(b); a }) }
        lateinit var hostSession: MatchSession<S, A>
        fun start() {
            phones.forEach { it.net.open(); scope.advanceTimeBy(50) }
            assertFalse(host.canStart()); phones.forEach { it.net.setReady(true) }; scope.advanceTimeBy(50)
            val s = def.newGame(MatchSetup(def.type, players))
            assertTrue(host.start(ArenaJson.encodeToJsonElement(def.stateSerializer, s)))
            hostSession = session(bg, def, host, host.lobby.value.slots.map { Seat(it.name!!, if (it.seat == 0) SeatKind.LOCAL else SeatKind.REMOTE) }, s)
            scope.advanceTimeBy(50); phones.forEach { it.begin() }; scope.advanceTimeBy(50)
        }
        fun session(seat: Int) = if (seat == 0) hostSession else phones[seat - 1].session!!
        fun play(a: A): Boolean { val seat = def.turnSeat(hostSession.view.value.shown); return session(seat).act(a).also { scope.advanceTimeBy(50) } }
        fun assertSame() { val s = hostSession.view.value.shown; phones.forEach { assertEquals(s, it.session!!.view.value.shown) } }
        fun end() { job.cancel() }
    }
    companion object {
        private fun <S : Any, A : Any> session(scope: CoroutineScope, def: GameDefinition<S, A>, net: MatchNet, seats: List<Seat>, s: S): MatchSession<S, A> {
            val m = MatchSession(def, MatchSetup(def.type, seats.size), seats, null, Difficulty.HARD, net, scope, Random(7), s)
            scope.launch { m.view.collect { v -> v.transition?.let { t -> delay(5); m.finishTransition(t.id) } } }
            return m
        }
    }

    @Test fun seatsAndLobby() = runTest {
        val t = Table(this, LudoGame, 4); t.start()
        assertEquals(listOf(1, 2, 3), t.phones.map { it.seat }); assertEquals(listOf("Host", "P1", "P2", "P3"), t.host.lobby.value.slots.map { it.name })
        val extra = NetClient("late", t.bg, { testScheduler.currentTime }) { val (a, b) = wirePair(); t.host.accept(b); a }
        extra.open(); advanceTimeBy(100); assertEquals("The match has already started", (extra.phase.value as ClientPhase.Ended).reason)
        t.end()
    }
    @Test fun chessStaysInSyncAndHostValidates() = runTest {
        val t = Table(this, ChessGame, 2); t.start()
        for (m in listOf("e2e4", "e7e5", "g1f3", "b8c6")) assertTrue(t.play(ChessAction.Move(m)))
        t.assertSame(); val before = t.hostSession.view.value.shown
        // White to move: the client is not allowed to act for either colour.
        val c = t.phones[0]; assertFalse(c.session!!.canAct())
        c.net.sendAction("MOVE", ArenaJson.encodeToJsonElement(ChessAction.serializer(), ChessAction.Move("f1c4")), 4); advanceTimeBy(50)
        c.net.sendAction("MOVE", JsonPrimitive("garbage"), 4); advanceTimeBy(50)
        assertEquals(before, t.hostSession.view.value.shown); t.assertSame(); assertNotNull(c.session!!.view.value.notice)
        assertTrue(t.play(ChessAction.Move("f1b5"))); assertTrue(c.session!!.act(ChessAction.Move("a7a5e"))); advanceTimeBy(50)
        assertFalse("unlocked after rejection", c.session!!.view.value.awaitingHost); assertTrue(t.play(ChessAction.Move("a7a6"))); t.assertSame()
        assertTrue(c.session!!.act(ChessAction.Resign, 1)); advanceTimeBy(50); assertEquals(listOf(0), t.hostSession.view.value.outcome!!.winners); t.assertSame()
        c.session!!.newGame(); advanceTimeBy(50); assertEquals(0, t.hostSession.view.value.shown.moves.size); t.assertSame()
        assertTrue(t.play(ChessAction.Move("d2d4"))); t.assertSame(); t.end()
    }
    @Test fun wholeLudoMatchWithFourPhones() = runTest {
        val t = Table(this, LudoGame, 4); t.start(); val ai = LudoAi(Random(2)); var n = 0
        while (t.hostSession.view.value.outcome == null && n++ < 4000) { val s = t.hostSession.view.value.shown; assertTrue(t.play(ai.choose(s, s.turn, Difficulty.MEDIUM))); if (n % 20 == 0) t.assertSame() }
        assertNotNull(t.hostSession.view.value.outcome); t.assertSame(); t.end()
    }
    @Test fun poolAndCarromSyncPositions() = runTest {
        val p = Table(this, PoolGame, 2); p.start(); val pa = PoolAi(Random(1))
        repeat(8) { val s = p.hostSession.view.value.shown; if (s.outcome == null) { assertTrue(p.play(pa.choose(s, s.turn, Difficulty.EASY))); p.assertSame() } }; p.end()
        val c = Table(this, CarromGame, 4); c.start(); val ca = CarromAi(Random(1))
        repeat(12) { val s = c.hostSession.view.value.shown; if (s.outcome == null) { assertTrue(c.play(ca.choose(s, s.turn, Difficulty.EASY))); c.assertSame() } }; c.end()
    }
    @Test fun clientReconnectsAndCatchesUp() = runTest {
        val t = Table(this, TicTacToeGame, 2); t.start(); t.play(PlaceMark(0)); val c = t.phones[0]
        t.wires.last().first.close(); advanceTimeBy(20)
        assertTrue(c.session!!.view.value.connectionLost); assertFalse(t.hostSession.view.value.seats[1].connected); assertFalse(c.session!!.act(PlaceMark(4)))
        advanceTimeBy(2_000); assertFalse(c.session!!.view.value.connectionLost); assertTrue(t.hostSession.view.value.seats[1].connected)
        assertTrue(t.play(PlaceMark(4))); t.assertSame(); t.end()
    }
    @Test fun leavingForfeits() = runTest {
        val t = Table(this, TicTacToeGame, 2); t.start(); t.phones[0].session!!.close(); advanceTimeBy(500)
        assertEquals(listOf(0), t.hostSession.view.value.outcome!!.winners); t.end()
        val u = Table(this, LudoGame, 3); u.start(); u.phones[0].session!!.close(); advanceTimeBy(500)
        assertNull("two players go on", u.hostSession.view.value.outcome); u.hostSession.close(); advanceTimeBy(500)
        assertTrue(u.phones[1].session!!.view.value.connectionLost); u.end()
    }
    @Test fun silentPeerIsDropped() = runTest {
        val job = SupervisorJob(); val bg = CoroutineScope(coroutineContext + job)
        val h = NetHost(GameType.CHESS, 2, "H", bg, { testScheduler.currentTime }); val (a, b) = wirePair(); h.accept(b)
        a.writeLine(Codec.encode(NetMessage(game = null, session = "", sender = -1, type = MessageType.HELLO, seq = 1, payload = ArenaJson.encodeToJsonElement(HelloPayload("Mute")))))
        advanceTimeBy(100); assertEquals(2, h.lobby.value.connectedCount); advanceTimeBy(30_000); assertEquals(1, h.lobby.value.connectedCount); job.cancel()
    }
}

class LocalSessionTest {
    @Test fun computerRepliesAndUndoRestores() = runTest {
        val job = SupervisorJob(); val bg = CoroutineScope(coroutineContext + job); var done: GameOutcome? = null
        val s = MatchSession(TicTacToeGame, MatchSetup(GameType.TICTACTOE, 2), listOf(Seat("Me", SeatKind.LOCAL), Seat("CPU", SeatKind.AI)), TicTacToeAi(Random(1)), Difficulty.HARD, null, bg, aiDispatcher = StandardTestDispatcher(testScheduler)) { done = it }
        bg.launch { s.view.collect { v -> v.transition?.let { t -> delay(5); s.finishTransition(t.id) } } }
        advanceTimeBy(10); assertTrue(s.act(PlaceMark(0))); assertFalse("locked while animating", s.act(PlaceMark(1))); advanceTimeBy(2_000)
        assertEquals(2, s.view.value.shown.cells.count { it >= 0 }); assertTrue(s.view.value.canUndo); s.undo(); assertEquals(0, s.view.value.shown.cells.count { it >= 0 })
        while (s.view.value.outcome == null) { s.act(PlaceMark(s.view.value.shown.cells.indexOfFirst { it < 0 })); advanceTimeBy(2_000) }
        assertEquals(s.view.value.outcome, done); job.cancel()
    }
}
