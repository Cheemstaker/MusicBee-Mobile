package com.musicbee.mobile.player

import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import com.musicbee.mobile.data.model.EqualizerState
import kotlin.math.roundToInt

/**
 * Bridges MusicBee's 10-band Equalizer & Bass Boost UI to Android's native AudioFX hardware DSP.
 */
class AudioEqualizerController {

    private var equalizer: Equalizer? = null
    private var bassBoost: BassBoost? = null

    fun attachToSession(audioSessionId: Int, initialState: EqualizerState) {
        release()
        if (audioSessionId == 0) return
        try {
            equalizer = Equalizer(0, audioSessionId).apply {
                enabled = initialState.enabled
            }
            bassBoost = BassBoost(0, audioSessionId).apply {
                enabled = initialState.enabled
            }
            applyState(initialState)
        } catch (_: Exception) {
            // Some emulators or devices restrict AudioFX sessions
        }
    }

    fun applyState(state: EqualizerState) {
        try {
            equalizer?.let { eq ->
                eq.enabled = state.enabled
                val hwBands = eq.numberOfBands.toInt()
                val range = eq.bandLevelRange
                val minLevel = range[0].toInt()
                val maxLevel = range[1].toInt()

                for (hwBand in 0 until hwBands) {
                    // Map hardware band index proportionally across the 10 MusicBee bands
                    val mappedIdx = ((hwBand.toFloat() / hwBands.coerceAtLeast(1)) * state.bandLevelsDb.size)
                        .toInt()
                        .coerceIn(0, state.bandLevelsDb.lastIndex)
                    val targetMb = ((state.bandLevelsDb[mappedIdx] + state.preampDb) * 100f).roundToInt()
                    val clamped = targetMb.coerceIn(minLevel, maxLevel).toShort()
                    eq.setBandLevel(hwBand.toShort(), clamped)
                }
            }

            bassBoost?.let { bb ->
                bb.enabled = state.enabled && state.bassBoostStrength > 0.01f
                if (bb.strengthSupported) {
                    val strength = (state.bassBoostStrength * 1000f).roundToInt().coerceIn(0, 1000).toShort()
                    bb.setStrength(strength)
                }
            }
        } catch (_: Exception) {
            // Ignore transient DSP errors when audio session restarts
        }
    }

    fun release() {
        try {
            equalizer?.release()
        } catch (_: Exception) {
        }
        try {
            bassBoost?.release()
        } catch (_: Exception) {
        }
        equalizer = null
        bassBoost = null
    }
}
