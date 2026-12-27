package com.visionmusic.app.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.exponentialDecay
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/** The song that was picked: its title and its square cover. */
class RandomPick(val title: String, val cover: ImageBitmap)

private val White = Color(0xFFF5F7F8)
private val Silver = Color(0xFFBCC3CB)
private val Slate = Color(0xFF9BA3AE)
private val DiscBlack = Color(0xFF050506)
private val LabelGray = Color(0xFF1E1F24)

// All sizes are written for a 300 x 300 drawing and scaled to the real tile.
private const val GRID = 300f
private const val CX = 150f
private const val CY = 136f
private const val DISC = 112f
private const val LABEL = 41f
private val DiscOrigin = TransformOrigin(CX / GRID, CY / GRID)

private const val SPIN_SPEED = 1500f // degrees per second
private val RevealEasing = CubicBezierEasing(0.16f, 1f, 0.3f, 1f)

/**
 * Black vinyl "Surprise me" tile with the frosted V + equalizer logo.
 *
 * @param onTap pick a random song, start playing it, and return its title and cover.
 *   The record keeps spinning until this returns, so slow loading is hidden.
 *   Return null if there is no song to play or if loading fails. Do not throw an error here.
 */
@Composable
fun VinylRandomTile(
    onTap: suspend () -> RandomPick?,
    modifier: Modifier = Modifier,
    label: String = "Surprise me",
) {
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val touch = remember { MutableInteractionSource() }
    val pressed by touch.collectIsPressedAsState()
    val press = animateFloatAsState(
        targetValue = if (pressed) 0.965f else 1f,
        animationSpec = spring(0.6f, Spring.StiffnessMedium),
        label = "vinyl_press",
    )

    val angle = remember { Animatable(-70f) } // record rotation, in degrees. 0 = logo upright
    val onLabel = remember { Animatable(0f) } // cover on the small label, 0..1
    val open = remember { Animatable(0f) }    // cover filling the tile, 0..1
    var pick by remember { mutableStateOf<RandomPick?>(null) }
    var showTitle by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }

    // Idle: one slow turn when the tile appears, then it rests and uses no battery.
    LaunchedEffect(Unit) { angle.animateTo(0f, tween(5000, easing = LinearOutSlowInEasing)) }

    fun play() {
        if (busy) return
        busy = true
        scope.launch {
            try {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                val animationsOff = coroutineContext[MotionDurationScale]?.scaleFactor == 0f
                if (animationsOff) {
                    pick = onTap() ?: return@launch
                    open.snapTo(1f)
                    showTitle = true
                    delay(1600)
                    showTitle = false
                    open.snapTo(0f)
                    return@launch
                }
                val song = async { onTap() }
                delay(60) // give a fast result the time to arrive
                while (!song.isCompleted) {
                    angle.animateTo(angle.value + 360f, tween((360_000 / SPIN_SPEED).toInt(), easing = LinearEasing))
                }
                val result = song.await()
                coroutineScope {
                    // Friction: the record slows down by itself and stops with the label upright.
                    val stopAt = ceil((angle.value + 380f) / 360f) * 360f
                    val friction = SPIN_SPEED / (4.2f * (stopAt - angle.value)) // Compose uses e^(-4.2 * friction * t)
                    launch { angle.animateDecay(SPIN_SPEED, exponentialDecay(friction, absVelocityThreshold = 0.5f)) }
                    if (result != null) {
                        pick = result
                        delay(850)
                        onLabel.animateTo(1f, tween(350))
                        delay(450)
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        showTitle = true
                        open.animateTo(1f, tween(600, easing = RevealEasing))
                        delay(1300)
                        showTitle = false
                        open.animateTo(0f, tween(420, easing = FastOutSlowInEasing))
                        onLabel.animateTo(0f, tween(250))
                    }
                }
                angle.snapTo(0f)
            } finally {
                showTitle = false
                busy = false
            }
        }
    }

    Box(
        modifier
            .aspectRatio(1f)
            .graphicsLayer { scaleX = press.value; scaleY = press.value }
            .clip(RoundedCornerShape(10.dp))
            .clickable(touch, indication = null, role = Role.Button, onClickLabel = "Play a random song") { play() },
    ) {
        // 1. Background, record and grooves. Drawn once, then reused.
        Spacer(
            Modifier.fillMaxSize().graphicsLayer().drawWithCache {
                val u = size.minDimension / GRID
                val glass = Brush.linearGradient(
                    0f to Color(0xFF222227), 0.45f to Color(0xFF141417), 1f to Color(0xFF0B0B0D),
                    start = Offset.Zero, end = Offset(size.width * 0.7f, size.height),
                )
                val c = Offset(CX * u, CY * u)
                onDrawBehind {
                    drawRect(glass)
                    drawCircle(DiscBlack, DISC * u, c)
                    var r = 48f
                    while (r < DISC - 3f) {
                        val strong = r.toInt() % 15 == 3
                        drawCircle(White.copy(alpha = if (strong) 0.13f else 0.07f), r * u, c, style = Stroke(1.3f * u))
                        r += 5f
                    }
                    drawCircle(White.copy(alpha = 0.20f), DISC * u, c, style = Stroke(2f * u))
                }
            },
        )

        // 2. Light on the record. It stays still while the label turns.
        Spacer(
            Modifier.fillMaxSize().graphicsLayer {
                transformOrigin = DiscOrigin
                rotationZ = -54.4f + 1.6f * sin(angle.value * PI.toFloat() / 90f)
            }.drawWithCache {
                val u = size.minDimension / GRID
                val c = Offset(CX * u, CY * u)
                val clear = White.copy(alpha = 0f)
                val light = Brush.sweepGradient(
                    0f to clear, 0.06f to White.copy(alpha = 0.30f), 0.12f to clear,
                    0.50f to clear, 0.56f to White.copy(alpha = 0.20f), 0.62f to clear, 1f to clear,
                    center = c,
                )
                val ring = (DISC - LABEL) * u
                onDrawBehind { drawCircle(light, LABEL * u + ring / 2f, c, style = Stroke(ring)) }
            },
        )

        // 3. The label in the middle: your logo, then the song cover.
        Box(
            Modifier.fillMaxSize().graphicsLayer {
                transformOrigin = DiscOrigin
                rotationZ = angle.value
            },
        ) {
            Spacer(
                Modifier.fillMaxSize().drawWithCache {
                    val u = size.minDimension / GRID
                    val lens = Path()
                    onDrawBehind {
                        drawCircle(LabelGray, LABEL * u, Offset(CX * u, CY * u))
                        drawLogo(Offset(CX * u, (CY + 2f) * u), 0.82f * u, lens)
                    }
                },
            )
            Spacer(
                Modifier.fillMaxSize().graphicsLayer { alpha = onLabel.value }.drawWithCache {
                    val u = size.minDimension / GRID
                    val c = Offset(CX * u, CY * u)
                    val circle = Path().apply { addOval(Rect(c, LABEL * u)) }
                    onDrawBehind {
                        val cover = pick?.cover ?: return@onDrawBehind
                        clipPath(circle) { drawCover(cover, c - Offset(LABEL * u, LABEL * u), 2f * LABEL * u) }
                    }
                },
            )
        }

        // 4. The small hole, and the cover opening from it.
        val reveal = remember { Path() }
        Spacer(
            Modifier.fillMaxSize().graphicsLayer().drawBehind {
                val u = size.minDimension / GRID
                val c = Offset(CX * u, CY * u)
                drawCircle(DiscBlack, 4.5f * u, c)
                val p = open.value
                val cover = pick?.cover
                if (p > 0f && cover != null) {
                    if (p >= 1f) {
                        drawCover(cover, Offset.Zero, size.minDimension)
                    } else {
                        reveal.reset()
                        reveal.addOval(Rect(c, p * 235f * u))
                        clipPath(reveal) { drawCover(cover, Offset.Zero, size.minDimension) }
                    }
                }
            },
        )

        // 5. Same dark scrim as the album tiles, plus a thin glass edge.
        Spacer(
            Modifier.fillMaxSize().graphicsLayer().drawWithCache {
                val scrim = Brush.verticalGradient(0.57f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.72f))
                val edge = Brush.verticalGradient(listOf(White.copy(alpha = 0.26f), White.copy(alpha = 0.07f)))
                val w = 1.dp.toPx()
                val corner = CornerRadius(10.dp.toPx() - w / 2f)
                onDrawBehind {
                    drawRect(scrim)
                    drawRoundRect(edge, Offset(w / 2f, w / 2f), Size(size.width - w, size.height - w), corner, style = Stroke(w))
                }
            },
        )

        BasicText(
            text = if (showTitle) pick?.title ?: label else label,
            modifier = Modifier.align(Alignment.BottomStart).padding(start = 8.dp, end = 6.dp, bottom = 7.dp),
            style = TextStyle(
                color = White,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.SemiBold,
            ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Draws the cover as a square. A cover that is not square is cropped in the centre. */
private fun DrawScope.drawCover(cover: ImageBitmap, topLeft: Offset, side: Float) {
    val s = min(cover.width, cover.height)
    drawImage(
        image = cover,
        srcOffset = IntOffset((cover.width - s) / 2, (cover.height - s) / 2),
        srcSize = IntSize(s, s),
        dstOffset = IntOffset(topLeft.x.roundToInt(), topLeft.y.roundToInt()),
        dstSize = IntSize(side.roundToInt(), side.roundToInt()),
    )
}

/** The V + equalizer logo, with the same measurements as the app icon. */
private fun DrawScope.drawLogo(c: Offset, k: Float, lens: Path) {
    fun p(x: Float, y: Float) = Offset(c.x + x * k, c.y + y * k)
    drawLine(Slate, p(-18.07f, -19.6f), p(0f, 13f), 13f * k, StrokeCap.Round)
    drawLine(Silver, p(18.07f, -19.6f), p(0f, 13f), 13f * k, StrokeCap.Round)
    lens.reset()
    p(0f, -0.41f).let { lens.moveTo(it.x, it.y) }
    p(5.685f, 9.849f).let { lens.lineTo(it.x, it.y) }
    lens.arcTo(Rect(p(0f, 13f), 6.5f * k), -29f, 238f, false)
    lens.close()
    drawPath(lens, White)
    val bar = 3.03f * k
    fun pill(x: Float, h: Float) = p(x, -20.37f).let {
        drawRoundRect(White, Offset(it.x - bar / 2f, it.y - h * k / 2f), Size(bar, h * k), CornerRadius(bar / 2f))
    }
    pill(-5.2f, 6.5f)
    pill(0f, 12.57f)
    pill(5.2f, 6.5f)
}
