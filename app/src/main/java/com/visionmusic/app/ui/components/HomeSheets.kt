package com.visionmusic.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.visionmusic.app.data.BrowsePageDetail
import com.visionmusic.app.data.MusicShelfItem
import com.visionmusic.app.data.ShelfItemKind
import com.visionmusic.app.data.SongItem
import com.visionmusic.app.ui.screens.LocalPlaylist
import com.visionmusic.app.ui.theme.RobotoCondensed
import com.visionmusic.app.ui.theme.VisionRadius
import com.visionmusic.app.ui.theme.visionPalette

/**
 * Context-aware frosted-glass menu sheet for long-press or overflow `⋮` on any track or card.
 * Dynamically adapts its actions depending on whether the song is currently playing,
 * already in queue, or opened inside a local playlist.
 */
@Composable
fun MusicContextMenuSheet(
    item: MusicShelfItem,
    isLiked: Boolean = false,
    isCurrentTrack: Boolean = false,
    isPinnedToSpeedDial: Boolean = false,
    isInQueue: Boolean = false,
    isDownloaded: Boolean = false,
    isDownloading: Boolean = false,
    playlists: List<LocalPlaylist> = emptyList(),
    onDismiss: () -> Unit,
    onPlayNow: () -> Unit,
    onPlayNext: () -> Unit,
    onAddToQueue: () -> Unit,
    onStartRadio: () -> Unit,
    onToggleLike: () -> Unit = {},
    onTogglePinSpeedDial: (() -> Unit)? = null,
    onDownloadAction: (() -> Unit)? = null,
    onAddToPlaylist: (playlistId: String) -> Unit = {},
    onCreatePlaylistAndAdd: (playlistName: String) -> Unit = {},
    onRemoveFromPlaylist: (() -> Unit)? = null,
    onRemoveFromQueue: (() -> Unit)? = null,
    onViewQueue: (() -> Unit)? = null,
    onPlaybackOptions: (() -> Unit)? = null,
    playbackOptionsSummary: String? = null,
    onGoToArtist: (() -> Unit)? = null,
    onShare: () -> Unit = {},
    onShuffleAll: (() -> Unit)? = null,
    onOpenDetail: (() -> Unit)? = null,
    visible: Boolean = true,
) {
    val palette = MaterialTheme.visionPalette
    var showPlaylistPicker by remember(item.id) { mutableStateOf(false) }
    var newPlaylistName by remember(item.id) { mutableStateOf("") }

    VisionInWindowSheet(visible = visible, onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 20.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(if (item.isVideo) 72.dp else 52.dp, if (item.isVideo) 44.dp else 52.dp)
                        .clip(RoundedCornerShape(VisionRadius.md))
                        .background(palette.surfaceCard)
                        .border(0.5.dp, palette.borderSubtle, RoundedCornerShape(VisionRadius.md)),
                ) {
                    AsyncImage(
                        model = item.artworkUrl,
                        contentDescription = item.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = item.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = palette.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (item.subtitle.isNotBlank()) {
                        Text(
                            text = item.subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.textMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (item.kind == ShelfItemKind.SONG) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(palette.surfaceCard)
                            .clickable { onToggleLike() },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = MusicIcons.Heart,
                            contentDescription = if (isLiked) "Unlike" else "Like",
                            tint = if (isLiked) palette.danger else palette.textPrimary,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
            HorizontalDivider(color = palette.borderSubtle, modifier = Modifier.padding(vertical = 8.dp))

            if (showPlaylistPicker) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .background(palette.surfaceCard)
                            .clickable { showPlaylistPicker = false },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(MusicIcons.Back, contentDescription = "Back", tint = palette.textPrimary, modifier = Modifier.size(16.dp))
                    }
                    Text("Add to playlist", style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
                }

                // Inline create new playlist & add
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = newPlaylistName,
                        onValueChange = { newPlaylistName = it },
                        placeholder = { Text("New playlist name", color = palette.textMuted, fontSize = 14.sp) },
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = palette.textPrimary,
                            unfocusedTextColor = palette.textPrimary,
                            focusedBorderColor = palette.accent,
                            unfocusedBorderColor = palette.borderDefault,
                        ),
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        onClick = {
                            val name = newPlaylistName.trim()
                            if (name.isNotEmpty()) {
                                onCreatePlaylistAndAdd(name)
                                onDismiss()
                            }
                        },
                    ) {
                        Text("Add", color = palette.accent)
                    }
                }

                if (playlists.isEmpty()) {
                    Text(
                        text = "No playlists yet — create one above.",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.textMuted,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp),
                    )
                } else {
                    playlists.forEach { pl ->
                        val alreadyIn = pl.tracks.any { it.id == item.id }
                        MenuActionRow(
                            icon = if (alreadyIn) MusicIcons.Check else MusicIcons.Queue,
                            label = if (alreadyIn) "${pl.name} (added)" else "${pl.name} · ${pl.tracks.size}",
                            tint = if (alreadyIn) palette.textMuted else palette.textPrimary,
                        ) {
                            if (!alreadyIn) onAddToPlaylist(pl.id)
                            onDismiss()
                        }
                    }
                }
            } else if (item.kind == ShelfItemKind.SONG) {
                if (isCurrentTrack) {
                    if (onViewQueue != null) {
                        MenuActionRow(MusicIcons.Queue, "View up next queue") {
                            onDismiss()
                            onViewQueue()
                        }
                    }
                    MenuActionRow(MusicIcons.Radio, "Start fresh radio") {
                        onStartRadio()
                        onDismiss()
                    }
                    if (onPlaybackOptions != null) {
                        val label = if (!playbackOptionsSummary.isNullOrBlank()) {
                            "Playback options · $playbackOptionsSummary"
                        } else {
                            "Playback options"
                        }
                        MenuActionRow(MusicIcons.Settings, label) {
                            onDismiss()
                            onPlaybackOptions()
                        }
                    }
                } else {
                    MenuActionRow(MusicIcons.Play, "Play now") {
                        onPlayNow()
                        onDismiss()
                    }
                    MenuActionRow(MusicIcons.Next, "Play next") {
                        onPlayNext()
                        onDismiss()
                    }
                    if (isInQueue && onRemoveFromQueue != null) {
                        MenuActionRow(MusicIcons.Close, "Remove from queue", tint = palette.danger) {
                            onRemoveFromQueue()
                            onDismiss()
                        }
                    } else if (isInQueue) {
                        MenuActionRow(MusicIcons.Check, "Already in queue", tint = palette.textMuted) {
                            onDismiss()
                        }
                    } else {
                        MenuActionRow(MusicIcons.AddToPlaylist, "Add to queue") {
                            onAddToQueue()
                            onDismiss()
                        }
                    }
                    MenuActionRow(MusicIcons.Radio, "Start radio") {
                        onStartRadio()
                        onDismiss()
                    }
                }
                HorizontalDivider(color = palette.borderSubtle, modifier = Modifier.padding(vertical = 6.dp))
                MenuActionRow(
                    icon = MusicIcons.Heart,
                    label = if (isLiked) "Remove from liked songs" else "Save to liked songs",
                    tint = if (isLiked) palette.danger else palette.textPrimary,
                ) {
                    onToggleLike()
                    onDismiss()
                }
                if (onTogglePinSpeedDial != null) {
                    MenuActionRow(
                        icon = if (isPinnedToSpeedDial) MusicIcons.PinOff else MusicIcons.Pin,
                        label = if (isPinnedToSpeedDial) "Unpin from Speed dial" else "Pin to Speed dial",
                        tint = if (isPinnedToSpeedDial) palette.accent else palette.textPrimary,
                    ) {
                        onTogglePinSpeedDial()
                        onDismiss()
                    }
                }
                if (onDownloadAction != null) {
                    val dlLabel = when {
                        isDownloading -> "Cancel download"
                        isDownloaded -> "Remove download"
                        else -> "Download offline"
                    }
                    val dlTint = when {
                        isDownloading -> palette.danger
                        isDownloaded -> palette.accent
                        else -> palette.textPrimary
                    }
                    MenuActionRow(
                        icon = if (isDownloaded) MusicIcons.Check else MusicIcons.Download,
                        label = dlLabel,
                        tint = dlTint,
                    ) {
                        onDownloadAction()
                        onDismiss()
                    }
                }
                MenuActionRow(MusicIcons.Plus, "Add to playlist") {
                    showPlaylistPicker = true
                }
                if (onRemoveFromPlaylist != null) {
                    MenuActionRow(MusicIcons.Close, "Remove from this playlist", tint = palette.danger) {
                        onRemoveFromPlaylist()
                        onDismiss()
                    }
                }
                if (onGoToArtist != null) {
                    MenuActionRow(MusicIcons.User, "Go to artist") {
                        onDismiss()
                        onGoToArtist()
                    }
                }
                MenuActionRow(MusicIcons.Share, "Share link") {
                    onShare()
                    onDismiss()
                }
            } else {
                if (onOpenDetail != null) {
                    MenuActionRow(MusicIcons.Disc, "Open ${item.kind.name.lowercase()}") {
                        onDismiss()
                        onOpenDetail()
                    }
                }
                MenuActionRow(MusicIcons.Play, "Play all") {
                    onPlayNow()
                    onDismiss()
                }
                if (onShuffleAll != null) {
                    MenuActionRow(MusicIcons.Shuffle, "Shuffle play") {
                        onShuffleAll()
                        onDismiss()
                    }
                }
                HorizontalDivider(color = palette.borderSubtle, modifier = Modifier.padding(vertical = 6.dp))
                MenuActionRow(MusicIcons.Share, "Share link") {
                    onShare()
                    onDismiss()
                }
            }
        }
    }
}

@Composable
private fun MenuActionRow(
    icon: ImageVector,
    label: String,
    tint: Color = MaterialTheme.visionPalette.textPrimary,
    onClick: () -> Unit,
) {
    val palette = MaterialTheme.visionPalette
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = tint,
            modifier = Modifier.size(20.dp),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            color = palette.textPrimary,
        )
    }
}

/** Detail bottom sheet showing real fetched Album, Playlist, or Artist tracklists. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BrowseDetailSheet(
    title: String,
    subtitle: String,
    artworkUrl: String,
    detail: BrowsePageDetail?,
    isLoading: Boolean,
    currentSong: SongItem?,
    isPlaying: Boolean,
    onDismiss: () -> Unit,
    onPlayTrack: (SongItem, List<SongItem>) -> Unit,
    onShuffleAll: (List<SongItem>) -> Unit,
    onRetry: () -> Unit,
) {
    val palette = MaterialTheme.visionPalette
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val tracks = detail?.tracks.orEmpty()
    val shownTitle = detail?.title?.takeIf { it.isNotBlank() } ?: title
    val shownSubtitle = detail?.subtitle?.takeIf { it.isNotBlank() } ?: subtitle
    val shownArt = detail?.artworkUrl?.takeIf { it.isNotBlank() } ?: artworkUrl

    VisionGlassSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 260.dp, max = 640.dp)
                .padding(bottom = 16.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(76.dp)
                        .clip(RoundedCornerShape(VisionRadius.card))
                        .background(palette.surfaceCard)
                        .border(0.75.dp, palette.borderSubtle, RoundedCornerShape(VisionRadius.card)),
                ) {
                    AsyncImage(
                        model = shownArt,
                        contentDescription = shownTitle,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = shownTitle,
                        style = MaterialTheme.typography.headlineLarge.copy(
                            fontFamily = RobotoCondensed,
                            fontSize = 23.sp,
                            fontWeight = FontWeight.Bold,
                        ),
                        color = palette.textPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (shownSubtitle.isNotBlank()) {
                        Text(
                            text = shownSubtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.textMuted,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            if (tracks.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .height(42.dp)
                            .clip(CircleShape)
                            .background(palette.accent)
                            .clickable {
                                onPlayTrack(tracks.first(), tracks)
                                onDismiss()
                            },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        Icon(MusicIcons.Play, contentDescription = null, tint = palette.onAccent, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Play", style = MaterialTheme.typography.labelLarge, color = palette.onAccent)
                    }
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .height(42.dp)
                            .clip(CircleShape)
                            .background(palette.surfaceCard)
                            .border(0.75.dp, palette.borderDefault, CircleShape)
                            .clickable {
                                onShuffleAll(tracks)
                                onDismiss()
                            },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        Icon(MusicIcons.Shuffle, contentDescription = null, tint = palette.textPrimary, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Shuffle", style = MaterialTheme.typography.labelLarge, color = palette.textPrimary)
                    }
                }
            }

            HorizontalDivider(color = palette.borderSubtle, modifier = Modifier.padding(bottom = 4.dp))

            when {
                isLoading -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(180.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator(color = palette.accent, strokeWidth = 2.dp, modifier = Modifier.size(28.dp))
                    }
                }

                tracks.isEmpty() -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 44.dp, horizontal = 24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text("Couldn't load tracks", style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(palette.surfaceElevated)
                                .clickable(onClick = onRetry)
                                .padding(horizontal = 20.dp, vertical = 8.dp),
                        ) {
                            Text("Retry", style = MaterialTheme.typography.labelLarge, color = palette.textPrimary)
                        }
                    }
                }

                else -> {
                    LazyColumn(
                        contentPadding = PaddingValues(vertical = 4.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        itemsIndexed(tracks, key = { idx, t -> "${t.id}_$idx" }) { idx, track ->
                            val isCurrent = currentSong?.id == track.id
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(if (isCurrent) palette.overlaySelected else Color.Transparent)
                                    .clickable {
                                        onPlayTrack(track, tracks)
                                        onDismiss()
                                    }
                                    .padding(horizontal = 20.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Text(
                                    text = "${idx + 1}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (isCurrent) palette.accent else palette.textMuted,
                                    modifier = Modifier.width(22.dp),
                                )
                                Box(
                                    modifier = Modifier
                                        .size(44.dp)
                                        .clip(RoundedCornerShape(VisionRadius.sm))
                                        .background(palette.surfaceCard),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    AsyncImage(
                                        model = track.artworkUrl.ifBlank { shownArt },
                                        contentDescription = track.title,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                    if (isCurrent) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .background(Color.Black.copy(alpha = 0.52f)),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            AnimatedPlayingBars(isPlaying = isPlaying)
                                        }
                                    }
                                }
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = track.title,
                                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                        color = if (isCurrent) palette.accent else palette.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    if (track.artist.isNotBlank()) {
                                        Text(
                                            text = track.artist,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = palette.textMuted,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
