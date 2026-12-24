package com.tribalchief.offlinearena.core.net

import com.tribalchief.offlinearena.domain.ArenaJson
import com.tribalchief.offlinearena.domain.GameType
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull

const val PROTOCOL_VERSION = 1

/** Longest accepted line. A full chess game with its history stays far below this. */
const val MAX_LINE = 256 * 1024

enum class MessageType {
    HELLO, WELCOME, PLAYER_JOINED, PLAYER_READY, GAME_START, MOVE, GAME_ACTION, STATE_SYNC, STATE_SNAPSHOT,
    PROMOTION, RESIGN, NEW_GAME, DRAW_OFFER, DRAW_ACCEPT, PING, PONG, DISCONNECT, ERROR;

    val isAction: Boolean get() = this == MOVE || this == GAME_ACTION || this == PROMOTION || this == RESIGN || this == DRAW_OFFER || this == DRAW_ACCEPT
}

/** One line on the wire: a JSON object followed by a newline. */
@Serializable
data class NetMessage(
    val v: Int = PROTOCOL_VERSION,
    val game: GameType?,
    val session: String,
    /** Seat of the sender; -1 until the host has assigned one. */
    val sender: Int,
    val type: MessageType,
    val seq: Long,
    val payload: JsonElement = JsonNull,
)

@Serializable data class HelloPayload(val name: String, val token: String? = null)
@Serializable data class WelcomePayload(val seat: Int, val token: String, val lobby: LobbyInfo)
@Serializable data class ReadyPayload(val ready: Boolean)
@Serializable data class StartPayload(val state: JsonElement, val version: Long, val names: List<String>)
@Serializable data class ActionPayload(val seat: Int, val action: JsonElement, val version: Long, val state: JsonElement? = null)
@Serializable data class SnapshotPayload(val state: JsonElement, val version: Long)
@Serializable data class TextPayload(val text: String)

@Serializable
data class LobbySlot(val seat: Int, val name: String? = null, val ready: Boolean = false, val connected: Boolean = false)

@Serializable
data class LobbyInfo(val game: GameType, val capacity: Int, val slots: List<LobbySlot>, val started: Boolean = false) {
    val everyoneReady: Boolean get() = slots.all { it.connected && it.ready }
    val connectedCount: Int get() = slots.count { it.connected }
}

sealed interface Decoded {
    data class Ok(val message: NetMessage) : Decoded
    data class Bad(val reason: String) : Decoded
}

object Codec {
    fun encode(m: NetMessage): String = ArenaJson.encodeToString(m)

    fun decode(line: String): Decoded {
        if (line.length > MAX_LINE) return Decoded.Bad("Message too long")
        val m = try { ArenaJson.decodeFromString<NetMessage>(line) } catch (e: IllegalArgumentException) { return Decoded.Bad("Malformed message") }
        return when {
            m.v != PROTOCOL_VERSION -> Decoded.Bad("Different app version (protocol ${m.v})")
            m.seq < 1 -> Decoded.Bad("Bad sequence number")
            m.sender !in -1..3 -> Decoded.Bad("Bad sender")
            m.session.length > 64 -> Decoded.Bad("Bad session")
            else -> Decoded.Ok(m)
        }
    }
}

/** Sorts incoming sequence numbers. Bluetooth is ordered, but a retry after reconnecting is not. */
class SequenceGate {
    enum class Verdict { ACCEPT, DUPLICATE, GAP }
    private var last = 0L
    fun check(seq: Long): Verdict = when {
        seq <= last -> Verdict.DUPLICATE
        seq == last + 1 -> { last = seq; Verdict.ACCEPT }
        else -> { last = seq; Verdict.GAP }
    }
}

/** A connected byte pipe that carries whole lines. RFCOMM in the app, an in-memory pair in tests. */
interface Wire {
    val peer: String

    /** Next line, or null once the connection is gone. */
    suspend fun readLine(): String?

    /** Returns false when the connection is gone. */
    suspend fun writeLine(line: String): Boolean
    fun close()
}
