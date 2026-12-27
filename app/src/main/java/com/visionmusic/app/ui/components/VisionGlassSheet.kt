package com.visionmusic.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect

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
