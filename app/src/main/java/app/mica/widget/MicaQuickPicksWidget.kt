package app.mica.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import app.mica.R

/**
 * Direct RemoteViews Quick Picks widget (4x2).
 * Synchronous AppWidgetManager updates eliminate stuck active-tile Play/Pause badges on OriginOS 7.
 */
class MicaQuickPicksWidgetReceiver : AppWidgetProvider() {

    companion object {
        const val ACTION_PLAY_PICK = "app.mica.widget.PICKS_PLAY"
        const val ACTION_TOGGLE = "app.mica.widget.PICKS_TOGGLE"
        const val EXTRA_TRACK_ID = "track_id"

        private val SLOT_ROOTS = intArrayOf(R.id.w_pick_0, R.id.w_pick_1, R.id.w_pick_2, R.id.w_pick_3)
        private val SLOT_IMGS = intArrayOf(R.id.w_pick_0_img, R.id.w_pick_1_img, R.id.w_pick_2_img, R.id.w_pick_3_img)
        private val SLOT_BADGES = intArrayOf(R.id.w_pick_0_badge, R.id.w_pick_1_badge, R.id.w_pick_2_badge, R.id.w_pick_3_badge)
        private val SLOT_TITLES = intArrayOf(R.id.w_pick_0_title, R.id.w_pick_1_title, R.id.w_pick_2_title, R.id.w_pick_3_title)

        fun updateAll(context: Context) {
            val manager = AppWidgetManager.getInstance(context) ?: return
            val ids = manager.getAppWidgetIds(
                ComponentName(context, MicaQuickPicksWidgetReceiver::class.java)
            )
            if (ids == null || ids.isEmpty()) return

            val nowPlaying = WidgetStateRepository.loadNowPlaying(context)
            val activeTitleLower = nowPlaying.title.trim().lowercase()
            val tiles = WidgetStateRepository.loadQuickPickTiles(context, limit = 4)

            val bitmaps = tiles.map { tile ->
                WidgetGradientUtil.createCroppedCoverWithScrim(
                    coverBitmap = tile.coverBitmap,
                    width = 180,
                    height = 240,
                    scrimBottomAlpha = 185,
                    midnightFallback = false,
                )
            }

            for (id in ids) {
                val views = RemoteViews(context.packageName, R.layout.widget_quick_picks)
                for (i in 0 until 4) {
                    val tile = tiles.getOrNull(i)
                    if (tile == null) {
                        views.setViewVisibility(SLOT_ROOTS[i], View.INVISIBLE)
                        continue
                    }
                    views.setViewVisibility(SLOT_ROOTS[i], View.VISIBLE)
                    views.setTextViewText(SLOT_TITLES[i], tile.title)
                    views.setImageViewBitmap(SLOT_IMGS[i], bitmaps[i])

                    val isThisTrack = activeTitleLower.isNotBlank() &&
                        tile.title.trim().lowercase() == activeTitleLower
                    val isThisPlaying = isThisTrack && nowPlaying.isPlaying

                    if (isThisTrack) {
                        views.setViewVisibility(SLOT_BADGES[i], View.VISIBLE)
                        views.setImageViewResource(
                            SLOT_BADGES[i],
                            if (isThisPlaying) R.drawable.ic_notif_pause else R.drawable.ic_notif_play,
                        )
                        val togglePi = PendingIntent.getBroadcast(
                            context,
                            3300 + i,
                            Intent(context, MicaQuickPicksWidgetReceiver::class.java).apply {
                                action = ACTION_TOGGLE
                            },
                            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                        )
                        views.setOnClickPendingIntent(SLOT_ROOTS[i], togglePi)
                    } else {
                        views.setViewVisibility(SLOT_BADGES[i], View.GONE)
                        val playPi = PendingIntent.getBroadcast(
                            context,
                            3300 + i,
                            Intent(context, MicaQuickPicksWidgetReceiver::class.java).apply {
                                action = ACTION_PLAY_PICK
                                putExtra(EXTRA_TRACK_ID, tile.id)
                            },
                            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                        )
                        views.setOnClickPendingIntent(SLOT_ROOTS[i], playPi)
                    }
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
        when (intent.action) {
            ACTION_TOGGLE -> WidgetStateRepository.sendPlaybackAction(context, "toggle")
            ACTION_PLAY_PICK -> {
                val trackId = intent.getStringExtra(EXTRA_TRACK_ID).orEmpty()
                if (trackId.isNotBlank()) {
                    WidgetStateRepository.playQuickPick(context, trackId)
                }
            }
        }
    }
}
