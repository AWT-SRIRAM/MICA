package app.mica.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import app.mica.R

/**
 * Direct RemoteViews Now Playing widget (4x2).
 * Matches the classic MicaMusicWidgetProvider architecture so Play/Pause flips
 * happen synchronously in <2ms on OriginOS 7 without WorkManager/GlanceSessionWorker drops.
 */
class MicaNowPlayingWidgetReceiver : AppWidgetProvider() {

    companion object {
        const val ACTION_PREV = "app.mica.widget.NP_PREV"
        const val ACTION_TOGGLE = "app.mica.widget.NP_TOGGLE"
        const val ACTION_NEXT = "app.mica.widget.NP_NEXT"

        fun updateAll(context: Context) {
            val manager = AppWidgetManager.getInstance(context) ?: return
            val ids = manager.getAppWidgetIds(
                ComponentName(context, MicaNowPlayingWidgetReceiver::class.java)
            )
            if (ids == null || ids.isEmpty()) return

            val state = WidgetStateRepository.loadNowPlaying(context)
            val backdrop = WidgetGradientUtil.createCroppedCoverWithScrim(
                coverBitmap = state.coverBitmap,
                width = 480,
                height = 240,
                scrimBottomAlpha = 195,
                midnightFallback = !state.hasSavedTrack,
            )

            for (id in ids) {
                val views = RemoteViews(context.packageName, R.layout.widget_now_playing).apply {
                    setImageViewBitmap(R.id.w_np_bg, backdrop)
                    setTextViewText(R.id.w_np_title, state.title)
                    setTextViewText(R.id.w_np_artist, state.artist)
                    setImageViewResource(
                        R.id.w_np_play,
                        if (state.isPlaying) R.drawable.ic_notif_pause else R.drawable.ic_notif_play,
                    )
                    val openPi = PendingIntent.getActivity(
                        context,
                        3100,
                        WidgetStateRepository.openAppIntent(context),
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                    )
                    setOnClickPendingIntent(R.id.w_np_text_area, openPi)
                    setOnClickPendingIntent(R.id.w_np_bg, openPi)
                    setOnClickPendingIntent(R.id.w_np_prev, broadcastPi(context, ACTION_PREV, 3101))
                    setOnClickPendingIntent(R.id.w_np_play, broadcastPi(context, ACTION_TOGGLE, 3102))
                    setOnClickPendingIntent(R.id.w_np_next, broadcastPi(context, ACTION_NEXT, 3103))
                }
                manager.updateAppWidget(id, views)
            }
        }

        private fun broadcastPi(context: Context, action: String, reqCode: Int): PendingIntent {
            val intent = Intent(context, MicaNowPlayingWidgetReceiver::class.java).apply {
                this.action = action
            }
            return PendingIntent.getBroadcast(
                context,
                reqCode,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }
    }

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        updateAll(context)
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        when (intent.action) {
            ACTION_PREV -> WidgetStateRepository.sendPlaybackAction(context, "previous")
            ACTION_TOGGLE -> WidgetStateRepository.sendPlaybackAction(context, "toggle")
            ACTION_NEXT -> WidgetStateRepository.sendPlaybackAction(context, "next")
        }
    }
}
