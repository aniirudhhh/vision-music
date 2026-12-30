package com.visionmusic.app.player

import android.content.ComponentName
import android.content.Context
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.visionmusic.app.data.SongItem
import kotlinx.coroutines.CoroutineScope

enum class MusicRepeatMode { OFF, ALL, ONE }

/**
 * Thin UI facade over the process-scoped [MusicPlayerEngine].
 * Disposing this class when the Activity leaves composition NEVER stops playback,
 * NEVER cancels stream resolution, and NEVER detaches background track auto-advance.
 */
class MusicPlayerHost(
    private val context: Context,
    @Suppress("UNUSED_PARAMETER") scope: CoroutineScope,
) {
    private var controller: MediaController? = null

    init {
        MusicPlayerEngine.getOrCreatePlayer(context)
        connectSessionController()
    }

    private fun connectSessionController() {
        val token = SessionToken(context, ComponentName(context, MusicPlaybackService::class.java))
        val future = MediaController.Builder(context, token).buildAsync()
        future.addListener({
            runCatching { controller = future.get() }
        }, context.mainExecutor)
    }

    val currentSong: SongItem? get() = MusicPlayerEngine.currentSong
    val queue: List<SongItem> get() = MusicPlayerEngine.queue
    val currentIndex: Int get() = MusicPlayerEngine.currentIndex
    val isPlaying: Boolean get() = MusicPlayerEngine.isPlaying
    val isLoading: Boolean get() = MusicPlayerEngine.isLoading
    val errorMsg: String? get() = MusicPlayerEngine.errorMsg
    val positionMs: Long get() = MusicPlayerEngine.positionMs
    val durationMs: Long get() = MusicPlayerEngine.durationMs
    val shuffleEnabled: Boolean get() = MusicPlayerEngine.shuffleEnabled
    val repeatMode: MusicRepeatMode get() = MusicPlayerEngine.repeatMode
    val audioQualityLabel: String get() = MusicPlayerEngine.audioQualityLabel
    val likedIds: Set<String> get() = MusicPlayerEngine.likedIds
    val likedSongs: List<SongItem> get() = MusicPlayerEngine.likedSongs
    val recentHistory: List<SongItem> get() = MusicPlayerEngine.recentHistory

    var autoplayRadio: Boolean
        get() = MusicPlayerEngine.autoplayRadio
        set(value) { MusicPlayerEngine.autoplayRadio = value }

    var preferJioSaavn: Boolean
        get() = MusicPlayerEngine.preferJioSaavn
        set(value) { MusicPlayerEngine.preferJioSaavn = value }

    var syncHistoryToYouTube: Boolean
        get() = MusicPlayerEngine.syncHistoryToYouTube
        set(value) { MusicPlayerEngine.syncHistoryToYouTube = value }

    var preferHighQualityOpus: Boolean
        get() = MusicPlayerEngine.preferHighQualityOpus
        set(value) { MusicPlayerEngine.preferHighQualityOpus = value }

    var resumeLastSession: Boolean
        get() = MusicPlayerEngine.resumeLastSession
        set(value) { MusicPlayerEngine.resumeLastSession = value }

    var skipSilence: Boolean
        get() = MusicPlayerEngine.skipSilence
        set(value) { MusicPlayerEngine.skipSilence = value }

    var contentRegion: String
        get() = MusicPlayerEngine.contentRegion
        set(value) { MusicPlayerEngine.contentRegion = value }

    var autoScrollLyrics: Boolean
        get() = MusicPlayerEngine.autoScrollLyrics
        set(value) { MusicPlayerEngine.autoScrollLyrics = value }

    var tapLyricsToSeek: Boolean
        get() = MusicPlayerEngine.tapLyricsToSeek
        set(value) { MusicPlayerEngine.tapLyricsToSeek = value }

    var fallbackYouTubeLyrics: Boolean
        get() = MusicPlayerEngine.fallbackYouTubeLyrics
        set(value) { MusicPlayerEngine.fallbackYouTubeLyrics = value }

    var showQualityLabel: Boolean
        get() = MusicPlayerEngine.showQualityLabel
        set(value) { MusicPlayerEngine.showQualityLabel = value }

    var showTotalDuration: Boolean
        get() = MusicPlayerEngine.showTotalDuration
        set(value) { MusicPlayerEngine.showTotalDuration = value }

    var showHomeGlow: Boolean
        get() = MusicPlayerEngine.showHomeGlow
        set(value) { MusicPlayerEngine.showHomeGlow = value }

    var showMiniPlayerVisualizer: Boolean
        get() = MusicPlayerEngine.showMiniPlayerVisualizer
        set(value) { MusicPlayerEngine.showMiniPlayerVisualizer = value }

    var miniPlayerVisualizerStyle: String
        get() = MusicPlayerEngine.miniPlayerVisualizerStyle
        set(value) { MusicPlayerEngine.miniPlayerVisualizerStyle = value }

    var hapticsEnabled: Boolean
        get() = MusicPlayerEngine.hapticsEnabled
        set(value) { MusicPlayerEngine.hapticsEnabled = value }

    var preferVideoMode: Boolean
        get() = MusicPlayerEngine.preferVideoMode
        set(value) { MusicPlayerEngine.preferVideoMode = value }

    var themePreset: String
        get() = MusicPlayerEngine.themePreset
        set(value) { MusicPlayerEngine.themePreset = value }

    var videoQualityMaxHeight: Int
        get() = MusicPlayerEngine.videoQualityMaxHeight
        set(value) { MusicPlayerEngine.videoQualityMaxHeight = value }

    var playbackSpeed: Float
        get() = MusicPlayerEngine.playbackSpeed
        set(value) { MusicPlayerEngine.playbackSpeed = value }

    var autoMixMode: com.visionmusic.app.player.automix.AutoMixMode
        get() = MusicPlayerEngine.autoMixMode
        set(value) { MusicPlayerEngine.autoMixMode = value }

    var crossfadeSeconds: Int
        get() = MusicPlayerEngine.crossfadeSeconds
        set(value) { MusicPlayerEngine.crossfadeSeconds = value }

    var autoMixBassSwapPct: Int
        get() = MusicPlayerEngine.autoMixBassSwapPct
        set(value) { MusicPlayerEngine.autoMixBassSwapPct = value }

    var autoMixMaxTempoPct: Int
        get() = MusicPlayerEngine.autoMixMaxTempoPct
        set(value) { MusicPlayerEngine.autoMixMaxTempoPct = value }

    var autoMixTrimSilence: Boolean
        get() = MusicPlayerEngine.autoMixTrimSilence
        set(value) { MusicPlayerEngine.autoMixTrimSilence = value }

    var autoMixSkipAlbums: Boolean
        get() = MusicPlayerEngine.autoMixSkipAlbums
        set(value) { MusicPlayerEngine.autoMixSkipAlbums = value }

    var autoMixShowIndicator: Boolean
        get() = MusicPlayerEngine.autoMixShowIndicator
        set(value) { MusicPlayerEngine.autoMixShowIndicator = value }

    var autoMixEchoOut: Boolean
        get() = MusicPlayerEngine.autoMixEchoOut
        set(value) { MusicPlayerEngine.autoMixEchoOut = value }

    var autoMixUseOnnx: Boolean
        get() = MusicPlayerEngine.autoMixUseOnnx
        set(value) { MusicPlayerEngine.autoMixUseOnnx = value }

    var autoMixOnnxWifiOnly: Boolean
        get() = MusicPlayerEngine.autoMixOnnxWifiOnly
        set(value) { MusicPlayerEngine.autoMixOnnxWifiOnly = value }

    var keepScreenOnVideo: Boolean
        get() = MusicPlayerEngine.keepScreenOnVideo
        set(value) { MusicPlayerEngine.keepScreenOnVideo = value }

    var downloadStorageMode: String
        get() = MusicPlayerEngine.downloadStorageMode
        set(value) { MusicPlayerEngine.downloadStorageMode = value }

    var autoDownloadEnabled: Boolean
        get() = MusicPlayerEngine.autoDownloadEnabled
        set(value) { MusicPlayerEngine.autoDownloadEnabled = value }

    var autoDownloadWifiOnly: Boolean
        get() = MusicPlayerEngine.autoDownloadWifiOnly
        set(value) { MusicPlayerEngine.autoDownloadWifiOnly = value }

    var autoDownloadLiked: Boolean
        get() = MusicPlayerEngine.autoDownloadLiked
        set(value) { MusicPlayerEngine.autoDownloadLiked = value }

    var autoDownloadPlayed: Boolean
        get() = MusicPlayerEngine.autoDownloadPlayed
        set(value) { MusicPlayerEngine.autoDownloadPlayed = value }

    var autoDownloadChargingOnly: Boolean
        get() = MusicPlayerEngine.autoDownloadChargingOnly
        set(value) { MusicPlayerEngine.autoDownloadChargingOnly = value }

    var autoDownloadMaxCount: Int
        get() = MusicPlayerEngine.autoDownloadMaxCount
        set(value) { MusicPlayerEngine.autoDownloadMaxCount = value }

    fun resetAutoMixDefaults() = MusicPlayerEngine.resetAutoMixDefaults()

    val isMixing: Boolean get() = MusicPlayerEngine.isMixing
    val mixStatusLabel: String get() = MusicPlayerEngine.mixStatusLabel
    val mixIsNeuralAligned: Boolean get() = MusicPlayerEngine.mixIsNeuralAligned

    fun setRemoteLikedIds(ids: Set<String>) = MusicPlayerEngine.updateRemoteLikedIds(ids)

    fun setOnRemoteLikeChanged(cb: ((videoId: String, song: SongItem?, liked: Boolean) -> Unit)?) {
        MusicPlayerEngine.onRemoteLikeChanged = cb
    }

    val sleepTimerActive: Boolean
        get() = MusicPlayerEngine.sleepAtEndOfTrack || MusicPlayerEngine.sleepTimerEndMs > System.currentTimeMillis()

    fun sleepTimerSummary(): String = MusicPlayerEngine.sleepTimerSummary()
    fun setSleepTimerMinutes(minutes: Int) = MusicPlayerEngine.setSleepTimerMinutes(minutes)
    fun setSleepTimerEndOfTrack() = MusicPlayerEngine.setSleepTimerEndOfTrack()
    fun cancelSleepTimer() = MusicPlayerEngine.cancelSleepTimer()

    val canSkipPrevious: Boolean get() = MusicPlayerEngine.canSkipPrevious
    val canSkipNext: Boolean get() = MusicPlayerEngine.canSkipNext

    fun playSong(song: SongItem, contextQueue: List<SongItem> = emptyList(), isAlbum: Boolean = false) =
        MusicPlayerEngine.playSong(context, song, contextQueue, isAlbum = isAlbum)

    fun playRadio(song: SongItem) = MusicPlayerEngine.playRadio(context, song)
    fun playNext(song: SongItem) = MusicPlayerEngine.playNext(context, song)
    fun addToQueue(song: SongItem) = MusicPlayerEngine.addToQueue(context, song)
    fun playAtIndex(index: Int) = MusicPlayerEngine.playAtIndex(index)
    fun removeFromQueue(index: Int) = MusicPlayerEngine.removeFromQueue(index)
    fun moveQueueItem(fromIndex: Int, toIndex: Int) = MusicPlayerEngine.moveQueueItem(fromIndex, toIndex)
    fun togglePlayback() = MusicPlayerEngine.togglePlayback()
    fun skipNext() = MusicPlayerEngine.skipNext()
    fun skipPrevious() = MusicPlayerEngine.skipPrevious()
    fun seekTo(ms: Long) = MusicPlayerEngine.seekTo(ms)
    fun toggleShuffle() = MusicPlayerEngine.toggleShuffle()
    fun cycleRepeat() = MusicPlayerEngine.cycleRepeat()
    fun toggleLike(songId: String, song: SongItem? = null) = MusicPlayerEngine.toggleLike(songId, song)
    fun clearHistory() = MusicPlayerEngine.clearHistory()
    fun clearQueue() = MusicPlayerEngine.clearQueue()
    fun isLiked(songId: String): Boolean = MusicPlayerEngine.isLiked(songId)
    fun refreshProgress() = MusicPlayerEngine.refreshProgress()

    fun dispose() {
        controller?.release()
        controller = null
    }
}
