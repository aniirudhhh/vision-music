package com.visionmusic.app.ui.screens

import android.view.HapticFeedbackConstants
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.SingletonImageLoader
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.toBitmap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.visionmusic.app.data.MoodTile
import com.visionmusic.app.data.MusicChip
import com.visionmusic.app.data.MusicShelf
import com.visionmusic.app.data.MusicShelfItem
import com.visionmusic.app.data.ShelfItemKind
import com.visionmusic.app.data.ShelfLayout
import com.visionmusic.app.data.SongItem
import com.visionmusic.app.data.YouTubeMusicClient
import com.visionmusic.app.ui.components.AnimatedPlayingBars
import com.visionmusic.app.ui.components.MusicHomeSkeleton
import com.visionmusic.app.ui.components.MusicIcons
import com.visionmusic.app.ui.components.ShimmerBlock
import com.visionmusic.app.ui.components.VisionMusicWordmark
import com.visionmusic.app.ui.theme.ArtworkColorExtractor
import com.visionmusic.app.ui.theme.RobotoCondensed
import com.visionmusic.app.ui.theme.VisionRadius
import com.visionmusic.app.ui.theme.visionPalette
import kotlin.random.Random

private val PAGE_GUTTER = 16.dp
private const val TRACKS_PER_COLUMN = 4
private const val SPEED_DIAL_ROWS = 3
private const val SPEED_DIAL_COLUMNS_IN_VIEW = 3.35f
private val SPEED_DIAL_GAP = 8.dp
private val SPEED_DIAL_TILE_MAX = 132.dp
private val VIDEO_CARD_WIDTH = 248.dp

/**
 * BitChord-functional Home UI in VISION's dark monochrome theme:
 * - Real `FEmusic_home` shelves + real native mood chips (tap active chip again to clear)
 * - Horizontal 3-row Speed Dial pager (`3.35` columns in view with edge peek)
 * - 4-row horizontally scrolling Quick Picks / track columns with 16:9 support for videos
 * - 16:9 widescreen music video shelves
 * - Find Your Mood row shuffled per launch / refresh
 * - Infinite scroll continuation paging + long-press / overflow `⋮` context menu
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    shelves: List<MusicShelf>,
    chips: List<MusicChip>,
    selectedChip: MusicChip?,
    listState: LazyListState,
    isLoading: Boolean,
    isRefreshing: Boolean,
    loadingMore: Boolean,
    errorMessage: String?,
    currentSong: SongItem?,
    isPlaying: Boolean,
    pinnedIds: Set<String> = emptySet(),
    bottomPadding: Dp,
    onChipSelect: (MusicChip?) -> Unit,
    onMoodClick: (MoodTile) -> Unit,
    onItemClick: (MusicShelfItem, String) -> Unit,
    onItemMenu: (MusicShelfItem, String) -> Unit,
    onLoadMore: (() -> Unit)?,
    onRefresh: () -> Unit,
    onRetry: () -> Unit,
    onSettingsClick: () -> Unit,
    accountAvatarUrl: String? = null,
    showAmbientGlow: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val palette = MaterialTheme.visionPalette
    val view = LocalView.current
    val refreshState = rememberPullToRefreshState()

    BackHandler(enabled = selectedChip != null) {
        onChipSelect(null)
    }

    // Shuffle Find Your Mood order per launch & per pull-to-refresh (matches BitChord).
    var moodSeed by rememberSaveable { mutableIntStateOf(Random.nextInt()) }
    LaunchedEffect(isRefreshing) {
        if (isRefreshing) moodSeed = Random.nextInt()
    }
    val orderedMoods = remember(moodSeed) {
        YouTubeMusicClient.moodTiles.shuffled(Random(moodSeed))
    }

    // Infinite scroll continuation (matches BitChord: re-check whenever loadingMore flips).
    if (onLoadMore != null && shelves.isNotEmpty()) {
        val currentLoadMore by rememberUpdatedState(onLoadMore)
        LaunchedEffect(listState, loadingMore, selectedChip) {
            snapshotFlow {
                val info = listState.layoutInfo
                (info.visibleItemsInfo.lastOrNull()?.index ?: -1) to info.totalItemsCount
            }.collect { (lastVisible, total) ->
                if (!loadingMore && total > 0 && lastVisible >= total - 3) {
                    currentLoadMore()
                }
            }
        }
    }

    PullToRefreshBox(
        isRefreshing = isRefreshing,
        onRefresh = onRefresh,
        state = refreshState,
        indicator = {
            PullToRefreshDefaults.Indicator(
                state = refreshState,
                isRefreshing = isRefreshing,
                containerColor = palette.surfaceCard,
                color = palette.accent,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(top = 12.dp),
            )
        },
        modifier = modifier
            .fillMaxSize()
            .background(palette.background),
    ) {
        // Sample dominant color mix from the currently playing song (or lead Home artwork)
        if (showAmbientGlow) {
            val context = LocalContext.current
            val colorSourceUrl = currentSong?.artworkUrl?.takeIf { it.isNotBlank() }
                ?: shelves.firstOrNull()?.items?.firstOrNull { it.artworkUrl.isNotBlank() }?.artworkUrl
            var targetColors by remember { androidx.compose.runtime.mutableStateOf(ArtworkColorExtractor.Default) }
            LaunchedEffect(colorSourceUrl) {
                targetColors = ArtworkColorExtractor.extract(context, colorSourceUrl)
            }
            val glowPrimary by animateColorAsState(
                targetValue = targetColors.primary,
                animationSpec = tween(1100),
                label = "home_glow_primary",
            )
            val glowSecondary by animateColorAsState(
                targetValue = targetColors.secondary,
                animationSpec = tween(1100),
                label = "home_glow_secondary",
            )

            // Subtle artwork-tinted ambient wash confined strictly to the top-left corner.
            // Radial gradients are already smooth — no expensive offscreen blur pass needed.
            androidx.compose.foundation.Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(340.dp),
            ) {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            glowPrimary.copy(alpha = 0.42f),
                            glowPrimary.copy(alpha = 0.16f),
                            Color.Transparent,
                        ),
                        center = Offset(size.width * 0.06f, size.height * 0.02f),
                        radius = size.width * 0.80f,
                    ),
                    center = Offset(size.width * 0.06f, size.height * 0.02f),
                    radius = size.width * 0.80f,
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            glowSecondary.copy(alpha = 0.28f),
                            Color.Transparent,
                        ),
                        center = Offset(size.width * 0.28f, -size.height * 0.04f),
                        radius = size.width * 0.52f,
                    ),
                    center = Offset(size.width * 0.28f, -size.height * 0.04f),
                    radius = size.width * 0.52f,
                )
            }
        }

        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(bottom = bottomPadding),
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding(),
        ) {
            // Wordmark header on main Home, or Back button + Mood title inside a selected mood
            item(key = "home_header") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = PAGE_GUTTER, end = PAGE_GUTTER, top = 14.dp, bottom = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    if (selectedChip != null) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .background(palette.surfaceCard)
                                    .border(0.75.dp, palette.borderDefault, CircleShape)
                                    .clickable {
                                        runCatching { view.performHapticFeedback(HapticFeedbackConstants.TEXT_HANDLE_MOVE) }
                                        onChipSelect(null)
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = MusicIcons.Back,
                                    contentDescription = "Back to home",
                                    tint = palette.textPrimary,
                                    modifier = Modifier.size(19.dp),
                                )
                            }
                            Text(
                                text = selectedChip.title,
                                style = MaterialTheme.typography.headlineSmall.copy(
                                    fontFamily = RobotoCondensed,
                                    fontSize = 24.sp,
                                    fontWeight = FontWeight.Bold,
                                ),
                                color = palette.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    } else {
                        VisionMusicWordmark(
                            fontSize = 18.sp,
                            color = palette.textPrimary,
                            accentMuted = palette.textMuted,
                        )
                    }
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(palette.surfaceCard)
                            .border(0.75.dp, palette.borderDefault, CircleShape)
                            .clickable(onClick = onSettingsClick),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (!accountAvatarUrl.isNullOrBlank()) {
                            AsyncImage(
                                model = accountAvatarUrl,
                                contentDescription = "Profile & settings",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                        } else {
                            Icon(
                                imageVector = MusicIcons.User,
                                contentDescription = "Profile & settings",
                                tint = palette.textPrimary,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }

            when {
                isLoading && shelves.isEmpty() -> {
                    item(key = "home_skeleton") {
                        MusicHomeSkeleton()
                    }
                }

                shelves.isEmpty() -> {
                    item(key = "home_empty") {
                        val isChipEmpty = selectedChip != null && errorMessage == null
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 32.dp, vertical = 72.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Text(
                                text = if (isChipEmpty) "Nothing here right now" else (errorMessage ?: "Couldn't load music"),
                                style = MaterialTheme.typography.titleMedium,
                                color = palette.textPrimary,
                            )
                            Text(
                                text = if (isChipEmpty) {
                                    "Try another mood or pull to refresh."
                                } else {
                                    "Check your connection and try again."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.textMuted,
                            )
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(palette.accent)
                                    .clickable(onClick = onRetry)
                                    .padding(horizontal = 22.dp, vertical = 10.dp),
                            ) {
                                Text("Retry", style = MaterialTheme.typography.labelLarge, color = palette.onAccent)
                            }
                        }
                    }
                }

                else -> {
                    shelves.forEachIndexed { idx, shelf ->
                        item(key = "${shelf.key}_$idx") {
                            when (shelf.layout) {
                                ShelfLayout.SPEED_DIAL -> {
                                    val appContext = LocalContext.current.applicationContext
                                    SpeedDialShelf(
                                        shelf = shelf,
                                        currentSong = currentSong,
                                        isPlaying = isPlaying,
                                        pinnedIds = pinnedIds,
                                        onItemClick = { onItemClick(it, shelf.title) },
                                        onItemMenu = { onItemMenu(it, shelf.title) },
                                        onRandomSong = {
                                            try {
                                                val pool = shelves.flatMap { it.items }
                                                    .filter { it.kind == ShelfItemKind.SONG }
                                                    .distinctBy { it.id }
                                                val candidates = pool.filterNot { it.id == currentSong?.id }.ifEmpty { pool }
                                                val picked = candidates.randomOrNull() ?: return@SpeedDialShelf null
                                                onItemClick(picked, shelf.title)
                                                val cover = withContext(Dispatchers.IO) {
                                                    val req = ImageRequest.Builder(appContext)
                                                        .data(picked.artworkUrl)
                                                        .size(400, 400)
                                                        .allowHardware(false)
                                                        .build()
                                                    SingletonImageLoader.get(appContext)
                                                        .execute(req)
                                                        .image
                                                        ?.toBitmap()
                                                        ?.asImageBitmap()
                                                }
                                                if (cover != null) RandomPick(picked.title, cover) else null
                                            } catch (e: CancellationException) {
                                                throw e
                                            } catch (_: Exception) {
                                                null
                                            }
                                        },
                                    )
                                }

                                ShelfLayout.TRACK_LIST -> TrackColumnsShelf(
                                    shelf = shelf,
                                    currentSong = currentSong,
                                    isPlaying = isPlaying,
                                    onItemClick = { onItemClick(it, shelf.title) },
                                    onItemMenu = { onItemMenu(it, shelf.title) },
                                )

                                ShelfLayout.VIDEO -> VideoCardShelf(
                                    shelf = shelf,
                                    currentSong = currentSong,
                                    isPlaying = isPlaying,
                                    onItemClick = { onItemClick(it, shelf.title) },
                                    onItemMenu = { onItemMenu(it, shelf.title) },
                                )

                                else -> HorizontalCardShelf(
                                    shelf = shelf,
                                    currentSong = currentSong,
                                    isPlaying = isPlaying,
                                    onItemClick = { onItemClick(it, shelf.title) },
                                    onItemMenu = { onItemMenu(it, shelf.title) },
                                )
                            }
                        }

                        // Find Your Mood follows the lead shelf on main Home (matches BitChord).
                        if (idx == 0 && selectedChip == null) {
                            item(key = "find_your_mood") {
                                FindYourMoodShelf(
                                    moods = orderedMoods,
                                    onMoodClick = onMoodClick,
                                )
                            }
                        }
                    }

                    if (loadingMore) {
                        item(key = "home_loading_more") {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = PAGE_GUTTER, vertical = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                ShimmerBlock(Modifier.width(140.dp).height(18.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    repeat(3) {
                                        ShimmerBlock(Modifier.size(124.dp), RoundedCornerShape(VisionRadius.card))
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
private fun ShelfHeader(
    title: String,
    subtitle: String = "",
    modifier: Modifier = Modifier,
) {
    val palette = MaterialTheme.visionPalette
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = PAGE_GUTTER, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.headlineLarge.copy(
                fontFamily = RobotoCondensed,
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold,
            ),
            color = palette.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (subtitle.isNotBlank()) {
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = palette.textMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private fun speedDialTileSize(available: Dp): Dp {
    val inView = available - PAGE_GUTTER - SPEED_DIAL_GAP * SPEED_DIAL_COLUMNS_IN_VIEW
    return minOf(inView / SPEED_DIAL_COLUMNS_IN_VIEW, SPEED_DIAL_TILE_MAX)
}

/**
 * 3-page Speed Dial carousel: each page is a crisp 3×3 square artwork grid
 * with smooth paging and subtle monochrome indicator dots below.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SpeedDialShelf(
    shelf: MusicShelf,
    currentSong: SongItem?,
    isPlaying: Boolean,
    pinnedIds: Set<String> = emptySet(),
    onItemClick: (MusicShelfItem) -> Unit,
    onItemMenu: (MusicShelfItem) -> Unit,
    onRandomSong: suspend () -> RandomPick? = { null },
) {
    val palette = MaterialTheme.visionPalette
    val view = LocalView.current
    // Reserve bottom-right corner slot (index 8) on page 0 for the Dice random-song button
    val pages = remember(shelf.items) {
        val raw = shelf.items.take(26)
        if (raw.isEmpty()) emptyList()
        else buildList {
            add(raw.take(8))
            val rest = raw.drop(8)
            if (rest.isNotEmpty()) addAll(rest.chunked(9))
        }
    }
    val pagerState = rememberPagerState(pageCount = { pages.size.coerceAtLeast(1) })

    Column(modifier = Modifier.padding(bottom = 24.dp)) {
        ShelfHeader(title = shelf.title, subtitle = shelf.subtitle)
        HorizontalPager(
            state = pagerState,
            contentPadding = PaddingValues(horizontal = PAGE_GUTTER),
            pageSpacing = 12.dp,
            modifier = Modifier.fillMaxWidth(),
        ) { pageIdx ->
            val pageSlots: List<MusicShelfItem?> = if (pageIdx == 0) {
                pages[pageIdx] + null
            } else {
                pages[pageIdx]
            }
            val rows = pageSlots.chunked(3)
            Column(verticalArrangement = Arrangement.spacedBy(SPEED_DIAL_GAP)) {
                rows.forEach { rowItems ->
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(SPEED_DIAL_GAP),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        rowItems.forEach { item ->
                            if (item == null) {
                                // Black vinyl "Surprise me" tile with the V + equalizer logo
                                VinylRandomTile(
                                    onTap = onRandomSong,
                                    modifier = Modifier.weight(1f),
                                )
                            } else {
                                val isCurrent = currentSong?.id == item.id
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .aspectRatio(1f)
                                        .clip(RoundedCornerShape(VisionRadius.card))
                                        .background(palette.surfaceCard)
                                        .border(
                                            0.75.dp,
                                            if (isCurrent) palette.accent else palette.borderSubtle,
                                            RoundedCornerShape(VisionRadius.card),
                                        )
                                        .combinedClickable(
                                            onClick = { onItemClick(item) },
                                            onLongClick = {
                                                runCatching { view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS) }
                                                onItemMenu(item)
                                            },
                                        ),
                                ) {
                                    AsyncImage(
                                        model = item.artworkUrl,
                                        contentDescription = item.title,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                    Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .background(
                                                Brush.verticalGradient(
                                                    0f to Color.Transparent,
                                                    0.52f to Color.Transparent,
                                                    1f to Color.Black.copy(alpha = 0.84f),
                                                ),
                                            ),
                                    )
                                    if (item.id in pinnedIds) {
                                        Box(
                                            modifier = Modifier
                                                .align(Alignment.TopStart)
                                                .padding(6.dp)
                                                .size(20.dp)
                                                .clip(CircleShape)
                                                .background(Color.Black.copy(alpha = 0.65f)),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Icon(
                                                imageVector = MusicIcons.Pin,
                                                contentDescription = "Pinned",
                                                tint = palette.accent,
                                                modifier = Modifier.size(11.dp),
                                            )
                                        }
                                    }
                                    if (isCurrent) {
                                        Box(
                                            modifier = Modifier
                                                .align(Alignment.TopEnd)
                                                .padding(6.dp)
                                                .clip(CircleShape)
                                                .background(Color.Black.copy(alpha = 0.65f))
                                                .padding(5.dp),
                                        ) {
                                            AnimatedPlayingBars(isPlaying = isPlaying)
                                        }
                                    }
                                    Text(
                                        text = item.title,
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontSize = 11.5.sp,
                                            fontWeight = FontWeight.SemiBold,
                                        ),
                                        color = Color.White,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier
                                            .align(Alignment.BottomStart)
                                            .padding(horizontal = 8.dp, vertical = 7.dp),
                                    )
                                }
                            }
                        }
                        repeat(3 - rowItems.size) {
                            Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
        }
        if (pages.size > 1) {
            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                repeat(pages.size) { idx ->
                    val selected = pagerState.currentPage == idx
                    Box(
                        modifier = Modifier
                            .height(5.dp)
                            .width(if (selected) 16.dp else 5.dp)
                            .clip(CircleShape)
                            .background(if (selected) palette.accent else palette.textMuted.copy(alpha = 0.35f)),
                    )
                }
            }
        }
    }
}

/** 4-row horizontally scrolling track columns matching BitChord's Quick Picks & Recents pager. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TrackColumnsShelf(
    shelf: MusicShelf,
    currentSong: SongItem?,
    isPlaying: Boolean,
    onItemClick: (MusicShelfItem) -> Unit,
    onItemMenu: (MusicShelfItem) -> Unit,
) {
    val palette = MaterialTheme.visionPalette
    val view = LocalView.current
    Column(modifier = Modifier.padding(bottom = 24.dp)) {
        ShelfHeader(title = shelf.title, subtitle = shelf.subtitle)
        BoxWithConstraints {
            val columnWidth = (maxWidth - 48.dp).coerceAtLeast(260.dp)
            LazyRow(
                contentPadding = PaddingValues(horizontal = PAGE_GUTTER),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                items(shelf.items.chunked(TRACKS_PER_COLUMN)) { column ->
                    Column(
                        modifier = Modifier.width(columnWidth),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        column.forEach { item ->
                            val isCurrent = currentSong?.id == item.id
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(VisionRadius.md))
                                    .background(if (isCurrent) palette.overlaySelected else Color.Transparent)
                                    .combinedClickable(
                                        onClick = { onItemClick(item) },
                                        onLongClick = {
                                            runCatching { view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS) }
                                            onItemMenu(item)
                                        },
                                    )
                                    .padding(vertical = 5.dp, horizontal = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(width = if (item.isVideo) 84.dp else 54.dp, height = 54.dp)
                                        .clip(RoundedCornerShape(VisionRadius.md))
                                        .background(palette.surfaceCard)
                                        .border(0.5.dp, palette.borderSubtle, RoundedCornerShape(VisionRadius.md)),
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
                                        text = item.title,
                                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                        color = if (isCurrent) palette.accent else palette.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = item.subtitle,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = palette.textMuted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .size(42.dp)
                                        .clip(CircleShape)
                                        .clickable { onItemMenu(item) },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = MusicIcons.MoreVertical,
                                        contentDescription = "More options",
                                        tint = palette.textMuted,
                                        modifier = Modifier.size(19.dp),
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

/** Rich deep jewel-toned mood cards with crisp Lucide watermark icons. */
@Composable
private fun FindYourMoodShelf(
    moods: List<MoodTile>,
    onMoodClick: (MoodTile) -> Unit,
) {
    val palette = MaterialTheme.visionPalette
    Column(modifier = Modifier.padding(bottom = 24.dp)) {
        ShelfHeader(title = "Find your mood")
        LazyRow(
            contentPadding = PaddingValues(horizontal = PAGE_GUTTER),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(moods, key = { it.id }) { mood ->
                val icon = when (mood.id) {
                    "late_night" -> MusicIcons.Moon
                    "focus_flow" -> MusicIcons.Headphones
                    "workout" -> MusicIcons.Flame
                    "feel_good" -> MusicIcons.Sun
                    "relax" -> MusicIcons.Coffee
                    "party" -> MusicIcons.Sparkles
                    else -> MusicIcons.Music
                }
                Box(
                    modifier = Modifier
                        .width(148.dp)
                        .height(84.dp)
                        .clip(RoundedCornerShape(VisionRadius.xl))
                        .background(
                            Brush.linearGradient(
                                colors = listOf(Color(mood.accentHex), Color(mood.tintHex)),
                            ),
                        )
                        .border(
                            0.75.dp,
                            Color.White.copy(alpha = 0.16f),
                            RoundedCornerShape(VisionRadius.xl),
                        )
                        .clickable { onMoodClick(mood) },
                ) {
                    // Subtle soft light glow in top-left for depth
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.radialGradient(
                                    colors = listOf(Color.White.copy(alpha = 0.14f), Color.Transparent),
                                    radius = 220f,
                                ),
                            ),
                    )
                    // Crisp translucent Lucide icon in top-right corner
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = Color.White.copy(alpha = 0.34f),
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(top = 12.dp, end = 12.dp)
                            .size(30.dp),
                    )
                    // Bold mood label bottom-left
                    Text(
                        text = mood.title,
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                        ),
                        color = Color.White,
                        maxLines = 1,
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(start = 14.dp, bottom = 12.dp, end = 12.dp),
                    )
                }
            }
        }
    }
}

/** 16:9 widescreen music video shelf matching BitChord's `VideoShelfCard`. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun VideoCardShelf(
    shelf: MusicShelf,
    currentSong: SongItem?,
    isPlaying: Boolean,
    onItemClick: (MusicShelfItem) -> Unit,
    onItemMenu: (MusicShelfItem) -> Unit,
) {
    val palette = MaterialTheme.visionPalette
    val view = LocalView.current
    Column(modifier = Modifier.padding(bottom = 24.dp)) {
        ShelfHeader(title = shelf.title, subtitle = shelf.subtitle)
        LazyRow(
            contentPadding = PaddingValues(horizontal = PAGE_GUTTER),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            items(shelf.items, key = { "${shelf.key}_${it.id}_${it.title}" }) { item ->
                val isCurrent = currentSong?.id == item.id
                Column(
                    modifier = Modifier
                        .width(VIDEO_CARD_WIDTH)
                        .combinedClickable(
                            onClick = { onItemClick(item) },
                            onLongClick = {
                                runCatching { view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS) }
                                onItemMenu(item)
                            },
                        ),
                    verticalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(16f / 9f)
                            .clip(RoundedCornerShape(VisionRadius.lg))
                            .background(palette.surfaceCard)
                            .border(
                                0.75.dp,
                                if (isCurrent) palette.accent else palette.borderSubtle,
                                RoundedCornerShape(VisionRadius.lg),
                            ),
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
                                    .align(Alignment.BottomEnd)
                                    .padding(8.dp)
                                    .clip(CircleShape)
                                    .background(Color.Black.copy(alpha = 0.68f))
                                    .padding(6.dp),
                            ) {
                                AnimatedPlayingBars(isPlaying = isPlaying)
                            }
                        }
                    }
                    Text(
                        text = item.title,
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = if (isCurrent) palette.accent else palette.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = item.subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.textMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/** Horizontal square card shelf for albums, mixes, artists, and playlists. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun HorizontalCardShelf(
    shelf: MusicShelf,
    currentSong: SongItem?,
    isPlaying: Boolean,
    onItemClick: (MusicShelfItem) -> Unit,
    onItemMenu: (MusicShelfItem) -> Unit,
) {
    val palette = MaterialTheme.visionPalette
    val view = LocalView.current
    Column(modifier = Modifier.padding(bottom = 24.dp)) {
        ShelfHeader(title = shelf.title, subtitle = shelf.subtitle)
        LazyRow(
            contentPadding = PaddingValues(horizontal = PAGE_GUTTER),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            items(shelf.items, key = { "${shelf.key}_${it.id}_${it.title}" }) { item ->
                val isCurrent = currentSong?.id == item.id
                Column(
                    modifier = Modifier
                        .width(148.dp)
                        .combinedClickable(
                            onClick = { onItemClick(item) },
                            onLongClick = {
                                runCatching { view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS) }
                                onItemMenu(item)
                            },
                        ),
                    verticalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(148.dp)
                            .clip(RoundedCornerShape(VisionRadius.card))
                            .background(palette.surfaceCard)
                            .border(
                                0.75.dp,
                                if (isCurrent) palette.accent else palette.borderSubtle,
                                RoundedCornerShape(VisionRadius.card),
                            ),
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
                                    .align(Alignment.BottomEnd)
                                    .padding(8.dp)
                                    .clip(CircleShape)
                                    .background(Color.Black.copy(alpha = 0.65f))
                                    .padding(6.dp),
                            ) {
                                AnimatedPlayingBars(isPlaying = isPlaying)
                            }
                        }
                    }
                    Text(
                        text = item.title,
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = if (isCurrent) palette.accent else palette.textPrimary,
                        minLines = 1,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = item.subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.textMuted,
                        minLines = 1,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}
