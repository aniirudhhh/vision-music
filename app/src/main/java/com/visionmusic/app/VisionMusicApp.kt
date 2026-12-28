package com.visionmusic.app

import android.app.Application
import com.visionmusic.app.data.AudioStreamExtractor
import com.visionmusic.app.data.MusicDownloadManager
import com.visionmusic.app.data.MusicLibraryStore
import com.visionmusic.app.data.PlaybackSessionStore
import com.visionmusic.app.data.SmartDownloadScheduler
import com.visionmusic.app.data.YouTubeMusicCookieStore
import com.visionmusic.app.player.automix.AutoMixModels

class VisionMusicApp : Application() {
    override fun onCreate() {
        super.onCreate()
        AudioStreamExtractor.init()
        YouTubeMusicCookieStore.init(this)
        PlaybackSessionStore.init(this)
        MusicLibraryStore.init(this)
        MusicDownloadManager.init(this)
        SmartDownloadScheduler.syncSchedule(this)
        AutoMixModels.init(this)
        AudioStreamExtractor.restoreUnavailableVideos()
    }
}
