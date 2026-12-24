package com.tribalchief.offlinearena.games.chess

import com.tribalchief.offlinearena.domain.Difficulty
import com.tribalchief.offlinearena.domain.GameAi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import java.io.BufferedWriter
import java.io.File
import java.io.IOException
import kotlin.concurrent.thread

/** Search configuration of one difficulty level. */
data class EngineProfile(
    val moveTimeMs: Int,
    /** UCI_Elo target, or null for full strength. */
    val elo: Int?,
    val depth: Int? = null,
)

/**
 * Talks UCI with the official Stockfish engine running in its own process.
 *
 * On Android the engine is shipped as an executable inside the native library directory, which is
 * the only place an app may execute files from since Android 10.
 */
class StockfishEngine(
    private val command: List<String>,
    private val threads: Int,
    private val hashMb: Int = 32,
    /** Supplies the NNUE network; called on a background thread before the first search. */
    private val network: () -> File?,
) {
    private var process: Process? = null
    private var writer: BufferedWriter? = null
    private var lines = Channel<String>(Channel.UNLIMITED)
    private val mutex = Mutex()
    var name: String = ""; private set

    private fun send(line: String) {
        val w = writer ?: throw IOException("Stockfish is not running")
        w.write(line); w.write("\n"); w.flush()
    }

    private suspend fun waitFor(timeoutMs: Long, match: (String) -> Boolean): String = withTimeout(timeoutMs) {
        while (true) { val l = lines.receive(); if (match(l)) return@withTimeout l }
        @Suppress("UNREACHABLE_CODE") ""
    }

    private suspend fun ensureStarted() {
        if (process != null && runCatching { process!!.exitValue() }.isFailure) return
        shutdown()
        val net = network()
        val p = ProcessBuilder(command).redirectErrorStream(true).start()
        process = p
        writer = p.outputStream.bufferedWriter()
        val channel = Channel<String>(Channel.UNLIMITED)
        lines = channel
        thread(isDaemon = true, name = "stockfish-out") {
            try { p.inputStream.bufferedReader().forEachLine { channel.trySend(it) } } catch (_: IOException) { }
            channel.close(IOException("Stockfish stopped"))
        }
        send("uci")
        waitFor(15_000) { if (it.startsWith("id name ")) name = it.removePrefix("id name "); it == "uciok" }
        send("setoption name Threads value $threads")
        send("setoption name Hash value $hashMb")
        if (net != null) send("setoption name EvalFile value ${net.absolutePath}")
        send("isready")
        waitFor(20_000) { it == "readyok" }
    }

    /** Best move for the position after [moves] from the initial position. */
    suspend fun bestMove(moves: List<String>, profile: EngineProfile, fen: String? = null): String = withContext(Dispatchers.IO) {
        mutex.withLock {
            ensureStarted()
            var searching = false
            try {
                send("setoption name UCI_LimitStrength value ${profile.elo != null}")
                if (profile.elo != null) send("setoption name UCI_Elo value ${profile.elo}")
                if (moves.size <= 1) send("ucinewgame")
                send("isready")
                waitFor(10_000) { it == "readyok" }
                val start = if (fen == null) "startpos" else "fen $fen"
                send("position $start" + if (moves.isEmpty()) "" else " moves " + moves.joinToString(" "))
                send("go movetime ${profile.moveTimeMs}" + (profile.depth?.let { " depth $it" } ?: ""))
                searching = true
                val answer = waitFor(profile.moveTimeMs + 15_000L) { it.startsWith("bestmove") }
                searching = false
                answer.split(' ').getOrNull(1) ?: throw IOException("Unexpected engine answer: $answer")
            } catch (e: TimeoutCancellationException) {
                shutdown()
                throw IOException("Stockfish did not answer in time", e)
            } catch (e: CancellationException) {
                // A new game or undo: stop the running search and swallow its answer.
                if (searching) withContext(NonCancellable) {
                    val ok = withTimeoutOrNull(3_000) { send("stop"); waitFor(3_000) { it.startsWith("bestmove") } }
                    if (ok == null) shutdown()
                }
                throw e
            } catch (e: Exception) {
                shutdown()
                throw IOException("Stockfish stopped responding", e)
            }
        }
    }

    fun shutdown() {
        val p = process ?: return
        process = null
        thread(isDaemon = true) {
            runCatching { writer?.apply { write("stop\nquit\n"); flush() } }
            runCatching { Thread.sleep(150) }
            p.destroy()
        }
    }
}

class StockfishAi(private val engine: StockfishEngine) : GameAi<ChessState, ChessAction> {
    override suspend fun choose(state: ChessState, seat: Int, difficulty: Difficulty): ChessAction {
        val profile = profileFor(difficulty)
        val moves = state.moves.map { it.uci }
        var answer = runCatchingEngine { engine.bestMove(moves, profile) }
        if (answer == null) answer = engine.bestMove(moves, profile) // engine restarted once
        val move = ChessMove.parse(answer)
        if (move == null || !state.position.isLegal(move)) throw IllegalStateException("Stockfish answered with an illegal move: $answer")
        return ChessAction.Move(move.uci)
    }

    private inline fun runCatchingEngine(block: () -> String): String? = try { block() } catch (e: IOException) { null }

    override fun release() = engine.shutdown()

    companion object {
        /**
         * Easy and Medium use Stockfish's own strength limiter. Hard removes every limit: full
         * strength NNUE evaluation with a longer search and no artificial mistakes.
         */
        fun profileFor(d: Difficulty) = when (d) {
            Difficulty.EASY -> EngineProfile(moveTimeMs = 120, elo = 1320, depth = 5)
            Difficulty.MEDIUM -> EngineProfile(moveTimeMs = 500, elo = 1900)
            Difficulty.HARD -> EngineProfile(moveTimeMs = 2500, elo = null)
        }
    }
}
