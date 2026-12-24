package com.tribalchief.offlinearena.core.ui

import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.ImageBitmap
import com.tribalchief.offlinearena.core.net.Wire
import com.tribalchief.offlinearena.domain.Difficulty
import com.tribalchief.offlinearena.domain.GameAi
import com.tribalchief.offlinearena.domain.GameType
import com.tribalchief.offlinearena.games.chess.ChessAction
import com.tribalchief.offlinearena.games.chess.ChessState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

enum class Sound { TAP, CHESS_MOVE, CHESS_CAPTURE, CHECK, DICE, STEP, KNOCK, CARROM_HIT, CARROM_COIN, WALL, POCKET, CUE, BALL, MARK, WIN, LOSE, DRAW }

interface SoundFx {
    /** [volume] 0..1, [pitch] 0.5..2 */
    fun play(sound: Sound, volume: Float = 1f, pitch: Float = 1f)
    fun tick(strong: Boolean = false)
}

data class Settings(
    val playerName: String = "Player",
    val avatar: Int = 0,
    val sound: Boolean = true,
    val haptics: Boolean = true,
    val difficulty: Map<GameType, Difficulty> = emptyMap(),
    /** 0 wood, 1 emerald. */
    val chessTheme: Int = 0,
    /** 0 green, 1 blue. */
    val poolCloth: Int = 0,
) {
    fun difficultyOf(g: GameType) = difficulty[g] ?: Difficulty.MEDIUM
}

interface SettingsStore {
    val settings: StateFlow<Settings>
    fun update(change: (Settings) -> Settings)
}

enum class MatchResult { WIN, LOSS, DRAW }

data class MatchEntry(val game: GameType, val result: MatchResult, val opponent: String, val reason: String, val time: Long)

interface HistoryStore {
    val matches: Flow<List<MatchEntry>>
    fun add(entry: MatchEntry)
    fun clear()
}

data class NearbyDevice(val name: String, val address: String, val paired: Boolean)

enum class BluetoothStatus { UNAVAILABLE, OFF, NEEDS_PERMISSION, PERMISSION_BLOCKED, NEEDS_LOCATION, READY }

/** Everything the lobby needs from Android's Bluetooth stack. */
interface BluetoothGateway {
    val status: StateFlow<BluetoothStatus>
    val devices: StateFlow<List<NearbyDevice>>
    val scanning: StateFlow<Boolean>
    fun refresh()

    /** Performs whatever [status] asks for: permission dialog, Bluetooth switch or app settings. */
    fun resolveStatus()
    fun startScan()
    fun stopScan()
    fun makeDiscoverable()

    /** Accepts connections until [stopHosting]. */
    fun startHosting(onWire: (Wire) -> Unit, onError: (String) -> Unit)
    fun stopHosting()
    suspend fun connect(address: String): Wire?
}

/** A small image whose pixels are rewritten while it is on screen. */
interface PixelSurface {
    val image: ImageBitmap
    fun write(argb: IntArray)
}

/** Services supplied by the Android side. */
interface ArenaServices {
    val settings: SettingsStore
    val history: HistoryStore
    val sound: SoundFx
    val bluetooth: BluetoothGateway
    fun chessAi(): GameAi<ChessState, ChessAction>
    fun surface(size: Int): PixelSurface
}

val LocalServices = staticCompositionLocalOf<ArenaServices> { error("No services") }
