package com.visionmusic.app.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect
import kotlin.math.roundToInt

/** Provides the root content HazeState so every modal sheet blurs what sits behind it. */
val LocalSheetHazeState = staticCompositionLocalOf<HazeState?> { null }

private val SheetCornerShape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
private val SheetBaseColor = Color(0xFF131317)

/**
 * Unified translucent frosted-glass bottom sheet used across every pop-up modal in VISION Music.
 * Balances real Haze blur with a high-contrast dark scrim so text and icons stay razor-sharp.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VisionGlassSheet(
    onDismissRequest: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    val hazeState = LocalSheetHazeState.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        sheetState = sheetState,
        containerColor = Color.Transparent,
        scrimColor = Color.Black.copy(alpha = 0.42f),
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
                        backgroundColor = SheetBaseColor
                        tints = listOf(HazeTint(SheetBaseColor.copy(alpha = 0.80f)))
                        noiseFactor = 0f
                    }
                } else {
                    Modifier.background(SheetBaseColor.copy(alpha = 0.94f))
                },
            )
            .background(
                Brush.verticalGradient(
                    0f to Color.White.copy(alpha = 0.06f),
                    0.35f to Color.Transparent,
                    1f to Color.Black.copy(alpha = 0.18f),
                ),
            )
            .border(
                width = 0.75.dp,
                brush = Brush.verticalGradient(
                    listOf(
                        Color.White.copy(alpha = 0.22f),
                        Color.White.copy(alpha = 0.05f),
                    ),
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
                        .background(Color.White.copy(alpha = 0.32f)),
                )
            }
            content()
        }
    }
}

/**
 * Zero-overhead in-window frosted-glass bottom sheet for hot root menus (like the Home 3-dot sheet).
 *
 * Unlike Material3 `ModalBottomSheet`, this does NOT allocate a separate OS Dialog window that
 * swallows taps for ~300ms while dismissing — closing feels instant and your very next tap on any
 * song or `⋮` button fires immediately on the first try.
 */
@Composable
fun VisionInWindowSheet(
    visible: Boolean,
    onDismissRequest: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    val hazeState = LocalSheetHazeState.current
    val enterEasing = remember { CubicBezierEasing(0.2f, 0.85f, 0.25f, 1f) }
    val exitEasing = remember { CubicBezierEasing(0.4f, 0f, 0.7f, 0.6f) }
    var dragOffsetY by remember { mutableFloatStateOf(0f) }
    // Reset only when reopening — never mid-dismiss, so swipe-down continues seamlessly from finger!
    LaunchedEffect(visible) {
        if (visible) dragOffsetY = 0f
    }

    if (visible) {
        BackHandler(onBack = onDismissRequest)
    }

    // Scrim only intercepts taps while `visible == true` so exit animation NEVER swallows touches!
    Box(modifier = Modifier.fillMaxSize()) {
        AnimatedVisibility(
            visible = visible,
            enter = fadeIn(tween(220, easing = enterEasing)),
            exit = fadeOut(tween(180, easing = exitEasing)),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.44f))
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
        }

        AnimatedVisibility(
            visible = visible,
            enter = slideInVertically(tween(270, easing = enterEasing)) { it },
            exit = slideOutVertically(tween(210, easing = exitEasing)) { it },
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            val surfaceModifier = Modifier
                .fillMaxWidth()
                .offset { IntOffset(0, dragOffsetY.coerceAtLeast(0f).roundToInt()) }
                .clip(SheetCornerShape)
                .then(
                    if (hazeState != null) {
                        Modifier.hazeEffect(state = hazeState) {
                            blurRadius = 16.dp
                            backgroundColor = SheetBaseColor
                            tints = listOf(HazeTint(SheetBaseColor.copy(alpha = 0.80f)))
                            noiseFactor = 0f
                        }
                    } else {
                        Modifier.background(SheetBaseColor.copy(alpha = 0.96f))
                    },
                )
                .background(
                    Brush.verticalGradient(
                        0f to Color.White.copy(alpha = 0.06f),
                        0.35f to Color.Transparent,
                        1f to Color.Black.copy(alpha = 0.18f),
                    ),
                )
                .border(
                    width = 0.75.dp,
                    brush = Brush.verticalGradient(
                        listOf(
                            Color.White.copy(alpha = 0.22f),
                            Color.White.copy(alpha = 0.05f),
                        ),
                    ),
                    shape = SheetCornerShape,
                )
                .pointerInput(visible) {
                    if (visible) {
                        detectVerticalDragGestures(
                            onDragEnd = {
                                if (dragOffsetY > 120f) onDismissRequest()
                                else dragOffsetY = 0f
                            },
                            onDragCancel = { dragOffsetY = 0f },
                            onVerticalDrag = { _, delta ->
                                dragOffsetY = (dragOffsetY + delta).coerceAtLeast(0f)
                            },
                        )
                    }
                }
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {},
                )

            Column(modifier = surfaceModifier.navigationBarsPadding()) {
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
                            .background(Color.White.copy(alpha = 0.32f)),
                    )
                }
                content()
            }
        }
    }
}
