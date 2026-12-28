package com.visionmusic.app.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.visionmusic.app.ui.theme.visionPalette
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect
import kotlinx.coroutines.launch

/** Provides the root content HazeState so every modal sheet blurs what sits behind it. */
val LocalSheetHazeState = staticCompositionLocalOf<HazeState?> { null }

private val SheetCornerShape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
private val SheetBaseColor = Color(0xFF131317)
private val SheetLightBaseColor = Color(0xFFFFFFFF)

/**
 * Unified translucent frosted-glass bottom sheet used across every pop-up modal in VISION Music.
 * Balances real Haze blur with a high-contrast scrim so text and icons stay razor-sharp in both
 * dark and light themes.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VisionGlassSheet(
    onDismissRequest: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    val palette = MaterialTheme.visionPalette
    val isLight = palette.isLight
    val baseColor = if (isLight) SheetLightBaseColor else SheetBaseColor
    val hazeState = LocalSheetHazeState.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        sheetState = sheetState,
        containerColor = Color.Transparent,
        scrimColor = Color.Black.copy(alpha = if (isLight) 0.28f else 0.42f),
        contentWindowInsets = { WindowInsets(0, 0, 0, 0) },
        dragHandle = null,
        shape = SheetCornerShape,
    ) {
        val surfaceModifier = Modifier
            .fillMaxWidth()
            .clip(SheetCornerShape)
            .then(
                if (hazeState != null) {
                    Modifier.hazeEffect(state = hazeState) {
                        blurRadius = 16.dp
                        backgroundColor = baseColor
                        tints = listOf(HazeTint(baseColor.copy(alpha = if (isLight) 0.90f else 0.80f)))
                        noiseFactor = 0f
                    }
                } else {
                    Modifier.background(baseColor.copy(alpha = if (isLight) 0.97f else 0.94f))
                },
            )
            .background(
                if (isLight) {
                    Brush.verticalGradient(
                        0f to Color.White.copy(alpha = 0.55f),
                        0.4f to Color.Transparent,
                        1f to Color.Black.copy(alpha = 0.03f),
                    )
                } else {
                    Brush.verticalGradient(
                        0f to Color.White.copy(alpha = 0.06f),
                        0.35f to Color.Transparent,
                        1f to Color.Black.copy(alpha = 0.18f),
                    )
                },
            )
            .border(
                width = 0.75.dp,
                brush = Brush.verticalGradient(
                    if (isLight) {
                        listOf(Color.Black.copy(alpha = 0.10f), Color.Black.copy(alpha = 0.04f))
                    } else {
                        listOf(Color.White.copy(alpha = 0.22f), Color.White.copy(alpha = 0.05f))
                    },
                ),
                shape = SheetCornerShape,
            )

        Column(modifier = surfaceModifier.navigationBarsPadding()) {
            // Clean integrated drag handle inside the blurred surface
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 10.dp, bottom = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .width(38.dp)
                        .height(4.dp)
                        .clip(CircleShape)
                        .background(if (isLight) Color.Black.copy(alpha = 0.18f) else Color.White.copy(alpha = 0.32f)),
                )
            }
            content()
        }
    }
}

private val SheetGlideEasing = CubicBezierEasing(0.32f, 0.72f, 0f, 1f)
private val InWindowSheetSurfaceColor = Color(0xF5141419)
private val InWindowSheetLightSurfaceColor = Color(0xF7FFFFFF)

/**
 * Zero-overhead in-window sheet for hot root menus (like the Home 3-dot sheet).
 *
 * Unlike Material3 `ModalBottomSheet`, this does NOT allocate a separate OS Dialog window that
 * swallows taps while dismissing, and unlike live per-frame blur overlays it animates purely on
 * the GPU (`graphicsLayer` translationY + scrim alpha) for jitter-free 120 FPS open/close/drag.
 */
@Composable
fun VisionInWindowSheet(
    visible: Boolean,
    onDismissRequest: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val isLight = MaterialTheme.visionPalette.isLight
    val dismissDistancePx = remember(density) { with(density) { 104.dp.toPx() } }
    val flingVelocityThresholdPx = remember(density) { with(density) { 520.dp.toPx() } }

    // Always start hidden (0f) so even the very first open (when entering composition with visible = true) slides up smoothly.
    val progress = remember { Animatable(0f) }
    var shouldKeepMounted by remember { mutableStateOf(false) }
    var sheetHeightPx by remember { mutableFloatStateOf(0f) }
    var pendingFlingVelocity by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(visible) {
        if (visible) {
            shouldKeepMounted = true
            pendingFlingVelocity = 0f
            val remaining = (1f - progress.value).coerceIn(0f, 1f)
            if (remaining > 0f) {
                val durationMs = (250f * remaining).toInt().coerceIn(90, 250)
                progress.animateTo(
                    targetValue = 1f,
                    animationSpec = tween(durationMillis = durationMs, easing = SheetGlideEasing),
                )
            }
        } else if (shouldKeepMounted) {
            val startProgress = progress.value
            val flingVel = pendingFlingVelocity
            pendingFlingVelocity = 0f
            if (startProgress > 0f) {
                if (flingVel > 0f && sheetHeightPx > 1f) {
                    progress.animateTo(
                        targetValue = 0f,
                        initialVelocity = -(flingVel / sheetHeightPx),
                        animationSpec = spring(
                            dampingRatio = Spring.DampingRatioNoBouncy,
                            stiffness = 600f,
                            visibilityThreshold = 0.002f,
                        ),
                    )
                } else {
                    val remainingMs = (210f * startProgress).toInt().coerceIn(85, 210)
                    progress.animateTo(
                        targetValue = 0f,
                        animationSpec = tween(durationMillis = remainingMs, easing = SheetGlideEasing),
                    )
                }
            }
            shouldKeepMounted = false
        }
    }

    if (visible) {
        BackHandler(onBack = onDismissRequest)
    }

    if (!visible && !shouldKeepMounted) return

    // Scrim & gesture handlers are only active while `visible == true`, so the very instant
    // dismiss starts, touches pass straight through to the Home feed with zero swallowing.
    Box(modifier = Modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = progress.value.coerceIn(0f, 1f) }
                .background(Color.Black.copy(alpha = if (isLight) 0.28f else 0.48f))
                .then(
                    if (visible) {
                        Modifier.clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = onDismissRequest,
                        )
                    } else {
                        Modifier
                    },
                ),
        )

        // Outer drag detector stays stationary so pointer coordinates never feed back into translationY.
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .then(
                    if (visible) {
                        Modifier.pointerInput(dismissDistancePx, flingVelocityThresholdPx) {
                            val velocityTracker = VelocityTracker()
                            var totalDragPx = 0f
                            detectVerticalDragGestures(
                                onDragStart = {
                                    velocityTracker.resetTracking()
                                    totalDragPx = 0f
                                    pendingFlingVelocity = 0f
                                },
                                onDragCancel = {
                                    scope.launch {
                                        progress.animateTo(
                                            targetValue = 1f,
                                            animationSpec = spring(
                                                dampingRatio = Spring.DampingRatioNoBouncy,
                                                stiffness = Spring.StiffnessMedium,
                                            ),
                                        )
                                    }
                                },
                                onDragEnd = {
                                    val velocityY = velocityTracker.calculateVelocity().y
                                    val shouldDismiss =
                                        totalDragPx > dismissDistancePx ||
                                            (velocityY > flingVelocityThresholdPx && totalDragPx > 16f) ||
                                            (sheetHeightPx > 1f && totalDragPx > sheetHeightPx * 0.28f)
                                    if (shouldDismiss) {
                                        pendingFlingVelocity = velocityY.coerceAtLeast(0f)
                                        onDismissRequest()
                                    } else {
                                        scope.launch {
                                            progress.animateTo(
                                                targetValue = 1f,
                                                animationSpec = spring(
                                                    dampingRatio = Spring.DampingRatioNoBouncy,
                                                    stiffness = Spring.StiffnessMedium,
                                                ),
                                            )
                                        }
                                    }
                                },
                                onVerticalDrag = { change, dragAmount ->
                                    change.consume()
                                    totalDragPx = (totalDragPx + dragAmount).coerceAtLeast(0f)
                                    velocityTracker.addPosition(
                                        change.uptimeMillis,
                                        Offset(0f, totalDragPx),
                                    )
                                    val h = sheetHeightPx.coerceAtLeast(1f)
                                    val target = (1f - totalDragPx / h).coerceIn(0f, 1f)
                                    scope.launch { progress.snapTo(target) }
                                },
                            )
                        }
                    } else {
                        Modifier
                    },
                ),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .onSizeChanged { sheetHeightPx = it.height.toFloat() }
                    .graphicsLayer {
                        val p = progress.value.coerceIn(0f, 1f)
                        if (size.height <= 0f) {
                            alpha = 0f
                        } else {
                            alpha = 1f
                            translationY = (1f - p) * size.height
                        }
                    }
                    .clip(SheetCornerShape)
                    .background(if (isLight) InWindowSheetLightSurfaceColor else InWindowSheetSurfaceColor)
                    .background(
                        if (isLight) {
                            Brush.verticalGradient(
                                0f to Color.White.copy(alpha = 0.45f),
                                0.35f to Color.Transparent,
                                1f to Color.Black.copy(alpha = 0.03f),
                            )
                        } else {
                            Brush.verticalGradient(
                                0f to Color.White.copy(alpha = 0.08f),
                                0.32f to Color.White.copy(alpha = 0.015f),
                                1f to Color.Black.copy(alpha = 0.22f),
                            )
                        },
                    )
                    .border(
                        width = 0.75.dp,
                        brush = Brush.verticalGradient(
                            if (isLight) {
                                listOf(Color.Black.copy(alpha = 0.12f), Color.Black.copy(alpha = 0.04f))
                            } else {
                                listOf(Color.White.copy(alpha = 0.20f), Color.White.copy(alpha = 0.04f))
                            },
                        ),
                        shape = SheetCornerShape,
                    )
                    .then(
                        if (visible) {
                            Modifier.clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = {},
                            )
                        } else {
                            Modifier
                        },
                    )
                    .navigationBarsPadding(),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 10.dp, bottom = 6.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .width(38.dp)
                            .height(4.dp)
                            .clip(CircleShape)
                            .background(if (isLight) Color.Black.copy(alpha = 0.18f) else Color.White.copy(alpha = 0.30f)),
                    )
                }
                content()
            }
        }
    }
}
