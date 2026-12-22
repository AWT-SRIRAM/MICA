package app.mica.widget

import android.content.Context
import androidx.glance.appwidget.updateAll
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Throttled updater for the 3 Jetpack Glance MICA home screen widgets.
 * Call only on track change, artwork upgrade, or play/pause state transitions.
 */
object MicaWidgetUpdater {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun refreshAll(context: Context) {
        val appCtx = context.applicationContext
        scope.launch {
            runCatching { MicaNowPlayingWidget().updateAll(appCtx) }
            runCatching { MicaQuickPlayWidget().updateAll(appCtx) }
            runCatching { MicaQuickPicksWidget().updateAll(appCtx) }
        }
    }
}
