package com.tribalchief.offlinearena

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.tribalchief.offlinearena.core.audio.AndroidSoundFx
import com.tribalchief.offlinearena.core.bluetooth.AndroidBluetooth
import com.tribalchief.offlinearena.core.storage.DataStoreSettings
import com.tribalchief.offlinearena.core.storage.RoomHistory
import com.tribalchief.offlinearena.core.ui.ArenaServices
import com.tribalchief.offlinearena.core.ui.PixelSurface
import com.tribalchief.offlinearena.games.chess.StockfishAi
import com.tribalchief.offlinearena.games.chess.StockfishEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import java.io.File

/** Builds the services once. A hand-written container is all the injection this app needs. */
class ArenaApp : Application(), ArenaServices {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    override val settings by lazy { DataStoreSettings(this, scope) }
    override val history by lazy { RoomHistory(this, scope) }
    override val sound by lazy { AndroidSoundFx(this, settings.settings) }
    override val bluetooth by lazy { AndroidBluetooth(this, scope) }

    override fun chessAi(): StockfishAi {
        val threads = (Runtime.getRuntime().availableProcessors() - 1).coerceIn(1, 4)
        return StockfishAi(StockfishEngine(listOf(File(applicationInfo.nativeLibraryDir, "libstockfish.so").path), threads, 48, ::network))
    }

    /** Copies the evaluation network out of the APK the first time it is needed. */
    private fun network(): File {
        val target = File(noBackupFilesDir, NETWORK)
        val size = assets.openFd(NETWORK).use { it.length }
        if (target.length() != size) {
            val part = File(noBackupFilesDir, "$NETWORK.part")
            assets.open(NETWORK).use { input -> part.outputStream().use { input.copyTo(it, 1 shl 16) } }
            check(part.renameTo(target)) { "Could not store the chess network" }
        }
        return target
    }

    override fun surface(size: Int) = object : PixelSurface {
        private val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        override val image: ImageBitmap = bitmap.asImageBitmap()

        // The pixels are premultiplied already, so they are copied without conversion.
        private val bytes = java.nio.IntBuffer.allocate(size * size)
        override fun write(argb: IntArray) {
            val out = bytes.array()
            // ARGB_8888 stores red first in memory: swap red and blue.
            for (i in argb.indices) { val p = argb[i]; out[i] = (p and 0xFF00FF00.toInt()) or (p and 0xFF shl 16) or (p shr 16 and 0xFF) }
            bytes.rewind()
            bitmap.copyPixelsFromBuffer(bytes)
        }
    }

    private companion object { const val NETWORK = "nn-5af11540bbfe.nnue" }
}
