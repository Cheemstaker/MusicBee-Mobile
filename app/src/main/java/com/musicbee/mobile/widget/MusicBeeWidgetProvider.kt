package com.musicbee.mobile.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.musicbee.mobile.MainActivity
import com.musicbee.mobile.R
import com.musicbee.mobile.player.MusicBeePlaybackService

class MusicBeeWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        updateAllWidgets(context, "MusicBee Mobile", "Tap to play music", isPlaying = false)
    }

    companion object {
        fun updateAllWidgets(
            context: Context,
            title: String,
            artist: String,
            isPlaying: Boolean
        ) {
            val manager = AppWidgetManager.getInstance(context)
            val component = ComponentName(context, MusicBeeWidgetProvider::class.java)
            val ids = manager.getAppWidgetIds(component)
            if (ids.isEmpty()) return

            val openAppIntent = PendingIntent.getActivity(
                context,
                100,
                Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
                },
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )

            val prevIntent = servicePendingIntent(context, MusicBeePlaybackService.ACTION_WIDGET_PREV, 101)
            val playPauseIntent = servicePendingIntent(context, MusicBeePlaybackService.ACTION_WIDGET_PLAY_PAUSE, 102)
            val nextIntent = servicePendingIntent(context, MusicBeePlaybackService.ACTION_WIDGET_NEXT, 103)

            for (appWidgetId in ids) {
                val views = RemoteViews(context.packageName, R.layout.widget_musicbee).apply {
                    setTextViewText(R.id.widget_title, title)
                    setTextViewText(R.id.widget_artist, artist)
                    setTextViewText(R.id.widget_play_pause, if (isPlaying) "❚❚" else "▶")
                    setOnClickPendingIntent(R.id.widget_root, openAppIntent)
                    setOnClickPendingIntent(R.id.widget_prev, prevIntent)
                    setOnClickPendingIntent(R.id.widget_play_pause, playPauseIntent)
                    setOnClickPendingIntent(R.id.widget_next, nextIntent)
                }
                manager.updateAppWidget(appWidgetId, views)
            }
        }

        private fun servicePendingIntent(context: Context, action: String, reqCode: Int): PendingIntent {
            val intent = Intent(context, MusicBeePlaybackService::class.java).apply {
                this.action = action
            }
            return PendingIntent.getService(
                context,
                reqCode,
                intent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
        }
    }
}
