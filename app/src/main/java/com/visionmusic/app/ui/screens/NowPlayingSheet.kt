package com.visionmusic.app.ui.screens

import android.os.SystemClock
import android.view.HapticFeedbackConstants
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.visionmusic.app.R
import com.visionmusic.app.data.LyricLine
import com.visionmusic.app.data.LyricsClient
import com.visionmusic.app.data.MusicLibraryStore
import com.visionmusic.app.data.SongItem
import com.visionmusic.app.data.YouTubeMusicClient
import com.visionmusic.app.data.cleanArtistLabel
import com.visionmusic.app.data.formatMs
import com.visionmusic.app.player.MusicPlayerHost
import com.visionmusic.app.player.MusicRepeatMode
import com.visionmusic.app.ui.theme.ArtworkColorExtractor
import com.visionmusic.app.ui.components.AnimatedPlayingBars
import com.visionmusic.app.ui.components.MusicIcons
import com.visionmusic.app.ui.theme.RobotoCondensed
import com.visionmusic.app.ui.theme.VisionRadius
import com.visionmusic.app.ui.theme.visionPalette
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

private const val PANEL_TRAVEL_MS = 300
private const val SHEET_SNAP_STIFFNESS = 480f

/**
 * BitChord-matched full-screen Now Playing screen:
 * - Crossfading blurred artwork ambient wash
 * - Continuous shared-element artwork morph (`panelProgress` 0→1): the giant rounded cover
 *   smoothly shrinks & glides into the 54dp top-left header thumbnail for Lyrics & Up Next Queue
 * - Pull-up on artwork opens Queue; pull-down on artwork/handle dismisses with Apple Music spring
 * - Horizontal swipe on artwork slides the cover & skips Next / Previous
 * - BitChord `artScale` breathing (1.0f playing ↔ 0.86f paused)
 * - BitChord `ThinSlider` with travelling loading sheen & pinned center quality badge
 * - BitChord `TransportRow` (`74dp` play/pause, `44dp` skip) with spring bounce & press disc
 * - Synced LRCLIB lyrics + YouTube Music fallback with `DstIn` top/bottom fading edges
 */
@Composable
fun NowPlayingScreen(
    host: MusicPlayerHost,
    onClose: () -> Unit,
    onDragDismiss: () -> Unit = onClose,
    onOpenSongMenu: ((SongItem) -> Unit)? = null,
    onArtistClick: ((SongItem) -> Unit)? = null,
    onSaveQueueAsPlaylist: ((List<SongItem>) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val song = host.currentSong ?: return
    val palette = MaterialTheme.visionPalette
    val view = LocalView.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()

    // 0 = Artwork, 1 = Lyrics, 2 = Up Next Queue
    var activePane by remember { mutableIntStateOf(0) }
    var lastPanelPane by remember { mutableIntStateOf(2) }
    if (activePane != 0) lastPanelPane = activePane

    // Audio / Video preference persisted globally across tracks, closes & app restarts.
    // Initialize synchronously from persistent cache so video-less songs never flicker or reconnect on reopen.
    val wantVideoMode = host.preferVideoMode
    var videoLoading by remember(song.id) { mutableStateOf(false) }
    var videoFrameReady by remember(song.id) { mutableStateOf(false) }
    var videoAvailable by remember(song.id) {
        mutableStateOf(com.visionmusic.app.data.AudioStreamExtractor.peekVideoAvailable(song.id))
    }
    var videoUnavailableMsg by remember(song.id) { mutableStateOf<String?>(null) }
    var videoAspect by remember(song.id) { mutableFloatStateOf(16f / 9f) }

    LaunchedEffect(song.id, host.videoQualityMaxHeight, wantVideoMode) {
        val cached = com.visionmusic.app.data.AudioStreamExtractor.peekVideoAvailable(song.id)
        if (cached != null) {
            videoAvailable = cached
            return@LaunchedEffect
        }
        // When Video mode is active, MusicVideoSurface itself resolves & reports availability
        // (avoiding duplicate concurrent network requests on every track transition).
        if (!wantVideoMode) {
            kotlinx.coroutines.delay(350L)
            val available = com.visionmusic.app.data.AudioStreamExtractor.checkVideoAvailable(
                songId = song.id,
                title = song.title,
                artist = song.artist,
                isAlreadyVideo = song.isVideo,
                maxHeight = host.videoQualityMaxHeight,
            )
            if (host.currentSong?.id == song.id) {
                videoAvailable = available
            }
        }
    }
    // Never keep trying video on the next song when the current song has no video available.
    LaunchedEffect(song.id, wantVideoMode, videoAvailable) {
        if (wantVideoMode && videoAvailable == false) {
            host.preferVideoMode = false
        }
    }

    val showVideoMode = wantVideoMode && videoAvailable == true
    LaunchedEffect(videoUnavailableMsg) {
        if (videoUnavailableMsg != null) {
            kotlinx.coroutines.delay(2_200L)
            videoUnavailableMsg = null
        }
    }

    var isScrubbing by remember { mutableStateOf(false) }
    var scrubFrac by remember { mutableFloatStateOf(0f) }
    var optimisticSeekMs by remember(song.id) { mutableStateOf<Long?>(null) }
    var optimisticSeekAtMs by remember(song.id) { mutableStateOf(0L) }
    LaunchedEffect(host.positionMs, optimisticSeekMs) {
        val target = optimisticSeekMs ?: return@LaunchedEffect
        if (abs(host.positionMs - target) < 1_500L || System.currentTimeMillis() - optimisticSeekAtMs > 1_400L) {
            optimisticSeekMs = null
        }
    }

    // Continuous shared-element panel progress: 0f = full artwork, 1f = compact header + Lyrics/Queue
    val panelProgress = remember { Animatable(0f) }
    val dragOffsetY = remember { Animatable(0f) }
    LaunchedEffect(activePane) {
        if (activePane != 0 && dragOffsetY.value != 0f) {
            dragOffsetY.snapTo(0f)
        }
        val target = if (activePane == 0) 0f else 1f
        val dist = abs(target - panelProgress.value)
        if (dist > 0.001f) {
            panelProgress.animateTo(
                targetValue = target,
                animationSpec = tween(
                    durationMillis = (PANEL_TRAVEL_MS * dist).roundToInt().coerceAtLeast(160),
                    easing = FastOutSlowInEasing,
                ),
            )
        }
    }

    // Sheet vertical dismiss spring (critically damped, matching BitChord's PlayerSheetMotion)
    var sheetHeightPx by remember { mutableFloatStateOf(2200f) }

    fun dismissSmoothlyFromDrag() {
        scope.launch {
            val remaining = (1f - (dragOffsetY.value / sheetHeightPx.coerceAtLeast(1f))).coerceIn(0.15f, 1f)
            dragOffsetY.animateTo(
                targetValue = sheetHeightPx,
                animationSpec = tween(
                    durationMillis = (190 * remaining).roundToInt().coerceAtLeast(85),
                    easing = FastOutSlowInEasing,
                ),
            )
            onDragDismiss()
        }
    }

    // Horizontal swipe-to-skip artwork spring
    val swipeX = remember { Animatable(0f) }
    val swipeThresholdPx = with(density) { 82.dp.toPx() }
    var lastSkipDir by remember { mutableIntStateOf(1) } // +1 next, -1 prev

    // Live multi-source lyrics state (BiniLyrics / LyricsPlus / LRCLIB -> YouTube Music plain fallback)
    var lyricsForId by remember { mutableStateOf<String?>(null) }
    var lyricsLoading by remember { mutableStateOf(false) }
    var syncedLines by remember { mutableStateOf<List<LyricLine>>(emptyList()) }
    var plainLines by remember { mutableStateOf<List<String>>(emptyList()) }
    var lyricsSourceLabel by remember { mutableStateOf("") }
    var lyricsOffsetMs by remember(song.id) { mutableLongStateOf(MusicLibraryStore.getLyricsOffsetMs(song.id)) }
    var lyricClockMs by remember(song.id) { mutableLongStateOf(host.positionMs) }
    val lyricsListState = rememberLazyListState()

    val hasWordSync = remember(syncedLines) { syncedLines.any { it.words.isNotEmpty() } }

    LaunchedEffect(song.id) {
        if (lyricsForId != song.id) {
            syncedLines = emptyList()
            plainLines = emptyList()
            lyricsSourceLabel = ""
            lyricsForId = null
        }
        // Reset horizontal swipe gently when song changes
        swipeX.snapTo(0f)
    }

    LaunchedEffect(song.id, activePane) {
        if (activePane != 1 || lyricsForId == song.id) return@LaunchedEffect
        lyricsLoading = true
        val targetId = song.id
        val durSec = (host.durationMs / 1000L).takeIf { it > 0L } ?: song.durationSec
        val lrcResult = LyricsClient.fetchLyrics(
            videoId = targetId,
            title = song.title,
            author = song.artist,
            durationSec = durSec,
        )
        if (song.id != targetId) return@LaunchedEffect
        if (lrcResult != null && !lrcResult.isEmpty) {
            syncedLines = lrcResult.synced
            plainLines = lrcResult.plain
            lyricsSourceLabel = when {
                lrcResult.isWordSynced -> "Word-synced · ${lrcResult.source}"
                lrcResult.isSynced -> "Synced · ${lrcResult.source}"
                else -> "Lyrics · ${lrcResult.source}"
            }
        } else if (host.fallbackYouTubeLyrics) {
            val ytLines = YouTubeMusicClient.fetchNativeYouTubeLyrics(targetId)
            if (song.id != targetId) return@LaunchedEffect
            syncedLines = emptyList()
            plainLines = ytLines
            lyricsSourceLabel = if (ytLines.isNotEmpty()) "Lyrics · YouTube Music" else ""
        } else {
            syncedLines = emptyList()
            plainLines = emptyList()
            lyricsSourceLabel = ""
        }
        lyricsForId = targetId
        lyricsLoading = false
    }

    // Smooth ~30 FPS local clock ONLY while Lyrics pane is open on a word-synced track
    LaunchedEffect(song.id, activePane, hasWordSync, host.isPlaying, host.playbackSpeed, host.positionMs) {
        lyricClockMs = host.positionMs
        if (activePane != 1 || !hasWordSync || !host.isPlaying) return@LaunchedEffect
        val anchorPos = host.positionMs
        val anchorRealtime = SystemClock.elapsedRealtime()
        val speed = host.playbackSpeed.coerceIn(0.5f, 2.0f)
        while (true) {
            delay(33L)
            val elapsed = ((SystemClock.elapsedRealtime() - anchorRealtime) * speed).toLong()
            lyricClockMs = (anchorPos + elapsed).coerceAtLeast(0L)
        }
    }

    val effectiveLyricPosMs = if (hasWordSync && activePane == 1 && host.isPlaying) {
        lyricClockMs + 180L + lyricsOffsetMs
    } else {
        host.positionMs + 180L + lyricsOffsetMs
    }

    val activeLyricIndex = remember(syncedLines, effectiveLyricPosMs) {
        if (syncedLines.isEmpty()) -1
        else {
            var idx = -1
            for (i in syncedLines.indices) {
                if (syncedLines[i].timeMs <= effectiveLyricPosMs) idx = i else break
            }
            idx
        }
    }

    LaunchedEffect(activeLyricIndex, activePane, host.autoScrollLyrics) {
        if (host.autoScrollLyrics && activePane == 1 && activeLyricIndex >= 0 && syncedLines.isNotEmpty()) {
            // `contentPadding.top` is already set to half viewport height (`centerPad`), so
            // `scrollOffset = 0` places the active line right at vertical center.
            lyricsListState.animateScrollToItem(index = activeLyricIndex, scrollOffset = 0)
        }
    }

    BackHandler {
        if (activePane != 0) activePane = 0 else onClose()
    }

    val duration = host.durationMs.coerceAtLeast(1L)
    val effectivePosMs = optimisticSeekMs ?: host.positionMs
    val currentFrac = if (isScrubbing) scrubFrac else (effectivePosMs.toFloat() / duration.toFloat()).coerceIn(0f, 1f)
    val displayPosMs = if (isScrubbing) (scrubFrac * duration).toLong() else effectivePosMs
    val remainingMs = (duration - displayPosMs).coerceAtLeast(0L)
    val liked = host.isLiked(song.id)

    val heroArtUrl = remember(song.artworkUrl) {
        YouTubeMusicClient.upscaleHeroArt(song.artworkUrl, isArtist = false)
    }
    val isWideArt = remember(song.artworkUrl, song.isVideo) {
        YouTubeMusicClient.isWideThumbnail(song.artworkUrl, song.isVideo)
    }

    // BitChord breathing artwork scale (1.0f playing ↔ 0.86f paused)
    val artScale by animateFloatAsState(
        targetValue = if (host.isPlaying || host.isLoading) 1f else 0.86f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioLowBouncy,
            stiffness = Spring.StiffnessLow,
        ),
        label = "bitchord_art_scale",
    )

    // Spring feedback for skip & play/pause buttons
    val playPulse = remember { Animatable(1f) }
    val prevNudge = remember { Animatable(0f) }
    val nextNudge = remember { Animatable(0f) }

    Box(
        modifier = modifier
            .fillMaxSize()
            .onSizeChanged { if (it.height > 0) sheetHeightPx = it.height.toFloat() }
            .graphicsLayer {
                translationY = dragOffsetY.value.coerceAtLeast(0f)
            }
            .background(Color.Black)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {},
            ),
    ) {
        // Pre-blurred 96×96 backdrop cached once per track -> zero live RenderEffect blur cost at 120 FPS!
        val backdropContext = LocalContext.current
        var blurredBackdrop by remember(heroArtUrl) {
            mutableStateOf(ArtworkColorExtractor.peekBlurredBackdrop(heroArtUrl))
        }
        LaunchedEffect(heroArtUrl) {
            if (blurredBackdrop == null) {
                blurredBackdrop = ArtworkColorExtractor.loadBlurredBackdrop(backdropContext, heroArtUrl)
            }
        }
        val backdropScrim = remember {
            Brush.verticalGradient(
                0f to Color.Black.copy(alpha = 0.24f),
                0.45f to Color.Black.copy(alpha = 0.44f),
                1f to Color.Black.copy(alpha = 0.88f),
            )
        }
        Crossfade(
            targetState = blurredBackdrop,
            animationSpec = tween(durationMillis = 550, easing = FastOutSlowInEasing),
            label = "player_bg_crossfade",
        ) { bmp ->
            if (bmp != null) {
                Image(
                    bitmap = bmp,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                    alpha = 0.64f,
                )
            }
        }
        Box(modifier = Modifier.fillMaxSize().background(backdropScrim))

        // Full-bleed edge-to-edge top video hero banner with a silky GPU-masked backdrop feather
        // (uses the exact same pre-blurred ImageBitmap so there is ZERO hard line and ZERO live blur lag).
        val showHeroVideo = showVideoMode && activePane == 0
        // Keep the screen awake strictly while an actual video frame is actively playing on screen.
        val shouldKeepScreenOn = showHeroVideo && videoFrameReady && host.isPlaying && host.keepScreenOnVideo
        DisposableEffect(view, shouldKeepScreenOn) {
            view.keepScreenOn = shouldKeepScreenOn
            onDispose { view.keepScreenOn = false }
        }
        AnimatedVisibility(
            visible = showHeroVideo,
            enter = fadeIn(tween(320, easing = FastOutSlowInEasing)),
            exit = fadeOut(tween(260, easing = FastOutSlowInEasing)),
            modifier = Modifier.fillMaxSize(),
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                // Sharp video layer extended to 56% height so its hard edge sits 100% beneath the feathered mask
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .fillMaxHeight(0.56f)
                        .align(Alignment.TopCenter),
                ) {
                    // Cached thumbnail immediately visible underneath; high-res artwork sharpens on top
                    AsyncImage(
                        model = song.artworkUrl,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                    AsyncImage(
                        model = remember(heroArtUrl, song.artworkUrl) {
                            ImageRequest.Builder(backdropContext)
                                .data(heroArtUrl)
                                .placeholderMemoryCacheKey(song.artworkUrl)
                                .crossfade(false)
                                .build()
                        },
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                    MusicVideoSurface(
                        videoId = song.id,
                        title = song.title,
                        artist = song.artist,
                        isAlreadyVideo = song.isVideo,
                        isPlaying = host.isPlaying,
                        audioPositionProvider = { host.positionMs },
                        onLoadingChanged = { videoLoading = it },
                        onAspectChanged = { videoAspect = it },
                        onFirstFrameRendered = { renderedId ->
                            if (renderedId == song.id) {
                                videoFrameReady = true
                                videoAvailable = true
                                videoLoading = false
                                videoUnavailableMsg = null
                            }
                        },
                        onUnavailable = { failedId ->
                            if (failedId == song.id && !videoFrameReady) {
                                com.visionmusic.app.data.AudioStreamExtractor.markVideoUnavailable(failedId)
                                videoAvailable = false
                                videoLoading = false
                                videoUnavailableMsg = "No video available"
                            }
                        },
                        maxHeight = host.videoQualityMaxHeight,
                        playbackSpeed = host.playbackSpeed,
                        centerCrop = true,
                        modifier = Modifier.fillMaxSize(),
                    )
                    // Gentle top scrim so status bar, drag handle & Audio/Video pill stay crisp
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(124.dp)
                            .align(Alignment.TopCenter)
                            .background(
                                Brush.verticalGradient(
                                    0f to Color.Black.copy(alpha = 0.46f),
                                    1f to Color.Transparent,
                                ),
                            ),
                    )
                }

                // Pure-Compose pre-blurred backdrop overlay feathered with smoothstep DstIn alpha mask
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                        .drawWithContent {
                            drawContent()
                            drawRect(
                                brush = Brush.verticalGradient(
                                    0.00f to Color.Transparent,
                                    0.24f to Color.Transparent,
                                    0.31f to Color.Black.copy(alpha = 0.05f),
                                    0.37f to Color.Black.copy(alpha = 0.16f),
                                    0.43f to Color.Black.copy(alpha = 0.38f),
                                    0.48f to Color.Black.copy(alpha = 0.66f),
                                    0.52f to Color.Black.copy(alpha = 0.88f),
                                    0.55f to Color.Black.copy(alpha = 0.98f),
                                    0.56f to Color.Black,
                                    1.00f to Color.Black,
                                ),
                                blendMode = BlendMode.DstIn,
                            )
                        },
                ) {
                    Box(modifier = Modifier.fillMaxSize().background(Color.Black))
                    blurredBackdrop?.let { bmp ->
                        Image(
                            bitmap = bmp,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                            alpha = 0.64f,
                        )
                    }
                    Box(modifier = Modifier.fillMaxSize().background(backdropScrim))
                }
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // 1. Swipe-down handle strip (matches BitChord's DISMISS_STRIP_HEIGHT)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(30.dp)
                    .pointerInput(Unit) {
                        detectVerticalDragGestures(
                            onDragEnd = {
                                if (dragOffsetY.value > 160f) {
                                    dismissSmoothlyFromDrag()
                                } else {
                                    scope.launch {
                                        dragOffsetY.animateTo(
                                            0f,
                                            spring(Spring.DampingRatioNoBouncy, SHEET_SNAP_STIFFNESS),
                                        )
                                    }
                                }
                            },
                            onDragCancel = {
                                scope.launch {
                                    dragOffsetY.animateTo(
                                        0f,
                                        spring(Spring.DampingRatioNoBouncy, SHEET_SNAP_STIFFNESS),
                                    )
                                }
                            },
                            onVerticalDrag = { _, delta ->
                                val next = (dragOffsetY.value + delta).coerceAtLeast(0f)
                                scope.launch { dragOffsetY.snapTo(next) }
                            },
                        )
                    }
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onClose,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .width(38.dp)
                        .height(4.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.38f)),
                )
            }

            // 2. Shared-element morphing stage: full Artwork/Video ↔ compact 54dp Header + Lyrics / Queue
            BoxWithConstraints(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) {
                val p = panelProgress.value.coerceIn(0f, 1f)
                val fullPadH = 26.dp
                val compactPadH = 24.dp
                val headerTopPad = 6.dp
                val compactThumb = 54.dp

                // Animate smoothly between square artwork and 16:9 video framing
                val targetHeightRatio = when {
                    showVideoMode -> (1f / videoAspect).coerceIn(0.50f, 1.0f)
                    isWideArt -> 9f / 16f
                    else -> 1f
                }
                val artHeightRatio by animateFloatAsState(
                    targetValue = targetHeightRatio,
                    animationSpec = spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMediumLow),
                    label = "art_video_aspect",
                )

                val switcherTopGap = 6.dp
                val switcherHeight = 36.dp
                val switcherToArtGap = 16.dp
                val minArtTop = switcherTopGap + switcherHeight + switcherToArtGap

                // Compute start (full artwork/video) & end (compact top-left header thumb) geometry
                val fullArtW = (maxWidth - fullPadH * 2).coerceAtLeast(120.dp)
                val maxArtH = (maxHeight - minArtTop - 18.dp).coerceAtLeast(120.dp)
                val fullArtH = (fullArtW * artHeightRatio).coerceAtMost(maxArtH)
                val compactThumbW = if (isWideArt || showVideoMode) 78.dp else compactThumb
                val compactThumbH = compactThumb

                val startX = (maxWidth - fullArtW) / 2f
                val startY = (minArtTop + (maxArtH - fullArtH) * 0.42f).coerceAtLeast(minArtTop)
                val endX = compactPadH
                val endY = headerTopPad

                val curX = lerp(startX, endX, p)
                val curY = lerp(startY, endY, p)
                val curW = lerp(fullArtW, compactThumbW, p)
                val curH = lerp(fullArtH, compactThumbH, p)
                val curRadius = lerp(16.dp, 10.dp, p)
                val curScale = lerpFloat(artScale, 1f, p)
                val curSwipeX = swipeX.value * (1f - p)

                // Monochrome Audio | Video segmented switcher above the artwork
                val switcherAlpha = (1f - p * 2.2f).coerceIn(0f, 1f)
                if (switcherAlpha > 0.02f) {
                    Column(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = switcherTopGap)
                            .graphicsLayer {
                                alpha = switcherAlpha
                                translationY = with(density) { (1f - switcherAlpha) * -10.dp.toPx() }
                            },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        AudioVideoSwitcher(
                            isVideo = showVideoMode,
                            videoAvailable = videoAvailable != false,
                            isLoadingVideo = videoLoading,
                            onSelect = { wantVideo ->
                                if (wantVideo && videoAvailable == false) {
                                    if (host.hapticsEnabled) runCatching { view.performHapticFeedback(HapticFeedbackConstants.TEXT_HANDLE_MOVE) }
                                    videoUnavailableMsg = "No video available"
                                    return@AudioVideoSwitcher
                                }
                                if (wantVideo != host.preferVideoMode) {
                                    if (host.hapticsEnabled) runCatching { view.performHapticFeedback(HapticFeedbackConstants.TEXT_HANDLE_MOVE) }
                                    videoUnavailableMsg = null
                                    host.preferVideoMode = wantVideo
                                    if (!wantVideo) videoLoading = false
                                }
                            },
                        )
                        val showUnavailableBanner = !videoFrameReady && !videoLoading && !showHeroVideo
                        if (showUnavailableBanner) {
                            videoUnavailableMsg?.let { msg ->
                                Text(
                                    text = msg,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White.copy(alpha = 0.62f),
                                )
                            }
                        }
                    }
                }

                // A. Compact top header text & Like/More buttons (fade/glide in as artwork shrinks to left)
                if (p > 0.05f) {
                    val headerAlpha = ((p - 0.18f) / 0.82f).coerceIn(0f, 1f)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(
                                start = endX + compactThumbW + 14.dp,
                                end = compactPadH,
                                top = headerTopPad,
                            )
                            .height(compactThumbH)
                            .graphicsLayer {
                                alpha = headerAlpha
                                translationY = with(density) { (1f - headerAlpha) * 14.dp.toPx() }
                            },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(1.dp),
                        ) {
                            Text(
                                text = song.title,
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontFamily = RobotoCondensed,
                                    fontSize = 19.sp,
                                    fontWeight = FontWeight.Bold,
                                ),
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable(enabled = onArtistClick != null && song.artist.isNotBlank()) {
                                        onArtistClick?.invoke(song)
                                    },
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = cleanArtistLabel(song.artist),
                                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
                                    color = Color.White.copy(alpha = 0.72f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false),
                                )
                                if (onArtistClick != null && song.artist.isNotBlank()) {
                                    Icon(
                                        imageVector = MusicIcons.ChevronRight,
                                        contentDescription = "Go to artist",
                                        tint = Color.White.copy(alpha = 0.50f),
                                        modifier = Modifier.size(14.dp),
                                    )
                                }
                            }
                        }
                        RoundGlassIconBtn(
                            icon = MusicIcons.Heart,
                            contentDescription = if (liked) "Unlike" else "Like",
                            tint = if (liked) palette.danger else Color.White,
                            size = 34.dp,
                            iconSize = 17.dp,
                            onClick = {
                                if (host.hapticsEnabled) runCatching { view.performHapticFeedback(HapticFeedbackConstants.TEXT_HANDLE_MOVE) }
                                host.toggleLike(song.id)
                            },
                        )
                        RoundGlassIconBtn(
                            icon = MusicIcons.MoreVertical,
                            contentDescription = "Song options",
                            tint = Color.White,
                            size = 34.dp,
                            iconSize = 17.dp,
                            onClick = {
                                if (onOpenSongMenu != null) onOpenSongMenu(song) else activePane = 2
                            },
                        )
                    }
                }

                // B. Lyrics / Up Next Queue panel sliding up right under the morphed header
                if (p > 0.05f) {
                    val panelAlpha = ((p - 0.15f) / 0.85f).coerceIn(0f, 1f)
                    val panelTop = headerTopPad + compactThumbH + 14.dp
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(top = panelTop)
                            .graphicsLayer {
                                alpha = panelAlpha
                                translationY = with(density) { (1f - panelAlpha) * 28.dp.toPx() }
                                compositingStrategy = CompositingStrategy.Offscreen
                            }
                            .drawWithContent {
                                drawContent()
                                drawRect(
                                    brush = Brush.verticalGradient(
                                        0.00f to Color.Transparent,
                                        0.07f to Color.Black,
                                        0.92f to Color.Black,
                                        1.00f to Color.Transparent,
                                    ),
                                    blendMode = BlendMode.DstIn,
                                )
                            },
                    ) {
                        when (lastPanelPane) {
                            1 -> LyricsPane(
                                isLoading = lyricsLoading,
                                syncedLines = syncedLines,
                                plainLines = plainLines,
                                activeIndex = activeLyricIndex,
                                effectivePosMs = effectiveLyricPosMs,
                                offsetMs = lyricsOffsetMs,
                                sourceLabel = lyricsSourceLabel,
                                listState = lyricsListState,
                                onAdjustOffset = { deltaMs ->
                                    if (host.hapticsEnabled) runCatching { view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK) }
                                    val next = if (deltaMs == 0L) 0L else (lyricsOffsetMs + deltaMs).coerceIn(-5_000L, 5_000L)
                                    lyricsOffsetMs = next
                                    MusicLibraryStore.setLyricsOffsetMs(song.id, next)
                                },
                                onSeekTo = { timeMs ->
                                    if (host.tapLyricsToSeek) {
                                        if (host.hapticsEnabled) runCatching { view.performHapticFeedback(HapticFeedbackConstants.TEXT_HANDLE_MOVE) }
                                        host.seekTo((timeMs - lyricsOffsetMs).coerceAtLeast(0L))
                                    }
                                },
                            )
                            else -> QueuePane(
                                host = host,
                                onTrackClick = { idx -> host.playAtIndex(idx) },
                                onRemoveClick = { idx -> host.removeFromQueue(idx) },
                                onMoveItem = { from, to -> host.moveQueueItem(from, to) },
                                onSaveQueue = if (onSaveQueueAsPlaylist != null && host.queue.isNotEmpty()) {
                                    { onSaveQueueAsPlaylist(host.queue) }
                                } else null,
                                onClearUpcoming = { host.clearQueue() },
                            )
                        }
                    }
                }

                // C. The morphing Artwork Sleeve (fades smoothly into full-bleed top video hero)
                val artElevation = lerp(28.dp, 8.dp, p)
                val artworkAlpha by animateFloatAsState(
                    targetValue = if (showHeroVideo) 0f else 1f,
                    animationSpec = tween(durationMillis = 260, easing = FastOutSlowInEasing),
                    label = "artwork_video_crossfade",
                )
                Box(
                    modifier = Modifier
                        .offset { IntOffset(curX.roundToPx(), curY.roundToPx()) }
                        .size(width = curW, height = curH)
                        .graphicsLayer {
                            alpha = artworkAlpha
                            scaleX = curScale
                            scaleY = curScale
                            translationX = curSwipeX
                            rotationZ = (curSwipeX / 90f).coerceIn(-6f, 6f)
                        }
                        .shadow(
                            elevation = artElevation,
                            shape = RoundedCornerShape(curRadius),
                            ambientColor = Color.Black.copy(alpha = 0.65f),
                            spotColor = Color.Black.copy(alpha = 0.65f),
                        )
                        .clip(RoundedCornerShape(curRadius))
                        .background(Color(0xFF141418))
                        .border(0.75.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(curRadius))
                        .pointerInput(activePane, host.canSkipNext, host.canSkipPrevious) {
                            if (activePane == 0) {
                                detectHorizontalDragGestures(
                                    onDragEnd = {
                                        val dx = swipeX.value
                                        when {
                                            dx < -swipeThresholdPx && host.canSkipNext -> {
                                                lastSkipDir = 1
                                                if (host.hapticsEnabled) runCatching { view.performHapticFeedback(HapticFeedbackConstants.TEXT_HANDLE_MOVE) }
                                                scope.launch {
                                                    swipeX.animateTo(-size.width.toFloat(), tween(180))
                                                    host.skipNext()
                                                    swipeX.snapTo(size.width * 0.45f)
                                                    swipeX.animateTo(0f, spring(0.82f, Spring.StiffnessMediumLow))
                                                }
                                            }
                                            dx > swipeThresholdPx && host.canSkipPrevious -> {
                                                lastSkipDir = -1
                                                if (host.hapticsEnabled) runCatching { view.performHapticFeedback(HapticFeedbackConstants.TEXT_HANDLE_MOVE) }
                                                scope.launch {
                                                    swipeX.animateTo(size.width.toFloat(), tween(180))
                                                    host.skipPrevious()
                                                    swipeX.snapTo(-size.width * 0.45f)
                                                    swipeX.animateTo(0f, spring(0.82f, Spring.StiffnessMediumLow))
                                                }
                                            }
                                            else -> {
                                                scope.launch {
                                                    swipeX.animateTo(0f, spring(0.78f, Spring.StiffnessMediumLow))
                                                }
                                            }
                                        }
                                    },
                                    onDragCancel = {
                                        scope.launch { swipeX.animateTo(0f, spring(0.78f, Spring.StiffnessMediumLow)) }
                                    },
                                    onHorizontalDrag = { change, dragAmount ->
                                        change.consume()
                                        val next = (swipeX.value + dragAmount).coerceIn(-size.width * 0.85f, size.width * 0.85f)
                                        scope.launch { swipeX.snapTo(next) }
                                    },
                                )
                            }
                        }
                        .pointerInput(activePane) {
                            if (activePane == 0) {
                                detectVerticalDragGestures(
                                    onDragEnd = {
                                        when {
                                            dragOffsetY.value > 130f -> dismissSmoothlyFromDrag()
                                            else -> scope.launch {
                                                dragOffsetY.animateTo(
                                                    0f,
                                                    spring(Spring.DampingRatioNoBouncy, SHEET_SNAP_STIFFNESS),
                                                )
                                            }
                                        }
                                    },
                                    onDragCancel = {
                                        scope.launch {
                                            dragOffsetY.animateTo(
                                                0f,
                                                spring(Spring.DampingRatioNoBouncy, SHEET_SNAP_STIFFNESS),
                                            )
                                        }
                                    },
                                    onVerticalDrag = { _, delta ->
                                        if (delta < -22f && dragOffsetY.value <= 4f) {
                                            // Pull up on artwork opens Up Next Queue just like BitChord!
                                            activePane = 2
                                        } else {
                                            val next = (dragOffsetY.value + delta).coerceAtLeast(0f)
                                            scope.launch { dragOffsetY.snapTo(next) }
                                        }
                                    },
                                )
                            }
                        }
                        .clickable(enabled = activePane != 0) { activePane = 0 },
                ) {
                    // Instant cached thumbnail underneath (eliminates blank white/black flash on open & wake)
                    if (song.artworkUrl.isNotBlank() && song.artworkUrl != heroArtUrl) {
                        AsyncImage(
                            model = song.artworkUrl,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                    AsyncImage(
                        model = remember(heroArtUrl, song.artworkUrl) {
                            ImageRequest.Builder(backdropContext)
                                .data(heroArtUrl)
                                .placeholderMemoryCacheKey(song.artworkUrl)
                                .crossfade(false)
                                .build()
                        },
                        contentDescription = song.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }

            // 3. Controls dock (grounded at the bottom with BitChord proportions & spacing)
            val infoCollapse = (1f - panelProgress.value * 1.4f).coerceIn(0f, 1f)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 26.dp),
            ) {
                // Full song title/artist row (fades smoothly into the morphed top header when Lyrics/Queue open)
                if (infoCollapse > 0.02f) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = (20.dp * infoCollapse))
                            .graphicsLayer {
                                alpha = infoCollapse
                                translationY = with(density) { (1f - infoCollapse) * -12.dp.toPx() }
                            }
                            .height(60.dp * infoCollapse),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        AnimatedContent(
                            targetState = song,
                            contentKey = { it.id },
                            transitionSpec = {
                                val enter = slideInHorizontally(tween(260, easing = FastOutSlowInEasing)) { w ->
                                    if (lastSkipDir >= 0) w / 5 else -w / 5
                                } + fadeIn(tween(220))
                                val exit = slideOutHorizontally(tween(200, easing = FastOutSlowInEasing)) { w ->
                                    if (lastSkipDir >= 0) -w / 5 else w / 5
                                } + fadeOut(tween(150))
                                enter togetherWith exit
                            },
                            modifier = Modifier.weight(1f),
                            label = "song_info_slide",
                        ) { shown ->
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = shown.title,
                                    style = MaterialTheme.typography.headlineLarge.copy(
                                        fontFamily = RobotoCondensed,
                                        fontSize = 24.sp,
                                        fontWeight = FontWeight.Bold,
                                    ),
                                    color = Color.White,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Row(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable(enabled = onArtistClick != null && shown.artist.isNotBlank()) {
                                            onArtistClick?.invoke(shown)
                                        }
                                        .padding(vertical = 1.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = cleanArtistLabel(shown.artist),
                                        style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.5.sp),
                                        color = Color.White.copy(alpha = 0.74f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false),
                                    )
                                    if (onArtistClick != null && shown.artist.isNotBlank()) {
                                        Icon(
                                            imageVector = MusicIcons.ChevronRight,
                                            contentDescription = "Go to artist",
                                            tint = Color.White.copy(alpha = 0.54f),
                                            modifier = Modifier.size(16.dp),
                                        )
                                    }
                                }
                                host.errorMsg?.let { err ->
                                    Text(err, style = MaterialTheme.typography.bodySmall, color = palette.danger, maxLines = 1)
                                }
                            }
                        }

                        RoundGlassIconBtn(
                            icon = MusicIcons.Heart,
                            contentDescription = if (liked) "Unlike" else "Like",
                            tint = if (liked) palette.danger else Color.White,
                            size = 36.dp,
                            iconSize = 18.dp,
                            onClick = {
                                if (host.hapticsEnabled) runCatching { view.performHapticFeedback(HapticFeedbackConstants.TEXT_HANDLE_MOVE) }
                                host.toggleLike(song.id)
                            },
                        )
                        RoundGlassIconBtn(
                            icon = MusicIcons.MoreVertical,
                            contentDescription = "Song options",
                            tint = Color.White,
                            size = 36.dp,
                            iconSize = 18.dp,
                            onClick = {
                                if (onOpenSongMenu != null) onOpenSongMenu(song) else activePane = 2
                            },
                        )
                    }
                }

                // BitChord ThinSlider with animated travelling sheen while resolving/buffering
                ThinScrubber(
                    value = currentFrac,
                    loading = host.isLoading,
                    onValueChange = {
                        isScrubbing = true
                        scrubFrac = it
                    },
                    onValueChangeFinished = { frac ->
                        val targetMs = (frac * duration).toLong()
                        optimisticSeekMs = targetMs
                        optimisticSeekAtMs = System.currentTimeMillis()
                        host.seekTo(targetMs)
                        isScrubbing = false
                    },
                )

                // Timestamps pulled up snug beneath the capsule + pinned center quality badge
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .offset(y = (-5).dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = formatMs(displayPosMs),
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontFeatureSettings = "tnum",
                                fontSize = 11.5.sp,
                            ),
                            color = Color.White.copy(alpha = 0.56f),
                        )
                        Text(
                            text = if (host.showTotalDuration) formatMs(duration) else "-${formatMs(remainingMs)}",
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontFeatureSettings = "tnum",
                                fontSize = 11.5.sp,
                            ),
                            color = Color.White.copy(alpha = 0.56f),
                        )
                    }
                    if (host.autoMixShowIndicator && host.isMixing && host.mixStatusLabel.isNotBlank()) {
                        val isAiLocked = host.mixIsNeuralAligned
                        Row(
                            modifier = Modifier.align(Alignment.Center),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(if (isAiLocked) 5.dp else 4.dp)
                                    .clip(CircleShape)
                                    .background(if (isAiLocked) palette.accent else Color.White.copy(alpha = 0.6f)),
                            )
                            if (isAiLocked) {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(palette.accent.copy(alpha = 0.18f))
                                        .border(0.5.dp, palette.accent.copy(alpha = 0.55f), RoundedCornerShape(4.dp))
                                        .padding(horizontal = 4.dp, vertical = 1.dp),
                                ) {
                                    Text(
                                        text = "AI",
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontSize = 8.5.sp,
                                            fontWeight = FontWeight.Bold,
                                            letterSpacing = 0.5.sp,
                                        ),
                                        color = palette.accent,
                                    )
                                }
                            }
                            Text(
                                text = host.mixStatusLabel,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    letterSpacing = 0.7.sp,
                                ),
                                color = if (isAiLocked) palette.accent else Color.White.copy(alpha = 0.78f),
                            )
                        }
                    } else if (host.showQualityLabel && (host.audioQualityLabel.isNotBlank() || host.isLoading)) {
                        Text(
                            text = if (host.isLoading && host.audioQualityLabel.isBlank()) "LOADING…" else host.audioQualityLabel,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Medium,
                                letterSpacing = 0.6.sp,
                            ),
                            color = Color.White.copy(alpha = 0.46f),
                            modifier = Modifier.align(Alignment.Center),
                        )
                    }
                }

                Spacer(Modifier.height(18.dp))

                // BitChord TransportRow: filled rounded glyphs (sleek, never chunky outlines)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceAround,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TransportButton(
                        painter = painterResource(R.drawable.ic_player_previous),
                        contentDescription = "Previous",
                        iconSize = 36.dp,
                        touchSize = 64.dp,
                        enabled = host.canSkipPrevious,
                        nudgeX = prevNudge.value,
                        onClick = {
                            lastSkipDir = -1
                            if (host.hapticsEnabled) runCatching { view.performHapticFeedback(HapticFeedbackConstants.TEXT_HANDLE_MOVE) }
                            scope.launch {
                                prevNudge.snapTo(-8f)
                                prevNudge.animateTo(0f, spring(0.55f, Spring.StiffnessMedium))
                            }
                            host.skipPrevious()
                        },
                    )

                    val playInteraction = remember { MutableInteractionSource() }
                    val playPressed by playInteraction.collectIsPressedAsState()
                    val pressScale by animateFloatAsState(
                        targetValue = if (playPressed) 0.88f else 1f,
                        animationSpec = spring(0.7f, Spring.StiffnessMedium),
                        label = "play_press",
                    )
                    Box(
                        modifier = Modifier
                            .size(88.dp)
                            .clip(CircleShape)
                            .background(if (playPressed) Color.White.copy(alpha = 0.12f) else Color.Transparent)
                            .clickable(
                                interactionSource = playInteraction,
                                indication = null,
                            ) {
                                if (host.hapticsEnabled) runCatching { view.performHapticFeedback(HapticFeedbackConstants.TEXT_HANDLE_MOVE) }
                                scope.launch {
                                    playPulse.snapTo(0.80f)
                                    playPulse.animateTo(1f, spring(0.62f, 340f))
                                }
                                host.togglePlayback()
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (host.isLoading) {
                            CircularProgressIndicator(
                                color = Color.White,
                                strokeWidth = 2.5.dp,
                                modifier = Modifier.size(34.dp),
                            )
                        } else {
                            AnimatedContent(
                                targetState = host.isPlaying,
                                transitionSpec = {
                                    (scaleIn(spring(0.68f, 320f), initialScale = 0.65f) + fadeIn(tween(120))) togetherWith
                                        (scaleOut(tween(100), targetScale = 0.65f) + fadeOut(tween(100)))
                                },
                                label = "play_pause_morph",
                            ) { playing ->
                                Icon(
                                    painter = painterResource(
                                        if (playing) R.drawable.ic_player_pause else R.drawable.ic_player_play,
                                    ),
                                    contentDescription = if (playing) "Pause" else "Play",
                                    tint = Color.White,
                                    modifier = Modifier
                                        .size(56.dp)
                                        .graphicsLayer {
                                            val s = playPulse.value * pressScale
                                            scaleX = s
                                            scaleY = s
                                        },
                                )
                            }
                        }
                    }

                    TransportButton(
                        painter = painterResource(R.drawable.ic_player_next),
                        contentDescription = "Next",
                        iconSize = 36.dp,
                        touchSize = 64.dp,
                        enabled = host.canSkipNext,
                        nudgeX = nextNudge.value,
                        onClick = {
                            lastSkipDir = 1
                            if (host.hapticsEnabled) runCatching { view.performHapticFeedback(HapticFeedbackConstants.TEXT_HANDLE_MOVE) }
                            scope.launch {
                                nextNudge.snapTo(8f)
                                nextNudge.animateTo(0f, spring(0.55f, Spring.StiffnessMedium))
                            }
                            host.skipNext()
                        },
                    )
                }

                Spacer(Modifier.height(16.dp))

                // Balanced bottom action dock (uniform 44dp height, subtle glass framing)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BottomActionIcon(
                        icon = MusicIcons.Lyrics,
                        label = "Lyrics",
                        selected = activePane == 1,
                        onClick = { activePane = if (activePane == 1) 0 else 1 },
                    )

                    Row(
                        modifier = Modifier
                            .height(44.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.11f))
                            .border(0.75.dp, Color.White.copy(alpha = 0.14f), CircleShape)
                            .padding(horizontal = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(if (host.shuffleEnabled) Color.White.copy(alpha = 0.24f) else Color.Transparent)
                                .clickable {
                                    if (host.hapticsEnabled) runCatching { view.performHapticFeedback(HapticFeedbackConstants.TEXT_HANDLE_MOVE) }
                                    host.toggleShuffle()
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = MusicIcons.Shuffle,
                                contentDescription = "Shuffle",
                                tint = if (host.shuffleEnabled) Color.White else Color.White.copy(alpha = 0.58f),
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(if (host.repeatMode != MusicRepeatMode.OFF) Color.White.copy(alpha = 0.24f) else Color.Transparent)
                                .clickable {
                                    if (host.hapticsEnabled) runCatching { view.performHapticFeedback(HapticFeedbackConstants.TEXT_HANDLE_MOVE) }
                                    host.cycleRepeat()
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = if (host.repeatMode == MusicRepeatMode.ONE) MusicIcons.Repeat1 else MusicIcons.Repeat,
                                contentDescription = "Repeat",
                                tint = if (host.repeatMode != MusicRepeatMode.OFF) Color.White else Color.White.copy(alpha = 0.58f),
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }

                    Box {
                        BottomActionIcon(
                            icon = MusicIcons.Queue,
                            label = "Up next queue",
                            selected = activePane == 2,
                            onClick = { activePane = if (activePane == 2) 0 else 2 },
                        )
                        if (activePane != 2 && (host.shuffleEnabled || host.repeatMode != MusicRepeatMode.OFF)) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(top = 7.dp, end = 7.dp)
                                    .size(6.dp)
                                    .clip(CircleShape)
                                    .background(Color.White.copy(alpha = 0.9f)),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun PlayerOptionsSheet(
    playbackSpeed: Float,
    sleepSummary: String,
    sleepActive: Boolean,
    videoQualityMaxHeight: Int,
    onSpeedSelected: (Float) -> Unit,
    onSleepSelected: (Int) -> Unit,
    onVideoQualitySelected: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val palette = MaterialTheme.visionPalette
    val speeds = remember { listOf(0.75f, 1.0f, 1.25f, 1.5f, 2.0f) }
    val timers = remember { listOf(0 to "Off", 15 to "15m", 30 to "30m", 45 to "45m", 60 to "60m", -1 to "Track") }
    val qualities = remember { listOf(360, 480, 720, 1080) }

    com.visionmusic.app.ui.components.VisionGlassSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 20.dp, end = 20.dp, bottom = 22.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            Text(
                text = "Playback options",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = palette.textPrimary,
            )

            // Playback speed
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Speed", style = MaterialTheme.typography.labelLarge, color = palette.textMuted)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    speeds.forEach { spd ->
                        val selected = abs(playbackSpeed - spd) < 0.01f
                        val label = "${spd.toString().trimEnd('0').trimEnd('.')}×"
                        OptionPill(
                            label = label,
                            selected = selected,
                            onClick = { onSpeedSelected(spd) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }

            // Sleep timer
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Sleep timer", style = MaterialTheme.typography.labelLarge, color = palette.textMuted)
                    if (sleepActive) {
                        Text(sleepSummary, style = MaterialTheme.typography.labelSmall, color = palette.accent)
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    timers.forEach { (value, label) ->
                        val selected = when (value) {
                            0 -> !sleepActive
                            -1 -> sleepSummary == "End of track"
                            else -> false
                        }
                        OptionPill(
                            label = label,
                            selected = selected,
                            onClick = { onSleepSelected(value) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }

            // Video quality
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Music video quality", style = MaterialTheme.typography.labelLarge, color = palette.textMuted)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    qualities.forEach { q ->
                        OptionPill(
                            label = "${q}p",
                            selected = videoQualityMaxHeight == q,
                            onClick = { onVideoQualitySelected(q) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun OptionPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = MaterialTheme.visionPalette
    Box(
        modifier = modifier
            .height(36.dp)
            .clip(CircleShape)
            .background(if (selected) palette.accent else palette.surfaceCard)
            .border(0.75.dp, if (selected) palette.accent else palette.borderSubtle, CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.copy(
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                fontFeatureSettings = "tnum",
            ),
            color = if (selected) palette.onAccent else palette.textPrimary,
            maxLines = 1,
        )
    }
}

@Composable
private fun AudioVideoSwitcher(
    isVideo: Boolean,
    videoAvailable: Boolean,
    isLoadingVideo: Boolean,
    onSelect: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .height(34.dp)
            .clip(CircleShape)
            .background(Color.White.copy(alpha = 0.08f))
            .border(0.75.dp, Color.White.copy(alpha = 0.14f), CircleShape)
            .padding(3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SwitcherSegment(
            label = "Audio",
            selected = !isVideo,
            enabled = true,
            loading = false,
            onClick = { onSelect(false) },
        )
        SwitcherSegment(
            label = "Video",
            selected = isVideo,
            enabled = videoAvailable,
            loading = isVideo && isLoadingVideo,
            onClick = { onSelect(true) },
        )
    }
}

@Composable
private fun SwitcherSegment(
    label: String,
    selected: Boolean,
    enabled: Boolean,
    loading: Boolean,
    onClick: () -> Unit,
) {
    val textColor = when {
        selected -> Color.White
        !enabled -> Color.White.copy(alpha = 0.30f)
        else -> Color.White.copy(alpha = 0.68f)
    }
    Row(
        modifier = Modifier
            .height(28.dp)
            .clip(CircleShape)
            .background(if (selected) Color.White.copy(alpha = 0.24f) else Color.Transparent)
            .then(
                if (selected) {
                    Modifier.border(0.5.dp, Color.White.copy(alpha = 0.28f), CircleShape)
                } else {
                    Modifier
                },
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (loading) {
            CircularProgressIndicator(
                color = Color.White,
                strokeWidth = 1.6.dp,
                modifier = Modifier.size(11.dp),
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.copy(
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            ),
            color = textColor,
            maxLines = 1,
        )
    }
}

private fun lerpFloat(start: Float, stop: Float, fraction: Float): Float =
    start + (stop - start) * fraction

@Composable
private fun RoundGlassIconBtn(
    icon: ImageVector,
    contentDescription: String,
    tint: Color,
    size: androidx.compose.ui.unit.Dp,
    iconSize: androidx.compose.ui.unit.Dp,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(Color.White.copy(alpha = 0.14f))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = contentDescription, tint = tint, modifier = Modifier.size(iconSize))
    }
}

@Composable
private fun TransportButton(
    painter: Painter,
    contentDescription: String,
    iconSize: androidx.compose.ui.unit.Dp,
    touchSize: androidx.compose.ui.unit.Dp,
    enabled: Boolean,
    nudgeX: Float,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) 0.86f else 1f,
        animationSpec = spring(0.7f, Spring.StiffnessMedium),
        label = "transport_press",
    )
    Box(
        modifier = Modifier
            .size(touchSize)
            .clip(CircleShape)
            .background(if (pressed && enabled) Color.White.copy(alpha = 0.10f) else Color.Transparent)
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painter,
            contentDescription = contentDescription,
            tint = Color.White.copy(alpha = if (enabled) 0.96f else 0.30f),
            modifier = Modifier
                .size(iconSize)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    translationX = nudgeX
                },
        )
    }
}

@Composable
private fun QueuePane(
    host: MusicPlayerHost,
    onTrackClick: (Int) -> Unit,
    onRemoveClick: (Int) -> Unit,
    onMoveItem: (Int, Int) -> Unit,
    onSaveQueue: (() -> Unit)? = null,
    onClearUpcoming: (() -> Unit)? = null,
) {
    val view = LocalView.current
    val density = LocalDensity.current
    val rowHeightPx = with(density) { 62.dp.toPx() }
    val latestOnMove by rememberUpdatedState(onMoveItem)
    val latestQueueSize by rememberUpdatedState(host.queue.size)
    var draggingIndex by remember { mutableStateOf<Int?>(null) }
    var dragOffsetY by remember { mutableFloatStateOf(0f) }

    var savedFeedback by remember { mutableStateOf(false) }
    LaunchedEffect(savedFeedback) {
        if (savedFeedback) {
            kotlinx.coroutines.delay(1_800L)
            savedFeedback = false
        }
    }
    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column {
                Text(
                    text = "Playing next",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = Color.White,
                )
                Text(
                    text = "${host.queue.size} tracks",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.56f),
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val mixPalette = MaterialTheme.visionPalette
                val mixOn = host.autoMixMode != com.visionmusic.app.player.automix.AutoMixMode.OFF
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(
                            when {
                                host.isMixing -> mixPalette.accent
                                mixOn -> Color.White.copy(alpha = 0.22f)
                                else -> Color.White.copy(alpha = 0.08f)
                            },
                        )
                        .border(
                            0.75.dp,
                            if (mixOn) Color.White.copy(alpha = 0.28f) else Color.White.copy(alpha = 0.14f),
                            CircleShape,
                        )
                        .clickable {
                            host.autoMixMode = if (mixOn) {
                                com.visionmusic.app.player.automix.AutoMixMode.OFF
                            } else {
                                com.visionmusic.app.player.automix.AutoMixMode.AUTO_MIX
                            }
                        }
                        .padding(horizontal = 11.dp, vertical = 6.dp),
                ) {
                    Text(
                        text = when {
                            host.isMixing && host.mixIsNeuralAligned -> "AI Mixing"
                            host.isMixing -> "Mixing"
                            host.autoMixMode == com.visionmusic.app.player.automix.AutoMixMode.CROSSFADE -> "Fade"
                            mixOn -> "AutoMix"
                            else -> "Mix off"
                        },
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = if (host.isMixing) mixPalette.onAccent else Color.White.copy(alpha = if (mixOn) 1f else 0.68f),
                    )
                }
                if (onSaveQueue != null) {
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.14f))
                            .border(0.75.dp, Color.White.copy(alpha = 0.18f), CircleShape)
                            .clickable {
                                onSaveQueue()
                                savedFeedback = true
                            }
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        Text(
                            text = if (savedFeedback) "Saved" else "Save",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = Color.White,
                        )
                    }
                }
            }
        }
        LazyColumn(
            userScrollEnabled = draggingIndex == null,
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            itemsIndexed(
                host.queue,
                key = { idx, t ->
                    if (host.queue.indexOfFirst { it.id == t.id } == idx) t.id else "${t.id}_dup_$idx"
                },
            ) { idx, item ->
                val isCurrent = idx == host.currentIndex
                val isDragging = draggingIndex == idx
                val isWide = YouTubeMusicClient.isWideThumbnail(item.artworkUrl, item.isVideo)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .zIndex(if (isDragging) 1f else 0f)
                        .graphicsLayer {
                            if (isDragging) {
                                translationY = dragOffsetY
                                scaleX = 1.02f
                                scaleY = 1.02f
                            }
                        }
                        .clip(RoundedCornerShape(VisionRadius.md))
                        .background(
                            when {
                                isDragging -> Color.White.copy(alpha = 0.22f)
                                isCurrent -> Color.White.copy(alpha = 0.14f)
                                else -> Color.Transparent
                            },
                        )
                        .clickable(enabled = draggingIndex == null) { onTrackClick(idx) }
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .width(if (isWide) 76.dp else 46.dp)
                            .height(46.dp)
                            .clip(RoundedCornerShape(VisionRadius.sm))
                            .background(Color.White.copy(alpha = 0.08f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        AsyncImage(
                            model = item.artworkUrl,
                            contentDescription = item.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                        if (isCurrent) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(Color.Black.copy(alpha = 0.5f)),
                                contentAlignment = Alignment.Center,
                            ) {
                                AnimatedPlayingBars(isPlaying = host.isPlaying)
                            }
                        }
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = item.title,
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = if (isCurrent) Color.White else Color.White.copy(alpha = 0.9f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val queueArtist = cleanArtistLabel(item.artist)
                        if (queueArtist.isNotBlank()) {
                            Text(
                                text = queueArtist,
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.White.copy(alpha = 0.58f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    if (!isCurrent) {
                        Box(
                            modifier = Modifier
                                .size(30.dp)
                                .clip(CircleShape)
                                .clickable { onRemoveClick(idx) },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = MusicIcons.Close,
                                contentDescription = "Remove from queue",
                                tint = Color.White.copy(alpha = 0.5f),
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                    // 2x3 grip handle for smooth drag-and-drop queue reordering
                    Box(
                        modifier = Modifier
                            .size(width = 28.dp, height = 38.dp)
                            .pointerInput(item.id) {
                                detectVerticalDragGestures(
                                    onDragStart = {
                                        val startIdx = host.queue.indexOfFirst { it.id == item.id }
                                        if (startIdx >= 0) {
                                            draggingIndex = startIdx
                                            dragOffsetY = 0f
                                            if (host.hapticsEnabled) {
                                                runCatching { view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS) }
                                            }
                                        }
                                    },
                                    onDragEnd = {
                                        draggingIndex = null
                                        dragOffsetY = 0f
                                    },
                                    onDragCancel = {
                                        draggingIndex = null
                                        dragOffsetY = 0f
                                    },
                                    onVerticalDrag = { change, dragAmount ->
                                        change.consume()
                                        val cur = draggingIndex ?: return@detectVerticalDragGestures
                                        dragOffsetY += dragAmount
                                        val threshold = rowHeightPx * 0.6f
                                        val maxIdx = (latestQueueSize - 1).coerceAtLeast(0)
                                        if (dragOffsetY > threshold && cur < maxIdx) {
                                            latestOnMove(cur, cur + 1)
                                            draggingIndex = cur + 1
                                            dragOffsetY -= rowHeightPx
                                            if (host.hapticsEnabled) {
                                                runCatching { view.performHapticFeedback(HapticFeedbackConstants.TEXT_HANDLE_MOVE) }
                                            }
                                        } else if (dragOffsetY < -threshold && cur > 0) {
                                            latestOnMove(cur, cur - 1)
                                            draggingIndex = cur - 1
                                            dragOffsetY += rowHeightPx
                                            if (host.hapticsEnabled) {
                                                runCatching { view.performHapticFeedback(HapticFeedbackConstants.TEXT_HANDLE_MOVE) }
                                            }
                                        }
                                    },
                                )
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(3.5.dp)) {
                            repeat(3) {
                                Row(horizontalArrangement = Arrangement.spacedBy(3.5.dp)) {
                                    repeat(2) {
                                        Box(
                                            modifier = Modifier
                                                .size(3.dp)
                                                .clip(CircleShape)
                                                .background(
                                                    Color.White.copy(alpha = if (isDragging) 0.9f else 0.42f),
                                                ),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LyricsPane(
    isLoading: Boolean,
    syncedLines: List<LyricLine>,
    plainLines: List<String>,
    activeIndex: Int,
    effectivePosMs: Long,
    offsetMs: Long,
    sourceLabel: String,
    listState: LazyListState,
    onAdjustOffset: (Long) -> Unit,
    onSeekTo: (Long) -> Unit,
) {
    when {
        isLoading -> {
            Column(
                modifier = Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                CircularProgressIndicator(
                    color = Color.White.copy(alpha = 0.85f),
                    strokeWidth = 2.5.dp,
                    modifier = Modifier.size(28.dp),
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    text = "Finding lyrics…",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White.copy(alpha = 0.65f),
                )
            }
        }

        syncedLines.isNotEmpty() -> {
            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val centerPad = (maxHeight / 2 - 28.dp).coerceAtLeast(100.dp)
                LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(
                        start = 26.dp,
                        end = 26.dp,
                        top = centerPad,
                        bottom = centerPad + 36.dp,
                    ),
                    verticalArrangement = Arrangement.spacedBy(20.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                itemsIndexed(syncedLines, key = { idx, line -> "${line.timeMs}_$idx" }) { idx, line ->
                    val isActive = idx == activeIndex
                    val isPast = activeIndex >= 0 && idx < activeIndex
                    val targetAlpha = when {
                        isActive -> 1f
                        isPast -> 0.36f
                        else -> 0.50f
                    }
                    val scale by animateFloatAsState(
                        targetValue = if (isActive) 1.04f else 1f,
                        animationSpec = spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMediumLow),
                        label = "lyric_line_scale",
                    )
                    val lineModifier = Modifier
                        .fillMaxWidth()
                        .graphicsLayer {
                            scaleX = scale
                            scaleY = scale
                            transformOrigin = TransformOrigin(0f, 0.5f)
                        }
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { onSeekTo(line.timeMs) }
                        .padding(vertical = 2.dp)
                    val lineStyle = MaterialTheme.typography.headlineSmall.copy(
                        fontSize = 24.sp,
                        lineHeight = 31.sp,
                        fontWeight = if (isActive) FontWeight.Bold else FontWeight.SemiBold,
                    )
                    if (isActive && line.words.isNotEmpty()) {
                        val annotated = buildAnnotatedString {
                            for (word in line.words) {
                                val wordAlpha = when {
                                    effectivePosMs >= word.endMs -> 1f
                                    effectivePosMs <= word.startMs -> 0.42f
                                    word.endMs > word.startMs -> {
                                        val p = (effectivePosMs - word.startMs).toFloat() / (word.endMs - word.startMs).toFloat()
                                        0.62f + 0.38f * p.coerceIn(0f, 1f)
                                    }
                                    else -> 1f
                                }
                                withStyle(SpanStyle(color = Color.White.copy(alpha = wordAlpha))) {
                                    append(word.text)
                                }
                            }
                        }
                        Text(
                            text = annotated,
                            style = lineStyle,
                            modifier = lineModifier,
                        )
                    } else {
                        Text(
                            text = line.text,
                            style = lineStyle,
                            color = Color.White.copy(alpha = targetAlpha),
                            modifier = lineModifier,
                        )
                    }
                }
                if (sourceLabel.isNotBlank()) {
                    item(key = "lyrics_source") {
                        Text(
                            text = sourceLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White.copy(alpha = 0.38f),
                            modifier = Modifier.padding(top = 12.dp),
                        )
                    }
                }
                }

                // Compact floating sync offset control (-5.0s .. +5.0s in 0.25s steps)
                val offsetLabel = if (offsetMs == 0L) {
                    "Sync"
                } else {
                    String.format(Locale.US, "%+.2fs", offsetMs / 1000f)
                }
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 28.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.45f))
                        .border(0.75.dp, Color.White.copy(alpha = if (offsetMs != 0L) 0.28f else 0.14f), CircleShape)
                        .padding(horizontal = 4.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = "−",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = Color.White.copy(alpha = 0.80f),
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable { onAdjustOffset(-250L) }
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                    Text(
                        text = offsetLabel,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = if (offsetMs != 0L) FontWeight.SemiBold else FontWeight.Medium,
                        ),
                        color = Color.White.copy(alpha = if (offsetMs != 0L) 0.96f else 0.62f),
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable(enabled = offsetMs != 0L) { onAdjustOffset(0L) }
                            .padding(horizontal = 6.dp, vertical = 4.dp),
                    )
                    Text(
                        text = "+",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = Color.White.copy(alpha = 0.80f),
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable { onAdjustOffset(250L) }
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
            }
        }

        plainLines.isNotEmpty() -> {
            LazyColumn(
                contentPadding = PaddingValues(horizontal = 26.dp, vertical = 38.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                itemsIndexed(plainLines, key = { idx, _ -> "plain_$idx" }) { _, line ->
                    Text(
                        text = if (line.isBlank()) " " else line,
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontSize = 20.sp,
                            lineHeight = 27.sp,
                            fontWeight = FontWeight.Medium,
                        ),
                        color = Color.White.copy(alpha = 0.88f),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (sourceLabel.isNotBlank()) {
                    item(key = "lyrics_source") {
                        Text(
                            text = sourceLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White.copy(alpha = 0.38f),
                            modifier = Modifier.padding(top = 16.dp),
                        )
                    }
                }
            }
        }

        else -> {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Icon(
                    imageVector = MusicIcons.Lyrics,
                    contentDescription = null,
                    tint = Color.White.copy(alpha = 0.40f),
                    modifier = Modifier.size(34.dp),
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    text = "No lyrics found",
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White.copy(alpha = 0.82f),
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Couldn't find a confident match for this track.",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.52f),
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

@Composable
private fun BottomActionIcon(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(44.dp)
            .clip(CircleShape)
            .background(if (selected) Color.White.copy(alpha = 0.24f) else Color.White.copy(alpha = 0.08f))
            .border(0.75.dp, Color.White.copy(alpha = if (selected) 0.24f else 0.12f), CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = if (selected) Color.White else Color.White.copy(alpha = 0.78f),
            modifier = Modifier.size(20.dp),
        )
    }
}

/**
 * Exact BitChord `ThinSlider` capsule scrubber:
 * - No Material thumb knob; thickens smoothly from 7dp → 12dp under finger
 * - Travelling bright sheen glides across the capsule while buffering / loading
 */
@Composable
private fun ThinScrubber(
    value: Float,
    loading: Boolean,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val currentOnValueChange by rememberUpdatedState(onValueChange)
    val currentOnValueChangeFinished by rememberUpdatedState(onValueChangeFinished)
    var dragging by remember { mutableStateOf(false) }
    var lastDragFrac by remember { mutableFloatStateOf(value) }
    val trackHeight by animateDpAsState(
        targetValue = if (dragging) 12.dp else 7.dp,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMediumLow,
        ),
        label = "thin_scrubber_height",
    )

    val sheenTransition = rememberInfiniteTransition(label = "scrubber_sheen")
    val sheenProgress by sheenTransition.animateFloat(
        initialValue = -0.35f,
        targetValue = 1.35f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "scrubber_sheen_pos",
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(34.dp)
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    val frac = (offset.x / size.width.toFloat()).coerceIn(0f, 1f)
                    lastDragFrac = frac
                    currentOnValueChange(frac)
                    currentOnValueChangeFinished(frac)
                }
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { offset ->
                        dragging = true
                        val frac = (offset.x / size.width.toFloat()).coerceIn(0f, 1f)
                        lastDragFrac = frac
                        currentOnValueChange(frac)
                    },
                    onDragEnd = {
                        dragging = false
                        currentOnValueChangeFinished(lastDragFrac)
                    },
                    onDragCancel = {
                        dragging = false
                        currentOnValueChangeFinished(lastDragFrac)
                    },
                    onHorizontalDrag = { change, _ ->
                        change.consume()
                        val frac = (change.position.x / size.width.toFloat()).coerceIn(0f, 1f)
                        lastDragFrac = frac
                        currentOnValueChange(frac)
                    },
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(trackHeight),
        ) {
            val radius = CornerRadius(size.height / 2f, size.height / 2f)
            drawRoundRect(
                color = Color.White.copy(alpha = 0.26f),
                size = size,
                cornerRadius = radius,
            )
            if (loading) {
                val centerX = sheenProgress * size.width
                val band = size.width * 0.34f
                drawRoundRect(
                    brush = Brush.horizontalGradient(
                        0f to Color.Transparent,
                        0.5f to Color.White.copy(alpha = 0.72f),
                        1f to Color.Transparent,
                        startX = centerX - band,
                        endX = centerX + band,
                    ),
                    size = size,
                    cornerRadius = radius,
                )
            } else {
                val fillWidth = (size.width * value.coerceIn(0f, 1f))
                if (fillWidth > 0f) {
                    drawRoundRect(
                        color = Color.White.copy(alpha = if (dragging) 1f else 0.92f),
                        size = Size(fillWidth, size.height),
                        cornerRadius = radius,
                    )
                }
            }
        }
    }
}
