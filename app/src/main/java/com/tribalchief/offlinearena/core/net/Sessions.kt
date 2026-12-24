package com.tribalchief.offlinearena.core.net

import com.tribalchief.offlinearena.domain.ArenaJson
import com.tribalchief.offlinearena.domain.GameType
import com.tribalchief.offlinearena.domain.MatchNet
import com.tribalchief.offlinearena.domain.NetEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.encodeToJsonElement
import kotlin.random.Random

private const val PING_EVERY = 4_000L
private const val SILENCE_LIMIT = 14_000L

/** Ordered sending, sequence numbers and keep-alive for one connection. */
private class Peer(
    val wire: Wire,
    private val scope: CoroutineScope,
    private val now: () -> Long,
    private val envelope: (MessageType, Long, JsonElement) -> NetMessage,
    private val onMessage: (NetMessage) -> Unit,
    private val onBroken: (String) -> Unit,
    private val onGone: () -> Unit,
) {
    private val outbox = Channel<String>(Channel.UNLIMITED)
    private val gate = SequenceGate()
    private var seq = 0L
    private var lastHeard = now()
    private var gone = false
    private val jobs = ArrayList<Job>()

    fun start() {
        jobs += scope.launch { for (line in outbox) if (!wire.writeLine(line)) { drop(); break } }
        jobs += scope.launch { while (true) { val line = wire.readLine() ?: break; receive(line) }; drop() }
        jobs += scope.launch {
            while (true) {
                delay(PING_EVERY)
                if (now() - lastHeard > SILENCE_LIMIT) { drop(); break }
                send(MessageType.PING)
            }
        }
    }

    fun send(type: MessageType, payload: JsonElement = JsonNull) {
        if (!gone) outbox.trySend(Codec.encode(envelope(type, ++seq, payload)))
    }

    private fun receive(line: String) {
        lastHeard = now()
        when (val d = Codec.decode(line)) {
            is Decoded.Bad -> { send(MessageType.ERROR, ArenaJson.encodeToJsonElement(TextPayload(d.reason))); onBroken(d.reason) }
            is Decoded.Ok -> when (gate.check(d.message.seq)) {
                SequenceGate.Verdict.DUPLICATE -> Unit
                SequenceGate.Verdict.GAP -> { onBroken("Missed a message"); dispatch(d.message) }
                SequenceGate.Verdict.ACCEPT -> dispatch(d.message)
            }
        }
    }

    private fun dispatch(m: NetMessage) = when (m.type) {
        MessageType.PING -> send(MessageType.PONG)
        MessageType.PONG -> Unit
        else -> try { onMessage(m) } catch (e: SerializationException) { onBroken("Unreadable ${m.type}") } catch (e: IllegalArgumentException) { onBroken("Unreadable ${m.type}") }
    }

    fun drop() {
        if (gone) return
        gone = true
        wire.close()
        outbox.close()
        onGone()
        jobs.forEach { it.cancel() }
    }

    /** Sends what is queued, then closes without reporting the loss. */
    fun finish() {
        if (gone) return
        send(MessageType.DISCONNECT)
        gone = true
        outbox.close()
        scope.launch { delay(300); wire.close(); jobs.forEach { it.cancel() } }
    }
}

private inline fun <reified T> T.json(): JsonElement = ArenaJson.encodeToJsonElement(this)
private inline fun <reified T> NetMessage.read(): T = ArenaJson.decodeFromJsonElement(payload)

private fun cleanName(raw: String) = raw.filter { !it.isISOControl() }.trim().take(18).ifEmpty { "Player" }

/**
 * Bluetooth host. Assigns seats, runs the lobby and passes validated steps to every client. All
 * game decisions are made by the match session behind it, never by a client.
 *
 * Must be used from the single thread behind [scope].
 */
class NetHost(
    val game: GameType,
    capacity: Int,
    hostName: String,
    private val scope: CoroutineScope,
    private val now: () -> Long = System::currentTimeMillis,
    private val rejoinWindowMs: Long = 45_000,
    random: Random = Random.Default,
) : MatchNet {
    override val isHost = true
    val sessionId: String = randomId(random)
    private val tokens = arrayOfNulls<String>(capacity)
    private val peers = arrayOfNulls<Peer>(capacity)
    private val leaveJobs = arrayOfNulls<Job>(capacity)
    private val rnd = random
    private val _lobby = MutableStateFlow(
        LobbyInfo(game, capacity, List(capacity) { if (it == 0) LobbySlot(0, cleanName(hostName), ready = true, connected = true) else LobbySlot(it) }),
    )
    val lobby: StateFlow<LobbyInfo> = _lobby.asStateFlow()
    private val out = Channel<NetEvent>(Channel.UNLIMITED)
    override val events: Flow<NetEvent> = out.receiveAsFlow()
    private var closed = false

    /** Hands over a freshly accepted connection. */
    fun accept(wire: Wire) {
        if (closed) { wire.close(); return }
        var seat = -1
        lateinit var peer: Peer
        peer = Peer(
            wire, scope, now,
            envelope = { t, s, p -> NetMessage(game = game, session = sessionId, sender = 0, type = t, seq = s, payload = p) },
            onMessage = { m ->
                if (seat < 0) {
                    if (m.type != MessageType.HELLO) peer.refuse("Say HELLO first") else seat = join(peer, m.read())
                } else if (m.session != sessionId || m.sender != seat) {
                    peer.send(MessageType.ERROR, TextPayload("Wrong session or seat").json())
                } else onClientMessage(seat, peer, m)
            },
            onBroken = { },
            onGone = { if (seat >= 0 && peers[seat] === peer) onLost(seat) },
        )
        peer.start()
    }

    private fun Peer.refuse(reason: String) { send(MessageType.ERROR, TextPayload(reason).json()); finish() }

    private fun join(peer: Peer, hello: HelloPayload): Int {
        val known = if (hello.token == null) -1 else tokens.indexOf(hello.token)
        val seat = when {
            known > 0 -> known
            _lobby.value.started -> { peer.refuse("The match has already started"); return -1 }
            else -> _lobby.value.slots.firstOrNull { !it.connected }?.seat ?: run { peer.refuse("The lobby is full"); return -1 }
        }
        val old = peers[seat]
        peers[seat] = peer
        old?.drop()
        leaveJobs[seat]?.cancel()
        val token = if (known > 0) tokens[seat]!! else randomId(rnd).also { tokens[seat] = it }
        val started = _lobby.value.started
        updateSlot(seat) { it.copy(name = cleanName(hello.name), connected = true, ready = started) }
        peer.send(MessageType.WELCOME, WelcomePayload(seat, token, _lobby.value).json())
        announceLobby(except = seat)
        if (started) out.trySend(NetEvent.SeatConnection(seat, true))
        return seat
    }

    private fun onClientMessage(seat: Int, peer: Peer, m: NetMessage) {
        when {
            m.type == MessageType.PLAYER_READY -> if (!_lobby.value.started) { updateSlot(seat) { it.copy(ready = m.read<ReadyPayload>().ready) }; announceLobby() }
            m.type.isAction -> {
                val a = m.read<ActionPayload>()
                // The seat comes from the connection, so nobody can move for somebody else.
                if (!_lobby.value.started) reject(seat, "The match has not started") else out.trySend(NetEvent.RemoteAction(seat, a.action, a.version))
            }
            m.type == MessageType.STATE_SYNC -> out.trySend(NetEvent.SyncRequested(seat))
            m.type == MessageType.NEW_GAME -> out.trySend(NetEvent.NewGameRequested(seat))
            m.type == MessageType.DISCONNECT -> { peers[seat] = null; peer.drop(); leave(seat) }
            m.type == MessageType.ERROR || m.type == MessageType.HELLO -> Unit
            else -> peer.send(MessageType.ERROR, TextPayload("Only the host may send ${m.type}").json())
        }
    }

    private fun onLost(seat: Int) {
        peers[seat] = null
        if (!_lobby.value.started) { leave(seat); return }
        updateSlot(seat) { it.copy(connected = false) }
        out.trySend(NetEvent.SeatConnection(seat, false))
        announceLobby()
        leaveJobs[seat] = scope.launch { delay(rejoinWindowMs); leave(seat) }
    }

    private fun leave(seat: Int) {
        tokens[seat] = null
        if (_lobby.value.started) { updateSlot(seat) { it.copy(connected = false) }; out.trySend(NetEvent.SeatLeft(seat)) } else updateSlot(seat) { LobbySlot(seat) }
        announceLobby()
    }

    private fun updateSlot(seat: Int, f: (LobbySlot) -> LobbySlot) {
        _lobby.value = _lobby.value.copy(slots = _lobby.value.slots.map { if (it.seat == seat) f(it) else it })
    }

    private fun announceLobby(except: Int = -1) = broadcast(MessageType.PLAYER_JOINED, _lobby.value.json(), except)
    private fun broadcast(type: MessageType, payload: JsonElement, except: Int = -1) = peers.forEachIndexed { i, p -> if (i != except) p?.send(type, payload) }

    fun canStart() = !_lobby.value.started && _lobby.value.everyoneReady

    /** Starts the match for everybody. */
    fun start(state: JsonElement): Boolean {
        if (!canStart()) return false
        _lobby.value = _lobby.value.copy(started = true)
        broadcast(MessageType.GAME_START, StartPayload(state, 0, _lobby.value.slots.map { it.name ?: "Player" }).json())
        return true
    }

    fun kick(seat: Int) { peers.getOrNull(seat)?.let { peers[seat] = null; it.refuse("Removed by the host"); leave(seat) } }

    override fun sendAction(type: String, action: JsonElement, version: Long) = error("The host applies its own actions directly")
    override fun broadcastTransition(type: String, seat: Int, action: JsonElement, state: JsonElement, version: Long) =
        broadcast(MessageType.valueOf(type), ActionPayload(seat, action, version, state).json())
    override fun broadcastNewGame(state: JsonElement, version: Long) = broadcast(MessageType.NEW_GAME, SnapshotPayload(state, version).json())
    override fun requestNewGame() = Unit
    override fun requestSync() = Unit
    override fun sendSnapshot(seat: Int, state: JsonElement, version: Long) {
        val p = SnapshotPayload(state, version).json()
        if (seat < 0) broadcast(MessageType.STATE_SNAPSHOT, p) else peers.getOrNull(seat)?.send(MessageType.STATE_SNAPSHOT, p)
    }
    override fun reject(seat: Int, reason: String) { peers.getOrNull(seat)?.send(MessageType.ERROR, TextPayload(reason).json()) }

    override fun close() {
        if (closed) return
        closed = true
        leaveJobs.forEach { it?.cancel() }
        peers.forEach { it?.finish() }
        peers.fill(null)
    }

    private companion object {
        fun randomId(r: Random) = buildString { repeat(16) { append("0123456789abcdef"[r.nextInt(16)]) } }
    }
}

sealed interface ClientPhase {
    data object Connecting : ClientPhase
    data class Lobby(val seat: Int, val info: LobbyInfo) : ClientPhase
    data class Playing(val seat: Int, val info: LobbyInfo, val start: StartPayload) : ClientPhase
    data class Ended(val reason: String) : ClientPhase
}

/**
 * Bluetooth client. [connect] opens a connection to the host; it is called again to resume the
 * seat when the link drops during a match.
 */
class NetClient(
    private val playerName: String,
    private val scope: CoroutineScope,
    private val now: () -> Long = System::currentTimeMillis,
    private val retryDelaysMs: List<Long> = listOf(800, 2_000, 4_000, 6_000, 8_000, 10_000),
    private val connect: suspend () -> Wire?,
) : MatchNet {
    override val isHost = false
    private val _phase = MutableStateFlow<ClientPhase>(ClientPhase.Connecting)
    val phase: StateFlow<ClientPhase> = _phase.asStateFlow()
    private val out = Channel<NetEvent>(Channel.UNLIMITED)
    override val events: Flow<NetEvent> = out.receiveAsFlow()
    private var peer: Peer? = null
    private var seat = -1
    private var token: String? = null
    private var session = ""
    private var game: GameType? = null
    private var closed = false
    private var connectJob: Job? = null
    private var sessionOver = false

    fun open() {
        connectJob = scope.launch {
            val wire = connect()
            if (closed) { wire?.close(); return@launch }
            if (wire == null) end("Could not reach the host. Is the lobby open and Bluetooth on?") else attach(wire)
        }
    }

    private fun attach(wire: Wire) {
        lateinit var p: Peer
        p = Peer(
            wire, scope, now,
            envelope = { t, s, body -> NetMessage(game = game, session = session, sender = seat, type = t, seq = s, payload = body) },
            onMessage = { m -> if (peer === p) onHostMessage(p, m) },
            onBroken = { if (_phase.value is ClientPhase.Playing) p.send(MessageType.STATE_SYNC) },
            onGone = { if (peer === p) onLost() },
        )
        peer = p
        p.start()
        p.send(MessageType.HELLO, HelloPayload(playerName, token).json())
    }

    private fun onHostMessage(p: Peer, m: NetMessage) {
        if (session.isNotEmpty() && m.session != session) return
        when (m.type) {
            MessageType.WELCOME -> {
                val w = m.read<WelcomePayload>()
                val resumed = token != null
                session = m.session; seat = w.seat; token = w.token; game = w.lobby.game
                val current = _phase.value
                if (current is ClientPhase.Playing) { _phase.value = current.copy(info = w.lobby); if (resumed) out.trySend(NetEvent.ConnectionRestored) } else _phase.value = ClientPhase.Lobby(seat, w.lobby)
            }
            MessageType.PLAYER_JOINED -> {
                val info = m.read<LobbyInfo>()
                when (val c = _phase.value) {
                    is ClientPhase.Lobby -> _phase.value = c.copy(info = info)
                    is ClientPhase.Playing -> {
                        info.slots.forEach { s -> if (s.seat != seat && c.info.slots.getOrNull(s.seat)?.connected != s.connected) out.trySend(NetEvent.SeatConnection(s.seat, s.connected)) }
                        _phase.value = c.copy(info = info)
                    }
                    else -> Unit
                }
            }
            MessageType.GAME_START -> (_phase.value as? ClientPhase.Lobby)?.let { _phase.value = ClientPhase.Playing(it.seat, it.info.copy(started = true), m.read()) }
            MessageType.STATE_SNAPSHOT -> m.read<SnapshotPayload>().let { out.trySend(NetEvent.Snapshot(it.state, it.version)) }
            MessageType.NEW_GAME -> m.read<SnapshotPayload>().let { out.trySend(NetEvent.NewGame(it.state, it.version)) }
            MessageType.ERROR -> {
                val text = m.read<TextPayload>().text
                if (seat < 0) { peer = null; p.drop(); end(text) } else out.trySend(NetEvent.Rejected(text))
            }
            MessageType.DISCONNECT -> { peer = null; p.drop(); end("The host closed the game") }
            else -> if (m.type.isAction) {
                val a = m.read<ActionPayload>()
                if (a.state == null) p.send(MessageType.STATE_SYNC) else out.trySend(NetEvent.HostTransition(a.seat, a.action, a.state, a.version))
            }
        }
    }

    private fun onLost() {
        peer = null
        if (closed) return
        if (_phase.value !is ClientPhase.Playing) { end("The connection to the host was lost"); return }
        out.trySend(NetEvent.ConnectionLost)
        connectJob = scope.launch {
            for (wait in retryDelaysMs) {
                delay(wait)
                val wire = connect()
                if (closed) { wire?.close(); return@launch }
                if (wire != null) { attach(wire); return@launch }
            }
            end("The host is out of reach")
        }
    }

    private fun end(reason: String) {
        if (sessionOver) return
        sessionOver = true
        if (_phase.value is ClientPhase.Playing) out.trySend(NetEvent.Closed(reason)) else _phase.value = ClientPhase.Ended(reason)
    }

    fun setReady(ready: Boolean) { peer?.send(MessageType.PLAYER_READY, ReadyPayload(ready).json()) }

    override fun sendAction(type: String, action: JsonElement, version: Long) { peer?.send(MessageType.valueOf(type), ActionPayload(seat, action, version).json()) }
    override fun requestNewGame() { peer?.send(MessageType.NEW_GAME) }
    override fun requestSync() { peer?.send(MessageType.STATE_SYNC) }
    override fun broadcastTransition(type: String, seat: Int, action: JsonElement, state: JsonElement, version: Long) = Unit
    override fun broadcastNewGame(state: JsonElement, version: Long) = Unit
    override fun sendSnapshot(seat: Int, state: JsonElement, version: Long) = Unit
    override fun reject(seat: Int, reason: String) = Unit

    override fun close() {
        if (closed) return
        closed = true
        connectJob?.cancel()
        peer?.finish()
        peer = null
    }
}
