package com.visionmusic.app.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.visionmusic.app.player.MusicPlayerHost
import com.visionmusic.app.player.automix.AutoMixMode
import com.visionmusic.app.ui.components.MusicIcons
import com.visionmusic.app.ui.theme.RobotoCondensed
import com.visionmusic.app.ui.theme.VisionRadius
import com.visionmusic.app.ui.theme.visionPalette
import kotlin.math.roundToInt

/**
 * Dedicated full-screen customization view for AutoMix & Song Transitions.
 * Matches the flat AMOLED hairline-divided layout of SettingsScreen.
 */
@Composable
fun AutoMixSettingsScreen(
    host: MusicPlayerHost,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = MaterialTheme.visionPalette
    val mode = host.autoMixMode
    val controlsEnabled = mode != AutoMixMode.OFF

    BackHandler(onBack = onBack)

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(palette.background)
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        // Header with back chevron
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(palette.surfaceCard)
                    .border(0.75.dp, palette.borderDefault, CircleShape)
                    .clickable(onClick = onBack),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = MusicIcons.Back,
                    contentDescription = "Back",
                    tint = palette.textPrimary,
                    modifier = Modifier.size(20.dp),
                )
            }
            Text(
                text = "AutoMix & transitions",
                style = MaterialTheme.typography.headlineLarge.copy(
                    fontFamily = RobotoCondensed,
                    fontSize = 26.sp,
                    fontWeight = FontWeight.Bold,
                ),
                color = palette.textPrimary,
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(22.dp),
        ) {
            // Mode selector
            MixCard("Mode") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    AutoMixMode.entries.forEach { entry ->
                        val selected = mode == entry
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(38.dp)
                                .clip(CircleShape)
                                .background(if (selected) palette.accent else palette.surfaceElevated)
                                .clickable { host.autoMixMode = entry },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = entry.label,
                                style = MaterialTheme.typography.labelLarge.copy(
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                ),
                                color = if (selected) palette.onAccent else palette.textPrimary,
                                maxLines = 1,
                            )
                        }
                    }
                }
                HorizontalDivider(color = palette.borderSubtle)
                Text(
                    text = mode.subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.textMuted,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                )
            }

            // Tuning sliders
            MixCard("Blend tuning") {
                MixSliderRow(
                    title = "Blend duration",
                    valueLabel = "${host.crossfadeSeconds}s",
                    subtitle = if (mode == AutoMixMode.AUTO_MIX) "Max overlap window for smart transitions"
                    else "Fixed overlap length between tracks",
                    value = host.crossfadeSeconds.toFloat(),
                    valueRange = 2f..12f,
                    steps = 9,
                    enabled = controlsEnabled,
                    onValueChange = { host.crossfadeSeconds = it.roundToInt() },
                )
                HorizontalDivider(color = palette.borderSubtle)
                val bassLabel = when (host.autoMixBassSwapPct) {
                    0 -> "Off (pure fade)"
                    in 1..40 -> "Gentle (${host.autoMixBassSwapPct}%)"
                    in 41..80 -> "Balanced (${host.autoMixBassSwapPct}%)"
                    else -> "Punchy (${host.autoMixBassSwapPct}%)"
                }
                val dbCut = (-16f * host.autoMixBassSwapPct / 100f).roundToInt()
                MixSliderRow(
                    title = "Bass-swap intensity",
                    valueLabel = bassLabel,
                    subtitle = if (host.autoMixBassSwapPct == 0) "No EQ cut — smooth volume fade only"
                    else "Cuts outgoing bass up to $dbCut dB to keep kicks clean",
                    value = host.autoMixBassSwapPct.toFloat(),
                    valueRange = 0f..100f,
                    steps = 19,
                    enabled = controlsEnabled,
                    onValueChange = { host.autoMixBassSwapPct = (it / 5f).roundToInt() * 5 },
                )
                if (mode == AutoMixMode.AUTO_MIX) {
                    HorizontalDivider(color = palette.borderSubtle)
                    MixSliderRow(
                        title = "Max tempo match",
                        valueLabel = if (host.autoMixMaxTempoPct == 0) "Off" else "±${host.autoMixMaxTempoPct}%",
                        subtitle = if (host.autoMixMaxTempoPct == 0) "Never change track speed during blends"
                        else "Maximum speed nudge to lock nearby BPMs",
                        value = host.autoMixMaxTempoPct.toFloat(),
                        valueRange = 0f..10f,
                        steps = 9,
                        enabled = controlsEnabled,
                        onValueChange = { host.autoMixMaxTempoPct = it.roundToInt() },
                    )
                }
            }

            // Smart rules
            MixCard("Behavior") {
                MixToggleRow(
                    title = "Trim dead air",
                    subtitle = "Skip silent intros and outro tails before blending",
                    checked = host.autoMixTrimSilence,
                    enabled = controlsEnabled,
                    onCheckedChange = { host.autoMixTrimSilence = it },
                )
                HorizontalDivider(color = palette.borderSubtle)
                MixToggleRow(
                    title = "Respect full albums",
                    subtitle = "Play album tracks untouched in original order",
                    checked = host.autoMixSkipAlbums,
                    enabled = mode == AutoMixMode.AUTO_MIX,
                    onCheckedChange = { host.autoMixSkipAlbums = it },
                )
                HorizontalDivider(color = palette.borderSubtle)
                MixToggleRow(
                    title = "Show blend indicator",
                    subtitle = "Display MIXING · BPM badge while blending",
                    checked = host.autoMixShowIndicator,
                    enabled = controlsEnabled,
                    onCheckedChange = { host.autoMixShowIndicator = it },
                )
                HorizontalDivider(color = palette.borderSubtle)
                MixToggleRow(
                    title = "Echo out tail",
                    subtitle = "Warm tempo-synced echo decay on outgoing track",
                    checked = host.autoMixEchoOut,
                    enabled = controlsEnabled,
                    onCheckedChange = { host.autoMixEchoOut = it },
                )
            }

            // Reset button
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(46.dp)
                    .clip(RoundedCornerShape(VisionRadius.lg))
                    .background(palette.surfaceCard)
                    .border(0.75.dp, palette.borderSubtle, RoundedCornerShape(VisionRadius.lg))
                    .clickable { host.resetAutoMixDefaults() },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "Reset to defaults",
                    style = MaterialTheme.typography.labelLarge,
                    color = palette.textSecondary,
                )
            }

            Spacer(Modifier.height(18.dp))
        }
    }
}

@Composable
private fun MixCard(
    label: String,
    content: @Composable () -> Unit,
) {
    val palette = MaterialTheme.visionPalette
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = palette.textMuted,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(VisionRadius.lg))
                .background(palette.surfaceCard)
                .border(0.75.dp, palette.borderSubtle, RoundedCornerShape(VisionRadius.lg)),
        ) {
            content()
        }
    }
}

@Composable
private fun MixSliderRow(
    title: String,
    valueLabel: String,
    subtitle: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    steps: Int,
    enabled: Boolean,
    onValueChange: (Float) -> Unit,
) {
    val palette = MaterialTheme.visionPalette
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                color = if (enabled) palette.textPrimary else palette.textMuted,
            )
            Text(
                text = valueLabel,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontWeight = FontWeight.SemiBold,
                    fontFeatureSettings = "tnum",
                ),
                color = if (enabled) palette.accent else palette.textMuted,
            )
        }
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = palette.textMuted,
        )
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = valueRange,
            steps = steps,
            enabled = enabled,
            colors = SliderDefaults.colors(
                thumbColor = palette.accent,
                activeTrackColor = palette.accent,
                inactiveTrackColor = palette.surfaceElevated,
                activeTickColor = palette.onAccent.copy(alpha = 0.2f),
                inactiveTickColor = palette.textMuted.copy(alpha = 0.2f),
            ),
            modifier = Modifier.padding(top = 2.dp),
        )
    }
}

@Composable
private fun MixToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    val palette = MaterialTheme.visionPalette
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled) { onCheckedChange(!checked) }
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                color = if (enabled) palette.textPrimary else palette.textMuted,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = palette.textMuted,
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            enabled = enabled,
            colors = SwitchDefaults.colors(
                checkedThumbColor = palette.onAccent,
                checkedTrackColor = palette.accent,
                uncheckedThumbColor = palette.textMuted,
                uncheckedTrackColor = palette.surfaceElevated,
                uncheckedBorderColor = palette.borderDefault,
            ),
        )
    }
}
