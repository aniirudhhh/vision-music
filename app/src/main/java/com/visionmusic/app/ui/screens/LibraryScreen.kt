package com.visionmusic.app.ui.screens

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.visionmusic.app.data.MusicShelfItem
import com.visionmusic.app.data.SongItem
import com.visionmusic.app.ui.components.AnimatedPlayingBars
import com.visionmusic.app.ui.components.MusicIcons
import com.visionmusic.app.ui.theme.RobotoCondensed
import com.visionmusic.app.ui.theme.VisionRadius
import com.visionmusic.app.ui.theme.visionPalette

data class LocalPlaylist(
    val id: String,
    val name: String,
    val tracks: List<SongItem> = emptyList(),
)

/**
 * Clean, focused Library screen without redundant filter pills:
 * - Divider-separated collection rows opening dedicated cinematic full screens
 *   (`Liked songs`, `Recently played`, `Downloads`)
 * - Horizontal `Playlists` shelf with `+ New playlist` leading card
 * - Compact recent tracks preview underneath
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LibraryScreen(
    likedSongs: List<SongItem>,
    recentHistory: List<SongItem>,
    playlists: List<LocalPlaylist>,
    currentSong: SongItem?,
    isPlaying: Boolean,
    bottomPadding: Dp,
    onPlaySong: (SongItem, List<SongItem>) -> Unit,
    onOpenLiked: () -> Unit,
    onOpenHistory: () -> Unit,
    onOpenDownloads: () -> Unit,
    onOpenPlaylist: (LocalPlaylist) -> Unit,
    onCreatePlaylist: (String) -> Unit,
    onEditPlaylist: ((LocalPlaylist) -> Unit)? = null,
    onDeletePlaylist: ((LocalPlaylist) -> Unit)? = null,
    onOpenProfile: () -> Unit,
    ytSavedPlaylists: List<MusicShelfItem> = emptyList(),
    onOpenRemotePlaylist: ((MusicShelfItem) -> Unit)? = null,
    likedCountOverride: Int? = null,
    downloadedCount: Int = 0,
    activeDownloadCount: Int = 0,
    accountAvatarUrl: String? = null,
    modifier: Modifier = Modifier,
) {
    val palette = MaterialTheme.visionPalette
    var showCreateDialog by remember { mutableStateOf(false) }
    var newPlaylistName by remember { mutableStateOf("") }
    var menuPlaylist by remember { mutableStateOf<LocalPlaylist?>(null) }

    LazyColumn(
        contentPadding = PaddingValues(bottom = bottomPadding),
        modifier = modifier
            .fillMaxSize()
            .background(palette.background)
            .statusBarsPadding(),
    ) {
        // Header row: Library title + New Playlist + Profile
        item(key = "lib_header") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "Library",
                    style = MaterialTheme.typography.displayLarge.copy(
                        fontFamily = RobotoCondensed,
                        fontSize = 34.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                    color = palette.textPrimary,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(palette.surfaceCard)
                            .border(0.75.dp, palette.borderDefault, CircleShape)
                            .clickable { showCreateDialog = true },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = MusicIcons.AddToPlaylist,
                            contentDescription = "New playlist",
                            tint = palette.textPrimary,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(palette.surfaceCard)
                            .border(0.75.dp, palette.borderDefault, CircleShape)
                            .clickable(onClick = onOpenProfile),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (!accountAvatarUrl.isNullOrBlank()) {
                            AsyncImage(
                                model = accountAvatarUrl,
                                contentDescription = "Profile",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                        } else {
                            Icon(
                                imageVector = MusicIcons.User,
                                contentDescription = "Profile",
                                tint = palette.textPrimary,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }
        }

        // Dedicated full-screen collection rows
        item(key = "lib_links") {
            Column(modifier = Modifier.fillMaxWidth().padding(bottom = 22.dp)) {
                val shownLikedCount = likedCountOverride ?: likedSongs.size
                LibraryLinkRow(
                    icon = MusicIcons.Heart,
                    title = "Liked songs",
                    countText = if (shownLikedCount <= 0) "None yet" else "$shownLikedCount songs",
                    onClick = onOpenLiked,
                )
                HorizontalDivider(
                    color = palette.borderSubtle,
                    modifier = Modifier.padding(start = 68.dp, end = 16.dp),
                )
                LibraryLinkRow(
                    icon = MusicIcons.Radio,
                    title = "Recently played",
                    countText = if (recentHistory.isEmpty()) "None yet" else "${recentHistory.size} tracks",
                    onClick = onOpenHistory,
                )
                HorizontalDivider(
                    color = palette.borderSubtle,
                    modifier = Modifier.padding(start = 68.dp, end = 16.dp),
                )
                LibraryLinkRow(
                    icon = MusicIcons.Download,
                    title = "Downloads",
                    countText = when {
                        activeDownloadCount > 0 -> "$activeDownloadCount downloading…"
                        downloadedCount <= 0 -> "0 offline"
                        else -> "$downloadedCount offline"
                    },
                    onClick = onOpenDownloads,
                )
            }
        }

        // Playlists shelf with BitChord-style "+ New playlist" leading card
        item(key = "lib_playlists") {
            Column(modifier = Modifier.padding(bottom = 26.dp)) {
                Text(
                    text = "Playlists",
                    style = MaterialTheme.typography.headlineLarge.copy(
                        fontFamily = RobotoCondensed,
                        fontSize = 23.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                    color = palette.textPrimary,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                )
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    item(key = "new_playlist_card") {
                        Column(
                            modifier = Modifier
                                .width(142.dp)
                                .clickable { showCreateDialog = true },
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(142.dp)
                                    .clip(RoundedCornerShape(VisionRadius.card))
                                    .background(palette.surfaceCard)
                                    .border(0.75.dp, palette.borderDefault, RoundedCornerShape(VisionRadius.card)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = MusicIcons.AddToPlaylist,
                                    contentDescription = "New playlist",
                                    tint = palette.textPrimary,
                                    modifier = Modifier.size(34.dp),
                                )
                            }
                            Text(
                                text = "New playlist",
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = palette.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "Local collection",
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.textMuted,
                                maxLines = 1,
                            )
                        }
                    }

                    items(playlists, key = { it.id }) { pl ->
                        Column(
                            modifier = Modifier
                                .width(142.dp)
                                .combinedClickable(
                                    onClick = { onOpenPlaylist(pl) },
                                    onLongClick = {
                                        if (onEditPlaylist != null || onDeletePlaylist != null) {
                                            menuPlaylist = pl
                                        }
                                    },
                                ),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(142.dp)
                                    .clip(RoundedCornerShape(VisionRadius.card))
                                    .background(palette.surfaceCard)
                                    .border(0.75.dp, palette.borderSubtle, RoundedCornerShape(VisionRadius.card)),
                                contentAlignment = Alignment.Center,
                            ) {
                                val cover = pl.tracks.firstOrNull()?.artworkUrl.orEmpty()
                                if (cover.isNotBlank()) {
                                    AsyncImage(
                                        model = cover,
                                        contentDescription = pl.name,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                } else {
                                    Icon(
                                        imageVector = MusicIcons.Queue,
                                        contentDescription = null,
                                        tint = palette.textMuted,
                                        modifier = Modifier.size(34.dp),
                                    )
                                }
                            }
                            Text(
                                text = pl.name,
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = palette.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "${pl.tracks.size} songs",
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.textMuted,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }

        // Saved YouTube Music playlists shelf (when signed in)
        if (ytSavedPlaylists.isNotEmpty() && onOpenRemotePlaylist != null) {
            item(key = "lib_yt_playlists") {
                Column(modifier = Modifier.padding(bottom = 26.dp)) {
                    Text(
                        text = "Saved on YouTube Music",
                        style = MaterialTheme.typography.headlineLarge.copy(
                            fontFamily = RobotoCondensed,
                            fontSize = 23.sp,
                            fontWeight = FontWeight.Bold,
                        ),
                        color = palette.textPrimary,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    )
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        items(ytSavedPlaylists, key = { "ytpl_${it.browseId ?: it.id}" }) { item ->
                            Column(
                                modifier = Modifier
                                    .width(142.dp)
                                    .clickable { onOpenRemotePlaylist(item) },
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(142.dp)
                                        .clip(RoundedCornerShape(VisionRadius.card))
                                        .background(palette.surfaceCard)
                                        .border(0.75.dp, palette.borderSubtle, RoundedCornerShape(VisionRadius.card)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (item.artworkUrl.isNotBlank()) {
                                        AsyncImage(
                                            model = item.artworkUrl,
                                            contentDescription = item.title,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize(),
                                        )
                                    } else {
                                        Icon(
                                            imageVector = MusicIcons.Queue,
                                            contentDescription = null,
                                            tint = palette.textMuted,
                                            modifier = Modifier.size(34.dp),
                                        )
                                    }
                                }
                                Text(
                                    text = item.title,
                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = palette.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = item.subtitle.ifBlank { "YouTube Music" },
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

        // Quick jump to recent tracks right on Library (full list lives in Recently played screen)
        if (recentHistory.isNotEmpty()) {
            item(key = "lib_history_header") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onOpenHistory)
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "Recently played",
                        style = MaterialTheme.typography.headlineLarge.copy(
                            fontFamily = RobotoCondensed,
                            fontSize = 23.sp,
                            fontWeight = FontWeight.Bold,
                        ),
                        color = palette.textPrimary,
                    )
                    Icon(
                        imageVector = MusicIcons.ChevronRight,
                        contentDescription = "See all recently played",
                        tint = palette.textMuted,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
            items(recentHistory.take(6), key = { "hist_${it.id}" }) { song ->
                LibrarySongRow(
                    song = song,
                    isCurrent = currentSong?.id == song.id,
                    isPlaying = isPlaying,
                    onClick = { onPlaySong(song, recentHistory) },
                )
            }
        }
    }

    if (showCreateDialog) {
        AlertDialog(
            onDismissRequest = {
                showCreateDialog = false
                newPlaylistName = ""
            },
            containerColor = palette.surfaceElevated,
            title = { Text("New playlist", color = palette.textPrimary) },
            text = {
                OutlinedTextField(
                    value = newPlaylistName,
                    onValueChange = { newPlaylistName = it },
                    placeholder = { Text("Playlist name", color = palette.textMuted) },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = palette.textPrimary,
                        unfocusedTextColor = palette.textPrimary,
                        focusedBorderColor = palette.accent,
                        unfocusedBorderColor = palette.borderDefault,
                    ),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val trimmed = newPlaylistName.trim()
                        if (trimmed.isNotEmpty()) onCreatePlaylist(trimmed)
                        showCreateDialog = false
                        newPlaylistName = ""
                    },
                ) {
                    Text("Create", color = palette.accent)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showCreateDialog = false
                        newPlaylistName = ""
                    },
                ) {
                    Text("Cancel", color = palette.textMuted)
                }
            },
        )
    }

    menuPlaylist?.let { pl ->
        com.visionmusic.app.ui.components.VisionGlassSheet(
            onDismissRequest = { menuPlaylist = null },
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 18.dp),
            ) {
                Text(
                    text = pl.name,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = palette.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
                )
                HorizontalDivider(color = palette.borderSubtle)
                if (onEditPlaylist != null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                menuPlaylist = null
                                onEditPlaylist(pl)
                            }
                            .padding(horizontal = 20.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Icon(MusicIcons.Settings, contentDescription = "Rename", tint = palette.textPrimary, modifier = Modifier.size(20.dp))
                        Text("Rename playlist", style = MaterialTheme.typography.bodyLarge, color = palette.textPrimary)
                    }
                }
                if (onDeletePlaylist != null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                menuPlaylist = null
                                onDeletePlaylist(pl)
                            }
                            .padding(horizontal = 20.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Icon(MusicIcons.Close, contentDescription = "Delete", tint = palette.danger, modifier = Modifier.size(20.dp))
                        Text("Delete playlist", style = MaterialTheme.typography.bodyLarge, color = palette.danger)
                    }
                }
            }
        }
    }
}

@Composable
private fun LibraryLinkRow(
    icon: ImageVector,
    title: String,
    countText: String,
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
                .size(38.dp)
                .clip(RoundedCornerShape(VisionRadius.md))
                .background(palette.surfaceCard),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, tint = palette.textPrimary, modifier = Modifier.size(19.dp))
        }
        Text(
            text = title,
            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
            color = palette.textPrimary,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = countText,
            style = MaterialTheme.typography.bodySmall,
            color = palette.textMuted,
        )
        Icon(
            imageVector = MusicIcons.ChevronRight,
            contentDescription = null,
            tint = palette.textMuted,
            modifier = Modifier.size(18.dp),
        )
    }
}

@Composable
private fun LibrarySongRow(
    song: SongItem,
    isCurrent: Boolean,
    isPlaying: Boolean,
    onClick: () -> Unit,
) {
    val palette = MaterialTheme.visionPalette
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(if (isCurrent) palette.overlaySelected else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(RoundedCornerShape(VisionRadius.sm))
                .background(palette.surfaceCard)
                .border(0.5.dp, palette.borderSubtle, RoundedCornerShape(VisionRadius.sm)),
            contentAlignment = Alignment.Center,
        ) {
            AsyncImage(
                model = song.artworkUrl,
                contentDescription = song.title,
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
                text = song.title,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                color = if (isCurrent) palette.accent else palette.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (song.artist.isNotBlank()) {
                Text(
                    text = song.artist,
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
