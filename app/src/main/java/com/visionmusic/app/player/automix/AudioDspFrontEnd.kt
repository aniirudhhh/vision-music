package com.visionmusic.app.player.automix

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.ln1p
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToLong
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Pure-Kotlin DSP front-ends matching the exact feature contracts expected by the optional
 * on-device ONNX models (zero C++ / NDK required):
 *
 * - [computeBeatMelSpectrogram]: `22,050 Hz` mono, `n_fft=1024`, `hop=441` (50 fps),
 *   periodic Hann, reflect padding, `normalized=True`, 128 Slaney-scale triangular mels
 *   (`30 Hz..11 kHz`, `norm=None`), `log1p(1000 * max(e, 1e-10))`.
 * - [computeVocalStft]: `44,100 Hz` planar stereo, `n_fft=4096`, `hop=1024`,
 *   periodic Hann, reflect padding, `normalized=False` raw magnitude, bin-major layout
 *   `[channel][bin][frame]`.
 * - [resample]: Blackman-windowed sinc polyphase resampler for arbitrary integer rate ratios.
 */
object AudioDspFrontEnd {
    const val BEAT_SAMPLE_RATE = 22_050
    const val BEAT_FFT_SIZE = 1024
    const val BEAT_HOP = 441
    const val BEAT_MELS = 128
    const val BEAT_FPS = BEAT_SAMPLE_RATE.toDouble() / BEAT_HOP

    const val VOCAL_SAMPLE_RATE = 44_100
    const val VOCAL_FFT_SIZE = 4096
    const val VOCAL_HOP = 1024
    const val VOCAL_BINS = VOCAL_FFT_SIZE / 2 + 1
    const val VOCAL_FPS = VOCAL_SAMPLE_RATE.toDouble() / VOCAL_HOP

    private const val BEAT_MIN_HZ = 30.0
    private const val BEAT_MAX_HZ = 11_000.0
    private const val BEAT_LOG_MULT = 1000.0
    private const val BEAT_FLOOR = 1e-10
    private const val RESAMPLER_ZERO_CROSSINGS = 10

    data class MelResult(val values: FloatArray, val frames: Int, val mels: Int = BEAT_MELS)
    data class StftResult(val values: FloatArray, val frames: Int, val bins: Int = VOCAL_BINS)

    /** Cached reusable radix-2 Cooley-Tukey FFT plan. */
    private class Radix2Fft(val size: Int) {
        private val bitRev = IntArray(size)
        private val cosTable = DoubleArray(size / 2)
        private val sinTable = DoubleArray(size / 2)

        init {
            val bits = Integer.numberOfTrailingZeros(size)
            for (i in 0 until size) {
                var x = i
                var r = 0
                for (b in 0 until bits) {
                    r = (r shl 1) or (x and 1)
                    x = x ushr 1
                }
                bitRev[i] = r
            }
            for (k in 0 until size / 2) {
                val angle = -2.0 * PI * k / size
                cosTable[k] = cos(angle)
                sinTable[k] = sin(angle)
            }
        }

        fun forward(real: DoubleArray, imag: DoubleArray) {
            for (i in 0 until size) {
                val j = bitRev[i]
                if (i < j) {
                    val tr = real[i]; real[i] = real[j]; real[j] = tr
                    val ti = imag[i]; imag[i] = imag[j]; imag[j] = ti
                }
            }
            var len = 2
            while (len <= size) {
                val half = len ushr 1
                val step = size / len
                var start = 0
                while (start < size) {
                    var k = 0
                    for (offset in 0 until half) {
                        val i = start + offset
                        val j = i + half
                        val wr = cosTable[k]
                        val wi = sinTable[k]
                        val rj = real[j]
                        val ij = imag[j]
                        val tr = rj * wr - ij * wi
                        val ti = rj * wi + ij * wr
                        real[j] = real[i] - tr
                        imag[j] = imag[i] - ti
                        real[i] += tr
                        imag[i] += ti
                        k += step
                    }
                    start += len
                }
                len = len shl 1
            }
        }
    }

    private class MelFilter(val firstBin: Int, val weights: DoubleArray)

    private val beatFft by lazy { Radix2Fft(BEAT_FFT_SIZE) }
    private val vocalFft by lazy { Radix2Fft(VOCAL_FFT_SIZE) }
    private val beatHann by lazy { periodicHann(BEAT_FFT_SIZE) }
    private val vocalHann by lazy { periodicHann(VOCAL_FFT_SIZE) }
    private val beatMelFilters by lazy { buildSlaneyMelFilters(BEAT_SAMPLE_RATE.toDouble()) }

    private fun periodicHann(size: Int): DoubleArray = DoubleArray(size) { i ->
        0.5 - 0.5 * cos(2.0 * PI * i / size)
    }

    private fun hzToSlaneyMel(hz: Double): Double {
        val fSp = 200.0 / 3.0
        val minLogHz = 1000.0
        val minLogMel = minLogHz / fSp
        val logStep = ln(6.4) / 27.0
        return if (hz >= minLogHz) minLogMel + ln(hz / minLogHz) / logStep else hz / fSp
    }

    private fun slaneyMelToHz(mel: Double): Double {
        val fSp = 200.0 / 3.0
        val minLogHz = 1000.0
        val minLogMel = minLogHz / fSp
        val logStep = ln(6.4) / 27.0
        return if (mel >= minLogMel) minLogHz * exp(logStep * (mel - minLogMel)) else fSp * mel
    }

    private fun buildSlaneyMelFilters(sampleRate: Double): Array<MelFilter> {
        val bins = BEAT_FFT_SIZE / 2 + 1
        val melMin = hzToSlaneyMel(BEAT_MIN_HZ)
        val melMax = hzToSlaneyMel(BEAT_MAX_HZ)
        val edges = DoubleArray(BEAT_MELS + 2) { i ->
            slaneyMelToHz(melMin + (melMax - melMin) * i / (BEAT_MELS + 1))
        }
        return Array(BEAT_MELS) { mel ->
            val left = edges[mel]
            val center = edges[mel + 1]
            val right = edges[mel + 2]
            val first = max(0, floor(left * BEAT_FFT_SIZE / sampleRate).toInt())
            val last = min(bins - 1, ceil(right * BEAT_FFT_SIZE / sampleRate).toInt())
            if (last < first) {
                MelFilter(0, DoubleArray(0))
            } else {
                val weights = DoubleArray(last - first + 1) { idx ->
                    val bin = first + idx
                    val hz = bin * sampleRate / BEAT_FFT_SIZE
                    val rising = if (center > left) (hz - left) / (center - left) else 0.0
                    val falling = if (right > center) (right - hz) / (right - center) else 0.0
                    max(0.0, min(rising, falling))
                }
                MelFilter(first, weights)
            }
        }
    }

    private fun reflectPad(input: FloatArray, pad: Int): FloatArray {
        val out = FloatArray(input.size + pad * 2)
        for (i in 0 until pad) {
            out[i] = input[pad - i]
        }
        input.copyInto(out, destinationOffset = pad)
        val lastIdx = input.size - 1
        for (i in 0 until pad) {
            out[pad + input.size + i] = input[lastIdx - 1 - i]
        }
        return out
    }

    fun computeBeatMelSpectrogram(monoAt22050: FloatArray): MelResult? {
        val pad = BEAT_FFT_SIZE / 2
        if (monoAt22050.size <= pad + 1) return null
        val padded = reflectPad(monoAt22050, pad)
        if (padded.size < BEAT_FFT_SIZE) return null

        val frames = (padded.size - BEAT_FFT_SIZE) / BEAT_HOP + 1
        val values = FloatArray(frames * BEAT_MELS)
        val bins = BEAT_FFT_SIZE / 2 + 1
        val norm = sqrt(BEAT_FFT_SIZE.toDouble())
        val real = DoubleArray(BEAT_FFT_SIZE)
        val imag = DoubleArray(BEAT_FFT_SIZE)
        val mag = DoubleArray(bins)

        for (frame in 0 until frames) {
            val start = frame * BEAT_HOP
            for (i in 0 until BEAT_FFT_SIZE) {
                real[i] = padded[start + i] * beatHann[i]
                imag[i] = 0.0
            }
            beatFft.forward(real, imag)
            for (bin in 0 until bins) {
                val r = real[bin]
                val im = imag[bin]
                mag[bin] = sqrt(r * r + im * im) / norm
            }
            val rowOffset = frame * BEAT_MELS
            for (mel in 0 until BEAT_MELS) {
                val f = beatMelFilters[mel]
                var energy = 0.0
                val w = f.weights
                for (j in w.indices) {
                    energy += mag[f.firstBin + j] * w[j]
                }
                values[rowOffset + mel] = ln1p(BEAT_LOG_MULT * max(energy, BEAT_FLOOR)).toFloat()
            }
        }
        return MelResult(values, frames)
    }

    /**
     * Computes bin-major stereo STFT magnitude `[2][2049][frames]` matching `open-unmix`'s
     * `TorchSTFT(n_fft=4096, hop=1024, center=True, normalized=False)`.
     */
    fun computeVocalStft(leftAt44100: FloatArray, rightAt44100: FloatArray): StftResult? {
        val pad = VOCAL_FFT_SIZE / 2
        if (leftAt44100.size <= pad + 1 || rightAt44100.size != leftAt44100.size) return null
        val paddedL = reflectPad(leftAt44100, pad)
        val paddedR = reflectPad(rightAt44100, pad)
        if (paddedL.size < VOCAL_FFT_SIZE) return null

        val frames = (paddedL.size - VOCAL_FFT_SIZE) / VOCAL_HOP + 1
        val values = FloatArray(2 * VOCAL_BINS * frames)
        val real = DoubleArray(VOCAL_FFT_SIZE)
        val imag = DoubleArray(VOCAL_FFT_SIZE)
        val channels = arrayOf(paddedL, paddedR)

        for (ch in 0..1) {
            val src = channels[ch]
            val chBase = ch * VOCAL_BINS * frames
            for (frame in 0 until frames) {
                val start = frame * VOCAL_HOP
                for (i in 0 until VOCAL_FFT_SIZE) {
                    real[i] = src[start + i] * vocalHann[i]
                    imag[i] = 0.0
                }
                vocalFft.forward(real, imag)
                for (bin in 0 until VOCAL_BINS) {
                    val r = real[bin]
                    val im = imag[bin]
                    values[chBase + bin * frames + frame] = sqrt(r * r + im * im).toFloat()
                }
            }
        }
        return StftResult(values, frames)
    }

    private fun gcd(a: Long, b: Long): Long {
        var x = abs(a)
        var y = abs(b)
        while (y != 0L) {
            val t = x % y
            x = y
            y = t
        }
        return x
    }

    private fun sinc(x: Double): Double {
        if (abs(x) < 1e-12) return 1.0
        val px = PI * x
        return sin(px) / px
    }

    private fun blackman(pos: Double): Double =
        0.42 - 0.5 * cos(2.0 * PI * pos) + 0.08 * cos(4.0 * PI * pos)

    /** Band-limited Blackman-windowed sinc resampler (fast polyphase table for standard audio rates). */
    fun resample(input: FloatArray, inputRate: Int, outputRate: Int): FloatArray {
        if (input.isEmpty() || inputRate <= 0 || outputRate <= 0) return FloatArray(0)
        if (inputRate == outputRate) return input

        val div = gcd(inputRate.toLong(), outputRate.toLong())
        val up = (outputRate / div).toInt()
        val down = (inputRate / div).toInt()

        if (up in 1..1024) {
            val ratio = up.toDouble() / down.toDouble()
            val cutoff = 0.5 * min(1.0, ratio)
            val halfWidth = RESAMPLER_ZERO_CROSSINGS / (2.0 * cutoff)
            val reach = ceil(halfWidth).toInt() + 1
            val taps = reach * 2 + 1
            val weights = FloatArray(up * taps)

            for (phase in 0 until up) {
                val frac = phase.toDouble() / up.toDouble()
                var sum = 0.0
                val row = DoubleArray(taps)
                for (k in 0 until taps) {
                    val off = abs(frac - (k - reach))
                    val w = if (off >= halfWidth) 0.0 else {
                        2.0 * cutoff * sinc(2.0 * cutoff * off) * blackman((off + halfWidth) / (2.0 * halfWidth))
                    }
                    row[k] = w
                    sum += w
                }
                val base = phase * taps
                val inv = if (sum != 0.0) 1.0 / sum else 0.0
                for (k in 0 until taps) weights[base + k] = (row[k] * inv).toFloat()
            }

            val outCount = floor(input.size * ratio).toInt().coerceAtLeast(0)
            val out = FloatArray(outCount)
            val size = input.size
            for (i in 0 until outCount) {
                val pos = i.toLong() * down
                val whole = (pos / up).toInt()
                val phase = (pos % up).toInt()
                val base = phase * taps
                val first = whole - reach
                if (first >= 0 && first + taps <= size) {
                    var acc = 0f
                    for (k in 0 until taps) acc += weights[base + k] * input[first + k]
                    out[i] = acc
                } else {
                    var acc = 0.0
                    var wSum = 0.0
                    for (k in 0 until taps) {
                        val tapIdx = (first + k).coerceIn(0, size - 1)
                        val w = weights[base + k].toDouble()
                        acc += w * input[tapIdx]
                        wSum += w
                    }
                    out[i] = if (wSum != 0.0) (acc / wSum).toFloat() else 0f
                }
            }
            return out
        }

        // Fallback linear interpolation for unusual non-rational rates
        val ratio = outputRate.toDouble() / inputRate.toDouble()
        val outCount = (input.size * ratio).roundToLong().toInt().coerceAtLeast(0)
        val out = FloatArray(outCount)
        val last = input.size - 1
        for (i in 0 until outCount) {
            val srcPos = i / ratio
            val idx = srcPos.toInt().coerceIn(0, last)
            val next = min(idx + 1, last)
            val frac = (srcPos - idx).toFloat()
            out[i] = input[idx] + (input[next] - input[idx]) * frac
        }
        return out
    }
}
