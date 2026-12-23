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
 * Direct RemoteViews Quick Play widget (2x2).
 * Synchronous AppWidgetManager updates eliminate stuck Play/Pause icons on OriginOS 7.
 */
class MicaQuickPlayWidgetReceiver : AppWidgetProvider() {

    companion object {
        const val ACTION_TOGGLE = "app.mica.widget.QP_TOGGLE"

        fun updateAll(context: Context) {
            val manager = AppWidgetManager.getInstance(context) ?: return
            val ids = manager.getAppWidgetIds(
                ComponentName(context, MicaQuickPlayWidgetReceiver::class.java)
            )
            if (ids == null || ids.isEmpty()) return

            val state = WidgetStateRepository.loadNowPlaying(context)
            val backdrop = WidgetGradientUtil.createCroppedCoverWithScrim(
                coverBitmap = state.coverBitmap,
                width = 280,
                height = 280,
                scrimBottomAlpha = 180,
                midnightFallback = !state.isPlaying,
            )

            val togglePi = PendingIntent.getBroadcast(
                context,
                3201,
                Intent(context, MicaQuickPlayWidgetReceiver::class.java).apply {
                    action = ACTION_TOGGLE
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

            for (id in ids) {
                val views = RemoteViews(context.packageName, R.layout.widget_quick_play).apply {
                    setImageViewBitmap(R.id.w_qp_bg, backdrop)
                    setTextViewText(R.id.w_qp_title, state.title)
                    setImageViewResource(
                        R.id.w_qp_play,
                        if (state.isPlaying) R.drawable.ic_notif_pause else R.drawable.ic_notif_play,
                    )
                    setOnClickPendingIntent(R.id.w_qp_root, togglePi)
                    setOnClickPendingIntent(R.id.w_qp_bg, togglePi)
                    setOnClickPendingIntent(R.id.w_qp_play, togglePi)
                }
                manager.updateAppWidget(id, views)
            }
        }
    }

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        updateAll(context)
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == ACTION_TOGGLE) {
            WidgetStateRepository.sendPlaybackAction(context, "toggle")
        }
    }
}
