package com.visionmusic.app.data

import kotlinx.serialization.Serializable

@Serializable
data class SongItem(
    val id: String,
    val title: String,
    val artist: String,
    val album: String = "",
    val artworkUrl: String = "",
    val durationSec: Long = 0L,
    val isExplicit: Boolean = false,
    val isVideo: Boolean = false,
    val artistBrowseId: String? = null,
)

@Serializable
enum class ShelfLayout {
    SPEED_DIAL,
    TRACK_LIST,
    CARDS,
    VIDEO,
    MOODS,
}

@Serializable
enum class ShelfItemKind {
    SONG,
    ALBUM,
    PLAYLIST,
    ARTIST,
}

private val METADATA_NOISE_SEGMENT_RE = Regex(
    """^(\d[\d.,]*\s*[KMBT]?\s*(plays?|views?|likes?|streams?|listens?|subscribers?|monthly\s+listeners?)|song|video|album|single|ep|playlist|podcast|episode|\d+:\d{2}(:\d{2})?|\d{4})$""",
    RegexOption.IGNORE_CASE,
)

/** Strips YouTube Music noise ("14M plays", "2.3M views", "Song", "Video", "3:45", year) from artist subtitles. */
fun cleanArtistLabel(raw: String): String {
    if (raw.isBlank()) return ""
    val parts = raw.split(" • ", " · ")
        .map { it.trim() }
        .filter { it.isNotEmpty() && !METADATA_NOISE_SEGMENT_RE.matches(it) }
    return if (parts.isNotEmpty()) parts.joinToString(" · ") else raw.trim()
}

@Serializable
data class MusicShelfItem(
    val id: String,
    val title: String,
    val subtitle: String,
    val artworkUrl: String = "",
    val kind: ShelfItemKind = ShelfItemKind.SONG,
    val browseId: String? = null,
    val durationSec: Long = 0L,
    val isVideo: Boolean = false,
    val artistBrowseId: String? = null,
) {
    fun toSong(): SongItem = SongItem(
        id = id,
        title = title,
        artist = cleanArtistLabel(subtitle),
        artworkUrl = artworkUrl,
        durationSec = durationSec,
        isVideo = isVideo,
        artistBrowseId = artistBrowseId,
    )
}

@Serializable
data class MusicShelf(
    val key: String,
    val title: String,
    val subtitle: String = "",
    val layout: ShelfLayout = ShelfLayout.CARDS,
    val items: List<MusicShelfItem> = emptyList(),
)

@Serializable
data class MusicChip(
    val id: String,
    val title: String,
    val query: String = "",
    val params: String? = null,
)

@Serializable
data class MoodTile(
    val id: String,
    val title: String,
    val query: String,
    val tintHex: Long,
    val accentHex: Long = tintHex,
)

data class HomeFeedPage(
    val shelves: List<MusicShelf>,
    val chips: List<MusicChip> = emptyList(),
    val continuation: String? = null,
)

data class BrowsePageDetail(
    val browseId: String,
    val title: String,
    val subtitle: String,
    val artworkUrl: String,
    val tracks: List<SongItem>,
    val shelves: List<MusicShelf> = emptyList(),
    val description: String = "",
    val subscriberCountText: String = "",
    val monthlyListenerCount: String = "",
)

enum class MusicSearchFilter(val label: String, val ytParams: String) {
    ALL("All", ""),
    SONGS("Songs", "EgWKAQIIAWoMEAMQBBAJEAoQBRAREBA%3D"),
    VIDEOS("Videos", "EgWKAQIQAWoMEAMQBBAJEAoQBRAREBA%3D"),
    ALBUMS("Albums", "EgWKAQIYAWoMEAMQBBAJEAoQBRAREBA%3D"),
    ARTISTS("Artists", "EgWKAQIgAWoMEAMQBBAJEAoQBRAREBA%3D"),
    PLAYLISTS("Playlists", "EgWKAQIoAWoMEAMQBBAJEAoQBRAREBA%3D"),
}

private val SPEED_DIAL_SOURCE_TITLES = listOf(
    "Speed dial",
    "Listen again",
    "Quick picks",
    "Song mixes",
    "Panggilan cepat",
    "Quay số nhanh",
    "スピードダイヤル",
    "스피드 다이얼",
    "Nghe lại",
    "もう一度聴く",
)

fun isSpeedDialTitle(title: String): Boolean {
    val trimmed = title.trim()
    return SPEED_DIAL_SOURCE_TITLES.take(2).any { it.equals(trimmed, ignoreCase = true) }
}

/** Matches BitChord's shelfLayoutFor classification rules. */
fun shelfLayoutFor(title: String, items: List<MusicShelfItem>, fromList: Boolean): ShelfLayout {
    if (items.isEmpty()) return ShelfLayout.CARDS
    val first = items.first()
    if (fromList && first.kind == ShelfItemKind.SONG) return ShelfLayout.TRACK_LIST
    if (title.trim().equals("Listen again", ignoreCase = true)) return ShelfLayout.TRACK_LIST
    if (title.trim().equals("Quick picks", ignoreCase = true) && items.all { it.kind == ShelfItemKind.SONG }) {
        return ShelfLayout.TRACK_LIST
    }
    if (items.count { it.isVideo } * 2 > items.size) return ShelfLayout.VIDEO
    return ShelfLayout.CARDS
}

private const val REPEAT_SHELF_SHARE = 0.5f

private fun MusicShelf.browseKeys(): Set<String> =
    items.mapNotNull { it.browseId?.takeIf { id -> id.isNotBlank() && it.kind != ShelfItemKind.SONG } }.toSet()

/**
 * Matches BitChord's withoutRepeatsOf: drops browsable shelves that overlap
 * >= 50% with a shelf already shown (e.g. "Albums & singles" vs "New albums & singles").
 */
fun List<MusicShelf>.withoutRepeatsOf(existing: List<MusicShelf>): List<MusicShelf> {
    val shown = existing.toMutableList()
    return filter { shelf ->
        val keys = shelf.browseKeys()
        val repeat = keys.isNotEmpty() && shown.any { other ->
            val otherKeys = other.browseKeys()
            val shared = otherKeys.count { it in keys }
            shared > 0 && shared >= REPEAT_SHELF_SHARE * minOf(shelf.items.size, other.items.size)
        }
        if (!repeat) shown.add(shelf)
        !repeat
    }
}

fun formatMs(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val m = totalSec / 60L
    val s = totalSec % 60L
    return "$m:${s.toString().padStart(2, '0')}"
}
