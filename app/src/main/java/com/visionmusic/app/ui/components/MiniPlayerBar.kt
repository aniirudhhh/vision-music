package com.visionmusic.app.ui.components

import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import coil3.compose.AsyncImage
import com.visionmusic.app.data.SongItem
import com.visionmusic.app.ui.nav.FloatingNavigationBar
import com.visionmusic.app.ui.nav.FloatingNavigationItem
import com.visionmusic.app.ui.nav.VisionNavBarScrollState
import com.visionmusic.app.ui.nav.glass.GlassBarSurface
import com.visionmusic.app.ui.theme.visionPalette
import dev.chrisbanes.haze.HazeState

private val DockEasing = CubicBezierEasing(0.2f, 0f, 0f, 1f)
private val COLLAPSED_NAV_WIDTH = 188.dp
private val COLLAPSED_DISC_SIZE = 48.dp
private val DOCK_GAP = 10.dp
private val EXPANDED_MINI_HEIGHT = 60.dp

/**
 * Single coordinated bottom dock pairing VISION's FloatingNavigationBar with a
 * morphing liquid-glass MiniPlayer:
 * - Expanded (`labelFraction = 1f`, at top / scrolling up):
 *   Full capsule MiniPlayer (circular art + title + artist + Play/Pause ring + Next)
 *   floating cleanly `8.dp` above the full expanded navbar.
 * - Collapsed (`labelFraction = 0f`, scrolling down):
 *   Navbar shrinks to `48.dp` icons-only and slides left, while the MiniPlayer smoothly
 *   morphs down & right into a `48.dp` circular artwork + progress ring disc beside it.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MorphingMusicNavDock(
    items: List<FloatingNavigationItem>,
    scrollState: VisionNavBarScrollState,
    hazeState: HazeState?,
    accentColor: Color,
    song: SongItem?,
    showMiniPlayer: Boolean,
    isPlaying: Boolean,
    isLoading: Boolean,
    positionMsProvider: () -> Long,
    durationMs: Long,
    onTogglePlay: () -> Unit,
    onNext: () -> Unit,
    onOpenNowPlaying: () -> Unit,
    interactive: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val labelFraction by animateFloatAsState(
        targetValue = scrollState.labelVisibility,
        animationSpec = tween(280, easing = DockEasing),
        label = "dock_label_fraction",
    )
    val miniPresence by animateFloatAsState(
        targetValue = if (song != null && showMiniPlayer) 1f else 0f,
        animationSpec = tween(140, easing = DockEasing),
        label = "dock_mini_presence",
    )

    // Slide navbar left only when collapsed AND miniplayer is visible
    val sideBySideFactor = miniPresence * (1f - labelFraction)

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(bottom = 12.dp)
            .then(if (!interactive) Modifier.clearAndSetSemantics {} else Modifier),
        contentAlignment = Alignment.BottomCenter,
    ) {
        val available = maxWidth
        val expandedNavWidth = (available - 56.dp).coerceIn(220.dp, 400.dp)
        val navWidth = lerp(COLLAPSED_NAV_WIDTH.coerceAtMost(expandedNavWidth), expandedNavWidth, labelFraction)
        val navOffsetX = lerp(0.dp, -((COLLAPSED_DISC_SIZE + DOCK_GAP) / 2), sideBySideFactor)

        // Expanded capsule width above navbar
        val expandedMiniWidth = (available - 48.dp).coerceIn(240.dp, 400.dp)
        val miniWidth = lerp(COLLAPSED_DISC_SIZE, expandedMiniWidth, labelFraction)
        val miniHeight = lerp(COLLAPSED_DISC_SIZE, EXPANDED_MINI_HEIGHT, labelFraction)
        val miniOffsetX = lerp((COLLAPSED_NAV_WIDTH.coerceAtMost(expandedNavWidth) + DOCK_GAP) / 2, 0.dp, labelFraction)
        val miniOffsetY = lerp(0.dp, -(64.dp + 8.dp), labelFraction)

        // 1. FloatingNavigationBar (exact liquid-glass jelly bar)
        FloatingNavigationBar(
            items = items,
            hazeState = hazeState,
            scrollState = scrollState,
            accentColor = accentColor,
            labelFractionOverride = labelFraction,
            barWidthOverride = navWidth,
            applyContainerPadding = false,
            modifier = Modifier.graphicsLayer {
                translationX = with(density) { navOffsetX.toPx() }
            },
        )

        // 2. Single morphing MiniPlayer capsule ↔ circular artwork disc
        if (song != null && miniPresence > 0.01f) {
            MorphingMiniPlayer(
                song = song,
                isPlaying = isPlaying,
                isLoading = isLoading,
                positionMsProvider = positionMsProvider,
                durationMs = durationMs,
                expandFraction = labelFraction,
                hazeState = hazeState,
                interactive = interactive,
                onClick = onOpenNowPlaying,
                onTogglePlay = onTogglePlay,
                onNext = onNext,
                modifier = Modifier
                    .graphicsLayer {
                        translationX = with(density) { miniOffsetX.toPx() }
                        translationY = with(density) { miniOffsetY.toPx() }
                        alpha = miniPresence
                        val s = 0.85f + 0.15f * miniPresence
                        scaleX = s
                        scaleY = s
                    }
                    .width(miniWidth)
                    .height(miniHeight),
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MorphingMiniPlayer(
    song: SongItem,
    isPlaying: Boolean,
    isLoading: Boolean,
    positionMsProvider: () -> Long,
    durationMs: Long,
    expandFraction: Float,
    hazeState: HazeState?,
    interactive: Boolean,
    onClick: () -> Unit,
    onTogglePlay: () -> Unit,
    onNext: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = MaterialTheme.visionPalette
    val view = LocalView.current

    val expandedAlpha = ((expandFraction - 0.35f) / 0.65f).coerceIn(0f, 1f)
    val discRingAlpha = ((0.42f - expandFraction) / 0.42f).coerceIn(0f, 1f)
    val artSize = lerp(38.dp, 42.dp, expandFraction)
    val artStartPad = lerp(5.dp, 9.dp, expandFraction)
    val pillShape = RoundedCornerShape(50)

    Box(
        modifier = modifier
            .then(
                if (palette.isLight) {
                    Modifier.shadow(
                        elevation = 14.dp,
                        shape = pillShape,
                        clip = false,
                        ambientColor = Color.Black.copy(alpha = 0.20f),
                        spotColor = Color.Black.copy(alpha = 0.24f),
                    )
                } else {
                    Modifier
                },
            )
            .clip(pillShape)
            .combinedClickable(
                enabled = interactive,
                onClick = onClick,
                onLongClick = {
                    if (expandFraction < 0.5f) {
                        runCatching { view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS) }
                        onTogglePlay()
                    }
                },
            ),
    ) {
        // Exact matching liquid-glass backdrop (real Haze blur + AGSL rim shader)
        GlassBarSurface(
            hazeState = hazeState,
            modifier = Modifier.matchParentSize(),
            glowStrength = 1f,
        )

        // Expanded content row (fades out gracefully as the pill morphs into a disc)
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = artStartPad, end = if (expandFraction > 0.2f) 8.dp else 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp * expandedAlpha),
        ) {
            // Circular album artwork (always visible, smoothly centered at collapsed 48.dp)
            Box(
                modifier = Modifier
                    .size(artSize)
                    .clip(CircleShape)
                    .background(palette.surfaceCard)
                    .border(0.75.dp, palette.borderDefault, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                AsyncImage(
                    model = song.artworkUrl,
                    contentDescription = song.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                // Show subtle paused indicator inside the disc when collapsed
                if (!isPlaying && !isLoading && discRingAlpha > 0.05f) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer { alpha = discRingAlpha }
                            .background(Color.Black.copy(alpha = 0.42f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = MusicIcons.Play,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }

            if (expandedAlpha > 0.02f) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .graphicsLayer { alpha = expandedAlpha },
                    verticalArrangement = Arrangement.spacedBy(1.dp),
                ) {
                    Text(
                        text = song.title,
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = palette.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val artistText = com.visionmusic.app.data.cleanArtistLabel(song.artist)
                    if (artistText.isNotBlank()) {
                        Text(
                            text = artistText,
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.textMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                // Expanded Play/Pause button with circular progress ring
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .graphicsLayer { alpha = expandedAlpha }
                        .clip(CircleShape)
                        .background(palette.accent.copy(alpha = 0.14f))
                        .clickable(onClick = onTogglePlay),
                    contentAlignment = Alignment.Center,
                ) {
                    if (isLoading) {
                        CircularProgressIndicator(
                            color = palette.accent,
                            trackColor = palette.borderDefault,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(34.dp),
                        )
                    } else {
                        ProgressRing(
                            positionMsProvider = positionMsProvider,
                            durationMs = durationMs,
                            accentColor = palette.accent,
                            strokeWidthDp = 1.8f,
                            insetDp = 1f,
                        )
                        Icon(
                            imageVector = if (isPlaying) MusicIcons.Pause else MusicIcons.Play,
                            contentDescription = if (isPlaying) "Pause" else "Play",
                            tint = palette.textPrimary,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }

                // Next button
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .graphicsLayer { alpha = expandedAlpha }
                        .clip(CircleShape)
                        .clickable(onClick = onNext),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = MusicIcons.Next,
                        contentDescription = "Next track",
                        tint = palette.textSecondary,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }

        // Outer circular progress ring when collapsed into the 48.dp disc
        if (discRingAlpha > 0.02f) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = discRingAlpha },
            ) {
                if (isLoading) {
                    CircularProgressIndicator(
                        color = palette.accent,
                        trackColor = palette.borderDefault,
                        strokeWidth = 2.4.dp,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(1.5.dp),
                    )
                } else {
                    ProgressRing(
                        positionMsProvider = positionMsProvider,
                        durationMs = durationMs,
                        accentColor = palette.accent,
                        strokeWidthDp = 2.4f,
                        insetDp = 1.5f,
                    )
                }
            }
        }
    }
}

@Composable
private fun ProgressRing(
    positionMsProvider: () -> Long,
    durationMs: Long,
    accentColor: Color,
    strokeWidthDp: Float,
    insetDp: Float,
) {
    val trackColor = MaterialTheme.visionPalette.borderDefault
    Canvas(
        modifier = Modifier
            .fillMaxSize()
            .padding(insetDp.dp),
    ) {
        val strokePx = strokeWidthDp.dp.toPx()
        val progress = if (durationMs > 0L) (positionMsProvider().toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f
        drawArc(
            color = trackColor,
            startAngle = -90f,
            sweepAngle = 360f,
            useCenter = false,
            style = Stroke(width = strokePx, cap = StrokeCap.Round),
        )
        if (progress > 0f) {
            drawArc(
                color = accentColor,
                startAngle = -90f,
                sweepAngle = progress * 360f,
                useCenter = false,
                style = Stroke(width = strokePx, cap = StrokeCap.Round),
            )
        }
    }
}
