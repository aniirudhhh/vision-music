package com.visionmusic.app.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.os.Bundle

/**
 * Single adaptive, translucent One UI–style home screen widget provider for VISION Music.
 * Automatically switches between pill (2×1), compact (4×1), and expanded (4×2+) layouts
 * when resized, with zero polling timers.
 */
class MusicWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        MusicWidgetUpdater.updateAll(context.applicationContext)
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle,
    ) {
        MusicWidgetUpdater.updateAll(context.applicationContext)
    }

    override fun onEnabled(context: Context) {
        MusicWidgetUpdater.updateAll(context.applicationContext)
    }
}
