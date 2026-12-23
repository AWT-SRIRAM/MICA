package app.mica.widget

import android.content.Context
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.glance.appwidget.updateAll
import androidx.glance.state.PreferencesGlanceStateDefinition
import androidx.datastore.preferences.core.longPreferencesKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * Non-cancelling coalescing updater for the 3 Jetpack Glance MICA home screen widgets.
 * Never cancels an in-flight Glance SessionWorker (which caused OriginOS widgets to get
 * stuck on the stale Play/Pause icon after rapid toggles). If a new update arrives while
 * rendering, sets a dirty flag and runs exactly one trailing pass afterward.
 */
object MicaWidgetUpdater {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val tickCounter = AtomicLong(0L)
    private val KEY_TICK = longPreferencesKey("mica_widget_tick")
    private val isRunning = AtomicBoolean(false)
    private val refreshRequested = AtomicBoolean(false)

    fun refreshAll(context: Context) {
        val appCtx = context.applicationContext
        tickCounter.incrementAndGet()
        refreshRequested.set(true)
        if (!isRunning.compareAndSet(false, true)) return

        scope.launch {
            try {
                while (refreshRequested.getAndSet(false)) {
                    val tick = tickCounter.get()
                    val manager = runCatching { GlanceAppWidgetManager(appCtx) }.getOrNull()
                    val targets = listOf(
                        MicaNowPlayingWidget(),
                        MicaQuickPlayWidget(),
                        MicaQuickPicksWidget(),
                    )
                    for (widget in targets) {
                        runCatching {
                            val ids = manager?.getGlanceIds(widget.javaClass).orEmpty()
                            if (ids.isEmpty()) {
                                widget.updateAll(appCtx)
                            } else {
                                for (id in ids) {
                                    runCatching {
                                        updateAppWidgetState(appCtx, PreferencesGlanceStateDefinition, id) { prefs ->
                                            prefs.toMutablePreferences().apply { this[KEY_TICK] = tick }
                                        }
                                        widget.update(appCtx, id)
                                    }
                                }
                            }
                        }
                    }
                }
            } finally {
                isRunning.set(false)
                // Close race if a request arrived right before isRunning.set(false)
                if (refreshRequested.get()) {
                    refreshAll(appCtx)
                }
            }
        }
    }
}
