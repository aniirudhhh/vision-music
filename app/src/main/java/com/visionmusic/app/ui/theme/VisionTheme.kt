package com.visionmusic.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.visionmusic.app.R

val JetBrainsSans = FontFamily(
    Font(R.font.jetbrains_sans_regular, FontWeight.Normal, FontStyle.Normal),
    Font(R.font.jetbrains_sans_semibold, FontWeight.SemiBold, FontStyle.Normal),
    Font(R.font.jetbrains_sans_bold, FontWeight.Bold, FontStyle.Normal),
)

val RobotoCondensed = FontFamily(
    Font(R.font.roboto_condensed_regular, FontWeight.Normal, FontStyle.Normal),
    Font(R.font.roboto_condensed_semibold, FontWeight.SemiBold, FontStyle.Normal),
    Font(R.font.roboto_condensed_bold, FontWeight.Bold, FontStyle.Normal),
)

@Immutable
data class VisionPalette(
    val isLight: Boolean = false,
    val background: Color = Color.Black,
    val surface: Color = Color(0xFF141416),
    val surfaceCard: Color = Color(0xFF1A1A1D),
    val surfaceElevated: Color = Color(0xFF222226),
    val textPrimary: Color = Color(0xFFF5F7F8),
    val textSecondary: Color = Color(0xFFB8BEC5),
    val textMuted: Color = Color(0xFF8B9198),
    val textInverse: Color = Color(0xFF111111),
    val accent: Color = Color(0xFFF5F7F8),
    val onAccent: Color = Color(0xFF111111),
    val borderSubtle: Color = Color.White.copy(alpha = 0.08f),
    val borderDefault: Color = Color.White.copy(alpha = 0.12f),
    val borderStrong: Color = Color.White.copy(alpha = 0.20f),
    val overlaySelected: Color = Color.White.copy(alpha = 0.14f),
    val danger: Color = Color(0xFFE36A8A),
)

object VisionRadius {
    val xs = 4.dp
    val sm = 6.dp
    val md = 8.dp
    val card = 10.dp
    val lg = 12.dp
    val xl = 16.dp
    val xxl = 24.dp
    val full = 999.dp
}

val LocalVisionPalette = staticCompositionLocalOf { VisionPalette() }

val MaterialTheme.visionPalette: VisionPalette
    @Composable
    @ReadOnlyComposable
    get() = LocalVisionPalette.current

private val VisionTypography = Typography(
    displayLarge = TextStyle(
        fontFamily = RobotoCondensed,
        fontSize = 36.sp,
        lineHeight = 38.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.5).sp,
    ),
    headlineLarge = TextStyle(
        fontFamily = RobotoCondensed,
        fontSize = 26.sp,
        lineHeight = 28.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.3).sp,
    ),
    titleLarge = TextStyle(
        fontFamily = JetBrainsSans,
        fontSize = 20.sp,
        lineHeight = 24.sp,
        fontWeight = FontWeight.Bold,
    ),
    titleMedium = TextStyle(
        fontFamily = JetBrainsSans,
        fontSize = 16.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.SemiBold,
    ),
    bodyLarge = TextStyle(
        fontFamily = JetBrainsSans,
        fontSize = 15.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.Normal,
    ),
    bodyMedium = TextStyle(
        fontFamily = JetBrainsSans,
        fontSize = 14.sp,
        lineHeight = 19.sp,
        fontWeight = FontWeight.Normal,
    ),
    bodySmall = TextStyle(
        fontFamily = JetBrainsSans,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.Normal,
    ),
    labelLarge = TextStyle(
        fontFamily = JetBrainsSans,
        fontSize = 13.sp,
        lineHeight = 17.sp,
        fontWeight = FontWeight.SemiBold,
    ),
    labelMedium = TextStyle(
        fontFamily = JetBrainsSans,
        fontSize = 12.sp,
        lineHeight = 15.sp,
        fontWeight = FontWeight.Medium,
    ),
    labelSmall = TextStyle(
        fontFamily = JetBrainsSans,
        fontSize = 11.sp,
        lineHeight = 14.sp,
        fontWeight = FontWeight.Medium,
    ),
)

@Immutable
enum class VisionThemePreset(
    val id: String,
    val label: String,
    val swatch: Color,
    val palette: VisionPalette,
) {
    OBSIDIAN(
        id = "obsidian",
        label = "Obsidian",
        swatch = Color(0xFFF5F7F8),
        palette = VisionPalette(),
    ),
    GRAPHITE(
        id = "graphite",
        label = "Graphite",
        swatch = Color(0xFF94A3B8),
        palette = VisionPalette(
            background = Color(0xFF0D0F12),
            surface = Color(0xFF15191F),
            surfaceCard = Color(0xFF1C2129),
            surfaceElevated = Color(0xFF242B35),
            accent = Color(0xFFE2E8F0),
            onAccent = Color(0xFF0D0F12),
        ),
    ),
    MIDNIGHT(
        id = "midnight",
        label = "Midnight",
        swatch = Color(0xFF7DD3FC),
        palette = VisionPalette(
            background = Color(0xFF050912),
            surface = Color(0xFF0D1424),
            surfaceCard = Color(0xFF141D30),
            surfaceElevated = Color(0xFF1C2840),
            accent = Color(0xFF7DD3FC),
            onAccent = Color(0xFF04131E),
        ),
    ),
    EMERALD(
        id = "emerald",
        label = "Emerald",
        swatch = Color(0xFF6EE7B7),
        palette = VisionPalette(
            background = Color(0xFF050B09),
            surface = Color(0xFF0D1713),
            surfaceCard = Color(0xFF13211B),
            surfaceElevated = Color(0xFF1B2E26),
            accent = Color(0xFF6EE7B7),
            onAccent = Color(0xFF031A11),
        ),
    ),
    CRIMSON(
        id = "crimson",
        label = "Rose",
        swatch = Color(0xFFF472B6),
        palette = VisionPalette(
            background = Color(0xFF0C0609),
            surface = Color(0xFF180D13),
            surfaceCard = Color(0xFF22131C),
            surfaceElevated = Color(0xFF2E1A26),
            accent = Color(0xFFF472B6),
            onAccent = Color(0xFF1F0613),
        ),
    ),
    AMBER(
        id = "amber",
        label = "Amber",
        swatch = Color(0xFFFBBF24),
        palette = VisionPalette(
            background = Color(0xFF0B0905),
            surface = Color(0xFF17130B),
            surfaceCard = Color(0xFF211C11),
            surfaceElevated = Color(0xFF2D2618),
            accent = Color(0xFFFBBF24),
            onAccent = Color(0xFF1F1502),
        ),
    ),
    LIGHT(
        id = "light",
        label = "Light",
        swatch = Color(0xFFFFFFFF),
        palette = VisionPalette(
            isLight = true,
            background = Color(0xFFF6F6F8),
            surface = Color(0xFFFFFFFF),
            surfaceCard = Color(0xFFFFFFFF),
            surfaceElevated = Color(0xFFEFEFF2),
            textPrimary = Color(0xFF0E0F12),
            textSecondary = Color(0xFF454952),
            textMuted = Color(0xFF6B707B),
            textInverse = Color(0xFFFFFFFF),
            accent = Color(0xFF111216),
            onAccent = Color(0xFFFFFFFF),
            borderSubtle = Color.Black.copy(alpha = 0.06f),
            borderDefault = Color.Black.copy(alpha = 0.10f),
            borderStrong = Color.Black.copy(alpha = 0.18f),
            overlaySelected = Color.Black.copy(alpha = 0.06f),
            danger = Color(0xFFC8284B),
        ),
    );

    companion object {
        fun fromId(id: String?): VisionThemePreset =
            entries.firstOrNull { it.id == id } ?: OBSIDIAN
    }
}

@Composable
fun VisionMusicTheme(
    preset: VisionThemePreset = VisionThemePreset.OBSIDIAN,
    content: @Composable () -> Unit,
) {
    val palette = preset.palette
    val colors = if (palette.isLight) {
        lightColorScheme(
            primary = palette.accent,
            onPrimary = palette.onAccent,
            background = palette.background,
            onBackground = palette.textPrimary,
            surface = palette.surface,
            onSurface = palette.textPrimary,
            surfaceVariant = palette.surfaceCard,
            onSurfaceVariant = palette.textMuted,
            outline = palette.borderDefault,
            error = palette.danger,
        )
    } else {
        darkColorScheme(
            primary = palette.accent,
            onPrimary = palette.onAccent,
            background = palette.background,
            onBackground = palette.textPrimary,
            surface = palette.surface,
            onSurface = palette.textPrimary,
            surfaceVariant = palette.surfaceCard,
            onSurfaceVariant = palette.textMuted,
            outline = palette.borderDefault,
            error = palette.danger,
        )
    }
    CompositionLocalProvider(LocalVisionPalette provides palette) {
        MaterialTheme(
            colorScheme = colors,
            typography = VisionTypography,
            content = content,
        )
    }
}
