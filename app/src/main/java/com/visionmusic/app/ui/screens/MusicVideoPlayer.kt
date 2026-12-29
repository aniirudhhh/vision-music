package com.visionmusic.app.ui.screens

import android.graphics.Matrix
import android.view.TextureView
import android.view.View
import androidx.annotation.OptIn
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.visionmusic.app.data.AudioStreamExtractor
import com.visionmusic.app.data.YouTubeMusicClient
import kotlinx.coroutines.delay
import kotlin.math.abs

private const val VIDEO_SEEK_DRIFT_MS = 450L
private const val VIDEO_IGNORE_DRIFT_MS = 35L
private const val VIDEO_SYNC_INTERVAL_MS = 250L
private const val VIDEO_SEEK_COOLDOWN_MS = 1_400L

// Persisted in-memory per session so reopening fullscreen starts edge-to-edge on frame 1 (zero letterbox flash!)
private val letterboxZoomCache = java.util.concurrent.ConcurrentHashMap<String, Float>()
private val videoAspectCache = java.util.concurrent.ConcurrentHashMap<String, Float>()

/**
 * BitChord-inspired silent music video renderer synced strictly to the main audio player's clock.
 *
 * - Main audio (JioSaavn 320 kbps or YouTube Music Opus) stays completely untouched & uninterrupted.
 * - A lightweight secondary ExoPlayer plays the muted video track (`volume = 0f`, audio disabled).
 * - Drift `> 450ms` seeks cleanly; small drift nudges speed (`0.96x`–`1.04x`) for seamless lip-sync.
 * - Immediately releases on toggle back to Audio or when the fullscreen player closes.
 */
@OptIn(UnstableApi::class)
@Composable
fun MusicVideoSurface(
    videoId: String,
    title: String,
    artist: String,
    isAlreadyVideo: Boolean,
    isPlaying: Boolean,
    audioPositionProvider: () -> Long,
    onLoadingChanged: (Boolean) -> Unit,
    onAspectChanged: (Float) -> Unit,
    onUnavailable: (String) -> Unit,
    onFirstFrameRendered: (String) -> Unit = {},
    maxHeight: Int = 720,
    playbackSpeed: Float = 1.0f,
    centerCrop: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val currentVideoId by rememberUpdatedState(videoId)
    val currentIsPlaying by rememberUpdatedState(isPlaying)
    val currentAudioPos by rememberUpdatedState(audioPositionProvider)
    val currentPlaybackSpeed by rememberUpdatedState(playbackSpeed)
    val currentOnUnavailable by rememberUpdatedState(onUnavailable)
    val currentOnFirstFrame by rememberUpdatedState(onFirstFrameRendered)
    val currentOnLoading by rememberUpdatedState(onLoadingChanged)
    val currentOnAspect by rememberUpdatedState(onAspectChanged)

    // Keyed to `videoPlayer` (NOT `videoId`) so the long-lived Player.Listener always mutates
    // the active state across track changes without needing to toggle Audio ↔ Video!
    val videoPlayer = remember(context) {
        val okHttpFactory = OkHttpDataSource.Factory(YouTubeMusicClient.mediaHttpClient)
        val chunkedFactory = com.visionmusic.app.player.ChunkedRangeDataSource.Factory(okHttpFactory)
        ExoPlayer.Builder(context.applicationContext)
            .setMediaSourceFactory(DefaultMediaSourceFactory(chunkedFactory))
            .build()
            .apply {
                volume = 0f
                trackSelectionParameters = trackSelectionParameters.buildUpon()
                    .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true)
                    .build()
            }
    }

    var firstFrameRendered by remember(videoPlayer) { mutableStateOf(false) }
    var firstFrameCount by remember(videoPlayer) { mutableIntStateOf(0) }
    var retryAttempt by remember(videoPlayer) { mutableIntStateOf(0) }
    var retryNonce by remember(videoPlayer) { mutableIntStateOf(0) }
    var textureViewRef by remember(videoPlayer) { mutableStateOf<TextureView?>(null) }

    LaunchedEffect(videoId) {
        retryAttempt = 0
        retryNonce = 0
    }
    var currentVideoAspect by remember(videoPlayer) { mutableStateOf(videoAspectCache[videoId] ?: (16f / 9f)) }
    var letterboxZoom by remember(videoPlayer) { mutableStateOf(letterboxZoomCache[videoId] ?: 1f) }

    fun applyCropTransform(view: TextureView?) {
        if (view == null || !centerCrop) {
            view?.setTransform(null)
            return
        }
        val vw = view.width.toFloat()
        val vh = view.height.toFloat()
        if (vw <= 0f || vh <= 0f || currentVideoAspect <= 0f) return
        val viewAspect = vw / vh
        val baseScaleX: Float
        val baseScaleY: Float
        if (currentVideoAspect > viewAspect) {
            baseScaleX = currentVideoAspect / viewAspect
            baseScaleY = 1f
        } else {
            baseScaleX = 1f
            baseScaleY = viewAspect / currentVideoAspect
        }
        val zoom = letterboxZoom.coerceIn(1f, 1.55f)
        val matrix = Matrix().apply {
            setScale(baseScaleX * zoom, baseScaleY * zoom, vw / 2f, vh / 2f)
        }
        view.setTransform(matrix)
    }

    // Detects symmetric baked-in black letterbox bars (e.g. 2.39:1 cinemascope inside 16:9)
    // and zooms cleanly so the hero fills edge-to-edge with zero top/bottom black strips.
    fun detectLetterboxZoom(view: TextureView?): Float? {
        if (view == null || !centerCrop || !view.isAvailable) return null
        val bmp = runCatching { view.getBitmap(96, 54) }.getOrNull() ?: return null
        try {
            val w = bmp.width
            val h = bmp.height
            if (w < 16 || h < 16) return null
            val xStart = (w * 0.12f).toInt()
            val xEnd = (w * 0.88f).toInt()
            val sampleW = (xEnd - xStart).coerceAtLeast(1)

            fun rowIsBlack(y: Int): Boolean {
                var sum = 0
                var bright = 0
                for (x in xStart until xEnd) {
                    val p = bmp.getPixel(x, y)
                    val r = (p shr 16) and 0xFF
                    val g = (p shr 8) and 0xFF
                    val b = p and 0xFF
                    val luma = (r * 299 + g * 587 + b * 114) / 1000
                    sum += luma
                    if (luma > 34) bright++
                }
                val avg = sum / sampleW
                return avg < 16 && bright <= sampleW / 20
            }

            // Skip if the middle frame itself is pitch black (fade-in/out card)
            val midBlack = rowIsBlack(h / 2) && rowIsBlack(h / 3) && rowIsBlack((h * 2) / 3)
            if (midBlack) return null

            var top = 0
            while (top < h / 3 && rowIsBlack(top)) top++
            var bottom = 0
            while (bottom < h / 3 && rowIsBlack(h - 1 - bottom)) bottom++

            val barFrac = minOf(top, bottom).toFloat() / h.toFloat()
            val diffFrac = abs(top - bottom).toFloat() / h.toFloat()
            return if (barFrac in 0.04f..0.22f && diffFrac <= 0.06f) {
                // Tiny +0.02 overshoot hides any 1px anti-aliased edge
                (1f / (1f - 2f * (barFrac + 0.008f))).coerceIn(1f, 1.50f)
            } else {
                1f
            }
        } finally {
            bmp.recycle()
        }
    }

    DisposableEffect(videoPlayer) {
        val listener = object : Player.Listener {
            override fun onRenderedFirstFrame() {
                val activeId = videoPlayer.currentMediaItem?.mediaId?.takeIf { it.isNotBlank() } ?: currentVideoId
                android.util.Log.d("VisionVideo", "First video frame rendered for $activeId")
                firstFrameRendered = true
                firstFrameCount += 1
                AudioStreamExtractor.markVideoAvailable(activeId)
                currentOnLoading(false)
                currentOnFirstFrame(activeId)
            }

            override fun onVideoSizeChanged(videoSize: VideoSize) {
                val w = videoSize.width * videoSize.pixelWidthHeightRatio
                if (w > 0f && videoSize.height > 0) {
                    val aspect = (w / videoSize.height).coerceIn(0.6f, 2.6f)
                    currentVideoAspect = aspect
                    videoAspectCache[currentVideoId] = aspect
                    currentOnAspect(aspect)
                    textureViewRef?.post { applyCropTransform(textureViewRef) }
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                val failedId = videoPlayer.currentMediaItem?.mediaId?.takeIf { it.isNotBlank() } ?: return
                android.util.Log.w("VisionVideo", "Video playback error on $failedId: ${error.errorCodeName} - ${error.message}")
                if (failedId != currentVideoId) return

                val isRecoverable =
                    error.errorCode == PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS ||
                        error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT ||
                        error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ||
                        error.errorCode == PlaybackException.ERROR_CODE_IO_UNSPECIFIED

                // Auto-refresh expired/403 signed googlevideo URLs mid-stream instead of freezing!
                if (isRecoverable && retryAttempt < 2) {
                    android.util.Log.d("VisionVideo", "Recovering video $failedId (attempt ${retryAttempt + 1}) with fresh URL")
                    AudioStreamExtractor.invalidateVideo(failedId)
                    currentOnLoading(true)
                    retryAttempt += 1
                    retryNonce += 1
                    return
                }

                // Never poison a track that already rendered video frames cleanly.
                if (!isRecoverable && !firstFrameRendered) {
                    AudioStreamExtractor.markVideoUnavailable(failedId)
                }
                currentOnLoading(false)
                if (!firstFrameRendered) {
                    currentOnUnavailable(failedId)
                }
            }
        }
        videoPlayer.addListener(listener)
        onDispose {
            videoPlayer.removeListener(listener)
            videoPlayer.clearVideoTextureView(textureViewRef)
            videoPlayer.release()
        }
    }

    // Re-measure baked-in black bars shortly after each new video starts rendering
    LaunchedEffect(videoId, firstFrameCount, centerCrop) {
        if (!centerCrop || !firstFrameRendered) return@LaunchedEffect
        val view = textureViewRef ?: return@LaunchedEffect
        delay(380L)
        detectLetterboxZoom(view)?.let { zoom ->
            if (zoom > 1.02f) letterboxZoomCache[videoId] = zoom
            if (abs(zoom - letterboxZoom) > 0.02f) {
                letterboxZoom = zoom
                applyCropTransform(view)
                android.util.Log.d("VisionVideo", "Applied letterbox zoom=${"%.2f".format(zoom)}x for $videoId")
            }
        }
        // Second pass in case the intro began with a dark fade-in
        delay(2_200L)
        detectLetterboxZoom(view)?.let { zoom ->
            if (zoom > 1.02f) letterboxZoomCache[videoId] = zoom
            if (abs(zoom - letterboxZoom) > 0.02f) {
                letterboxZoom = zoom
                applyCropTransform(view)
                android.util.Log.d("VisionVideo", "Updated letterbox zoom=${"%.2f".format(zoom)}x for $videoId")
            }
        }
    }

    // Resolve the real Official Music Video (never a static square cover Art Track!)
    LaunchedEffect(videoId, maxHeight, retryNonce) {
        val isRetry = retryNonce > 0
        if (!isRetry) {
            firstFrameRendered = false
            letterboxZoom = letterboxZoomCache[videoId] ?: 1f
            currentVideoAspect = videoAspectCache[videoId] ?: (16f / 9f)
        }
        videoPlayer.stop()
        videoPlayer.clearMediaItems()
        textureViewRef?.post { applyCropTransform(textureViewRef) }
        currentOnLoading(true)
        if (isRetry) delay(450L)
        val stream = AudioStreamExtractor.resolveMusicVideoForSong(
            songId = videoId,
            title = title,
            artist = artist,
            isAlreadyVideo = isAlreadyVideo,
            maxHeight = maxHeight,
            skipCache = isRetry,
        )
        if (currentVideoId != videoId) return@LaunchedEffect
        if (stream == null) {
            currentOnLoading(false)
            currentOnUnavailable(videoId)
            return@LaunchedEffect
        }
        if (stream.width > 0 && stream.height > 0) {
            val aspect = (stream.width.toFloat() / stream.height.toFloat()).coerceIn(0.6f, 2.6f)
            currentVideoAspect = aspect
            currentOnAspect(aspect)
            textureViewRef?.post { applyCropTransform(textureViewRef) }
        }
        val startPos = currentAudioPos().coerceAtLeast(0L)
        val mediaItem = MediaItem.Builder()
            .setMediaId(videoId)
            .setUri(stream.url)
            .setMimeType(stream.mimeType)
            .build()
        videoPlayer.setMediaItem(mediaItem)
        videoPlayer.prepare()
        if (startPos > 0L) videoPlayer.seekTo(startPos)
        videoPlayer.playWhenReady = currentIsPlaying
    }

    // Keep picture locked to the main audio clock
    LaunchedEffect(videoId, videoPlayer) {
        var lastSeekAt = 0L
        while (true) {
            val shouldPlay = currentIsPlaying
            if (videoPlayer.playWhenReady != shouldPlay) {
                videoPlayer.playWhenReady = shouldPlay
            }
            // Never seek while STATE_BUFFERING — aborting in-flight chunks causes permanent freeze loops on slow networks.
            if (videoPlayer.playbackState == Player.STATE_READY) {
                val audioPos = currentAudioPos()
                val videoPos = videoPlayer.currentPosition
                val drift = audioPos - videoPos
                val now = System.currentTimeMillis()
                val baseSpeed = currentPlaybackSpeed.coerceIn(0.5f, 2.0f)
                when {
                    abs(drift) > VIDEO_SEEK_DRIFT_MS && now - lastSeekAt > VIDEO_SEEK_COOLDOWN_MS -> {
                        videoPlayer.seekTo(audioPos.coerceAtLeast(0L))
                        videoPlayer.playbackParameters = PlaybackParameters(baseSpeed)
                        lastSeekAt = now
                    }
                    abs(drift) > VIDEO_IGNORE_DRIFT_MS && shouldPlay -> {
                        val speed = (if (drift > 0L) baseSpeed * 1.04f else baseSpeed * 0.96f).coerceIn(0.45f, 2.15f)
                        if (videoPlayer.playbackParameters.speed != speed) {
                            videoPlayer.playbackParameters = PlaybackParameters(speed)
                        }
                    }
                    videoPlayer.playbackParameters.speed != baseSpeed -> {
                        videoPlayer.playbackParameters = PlaybackParameters(baseSpeed)
                    }
                }
            }
            delay(VIDEO_SYNC_INTERVAL_MS)
        }
    }

    val fadeAlpha by animateFloatAsState(
        targetValue = if (firstFrameRendered) 1f else 0f,
        animationSpec = tween(durationMillis = 280),
        label = "video_first_frame_fade",
    )

    AndroidView(
        modifier = modifier
            .fillMaxSize()
            .graphicsLayer { alpha = fadeAlpha },
        factory = { ctx ->
            TextureView(ctx).apply {
                isOpaque = false
                textureViewRef = this
                videoPlayer.setVideoTextureView(this)
                addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
                    applyCropTransform(v as? TextureView)
                }
            }
        },
        update = { view ->
            if (textureViewRef !== view) {
                textureViewRef = view
                videoPlayer.setVideoTextureView(view)
            }
            applyCropTransform(view)
        },
    )
}
