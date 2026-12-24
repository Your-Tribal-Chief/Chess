package com.tribalchief.offlinearena

import android.graphics.Bitmap
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.content.Intent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import com.tribalchief.offlinearena.domain.*
import com.tribalchief.offlinearena.games.carrom.*
import com.tribalchief.offlinearena.games.chess.*
import com.tribalchief.offlinearena.games.ludo.*
import com.tribalchief.offlinearena.games.pool.*
import com.tribalchief.offlinearena.games.tictactoe.*
import com.tribalchief.offlinearena.navigation.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Starts the real app on a device, plays into every game and leaves screenshots behind. */
@RunWith(AndroidJUnit4::class)
class SmokeTest {
    private val ins = InstrumentationRegistry.getInstrumentation()
    private lateinit var activity: MainActivity
    private lateinit var c: ArenaController

    // ActivityScenario waits for an idle main thread, which a screen full of animation never
    // offers on a slow software renderer. Starting the activity directly avoids that.
    @Before fun open() {
        ins.targetContext.startActivity(Intent(ins.targetContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        val end = SystemClock.uptimeMillis() + 30_000; var a: MainActivity? = null
        while (a == null && SystemClock.uptimeMillis() < end) { SystemClock.sleep(200); ui { a = ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED).filterIsInstance<MainActivity>().firstOrNull() } }
        activity = a ?: error("The app did not start"); c = activity.model.controller; SystemClock.sleep(2000)
    }
    @After fun close() { ui { activity.finish() }; SystemClock.sleep(800) }

    private fun ui(f: () -> Unit) = ins.runOnMainSync(f)
    private fun shot(name: String) {
        val dir = File(ins.targetContext.getExternalFilesDir(null), "shots").apply { mkdirs() }
        ins.uiAutomation.takeScreenshot()?.let { b -> File(dir, "$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 90, it) } }
    }
    private fun until(what: String, ms: Long = 60_000, f: () -> Boolean) {
        val end = SystemClock.uptimeMillis() + ms; var ok = false
        while (!ok && SystemClock.uptimeMillis() < end) { ui { ok = f() }; if (!ok) SystemClock.sleep(100) }
        assertTrue(what, ok)
    }
    private fun tap(x: Float, y: Float) {
        val t = SystemClock.uptimeMillis()
        for (a in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) { val e = MotionEvent.obtain(t, SystemClock.uptimeMillis(), a, x, y, 0); e.source = InputDevice.SOURCE_TOUCHSCREEN; ins.uiAutomation.injectInputEvent(e, true); e.recycle(); SystemClock.sleep(60) }
    }
    private fun start(g: GameType, o: ComputerOptions) { ui { c.startComputer(g, o) }; SystemClock.sleep(1500) }
    @Suppress("UNCHECKED_CAST") private fun <S : Any, A : Any> session() = c.match!!.session as MatchSession<S, A>

    @Test fun menusOpen() {
        shot("01-home")
        for ((i, s) in listOf(Screen.Setup(GameType.CHESS), Screen.Pick(true), Screen.Settings, Screen.History, Screen.Rules(GameType.CARROM), Screen.Lobby(GameType.LUDO)).withIndex()) { ui { c.open(s) }; SystemClock.sleep(1100); shot("0${i + 2}-menu"); ui { assertTrue(c.back()) }; SystemClock.sleep(300) }
        ui { assertEquals(Screen.Home, c.current) }
        // A card can be reached by touch.
        val m = ins.targetContext.resources.displayMetrics
        tap(m.widthPixels * 0.3f, m.heightPixels * 0.2f); until("chess setup opens", 5000) { c.current is Screen.Setup }
    }

    @Test fun chessAgainstStockfish() {
        start(GameType.CHESS, ComputerOptions(Difficulty.HARD)); val s = session<ChessState, ChessAction>()
        for ((i, m) in listOf("e2e4", "g1f3").withIndex()) {
            ui { assertTrue(s.act(ChessAction.Move(m))) }
            until("Stockfish answers move ${i + 1}: ${s.view.value.notice}") { s.view.value.let { it.shown.moves.size == 2 * i + 2 && it.transition == null } }
        }
        shot("10-chess")
        ui { s.undo() }; ui { assertEquals(2, s.view.value.shown.moves.size) }
        ui { c.newGame() }; until("new game", 3000) { s.view.value.shown.moves.isEmpty() }
        ui { c.leaveMatch() }
    }

    @Test fun chessAsBlack() { start(GameType.CHESS, ComputerOptions(Difficulty.EASY, side = 1)); val s = session<ChessState, ChessAction>(); until("White opens: ${s.view.value.notice}") { s.view.value.shown.moves.size == 1 }; SystemClock.sleep(600); shot("11-chess-black"); ui { c.leaveMatch() } }

    @Test fun ludo() {
        start(GameType.LUDO, ComputerOptions(Difficulty.MEDIUM, 3)); val s = session<LudoState, LudoAction>(); var acted = 0
        val end = SystemClock.uptimeMillis() + 45_000
        while (SystemClock.uptimeMillis() < end) { ui { if (s.canAct()) { val st = s.view.value.shown; s.act(if (st.dice == 0) LudoAction.Roll() else LudoAction.MoveToken(st.movable().first())); acted++ } }; SystemClock.sleep(120) }
        shot("20-ludo"); assertTrue("human turns: $acted", acted >= 3); ui { c.leaveMatch() }
    }

    @Test fun pool() {
        start(GameType.POOL, ComputerOptions(Difficulty.HARD)); val s = session<PoolState, PoolShot>(); shot("30-pool")
        ui { assertTrue(s.act(PoolShot(0.0, -1.0, 1.0, cueX = 0.42, cueY = 1.5))) }; SystemClock.sleep(1500); shot("31-pool-break")
        var turns = 0
        repeat(3) { until("pool goes on", 90_000) { s.view.value.outcome != null || s.canAct() }; shot("32-pool-$it"); ui { if (s.canAct()) { val b = s.view.value.shown; if (s.act(PoolGame.fallbackAction(b, kotlin.random.Random(1)))) turns++ } } }
        assertTrue(turns > 0); SystemClock.sleep(800); ui { c.leaveMatch() }
    }

    @Test fun carrom() {
        start(GameType.CARROM, ComputerOptions(Difficulty.HARD)); val s = session<CarromState, CarromShot>(); shot("40-carrom")
        repeat(2) { until("carrom goes on", 90_000) { s.canAct() || s.view.value.outcome != null }; ui { if (s.canAct()) assertTrue(s.act(CarromGame.fallbackAction(s.view.value.shown, kotlin.random.Random(it)))) }; SystemClock.sleep(900); shot("41-carrom-$it") }
        until("carrom settles", 90_000) { s.canAct() || s.view.value.outcome != null }; shot("42-carrom"); ui { c.leaveMatch() }
    }

    @Test fun ticTacToe() {
        start(GameType.TICTACTOE, ComputerOptions(Difficulty.HARD)); val s = session<TicTacToeState, PlaceMark>()
        while (s.view.value.outcome == null) { until("turn", 10_000) { s.canAct() || s.view.value.outcome != null }; ui { if (s.canAct()) s.act(PlaceMark(s.view.value.shown.cells.indexOfFirst { it < 0 })) }; SystemClock.sleep(100) }
        SystemClock.sleep(1800); shot("50-result"); ui { assertFalse(s.view.value.outcome!!.winners == listOf(0)); c.leaveMatch() }
    }

    @Test fun bluetoothLobbyNeverCrashes() {
        ui { c.open(Screen.Lobby(GameType.CARROM)) }; SystemClock.sleep(1000); shot("60-lobby")
        ui { c.host(GameType.CARROM, 4) }; SystemClock.sleep(600); ui { c.closeLobby(); c.services.bluetooth.startScan(); c.join(com.tribalchief.offlinearena.core.ui.NearbyDevice("Nobody", "00:11:22:33:AA:BB", true)) }
        SystemClock.sleep(1500); ui { c.closeLobby(); c.lobbyError = null; c.back() }
    }
}
