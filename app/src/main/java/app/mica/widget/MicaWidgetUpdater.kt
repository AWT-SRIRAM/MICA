package app.mica.widget

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Direct RemoteViews updater for the 3 MICA home screen widgets.
 * Matches MicaMusicWidgetProvider's rock-solid AppWidgetManager.updateAppWidget() path —
 * zero WorkManager/GlanceSessionWorker, so OriginOS 7 never drops a Play/Pause icon flip.
 */
object MicaWidgetUpdater {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun refreshAll(context: Context) {
        val appCtx = context.applicationContext
        // Update immediately on a lightweight thread so rapid Play/Pause taps reflect in <5ms
        scope.launch {
            runCatching { MicaNowPlayingWidgetReceiver.updateAll(appCtx) }
            runCatching { MicaQuickPlayWidgetReceiver.updateAll(appCtx) }
            runCatching { MicaQuickPicksWidgetReceiver.updateAll(appCtx) }
        }
    }
}
