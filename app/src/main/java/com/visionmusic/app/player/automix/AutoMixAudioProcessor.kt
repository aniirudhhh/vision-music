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
 * Real-time 16-bit PCM DSP processor enabling pro DJ-style transitions:
 * - Click-free 2-pole RBJ high-pass filter (`20 Hz` flat → up to `240 Hz`)
 * - Click-free 2-pole RBJ low-shelf bass duck (`140 Hz`, `0 dB` → `-18 dB`)
 * - Click-free 2-pole RBJ low-pass filter (`20 kHz` open → `900 Hz` warm tail)
 * - Optional tempo-synced feedback **Echo Out** delay ring (allocated off the audio thread)
 *
 * Zero heap allocations inside `queueInput()`, and exact zero-cost passthrough when neutral.
 */
@OptIn(UnstableApi::class)
class AutoMixAudioProcessor : BaseAudioProcessor() {

    @Volatile
    private var targetHighPassHz: Float = FLAT_HP_HZ

    @Volatile
    private var targetLowPassHz: Float = OPEN_LP_HZ

    @Volatile
    private var targetBassGainDb: Float = 0f

    @Volatile
    private var sampleRateHz: Int = 44_100

    @Volatile
    private var formatChannels: Int = 2

    private var curHighPassHz: Float = FLAT_HP_HZ
    private var curLowPassHz: Float = OPEN_LP_HZ
    private var curBassGainDb: Float = 0f
    private var channelCount: Int = 2

    // Biquad states (max 8 channels)
    private val hpZ1 = DoubleArray(8)
    private val hpZ2 = DoubleArray(8)
    private val lsZ1 = DoubleArray(8)
    private val lsZ2 = DoubleArray(8)
    private val lpZ1 = DoubleArray(8)
    private val lpZ2 = DoubleArray(8)

    // Coefficients
    private var hpB0 = 1.0; private var hpB1 = 0.0; private var hpB2 = 0.0
    private var hpA1 = 0.0; private var hpA2 = 0.0
    private var lsB0 = 1.0; private var lsB1 = 0.0; private var lsB2 = 0.0
    private var lsA1 = 0.0; private var lsA2 = 0.0
    private var lpB0 = 1.0; private var lpB1 = 0.0; private var lpB2 = 0.0
    private var lpA1 = 0.0; private var lpA2 = 0.0
    private var samplesUntilCoeffUpdate = 0

    // Optional Echo Out feedback delay ring (allocated off the audio thread inside setEchoOut)
    @Volatile private var echoEngaged = false
    @Volatile private var echoTargetSend = 0f
    @Volatile private var echoSeconds = 0f
    @Volatile private var echoGeneration = 0
    @Volatile private var pendingEchoRing: FloatArray? = null

    private var echoRing = FloatArray(0)
    private var echoSeenGeneration = 0
    private var echoDelayFrames = 0
    private var echoPos = 0
    private var echoSend = 0f
    private val echoLpState = FloatArray(8)

    // Optional live visualizer tap (zero overhead when null or inactive)
    @Volatile
    var visualizerTap: AudioVisualizerTap? = null

    /** Sets desired transition filter parameters safely from the main thread. */
    fun setFilterTargets(
        highPassHz: Float,
        bassGainDb: Float,
        lowPassHz: Float = OPEN_LP_HZ,
    ) {
        targetHighPassHz = highPassHz.coerceIn(FLAT_HP_HZ, 260f)
        targetBassGainDb = bassGainDb.coerceIn(-18f, 0f)
        targetLowPassHz = lowPassHz.coerceIn(750f, OPEN_LP_HZ)
    }

    /** Engages a darkening tempo-synced Echo Out delay tail on the outgoing track. */
    fun setEchoOut(delaySeconds: Float, send: Float) {
        val clampedDelay = delaySeconds.coerceIn(0.18f, MAX_ECHO_SECONDS)
        if (abs(clampedDelay - echoSeconds) > 0.02f || !echoEngaged) {
            val sr = sampleRateHz.coerceAtLeast(8_000)
            val ch = formatChannels.coerceIn(1, 8)
            val needed = (clampedDelay * sr).toInt() * ch
            if (needed > echoRing.size) {
                pendingEchoRing = FloatArray(needed)
            }
            echoSeconds = clampedDelay
            echoGeneration++
        }
        echoTargetSend = send.coerceIn(0f, 0.55f)
        echoEngaged = true
    }

    /** Cleanly disengages Echo Out so the ring doesn't bleed into the next song. */
    fun parkEcho() {
        echoEngaged = false
        echoTargetSend = 0f
        echoSend = 0f
    }

    /** Immediately snaps all filters & echo back to transparent bypass. */
    fun resetFlat() {
        targetHighPassHz = FLAT_HP_HZ
        targetLowPassHz = OPEN_LP_HZ
        targetBassGainDb = 0f
        curHighPassHz = FLAT_HP_HZ
        curLowPassHz = OPEN_LP_HZ
        curBassGainDb = 0f
        parkEcho()
        recomputeCoefficients()
    }

    val isFlat: Boolean
        get() = targetHighPassHz <= FLAT_HP_HZ + 1f &&
            curHighPassHz <= FLAT_HP_HZ + 1f &&
            targetLowPassHz >= OPEN_LP_HZ - 100f &&
            curLowPassHz >= OPEN_LP_HZ - 100f &&
            abs(targetBassGainDb) < 0.08f &&
            abs(curBassGainDb) < 0.08f &&
            !echoEngaged &&
            echoSend < 0.005f

    override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT) {
            throw UnhandledAudioFormatException(inputAudioFormat)
        }
        sampleRateHz = inputAudioFormat.sampleRate.coerceAtLeast(8_000)
        channelCount = inputAudioFormat.channelCount.coerceIn(1, 8)
        formatChannels = channelCount
        clearStates()
        recomputeCoefficients()
        return inputAudioFormat
    }

    @Deprecated("Overrides BaseAudioProcessor.onFlush()")
    override fun onFlush() {
        clearStates()
        curHighPassHz = targetHighPassHz
        curLowPassHz = targetLowPassHz
        curBassGainDb = targetBassGainDb
        recomputeCoefficients()
    }

    override fun onReset() {
        clearStates()
        resetFlat()
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining == 0) return

        val out = replaceOutputBuffer(remaining)

        // Tap live PCM for Beta MiniPlayer visualizer without disturbing buffer position/limit
        val tap = visualizerTap
        if (tap != null && tap.isActive) {
            tap.ingestPcm16(inputBuffer, channelCount, sampleRateHz)
        }

        // Adopt pre-allocated echo ring off-thread without ever allocating inside queueInput
        val pending = pendingEchoRing
        if (pending != null) {
            echoRing = pending
            pendingEchoRing = null
        }
        val gen = echoGeneration
        if (gen != echoSeenGeneration) {
            echoSeenGeneration = gen
            echoDelayFrames = ((echoSeconds * sampleRateHz).toInt())
                .coerceIn(1, (echoRing.size / channelCount.coerceAtLeast(1)).coerceAtLeast(1))
            if (echoRing.isNotEmpty()) echoRing.fill(0f)
            echoLpState.fill(0f)
            echoPos = 0
        }

        // Exact zero-overhead passthrough when idle
        if (isFlat) {
            out.put(inputBuffer)
            out.flip()
            return
        }

        val ch = channelCount
        val bytesPerFrame = ch * 2
        val frames = remaining / bytesPerFrame
        val useEcho = (echoEngaged || echoSend >= 0.005f) && echoDelayFrames > 0 && echoRing.size >= echoDelayFrames * ch

        for (f in 0 until frames) {
            if (samplesUntilCoeffUpdate <= 0) {
                curHighPassHz += (targetHighPassHz - curHighPassHz) * SMOOTH_ALPHA
                curLowPassHz += (targetLowPassHz - curLowPassHz) * SMOOTH_ALPHA
                curBassGainDb += (targetBassGainDb - curBassGainDb) * SMOOTH_ALPHA
                echoSend += (echoTargetSend - echoSend) * SMOOTH_ALPHA
                if (abs(targetHighPassHz - curHighPassHz) < 0.4f) curHighPassHz = targetHighPassHz
                if (abs(targetLowPassHz - curLowPassHz) < 60f) curLowPassHz = targetLowPassHz
                if (abs(targetBassGainDb - curBassGainDb) < 0.05f) curBassGainDb = targetBassGainDb
                if (abs(echoTargetSend - echoSend) < 0.004f) echoSend = echoTargetSend
                recomputeCoefficients()
                samplesUntilCoeffUpdate = COEFF_UPDATE_STRIDE
            }
            samplesUntilCoeffUpdate--

            val ringBase = echoPos * ch
            for (c in 0 until ch) {
                var x = inputBuffer.short / 32768.0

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

                // 3. Warm low-pass sweep (optional darkening tail)
                if (curLowPassHz < OPEN_LP_HZ - 100f) {
                    val y = lpB0 * x + lpZ1[c]
                    lpZ1[c] = lpB1 * x - lpA1 * y + lpZ2[c]
                    lpZ2[c] = lpB2 * x - lpA2 * y
                    x = y
                }

                // 4. Darkening feedback Echo Out
                if (useEcho) {
                    val delayed = echoRing[ringBase + c]
                    // 1-pole darkening filter inside feedback loop so each repeat sounds warmer
                    val warm = echoLpState[c] + 0.34f * (delayed - echoLpState[c])
                    echoLpState[c] = warm
                    echoRing[ringBase + c] = (x.toFloat() * echoSend + warm * ECHO_FEEDBACK).coerceIn(-1f, 1f)
                    x += warm * ECHO_WET_GAIN
                }

                val clamped = (x * 32767.0).toInt().coerceIn(-32768, 32767)
                out.putShort(clamped.toShort())
            }
            if (useEcho) {
                echoPos = (echoPos + 1) % echoDelayFrames
            }
        }

        while (inputBuffer.hasRemaining()) {
            out.put(inputBuffer.get())
        }
        out.flip()
    }

    private fun clearStates() {
        hpZ1.fill(0.0); hpZ2.fill(0.0)
        lsZ1.fill(0.0); lsZ2.fill(0.0)
        lpZ1.fill(0.0); lpZ2.fill(0.0)
        echoLpState.fill(0f)
        if (echoRing.isNotEmpty()) echoRing.fill(0f)
        echoPos = 0
        samplesUntilCoeffUpdate = 0
    }

    private fun recomputeCoefficients() {
        val sr = sampleRateHz.toDouble()

        // High-pass (Butterworth Q = 0.7071)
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

        // Low-pass (Butterworth Q = 0.7071)
        val lpFreq = curLowPassHz.toDouble().coerceIn(750.0, sr * 0.45)
        val lpW0 = 2.0 * PI * lpFreq / sr
        val lpCos = cos(lpW0)
        val lpAlpha = sin(lpW0) / (2.0 * 0.70710678)
        val lpA0 = 1.0 + lpAlpha
        lpB0 = ((1.0 - lpCos) * 0.5) / lpA0
        lpB1 = (1.0 - lpCos) / lpA0
        lpB2 = lpB0
        lpA1 = (-2.0 * lpCos) / lpA0
        lpA2 = (1.0 - lpAlpha) / lpA0

        // Low-shelf @ 140 Hz (gentle musical slope S = 0.85)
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
        const val OPEN_LP_HZ = 20_000f
        private const val MAX_ECHO_SECONDS = 0.85f
        private const val ECHO_FEEDBACK = 0.42f
        private const val ECHO_WET_GAIN = 0.58f
        private const val COEFF_UPDATE_STRIDE = 32
        private const val SMOOTH_ALPHA = 0.14f
    }
}
