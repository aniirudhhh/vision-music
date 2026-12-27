package com.visionmusic.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.visionmusic.app.ui.theme.JetBrainsSans

@Composable
fun VisionMusicWordmark(
    fontSize: TextUnit = 19.sp,
    color: Color = Color.White,
    accentMuted: Color = Color.White.copy(alpha = 0.56f),
    modifier: Modifier = Modifier,
) {
    val loopHeight: Dp = (fontSize.value * 0.72f).dp
    val loopWidth: Dp = (fontSize.value * 1.48f).dp
    val strokeDp: Dp = (fontSize.value * 0.145f).dp
    val infinityBrush = Brush.horizontalGradient(
        colors = listOf(color, color.copy(alpha = 0.90f), color.copy(alpha = 0.74f)),
    )
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = "VISI",
            fontFamily = JetBrainsSans,
            fontSize = fontSize,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.6.sp,
            color = color,
        )
        Spacer(Modifier.width((fontSize.value * 0.06f).dp))
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.offset(y = (-1.2).dp),
        ) {
            Canvas(modifier = Modifier.width(loopWidth).height(loopHeight)) {
                val w = size.width
                val h = size.height
                val s = strokeDp.toPx()
                val cy = h / 2f
                val path = Path().apply {
                    val midX = w / 2f
                    val halfS = s / 2f
                    val topY = halfS + h * 0.04f
                    val botY = h - halfS - h * 0.04f
                    val pinch = h * 0.24f
                    moveTo(midX, cy - pinch)
                    cubicTo(w * 0.64f, cy - pinch, w * 0.68f, topY, w * 0.78f, topY)
                    cubicTo(w - halfS, topY, w - halfS, botY, w * 0.78f, botY)
                    cubicTo(w * 0.68f, botY, w * 0.64f, cy + pinch, midX, cy + pinch)
                    cubicTo(w * 0.36f, cy + pinch, w * 0.32f, botY, w * 0.22f, botY)
                    cubicTo(halfS, botY, halfS, topY, w * 0.22f, topY)
                    cubicTo(w * 0.32f, topY, w * 0.36f, cy - pinch, midX, cy - pinch)
                    close()
                }
                drawPath(path, brush = infinityBrush, style = Stroke(s, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
        }
        Spacer(Modifier.width(7.dp))
        Text(
            text = "Music",
            fontFamily = JetBrainsSans,
            fontSize = (fontSize.value * 0.78f).sp,
            fontWeight = FontWeight.SemiBold,
            color = accentMuted,
        )
    }
}
