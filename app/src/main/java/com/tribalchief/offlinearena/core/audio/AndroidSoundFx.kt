package com.tribalchief.offlinearena.core.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import com.tribalchief.offlinearena.R
import com.tribalchief.offlinearena.core.ui.Settings
import com.tribalchief.offlinearena.core.ui.Sound
import com.tribalchief.offlinearena.core.ui.SoundFx
import kotlinx.coroutines.flow.StateFlow

/** Plays the bundled effects from memory and gives short haptic ticks. */
class AndroidSoundFx(context: Context, private val settings: StateFlow<Settings>) : SoundFx {
    private val pool = SoundPool.Builder().setMaxStreams(10)
        .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()).build()
    private val ids = Sound.entries.associateWith { pool.load(context, resource(it), 1) }

    @Suppress("DEPRECATION")
    private val vibrator: Vibrator? =
        if (Build.VERSION.SDK_INT >= 31) (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
        else context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator

    override fun play(sound: Sound, volume: Float, pitch: Float) {
        if (!settings.value.sound) return
        val v = volume.coerceIn(0f, 1f)
        pool.play(ids.getValue(sound), v, v, 1, 0, pitch.coerceIn(0.5f, 2f))
    }

    override fun tick(strong: Boolean) {
        val v = vibrator ?: return
        if (!settings.value.haptics || !v.hasVibrator()) return
        val ms = if (strong) 26L else 9L
        if (Build.VERSION.SDK_INT >= 26) v.vibrate(VibrationEffect.createOneShot(ms, if (strong) 170 else 70))
        else @Suppress("DEPRECATION") v.vibrate(ms)
    }

    private fun resource(s: Sound) = when (s) {
        Sound.TAP -> R.raw.tap; Sound.CHESS_MOVE -> R.raw.chess_move; Sound.CHESS_CAPTURE -> R.raw.chess_capture; Sound.CHECK -> R.raw.check
        Sound.DICE -> R.raw.dice; Sound.STEP -> R.raw.step; Sound.KNOCK -> R.raw.knock; Sound.CARROM_HIT -> R.raw.carrom_hit
        Sound.CARROM_COIN -> R.raw.carrom_coin; Sound.WALL -> R.raw.wall; Sound.POCKET -> R.raw.pocket; Sound.CUE -> R.raw.cue
        Sound.BALL -> R.raw.ball; Sound.MARK -> R.raw.mark; Sound.WIN -> R.raw.win; Sound.LOSE -> R.raw.lose; Sound.DRAW -> R.raw.draw
    }
}
