package com.visionmusic.app.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.stream.StreamInfo
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

data class ResolvedAudioStream(
    val url: String,
    val mimeType: String,
    val bitrateKbps: Int,
    val durationSec: Long,
    val sourceName: String = "YOUTUBE OPUS",
)

data class ResolvedVideoStream(
    val url: String,
    val width: Int,
    val height: Int,
    val videoId: String = "",
    val mimeType: String = "video/mp4",
)

/**
 * Dual-source audio resolver:
 * 1. Primary (when enabled and not a music video): **JioSaavn 320 kbps AAC/M4A**
 *    (strict title/artist/duration scoring prevents mismatched tracks).
 * 2. Automatic fallback: on-device **NewPipeExtractor** YouTube Music Opus (`itag 251`) / M4A (`itag 140`).
 */
object AudioStreamExtractor {
    private val initialized = AtomicBoolean(false)
    private val cache = ConcurrentHashMap<String, ResolvedAudioStream>()
    private val videoCache = ConcurrentHashMap<String, ResolvedVideoStream>()
    private val videoAvailability = ConcurrentHashMap<String, Boolean>()
    private val resolvedVideoIds = ConcurrentHashMap<String, String>()

    private val httpClient: OkHttpClient = YouTubeMusicClient.httpClient.newBuilder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    fun init() {
        if (initialized.compareAndSet(false, true)) {
            NewPipe.init(object : Downloader() {
                override fun execute(request: org.schabi.newpipe.extractor.downloader.Request): Response {
                    val reqBuilder = Request.Builder().url(request.url())
                    request.headers().forEach { (k, values) ->
                        values.forEach { v -> reqBuilder.addHeader(k, v) }
                    }
                    if (request.headers()["User-Agent"].isNullOrEmpty()) {
                        reqBuilder.header(
                            "User-Agent",
                            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/133.0.0.0 Safari/537.36",
                        )
                    }
                    val bodyBytes = request.dataToSend()
                    if (request.httpMethod().equals("POST", ignoreCase = true)) {
                        reqBuilder.post((bodyBytes ?: ByteArray(0)).toRequestBody(null))
                    } else {
                        reqBuilder.method(request.httpMethod(), null)
                    }
                    httpClient.newCall(reqBuilder.build()).execute().use { resp ->
                        return Response(
                            resp.code,
                            resp.message,
                            resp.headers.toMultimap(),
                            resp.body.string(),
                            resp.request.url.toString(),
                        )
                    }
                }
            })
        }
    }

    fun invalidate(videoId: String) {
        cache.remove("js_op_$videoId")
        cache.remove("js_aac_$videoId")
        cache.remove("yt_op_$videoId")
        cache.remove("yt_aac_$videoId")
    }

    fun cachedCount(): Int = cache.size + videoCache.size

    fun clearCache() {
        cache.clear()
        videoCache.clear()
        videoAvailability.clear()
        resolvedVideoIds.clear()
        MusicLibraryStore.saveUnavailableVideoIds(emptySet())
    }

    /** Loads persisted video-unavailable IDs so songs without video never reconnect on reopen/restart. */
    fun restoreUnavailableVideos() {
        MusicLibraryStore.loadUnavailableVideoIds().forEach { id ->
            videoAvailability[id] = false
        }
    }

    /** Explicitly marks [songId] as having no playable official music video (cached + persisted). */
    fun markVideoAvailable(songId: String) {
        if (songId.isBlank()) return
        val wasUnavailable = videoAvailability[songId] == false
        videoAvailability[songId] = true
        if (wasUnavailable) {
            val known = videoAvailability.entries.filter { !it.value }.map { it.key }.toSet()
            MusicLibraryStore.saveUnavailableVideoIds(known)
        }
    }

    /** Drops cached signed video URLs for [songId] without falsely marking the track unavailable. */
    fun invalidateVideo(songId: String) {
        if (songId.isBlank()) return
        val omvId = resolvedVideoIds[songId]
        videoCache.keys.filter {
            it.startsWith("mv_${songId}_") ||
                it.startsWith("${songId}_") ||
                (omvId != null && it.startsWith("${omvId}_"))
        }.forEach { videoCache.remove(it) }
    }

    fun markVideoUnavailable(songId: String) {
        if (songId.isBlank()) return
        videoAvailability[songId] = false
        resolvedVideoIds.remove(songId)
        videoCache.keys.filter { it.startsWith("mv_${songId}_") || it.startsWith("${songId}_") }.forEach {
            videoCache.remove(it)
        }
        val known = videoAvailability.entries.filter { !it.value }.map { it.key }.toSet()
        MusicLibraryStore.saveUnavailableVideoIds(known)
    }

    /** Returns cached real music video availability (`null` if not checked yet). */
    fun peekVideoAvailable(songId: String): Boolean? = videoAvailability[songId]

    /**
     * Finds & caches the real moving music video for [songId]:
     * - If the track itself is already a real landscape video (`isVideo = true`), resolves it directly.
     * - Otherwise (static square album-cover Art Track!), searches YouTube Music's **Videos** tab
     *   for the matching Official Music Video (`MUSIC_VIDEO_TYPE_OMV`)!
     */
    suspend fun resolveMusicVideoForSong(
        songId: String,
        title: String,
        artist: String,
        isAlreadyVideo: Boolean,
        maxHeight: Int = 720,
        skipCache: Boolean = false,
    ): ResolvedVideoStream? = withContext(Dispatchers.IO) {
        init()
        val cacheKey = "mv_${songId}_$maxHeight"
        if (!skipCache) {
            videoCache[cacheKey]?.let { cached ->
                if (!isStreamExpired(cached.url)) return@withContext cached
                videoCache.remove(cacheKey)
            }
        } else {
            invalidateVideo(songId)
        }

        // 1. If the playing track is already a real music video, try it first
        if (isAlreadyVideo) {
            val direct = resolveVideoOnly(songId, maxHeight = maxHeight, skipCache = skipCache)
            if (direct != null && direct.width > direct.height) {
                videoCache[cacheKey] = direct
                videoAvailability[songId] = true
                resolvedVideoIds[songId] = songId
                return@withContext direct
            }
        }

        // 2. Otherwise search YouTube Music Videos filter for the real 16:9 Official Music Video
        val targetVideoId = (if (!skipCache) resolvedVideoIds[songId] else null)
            ?: YouTubeMusicClient.findMusicVideoId(title = title, artist = artist, fallbackVideoId = songId)
        if (!targetVideoId.isNullOrBlank()) {
            resolvedVideoIds[songId] = targetVideoId
            val omvStream = resolveVideoOnly(targetVideoId, maxHeight = maxHeight, skipCache = skipCache)
            if (omvStream != null) {
                videoCache[cacheKey] = omvStream
                videoAvailability[songId] = true
                return@withContext omvStream
            }
        }

        // 3. Last resort: only accept songId's own stream if it is genuinely landscape (never a static 720x720 cover!)
        val directLandscape = resolveVideoOnly(songId, maxHeight = maxHeight, skipCache = skipCache)
            ?.takeIf { it.width > it.height }
        if (directLandscape != null) {
            videoCache[cacheKey] = directLandscape
            videoAvailability[songId] = true
            return@withContext directLandscape
        }

        videoAvailability[songId] = false
        markVideoUnavailable(songId)
        null
    }

    /** Pre-checks whether [songId] has a real moving music video and warms [videoCache]. */
    suspend fun checkVideoAvailable(
        songId: String,
        title: String,
        artist: String,
        isAlreadyVideo: Boolean,
        maxHeight: Int = 720,
    ): Boolean {
        videoAvailability[songId]?.let { return it }
        return resolveMusicVideoForSong(songId, title, artist, isAlreadyVideo, maxHeight) != null
    }

    /**
     * Resolves a video-only (or muted muxed fallback) stream capped at [maxHeight] for
     * BitChord-style silent picture synced to the main audio player's clock.
     */
    suspend fun resolveVideoOnly(
        videoId: String,
        maxHeight: Int = 720,
        skipCache: Boolean = false,
    ): ResolvedVideoStream? = withContext(Dispatchers.IO) {
        init()
        val key = "${videoId}_$maxHeight"
        if (!skipCache) {
            videoCache[key]?.let { cached ->
                if (!isStreamExpired(cached.url)) return@withContext cached
                videoCache.remove(key)
            }
        } else {
            videoCache.remove(key)
        }

        val resolved = runCatching {
            val url = "https://www.youtube.com/watch?v=$videoId"
            val info = StreamInfo.getInfo(ServiceList.YouTube, url)
            val videoOnly = info.videoOnlyStreams.filter { it.content.isNotBlank() }
            val candidates = videoOnly.ifEmpty {
                info.videoStreams.filter { it.content.isNotBlank() }
            }
            if (candidates.isEmpty()) return@runCatching null

            // Prefer MP4 (universal HW decoding on Android) at or just below maxHeight
            val mp4 = candidates.filter { it.format?.mimeType?.contains("mp4", ignoreCase = true) == true }
            val pool = mp4.ifEmpty { candidates }
            val best = pool
                .filter { it.height in 1..maxHeight }
                .maxByOrNull { it.height }
                ?: pool.filter { it.height > 0 }.minByOrNull { it.height }
                ?: pool.first()

            ResolvedVideoStream(
                url = best.content,
                width = best.width.coerceAtLeast(16),
                height = best.height.coerceAtLeast(9),
                videoId = videoId,
                mimeType = best.format?.mimeType.orEmpty().ifBlank { "video/mp4" },
            )
        }.onFailure {
            android.util.Log.w("VisionVideo", "Video resolve failed for $videoId: ${it.message}")
        }.getOrNull()

        if (resolved != null) {
            videoCache[key] = resolved
            android.util.Log.d("VisionVideo", "Resolved ${resolved.width}x${resolved.height} for $videoId")
        }
        resolved
    }

    suspend fun resolveAudio(
        videoId: String,
        title: String = "",
        artist: String = "",
        durationSec: Long = 0L,
        preferJioSaavn: Boolean = true,
        preferOpus: Boolean = true,
        skipCache: Boolean = false,
        isVideo: Boolean = false,
    ): ResolvedAudioStream? = withContext(Dispatchers.IO) {
        init()
        val useSaavn = preferJioSaavn && !isVideo && title.isNotBlank()
        val cacheKey = "${if (useSaavn) "js" else "yt"}_${if (preferOpus) "op" else "aac"}_$videoId"
        if (!skipCache) {
            cache[cacheKey]?.let { cached ->
                if (!isStreamExpired(cached.url)) return@withContext cached
                cache.remove(cacheKey)
                android.util.Log.d("VisionSaavn", "Dropped expiring cached stream for $videoId")
            }
        }

        // 1. Primary source: JioSaavn 320 kbps AAC (skipped for music videos so audio always matches videoId)
        if (useSaavn) {
            val saavn = JioSaavnClient.resolveBestStream(
                title = title,
                artist = artist,
                durationSec = durationSec,
            )
            if (saavn != null) {
                cache[cacheKey] = saavn
                return@withContext saavn
            }
        }

        // 2. Fallback: YouTube Music Opus (`itag 251`) / M4A (`itag 140`) via NewPipeExtractor
        val yt = resolveYouTubeOpus(videoId, preferOpus = preferOpus)
        if (yt == null) {
            android.util.Log.w("VisionSaavn", "Both JioSaavn & YT fallback failed for $videoId ('$title')")
            return@withContext null
        }
        android.util.Log.d("VisionSaavn", "Fallback to ${yt.sourceName} ${yt.bitrateKbps}kbps for $videoId ('$title')")
        cache[cacheKey] = yt
        yt
    }

    /** Checks `expire=` on signed `googlevideo.com` URLs so stale streams aren't reused. */
    private fun isStreamExpired(url: String): Boolean {
        if (!url.contains("googlevideo.com")) return false
        val idx = url.indexOf("expire=")
        if (idx < 0) return false
        val raw = url.substring(idx + 7).substringBefore('&')
        val expireSec = raw.toLongOrNull() ?: return false
        val nowSec = System.currentTimeMillis() / 1000L
        return expireSec - nowSec <= 90L
    }

    private fun resolveYouTubeOpus(videoId: String, preferOpus: Boolean): ResolvedAudioStream? {
        return runCatching {
            val url = "https://www.youtube.com/watch?v=$videoId"
            val info = StreamInfo.getInfo(ServiceList.YouTube, url)
            // Only mark video available when the stream itself is genuinely landscape (not a square ATV cover!)
            val hasRealVideo = info.videoOnlyStreams.any { it.content.isNotBlank() && it.width > it.height } ||
                info.videoStreams.any { it.content.isNotBlank() && it.width > it.height }
            if (hasRealVideo) videoAvailability.putIfAbsent(videoId, true)

            val audioStreams = info.audioStreams.filter { it.content.isNotBlank() }
            val preferredItag = if (preferOpus) 251 else 140
            val secondaryItag = if (preferOpus) 140 else 251
            val best = audioStreams
                .sortedWith(
                    compareByDescending<org.schabi.newpipe.extractor.stream.AudioStream> {
                        it.itag == preferredItag
                    }.thenByDescending {
                        it.itag == secondaryItag
                    }.thenByDescending { it.averageBitrate },
                )
                .firstOrNull()
                ?: info.videoStreams.firstOrNull { it.content.isNotBlank() }?.let { muxed ->
                    return@runCatching ResolvedAudioStream(
                        url = muxed.content,
                        mimeType = muxed.format?.mimeType.orEmpty().ifBlank { "video/mp4" },
                        bitrateKbps = 128,
                        durationSec = info.duration.coerceAtLeast(0L),
                        sourceName = "YT MUX",
                    )
                }
                ?: return@runCatching null

            val isOpus = best.format?.mimeType?.contains("webm", ignoreCase = true) == true
            ResolvedAudioStream(
                url = best.content,
                mimeType = best.format?.mimeType.orEmpty().ifBlank { "audio/webm" },
                bitrateKbps = best.averageBitrate,
                durationSec = info.duration.coerceAtLeast(0L),
                sourceName = if (isOpus) "YT OPUS" else "YT AAC",
            )
        }.getOrNull()
    }
}
