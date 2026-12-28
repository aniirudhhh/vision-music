package com.visionmusic.app.ui.nav

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.visionmusic.app.ui.nav.glass.GlassBarSurface
import com.visionmusic.app.ui.nav.jelly.JellyMotion
import com.visionmusic.app.ui.nav.jelly.drawJellyGlow
import com.visionmusic.app.ui.nav.jelly.drawJellyPill
import com.visionmusic.app.ui.nav.jelly.jellyPillPath
import com.visionmusic.app.ui.theme.visionPalette
import dev.chrisbanes.haze.HazeState
import kotlin.math.abs
import kotlin.math.max

data class FloatingNavigationItem(
    val label: String,
    val icon: ImageVector,
    val selected: Boolean,
    val onClick: () -> Unit,
)

private val VisionNavAccent = Color(0xFFF5F5F5)
private val VisionNavMuted = Color(0xFFB3B3B8)
private val VisionNavMutedLight = Color(0xFF5A5F69)
private val StandardEasing = CubicBezierEasing(0.2f, 0f, 0f, 1f)

/**
 * Exact port of VISION's scroll-aware state for the floating navigation bar.
 * Tracks vertical scroll direction and exposes labelVisibility (1f = expanded, 0f = shrunk icons-only).
 */
@Stable
class VisionNavBarScrollState {
    var labelVisibility by mutableFloatStateOf(1f)
        private set

    private var accumulatedDelta = 0f

    fun expand() {
        labelVisibility = 1f
        accumulatedDelta = 0f
    }

    fun collapse() {
        labelVisibility = 0f
        accumulatedDelta = 0f
    }

    val nestedScrollConnection: NestedScrollConnection = object : NestedScrollConnection {
        override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
            val deltaY = available.y
            if (deltaY == 0f) return Offset.Zero

            accumulatedDelta += deltaY

            if (accumulatedDelta < -SCROLL_THRESHOLD && labelVisibility != 0f) {
                labelVisibility = 0f
                accumulatedDelta = 0f
            } else if (accumulatedDelta > SCROLL_THRESHOLD && labelVisibility != 1f) {
                labelVisibility = 1f
                accumulatedDelta = 0f
            }

            if (deltaY < 0f && accumulatedDelta > 0f) accumulatedDelta = deltaY
            if (deltaY > 0f && accumulatedDelta < 0f) accumulatedDelta = deltaY

            return Offset.Zero
        }
    }

    companion object {
        private const val SCROLL_THRESHOLD = 60f
    }
}

@Composable
fun rememberVisionNavBarScrollState(): VisionNavBarScrollState {
    return remember { VisionNavBarScrollState() }
}

/**
 * Exact Jetpack Compose port of VISION's FloatingNavigationBar + JellyTabRow.
 * Uses real Haze blur + AGSL chromatic-dispersion liquid glass rim shader on Android 13+.
 * Shrinks horizontally & hides labels on scroll down, expands back on scroll up.
 */
@Composable
fun FloatingNavigationBar(
    items: List<FloatingNavigationItem>,
    hazeState: HazeState?,
    modifier: Modifier = Modifier,
    scrollState: VisionNavBarScrollState? = null,
    accentColor: Color = VisionNavAccent,
    contentPadding: PaddingValues = PaddingValues(bottom = 12.dp),
    labelFractionOverride: Float? = null,
    barWidthOverride: Dp? = null,
    applyContainerPadding: Boolean = true,
) {
    if (items.isEmpty()) return
    val glowStrength by animateFloatAsState(
        targetValue = 1f,
        animationSpec = tween(420, easing = StandardEasing),
        label = "nav_glow_strength",
    )
    val animatedLabelFraction by animateFloatAsState(
        targetValue = scrollState?.labelVisibility ?: 1f,
        animationSpec = tween(250, easing = StandardEasing),
        label = "jelly_labels",
    )
    val labelFraction = labelFractionOverride ?: animatedLabelFraction
    val isLight = MaterialTheme.visionPalette.isLight
    val selectedSurface = accentColor.copy(alpha = if (isLight) 0.12f else 0.20f)
    val selectedIndex = items.indexOfFirst { it.selected }
    val motion = remember(items.size) { JellyMotion(selectedIndex, items.size) }
    val currentItems by rememberUpdatedState(items)
    val density = LocalDensity.current
    val iconSize = 26.dp

    val measurer = rememberTextMeasurer(cacheSize = items.size * 2)
    val normalStyle = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Normal, textAlign = TextAlign.Center)
    val boldStyle = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
    val labelHeight: Dp = with(density) {
        items.maxOf { item ->
            maxOf(
                measurer.measure(item.label, normalStyle, maxLines = 1).size.height,
                measurer.measure(item.label, boldStyle, maxLines = 1).size.height,
            )
        }.toDp()
    }
    val trackHeight = maxOf(
        48.dp + 16.dp * labelFraction,
        iconSize + labelHeight * labelFraction + 16.dp,
    )
    val horizontalPadding = 58.dp - 30.dp * labelFraction

    LaunchedEffect(selectedIndex, items.size) {
        motion.select(selectedIndex)
    }
    LaunchedEffect(motion.running) {
        if (!motion.running) return@LaunchedEffect
        var previous = withFrameNanos { it }
        while (motion.running) {
            withFrameNanos { now ->
                motion.advance((now - previous) / 1_000_000_000.0)
                previous = now
            }
        }
    }

    val outerModifier = if (applyContainerPadding) {
        modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(contentPadding)
            .padding(horizontal = horizontalPadding)
    } else {
        modifier
    }

    Box(
        modifier = outerModifier,
        contentAlignment = Alignment.BottomCenter,
    ) {
        val barSizeModifier = if (barWidthOverride != null) {
            Modifier.width(barWidthOverride).height(trackHeight)
        } else {
            Modifier.widthIn(max = 400.dp).fillMaxWidth().height(trackHeight)
        }
        Box(
            modifier = barSizeModifier
                .onSizeChanged {
                    motion.resize(it.width / density.density, it.height / density.density, items.size)
                }
                .pointerInput(motion, density, items.size) {
                    detectJellyTabGestures(motion, density.density) { currentItems }
                },
        ) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .graphicsLayer {
                        val frame = motion.frame
                        scaleX = frame.trackScale
                        scaleY = frame.trackScale
                    },
            ) {
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .graphicsLayer {
                            val frame = motion.frame
                            transformOrigin = TransformOrigin(
                                if (size.width > 0) frame.originX * density.density / size.width else 0.5f,
                                0.5f,
                            )
                            scaleX = frame.trackScaleX
                            translationY = frame.trackOffsetY * density.density
                        },
                ) {
                    Box(
                        modifier = Modifier
                            .matchParentSize()
                            .graphicsLayer { translationX = motion.frame.panelOffset * density.density },
                    ) {
                        // Layer 1: real refracted frosted glass capsule (floating drop shadow in Light mode)
                        Box(
                            Modifier
                                .matchParentSize()
                                .then(
                                    if (isLight) {
                                        Modifier.shadow(
                                            elevation = 14.dp,
                                            shape = RoundedCornerShape(50),
                                            clip = false,
                                            ambientColor = Color.Black.copy(alpha = 0.20f),
                                            spotColor = Color.Black.copy(alpha = 0.24f),
                                        )
                                    } else {
                                        Modifier
                                    },
                                )
                                .clip(RoundedCornerShape(50))
                                .drawWithContent {
                                    drawContent()
                                    drawJellyGlow(
                                        motion.frame,
                                        accentColor.copy(alpha = glowStrength * if (isLight) 0.35f else 1f),
                                    )
                                },
                        ) {
                            GlassBarSurface(hazeState, Modifier.matchParentSize(), glowStrength)
                        }
                        // Layer 2: inactive icons/labels masked outside active pill
                        Box(
                            Modifier
                                .matchParentSize()
                                .drawWithContent {
                                    if (selectedIndex >= 0) {
                                        clipPath(jellyPillPath(motion.frame, items.size), ClipOp.Difference) {
                                            this@drawWithContent.drawContent()
                                        }
                                    } else {
                                        drawContent()
                                    }
                                },
                        ) {
                            JellyTabRow(items, labelHeight, labelFraction, motion, active = false, accentColor = accentColor, iconSize = iconSize, modifier = Modifier.matchParentSize())
                        }
                        // Layer 3: active jelly pill with accent tint + crisp active icon/label
                        if (selectedIndex >= 0) {
                            Box(
                                Modifier
                                    .matchParentSize()
                                    .clearAndSetSemantics {}
                                    .drawWithContent {
                                        drawJellyPill(
                                            motion.frame,
                                            items.size,
                                            selectedSurface,
                                            accentColor.copy(alpha = glowStrength),
                                        ) { drawContent() }
                                    },
                            ) {
                                JellyTabRow(items, labelHeight, labelFraction, motion, active = true, accentColor = accentColor, iconSize = iconSize, modifier = Modifier.matchParentSize())
                            }
                        }
                        // Layer 4: tap targets
                        Row(Modifier.matchParentSize().padding(horizontal = 4.dp).selectableGroup()) {
                            items.forEachIndexed { index, item ->
                                val onClick = {
                                    motion.select(index)
                                    item.onClick()
                                }
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxHeight()
                                        .selectable(
                                            selected = item.selected,
                                            role = Role.Tab,
                                            interactionSource = null,
                                            indication = null,
                                            onClick = onClick,
                                        )
                                        .clearAndSetSemantics {
                                            role = Role.Tab
                                            selected = item.selected
                                            contentDescription = item.label
                                            onClick { onClick(); true }
                                        },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun JellyTabRow(
    items: List<FloatingNavigationItem>,
    labelHeight: Dp,
    labelFraction: Float,
    motion: JellyMotion,
    active: Boolean,
    accentColor: Color,
    iconSize: Dp,
    modifier: Modifier,
) {
    val isLight = MaterialTheme.visionPalette.isLight
    val color = if (active) accentColor else if (isLight) VisionNavMutedLight else VisionNavMuted
    val style = TextStyle(
        fontSize = 12.sp,
        fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
        textAlign = TextAlign.Center,
    )
    Row(
        modifier = modifier.padding(4.dp).clearAndSetSemantics {},
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items.forEach { item ->
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .graphicsLayer {
                        val scale = if (active) motion.frame.contentScale else 1f
                        scaleX = scale
                        scaleY = scale
                    },
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        imageVector = item.icon,
                        contentDescription = null,
                        tint = color,
                        modifier = Modifier
                            .size(iconSize)
                            .graphicsLayer { translationY = (1.dp * labelFraction).toPx() },
                    )
                    if (labelFraction > 0.01f) {
                        Box(
                            Modifier
                                .height(labelHeight * labelFraction)
                                .fillMaxWidth()
                                .alpha(labelFraction),
                        ) {
                            Text(
                                text = item.label,
                                color = color,
                                style = style,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .wrapContentHeight(Alignment.Top, unbounded = true)
                                    .padding(horizontal = 4.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

private suspend fun PointerInputScope.detectJellyTabGestures(
    motion: JellyMotion,
    density: Float,
    currentItems: () -> List<FloatingNavigationItem>,
) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        motion.begin(down.position.x / density, down.position.y / density)
        var claimed = false
        var finished = false
        try {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                if (!motion.dragging) {
                    finished = true
                    break
                }
                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                if (event.changes.count { it.pressed } > 1) break
                val delta = change.position - down.position
                if (max(abs(delta.x), abs(delta.y)) > viewConfiguration.touchSlop) claimed = true
                if (claimed) change.consume()
                awaitPointerEvent(PointerEventPass.Main)
                if (!motion.dragging) {
                    finished = true
                    break
                }
                if (change.isConsumed && !claimed) break
                motion.drag(delta.x / density, delta.y / density)
                if (!change.pressed) {
                    val index = motion.finish()
                    finished = true
                    currentItems().getOrNull(index)?.onClick?.invoke()
                    change.consume()
                    break
                }
            }
        } finally {
            if (!finished) {
                motion.cancel(currentItems().indexOfFirst { it.selected })
            }
        }
    }
}
