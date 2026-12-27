package com.visionmusic.app.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class SavedPlaybackSession(
    val song: SongItem,
    val queue: List<SongItem> = emptyList(),
    val currentIndex: Int = 0,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val shuffleEnabled: Boolean = false,
    val repeatMode: String = "OFF",
)

/**
 * Persists the last played track, queue window, and playback position so closing or
 * swiping the app from Recents keeps the exact same song ready in the miniplayer.
 */
object PlaybackSessionStore {
    private const val PREFS_NAME = "vision_music_session"
    private const val KEY_SESSION = "last_playback_session_v1"
    private const val MAX_QUEUE_SIZE = 30

    private val json = Json { ignoreUnknownKeys = true }
    private var prefs: SharedPreferences? = null

    fun init(context: Context) {
        if (prefs == null) {
            prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        }
    }

    fun save(
        song: SongItem?,
        queue: List<SongItem>,
        currentIndex: Int,
        positionMs: Long,
        durationMs: Long,
        shuffleEnabled: Boolean,
        repeatMode: String,
    ) {
        val sp = prefs ?: return
        if (song == null) return

        // Keep a bounded slice centered around the current track so SharedPreferences stays tiny
        val safeQueue: List<SongItem>
        val safeIndex: Int
        if (queue.isEmpty()) {
            safeQueue = listOf(song)
            safeIndex = 0
        } else {
            val idx = currentIndex.coerceIn(0, queue.lastIndex)
            if (queue.size <= MAX_QUEUE_SIZE) {
                safeQueue = queue
                safeIndex = idx
            } else {
                val start = (idx - 5).coerceIn(0, queue.size - MAX_QUEUE_SIZE)
                safeQueue = queue.subList(start, start + MAX_QUEUE_SIZE)
                safeIndex = (idx - start).coerceIn(0, safeQueue.lastIndex)
            }
        }

        val payload = SavedPlaybackSession(
            song = song,
            queue = safeQueue,
            currentIndex = safeIndex,
            positionMs = positionMs.coerceAtLeast(0L),
            durationMs = durationMs.coerceAtLeast(0L),
            shuffleEnabled = shuffleEnabled,
            repeatMode = repeatMode,
        )
        runCatching {
            sp.edit().putString(KEY_SESSION, json.encodeToString(payload)).apply()
        }
    }

    fun load(): SavedPlaybackSession? {
        val raw = prefs?.getString(KEY_SESSION, null) ?: return null
        return runCatching {
            val loaded = json.decodeFromString<SavedPlaybackSession>(raw)
            loaded.copy(
                song = loaded.song.copy(artist = cleanArtistLabel(loaded.song.artist)),
                queue = loaded.queue.map { it.copy(artist = cleanArtistLabel(it.artist)) },
            )
        }.getOrNull()
    }
}
