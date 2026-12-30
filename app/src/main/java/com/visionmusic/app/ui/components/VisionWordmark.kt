package com.visionmusic.app.ui.components

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.visionmusic.app.R
import com.visionmusic.app.ui.theme.JetBrainsSans

private val VisionEditorialSerif = FontFamily(
    Font(R.font.caudex_bold, weight = FontWeight.Bold),
)

@Composable
fun VisionMusicWordmark(
    fontSize: TextUnit = 19.sp,
    color: Color = Color.White,
    accentMuted: Color = Color.White.copy(alpha = 0.56f),
    modifier: Modifier = Modifier,
) {
    Row(modifier = modifier) {
        Text(
            text = "Vision",
            fontFamily = VisionEditorialSerif,
            fontSize = (fontSize.value * 1.40f).sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = (-0.85).sp,
            color = color,
            modifier = Modifier.alignByBaseline(),
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = "Music",
            fontFamily = JetBrainsSans,
            fontSize = (fontSize.value * 0.72f).sp,
            fontWeight = FontWeight.Medium,
            letterSpacing = 0.2.sp,
            color = accentMuted,
            modifier = Modifier.alignByBaseline(),
        )
    }
}
