package com.visionmusic.app.player.automix

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.util.Log
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.ceil
import kotlin.math.floor

/**
 * On-device open-unmix vocals ONNX mask tracker.
 *
 * Computes a compact per-frame vocal-presence curve (`0f..1f` across `200 Hz..4 kHz`) over an
 * intro or outro window so AutoMix can avoid overlapping two lead vocals.
 */
object OnnxVocalTracker {
    private const val TAG = "VisionOnnxVocal"
    private const val FIXED_FRAMES = 960
    private const val CHANNELS = 2
    private const val LOW_HZ = 200.0
    private const val HIGH_HZ = 4000.0
    private const val INFERENCE_THREADS = 2

    data class VocalCurve(
        val values: FloatArray,
        val frameRate: Float,
    )

    private val lock = Any()
    @Volatile private var session: OrtSession? = null
    @Volatile private var loadedPath: String? = null

    private fun getOrOpenSession(): OrtSession? {
        val path = AutoMixModels.pathIfReady(AutoMixModels.VOCALS) ?: return null
        session?.takeIf { loadedPath == path }?.let { return it }
        synchronized(lock) {
            session?.takeIf { loadedPath == path }?.let { return it }
            runCatching { session?.close() }
            session = null
            loadedPath = null
            return runCatching {
                runCatching { open(path, OrtSession.SessionOptions.OptLevel.ALL_OPT) }
                    .recoverCatching {
                        Log.w(TAG, "Vocal model ALL_OPT failed; retrying BASIC_OPT", it)
                        open(path, OrtSession.SessionOptions.OptLevel.BASIC_OPT)
                    }
                    .getOrThrow()
                    .also {
                        session = it
                        loadedPath = path
                    }
            }.onFailure {
                Log.w(TAG, "Vocal model unavailable: ${it.message}")
            }.getOrNull()
        }
    }

    private fun open(path: String, optLevel: OrtSession.SessionOptions.OptLevel): OrtSession {
        val opts = OrtSession.SessionOptions().apply {
            setIntraOpNumThreads(INFERENCE_THREADS)
            setOptimizationLevel(optLevel)
            setCPUArenaAllocator(false)
            setMemoryPatternOptimization(false)
        }
        return OrtEnvironment.getEnvironment().createSession(path, opts)
    }

    fun track(leftPcm: FloatArray, rightPcm: FloatArray, sampleRate: Int): VocalCurve? {
        if (leftPcm.isEmpty() || leftPcm.size != rightPcm.size || sampleRate <= 0) return null
        val activeSession = getOrOpenSession() ?: return null

        val left44 = if (sampleRate == AudioDspFrontEnd.VOCAL_SAMPLE_RATE) leftPcm
        else AudioDspFrontEnd.resample(leftPcm, sampleRate, AudioDspFrontEnd.VOCAL_SAMPLE_RATE)
        val right44 = if (sampleRate == AudioDspFrontEnd.VOCAL_SAMPLE_RATE) rightPcm
        else AudioDspFrontEnd.resample(rightPcm, sampleRate, AudioDspFrontEnd.VOCAL_SAMPLE_RATE)

        val stft = AudioDspFrontEnd.computeVocalStft(left44, right44) ?: return null
        if (stft.frames > FIXED_FRAMES || stft.frames <= 0) {
            Log.w(TAG, "Vocal STFT window ${stft.frames} exceeds model max $FIXED_FRAMES")
            return null
        }

        return runCatching {
            val bins = stft.bins
            // Direct buffer keeps the ~16 MB tensor off the Java heap.
            val backing = ByteBuffer
                .allocateDirect(CHANNELS * bins * FIXED_FRAMES * Float.SIZE_BYTES)
                .order(ByteOrder.nativeOrder())
            fillFixedFrames(backing.asFloatBuffer(), stft.values, bins, stft.frames)

            val env = OrtEnvironment.getEnvironment()
            val shape = longArrayOf(1L, CHANNELS.toLong(), bins.toLong(), FIXED_FRAMES.toLong())
            OnnxTensor.createTensor(env, backing.asFloatBuffer(), shape).use { inputTensor ->
                activeSession.run(mapOf(activeSession.inputNames.first() to inputTensor)).use { outputs ->
                    val target = (outputs.get(0) as OnnxTensor).floatBuffer
                    val curve = reduceToBandCurve(backing.asFloatBuffer(), target, bins, stft.frames)
                    VocalCurve(values = curve, frameRate = AudioDspFrontEnd.VOCAL_FPS.toFloat())
                }
            }
        }.onFailure {
            Log.w(TAG, "Vocal inference failed: ${it.message}")
        }.getOrNull()
    }

    /** Copies `[2][bins][frames]` into `[2][bins][FIXED_FRAMES]` using API-1-safe relative puts. */
    private fun fillFixedFrames(dst: FloatBuffer, src: FloatArray, bins: Int, frames: Int) {
        if (frames == FIXED_FRAMES) {
            dst.put(src)
            return
        }
        val pad = FloatArray(FIXED_FRAMES - frames)
        for (ch in 0 until CHANNELS) {
            for (bin in 0 until bins) {
                dst.put(src, (ch * bins + bin) * frames, frames)
                dst.put(pad)
            }
        }
    }

    private fun reduceToBandCurve(
        mix: FloatBuffer,
        target: FloatBuffer,
        bins: Int,
        usableFrames: Int,
    ): FloatArray {
        val lowBin = floor(LOW_HZ * AudioDspFrontEnd.VOCAL_FFT_SIZE / AudioDspFrontEnd.VOCAL_SAMPLE_RATE)
            .toInt().coerceAtLeast(0)
        val highBin = ceil(HIGH_HZ * AudioDspFrontEnd.VOCAL_FFT_SIZE / AudioDspFrontEnd.VOCAL_SAMPLE_RATE)
            .toInt().coerceAtMost(bins - 1)
        if (highBin <= lowBin || usableFrames <= 0) return FloatArray(0)

        val curve = FloatArray(usableFrames)
        for (frame in 0 until usableFrames) {
            var sum = 0.0
            var count = 0
            for (ch in 0 until CHANNELS) {
                for (bin in lowBin..highBin) {
                    val idx = (ch * bins + bin) * FIXED_FRAMES + frame
                    val mixVal = mix.get(idx)
                    if (mixVal <= 1e-6f) continue
                    val ratio = target.get(idx) / mixVal
                    sum += ratio.coerceIn(0f, 1f)
                    count++
                }
            }
            curve[frame] = if (count > 0) (sum / count).toFloat() else 0f
        }
        return curve
    }

    fun release() {
        synchronized(lock) {
            runCatching { session?.close() }
            session = null
            loadedPath = null
        }
    }
}
