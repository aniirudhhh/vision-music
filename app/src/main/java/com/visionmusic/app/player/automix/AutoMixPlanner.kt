package com.visionmusic.app.player.automix

import com.visionmusic.app.player.MusicRepeatMode
import kotlin.math.abs
import kotlin.math.roundToInt

enum class AutoMixMode(val id: String, val label: String, val subtitle: String) {
    OFF("off", "Off", "Play tracks back to back"),
    CROSSFADE("crossfade", "Crossfade", "Smooth equal-power overlap"),
    AUTO_MIX("auto_mix", "AutoMix", "BPM-matched blends with bass-swap & silence trim");

    companion object {
        fun fromId(id: String?): AutoMixMode = entries.firstOrNull { it.id == id } ?: AUTO_MIX
    }
}

enum class MixStyle {
    NONE,
    QUICK_TRIM,
    EQUAL_POWER,
    BEAT_MATCH_MIX,
}

data class MixPlan(
    val style: MixStyle,
    val triggerAtMs: Long,
    val durationMs: Long,
    val inStartMs: Long,
    val outStartSpeed: Float = 1f,
    val outEndSpeed: Float = 1f,
    val inStartSpeed: Float = 1f,
    val inEndSpeed: Float = 1f,
    val useBassSwap: Boolean = false,
    val bassSwapStrength: Float = 0.75f,
    val targetBpm: Float = 0f,
    val label: String = "",
)

/**
 * Pure Kotlin transition planner deciding *how*, *when*, and *how fast* to blend two tracks.
 *
 * Rules:
 * - Respects full albums & Repeat-One (`MixStyle.NONE` — zero forced blending).
 * - Trims dead silence intros & outros whenever track analysis succeeded.
 * - Beat-matches (with gentle octave-aware tempo ramp capped at `±7%`) and applies a
 *   real-time bass-swap EQ handoff when BPMs & harmonic profiles align cleanly.
 * - Falls back gracefully to a smooth equal-power or quick-trim blend if tempo or key clashes.
 */
object AutoMixPlanner {
    fun plan(
        outProfile: TrackMixProfile?,
        inProfile: TrackMixProfile?,
        outDurationMs: Long,
        mode: AutoMixMode,
        crossfadeSec: Int,
        repeatMode: MusicRepeatMode,
        isAlbumContext: Boolean,
        bassSwapPct: Int = 75,
        maxTempoPct: Int = 7,
        trimSilence: Boolean = true,
        skipAlbums: Boolean = true,
    ): MixPlan {
        val safeDur = (outProfile?.durationMs?.takeIf { it > 0L } ?: outDurationMs).coerceAtLeast(0L)
        if (mode == AutoMixMode.OFF || repeatMode == MusicRepeatMode.ONE || safeDur < 22_000L) {
            return MixPlan(MixStyle.NONE, safeDur, 0L, 0L)
        }
        if (mode == AutoMixMode.AUTO_MIX && skipAlbums && isAlbumContext) {
            // Respect artistic album sequencing (matches Apple Music AutoMix)
            return MixPlan(MixStyle.NONE, safeDur, 0L, 0L)
        }

        val bassStrength = (bassSwapPct / 100f).coerceIn(0f, 1f)
        val useBass = bassStrength >= 0.02f
        val maxTempoShift = (maxTempoPct / 100f).coerceIn(0f, 0.10f)
        val cueOut = if (trimSilence) {
            outProfile?.cueOutMs?.takeIf { it in (safeDur * 55 / 100)..safeDur } ?: safeDur
        } else {
            safeDur
        }
        val cueIn = if (trimSilence) {
            (inProfile?.cueInMs ?: 0L).coerceIn(0L, 8_000L)
        } else {
            0L
        }

        // Plain Crossfade mode: clean equal-power overlap with user duration + customizable bass swap
        if (mode == AutoMixMode.CROSSFADE) {
            val durMs = (crossfadeSec.coerceIn(2, 12) * 1_000L).coerceAtMost(cueOut / 3)
            return MixPlan(
                style = MixStyle.EQUAL_POWER,
                triggerAtMs = (cueOut - durMs).coerceAtLeast(5_000L),
                durationMs = durMs,
                inStartMs = cueIn,
                useBassSwap = useBass,
                bassSwapStrength = bassStrength,
                label = "CROSSFADE",
            )
        }

        // AutoMix mode: analyze BPM, octave-aligned ratio, confidence & harmonic chroma similarity
        val outBpm = outProfile?.tailBpm ?: 0f
        val inBpm = inProfile?.headBpm ?: 0f
        val outConf = outProfile?.tailConfidence ?: 0f
        val inConf = inProfile?.headConfidence ?: 0f

        if (maxTempoShift > 0.005f && outBpm >= 65f && inBpm >= 65f && outConf >= 0.24f && inConf >= 0.24f) {
            val alignedInBpm = alignOctave(reference = outBpm, candidate = inBpm)
            val ratio = alignedInBpm / outBpm
            val relDiff = abs(1f - ratio)
            val keyCompat = TrackMixAnalyzer.chromaSimilarity(outProfile!!.tailChroma, inProfile!!.headChroma)

            if (relDiff <= maxTempoShift * 2f) {
                // Target midway tempo so neither track shifts more than ±maxTempoShift
                val midBpm = (outBpm + alignedInBpm) * 0.5f
                val outTargetSpeed = (midBpm / outBpm).coerceIn(1f - maxTempoShift, 1f + maxTempoShift)
                val inStartSpeed = (midBpm / alignedInBpm).coerceIn(1f - maxTempoShift, 1f + maxTempoShift)

                // Longer blend when keys harmonize; tighter blend otherwise, capped near user preference
                val targetCapMs = (crossfadeSec.coerceIn(2, 12) * 1_000L)
                val beatsPerBlend = if (keyCompat >= 0.62f) 16 else 12
                val rawBlendMs = ((beatsPerBlend * 60_000f) / midBpm).toLong()
                val blendMs = rawBlendMs
                    .coerceIn(4_500L, targetCapMs.coerceAtLeast(5_000L))
                    .coerceAtMost(cueOut / 3)

                // Align incoming start right onto its detected beat phase
                val alignedInStart = alignToBeatPhase(
                    baseMs = cueIn,
                    beatPhaseMs = inProfile.headBeatPhaseMs,
                    bpm = alignedInBpm,
                )

                return MixPlan(
                    style = MixStyle.BEAT_MATCH_MIX,
                    triggerAtMs = (cueOut - blendMs).coerceAtLeast(5_000L),
                    durationMs = blendMs,
                    inStartMs = alignedInStart,
                    outStartSpeed = 1f,
                    outEndSpeed = outTargetSpeed,
                    inStartSpeed = inStartSpeed,
                    inEndSpeed = 1f,
                    useBassSwap = useBass,
                    bassSwapStrength = bassStrength,
                    targetBpm = midBpm,
                    label = "MIXING · ${midBpm.roundToInt()} BPM",
                )
            }

            // Large BPM mismatch: clean audible bass-swap transition with silence trim
            if (keyCompat < 0.42f) {
                val trimMs = (crossfadeSec.coerceIn(3, 6) * 800L).coerceIn(3_500L, 4_800L)
                return MixPlan(
                    style = MixStyle.QUICK_TRIM,
                    triggerAtMs = (cueOut - trimMs).coerceAtLeast(5_000L),
                    durationMs = trimMs,
                    inStartMs = cueIn,
                    useBassSwap = useBass,
                    bassSwapStrength = bassStrength,
                    label = "AUTOMIX",
                )
            }
        }

        // Fallback when analysis is unavailable/disabled: equal-power + customizable bass-swap + silence trim
        val fallbackMs = (crossfadeSec.coerceIn(2, 12) * 1_000L).coerceAtMost(cueOut / 3)
        return MixPlan(
            style = MixStyle.EQUAL_POWER,
            triggerAtMs = (cueOut - fallbackMs).coerceAtLeast(5_000L),
            durationMs = fallbackMs,
            inStartMs = cueIn,
            useBassSwap = useBass,
            bassSwapStrength = bassStrength,
            label = "AUTOMIX",
        )
    }

    /** Handles half-time / double-time tempo pairs (e.g. 72 BPM vs 144 BPM). */
    private fun alignOctave(reference: Float, candidate: Float): Float {
        var best = candidate
        var bestDiff = abs(reference - candidate)
        listOf(candidate * 2f, candidate * 0.5f).forEach { alt ->
            val d = abs(reference - alt)
            if (d < bestDiff) {
                bestDiff = d
                best = alt
            }
        }
        return best
    }

    private fun alignToBeatPhase(baseMs: Long, beatPhaseMs: Long, bpm: Float): Long {
        if (bpm < 60f) return baseMs
        val beatMs = (60_000f / bpm).toLong().coerceAtLeast(300L)
        if (baseMs <= beatPhaseMs) return beatPhaseMs.coerceAtMost(6_000L)
        val delta = (baseMs - beatPhaseMs) % beatMs
        val snap = if (delta == 0L) baseMs else baseMs + (beatMs - delta)
        return snap.coerceIn(0L, 10_000L)
    }
}
