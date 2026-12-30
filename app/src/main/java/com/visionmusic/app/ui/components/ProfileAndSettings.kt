package com.visionmusic.app.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.SingletonImageLoader
import coil3.compose.AsyncImage
import com.visionmusic.app.BuildConfig
import com.visionmusic.app.data.AppReleaseInfo
import com.visionmusic.app.data.AppUpdater
import com.visionmusic.app.data.AudioStreamExtractor
import com.visionmusic.app.data.DownloadStorageMode
import com.visionmusic.app.data.LyricsClient
import com.visionmusic.app.data.MusicDownloadManager
import com.visionmusic.app.data.UpdateCheckResult
import com.visionmusic.app.player.automix.MiniPlayerVisualizerStyle
import kotlinx.coroutines.launch
import com.visionmusic.app.player.MusicPlayerHost
import com.visionmusic.app.player.automix.AutoMixMode
import com.visionmusic.app.player.automix.AutoMixModels
import com.visionmusic.app.ui.theme.RobotoCondensed
import com.visionmusic.app.ui.theme.VisionRadius
import com.visionmusic.app.ui.theme.VisionThemePreset
import com.visionmusic.app.ui.theme.visionPalette

/**
 * Separate Profile bottom sheet opened from the top-right avatar on Home.
 * Keeps Profile clearly distinct from both Library and Settings.
 */
@Composable
fun ProfileSheet(
    likedCount: Int,
    historyCount: Int,
    playlistCount: Int,
    ytConnected: Boolean,
    ytAccountName: String?,
    ytAvatarUrl: String?,
    ytHandle: String? = null,
    onManageYouTubeAccount: () -> Unit,
    onDismiss: () -> Unit,
    onOpenLibrary: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val palette = MaterialTheme.visionPalette
    val displayName = when {
        ytConnected && !ytAccountName.isNullOrBlank() -> ytAccountName
        ytConnected -> "YouTube Music connected"
        else -> "Local profile"
    }

    VisionGlassSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 22.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        onDismiss()
                        onManageYouTubeAccount()
                    }
                    .padding(horizontal = 20.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(palette.surfaceCard)
                        .border(0.75.dp, palette.borderStrong, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    if (ytConnected && !ytAvatarUrl.isNullOrBlank()) {
                        AsyncImage(
                            model = ytAvatarUrl,
                            contentDescription = displayName,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        Icon(
                            imageVector = MusicIcons.User,
                            contentDescription = null,
                            tint = palette.textPrimary,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = displayName,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = palette.textPrimary,
                    )
                    Text(
                        text = if (ytConnected && !ytHandle.isNullOrBlank()) {
                            ytHandle
                        } else {
                            "$likedCount liked · $historyCount played · $playlistCount playlists"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.textMuted,
                    )
                }
                Icon(
                    imageVector = MusicIcons.ChevronRight,
                    contentDescription = null,
                    tint = palette.textMuted,
                    modifier = Modifier.size(18.dp),
                )
            }

            Spacer(Modifier.height(6.dp))
            HorizontalDivider(color = palette.borderSubtle)
            Spacer(Modifier.height(4.dp))

            ProfileActionRow(
                icon = MusicIcons.Library,
                title = "Your library",
                subtitle = "Liked songs, playlists, history and downloads",
                onClick = {
                    onDismiss()
                    onOpenLibrary()
                },
            )
            ProfileActionRow(
                icon = MusicIcons.Settings,
                title = "Settings",
                subtitle = "Playback, audio sources, account and about",
                onClick = {
                    onDismiss()
                    onOpenSettings()
                },
            )
            ProfileActionRow(
                icon = MusicIcons.User,
                title = if (ytConnected) "Manage YouTube Music account" else "Connect YouTube Music",
                subtitle = if (ytConnected) "Profile, switch account, history sync or sign out"
                else "Sync your personalized feed and play history",
                onClick = {
                    onDismiss()
                    onManageYouTubeAccount()
                },
            )
        }
    }
}

@Composable
private fun ProfileActionRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    showChevron: Boolean = true,
    onClick: () -> Unit,
) {
    val palette = MaterialTheme.visionPalette
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(RoundedCornerShape(VisionRadius.md))
                .background(palette.surfaceCard),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, tint = palette.textPrimary, modifier = Modifier.size(19.dp))
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                color = palette.textPrimary,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = palette.textMuted,
            )
        }
        if (showChevron) {
            Icon(
                imageVector = MusicIcons.ChevronRight,
                contentDescription = null,
                tint = palette.textMuted,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

private enum class SettingsCategory(val title: String) {
    ACCOUNT("Account & feed"),
    PLAYBACK("Audio & playback"),
    LYRICS("Lyrics"),
    INTERFACE("Interface"),
    DOWNLOADS("Downloads"),
    STORAGE("Storage & cache"),
    ABOUT("About"),
}

/**
 * Dedicated full-screen Settings hub with compact category rows on the root view
 * and a clean second screen for each category (zero endless scrolling).
 */
@Composable
fun SettingsScreen(
    host: MusicPlayerHost,
    ytConnected: Boolean,
    ytAccountName: String?,
    onOpenAccountScreen: () -> Unit,
    onOpenAutoMixSettings: () -> Unit = {},
    onUpdateAvailable: (AppReleaseInfo) -> Unit = {},
    onRegionChanged: () -> Unit = {},
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = MaterialTheme.visionPalette
    val context = LocalContext.current
    var activeCategory by remember { mutableStateOf<SettingsCategory?>(null) }

    var showRegionPicker by remember { mutableStateOf(false) }
    var showSleepPicker by remember { mutableStateOf(false) }
    var showThemePicker by remember { mutableStateOf(false) }
    var showVisualizerStylePicker by remember { mutableStateOf(false) }
    var showVideoQualityPicker by remember { mutableStateOf(false) }
    var showStorageModePicker by remember { mutableStateOf(false) }
    var showAutoDlLimitPicker by remember { mutableStateOf(false) }

    val currentStorageMode = DownloadStorageMode.fromId(host.downloadStorageMode)
    val autoDlLimits = remember { listOf(25, 50, 100, 0) }
    val currentTheme = VisionThemePreset.fromId(host.themePreset)
    val currentVisualizerStyle = MiniPlayerVisualizerStyle.fromId(host.miniPlayerVisualizerStyle)
    val videoQualities = remember { listOf(360, 480, 720, 1080) }

    var streamCacheCount by remember { mutableIntStateOf(AudioStreamExtractor.cachedCount()) }
    var lyricsCacheCount by remember { mutableIntStateOf(LyricsClient.cachedCount()) }
    var imageCacheNote by remember { mutableStateOf("Tap to free memory and disk cache") }
    var updateStatus by remember { mutableStateOf("Tap to check GitHub releases") }
    var checkingUpdate by remember { mutableStateOf(false) }
    val settingsScope = rememberCoroutineScope()

    val downloadedList by MusicDownloadManager.completed.collectAsState()
    val totalDlBytes = downloadedList.sumOf { it.sizeBytes }
    val dlCount = downloadedList.size
    val isSyncingSmart by MusicDownloadManager.isSyncingSmart.collectAsState()
    val pendingSmart by MusicDownloadManager.pendingCount.collectAsState()
    val onnxState by AutoMixModels.state.collectAsState()

    val regions = remember {
        listOf(
            "IN" to "India (IN)",
            "US" to "United States (US)",
            "GB" to "United Kingdom (GB)",
            "CA" to "Canada (CA)",
            "AU" to "Australia (AU)",
            "JP" to "Japan (JP)",
            "KR" to "South Korea (KR)",
            "DE" to "Germany (DE)",
        )
    }
    val currentRegionLabel = regions.firstOrNull { it.first == host.contentRegion }?.second ?: host.contentRegion

    val glideEasing = remember { CubicBezierEasing(0.32f, 0.72f, 0f, 1f) }

    BackHandler(onBack = {
        if (activeCategory != null) activeCategory = null else onBack()
    })

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(palette.background)
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        // Shared top header with back chevron + animated title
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
                    .clickable {
                        if (activeCategory != null) activeCategory = null else onBack()
                    },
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
                text = activeCategory?.title ?: "Settings",
                style = MaterialTheme.typography.headlineLarge.copy(
                    fontFamily = RobotoCondensed,
                    fontSize = 26.sp,
                    fontWeight = FontWeight.Bold,
                ),
                color = palette.textPrimary,
            )
        }

        AnimatedContent(
            targetState = activeCategory,
            transitionSpec = {
                val forward = targetState != null
                val enter = slideInHorizontally(tween(240, easing = glideEasing)) { w ->
                    if (forward) w / 4 else -w / 6
                } + fadeIn(tween(180))
                val exit = slideOutHorizontally(tween(220, easing = glideEasing)) { w ->
                    if (forward) -w / 6 else w / 4
                } + fadeOut(tween(150))
                enter togetherWith exit
            },
            label = "settings_nav",
            modifier = Modifier.fillMaxSize(),
        ) { page ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                when (page) {
                    null -> {
                        // Compact category index — everything fits cleanly without long scrolling
                        val mixSummary = when (host.autoMixMode) {
                            AutoMixMode.OFF -> "Off"
                            AutoMixMode.CROSSFADE -> "Crossfade · ${host.crossfadeSeconds}s"
                            AutoMixMode.AUTO_MIX -> {
                                val aiTag = if (onnxState is AutoMixModels.State.Ready && host.autoMixUseOnnx) " · AI" else ""
                                "AutoMix · ${host.crossfadeSeconds}s$aiTag"
                            }
                        }
                        val accountSummary = when {
                            ytConnected && !ytAccountName.isNullOrBlank() -> "$ytAccountName · ${host.contentRegion}"
                            ytConnected -> "Connected · ${host.contentRegion}"
                            else -> "Local · Region ${host.contentRegion}"
                        }
                        val playbackSummary = buildString {
                            append(if (host.preferJioSaavn) "JioSaavn 320k" else "YouTube Music")
                            if (host.sleepTimerActive) append(" · ${host.sleepTimerSummary()}")
                            else append(" · Video ${host.videoQualityMaxHeight}p")
                        }
                        val lyricsSummary = when {
                            host.autoScrollLyrics && host.tapLyricsToSeek -> "Auto-scroll · Tap to seek"
                            host.autoScrollLyrics -> "Auto-scroll on"
                            else -> "Manual scroll"
                        }
                        val downloadsSummary = when {
                            host.autoDownloadEnabled -> "Smart on · $dlCount saved"
                            dlCount > 0 -> "${currentStorageMode.label} · $dlCount saved"
                            else -> currentStorageMode.label
                        }
                        val storageSummary = if (dlCount > 0) {
                            "${MusicDownloadManager.formatBytes(totalDlBytes)} offline · $streamCacheCount streams"
                        } else {
                            "$streamCacheCount streams · $lyricsCacheCount lyrics cached"
                        }

                        SettingsGroup("Preferences") {
                            SettingsCategoryRow(
                                icon = MusicIcons.User,
                                title = SettingsCategory.ACCOUNT.title,
                                subtitle = accountSummary,
                                onClick = { activeCategory = SettingsCategory.ACCOUNT },
                            )
                            HorizontalDivider(modifier = Modifier.padding(start = 66.dp), thickness = 0.5.dp, color = palette.borderSubtle)
                            SettingsCategoryRow(
                                icon = MusicIcons.Headphones,
                                title = SettingsCategory.PLAYBACK.title,
                                subtitle = playbackSummary,
                                onClick = { activeCategory = SettingsCategory.PLAYBACK },
                            )
                            HorizontalDivider(modifier = Modifier.padding(start = 66.dp), thickness = 0.5.dp, color = palette.borderSubtle)
                            SettingsCategoryRow(
                                icon = MusicIcons.Sparkles,
                                title = "AutoMix & transitions",
                                subtitle = mixSummary,
                                onClick = onOpenAutoMixSettings,
                            )
                            HorizontalDivider(modifier = Modifier.padding(start = 66.dp), thickness = 0.5.dp, color = palette.borderSubtle)
                            SettingsCategoryRow(
                                icon = MusicIcons.Lyrics,
                                title = SettingsCategory.LYRICS.title,
                                subtitle = lyricsSummary,
                                onClick = { activeCategory = SettingsCategory.LYRICS },
                            )
                            HorizontalDivider(modifier = Modifier.padding(start = 66.dp), thickness = 0.5.dp, color = palette.borderSubtle)
                            SettingsCategoryRow(
                                icon = if (palette.isLight) MusicIcons.Sun else MusicIcons.Moon,
                                title = SettingsCategory.INTERFACE.title,
                                subtitle = "${currentTheme.label} theme",
                                onClick = { activeCategory = SettingsCategory.INTERFACE },
                            )
                        }

                        SettingsGroup("Data & app") {
                            SettingsCategoryRow(
                                icon = MusicIcons.Download,
                                title = SettingsCategory.DOWNLOADS.title,
                                subtitle = downloadsSummary,
                                onClick = { activeCategory = SettingsCategory.DOWNLOADS },
                            )
                            HorizontalDivider(modifier = Modifier.padding(start = 66.dp), thickness = 0.5.dp, color = palette.borderSubtle)
                            SettingsCategoryRow(
                                icon = MusicIcons.Disc,
                                title = SettingsCategory.STORAGE.title,
                                subtitle = storageSummary,
                                onClick = { activeCategory = SettingsCategory.STORAGE },
                            )
                            HorizontalDivider(modifier = Modifier.padding(start = 66.dp), thickness = 0.5.dp, color = palette.borderSubtle)
                            SettingsCategoryRow(
                                icon = MusicIcons.Settings,
                                title = SettingsCategory.ABOUT.title,
                                subtitle = "v${BuildConfig.VERSION_NAME} · Check for updates",
                                onClick = { activeCategory = SettingsCategory.ABOUT },
                            )
                        }
                    }

                    SettingsCategory.ACCOUNT -> {
                        SettingsGroup("YouTube Music") {
                            SettingsClickRow(
                                title = when {
                                    ytConnected && !ytAccountName.isNullOrBlank() -> ytAccountName
                                    ytConnected -> "YouTube Music connected"
                                    else -> "YouTube Music account"
                                },
                                subtitle = if (ytConnected) "Manage profile, switch account or sign out"
                                else "Optional — sign in for your personal Home feed",
                                enabled = true,
                                onClick = onOpenAccountScreen,
                            )
                            HorizontalDivider(color = palette.borderSubtle)
                            SettingsToggleRow(
                                title = "Sync play history",
                                subtitle = "Improves Home feed suggestions when signed in",
                                checked = host.syncHistoryToYouTube,
                                onCheckedChange = { host.syncHistoryToYouTube = it },
                            )
                        }
                        SettingsGroup("Region") {
                            SettingsClickRow(
                                title = "Content region",
                                subtitle = currentRegionLabel,
                                enabled = true,
                                onClick = { showRegionPicker = true },
                            )
                        }
                    }

                    SettingsCategory.PLAYBACK -> {
                        SettingsGroup("Audio sources") {
                            SettingsToggleRow(
                                title = "Prefer JioSaavn (320 kbps)",
                                subtitle = "Primary high-quality source with automatic fallback",
                                checked = host.preferJioSaavn,
                                onCheckedChange = { host.preferJioSaavn = it },
                            )
                            HorizontalDivider(color = palette.borderSubtle)
                            SettingsToggleRow(
                                title = "Prefer Opus fallback",
                                subtitle = "Use Opus (itag 251) instead of AAC (itag 140) on YouTube",
                                checked = host.preferHighQualityOpus,
                                onCheckedChange = { host.preferHighQualityOpus = it },
                            )
                        }
                        SettingsGroup("Playback behavior") {
                            SettingsToggleRow(
                                title = "Autoplay radio",
                                subtitle = "Queue similar tracks automatically when queue ends",
                                checked = host.autoplayRadio,
                                onCheckedChange = { host.autoplayRadio = it },
                            )
                            HorizontalDivider(color = palette.borderSubtle)
                            SettingsToggleRow(
                                title = "Resume last song on launch",
                                subtitle = "Keep your last track ready in the miniplayer",
                                checked = host.resumeLastSession,
                                onCheckedChange = { host.resumeLastSession = it },
                            )
                            HorizontalDivider(color = palette.borderSubtle)
                            SettingsToggleRow(
                                title = "Skip silence",
                                subtitle = "Trim quiet gaps during playback",
                                checked = host.skipSilence,
                                onCheckedChange = { host.skipSilence = it },
                            )
                        }
                        SettingsGroup("Controls & video") {
                            SettingsClickRow(
                                title = "Sleep timer",
                                subtitle = host.sleepTimerSummary(),
                                enabled = true,
                                onClick = { showSleepPicker = true },
                            )
                            HorizontalDivider(color = palette.borderSubtle)
                            SettingsClickRow(
                                title = "Music video quality",
                                subtitle = "Up to ${host.videoQualityMaxHeight}p",
                                enabled = true,
                                onClick = { showVideoQualityPicker = true },
                            )
                        }
                    }

                    SettingsCategory.LYRICS -> {
                        SettingsGroup("Synced lyrics") {
                            SettingsToggleRow(
                                title = "Auto-scroll synced lyrics",
                                subtitle = "Follow the active line while playing",
                                checked = host.autoScrollLyrics,
                                onCheckedChange = { host.autoScrollLyrics = it },
                            )
                            HorizontalDivider(color = palette.borderSubtle)
                            SettingsToggleRow(
                                title = "Tap line to seek",
                                subtitle = "Jump playback straight to any synced lyric",
                                checked = host.tapLyricsToSeek,
                                onCheckedChange = { host.tapLyricsToSeek = it },
                            )
                            HorizontalDivider(color = palette.borderSubtle)
                            SettingsToggleRow(
                                title = "YouTube Music lyrics fallback",
                                subtitle = "Show plain lyrics when no synced source matches",
                                checked = host.fallbackYouTubeLyrics,
                                onCheckedChange = { host.fallbackYouTubeLyrics = it },
                            )
                        }
                    }

                    SettingsCategory.INTERFACE -> {
                        SettingsGroup("Appearance") {
                            SettingsClickRow(
                                title = "Theme",
                                subtitle = currentTheme.label,
                                enabled = true,
                                onClick = { showThemePicker = true },
                            )
                            HorizontalDivider(color = palette.borderSubtle)
                            SettingsToggleRow(
                                title = "Ambient artwork glow",
                                subtitle = "Subtle tinted wash in the top-left corner of Home",
                                checked = host.showHomeGlow,
                                onCheckedChange = { host.showHomeGlow = it },
                            )
                        }
                        SettingsGroup("Player display") {
                            SettingsToggleRow(
                                title = "Show quality label",
                                subtitle = "Display source and bitrate under the player scrubber",
                                checked = host.showQualityLabel,
                                onCheckedChange = { host.showQualityLabel = it },
                            )
                            HorizontalDivider(color = palette.borderSubtle)
                            SettingsToggleRow(
                                title = "Show total duration",
                                subtitle = "Display track length instead of remaining time",
                                checked = host.showTotalDuration,
                                onCheckedChange = { host.showTotalDuration = it },
                            )
                            HorizontalDivider(color = palette.borderSubtle)
                            SettingsToggleRow(
                                title = "Keep screen on during video",
                                subtitle = "Prevent sleep while watching a music video fullscreen",
                                checked = host.keepScreenOnVideo,
                                onCheckedChange = { host.keepScreenOnVideo = it },
                            )
                            HorizontalDivider(color = palette.borderSubtle)
                            SettingsToggleRow(
                                title = "Miniplayer visualizer",
                                subtitle = "Live audio-reactive bars across the miniplayer background",
                                checked = host.showMiniPlayerVisualizer,
                                onCheckedChange = { host.showMiniPlayerVisualizer = it },
                                badge = "BETA",
                            )
                            if (host.showMiniPlayerVisualizer) {
                                HorizontalDivider(color = palette.borderSubtle)
                                SettingsClickRow(
                                    title = "Visualizer style",
                                    subtitle = currentVisualizerStyle.label,
                                    enabled = true,
                                    onClick = { showVisualizerStylePicker = true },
                                )
                            }
                        }
                        SettingsGroup("Touch") {
                            SettingsToggleRow(
                                title = "Haptic feedback",
                                subtitle = "Subtle vibration on controls and long-press",
                                checked = host.hapticsEnabled,
                                onCheckedChange = { host.hapticsEnabled = it },
                            )
                        }
                    }

                    SettingsCategory.DOWNLOADS -> {
                        SettingsGroup("Storage location") {
                            SettingsClickRow(
                                title = "Save downloads to",
                                subtitle = currentStorageMode.subtitle,
                                enabled = true,
                                onClick = { showStorageModePicker = true },
                            )
                        }
                        SettingsGroup("Smart downloads") {
                            SettingsToggleRow(
                                title = "Smart downloads",
                                subtitle = "Automatically keep liked and recent songs offline",
                                checked = host.autoDownloadEnabled,
                                onCheckedChange = { host.autoDownloadEnabled = it },
                            )
                            if (host.autoDownloadEnabled) {
                                HorizontalDivider(color = palette.borderSubtle)
                                SettingsToggleRow(
                                    title = "Auto-download liked songs",
                                    subtitle = "Include your liked library in smart downloads",
                                    checked = host.autoDownloadLiked,
                                    onCheckedChange = { host.autoDownloadLiked = it },
                                )
                                HorizontalDivider(color = palette.borderSubtle)
                                SettingsToggleRow(
                                    title = "Auto-download played songs",
                                    subtitle = "Include recently played songs in smart downloads",
                                    checked = host.autoDownloadPlayed,
                                    onCheckedChange = { host.autoDownloadPlayed = it },
                                )
                                HorizontalDivider(color = palette.borderSubtle)
                                SettingsToggleRow(
                                    title = "Download over Wi-Fi only",
                                    subtitle = "Defer automatic downloads until Wi-Fi connects",
                                    checked = host.autoDownloadWifiOnly,
                                    onCheckedChange = { host.autoDownloadWifiOnly = it },
                                )
                                HorizontalDivider(color = palette.borderSubtle)
                                SettingsToggleRow(
                                    title = "Only while charging",
                                    subtitle = "Run background sync only when plugged in",
                                    checked = host.autoDownloadChargingOnly,
                                    onCheckedChange = { host.autoDownloadChargingOnly = it },
                                )
                                HorizontalDivider(color = palette.borderSubtle)
                                SettingsClickRow(
                                    title = "Smart download limit",
                                    subtitle = if (host.autoDownloadMaxCount <= 0) "Unlimited" else "Up to ${host.autoDownloadMaxCount} auto-saved tracks",
                                    enabled = true,
                                    onClick = { showAutoDlLimitPicker = true },
                                )
                                HorizontalDivider(color = palette.borderSubtle)
                                SettingsClickRow(
                                    title = "Sync smart downloads now",
                                    subtitle = when {
                                        isSyncingSmart -> "Syncing…"
                                        pendingSmart > 0 -> "$pendingSmart waiting for Wi-Fi · Tap to sync now"
                                        else -> "Checks every 6 hours automatically"
                                    },
                                    enabled = !isSyncingSmart,
                                    onClick = { MusicDownloadManager.triggerSmartSyncNow(force = true) },
                                )
                            }
                        }
                    }

                    SettingsCategory.STORAGE -> {
                        SettingsGroup("Offline library") {
                            SettingsClickRow(
                                title = "Clear all downloads",
                                subtitle = if (dlCount == 0) "No downloaded songs" else "$dlCount songs · ${MusicDownloadManager.formatBytes(totalDlBytes)}",
                                enabled = dlCount > 0,
                                onClick = { MusicDownloadManager.clearAll() },
                            )
                        }
                        SettingsGroup("Cache") {
                            SettingsClickRow(
                                title = "Clear audio stream cache",
                                subtitle = if (streamCacheCount == 0) "Empty" else "$streamCacheCount cached streams",
                                enabled = streamCacheCount > 0,
                                onClick = {
                                    AudioStreamExtractor.clearCache()
                                    streamCacheCount = 0
                                },
                            )
                            HorizontalDivider(color = palette.borderSubtle)
                            SettingsClickRow(
                                title = "Clear lyrics cache",
                                subtitle = if (lyricsCacheCount == 0) "Empty" else "$lyricsCacheCount cached tracks",
                                enabled = lyricsCacheCount > 0,
                                onClick = {
                                    LyricsClient.clearCache()
                                    lyricsCacheCount = 0
                                },
                            )
                            HorizontalDivider(color = palette.borderSubtle)
                            SettingsClickRow(
                                title = "Clear image cache",
                                subtitle = imageCacheNote,
                                enabled = true,
                                onClick = {
                                    val loader = SingletonImageLoader.get(context.applicationContext)
                                    loader.memoryCache?.clear()
                                    runCatching { loader.diskCache?.clear() }
                                    imageCacheNote = "Cleared"
                                },
                            )
                        }
                        SettingsGroup("Session data") {
                            SettingsClickRow(
                                title = "Clear playback history",
                                subtitle = if (host.recentHistory.isEmpty()) "Empty" else "${host.recentHistory.size} played tracks",
                                enabled = host.recentHistory.isNotEmpty(),
                                onClick = { host.clearHistory() },
                            )
                            HorizontalDivider(color = palette.borderSubtle)
                            SettingsClickRow(
                                title = "Clear up next queue",
                                subtitle = if (host.queue.size <= 1) "No upcoming tracks" else "${host.queue.size - 1} upcoming tracks",
                                enabled = host.queue.size > 1,
                                onClick = { host.clearQueue() },
                            )
                        }
                    }

                    SettingsCategory.ABOUT -> {
                        SettingsGroup("Application") {
                            SettingsInfoRow(
                                title = "VISION Music",
                                value = "v${BuildConfig.VERSION_NAME}",
                            )
                            HorizontalDivider(color = palette.borderSubtle)
                            SettingsClickRow(
                                title = "Check for updates",
                                subtitle = updateStatus,
                                enabled = !checkingUpdate,
                                onClick = {
                                    checkingUpdate = true
                                    updateStatus = "Checking…"
                                    settingsScope.launch {
                                        when (val res = AppUpdater.checkForUpdate()) {
                                            is UpdateCheckResult.Available -> {
                                                updateStatus = "Update available: ${res.release.tagName}"
                                                onUpdateAvailable(res.release)
                                            }
                                            UpdateCheckResult.UpToDate -> {
                                                updateStatus = "You're up to date"
                                            }
                                            is UpdateCheckResult.Error -> {
                                                updateStatus = "Couldn't check (${res.message})"
                                            }
                                        }
                                        checkingUpdate = false
                                    }
                                },
                            )
                        }
                    }
                }

                Spacer(Modifier.height(20.dp))
            }
        }
    }

    if (showRegionPicker) {
        SettingsOptionSheet(
            title = "Content region",
            options = regions.map { (code, label) -> label to (host.contentRegion == code) },
            onSelect = { index ->
                val picked = regions[index].first
                if (picked != host.contentRegion) {
                    host.contentRegion = picked
                    onRegionChanged()
                }
                showRegionPicker = false
            },
            onDismiss = { showRegionPicker = false },
        )
    }

    if (showSleepPicker) {
        val timerOptions = listOf(
            "Off" to (!host.sleepTimerActive),
            "15 minutes" to false,
            "30 minutes" to false,
            "45 minutes" to false,
            "60 minutes" to false,
            "End of current track" to false,
        )
        SettingsOptionSheet(
            title = "Sleep timer",
            options = timerOptions,
            onSelect = { index ->
                when (index) {
                    0 -> host.cancelSleepTimer()
                    1 -> host.setSleepTimerMinutes(15)
                    2 -> host.setSleepTimerMinutes(30)
                    3 -> host.setSleepTimerMinutes(45)
                    4 -> host.setSleepTimerMinutes(60)
                    5 -> host.setSleepTimerEndOfTrack()
                }
                showSleepPicker = false
            },
            onDismiss = { showSleepPicker = false },
        )
    }

    if (showVideoQualityPicker) {
        SettingsOptionSheet(
            title = "Music video quality",
            options = videoQualities.map { h -> "${h}p" to (host.videoQualityMaxHeight == h) },
            onSelect = { index ->
                host.videoQualityMaxHeight = videoQualities[index]
                showVideoQualityPicker = false
            },
            onDismiss = { showVideoQualityPicker = false },
        )
    }

    if (showStorageModePicker) {
        SettingsOptionSheet(
            title = "Download storage location",
            options = DownloadStorageMode.entries.map { m -> m.label to (m.id == host.downloadStorageMode) },
            onSelect = { index ->
                host.downloadStorageMode = DownloadStorageMode.entries[index].id
                showStorageModePicker = false
            },
            onDismiss = { showStorageModePicker = false },
        )
    }

    if (showAutoDlLimitPicker) {
        SettingsOptionSheet(
            title = "Auto-download limit",
            options = autoDlLimits.map { lim ->
                (if (lim <= 0) "Unlimited" else "$lim tracks") to (host.autoDownloadMaxCount == lim)
            },
            onSelect = { index ->
                host.autoDownloadMaxCount = autoDlLimits[index]
                showAutoDlLimitPicker = false
            },
            onDismiss = { showAutoDlLimitPicker = false },
        )
    }

    if (showVisualizerStylePicker) {
        VisionGlassSheet(onDismissRequest = { showVisualizerStylePicker = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 18.dp),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "Visualizer style",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = palette.textPrimary,
                    )
                    Text(
                        text = "BETA",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.6.sp,
                        ),
                        color = palette.accent,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(palette.accent.copy(alpha = 0.14f))
                            .border(0.5.dp, palette.accent.copy(alpha = 0.32f), RoundedCornerShape(6.dp))
                            .padding(horizontal = 5.dp, vertical = 1.5.dp),
                    )
                }
                HorizontalDivider(color = palette.borderSubtle)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 460.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                MiniPlayerVisualizerStyle.entries.forEach { style ->
                    val selected = style.id == currentVisualizerStyle.id
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                host.miniPlayerVisualizerStyle = style.id
                                showVisualizerStylePicker = false
                            }
                            .padding(horizontal = 20.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .width(72.dp)
                                .height(30.dp)
                                .clip(RoundedCornerShape(50))
                                .background(
                                    if (palette.isLight) Color(0xFFECEEF3) else Color(0xFF1A1B22),
                                )
                                .border(
                                    width = if (selected) 1.dp else 0.6.dp,
                                    color = if (selected) palette.accent.copy(alpha = 0.72f) else palette.borderDefault,
                                    shape = RoundedCornerShape(50),
                                ),
                        ) {
                            MiniPlayerVisualizerPreview(
                                style = style,
                                accentColor = palette.accent,
                                isLight = palette.isLight,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(1.dp),
                        ) {
                            Text(
                                text = style.label,
                                style = MaterialTheme.typography.bodyLarge.copy(
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                ),
                                color = palette.textPrimary,
                            )
                            Text(
                                text = style.subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.textMuted,
                            )
                        }
                        if (selected) {
                            Icon(
                                imageVector = MusicIcons.Check,
                                contentDescription = "Selected",
                                tint = palette.accent,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
                }
            }
        }
    }

    if (showThemePicker) {
        VisionGlassSheet(onDismissRequest = { showThemePicker = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 18.dp),
            ) {
                Text(
                    text = "Theme",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = palette.textPrimary,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
                )
                HorizontalDivider(color = palette.borderSubtle)
                VisionThemePreset.entries.forEach { preset ->
                    val selected = preset.id == currentTheme.id
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                host.themePreset = preset.id
                                showThemePicker = false
                            }
                            .padding(horizontal = 20.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(20.dp)
                                .clip(CircleShape)
                                .background(preset.swatch)
                                .border(
                                    width = if (selected) 2.dp else 0.75.dp,
                                    color = if (selected) palette.textPrimary else palette.borderStrong,
                                    shape = CircleShape,
                                ),
                        )
                        Text(
                            text = preset.label,
                            style = MaterialTheme.typography.bodyLarge.copy(
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            ),
                            color = if (selected) palette.accent else palette.textPrimary,
                            modifier = Modifier.weight(1f),
                        )
                        if (selected) {
                            Icon(
                                imageVector = MusicIcons.Check,
                                contentDescription = "Selected",
                                tint = palette.accent,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsOptionSheet(
    title: String,
    options: List<Pair<String, Boolean>>,
    onSelect: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val palette = MaterialTheme.visionPalette
    VisionGlassSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 18.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = palette.textPrimary,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
            )
            HorizontalDivider(color = palette.borderSubtle)
            options.forEachIndexed { idx, (label, selected) ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSelect(idx) }
                        .padding(horizontal = 20.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.bodyLarge.copy(
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        ),
                        color = if (selected) palette.accent else palette.textPrimary,
                    )
                    if (selected) {
                        Icon(
                            imageVector = MusicIcons.Check,
                            contentDescription = "Selected",
                            tint = palette.accent,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsGroup(
    label: String,
    content: @Composable () -> Unit,
) {
    val palette = MaterialTheme.visionPalette
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = palette.textMuted,
            modifier = Modifier.padding(horizontal = 12.dp),
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(VisionRadius.xxl))
                .background(palette.surfaceCard)
                .border(0.5.dp, palette.borderSubtle, RoundedCornerShape(VisionRadius.xxl)),
        ) {
            content()
        }
    }
}

@Composable
private fun SettingsToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    badge: String? = null,
) {
    val palette = MaterialTheme.visionPalette
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                Text(title, style = MaterialTheme.typography.bodyLarge, color = palette.textPrimary)
                if (!badge.isNullOrBlank()) {
                    Text(
                        text = badge,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.6.sp,
                        ),
                        color = palette.accent,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(palette.accent.copy(alpha = 0.14f))
                            .border(0.5.dp, palette.accent.copy(alpha = 0.32f), RoundedCornerShape(6.dp))
                            .padding(horizontal = 5.dp, vertical = 1.5.dp),
                    )
                }
            }
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = palette.textMuted)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = palette.onAccent,
                checkedTrackColor = palette.accent,
                uncheckedThumbColor = palette.textSecondary,
                uncheckedTrackColor = palette.surfaceElevated,
                uncheckedBorderColor = Color.Transparent,
            ),
        )
    }
}

@Composable
private fun SettingsInfoRow(
    title: String,
    value: String,
) {
    val palette = MaterialTheme.visionPalette
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 15.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(title, style = MaterialTheme.typography.bodyLarge, color = palette.textPrimary)
        Text(value, style = MaterialTheme.typography.bodySmall, color = palette.textMuted)
    }
}

@Composable
private fun SettingsCategoryRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
) {
    val palette = MaterialTheme.visionPalette
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(RoundedCornerShape(VisionRadius.lg))
                .background(palette.surfaceElevated)
                .border(0.5.dp, palette.borderSubtle, RoundedCornerShape(VisionRadius.lg)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = palette.textPrimary,
                modifier = Modifier.size(19.dp),
            )
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                color = palette.textPrimary,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = palette.textMuted,
                maxLines = 1,
            )
        }
        Icon(
            imageVector = MusicIcons.ChevronRight,
            contentDescription = null,
            tint = palette.textSecondary,
            modifier = Modifier.size(18.dp),
        )
    }
}

@Composable
private fun SettingsClickRow(
    title: String,
    subtitle: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val palette = MaterialTheme.visionPalette
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = if (enabled) palette.textPrimary else palette.textMuted,
            )
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = palette.textMuted)
        }
        Icon(
            imageVector = MusicIcons.ChevronRight,
            contentDescription = null,
            tint = if (enabled) palette.textSecondary else palette.textMuted.copy(alpha = 0.4f),
            modifier = Modifier.size(18.dp),
        )
    }
}
