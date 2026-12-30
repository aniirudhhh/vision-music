package com.visionmusic.app.data

import android.util.Log
import android.util.Xml
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.Request
import org.xmlpull.v1.XmlPullParser
import java.io.StringReader
import java.net.URLEncoder
import java.text.Normalizer
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs

data class LyricWord(
    val startMs: Long,
    val endMs: Long,
    val text: String,
)

data class LyricLine(
    val timeMs: Long,
    val text: String,
    val endTimeMs: Long = 0L,
    val words: List<LyricWord> = emptyList(),
)

data class LyricsResult(
    val trackName: String,
    val artistName: String,
    val synced: List<LyricLine>,
    val plain: List<String>,
    val source: String = "LRCLIB",
) {
    val isSynced: Boolean get() = synced.isNotEmpty()
    val isWordSynced: Boolean get() = synced.any { it.words.isNotEmpty() }
    val isEmpty: Boolean get() = synced.isEmpty() && plain.isEmpty()
}

internal data class LyricsCandidate(
    val trackName: String,
    val artistName: String,
    val durationSec: Double,
    val syncedLyrics: String,
    val plainLyrics: String,
    val instrumental: Boolean = false,
)

private data class BiniCandidate(
    val trackName: String,
    val artistName: String,
    val albumName: String,
    val durationSec: Double,
    val lyricsUrl: String,
    val timingType: String,
)

private data class ProviderOutcome(
    val result: LyricsResult? = null,
    val score: Int = Int.MIN_VALUE,
    val verifiedMeta: Boolean = false,
    val networkOk: Boolean = false,
) {
    fun rankValue(): Int {
        val r = result ?: return Int.MIN_VALUE
        val syncBonus = when {
            r.isWordSynced && verifiedMeta -> 48
            r.isWordSynced -> 32
            r.isSynced && verifiedMeta -> 24
            r.isSynced -> 12
            verifiedMeta -> 4
            else -> 0
        }
        return score + syncBonus
    }
}

internal data class LyricsQueryPlan(
    val primaryTrack: String,
    val artistHints: List<String>,
    val structuredPairs: List<Pair<String, String>>, // (trackName, artistName)
    val searchQueries: List<String>,
)

/**
 * Concurrent multi-source synced lyrics client (zero keys, zero DRM).
 *
 * Queries three public lyrics sources in parallel:
 * 1. BiniLyrics (`https://lrc.red/api/v1`) — word/line-synced TTML (often Apple-grade timing)
 * 2. LyricsPlus (`https://lyricsplus.binimum.org/v2/lyrics/get`) — word/line-synced JSON
 * 3. LRCLIB (`https://lrclib.net`) — reliable community LRC & plain lyrics
 *
 * Every candidate is strictly validated on title coverage/F1, artist match, duration tolerance,
 * and version-tag mismatches (karaoke/instrumental/remix/slowed/cover) so wrong lyrics are never
 * returned. Verified word-synced results rank highest, followed by line-synced, then plain.
 */
object LyricsClient {
    private const val TAG = "VisionLyrics"
    private const val USER_AGENT = "VISION-Music/0.2 (https://github.com/aniirudhhh/vision-music)"
    private const val LRCLIB_GET_BASE = "https://lrclib.net/api/get"
    private const val LRCLIB_SEARCH_BASE = "https://lrclib.net/api/search"
    private const val LYRICSPLUS_GET_BASE = "https://lyricsplus.binimum.org/v2/lyrics/get"
    private const val BINI_SEARCH_BASE = "https://lrc.red/api/v1"
    private const val BINI_ALLOWED_HOST = "lrc.red"
    private const val MAX_LYRICS_BYTES = 256 * 1024

    private val json = Json { ignoreUnknownKeys = true }
    private val cache = ConcurrentHashMap<String, LyricsResult>()

    fun cachedCount(): Int = cache.size

    fun clearCache() {
        cache.clear()
    }

    private val BRACKET_NOISE_RE = Regex("""(\[[^\]]*\]|\([^)]*\)|\{[^\}]*\}|#[^\s]+)""")
    private val TAG_NOISE_RE = Regex(
        """\b(official\s+(music\s+|lyric(al)?\s+|video\s+|audio\s+)?(video|audio|lyric(al)?|visualizer|mv)?|full\s+(video\s+|audio\s+|hd\s+|4k\s+|8k\s+)?(song|video|audio)?|video\s+song|audio\s+song|music\s+video|lyric(al)?\s+(video|song)?|lyrical|lyrics|visualizer|hd\s+video|uhd|4k|8k|hd|hq|mv|jukebox|teaser|trailer|promo|status|whatsapp\s+status|shorts|reels?|ft\.?|feat\.?|featuring|starring|prod\.?\s+by|directed\s+by|music\s+by|presents?|release|latest\s+song|new\s+song)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val STANDALONE_LABEL_NOISE_RE = Regex(
        """\b(t-series|zee\s*music(\s*company)?|sony\s*music(\s*india)?(\s*vevo)?|saregama(\s*music)?|yrf|yash\s*raj\s*films|tips\s*(official|music)?|vevo|speed\s*records|desimusicfactory|white\s*hill\s*music|universal\s*music|warner\s*music|official|music\s*channel|records|entertainment|studios?|topic)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val GENERIC_CHANNEL_SUFFIX_RE = Regex(
        """(\s*-\s*topic|\s*vevo|\s*official(\s*channel)?|\s*music(\s*india|\s*company)?|\s*entertainment|\s*records|\s*films|\s*studios?)$""",
        RegexOption.IGNORE_CASE,
    )
    private val LABEL_CHANNEL_RE = Regex(
        """(t-series|zeemusic|zee\s*music|sonymusic|sony\s*music|saregama|yrf|tips|shemaroo|eros\s*now|speed\s*records|white\s*hill|jjust|panorama|ishtar|dharma|red\s*chillies|colors\s*tv|star\s*plus|set\s*india|netflix|amazon\s*prime|mx\s*player)""",
        RegexOption.IGNORE_CASE,
    )
    private val VERSION_MODIFIERS = listOf(
        "instrumental", "karaoke", "sped up", "slowed", "reverb",
        "lofi", "lo fi", "remix", "cover", "acoustic", "8d", "live", "unplugged", "mashup",
    )
    private val STOP_WORDS = setOf(
        "the", "a", "an", "of", "and", "or", "to", "in", "on", "at", "by", "for", "with", "from",
        "is", "it", "my", "me", "you", "your", "be", "la", "le", "de",
    )
    private val LRC_META_OFFSET_RE = Regex("""\[offset:\s*([+-]?\d+)\s*\]""", RegexOption.IGNORE_CASE)
    private val LRC_TAG_RE = Regex("""\[(\d{1,2}):(\d{2})(?:[.:](\d{1,3}))?\]""")
    private val LRC_META_LINE_RE = Regex("""^\[(ar|ti|al|au|length|by|offset|re|ve):.*\]$""", RegexOption.IGNORE_CASE)
    private val TRAILING_SONG_RE = Regex("""\s+songs?$""", RegexOption.IGNORE_CASE)

    suspend fun fetchLyrics(
        videoId: String,
        title: String,
        author: String,
        durationSec: Long,
    ): LyricsResult? = withContext(Dispatchers.IO) {
        cache[videoId]?.let { cached ->
            return@withContext if (cached.isEmpty) null else cached
        }

        val plan = buildQueryPlan(title, author)
        if (plan.primaryTrack.isBlank() && plan.searchQueries.isEmpty()) {
            return@withContext null
        }

        val outcomes = coroutineScope {
            val biniDeferred = async {
                withTimeoutOrNull(7_000L) { fetchFromBiniLyrics(title, author, durationSec, plan) }
                    ?: ProviderOutcome()
            }
            val lyricsPlusDeferred = async {
                withTimeoutOrNull(6_000L) { fetchFromLyricsPlus(title, author, durationSec, plan) }
                    ?: ProviderOutcome()
            }
            val lrclibDeferred = async {
                withTimeoutOrNull(7_000L) { fetchFromLrclib(title, author, durationSec, plan) }
                    ?: ProviderOutcome()
            }
            listOf(
                biniDeferred.await(),
                lyricsPlusDeferred.await(),
                lrclibDeferred.await(),
            )
        }

        val anyNetworkOk = outcomes.any { it.networkOk }
        val winner = outcomes
            .filter { it.result != null && !it.result.isEmpty }
            .maxByOrNull { it.rankValue() }

        val finalResult = winner?.result
        if (finalResult != null) {
            Log.d(
                TAG,
                "Selected ${finalResult.source} (rank=${winner.rankValue()}, score=${winner.score}, " +
                    "word=${finalResult.isWordSynced}, synced=${finalResult.isSynced}, " +
                    "verified=${winner.verifiedMeta}) for '${finalResult.trackName}' - '${finalResult.artistName}'",
            )
        } else if (anyNetworkOk) {
            Log.d(TAG, "No confident multi-source match for '$title' by '$author'")
        }

        // Only cache real network outcomes so transient offline errors can retry later.
        if (anyNetworkOk) {
            cache[videoId] = finalResult ?: LyricsResult("", "", emptyList(), emptyList(), source = "")
        }
        finalResult
    }

    // -------------------------------------------------------------------------
    // Provider 1: LRCLIB (https://lrclib.net)
    // -------------------------------------------------------------------------

    private fun fetchFromLrclib(
        title: String,
        author: String,
        durationSec: Long,
        plan: LyricsQueryPlan,
    ): ProviderOutcome {
        val candidates = LinkedHashMap<String, LyricsCandidate>()
        var anyNetworkOk = false

        // 1. Exact `/api/get` lookup when we have crisp (track, artist) pairs
        for ((track, artist) in plan.structuredPairs.take(2)) {
            if (track.length >= 2 && artist.length >= 2) {
                val res = runCatching { queryLrclibGet(track, artist, durationSec) }
                if (res.isSuccess) anyNetworkOk = true
                res.getOrNull()?.let { c -> candidates[candidateKey(c)] = c }
            }
        }

        var bestScored = pickBestCandidate(title, author, durationSec, plan, candidates.values.toList())
        if (bestScored != null && bestScored.first.syncedLyrics.isNotBlank() && bestScored.second >= 95) {
            val built = toLyricsResult(bestScored.first, source = "LRCLIB")
            if (built != null) {
                return ProviderOutcome(result = built, score = bestScored.second, verifiedMeta = true, networkOk = true)
            }
        }

        // 2. Structured `/api/search?track_name=&artist_name=`
        for ((track, artist) in plan.structuredPairs.take(2)) {
            if (track.length >= 2 && artist.length >= 2) {
                val res = runCatching { queryLrclibStructuredSearch(track, artist) }
                if (res.isSuccess) anyNetworkOk = true
                res.getOrNull().orEmpty().forEach { c -> candidates.putIfAbsent(candidateKey(c), c) }
            }
        }

        bestScored = pickBestCandidate(title, author, durationSec, plan, candidates.values.toList())
        if (bestScored == null || bestScored.first.syncedLyrics.isBlank() || bestScored.second < 85) {
            // 3. Focused `/api/search?q=` fallback
            for (q in plan.searchQueries.take(3)) {
                val res = runCatching { queryLrclibSearch(q) }
                if (res.isSuccess) anyNetworkOk = true
                res.getOrNull().orEmpty().forEach { c -> candidates.putIfAbsent(candidateKey(c), c) }
                bestScored = pickBestCandidate(title, author, durationSec, plan, candidates.values.toList())
                if (bestScored != null && bestScored.first.syncedLyrics.isNotBlank() && bestScored.second >= 90) {
                    break
                }
            }
        }

        val built = bestScored?.let { (cand, _) -> toLyricsResult(cand, source = "LRCLIB") }
        return ProviderOutcome(
            result = built,
            score = bestScored?.second ?: Int.MIN_VALUE,
            verifiedMeta = built != null,
            networkOk = anyNetworkOk,
        )
    }

    // -------------------------------------------------------------------------
    // Provider 2: LyricsPlus (https://lyricsplus.binimum.org)
    // -------------------------------------------------------------------------

    private fun fetchFromLyricsPlus(
        title: String,
        author: String,
        durationSec: Long,
        plan: LyricsQueryPlan,
    ): ProviderOutcome {
        val pairs = buildProviderPairs(plan)
        if (pairs.isEmpty()) return ProviderOutcome()

        var anyNetworkOk = false
        var bestOutcome: ProviderOutcome? = null

        for ((track, artist) in pairs.take(2)) {
            val res = runCatching { queryLyricsPlus(track, artist, durationSec) }
            if (res.isSuccess) anyNetworkOk = true
            val body = res.getOrNull() ?: continue
            val outcome = parseLyricsPlusResponse(body, title, author, durationSec, plan) ?: continue
            if (bestOutcome == null || outcome.rankValue() > bestOutcome.rankValue()) {
                bestOutcome = outcome
            }
            if (outcome.verifiedMeta && outcome.result?.isWordSynced == true && outcome.score >= 100) {
                break
            }
        }

        return bestOutcome?.copy(networkOk = true) ?: ProviderOutcome(networkOk = anyNetworkOk)
    }

    private fun queryLyricsPlus(track: String, artist: String, durationSec: Long): String? {
        val tEnc = URLEncoder.encode(track.take(80), "UTF-8")
        val aEnc = URLEncoder.encode(artist.take(80), "UTF-8")
        val durParam = if (durationSec > 0L) "&duration=$durationSec" else ""
        val req = Request.Builder()
            .url("$LYRICSPLUS_GET_BASE?title=$tEnc&artist=$aEnc$durParam")
            .header("User-Agent", USER_AGENT)
            .header("Accept", "application/json")
            .build()
        return YouTubeMusicClient.httpClient.newCall(req).execute().use { resp ->
            when {
                resp.isSuccessful -> readBoundedBody(resp.body.byteStream())
                resp.code == 404 -> null
                else -> throw IllegalStateException("LyricsPlus HTTP ${resp.code}")
            }
        }
    }

    private fun parseLyricsPlusResponse(
        body: String,
        videoTitle: String,
        videoAuthor: String,
        videoDurationSec: Long,
        plan: LyricsQueryPlan,
    ): ProviderOutcome? {
        val root = runCatching { json.parseToJsonElement(body) as? JsonObject }.getOrNull() ?: return null
        val lyricsArr = root["lyrics"] as? JsonArray ?: return null
        if (lyricsArr.isEmpty()) return null

        val metadata = root["metadata"] as? JsonObject
        val metaTitle = metadata?.get("title")?.jsonPrimitive?.contentOrNull.orEmpty().trim()
        val metaArtist = metadata?.get("artist")?.jsonPrimitive?.contentOrNull.orEmpty().trim()
        val metaAlbum = metadata?.get("album")?.jsonPrimitive?.contentOrNull.orEmpty().trim()
        val totalDurStr = metadata?.get("totalDuration")?.jsonPrimitive?.contentOrNull.orEmpty().trim()
        val metaDurationSec = parseDurationToMs(totalDurStr)?.let { it / 1000.0 } ?: 0.0

        val synced = mutableListOf<LyricLine>()
        val plain = mutableListOf<String>()
        var lastEndMs = 0L

        for (el in lyricsArr) {
            val item = el as? JsonObject ?: continue
            val text = item["text"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val startMs = item["time"]?.jsonPrimitive?.longOrNull ?: -1L
            val durMs = (item["duration"]?.jsonPrimitive?.longOrNull ?: 0L).coerceAtLeast(0L)
            val endMs = if (startMs >= 0L && durMs > 0L) startMs + durMs else 0L

            val words = mutableListOf<LyricWord>()
            val syllabusArr = item["syllabus"] as? JsonArray
            if (syllabusArr != null && syllabusArr.isNotEmpty()) {
                for (sylEl in syllabusArr) {
                    val syl = sylEl as? JsonObject ?: continue
                    val wText = syl["text"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    val wStart = syl["time"]?.jsonPrimitive?.longOrNull ?: continue
                    val wDur = (syl["duration"]?.jsonPrimitive?.longOrNull ?: 0L).coerceAtLeast(0L)
                    if (wText.isNotEmpty()) {
                        words.add(LyricWord(wStart.coerceAtLeast(0L), (wStart + wDur).coerceAtLeast(wStart), wText))
                    }
                }
            }

            val lineText = text.ifBlank { words.joinToString("") { it.text } }.trim()
            if (lineText.isEmpty()) continue
            plain.add(lineText)
            if (startMs >= 0L) {
                synced.add(
                    LyricLine(
                        timeMs = startMs,
                        text = lineText,
                        endTimeMs = endMs,
                        words = if (words.size >= 2) words else emptyList(),
                    ),
                )
                lastEndMs = maxOf(lastEndMs, endMs.takeIf { it > 0L } ?: startMs)
            }
        }

        if (synced.isEmpty() && plain.isEmpty()) return null
        val sortedSynced = synced.sortedBy { it.timeMs }.distinctBy { it.timeMs to it.text }
        val result = LyricsResult(
            trackName = metaTitle.ifBlank { plan.primaryTrack },
            artistName = metaArtist.ifBlank { plan.artistHints.firstOrNull().orEmpty() },
            synced = sortedSynced,
            plain = if (sortedSynced.isEmpty()) plain else emptyList(),
            source = "LyricsPlus",
        )

        val inferredDurSec = when {
            metaDurationSec > 0.0 -> metaDurationSec
            lastEndMs > 0L -> lastEndMs / 1000.0
            else -> 0.0
        }

        // Case A: Response includes title & artist metadata — validate strictly like LRCLIB.
        if (metaTitle.isNotBlank() && metaArtist.isNotBlank()) {
            val cand = LyricsCandidate(
                trackName = metaTitle,
                artistName = metaArtist,
                durationSec = if (metaDurationSec > 0.0) metaDurationSec else inferredDurSec,
                syncedLyrics = if (sortedSynced.isNotEmpty()) "yes" else "",
                plainLyrics = plain.joinToString("\n"),
                instrumental = false,
            )
            // Extra guard: if metadata reports no totalDuration and lastEndMs exceeds song end, reject.
            if (videoDurationSec > 0L && lastEndMs > (videoDurationSec + 10L) * 1000L) {
                return null
            }
            val score = scoreCandidate(videoTitle, videoAuthor, videoDurationSec, plan, cand)
            if (score < 85) return null
            return ProviderOutcome(result = result, score = score, verifiedMeta = true, networkOk = true)
        }

        // Case B: Metadata omitted (common for QQ Music entries on LyricsPlus).
        // Apply strict duration & version-modifier sanity checks so wrong songs never slip through.
        if (videoDurationSec <= 0L || sortedSynced.size < 4) return null
        val rawTitleLower = videoTitle.lowercase()
        val metaLower = "$metaTitle $metaAlbum".lowercase()
        for (mod in VERSION_MODIFIERS) {
            if (rawTitleLower.contains(mod) || metaLower.contains(mod)) {
                return null
            }
        }
        if (metaDurationSec > 0.0 && abs(metaDurationSec - videoDurationSec.toDouble()) > 12.0) {
            return null
        }
        if (lastEndMs > (videoDurationSec + 10L) * 1000L) {
            return null
        }
        if (lastEndMs < videoDurationSec * 300L) {
            return null
        }

        val durDiff = if (metaDurationSec > 0.0) abs(metaDurationSec - videoDurationSec.toDouble()) else 8.0
        val baseScore = when {
            durDiff <= 3.0 -> 96
            durDiff <= 7.0 -> 92
            else -> 88
        }
        return ProviderOutcome(result = result, score = baseScore, verifiedMeta = false, networkOk = true)
    }

    // -------------------------------------------------------------------------
    // Provider 3: BiniLyrics (https://lrc.red)
    // -------------------------------------------------------------------------

    private fun fetchFromBiniLyrics(
        title: String,
        author: String,
        durationSec: Long,
        plan: LyricsQueryPlan,
    ): ProviderOutcome {
        val pairs = buildProviderPairs(plan)
        if (pairs.isEmpty()) return ProviderOutcome()

        var anyNetworkOk = false
        val allCandidates = LinkedHashMap<String, BiniCandidate>()

        for ((track, artist) in pairs.take(2)) {
            val res = runCatching { queryBiniSearch(track, artist, durationSec) }
            if (res.isSuccess) anyNetworkOk = true
            res.getOrNull().orEmpty().forEach { c ->
                val key = "${normalizeText(c.trackName)}|${normalizeText(c.artistName)}|${c.durationSec.toInt()}|${c.timingType}"
                allCandidates.putIfAbsent(key, c)
            }
        }

        val scored = allCandidates.values
            .filter { it.lyricsUrl.startsWith("https://$BINI_ALLOWED_HOST/") }
            .mapNotNull { c ->
                val asLrclib = LyricsCandidate(
                    trackName = c.trackName,
                    artistName = c.artistName,
                    durationSec = c.durationSec,
                    syncedLyrics = if (c.timingType.equals("word", ignoreCase = true) || c.timingType.equals("line", ignoreCase = true)) "yes" else "",
                    plainLyrics = if (c.timingType.equals("none", ignoreCase = true)) "yes" else "",
                    instrumental = false,
                )
                val baseScore = scoreCandidate(title, author, durationSec, plan, asLrclib)
                if (baseScore < 85) {
                    null
                } else {
                    val timingBonus = when (c.timingType.lowercase()) {
                        "word" -> 12
                        "line" -> 4
                        else -> 0
                    }
                    c to (baseScore + timingBonus)
                }
            }
            .sortedByDescending { it.second }

        for ((cand, score) in scored.take(2)) {
            val body = runCatching { fetchBiniDocument(cand.lyricsUrl) }.getOrNull() ?: continue
            val parsed = parseBiniDocument(body, cand) ?: continue
            if (!parsed.isEmpty) {
                return ProviderOutcome(result = parsed, score = score, verifiedMeta = true, networkOk = true)
            }
        }

        return ProviderOutcome(networkOk = anyNetworkOk)
    }

    private fun queryBiniSearch(track: String, artist: String, durationSec: Long): List<BiniCandidate> {
        val tEnc = URLEncoder.encode(track.take(80), "UTF-8")
        val aEnc = URLEncoder.encode(artist.take(80), "UTF-8")
        val durParam = if (durationSec > 0L) "&duration=$durationSec" else ""
        val req = Request.Builder()
            .url("$BINI_SEARCH_BASE?track=$tEnc&artist=$aEnc$durParam")
            .header("User-Agent", USER_AGENT)
            .header("Accept", "application/json")
            .build()
        return YouTubeMusicClient.httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                if (resp.code == 404) return emptyList()
                throw IllegalStateException("BiniLyrics HTTP ${resp.code}")
            }
            val body = readBoundedBody(resp.body.byteStream()) ?: return emptyList()
            val root = json.parseToJsonElement(body) as? JsonObject ?: return emptyList()
            val arr = root["results"] as? JsonArray ?: return emptyList()
            arr.mapNotNull { el ->
                val obj = el as? JsonObject ?: return@mapNotNull null
                val trackName = obj["track_name"]?.jsonPrimitive?.contentOrNull.orEmpty().trim()
                val artistName = obj["artist_name"]?.jsonPrimitive?.contentOrNull.orEmpty().trim()
                val albumName = obj["album_name"]?.jsonPrimitive?.contentOrNull.orEmpty().trim()
                val duration = obj["duration"]?.jsonPrimitive?.doubleOrNull ?: 0.0
                val lyricsUrl = obj["lyricsUrl"]?.jsonPrimitive?.contentOrNull.orEmpty().trim()
                val timingType = obj["timing_type"]?.jsonPrimitive?.contentOrNull.orEmpty().trim()
                if (trackName.isBlank() || lyricsUrl.isBlank()) return@mapNotNull null
                BiniCandidate(trackName, artistName, albumName, duration, lyricsUrl, timingType)
            }
        }
    }

    private fun fetchBiniDocument(url: String): String? {
        if (!url.startsWith("https://$BINI_ALLOWED_HOST/")) return null
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .header("Accept", "application/ttml+xml, text/plain, */*")
            .build()
        return YouTubeMusicClient.httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return null
            readBoundedBody(resp.body.byteStream())
        }
    }

    private fun parseBiniDocument(body: String, cand: BiniCandidate): LyricsResult? {
        val trimmed = body.trimStart()
        val isTtml = trimmed.startsWith("<") && (trimmed.contains("<tt") || trimmed.contains("<p "))
        if (isTtml) {
            val lines = parseTtml(body)
            if (lines.isNotEmpty()) {
                val hasTiming = lines.any { it.timeMs > 0L || it.endTimeMs > 0L } || !cand.timingType.equals("none", ignoreCase = true)
                return if (hasTiming) {
                    LyricsResult(
                        trackName = cand.trackName,
                        artistName = cand.artistName,
                        synced = lines,
                        plain = emptyList(),
                        source = "BiniLyrics",
                    )
                } else {
                    LyricsResult(
                        trackName = cand.trackName,
                        artistName = cand.artistName,
                        synced = emptyList(),
                        plain = lines.map { it.text },
                        source = "BiniLyrics",
                    )
                }
            }
        }
        val lrcLines = parseLrc(body)
        if (lrcLines.isNotEmpty()) {
            return LyricsResult(
                trackName = cand.trackName,
                artistName = cand.artistName,
                synced = lrcLines,
                plain = emptyList(),
                source = "BiniLyrics",
            )
        }
        return null
    }

    internal fun parseTtml(xml: String): List<LyricLine> = runCatching {
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        parser.setInput(StringReader(xml))

        val out = mutableListOf<LyricLine>()
        var inBody = false
        var inParagraph = false
        var inSpan = false
        var skipDepth = 0

        var pBeginMs = -1L
        var pEndMs = 0L
        var pText = StringBuilder()
        var pWords = mutableListOf<LyricWord>()

        var spanBeginMs = -1L
        var spanEndMs = 0L
        var spanText = StringBuilder()
        var sawSpaceSinceSpan = false

        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    val localName = parser.name.substringAfter(':').lowercase()
                    if (skipDepth > 0) {
                        skipDepth++
                    } else if (localName == "body") {
                        inBody = true
                    } else if (inBody && localName == "p") {
                        val role = attrValue(parser, "role")
                        if (role == "x-translation" || role == "x-roman") {
                            skipDepth = 1
                        } else {
                            inParagraph = true
                            pBeginMs = parseDurationToMs(attrValue(parser, "begin")) ?: -1L
                            pEndMs = parseDurationToMs(attrValue(parser, "end")) ?: 0L
                            pText = StringBuilder()
                            pWords = mutableListOf()
                            sawSpaceSinceSpan = false
                        }
                    } else if (inParagraph && localName == "span") {
                        val role = attrValue(parser, "role")
                        if (role == "x-bg" || role == "x-translation" || role == "x-roman") {
                            skipDepth = 1
                        } else {
                            inSpan = true
                            spanBeginMs = parseDurationToMs(attrValue(parser, "begin")) ?: -1L
                            spanEndMs = parseDurationToMs(attrValue(parser, "end")) ?: 0L
                            spanText = StringBuilder()
                            if (sawSpaceSinceSpan && pWords.isNotEmpty()) {
                                val prev = pWords.removeAt(pWords.lastIndex)
                                pWords.add(prev.copy(text = if (prev.text.endsWith(" ")) prev.text else "${prev.text} "))
                            }
                            sawSpaceSinceSpan = false
                        }
                    } else if (inParagraph && localName == "br") {
                        pText.append(' ')
                        if (pWords.isNotEmpty()) {
                            val prev = pWords.removeAt(pWords.lastIndex)
                            pWords.add(prev.copy(text = if (prev.text.endsWith(" ")) prev.text else "${prev.text} "))
                        }
                    }
                }

                XmlPullParser.TEXT -> {
                    if (skipDepth == 0 && inParagraph) {
                        val chunk = parser.text.orEmpty()
                        if (inSpan) {
                            spanText.append(chunk)
                            pText.append(chunk)
                        } else if (chunk.isNotBlank()) {
                            pText.append(chunk)
                            if (chunk.endsWith(" ")) sawSpaceSinceSpan = true
                        } else if (chunk.contains(' ') || chunk.contains('\n') || chunk.contains('\t')) {
                            if (pText.isNotEmpty() && !pText.endsWith(" ")) pText.append(' ')
                            sawSpaceSinceSpan = true
                        }
                    }
                }

                XmlPullParser.END_TAG -> {
                    val localName = parser.name.substringAfter(':').lowercase()
                    if (skipDepth > 0) {
                        skipDepth--
                    } else if (inSpan && localName == "span") {
                        val w = spanText.toString()
                        if (w.isNotEmpty() && spanBeginMs >= 0L) {
                            val end = if (spanEndMs >= spanBeginMs) spanEndMs else spanBeginMs
                            pWords.add(LyricWord(spanBeginMs, end, w))
                        }
                        inSpan = false
                    } else if (inParagraph && localName == "p") {
                        val cleanedText = pText.toString().replace(Regex("""\s+"""), " ").trim()
                        val effectiveStart = if (pBeginMs >= 0L) pBeginMs else pWords.firstOrNull()?.startMs ?: -1L
                        val effectiveEnd = if (pEndMs > 0L) pEndMs else pWords.lastOrNull()?.endMs ?: 0L
                        if (cleanedText.isNotEmpty() && effectiveStart >= 0L) {
                            out.add(
                                LyricLine(
                                    timeMs = effectiveStart,
                                    text = cleanedText,
                                    endTimeMs = effectiveEnd,
                                    words = if (pWords.size >= 2) pWords.toList() else emptyList(),
                                ),
                            )
                        }
                        inParagraph = false
                        inSpan = false
                    } else if (localName == "body") {
                        inBody = false
                    }
                }
            }
            event = parser.next()
        }
        out.sortedBy { it.timeMs }.distinctBy { it.timeMs to it.text }
    }.getOrDefault(emptyList())

    private fun attrValue(parser: XmlPullParser, localName: String): String {
        for (i in 0 until parser.attributeCount) {
            val name = parser.getAttributeName(i)
            if (name == localName || name.endsWith(":$localName")) {
                return parser.getAttributeValue(i).orEmpty().trim()
            }
        }
        return ""
    }

    internal fun parseDurationToMs(raw: String): Long? {
        val s = raw.trim().removeSuffix("s")
        if (s.isEmpty()) return null
        return if (s.contains(':')) {
            val parts = s.split(':')
            val secPart = parts.last().toDoubleOrNull() ?: return null
            val totalSec = when (parts.size) {
                2 -> {
                    val m = parts[0].toLongOrNull() ?: return null
                    m * 60.0 + secPart
                }
                3 -> {
                    val h = parts[0].toLongOrNull() ?: return null
                    val m = parts[1].toLongOrNull() ?: return null
                    h * 3600.0 + m * 60.0 + secPart
                }
                else -> return null
            }
            (totalSec * 1000.0).toLong().coerceAtLeast(0L)
        } else {
            val sec = s.toDoubleOrNull() ?: return null
            (sec * 1000.0).toLong().coerceAtLeast(0L)
        }
    }

    private fun readBoundedBody(stream: java.io.InputStream): String? {
        val buf = ByteArray(4096)
        val out = java.io.ByteArrayOutputStream()
        var total = 0
        while (true) {
            val read = stream.read(buf)
            if (read <= 0) break
            total += read
            if (total > MAX_LYRICS_BYTES) return null
            out.write(buf, 0, read)
        }
        return out.toString(Charsets.UTF_8.name())
    }

    private fun buildProviderPairs(plan: LyricsQueryPlan): List<Pair<String, String>> {
        val out = LinkedHashSet<Pair<String, String>>()
        for ((t, a) in plan.structuredPairs) {
            if (t.length >= 2 && a.length >= 2) out.add(t to a)
        }
        if (out.isEmpty() && plan.primaryTrack.length >= 2) {
            val hint = plan.artistHints.firstOrNull().orEmpty()
            if (hint.length >= 2) out.add(plan.primaryTrack to hint)
        }
        return out.toList()
    }

    // -------------------------------------------------------------------------
    // Shared Query Planning, Strict Scoring & LRC Parsing
    // -------------------------------------------------------------------------

    internal fun buildQueryPlan(rawTitle: String, rawAuthor: String): LyricsQueryPlan {
        val cleanedAuthor = cleanAuthor(rawAuthor)
        val rawSegments = rawTitle.split(Regex("""[|｜•]"""))
            .map { cleanSegment(it) }
            .filter { it.length >= 2 }

        val structuredPairs = LinkedHashSet<Pair<String, String>>()
        val artistHints = LinkedHashSet<String>()
        if (cleanedAuthor.isNotBlank()) artistHints.add(cleanedAuthor)

        val firstSeg = rawSegments.firstOrNull().orEmpty()
        var primaryTrack = firstSeg

        // Detect "Artist - Track" or "Track - Artist" in the primary segment
        val dashParts = splitBySpacedDash(firstSeg)
        if (dashParts.size == 2) {
            val left = dashParts[0].trim()
            val right = dashParts[1].trim()
            val leftLooksLikeAuthor = cleanedAuthor.isNotBlank() && tokenOverlap(left, cleanedAuthor) >= 0.5
            val rightLooksLikeAuthor = cleanedAuthor.isNotBlank() && tokenOverlap(right, cleanedAuthor) >= 0.5
            when {
                leftLooksLikeAuthor -> {
                    primaryTrack = right
                    artistHints.add(left)
                    structuredPairs.add(right to left)
                }
                rightLooksLikeAuthor -> {
                    primaryTrack = left
                    artistHints.add(right)
                    structuredPairs.add(left to right)
                }
                else -> {
                    structuredPairs.add(right to left)
                    structuredPairs.add(left to right)
                    primaryTrack = right
                    artistHints.add(left)
                    artistHints.add(right)
                }
            }
        } else if (dashParts.size >= 3) {
            val first = dashParts.first().trim()
            val rest = dashParts.drop(1).joinToString(" - ").trim()
            if (first.split(' ').size <= 3 && rest.length >= 3) {
                structuredPairs.add(rest to first)
                structuredPairs.add(rest.replace(" - ", "-") to first)
                primaryTrack = rest
                artistHints.add(first)
            }
        }

        // Handle "Track | Movie | Artist" patterns (common on Indian label channels)
        if (primaryTrack.isNotBlank() && rawSegments.size >= 2) {
            for (seg in rawSegments.drop(1).take(3)) {
                val segArtists = seg.split(Regex("""[,&/]"""))
                    .map { it.trim() }
                    .filter { it.length in 3..32 && it.split(' ').size <= 4 }
                for (a in segArtists) {
                    artistHints.add(a)
                    structuredPairs.add(primaryTrack to a)
                }
            }
            if (cleanedAuthor.isNotBlank()) {
                structuredPairs.add(primaryTrack to cleanedAuthor)
            }
        } else if (primaryTrack.isNotBlank() && cleanedAuthor.isNotBlank()) {
            structuredPairs.add(primaryTrack to cleanedAuthor)
        }

        val searchQueries = LinkedHashSet<String>()
        if (primaryTrack.length >= 2) searchQueries.add(primaryTrack)
        if (primaryTrack.contains(" - ")) {
            searchQueries.add(primaryTrack.replace(" - ", " "))
        }
        if (primaryTrack.length >= 2 && cleanedAuthor.isNotBlank() && !primaryTrack.contains(cleanedAuthor, ignoreCase = true)) {
            searchQueries.add("$primaryTrack $cleanedAuthor")
        }
        if (firstSeg.length >= 2 && firstSeg != primaryTrack) {
            searchQueries.add(firstSeg.replace(" - ", " "))
        }

        return LyricsQueryPlan(
            primaryTrack = primaryTrack,
            artistHints = artistHints.toList(),
            structuredPairs = structuredPairs.toList(),
            searchQueries = searchQueries.toList(),
        )
    }

    internal fun pickBestCandidate(
        videoTitle: String,
        videoAuthor: String,
        videoDurationSec: Long,
        plan: LyricsQueryPlan,
        candidates: List<LyricsCandidate>,
    ): Pair<LyricsCandidate, Int>? {
        var bestCand: LyricsCandidate? = null
        var bestScore = Int.MIN_VALUE
        for (c in candidates) {
            if (c.syncedLyrics.isBlank() && c.plainLyrics.isBlank()) continue
            val s = scoreCandidate(videoTitle, videoAuthor, videoDurationSec, plan, c)
            if (s > bestScore) {
                bestScore = s
                bestCand = c
            }
        }
        return if (bestCand != null && bestScore >= 85) bestCand to bestScore else null
    }

    internal fun scoreCandidate(
        videoTitle: String,
        videoAuthor: String,
        videoDurationSec: Long,
        plan: LyricsQueryPlan,
        candidate: LyricsCandidate,
    ): Int {
        val normVideoTitle = normalizeText(cleanSegment(videoTitle))
        val normTrack = normalizeText(candidate.trackName)
        if (normTrack.isBlank() || normVideoTitle.isBlank()) return -1000

        // 1. Title similarity (best match across parsed track hypotheses + full cleaned title)
        val titleHypotheses = buildList {
            if (plan.primaryTrack.isNotBlank()) add(normalizeText(plan.primaryTrack))
            if (plan.primaryTrack.contains(" - ")) add(normalizeText(plan.primaryTrack.replace(" - ", "")))
            plan.structuredPairs.forEach { (t, _) ->
                if (t.isNotBlank()) add(normalizeText(t))
            }
            add(normVideoTitle)
        }.filter { it.isNotBlank() }.distinct()

        val candTrackTokens = significantTokens(normTrack)
        if (candTrackTokens.isEmpty()) return -1000

        var bestTitleCoverage = 0.0
        var bestTitleF1 = 0.0
        var exactTrackMatch = false
        for (hyp in titleHypotheses) {
            val hypTokens = significantTokens(hyp)
            if (hypTokens.isEmpty()) continue
            val common = candTrackTokens.intersect(hypTokens).size.toDouble()
            val coverage = common / candTrackTokens.size.toDouble()
            val recall = common / hypTokens.size.toDouble()
            val f1 = if (coverage + recall > 0.0) 2.0 * coverage * recall / (coverage + recall) else 0.0
            if (coverage > bestTitleCoverage) bestTitleCoverage = coverage
            if (f1 > bestTitleF1) bestTitleF1 = f1
            if (normTrack == hyp || normTrack.replace(" ", "") == hyp.replace(" ", "")) {
                exactTrackMatch = true
            }
        }

        // Also check coverage directly against full cleaned title (so extra movie/actor names don't hurt)
        val fullTitleTokens = significantTokens(normVideoTitle)
        val fullCoverage = if (fullTitleTokens.isNotEmpty()) {
            candTrackTokens.intersect(fullTitleTokens).size.toDouble() / candTrackTokens.size.toDouble()
        } else {
            0.0
        }
        val effectiveCoverage = maxOf(bestTitleCoverage, fullCoverage)

        // HARD REJECT: candidate track name must substantially appear in the video title
        if (effectiveCoverage < 0.80) return -1000
        if (candTrackTokens.size >= 2 && bestTitleF1 < 0.72 && !exactTrackMatch) return -1000

        var score = (effectiveCoverage * 40.0 + bestTitleF1 * 30.0).toInt()
        if (exactTrackMatch) score += 20

        // 2. Artist matching (check both cleaned channel author AND artist hints inside video title)
        val cleanedAuthor = cleanAuthor(videoAuthor)
        val candArtistNorm = normalizeText(candidate.artistName)
        var artistMatched = false
        if (candArtistNorm.isNotBlank()) {
            val authorOverlap = if (cleanedAuthor.isNotBlank()) {
                tokenOverlap(candArtistNorm, cleanedAuthor)
            } else {
                0.0
            }
            val titleArtistOverlap = tokenOverlap(candArtistNorm, normVideoTitle)
            val hintOverlap = plan.artistHints.maxOfOrNull { tokenOverlap(candArtistNorm, it) } ?: 0.0
            val bestArtistOverlap = maxOf(authorOverlap, titleArtistOverlap, hintOverlap)
            when {
                bestArtistOverlap >= 0.75 -> {
                    score += 32
                    artistMatched = true
                }
                bestArtistOverlap >= 0.45 -> {
                    score += 18
                    artistMatched = true
                }
                cleanedAuthor.isNotBlank() && !LABEL_CHANNEL_RE.containsMatchIn(videoAuthor) && !exactTrackMatch -> {
                    score -= 18
                }
            }
        }

        // Strict artist + exactness requirement so wrong songs never pass
        if (!artistMatched && !(exactTrackMatch && videoDurationSec > 0L && candidate.durationSec > 0.0 &&
                abs(candidate.durationSec - videoDurationSec.toDouble()) <= 6.0)
        ) {
            return -1000
        }

        // Strict duration tolerance (prevents matching unrelated songs with similar titles)
        if (videoDurationSec > 0L && candidate.durationSec > 0.0) {
            val diff = abs(candidate.durationSec - videoDurationSec.toDouble())
            val maxAllowed = if (artistMatched && exactTrackMatch) 20.0 else 12.0
            if (diff > maxAllowed) {
                return -1000
            }
            score += when {
                diff <= 3.0 -> 30
                diff <= 7.0 -> 20
                diff <= 12.0 -> 10
                else -> 0
            }
        } else if (!artistMatched) {
            return -1000
        }

        // Hard-reject mismatched version tags (karaoke/instrumental/remix/cover/lofi/slowed)
        val rawTitleLower = videoTitle.lowercase()
        val candMetaLower = "${candidate.trackName} ${candidate.artistName}".lowercase()
        if (candidate.instrumental && !rawTitleLower.contains("instrumental") && !rawTitleLower.contains("karaoke")) {
            return -1000
        }
        for (mod in VERSION_MODIFIERS) {
            val inVideo = rawTitleLower.contains(mod)
            val inCand = candMetaLower.contains(mod)
            if (inCand && !inVideo) {
                return -1000
            } else if (inCand && inVideo) {
                score += 10
            }
        }

        // Small tie-breaker for synced lyrics (never overrides accuracy!)
        if (candidate.syncedLyrics.isNotBlank()) score += 8

        return score
    }

    internal fun parseLrc(raw: String): List<LyricLine> {
        if (raw.isBlank()) return emptyList()
        var offsetMs = 0L
        val out = mutableListOf<LyricLine>()
        for (rawLine in raw.lines()) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue
            val offsetMatch = LRC_META_OFFSET_RE.matchEntire(line)
            if (offsetMatch != null) {
                offsetMs = offsetMatch.groupValues[1].toLongOrNull() ?: 0L
                continue
            }
            if (LRC_META_LINE_RE.matches(line)) continue

            val tags = LRC_TAG_RE.findAll(line).toList()
            if (tags.isEmpty()) continue
            val lastTagEnd = tags.last().range.last + 1
            val text = line.substring(lastTagEnd).trim()
            if (text.isEmpty()) continue

            for (tag in tags) {
                val min = tag.groupValues[1].toLongOrNull() ?: continue
                val sec = tag.groupValues[2].toLongOrNull() ?: continue
                val fracStr = tag.groupValues[3]
                val fracMs = when (fracStr.length) {
                    3 -> fracStr.toLongOrNull() ?: 0L
                    2 -> (fracStr.toLongOrNull() ?: 0L) * 10L
                    1 -> (fracStr.toLongOrNull() ?: 0L) * 100L
                    else -> 0L
                }
                val timeMs = (min * 60_000L + sec * 1000L + fracMs + offsetMs).coerceAtLeast(0L)
                out.add(LyricLine(timeMs, text))
            }
        }
        return out
            .sortedBy { it.timeMs }
            .distinctBy { it.timeMs to it.text }
    }

    private fun cleanSegment(segment: String): String {
        val base = segment
            .replace(BRACKET_NOISE_RE, " ")
            .replace(TAG_NOISE_RE, " ")
            .replace(STANDALONE_LABEL_NOISE_RE, " ")
            .replace(Regex("""[!?,:;._"*`~\\/]+"""), " ")
            .replace(Regex("""\s+[-–—]\s+"""), " - ")
            .replace(Regex("""^\s*[-–—]+\s*|\s*[-–—]+\s*$"""), "")
            .replace(Regex("""\s+"""), " ")
            .trim()
        return if (base.split(' ').size >= 3 && TRAILING_SONG_RE.containsMatchIn(base)) {
            base.replace(TRAILING_SONG_RE, "").trim()
        } else {
            base
        }
    }

    private fun cleanAuthor(rawAuthor: String): String {
        if (rawAuthor.isBlank()) return ""
        if (LABEL_CHANNEL_RE.containsMatchIn(rawAuthor)) return ""
        return rawAuthor
            .replace(GENERIC_CHANNEL_SUFFIX_RE, "")
            .replace(Regex("""\s+"""), " ")
            .trim()
    }

    private fun splitBySpacedDash(text: String): List<String> =
        text.split(Regex("""\s+[-–—]\s+"""))
            .map { it.trim() }
            .filter { it.isNotEmpty() }

    private fun normalizeText(input: String): String {
        val decomposed = Normalizer.normalize(input, Normalizer.Form.NFD)
        return decomposed
            .replace(Regex("""\p{M}+"""), "")
            .lowercase()
            .replace(Regex("""[^\p{L}\p{N}\s]"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
    }

    private fun significantTokens(normalized: String): Set<String> {
        val all = normalized.split(' ').filter { it.length >= 2 }
        val filtered = all.filter { it !in STOP_WORDS }
        return (filtered.ifEmpty { all }).toSet()
    }

    private fun tokenOverlap(a: String, b: String): Double {
        val ta = significantTokens(normalizeText(a))
        val tb = significantTokens(normalizeText(b))
        if (ta.isEmpty() || tb.isEmpty()) return 0.0
        val common = ta.intersect(tb).size.toDouble()
        return common / minOf(ta.size, tb.size).toDouble()
    }

    private fun candidateKey(c: LyricsCandidate): String =
        "${normalizeText(c.trackName)}|${normalizeText(c.artistName)}|${c.durationSec.toInt()}"

    private fun parseCandidate(obj: JsonObject): LyricsCandidate? {
        val track = obj["trackName"]?.jsonPrimitive?.contentOrNull.orEmpty().trim()
        val artist = obj["artistName"]?.jsonPrimitive?.contentOrNull.orEmpty().trim()
        val duration = obj["duration"]?.jsonPrimitive?.doubleOrNull ?: 0.0
        val synced = obj["syncedLyrics"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val plain = obj["plainLyrics"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val instrumental = obj["instrumental"]?.jsonPrimitive?.booleanOrNull ?: false
        if (track.isBlank() || (synced.isBlank() && plain.isBlank())) return null
        return LyricsCandidate(track, artist, duration, synced, plain, instrumental)
    }

    private fun toLyricsResult(c: LyricsCandidate, source: String): LyricsResult? {
        val synced = parseLrc(c.syncedLyrics)
        val plain = c.plainLyrics.lines().map { it.trim() }.filter { it.isNotEmpty() }
        return if (synced.isEmpty() && plain.isEmpty()) null else LyricsResult(c.trackName, c.artistName, synced, plain, source = source)
    }

    private fun queryLrclibGet(track: String, artist: String, durationSec: Long): LyricsCandidate? {
        val tEnc = URLEncoder.encode(track.take(64), "UTF-8")
        val aEnc = URLEncoder.encode(artist.take(64), "UTF-8")
        val durParam = if (durationSec > 0L) "&duration=$durationSec" else ""
        val req = Request.Builder()
            .url("$LRCLIB_GET_BASE?track_name=$tEnc&artist_name=$aEnc$durParam")
            .header("User-Agent", USER_AGENT)
            .header("Accept", "application/json")
            .build()
        return YouTubeMusicClient.httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return null
            val obj = json.parseToJsonElement(resp.body.string()) as? JsonObject ?: return null
            parseCandidate(obj)
        }
    }

    private fun queryLrclibStructuredSearch(track: String, artist: String): List<LyricsCandidate> {
        val tEnc = URLEncoder.encode(track.take(64), "UTF-8")
        val aEnc = URLEncoder.encode(artist.take(64), "UTF-8")
        val req = Request.Builder()
            .url("$LRCLIB_SEARCH_BASE?track_name=$tEnc&artist_name=$aEnc")
            .header("User-Agent", USER_AGENT)
            .header("Accept", "application/json")
            .build()
        return executeSearch(req)
    }

    private fun queryLrclibSearch(query: String): List<LyricsCandidate> {
        val encoded = URLEncoder.encode(query.take(64), "UTF-8")
        val req = Request.Builder()
            .url("$LRCLIB_SEARCH_BASE?q=$encoded")
            .header("User-Agent", USER_AGENT)
            .header("Accept", "application/json")
            .build()
        return executeSearch(req)
    }

    private fun executeSearch(req: Request): List<LyricsCandidate> =
        YouTubeMusicClient.httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return emptyList()
            val arr = json.parseToJsonElement(resp.body.string()) as? JsonArray ?: return emptyList()
            arr.mapNotNull { it as? JsonObject }.mapNotNull(::parseCandidate)
        }
}
