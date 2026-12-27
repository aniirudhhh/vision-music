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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import com.visionmusic.app.data.BrowsePageDetail
import com.visionmusic.app.data.MusicShelf
import com.visionmusic.app.data.MusicShelfItem
import com.visionmusic.app.data.ShelfItemKind
import com.visionmusic.app.data.ShelfLayout
import com.visionmusic.app.data.SongItem
import com.visionmusic.app.ui.components.AnimatedPlayingBars
import com.visionmusic.app.ui.components.MusicIcons
import com.visionmusic.app.ui.components.ShimmerBlock
import com.visionmusic.app.ui.theme.RobotoCondensed
import com.visionmusic.app.ui.theme.VisionRadius
import com.visionmusic.app.ui.theme.visionPalette

/**
 * BitChord-inspired cinematic full-screen Artist page:
 * - Full-bleed portrait hero photo with true `BlendMode.DstIn` seamless alpha dissolve
 * - Scroll parallax & sticky translucent top bar fading in the artist name
 * - Glass listener/subscriber stat chips
 * - Signature Artist Action Row: Shuffle glass circle · Large white Play circle · Radio glass circle
 * - Top songs with expandable "Show more" toggle & live playing bars
 * - Albums, Singles & EPs, Videos (16:9), and circular "Fans might also like" related artists
 * - Expandable About biography card
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ArtistScreen(
    artistName: String,
    artworkUrl: String,
    detail: BrowsePageDetail?,
    isLoading: Boolean,
    currentSong: SongItem?,
    isPlaying: Boolean,
    bottomPadding: Dp,
    onBack: () -> Unit,
    onPlayTrack: (SongItem, List<SongItem>) -> Unit,
    onShuffleAll: (List<SongItem>) -> Unit,
    onStartArtistRadio: (SongItem) -> Unit,
    onOpenItem: (MusicShelfItem) -> Unit,
    onTrackMenu: (MusicShelfItem) -> Unit,
    onShare: () -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = MaterialTheme.visionPalette
    val view = LocalView.current
    val density = LocalDensity.current
    val listState = rememberLazyListState()
    var showAllSongs by remember { mutableStateOf(false) }
    var expandAbout by remember { mutableStateOf(false) }

    BackHandler(onBack = onBack)

    val tracks = detail?.tracks.orEmpty()
    val shelves = detail?.shelves.orEmpty()
    val shownName = detail?.title?.takeIf { it.isNotBlank() } ?: artistName
    val shownArt = com.visionmusic.app.data.YouTubeMusicClient.upscaleHeroArt(
        url = detail?.artworkUrl?.takeIf { it.isNotBlank() } ?: artworkUrl,
        isArtist = true,
    )
    val monthly = detail?.monthlyListenerCount.orEmpty()
    val subs = detail?.subscriberCountText.orEmpty()
    val bio = detail?.description.orEmpty()

    val scrollProgress by remember {
        derivedStateOf {
            if (listState.firstVisibleItemIndex > 0) 1f
            else (listState.firstVisibleItemScrollOffset / with(density) { 270.dp.toPx() }).coerceIn(0f, 1f)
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
        // Seamless blurred artist-photo ambient wash (decoded at 256px for tiny RAM/CPU cost)
        if (shownArt.isNotBlank()) {
            val ctx = LocalContext.current
            val backdropModel = remember(shownArt) {
                ImageRequest.Builder(ctx).data(shownArt).size(256, 256).build()
            }
            AsyncImage(
                model = backdropModel,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .then(if (Build.VERSION.SDK_INT >= 31) Modifier.blur(92.dp) else Modifier),
                alpha = 0.50f,
            )
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0f to Color.Black.copy(alpha = 0.18f),
                        0.45f to Color.Black.copy(alpha = 0.52f),
                        0.78f to Color.Black.copy(alpha = 0.84f),
                        1f to Color.Black.copy(alpha = 0.96f),
                    ),
                ),
        )

        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(bottom = bottomPadding + 28.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            // 1. Full-bleed portrait hero + title + stats + signature Play circle action row
            item(key = "artist_hero") {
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
                        // True DstIn alpha dissolve melting photo seamlessly into ambient backdrop
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                                .drawWithContent {
                                    drawContent()
                                    drawRect(
                                        brush = Brush.verticalGradient(
                                            0.00f to Color.Black,
                                            0.48f to Color.Black,
                                            0.66f to Color.Black.copy(alpha = 0.72f),
                                            0.82f to Color.Black.copy(alpha = 0.28f),
                                            1.00f to Color.Transparent,
                                        ),
                                        blendMode = BlendMode.DstIn,
                                    )
                                },
                        ) {
                            if (shownArt.isNotBlank()) {
                                AsyncImage(
                                    model = shownArt,
                                    contentDescription = shownName,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            } else {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .background(Brush.verticalGradient(listOf(Color(0xFF282832), Color(0xFF101014)))),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = MusicIcons.User,
                                        contentDescription = null,
                                        tint = Color.White.copy(alpha = 0.35f),
                                        modifier = Modifier.size(72.dp),
                                    )
                                }
                            }
                        }

                        // Subtle top scrim behind status bar & floating buttons
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(108.dp)
                                .align(Alignment.TopCenter)
                                .background(
                                    Brush.verticalGradient(
                                        0f to Color.Black.copy(alpha = 0.36f),
                                        1f to Color.Transparent,
                                    ),
                                ),
                        )

                        // Artist display name + glass stat chips
                        Column(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .padding(horizontal = 24.dp, vertical = 10.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                text = shownName,
                                style = MaterialTheme.typography.displayLarge.copy(
                                    fontFamily = RobotoCondensed,
                                    fontSize = 38.sp,
                                    lineHeight = 40.sp,
                                    fontWeight = FontWeight.Bold,
                                ),
                                color = Color.White,
                                textAlign = TextAlign.Center,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )

                            if (monthly.isNotBlank() || subs.isNotBlank()) {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    if (monthly.isNotBlank()) {
                                        ArtistStatPill(text = monthly)
                                    }
                                    if (subs.isNotBlank()) {
                                        ArtistStatPill(text = "$subs subscribers")
                                    }
                                }
                            }
                        }
                    }

                    // Signature BitChord Artist Action Row: [ Shuffle 52dp ] [ Play 70dp ] [ Radio 52dp ]
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp, bottom = 22.dp),
                        horizontalArrangement = Arrangement.spacedBy(24.dp, Alignment.CenterHorizontally),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(52.dp)
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = if (tracks.isNotEmpty()) 0.14f else 0.06f))
                                .border(0.75.dp, Color.White.copy(alpha = 0.18f), CircleShape)
                                .clickable(enabled = tracks.isNotEmpty()) {
                                    runCatching { view.performHapticFeedback(HapticFeedbackConstants.TEXT_HANDLE_MOVE) }
                                    onShuffleAll(tracks)
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = MusicIcons.Shuffle,
                                contentDescription = "Shuffle artist",
                                tint = Color.White.copy(alpha = if (tracks.isNotEmpty()) 1f else 0.35f),
                                modifier = Modifier.size(22.dp),
                            )
                        }

                        Box(
                            modifier = Modifier
                                .size(70.dp)
                                .clip(CircleShape)
                                .background(if (tracks.isNotEmpty()) Color.White else Color.White.copy(alpha = 0.25f))
                                .clickable(enabled = tracks.isNotEmpty()) {
                                    runCatching { view.performHapticFeedback(HapticFeedbackConstants.TEXT_HANDLE_MOVE) }
                                    onPlayTrack(tracks.first(), tracks)
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = MusicIcons.Play,
                                contentDescription = "Play artist",
                                tint = Color(0xFF111111),
                                modifier = Modifier.size(32.dp),
                            )
                        }

                        Box(
                            modifier = Modifier
                                .size(52.dp)
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = if (tracks.isNotEmpty()) 0.14f else 0.06f))
                                .border(0.75.dp, Color.White.copy(alpha = 0.18f), CircleShape)
                                .clickable(enabled = tracks.isNotEmpty()) {
                                    runCatching { view.performHapticFeedback(HapticFeedbackConstants.TEXT_HANDLE_MOVE) }
                                    onStartArtistRadio(tracks.first())
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = MusicIcons.Radio,
                                contentDescription = "Artist radio",
                                tint = Color.White.copy(alpha = if (tracks.isNotEmpty()) 1f else 0.35f),
                                modifier = Modifier.size(22.dp),
                            )
                        }
                    }
                }
            }

            // Loading state
            if (isLoading && tracks.isEmpty() && shelves.isEmpty()) {
                items(5) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        ShimmerBlock(Modifier.size(48.dp), RoundedCornerShape(VisionRadius.sm))
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            ShimmerBlock(Modifier.fillMaxWidth(0.66f).height(14.dp))
                            ShimmerBlock(Modifier.fillMaxWidth(0.38f).height(11.dp))
                        }
                    }
                }
            } else if (tracks.isEmpty() && shelves.isEmpty()) {
                item(key = "artist_empty") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 32.dp, vertical = 56.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text("Couldn't load artist", style = MaterialTheme.typography.titleMedium, color = Color.White)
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

            // 2. Top Songs section
            if (tracks.isNotEmpty()) {
                item(key = "artist_top_songs_header") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "Top songs",
                            style = MaterialTheme.typography.headlineLarge.copy(
                                fontFamily = RobotoCondensed,
                                fontSize = 24.sp,
                                fontWeight = FontWeight.Bold,
                            ),
                            color = Color.White,
                        )
                        if (tracks.size > 5) {
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(Color.White.copy(alpha = 0.12f))
                                    .clickable { showAllSongs = !showAllSongs }
                                    .padding(horizontal = 14.dp, vertical = 6.dp),
                            ) {
                                Text(
                                    text = if (showAllSongs) "Show less" else "Show all",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = Color.White,
                                )
                            }
                        }
                    }
                }

                val shownTracks = if (showAllSongs) tracks else tracks.take(5)
                itemsIndexed(shownTracks, key = { idx, t -> "at_${t.id}_$idx" }) { idx, track ->
                    val isCurrent = currentSong?.id == track.id
                    Column {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(if (isCurrent) Color.White.copy(alpha = 0.10f) else Color.Transparent)
                                .combinedClickable(
                                    onClick = { onPlayTrack(track, tracks) },
                                    onLongClick = {
                                        runCatching { view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS) }
                                        onTrackMenu(
                                            MusicShelfItem(
                                                id = track.id,
                                                title = track.title,
                                                subtitle = track.artist,
                                                artworkUrl = track.artworkUrl.ifBlank { shownArt },
                                                kind = ShelfItemKind.SONG,
                                                durationSec = track.durationSec,
                                                isVideo = track.isVideo,
                                            ),
                                        )
                                    },
                                )
                                .padding(start = 18.dp, end = 10.dp, top = 9.dp, bottom = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            val thumbUrl = track.artworkUrl.ifBlank { shownArt }
                            val isWide = com.visionmusic.app.data.YouTubeMusicClient.isWideThumbnail(thumbUrl, track.isVideo)
                            Box(
                                modifier = Modifier
                                    .width(if (isWide) 84.dp else 48.dp)
                                    .height(48.dp)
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
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = track.title,
                                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                                    color = if (isCurrent) Color.White else Color.White.copy(alpha = 0.94f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = track.artist,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color.White.copy(alpha = 0.62f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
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
                                                artworkUrl = track.artworkUrl.ifBlank { shownArt },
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
                        if (idx < shownTracks.lastIndex) {
                            val thumbUrl = track.artworkUrl.ifBlank { shownArt }
                            val isWide = com.visionmusic.app.data.YouTubeMusicClient.isWideThumbnail(thumbUrl, track.isVideo)
                            HorizontalDivider(
                                color = Color.White.copy(alpha = 0.08f),
                                modifier = Modifier.padding(start = if (isWide) 116.dp else 80.dp, end = 18.dp),
                            )
                        }
                    }
                }
                item(key = "artist_songs_spacer") { Spacer(Modifier.height(22.dp)) }
            }

            // 3. Discography, Videos & Related Artists shelves
            items(shelves, key = { "as_${it.key}" }) { shelf ->
                ArtistShelfSection(
                    shelf = shelf,
                    onItemClick = onOpenItem,
                    onItemMenu = onTrackMenu,
                )
            }

            // 4. Expandable About card
            if (bio.isNotBlank()) {
                item(key = "artist_about") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp, vertical = 10.dp)
                            .clip(RoundedCornerShape(VisionRadius.xl))
                            .background(Color.White.copy(alpha = 0.07f))
                            .border(0.75.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(VisionRadius.xl))
                            .clickable { expandAbout = !expandAbout }
                            .padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "About",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = Color.White,
                        )
                        Text(
                            text = bio,
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color.White.copy(alpha = 0.78f),
                            maxLines = if (expandAbout) Int.MAX_VALUE else 4,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = if (expandAbout) "Show less" else "Read more",
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White.copy(alpha = 0.56f),
                        )
                    }
                }
            }
        }

        // Floating sticky top bar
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
                    Icon(MusicIcons.Back, "Back", tint = Color.White, modifier = Modifier.size(20.dp))
                }

                AnimatedVisibility(
                    visible = topBarVisible,
                    enter = fadeIn(tween(180)),
                    exit = fadeOut(tween(140)),
                    modifier = Modifier.weight(1f).padding(horizontal = 12.dp),
                ) {
                    Text(
                        text = shownName,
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
                    Icon(MusicIcons.Share, "Share", tint = Color.White, modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}

@Composable
private fun ArtistStatPill(text: String) {
    Box(
        modifier = Modifier
            .clip(CircleShape)
            .background(Color.White.copy(alpha = 0.14f))
            .border(0.75.dp, Color.White.copy(alpha = 0.16f), CircleShape)
            .padding(horizontal = 12.dp, vertical = 5.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
            color = Color.White.copy(alpha = 0.92f),
            maxLines = 1,
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ArtistShelfSection(
    shelf: MusicShelf,
    onItemClick: (MusicShelfItem) -> Unit,
    onItemMenu: (MusicShelfItem) -> Unit,
) {
    val palette = MaterialTheme.visionPalette
    val view = LocalView.current
    val isArtistShelf = shelf.items.all { it.kind == ShelfItemKind.ARTIST }
    val isVideoShelf = shelf.layout == ShelfLayout.VIDEO

    Column(modifier = Modifier.padding(bottom = 24.dp)) {
        Text(
            text = shelf.title,
            style = MaterialTheme.typography.headlineLarge.copy(
                fontFamily = RobotoCondensed,
                fontSize = 23.sp,
                fontWeight = FontWeight.Bold,
            ),
            color = Color.White,
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp),
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = 18.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            items(shelf.items, key = { "${shelf.key}_${it.id}_${it.title}" }) { item ->
                val itemWide = !isArtistShelf && (
                    isVideoShelf || com.visionmusic.app.data.YouTubeMusicClient.isWideThumbnail(item.artworkUrl, item.isVideo)
                )
                val shelfHeight = when {
                    isVideoShelf -> 128.dp
                    isArtistShelf -> 118.dp
                    else -> 144.dp
                }
                val cardWidth = when {
                    itemWide -> if (isVideoShelf) 228.dp else 256.dp
                    isArtistShelf -> 118.dp
                    else -> 144.dp
                }
                Column(
                    modifier = Modifier
                        .width(cardWidth)
                        .combinedClickable(
                            onClick = { onItemClick(item) },
                            onLongClick = {
                                runCatching { view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS) }
                                onItemMenu(item)
                            },
                        ),
                    horizontalAlignment = if (isArtistShelf) Alignment.CenterHorizontally else Alignment.Start,
                    verticalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    val shape = if (isArtistShelf) CircleShape else RoundedCornerShape(VisionRadius.card)
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(shelfHeight)
                            .clip(shape)
                            .background(palette.surfaceCard)
                            .border(0.75.dp, Color.White.copy(alpha = 0.12f), shape),
                    ) {
                        AsyncImage(
                            model = item.artworkUrl,
                            contentDescription = item.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                    Text(
                        text = item.title,
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = Color.White,
                        minLines = 1,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = if (isArtistShelf) TextAlign.Center else TextAlign.Start,
                    )
                    Text(
                        text = item.subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.6f),
                        minLines = 1,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = if (isArtistShelf) TextAlign.Center else TextAlign.Start,
                    )
                }
            }
        }
    }
}
