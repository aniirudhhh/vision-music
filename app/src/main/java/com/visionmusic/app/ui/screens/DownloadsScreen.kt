package com.visionmusic.app.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.visionmusic.app.data.ActiveTrackDownload
import com.visionmusic.app.data.DownloadStorageMode
import com.visionmusic.app.data.DownloadedTrack
import com.visionmusic.app.data.MusicDownloadManager
import com.visionmusic.app.data.SongItem
import com.visionmusic.app.ui.components.AnimatedPlayingBars
import com.visionmusic.app.ui.components.MusicIcons
import com.visionmusic.app.ui.theme.RobotoCondensed
import com.visionmusic.app.ui.theme.VisionRadius
import com.visionmusic.app.ui.theme.visionPalette

/**
 * Full Downloads manager screen: active queue with progress/cancel/retry, completed offline
 * songs (showing In-app vs Music storage badge), total size, Play all, Shuffle, and Settings link.
 */
@Composable
fun DownloadsScreen(
    completed: List<DownloadedTrack>,
    active: List<ActiveTrackDownload>,
    storageMode: DownloadStorageMode,
    currentSong: SongItem?,
    isPlaying: Boolean,
    bottomPadding: Dp,
    onBack: () -> Unit,
    onOpenSettings: () -> Unit,
    onPlaySong: (SongItem, List<SongItem>) -> Unit,
    onShuffleAll: (List<SongItem>) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = MaterialTheme.visionPalette
    val allSongs = completed.map { it.song }
    val totalBytes = completed.sumOf { it.sizeBytes }
    val pendingSmart by MusicDownloadManager.pendingCount.collectAsState()
    val isSyncingSmart by MusicDownloadManager.isSyncingSmart.collectAsState()

    LaunchedEffect(Unit) {
        MusicDownloadManager.pruneMissing()
    }
    BackHandler(onBack = onBack)

    LazyColumn(
        contentPadding = PaddingValues(bottom = bottomPadding),
        modifier = modifier
            .fillMaxSize()
            .background(palette.background),
    ) {
        item(key = "dl_hero") {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            listOf(Color(0xFF065F46), Color(0xFF06281E), palette.background),
                        ),
                    )
                    .statusBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(Color.Black.copy(alpha = 0.35f))
                                .border(0.75.dp, Color.White.copy(alpha = 0.16f), CircleShape)
                                .clickable(onClick = onBack),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(MusicIcons.Back, contentDescription = "Back", tint = Color.White, modifier = Modifier.size(20.dp))
                        }
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(Color.Black.copy(alpha = 0.35f))
                                .border(0.75.dp, Color.White.copy(alpha = 0.16f), CircleShape)
                                .clickable(onClick = onOpenSettings),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(MusicIcons.Settings, contentDescription = "Download settings", tint = Color.White, modifier = Modifier.size(18.dp))
                        }
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "Downloads",
                            style = MaterialTheme.typography.displayLarge.copy(
                                fontFamily = RobotoCondensed,
                                fontSize = 34.sp,
                                fontWeight = FontWeight.Bold,
                            ),
                            color = Color.White,
                        )
                        val meta = buildList {
                            add("${completed.size} offline")
                            if (totalBytes > 0L) add(MusicDownloadManager.formatBytes(totalBytes))
                            if (pendingSmart > 0) add("$pendingSmart waiting for Wi-Fi")
                            add(if (storageMode == DownloadStorageMode.GALLERY) "Music/VISION Music" else "In-app")
                        }.joinToString(" · ")
                        Text(text = meta, style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.72f))
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (allSongs.isNotEmpty()) {
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(Color.White)
                                    .clickable { onPlaySong(allSongs.first(), allSongs) }
                                    .padding(horizontal = 22.dp, vertical = 10.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text("Play all", style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold), color = Color.Black)
                            }
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(Color.White.copy(alpha = 0.14f))
                                    .border(0.75.dp, Color.White.copy(alpha = 0.22f), CircleShape)
                                    .clickable { onShuffleAll(allSongs.shuffled()) }
                                    .padding(horizontal = 20.dp, vertical = 10.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text("Shuffle", style = MaterialTheme.typography.labelLarge, color = Color.White)
                            }
                        }
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.14f))
                                .border(0.75.dp, Color.White.copy(alpha = 0.22f), CircleShape)
                                .clickable(enabled = !isSyncingSmart) {
                                    MusicDownloadManager.triggerSmartSyncNow(force = true)
                                }
                                .padding(horizontal = 18.dp, vertical = 10.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                if (isSyncingSmart) "Syncing…" else "Sync now",
                                style = MaterialTheme.typography.labelLarge,
                                color = Color.White,
                            )
                        }
                    }
                }
            }
        }

        if (active.isNotEmpty()) {
            item(key = "dl_active_header") {
                Text(
                    text = "Downloading",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = palette.textPrimary,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 8.dp),
                )
            }
            items(active, key = { "active_${it.song.id}" }) { dl ->
                ActiveDownloadRow(dl)
            }
        }

        if (completed.isEmpty() && active.isEmpty()) {
            item(key = "dl_empty") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 28.dp, vertical = 64.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(MusicIcons.Download, contentDescription = null, tint = palette.textMuted, modifier = Modifier.size(38.dp))
                    Text("No downloads yet", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold), color = palette.textPrimary)
                    Text(
                        "Tap ⋮ on any song to download it offline, or turn on automatic downloads in Settings.",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.textMuted,
                    )
                }
            }
        } else if (completed.isNotEmpty()) {
            item(key = "dl_done_header") {
                Text(
                    text = "Saved songs",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = palette.textPrimary,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 6.dp),
                )
            }
            items(completed, key = { "done_${it.song.id}" }) { entry ->
                val isCurrent = currentSong?.id == entry.song.id
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(if (isCurrent) palette.overlaySelected else Color.Transparent)
                        .clickable { onPlaySong(entry.song, allSongs) }
                        .padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(RoundedCornerShape(VisionRadius.sm))
                            .background(palette.surfaceCard),
                        contentAlignment = Alignment.Center,
                    ) {
                        AsyncImage(
                            model = entry.song.artworkUrl,
                            contentDescription = entry.song.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                        if (isCurrent) {
                            Box(
                                modifier = Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.52f)),
                                contentAlignment = Alignment.Center,
                            ) {
                                AnimatedPlayingBars(isPlaying = isPlaying)
                            }
                        }
                    }
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = entry.song.title,
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = if (isCurrent) palette.accent else palette.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val info = buildList {
                            if (entry.song.artist.isNotBlank()) add(entry.song.artist)
                            add(if (entry.isPublic) "Music" else "In-app")
                            if (entry.isAutoDownloaded) add("Auto")
                            if (entry.sizeBytes > 0L) add(MusicDownloadManager.formatBytes(entry.sizeBytes))
                        }.joinToString(" · ")
                        Text(text = info, style = MaterialTheme.typography.bodySmall, color = palette.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .clickable { MusicDownloadManager.delete(entry.song.id) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(MusicIcons.Close, contentDescription = "Delete download", tint = palette.textMuted, modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun ActiveDownloadRow(dl: ActiveTrackDownload) {
    val palette = MaterialTheme.visionPalette
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            AsyncImage(
                model = dl.song.artworkUrl,
                contentDescription = dl.song.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(VisionRadius.sm))
                    .background(palette.surfaceCard),
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = dl.song.title,
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = palette.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = dl.error ?: dl.statusText,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (dl.error != null) palette.danger else palette.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (dl.error != null) {
                Text(
                    text = "Retry",
                    style = MaterialTheme.typography.labelLarge,
                    color = palette.accent,
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable { MusicDownloadManager.retry(dl.song.id) }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                )
            }
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .clickable {
                        if (dl.error != null) MusicDownloadManager.dismissFailed(dl.song.id)
                        else MusicDownloadManager.cancel(dl.song.id)
                    },
                contentAlignment = Alignment.Center,
            ) {
                Icon(MusicIcons.Close, contentDescription = "Cancel", tint = palette.textMuted, modifier = Modifier.size(16.dp))
            }
        }
        if (dl.error == null) {
            LinearProgressIndicator(
                progress = { dl.progress.coerceIn(0f, 1f) },
                color = palette.accent,
                trackColor = palette.borderSubtle,
                modifier = Modifier.fillMaxWidth().height(3.dp).clip(CircleShape),
            )
        } else {
            Spacer(Modifier.height(1.dp))
        }
    }
}
