package com.visionmusic.app.ui.screens

import android.os.Build
import android.view.HapticFeedbackConstants
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import com.visionmusic.app.data.MusicShelfItem
import com.visionmusic.app.data.ShelfItemKind
import com.visionmusic.app.data.SongItem
import com.visionmusic.app.ui.components.AnimatedPlayingBars
import com.visionmusic.app.ui.components.MusicIcons
import com.visionmusic.app.ui.components.ShimmerBlock
import com.visionmusic.app.ui.theme.RobotoCondensed
import com.visionmusic.app.ui.theme.VisionRadius
import com.visionmusic.app.ui.theme.visionPalette

/**
 * BitChord-inspired cinematic full-screen Playlist / Album / Artist screen:
 * - Full-bleed edge-to-edge hero artwork dissolving seamlessly into the blurred backdrop
 * - Subtle scroll parallax & fading sticky top bar with Back + title + Share
 * - Centered bold Roboto Condensed title riding into the hero dissolve
 * - BitChord action row: Shuffle circle · Wide solid Play pill · Share circle
 * - Crisp divider-separated tracklist with live playing bars & functional `⋮` menu
 * - Designed to sit inside the main content frame so the floating glass navbar stays visible
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PlaylistDetailScreen(
    title: String,
    subtitle: String,
    artworkUrl: String,
    tracks: List<SongItem>,
    isLoading: Boolean,
    currentSong: SongItem?,
    isPlaying: Boolean,
    bottomPadding: Dp,
    onBack: () -> Unit,
    onPlayTrack: (SongItem, List<SongItem>) -> Unit,
    onShuffleAll: (List<SongItem>) -> Unit,
    onTrackMenu: (MusicShelfItem) -> Unit,
    onShare: () -> Unit,
    onRetry: () -> Unit,
    heroIcon: androidx.compose.ui.graphics.vector.ImageVector = MusicIcons.Queue,
    heroGradient: List<Color> = listOf(Color(0xFF232329), Color(0xFF0E0E10)),
    emptyTitle: String = "No tracks available",
    emptySubtitle: String = "Pull to retry or add tracks from any song's menu.",
    showRetry: Boolean = true,
    totalCountOverride: Int? = null,
    loadingMore: Boolean = false,
    onLoadMore: (() -> Unit)? = null,
    defaultReversed: Boolean = false,
    showSortToggle: Boolean = false,
    playlistKey: String = title,
    onEditPlaylist: (() -> Unit)? = null,
    onDeletePlaylist: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val palette = MaterialTheme.visionPalette
    var showManageSheet by remember { mutableStateOf(false) }
    var reversedOrder by remember(playlistKey, defaultReversed) { mutableStateOf(defaultReversed) }
    val shownTracks = remember(tracks, reversedOrder) {
        if (reversedOrder) tracks.asReversed() else tracks
    }
    val view = LocalView.current
    val density = LocalDensity.current
    val listState = rememberLazyListState()
    val heroArtUrl = remember(artworkUrl) {
        com.visionmusic.app.data.YouTubeMusicClient.upscaleHeroArt(artworkUrl, isArtist = false)
    }

    if (onLoadMore != null && tracks.isNotEmpty()) {
        val currentLoadMore by rememberUpdatedState(onLoadMore)
        LaunchedEffect(listState, loadingMore, tracks.size) {
            snapshotFlow {
                val info = listState.layoutInfo
                (info.visibleItemsInfo.lastOrNull()?.index ?: -1) to info.totalItemsCount
            }.collect { (lastVisible, total) ->
                if (!loadingMore && total > 0 && lastVisible >= total - 5) {
                    currentLoadMore()
                }
            }
        }
    }

    BackHandler(onBack = onBack)

    // Scroll progress for hero parallax & sticky top bar reveal
    val scrollProgress by remember {
        derivedStateOf {
            if (listState.firstVisibleItemIndex > 0) 1f
            else (listState.firstVisibleItemScrollOffset / with(density) { 260.dp.toPx() }).coerceIn(0f, 1f)
        }
    }
    val topBarVisible = scrollProgress > 0.65f
    val heroParallaxPx by remember {
        derivedStateOf {
            if (listState.firstVisibleItemIndex == 0) listState.firstVisibleItemScrollOffset * 0.35f else 0f
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black),
    ) {
        // 1. Ambient blurred backdrop decoded at 256px (identical when blurred, ~20x less RAM)
        if (heroArtUrl.isNotBlank()) {
            val ctx = LocalContext.current
            val backdropModel = remember(heroArtUrl) {
                ImageRequest.Builder(ctx).data(heroArtUrl).size(256, 256).build()
            }
            AsyncImage(
                model = backdropModel,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .then(if (Build.VERSION.SDK_INT >= 31) Modifier.blur(92.dp) else Modifier),
                alpha = 0.56f,
            )
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0f to Color.Black.copy(alpha = 0.22f),
                        0.42f to Color.Black.copy(alpha = 0.44f),
                        0.72f to Color.Black.copy(alpha = 0.72f),
                        1f to Color.Black.copy(alpha = 0.94f),
                    ),
                ),
        )

        // 2. Scrollable cinematic content
        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(bottom = bottomPadding + 24.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            // Hero sleeve with full-bleed dissolve + title + action row
            item(key = "detail_hero") {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(0.95f)
                            .graphicsLayer { translationY = heroParallaxPx },
                        contentAlignment = Alignment.Center,
                    ) {
                        // True alpha-mask dissolve (DstIn) so the artwork melts seamlessly into
                        // the exact blurred color backdrop with zero black stripe or seam
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                                .drawWithContent {
                                    drawContent()
                                    drawRect(
                                        brush = Brush.verticalGradient(
                                            0.00f to Color.Black,
                                            0.46f to Color.Black,
                                            0.62f to Color.Black.copy(alpha = 0.80f),
                                            0.76f to Color.Black.copy(alpha = 0.42f),
                                            0.88f to Color.Black.copy(alpha = 0.12f),
                                            1.00f to Color.Transparent,
                                        ),
                                        blendMode = BlendMode.DstIn,
                                    )
                                },
                        ) {
                            if (heroArtUrl.isNotBlank()) {
                                AsyncImage(
                                    model = heroArtUrl,
                                    contentDescription = title,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            } else {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .background(Brush.verticalGradient(heroGradient)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = heroIcon,
                                        contentDescription = null,
                                        tint = Color.White.copy(alpha = 0.42f),
                                        modifier = Modifier.size(68.dp),
                                    )
                                }
                            }
                        }

                        // Subtle top scrim strictly behind status bar & floating Back/Share buttons
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(110.dp)
                                .align(Alignment.TopCenter)
                                .background(
                                    Brush.verticalGradient(
                                        0f to Color.Black.copy(alpha = 0.34f),
                                        1f to Color.Transparent,
                                    ),
                                ),
                        )

                        // Centered title & subtitle riding into the hero dissolve
                        Column(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .padding(horizontal = 28.dp, vertical = 14.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Text(
                                text = title,
                                style = MaterialTheme.typography.displayLarge.copy(
                                    fontFamily = RobotoCondensed,
                                    fontSize = 32.sp,
                                    lineHeight = 35.sp,
                                    fontWeight = FontWeight.Bold,
                                ),
                                color = Color.White,
                                textAlign = TextAlign.Center,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            val metaLine = buildString {
                                if (subtitle.isNotBlank()) append(subtitle)
                                val displayCount = totalCountOverride ?: tracks.size
                                if (displayCount > 0) {
                                    if (isNotEmpty()) append(" · ")
                                    append("$displayCount songs")
                                }
                            }
                            if (metaLine.isNotBlank()) {
                                Text(
                                    text = metaLine,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = Color.White.copy(alpha = 0.72f),
                                    textAlign = TextAlign.Center,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }

                    // BitChord Action Row: [ Shuffle circle ] [ Wide Play pill ] [ Share circle ]
                    Row(
                        modifier = Modifier
                            .widthIn(max = 420.dp)
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 18.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        GlassCircleAction(
                            icon = MusicIcons.Shuffle,
                            label = "Shuffle",
                            enabled = shownTracks.isNotEmpty(),
                            onClick = {
                                runCatching { view.performHapticFeedback(HapticFeedbackConstants.TEXT_HANDLE_MOVE) }
                                onShuffleAll(shownTracks)
                            },
                        )

                        // Hero Play pill (full capsule matching Shuffle & Share circles)
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .height(50.dp)
                                .clip(CircleShape)
                                .background(if (shownTracks.isNotEmpty()) Color.White else Color.White.copy(alpha = 0.25f))
                                .clickable(enabled = shownTracks.isNotEmpty()) {
                                    runCatching { view.performHapticFeedback(HapticFeedbackConstants.TEXT_HANDLE_MOVE) }
                                    onPlayTrack(shownTracks.first(), shownTracks)
                                },
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                        ) {
                            Icon(
                                imageVector = MusicIcons.Play,
                                contentDescription = null,
                                tint = Color(0xFF111111),
                                modifier = Modifier.size(20.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "Play",
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 16.sp,
                                ),
                                color = Color(0xFF111111),
                            )
                        }

                        GlassCircleAction(
                            icon = MusicIcons.Share,
                            label = "Share",
                            enabled = true,
                            onClick = onShare,
                        )

                        if (onEditPlaylist != null || onDeletePlaylist != null) {
                            GlassCircleAction(
                                icon = MusicIcons.MoreVertical,
                                label = "Playlist options",
                                enabled = true,
                                onClick = { showManageSheet = true },
                            )
                        }
                    }
                }
            }

            // Loading skeleton rows
            when {
                isLoading -> {
                    items(6) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 18.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            ShimmerBlock(Modifier.size(48.dp), RoundedCornerShape(VisionRadius.sm))
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                ShimmerBlock(Modifier.fillMaxWidth(0.68f).height(14.dp))
                                ShimmerBlock(Modifier.fillMaxWidth(0.42f).height(11.dp))
                            }
                        }
                    }
                }

                tracks.isEmpty() -> {
                    item(key = "detail_empty") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 32.dp, vertical = 56.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Text(
                                text = emptyTitle,
                                style = MaterialTheme.typography.titleMedium,
                                color = Color.White,
                            )
                            Text(
                                text = emptySubtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.White.copy(alpha = 0.6f),
                                textAlign = TextAlign.Center,
                            )
                            if (showRetry) {
                                Box(
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(Color.White.copy(alpha = 0.16f))
                                        .clickable(onClick = onRetry)
                                        .padding(horizontal = 22.dp, vertical = 10.dp),
                                ) {
                                    Text("Retry", style = MaterialTheme.typography.labelLarge, color = Color.White)
                                }
                            }
                        }
                    }
                }

                else -> {
                    if (showSortToggle && shownTracks.size > 1) {
                        item(key = "sort_toggle_row") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 18.dp, end = 18.dp, bottom = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = "${shownTracks.size} tracks shown",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White.copy(alpha = 0.50f),
                                )
                                Row(
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(Color.White.copy(alpha = 0.12f))
                                        .border(0.75.dp, Color.White.copy(alpha = 0.16f), CircleShape)
                                        .clickable {
                                            runCatching { view.performHapticFeedback(HapticFeedbackConstants.TEXT_HANDLE_MOVE) }
                                            reversedOrder = !reversedOrder
                                        }
                                        .padding(horizontal = 12.dp, vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                ) {
                                    Text(
                                        text = if (reversedOrder) "Newest first" else "Default order",
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                        color = Color.White.copy(alpha = 0.90f),
                                    )
                                }
                            }
                        }
                    }
                    itemsIndexed(shownTracks, key = { idx, t -> "${t.id}_$idx" }) { idx, track ->
                        val isCurrent = currentSong?.id == track.id
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(if (isCurrent) Color.White.copy(alpha = 0.10f) else Color.Transparent)
                                    .combinedClickable(
                                        onClick = { onPlayTrack(track, shownTracks) },
                                        onLongClick = {
                                            runCatching { view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS) }
                                            onTrackMenu(
                                                MusicShelfItem(
                                                    id = track.id,
                                                    title = track.title,
                                                    subtitle = track.artist,
                                                    artworkUrl = track.artworkUrl.ifBlank { artworkUrl },
                                                    kind = ShelfItemKind.SONG,
                                                    durationSec = track.durationSec,
                                                    isVideo = track.isVideo,
                                                ),
                                            )
                                        },
                                    )
                                    .padding(start = 18.dp, end = 10.dp, top = 10.dp, bottom = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(14.dp),
                            ) {
                                val thumbUrl = track.artworkUrl.ifBlank { artworkUrl }
                                val isWide = com.visionmusic.app.data.YouTubeMusicClient.isWideThumbnail(thumbUrl, track.isVideo)
                                val thumbWidth = if (isWide) 84.dp else 48.dp
                                val thumbHeight = 48.dp
                                Box(
                                    modifier = Modifier
                                        .width(thumbWidth)
                                        .height(thumbHeight)
                                        .clip(RoundedCornerShape(VisionRadius.sm))
                                        .background(palette.surfaceCard)
                                        .border(0.5.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(VisionRadius.sm)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    AsyncImage(
                                        model = thumbUrl,
                                        contentDescription = track.title,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                    if (isCurrent) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .background(Color.Black.copy(alpha = 0.52f)),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            AnimatedPlayingBars(isPlaying = isPlaying)
                                        }
                                    }
                                }
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Text(
                                        text = track.title,
                                        style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                                        color = if (isCurrent) Color.White else Color.White.copy(alpha = 0.94f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    if (track.artist.isNotBlank()) {
                                        Text(
                                            text = track.artist,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = Color.White.copy(alpha = 0.62f),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                                Box(
                                    modifier = Modifier
                                        .size(36.dp)
                                        .clip(CircleShape)
                                        .clickable {
                                            onTrackMenu(
                                                MusicShelfItem(
                                                    id = track.id,
                                                    title = track.title,
                                                    subtitle = track.artist,
                                                    artworkUrl = track.artworkUrl.ifBlank { artworkUrl },
                                                    kind = ShelfItemKind.SONG,
                                                    durationSec = track.durationSec,
                                                    isVideo = track.isVideo,
                                                ),
                                            )
                                        },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = MusicIcons.MoreVertical,
                                        contentDescription = "Track options",
                                        tint = Color.White.copy(alpha = 0.6f),
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                            if (idx < tracks.lastIndex) {
                                val thumbUrl = track.artworkUrl.ifBlank { artworkUrl }
                                val isWide = com.visionmusic.app.data.YouTubeMusicClient.isWideThumbnail(thumbUrl, track.isVideo)
                                HorizontalDivider(
                                    color = Color.White.copy(alpha = 0.08f),
                                    modifier = Modifier.padding(start = if (isWide) 116.dp else 80.dp, end = 18.dp),
                                )
                            }
                        }
                    }
                    if (loadingMore) {
                        item(key = "detail_loading_more") {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 22.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                CircularProgressIndicator(
                                    color = Color.White.copy(alpha = 0.72f),
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(22.dp),
                                )
                            }
                        }
                    }
                }
            }
        }

        // 3. Floating sticky top bar (translucent over hero, solid faded dark glass once scrolled)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color.Black.copy(alpha = (scrollProgress * 0.78f).coerceIn(0f, 0.78f)))
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.36f))
                        .border(0.75.dp, Color.White.copy(alpha = 0.16f), CircleShape)
                        .clickable(onClick = onBack),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = MusicIcons.Back,
                        contentDescription = "Back",
                        tint = Color.White,
                        modifier = Modifier.size(20.dp),
                    )
                }

                AnimatedVisibility(
                    visible = topBarVisible,
                    enter = fadeIn(tween(180)),
                    exit = fadeOut(tween(140)),
                    modifier = Modifier.weight(1f).padding(horizontal = 12.dp),
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontFamily = RobotoCondensed,
                            fontSize = 19.sp,
                            fontWeight = FontWeight.Bold,
                        ),
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                    )
                }

                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.36f))
                        .border(0.75.dp, Color.White.copy(alpha = 0.16f), CircleShape)
                        .clickable(onClick = onShare),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = MusicIcons.Share,
                        contentDescription = "Share",
                        tint = Color.White,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }

    if (showManageSheet) {
        com.visionmusic.app.ui.components.VisionGlassSheet(
            onDismissRequest = { showManageSheet = false },
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 18.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = palette.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
                )
                HorizontalDivider(color = palette.borderSubtle)
                if (onEditPlaylist != null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                showManageSheet = false
                                onEditPlaylist()
                            }
                            .padding(horizontal = 20.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Icon(
                            imageVector = MusicIcons.Settings,
                            contentDescription = "Rename playlist",
                            tint = palette.textPrimary,
                            modifier = Modifier.size(20.dp),
                        )
                        Text(
                            text = "Rename playlist",
                            style = MaterialTheme.typography.bodyLarge,
                            color = palette.textPrimary,
                        )
                    }
                }
                if (onDeletePlaylist != null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                showManageSheet = false
                                onDeletePlaylist()
                            }
                            .padding(horizontal = 20.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Icon(
                            imageVector = MusicIcons.Close,
                            contentDescription = "Delete playlist",
                            tint = palette.danger,
                            modifier = Modifier.size(20.dp),
                        )
                        Text(
                            text = "Delete playlist",
                            style = MaterialTheme.typography.bodyLarge,
                            color = palette.danger,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun GlassCircleAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(50.dp)
            .clip(CircleShape)
            .background(Color.White.copy(alpha = if (enabled) 0.14f else 0.06f))
            .border(0.75.dp, Color.White.copy(alpha = if (enabled) 0.18f else 0.08f), CircleShape)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = Color.White.copy(alpha = if (enabled) 1f else 0.38f),
            modifier = Modifier.size(21.dp),
        )
    }
}
