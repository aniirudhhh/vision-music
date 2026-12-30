package com.visionmusic.app.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.os.Build
import android.util.LruCache
import android.util.SizeF
import android.widget.RemoteViews
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.toBitmap
import com.visionmusic.app.MainActivity
import com.visionmusic.app.R
import com.visionmusic.app.data.PlaybackSessionStore
import com.visionmusic.app.data.SongItem
import com.visionmusic.app.data.cleanArtistLabel
import com.visionmusic.app.player.MusicPlaybackService
import com.visionmusic.app.player.MusicPlayerEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Event-driven RemoteViews builder for the single adaptive, native One UI–blurred
 * VISION Music home screen widget. Uses `@android:id/background` with a clean single
 * `@android:dimen/system_app_widget_background_radius` translucent surface so One UI Home
 * renders native live wallpaper blur with zero double corners.
 */
object MusicWidgetUpdater {
    const val ACTION_PLAY_PAUSE = "com.visionmusic.app.widget.PLAY_PAUSE"
    const val ACTION_NEXT = "com.visionmusic.app.widget.NEXT"
    const val ACTION_PREV = "com.visionmusic.app.widget.PREV"
    const val ACTION_TOGGLE_LIKE = "com.visionmusic.app.widget.TOGGLE_LIKE"
    const val EXTRA_OPEN_NOW_PLAYING = "open_now_playing"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var artJob: Job? = null
    private val artCache = LruCache<String, CachedArt>(6)

    @Volatile
    private var lastLoadedUrl: String = ""

    @Volatile
    private var lastLoadedArt: CachedArt? = null

    private data class CachedArt(
        val roundedSmall: Bitmap,
        val roundedMedium: Bitmap,
        val fullBleed: Bitmap,
    )

    private data class WidgetSnapshot(
        val song: SongItem?,
        val isPlaying: Boolean,
        val isLiked: Boolean,
    )

    fun notifyStateChanged(context: Context?) {
        val ctx = context?.applicationContext ?: return
        updateAll(ctx)
    }

    fun updateAll(context: Context) {
        val appCtx = context.applicationContext
        val manager = AppWidgetManager.getInstance(appCtx) ?: return
        val component = ComponentName(appCtx, MusicWidgetProvider::class.java)
        val ids = manager.getAppWidgetIds(component)
        if (ids.isEmpty()) return

        val snap = readSnapshot(appCtx)
        val artUrl = snap.song?.artworkUrl?.trim().orEmpty()
        val cached = if (artUrl.isNotBlank()) artCache.get(artUrl) else null

        pushToWidgets(appCtx, manager, ids, snap, cached)

        if (artUrl.isBlank() || cached != null) return
        if (artUrl == lastLoadedUrl && lastLoadedArt != null) return

        artJob?.cancel()
        artJob = scope.launch {
            val loaded = loadAndRenderArt(appCtx, artUrl) ?: return@launch
            artCache.put(artUrl, loaded)
            lastLoadedUrl = artUrl
            lastLoadedArt = loaded
            val latestIds = manager.getAppWidgetIds(component)
            if (latestIds.isNotEmpty()) {
                pushToWidgets(appCtx, manager, latestIds, readSnapshot(appCtx), loaded)
            }
        }
    }

    private fun readSnapshot(context: Context): WidgetSnapshot {
        val liveSong = MusicPlayerEngine.currentSong
        if (liveSong != null) {
            return WidgetSnapshot(
                song = liveSong,
                isPlaying = MusicPlayerEngine.isPlaying,
                isLiked = MusicPlayerEngine.isLiked(liveSong.id),
            )
        }
        PlaybackSessionStore.init(context)
        val saved = PlaybackSessionStore.load()?.song
        return WidgetSnapshot(
            song = saved,
            isPlaying = false,
            isLiked = saved != null && MusicPlayerEngine.isLiked(saved.id),
        )
    }

    private fun pushToWidgets(
        context: Context,
        manager: AppWidgetManager,
        ids: IntArray,
        snap: WidgetSnapshot,
        art: CachedArt?,
    ) {
        val openAppPi = createOpenAppPendingIntent(context)
        val playPausePi = createServicePendingIntent(context, ACTION_PLAY_PAUSE, 101)
        val nextPi = createServicePendingIntent(context, ACTION_NEXT, 102)
        val likePi = createServicePendingIntent(context, ACTION_TOGGLE_LIKE, 104)

        for (id in ids) {
            val rv = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val pill = buildViews(context, R.layout.widget_music_pill, snap, art, openAppPi, playPausePi, nextPi, likePi)
                val compact = buildViews(context, R.layout.widget_music_compact, snap, art, openAppPi, playPausePi, nextPi, likePi)
                val expanded = buildViews(context, R.layout.widget_music_expanded, snap, art, openAppPi, playPausePi, nextPi, likePi)
                val square = buildViews(context, R.layout.widget_music_square, snap, art, openAppPi, playPausePi, nextPi, likePi)
                val hero = buildViews(context, R.layout.widget_music_hero, snap, art, openAppPi, playPausePi, nextPi, likePi)
                RemoteViews(
                    mapOf(
                        SizeF(110f, 56f) to pill,
                        SizeF(220f, 56f) to compact,
                        SizeF(125f, 125f) to square,
                        SizeF(240f, 118f) to expanded,
                        SizeF(220f, 190f) to hero,
                    ),
                )
            } else {
                val opts = manager.getAppWidgetOptions(id)
                val minW = opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 250)
                val minH = opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 56)
                val layout = when {
                    minH >= 190 -> R.layout.widget_music_hero
                    minH >= 115 && minW < 230 -> R.layout.widget_music_square
                    minH >= 115 -> R.layout.widget_music_expanded
                    minW < 210 -> R.layout.widget_music_pill
                    else -> R.layout.widget_music_compact
                }
                buildViews(context, layout, snap, art, openAppPi, playPausePi, nextPi, likePi)
            }
            runCatching { manager.updateAppWidget(id, rv) }
        }
    }

    private fun buildViews(
        context: Context,
        layoutId: Int,
        snap: WidgetSnapshot,
        art: CachedArt?,
        openAppPi: PendingIntent,
        playPausePi: PendingIntent,
        nextPi: PendingIntent,
        likePi: PendingIntent,
    ): RemoteViews {
        val rv = RemoteViews(context.packageName, layoutId)
        val song = snap.song
        val title = song?.title?.takeIf { it.isNotBlank() } ?: "Ready to play"
        val artist = song?.let { cleanArtistLabel(it.artist) }?.takeIf { it.isNotBlank() }
            ?: "Tap to open VISION Music"
        val isFullBleed = layoutId == R.layout.widget_music_square || layoutId == R.layout.widget_music_hero

        if (layoutId != R.layout.widget_music_pill) {
            rv.setTextViewText(R.id.widget_title, title)
            rv.setTextViewText(R.id.widget_artist, artist)
        }

        if (!isFullBleed) {
            // One UI 7+ native hardware wallpaper blur: flat semi-transparent color (alpha 1..254)
            // on @android:id/background lets One UI clip to its exact single native radius & blur live!
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                rv.setInt(android.R.id.background, "setBackgroundColor", android.graphics.Color.argb(98, 16, 18, 26))
            }
        }
        if (art != null) {
            val thumb = when {
                isFullBleed -> art.fullBleed
                layoutId == R.layout.widget_music_expanded -> art.roundedMedium
                else -> art.roundedSmall
            }
            rv.setImageViewBitmap(R.id.widget_art, thumb)
        } else {
            rv.setImageViewResource(R.id.widget_art, R.drawable.widget_art_placeholder)
        }

        rv.setImageViewResource(
            R.id.widget_btn_play_pause,
            if (snap.isPlaying) R.drawable.ic_player_pause else R.drawable.ic_player_play,
        )

        rv.setOnClickPendingIntent(android.R.id.background, openAppPi)
        rv.setOnClickPendingIntent(R.id.widget_art, openAppPi)
        if (layoutId != R.layout.widget_music_pill) {
            rv.setOnClickPendingIntent(R.id.widget_meta, openAppPi)
        }
        rv.setOnClickPendingIntent(R.id.widget_btn_play_pause, playPausePi)
        rv.setOnClickPendingIntent(R.id.widget_btn_next, nextPi)

        if (layoutId == R.layout.widget_music_expanded || isFullBleed) {
            rv.setImageViewResource(
                R.id.widget_btn_like,
                if (snap.isLiked) R.drawable.ic_widget_heart_filled else R.drawable.ic_widget_heart,
            )
            rv.setOnClickPendingIntent(R.id.widget_btn_like, likePi)
        }
        return rv
    }

    private fun createOpenAppPendingIntent(context: Context): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_NEW_TASK
            putExtra(EXTRA_OPEN_NOW_PLAYING, true)
        }
        return PendingIntent.getActivity(
            context,
            100,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun createServicePendingIntent(
        context: Context,
        action: String,
        requestCode: Int,
    ): PendingIntent {
        val intent = Intent(context, MusicPlaybackService::class.java).apply {
            this.action = action
        }
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            PendingIntent.getForegroundService(
                context,
                requestCode,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        } else {
            PendingIntent.getService(
                context,
                requestCode,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }
    }

    private suspend fun loadAndRenderArt(context: Context, url: String): CachedArt? {
        return runCatching {
            val req = ImageRequest.Builder(context)
                .data(url)
                .size(384, 384)
                .allowHardware(false)
                .build()
            val result = SingletonImageLoader.get(context).execute(req)
            val src = result.image?.toBitmap() ?: return@runCatching null
            CachedArt(
                // Concentric corners matching One UI's outer widget radius minus inner padding:
                // 44/128 * 50dp = ~17dp (matches 34dp outer pill - 17dp inset)
                // 34/224 * 112dp = ~17dp (matches wide card curve cleanly)
                roundedSmall = renderRoundedSquare(src, sizePx = 128, radiusPx = 44f),
                roundedMedium = renderRoundedSquare(src, sizePx = 224, radiusPx = 36f),
                fullBleed = centerCrop(src, sizePx = 360),
            )
        }.getOrNull()
    }

    private fun renderRoundedSquare(src: Bitmap, sizePx: Int, radiusPx: Float): Bitmap {
        val scaled = centerCrop(src, sizePx)
        val out = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = BitmapShader(scaled, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        }
        val rect = RectF(0f, 0f, sizePx.toFloat(), sizePx.toFloat())
        canvas.drawRoundRect(rect, radiusPx, radiusPx, paint)
        return out
    }

    private fun centerCrop(src: Bitmap, sizePx: Int): Bitmap {
        val w = src.width
        val h = src.height
        val sq = minOf(w, h)
        val x = (w - sq) / 2
        val y = (h - sq) / 2
        val cropped = if (w == h) src else Bitmap.createBitmap(src, x, y, sq, sq)
        return if (cropped.width == sizePx && cropped.height == sizePx) {
            cropped
        } else {
            Bitmap.createScaledBitmap(cropped, sizePx, sizePx, true)
        }
    }
}
