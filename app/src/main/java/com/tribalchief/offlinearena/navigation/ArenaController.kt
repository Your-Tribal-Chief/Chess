package com.tribalchief.offlinearena.navigation

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.tribalchief.offlinearena.core.net.ClientPhase
import com.tribalchief.offlinearena.core.net.NetClient
import com.tribalchief.offlinearena.core.net.NetHost
import com.tribalchief.offlinearena.core.ui.ArenaServices
import com.tribalchief.offlinearena.core.ui.MatchEntry
import com.tribalchief.offlinearena.core.ui.MatchResult
import com.tribalchief.offlinearena.core.ui.NearbyDevice
import com.tribalchief.offlinearena.core.ui.Sound
import com.tribalchief.offlinearena.domain.ArenaJson
import com.tribalchief.offlinearena.domain.Difficulty
import com.tribalchief.offlinearena.domain.GameAi
import com.tribalchief.offlinearena.domain.GameDefinition
import com.tribalchief.offlinearena.domain.GameOutcome
import com.tribalchief.offlinearena.domain.GameType
import com.tribalchief.offlinearena.domain.MatchNet
import com.tribalchief.offlinearena.domain.MatchSession
import com.tribalchief.offlinearena.domain.MatchSetup
import com.tribalchief.offlinearena.domain.Seat
import com.tribalchief.offlinearena.domain.SeatKind
import com.tribalchief.offlinearena.games.carrom.CarromAi
import com.tribalchief.offlinearena.games.carrom.CarromGame
import com.tribalchief.offlinearena.games.chess.ChessGame
import com.tribalchief.offlinearena.games.ludo.LudoAi
import com.tribalchief.offlinearena.games.ludo.LudoGame
import com.tribalchief.offlinearena.games.pool.PoolAi
import com.tribalchief.offlinearena.games.pool.PoolGame
import com.tribalchief.offlinearena.games.tictactoe.TicTacToeAi
import com.tribalchief.offlinearena.games.tictactoe.TicTacToeGame
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonElement
import kotlin.random.Random

sealed interface Screen {
    data object Home : Screen
    data class Setup(val game: GameType) : Screen
    data class Pick(val online: Boolean) : Screen
    data class Lobby(val game: GameType?) : Screen
    data object Match : Screen
    data object Settings : Screen
    data object History : Screen
    data class Rules(val game: GameType) : Screen
}

/** Choices made on the setup screen for a game against the computer. */
data class ComputerOptions(
    val difficulty: Difficulty,
    val opponents: Int = 1,
    /** Chess: 0 white, 1 black, 2 random. Tic tac toe: 0 plays X, 1 plays O. */
    val side: Int = 0,
    val computerStarts: Boolean = false,
)

@Stable
class ActiveMatch(val type: GameType, val session: MatchSession<*, *>, val online: Boolean, val isHost: Boolean, val subtitle: String, val seatOfX: Int = 0) {
    /** Wins per seat of this sitting, draws last. */
    var score by mutableStateOf(List(session.setup.players + 1) { 0 })
    internal var starter = session.setup.startingSeat
}

sealed interface LobbyMode {
    data object Choose : LobbyMode
    data class Hosting(val host: NetHost) : LobbyMode
    data class Joining(val client: NetClient, val device: String) : LobbyMode
}

/** Navigation and match life cycle. Lives longer than any screen, so rotation loses nothing. */
@Stable
class ArenaController(val services: ArenaServices, private val scope: CoroutineScope) {
    val stack = mutableStateListOf<Screen>(Screen.Home)
    val current: Screen get() = stack.last()
    var match by mutableStateOf<ActiveMatch?>(null); private set
    var lobby by mutableStateOf<LobbyMode>(LobbyMode.Choose); private set
    var lobbyError by mutableStateOf<String?>(null)
    var askLeave by mutableStateOf(false)
    private var clientJob: Job? = null

    fun open(s: Screen) { if (stack.last() != s) stack.add(s) }

    /** Returns false when there is nothing left to go back to. */
    fun back(): Boolean {
        when (current) {
            Screen.Home -> return false
            Screen.Match -> if (askLeave || match?.session?.view?.value?.outcome != null) { askLeave = false; leaveMatch() } else askLeave = true
            is Screen.Lobby -> { if (lobby != LobbyMode.Choose) closeLobby() else { services.bluetooth.stopScan(); stack.removeAt(stack.size - 1) } }
            else -> stack.removeAt(stack.size - 1)
        }
        return true
    }

    private fun home() { stack.clear(); stack.add(Screen.Home) }

    fun leaveMatch() {
        askLeave = false
        match?.session?.close()
        match = null
        if (lobby != LobbyMode.Choose) closeLobby()
        home()
    }

    // ---- Computer -------------------------------------------------------------------------

    fun startComputer(game: GameType, o: ComputerOptions) {
        services.settings.update { it.copy(difficulty = it.difficulty + (game to o.difficulty)) }
        val me = services.settings.settings.value.playerName
        val players = if (game == GameType.LUDO) o.opponents + 1 else 2
        val mySeat = if (game == GameType.CHESS) (if (o.side == 2) Random.nextInt(2) else o.side) else 0
        val cpu = if (game == GameType.CHESS) "Stockfish" else "Computer"
        val seats = List(players) { i -> if (i == mySeat) Seat(me, SeatKind.LOCAL) else Seat(if (players > 2) "CPU $i" else cpu, SeatKind.AI) }
        val subtitle = "${o.difficulty.label} · ${if (players > 2) "${players - 1} computers" else "vs computer"}"
        val setup = MatchSetup(game, players, if (o.computerStarts && game != GameType.CHESS && game != GameType.CARROM) 1 else 0)
        val x = if (game == GameType.TICTACTOE) o.side else 0
        when (game) {
            GameType.CHESS -> begin(ChessGame, setup, seats, services.chessAi(), o.difficulty, null, subtitle, null, x)
            GameType.LUDO -> begin(LudoGame, setup, seats, LudoAi(), o.difficulty, null, subtitle, null, x)
            GameType.CARROM -> begin(CarromGame, setup, seats, CarromAi(), o.difficulty, null, subtitle, null, x)
            GameType.POOL -> begin(PoolGame, setup, seats, PoolAi(), o.difficulty, null, subtitle, null, x)
            GameType.TICTACTOE -> begin(TicTacToeGame, setup, seats, TicTacToeAi(), o.difficulty, null, subtitle, null, x)
        }
    }

    private fun <S : Any, A : Any> begin(def: GameDefinition<S, A>, setup: MatchSetup, seats: List<Seat>, ai: GameAi<S, A>?, level: Difficulty, net: MatchNet?, subtitle: String, state: S?, seatOfX: Int) {
        lateinit var active: ActiveMatch
        val session = MatchSession(def, setup, seats, ai, level, net, scope, initial = state) { onFinished(active, it) }
        active = ActiveMatch(def.type, session, net != null, net?.isHost ?: true, subtitle, seatOfX)
        match = active
        stack.removeAll { it is Screen.Setup || it is Screen.Pick || it == Screen.Match }
        stack.add(Screen.Match)
    }

    private fun onFinished(m: ActiveMatch, o: GameOutcome) {
        val seats = m.session.view.value.seats
        val mine = m.session.localSeats
        val result = when { o.isDraw -> MatchResult.DRAW; o.winners.any { it in mine } -> MatchResult.WIN; else -> MatchResult.LOSS }
        services.sound.play(when (result) { MatchResult.WIN -> Sound.WIN; MatchResult.LOSS -> Sound.LOSE; MatchResult.DRAW -> Sound.DRAW })
        m.score = m.score.mapIndexed { i, n -> if (o.isDraw && i == m.score.size - 1 || i in o.winners && i < m.score.size - 1) n + 1 else n }
        val others = seats.indices.filter { it !in mine }.map { seats[it].name }
        services.history.add(MatchEntry(m.type, result, if (m.online) others.joinToString(", ") else "Computer · ${m.session.difficulty.label}", o.reason, System.currentTimeMillis()))
    }

    fun newGame() {
        val m = match ?: return
        // The opening move alternates where it matters.
        if (m.type == GameType.TICTACTOE || m.type == GameType.POOL) m.starter = 1 - m.starter
        m.session.newGame(m.session.setup.copy(startingSeat = m.starter))
    }

    // ---- Bluetooth ------------------------------------------------------------------------

    private val playerName get() = services.settings.settings.value.playerName

    fun host(game: GameType, players: Int) {
        closeLobby()
        lobbyError = null
        val h = NetHost(game, players, playerName, scope)
        lobby = LobbyMode.Hosting(h)
        services.bluetooth.startHosting({ wire -> scope.launch { h.accept(wire) } }, { msg -> scope.launch { closeLobby(); lobbyError = msg } })
    }

    fun startHosted() {
        val h = (lobby as? LobbyMode.Hosting)?.host ?: return
        when (h.game) {
            GameType.CHESS -> startHosted(h, ChessGame); GameType.LUDO -> startHosted(h, LudoGame); GameType.CARROM -> startHosted(h, CarromGame)
            GameType.POOL -> startHosted(h, PoolGame); GameType.TICTACTOE -> startHosted(h, TicTacToeGame)
        }
    }

    private fun <S : Any, A : Any> startHosted(h: NetHost, def: GameDefinition<S, A>) {
        val setup = MatchSetup(def.type, h.lobby.value.capacity)
        val state = def.newGame(setup)
        if (!h.start(ArenaJson.encodeToJsonElement(def.stateSerializer, state))) return
        val seats = h.lobby.value.slots.map { Seat(it.name ?: "Player", if (it.seat == 0) SeatKind.LOCAL else SeatKind.REMOTE) }
        begin(def, setup, seats, null, Difficulty.HARD, h, "Bluetooth · you host", state, 0)
    }

    fun join(device: NearbyDevice) {
        closeLobby()
        lobbyError = null
        services.bluetooth.stopScan()
        val c = NetClient(playerName, scope) { services.bluetooth.connect(device.address) }
        lobby = LobbyMode.Joining(c, device.name)
        c.open()
        clientJob = scope.launch {
            val p = c.phase.first { it is ClientPhase.Playing || it is ClientPhase.Ended }
            if (p is ClientPhase.Playing) startJoined(c, p)
            else if (p is ClientPhase.Ended) { lobbyError = p.reason; closeLobby() }
        }
    }

    private fun startJoined(c: NetClient, p: ClientPhase.Playing) {
        when (p.info.game) {
            GameType.CHESS -> startJoined(c, p, ChessGame); GameType.LUDO -> startJoined(c, p, LudoGame); GameType.CARROM -> startJoined(c, p, CarromGame)
            GameType.POOL -> startJoined(c, p, PoolGame); GameType.TICTACTOE -> startJoined(c, p, TicTacToeGame)
        }
    }

    private fun <S : Any, A : Any> startJoined(c: NetClient, p: ClientPhase.Playing, def: GameDefinition<S, A>) {
        val state: S = runCatching { ArenaJson.decodeFromJsonElement(def.stateSerializer, p.start.state as JsonElement) }.getOrElse { lobbyError = "The host sent an unreadable game"; closeLobby(); return }
        val seats = p.start.names.mapIndexed { i, n -> Seat(n, if (i == p.seat) SeatKind.LOCAL else SeatKind.REMOTE) }
        begin(def, MatchSetup(def.type, seats.size), seats, null, Difficulty.HARD, c, "Bluetooth · ${p.start.names.first()} hosts", state, 0)
    }

    fun closeLobby() {
        clientJob?.cancel(); clientJob = null
        when (val l = lobby) {
            is LobbyMode.Hosting -> { services.bluetooth.stopHosting(); l.host.close() }
            is LobbyMode.Joining -> l.client.close()
            LobbyMode.Choose -> Unit
        }
        lobby = LobbyMode.Choose
    }

    fun dispose() { match?.session?.close(); closeLobby() }
}
