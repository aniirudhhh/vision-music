package com.visionmusic.app.player.automix

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.util.Log
import java.nio.FloatBuffer
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * On-device Beat This! ONNX beat & downbeat tracker.
 *
 * Returns exact sub-frame beats, downbeats (bar 1 markers), BPM, and confidence — or `null`
 * whenever the optional model is missing, disabled, or encounters an error (callers fall back
 * cleanly to autocorrelation).
 */
object OnnxBeatTracker {
    private const val TAG = "VisionOnnxBeat"
    private const val CHUNK_FRAMES = 1500
    private const val BORDER_FRAMES = 6
    private const val PEAK_WINDOW = 7
    private const val MIN_BEATS = 6
    private const val MIN_TEMPO = 45.0
    private const val MAX_TEMPO = 215.0
    private const val INFERENCE_THREADS = 2

    data class BeatGrid(
        val beatsMs: LongArray,
        val downbeatsMs: LongArray,
        val bpm: Float,
        val confidence: Float,
    )

    private val lock = Any()
    @Volatile private var session: OrtSession? = null
    @Volatile private var loadedPath: String? = null

    private fun getOrOpenSession(): OrtSession? {
        val path = AutoMixModels.pathIfReady(AutoMixModels.BEAT) ?: return null
        session?.takeIf { loadedPath == path }?.let { return it }
        synchronized(lock) {
            session?.takeIf { loadedPath == path }?.let { return it }
            runCatching { session?.close() }
            session = null
            loadedPath = null
            return runCatching {
                runCatching { open(path, OrtSession.SessionOptions.OptLevel.ALL_OPT) }
                    .recoverCatching {
                        Log.w(TAG, "Beat model ALL_OPT failed; retrying BASIC_OPT", it)
                        open(path, OrtSession.SessionOptions.OptLevel.BASIC_OPT)
                    }
                    .getOrThrow()
                    .also {
                        session = it
                        loadedPath = path
                    }
            }.onFailure {
                Log.w(TAG, "Beat model unavailable: ${it.message}")
            }.getOrNull()
        }
    }

    private fun open(path: String, optLevel: OrtSession.SessionOptions.OptLevel): OrtSession {
        val opts = OrtSession.SessionOptions().apply {
            setIntraOpNumThreads(INFERENCE_THREADS)
            setOptimizationLevel(optLevel)
            // Keep background memory low: do not retain multi-MB native arenas after analysis finishes.
            setCPUArenaAllocator(false)
            setMemoryPatternOptimization(false)
        }
        return OrtEnvironment.getEnvironment().createSession(path, opts)
    }

    @Suppress("UNCHECKED_CAST")
    fun track(monoPcm: FloatArray, sampleRate: Int, offsetMs: Long = 0L): BeatGrid? {
        if (monoPcm.isEmpty() || sampleRate <= 0) return null
        val activeSession = getOrOpenSession() ?: return null

        val resampled = if (sampleRate == AudioDspFrontEnd.BEAT_SAMPLE_RATE) {
            monoPcm
        } else {
            AudioDspFrontEnd.resample(monoPcm, sampleRate, AudioDspFrontEnd.BEAT_SAMPLE_RATE)
        }
        val mel = AudioDspFrontEnd.computeBeatMelSpectrogram(resampled) ?: return null
        val beatLogits = FloatArray(mel.frames)
        val downbeatLogits = FloatArray(mel.frames)

        val ok = runCatching {
            val env = OrtEnvironment.getEnvironment()
            val inputName = activeSession.inputNames.first()
            val mels = mel.mels
            val stride = CHUNK_FRAMES - 2 * BORDER_FRAMES
            var start = 0

            while (start < mel.frames) {
                val len = min(CHUNK_FRAMES, mel.frames - start)
                if (len <= 2 * BORDER_FRAMES && start > 0) break

                val chunk = mel.values.copyOfRange(start * mels, (start + len) * mels)
                val shape = longArrayOf(1L, len.toLong(), mels.toLong())
                OnnxTensor.createTensor(env, FloatBuffer.wrap(chunk), shape).use { tensor ->
                    activeSession.run(mapOf(inputName to tensor)).use { outputs ->
                        val beatOut = (outputs.get(0).value as Array<FloatArray>)[0]
                        val downOut = (outputs.get(1).value as Array<FloatArray>)[0]
                        val keepFrom = if (start == 0) 0 else BORDER_FRAMES
                        val keepTo = if (start + len >= mel.frames) len else len - BORDER_FRAMES
                        for (idx in keepFrom until keepTo) {
                            val dst = start + idx
                            if (dst >= beatLogits.size) break
                            beatLogits[dst] = beatOut[idx]
                            downbeatLogits[dst] = downOut[idx]
                        }
                    }
                }
                if (start + len >= mel.frames) break
                start += stride
            }
            true
        }.onFailure {
            Log.w(TAG, "Beat inference failed: ${it.message}")
        }.getOrDefault(false)

        if (!ok) return null

        val fps = AudioDspFrontEnd.BEAT_FPS
        val beatFrames = pickPeaks(beatLogits)
        if (beatFrames.size < MIN_BEATS) return null

        val beatsSec = beatFrames.map { it / fps }
        val bpm = tempoFromBeats(beatsSec)
        if (bpm <= 0.0) return null

        val peakLogits = beatFrames.map { frame -> beatLogits.getOrElse(frame.roundToInt()) { 0f }.toDouble() }
        val conf = gridConfidence(beatsSec, peakLogits)

        val beatsMs = beatsSec.map { (it * 1000.0).toLong() + offsetMs }.toLongArray()
        val downbeatsMs = pickPeaks(downbeatLogits)
            .map { ((it / fps) * 1000.0).toLong() + offsetMs }
            .map { db -> beatsMs.minByOrNull { abs(it - db) } ?: beatsMs.first() }
            .distinct()
            .sorted()
            .toLongArray()

        return BeatGrid(
            beatsMs = beatsMs,
            downbeatsMs = downbeatsMs,
            bpm = bpm.toFloat(),
            confidence = conf.toFloat(),
        )
    }

    fun release() {
        synchronized(lock) {
            runCatching { session?.close() }
            session = null
            loadedPath = null
        }
    }

    private fun median(values: List<Double>): Double {
        if (values.isEmpty()) return 0.0
        val sorted = values.sorted()
        return sorted[sorted.size / 2]
    }

    /** Local maxima with parabolic sub-frame refinement to reduce 20 ms quantization flam. */
    private fun pickPeaks(logits: FloatArray): List<Double> {
        val half = PEAK_WINDOW / 2
        val raw = ArrayList<Int>()
        for (i in logits.indices) {
            val v = logits[i]
            if (v <= 0f) continue
            var isMax = true
            for (off in -half..half) {
                val n = i + off
                if (n in logits.indices && logits[n] > v) {
                    isMax = false
                    break
                }
            }
            if (isMax) raw += i
        }
        val deduped = ArrayList<Int>()
        var idx = 0
        while (idx < raw.size) {
            var mean = raw[idx].toDouble()
            var count = 1
            while (idx + 1 < raw.size && raw[idx + 1] - mean <= 1.0) {
                idx++
                count++
                mean += (raw[idx] - mean) / count
            }
            deduped += mean.roundToInt()
            idx++
        }
        return deduped.map { frame ->
            if (frame <= 0 || frame + 1 >= logits.size) return@map frame.toDouble()
            val left = logits[frame - 1].toDouble()
            val mid = logits[frame].toDouble()
            val right = logits[frame + 1].toDouble()
            val denom = left - 2.0 * mid + right
            if (abs(denom) <= 1e-9) frame.toDouble()
            else frame + (0.5 * (left - right) / denom).coerceIn(-0.5, 0.5)
        }
    }

    private fun tempoFromBeats(beats: List<Double>): Double {
        if (beats.size < MIN_BEATS) return 0.0
        val gaps = beats.zipWithNext { a, b -> b - a }
        val rough = median(gaps)
        if (rough <= 0.0) return 0.0
        val kept = gaps.filter { abs(it - rough) <= rough * 0.2 }
        val interval = median(if (kept.size >= 4) kept else gaps)
        if (interval <= 0.0) return 0.0
        val bpm = 60.0 / interval
        return if (bpm in MIN_TEMPO..MAX_TEMPO) bpm else 0.0
    }

    private fun gridConfidence(beats: List<Double>, peakLogits: List<Double>): Double {
        if (beats.size < MIN_BEATS) return 0.0
        val gaps = beats.zipWithNext { a, b -> b - a }
        val interval = median(gaps)
        if (interval <= 0.0) return 0.0
        val regular = gaps.count { abs(it - interval) <= interval * 0.1 }.toDouble() / gaps.size
        val strength = 1.0 / (1.0 + exp(-(median(peakLogits) - 0.5)))
        return max(0.0, min(0.95, 0.35 + 0.4 * regular + 0.25 * strength))
    }
}
