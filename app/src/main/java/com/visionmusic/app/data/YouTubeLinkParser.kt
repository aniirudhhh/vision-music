package com.visionmusic.app.data

import android.net.Uri

sealed interface YouTubeDeepLink {
    data class Song(val videoId: String) : YouTubeDeepLink
    data class Playlist(val browseId: String) : YouTubeDeepLink
    data class Album(val browseId: String) : YouTubeDeepLink
    data class Artist(val browseId: String) : YouTubeDeepLink
}

/**
 * Parses incoming `music.youtube.com`, `youtube.com`, and `youtu.be` URLs (either from
 * direct app links or shared plain text like `"Check this out https://music.youtube.com/..."`).
 */
object YouTubeLinkParser {
    private val URL_RE = Regex("""https?://\S+""", RegexOption.IGNORE_CASE)
    private val VIDEO_ID_RE = Regex("""^[A-Za-z0-9_-]{11}$""")

    fun parseFromText(raw: String?): YouTubeDeepLink? {
        if (raw.isNullOrBlank()) return null
        val match = URL_RE.find(raw)?.value?.trimEnd('.', ',', ')', ']', '"', '\'') ?: raw.trim()
        return parseUrl(match)
    }

    fun parseUrl(urlString: String?): YouTubeDeepLink? {
        if (urlString.isNullOrBlank()) return null
        val uri = runCatching { Uri.parse(urlString.trim()) }.getOrNull() ?: return null
        return parseUri(uri)
    }

    fun parseUri(uri: Uri?): YouTubeDeepLink? {
        if (uri == null) return null
        val host = uri.host?.lowercase().orEmpty().removePrefix("www.").removePrefix("m.")
        val segments = uri.pathSegments.orEmpty()

        // Short youtu.be/<videoId> links
        if (host == "youtu.be") {
            val id = segments.firstOrNull()?.takeIf { VIDEO_ID_RE.matches(it) } ?: return null
            return YouTubeDeepLink.Song(id)
        }

        if (host != "music.youtube.com" && host != "youtube.com") return null

        // Direct /watch?v=... (prefer video if both v= and list= are present, matching YT Music behavior)
        uri.getQueryParameter("v")?.takeIf { VIDEO_ID_RE.matches(it) }?.let {
            return YouTubeDeepLink.Song(it)
        }

        // /playlist?list=...
        if (segments.firstOrNull() == "playlist") {
            val listId = uri.getQueryParameter("list")?.takeIf { it.isNotBlank() } ?: return null
            val browseId = if (listId.startsWith("VL") || listId.startsWith("MPRE")) listId else "VL$listId"
            return YouTubeDeepLink.Playlist(browseId)
        }

        // /channel/UC...
        if (segments.firstOrNull() == "channel") {
            val channelId = segments.getOrNull(1)?.takeIf { it.startsWith("UC") } ?: return null
            return YouTubeDeepLink.Artist(channelId)
        }

        // /browse/<browseId>
        if (segments.firstOrNull() == "browse") {
            val bid = segments.getOrNull(1)?.takeIf { it.isNotBlank() } ?: return null
            return when {
                bid.startsWith("UC") -> YouTubeDeepLink.Artist(bid)
                bid.startsWith("MPRE") -> YouTubeDeepLink.Album(bid)
                else -> YouTubeDeepLink.Playlist(bid)
            }
        }

        // /shorts/<id>
        if (segments.firstOrNull() == "shorts") {
            val id = segments.getOrNull(1)?.takeIf { VIDEO_ID_RE.matches(it) } ?: return null
            return YouTubeDeepLink.Song(id)
        }

        return null
    }
}
