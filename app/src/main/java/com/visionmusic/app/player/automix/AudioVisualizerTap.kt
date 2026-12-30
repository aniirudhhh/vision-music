package com.visionmusic.app.player.automix

import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

enum class MiniPlayerVisualizerStyle(
    val id: String,
    val label: String,
    val subtitle: String,
) {
    CENTER_BARS("bars", "Center Bars", "Symmetrical live bars across the pill"),
    LIQUID_SPECTRUM("prism", "Liquid Spectrum", "Mirrored fluid spline with glowing crests"),
    SPLIT_PRISM("shards", "Split Prism", "Italic floating DJ blades with crisp edges"),
    STARLIGHT_EQ("ember", "Starlight EQ", "Fine needles topped with glowing pearl tips"),
    OSCILLOSCOPE("scope", "Oscilloscope", "Studio phosphor trace reacting to the mix"),
    PULSE_RIPPLES("radar", "Pulse Ripples", "Concentric bass shockwaves from both sides"),
    RIBBON_WAVE("wave", "Ribbon Wave", "Silky overlapping harmonic waves"),
    HORIZON_EQ("floor", "Horizon EQ", "Bottom-up equalizer with floating peaks"),
    DOT_MATRIX("dots", "Dot Matrix", "Minimal LED dot columns pulsing cleanly"),
    AURORA_PULSE("glow", "Aurora Pulse", "Soft drifting glow orbs on bass & mids");

    companion object {
        fun fromId(id: String?): MiniPlayerVisualizerStyle =
            entries.firstOrNull { it.id == id } ?: CENTER_BARS
    }
}

/**
 * Lightweight, zero-allocation real-time PCM spectrum tap for the MiniPlayer Beta visualizer.
 *
 * Reads directly from `AutoMixAudioProcessor`'s 16-bit PCM buffer without modifying buffer
 * position/limit, requires zero permissions (`RECORD_AUDIO` not needed), and skips all work
 * whenever the feature toggle is off or no visible UI consumer is attached.
 */
object AudioVisualizerTap {
    const val BAR_COUNT = 32
    private const val FFT_SIZE = 256
    private const val HALF_FFT = FFT_SIZE / 2
    private const val HOP_SIZE = 128

    @Volatile
    private var enabled: Boolean = true

    private val consumerCount = AtomicInteger(0)

    val isActive: Boolean
        get() = enabled && consumerCount.get() > 0

    @Volatile
    var barsVersion: Int = 0
        private set

    // Double-buffered zero-alloc output bars (audio thread writes, UI thread reads)
    private val publishedBars = FloatArray(BAR_COUNT)

    // Audio-thread-only DSP state
    private val monoRing = FloatArray(FFT_SIZE)
    private var ringWritePos = 0
    private var samplesSinceFft = 0
    private var downsampleAccum = 0f
    private var downsampleCount = 0
    private var runningPeak = 0.14f

    private val hann = FloatArray(FFT_SIZE) { i ->
        (0.5 - 0.5 * cos(2.0 * PI * i / (FFT_SIZE - 1))).toFloat()
    }
    private val re = FloatArray(FFT_SIZE)
    private val im = FloatArray(FFT_SIZE)
    private val mag = FloatArray(HALF_FFT)

    // Precomputed bit-reversal & twiddle tables for 256-point radix-2 FFT
    private val bitRev = IntArray(FFT_SIZE).also { table ->
        val bits = 8 // log2(256)
        for (i in 0 until FFT_SIZE) {
            var x = i
            var r = 0
            repeat(bits) {
                r = (r shl 1) or (x and 1)
                x = x ushr 1
            }
            table[i] = r
        }
    }

    // Center-out symmetrical log-frequency mapping so BOTH left and right ends stay evenly energetic
    private val halfBars = BAR_COUNT / 2
    private val bandStart = IntArray(halfBars)
    private val bandEnd = IntArray(halfBars)

    init {
        val minBin = 1.0
        val maxBin = 104.0
        for (i in 0 until halfBars) {
            val t0 = i.toDouble() / halfBars.toDouble()
            val t1 = (i + 1).toDouble() / halfBars.toDouble()
            val lo = (minBin * (maxBin / minBin).pow(t0)).toInt().coerceIn(1, HALF_FFT - 2)
            val hi = (minBin * (maxBin / minBin).pow(t1)).toInt().coerceIn(lo + 1, HALF_FFT - 1)
            bandStart[i] = lo
            bandEnd[i] = hi
        }
    }

    fun setEnabled(value: Boolean) {
        enabled = value
        if (!value) {
            resetBars()
        }
    }

    fun acquireConsumer() {
        consumerCount.incrementAndGet()
    }

    fun releaseConsumer() {
        val left = consumerCount.decrementAndGet()
        if (left <= 0) {
            consumerCount.set(0)
            resetBars()
        }
    }

    fun resetBars() {
        for (i in 0 until BAR_COUNT) publishedBars[i] = 0f
        barsVersion++
    }

    /** Copies latest normalized bar magnitudes (0f..1f) into [out] without allocating. */
    fun readBars(out: FloatArray) {
        val n = minOf(out.size, BAR_COUNT)
        for (i in 0 until n) out[i] = publishedBars[i]
    }

    /**
     * Reads interleaved 16-bit PCM samples from [buffer] WITHOUT changing its position/limit.
     * Safe to call directly inside `AutoMixAudioProcessor.queueInput()`.
     */
    fun ingestPcm16(buffer: ByteBuffer, channelCount: Int, sampleRateHz: Int) {
        if (!isActive) return
        val ch = channelCount.coerceAtLeast(1)
        val strideBytes = ch * 2
        val startPos = buffer.position()
        val endPos = buffer.limit()
        if (endPos - startPos < strideBytes) return

        // Downsample 44.1/48 kHz -> ~11-12 kHz for crisp vocal/bass/snare focus across 256 bins
        val decimate = if (sampleRateHz >= 32_000) 4 else 2
        var byteIdx = startPos
        while (byteIdx + strideBytes <= endPos) {
            var mono = 0f
            for (c in 0 until ch) {
                mono += buffer.getShort(byteIdx + c * 2) / 32768f
            }
            mono /= ch.toFloat()
            downsampleAccum += mono
            downsampleCount++
            if (downsampleCount >= decimate) {
                val sample = downsampleAccum / decimate.toFloat()
                downsampleAccum = 0f
                downsampleCount = 0
                monoRing[ringWritePos] = sample
                ringWritePos = (ringWritePos + 1) % FFT_SIZE
                samplesSinceFft++
                if (samplesSinceFft >= HOP_SIZE) {
                    samplesSinceFft = 0
                    computeSpectrum()
                }
            }
            byteIdx += strideBytes
        }
    }

    private fun computeSpectrum() {
        // Load Hann-windowed samples in bit-reversed order
        for (i in 0 until FFT_SIZE) {
            val src = (ringWritePos + i) % FFT_SIZE
            val dst = bitRev[i]
            re[dst] = monoRing[src] * hann[i]
            im[dst] = 0f
        }

        // Iterative in-place radix-2 Cooley-Tukey FFT
        var size = 2
        while (size <= FFT_SIZE) {
            val half = size ushr 1
            val angleStep = -2.0 * PI / size
            val wStepR = cos(angleStep).toFloat()
            val wStepI = sin(angleStep).toFloat()
            var start = 0
            while (start < FFT_SIZE) {
                var wr = 1f
                var wi = 0f
                for (k in 0 until half) {
                    val even = start + k
                    val odd = even + half
                    val tr = wr * re[odd] - wi * im[odd]
                    val ti = wr * im[odd] + wi * re[odd]
                    re[odd] = re[even] - tr
                    im[odd] = im[even] - ti
                    re[even] += tr
                    im[even] += ti
                    val nextWr = wr * wStepR - wi * wStepI
                    wi = wr * wStepI + wi * wStepR
                    wr = nextWr
                }
                start += size
            }
            size = size shl 1
        }

        for (i in 1 until HALF_FFT) {
            mag[i] = sqrt(re[i] * re[i] + im[i] * im[i]) / (FFT_SIZE * 0.5f)
        }

        // Extract 16 log-spaced bands with subtle perceptual treble tilt
        var framePeak = 0.001f
        val rawCenter = FloatArrayHolder.tempHalf
        for (i in 0 until halfBars) {
            var sum = 0f
            val lo = bandStart[i]
            val hi = bandEnd[i]
            for (b in lo until hi) sum += mag[b]
            val avg = sum / max(1, hi - lo).toFloat()
            val tilt = 1f + 1.55f * (i.toFloat() / (halfBars - 1).toFloat())
            val weighted = (avg * tilt).coerceAtLeast(0f)
            rawCenter[i] = weighted
            if (weighted > framePeak) framePeak = weighted
        }

        // Slow musical AGC so both quiet songs & loud masters feel equally alive
        runningPeak = max(runningPeak * 0.992f, max(framePeak, 0.05f))

        // Map symmetrically from center (low bass) outward to both left and right edges (mids/highs)
        for (i in 0 until halfBars) {
            val norm = (rawCenter[i] / runningPeak).coerceIn(0f, 1.35f)
            // Log-compressed perceptual lift for crisp movement on smaller peaks
            val shaped = (ln(1f + norm * 4.2f) / ln(5.2f)).coerceIn(0f, 1f).pow(0.85f)
            val leftIdx = halfBars - 1 - i
            val rightIdx = halfBars + i
            // Gentle micro-asymmetry so left & right feel organic rather than robotic
            publishedBars[leftIdx] = shaped
            publishedBars[rightIdx] = (shaped * 0.96f + rawCenter[(i + 1).coerceAtMost(halfBars - 1)] / runningPeak * 0.04f).coerceIn(0f, 1f)
        }
        barsVersion++
    }

    private object FloatArrayHolder {
        val tempHalf = FloatArray(BAR_COUNT / 2)
    }
}
