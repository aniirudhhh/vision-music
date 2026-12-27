package com.visionmusic.app

import android.app.Application
import com.visionmusic.app.data.AudioStreamExtractor
import com.visionmusic.app.data.MusicLibraryStore
import com.visionmusic.app.data.PlaybackSessionStore
import com.visionmusic.app.data.YouTubeMusicCookieStore

class VisionMusicApp : Application() {
    override fun onCreate() {
        super.onCreate()
        AudioStreamExtractor.init()
        YouTubeMusicCookieStore.init(this)
        PlaybackSessionStore.init(this)
        MusicLibraryStore.init(this)
        AudioStreamExtractor.restoreUnavailableVideos()
    }
}
