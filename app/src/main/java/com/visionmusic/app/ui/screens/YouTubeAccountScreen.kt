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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.visionmusic.app.data.YouTubeAccountProfile
import com.visionmusic.app.ui.components.MusicIcons
import com.visionmusic.app.ui.theme.RobotoCondensed
import com.visionmusic.app.ui.theme.visionPalette

/**
 * Quiet, native AMOLED YouTube Music account screen matching VISION Music's Library rhythm:
 * left-aligned profile row, hairline-divided actions, single status dot, concise footnote.
 */
@Composable
fun YouTubeAccountScreen(
    connected: Boolean,
    profile: YouTubeAccountProfile?,
    likedCount: Int?,
    syncHistoryEnabled: Boolean,
    isRefreshingProfile: Boolean,
    onBack: () -> Unit,
    onConnectOrSwitch: () -> Unit,
    onDisconnect: () -> Unit,
    onRefreshProfile: () -> Unit,
    onToggleSyncHistory: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = MaterialTheme.visionPalette
    BackHandler(onBack = onBack)

    val displayName = when {
        connected && !profile?.name.isNullOrBlank() -> profile.name
        connected -> "YouTube Music"
        else -> "Not signed in"
    }
    val subtitleText = when {
        connected && !profile?.handle.isNullOrBlank() -> profile.handle
        connected && likedCount != null -> "$likedCount liked songs"
        connected -> "Signed in"
        else -> "Connect to load your Home feed and liked songs"
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(palette.background)
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        // Minimal top navigation bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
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
                    modifier = Modifier.size(18.dp),
                )
            }
            Text(
                text = "Account",
                style = MaterialTheme.typography.headlineSmall.copy(
                    fontFamily = RobotoCondensed,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.SemiBold,
                ),
                color = palette.textPrimary,
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState()),
        ) {
            // Flat left-aligned profile header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 20.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .clip(CircleShape)
                        .background(palette.surfaceCard)
                        .border(0.75.dp, palette.borderSubtle, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    val avatarUrl = profile?.avatarUrl.orEmpty()
                    if (connected && avatarUrl.isNotBlank()) {
                        AsyncImage(
                            model = avatarUrl,
                            contentDescription = displayName,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        Icon(
                            imageVector = MusicIcons.User,
                            contentDescription = null,
                            tint = palette.textSecondary,
                            modifier = Modifier.size(24.dp),
                        )
                    }
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = displayName,
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Medium,
                        ),
                        color = palette.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = subtitleText,
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.textMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (connected) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(6.dp)
                                    .clip(CircleShape)
                                    .background(Color(0xFF4ADE80)),
                            )
                            Text(
                                text = buildString {
                                    append("Signed in")
                                    if (likedCount != null && !profile?.handle.isNullOrBlank()) {
                                        append(" · $likedCount liked")
                                    }
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.textSecondary,
                            )
                        }
                    }
                }
            }

            if (!connected) {
                Box(
                    modifier = Modifier
                        .padding(horizontal = 20.dp, vertical = 4.dp)
                        .fillMaxWidth()
                        .height(44.dp)
                        .clip(CircleShape)
                        .background(palette.accent)
                        .clickable(onClick = onConnectOrSwitch),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "Sign in",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Medium),
                        color = palette.onAccent,
                    )
                }
                Spacer(Modifier.height(16.dp))
            }

            HorizontalDivider(color = palette.borderSubtle, modifier = Modifier.padding(horizontal = 20.dp))

            if (connected) {
                // Sync toggle row
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onToggleSyncHistory(!syncHistoryEnabled) }
                        .padding(horizontal = 20.dp, vertical = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = "Play history",
                            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Normal),
                            color = palette.textPrimary,
                        )
                        Text(
                            text = "Send listening activity to YouTube Music",
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.textMuted,
                        )
                    }
                    Switch(
                        checked = syncHistoryEnabled,
                        onCheckedChange = onToggleSyncHistory,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = palette.onAccent,
                            checkedTrackColor = palette.accent,
                            uncheckedThumbColor = palette.textSecondary,
                            uncheckedTrackColor = palette.surfaceElevated,
                            uncheckedBorderColor = Color.Transparent,
                        ),
                    )
                }
                HorizontalDivider(color = palette.borderSubtle, modifier = Modifier.padding(horizontal = 20.dp))

                AccountFlatRow(
                    title = "Refresh feed and library",
                    trailingLoading = isRefreshingProfile,
                    onClick = onRefreshProfile,
                )
                HorizontalDivider(color = palette.borderSubtle, modifier = Modifier.padding(horizontal = 20.dp))

                AccountFlatRow(
                    title = "Switch account",
                    onClick = onConnectOrSwitch,
                )
                HorizontalDivider(color = palette.borderSubtle, modifier = Modifier.padding(horizontal = 20.dp))

                AccountFlatRow(
                    title = "Sign out",
                    titleColor = palette.danger,
                    onClick = onDisconnect,
                )
                HorizontalDivider(color = palette.borderSubtle, modifier = Modifier.padding(horizontal = 20.dp))
            }

            Spacer(Modifier.height(20.dp))

            Text(
                text = "Session cookies are encrypted on this device with Android Keystore and sent only to music.youtube.com. Audio and lyrics requests never include them.",
                style = MaterialTheme.typography.bodySmall.copy(lineHeight = 18.sp),
                color = palette.textMuted,
                modifier = Modifier.padding(horizontal = 20.dp),
            )

            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun AccountFlatRow(
    title: String,
    titleColor: Color? = null,
    trailingLoading: Boolean = false,
    onClick: () -> Unit,
) {
    val palette = MaterialTheme.visionPalette
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = !trailingLoading, onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Normal),
            color = titleColor ?: palette.textPrimary,
        )
        if (trailingLoading) {
            CircularProgressIndicator(
                color = palette.textSecondary,
                strokeWidth = 2.dp,
                modifier = Modifier.size(16.dp),
            )
        } else {
            Icon(
                imageVector = MusicIcons.ChevronRight,
                contentDescription = null,
                tint = palette.textMuted,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}
