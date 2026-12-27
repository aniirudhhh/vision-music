package com.visionmusic.app.player.automix

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.AudioProcessor.UnhandledAudioFormatException
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Real-time 16-bit PCM DSP processor enabling clean DJ-style bass-swap transitions.
 *
 * Applies two cascaded, click-free biquad filters per channel:
 * - 2-pole RBJ high-pass filter (`20 Hz` flat -> up to `240 Hz` during outgoing/incoming swap)
 * - 2-pole RBJ low-shelf filter (`140 Hz`, `0 dB` flat -> down to `-18 dB` bass duck)
 *
 * Zero heap allocations in `queueInput()`, and exact zero-cost passthrough when neutral.
 */
@OptIn(UnstableApi::class)
class AutoMixAudioProcessor : BaseAudioProcessor() {

    @Volatile
    private var targetHighPassHz: Float = FLAT_HP_HZ

    @Volatile
    private var targetBassGainDb: Float = 0f

    @Volatile
    private var sampleRateHz: Int = 44_100

    private var curHighPassHz: Float = FLAT_HP_HZ
    private var curBassGainDb: Float = 0f
    private var channelCount: Int = 2

    // Biquad states (max 8 channels)
    private val hpZ1 = DoubleArray(8)
    private val hpZ2 = DoubleArray(8)
    private val lsZ1 = DoubleArray(8)
    private val lsZ2 = DoubleArray(8)

    // Coefficients (updated smoothly without allocations)
    private var hpB0 = 1.0; private var hpB1 = 0.0; private var hpB2 = 0.0
    private var hpA1 = 0.0; private var hpA2 = 0.0
    private var lsB0 = 1.0; private var lsB1 = 0.0; private var lsB2 = 0.0
    private var lsA1 = 0.0; private var lsA2 = 0.0
    private var samplesUntilCoeffUpdate = 0

    /** Sets desired bass-swap parameters safely from the main/UI thread. */
    fun setFilterTargets(highPassHz: Float, bassGainDb: Float) {
        targetHighPassHz = highPassHz.coerceIn(FLAT_HP_HZ, 260f)
        targetBassGainDb = bassGainDb.coerceIn(-18f, 0f)
    }

    /** Immediately snaps both filters back to transparent bypass. */
    fun resetFlat() {
        targetHighPassHz = FLAT_HP_HZ
        targetBassGainDb = 0f
        curHighPassHz = FLAT_HP_HZ
        curBassGainDb = 0f
        recomputeCoefficients()
    }

    val isFlat: Boolean
        get() = targetHighPassHz <= FLAT_HP_HZ + 1f &&
            curHighPassHz <= FLAT_HP_HZ + 1f &&
            abs(targetBassGainDb) < 0.08f &&
            abs(curBassGainDb) < 0.08f

    override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT) {
            throw UnhandledAudioFormatException(inputAudioFormat)
        }
        sampleRateHz = inputAudioFormat.sampleRate.coerceAtLeast(8_000)
        channelCount = inputAudioFormat.channelCount.coerceIn(1, 8)
        clearFilterStates()
        recomputeCoefficients()
        return inputAudioFormat
    }

    @Deprecated("Overrides BaseAudioProcessor.onFlush()")
    override fun onFlush() {
        clearFilterStates()
        curHighPassHz = targetHighPassHz
        curBassGainDb = targetBassGainDb
        recomputeCoefficients()
    }

    override fun onReset() {
        clearFilterStates()
        resetFlat()
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining == 0) return

        val out = replaceOutputBuffer(remaining)

        // Exact zero-overhead passthrough when no transition filter is active
        if (isFlat) {
            out.put(inputBuffer)
            out.flip()
            return
        }

        val ch = channelCount
        val bytesPerFrame = ch * 2
        val frames = remaining / bytesPerFrame

        for (f in 0 until frames) {
            if (samplesUntilCoeffUpdate <= 0) {
                curHighPassHz += (targetHighPassHz - curHighPassHz) * SMOOTH_ALPHA
                curBassGainDb += (targetBassGainDb - curBassGainDb) * SMOOTH_ALPHA
                if (abs(targetHighPassHz - curHighPassHz) < 0.4f) curHighPassHz = targetHighPassHz
                if (abs(targetBassGainDb - curBassGainDb) < 0.05f) curBassGainDb = targetBassGainDb
                recomputeCoefficients()
                samplesUntilCoeffUpdate = COEFF_UPDATE_STRIDE
            }
            samplesUntilCoeffUpdate--

            for (c in 0 until ch) {
                val sampleShort = inputBuffer.short
                var x = sampleShort / 32768.0

                // 1. High-pass filter (removes muddy sub-bass during handoff)
                if (curHighPassHz > FLAT_HP_HZ + 1f) {
                    val y = hpB0 * x + hpZ1[c]
                    hpZ1[c] = hpB1 * x - hpA1 * y + hpZ2[c]
                    hpZ2[c] = hpB2 * x - hpA2 * y
                    x = y
                }

                // 2. Low-shelf bass duck (140 Hz)
                if (abs(curBassGainDb) >= 0.08f) {
                    val y = lsB0 * x + lsZ1[c]
                    lsZ1[c] = lsB1 * x - lsA1 * y + lsZ2[c]
                    lsZ2[c] = lsB2 * x - lsA2 * y
                    x = y
                }

                val clamped = (x * 32767.0).toInt().coerceIn(-32768, 32767)
                out.putShort(clamped.toShort())
            }
        }

        // Copy any trailing partial byte defensively
        while (inputBuffer.hasRemaining()) {
            out.put(inputBuffer.get())
        }
        out.flip()
    }

    private fun clearFilterStates() {
        hpZ1.fill(0.0)
        hpZ2.fill(0.0)
        lsZ1.fill(0.0)
        lsZ2.fill(0.0)
        samplesUntilCoeffUpdate = 0
    }

    private fun recomputeCoefficients() {
        val sr = sampleRateHz.toDouble()

        // RBJ 2-pole Butterworth high-pass (Q = 0.7071)
        val hpFreq = curHighPassHz.toDouble().coerceIn(FLAT_HP_HZ.toDouble(), sr * 0.42)
        val hpW0 = 2.0 * PI * hpFreq / sr
        val hpCos = cos(hpW0)
        val hpAlpha = sin(hpW0) / (2.0 * 0.70710678)
        val hpA0 = 1.0 + hpAlpha
        hpB0 = ((1.0 + hpCos) * 0.5) / hpA0
        hpB1 = (-(1.0 + hpCos)) / hpA0
        hpB2 = hpB0
        hpA1 = (-2.0 * hpCos) / hpA0
        hpA2 = (1.0 - hpAlpha) / hpA0

        // RBJ 2-pole low-shelf @ 140 Hz (gentle musical slope S = 0.85)
        val a = 10.0.pow(curBassGainDb.toDouble() / 40.0)
        val lsFreq = 140.0.coerceAtMost(sr * 0.4)
        val lsW0 = 2.0 * PI * lsFreq / sr
        val lsCos = cos(lsW0)
        val lsSin = sin(lsW0)
        val lsAlpha = (lsSin / 2.0) * sqrt((a + 1.0 / a) * (1.0 / 0.85 - 1.0) + 2.0)
        val twoSqrtAAlpha = 2.0 * sqrt(a) * lsAlpha
        val lsA0 = (a + 1.0) + (a - 1.0) * lsCos + twoSqrtAAlpha
        lsB0 = (a * ((a + 1.0) - (a - 1.0) * lsCos + twoSqrtAAlpha)) / lsA0
        lsB1 = (2.0 * a * ((a - 1.0) - (a + 1.0) * lsCos)) / lsA0
        lsB2 = (a * ((a + 1.0) - (a - 1.0) * lsCos - twoSqrtAAlpha)) / lsA0
        lsA1 = (-2.0 * ((a - 1.0) + (a + 1.0) * lsCos)) / lsA0
        lsA2 = ((a + 1.0) + (a - 1.0) * lsCos - twoSqrtAAlpha) / lsA0
    }

    companion object {
        const val FLAT_HP_HZ = 20f
        private const val COEFF_UPDATE_STRIDE = 32
        private const val SMOOTH_ALPHA = 0.14f
    }
}
