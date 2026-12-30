package com.visionmusic.app.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class SavedLocalPlaylist(
    val id: String,
    val name: String,
    val tracks: List<SongItem> = emptyList(),
)

data class PlaybackPrefs(
    val autoplayRadio: Boolean = true,
    val preferJioSaavn: Boolean = true,
    val syncHistoryToYouTube: Boolean = true,
    val preferHighQualityOpus: Boolean = true,
    val resumeLastSession: Boolean = true,
    val skipSilence: Boolean = false,
    val contentRegion: String = "IN",
    val autoScrollLyrics: Boolean = true,
    val tapLyricsToSeek: Boolean = true,
    val fallbackYouTubeLyrics: Boolean = true,
    val showQualityLabel: Boolean = true,
    val showTotalDuration: Boolean = false,
    val showHomeGlow: Boolean = true,
    val showMiniPlayerVisualizer: Boolean = true,
    val miniPlayerVisualizerStyle: String = "bars",
    val hapticsEnabled: Boolean = true,
    val preferVideoMode: Boolean = false,
    val themePreset: String = "obsidian",
    val videoQualityMaxHeight: Int = 720,
    val playbackSpeed: Float = 1.0f,
    val autoMixMode: String = "auto_mix",
    val crossfadeSeconds: Int = 6,
    val autoMixBassSwapPct: Int = 75,
    val autoMixMaxTempoPct: Int = 7,
    val autoMixTrimSilence: Boolean = true,
    val autoMixSkipAlbums: Boolean = true,
    val autoMixShowIndicator: Boolean = true,
    val autoMixEchoOut: Boolean = true,
    val autoMixUseOnnx: Boolean = true,
    val autoMixOnnxWifiOnly: Boolean = true,
    val keepScreenOnVideo: Boolean = true,
    val downloadStorageMode: String = "in_app",
    val autoDownloadEnabled: Boolean = false,
    val autoDownloadWifiOnly: Boolean = true,
    val autoDownloadLiked: Boolean = true,
    val autoDownloadPlayed: Boolean = false,
    val autoDownloadChargingOnly: Boolean = false,
    val autoDownloadMaxCount: Int = 50,
)

/**
 * Lightweight on-device persistence for liked songs, listening history, local playlists,
 * and categorized Settings preferences so user state survives closing or clearing from Recents.
 */
object MusicLibraryStore {
    private const val PREFS_NAME = "vision_music_library"
    private const val KEY_LIKED = "liked_songs_v1"
    private const val KEY_HISTORY = "recent_history_v1"
    private const val KEY_PLAYLISTS = "local_playlists_v1"
    private const val KEY_AUTOPLAY = "pref_autoplay_radio"
    private const val KEY_JIOSAAVN = "pref_jiosaavn"
    private const val KEY_SYNC_HISTORY = "pref_sync_history"
    private const val KEY_OPUS = "pref_opus_fallback"
    private const val KEY_RESUME = "pref_resume_last_session"
    private const val KEY_SKIP_SILENCE = "pref_skip_silence"
    private const val KEY_REGION = "pref_content_region"
    private const val KEY_LYRICS_SCROLL = "pref_lyrics_auto_scroll"
    private const val KEY_LYRICS_SEEK = "pref_lyrics_tap_seek"
    private const val KEY_LYRICS_YT_FALLBACK = "pref_lyrics_yt_fallback"
    private const val KEY_QUALITY_LABEL = "pref_show_quality_label"
    private const val KEY_TOTAL_DUR = "pref_show_total_duration"
    private const val KEY_HOME_GLOW = "pref_show_home_glow"
    private const val KEY_MINIPLAYER_VISUALIZER = "pref_miniplayer_visualizer"
    private const val KEY_MINIPLAYER_VISUALIZER_STYLE = "pref_miniplayer_visualizer_style"
    private const val KEY_HAPTICS = "pref_haptics_enabled"
    private const val KEY_VIDEO_MODE = "pref_video_mode"
    private const val KEY_THEME_PRESET = "pref_theme_preset"
    private const val KEY_VIDEO_QUALITY = "pref_video_quality_max_height"
    private const val KEY_PLAYBACK_SPEED = "pref_playback_speed"
    private const val KEY_AUTOMIX_MODE = "pref_automix_mode"
    private const val KEY_CROSSFADE_SEC = "pref_crossfade_sec"
    private const val KEY_AUTOMIX_BASS_PCT = "pref_automix_bass_pct"
    private const val KEY_AUTOMIX_TEMPO_PCT = "pref_automix_tempo_pct"
    private const val KEY_AUTOMIX_TRIM = "pref_automix_trim_silence"
    private const val KEY_AUTOMIX_SKIP_ALBUMS = "pref_automix_skip_albums"
    private const val KEY_AUTOMIX_INDICATOR = "pref_automix_show_indicator"
    private const val KEY_AUTOMIX_ECHO = "pref_automix_echo_out"
    private const val KEY_AUTOMIX_USE_ONNX = "pref_automix_use_onnx"
    private const val KEY_AUTOMIX_ONNX_WIFI_ONLY = "pref_automix_onnx_wifi_only"
    private const val KEY_KEEP_SCREEN_ON_VIDEO = "pref_keep_screen_on_video"
    private const val KEY_DOWNLOAD_STORAGE_MODE = "pref_download_storage_mode"
    private const val KEY_AUTO_DOWNLOAD_ENABLED = "pref_auto_download_enabled"
    private const val KEY_AUTO_DOWNLOAD_WIFI_ONLY = "pref_auto_download_wifi_only"
    private const val KEY_AUTO_DOWNLOAD_LIKED = "pref_auto_download_liked"
    private const val KEY_AUTO_DOWNLOAD_PLAYED = "pref_auto_download_played"
    private const val KEY_AUTO_DOWNLOAD_CHARGING = "pref_auto_download_charging_only"
    private const val KEY_AUTO_DOWNLOAD_MAX_COUNT = "pref_auto_download_max_count"
    private const val KEY_RECENT_SEARCHES = "recent_searches_v1"
    private const val KEY_UNAVAILABLE_VIDEOS = "unavailable_video_ids_v1"
    private const val KEY_PINNED_SPEED_DIAL = "pinned_speed_dial_v1"
    private const val KEY_PINNED_SPEED_DIAL_ITEMS = "pinned_speed_dial_items_v2"
    private const val KEY_LYRICS_OFFSETS = "lyrics_offsets_v1"
    private const val MAX_HISTORY = 40
    private const val MAX_RECENT_SEARCHES = 10
    private const val MAX_UNAVAILABLE_VIDEOS = 250
    private const val MAX_PINNED_SPEED_DIAL = 26
    private const val MAX_LYRICS_OFFSETS = 200

    private val json = Json { ignoreUnknownKeys = true }
    private var prefs: SharedPreferences? = null

    fun init(context: Context) {
        if (prefs == null) {
            prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        }
    }

    fun saveLiked(songs: List<SongItem>) {
        val sp = prefs ?: return
        runCatching {
            sp.edit().putString(KEY_LIKED, json.encodeToString(songs)).apply()
        }
    }

    fun loadLiked(): List<SongItem> {
        val raw = prefs?.getString(KEY_LIKED, null) ?: return emptyList()
        return runCatching { json.decodeFromString<List<SongItem>>(raw) }.getOrDefault(emptyList())
    }

    fun saveHistory(songs: List<SongItem>) {
        val sp = prefs ?: return
        runCatching {
            sp.edit().putString(KEY_HISTORY, json.encodeToString(songs.take(MAX_HISTORY))).apply()
        }
    }

    fun loadHistory(): List<SongItem> {
        val raw = prefs?.getString(KEY_HISTORY, null) ?: return emptyList()
        return runCatching { json.decodeFromString<List<SongItem>>(raw) }.getOrDefault(emptyList())
    }

    fun savePlaylists(playlists: List<SavedLocalPlaylist>) {
        val sp = prefs ?: return
        runCatching {
            sp.edit().putString(KEY_PLAYLISTS, json.encodeToString(playlists)).apply()
        }
    }

    fun loadPlaylists(): List<SavedLocalPlaylist> {
        val raw = prefs?.getString(KEY_PLAYLISTS, null) ?: return emptyList()
        return runCatching { json.decodeFromString<List<SavedLocalPlaylist>>(raw) }.getOrDefault(emptyList())
    }

    fun savePrefs(values: PlaybackPrefs) {
        val sp = prefs ?: return
        sp.edit()
            .putBoolean(KEY_AUTOPLAY, values.autoplayRadio)
            .putBoolean(KEY_JIOSAAVN, values.preferJioSaavn)
            .putBoolean(KEY_SYNC_HISTORY, values.syncHistoryToYouTube)
            .putBoolean(KEY_OPUS, values.preferHighQualityOpus)
            .putBoolean(KEY_RESUME, values.resumeLastSession)
            .putBoolean(KEY_SKIP_SILENCE, values.skipSilence)
            .putString(KEY_REGION, values.contentRegion)
            .putBoolean(KEY_LYRICS_SCROLL, values.autoScrollLyrics)
            .putBoolean(KEY_LYRICS_SEEK, values.tapLyricsToSeek)
            .putBoolean(KEY_LYRICS_YT_FALLBACK, values.fallbackYouTubeLyrics)
            .putBoolean(KEY_QUALITY_LABEL, values.showQualityLabel)
            .putBoolean(KEY_TOTAL_DUR, values.showTotalDuration)
            .putBoolean(KEY_HOME_GLOW, values.showHomeGlow)
            .putBoolean(KEY_MINIPLAYER_VISUALIZER, values.showMiniPlayerVisualizer)
            .putString(KEY_MINIPLAYER_VISUALIZER_STYLE, values.miniPlayerVisualizerStyle)
            .putBoolean(KEY_HAPTICS, values.hapticsEnabled)
            .putBoolean(KEY_VIDEO_MODE, values.preferVideoMode)
            .putString(KEY_THEME_PRESET, values.themePreset)
            .putInt(KEY_VIDEO_QUALITY, values.videoQualityMaxHeight)
            .putFloat(KEY_PLAYBACK_SPEED, values.playbackSpeed)
            .putString(KEY_AUTOMIX_MODE, values.autoMixMode)
            .putInt(KEY_CROSSFADE_SEC, values.crossfadeSeconds)
            .putInt(KEY_AUTOMIX_BASS_PCT, values.autoMixBassSwapPct)
            .putInt(KEY_AUTOMIX_TEMPO_PCT, values.autoMixMaxTempoPct)
            .putBoolean(KEY_AUTOMIX_TRIM, values.autoMixTrimSilence)
            .putBoolean(KEY_AUTOMIX_SKIP_ALBUMS, values.autoMixSkipAlbums)
            .putBoolean(KEY_AUTOMIX_INDICATOR, values.autoMixShowIndicator)
            .putBoolean(KEY_AUTOMIX_ECHO, values.autoMixEchoOut)
            .putBoolean(KEY_AUTOMIX_USE_ONNX, values.autoMixUseOnnx)
            .putBoolean(KEY_AUTOMIX_ONNX_WIFI_ONLY, values.autoMixOnnxWifiOnly)
            .putBoolean(KEY_KEEP_SCREEN_ON_VIDEO, values.keepScreenOnVideo)
            .putString(KEY_DOWNLOAD_STORAGE_MODE, values.downloadStorageMode)
            .putBoolean(KEY_AUTO_DOWNLOAD_ENABLED, values.autoDownloadEnabled)
            .putBoolean(KEY_AUTO_DOWNLOAD_WIFI_ONLY, values.autoDownloadWifiOnly)
            .putBoolean(KEY_AUTO_DOWNLOAD_LIKED, values.autoDownloadLiked)
            .putBoolean(KEY_AUTO_DOWNLOAD_PLAYED, values.autoDownloadPlayed)
            .putBoolean(KEY_AUTO_DOWNLOAD_CHARGING, values.autoDownloadChargingOnly)
            .putInt(KEY_AUTO_DOWNLOAD_MAX_COUNT, values.autoDownloadMaxCount)
            .apply()
    }

    fun loadPrefs(): PlaybackPrefs {
        val sp = prefs ?: return PlaybackPrefs()
        return PlaybackPrefs(
            autoplayRadio = sp.getBoolean(KEY_AUTOPLAY, true),
            preferJioSaavn = sp.getBoolean(KEY_JIOSAAVN, true),
            syncHistoryToYouTube = sp.getBoolean(KEY_SYNC_HISTORY, true),
            preferHighQualityOpus = sp.getBoolean(KEY_OPUS, true),
            resumeLastSession = sp.getBoolean(KEY_RESUME, true),
            skipSilence = sp.getBoolean(KEY_SKIP_SILENCE, false),
            contentRegion = sp.getString(KEY_REGION, "IN")?.takeIf { it.isNotBlank() } ?: "IN",
            autoScrollLyrics = sp.getBoolean(KEY_LYRICS_SCROLL, true),
            tapLyricsToSeek = sp.getBoolean(KEY_LYRICS_SEEK, true),
            fallbackYouTubeLyrics = sp.getBoolean(KEY_LYRICS_YT_FALLBACK, true),
            showQualityLabel = sp.getBoolean(KEY_QUALITY_LABEL, true),
            showTotalDuration = sp.getBoolean(KEY_TOTAL_DUR, false),
            showHomeGlow = sp.getBoolean(KEY_HOME_GLOW, true),
            showMiniPlayerVisualizer = sp.getBoolean(KEY_MINIPLAYER_VISUALIZER, true),
            miniPlayerVisualizerStyle = sp.getString(KEY_MINIPLAYER_VISUALIZER_STYLE, "bars")?.takeIf { it.isNotBlank() } ?: "bars",
            hapticsEnabled = sp.getBoolean(KEY_HAPTICS, true),
            preferVideoMode = sp.getBoolean(KEY_VIDEO_MODE, false),
            themePreset = sp.getString(KEY_THEME_PRESET, "obsidian")?.takeIf { it.isNotBlank() } ?: "obsidian",
            videoQualityMaxHeight = sp.getInt(KEY_VIDEO_QUALITY, 720).coerceIn(360, 1080),
            playbackSpeed = sp.getFloat(KEY_PLAYBACK_SPEED, 1.0f).coerceIn(0.5f, 2.0f),
            autoMixMode = sp.getString(KEY_AUTOMIX_MODE, "auto_mix")?.takeIf { it.isNotBlank() } ?: "auto_mix",
            crossfadeSeconds = sp.getInt(KEY_CROSSFADE_SEC, 6).coerceIn(2, 12),
            autoMixBassSwapPct = sp.getInt(KEY_AUTOMIX_BASS_PCT, 75).coerceIn(0, 100),
            autoMixMaxTempoPct = sp.getInt(KEY_AUTOMIX_TEMPO_PCT, 7).coerceIn(0, 10),
            autoMixTrimSilence = sp.getBoolean(KEY_AUTOMIX_TRIM, true),
            autoMixSkipAlbums = sp.getBoolean(KEY_AUTOMIX_SKIP_ALBUMS, true),
            autoMixShowIndicator = sp.getBoolean(KEY_AUTOMIX_INDICATOR, true),
            autoMixEchoOut = sp.getBoolean(KEY_AUTOMIX_ECHO, true),
            autoMixUseOnnx = sp.getBoolean(KEY_AUTOMIX_USE_ONNX, true),
            autoMixOnnxWifiOnly = sp.getBoolean(KEY_AUTOMIX_ONNX_WIFI_ONLY, true),
            keepScreenOnVideo = sp.getBoolean(KEY_KEEP_SCREEN_ON_VIDEO, true),
            downloadStorageMode = sp.getString(KEY_DOWNLOAD_STORAGE_MODE, "in_app")?.takeIf { it.isNotBlank() } ?: "in_app",
            autoDownloadEnabled = sp.getBoolean(KEY_AUTO_DOWNLOAD_ENABLED, false),
            autoDownloadWifiOnly = sp.getBoolean(KEY_AUTO_DOWNLOAD_WIFI_ONLY, true),
            autoDownloadLiked = sp.getBoolean(KEY_AUTO_DOWNLOAD_LIKED, true),
            autoDownloadPlayed = sp.getBoolean(KEY_AUTO_DOWNLOAD_PLAYED, false),
            autoDownloadChargingOnly = sp.getBoolean(KEY_AUTO_DOWNLOAD_CHARGING, false),
            autoDownloadMaxCount = sp.getInt(KEY_AUTO_DOWNLOAD_MAX_COUNT, 50).coerceAtLeast(0),
        )
    }

    fun saveRecentSearches(queries: List<String>) {
        val sp = prefs ?: return
        runCatching {
            sp.edit().putString(KEY_RECENT_SEARCHES, json.encodeToString(queries.take(MAX_RECENT_SEARCHES))).apply()
        }
    }

    fun loadRecentSearches(): List<String> {
        val raw = prefs?.getString(KEY_RECENT_SEARCHES, null) ?: return emptyList()
        return runCatching { json.decodeFromString<List<String>>(raw) }.getOrDefault(emptyList())
    }

    fun saveUnavailableVideoIds(ids: Set<String>) {
        val sp = prefs ?: return
        runCatching {
            sp.edit().putString(KEY_UNAVAILABLE_VIDEOS, json.encodeToString(ids.toList().takeLast(MAX_UNAVAILABLE_VIDEOS))).apply()
        }
    }

    fun loadUnavailableVideoIds(): Set<String> {
        val raw = prefs?.getString(KEY_UNAVAILABLE_VIDEOS, null) ?: return emptySet()
        return runCatching { json.decodeFromString<List<String>>(raw).toSet() }.getOrDefault(emptySet())
    }

    fun savePinnedSpeedDialItems(items: List<MusicShelfItem>) {
        val sp = prefs ?: return
        runCatching {
            sp.edit().putString(
                KEY_PINNED_SPEED_DIAL_ITEMS,
                json.encodeToString(items.distinctBy { it.id }.take(MAX_PINNED_SPEED_DIAL)),
            ).apply()
        }
    }

    fun loadPinnedSpeedDialItems(): List<MusicShelfItem> {
        val sp = prefs ?: return emptyList()
        sp.getString(KEY_PINNED_SPEED_DIAL_ITEMS, null)?.let { raw ->
            runCatching { return json.decodeFromString<List<MusicShelfItem>>(raw) }
        }
        // Migrate any v1 song-only pins seamlessly so existing user pins stay intact.
        val legacy = loadPinnedSpeedDial()
        return legacy.map { song ->
            MusicShelfItem(
                id = song.id,
                title = song.title,
                subtitle = song.artist,
                artworkUrl = song.artworkUrl,
                kind = ShelfItemKind.SONG,
                isVideo = song.isVideo,
                artistBrowseId = song.artistBrowseId,
            )
        }
    }

    fun savePinnedSpeedDial(items: List<SongItem>) {
        val sp = prefs ?: return
        runCatching {
            sp.edit().putString(KEY_PINNED_SPEED_DIAL, json.encodeToString(items.distinctBy { it.id }.take(MAX_PINNED_SPEED_DIAL))).apply()
        }
    }

    fun loadPinnedSpeedDial(): List<SongItem> {
        val raw = prefs?.getString(KEY_PINNED_SPEED_DIAL, null) ?: return emptyList()
        return runCatching { json.decodeFromString<List<SongItem>>(raw) }.getOrDefault(emptyList())
    }

    fun getLyricsOffsetMs(videoId: String): Long {
        if (videoId.isBlank()) return 0L
        return loadLyricsOffsetsMap()[videoId]?.coerceIn(-5_000L, 5_000L) ?: 0L
    }

    fun setLyricsOffsetMs(videoId: String, offsetMs: Long) {
        if (videoId.isBlank()) return
        val sp = prefs ?: return
        val map = LinkedHashMap<String, Long>(loadLyricsOffsetsMap())
        val clamped = offsetMs.coerceIn(-5_000L, 5_000L)
        if (clamped == 0L) {
            map.remove(videoId)
        } else {
            map.remove(videoId)
            map[videoId] = clamped
            while (map.size > MAX_LYRICS_OFFSETS) {
                val oldest = map.keys.firstOrNull() ?: break
                map.remove(oldest)
            }
        }
        runCatching {
            sp.edit().putString(KEY_LYRICS_OFFSETS, json.encodeToString(map)).apply()
        }
    }

    private fun loadLyricsOffsetsMap(): Map<String, Long> {
        val raw = prefs?.getString(KEY_LYRICS_OFFSETS, null) ?: return emptyMap()
        return runCatching { json.decodeFromString<Map<String, Long>>(raw) }.getOrDefault(emptyMap())
    }
}
