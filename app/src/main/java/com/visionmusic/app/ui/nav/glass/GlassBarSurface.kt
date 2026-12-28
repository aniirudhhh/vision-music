package com.visionmusic.app.ui.nav.glass

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset
import com.visionmusic.app.ui.theme.visionPalette
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect

private val GlassSurfaceColorDark = Color(0xFF1C1C1E)
private val GlassSurfaceColorLight = Color(0xFFF6F6F9)

/**
 * Exact port of VISION's GlassBarSurface (Android 13+ real-time refraction blur + Haze),
 * adapting cleanly between dark obsidian glass and pearl-white frosted glass.
 */
@Composable
internal fun GlassBarSurface(
    hazeState: HazeState?,
    modifier: Modifier = Modifier,
    glowStrength: Float = 1f,
) {
    val isLight = MaterialTheme.visionPalette.isLight
    val surfaceColor = if (isLight) GlassSurfaceColorLight else GlassSurfaceColorDark
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && hazeState != null && glowStrength > 0f) {
        RefractedGlassBar(hazeState, modifier, glowStrength, surfaceColor, isLight)
    } else {
        Box(
            modifier
                .then(if (hazeState != null) Modifier.barBackdrop(hazeState, surfaceColor) else Modifier)
                .drawWithCache {
                    val fillAlpha = when {
                        isLight && hazeState != null -> 0.58f
                        isLight -> 0.88f
                        hazeState != null -> 0.55f
                        else -> 0.82f
                    }
                    val fill = surfaceColor.copy(alpha = fillAlpha)
                    val edge = Brush.verticalGradient(
                        if (isLight) {
                            listOf(Color.White.copy(alpha = 0.85f), Color.Black.copy(alpha = 0.14f))
                        } else {
                            listOf(Color.White.copy(alpha = 0.27f), Color.White.copy(alpha = 0.02f))
                        },
                    )
                    val width = 0.9.dp.toPx()
                    onDrawBehind {
                        drawRect(fill)
                        drawRoundRect(
                            brush = edge,
                            topLeft = Offset(width / 2, width / 2),
                            size = Size(size.width - width, size.height - width),
                            cornerRadius = CornerRadius((size.height - width) / 2),
                            style = Stroke(width),
                            alpha = glowStrength,
                        )
                    }
                },
        )
    }
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
@Composable
private fun RefractedGlassBar(
    hazeState: HazeState,
    modifier: Modifier,
    glowStrength: Float,
    surfaceColor: Color,
    isLight: Boolean,
) {
    val shader = remember { RuntimeShader(GlassBarShader) }
    Box(
        modifier
            .layout { measurable, constraints ->
                val outset = 24.dp.roundToPx()
                val placeable = measurable.measure(constraints.offset(outset * 2, outset * 2))
                layout(placeable.width - outset * 2, placeable.height - outset * 2) {
                    placeable.place(-outset, -outset)
                }
            }
            .graphicsLayer {
                shader.setFloatUniform("resolution", size.width, size.height)
                shader.setFloatUniform("density", density)
                shader.setFloatUniform("outset", 24.dp.roundToPx().toFloat())
                shader.setFloatUniform("glowStrength", glowStrength)
                shader.setFloatUniform("isLight", if (isLight) 1f else 0f)
                renderEffect = RenderEffect.createRuntimeShaderEffect(shader, "backdrop").asComposeRenderEffect()
            }
            .barBackdrop(hazeState, surfaceColor),
    )
}

private fun Modifier.barBackdrop(
    hazeState: HazeState,
    surfaceColor: Color,
): Modifier = hazeEffect(state = hazeState) {
    blurRadius = 24.dp
    backgroundColor = surfaceColor
    tints = listOf(HazeTint(Color.Transparent))
    noiseFactor = 0f
}
