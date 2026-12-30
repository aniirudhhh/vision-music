package com.visionmusic.app.player

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes as SysAudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.annotation.OptIn
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.net.toUri
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.visionmusic.app.MainActivity
import com.visionmusic.app.R
import com.visionmusic.app.data.AudioStreamExtractor
import com.visionmusic.app.data.MusicLibraryStore
import com.visionmusic.app.data.PlaybackPrefs
import com.visionmusic.app.data.PlaybackSessionStore
import com.visionmusic.app.data.ResolvedAudioStream
import com.visionmusic.app.data.SongItem
import com.visionmusic.app.data.YouTubeMusicClient
import com.visionmusic.app.player.automix.AutoMixAudioProcessor
import com.visionmusic.app.player.automix.AutoMixMode
import com.visionmusic.app.player.automix.AutoMixPlanner
import com.visionmusic.app.player.automix.MixPlan
import com.visionmusic.app.player.automix.MixStyle
import com.visionmusic.app.player.automix.TrackMixAnalyzer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.UUID
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Process-scoped playback engine that survives Activity recreation, backgrounding,
 * and screen-off Doze. Owns ExoPlayer, the real playback queue, stream resolution,
 * next-track prefetch, WakeLock handoffs, and automatic track advancement.
 */
object MusicPlayerEngine {
    private const val TAG = "VisionMusicEngine"
    private const val TRANSITION_WAKELOCK_MS = 20_000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    @Volatile
    private var appContext: Context? = null

    @Volatile
    var player: ExoPlayer? = null
        private set

    // Dual-deck AutoMix players & click-free bass-swap DSP processors
    private var deckA: ExoPlayer? = null
    private var deckB: ExoPlayer? = null
    private var dspA: AutoMixAudioProcessor? = null
    private var dspB: AutoMixAudioProcessor? = null
    private var activeDeckIndex: Int = 0
    internal var onActiveDeckSwapped: ((ExoPlayer) -> Unit)? = null

    private fun activeDsp(): AutoMixAudioProcessor? = if (activeDeckIndex == 0) dspA else dspB
    private fun standbyDeck(): ExoPlayer? = if (activeDeckIndex == 0) deckB else deckA
    private fun standbyDsp(): AutoMixAudioProcessor? = if (activeDeckIndex == 0) dspB else dspA

    private var playJob: Job? = null
    private var radioJob: Job? = null
    private var prefetchJob: Job? = null
    private var mixMonitorJob: Job? = null
    private var mixTransitionJob: Job? = null
    private var historyReportJob: Job? = null
    private var sleepTimerJob: Job? = null
    private var activeTracking: YouTubeMusicClient.PlaybackTracking? = null
    private var activeCpn: String = ""
    private var consecutiveFailures = 0
    private var retriedCurrentSong = false
    private var needsStreamResolve = false
    private var restoredFromSession = false
    private var lastSavedAtMs = 0L

    private var currentStreamUrl: String = ""
    private var prefetchedNextSongId: String? = null
    private var prefetchedNextStream: ResolvedAudioStream? = null
    private var stagedSongId: String? = null
    private var activeMixTargetSongId: String? = null
    private var suppressAutoMixAfterSeek: Boolean = false
    private var isAlbumContext: Boolean = false

    private var audioManager: AudioManager? = null
    private var audioFocusRequest: AudioFocusRequest? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private var hasAudioFocus: Boolean = false
    private var resumeOnFocusGain: Boolean = false
    private val focusChangeListener = AudioManager.OnAudioFocusChangeListener { focus ->
        when (focus) {
            AudioManager.AUDIOFOCUS_LOSS -> {
                hasAudioFocus = false
                resumeOnFocusGain = false
                if (isMixing) cancelActiveMix()
                player?.pause()
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                val active = player
                val wasPlaying = active != null && (
                    active.isPlaying ||
                        (active.playWhenReady && active.playbackState != Player.STATE_ENDED && active.playbackState != Player.STATE_IDLE)
                    )
                // Preserve prior intent across back-to-back transient interruptions (e.g. call + alert)
                resumeOnFocusGain = wasPlaying || resumeOnFocusGain
                hasAudioFocus = false
                if (isMixing) cancelActiveMix()
                active?.pause()
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                if (!isMixing) player?.volume = 0.35f
            }
            AudioManager.AUDIOFOCUS_GAIN -> {
                hasAudioFocus = true
                if (!isMixing) player?.volume = 1f
                if (resumeOnFocusGain) {
                    resumeOnFocusGain = false
                    appContext?.let(::ensureServiceStarted)
                    player?.play()
                }
            }
        }
    }

    internal fun requestAudioFocus(): Boolean {
        val ctx = appContext ?: return true
        val am = audioManager ?: (ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager).also { audioManager = it }
        if (hasAudioFocus) {
            resumeOnFocusGain = false
            return true
        }
        val req = audioFocusRequest ?: AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(
                SysAudioAttributes.Builder()
                    .setUsage(SysAudioAttributes.USAGE_MEDIA)
                    .setContentType(SysAudioAttributes.CONTENT_TYPE_MUSIC)
                    .build(),
            )
            .setAcceptsDelayedFocusGain(true)
            .setOnAudioFocusChangeListener(focusChangeListener, mainHandler)
            .build()
            .also { audioFocusRequest = it }
        val result = am.requestAudioFocus(req)
        when (result) {
            AudioManager.AUDIOFOCUS_REQUEST_GRANTED -> {
                hasAudioFocus = true
                resumeOnFocusGain = false
                return true
            }
            AudioManager.AUDIOFOCUS_REQUEST_DELAYED -> {
                hasAudioFocus = false
                resumeOnFocusGain = true
                return false
            }
            else -> {
                hasAudioFocus = false
                resumeOnFocusGain = false
                return false
            }
        }
    }

    internal fun abandonAudioFocus() {
        resumeOnFocusGain = false
        val req = audioFocusRequest ?: return
        runCatching { audioManager?.abandonAudioFocusRequest(req) }
        hasAudioFocus = false
    }

    var isMixing by mutableStateOf(false)
        private set
    var mixStatusLabel by mutableStateOf("")
        private set
    var mixIsNeuralAligned by mutableStateOf(false)
        private set

    var sleepTimerEndMs by mutableLongStateOf(0L)
        private set
    var sleepAtEndOfTrack by mutableStateOf(false)
        private set

    var currentSong by mutableStateOf<SongItem?>(null)
        private set
    var queue by mutableStateOf<List<SongItem>>(emptyList())
        private set
    var currentIndex by mutableIntStateOf(-1)
        private set
    var isPlaying by mutableStateOf(false)
        private set
    var isLoading by mutableStateOf(false)
        private set
    var errorMsg by mutableStateOf<String?>(null)
        private set
    var positionMs by mutableLongStateOf(0L)
        private set
    var durationMs by mutableLongStateOf(0L)
        private set
    var shuffleEnabled by mutableStateOf(false)
        private set
    var repeatMode by mutableStateOf(MusicRepeatMode.OFF)
        private set
    var audioQualityLabel by mutableStateOf("")
        private set
    var likedIds by mutableStateOf<Set<String>>(emptySet())
        private set
    var remoteLikedIds by mutableStateOf<Set<String>>(emptySet())
        private set
    var likedSongs by mutableStateOf<List<SongItem>>(emptyList())
        private set
    var onRemoteLikeChanged: ((videoId: String, song: SongItem?, liked: Boolean) -> Unit)? = null
    var recentHistory by mutableStateOf<List<SongItem>>(emptyList())
        private set
    private var autoplayRadioState by mutableStateOf(true)
    var autoplayRadio: Boolean
        get() = autoplayRadioState
        set(value) {
            autoplayRadioState = value
            persistPrefs()
        }

    private var preferJioSaavnState by mutableStateOf(true)
    var preferJioSaavn: Boolean
        get() = preferJioSaavnState
        set(value) {
            preferJioSaavnState = value
            persistPrefs()
        }

    private var syncHistoryToYouTubeState by mutableStateOf(true)
    var syncHistoryToYouTube: Boolean
        get() = syncHistoryToYouTubeState
        set(value) {
            syncHistoryToYouTubeState = value
            persistPrefs()
        }

    private var preferHighQualityOpusState by mutableStateOf(true)
    var preferHighQualityOpus: Boolean
        get() = preferHighQualityOpusState
        set(value) {
            preferHighQualityOpusState = value
            persistPrefs()
        }

    private var resumeLastSessionState by mutableStateOf(true)
    var resumeLastSession: Boolean
        get() = resumeLastSessionState
        set(value) {
            resumeLastSessionState = value
            persistPrefs()
        }

    private var skipSilenceState by mutableStateOf(false)
    var skipSilence: Boolean
        get() = skipSilenceState
        set(value) {
            skipSilenceState = value
            player?.skipSilenceEnabled = value
            persistPrefs()
        }

    private var contentRegionState by mutableStateOf("IN")
    var contentRegion: String
        get() = contentRegionState
        set(value) {
            val normalized = value.trim().uppercase().ifBlank { "IN" }
            contentRegionState = normalized
            YouTubeMusicClient.onRegionChanged(normalized)
            persistPrefs()
        }

    private var autoScrollLyricsState by mutableStateOf(true)
    var autoScrollLyrics: Boolean
        get() = autoScrollLyricsState
        set(value) {
            autoScrollLyricsState = value
            persistPrefs()
        }

    private var tapLyricsToSeekState by mutableStateOf(true)
    var tapLyricsToSeek: Boolean
        get() = tapLyricsToSeekState
        set(value) {
            tapLyricsToSeekState = value
            persistPrefs()
        }

    private var fallbackYouTubeLyricsState by mutableStateOf(true)
    var fallbackYouTubeLyrics: Boolean
        get() = fallbackYouTubeLyricsState
        set(value) {
            fallbackYouTubeLyricsState = value
            persistPrefs()
        }

    private var showQualityLabelState by mutableStateOf(true)
    var showQualityLabel: Boolean
        get() = showQualityLabelState
        set(value) {
            showQualityLabelState = value
            persistPrefs()
        }

    private var showTotalDurationState by mutableStateOf(false)
    var showTotalDuration: Boolean
        get() = showTotalDurationState
        set(value) {
            showTotalDurationState = value
            persistPrefs()
        }

    private var showHomeGlowState by mutableStateOf(true)
    var showHomeGlow: Boolean
        get() = showHomeGlowState
        set(value) {
            showHomeGlowState = value
            persistPrefs()
        }

    private var showMiniPlayerVisualizerState by mutableStateOf(true)
    var showMiniPlayerVisualizer: Boolean
        get() = showMiniPlayerVisualizerState
        set(value) {
            showMiniPlayerVisualizerState = value
            com.visionmusic.app.player.automix.AudioVisualizerTap.setEnabled(value)
            persistPrefs()
        }

    private var miniPlayerVisualizerStyleState by mutableStateOf("bars")
    var miniPlayerVisualizerStyle: String
        get() = miniPlayerVisualizerStyleState
        set(value) {
            miniPlayerVisualizerStyleState = com.visionmusic.app.player.automix.MiniPlayerVisualizerStyle.fromId(value).id
            persistPrefs()
        }

    private var hapticsEnabledState by mutableStateOf(true)
    var hapticsEnabled: Boolean
        get() = hapticsEnabledState
        set(value) {
            hapticsEnabledState = value
            persistPrefs()
        }

    private var preferVideoModeState by mutableStateOf(false)
    var preferVideoMode: Boolean
        get() = preferVideoModeState
        set(value) {
            preferVideoModeState = value
            persistPrefs()
        }

    private var themePresetState by mutableStateOf("obsidian")
    var themePreset: String
        get() = themePresetState
        set(value) {
            themePresetState = value
            persistPrefs()
        }

    private var videoQualityMaxHeightState by mutableIntStateOf(720)
    var videoQualityMaxHeight: Int
        get() = videoQualityMaxHeightState
        set(value) {
            videoQualityMaxHeightState = value.coerceIn(360, 1080)
            persistPrefs()
        }

    private var playbackSpeedState by mutableStateOf(1.0f)
    var playbackSpeed: Float
        get() = playbackSpeedState
        set(value) {
            val clamped = value.coerceIn(0.5f, 2.0f)
            playbackSpeedState = clamped
            player?.setPlaybackSpeed(clamped)
            persistPrefs()
        }

    private var autoMixModeState by mutableStateOf(AutoMixMode.AUTO_MIX)
    var autoMixMode: AutoMixMode
        get() = autoMixModeState
        set(value) {
            autoMixModeState = value
            if (value == AutoMixMode.OFF) {
                cancelActiveMix()
                mixMonitorJob?.cancel()
            } else {
                startMixMonitorIfNeeded()
            }
            persistPrefs()
        }

    private var crossfadeSecondsState by mutableIntStateOf(6)
    var crossfadeSeconds: Int
        get() = crossfadeSecondsState
        set(value) {
            crossfadeSecondsState = value.coerceIn(2, 12)
            persistPrefs()
        }

    private var autoMixBassSwapPctState by mutableIntStateOf(75)
    var autoMixBassSwapPct: Int
        get() = autoMixBassSwapPctState
        set(value) {
            autoMixBassSwapPctState = value.coerceIn(0, 100)
            persistPrefs()
        }

    private var autoMixMaxTempoPctState by mutableIntStateOf(7)
    var autoMixMaxTempoPct: Int
        get() = autoMixMaxTempoPctState
        set(value) {
            autoMixMaxTempoPctState = value.coerceIn(0, 10)
            persistPrefs()
        }

    private var autoMixTrimSilenceState by mutableStateOf(true)
    var autoMixTrimSilence: Boolean
        get() = autoMixTrimSilenceState
        set(value) {
            autoMixTrimSilenceState = value
            persistPrefs()
        }

    private var autoMixSkipAlbumsState by mutableStateOf(true)
    var autoMixSkipAlbums: Boolean
        get() = autoMixSkipAlbumsState
        set(value) {
            autoMixSkipAlbumsState = value
            persistPrefs()
        }

    private var autoMixShowIndicatorState by mutableStateOf(true)
    var autoMixShowIndicator: Boolean
        get() = autoMixShowIndicatorState
        set(value) {
            autoMixShowIndicatorState = value
            persistPrefs()
        }

    private var autoMixEchoOutState by mutableStateOf(true)
    var autoMixEchoOut: Boolean
        get() = autoMixEchoOutState
        set(value) {
            autoMixEchoOutState = value
            persistPrefs()
        }

    private var autoMixUseOnnxState by mutableStateOf(true)
    var autoMixUseOnnx: Boolean
        get() = autoMixUseOnnxState
        set(value) {
            autoMixUseOnnxState = value
            TrackMixAnalyzer.useOnnxModels = value
            TrackMixAnalyzer.clearCache()
            persistPrefs()
        }

    private var autoMixOnnxWifiOnlyState by mutableStateOf(true)
    var autoMixOnnxWifiOnly: Boolean
        get() = autoMixOnnxWifiOnlyState
        set(value) {
            autoMixOnnxWifiOnlyState = value
            persistPrefs()
        }

    private var keepScreenOnVideoState by mutableStateOf(true)
    var keepScreenOnVideo: Boolean
        get() = keepScreenOnVideoState
        set(value) {
            keepScreenOnVideoState = value
            persistPrefs()
        }

    private var downloadStorageModeState by mutableStateOf("in_app")
    var downloadStorageMode: String
        get() = downloadStorageModeState
        set(value) {
            downloadStorageModeState = value
            persistPrefs()
        }

    private var autoDownloadEnabledState by mutableStateOf(false)
    var autoDownloadEnabled: Boolean
        get() = autoDownloadEnabledState
        set(value) {
            autoDownloadEnabledState = value
            persistPrefs()
            appContext?.let { com.visionmusic.app.data.SmartDownloadScheduler.syncSchedule(it) }
            if (value) appContext?.let { com.visionmusic.app.data.SmartDownloadScheduler.enqueueDeferredSync(it) }
        }

    private var autoDownloadWifiOnlyState by mutableStateOf(true)
    var autoDownloadWifiOnly: Boolean
        get() = autoDownloadWifiOnlyState
        set(value) {
            autoDownloadWifiOnlyState = value
            persistPrefs()
            appContext?.let { com.visionmusic.app.data.SmartDownloadScheduler.syncSchedule(it) }
        }

    private var autoDownloadLikedState by mutableStateOf(true)
    var autoDownloadLiked: Boolean
        get() = autoDownloadLikedState
        set(value) {
            autoDownloadLikedState = value
            persistPrefs()
            if (value && autoDownloadEnabledState) {
                appContext?.let { com.visionmusic.app.data.SmartDownloadScheduler.enqueueDeferredSync(it) }
            }
        }

    private var autoDownloadPlayedState by mutableStateOf(false)
    var autoDownloadPlayed: Boolean
        get() = autoDownloadPlayedState
        set(value) {
            autoDownloadPlayedState = value
            persistPrefs()
            if (value && autoDownloadEnabledState) {
                appContext?.let { com.visionmusic.app.data.SmartDownloadScheduler.enqueueDeferredSync(it) }
            }
        }

    private var autoDownloadChargingOnlyState by mutableStateOf(false)
    var autoDownloadChargingOnly: Boolean
        get() = autoDownloadChargingOnlyState
        set(value) {
            autoDownloadChargingOnlyState = value
            persistPrefs()
            appContext?.let { com.visionmusic.app.data.SmartDownloadScheduler.syncSchedule(it) }
        }

    private var autoDownloadMaxCountState by mutableStateOf(50)
    var autoDownloadMaxCount: Int
        get() = autoDownloadMaxCountState
        set(value) {
            autoDownloadMaxCountState = value.coerceAtLeast(0)
            persistPrefs()
        }

    fun resetAutoMixDefaults() {
        autoMixModeState = AutoMixMode.AUTO_MIX
        crossfadeSecondsState = 6
        autoMixBassSwapPctState = 75
        autoMixMaxTempoPctState = 7
        autoMixTrimSilenceState = true
        autoMixSkipAlbumsState = true
        autoMixShowIndicatorState = true
        autoMixEchoOutState = true
        autoMixUseOnnxState = true
        autoMixOnnxWifiOnlyState = true
        TrackMixAnalyzer.useOnnxModels = true
        TrackMixAnalyzer.clearCache()
        startMixMonitorIfNeeded()
        persistPrefs()
    }

    private fun persistPrefs() {
        MusicLibraryStore.savePrefs(
            PlaybackPrefs(
                autoplayRadio = autoplayRadioState,
                preferJioSaavn = preferJioSaavnState,
                syncHistoryToYouTube = syncHistoryToYouTubeState,
                preferHighQualityOpus = preferHighQualityOpusState,
                resumeLastSession = resumeLastSessionState,
                skipSilence = skipSilenceState,
                contentRegion = contentRegionState,
                autoScrollLyrics = autoScrollLyricsState,
                tapLyricsToSeek = tapLyricsToSeekState,
                fallbackYouTubeLyrics = fallbackYouTubeLyricsState,
                showQualityLabel = showQualityLabelState,
                showTotalDuration = showTotalDurationState,
                showHomeGlow = showHomeGlowState,
                showMiniPlayerVisualizer = showMiniPlayerVisualizerState,
                miniPlayerVisualizerStyle = miniPlayerVisualizerStyleState,
                hapticsEnabled = hapticsEnabledState,
                preferVideoMode = preferVideoModeState,
                themePreset = themePresetState,
                videoQualityMaxHeight = videoQualityMaxHeightState,
                playbackSpeed = playbackSpeedState,
                autoMixMode = autoMixModeState.id,
                crossfadeSeconds = crossfadeSecondsState,
                autoMixBassSwapPct = autoMixBassSwapPctState,
                autoMixMaxTempoPct = autoMixMaxTempoPctState,
                autoMixTrimSilence = autoMixTrimSilenceState,
                autoMixSkipAlbums = autoMixSkipAlbumsState,
                autoMixShowIndicator = autoMixShowIndicatorState,
                autoMixEchoOut = autoMixEchoOutState,
                autoMixUseOnnx = autoMixUseOnnxState,
                autoMixOnnxWifiOnly = autoMixOnnxWifiOnlyState,
                keepScreenOnVideo = keepScreenOnVideoState,
                downloadStorageMode = downloadStorageModeState,
                autoDownloadEnabled = autoDownloadEnabledState,
                autoDownloadWifiOnly = autoDownloadWifiOnlyState,
                autoDownloadLiked = autoDownloadLikedState,
                autoDownloadPlayed = autoDownloadPlayedState,
                autoDownloadChargingOnly = autoDownloadChargingOnlyState,
                autoDownloadMaxCount = autoDownloadMaxCountState,
            ),
        )
    }

    fun setSleepTimerMinutes(minutes: Int) {
        sleepTimerJob?.cancel()
        sleepAtEndOfTrack = false
        if (minutes <= 0) {
            sleepTimerEndMs = 0L
            return
        }
        val durationMs = minutes * 60_000L
        sleepTimerEndMs = System.currentTimeMillis() + durationMs
        sleepTimerJob = scope.launch {
            delay((durationMs - 4_000L).coerceAtLeast(0L))
            // Smooth 4s sleep fade-out instead of hard-pausing mid-note
            val active = player
            if (active != null && active.isPlaying) {
                val fadeStart = System.currentTimeMillis()
                while (true) {
                    val t = ((System.currentTimeMillis() - fadeStart) / 4_000f).coerceIn(0f, 1f)
                    active.volume = cos(t * PI * 0.5).toFloat().coerceIn(0f, 1f)
                    if (t >= 1f || !active.isPlaying) break
                    delay(20L)
                }
                active.pause()
                active.volume = 1f
                abandonAudioFocus()
            } else {
                active?.pause()
                abandonAudioFocus()
            }
            sleepTimerEndMs = 0L
            persistSession()
        }
    }

    fun setSleepTimerEndOfTrack() {
        sleepTimerJob?.cancel()
        sleepTimerEndMs = 0L
        sleepAtEndOfTrack = true
    }

    fun cancelSleepTimer() {
        sleepTimerJob?.cancel()
        sleepTimerEndMs = 0L
        sleepAtEndOfTrack = false
    }

    fun sleepTimerSummary(): String {
        if (sleepAtEndOfTrack) return "End of track"
        val rem = sleepTimerEndMs - System.currentTimeMillis()
        if (rem <= 0L) return "Off"
        val mins = ((rem + 59_999L) / 60_000L).coerceAtLeast(1L)
        return "$mins min left"
    }

    val canSkipPrevious: Boolean
        get() = currentIndex > 0 || (player?.currentPosition ?: positionMs) > 3_000L || repeatMode == MusicRepeatMode.ALL

    val canSkipNext: Boolean
        get() = currentIndex + 1 < queue.size || (repeatMode == MusicRepeatMode.ALL && queue.size > 1) || (autoplayRadio && currentSong != null)

    private val listener = object : Player.Listener {
        override fun onIsPlayingChanged(playing: Boolean) {
            if (playing) {
                isPlaying = true
                startMixMonitorIfNeeded()
            } else {
                // If outgoing deck naturally reached STATE_ENDED mid-blend, DO NOT cancel AutoMix
                // or flip isPlaying=false — let incoming deck finish the seamless handoff!
                val endedMidMix = isMixing && player?.playbackState == Player.STATE_ENDED
                if (!endedMidMix) {
                    isPlaying = false
                    if (isMixing) cancelActiveMix()
                }
            }
            persistSession()
        }

        override fun onPlaybackStateChanged(state: Int) {
            when (state) {
                Player.STATE_READY -> {
                    isLoading = false
                    errorMsg = null
                    consecutiveFailures = 0
                    val dur = player?.duration ?: 0L
                    if (dur > 0L) durationMs = dur
                    prefetchNextTrack()
                    startMixMonitorIfNeeded()
                }
                Player.STATE_BUFFERING -> {
                    isLoading = true
                }
                Player.STATE_ENDED -> {
                    if (isMixing) {
                        Log.d("VisionAutoMix", "Outgoing deck ended mid-blend; finishing handoff to standby deck")
                        return
                    }
                    Log.d(TAG, "Track ended; advancing in engine (repeat=$repeatMode, idx=$currentIndex/${queue.size})")
                    if (sleepAtEndOfTrack) {
                        sleepAtEndOfTrack = false
                        player?.pause()
                        abandonAudioFocus()
                        persistSession()
                        return
                    }
                    when (repeatMode) {
                        MusicRepeatMode.ONE -> {
                            player?.seekTo(0L)
                            player?.play()
                        }
                        else -> advanceAutomatically()
                    }
                }
                else -> Unit
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            val failingSong = currentSong
            Log.w(TAG, "Playback error on ${failingSong?.id}: ${error.errorCodeName} - ${error.message}")
            isLoading = false
            // Retry the exact same track ONCE with alternate source/format before skipping!
            if (failingSong != null && !retriedCurrentSong) {
                retriedCurrentSong = true
                AudioStreamExtractor.invalidate(failingSong.id)
                val altPreferOpus = !preferHighQualityOpus
                val startPos = positionMs.coerceAtLeast(0L)
                Log.d(TAG, "Retrying '${failingSong.title}' with alternate YouTube format (preferOpus=$altPreferOpus)")
                playJob?.cancel()
                playJob = scope.launch {
                    isLoading = true
                    errorMsg = null
                    // Brief pause so Wi-Fi/cellular radios waking from Doze can re-establish routes.
                    delay(600L)
                    if (currentSong?.id != failingSong.id) return@launch
                    val retryResolved = AudioStreamExtractor.resolveAudio(
                        videoId = failingSong.id,
                        title = failingSong.title,
                        artist = failingSong.artist,
                        durationSec = failingSong.durationSec,
                        preferJioSaavn = false,
                        preferOpus = altPreferOpus,
                        skipCache = true,
                    )
                    if (currentSong?.id != failingSong.id) return@launch
                    if (retryResolved != null) {
                        val exo = player ?: return@launch
                        audioQualityLabel = if (retryResolved.bitrateKbps > 0) {
                            "${retryResolved.sourceName} · ${retryResolved.bitrateKbps} KBPS"
                        } else retryResolved.sourceName
                        val mediaItem = MediaItem.Builder()
                            .setMediaId(failingSong.id)
                            .setUri(retryResolved.url)
                            .setMimeType(retryResolved.mimeType)
                            .setMediaMetadata(
                                MediaMetadata.Builder()
                                    .setTitle(failingSong.title)
                                    .setArtist(com.visionmusic.app.data.cleanArtistLabel(failingSong.artist))
                                    .setAlbumTitle(failingSong.album.takeIf { it.isNotBlank() })
                                    .setArtworkUri(failingSong.artworkUrl.takeIf { it.isNotBlank() }?.toUri())
                                    .build(),
                            )
                            .build()
                        exo.setMediaItem(mediaItem)
                        exo.prepare()
                        if (startPos > 0L) exo.seekTo(startPos)
                        exo.playWhenReady = true
                        return@launch
                    }
                    isLoading = false
                    consecutiveFailures += 1
                    if (consecutiveFailures <= 2) advanceAutomatically() else errorMsg = "Couldn't play this track."
                }
                return
            }

            failingSong?.id?.let { AudioStreamExtractor.invalidate(it) }
            consecutiveFailures += 1
            if (consecutiveFailures <= 2) {
                advanceAutomatically()
            } else {
                errorMsg = "Playback failed. Check connection."
            }
        }
    }

    @OptIn(UnstableApi::class)
    private fun buildDeck(ctx: Context, dsp: AutoMixAudioProcessor): ExoPlayer {
        val okHttpFactory = OkHttpDataSource.Factory(YouTubeMusicClient.mediaHttpClient)
        val chunkedFactory = ChunkedRangeDataSource.Factory(okHttpFactory)
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                /* minBufferMs = */ 15_000,
                /* maxBufferMs = */ 50_000,
                /* bufferForPlaybackMs = */ 650,
                /* bufferForPlaybackAfterRebufferMs = */ 900,
            )
            // Keep 30s of already-buffered audio so backward seeks are instant (zero re-download)
            .setBackBuffer(30_000, /* retainBackBufferFromKeyframe = */ true)
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()
        val renderersFactory = object : DefaultRenderersFactory(ctx) {
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean,
            ): AudioSink {
                return DefaultAudioSink.Builder(context)
                    .setAudioProcessors(arrayOf(dsp))
                    .build()
            }
        }
        return ExoPlayer.Builder(ctx, renderersFactory)
            .setMediaSourceFactory(DefaultMediaSourceFactory(chunkedFactory))
            .setLoadControl(loadControl)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                /* handleAudioFocus = */ false, // Managed manually only by active deck during dual playback
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
            .apply {
                skipSilenceEnabled = skipSilenceState
                setPlaybackSpeed(playbackSpeedState)
            }
    }

    @OptIn(UnstableApi::class)
    fun getOrCreatePlayer(context: Context): ExoPlayer {
        appContext = context.applicationContext
        PlaybackSessionStore.init(context.applicationContext)
        MusicLibraryStore.init(context.applicationContext)
        restoreSessionIfNeeded()
        player?.let { return it }
        synchronized(this) {
            player?.let { return it }
            val ctx = context.applicationContext
            val procA = AutoMixAudioProcessor()
            val procB = AutoMixAudioProcessor()
            procA.visualizerTap = com.visionmusic.app.player.automix.AudioVisualizerTap
            val a = buildDeck(ctx, procA)
            val b = buildDeck(ctx, procB)
            dspA = procA
            dspB = procB
            deckA = a
            deckB = b
            activeDeckIndex = 0
            a.addListener(listener)
            player = a
            return a
        }
    }

    private fun ensureServiceStarted(context: Context) {
        val intent = Intent(context.applicationContext, MusicPlaybackService::class.java)
        // Media3 MediaSessionService promotes itself to foreground automatically when playback
        // starts (avoiding ForegroundServiceDidNotStartInTimeException during stream resolution).
        runCatching { context.applicationContext.startService(intent) }
    }

    private fun acquireTransitionWakeLock(context: Context): PowerManager.WakeLock? {
        return runCatching {
            val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
            pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "visionmusic:track_transition").apply {
                setReferenceCounted(false)
                acquire(TRANSITION_WAKELOCK_MS)
            }
        }.getOrNull()
    }

    fun playSong(
        context: Context,
        song: SongItem,
        contextQueue: List<SongItem> = emptyList(),
        isAlbum: Boolean = false,
    ) {
        getOrCreatePlayer(context)
        isAlbumContext = isAlbum
        val baseQueue = if (contextQueue.isNotEmpty()) contextQueue else listOf(song)
        val idx = baseQueue.indexOfFirst { it.id == song.id }.takeIf { it >= 0 } ?: 0
        queue = baseQueue
        currentIndex = idx
        consecutiveFailures = 0
        startTrackAt(idx, autoFetchRadio = baseQueue.size <= 1)
    }

    fun playRadio(context: Context, song: SongItem) {
        getOrCreatePlayer(context)
        isAlbumContext = false
        queue = listOf(song)
        currentIndex = 0
        consecutiveFailures = 0
        startTrackAt(0, autoFetchRadio = true)
    }

    fun playNext(context: Context, song: SongItem) {
        if (currentSong == null || queue.isEmpty()) {
            playRadio(context, song)
            return
        }
        val filtered = queue.filterIndexed { i, item -> i == currentIndex || item.id != song.id }
        val newCurrent = filtered.indexOfFirst { it.id == currentSong?.id }.coerceAtLeast(0)
        val insertAt = (newCurrent + 1).coerceAtMost(filtered.size)
        val updated = filtered.toMutableList().apply { add(insertAt, song) }
        currentIndex = newCurrent
        queue = updated
        invalidateStagedMix()
        persistSession()
        prefetchNextTrack()
    }

    fun addToQueue(context: Context, song: SongItem) {
        if (currentSong == null || queue.isEmpty()) {
            playRadio(context, song)
            return
        }
        if (queue.any { it.id == song.id }) return
        queue = queue + song
        persistSession()
        if (queue.size == currentIndex + 2) prefetchNextTrack()
    }

    fun playAtIndex(index: Int) {
        if (index in queue.indices) {
            consecutiveFailures = 0
            startTrackAt(index)
        }
    }

    fun removeFromQueue(index: Int) {
        if (index !in queue.indices || index == currentIndex) return
        val removed = queue[index]
        val updated = queue.toMutableList().apply { removeAt(index) }
        if (index < currentIndex) currentIndex -= 1
        queue = updated
        if (isMixing && removed.id == activeMixTargetSongId) {
            cancelActiveMix()
        } else {
            invalidateStagedMix()
        }
        persistSession()
        prefetchNextTrack()
    }

    fun moveQueueItem(fromIndex: Int, toIndex: Int) {
        if (fromIndex == toIndex) return
        if (fromIndex !in queue.indices || toIndex !in queue.indices) return
        val updated = queue.toMutableList()
        val moved = updated.removeAt(fromIndex)
        updated.add(toIndex, moved)
        currentIndex = when {
            currentIndex == fromIndex -> toIndex
            fromIndex < currentIndex && toIndex >= currentIndex -> currentIndex - 1
            fromIndex > currentIndex && toIndex <= currentIndex -> currentIndex + 1
            else -> currentIndex
        }
        queue = updated
        if (isMixing) {
            val nextIdx = resolveNextIndex()
            val nextId = nextIdx?.let { queue.getOrNull(it)?.id }
            if (nextId != activeMixTargetSongId) cancelActiveMix()
        } else {
            invalidateStagedMix()
        }
        persistSession()
        prefetchNextTrack()
    }

    private fun restoreSessionIfNeeded() {
        if (restoredFromSession || currentSong != null) return
        restoredFromSession = true

        // Restore persisted user preferences, likes, and listening history
        val savedPrefs = MusicLibraryStore.loadPrefs()
        autoplayRadioState = savedPrefs.autoplayRadio
        preferJioSaavnState = savedPrefs.preferJioSaavn
        syncHistoryToYouTubeState = savedPrefs.syncHistoryToYouTube
        preferHighQualityOpusState = savedPrefs.preferHighQualityOpus
        resumeLastSessionState = savedPrefs.resumeLastSession
        skipSilenceState = savedPrefs.skipSilence
        contentRegionState = savedPrefs.contentRegion
        YouTubeMusicClient.regionCode = savedPrefs.contentRegion
        autoScrollLyricsState = savedPrefs.autoScrollLyrics
        tapLyricsToSeekState = savedPrefs.tapLyricsToSeek
        fallbackYouTubeLyricsState = savedPrefs.fallbackYouTubeLyrics
        showQualityLabelState = savedPrefs.showQualityLabel
        showTotalDurationState = savedPrefs.showTotalDuration
        showHomeGlowState = savedPrefs.showHomeGlow
        showMiniPlayerVisualizerState = savedPrefs.showMiniPlayerVisualizer
        miniPlayerVisualizerStyleState = com.visionmusic.app.player.automix.MiniPlayerVisualizerStyle.fromId(savedPrefs.miniPlayerVisualizerStyle).id
        com.visionmusic.app.player.automix.AudioVisualizerTap.setEnabled(savedPrefs.showMiniPlayerVisualizer)
        hapticsEnabledState = savedPrefs.hapticsEnabled
        preferVideoModeState = savedPrefs.preferVideoMode
        themePresetState = savedPrefs.themePreset
        videoQualityMaxHeightState = savedPrefs.videoQualityMaxHeight
        playbackSpeedState = savedPrefs.playbackSpeed
        autoMixModeState = AutoMixMode.fromId(savedPrefs.autoMixMode)
        crossfadeSecondsState = savedPrefs.crossfadeSeconds
        autoMixBassSwapPctState = savedPrefs.autoMixBassSwapPct
        autoMixMaxTempoPctState = savedPrefs.autoMixMaxTempoPct
        autoMixTrimSilenceState = savedPrefs.autoMixTrimSilence
        autoMixSkipAlbumsState = savedPrefs.autoMixSkipAlbums
        autoMixShowIndicatorState = savedPrefs.autoMixShowIndicator
        autoMixEchoOutState = savedPrefs.autoMixEchoOut
        autoMixUseOnnxState = savedPrefs.autoMixUseOnnx
        autoMixOnnxWifiOnlyState = savedPrefs.autoMixOnnxWifiOnly
        TrackMixAnalyzer.useOnnxModels = savedPrefs.autoMixUseOnnx
        keepScreenOnVideoState = savedPrefs.keepScreenOnVideo
        downloadStorageModeState = savedPrefs.downloadStorageMode
        autoDownloadEnabledState = savedPrefs.autoDownloadEnabled
        autoDownloadWifiOnlyState = savedPrefs.autoDownloadWifiOnly
        autoDownloadLikedState = savedPrefs.autoDownloadLiked
        autoDownloadPlayedState = savedPrefs.autoDownloadPlayed
        autoDownloadChargingOnlyState = savedPrefs.autoDownloadChargingOnly
        autoDownloadMaxCountState = savedPrefs.autoDownloadMaxCount

        val savedLikes = MusicLibraryStore.loadLiked()
        if (savedLikes.isNotEmpty()) {
            likedSongs = savedLikes
            likedIds = savedLikes.map { it.id }.toSet()
        }
        val savedHistory = MusicLibraryStore.loadHistory()
        if (savedHistory.isNotEmpty()) {
            recentHistory = savedHistory
        }

        if (!resumeLastSessionState) return
        val saved = PlaybackSessionStore.load() ?: return
        val restoredQueue = saved.queue.ifEmpty { listOf(saved.song) }
        val restoredIdx = saved.currentIndex.coerceIn(0, restoredQueue.lastIndex)
        currentSong = saved.song
        queue = restoredQueue
        currentIndex = restoredIdx
        positionMs = saved.positionMs.coerceAtLeast(0L)
        durationMs = saved.durationMs.coerceAtLeast(saved.song.durationSec * 1000L)
        shuffleEnabled = saved.shuffleEnabled
        repeatMode = runCatching { MusicRepeatMode.valueOf(saved.repeatMode) }.getOrDefault(MusicRepeatMode.OFF)
        needsStreamResolve = true
        Log.d(TAG, "Restored last song '${saved.song.title}' at ${positionMs}ms (queue=${restoredQueue.size})")
    }

    internal fun persistSession() {
        val song = currentSong ?: return
        val pos = if (needsStreamResolve) {
            positionMs
        } else {
            player?.currentPosition?.coerceAtLeast(0L) ?: positionMs
        }
        val dur = player?.duration?.takeIf { it > 0L } ?: durationMs
        PlaybackSessionStore.save(
            song = song,
            queue = queue,
            currentIndex = currentIndex,
            positionMs = pos,
            durationMs = dur,
            shuffleEnabled = shuffleEnabled,
            repeatMode = repeatMode.name,
        )
        lastSavedAtMs = System.currentTimeMillis()
        com.visionmusic.app.widget.MusicWidgetUpdater.notifyStateChanged(appContext)
    }

    fun togglePlayback() {
        val exo = player ?: return
        if (exo.isPlaying) {
            exo.pause()
            abandonAudioFocus()
            persistSession()
        } else if (needsStreamResolve || exo.mediaItemCount == 0) {
            val song = currentSong ?: return
            val idx = currentIndex.takeIf { it in queue.indices } ?: run {
                queue = listOf(song)
                0
            }
            requestAudioFocus()
            startTrackAt(idx, autoFetchRadio = queue.size <= 1, startPositionMs = positionMs)
        } else {
            appContext?.let(::ensureServiceStarted)
            requestAudioFocus()
            exo.play()
        }
    }

    private fun resolveNextIndex(): Int? {
        if (queue.isEmpty()) return null
        return when {
            shuffleEnabled && queue.size > 1 -> {
                var candidate = currentIndex
                while (candidate == currentIndex) candidate = queue.indices.random()
                candidate
            }
            currentIndex + 1 < queue.size -> currentIndex + 1
            repeatMode == MusicRepeatMode.ALL && queue.size > 1 -> 0
            else -> null
        }
    }

    private fun advanceAutomatically() {
        val next = resolveNextIndex()
        if (next != null) {
            startTrackAt(next)
            return
        }
        // End of queue with autoplay on: fetch fresh radio tracks in the background even with screen off!
        val seed = currentSong ?: return
        if (!autoplayRadio) return
        val ctx = appContext ?: return
        val wakeLock = acquireTransitionWakeLock(ctx)
        playJob?.cancel()
        playJob = scope.launch {
            try {
                isLoading = true
                val more = YouTubeMusicClient.fetchRadioQueue(seed.id)
                val existing = queue.map { it.id }.toSet()
                val fresh = more.filterNot { it.id in existing }
                if (fresh.isNotEmpty()) {
                    val startIdx = queue.size
                    queue = queue + fresh
                    startTrackAt(startIdx)
                } else {
                    isLoading = false
                }
            } finally {
                runCatching { if (wakeLock?.isHeld == true) wakeLock.release() }
            }
        }
    }

    fun skipNext() {
        advanceAutomatically()
    }

    fun skipPrevious() {
        val exo = player ?: return
        if (exo.currentPosition > 3_000L) {
            exo.seekTo(0L)
            positionMs = 0L
            return
        }
        if (currentIndex > 0) {
            consecutiveFailures = 0
            startTrackAt(currentIndex - 1)
        } else if (repeatMode == MusicRepeatMode.ALL && queue.size > 1) {
            consecutiveFailures = 0
            startTrackAt(queue.lastIndex)
        } else {
            exo.seekTo(0L)
            positionMs = 0L
        }
    }

    private fun flushPreviousWatchtime() {
        val prevTracking = activeTracking ?: return
        val prevCpn = activeCpn
        val elapsedSec = ((player?.currentPosition ?: 0L) / 1000L).coerceAtLeast(0L)
        activeTracking = null
        if (elapsedSec >= 5L && prevTracking.watchtimeUrl != null && syncHistoryToYouTube) {
            scope.launch {
                YouTubeMusicClient.sendTrackingPing(prevTracking.watchtimeUrl, elapsedSec = elapsedSec, cpn = prevCpn)
            }
        }
    }

    private fun startTrackAt(
        index: Int,
        autoFetchRadio: Boolean = false,
        startPositionMs: Long = 0L,
    ) {
        val ctx = appContext ?: return
        val exo = getOrCreatePlayer(ctx)
        val item = queue.getOrNull(index) ?: return

        cancelActiveMix()
        suppressAutoMixAfterSeek = false
        requestAudioFocus()
        flushPreviousWatchtime()
        historyReportJob?.cancel()

        retriedCurrentSong = false
        needsStreamResolve = false
        currentIndex = index
        currentSong = item
        currentStreamUrl = ""
        prefetchedNextSongId = null
        prefetchedNextStream = null
        stagedSongId = null
        recentHistory = (listOf(item) + recentHistory.filterNot { it.id == item.id }).take(40)
        MusicLibraryStore.saveHistory(recentHistory)
        errorMsg = null
        isLoading = true
        positionMs = startPositionMs.coerceAtLeast(0L)
        durationMs = item.durationSec * 1000L
        persistSession()

        ensureServiceStarted(ctx)

        playJob?.cancel()
        playJob = scope.launch {
            val wakeLock = acquireTransitionWakeLock(ctx)
            try {
                // Offline-first: play directly from In-app or Device storage copy when downloaded
                val offline = com.visionmusic.app.data.MusicDownloadManager.getDownloaded(item.id)
                val offlineUri = offline?.playUri
                if (offline != null && !offlineUri.isNullOrBlank()) {
                    if (currentSong?.id != item.id) return@launch
                    currentStreamUrl = offlineUri
                    audioQualityLabel = if (offline.isPublic) "OFFLINE · MUSIC" else "OFFLINE · IN-APP"
                    val metadata = MediaMetadata.Builder()
                        .setTitle(item.title)
                        .setArtist(com.visionmusic.app.data.cleanArtistLabel(item.artist))
                        .setAlbumTitle(item.album.takeIf { it.isNotBlank() })
                        .setArtworkUri(item.artworkUrl.takeIf { it.isNotBlank() }?.toUri())
                        .build()
                    val mediaItem = MediaItem.Builder()
                        .setMediaId(item.id)
                        .setUri(offlineUri)
                        .setMimeType(offline.mimeType)
                        .setMediaMetadata(metadata)
                        .build()
                    exo.setMediaItem(mediaItem)
                    exo.prepare()
                    if (startPositionMs > 0L) {
                        exo.seekTo(startPositionMs)
                        positionMs = startPositionMs
                    }
                    exo.playWhenReady = true
                    if (offline.song.durationSec > 0L) durationMs = offline.song.durationSec * 1000L
                    persistSession()
                    return@launch
                }

                // Trigger auto-download for played tracks if enabled in Settings
                com.visionmusic.app.data.MusicDownloadManager.onSongPlayed(item)

                val resolved = AudioStreamExtractor.resolveAudio(
                    videoId = item.id,
                    title = item.title,
                    artist = item.artist,
                    durationSec = item.durationSec,
                    preferJioSaavn = preferJioSaavn,
                    preferOpus = preferHighQualityOpus,
                    isVideo = item.isVideo,
                )
                if (resolved == null) {
                    if (currentSong?.id == item.id) {
                        isLoading = false
                        errorMsg = "Couldn't load audio stream"
                        if (consecutiveFailures < 2) {
                            consecutiveFailures += 1
                            advanceAutomatically()
                        }
                    }
                    return@launch
                }
                if (currentSong?.id != item.id) return@launch

                currentStreamUrl = resolved.url
                audioQualityLabel = if (resolved.bitrateKbps > 0) {
                    "${resolved.sourceName} · ${resolved.bitrateKbps} KBPS"
                } else {
                    resolved.sourceName
                }

                val metadata = MediaMetadata.Builder()
                    .setTitle(item.title)
                    .setArtist(com.visionmusic.app.data.cleanArtistLabel(item.artist))
                    .setAlbumTitle(item.album.takeIf { it.isNotBlank() })
                    .setArtworkUri(item.artworkUrl.takeIf { it.isNotBlank() }?.toUri())
                    .build()
                val mediaItem = MediaItem.Builder()
                    .setMediaId(item.id)
                    .setUri(resolved.url)
                    .setMimeType(resolved.mimeType)
                    .setMediaMetadata(metadata)
                    .build()

                exo.setMediaItem(mediaItem)
                exo.prepare()
                if (startPositionMs > 0L) {
                    exo.seekTo(startPositionMs)
                    positionMs = startPositionMs
                }
                exo.playWhenReady = true
                if (resolved.durationSec > 0L) durationMs = resolved.durationSec * 1000L
                persistSession()

                // Optional YouTube Music history sync (only when user is signed in & enabled)
                if (syncHistoryToYouTube && com.visionmusic.app.data.YouTubeMusicCookieStore.isConnected.value) {
                    historyReportJob = scope.launch {
                        delay(5_000L)
                        if (currentSong?.id != item.id || !isPlaying) return@launch
                        val tracking = YouTubeMusicClient.fetchPlaybackTracking(item.id) ?: return@launch
                        if (currentSong?.id != item.id) return@launch
                        val cpn = UUID.randomUUID().toString().replace("-", "").take(16)
                        activeTracking = tracking
                        activeCpn = cpn
                        YouTubeMusicClient.sendTrackingPing(tracking.playbackUrl, elapsedSec = null, cpn = cpn)
                        delay(25_000L)
                        if (currentSong?.id == item.id && tracking.watchtimeUrl != null) {
                            val sec = ((player?.currentPosition ?: 30_000L) / 1000L).coerceAtLeast(10L)
                            YouTubeMusicClient.sendTrackingPing(tracking.watchtimeUrl, elapsedSec = sec, cpn = cpn)
                        }
                    }
                }
            } finally {
                runCatching { if (wakeLock?.isHeld == true) wakeLock.release() }
            }
        }

        if (autoplayRadio && (autoFetchRadio || queue.size - index <= 2)) {
            radioJob?.cancel()
            radioJob = scope.launch {
                val more = YouTubeMusicClient.fetchRadioQueue(item.id)
                if (more.isNotEmpty()) {
                    val existing = queue.map { it.id }.toSet()
                    queue = queue + more.filterNot { it.id in existing }
                    prefetchNextTrack()
                }
            }
        }
    }

    /** Pre-resolves the next track's stream URL + analyzes intro/outro PCM features for AutoMix. */
    private fun prefetchNextTrack() {
        val nextIdx = resolveNextIndex() ?: return
        val nextSong = queue.getOrNull(nextIdx) ?: return
        val outSong = currentSong
        val outUrl = currentStreamUrl
        val outDur = durationMs
        prefetchJob?.cancel()
        prefetchJob = scope.launch {
            runCatching {
                val resolved = AudioStreamExtractor.resolveAudio(
                    videoId = nextSong.id,
                    title = nextSong.title,
                    artist = nextSong.artist,
                    durationSec = nextSong.durationSec,
                    preferJioSaavn = preferJioSaavn,
                    preferOpus = preferHighQualityOpus,
                    isVideo = nextSong.isVideo,
                )
                if (resolved != null && resolveNextIndex() == nextIdx) {
                    prefetchedNextSongId = nextSong.id
                    prefetchedNextStream = resolved
                    if (autoMixModeState == AutoMixMode.AUTO_MIX) {
                        if (outSong != null && outUrl.isNotBlank()) {
                            TrackMixAnalyzer.analyze(
                                songId = outSong.id,
                                streamUrl = outUrl,
                                hintDurationMs = outDur,
                                analyzeHead = false,
                                analyzeTail = true,
                            )
                        }
                        TrackMixAnalyzer.analyze(
                            songId = nextSong.id,
                            streamUrl = resolved.url,
                            hintDurationMs = (resolved.durationSec * 1000L).takeIf { it > 0L } ?: (nextSong.durationSec * 1000L),
                            analyzeHead = true,
                            analyzeTail = false,
                        )
                    }
                }
            }
        }
    }

    private fun startMixMonitorIfNeeded() {
        if (autoMixModeState == AutoMixMode.OFF || sleepAtEndOfTrack) return
        if (mixMonitorJob?.isActive == true) return
        mixMonitorJob = scope.launch {
            while (isPlaying && autoMixModeState != AutoMixMode.OFF) {
                delay(250L)
                if (isMixing || sleepAtEndOfTrack || repeatMode == MusicRepeatMode.ONE) continue
                val exo = player ?: continue
                val dur = exo.duration.takeIf { it > 0L } ?: durationMs
                if (dur < 22_000L) continue
                val pos = exo.currentPosition.coerceAtLeast(0L)
                val nextIdx = resolveNextIndex() ?: continue
                val nextSong = queue.getOrNull(nextIdx) ?: continue
                val outSong = currentSong ?: continue

                val outProfile = TrackMixAnalyzer.peek(outSong.id)
                val inProfile = TrackMixAnalyzer.peek(nextSong.id)
                val plan = AutoMixPlanner.plan(
                    outProfile = outProfile,
                    inProfile = inProfile,
                    outDurationMs = dur,
                    mode = autoMixModeState,
                    crossfadeSec = crossfadeSecondsState,
                    repeatMode = repeatMode,
                    isAlbumContext = isAlbumContext,
                    bassSwapPct = autoMixBassSwapPctState,
                    maxTempoPct = autoMixMaxTempoPctState,
                    trimSilence = autoMixTrimSilenceState,
                    skipAlbums = autoMixSkipAlbumsState,
                )
                if (plan.style == MixStyle.NONE) continue
                if (suppressAutoMixAfterSeek) continue

                val stream = prefetchedNextStream?.takeIf { prefetchedNextSongId == nextSong.id }
                    ?: continue

                // Pre-stage incoming track muted on standby deck ~10s early so the blend drops with 0ms buffering!
                if (stagedSongId != nextSong.id && pos >= (plan.triggerAtMs - 10_000L).coerceAtLeast(1_000L)) {
                    stageStandbyDeck(nextSong, stream, plan)
                }

                if (pos >= plan.triggerAtMs && (dur - pos) > 1_200L) {
                    performAutoMixTransition(nextIdx, nextSong, stream, plan)
                }
            }
        }
    }

    private fun invalidateStagedMix() {
        if (isMixing) return
        stagedSongId = null
        standbyDeck()?.let { standby ->
            standby.pause()
            standby.stop()
            standby.clearMediaItems()
            standby.volume = 1f
            standby.setPlaybackSpeed(1f)
        }
        standbyDsp()?.resetFlat()
    }

    private fun stageStandbyDeck(
        nextSong: SongItem,
        nextStream: ResolvedAudioStream,
        plan: MixPlan,
    ) {
        val inDeck = standbyDeck() ?: return
        val inDsp = standbyDsp() ?: return
        stagedSongId = nextSong.id
        inDeck.stop()
        inDeck.clearMediaItems()
        inDeck.volume = 0f
        val maxHpDelta = 200f * plan.bassSwapStrength
        val maxBassCutDb = -16f * plan.bassSwapStrength
        if (plan.useBassSwap) {
            inDsp.setFilterTargets(highPassHz = 20f + maxHpDelta, bassGainDb = maxBassCutDb)
        } else {
            inDsp.resetFlat()
        }
        inDeck.setPlaybackSpeed((playbackSpeedState * plan.inStartSpeed).coerceIn(0.5f, 2.0f))
        val meta = MediaMetadata.Builder()
            .setTitle(nextSong.title)
            .setArtist(com.visionmusic.app.data.cleanArtistLabel(nextSong.artist))
            .setAlbumTitle(nextSong.album.takeIf { it.isNotBlank() })
            .setArtworkUri(nextSong.artworkUrl.takeIf { it.isNotBlank() }?.toUri())
            .build()
        val mediaItem = MediaItem.Builder()
            .setMediaId(nextSong.id)
            .setUri(nextStream.url)
            .setMimeType(nextStream.mimeType)
            .setMediaMetadata(meta)
            .build()
        inDeck.setMediaItem(mediaItem)
        inDeck.prepare()
        if (plan.inStartMs > 0L) inDeck.seekTo(plan.inStartMs)
        Log.d("VisionAutoMix", "Pre-staged '${nextSong.title}' at ${plan.inStartMs}ms for zero-latency blend")
    }

    private fun performAutoMixTransition(
        nextIdx: Int,
        nextSong: SongItem,
        nextStream: ResolvedAudioStream,
        plan: MixPlan,
    ) {
        val ctx = appContext ?: return
        val outDeck = player ?: return
        val inDeck = standbyDeck() ?: return
        val outDsp = activeDsp() ?: return
        val inDsp = standbyDsp() ?: return
        if (isMixing) return

        isMixing = true
        activeMixTargetSongId = nextSong.id
        mixStatusLabel = ""
        mixIsNeuralAligned = false
        mixTransitionJob?.cancel()
        mixTransitionJob = scope.launch {
            val wakeLock = acquireTransitionWakeLock(ctx)
            try {
                val maxHpDelta = 200f * plan.bassSwapStrength
                val maxBassCutDb = -16f * plan.bassSwapStrength
                // Reuse pre-staged standby deck when already prepared for instant beat-locked start
                if (stagedSongId != nextSong.id || inDeck.mediaItemCount == 0) {
                    stageStandbyDeck(nextSong, nextStream, plan)
                } else {
                    inDeck.volume = 0f
                    if (plan.useBassSwap) {
                        inDsp.setFilterTargets(highPassHz = 20f + maxHpDelta, bassGainDb = maxBassCutDb)
                    } else {
                        inDsp.resetFlat()
                    }
                    inDeck.setPlaybackSpeed((playbackSpeedState * plan.inStartSpeed).coerceIn(0.5f, 2.0f))
                }

                // Wait up to 3.5s for incoming deck to buffer cleanly before starting audible blend
                var waitedMs = 0L
                while (inDeck.playbackState != Player.STATE_READY && waitedMs < 3_500L) {
                    delay(80L)
                    waitedMs += 80L
                    val userPaused = !isPlaying && outDeck.playbackState != Player.STATE_ENDED
                    if (userPaused || !isMixing) {
                        cancelActiveMix()
                        return@launch
                    }
                }
                if (inDeck.playbackState != Player.STATE_READY) {
                    Log.w("VisionAutoMix", "Standby deck timed out; falling back to standard advance")
                    val outEnded = outDeck.playbackState == Player.STATE_ENDED
                    cancelActiveMix()
                    if (outEnded) advanceAutomatically()
                    return@launch
                }

                Log.d("VisionAutoMix", "Starting ${plan.style} (${plan.durationMs}ms, ${plan.label}) -> '${nextSong.title}'")
                val startInPos = inDeck.currentPosition
                inDeck.play()

                // Wait briefly for AudioTrack & decoder to actually emit samples before fading outDeck!
                // Prevents the outgoing song from fading to silence while the incoming track wakes up.
                var wakeWaitMs = 0L
                while (wakeWaitMs < 1_500L && (!inDeck.isPlaying || inDeck.currentPosition <= startInPos + 20L)) {
                    delay(25L)
                    wakeWaitMs += 25L
                    if (outDeck.playbackState == Player.STATE_ENDED) break
                    if (!isPlaying || !isMixing) {
                        cancelActiveMix()
                        return@launch
                    }
                }
                mixStatusLabel = plan.label
                mixIsNeuralAligned = plan.neuralAligned

                val durationMsFloat = plan.durationMs.coerceAtLeast(1_500L).toFloat()
                val startTime = System.currentTimeMillis()
                var handoffDone = false
                val echoBeatSec = if (plan.targetBpm >= 65f) {
                    ((60f / plan.targetBpm) * 0.75f).coerceIn(0.24f, 0.58f)
                } else 0.36f
                var echoArmed = false

                while (true) {
                    val t = ((System.currentTimeMillis() - startTime) / durationMsFloat).coerceIn(0f, 1f)
                    val outEnded = outDeck.playbackState == Player.STATE_ENDED

                    // Rich overlap curve (~0.78 / 0.78 raw at midpoint) + BitChord headroom trim:
                    // 1 / sqrt(outGain + inGain) keeps loud overlapping masters from hard-clipping!
                    val rawOut = if (outEnded) 0f else cos(t * PI * 0.5).coerceAtLeast(0.0).pow(0.72).toFloat().coerceIn(0f, 1f)
                    val rawIn = sin(t * PI * 0.5).coerceAtLeast(0.0).pow(0.72).toFloat().coerceIn(0f, 1f)
                    val sum = (rawOut + rawIn).coerceAtLeast(1f)
                    val headroom = (1.0 / sqrt(sum.toDouble())).toFloat()
                    outDeck.volume = rawOut * headroom
                    inDeck.volume = rawIn * headroom

                    // Gentle tempo ramp pulling both tracks toward target BPM then back to user speed
                    if (plan.style == MixStyle.BEAT_MATCH_MIX) {
                        if (!outEnded) {
                            val outSpd = playbackSpeedState * (plan.outStartSpeed + (plan.outEndSpeed - plan.outStartSpeed) * t)
                            outDeck.setPlaybackSpeed(outSpd.coerceIn(0.5f, 2.0f))
                        }
                        val inSpd = playbackSpeedState * (plan.inStartSpeed + (plan.inEndSpeed - plan.inStartSpeed) * t)
                        inDeck.setPlaybackSpeed(inSpd.coerceIn(0.5f, 2.0f))
                    }

                    // Bass-swap + warm low-pass sweep + optional tempo-synced Echo Out decay
                    if (plan.useBassSwap) {
                        val swap = ((t - 0.36f) / 0.28f).coerceIn(0f, 1f)
                        val smoothSwap = swap * swap * (3f - 2f * swap)
                        val outLpHz = if (autoMixEchoOutState) {
                            20_000f - (18_700f * smoothSwap)
                        } else 20_000f
                        outDsp.setFilterTargets(
                            highPassHz = 20f + maxHpDelta * smoothSwap,
                            bassGainDb = maxBassCutDb * smoothSwap,
                            lowPassHz = outLpHz,
                        )
                        inDsp.setFilterTargets(
                            highPassHz = 20f + maxHpDelta * (1f - smoothSwap),
                            bassGainDb = maxBassCutDb * (1f - smoothSwap),
                            lowPassHz = 20_000f,
                        )
                    }
                    if (autoMixEchoOutState && !outEnded && t >= 0.48f) {
                        if (!echoArmed) {
                            echoArmed = true
                            outDsp.setEchoOut(delaySeconds = echoBeatSec, send = 0.36f)
                        } else if (t >= 0.78f) {
                            val fadeOutEcho = ((1f - t) / 0.22f).coerceIn(0f, 1f)
                            outDsp.setEchoOut(delaySeconds = echoBeatSec, send = 0.36f * fadeOutEcho)
                        }
                    }

                    // Midpoint (50%) role swap: MediaSession, artwork & title flip right as incoming takes over!
                    if (!handoffDone && t >= 0.50f) {
                        handoffDone = true
                        flushPreviousWatchtime()
                        outDeck.removeListener(listener)
                        activeDeckIndex = 1 - activeDeckIndex
                        player = inDeck
                        inDeck.addListener(listener)

                        currentIndex = nextIdx
                        currentSong = nextSong
                        currentStreamUrl = nextStream.url
                        prefetchedNextSongId = null
                        prefetchedNextStream = null
                        stagedSongId = null
                        suppressAutoMixAfterSeek = false
                        recentHistory = (listOf(nextSong) + recentHistory.filterNot { it.id == nextSong.id }).take(40)
                        MusicLibraryStore.saveHistory(recentHistory)
                        audioQualityLabel = if (nextStream.bitrateKbps > 0) {
                            "${nextStream.sourceName} · ${nextStream.bitrateKbps} KBPS"
                        } else nextStream.sourceName
                        positionMs = inDeck.currentPosition.coerceAtLeast(0L)
                        durationMs = inDeck.duration.takeIf { it > 0L }
                            ?: (nextStream.durationSec * 1000L).coerceAtLeast(nextSong.durationSec * 1000L)
                        isLoading = false
                        isPlaying = inDeck.isPlaying
                        outDsp.visualizerTap = null
                        inDsp.visualizerTap = com.visionmusic.app.player.automix.AudioVisualizerTap
                        onActiveDeckSwapped?.invoke(inDeck)
                        persistSession()
                    }

                    if (t >= 1f) break
                    delay(16L)
                }

                // Finalize deck cleanup cleanly
                if (!handoffDone) {
                    flushPreviousWatchtime()
                    outDeck.removeListener(listener)
                    activeDeckIndex = 1 - activeDeckIndex
                    player = inDeck
                    inDeck.addListener(listener)
                    currentIndex = nextIdx
                    currentSong = nextSong
                    currentStreamUrl = nextStream.url
                    prefetchedNextSongId = null
                    prefetchedNextStream = null
                    stagedSongId = null
                    suppressAutoMixAfterSeek = false
                    recentHistory = (listOf(nextSong) + recentHistory.filterNot { it.id == nextSong.id }).take(40)
                    MusicLibraryStore.saveHistory(recentHistory)
                    outDsp.visualizerTap = null
                    inDsp.visualizerTap = com.visionmusic.app.player.automix.AudioVisualizerTap
                    onActiveDeckSwapped?.invoke(inDeck)
                    persistSession()
                }
                inDeck.volume = 1f
                inDeck.setPlaybackSpeed(playbackSpeedState)
                inDsp.resetFlat()

                outDeck.pause()
                outDeck.stop()
                outDeck.clearMediaItems()
                outDeck.volume = 1f
                outDeck.setPlaybackSpeed(1f)
                outDsp.resetFlat()

                isLoading = false
                isPlaying = inDeck.isPlaying
                prefetchNextTrack()
                startMixMonitorIfNeeded()

                if (syncHistoryToYouTube && com.visionmusic.app.data.YouTubeMusicCookieStore.isConnected.value) {
                    historyReportJob?.cancel()
                    historyReportJob = scope.launch {
                        delay(5_000L)
                        if (currentSong?.id != nextSong.id || !isPlaying) return@launch
                        val tracking = YouTubeMusicClient.fetchPlaybackTracking(nextSong.id) ?: return@launch
                        if (currentSong?.id != nextSong.id) return@launch
                        val cpn = UUID.randomUUID().toString().replace("-", "").take(16)
                        activeTracking = tracking
                        activeCpn = cpn
                        YouTubeMusicClient.sendTrackingPing(tracking.playbackUrl, elapsedSec = null, cpn = cpn)
                        delay(25_000L)
                        if (currentSong?.id == nextSong.id && tracking.watchtimeUrl != null) {
                            val sec = ((player?.currentPosition ?: 30_000L) / 1000L).coerceAtLeast(10L)
                            YouTubeMusicClient.sendTrackingPing(tracking.watchtimeUrl, elapsedSec = sec, cpn = cpn)
                        }
                    }
                }
            } finally {
                isMixing = false
                activeMixTargetSongId = null
                mixStatusLabel = ""
                mixIsNeuralAligned = false
                runCatching { if (wakeLock?.isHeld == true) wakeLock.release() }
            }
        }
    }

    internal fun cancelActiveMix() {
        mixTransitionJob?.cancel()
        mixTransitionJob = null
        isMixing = false
        activeMixTargetSongId = null
        mixStatusLabel = ""
        mixIsNeuralAligned = false
        stagedSongId = null
        player?.let { active ->
            active.volume = 1f
            active.setPlaybackSpeed(playbackSpeedState)
        }
        activeDsp()?.resetFlat()
        standbyDeck()?.let { standby ->
            standby.pause()
            standby.stop()
            standby.clearMediaItems()
            standby.volume = 1f
            standby.setPlaybackSpeed(1f)
        }
        standbyDsp()?.resetFlat()
    }

    fun seekTo(ms: Long) {
        if (isMixing) cancelActiveMix()
        val realDur = player?.duration?.takeIf { it > 0L } ?: durationMs
        val maxSeek = if (realDur > 2_500L) realDur - 2_000L else realDur.coerceAtLeast(0L)
        val target = ms.coerceIn(0L, maxSeek)
        // If user intentionally taps/scrubs near the end of the track, let them hear the ending
        // instead of AutoMix immediately hijacking playback into the next song.
        suppressAutoMixAfterSeek = realDur > 20_000L && target >= (realDur - maxOf(crossfadeSecondsState * 1_000L + 3_000L, 12_000L))
        positionMs = target
        if (!needsStreamResolve) {
            player?.seekTo(target)
        }
        persistSession()
    }

    fun toggleShuffle() {
        shuffleEnabled = !shuffleEnabled
        invalidateStagedMix()
        persistSession()
    }

    fun cycleRepeat() {
        repeatMode = when (repeatMode) {
            MusicRepeatMode.OFF -> MusicRepeatMode.ALL
            MusicRepeatMode.ALL -> MusicRepeatMode.ONE
            MusicRepeatMode.ONE -> MusicRepeatMode.OFF
        }
        invalidateStagedMix()
        persistSession()
    }

    fun updateRemoteLikedIds(ids: Set<String>) {
        remoteLikedIds = ids
    }

    fun toggleLike(songId: String, song: SongItem? = null) {
        val target = song
            ?: currentSong?.takeIf { it.id == songId }
            ?: queue.firstOrNull { it.id == songId }
            ?: recentHistory.firstOrNull { it.id == songId }
            ?: likedSongs.firstOrNull { it.id == songId }
        val currentlyLiked = isLiked(songId)
        val nowLiked = !currentlyLiked
        if (currentlyLiked) {
            likedIds = likedIds - songId
            remoteLikedIds = remoteLikedIds - songId
            likedSongs = likedSongs.filterNot { it.id == songId }
        } else {
            likedIds = likedIds + songId
            if (com.visionmusic.app.data.YouTubeMusicCookieStore.isConnected.value) {
                remoteLikedIds = remoteLikedIds + songId
            }
            if (target != null) {
                likedSongs = listOf(target) + likedSongs.filterNot { it.id == songId }
                com.visionmusic.app.data.MusicDownloadManager.onSongLiked(target)
            }
        }
        MusicLibraryStore.saveLiked(likedSongs)
        onRemoteLikeChanged?.invoke(songId, target, nowLiked)
        com.visionmusic.app.widget.MusicWidgetUpdater.notifyStateChanged(appContext)
        if (com.visionmusic.app.data.YouTubeMusicCookieStore.isConnected.value) {
            scope.launch {
                val ok = YouTubeMusicClient.setSongLikeStatus(songId, nowLiked)
                if (!ok) {
                    Log.w(TAG, "YouTube Music like sync failed for $songId (liked=$nowLiked)")
                }
            }
        }
    }

    fun clearHistory() {
        recentHistory = emptyList()
        MusicLibraryStore.saveHistory(emptyList())
    }

    fun clearQueue() {
        val current = currentSong
        queue = if (current != null) listOf(current) else emptyList()
        currentIndex = if (current != null) 0 else -1
        persistSession()
    }

    fun isLiked(songId: String): Boolean = songId in likedIds || songId in remoteLikedIds

    fun refreshProgress() {
        val exo = player ?: return
        if (needsStreamResolve || exo.mediaItemCount == 0) return
        positionMs = exo.currentPosition.coerceAtLeast(0L)
        if (exo.duration > 0L) durationMs = exo.duration
        if (exo.isPlaying && System.currentTimeMillis() - lastSavedAtMs >= 5_000L) {
            persistSession()
        }
    }

    fun release() {
        persistSession()
        cancelActiveMix()
        mixMonitorJob?.cancel()
        sleepTimerJob?.cancel()
        playJob?.cancel()
        radioJob?.cancel()
        prefetchJob?.cancel()
        historyReportJob?.cancel()
        deckA?.removeListener(listener)
        deckB?.removeListener(listener)
        deckA?.release()
        deckB?.release()
        deckA = null
        deckB = null
        dspA = null
        dspB = null
        player = null
        onActiveDeckSwapped = null
        abandonAudioFocus()
        isPlaying = false
        isLoading = false
    }
}

/**
 * Foreground Media3 MediaSessionService with:
 * - Proper monochrome notification icon & notification channel
 * - Lockscreen / shade / Bluetooth / earbuds controls wired directly to MusicPlayerEngine's queue
 * - Survives app backgrounding, screen off, and Recents swipe while music is actively playing
 */
@OptIn(UnstableApi::class)
class MusicPlaybackService : MediaSessionService() {
    private var mediaSession: MediaSession? = null

    override fun onCreate() {
        super.onCreate()
        ensureNotificationChannel()

        val exo = MusicPlayerEngine.getOrCreatePlayer(this)

        fun wrapSessionPlayer(target: ExoPlayer): Player = object : ForwardingPlayer(target) {
            override fun getAvailableCommands(): Player.Commands {
                return super.getAvailableCommands().buildUpon()
                    .add(Player.COMMAND_SEEK_TO_NEXT)
                    .add(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
                    .add(Player.COMMAND_SEEK_TO_PREVIOUS)
                    .add(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)
                    .add(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM)
                    .add(Player.COMMAND_PLAY_PAUSE)
                    .build()
            }

            override fun isCommandAvailable(command: Int): Boolean {
                return when (command) {
                    Player.COMMAND_SEEK_TO_NEXT,
                    Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
                    -> MusicPlayerEngine.canSkipNext
                    Player.COMMAND_SEEK_TO_PREVIOUS,
                    Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
                    -> MusicPlayerEngine.canSkipPrevious
                    else -> super.isCommandAvailable(command)
                }
            }

            override fun hasNextMediaItem(): Boolean = MusicPlayerEngine.canSkipNext
            override fun hasPreviousMediaItem(): Boolean = MusicPlayerEngine.canSkipPrevious

            override fun play() {
                if (MusicPlayerEngine.requestAudioFocus()) {
                    super.play()
                }
            }

            override fun pause() {
                MusicPlayerEngine.abandonAudioFocus()
                super.pause()
            }

            override fun setPlayWhenReady(playWhenReady: Boolean) {
                if (playWhenReady) {
                    if (MusicPlayerEngine.requestAudioFocus()) {
                        super.setPlayWhenReady(true)
                    }
                } else {
                    MusicPlayerEngine.abandonAudioFocus()
                    super.setPlayWhenReady(false)
                }
            }

            override fun seekToNext() = MusicPlayerEngine.skipNext()
            override fun seekToNextMediaItem() = MusicPlayerEngine.skipNext()
            override fun seekToPrevious() = MusicPlayerEngine.skipPrevious()
            override fun seekToPreviousMediaItem() = MusicPlayerEngine.skipPrevious()
        }

        val sessionPlayer = wrapSessionPlayer(exo)
        MusicPlayerEngine.onActiveDeckSwapped = { newDeck ->
            mediaSession?.player = wrapSessionPlayer(newDeck)
            com.visionmusic.app.widget.MusicWidgetUpdater.notifyStateChanged(this)
        }

        val notificationProvider = DefaultMediaNotificationProvider.Builder(this)
            .setChannelId(CHANNEL_ID)
            .setChannelName(R.string.app_name)
            .build()
            .apply {
                setSmallIcon(R.drawable.ic_stat_vision)
            }
        setMediaNotificationProvider(notificationProvider)

        val launchIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        mediaSession = MediaSession.Builder(this, sessionPlayer)
            .setSessionActivity(launchIntent)
            .build()
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java) ?: return
            val existing = manager.getNotificationChannel(CHANNEL_ID)
            if (existing == null) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    "Music playback",
                    NotificationManager.IMPORTANCE_LOW,
                ).apply {
                    description = "Now playing controls and album art"
                    setShowBadge(false)
                }
                manager.createNotificationChannel(channel)
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action
        if (action != null && action.startsWith("com.visionmusic.app.widget.")) {
            ensureWidgetForegroundNotification()
            MusicPlayerEngine.getOrCreatePlayer(this)
            when (action) {
                com.visionmusic.app.widget.MusicWidgetUpdater.ACTION_PLAY_PAUSE ->
                    MusicPlayerEngine.togglePlayback()
                com.visionmusic.app.widget.MusicWidgetUpdater.ACTION_NEXT ->
                    MusicPlayerEngine.skipNext()
                com.visionmusic.app.widget.MusicWidgetUpdater.ACTION_PREV ->
                    MusicPlayerEngine.skipPrevious()
                com.visionmusic.app.widget.MusicWidgetUpdater.ACTION_TOGGLE_LIKE -> {
                    val active = MusicPlayerEngine.currentSong
                    if (active != null) {
                        MusicPlayerEngine.toggleLike(active.id, active)
                    }
                }
            }
            com.visionmusic.app.widget.MusicWidgetUpdater.updateAll(this)
        }
        return super.onStartCommand(intent, flags, startId)
    }

    private fun ensureWidgetForegroundNotification() {
        ensureNotificationChannel()
        val song = MusicPlayerEngine.currentSong
        val launchIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(com.visionmusic.app.widget.MusicWidgetUpdater.EXTRA_OPEN_NOW_PLAYING, true)
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_vision)
            .setContentTitle(song?.title?.takeIf { it.isNotBlank() } ?: getString(R.string.app_name))
            .setContentText(song?.artist?.takeIf { it.isNotBlank() } ?: "Starting playback…")
            .setContentIntent(launchIntent)
            .setSilent(true)
            .setOngoing(true)
            .build()
        runCatching { startForeground(WIDGET_FGS_NOTIFICATION_ID, notification) }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = mediaSession

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Save current song & position first, then stop both decks and dismiss notification
        // cleanly when the user swipes the app away from Recents.
        MusicPlayerEngine.persistSession()
        MusicPlayerEngine.cancelActiveMix()
        MusicPlayerEngine.player?.pause()
        MusicPlayerEngine.player?.stop()
        runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
        stopSelf()
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        mediaSession?.release()
        mediaSession = null
        MusicPlayerEngine.release()
        super.onDestroy()
    }

    companion object {
        const val CHANNEL_ID = "vision_music_playback"
        private const val WIDGET_FGS_NOTIFICATION_ID = 1001
    }
}
