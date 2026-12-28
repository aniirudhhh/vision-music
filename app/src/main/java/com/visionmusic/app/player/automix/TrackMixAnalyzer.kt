package com.visionmusic.app.player.automix

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.util.Log
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.net.URI
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

data class TrackMixProfile(
    val songId: String,
    val durationMs: Long,
    val cueInMs: Long,
    val cueOutMs: Long,
    val headBpm: Float,
    val headConfidence: Float,
    val headBeatPhaseMs: Long,
    val tailBpm: Float,
    val tailConfidence: Float,
    val tailBeatPhaseMs: Long,
    val headChroma: FloatArray,
    val tailChroma: FloatArray,
    val headEnergy: Float,
    val tailEnergy: Float,
    val headBeatsMs: LongArray = LongArray(0),
    val headDownbeatsMs: LongArray = LongArray(0),
    val tailBeatsMs: LongArray = LongArray(0),
    val tailDownbeatsMs: LongArray = LongArray(0),
    val headVocalCurve: FloatArray = FloatArray(0),
    val tailVocalCurve: FloatArray = FloatArray(0),
    val tailWindowStartMs: Long = 0L,
    val vocalFrameRate: Float = 0f,
    val usedOnnxBeat: Boolean = false,
    val usedOnnxVocals: Boolean = false,
    val hasHead: Boolean = false,
    val hasTail: Boolean = false,
)

/**
 * Bounded on-device intro/outro PCM analyzer powered by Android's hardware `MediaExtractor`
 * + `MediaCodec`, optionally enhanced with downloadable ONNX Beat This! and open-unmix models.
 *
 * Reads only the first ~18s (intro) and last ~22s (outro) of a track, computes:
 * - Audible `cueInMs` / `cueOutMs` (automatic dead-air trimming)
 * - Tempo (`BPM`) + beat confidence + phase (or exact neural beats & downbeats when installed)
 * - Optional neural vocal-presence curves across intro/outro windows
 * - 12-bin harmonic chroma vector for key compatibility scoring
 * - Normalized RMS energy envelope
 */
object TrackMixAnalyzer {
    private const val TAG = "VisionAutoMix"
    private const val HEAD_WINDOW_MS = 18_000L
    // Kept <= 22.2s so open-unmix's fixed 960-frame STFT window covers it in a single pass.
    private const val TAIL_WINDOW_MS = 22_000L
    private const val HOP_MS = 20
    private const val ANALYZE_TIMEOUT_MS = 9_000L
    private const val ANALYZE_ONNX_TIMEOUT_MS = 26_000L
    private const val MIN_BPM = 70
    private const val MAX_BPM = 175

    /** Controlled by settings; effective only when the optional models are present on disk. */
    @Volatile var useOnnxModels: Boolean = true

    private val cache = LruCache<String, TrackMixProfile>(64)

    fun peek(songId: String): TrackMixProfile? = cache.get(songId)

    fun clearCache() {
        cache.evictAll()
    }

    /** Builds matching per-client headers so `MediaExtractor` can read `googlevideo.com` URLs without 403. */
    private fun headersForStream(url: String): Map<String, String> {
        val uri = runCatching { URI(url) }.getOrNull() ?: return emptyMap()
        val host = uri.host?.lowercase().orEmpty()
        if (!host.endsWith("googlevideo.com")) {
            return mapOf("Accept-Encoding" to "identity")
        }
        val query = uri.rawQuery.orEmpty()
        val clientParam = query.split('&')
            .firstOrNull { it.startsWith("c=") }
            ?.substringAfter('=')
            .orEmpty()
            .uppercase()
        val ua = when {
            clientParam.startsWith("ANDROID_VR") ->
                "com.google.android.apps.youtube.vr.oculus/1.61.48 (Linux; U; Android 12; en_US; Oculus Quest 3; Build/SQ3A.220605.009.A1; Cronet/132.0.6808.3)"
            clientParam.startsWith("ANDROID") ->
                "com.google.android.youtube/21.03.38 (Linux; U; Android 14) gzip"
            clientParam.startsWith("IOS") ->
                "com.google.ios.youtube/21.03.1 (iPhone16,2; U; CPU iOS 18_2 like Mac OS X;)"
            clientParam.startsWith("TV") ->
                "Mozilla/5.0 (PlayStation; PlayStation 4/12.02) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/15.4 Safari/605.1.15"
            else ->
                "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:140.0) Gecko/20100101 Firefox/140.0"
        }
        val out = mutableMapOf(
            "User-Agent" to ua,
            "Accept" to "*/*",
            "Accept-Encoding" to "identity",
        )
        if (clientParam.isEmpty() || clientParam.startsWith("WEB") || clientParam == "MWEB" || clientParam.startsWith("TV")) {
            out["Origin"] = "https://www.youtube.com"
            out["Referer"] = "https://www.youtube.com/"
        }
        return out
    }

    suspend fun analyze(
        songId: String,
        streamUrl: String,
        hintDurationMs: Long = 0L,
        analyzeHead: Boolean = true,
        analyzeTail: Boolean = true,
    ): TrackMixProfile? {
        val existing = cache.get(songId)
        val needHead = analyzeHead && existing?.hasHead != true
        val needTail = analyzeTail && existing?.hasTail != true
        if (!needHead && !needTail && existing != null) return existing
        if (streamUrl.isBlank()) return existing

        val runBeatOnnx = useOnnxModels && AutoMixModels.isReady(AutoMixModels.BEAT)
        val runVocalOnnx = useOnnxModels && AutoMixModels.isReady(AutoMixModels.VOCALS)
        val capturePcm = runBeatOnnx || runVocalOnnx
        val timeoutMs = if (capturePcm) ANALYZE_ONNX_TIMEOUT_MS else ANALYZE_TIMEOUT_MS

        return withContext(Dispatchers.IO) {
            withTimeoutOrNull(timeoutMs) {
                runCatching {
                    val headers = headersForStream(streamUrl)
                    val head = if (needHead) {
                        extractWindowFeatures(
                            url = streamUrl,
                            headers = headers,
                            startMs = 0L,
                            windowMs = HEAD_WINDOW_MS,
                            captureStereoPcm = capturePcm,
                        )
                    } else null

                    val durMs = max(max(hintDurationMs, existing?.durationMs ?: 0L), head?.durationMs ?: 0L)
                    val tailStart = (durMs - TAIL_WINDOW_MS).coerceAtLeast(0L)
                    val tail = if (needTail && durMs > 12_000L) {
                        extractWindowFeatures(
                            url = streamUrl,
                            headers = headers,
                            startMs = tailStart,
                            windowMs = TAIL_WINDOW_MS,
                            captureStereoPcm = capturePcm,
                        )
                    } else null

                    if (head == null && tail == null) return@runCatching existing
                    val finalDur = max(durMs, max(head?.durationMs ?: 0L, tail?.durationMs ?: 0L))

                    // Optional ONNX beat/downbeat pass
                    val headGrid = if (runBeatOnnx && head?.monoPcm != null) {
                        OnnxBeatTracker.track(head.monoPcm, head.sampleRate, offsetMs = 0L)
                    } else null
                    val tailGrid = if (runBeatOnnx && tail?.monoPcm != null) {
                        OnnxBeatTracker.track(tail.monoPcm, tail.sampleRate, offsetMs = tailStart)
                    } else null

                    // Optional ONNX vocal presence mask pass
                    val headVocals = if (runVocalOnnx && head?.leftPcm != null && head.rightPcm != null) {
                        OnnxVocalTracker.track(head.leftPcm, head.rightPcm, head.sampleRate)
                    } else null
                    val tailVocals = if (runVocalOnnx && tail?.leftPcm != null && tail.rightPcm != null) {
                        OnnxVocalTracker.track(tail.leftPcm, tail.rightPcm, tail.sampleRate)
                    } else null

                    val useHeadGrid = headGrid != null && headGrid.confidence >= 0.40f
                    val useTailGrid = tailGrid != null && tailGrid.confidence >= 0.40f

                    val mergedCueIn = if (head != null) detectCueInMs(head.rmsEnvelope) else existing?.cueInMs ?: 0L
                    val mergedCueOut = if (tail != null && finalDur > 15_000L) {
                        val relOut = detectCueOutMs(tail.rmsEnvelope)
                        val safeFloor = max(finalDur - 14_000L, finalDur * 85 / 100)
                        (tailStart + relOut).coerceIn(safeFloor.coerceAtMost(finalDur), finalDur)
                    } else {
                        existing?.cueOutMs?.takeIf { it > 0L } ?: finalDur
                    }

                    val profile = TrackMixProfile(
                        songId = songId,
                        durationMs = finalDur,
                        cueInMs = mergedCueIn,
                        cueOutMs = mergedCueOut,
                        headBpm = when {
                            useHeadGrid -> headGrid.bpm
                            head != null -> head.bpm
                            else -> existing?.headBpm ?: 0f
                        },
                        headConfidence = when {
                            useHeadGrid -> headGrid.confidence
                            head != null -> head.beatConfidence
                            else -> existing?.headConfidence ?: 0f
                        },
                        headBeatPhaseMs = when {
                            useHeadGrid -> headGrid.downbeatsMs.firstOrNull() ?: headGrid.beatsMs.firstOrNull() ?: 0L
                            head != null -> head.beatPhaseMs
                            else -> existing?.headBeatPhaseMs ?: 0L
                        },
                        tailBpm = when {
                            useTailGrid -> tailGrid.bpm
                            tail != null -> tail.bpm
                            else -> existing?.tailBpm ?: 0f
                        },
                        tailConfidence = when {
                            useTailGrid -> tailGrid.confidence
                            tail != null -> tail.beatConfidence
                            else -> existing?.tailConfidence ?: 0f
                        },
                        tailBeatPhaseMs = when {
                            useTailGrid -> tailGrid.downbeatsMs.lastOrNull() ?: tailGrid.beatsMs.lastOrNull() ?: 0L
                            tail != null -> tailStart + tail.beatPhaseMs
                            else -> existing?.tailBeatPhaseMs ?: 0L
                        },
                        headChroma = head?.chroma ?: existing?.headChroma ?: FloatArray(12),
                        tailChroma = tail?.chroma ?: existing?.tailChroma ?: FloatArray(12),
                        headEnergy = head?.avgEnergy ?: existing?.headEnergy ?: 0.5f,
                        tailEnergy = tail?.avgEnergy ?: existing?.tailEnergy ?: 0.5f,
                        headBeatsMs = if (useHeadGrid) headGrid.beatsMs else existing?.headBeatsMs ?: LongArray(0),
                        headDownbeatsMs = if (useHeadGrid) headGrid.downbeatsMs else existing?.headDownbeatsMs ?: LongArray(0),
                        tailBeatsMs = if (useTailGrid) tailGrid.beatsMs else existing?.tailBeatsMs ?: LongArray(0),
                        tailDownbeatsMs = if (useTailGrid) tailGrid.downbeatsMs else existing?.tailDownbeatsMs ?: LongArray(0),
                        headVocalCurve = headVocals?.values ?: existing?.headVocalCurve ?: FloatArray(0),
                        tailVocalCurve = tailVocals?.values ?: existing?.tailVocalCurve ?: FloatArray(0),
                        tailWindowStartMs = if (tail != null) tailStart else existing?.tailWindowStartMs ?: 0L,
                        vocalFrameRate = tailVocals?.frameRate ?: headVocals?.frameRate ?: existing?.vocalFrameRate ?: 0f,
                        usedOnnxBeat = useHeadGrid || useTailGrid || existing?.usedOnnxBeat == true,
                        usedOnnxVocals = headVocals != null || tailVocals != null || existing?.usedOnnxVocals == true,
                        hasHead = head != null || existing?.hasHead == true,
                        hasTail = tail != null || existing?.hasTail == true,
                    )
                    cache.put(songId, profile)
                    Log.d(
                        TAG,
                        "Analyzed $songId dur=${finalDur}ms cue=${mergedCueIn}..${mergedCueOut}ms " +
                            "headBpm=${"%.1f".format(profile.headBpm)}(${"%.2f".format(profile.headConfidence)}) " +
                            "tailBpm=${"%.1f".format(profile.tailBpm)}(${"%.2f".format(profile.tailConfidence)}) " +
                            "onnxBeat=${profile.usedOnnxBeat} onnxVocal=${profile.usedOnnxVocals} " +
                            "has=${if (profile.hasHead) "H" else "-"}${if (profile.hasTail) "T" else "-"}",
                    )
                    profile
                }.onFailure {
                    Log.w(TAG, "Analysis skipped for $songId: ${it.message}")
                }.getOrNull() ?: existing
            }
        }
    }

    private class WindowFeatures(
        val durationMs: Long,
        val rmsEnvelope: FloatArray,
        val bpm: Float,
        val beatConfidence: Float,
        val beatPhaseMs: Long,
        val chroma: FloatArray,
        val avgEnergy: Float,
        val sampleRate: Int,
        val monoPcm: FloatArray?,
        val leftPcm: FloatArray?,
        val rightPcm: FloatArray?,
    )

    private fun extractWindowFeatures(
        url: String,
        headers: Map<String, String>,
        startMs: Long,
        windowMs: Long,
        captureStereoPcm: Boolean,
    ): WindowFeatures? {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(url, headers)
            val audioTrackIdx = (0 until extractor.trackCount).firstOrNull { idx ->
                extractor.getTrackFormat(idx).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: return null

            extractor.selectTrack(audioTrackIdx)
            val format = extractor.getTrackFormat(audioTrackIdx)
            val mime = format.getString(MediaFormat.KEY_MIME) ?: return null
            val durationMs = if (format.containsKey(MediaFormat.KEY_DURATION)) {
                (format.getLong(MediaFormat.KEY_DURATION) / 1_000L).coerceAtLeast(0L)
            } else 0L
            var sampleRate = if (format.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            } else 44_100
            var channels = if (format.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            } else 2

            if (startMs > 0L) {
                extractor.seekTo(startMs * 1_000L, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
            }

            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(format, null, null, 0)
            codec.start()

            val endUs = (startMs + windowMs) * 1_000L
            val hopSamples = (sampleRate * HOP_MS / 1000).coerceAtLeast(160)
            val maxHops = (windowMs / HOP_MS).toInt().coerceAtLeast(100) + 12

            val rmsList = FloatArray(maxHops)
            val lowRmsList = FloatArray(maxHops)
            var hopIdx = 0
            var accSq = 0.0
            var accLowSq = 0.0
            var lpState = 0.0
            var hopCount = 0

            // Compact mono buffer for 12-bin chroma (first ~6s of audible content sampled sparsely)
            val chromaSamples = FloatArray(16_384)
            var chromaFill = 0
            val chromaStride = (sampleRate / 4_000).coerceAtLeast(1)
            var rawSampleCounter = 0

            // Optional stereo PCM buffer for ONNX Beat This! / open-unmix models
            val maxPcmSamples = if (captureStereoPcm) {
                ((sampleRate * windowMs) / 1000L).toInt().coerceAtMost(sampleRate * 22)
            } else 0
            var leftBuf = if (captureStereoPcm) FloatArray(maxPcmSamples) else null
            var rightBuf = if (captureStereoPcm) FloatArray(maxPcmSamples) else null
            var pcmFill = 0

            val bufferInfo = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false

            while (!outputDone && hopIdx < maxHops) {
                if (!inputDone) {
                    val inIdx = codec.dequeueInputBuffer(10_000L)
                    if (inIdx >= 0) {
                        val inBuf = codec.getInputBuffer(inIdx)!!
                        val size = extractor.readSampleData(inBuf, 0)
                        if (size < 0) {
                            codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            val pts = extractor.sampleTime
                            codec.queueInputBuffer(inIdx, 0, size, pts, 0)
                            if (pts > endUs) inputDone = true
                            extractor.advance()
                        }
                    }
                }

                val outIdx = codec.dequeueOutputBuffer(bufferInfo, 10_000L)
                when {
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val outFmt = codec.outputFormat
                        if (outFmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                            sampleRate = outFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        }
                        if (outFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                            channels = outFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        }
                    }
                    outIdx >= 0 -> {
                        if (bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                            outputDone = true
                        }
                        val outBuf = codec.getOutputBuffer(outIdx)
                        if (outBuf != null && bufferInfo.size > 0) {
                            val shortCount = bufferInfo.size / 2
                            val ch = channels.coerceAtLeast(1)
                            var i = 0
                            while (i + ch <= shortCount && hopIdx < maxHops) {
                                val s0 = outBuf.getShort(bufferInfo.offset + i * 2) / 32768f
                                val s1 = if (ch >= 2) outBuf.getShort(bufferInfo.offset + (i + 1) * 2) / 32768f else s0
                                var mono = 0.0
                                for (c in 0 until ch) {
                                    mono += outBuf.getShort(bufferInfo.offset + (i + c) * 2) / 32768.0
                                }
                                mono /= ch
                                accSq += mono * mono

                                if (captureStereoPcm && leftBuf != null && rightBuf != null && pcmFill < maxPcmSamples) {
                                    leftBuf[pcmFill] = s0
                                    rightBuf[pcmFill] = s1
                                    pcmFill++
                                }

                                // 1-pole low-pass (~180 Hz) isolating kick/bass transients for tighter beat tracking
                                lpState += 0.025 * (mono - lpState)
                                accLowSq += lpState * lpState

                                if (chromaFill < chromaSamples.size && (rawSampleCounter % chromaStride == 0) && abs(mono) > 0.015) {
                                    chromaSamples[chromaFill++] = mono.toFloat()
                                }
                                rawSampleCounter++

                                hopCount++
                                if (hopCount >= hopSamples) {
                                    rmsList[hopIdx] = sqrt(accSq / hopCount).toFloat()
                                    lowRmsList[hopIdx] = sqrt(accLowSq / hopCount).toFloat()
                                    hopIdx++
                                    accSq = 0.0
                                    accLowSq = 0.0
                                    hopCount = 0
                                }
                                i += ch
                            }
                        }
                        codec.releaseOutputBuffer(outIdx, false)
                        if (bufferInfo.presentationTimeUs > endUs) outputDone = true
                    }
                }
            }

            if (hopIdx < 60) return null
            val env = rmsList.copyOf(hopIdx)
            val lowEnv = lowRmsList.copyOf(hopIdx)
            val (bpm, conf, phaseMs) = estimateTempoAndPhase(env, lowEnv)
            val chroma = if (chromaFill >= 1024) {
                computeChroma(chromaSamples, chromaFill, sampleRate.toFloat() / chromaStride)
            } else FloatArray(12)
            val avgEnergy = env.average().toFloat().coerceIn(0f, 1f)
            val finalLeft = if (captureStereoPcm && leftBuf != null && pcmFill > sampleRate * 4) {
                leftBuf.copyOf(pcmFill)
            } else null
            val finalRight = if (captureStereoPcm && rightBuf != null && pcmFill > sampleRate * 4) {
                rightBuf.copyOf(pcmFill)
            } else null
            val finalMono = if (finalLeft != null && finalRight != null) {
                FloatArray(finalLeft.size) { idx -> (finalLeft[idx] + finalRight[idx]) * 0.5f }
            } else null

            return WindowFeatures(
                durationMs = durationMs,
                rmsEnvelope = env,
                bpm = bpm,
                beatConfidence = conf,
                beatPhaseMs = phaseMs,
                chroma = chroma,
                avgEnergy = avgEnergy,
                sampleRate = sampleRate,
                monoPcm = finalMono,
                leftPcm = finalLeft,
                rightPcm = finalRight,
            )
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
        }
    }

    /** First frame exceeding -17 dB relative to peak energy (skips dead air & near-silent intro pads). */
    private fun detectCueInMs(env: FloatArray): Long {
        val peak = env.maxOrNull() ?: return 0L
        if (peak < 0.02f) return 0L
        val threshold = peak * 0.14f
        val idx = env.indexOfFirst { it >= threshold }.coerceAtLeast(0)
        // Only trim meaningful quiet openings (> 250ms), cap conservatively at 8s
        val rawMs = idx.toLong() * HOP_MS
        return if (rawMs >= 250L) rawMs.coerceAtMost(8_000L) else 0L
    }

    /** Last frame exceeding -30 dB relative to peak energy (skips silent outro tails). */
    private fun detectCueOutMs(env: FloatArray): Long {
        val peak = env.maxOrNull() ?: return env.size.toLong() * HOP_MS
        if (peak < 0.02f) return env.size.toLong() * HOP_MS
        val threshold = peak * 0.07f
        val idx = env.indexOfLast { it >= threshold }.coerceAtLeast(0)
        return ((idx + 1).toLong() * HOP_MS).coerceAtMost(env.size.toLong() * HOP_MS)
    }

    /** Positive-onset autocorrelation weighted toward natural 95–140 BPM dance/pop/Bollywood range. */
    private fun estimateTempoAndPhase(env: FloatArray, lowEnv: FloatArray): Triple<Float, Float, Long> {
        val n = min(env.size, lowEnv.size)
        if (n < 80) return Triple(0f, 0f, 0L)

        val onset = FloatArray(n)
        for (i in 1 until n) {
            val dFull = (env[i] - env[i - 1]).coerceAtLeast(0f)
            val dLow = (lowEnv[i] - lowEnv[i - 1]).coerceAtLeast(0f)
            // Weight kick/bass transients 2.2x higher than hi-hats/vocals
            onset[i] = dFull + dLow * 2.2f
        }
        val mean = onset.average().toFloat()
        if (mean <= 0.0001f) return Triple(0f, 0f, 0L)
        for (i in 0 until n) onset[i] = (onset[i] - mean).coerceAtLeast(0f)

        val minLag = (60_000f / (MAX_BPM * HOP_MS)).roundToInt().coerceAtLeast(10)
        val maxLag = (60_000f / (MIN_BPM * HOP_MS)).roundToInt().coerceAtMost(n / 2)
        if (minLag >= maxLag) return Triple(0f, 0f, 0L)

        var bestLag = minLag
        var bestScore = 0f
        var energySum = 0.0
        for (v in onset) energySum += v * v
        val norm = sqrt(energySum).toFloat().coerceAtLeast(0.0001f)

        for (lag in minLag..maxLag) {
            var corr = 0f
            val limit = n - lag
            for (i in 0 until limit) {
                corr += onset[i] * onset[i + lag]
            }
            // Add harmonic reinforcement at 2x lag to prevent half/double-time confusion
            val doubleLag = lag * 2
            if (doubleLag < n / 2) {
                var corr2 = 0f
                val limit2 = n - doubleLag
                for (i in 0 until limit2) corr2 += onset[i] * onset[i + doubleLag]
                corr += corr2 * 0.35f
            }

            val bpm = 60_000f / (lag * HOP_MS)
            // Gentle perceptual prior centered on ~118 BPM
            val logDist = abs(log2((bpm / 118f).toDouble())).toFloat()
            val prior = 1f / (1f + 0.32f * logDist * logDist)
            val score = (corr / (norm * norm)) * prior
            if (score > bestScore) {
                bestScore = score
                bestLag = lag
            }
        }

        val bpm = (60_000f / (bestLag * HOP_MS)).coerceIn(MIN_BPM.toFloat(), MAX_BPM.toFloat())
        val confidence = (bestScore * 2.1f).coerceIn(0f, 1f)

        // Find strongest beat phase offset inside [0, bestLag)
        var bestPhase = 0
        var bestPhaseSum = 0f
        for (phase in 0 until bestLag) {
            var s = 0f
            var i = phase
            while (i < n) {
                s += onset[i]
                i += bestLag
            }
            if (s > bestPhaseSum) {
                bestPhaseSum = s
                bestPhase = phase
            }
        }
        return Triple(bpm, confidence, bestPhase.toLong() * HOP_MS)
    }

    /** Folded 12-bin Goertzel chroma across octaves C3..B4 (130 Hz – 988 Hz). */
    private fun computeChroma(samples: FloatArray, len: Int, sampleRate: Float): FloatArray {
        val chroma = FloatArray(12)
        val n = min(len, 4096)
        if (n < 512 || sampleRate < 1000f) return chroma

        // Test 24 pitches across two musical octaves (C3 = MIDI 48 .. B4 = MIDI 71)
        for (midi in 48..71) {
            val freq = 440.0 * Math.pow(2.0, (midi - 69) / 12.0)
            if (freq >= sampleRate * 0.45) continue
            val omega = 2.0 * PI * freq / sampleRate
            val coeff = 2.0 * cos(omega)
            var s0: Double
            var s1 = 0.0
            var s2 = 0.0
            for (i in 0 until n) {
                // Hann window suppresses spectral leakage
                val w = 0.5 - 0.5 * cos(2.0 * PI * i / n)
                s0 = samples[i] * w + coeff * s1 - s2
                s2 = s1
                s1 = s0
            }
            val mag = (s1 * s1 + s2 * s2 - coeff * s1 * s2).coerceAtLeast(0.0)
            chroma[midi % 12] += sqrt(mag).toFloat()
        }

        val maxVal = chroma.maxOrNull() ?: 0f
        if (maxVal > 0f) {
            for (i in 0 until 12) chroma[i] /= maxVal
        }
        return chroma
    }

    fun chromaSimilarity(a: FloatArray, b: FloatArray): Float {
        if (a.size != 12 || b.size != 12) return 0.5f
        var dot = 0f; var na = 0f; var nb = 0f
        for (i in 0 until 12) {
            dot += a[i] * b[i]
            na += a[i] * a[i]
            nb += b[i] * b[i]
        }
        val denom = sqrt(na) * sqrt(nb)
        return if (denom <= 0.0001f) 0.5f else (dot / denom).coerceIn(0f, 1f)
    }
}
