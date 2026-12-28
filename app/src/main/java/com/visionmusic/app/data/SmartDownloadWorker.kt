package com.visionmusic.app.data

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit

/**
 * YouTube Music–style periodic & deferred Wi-Fi Smart Downloads worker.
 * Fills the user's auto-download cap from deferred Wi-Fi queue, Liked songs,
 * and Recently played without touching manual downloads.
 */
class SmartDownloadWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val ctx = applicationContext
        MusicLibraryStore.init(ctx)
        MusicDownloadManager.init(ctx)
        AudioStreamExtractor.init()

        val prefs = MusicLibraryStore.loadPrefs()
        if (!prefs.autoDownloadEnabled) return Result.success()

        return runCatching {
            MusicDownloadManager.executeSmartSync(ctx, force = false)
            Result.success()
        }.getOrElse { Result.retry() }
    }
}

object SmartDownloadScheduler {
    private const val PERIODIC_WORK_NAME = "vision_smart_downloads_periodic"
    private const val DEFERRED_WORK_NAME = "vision_smart_downloads_deferred"

    /** Registers or cancels the 6-hour background Smart Downloads periodic job. */
    fun syncSchedule(context: Context) {
        val appCtx = context.applicationContext
        val wm = runCatching { WorkManager.getInstance(appCtx) }.getOrNull() ?: return
        val prefs = MusicLibraryStore.loadPrefs()
        if (!prefs.autoDownloadEnabled) {
            wm.cancelUniqueWork(PERIODIC_WORK_NAME)
            wm.cancelUniqueWork(DEFERRED_WORK_NAME)
            return
        }
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(
                if (prefs.autoDownloadWifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED,
            )
            .setRequiresCharging(prefs.autoDownloadChargingOnly)
            .setRequiresBatteryNotLow(true)
            .build()
        val request = PeriodicWorkRequestBuilder<SmartDownloadWorker>(6, TimeUnit.HOURS)
            .setConstraints(constraints)
            .build()
        wm.enqueueUniquePeriodicWork(
            PERIODIC_WORK_NAME,
            ExistingPeriodicWorkPolicy.UPDATE,
            request,
        )
    }

    /** Queues a one-shot job that runs automatically once Wi-Fi (and charging, if set) is met. */
    fun enqueueDeferredSync(context: Context) {
        val appCtx = context.applicationContext
        val wm = runCatching { WorkManager.getInstance(appCtx) }.getOrNull() ?: return
        val prefs = MusicLibraryStore.loadPrefs()
        if (!prefs.autoDownloadEnabled) return
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(
                if (prefs.autoDownloadWifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED,
            )
            .setRequiresCharging(prefs.autoDownloadChargingOnly)
            .build()
        val request = OneTimeWorkRequestBuilder<SmartDownloadWorker>()
            .setConstraints(constraints)
            .build()
        wm.enqueueUniqueWork(
            DEFERRED_WORK_NAME,
            ExistingWorkPolicy.KEEP,
            request,
        )
    }
}
