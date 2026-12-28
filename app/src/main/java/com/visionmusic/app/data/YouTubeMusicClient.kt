package com.visionmusic.app.data

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.ConnectionPool
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * Zero-login YouTube Music InnerTube (`WEB_REMIX` client 67) client.
 * Matches BitChord's real `FEmusic_home` pipeline:
 * - Native `chipCloudRenderer` chips with `params`
 * - Native `musicCarouselShelfRenderer` & `musicShelfRenderer` parsing
 * - `continuation` paging on both main Home and chip feeds
 * - `FEmusic_new_releases` & `FEmusic_explore` supplements with overlap dedup
 * - Proper `isVideo` detection preserving 16:9 thumbnails
 * - Real `browse(browseId)` tracklist loading for Albums, Playlists & Artists
 */
object YouTubeMusicClient {
    private const val TAG = "VisionMusicAPI"
    private const val BASE = "https://music.youtube.com/youtubei/v1"
    private const val FALLBACK_CLIENT_VERSION = "1.20250212.01.00"
    private const val USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/133.0.0.0 Safari/537.36"
    private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()
    private val json = Json { ignoreUnknownKeys = true }
    private val VIDEO_WORD = Regex("""\bvideos?\b""", RegexOption.IGNORE_CASE)
    private val VISITOR_DATA_RE = Regex(""""VISITOR_DATA"\s*:\s*"([^"]+)"""")
    private val CLIENT_VERSION_RE = Regex(""""INNERTUBE_CLIENT_VERSION"\s*:\s*"([^"]+)"""")
    private val GOOGLE_WH_SIZE_RE = Regex("""=w\d+-h\d+[^"'&\s]*""")
    private val GOOGLE_S_SIZE_RE = Regex("""=s\d+[^"'&\s]*""")
    private val GOOGLE_WH_CAPTURE_RE = Regex("""=w(\d+)-h(\d+)""")
    private val YT_THUMB_SIZE_RE = Regex("""/(default|mqdefault|hqdefault|sddefault)\.jpg$""")
    private val TIME_SEG_RE = Regex("""^\d+:\d+$""")
    private val YEAR_SEG_RE = Regex("""^\d{4}$""")
    private val ARTIST_SPLIT_RE = Regex(""",|\s+&\s+|\s+feat\.?\s+|\s+ft\.?\s+""", RegexOption.IGNORE_CASE)
    private val NON_ALNUM_ID_RE = Regex("[^a-z0-9]+")
    private val visitorLock = Any()

    @Volatile
    private var visitorData: String? = null

    @Volatile
    private var liveClientVersion: String = FALLBACK_CLIENT_VERSION

    @Volatile
    private var visitorFetched = false

    @Volatile
    private var lastVisitorAttemptMs = 0L

    @Volatile
    var regionCode: String = "IN"

    val HOME_SUPPLEMENT_BROWSE_IDS = listOf(
        "FEmusic_charts",
        "FEmusic_new_releases",
        "FEmusic_explore",
    )

    private val WEB_FAMILY_MEDIA_CLIENTS = setOf(
        "WEB", "MWEB", "WEB_REMIX", "WEB_CREATOR", "WEB_EMBEDDED_PLAYER",
        "TVHTML5", "TVHTML5_SIMPLY_EMBEDDED_PLAYER", "TVHTML5_SIMPLY",
    )

    val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .connectionPool(ConnectionPool(5, 30, TimeUnit.SECONDS))
        .retryOnConnectionFailure(true)
        .build()

    /** Drops idle pooled sockets after screen-off / Doze so the next request gets a fresh connection. */
    fun evictIdleConnections() {
        runCatching { httpClient.connectionPool.evictAll() }
    }

    /**
     * Media-specific OkHttpClient sharing [httpClient]'s connection pool.
     * Sends the exact matching `User-Agent`, `Accept-Encoding: identity`, and `Origin`/`Referer`
     * for the InnerTube client (`c=`) embedded in each `googlevideo.com` URL to prevent HTTP 403.
     */
    val mediaHttpClient: OkHttpClient = httpClient.newBuilder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .addInterceptor { chain ->
            val req = chain.request()
            val url = req.url
            if (!url.host.endsWith("googlevideo.com")) {
                return@addInterceptor chain.proceed(req)
            }
            val clientParam = url.queryParameter("c").orEmpty().uppercase()
            val ua = when {
                clientParam.startsWith("ANDROID_VR") ->
                    "com.google.android.apps.youtube.vr.oculus/1.61.48 (Linux; U; Android 12; en_US; Oculus Quest 3; Build/SQ3A.220605.009.A1; Cronet/132.0.6808.3)"
                clientParam.startsWith("ANDROID") ->
                    "com.google.android.youtube/21.03.38 (Linux; U; Android 14) gzip"
                clientParam.startsWith("IOS") ->
                    "com.google.ios.youtube/21.03.1 (iPhone16,2; U; CPU iOS 18_2 like Mac OS X;)"
                clientParam.startsWith("VISIONOS") ->
                    "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.0 Safari/605.1.15"
                clientParam == "TVHTML5_SIMPLY" ->
                    "Mozilla/5.0 (PS4; Leanback Shell) Gecko/20100101 Firefox/65.0 LeanbackShell/01.00.01.75 Sony PS4/ (PS4, , no, CH)"
                clientParam.startsWith("TV") ->
                    "Mozilla/5.0 (PlayStation; PlayStation 4/12.02) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/15.4 Safari/605.1.15"
                clientParam == "MWEB" ->
                    "Mozilla/5.0 (iPad; CPU OS 16_7_10 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/16.6 Mobile/15E148 Safari/604.1,gzip(gfe)"
                else ->
                    "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:140.0) Gecko/20100101 Firefox/140.0"
            }
            val builder = req.newBuilder()
                .header("User-Agent", ua)
                .header("Accept", "*/*")
                .header("Accept-Language", "en-US,en;q=0.9")
                .header("Accept-Encoding", "identity")
            val isWebFamily = clientParam.isEmpty() || clientParam in WEB_FAMILY_MEDIA_CLIENTS
            if (isWebFamily) {
                builder.header("Origin", "https://www.youtube.com")
                builder.header("Referer", "https://www.youtube.com/")
                builder.header("Sec-Fetch-Dest", "empty")
                builder.header("Sec-Fetch-Mode", "cors")
                builder.header("Sec-Fetch-Site", "cross-site")
            } else {
                builder.removeHeader("Origin")
                builder.removeHeader("Referer")
                builder.removeHeader("Sec-Fetch-Dest")
                builder.removeHeader("Sec-Fetch-Mode")
                builder.removeHeader("Sec-Fetch-Site")
            }
            chain.proceed(builder.build())
        }
        .build()

    /** Fallback chips used only if `FEmusic_home` returns no native chip cloud. */
    val defaultChips: List<MusicChip> = listOf(
        MusicChip("energize", "Energize", "energetic upbeat hits music"),
        MusicChip("relax", "Relax", "chill acoustic relax music"),
        MusicChip("workout", "Workout", "workout gym hype music"),
        MusicChip("focus", "Focus", "lofi focus instrumental study"),
        MusicChip("party", "Party", "party dance club hits"),
        MusicChip("commute", "Commute", "road trip feel good songs"),
        MusicChip("sad", "Sad", "emotional sad ballads"),
        MusicChip("romance", "Romance", "romantic love songs"),
    )

    /** Curated deep jewel-toned mood tiles for the "Find your mood" shelf. */
    val moodTiles: List<MoodTile> = listOf(
        MoodTile("late_night", "Late night", "late night chill rnb", 0xFF1E1B4B, 0xFF4338CA),
        MoodTile("focus_flow", "Focus", "ambient instrumental focus", 0xFF064E3B, 0xFF0F766E),
        MoodTile("workout", "Workout", "high energy workout hits", 0xFF7F1D1D, 0xFFC2410C),
        MoodTile("feel_good", "Feel good", "feel good indie pop", 0xFF78350F, 0xFFD97706),
        MoodTile("relax", "Relax", "unplugged acoustic relax", 0xFF0C4A6E, 0xFF1D4ED8),
        MoodTile("party", "Party", "party dance club hits", 0xFF701A75, 0xFFBE185D),
    )

    /** Resets cached anonymous visitor session after sign-in or sign-out. */
    fun onSessionChanged() {
        synchronized(visitorLock) {
            visitorData = null
            visitorFetched = false
            lastVisitorAttemptMs = 0L
        }
    }

    /** Applies a new content region and resets anonymous visitor state so regional feeds refresh. */
    fun onRegionChanged(newRegion: String) {
        val normalized = newRegion.trim().uppercase().ifBlank { "IN" }
        regionCode = normalized
        synchronized(visitorLock) {
            visitorData = null
            visitorFetched = false
            lastVisitorAttemptMs = 0L
        }
    }

    /**
     * Mints an anonymous `visitorData` + live `INNERTUBE_CLIENT_VERSION` from
     * `music.youtube.com`, matching BitChord's `Innertube.ensureVisitorData()`.
     * Retries cleanly after transient cold-start failures instead of caching failure until restart.
     */
    private fun ensureVisitorSession() {
        if (visitorFetched && !visitorData.isNullOrBlank()) return
        val now = System.currentTimeMillis()
        if (visitorFetched && now - lastVisitorAttemptMs < 8_000L) return
        synchronized(visitorLock) {
            if (visitorFetched && !visitorData.isNullOrBlank()) return
            val innerNow = System.currentTimeMillis()
            if (visitorFetched && innerNow - lastVisitorAttemptMs < 8_000L) return
            lastVisitorAttemptMs = innerNow
            val cookies = YouTubeMusicCookieStore.cookieHeader()
            var ok = false
            runCatching {
                val reqBuilder = Request.Builder()
                    .url("https://music.youtube.com/")
                    .header("User-Agent", USER_AGENT)
                    .header("Accept-Language", "en-$regionCode,en;q=0.9")
                if (cookies.isNotBlank()) {
                    reqBuilder.header("Cookie", cookies)
                    YouTubeMusicCookieStore.buildSapisidAuthHeader()?.let {
                        reqBuilder.header("Authorization", it)
                    }
                } else {
                    reqBuilder.header("Cookie", "PREF=gl=$regionCode&hl=en")
                }
                httpClient.newCall(reqBuilder.build()).execute().use { resp ->
                    if (resp.isSuccessful) {
                        val html = resp.body.string()
                        VISITOR_DATA_RE.find(html)?.groupValues?.getOrNull(1)
                            ?.takeIf { it.isNotBlank() }
                            ?.let { visitorData = it }
                        CLIENT_VERSION_RE.find(html)?.groupValues?.getOrNull(1)
                            ?.takeIf { it.isNotBlank() }
                            ?.let { liveClientVersion = it }
                        ok = !visitorData.isNullOrBlank()
                        Log.d(TAG, "minted visitorData=$ok cver=$liveClientVersion auth=${cookies.isNotBlank()}")
                    }
                }
            }.onFailure { Log.w(TAG, "visitorData fetch failed: ${it.message}") }
            visitorFetched = ok
        }
    }

    private fun baseContext(): JsonObject {
        ensureVisitorSession()
        val vd = visitorData
        return buildJsonObject {
            put("client", buildJsonObject {
                put("clientName", "WEB_REMIX")
                put("clientVersion", liveClientVersion)
                put("hl", "en")
                put("gl", regionCode)
                if (!vd.isNullOrBlank()) put("visitorData", vd)
            })
        }
    }

    private fun post(path: String, body: JsonObject, query: Map<String, String> = emptyMap()): JsonObject? {
        ensureVisitorSession()
        val qs = buildString {
            append("prettyPrint=false")
            query.forEach { (k, v) ->
                append('&')
                append(URLEncoder.encode(k, "UTF-8"))
                append('=')
                append(URLEncoder.encode(v, "UTF-8"))
            }
        }
        val reqBuilder = Request.Builder()
            .url("$BASE/$path?$qs")
            .post(body.toString().toRequestBody(JSON_MEDIA))
            .header("User-Agent", USER_AGENT)
            .header("Origin", "https://music.youtube.com")
            .header("Referer", "https://music.youtube.com/")
            .header("X-YouTube-Client-Name", "67")
            .header("X-YouTube-Client-Version", liveClientVersion)
            .header("Accept-Language", "en-$regionCode,en;q=0.9")
        visitorData?.takeIf { it.isNotBlank() }?.let {
            reqBuilder.header("X-Goog-Visitor-Id", it)
        }
        // Attach encrypted session cookies & SAPISIDHASH strictly to music.youtube.com requests
        val cookies = YouTubeMusicCookieStore.cookieHeader()
        if (cookies.isNotBlank()) {
            reqBuilder.header("Cookie", cookies)
            reqBuilder.header("X-Goog-AuthUser", "0")
            YouTubeMusicCookieStore.buildSapisidAuthHeader()?.let {
                reqBuilder.header("Authorization", it)
            }
        } else {
            // Ensure anonymous requests honor the selected region code
            reqBuilder.header("Cookie", "PREF=gl=$regionCode&hl=en")
        }
        val builtReq = reqBuilder.build()
        repeat(2) { attempt ->
            try {
                httpClient.newCall(builtReq).execute().use { resp ->
                    if (!resp.isSuccessful) {
                        Log.w(TAG, "POST $path HTTP ${resp.code}")
                        return null
                    }
                    val parsed = json.parseToJsonElement(resp.body.string()) as? JsonObject
                    // Keep session visitorData fresh if YouTube rotates it in responseContext
                    parsed?.get("responseContext")?.jsonObject
                        ?.get("visitorData")?.jsonPrimitive?.contentOrNull
                        ?.takeIf { it.isNotBlank() }
                        ?.let { visitorData = it }
                    return parsed
                }
            } catch (io: java.io.IOException) {
                Log.w(TAG, "POST $path attempt ${attempt + 1} failed: ${io.message}")
                if (attempt == 0) {
                    evictIdleConnections()
                    try { Thread.sleep(350L) } catch (_: InterruptedException) { return null }
                }
            } catch (t: Throwable) {
                Log.w(TAG, "POST $path failed: ${t.message}")
                return null
            }
        }
        return null
    }

    /** Reads the signed-in Google account profile (name, handle/email, avatar) from `account/account_menu`. */
    suspend fun fetchAccountProfile(): YouTubeAccountProfile? = withContext(Dispatchers.IO) {
        if (!YouTubeMusicCookieStore.isConnected.value) return@withContext null
        val root = post(
            "account/account_menu",
            buildJsonObject { put("context", baseContext()) },
        ) ?: return@withContext null
        val headers = mutableListOf<JsonObject>()
        collectObjectsByKey(root, "activeAccountHeaderRenderer", headers)
        val header = headers.firstOrNull() ?: return@withContext null
        val name = extractRunsText(header["accountName"]).trim()
        if (name.isBlank()) return@withContext null
        val handle = extractRunsText(header["channelHandle"])
            .ifBlank { extractRunsText(header["email"]) }
            .trim()
        val rawAvatar = extractBestThumb(header["accountPhoto"])
        val avatarUrl = when {
            rawAvatar.isBlank() -> ""
            rawAvatar.contains("googleusercontent.com") || rawAvatar.contains("ggpht.com") -> {
                rawAvatar
                    .replace(GOOGLE_S_SIZE_RE, "=s256-c-k-c0x00ffffff-no-rj")
                    .replace(GOOGLE_WH_SIZE_RE, "=w256-h256-l90-rj")
            }
            else -> rawAvatar
        }
        YouTubeAccountProfile(name = name, handle = handle, avatarUrl = avatarUrl)
    }

    /** Reads the signed-in Google account display name from `account/account_menu`. */
    suspend fun fetchAccountDisplayName(): String? = fetchAccountProfile()?.name

    data class LikedMusicPage(
        val tracks: List<SongItem>,
        val continuation: String? = null,
        val totalCount: Int? = null,
        val artworkUrl: String = "",
        val usedFallbackOrder: Boolean = false,
    )

    private val COUNT_NUM_RE = Regex("""([\d,]+)\s*(?:songs?|tracks?|videos?)""", RegexOption.IGNORE_CASE)

    /**
     * Fetches the signed-in user's YouTube Music **Liked music** playlist (`VLLM`, fallback
     * `FEmusic_liked_videos`) one page at a time using InnerTube continuation tokens.
     */
    suspend fun fetchLikedMusicPage(continuation: String? = null): LikedMusicPage? = withContext(Dispatchers.IO) {
        if (!YouTubeMusicCookieStore.isConnected.value) return@withContext null

        var usedFallback = false
        val root = if (!continuation.isNullOrBlank()) {
            post(
                path = "browse",
                body = buildJsonObject {
                    put("continuation", continuation)
                    put("context", baseContext())
                },
                query = mapOf("ctoken" to continuation, "continuation" to continuation, "type" to "next"),
            )
        } else {
            // Try VLLM twice before falling back so transient network blips don't flip Liked Songs order
            val vllm = post(
                path = "browse",
                body = buildJsonObject {
                    put("browseId", "VLLM")
                    put("context", baseContext())
                },
            )?.takeIf { hasLikedItems(it) }
                ?: post(
                    path = "browse",
                    body = buildJsonObject {
                        put("browseId", "VLLM")
                        put("context", baseContext())
                    },
                )?.takeIf { hasLikedItems(it) }
            if (vllm != null) {
                vllm
            } else {
                usedFallback = true
                post(
                    path = "browse",
                    body = buildJsonObject {
                        put("browseId", "FEmusic_liked_videos")
                        put("context", baseContext())
                    },
                )
            }
        } ?: return@withContext null

        val listItems = mutableListOf<JsonObject>()
        collectObjectsByKey(root, "musicResponsiveListItemRenderer", listItems)
        val rawTracks = listItems.mapNotNull { row ->
            parseResponsiveListItem(row)?.takeIf { it.kind == ShelfItemKind.SONG }?.let { item ->
                SongItem(
                    id = item.id,
                    title = item.title,
                    artist = cleanArtistLabel(item.subtitle),
                    artworkUrl = item.artworkUrl,
                    durationSec = item.durationSec,
                    isVideo = item.isVideo,
                    artistBrowseId = item.artistBrowseId,
                )
            }
        }.distinctBy { it.id }
        // Only reverse automatically if VLLM failed and we had to fall back to FEmusic_liked_videos
        val tracks = if (usedFallback) rawTracks.asReversed() else rawTracks
        Log.d(TAG, "Liked page size=${tracks.size} fallback=$usedFallback first='${tracks.firstOrNull()?.title}' last='${tracks.lastOrNull()?.title}'")

        val nextToken = extractContinuationToken(root).takeIf { tracks.isNotEmpty() }

        var totalCount: Int? = null
        var art = ""
        if (continuation.isNullOrBlank()) {
            val responsiveHeader = root["header"]?.jsonObject?.get("musicResponsiveHeaderRenderer")?.jsonObject
                ?: mutableListOf<JsonObject>().also { collectObjectsByKey(root, "musicResponsiveHeaderRenderer", it) }.firstOrNull()
            val detailHeader = root["header"]?.jsonObject?.get("musicDetailHeaderRenderer")?.jsonObject
                ?: mutableListOf<JsonObject>().also { collectObjectsByKey(root, "musicDetailHeaderRenderer", it) }.firstOrNull()

            val secondSub = extractRunsText(
                responsiveHeader?.get("secondSubtitle") ?: detailHeader?.get("secondSubtitle"),
            )
            val sub = extractRunsText(
                responsiveHeader?.get("subtitle") ?: detailHeader?.get("subtitle"),
            )
            val countSource = "$secondSub $sub"
            totalCount = COUNT_NUM_RE.find(countSource)?.groupValues?.getOrNull(1)
                ?.replace(",", "")
                ?.toIntOrNull()
            val rawArt = extractBestThumb(
                responsiveHeader?.get("thumbnail") ?: detailHeader?.get("thumbnail"),
            )
            art = upscaleHeroArt(rawArt.ifBlank { tracks.firstOrNull()?.artworkUrl.orEmpty() }, isArtist = false)
        }

        LikedMusicPage(
            tracks = tracks,
            continuation = nextToken,
            totalCount = totalCount,
            artworkUrl = art,
            usedFallbackOrder = usedFallback,
        )
    }

    private fun hasLikedItems(root: JsonObject): Boolean {
        val listItems = mutableListOf<JsonObject>()
        collectObjectsByKey(root, "musicResponsiveListItemRenderer", listItems)
        return listItems.isNotEmpty()
    }

    /**
     * Fetches the signed-in user's saved & created YouTube Music playlists
     * (`FEmusic_liked_playlists`), skipping the auto-generated Liked Music duplicate (`LM`).
     */
    suspend fun fetchSavedPlaylists(): List<MusicShelfItem> = withContext(Dispatchers.IO) {
        if (!YouTubeMusicCookieStore.isConnected.value) return@withContext emptyList()
        val root = post(
            path = "browse",
            body = buildJsonObject {
                put("browseId", "FEmusic_liked_playlists")
                put("context", baseContext())
            },
        ) ?: return@withContext emptyList()

        val out = mutableListOf<MusicShelfItem>()
        val twoRows = mutableListOf<JsonObject>()
        collectObjectsByKey(root, "musicTwoRowItemRenderer", twoRows)
        twoRows.forEach { obj ->
            val item = parseTwoRowItem(obj) ?: return@forEach
            val bid = item.browseId ?: item.id
            if (bid == "VLLM" || bid == "LM" || bid == "SE") return@forEach
            if (item.kind == ShelfItemKind.PLAYLIST || item.kind == ShelfItemKind.ALBUM) {
                out.add(item)
            }
        }
        if (out.isEmpty()) {
            val rows = mutableListOf<JsonObject>()
            collectObjectsByKey(root, "musicResponsiveListItemRenderer", rows)
            rows.forEach { obj ->
                val item = parseResponsiveListItem(obj) ?: return@forEach
                val bid = item.browseId ?: item.id
                if (bid == "VLLM" || bid == "LM" || bid == "SE") return@forEach
                if (item.kind == ShelfItemKind.PLAYLIST || item.kind == ShelfItemKind.ALBUM) {
                    out.add(item)
                }
            }
        }
        out.distinctBy { it.browseId ?: it.id }
    }

    /**
     * Live YouTube Music search autocomplete via `music/get_search_suggestions`.
     */
    suspend fun fetchSearchSuggestions(query: String): List<String> = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        if (trimmed.isBlank()) return@withContext emptyList()
        val root = post(
            path = "music/get_search_suggestions",
            body = buildJsonObject {
                put("input", trimmed)
                put("context", baseContext())
            },
        ) ?: return@withContext emptyList()

        val suggestions = mutableListOf<JsonObject>()
        collectObjectsByKey(root, "searchSuggestionRenderer", suggestions)
        val history = mutableListOf<JsonObject>()
        collectObjectsByKey(root, "historySuggestionRenderer", history)
        (history + suggestions).mapNotNull { obj ->
            extractRunsText(obj["suggestion"]).trim().takeIf { it.isNotBlank() }
        }.distinct().take(8)
    }

    /**
     * Two-way YouTube Music like sync (`like/like` or `like/removelike`).
     * Uses encrypted session cookies strictly on `music.youtube.com`.
     */
    suspend fun setSongLikeStatus(videoId: String, liked: Boolean): Boolean = withContext(Dispatchers.IO) {
        if (!YouTubeMusicCookieStore.isConnected.value || videoId.isBlank()) return@withContext false
        val endpoint = if (liked) "like/like" else "like/removelike"
        val res = post(
            path = endpoint,
            body = buildJsonObject {
                put("target", buildJsonObject {
                    put("videoId", videoId)
                })
                put("context", baseContext())
            },
        )
        res != null
    }

    /**
     * Fetches plain lyrics directly from YouTube Music (`next` → lyrics tab `browseId` → `browse`)
     * as a fallback when LRCLIB doesn't have a confident match (matches BitChord's `YouTubeLyrics`).
     */
    suspend fun fetchNativeYouTubeLyrics(videoId: String): List<String> = withContext(Dispatchers.IO) {
        val nextRoot = post(
            "next",
            buildJsonObject {
                put("videoId", videoId)
                put("isAudioOnly", true)
                put("context", baseContext())
            },
        ) ?: return@withContext emptyList()
        val tabs = mutableListOf<JsonObject>()
        collectObjectsByKey(nextRoot, "tabRenderer", tabs)
        val lyricsBrowseId = tabs.firstOrNull { tab ->
            val t = tab["title"]?.jsonPrimitive?.contentOrNull.orEmpty()
            t.equals("Lyrics", ignoreCase = true)
        }?.get("endpoint")?.jsonObject
            ?.get("browseEndpoint")?.jsonObject
            ?.get("browseId")?.jsonPrimitive?.contentOrNull
            ?: return@withContext emptyList()

        val lyricsRoot = post(
            "browse",
            buildJsonObject {
                put("browseId", lyricsBrowseId)
                put("context", baseContext())
            },
        ) ?: return@withContext emptyList()

        val shelves = mutableListOf<JsonObject>()
        collectObjectsByKey(lyricsRoot, "musicDescriptionShelfRenderer", shelves)
        val text = extractRunsText(shelves.firstOrNull()?.get("description"))
        if (text.isBlank()) emptyList() else text.lines().map { it.trimEnd() }.dropLastWhile { it.isBlank() }
    }

    data class PlaybackTracking(
        val playbackUrl: String,
        val watchtimeUrl: String?,
        val videoId: String,
    )

    /**
     * Fetches full metadata (title, artist, duration, high-res artwork) for a single `videoId`
     * so opening an incoming YouTube Music / YouTube link immediately displays real track info.
     */
    suspend fun fetchSongMetadata(videoId: String): SongItem? = withContext(Dispatchers.IO) {
        if (videoId.isBlank()) return@withContext null
        val root = post(
            "player",
            buildJsonObject {
                put("videoId", videoId)
                put("context", baseContext())
            },
        ) ?: return@withContext null
        val vd = root["videoDetails"]?.jsonObject ?: return@withContext null
        val title = vd["title"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        if (title.isBlank()) return@withContext null
        val artist = cleanArtistLabel(vd["author"]?.jsonPrimitive?.contentOrNull.orEmpty())
        val durationSec = vd["lengthSeconds"]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: 0L
        val rawArt = extractBestThumb(vd["thumbnail"])
        val art = upscaleHeroArt(rawArt, isArtist = false)
        SongItem(
            id = videoId,
            title = title,
            artist = artist,
            artworkUrl = art,
            durationSec = durationSec,
        )
    }

    /**
     * Fetches `playbackTracking` from YouTube Music with the signed-in session cookie so we can
     * report plays back to YouTube Music history and improve real Home recommendations.
     */
    suspend fun fetchPlaybackTracking(videoId: String): PlaybackTracking? = withContext(Dispatchers.IO) {
        if (!YouTubeMusicCookieStore.isConnected.value) return@withContext null
        val root = post(
            "player",
            buildJsonObject {
                put("videoId", videoId)
                put("context", baseContext())
            },
        ) ?: return@withContext null
        val tracking = root["playbackTracking"]?.jsonObject ?: return@withContext null
        val playbackUrl = tracking["videostatsPlaybackUrl"]?.jsonObject
            ?.get("baseUrl")?.jsonPrimitive?.contentOrNull ?: return@withContext null
        val watchtimeUrl = tracking["videostatsWatchtimeUrl"]?.jsonObject
            ?.get("baseUrl")?.jsonPrimitive?.contentOrNull
        PlaybackTracking(playbackUrl = playbackUrl, watchtimeUrl = watchtimeUrl, videoId = videoId)
    }

    /** Fires YouTube Music's `videostatsPlaybackUrl` or `videostatsWatchtimeUrl` safely on IO. */
    suspend fun sendTrackingPing(baseUrl: String, elapsedSec: Long? = null, cpn: String) = withContext(Dispatchers.IO) {
        val cookies = YouTubeMusicCookieStore.cookieHeader()
        if (cookies.isBlank()) return@withContext
        val fullUrl = buildString {
            append(baseUrl)
            append(if (baseUrl.contains('?')) '&' else '?')
            append("cpn=").append(URLEncoder.encode(cpn, "UTF-8"))
            append("&ns=yt&c=WEB_REMIX")
            append("&cver=").append(URLEncoder.encode(liveClientVersion, "UTF-8"))
            if (elapsedSec != null) {
                append("&st=").append(elapsedSec)
                append("&et=").append(elapsedSec)
                append("&cmt=").append(elapsedSec)
                append("&final=1")
            }
        }
        val reqBuilder = Request.Builder()
            .url(fullUrl)
            .get()
            .header("User-Agent", USER_AGENT)
            .header("Origin", "https://music.youtube.com")
            .header("Referer", "https://music.youtube.com/")
            .header("Cookie", cookies)
            .header("X-Goog-AuthUser", "0")
        YouTubeMusicCookieStore.buildSapisidAuthHeader()?.let {
            reqBuilder.header("Authorization", it)
        }
        runCatching {
            httpClient.newCall(reqBuilder.build()).execute().use { resp ->
                Log.d(TAG, "Tracking ping HTTP ${resp.code} (elapsed=$elapsedSec)")
            }
        }.onFailure { Log.w(TAG, "Tracking ping failed: ${it.message}") }
    }

    /**
     * Fetches the real `FEmusic_home` page (optionally narrowed by a native chip's `params`),
     * matching BitChord's `YtMusicRepository.home(chipParams)`.
     */
    suspend fun fetchHomePage(chipParams: String? = null): HomeFeedPage? = withContext(Dispatchers.IO) {
        val body = buildJsonObject {
            put("browseId", "FEmusic_home")
            if (!chipParams.isNullOrBlank()) put("params", chipParams)
            put("context", baseContext())
        }
        val root = post("browse", body) ?: return@withContext null
        HomeFeedPage(
            shelves = parseHomeSections(root),
            chips = parseHomeChips(root),
            continuation = extractContinuationToken(root),
        )
    }

    /**
     * Fetches the next page of Home or a chip feed using `browseContinuation`,
     * matching BitChord's `YtMusicRepository.moreHome(token)`.
     */
    suspend fun fetchHomeContinuation(token: String): HomeFeedPage? = withContext(Dispatchers.IO) {
        if (token.isBlank()) return@withContext null
        val body = buildJsonObject {
            put("continuation", token)
            put("context", baseContext())
        }
        val root = post(
            path = "browse",
            body = body,
            query = mapOf("ctoken" to token, "continuation" to token, "type" to "next"),
        ) ?: return@withContext null
        HomeFeedPage(
            shelves = parseHomeContinuation(root),
            continuation = extractContinuationToken(root),
        )
    }

    /**
     * Fetches supplementary shelves (`FEmusic_new_releases`, `FEmusic_explore`)
     * to enrich zero-login Home, matching BitChord's `HOME_SUPPLEMENT_BROWSE_IDS`.
     */
    suspend fun fetchHomeSupplement(browseId: String): List<MusicShelf> = withContext(Dispatchers.IO) {
        val body = buildJsonObject {
            put("browseId", browseId)
            put("context", baseContext())
        }
        val root = post("browse", body) ?: return@withContext emptyList()
        parseHomeSections(root).filterNot {
            // Skip raw Moods & genres button grid; Home renders its own Find Your Mood shelf.
            it.title.equals("Moods & genres", ignoreCase = true)
        }
    }

    /** Fetches real album / playlist / artist details so tapping any card opens its tracklist. */
    suspend fun fetchBrowsePage(
        browseId: String,
        fallbackTitle: String = "",
        fallbackSubtitle: String = "",
        fallbackArt: String = "",
    ): BrowsePageDetail? = withContext(Dispatchers.IO) {
        val body = buildJsonObject {
            put("browseId", browseId)
            put("context", baseContext())
        }
        val root = post("browse", body) ?: return@withContext null

        val headerObj = root["header"]?.jsonObject
        val responsiveHeader = headerObj?.get("musicResponsiveHeaderRenderer")?.jsonObject
            ?: mutableListOf<JsonObject>().also { collectObjectsByKey(root, "musicResponsiveHeaderRenderer", it) }.firstOrNull()
        val detailHeader = headerObj?.get("musicDetailHeaderRenderer")?.jsonObject
            ?: mutableListOf<JsonObject>().also { collectObjectsByKey(root, "musicDetailHeaderRenderer", it) }.firstOrNull()
        val immersiveHeader = headerObj?.get("musicImmersiveHeaderRenderer")?.jsonObject
            ?: mutableListOf<JsonObject>().also { collectObjectsByKey(root, "musicImmersiveHeaderRenderer", it) }.firstOrNull()

        val title = extractRunsText(
            responsiveHeader?.get("title")
                ?: detailHeader?.get("title")
                ?: immersiveHeader?.get("title"),
        ).ifBlank { fallbackTitle }

        val description = extractRunsText(
            immersiveHeader?.get("description")
                ?: responsiveHeader?.get("description")
                ?: detailHeader?.get("description"),
        )

        val subscriberCount = immersiveHeader?.get("subscriptionButton")?.jsonObject
            ?.get("subscribeButtonRenderer")?.jsonObject
            ?.let { btn ->
                extractRunsText(btn["longSubscriberCountText"])
                    .ifBlank { extractRunsText(btn["shortSubscriberCountText"]) }
                    .ifBlank { extractRunsText(btn["subscriberCountText"]) }
            }.orEmpty()

        val monthlyListeners = extractRunsText(immersiveHeader?.get("monthlyListenerCount"))

        val subtitle = extractRunsText(
            responsiveHeader?.get("subtitle")
                ?: detailHeader?.get("subtitle"),
        ).ifBlank {
            when {
                monthlyListeners.isNotBlank() -> monthlyListeners
                subscriberCount.isNotBlank() -> "$subscriberCount subscribers"
                else -> fallbackSubtitle
            }
        }

        val isArtist = browseId.startsWith("UC")
        val rawHeaderArt = extractBestThumb(
            responsiveHeader?.get("thumbnail")
                ?: detailHeader?.get("thumbnail")
                ?: immersiveHeader?.get("thumbnail"),
        )
        val art = upscaleHeroArt(
            url = rawHeaderArt.ifBlank { fallbackArt },
            isArtist = isArtist,
        )

        val albumArtistFallback = if (isArtist) {
            title
        } else {
            subtitle.split(" • ").firstOrNull {
                !it.equals("Album", true) && !it.equals("Single", true) && !it.equals("EP", true) && !it.equals("Playlist", true)
            }.orEmpty()
        }

        val listItems = mutableListOf<JsonObject>()
        collectObjectsByKey(root, "musicResponsiveListItemRenderer", listItems)
        val tracks = listItems.mapNotNull { row ->
            parseResponsiveListItem(row)?.takeIf { it.kind == ShelfItemKind.SONG }?.let { item ->
                SongItem(
                    id = item.id,
                    title = item.title,
                    artist = cleanArtistLabel(item.subtitle).ifBlank { albumArtistFallback },
                    album = if (browseId.startsWith("MPRE")) title else "",
                    artworkUrl = item.artworkUrl.ifBlank { art },
                    durationSec = item.durationSec,
                    isVideo = item.isVideo,
                )
            }
        }.distinctBy { it.id }

        val shelves = parseHomeSections(root).filter { it.items.isNotEmpty() }

        BrowsePageDetail(
            browseId = browseId,
            title = title,
            subtitle = subtitle,
            artworkUrl = art,
            tracks = tracks,
            shelves = shelves,
            description = description,
            subscriberCountText = subscriberCount,
            monthlyListenerCount = monthlyListeners,
        )
    }

    /**
     * Smartly resolves an artist channel (`UC...`) from a raw subtitle/byline string
     * when the track row didn't already carry an inline `artistBrowseId`.
     */
    suspend fun findArtistItem(rawArtistText: String): MusicShelfItem? = withContext(Dispatchers.IO) {
        val cleanName = extractPrimaryArtistName(rawArtistText)
        if (cleanName.isBlank()) return@withContext null
        val results = search(cleanName, MusicSearchFilter.ARTISTS)
            .filter { it.kind == ShelfItemKind.ARTIST && (it.browseId ?: it.id).startsWith("UC") }
        results.firstOrNull { it.title.equals(cleanName, ignoreCase = true) }
            ?: results.firstOrNull { it.title.contains(cleanName, ignoreCase = true) }
            ?: results.firstOrNull()
    }

    fun extractPrimaryArtistName(raw: String): String {
        val firstSegment = raw
            .split(" • ", " · ")
            .firstOrNull { seg ->
                val t = seg.trim()
                t.isNotEmpty() &&
                    !t.equals("Song", true) &&
                    !t.equals("Video", true) &&
                    !t.equals("Album", true) &&
                    !t.equals("Single", true) &&
                    !t.equals("EP", true) &&
                    !t.equals("Playlist", true) &&
                    !t.contains("views", true) &&
                    !t.contains("plays", true) &&
                    !TIME_SEG_RE.matches(t) &&
                    !YEAR_SEG_RE.matches(t)
            }
            .orEmpty()
        return firstSegment
            .split(ARTIST_SPLIT_RE)
            .firstOrNull()
            ?.trim()
            .orEmpty()
    }

    private fun extractArtistBrowseId(el: JsonElement?): String? {
        val runs = (el as? JsonObject)?.get("runs") as? JsonArray ?: return null
        for (run in runs) {
            val bid = (run as? JsonObject)
                ?.get("navigationEndpoint")?.jsonObject
                ?.get("browseEndpoint")?.jsonObject
                ?.get("browseId")?.jsonPrimitive?.contentOrNull
            if (!bid.isNullOrBlank() && bid.startsWith("UC")) return bid
        }
        return null
    }

    data class SearchPage(
        val items: List<MusicShelfItem>,
        val continuation: String? = null,
    )

    suspend fun search(query: String, filter: MusicSearchFilter = MusicSearchFilter.ALL): List<MusicShelfItem> =
        searchPage(query, filter).items

    suspend fun searchPage(query: String, filter: MusicSearchFilter = MusicSearchFilter.ALL): SearchPage =
        withContext(Dispatchers.IO) {
            if (query.isBlank()) return@withContext SearchPage(emptyList(), null)
            val body = buildJsonObject {
                put("query", query.trim())
                if (filter.ytParams.isNotBlank()) put("params", filter.ytParams)
                put("context", baseContext())
            }
            val root = post("search", body) ?: return@withContext SearchPage(emptyList(), null)
            val items = parseSearchItems(root, filter)
            val token = extractContinuationToken(root).takeIf { items.isNotEmpty() }
            SearchPage(items = items, continuation = token)
        }

    suspend fun searchContinuation(token: String, filter: MusicSearchFilter): SearchPage =
        withContext(Dispatchers.IO) {
            if (token.isBlank()) return@withContext SearchPage(emptyList(), null)
            val body = buildJsonObject {
                put("continuation", token)
                put("context", baseContext())
            }
            val root = post(
                path = "search",
                body = body,
                query = mapOf("ctoken" to token, "continuation" to token, "type" to "next"),
            ) ?: return@withContext SearchPage(emptyList(), null)
            val items = parseSearchItems(root, filter)
            val nextToken = extractContinuationToken(root)
                ?.takeIf { it != token && items.isNotEmpty() }
            SearchPage(items = items, continuation = nextToken)
        }

    private val FAN_VIDEO_NOISE_RE = Regex(
        """\b(lyrics?|lyrical|karaoke|instrumental|slowed|reverb|lofi|lo-fi|remix|mashup|cover|reaction|status|whatsapp|shorts?|teaser|trailer|promo|editz?|fan\s*made|amv|8d|sped\s*up)\b""",
        RegexOption.IGNORE_CASE,
    )

    /**
     * Strictly finds the **real Official Music Video** (`MUSIC_VIDEO_TYPE_OMV`) for a song.
     * Rejects fan uploads (`MUSIC_VIDEO_TYPE_UGC`), static album-cover Art Tracks (`ATV`),
     * and lyric/edit videos so the Video toggle never shows a random fan-made lyric clip.
     */
    suspend fun findMusicVideoId(
        title: String,
        artist: String,
        fallbackVideoId: String,
    ): String? = withContext(Dispatchers.IO) {
        val cleanTitle = title.trim()
        if (cleanTitle.length < 2) return@withContext null
        val primaryArtist = extractPrimaryArtistName(artist)
        val query = listOf(cleanTitle, primaryArtist).filter { it.isNotBlank() }.joinToString(" ")
        val body = buildJsonObject {
            put("query", query)
            put("params", "EgWKAQIQAWoKEAkQChAFEAMQBA%3D") // Official Videos filter
            put("context", baseContext())
        }
        val root = post("search", body) ?: return@withContext null

        data class RawVideoEntry(val videoId: String, val title: String, val subtitle: String, val videoType: String)
        val rawEntries = mutableListOf<RawVideoEntry>()

        // 1. Top Result Hero Card (`musicCardShelfRenderer`) — where YouTube Music puts the #1 Official Music Video!
        val cards = mutableListOf<JsonObject>()
        collectObjectsByKey(root, "musicCardShelfRenderer", cards)
        for (card in cards) {
            val titleRuns = card["title"]?.jsonObject?.get("runs") as? JsonArray
            val navWatch = (titleRuns?.firstOrNull() as? JsonObject)
                ?.get("navigationEndpoint")?.jsonObject
                ?.get("watchEndpoint")?.jsonObject
                ?: card["onTap"]?.jsonObject?.get("watchEndpoint")?.jsonObject
                ?: continue
            val vid = navWatch["videoId"]?.jsonPrimitive?.contentOrNull ?: continue
            val vt = navWatch["watchEndpointMusicSupportedConfigs"]?.jsonObject
                ?.get("watchEndpointMusicConfig")?.jsonObject
                ?.get("musicVideoType")?.jsonPrimitive?.contentOrNull.orEmpty()
            val t = extractRunsText(card["title"])
            val sub = extractRunsText(card["subtitle"])
            if (t.isNotBlank()) rawEntries.add(RawVideoEntry(vid, t, sub, vt))
        }

        // 2. Standard Video Search Rows (`musicResponsiveListItemRenderer`)
        val renderers = mutableListOf<JsonObject>()
        collectObjectsByKey(root, "musicResponsiveListItemRenderer", renderers)
        for (obj in renderers.take(12)) {
            val watchObj = obj["overlay"]?.jsonObject
                ?.get("musicItemThumbnailOverlayRenderer")?.jsonObject
                ?.get("content")?.jsonObject
                ?.get("musicPlayButtonRenderer")?.jsonObject
                ?.get("playNavigationEndpoint")?.jsonObject
                ?.get("watchEndpoint")?.jsonObject
                ?: obj["flexColumns"]?.jsonArray?.getOrNull(0)?.jsonObject
                    ?.get("musicResponsiveListItemFlexColumnRenderer")?.jsonObject
                    ?.get("text")?.jsonObject
                    ?.get("runs")?.jsonArray?.firstOrNull()?.jsonObject
                    ?.get("navigationEndpoint")?.jsonObject
                    ?.get("watchEndpoint")?.jsonObject
            val vid = obj["playlistItemData"]?.jsonObject?.get("videoId")?.jsonPrimitive?.contentOrNull
                ?: watchObj?.get("videoId")?.jsonPrimitive?.contentOrNull
                ?: continue
            val vt = watchObj?.get("watchEndpointMusicSupportedConfigs")?.jsonObject
                ?.get("watchEndpointMusicConfig")?.jsonObject
                ?.get("musicVideoType")?.jsonPrimitive?.contentOrNull.orEmpty()
            val flexColumns = obj["flexColumns"] as? JsonArray ?: continue
            val t = extractRunsText(
                flexColumns.getOrNull(0)?.jsonObject
                    ?.get("musicResponsiveListItemFlexColumnRenderer")?.jsonObject
                    ?.get("text"),
            )
            val sub = extractRunsText(
                flexColumns.getOrNull(1)?.jsonObject
                    ?.get("musicResponsiveListItemFlexColumnRenderer")?.jsonObject
                    ?.get("text"),
            )
            if (t.isNotBlank()) rawEntries.add(RawVideoEntry(vid, t, sub, vt))
        }

        if (rawEntries.isEmpty()) return@withContext null

        val origTitleLow = cleanTitle.lowercase()
        val titleTokens = origTitleLow.split(NON_ALNUM_ID_RE).filter { it.length >= 2 }.toSet()
        val artistTokens = primaryArtist.lowercase().split(NON_ALNUM_ID_RE).filter { it.length >= 2 }.toSet()

        data class VideoCand(val id: String, val title: String, val artistLine: String, val videoType: String, val score: Int)
        var best: VideoCand? = null

        for (entry in rawEntries) {
            val videoId = entry.videoId
            val videoType = entry.videoType
            val candTitle = entry.title
            val candSub = entry.subtitle

            // STRICT: Only real Official Music Videos (skip UGC fan uploads & ATV static covers!)
            if (videoType != "MUSIC_VIDEO_TYPE_OMV") continue

            // Hard reject lyric / fan / slowed / cover videos unless the song title itself has that word
            val candLow = candTitle.lowercase()
            val noiseMatch = FAN_VIDEO_NOISE_RE.find(candLow)
            if (noiseMatch != null && !origTitleLow.contains(noiseMatch.value.lowercase())) continue

            val candTitleTokens = candLow.split(NON_ALNUM_ID_RE).filter { it.length >= 2 }.toSet()
            val titleHits = titleTokens.count { it in candTitleTokens }
            if (titleTokens.isNotEmpty() && titleHits.toFloat() / titleTokens.size.toFloat() < 0.6f) continue

            var score = (titleHits * 100) / titleTokens.size.coerceAtLeast(1)
            if (candLow == origTitleLow) score += 25
            if (videoId != fallbackVideoId) score += 10

            // Verify artist strictly against the subtitle/artist column (never fooled by title stuffing)
            if (artistTokens.isNotEmpty()) {
                val candSubTokens = candSub.lowercase().split(NON_ALNUM_ID_RE).filter { it.length >= 2 }.toSet()
                val artistHits = artistTokens.count { it in candSubTokens }
                if (artistHits == 0) continue // Wrong artist -> skip!
                score += artistHits * 30
            }

            if (best == null || score > best.score) {
                best = VideoCand(videoId, candTitle, candSub, videoType, score)
            }
        }

        val picked = best?.takeIf { it.score >= 85 }
        if (picked != null) {
            Log.d(TAG, "Matched OFFICIAL OMV '${picked.title}' (${picked.id}) by '${picked.artistLine}' score=${picked.score} for '$query'")
        } else {
            Log.d(TAG, "No official OMV video found for '$query' (checked ${rawEntries.size} entries)")
        }
        picked?.id
    }

    suspend fun fetchRadioQueue(videoId: String): List<SongItem> = withContext(Dispatchers.IO) {
        val body = buildJsonObject {
            put("videoId", videoId)
            put("playlistId", "RDAMVM$videoId")
            put("isAudioOnly", true)
            put("context", baseContext())
        }
        val root = post("next", body) ?: return@withContext emptyList()
        val out = mutableListOf<SongItem>()
        collectPlaylistPanelRenderers(root, out)
        out.distinctBy { it.id }.filterNot { it.id == videoId }.take(25)
    }

    /** Matches BitChord's `InnertubeParser.parseHome`: reads sections strictly in server order. */
    private fun parseHomeSections(root: JsonObject): List<MusicShelf> {
        val sections = root["contents"]?.jsonObject
            ?.get("singleColumnBrowseResultsRenderer")?.jsonObject
            ?.get("tabs")?.jsonArray?.firstOrNull()?.jsonObject
            ?.get("tabRenderer")?.jsonObject
            ?.get("content")?.jsonObject
            ?.get("sectionListRenderer")?.jsonObject
            ?.get("contents")?.jsonArray
            ?: return emptyList()

        return sections.mapNotNull { el ->
            val section = el as? JsonObject ?: return@mapNotNull null
            section["musicCarouselShelfRenderer"]?.jsonObject?.let(::parseCarouselShelf)
                ?: section["musicShelfRenderer"]?.jsonObject?.let(::parsePlainShelf)
        }
    }

    /** Matches BitChord's `InnertubeParser.parseHomeChips`. */
    private fun parseHomeChips(root: JsonObject): List<MusicChip> {
        val chips = root["contents"]?.jsonObject
            ?.get("singleColumnBrowseResultsRenderer")?.jsonObject
            ?.get("tabs")?.jsonArray?.firstOrNull()?.jsonObject
            ?.get("tabRenderer")?.jsonObject
            ?.get("content")?.jsonObject
            ?.get("sectionListRenderer")?.jsonObject
            ?.get("header")?.jsonObject
            ?.get("chipCloudRenderer")?.jsonObject
            ?.get("chips")?.jsonArray
            ?: return emptyList()

        return chips.mapNotNull { el ->
            val renderer = (el as? JsonObject)?.get("chipCloudChipRenderer")?.jsonObject ?: return@mapNotNull null
            val endpoint = renderer["navigationEndpoint"]?.jsonObject?.get("browseEndpoint")?.jsonObject
                ?: return@mapNotNull null
            if (endpoint["browseId"]?.jsonPrimitive?.contentOrNull != "FEmusic_home") return@mapNotNull null
            val params = endpoint["params"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                ?: return@mapNotNull null
            val title = extractRunsText(renderer["text"]).trim().takeIf { it.isNotEmpty() }
                ?: return@mapNotNull null
            MusicChip(
                id = title.lowercase().replace(NON_ALNUM_ID_RE, "_"),
                title = title,
                query = title,
                params = params,
            )
        }.distinctBy { it.title }
    }

    /** Matches BitChord's `InnertubeParser.parseHomeContinuation`. */
    private fun parseHomeContinuation(root: JsonElement): List<MusicShelf> {
        val out = mutableListOf<MusicShelf>()
        fun walk(node: JsonElement) {
            when (node) {
                is JsonObject -> {
                    node["musicCarouselShelfRenderer"]?.jsonObject?.let(::parseCarouselShelf)?.let(out::add)
                    node["musicShelfRenderer"]?.jsonObject?.let(::parsePlainShelf)?.let(out::add)
                    node.values.forEach(::walk)
                }
                is JsonArray -> node.forEach(::walk)
                else -> Unit
            }
        }
        walk(root)
        return out
    }

    private fun parseCarouselShelf(carousel: JsonObject): MusicShelf? {
        val header = carousel["header"]?.jsonObject?.get("musicCarouselShelfBasicHeaderRenderer")?.jsonObject
        val title = extractRunsText(header?.get("title"))
        val strapline = extractRunsText(header?.get("strapline"))
        val contents = carousel["contents"] as? JsonArray ?: return null

        val parsed = contents.mapNotNull { el ->
            val obj = el as? JsonObject ?: return@mapNotNull null
            obj["musicTwoRowItemRenderer"]?.jsonObject?.let(::parseTwoRowItem)
                ?: obj["musicResponsiveListItemRenderer"]?.jsonObject?.let { row ->
                    parseResponsiveListItem(row) ?: parseArtistRow(row)
                }
        }
        // Video-billed shelves keep playable video items and drop unplayable compilations.
        val items = if (VIDEO_WORD.containsMatchIn(title)) {
            parsed.filter { it.kind == ShelfItemKind.SONG }
        } else {
            parsed
        }.distinctBy { it.id + it.title }

        if (items.isEmpty()) return null
        val shelfTitle = title.ifBlank { "For you" }
        val fromList = (contents.firstOrNull() as? JsonObject)?.get("musicResponsiveListItemRenderer") != null
        return MusicShelf(
            key = "shelf_${shelfTitle.lowercase().replace(Regex("[^a-z0-9]+"), "_")}",
            title = shelfTitle,
            subtitle = strapline,
            layout = shelfLayoutFor(shelfTitle, items, fromList),
            items = items,
        )
    }

    private fun parsePlainShelf(shelf: JsonObject): MusicShelf? {
        val title = extractRunsText(shelf["title"])
        val items = (shelf["contents"] as? JsonArray).orEmpty().mapNotNull { el ->
            (el as? JsonObject)?.get("musicResponsiveListItemRenderer")?.jsonObject?.let(::parseResponsiveListItem)
        }.distinctBy { it.id + it.title }
        if (items.isEmpty()) return null
        val shelfTitle = title.ifBlank { "For you" }
        return MusicShelf(
            key = "shelf_${shelfTitle.lowercase().replace(Regex("[^a-z0-9]+"), "_")}",
            title = shelfTitle,
            layout = shelfLayoutFor(shelfTitle, items, fromList = true),
            items = items,
        )
    }

    private fun parseSearchItems(root: JsonObject, filter: MusicSearchFilter): List<MusicShelfItem> {
        val renderers = mutableListOf<JsonObject>()
        collectObjectsByKey(root, "musicResponsiveListItemRenderer", renderers)
        return renderers.mapNotNull { parseResponsiveListItem(it, defaultFilter = filter) }
            .distinctBy { it.id + it.title }
    }

    private fun parseTwoRowItem(obj: JsonObject): MusicShelfItem? {
        val title = extractRunsText(obj["title"])
        if (title.isBlank()) return null
        val subtitle = extractRunsText(obj["subtitle"])
        val nav = obj["navigationEndpoint"]?.jsonObject
        val watchEndpoint = nav?.get("watchEndpoint")?.jsonObject
        val watchId = watchEndpoint?.get("videoId")?.jsonPrimitive?.contentOrNull
        val browseObj = nav?.get("browseEndpoint")?.jsonObject
        val browseId = browseObj?.get("browseId")?.jsonPrimitive?.contentOrNull
        val pageType = browseObj
            ?.get("browseEndpointContextSupportedConfigs")?.jsonObject
            ?.get("browseEndpointContextMusicConfig")?.jsonObject
            ?.get("pageType")?.jsonPrimitive?.contentOrNull.orEmpty()

        val videoType = watchEndpoint
            ?.get("watchEndpointMusicSupportedConfigs")?.jsonObject
            ?.get("watchEndpointMusicConfig")?.jsonObject
            ?.get("musicVideoType")?.jsonPrimitive?.contentOrNull.orEmpty()

        val thumbPair = extractBestThumbInfo(obj["thumbnailRenderer"])
        val isVideo = !watchId.isNullOrBlank() && (
            videoType == "MUSIC_VIDEO_TYPE_OMV" ||
                videoType == "MUSIC_VIDEO_TYPE_UGC" ||
                subtitle.contains(" views", ignoreCase = true) ||
                (thumbPair.width > thumbPair.height && thumbPair.height > 0)
            )
        val art = if (isVideo) thumbPair.url else upscaleSquareArt(thumbPair.url)

        val kind = when {
            !watchId.isNullOrBlank() -> ShelfItemKind.SONG
            pageType.contains("ALBUM", ignoreCase = true) -> ShelfItemKind.ALBUM
            pageType.contains("ARTIST", ignoreCase = true) -> ShelfItemKind.ARTIST
            pageType.contains("PLAYLIST", ignoreCase = true) -> ShelfItemKind.PLAYLIST
            else -> ShelfItemKind.PLAYLIST
        }
        val id = watchId ?: browseId ?: return null
        val artistBrowseId = extractArtistBrowseId(obj["subtitle"])
        return MusicShelfItem(
            id = id,
            title = title,
            subtitle = subtitle,
            artworkUrl = art,
            kind = kind,
            browseId = browseId,
            isVideo = isVideo,
            artistBrowseId = artistBrowseId,
        )
    }

    private fun parseResponsiveListItem(
        obj: JsonObject,
        defaultFilter: MusicSearchFilter = MusicSearchFilter.ALL,
    ): MusicShelfItem? {
        val flexColumns = obj["flexColumns"] as? JsonArray ?: return null
        val title = extractRunsText(
            flexColumns.getOrNull(0)?.jsonObject
                ?.get("musicResponsiveListItemFlexColumnRenderer")?.jsonObject
                ?.get("text"),
        )
        if (title.isBlank()) return null
        val subtitle = extractRunsText(
            flexColumns.getOrNull(1)?.jsonObject
                ?.get("musicResponsiveListItemFlexColumnRenderer")?.jsonObject
                ?.get("text"),
        )
        val videoId = obj["playlistItemData"]?.jsonObject?.get("videoId")?.jsonPrimitive?.contentOrNull
            ?: obj["overlay"]?.jsonObject
                ?.get("musicItemThumbnailOverlayRenderer")?.jsonObject
                ?.get("content")?.jsonObject
                ?.get("musicPlayButtonRenderer")?.jsonObject
                ?.get("playNavigationEndpoint")?.jsonObject
                ?.get("watchEndpoint")?.jsonObject
                ?.get("videoId")?.jsonPrimitive?.contentOrNull
            ?: obj["navigationEndpoint"]?.jsonObject
                ?.get("watchEndpoint")?.jsonObject
                ?.get("videoId")?.jsonPrimitive?.contentOrNull
        val videoType = obj["overlay"]?.jsonObject
            ?.get("musicItemThumbnailOverlayRenderer")?.jsonObject
            ?.get("content")?.jsonObject
            ?.get("musicPlayButtonRenderer")?.jsonObject
            ?.get("playNavigationEndpoint")?.jsonObject
            ?.get("watchEndpoint")?.jsonObject
            ?.get("watchEndpointMusicSupportedConfigs")?.jsonObject
            ?.get("watchEndpointMusicConfig")?.jsonObject
            ?.get("musicVideoType")?.jsonPrimitive?.contentOrNull.orEmpty()

        val nav = obj["navigationEndpoint"]?.jsonObject
        val browseObj = nav?.get("browseEndpoint")?.jsonObject
        val browseId = browseObj?.get("browseId")?.jsonPrimitive?.contentOrNull
        val id = videoId ?: browseId ?: return null

        val kind = when {
            defaultFilter == MusicSearchFilter.ALBUMS -> ShelfItemKind.ALBUM
            defaultFilter == MusicSearchFilter.ARTISTS -> ShelfItemKind.ARTIST
            defaultFilter == MusicSearchFilter.PLAYLISTS -> ShelfItemKind.PLAYLIST
            !videoId.isNullOrBlank() -> ShelfItemKind.SONG
            browseId?.startsWith("UC") == true -> ShelfItemKind.ARTIST
            browseId?.startsWith("MPRE") == true -> ShelfItemKind.ALBUM
            else -> ShelfItemKind.PLAYLIST
        }

        val thumbPair = extractBestThumbInfo(obj["thumbnail"])
        val isVideo = kind == ShelfItemKind.SONG && (
            defaultFilter == MusicSearchFilter.VIDEOS ||
                videoType == "MUSIC_VIDEO_TYPE_OMV" ||
                videoType == "MUSIC_VIDEO_TYPE_UGC" ||
                (thumbPair.width > thumbPair.height && thumbPair.height > 0)
            )
        val art = if (isVideo) thumbPair.url else upscaleSquareArt(thumbPair.url)

        val cleanSub = subtitle
            .split(" • ")
            .filterNot { it.equals("Song", ignoreCase = true) || it.equals("Video", ignoreCase = true) }
            .joinToString(" · ")

        val artistBrowseId = extractArtistBrowseId(
            flexColumns.getOrNull(1)?.jsonObject
                ?.get("musicResponsiveListItemFlexColumnRenderer")?.jsonObject
                ?.get("text"),
        )
        return MusicShelfItem(
            id = id,
            title = title,
            subtitle = cleanSub.ifBlank { subtitle },
            artworkUrl = art,
            kind = kind,
            browseId = browseId,
            isVideo = isVideo,
            artistBrowseId = artistBrowseId,
        )
    }

    private fun parseArtistRow(obj: JsonObject): MusicShelfItem? {
        val nav = obj["navigationEndpoint"]?.jsonObject?.get("browseEndpoint")?.jsonObject ?: return null
        val browseId = nav["browseId"]?.jsonPrimitive?.contentOrNull ?: return null
        if (!browseId.startsWith("UC")) return null
        val flexColumns = obj["flexColumns"] as? JsonArray ?: return null
        val title = extractRunsText(
            flexColumns.getOrNull(0)?.jsonObject
                ?.get("musicResponsiveListItemFlexColumnRenderer")?.jsonObject
                ?.get("text"),
        )
        if (title.isBlank()) return null
        val subtitle = extractRunsText(
            flexColumns.getOrNull(1)?.jsonObject
                ?.get("musicResponsiveListItemFlexColumnRenderer")?.jsonObject
                ?.get("text"),
        )
        return MusicShelfItem(
            id = browseId,
            title = title,
            subtitle = subtitle,
            artworkUrl = upscaleSquareArt(extractBestThumb(obj["thumbnail"])),
            kind = ShelfItemKind.ARTIST,
            browseId = browseId,
        )
    }

    private fun extractContinuationToken(root: JsonElement): String? {
        val contItems = mutableListOf<JsonObject>()
        collectObjectsByKey(root, "continuationItemRenderer", contItems)
        contItems.firstOrNull()?.get("continuationEndpoint")?.jsonObject?.let { endpoint ->
            endpoint["continuationCommand"]?.jsonObject?.get("token")?.jsonPrimitive?.contentOrNull?.let { return it }
            endpoint["commandExecutorCommand"]?.jsonObject?.get("commands")?.jsonArray?.forEach { cmd ->
                (cmd as? JsonObject)?.get("continuationCommand")?.jsonObject?.get("token")
                    ?.jsonPrimitive?.contentOrNull?.let { return it }
            }
        }
        val nextCont = mutableListOf<JsonObject>()
        collectObjectsByKey(root, "nextContinuationData", nextCont)
        return nextCont.firstOrNull()?.get("continuation")?.jsonPrimitive?.contentOrNull
    }

    private fun collectPlaylistPanelRenderers(el: JsonElement, out: MutableList<SongItem>) {
        when (el) {
            is JsonObject -> {
                el["playlistPanelVideoRenderer"]?.jsonObject?.let { r ->
                    val id = r["videoId"]?.jsonPrimitive?.contentOrNull ?: return@let
                    val title = extractRunsText(r["title"])
                    if (title.isBlank()) return@let
                    val sub = extractRunsText(r["shortBylineText"]).split(" • ").firstOrNull().orEmpty()
                    val thumbInfo = extractBestThumbInfo(r["thumbnail"])
                    val isVideo = thumbInfo.width > thumbInfo.height && thumbInfo.height > 0
                    val art = if (isVideo) thumbInfo.url else upscaleSquareArt(thumbInfo.url)
                    val artistBrowseId = extractArtistBrowseId(r["shortBylineText"])
                    out.add(SongItem(id = id, title = title, artist = sub, artworkUrl = art, isVideo = isVideo, artistBrowseId = artistBrowseId))
                }
                el.values.forEach { collectPlaylistPanelRenderers(it, out) }
            }
            is JsonArray -> el.forEach { collectPlaylistPanelRenderers(it, out) }
            else -> Unit
        }
    }

    private fun collectObjectsByKey(el: JsonElement, key: String, out: MutableList<JsonObject>) {
        when (el) {
            is JsonObject -> {
                el[key]?.jsonObject?.let { out.add(it) }
                el.values.forEach { collectObjectsByKey(it, key, out) }
            }
            is JsonArray -> el.forEach { collectObjectsByKey(it, key, out) }
            else -> Unit
        }
    }

    private fun extractRunsText(el: JsonElement?): String {
        val obj = el as? JsonObject ?: return ""
        obj["simpleText"]?.jsonPrimitive?.contentOrNull?.let { return it }
        val runs = obj["runs"] as? JsonArray ?: return ""
        return runs.mapNotNull { (it as? JsonObject)?.get("text")?.jsonPrimitive?.contentOrNull }
            .joinToString("")
            .trim()
    }

    private data class ThumbInfo(val url: String, val width: Int = 0, val height: Int = 0)

    private fun extractBestThumbInfo(el: JsonElement?): ThumbInfo {
        val thumbs = mutableListOf<ThumbInfo>()
        fun walk(node: JsonElement) {
            when (node) {
                is JsonObject -> {
                    val url = node["url"]?.jsonPrimitive?.contentOrNull
                    if (url != null && url.startsWith("http")) {
                        val w = node["width"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 0
                        val h = node["height"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 0
                        thumbs.add(ThumbInfo(url, w, h))
                    }
                    node.values.forEach(::walk)
                }
                is JsonArray -> node.forEach(::walk)
                else -> Unit
            }
        }
        if (el != null) walk(el)
        return thumbs.maxByOrNull { it.width * it.height } ?: thumbs.lastOrNull() ?: ThumbInfo("")
    }

    private fun extractBestThumb(el: JsonElement?): String = extractBestThumbInfo(el).url

    private fun upscaleSquareArt(url: String): String {
        if (url.isBlank()) return ""
        return when {
            url.contains("googleusercontent.com") || url.contains("ggpht.com") -> {
                url
                    .replace(GOOGLE_WH_SIZE_RE, "=w544-h544-l90-rj")
                    .replace(GOOGLE_S_SIZE_RE, "=s544")
            }
            url.contains("i.ytimg.com/vi/") -> cleanYtThumb(url, target = "hqdefault.jpg")
            else -> url
        }
    }

    /** Upgrades hero artwork (Artist portrait, Playlist/Album cover, Now Playing) to crisp 1200px. */
    fun upscaleHeroArt(url: String, isArtist: Boolean = false): String {
        if (url.isBlank()) return ""
        return when {
            url.contains("googleusercontent.com") || url.contains("ggpht.com") -> {
                val suffix = if (isArtist) "=w1200-h1200-p-l95-rj" else "=w1200-h1200-l95-rj"
                url
                    .replace(GOOGLE_WH_SIZE_RE, suffix)
                    .replace(GOOGLE_S_SIZE_RE, "=s1200")
            }
            url.contains("i.ytimg.com/vi/") -> cleanYtThumb(url, target = "sddefault.jpg")
            else -> url
        }
    }

    private fun cleanYtThumb(url: String, target: String): String {
        val noQuery = url.substringBefore('?')
        return noQuery.replace(YT_THUMB_SIZE_RE, "/$target")
    }

    /**
     * Detects whether an artwork URL is genuinely landscape (`16:9` / wide) versus square (`1:1`)
     * directly from its actual dimensions/host so rows never crop square art wide or wide art square.
     */
    fun isWideThumbnail(url: String, fallbackIsVideo: Boolean = false): Boolean {
        if (url.isBlank()) return fallbackIsVideo
        if (url.contains("googleusercontent.com") || url.contains("ggpht.com")) {
            val match = GOOGLE_WH_CAPTURE_RE.find(url)
            if (match != null) {
                val w = match.groupValues[1].toIntOrNull() ?: 0
                val h = match.groupValues[2].toIntOrNull() ?: 0
                if (w > 0 && h > 0) return w > h * 1.2f
            }
            return false
        }
        if (url.contains("i.ytimg.com/vi/")) return true
        return fallbackIsVideo
    }
}
