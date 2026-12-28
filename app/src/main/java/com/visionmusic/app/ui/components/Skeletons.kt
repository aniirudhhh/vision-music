package com.visionmusic.app.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.dp
import com.visionmusic.app.ui.theme.VisionRadius
import com.visionmusic.app.ui.theme.visionPalette

@Composable
fun ShimmerBlock(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(6.dp),
) {
    Box(modifier = modifier.clip(shape).background(rememberSkeletonBrush()))
}

@Composable
fun rememberSkeletonBrush(): Brush {
    val palette = MaterialTheme.visionPalette
    val base = if (palette.isLight) Color(0xFFE7E8EC) else palette.surfaceCard
    val highlight = if (palette.isLight) Color(0xFFF5F6F8) else lerp(base, Color.White, 0.065f)
    val transition = rememberInfiniteTransition(label = "music_skeleton")
    val shift by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1200f,
        animationSpec = infiniteRepeatable(
            animation = tween(1350, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "music_skeleton_shift",
    )
    return Brush.linearGradient(
        colors = listOf(base, highlight, base),
        start = Offset(shift - 400f, shift * 0.25f - 100f),
        end = Offset(shift + 200f, shift * 0.25f + 200f),
    )
}

/** BitChord-inspired Home skeleton: 3×3 Speed Dial grid + 4-row track columns + square card shelf. */
@Composable
fun MusicHomeSkeleton(modifier: Modifier = Modifier) {
    val brush = rememberSkeletonBrush()
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(26.dp),
    ) {
        // Speed Dial 3-row horizontal placeholder (3.35 columns in view)
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(
                Modifier.width(124.dp).height(20.dp).clip(RoundedCornerShape(6.dp)).background(brush),
            )
            BoxWithConstraints {
                val gap = 8.dp
                val tile = minOf((maxWidth - gap * 3.35f) / 3.35f, 132.dp)
                Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                    repeat(4) {
                        Column(verticalArrangement = Arrangement.spacedBy(gap)) {
                            repeat(3) {
                                Box(
                                    Modifier
                                        .size(tile)
                                        .clip(RoundedCornerShape(VisionRadius.card))
                                        .background(brush),
                                )
                            }
                        }
                    }
                }
            }
        }

        // Quick Picks 4-row track list placeholder
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.width(146.dp).height(20.dp).clip(RoundedCornerShape(6.dp)).background(brush))
            repeat(4) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Box(Modifier.size(54.dp).clip(RoundedCornerShape(VisionRadius.md)).background(brush))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Box(Modifier.fillMaxWidth(0.68f).height(13.dp).clip(RoundedCornerShape(5.dp)).background(brush))
                        Box(Modifier.fillMaxWidth(0.42f).height(11.dp).clip(RoundedCornerShape(5.dp)).background(brush))
                    }
                }
            }
        }

        // Horizontal square card shelf placeholder
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.width(160.dp).height(20.dp).clip(RoundedCornerShape(6.dp)).background(brush))
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                repeat(3) {
                    Column(Modifier.width(148.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(Modifier.size(148.dp).clip(RoundedCornerShape(VisionRadius.card)).background(brush))
                        Box(Modifier.fillMaxWidth(0.8f).height(12.dp).clip(RoundedCornerShape(5.dp)).background(brush))
                        Box(Modifier.fillMaxWidth(0.5f).height(10.dp).clip(RoundedCornerShape(5.dp)).background(brush))
                    }
                }
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}

/** Animated 3-bar equalizer overlay shown on the currently playing track's artwork. */
@Composable
fun AnimatedPlayingBars(
    isPlaying: Boolean,
    color: Color = Color.White,
    modifier: Modifier = Modifier,
) {
    val transition = rememberInfiniteTransition(label = "eq_bars")
    val h1 by transition.animateFloat(0.25f, 0.95f, infiniteRepeatable(tween(420), RepeatMode.Reverse), label = "b1")
    val h2 by transition.animateFloat(0.95f, 0.30f, infiniteRepeatable(tween(520), RepeatMode.Reverse), label = "b2")
    val h3 by transition.animateFloat(0.40f, 0.85f, infiniteRepeatable(tween(380), RepeatMode.Reverse), label = "b3")
    Row(
        modifier = modifier.height(16.dp),
        horizontalArrangement = Arrangement.spacedBy(2.5.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        listOf(
            if (isPlaying) h1 else 0.35f,
            if (isPlaying) h2 else 0.55f,
            if (isPlaying) h3 else 0.40f,
        ).forEach { frac ->
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .height((16.dp * frac).coerceAtLeast(3.dp))
                    .clip(RoundedCornerShape(2.dp))
                    .background(color),
            )
        }
    }
}

/** Matching shimmer list skeleton for Search results while fetching. */
@Composable
fun SearchResultsSkeleton(modifier: Modifier = Modifier, rows: Int = 8) {
    val brush = rememberSkeletonBrush()
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        repeat(rows) { idx ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Box(
                    Modifier
                        .size(52.dp)
                        .clip(RoundedCornerShape(VisionRadius.md))
                        .background(brush),
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    Box(
                        Modifier
                            .fillMaxWidth(if (idx % 2 == 0) 0.68f else 0.54f)
                            .height(14.dp)
                            .clip(RoundedCornerShape(5.dp))
                            .background(brush),
                    )
                    Box(
                        Modifier
                            .fillMaxWidth(if (idx % 3 == 0) 0.46f else 0.36f)
                            .height(11.dp)
                            .clip(RoundedCornerShape(5.dp))
                            .background(brush),
                    )
                }
            }
        }
    }
}
