package com.visionmusic.app.data

import android.util.Base64
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.text.Normalizer
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec
import kotlin.math.abs

/**
 * Direct JioSaavn high-quality audio resolver (up to 320 kbps AAC/M4A).
 * Strictly validates title, artist, and duration before returning a stream so
 * mismatched songs fall back cleanly to YouTube Music Opus.
 */
object JioSaavnClient {
    private const val TAG = "VisionSaavn"
    private const val DES_KEY = "38346591"
    private const val BASE = "https://www.jiosaavn.com/api.php"
    private val json = Json { ignoreUnknownKeys = true }

    private val NOISE_RE = Regex(
        """(\[[^\]]*\]|\([^)]*\)|\b(official|music\s+video|video\s+song|full\s+song|lyrical|lyrics|audio|hd|4k|8k|mv|visualizer|ft\.?|feat\.?|featuring)\b)""",
        RegexOption.IGNORE_CASE,
    )
    private val NON_ALNUM_RE = Regex("""[^\p{L}\p{N}\s]+""")
    private val WS_RE = Regex("""\s+""")

    private val httpClient: OkHttpClient = YouTubeMusicClient.httpClient.newBuilder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()

    private val LABEL_ARTIST_RE = Regex(
        """\b(t-series|zee\s*music(\s*company)?|sony\s*music(\s*india)?|saregama(\s*music)?|yrf|yash\s*raj\s*films|tips\s*(official|music)?|speed\s*records|universal\s*music|warner\s*music|shemaroo|eros\s*now|dharma|red\s*chillies|vevo|topic)\b""",
        RegexOption.IGNORE_CASE,
    )

    suspend fun resolveBestStream(
        title: String,
        artist: String,
        durationSec: Long,
    ): ResolvedAudioStream? = withContext(Dispatchers.IO) {
        val cleanTitle = cleanQueryPart(title)
        if (cleanTitle.length < 2) {
            Log.d(TAG, "Skipping JioSaavn: title too short ('$title')")
            return@withContext null
        }
        val rawPrimaryArtist = YouTubeMusicClient.extractPrimaryArtistName(artist)
        val cleanArtist = if (LABEL_ARTIST_RE.containsMatchIn(rawPrimaryArtist)) "" else rawPrimaryArtist

        // Only fall back to bare title search when we have NO real artist (e.g. label/topic channel)
        val queries = buildList {
            if (cleanArtist.isNotBlank()) {
                add("$cleanTitle $cleanArtist")
            } else {
                add(cleanTitle)
            }
        }.distinct()

        var picked: Candidate? = null
        var bestOverallScore = -1
        var bestOverallTitle = ""

        for (query in queries) {
            val encoded = URLEncoder.encode(query, "UTF-8")
            val url = "$BASE?__call=search.getResults&_format=json&_marker=0&api_version=4&ctx=web6dot0&n=6&p=1&q=$encoded"
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36")
                .build()

            val root = runCatching {
                httpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) {
                        Log.w(TAG, "Search HTTP ${resp.code} for '$query'")
                        return@use null
                    }
                    json.parseToJsonElement(resp.body.string()) as? JsonObject
                }
            }.onFailure { Log.w(TAG, "Search failed for '$query': ${it.message}") }.getOrNull() ?: continue

            val results = root["results"] as? JsonArray ?: continue
            var best: Candidate? = null
            var bestScore = -1

            for (el in results) {
                val obj = el as? JsonObject ?: continue
                val candTitle = decodeHtml(obj["title"]?.jsonPrimitive?.contentOrNull.orEmpty())
                val more = obj["more_info"]?.jsonObject ?: continue
                val encUrl = more["encrypted_media_url"]?.jsonPrimitive?.contentOrNull ?: continue
                val candDur = more["duration"]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: 0L
                val is320 = more["320kbps"]?.jsonPrimitive?.contentOrNull.equals("true", ignoreCase = true)
                val candArtists = more["artistMap"]?.jsonObject
                    ?.get("primary_artists")?.jsonArray
                    ?.mapNotNull { (it as? JsonObject)?.get("name")?.jsonPrimitive?.contentOrNull?.let(::decodeHtml) }
                    ?.joinToString(" ")
                    .orEmpty()

                val score = scoreMatch(cleanTitle, cleanArtist, durationSec, candTitle, candArtists, candDur)
                if (score > bestScore) {
                    bestScore = score
                    best = Candidate(candTitle, encUrl, is320, candDur)
                }
            }

            if (bestScore > bestOverallScore) {
                bestOverallScore = bestScore
                bestOverallTitle = best?.title.orEmpty()
            }
            if (best != null && bestScore >= 82) {
                picked = best
                break
            }
        }

        // Strict threshold prevents playing wrong covers/remixes instead of falling back to YT Opus
        val matched = picked ?: run {
            Log.d(TAG, "No confident JioSaavn match for '$cleanTitle' / '$cleanArtist' (best='$bestOverallTitle' score=$bestOverallScore)")
            return@withContext null
        }
        val streamUrl = decryptMediaUrl(matched.encryptedUrl, prefer320 = matched.is320) ?: return@withContext null

        Log.d(TAG, "Matched '${matched.title}' score=$bestOverallScore 320=${matched.is320} dur=${matched.durationSec}s")
        ResolvedAudioStream(
            url = streamUrl,
            mimeType = "audio/mp4",
            bitrateKbps = if (matched.is320) 320 else 160,
            durationSec = matched.durationSec,
            sourceName = "JIO SAAVN",
        )
    }

    private data class Candidate(
        val title: String,
        val encryptedUrl: String,
        val is320: Boolean,
        val durationSec: Long,
    )

    private fun scoreMatch(
        queryTitle: String,
        queryArtist: String,
        queryDurSec: Long,
        candTitle: String,
        candArtists: String,
        candDurSec: Long,
    ): Int {
        val qt = normalizeTokens(queryTitle)
        val ct = normalizeTokens(candTitle)
        if (qt.isEmpty() || ct.isEmpty()) return 0

        val common = qt.count { it in ct }
        val coverage = common.toFloat() / qt.size.toFloat()
        if (coverage < 0.80f) return 0

        var score = (coverage * 55).toInt()
        val normQ = normalizePlain(queryTitle)
        val normC = normalizePlain(candTitle)
        val exactTitle = normQ == normC
        if (exactTitle) score += 25
        else if (normC.startsWith(normQ)) score += 10

        // Hard-reject mismatched version tags (remix/lofi/instrumental/slowed/karaoke/cover)
        val versionTags = listOf("remix", "lofi", "slowed", "reverb", "instrumental", "karaoke", "cover", "8d", "mashup")
        val qLow = queryTitle.lowercase()
        val cLow = candTitle.lowercase()
        for (tag in versionTags) {
            if ((tag in cLow) != (tag in qLow)) return 0
        }

        // Strict duration check: reject wrong songs immediately
        val durDiff = if (queryDurSec > 0 && candDurSec > 0) abs(queryDurSec - candDurSec) else -1L
        if (durDiff > 10L) return 0

        // Strict artist verification: never let an unrelated song hijack a regional/Bhojpuri track
        if (queryArtist.isNotBlank()) {
            val qa = normalizeTokens(queryArtist)
            val ca = normalizeTokens(candArtists)
            val artistHits = if (qa.isNotEmpty() && ca.isNotEmpty()) qa.count { it in ca } else 0
            if (artistHits > 0) {
                score += 22
            } else if (exactTitle && qt.size >= 3 && durDiff in 0L..3L) {
                // Rare case: exact multi-word title AND duration within ±3s when artist formatting differs
                score += 0
            } else {
                return 0
            }
        } else if (!exactTitle || durDiff !in 0L..5L) {
            // Without artist info, require exact title AND tight duration match
            return 0
        }

        if (durDiff >= 0L) {
            score += when {
                durDiff <= 3 -> 15
                durDiff <= 7 -> 8
                else -> 0
            }
        }
        return score
    }

    private fun decryptMediaUrl(encryptedBase64: String, prefer320: Boolean): String? {
        return runCatching {
            val encrypted = Base64.decode(encryptedBase64, Base64.DEFAULT)
            val keySpec = SecretKeySpec(DES_KEY.toByteArray(Charsets.UTF_8), "DES")
            val cipher = Cipher.getInstance("DES/ECB/PKCS5Padding")
            cipher.init(Cipher.DECRYPT_MODE, keySpec)
            val rawUrl = String(cipher.doFinal(encrypted), Charsets.UTF_8).trim()
            if (!rawUrl.startsWith("http")) return null
            if (prefer320) {
                rawUrl
                    .replace("_96.mp4", "_320.mp4")
                    .replace("_160.mp4", "_320.mp4")
            } else {
                rawUrl.replace("_96.mp4", "_160.mp4")
            }
        }.onFailure { Log.w(TAG, "DES decrypt failed: ${it.message}") }.getOrNull()
    }

    private val HASHTAG_RE = Regex("""#[^\s]+""")
    private val GENERIC_SEG_RE = Regex("""^(video|audio|official|song|full\s+song|new\s+song|latest|ft|feat|shorts?|reels?|bhojpuri\s+song|maghi\s+song|hindi\s+song|\d{4})$""", RegexOption.IGNORE_CASE)
    private val LATIN_WORD_RE = Regex("""[a-zA-Z]{2,}""")

    private fun cleanQueryPart(raw: String): String {
        val noBrackets = raw.replace(NOISE_RE, " ").replace(HASHTAG_RE, " ")
        val segments = noBrackets.split("|", "｜")
            .map { seg ->
                seg.replace(Regex("""\bfrom\s+["'].*""", RegexOption.IGNORE_CASE), " ")
                    .replace(Regex("""\b(song|video|movie|audio|official)\s*[:\-].*""", RegexOption.IGNORE_CASE), " ")
                    .replace(Regex("""^\s*[-–—:,]+\s*|\s*[-–—:,]+\s*$"""), "")
                    .replace(WS_RE, " ")
                    .trim()
            }
            .filter { it.length >= 3 && !GENERIC_SEG_RE.matches(it) }
        if (segments.isEmpty()) return ""
        // Prefer first meaningful segment; if first is purely non-Latin/short and a clean Latin title exists later, pick it
        val first = segments.first()
        return if (LATIN_WORD_RE.containsMatchIn(first)) first else {
            segments.firstOrNull { LATIN_WORD_RE.containsMatchIn(it) && it.split(" ").size in 1..6 } ?: first
        }
    }

    private fun normalizePlain(raw: String): String {
        val nfd = Normalizer.normalize(raw.lowercase(), Normalizer.Form.NFD)
        return nfd.replace(Regex("\\p{M}+"), "").replace(NON_ALNUM_RE, " ").replace(WS_RE, " ").trim()
    }

    private fun normalizeTokens(raw: String): Set<String> =
        normalizePlain(raw).split(" ").filter { it.length >= 2 }.toSet()

    private fun decodeHtml(s: String): String =
        s.replace("&amp;", "&")
            .replace("&quot;", "\"")
            .replace("&#039;", "'")
            .replace("&apos;", "'")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
}
