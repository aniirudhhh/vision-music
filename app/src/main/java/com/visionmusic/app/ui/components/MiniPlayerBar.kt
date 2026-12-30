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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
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
import com.visionmusic.app.player.automix.AudioVisualizerTap
import com.visionmusic.app.player.automix.MiniPlayerVisualizerStyle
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
    showVisualizer: Boolean = true,
    visualizerStyle: MiniPlayerVisualizerStyle = MiniPlayerVisualizerStyle.CENTER_BARS,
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
                showVisualizer = showVisualizer,
                visualizerStyle = visualizerStyle,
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
    showVisualizer: Boolean,
    visualizerStyle: MiniPlayerVisualizerStyle,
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

        // Beta: full-width start-to-end live audio-reactive visualizer wash behind content
        val playFade by animateFloatAsState(
            targetValue = if (isPlaying) 1f else 0f,
            animationSpec = tween(durationMillis = 220),
            label = "visualizer_play_fade",
        )
        val effectiveVisAlpha = expandedAlpha * playFade
        val visualizerVisible = showVisualizer && isPlaying && expandedAlpha > 0.04f && interactive
        if (showVisualizer && effectiveVisAlpha > 0.01f) {
            MiniPlayerVisualizerWash(
                isPlaying = isPlaying,
                active = visualizerVisible,
                style = visualizerStyle,
                accentColor = palette.accent,
                isLight = palette.isLight,
                alpha = effectiveVisAlpha,
                modifier = Modifier.matchParentSize(),
            )
        }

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
private fun MiniPlayerVisualizerWash(
    isPlaying: Boolean,
    active: Boolean,
    style: MiniPlayerVisualizerStyle,
    accentColor: Color,
    isLight: Boolean,
    alpha: Float,
    modifier: Modifier = Modifier,
) {
    val barCount = AudioVisualizerTap.BAR_COUNT
    val targetBars = remember { FloatArray(barCount) }
    val smoothBars = remember { FloatArray(barCount) }
    val peakBars = remember { FloatArray(barCount) }
    val wavePathA = remember { Path() }
    val wavePathB = remember { Path() }
    var frameTick by remember { mutableIntStateOf(0) }
    var phaseSec by remember { mutableFloatStateOf(0f) }

    DisposableEffect(active) {
        if (active) AudioVisualizerTap.acquireConsumer()
        onDispose {
            if (active) AudioVisualizerTap.releaseConsumer()
        }
    }

    LaunchedEffect(active, isPlaying) {
        if (!active) {
            return@LaunchedEffect
        }
        var lastNs = 0L
        while (true) {
            val nowNs = withFrameNanos { it }
            val dt = if (lastNs == 0L) 0.016f else ((nowNs - lastNs) / 1_000_000_000f).coerceIn(0f, 0.05f)
            lastNs = nowNs
            if (isPlaying) {
                AudioVisualizerTap.readBars(targetBars)
                phaseSec = (phaseSec + dt * 2.2f) % 62.8318f
            } else {
                targetBars.fill(0f)
            }
            var maxDelta = 0f
            for (i in 0 until barCount) {
                val target = targetBars[i]
                val cur = smoothBars[i]
                val rate = if (target > cur) 0.46f else 0.12f
                val next = cur + (target - cur) * rate
                val clamped = if (next < 0.006f && target == 0f) 0f else next
                val d = kotlin.math.abs(clamped - cur)
                if (d > maxDelta) maxDelta = d
                smoothBars[i] = clamped
                // Slow-falling peak caps for Horizon EQ
                peakBars[i] = if (clamped >= peakBars[i]) clamped else (peakBars[i] - dt * 0.42f).coerceAtLeast(0f)
            }
            frameTick++
            if (!isPlaying && maxDelta < 0.002f && smoothBars.all { it <= 0f } && peakBars.all { it <= 0f }) {
                break
            }
        }
    }

    val coreColor = if (isLight) accentColor.copy(alpha = 0.22f * alpha) else accentColor.copy(alpha = 0.34f * alpha)
    val edgeColor = if (isLight) accentColor.copy(alpha = 0.07f * alpha) else accentColor.copy(alpha = 0.12f * alpha)
    val strongColor = if (isLight) accentColor.copy(alpha = 0.28f * alpha) else accentColor.copy(alpha = 0.42f * alpha)
    val verticalBrush = remember(coreColor, edgeColor) {
        Brush.verticalGradient(0f to edgeColor, 0.5f to coreColor, 1f to edgeColor)
    }
    val floorBrush = remember(strongColor, edgeColor) {
        Brush.verticalGradient(0f to edgeColor, 0.55f to coreColor, 1f to strongColor)
    }

    Canvas(modifier = modifier) {
        if (frameTick < 0) return@Canvas
        drawVisualizerStyle(
            style = style,
            bars = smoothBars,
            peaks = peakBars,
            phase = phaseSec,
            accentColor = accentColor,
            isLight = isLight,
            alpha = alpha,
            verticalBrush = verticalBrush,
            floorBrush = floorBrush,
            wavePathA = wavePathA,
            wavePathB = wavePathB,
            isCompactPreview = false,
        )
    }
}

/**
 * Live animated mini-preview rendered inside the Settings → Interface visualizer style picker.
 */
@Composable
internal fun MiniPlayerVisualizerPreview(
    style: MiniPlayerVisualizerStyle,
    accentColor: Color,
    isLight: Boolean,
    modifier: Modifier = Modifier,
) {
    val barCount = AudioVisualizerTap.BAR_COUNT
    val bars = remember { FloatArray(barCount) }
    val peaks = remember { FloatArray(barCount) }
    val wavePathA = remember { Path() }
    val wavePathB = remember { Path() }
    var frameTick by remember { mutableIntStateOf(0) }
    var phase by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(style) {
        var lastNs = 0L
        while (true) {
            val nowNs = withFrameNanos { it }
            val dt = if (lastNs == 0L) 0.016f else ((nowNs - lastNs) / 1_000_000_000f).coerceIn(0f, 0.05f)
            lastNs = nowNs
            phase = (phase + dt * 2.8f) % 62.8318f
            val beat = 0.52f + 0.42f * kotlin.math.abs(kotlin.math.sin(phase * 1.15f))
            for (i in 0 until barCount) {
                val dist = kotlin.math.abs((i + 0.5f) / barCount.toFloat() - 0.5f) * 2f
                val env = (1f - dist * 0.42f).coerceIn(0.35f, 1f)
                val wave = 0.45f + 0.55f * kotlin.math.sin(phase * 1.7f - dist * 5.2f + i * 0.19f) * 0.5f + 0.25f * kotlin.math.cos(phase * 2.6f + i * 0.7f)
                val v = (wave * beat * env).coerceIn(0.08f, 1f)
                bars[i] = bars[i] + (v - bars[i]) * 0.28f
                peaks[i] = if (bars[i] >= peaks[i]) bars[i] else (peaks[i] - dt * 0.45f).coerceAtLeast(bars[i])
            }
            frameTick++
        }
    }

    val coreColor = if (isLight) accentColor.copy(alpha = 0.55f) else accentColor.copy(alpha = 0.72f)
    val edgeColor = if (isLight) accentColor.copy(alpha = 0.18f) else accentColor.copy(alpha = 0.26f)
    val strongColor = if (isLight) accentColor.copy(alpha = 0.68f) else accentColor.copy(alpha = 0.85f)
    val verticalBrush = remember(coreColor, edgeColor) {
        Brush.verticalGradient(0f to edgeColor, 0.5f to coreColor, 1f to edgeColor)
    }
    val floorBrush = remember(strongColor, edgeColor) {
        Brush.verticalGradient(0f to edgeColor, 0.5f to coreColor, 1f to strongColor)
    }

    Canvas(modifier = modifier) {
        if (frameTick < 0) return@Canvas
        drawVisualizerStyle(
            style = style,
            bars = bars,
            peaks = peaks,
            phase = phase,
            accentColor = accentColor,
            isLight = isLight,
            alpha = 1f,
            verticalBrush = verticalBrush,
            floorBrush = floorBrush,
            wavePathA = wavePathA,
            wavePathB = wavePathB,
            isCompactPreview = true,
        )
    }
}

private fun DrawScope.drawVisualizerStyle(
    style: MiniPlayerVisualizerStyle,
    bars: FloatArray,
    peaks: FloatArray,
    phase: Float,
    accentColor: Color,
    isLight: Boolean,
    alpha: Float,
    verticalBrush: Brush,
    floorBrush: Brush,
    wavePathA: Path,
    wavePathB: Path,
    isCompactPreview: Boolean,
) {
    val w = size.width
    val h = size.height
    if (w <= 0f || h <= 0f) return
    val count = bars.size

    when (style) {
        MiniPlayerVisualizerStyle.CENTER_BARS -> {
            val step = w / count.toFloat()
            val barWidth = (step * 0.56f).coerceIn(1.8.dp.toPx(), 5.dp.toPx())
            val corner = CornerRadius(barWidth * 0.5f, barWidth * 0.5f)
            val centerY = h * 0.5f
            val maxHalfHeight = h * 0.44f
            val minHalfHeight = if (isCompactPreview) 1.1.dp.toPx() else 1.6.dp.toPx()

            for (i in 0 until count) {
                val energy = bars[i]
                val fracX = (i + 0.5f) / count.toFloat()
                val endFade = minOf(fracX / 0.055f, (1f - fracX) / 0.055f, 1f)
                val halfH = (minHalfHeight + (maxHalfHeight - minHalfHeight) * energy * endFade)
                    .coerceAtLeast(minHalfHeight * 0.75f)
                val x = i * step + (step - barWidth) * 0.5f
                drawRoundRect(
                    brush = verticalBrush,
                    topLeft = Offset(x, centerY - halfH),
                    size = Size(barWidth, halfH * 2f),
                    cornerRadius = corner,
                    alpha = (0.45f + 0.55f * energy) * endFade,
                )
            }
        }

        MiniPlayerVisualizerStyle.HORIZON_EQ -> {
            val step = w / count.toFloat()
            val barWidth = (step * 0.62f).coerceIn(1.8.dp.toPx(), 5.5.dp.toPx())
            val corner = CornerRadius(barWidth * 0.4f, barWidth * 0.4f)
            val bottomPad = if (isCompactPreview) 1.5.dp.toPx() else 2.dp.toPx()
            val maxBarH = (h - bottomPad * 2f) * 0.86f
            val minBarH = if (isCompactPreview) 1.6.dp.toPx() else 2.8.dp.toPx()
            val peakH = if (isCompactPreview) 1.4.dp.toPx() else 2.dp.toPx()
            val peakColor = if (isLight) {
                accentColor.copy(alpha = (if (isCompactPreview) 0.78f else 0.38f) * alpha)
            } else {
                accentColor.copy(alpha = (if (isCompactPreview) 0.90f else 0.50f) * alpha)
            }

            for (i in 0 until count) {
                val energy = bars[i]
                val peak = peaks[i].coerceAtLeast(energy)
                val fracX = (i + 0.5f) / count.toFloat()
                val endFade = minOf(fracX / 0.06f, (1f - fracX) / 0.06f, 1f)
                val barH = (minBarH + (maxBarH - minBarH) * energy * endFade).coerceAtLeast(minBarH * 0.8f)
                val x = i * step + (step - barWidth) * 0.5f
                val topY = h - bottomPad - barH
                drawRoundRect(
                    brush = floorBrush,
                    topLeft = Offset(x, topY),
                    size = Size(barWidth, barH),
                    cornerRadius = corner,
                    alpha = (0.48f + 0.52f * energy) * endFade,
                )
                if (peak > 0.08f) {
                    val peakY = (h - bottomPad - (minBarH + (maxBarH - minBarH) * peak * endFade) - peakH * 1.4f)
                        .coerceAtLeast(bottomPad)
                    drawRoundRect(
                        color = peakColor,
                        topLeft = Offset(x, peakY),
                        size = Size(barWidth, peakH),
                        cornerRadius = corner,
                        alpha = endFade * (0.35f + 0.65f * peak),
                    )
                }
            }
        }

        MiniPlayerVisualizerStyle.RIBBON_WAVE -> {
            // Derive smooth bass, mid & treble energies from center-out symmetric bars
            val mid = count / 2
            var bassSum = 0f
            var trebleSum = 0f
            for (k in 0 until 5) {
                bassSum += bars[(mid + k).coerceIn(0, count - 1)]
                trebleSum += bars[k]
            }
            val bass = (bassSum / 5f).coerceIn(0f, 1f)
            val treble = (trebleSum / 5f).coerceIn(0f, 1f)
            val centerY = h * 0.5f
            val ampA = h * (0.10f + 0.30f * bass)
            val ampB = h * (0.08f + 0.24f * (bass * 0.45f + treble * 0.55f))
            val samples = 48

            wavePathA.reset()
            wavePathB.reset()
            for (s in 0..samples) {
                val u = s.toFloat() / samples.toFloat()
                val x = u * w
                val env = kotlin.math.sin(u * kotlin.math.PI).toFloat().coerceAtLeast(0f)
                val barIdx = (u * (count - 1)).toInt().coerceIn(0, count - 1)
                val localMod = 0.55f + 0.45f * bars[barIdx]
                val yA = centerY + kotlin.math.sin(u * 9.4f + phase * 1.45f) * ampA * env * localMod
                val yB = centerY + kotlin.math.sin(u * 13.8f - phase * 1.90f + 1.2f) * ampB * env * localMod
                if (s == 0) {
                    wavePathA.moveTo(x, yA)
                    wavePathB.moveTo(x, yB)
                } else {
                    wavePathA.lineTo(x, yA)
                    wavePathB.lineTo(x, yB)
                }
            }

            val strokeA = (if (isCompactPreview) 2.2.dp else 3.dp).toPx()
            val strokeB = (if (isCompactPreview) 1.5.dp else 2.dp).toPx()
            val baseA = if (isCompactPreview) 0.85f else if (isLight) 0.26f else 0.40f
            val baseB = if (isCompactPreview) 0.48f else if (isLight) 0.16f else 0.25f

            drawPath(
                path = wavePathA,
                color = accentColor.copy(alpha = baseA * alpha),
                style = Stroke(width = strokeA, cap = StrokeCap.Round),
            )
            drawPath(
                path = wavePathB,
                color = accentColor.copy(alpha = baseB * alpha),
                style = Stroke(width = strokeB, cap = StrokeCap.Round),
            )
            // Soft inner fill glow following primary wave ribbon
            wavePathA.lineTo(w, centerY)
            wavePathA.lineTo(0f, centerY)
            wavePathA.close()
            drawPath(
                path = wavePathA,
                color = accentColor.copy(alpha = (if (isCompactPreview) 0.16f else if (isLight) 0.08f else 0.12f) * alpha),
            )
        }

        MiniPlayerVisualizerStyle.DOT_MATRIX -> {
            val cols = if (isCompactPreview) 18 else 24
            val rows = if (isCompactPreview) 4 else 6
            val stepX = w / cols.toFloat()
            val stepY = h / (rows + 1f)
            val dotRadius = minOf(stepX * 0.24f, stepY * 0.30f).coerceIn(1.2.dp.toPx(), 2.8.dp.toPx())
            val dimAlpha = if (isCompactPreview) 0.14f else if (isLight) 0.04f else 0.06f
            val litAlpha = if (isCompactPreview) 0.88f else if (isLight) 0.28f else 0.42f

            for (c in 0 until cols) {
                val srcIdx = ((c.toFloat() / (cols - 1).coerceAtLeast(1)) * (count - 1)).toInt().coerceIn(0, count - 1)
                val energy = bars[srcIdx]
                val fracX = (c + 0.5f) / cols.toFloat()
                val endFade = minOf(fracX / 0.06f, (1f - fracX) / 0.06f, 1f)
                val litRows = (energy * rows * endFade).coerceIn(0f, rows.toFloat())
                val cx = (c + 0.5f) * stepX
                for (r in 0 until rows) {
                    val cy = h - (r + 1f) * stepY
                    val rowFill = (litRows - r).coerceIn(0f, 1f)
                    val a = (dimAlpha + (litAlpha - dimAlpha) * rowFill) * endFade * alpha
                    drawCircle(
                        color = accentColor.copy(alpha = a),
                        radius = dotRadius * (0.78f + 0.22f * rowFill),
                        center = Offset(cx, cy),
                    )
                }
            }
        }

        MiniPlayerVisualizerStyle.AURORA_PULSE -> {
            val mid = count / 2
            val bass = ((bars[mid - 2] + bars[mid - 1] + bars[mid] + bars[mid + 1]) * 0.25f).coerceIn(0f, 1f)
            val midE = ((bars[5] + bars[6] + bars[count - 7] + bars[count - 6]) * 0.25f).coerceIn(0f, 1f)
            val hiE = ((bars[0] + bars[1] + bars[count - 2] + bars[count - 1]) * 0.25f).coerceIn(0f, 1f)
            val boost = if (isCompactPreview) 1.8f else 1f
            val drift = kotlin.math.sin(phase * 0.65f) * w * 0.12f

            val leftCenter = Offset(w * 0.24f + drift * 0.5f, h * (0.52f + kotlin.math.cos(phase * 0.5f) * 0.12f))
            val midCenter = Offset(w * 0.52f - drift * 0.65f, h * 0.5f)
            val rightCenter = Offset(w * 0.80f + drift * 0.45f, h * (0.48f - kotlin.math.sin(phase * 0.7f) * 0.12f))

            val rLeft = w * (0.28f + 0.16f * midE)
            val rMid = w * (0.34f + 0.22f * bass)
            val rRight = w * (0.26f + 0.16f * hiE)

            val aLeft = ((if (isLight) 0.14f else 0.20f) + 0.16f * midE) * boost * alpha
            val aMid = ((if (isLight) 0.16f else 0.24f) + 0.20f * bass) * boost * alpha
            val aRight = ((if (isLight) 0.12f else 0.18f) + 0.16f * hiE) * boost * alpha

            drawCircle(
                brush = Brush.radialGradient(
                    0f to accentColor.copy(alpha = aMid.coerceAtMost(0.82f)),
                    1f to Color.Transparent,
                    center = midCenter,
                    radius = rMid,
                ),
                radius = rMid,
                center = midCenter,
            )
            drawCircle(
                brush = Brush.radialGradient(
                    0f to accentColor.copy(alpha = aLeft.coerceAtMost(0.75f)),
                    1f to Color.Transparent,
                    center = leftCenter,
                    radius = rLeft,
                ),
                radius = rLeft,
                center = leftCenter,
            )
            drawCircle(
                brush = Brush.radialGradient(
                    0f to accentColor.copy(alpha = aRight.coerceAtMost(0.72f)),
                    1f to Color.Transparent,
                    center = rightCenter,
                    radius = rRight,
                ),
                radius = rRight,
                center = rightCenter,
            )
        }

        MiniPlayerVisualizerStyle.LIQUID_SPECTRUM -> {
            // Smooth mirrored filled spline silhouette with bright glowing top/bottom crest lines
            val centerY = h * 0.5f
            val maxHalfH = h * 0.43f
            val samples = count
            wavePathA.reset()
            wavePathB.reset()

            // Top crest path (also filled as mirrored liquid body)
            for (i in 0 until samples) {
                val u = i.toFloat() / (samples - 1).toFloat()
                val x = u * w
                val prev = bars[(i - 1).coerceAtLeast(0)]
                val cur = bars[i]
                val next = bars[(i + 1).coerceAtMost(samples - 1)]
                val smoothed = prev * 0.25f + cur * 0.5f + next * 0.25f
                val env = kotlin.math.sin(u * kotlin.math.PI).toFloat().coerceAtLeast(0f).let { it * 0.85f + 0.15f }
                val dy = (maxHalfH * smoothed * env).coerceAtLeast(1.2.dp.toPx())
                if (i == 0) {
                    wavePathA.moveTo(x, centerY - dy)
                    wavePathB.moveTo(x, centerY - dy)
                } else {
                    val prevU = (i - 1).toFloat() / (samples - 1).toFloat()
                    val midX = (prevU * w + x) * 0.5f
                    val prevDy = (maxHalfH * bars[i - 1] * env).coerceAtLeast(1.2.dp.toPx())
                    wavePathA.quadraticTo(midX, centerY - prevDy, x, centerY - dy)
                    wavePathB.quadraticTo(midX, centerY - prevDy, x, centerY - dy)
                }
            }
            // Mirror bottom edge back to start to close liquid area
            for (i in samples - 1 downTo 0) {
                val u = i.toFloat() / (samples - 1).toFloat()
                val x = u * w
                val prev = bars[(i - 1).coerceAtLeast(0)]
                val cur = bars[i]
                val next = bars[(i + 1).coerceAtMost(samples - 1)]
                val smoothed = prev * 0.25f + cur * 0.5f + next * 0.25f
                val env = kotlin.math.sin(u * kotlin.math.PI).toFloat().coerceAtLeast(0f).let { it * 0.85f + 0.15f }
                val dy = (maxHalfH * smoothed * env).coerceAtLeast(1.2.dp.toPx())
                if (i == samples - 1) {
                    wavePathA.lineTo(x, centerY + dy)
                } else {
                    val nextU = (i + 1).toFloat() / (samples - 1).toFloat()
                    val midX = (nextU * w + x) * 0.5f
                    val nextDy = (maxHalfH * bars[i + 1] * env).coerceAtLeast(1.2.dp.toPx())
                    wavePathA.quadraticTo(midX, centerY + nextDy, x, centerY + dy)
                }
            }
            wavePathA.close()

            drawPath(path = wavePathA, brush = verticalBrush)
            val crestWidth = (if (isCompactPreview) 1.5.dp else 1.8.dp).toPx()
            val crestAlpha = if (isCompactPreview) 0.92f else if (isLight) 0.36f else 0.54f
            drawPath(
                path = wavePathB,
                color = accentColor.copy(alpha = crestAlpha * alpha),
                style = Stroke(width = crestWidth, cap = StrokeCap.Round),
            )
            // Also draw crisp bottom mirrored crest line
            wavePathB.reset()
            for (i in 0 until samples) {
                val u = i.toFloat() / (samples - 1).toFloat()
                val x = u * w
                val prev = bars[(i - 1).coerceAtLeast(0)]
                val cur = bars[i]
                val next = bars[(i + 1).coerceAtMost(samples - 1)]
                val smoothed = prev * 0.25f + cur * 0.5f + next * 0.25f
                val env = kotlin.math.sin(u * kotlin.math.PI).toFloat().coerceAtLeast(0f).let { it * 0.85f + 0.15f }
                val dy = (maxHalfH * smoothed * env).coerceAtLeast(1.2.dp.toPx())
                if (i == 0) {
                    wavePathB.moveTo(x, centerY + dy)
                } else {
                    val prevU = (i - 1).toFloat() / (samples - 1).toFloat()
                    val midX = (prevU * w + x) * 0.5f
                    val prevDy = (maxHalfH * bars[i - 1] * env).coerceAtLeast(1.2.dp.toPx())
                    wavePathB.quadraticTo(midX, centerY + prevDy, x, centerY + dy)
                }
            }
            drawPath(
                path = wavePathB,
                color = accentColor.copy(alpha = crestAlpha * 0.72f * alpha),
                style = Stroke(width = crestWidth * 0.85f, cap = StrokeCap.Round),
            )
        }

        MiniPlayerVisualizerStyle.SPLIT_PRISM -> {
            // Futuristic slanted italic DJ blades spanning start-to-end with bright beveled top edges
            val blades = if (isCompactPreview) 16 else 22
            val step = w / blades.toFloat()
            val bladeW = (step * 0.54f).coerceIn(2.dp.toPx(), 7.dp.toPx())
            val slantPx = h * 0.24f
            val centerY = h * 0.5f
            val maxHalfH = h * 0.44f
            val bladeBaseAlpha = if (isCompactPreview) 0.72f else if (isLight) 0.22f else 0.34f
            val edgeHighlight = if (isCompactPreview) Color.White.copy(alpha = 0.75f) else Color.White.copy(alpha = if (isLight) 0.45f else 0.36f)

            for (i in 0 until blades) {
                val srcIdx = ((i.toFloat() / (blades - 1).coerceAtLeast(1)) * (count - 1)).toInt().coerceIn(0, count - 1)
                val energy = bars[srcIdx]
                val fracX = (i + 0.5f) / blades.toFloat()
                val endFade = minOf(fracX / 0.08f, (1f - fracX) / 0.08f, 1f)
                val halfH = (2.2.dp.toPx() + (maxHalfH - 2.2.dp.toPx()) * energy * endFade)
                val cx = (i + 0.5f) * step
                val halfW = bladeW * 0.5f
                val shear = slantPx * (halfH / maxHalfH.coerceAtLeast(1f))

                wavePathA.reset()
                wavePathA.moveTo(cx - halfW + shear, centerY - halfH)
                wavePathA.lineTo(cx + halfW + shear, centerY - halfH)
                wavePathA.lineTo(cx + halfW - shear, centerY + halfH)
                wavePathA.lineTo(cx - halfW - shear, centerY + halfH)
                wavePathA.close()

                drawPath(
                    path = wavePathA,
                    color = accentColor.copy(alpha = (bladeBaseAlpha * (0.40f + 0.60f * energy)) * endFade * alpha),
                )
                // Crisp beveled top highlight edge on energetic blades
                if (energy > 0.2f) {
                    drawLine(
                        color = edgeHighlight.copy(alpha = edgeHighlight.alpha * energy * endFade * alpha),
                        start = Offset(cx - halfW + shear, centerY - halfH),
                        end = Offset(cx + halfW + shear, centerY - halfH),
                        strokeWidth = (if (isCompactPreview) 1.dp else 1.4.dp).toPx(),
                        cap = StrokeCap.Round,
                    )
                }
            }
        }

        MiniPlayerVisualizerStyle.STARLIGHT_EQ -> {
            // Luxury minimal hairline needles with glowing pearl tips bouncing outward from center
            val needles = if (isCompactPreview) 20 else 30
            val step = w / needles.toFloat()
            val centerY = h * 0.5f
            val maxHalfH = h * 0.42f
            val lineW = (if (isCompactPreview) 1.dp else 1.3.dp).toPx()
            val dotR = (if (isCompactPreview) 1.7.dp else 2.4.dp).toPx()
            val stemAlpha = if (isCompactPreview) 0.46f else if (isLight) 0.20f else 0.28f
            val tipAlpha = if (isCompactPreview) 0.96f else if (isLight) 0.48f else 0.68f
            val haloAlpha = if (isCompactPreview) 0.34f else if (isLight) 0.14f else 0.22f

            for (i in 0 until needles) {
                val srcIdx = ((i.toFloat() / (needles - 1).coerceAtLeast(1)) * (count - 1)).toInt().coerceIn(0, count - 1)
                val energy = bars[srcIdx]
                val peak = peaks[srcIdx].coerceAtLeast(energy)
                val fracX = (i + 0.5f) / needles.toFloat()
                val endFade = minOf(fracX / 0.06f, (1f - fracX) / 0.06f, 1f)
                val cx = (i + 0.5f) * step
                val halfH = (1.5.dp.toPx() + (maxHalfH - 1.5.dp.toPx()) * energy * endFade)
                val tipYOff = (2.dp.toPx() + (maxHalfH - 2.dp.toPx()) * peak * endFade)

                drawLine(
                    color = accentColor.copy(alpha = stemAlpha * (0.4f + 0.6f * energy) * endFade * alpha),
                    start = Offset(cx, centerY - halfH),
                    end = Offset(cx, centerY + halfH),
                    strokeWidth = lineW,
                    cap = StrokeCap.Round,
                )
                val r = dotR * (0.72f + 0.42f * energy)
                val tAlpha = tipAlpha * (0.45f + 0.55f * peak) * endFade * alpha
                val hAlpha = haloAlpha * peak * endFade * alpha
                // Top & bottom glowing pearl tips
                drawCircle(color = accentColor.copy(alpha = hAlpha), radius = r * 2.1f, center = Offset(cx, centerY - tipYOff))
                drawCircle(color = accentColor.copy(alpha = tAlpha), radius = r, center = Offset(cx, centerY - tipYOff))
                drawCircle(color = accentColor.copy(alpha = hAlpha), radius = r * 2.1f, center = Offset(cx, centerY + tipYOff))
                drawCircle(color = accentColor.copy(alpha = tAlpha), radius = r, center = Offset(cx, centerY + tipYOff))
            }
        }

        MiniPlayerVisualizerStyle.OSCILLOSCOPE -> {
            // Crisp Teenage-Engineering studio oscilloscope trace with phosphor halo + subtle baseline
            val centerY = h * 0.5f
            val mid = count / 2
            val bass = ((bars[mid - 2] + bars[mid - 1] + bars[mid] + bars[mid + 1]) * 0.25f).coerceIn(0f, 1f)
            val hi = ((bars[0] + bars[1] + bars[count - 2] + bars[count - 1]) * 0.25f).coerceIn(0f, 1f)
            val samples = 64

            // Faint horizontal center graticule
            drawLine(
                color = accentColor.copy(alpha = (if (isCompactPreview) 0.22f else 0.10f) * alpha),
                start = Offset(w * 0.04f, centerY),
                end = Offset(w * 0.96f, centerY),
                strokeWidth = 0.75.dp.toPx(),
            )

            wavePathA.reset()
            for (s in 0..samples) {
                val u = s.toFloat() / samples.toFloat()
                val x = u * w
                val env = kotlin.math.sin(u * kotlin.math.PI).toFloat().coerceAtLeast(0f)
                val barIdx = (u * (count - 1)).toInt().coerceIn(0, count - 1)
                val energy = bars[barIdx]
                val h1 = kotlin.math.sin(u * 18.8f + phase * 3.1f) * (0.28f + 0.72f * energy)
                val h2 = kotlin.math.sin(u * 42.0f - phase * 4.4f) * (0.18f + 0.45f * hi)
                val h3 = kotlin.math.cos(u * 8.2f + phase * 1.6f) * bass * 0.35f
                val y = centerY + (h1 + h2 + h3) * (h * 0.26f) * env
                if (s == 0) wavePathA.moveTo(x, y) else wavePathA.lineTo(x, y)
            }

            // Wide soft phosphor glow halo underneath razor-sharp trace
            val glowStroke = (if (isCompactPreview) 4.2.dp else 6.5.dp).toPx()
            val coreStroke = (if (isCompactPreview) 1.5.dp else 1.8.dp).toPx()
            drawPath(
                path = wavePathA,
                color = accentColor.copy(alpha = (if (isCompactPreview) 0.28f else if (isLight) 0.12f else 0.18f) * alpha),
                style = Stroke(width = glowStroke, cap = StrokeCap.Round),
            )
            drawPath(
                path = wavePathA,
                color = (if (isCompactPreview) Color.White else accentColor).copy(
                    alpha = (if (isCompactPreview) 0.90f else if (isLight) 0.42f else 0.62f) * alpha,
                ),
                style = Stroke(width = coreStroke, cap = StrokeCap.Round),
            )
        }

        MiniPlayerVisualizerStyle.PULSE_RIPPLES -> {
            // Concentric rounded sonar shockwaves expanding outward from BOTH left & right focus points
            val mid = count / 2
            val bass = ((bars[mid - 2] + bars[mid - 1] + bars[mid] + bars[mid + 1]) * 0.25f).coerceIn(0f, 1f)
            val midE = ((bars[4] + bars[5] + bars[count - 6] + bars[count - 5]) * 0.25f).coerceIn(0f, 1f)
            val centerY = h * 0.5f
            val originL = Offset(w * 0.22f, centerY)
            val originR = Offset(w * 0.78f, centerY)
            val maxR = w * 0.34f
            val ringCount = 3
            val strokeW = (if (isCompactPreview) 1.5.dp else 2.2.dp).toPx()
            val ringBase = if (isCompactPreview) 0.85f else if (isLight) 0.28f else 0.40f

            for (i in 0 until ringCount) {
                val p = ((phase * 0.42f + i.toFloat() / ringCount.toFloat()) % 1f)
                val r = (h * 0.18f + (maxR - h * 0.18f) * p) * (0.85f + 0.28f * bass)
                val ringAlpha = ((1f - p) * (0.35f + 0.65f * maxOf(bass, midE))) * ringBase * alpha
                drawCircle(
                    color = accentColor.copy(alpha = ringAlpha),
                    radius = r,
                    center = originL,
                    style = Stroke(width = strokeW * (1f - p * 0.45f)),
                )
                drawCircle(
                    color = accentColor.copy(alpha = ringAlpha),
                    radius = r,
                    center = originR,
                    style = Stroke(width = strokeW * (1f - p * 0.45f)),
                )
            }
            // Subtle center bridge pulse glowing between both sonar origins
            val bridgeR = w * (0.16f + 0.14f * bass)
            drawCircle(
                brush = Brush.radialGradient(
                    0f to accentColor.copy(alpha = (0.10f + 0.22f * bass) * (if (isCompactPreview) 2f else 1f) * alpha),
                    1f to Color.Transparent,
                    center = Offset(w * 0.5f, centerY),
                    radius = bridgeR,
                ),
                radius = bridgeR,
                center = Offset(w * 0.5f, centerY),
            )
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
