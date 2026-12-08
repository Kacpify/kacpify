package com.kacpify.app.player

import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer
import android.media.audiofx.Virtualizer
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import com.kacpify.app.data.local.KacpifySettings
import java.nio.ByteBuffer

/**
 * Real-time stereo-to-mono downmix AudioProcessor for Media3 ExoPlayer.
 * Zero CPU overhead when disabled (bypassed automatically when [monoEnabled] is false).
 */
@OptIn(UnstableApi::class)
class MonoDownmixAudioProcessor : BaseAudioProcessor() {

    @Volatile
    var monoEnabled: Boolean = false

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT || inputAudioFormat.channelCount != 2) {
            return AudioProcessor.AudioFormat.NOT_SET
        }
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining == 0) return
        val out = replaceOutputBuffer(remaining)
        if (!monoEnabled) {
            out.put(inputBuffer)
        } else {
            val frames = remaining / 4
            for (i in 0 until frames) {
                val left = inputBuffer.short.toInt()
                val right = inputBuffer.short.toInt()
                val mixed = ((left + right) / 2).toShort()
                out.putShort(mixed)
                out.putShort(mixed)
            }
            while (inputBuffer.hasRemaining()) {
                out.put(inputBuffer.get())
            }
        }
        out.flip()
    }
}

/**
 * Manages real Android hardware/software audio DSP effects attached to ExoPlayer's `audioSessionId`:
 * - 5-band Parametric Equalizer
 * - Bass Boost (0..1000)
 * - 3D Virtualizer / Spatializer (0..1000)
 * - Loudness Enhancer / Volume Boost + Audio Normalization (0..1000 mB)
 */
class AudioEffectsController {
    private var attachedSessionId: Int = 0
    private var equalizer: Equalizer? = null
    private var bassBoost: BassBoost? = null
    private var virtualizer: Virtualizer? = null
    private var loudnessEnhancer: LoudnessEnhancer? = null
    private var lastSettings: KacpifySettings? = null

    fun attachToSession(audioSessionId: Int) {
        if (audioSessionId == 0 || audioSessionId == attachedSessionId) return
        release()
        attachedSessionId = audioSessionId
        equalizer = runCatching { Equalizer(0, audioSessionId) }.getOrNull()
        bassBoost = runCatching { BassBoost(0, audioSessionId) }.getOrNull()
        virtualizer = runCatching { Virtualizer(0, audioSessionId) }.getOrNull()
        loudnessEnhancer = runCatching { LoudnessEnhancer(audioSessionId) }.getOrNull()
        lastSettings?.let { apply(it) }
    }

    fun apply(settings: KacpifySettings) {
        lastSettings = settings
        if (attachedSessionId == 0) return

        // 1. 5-Band Equalizer
        equalizer?.let { eq ->
            runCatching {
                eq.enabled = settings.eqEnabled
                if (settings.eqEnabled) {
                    val range = eq.bandLevelRange
                    val minMb = range[0].toInt()
                    val maxMb = range[1].toInt()
                    val numBands = eq.numberOfBands.toInt()
                    val targetBands = settings.eqBandLevelsMb
                    for (band in 0 until numBands) {
                        val mappedIdx = ((band.toFloat() / numBands.coerceAtLeast(1)) * targetBands.size)
                            .toInt()
                            .coerceIn(0, targetBands.lastIndex)
                        val level = targetBands[mappedIdx].coerceIn(minMb, maxMb).toShort()
                        eq.setBandLevel(band.toShort(), level)
                    }
                }
            }
        }

        // 2. Bass Boost
        bassBoost?.let { bb ->
            runCatching {
                val strength = settings.bassBoostStrength.coerceIn(0, 1000).toShort()
                bb.enabled = strength > 0
                if (strength > 0) bb.setStrength(strength)
            }
        }

        // 3. 3D Virtualizer
        virtualizer?.let { virt ->
            runCatching {
                val strength = settings.virtualizerStrength.coerceIn(0, 1000).toShort()
                virt.enabled = strength > 0
                if (strength > 0) virt.setStrength(strength)
            }
        }

        // 4. Loudness Enhancer + Audio Normalization
        loudnessEnhancer?.let { le ->
            runCatching {
                val normBoost = if (settings.audioNormalization) 300 else 0
                val totalGainMb = (settings.loudnessEnhancerMb + normBoost).coerceIn(0, 1200)
                le.enabled = totalGainMb > 0
                if (totalGainMb > 0) le.setTargetGain(totalGainMb)
            }
        }
    }

    fun release() {
        runCatching { equalizer?.release() }
        runCatching { bassBoost?.release() }
        runCatching { virtualizer?.release() }
        runCatching { loudnessEnhancer?.release() }
        equalizer = null
        bassBoost = null
        virtualizer = null
        loudnessEnhancer = null
        attachedSessionId = 0
    }
}
