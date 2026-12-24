package com.tribalchief.offlinearena.domain

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlin.random.Random

enum class SeatKind { LOCAL, AI, REMOTE }

data class Seat(val name: String, val kind: SeatKind, val connected: Boolean = true)

/** One validated step of a match. The UI animates from [before] to [after]. */
data class Transition<S, A>(val id: Long, val seat: Int, val before: S, val action: A, val after: S)

data class MatchView<S, A>(
    val shown: S,
    val transition: Transition<S, A>? = null,
    val outcome: GameOutcome? = null,
    val thinking: Boolean = false,
    val awaitingHost: Boolean = false,
    val seats: List<Seat>,
    val canUndo: Boolean = false,
    val notice: String? = null,
    val connectionLost: Boolean = false,
    val round: Int = 0,
)

/** What a match needs from the Bluetooth layer. Implemented by the host and by the client side. */
interface MatchNet {
    val isHost: Boolean
    val events: Flow<NetEvent>
    fun sendAction(type: String, action: JsonElement, version: Long)
    fun broadcastTransition(type: String, seat: Int, action: JsonElement, state: JsonElement, version: Long)
    fun broadcastNewGame(state: JsonElement, version: Long)
    fun requestNewGame()
    fun requestSync()
    fun sendSnapshot(seat: Int, state: JsonElement, version: Long)
    fun reject(seat: Int, reason: String)
    fun close()
}

sealed interface NetEvent {
    data class RemoteAction(val seat: Int, val action: JsonElement, val version: Long) : NetEvent
    data class HostTransition(val seat: Int, val action: JsonElement, val state: JsonElement, val version: Long) : NetEvent
    data class Snapshot(val state: JsonElement, val version: Long) : NetEvent
    data class NewGame(val state: JsonElement, val version: Long) : NetEvent
    data class NewGameRequested(val seat: Int) : NetEvent
    data class SyncRequested(val seat: Int) : NetEvent
    data class SeatConnection(val seat: Int, val connected: Boolean) : NetEvent
    data class SeatLeft(val seat: Int) : NetEvent
    data class Rejected(val reason: String) : NetEvent
    data object ConnectionLost : NetEvent
    data object ConnectionRestored : NetEvent
    data class Closed(val reason: String) : NetEvent
}

val ArenaJson: Json = Json { ignoreUnknownKeys = true; encodeDefaults = true; classDiscriminator = "t" }

/**
 * Runs one match in any mode.
 *
 * Local and host sessions own the authoritative state: every action, whoever sent it, passes
 * through [GameDefinition.resolve]. A client session never decides anything; it forwards the
 * player's action and animates what the host confirmed. Confirmed steps are queued, so a phone
 * that is still animating a shot can never fall out of order.
 *
 * All methods must be called on the thread behind [scope].
 */
class MatchSession<S : Any, A : Any>(
    val def: GameDefinition<S, A>,
    val setup: MatchSetup,
    seats: List<Seat>,
    private val ai: GameAi<S, A>?,
    val difficulty: Difficulty,
    private val net: MatchNet?,
    private val scope: CoroutineScope,
    private val random: Random = Random.Default,
    initial: S? = null,
    private val aiDispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val aiMinimumDelayMs: Long = 450,
    private val onFinished: (GameOutcome) -> Unit = {},
) {
    private var authoritative: S = initial ?: def.newGame(setup)
    private var version = 0L
    private var nextId = 1L
    private val queue = ArrayDeque<Transition<S, A>>()
    private val history = ArrayList<S>()
    private var aiJob: Job? = null
    private var reported = false
    private val isClient = net != null && !net.isHost

    private val _view = MutableStateFlow(MatchView<S, A>(shown = authoritative, seats = seats))
    val view: StateFlow<MatchView<S, A>> = _view.asStateFlow()

    private val netJob: Job? = net?.let { n -> scope.launch { n.events.collect(::onNetEvent) } }

    init { scope.launch { maybeStartAi() } }

    val localSeats: List<Int> get() = _view.value.seats.indices.filter { _view.value.seats[it].kind == SeatKind.LOCAL }

    /** Seat drawn at the bottom of the screen. */
    val viewSeat: Int get() = localSeats.firstOrNull() ?: 0

    fun canAct(view: MatchView<S, A> = _view.value): Boolean {
        if (view.transition != null || view.outcome != null || view.awaitingHost || view.connectionLost) return false
        if (queue.isNotEmpty()) return false
        val seat = def.turnSeat(view.shown)
        return seat >= 0 && view.seats[seat].kind == SeatKind.LOCAL
    }

    /** Sends an action for the local player. [seat] defaults to the player whose turn it is. */
    fun act(action: A, seat: Int = def.turnSeat(authoritative)): Boolean {
        val v = _view.value
        if (v.outcome != null || v.connectionLost || seat !in v.seats.indices || v.seats[seat].kind != SeatKind.LOCAL) return false
        if (isClient) {
            if (v.awaitingHost) return false
            _view.value = v.copy(awaitingHost = true, notice = null)
            net!!.sendAction(def.messageType(action), encode(action), version)
            return true
        }
        if (seat == def.turnSeat(authoritative) && (v.transition != null || queue.isNotEmpty())) return false
        return applyAction(seat, action)
    }

    private fun applyAction(seat: Int, action: A): Boolean {
        val before = authoritative
        val resolved = def.resolve(before, seat, action, random) ?: return false
        if (_view.value.seats.none { it.kind == SeatKind.REMOTE }) history.add(before)
        authoritative = resolved.state
        version++
        net?.broadcastTransition(def.messageType(resolved.action), seat, encode(resolved.action), encodeState(authoritative), version)
        enqueue(Transition(nextId++, seat, before, resolved.action, authoritative))
        return true
    }

    private fun enqueue(t: Transition<S, A>) {
        queue.addLast(t)
        if (_view.value.transition == null) showNext()
    }

    private fun showNext() {
        val next = queue.removeFirstOrNull()
        _view.value = _view.value.copy(
            transition = next,
            awaitingHost = false,
            thinking = false,
            canUndo = false,
            shown = next?.before ?: _view.value.shown,
        )
    }

    /** Called by the screen when the animation of transition [id] has finished. */
    fun finishTransition(id: Long) {
        val t = _view.value.transition ?: return
        if (t.id != id) return
        _view.value = _view.value.copy(shown = t.after, transition = null)
        if (queue.isNotEmpty()) showNext() else settle()
    }

    private fun settle() {
        val outcome = def.outcome(_view.value.shown)
        _view.value = _view.value.copy(outcome = outcome, canUndo = undoTarget() >= 0)
        if (outcome != null) {
            if (!reported) { reported = true; onFinished(outcome) }
        } else maybeStartAi()
    }

    private fun maybeStartAi() {
        if (isClient || ai == null || aiJob?.isActive == true) return
        val v = _view.value
        if (v.transition != null || v.outcome != null) return
        val seat = def.turnSeat(authoritative)
        if (seat < 0 || v.seats[seat].kind != SeatKind.AI) return
        val state = authoritative
        _view.value = v.copy(thinking = true, canUndo = false)
        aiJob = scope.launch {
            val choice = try {
                coroutineScope {
                    val pause = launch { delay(aiMinimumDelayMs) }
                    val a = async(aiDispatcher) { ai.choose(state, seat, difficulty) }
                    val result = a.await()
                    pause.join()
                    result
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _view.value = _view.value.copy(thinking = false, notice = e.message ?: "The computer player stopped responding")
                return@launch
            }
            aiJob = null
            if (authoritative !== state) return@launch
            if (!applyAction(seat, choice)) applyAction(seat, def.fallbackAction(state, random))
        }
    }

    /** Asks the computer again after it reported an error. */
    fun retryAi() {
        _view.value = _view.value.copy(notice = null)
        maybeStartAi()
    }

    private fun stopAi() { aiJob?.cancel(); aiJob = null }

    private fun undoTarget(): Int {
        if (net != null || ai == null) return -1
        return history.indexOfLast { s -> def.turnSeat(s).let { it >= 0 && _view.value.seats[it].kind == SeatKind.LOCAL } }
    }

    /** Takes back the last human move together with the reply (computer mode only). */
    fun undo() {
        val i = undoTarget()
        if (i < 0 || _view.value.transition != null) return
        stopAi()
        authoritative = history[i]
        while (history.size > i) history.removeAt(history.size - 1)
        queue.clear()
        _view.value = _view.value.copy(shown = authoritative, outcome = null, thinking = false, canUndo = undoTarget() >= 0, notice = null)
    }

    fun forfeit(seat: Int, reason: String) {
        if (isClient || def.outcome(authoritative) != null) return
        stopAi()
        authoritative = def.forfeit(authoritative, seat, reason)
        version++
        net?.broadcastNewState()
        queue.clear()
        _view.value = _view.value.copy(shown = authoritative, transition = null, thinking = false)
        settle()
    }

    private fun MatchNet.broadcastNewState() = sendSnapshot(-1, encodeState(authoritative), version)

    fun newGame(next: MatchSetup = setup) {
        if (isClient) { net!!.requestNewGame(); return }
        stopAi()
        startRound(def.newGame(next))
        version++
        net?.broadcastNewGame(encodeState(authoritative), version)
        maybeStartAi()
    }

    private fun startRound(state: S) {
        authoritative = state
        queue.clear()
        history.clear()
        reported = false
        _view.value = _view.value.copy(
            shown = state, transition = null, outcome = null, thinking = false,
            awaitingHost = false, canUndo = false, notice = null, round = _view.value.round + 1,
        )
    }

    private fun onNetEvent(e: NetEvent) {
        val v = _view.value
        when (e) {
            is NetEvent.RemoteAction -> {
                val action = runCatching { ArenaJson.decodeFromJsonElement(def.actionSerializer, e.action) }.getOrNull()
                val fromSeat = v.seats.getOrNull(e.seat)
                when {
                    action == null -> net!!.reject(e.seat, "Unreadable action")
                    fromSeat?.kind != SeatKind.REMOTE -> net!!.reject(e.seat, "Not your seat")
                    def.outcome(authoritative) != null -> net!!.reject(e.seat, "The match is over")
                    !applyAction(e.seat, action) -> {
                        net!!.reject(e.seat, "That move is not allowed")
                        net.sendSnapshot(e.seat, encodeState(authoritative), version)
                    }
                }
            }
            is NetEvent.HostTransition -> {
                val state = decodeState(e.state)
                val action = runCatching { ArenaJson.decodeFromJsonElement(def.actionSerializer, e.action) }.getOrNull()
                if (state == null || action == null || e.version != version + 1) { net!!.requestSync(); return }
                val before = authoritative
                authoritative = state
                version = e.version
                enqueue(Transition(nextId++, e.seat, before, action, state))
            }
            is NetEvent.Snapshot -> {
                val state = decodeState(e.state) ?: return
                if (e.version == version && authoritative == state) {
                    _view.value = v.copy(awaitingHost = false); return
                }
                authoritative = state
                version = e.version
                queue.clear()
                _view.value = v.copy(shown = state, transition = null, awaitingHost = false)
                settle()
            }
            is NetEvent.NewGame -> { decodeState(e.state)?.let { version = e.version; startRound(it) } }
            is NetEvent.NewGameRequested -> if (def.outcome(authoritative) != null) newGame()
            is NetEvent.SyncRequested -> net!!.sendSnapshot(e.seat, encodeState(authoritative), version)
            is NetEvent.SeatConnection -> {
                val seats = v.seats.mapIndexed { i, s -> if (i == e.seat) s.copy(connected = e.connected) else s }
                _view.value = v.copy(seats = seats, notice = if (e.connected) null else "${seats.getOrNull(e.seat)?.name} lost the connection")
                if (e.connected) net!!.sendSnapshot(e.seat, encodeState(authoritative), version)
            }
            is NetEvent.SeatLeft -> forfeit(e.seat, "${v.seats.getOrNull(e.seat)?.name ?: "Player"} left the match")
            is NetEvent.Rejected -> _view.value = v.copy(awaitingHost = false, notice = e.reason)
            NetEvent.ConnectionLost -> _view.value = v.copy(connectionLost = true, awaitingHost = false, notice = "Connection lost. Reconnecting…")
            NetEvent.ConnectionRestored -> { _view.value = v.copy(connectionLost = false, notice = null); net!!.requestSync() }
            is NetEvent.Closed -> _view.value = v.copy(connectionLost = true, awaitingHost = false, notice = e.reason)
        }
    }

    fun dismissNotice() { _view.value = _view.value.copy(notice = null) }

    fun close() {
        stopAi()
        netJob?.cancel()
        ai?.release()
        net?.close()
    }

    private fun encode(a: A) = ArenaJson.encodeToJsonElement(def.actionSerializer, a)
    private fun encodeState(s: S) = ArenaJson.encodeToJsonElement(def.stateSerializer, s)
    private fun decodeState(e: JsonElement): S? = runCatching { ArenaJson.decodeFromJsonElement(def.stateSerializer, e) }.getOrNull()
}
