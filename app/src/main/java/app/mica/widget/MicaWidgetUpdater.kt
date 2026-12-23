package app.mica.widget

import android.content.Context
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.glance.appwidget.updateAll
import androidx.glance.state.PreferencesGlanceStateDefinition
import androidx.datastore.preferences.core.longPreferencesKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicLong

/**
 * Coalescing updater for the 3 Jetpack Glance MICA home screen widgets.
 * Writes a monotonic tick into Glance state so Android/OriginOS never drops
 * a Play/Pause icon update due to RemoteViews caching.
 */
object MicaWidgetUpdater {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val tickCounter = AtomicLong(0L)
    private val KEY_TICK = longPreferencesKey("mica_widget_tick")

    @Volatile
    private var activeJob: Job? = null

    fun refreshAll(context: Context) {
        val appCtx = context.applicationContext
        val tick = tickCounter.incrementAndGet()
        activeJob?.cancel()
        activeJob = scope.launch {
            val manager = runCatching { GlanceAppWidgetManager(appCtx) }.getOrNull()
            val targets = listOf(
                MicaNowPlayingWidget(),
                MicaQuickPlayWidget(),
                MicaQuickPicksWidget(),
            )
            for (widget in targets) {
                runCatching {
                    val ids = manager?.getGlanceIds(widget.javaClass).orEmpty()
                    for (id in ids) {
                        runCatching {
                            updateAppWidgetState(appCtx, PreferencesGlanceStateDefinition, id) { prefs ->
                                prefs.toMutablePreferences().apply { this[KEY_TICK] = tick }
                            }
                        }
                    }
                    widget.updateAll(appCtx)
                }
            }
        }
    }
}
