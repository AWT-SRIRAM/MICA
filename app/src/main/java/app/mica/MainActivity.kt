@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.foundation.ExperimentalFoundationApi::class,
    androidx.compose.animation.ExperimentalSharedTransitionApi::class,
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class,
)

package app.mica

import android.Manifest
import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.*
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.media.AudioManager
import android.net.Uri
import android.os.*
import android.database.ContentObserver
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.util.Rational
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.*
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.interaction.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.pullToRefresh
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import java.io.File
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import org.videolan.libvlc.util.VLCVideoLayout
import kotlin.math.absoluteValue
import kotlin.math.roundToInt

val Accent = Color(0xFF00A8FF)
val Cyan = Color(0xFF66D8F3)
val Muted = Color(0xFF8D96A7)
val Panel = Color(0xFF15191F)

class MainActivity : ComponentActivity() {
    var playerControlsVisible by mutableStateOf(true)
    var service by mutableStateOf<PlaybackService?>(null)
    var showPlayer by mutableStateOf(false)
    var inPip by mutableStateOf(false)
    var onlineResetTrigger by mutableIntStateOf(0)
    var onlineHardRefreshTrigger by mutableIntStateOf(0)
    var onlineRefreshing by mutableStateOf(false)
    var libraryResetTrigger by mutableIntStateOf(0)
    var savedOnlineCategory by mutableStateOf("Home")
    var onlineCategoryTrigger by mutableIntStateOf(0)
    var videos by mutableStateOf<List<MediaItem>>(emptyList())
    var audios by mutableStateOf<List<MediaItem>>(emptyList())
    var scanning by mutableStateOf(false)
    var libraryError by mutableStateOf<String?>(null)
    var pendingStreamPrompt by mutableStateOf<String?>(null)
    var showIntroScreen by mutableStateOf(false)
    var activeBrowserUrl by mutableStateOf<Pair<String, String>?>(null)
    var browserVideoPlaying by mutableStateOf(false)
    var browserVideoPortrait by mutableStateOf(false)
    var browserVideoWidth by mutableIntStateOf(0)
    var browserVideoHeight by mutableIntStateOf(0)
    var browserPipControl: ((String) -> Unit)? = null
    var browserPipPrepare: (() -> Unit)? = null
    var browserPipTransition: (() -> Unit)? = null
    var browserPipModeChanged: ((Boolean) -> Unit)? = null
    private val pipControlAction = "app.mica.ACTION_PIP_CONTROL"
    private val pipControlReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val action = intent?.getStringExtra("pip_action") ?: return
            if (showPlayer) {
                val curPos = service?.state?.value?.position ?: 0L
                val dur = service?.state?.value?.duration ?: Long.MAX_VALUE
                when (action) {
                    "rewind" -> service?.seek((curPos - 10_000L).coerceAtLeast(0L))
                    "play_pause" -> service?.toggle()
                    "forward" -> service?.seek((curPos + 10_000L).coerceAtMost(dur))
                }
            } else if (activeBrowserUrl != null) {
                if (action == "play_pause") {
                    browserVideoPlaying = !browserVideoPlaying
                }
                browserPipControl?.invoke(action)
            }
            updatePipParams()
        }
    }
    private var bound = false
    var scanJob: Job? = null
    private var externalQueue = emptyList<MediaItem>()
    private var pendingUri: Uri? = null
    private var wasRestricted = true
    val emptyState = MutableStateFlow(PlayerState())
    val permission =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { reload() }
    val openFile =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) {
                persist(uri)
                lifecycleScope.launch {
                    val item = Library.opened(this@MainActivity, uri)
                    startMedia(listOf(item), item)
                }
            }
        }
    val openFolder =
        registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
            if (uri != null) {
                persist(uri)
                Store.prefs(this).edit().putString("tree", uri.toString()).apply()
                reload()
            }
        }
    val subtitleFile =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) {
                lifecycleScope.launch {
                    val result =
                        withContext(Dispatchers.IO) {
                            runCatching {
                                val name = Library.opened(this@MainActivity, uri).title
                                val currentItem = service?.state?.value?.item
                                val destDir = OpenSubtitlesClient.chooseDestinationDir(
                                    this@MainActivity,
                                    service?.currentLocalMediaFile(),
                                )
                                val prefix = currentItem?.title?.substringBeforeLast('.')
                                val extracted = contentResolver.openInputStream(uri)?.use { input ->
                                    OpenSubtitlesClient.extractSubtitleFromStream(
                                        input = input,
                                        originalName = name,
                                        destDir = destDir,
                                        preferredPrefix = prefix,
                                    )
                                } ?: error("Cannot read subtitle")
                                if (extracted.isEmpty()) error("No supported subtitle (.srt/.ass/.vtt) found")
                                extracted
                            }
                        }
                    result.fold(
                        { files ->
                            val itemUri = service?.state?.value?.item?.uri
                            var loadedAny = false
                            files.take(5).forEachIndexed { idx, file ->
                                if (service?.addSubtitle(file.absolutePath, selectExtra = idx == 0) == true) {
                                    loadedAny = true
                                    if (itemUri != null) {
                                        service?.rememberImportedSubtitle(itemUri, file.absolutePath)
                                    }
                                }
                            }
                            if (loadedAny) {
                                val msg = if (files.size > 1) {
                                    "Loaded ${files.first().name} (+${files.size - 1} from archive)"
                                } else {
                                    "Loaded ${files.first().name}"
                                }
                                toast(msg)
                            } else {
                                toast("The engine could not load this subtitle.")
                            }
                        },
                        { toast(it.message ?: "Subtitle unavailable") },
                    )
                }
            }
        }
    private val connection =
        object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
                service = (binder as PlaybackService.LocalBinder).service
                bound = true
                service?.setAppInForeground(lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED))
                pendingMediaStart?.let { (pItems, pItem) ->
                    pendingMediaStart = null
                    startMedia(pItems, pItem)
                }
                if (intent.getBooleanExtra("auto_play", false)) {
                    intent.removeExtra("auto_play")
                    service?.play()
                }
                pendingUri?.let { uri ->
                    pendingUri = null
                    openIncomingUri(uri)
                }
            }

            override fun onServiceDisconnected(name: ComponentName?) {
                service = null
                bound = false
            }
        }

    var pipSourceRect by mutableStateOf<android.graphics.Rect?>(null)
    private data class PipParamsSnapshot(
        val autoEnter: Boolean,
        val aspectNum: Int,
        val aspectDen: Int,
        val sourceRect: android.graphics.Rect?,
        val isPlaying: Boolean,
    )
    private var lastPipSnapshot: PipParamsSnapshot? = null
    var pendingTargetTab by mutableStateOf<String?>(null)
    var targetTabTrigger by mutableIntStateOf(0)
    var pendingOpenPlaylist by mutableStateOf<String?>(null)
    var playlistOpenTrigger by mutableIntStateOf(0)
    private var pendingMediaStart: Pair<List<MediaItem>, MediaItem>? = null
    private var closing = false
    private var manualOrientationFor: String? = null
    val diagnosticDocument = registerForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        if (uri != null) lifecycleScope.launch {
            val source = service?.exportDiagnostics() ?: return@launch
            withContext(Dispatchers.IO) { contentResolver.openOutputStream(uri)?.use { output -> source.inputStream().use { it.copyTo(output) } } }
            toast("Diagnostics saved")
        }
    }

    // ---- Safe deletion: the system confirms, and we report the real outcome. ----
    private sealed interface DeleteOutcome {
        object Deleted : DeleteOutcome
        object Failed : DeleteOutcome
        class NeedsConsent(val sender: IntentSender, val retryUri: Uri?) : DeleteOutcome
    }

    private var pendingDelete: Pair<Uri?, () -> Unit>? = null
    private val deleteRequest =
        registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
            val pending = pendingDelete
            pendingDelete = null
            if (pending == null) return@registerForActivityResult
            if (result.resultCode != RESULT_OK) {
                toast("Delete cancelled")
                return@registerForActivityResult
            }
            val (retryUri, done) = pending
            if (retryUri == null) {
                done() // Android 11+: the system already deleted the file.
            } else {
                // Android 10: consent only grants access; delete again.
                lifecycleScope.launch {
                    val ok = withContext(Dispatchers.IO) {
                        runCatching { contentResolver.delete(retryUri, null, null) > 0 }.getOrDefault(false)
                    }
                    if (ok) done() else toast("Could not delete this file.")
                }
            }
        }

    private fun tryDelete(uri: Uri): DeleteOutcome {
        if (uri.scheme == "file") {
            return if (runCatching { File(uri.path ?: "").delete() }.getOrDefault(false)) DeleteOutcome.Deleted
            else DeleteOutcome.Failed
        }
        if (uri.authority == MediaStore.AUTHORITY) {
            if (Build.VERSION.SDK_INT >= 30) {
                return runCatching {
                    DeleteOutcome.NeedsConsent(MediaStore.createDeleteRequest(contentResolver, listOf(uri)).intentSender, null)
                }.getOrDefault(DeleteOutcome.Failed)
            }
            return try {
                if (contentResolver.delete(uri, null, null) > 0) DeleteOutcome.Deleted else DeleteOutcome.Failed
            } catch (e: SecurityException) {
                if (Build.VERSION.SDK_INT >= 29 && e is android.app.RecoverableSecurityException)
                    DeleteOutcome.NeedsConsent(e.userAction.actionIntent.intentSender, uri)
                else DeleteOutcome.Failed
            } catch (_: Exception) {
                DeleteOutcome.Failed
            }
        }
        // Storage Access Framework document (a folder added in Settings).
        return if (runCatching { DocumentsContract.deleteDocument(contentResolver, uri) }.getOrDefault(false))
            DeleteOutcome.Deleted else DeleteOutcome.Failed
    }

    fun removeMediaItems(uris: Set<String>) {
        if (uris.isEmpty()) return
        videos = videos.filter { it.uri !in uris }
        audios = audios.filter { it.uri !in uris }
        lifecycleScope.launch(Dispatchers.IO) {
            LibraryCache.save(this@MainActivity, videos, audios)
            for (u in uris) {
                Library.invalidateItem(u)
            }
        }
    }

    /** Deletes [item]; [onDeleted] runs only if the file was really removed. */
    fun deleteMedia(item: MediaItem, onDeleted: () -> Unit) {
        val uri = Uri.parse(item.uri)
        lifecycleScope.launch {
            when (val outcome = withContext(Dispatchers.IO) { tryDelete(uri) }) {
                DeleteOutcome.Deleted -> {
                    removeMediaItems(setOf(item.uri))
                    onDeleted()
                }
                DeleteOutcome.Failed -> toast("Could not delete this file.")
                is DeleteOutcome.NeedsConsent -> {
                    pendingDelete = outcome.retryUri to {
                        removeMediaItems(setOf(item.uri))
                        onDeleted()
                    }
                    deleteRequest.launch(IntentSenderRequest.Builder(outcome.sender).build())
                }
            }
        }
    }

    /** Deletes multiple selected [items]; batches MediaStore prompts on API 30+. */
    fun deleteMediaItems(items: List<MediaItem>, onDeleted: (Int) -> Unit) {
        if (items.isEmpty()) return
        if (items.size == 1) {
            deleteMedia(items.first()) { onDeleted(1) }
            return
        }
        val uris = items.map { Uri.parse(it.uri) }
        val mediaStoreUris = uris.filter { it.scheme != "file" && it.authority == MediaStore.AUTHORITY }
        val directUris = uris.filter { it.scheme == "file" || it.authority != MediaStore.AUTHORITY }
        lifecycleScope.launch {
            var directCount = 0
            val directDeleted = mutableSetOf<String>()
            for (u in directUris) {
                val res = withContext(Dispatchers.IO) { tryDelete(u) }
                if (res == DeleteOutcome.Deleted) {
                    directCount++
                    directDeleted.add(u.toString())
                }
            }
            if (directDeleted.isNotEmpty()) {
                removeMediaItems(directDeleted)
            }
            if (mediaStoreUris.isEmpty()) {
                if (directCount > 0) onDeleted(directCount) else toast("Could not delete selected files.")
                return@launch
            }
            if (Build.VERSION.SDK_INT >= 30) {
                val sender = withContext(Dispatchers.IO) {
                    runCatching {
                        MediaStore.createDeleteRequest(contentResolver, mediaStoreUris).intentSender
                    }.getOrNull()
                }
                if (sender == null) {
                    if (directCount > 0) onDeleted(directCount) else toast("Could not delete selected files.")
                } else {
                    pendingDelete = null to {
                        removeMediaItems(mediaStoreUris.map { it.toString() }.toSet())
                        onDeleted(directCount + mediaStoreUris.size)
                    }
                    deleteRequest.launch(IntentSenderRequest.Builder(sender).build())
                }
            } else {
                fun processSequential(remaining: ArrayDeque<Uri>, deletedSoFar: Int) {
                    if (remaining.isEmpty()) {
                        if (deletedSoFar > 0) onDeleted(deletedSoFar) else toast("Could not delete selected files.")
                        return
                    }
                    val next = remaining.removeFirst()
                    lifecycleScope.launch {
                        when (val outcome = withContext(Dispatchers.IO) { tryDelete(next) }) {
                            DeleteOutcome.Deleted -> {
                                removeMediaItems(setOf(next.toString()))
                                processSequential(remaining, deletedSoFar + 1)
                            }
                            DeleteOutcome.Failed -> processSequential(remaining, deletedSoFar)
                            is DeleteOutcome.NeedsConsent -> {
                                pendingDelete = outcome.retryUri to {
                                    removeMediaItems(setOf(next.toString()))
                                    processSequential(remaining, deletedSoFar + 1)
                                }
                                deleteRequest.launch(IntentSenderRequest.Builder(outcome.sender).build())
                            }
                        }
                    }
                }
                processSequential(ArrayDeque(mediaStoreUris), directCount)
            }
        }
    }

    // ---- Keep the library current when files are added or removed. ----
    private val mainHandler = Handler(Looper.getMainLooper())
    private val rescanRunnable = Runnable { if (hasLibraryPermission()) reload() }
    private val mediaObserver =
        object : ContentObserver(mainHandler) {
            override fun onChange(selfChange: Boolean) {
                mainHandler.removeCallbacks(rescanRunnable)
                mainHandler.postDelayed(rescanRunnable, 1500) // debounce bursts of changes
            }
        }

    override fun onKeyDown(keyCode: Int, event: android.view.KeyEvent?): Boolean {
        val isVideoPlayer = showPlayer && service?.state?.value?.item?.audio == false
        if (isVideoPlayer && keyCode in listOf(android.view.KeyEvent.KEYCODE_VOLUME_UP, android.view.KeyEvent.KEYCODE_VOLUME_DOWN)) {
            service?.volumeKey(keyCode == android.view.KeyEvent.KEYCODE_VOLUME_UP)
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    fun closeApp() {
        if (closing) return
        closing = true
        val isAudio = service?.state?.value?.item?.audio == true
        val isPlaying = service?.state?.value?.playing == true
        if (!isAudio || !isPlaying) {
            service?.stopPlayback()
            finishAndRemoveTask()
        } else {
            // Keep playing audio in foreground service just like Spotify
            moveTaskToBack(true)
            closing = false
        }
    }

    fun restoreSystemOrientation() {
        val autoRotate = runCatching {
            android.provider.Settings.System.getInt(
                contentResolver,
                android.provider.Settings.System.ACCELEROMETER_ROTATION,
                0
            ) == 1
        }.getOrDefault(false)
        requestedOrientation = if (autoRotate) {
            android.content.pm.ActivityInfo.SCREEN_ORIENTATION_USER
        } else {
            android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        }
    }

    fun videoOrientation(state: PlayerState) {
        if (manualOrientationFor == state.item?.uri || state.item?.audio != false || inPip) return
        when (PlaybackRules.videoOrientation(state.videoWidth, state.videoHeight)) {
            2 -> requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            1 -> requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
        }
    }

    fun rotateVideo() {
        manualOrientationFor = service?.state?.value?.item?.uri
        requestedOrientation = if (resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE)
            android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
        else android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        applyRefreshRateSettings()
    }

    fun applyRefreshRateSettings() {
        val highRefresh = Store.prefs(this).getBoolean("enable_high_refresh_rate", false)
        if (highRefresh) {
            enableHighRefreshRate()
        } else {
            // Default 60fps: cuts GPU load in half, prevents heating, and ensures rock-solid stability across all devices
            val params = window.attributes
            var changed = false
            if (params.preferredRefreshRate != 60f) {
                params.preferredRefreshRate = 60f
                changed = true
            }
            if (params.preferredDisplayModeId != 0) {
                params.preferredDisplayModeId = 0
                changed = true
            }
            if (changed) {
                window.attributes = params
            }
        }
    }

    private fun enableHighRefreshRate() {
        fun applyHighestMode(supportedModes: Array<out android.view.Display.Mode>) {
            val maxRefreshMode = supportedModes
                .filter { it.refreshRate >= 119f && it.refreshRate <= 122f }
                .maxByOrNull { it.refreshRate }
                ?: supportedModes.maxByOrNull { it.refreshRate }
                ?: return
            if (maxRefreshMode.refreshRate > 60f) {
                val params = window.attributes
                var changed = false
                if (params.preferredDisplayModeId != maxRefreshMode.modeId) {
                    params.preferredDisplayModeId = maxRefreshMode.modeId
                    changed = true
                }
                if (params.preferredRefreshRate != maxRefreshMode.refreshRate) {
                    params.preferredRefreshRate = maxRefreshMode.refreshRate
                    changed = true
                }
                if (changed) {
                    window.attributes = params
                }
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.decorView.post {
                applyHighestMode(window.decorView.display?.supportedModes ?: return@post)
            }
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            @Suppress("DEPRECATION")
            applyHighestMode(windowManager.defaultDisplay?.supportedModes ?: return)
        }
    }

    private fun handleWidgetPlayback(incomingIntent: Intent?) {
        val widgetPlayUri = incomingIntent?.getStringExtra("widget_play_uri")
        val isWidgetAction = incomingIntent?.action == "app.mica.ACTION_WIDGET_PLAY_TRACK" ||
                !widgetPlayUri.isNullOrBlank() ||
                (incomingIntent?.getStringExtra("target_tab") == "Audio" && incomingIntent?.getBooleanExtra("show_player", false) == true)

        if (isWidgetAction) {
            showPlayer = false
            pendingTargetTab = "Audio"
            targetTabTrigger++
            val prefs = getSharedPreferences("mica_widget_prefs", Context.MODE_PRIVATE)
            val effectiveUri = widgetPlayUri ?: prefs.getString("widget_last_uri", null)
            val effectiveTitle = incomingIntent?.getStringExtra("widget_track_title")
                ?: prefs.getString("widget_last_title", "Music") ?: "Music"
            val effectiveArtist = incomingIntent?.getStringExtra("widget_track_artist")
                ?: prefs.getString("widget_last_artist", "") ?: ""

            lifecycleScope.launch {
                var attempts = 0
                while (service == null && attempts++ < 30) delay(40L)
                val s = service ?: return@launch
                val currentItem = s.state.value.item
                if (!effectiveUri.isNullOrBlank()) {
                    if (currentItem?.uri == effectiveUri) {
                        if (!s.state.value.playing) s.play()
                    } else {
                        val track = audios.firstOrNull { it.uri == effectiveUri }
                            ?: MediaItem(uri = effectiveUri, title = effectiveTitle, artist = effectiveArtist, audio = true)
                        s.open(if (audios.isNotEmpty()) audios else listOf(track), track)
                        s.play()
                    }
                } else if (currentItem != null && currentItem.audio) {
                    if (!s.state.value.playing) s.play()
                } else if (audios.isNotEmpty()) {
                    val first = audios.first()
                    s.open(audios, first)
                    s.play()
                }
                showPlayer = true
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching {
                splashScreen.setOnExitAnimationListener { splashView ->
                    splashView.remove()
                }
            }
        }
        super.onCreate(savedInstanceState)
        app.mica.config.MicaRemoteConfig.initFromCache(this)
        lifecycleScope.launch(Dispatchers.IO) {
            app.mica.config.MicaRemoteConfig.refreshAsync(this@MainActivity)
        }
        FeedCacheManager.preloadAll(this)
        volumeControlStream = AudioManager.STREAM_MUSIC
        GlassTheme.init(this)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        applyRefreshRateSettings()
        lifecycleScope.launch(Dispatchers.IO) {
            val (cachedV, cachedA) = LibraryCache.load(this@MainActivity)
            if (cachedV.isNotEmpty() || cachedA.isNotEmpty()) {
                withContext(Dispatchers.Main) {
                    if (videos.isEmpty()) videos = cachedV
                    if (audios.isEmpty()) audios = cachedA
                }
            }
            if (hasLibraryPermission()) {
                withContext(Dispatchers.Main) {
                    reload(forceScan = false)
                }
            }
        }
        showPlayer =
            savedInstanceState?.getBoolean("player") ?: intent.getBooleanExtra("show_player", false)
        showIntroScreen = !IntroManager.isIntroCompleted(this)
        val appPrefs = Store.prefs(this)
        if (!appPrefs.getBoolean("prefs_defaults_v1109_applied", false)) {
            appPrefs.edit()
                .putBoolean("resume", true)
                .putBoolean("auto_pip", true)
                .putBoolean("background", true)
                .putBoolean("folder_memory_enabled", true)
                .putBoolean("use_texture_view", false)
                .putBoolean("prefs_defaults_v1109_applied", true)
                .apply()
        }
        if (!appPrefs.getBoolean("prefs_surface_view_v57_migrated", false)) {
            // Migrate existing installs off TextureView to SurfaceView for clean BufferQueue on screen-off/on
            appPrefs.edit()
                .putBoolean("use_texture_view", false)
                .putBoolean("prefs_surface_view_v57_migrated", true)
                .apply()
        }
        intent.getStringExtra("target_tab")?.let {
            pendingTargetTab = it
            targetTabTrigger++
        }
        handleWidgetPlayback(intent)
        extractIncomingMedia(intent)
        runCatching { startService(Intent(this, PlaybackService::class.java)) }
        bindService(Intent(this, PlaybackService::class.java), connection, BIND_AUTO_CREATE)
        pendingUri?.let { uri ->
            val uStr = uri.toString()
            if (isMicaDeepLinkText(uStr)) {
                pendingUri = null
                openIncomingUri(Uri.parse(extractMicaUrlFromText(uStr)))
            }
        }
        reload()
        contentResolver.registerContentObserver(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, true, mediaObserver)
        contentResolver.registerContentObserver(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, true, mediaObserver)
        val pipFilter = IntentFilter(pipControlAction)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(pipControlReceiver, pipFilter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            registerReceiver(pipControlReceiver, pipFilter)
        }
        setContent {
            val palette = rememberAppPalette()
            val scheme = if (palette.isLight) {
                lightColorScheme(
                    primary = palette.accent,
                    secondary = palette.accentSecondary,
                    background = palette.background,
                    surface = palette.surface,
                    onBackground = palette.textPrimary,
                    onSurface = palette.textPrimary,
                    surfaceVariant = palette.chipBackground,
                    onSurfaceVariant = palette.textSecondary,
                    outline = palette.cardBorder,
                )
            } else {
                darkColorScheme(
                    primary = palette.accent,
                    secondary = palette.accentSecondary,
                    background = palette.background,
                    surface = palette.surface,
                    onBackground = palette.textPrimary,
                    onSurface = palette.textPrimary,
                    surfaceVariant = palette.chipBackground,
                    onSurfaceVariant = palette.textSecondary,
                    outline = palette.cardBorder,
                )
            }
            CompositionLocalProvider(
                LocalAppPalette provides palette,
                LocalContentColor provides palette.textPrimary,
            ) {
                MaterialTheme(colorScheme = scheme) {
                    CompositionLocalProvider(
                        androidx.compose.foundation.LocalIndication provides MicaGlassIndication,
                    ) {
                        Surface(
                            color = palette.background,
                            contentColor = palette.textPrimary,
                        ) { App(this) }
                    }
                }
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean("player", showPlayer)
        super.onSaveInstanceState(outState)
    }

    private fun extractIncomingMedia(incoming: Intent?) {
        if (incoming == null) return
        if (incoming.data != null) {
            val scheme = incoming.data?.scheme?.lowercase().orEmpty()
            // Ignore internal Jetpack Glance widget action URIs (prevents blank "CALLBACK" video player)
            if (scheme == "glance-action" || incoming.action?.startsWith("androidx.glance") == true) {
                return
            }
            pendingUri = incoming.data
            return
        }
        if (incoming.action == Intent.ACTION_SEND) {
            @Suppress("DEPRECATION")
            val streamUri = if (Build.VERSION.SDK_INT >= 33) {
                incoming.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
            } else {
                incoming.getParcelableExtra(Intent.EXTRA_STREAM)
            }
            if (streamUri != null) {
                pendingUri = streamUri
                return
            }
            if (incoming.type == "text/plain" || incoming.hasExtra(Intent.EXTRA_TEXT)) {
                val shared = incoming.getStringExtra(Intent.EXTRA_TEXT) ?: return
                if (isMicaDeepLinkText(shared)) {
                    pendingUri = Uri.parse(extractMicaUrlFromText(shared))
                    return
                }
                val normalized = PlaybackRules.normalizeStreamUrl(shared)
                if (PlaybackRules.isStreamUrl(normalized)) {
                    pendingUri = Uri.parse(normalized)
                } else {
                    pendingStreamPrompt = shared.trim()
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val uriData = intent.data ?: run {
            if (intent.action == Intent.ACTION_SEND) {
                @Suppress("DEPRECATION")
                val streamUri = if (Build.VERSION.SDK_INT >= 33) {
                    intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    intent.getParcelableExtra(Intent.EXTRA_STREAM)
                }
                if (streamUri != null) return@run streamUri
                if (intent.type == "text/plain" || intent.hasExtra(Intent.EXTRA_TEXT)) {
                    val shared = intent.getStringExtra(Intent.EXTRA_TEXT) ?: ""
                    if (isMicaDeepLinkText(shared)) {
                        Uri.parse(extractMicaUrlFromText(shared))
                    } else {
                        val normalized = PlaybackRules.normalizeStreamUrl(shared)
                        if (PlaybackRules.isStreamUrl(normalized)) Uri.parse(normalized)
                        else {
                            pendingStreamPrompt = shared.trim()
                            null
                        }
                    }
                } else null
            } else null
        }
        if (uriData != null) {
            openIncomingUri(uriData)
        } else if (pendingStreamPrompt != null) {
            showPlayer = false
            immersive(false)
        } else if (intent.getBooleanExtra("show_player", false)) {
            showPlayer = true
            if (intent.getBooleanExtra("auto_play", false)) {
                service?.let {
                    intent.removeExtra("auto_play")
                    it.play()
                }
            }
        }
        intent.getStringExtra("target_tab")?.let {
            pendingTargetTab = it
            targetTabTrigger++
        }
        handleWidgetPlayback(intent)
    }

    internal fun openIncomingUri(uri: Uri) {
        lifecycleScope.launch {
            runCatching {
            val rawUriStr = uri.toString().trim()
            val uriStr = if (isMicaDeepLinkText(rawUriStr)) extractMicaUrlFromText(rawUriStr) else rawUriStr
            val isMicaDeepLink = isMicaDeepLinkText(uriStr)
            if (isMicaDeepLink) {
                when (val deepResult = withContext(Dispatchers.IO) { resolveMicaDeepLink(this@MainActivity, uriStr) }) {
                    is MicaDeepLinkResult.Song -> {
                        toast("Opening ${deepResult.title} in MICA...")
                        val resolved = withContext(Dispatchers.IO) {
                            AudioStreamResolver.resolveBestStream(
                                deepResult.title,
                                deepResult.artist,
                                "",
                                deepResult.thumbUri,
                                "",
                            )
                        }
                        if (resolved != null) {
                            val item = MediaItem(
                                uri = resolved.streamUrl,
                                title = deepResult.title,
                                artist = deepResult.artist,
                                audio = true,
                                thumbUri = resolved.hdThumbUrl.ifBlank { deepResult.thumbUri },
                                folder = "Shared Tracks",
                                streamUserAgent = resolved.userAgent,
                            )
                            pendingTargetTab = "Audio"
                            targetTabTrigger++
                            startMedia(listOf(item), item)
                            showPlayer = true
                        } else {
                            toast("Could not load ${deepResult.title}")
                        }
                        return@launch
                    }
                    is MicaDeepLinkResult.Playlist -> {
                        val (savedName, addedCount) = withContext(Dispatchers.IO) {
                            saveSharedPlaylistToLibrary(this@MainActivity, deepResult.name, deepResult.tracks)
                        }
                        activeBrowserUrl = null
                        showPlayer = false
                        pendingOpenPlaylist = savedName
                        playlistOpenTrigger++
                        toast(
                            if (addedCount > 0) "Saved $addedCount songs to \"$savedName\""
                            else "Opened \"$savedName\""
                        )
                        return@launch
                    }
                    null -> {
                        if (uriStr.equals("https://awt-sriram.github.io/MICA", true) ||
                            uriStr.equals("https://awt-sriram.github.io/MICA/", true) ||
                            uriStr.equals("http://awt-sriram.github.io/MICA", true) ||
                            uriStr.equals("http://awt-sriram.github.io/MICA/", true)
                        ) {
                            pendingTargetTab = "Library"
                            targetTabTrigger++
                        } else {
                            toast("Could not open MICA link")
                        }
                        return@launch
                    }
                }
            }
            if (uriStr.contains("music.youtube.com/search", ignoreCase = true)) {
                val query = uri.getQueryParameter("q").orEmpty().trim()
                if (query.isNotBlank()) {
                    toast("Opening in MICA...")
                    val hit = withContext(Dispatchers.IO) { runCatching { YtMusicClient.searchSongs(query).firstOrNull() }.getOrNull() }
                    val resolved = if (hit != null) {
                        withContext(Dispatchers.IO) {
                            AudioStreamResolver.resolveBestStream(hit.title, hit.artist, hit.videoId, hit.thumbUrl, hit.directStreamUrl)
                        }
                    } else null
                    if (hit != null && resolved != null) {
                        val item = MediaItem(
                            uri = resolved.streamUrl,
                            title = hit.title,
                            artist = hit.artist,
                            audio = true,
                            thumbUri = resolved.hdThumbUrl.ifBlank { hit.thumbUrl },
                            folder = "Shared Tracks",
                            streamUserAgent = resolved.userAgent,
                            sourceVideoId = hit.videoId,
                        )
                        pendingTargetTab = "Audio"
                        targetTabTrigger++
                        startMedia(listOf(item), item)
                        showPlayer = true
                        return@launch
                    }
                }
            }
            val normalizedStreamUri = when {
                uriStr.startsWith("https://", ignoreCase = true) -> "https://" + uriStr.substring(8)
                uriStr.startsWith("http://", ignoreCase = true) -> "http://" + uriStr.substring(7)
                uriStr.startsWith("rtsp://", ignoreCase = true) -> "rtsp://" + uriStr.substring(7)
                else -> uriStr
            }
            val item = if (normalizedStreamUri.startsWith("http://", ignoreCase = true) ||
                normalizedStreamUri.startsWith("https://", ignoreCase = true) ||
                normalizedStreamUri.startsWith("rtsp://", ignoreCase = true) ||
                normalizedStreamUri.startsWith("intent:", ignoreCase = true)
            ) {
                val resolved = StreamResolver.resolve(normalizedStreamUri)
                if (resolved.streamUrl.isBlank()) {
                    toast("Unable to resolve playable stream")
                    return@launch
                }
                Store.recordStream(this@MainActivity, normalizedStreamUri)
                val isYouTubeMusic = normalizedStreamUri.contains("music.youtube.com", ignoreCase = true)
                val isYouTube = !isYouTubeMusic && (normalizedStreamUri.contains("youtube.com", ignoreCase = true) || normalizedStreamUri.contains("youtu.be", ignoreCase = true) || resolved.streamUrl.contains("googlevideo.com", ignoreCase = true))
                val isAudio = if (isYouTube) false else !resolved.isVideo
                val mItem = MediaItem(resolved.streamUrl, resolved.title, artist = resolved.author, folder = "Network Streams", size = 0L, audio = isAudio, thumbUri = resolved.thumbUrl.ifBlank { null }, streamUserAgent = resolved.userAgent, subtitleUri = resolved.subtitleUrl)
                if (isAudio) {
                    pendingTargetTab = "Audio"
                    targetTabTrigger++
                    showPlayer = true
                }
                mItem
            } else {
                Library.opened(this@MainActivity, uri)
            }
            startMedia(listOf(item), item)
            }.onFailure {
                toast("Unable to open link")
            }
        }
    }

    private var wasAllFilesGranted = false

    fun hasAllFilesAccess(): Boolean =
        Build.VERSION.SDK_INT < 30 || Environment.isExternalStorageManager()

    fun openAllFilesAccessSettings() {
        if (Build.VERSION.SDK_INT < 30) return
        val pkgIntent = Intent(
            android.provider.Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
            Uri.parse("package:$packageName"),
        )
        runCatching { startActivity(pkgIntent) }.onFailure {
            runCatching {
                startActivity(Intent(android.provider.Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
            }.onFailure {
                toast("Open Settings -> Apps -> MICA -> Permissions to allow all files access.")
            }
        }
    }

    @Volatile internal var enteringPip = false

    override fun onResume() {
        super.onResume()
        enteringPip = false
        service?.setAppInForeground(true)
        applyRefreshRateSettings()
        if (showPlayer) service?.resumeVideoSurface()
        val nowAllFiles = hasAllFilesAccess()
        if (service?.requiresAllFilesPermission?.value == true && nowAllFiles) {
            service?.retryCurrent()
        }
        if (nowAllFiles != wasAllFilesGranted) reload(forceScan = true)
        wasRestricted = !hasLibraryPermission()
        wasAllFilesGranted = nowAllFiles
        val isVideoPlaying = showPlayer && service?.state?.value?.item?.audio != true
        immersive(isVideoPlaying)
        if (CloudLibrarySync.getUsername(this).isNotBlank()) {
            lifecycleScope.launch { runCatching { CloudLibrarySync.syncNow(this@MainActivity) } }
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        service?.endTemporarySpeed()
        super.onConfigurationChanged(newConfig)
        service?.updateSubtitlePlacement(playerControlsVisible && !inPip, inPip)
        service?.refreshVideoLayoutAfterPip()
    }

    override fun onPause() {
        service?.endTemporarySpeed()
        if (activeBrowserUrl != null && !showPlayer && browserVideoPlaying) {
            browserPipTransition?.invoke()
        }
        super.onPause()
    }

    override fun onStart() {
        super.onStart()
        // Give VLC a fresh surface after returning from the background (prevents a black video).
        service?.resumeVideoSurface()
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) service?.setAppInForeground(false)
        val inPipNow = inPip || isInPictureInPictureMode || enteringPip
        val isVideo = service?.state?.value?.item?.audio == false
        val isLocalVideo = isVideo && service?.state?.value?.item?.uri?.let { !PlaybackRules.isStreamUrl(it) } == true
        // Pause local video cleanly BEFORE detaching surface when screen turns off / app leaves screen.
        // Music player (audio == true) and PiP continue playing uninterrupted.
        if (!isChangingConfigurations && !inPipNow && isLocalVideo) {
            service?.pause()
        } else if (
            !isChangingConfigurations &&
                !inPipNow &&
                isVideo &&
                !Store.prefs(this).getBoolean("background", true)
        ) {
            service?.pause()
        }
        if (!isChangingConfigurations && !inPipNow) service?.suspendVideoSurface()
    }

    override fun onDestroy() {
        if (isFinishing) {
            val isAudio = service?.state?.value?.item?.audio == true
            val isPlaying = service?.state?.value?.playing == true
            if (!isAudio || !isPlaying) {
                service?.stopPlayback()
            }
        }
        contentResolver.unregisterContentObserver(mediaObserver)
        runCatching { unregisterReceiver(pipControlReceiver) }
        mainHandler.removeCallbacks(rescanRunnable)
        if (bound) { unbindService(connection); bound = false }
        super.onDestroy()
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            // API 31+ uses setAutoEnterEnabled(true) via updatePipParams(); calling enterPip() here races with gesture nav on some OEMs.
            updatePipParams()
            return
        }
        val stateVal = service?.state?.value
        val autoPipOn = Store.prefs(this).getBoolean("auto_pip", true)
        if (!closing && autoPipOn) {
            if (showPlayer && stateVal?.item != null && stateVal.item.audio.not() && (stateVal.playing || stateVal.buffering)) {
                enterPip()
            } else if (activeBrowserUrl != null && !showPlayer && browserVideoPlaying) {
                val prepare = browserPipPrepare
                if (prepare != null) prepare() else enterPip()
            }
        }
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration,
    ) {
        enteringPip = false
        service?.endTemporarySpeed()
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        inPip = isInPictureInPictureMode
        if (activeBrowserUrl != null && !showPlayer) {
            browserPipModeChanged?.invoke(isInPictureInPictureMode)
        }
        if (isInPictureInPictureMode && showPlayer) {
            service?.resumeVideoSurface()
        }
        service?.refreshVideoLayoutAfterPip()
        service?.updateSubtitlePlacement(playerControlsVisible && !isInPictureInPictureMode, isInPictureInPictureMode)
    }

    private fun pipRemoteAction(requestCode: Int, actionKey: String, iconRes: Int, title: String): RemoteAction {
        val intent = Intent(pipControlAction).setPackage(packageName).putExtra("pip_action", actionKey)
        val pending = PendingIntent.getBroadcast(
            this,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return RemoteAction(android.graphics.drawable.Icon.createWithResource(this, iconRes), title, title, pending)
    }

    private fun resolvePipAspectRatio(video: PlayerState?): Float = when {
        showPlayer && video != null && video.videoWidth > 0 && video.videoHeight > 0 ->
            video.videoWidth.toFloat() / video.videoHeight
        activeBrowserUrl != null && !showPlayer && browserVideoWidth > 0 && browserVideoHeight > 0 ->
            browserVideoWidth.toFloat() / browserVideoHeight
        activeBrowserUrl != null && !showPlayer && (browserVideoPortrait || activeBrowserUrl?.first?.contains("/shorts", ignoreCase = true) == true) ->
            9f / 16f
        else -> 16f / 9f
    }

    private fun buildPipParams(autoEnter: Boolean): PictureInPictureParams {
        val video = service?.state?.value
        val ratio = resolvePipAspectRatio(video)
        val builder = PictureInPictureParams.Builder()
            .setAspectRatio(Rational((ratio.coerceIn(0.42f, 2.39f) * 1000).toInt(), 1000))
            .setActions(emptyList())
        if (showPlayer) {
            pipSourceRect?.takeIf {
                !it.isEmpty && it.left >= 0 && it.top >= 0 && it.width() > 32 && it.height() > 32
            }?.let { rect ->
                val rectRatio = rect.width().toFloat() / rect.height().toFloat()
                if (kotlin.math.abs(rectRatio - ratio) <= 0.35f) {
                    builder.setSourceRectHint(rect)
                }
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            builder.setAutoEnterEnabled(autoEnter)
            builder.setSeamlessResizeEnabled(showPlayer)
        }
        return builder.build()
    }

    fun updatePipParams() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        if (!packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)) return
        val stateVal = service?.state?.value
        val playerCanPip = showPlayer &&
            stateVal?.item != null &&
            stateVal.item.audio.not() &&
            (stateVal.playing || stateVal.buffering)
        val browserCanPip = activeBrowserUrl != null && !showPlayer && browserVideoPlaying
        val canAutoEnter = !closing &&
            (playerCanPip || browserCanPip) &&
            Store.prefs(this).getBoolean("auto_pip", true)
        val isPlayingNow = if (showPlayer) stateVal?.playing == true else browserVideoPlaying
        val ratio = resolvePipAspectRatio(stateVal)
        val aspectNum = (ratio.coerceIn(0.42f, 2.39f) * 1000).toInt()
        val rectCopy = pipSourceRect?.takeIf { !it.isEmpty }?.let { android.graphics.Rect(it) }
        val snap = PipParamsSnapshot(canAutoEnter, aspectNum, 1000, rectCopy, isPlayingNow)
        val prev = lastPipSnapshot
        if (snap == prev) return
        if (inPip && prev != null && snap.copy(sourceRect = prev.sourceRect) == prev) return
        lastPipSnapshot = snap
        runCatching {
            setPictureInPictureParams(buildPipParams(autoEnter = canAutoEnter))
        }
    }

    fun enterPip(forceBrowser: Boolean = false) {
        val currentItem = service?.state?.value?.item
        val playerEligible = showPlayer && currentItem != null && currentItem.audio.not()
        val browserEligible = activeBrowserUrl != null && !showPlayer && (browserVideoPlaying || forceBrowser)
        if (
            packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE) &&
                (playerEligible || browserEligible)
        ) {
            val autoEnter = Store.prefs(this).getBoolean("auto_pip", true)
            enteringPip = true
            runCatching {
                    val ok = enterPictureInPictureMode(buildPipParams(autoEnter = autoEnter))
                    if (!ok) enteringPip = false
                }
                .onFailure {
                    enteringPip = false
                    toast("Picture-in-picture is unavailable.")
                }
        }
    }

    fun immersive(enabled: Boolean) {
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        if (enabled) {
            controller.hide(WindowInsetsCompat.Type.systemBars())
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            controller.show(WindowInsetsCompat.Type.systemBars())
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    fun startMedia(items: List<MediaItem>, item: MediaItem) {
        val svc = service
        if (svc == null || svc.isReleased()) {
            if (svc != null && svc.isReleased()) {
                service = null
            }
            pendingMediaStart = Pair(items, item)
            runCatching {
                startService(Intent(this, PlaybackService::class.java))
                bindService(Intent(this, PlaybackService::class.java), connection, BIND_AUTO_CREATE)
            }
            toast("Connecting to player engine...")
            return
        }
        externalQueue = items
        playerControlsVisible = true
        manualOrientationFor = null
        svc.open(items, item)
        showPlayer = true
        immersive(!item.audio)
    }

    fun openBrowser(url: String, title: String) {
        activeBrowserUrl = Pair(url, title)
    }

    fun playStream(
        url: String,
        title: String,
        thumbUrl: String = "",
        isVideo: Boolean = true,
        userAgent: String? = null,
        subtitleUrl: String? = null
    ) {
        val item = MediaItem(
            uri = url,
            title = title,
            audio = !isVideo,
            folder = "Network Streams",
            thumbUri = thumbUrl.ifBlank { null },
            streamUserAgent = userAgent.orEmpty(),
            subtitleUri = subtitleUrl
        )
        startMedia(listOf(item), item)
    }

    fun loadStreamSubtitlesAsync(subtitleUrl: String?) {
        if (subtitleUrl.isNullOrBlank()) return
        lifecycleScope.launch(Dispatchers.IO) {
            runCatching {
                val conn = (java.net.URL(subtitleUrl).openConnection() as java.net.HttpURLConnection).apply {
                    connectTimeout = 5000
                    readTimeout = 5000
                    setRequestProperty("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36")
                    activeBrowserUrl?.first?.let { referer ->
                        setRequestProperty("Referer", referer)
                        runCatching {
                            val uri = Uri.parse(referer)
                            setRequestProperty("Origin", "${uri.scheme}://${uri.host}")
                        }
                    }
                    val cookie = runCatching { android.webkit.CookieManager.getInstance().getCookie(subtitleUrl) }.getOrNull()
                    if (!cookie.isNullOrBlank()) {
                        setRequestProperty("Cookie", cookie)
                    }
                }
                if (conn.responseCode in 200..299) {
                    val body = conn.inputStream.bufferedReader().use { it.readText() }
                    val isAss = subtitleUrl.substringBefore('?').lowercase().let { it.endsWith(".ass") || it.endsWith(".ssa") } ||
                        body.contains("[Script Info]", ignoreCase = true)
                    if (isAss) {
                        cacheDir.listFiles { f -> f.name.startsWith("stream_sub_") }?.forEach { runCatching { it.delete() } }
                        val assFile = java.io.File(cacheDir, "stream_sub_${System.currentTimeMillis()}.ass").also { runCatching { it.writeText(body) } }
                        withContext(Dispatchers.Main) {
                            if (assFile.exists() && assFile.length() > 0) {
                                service?.addSubtitle(assFile.absolutePath, selectExtra = true)
                            }
                        }
                    } else {
                        val cues = PlaybackRules.parseSubtitleCues(body)
                        if (cues.isNotEmpty()) {
                            withContext(Dispatchers.Main) {
                                service?.loadAutoSubCues(cues, userTriggered = false)
                            }
                        } else {
                            cacheDir.listFiles { f -> f.name.startsWith("stream_sub_") }?.forEach { runCatching { it.delete() } }
                            val subFile = java.io.File(cacheDir, "stream_sub_${System.currentTimeMillis()}.vtt").also { runCatching { it.writeText(body) } }
                            withContext(Dispatchers.Main) {
                                if (subFile.exists() && subFile.length() > 0) {
                                    service?.addSubtitle(subFile.absolutePath, selectExtra = true)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    fun exitPlayer() {
        service?.endTemporarySpeed()
        if (service?.state?.value?.item?.audio != true) {
            service?.pause()
        }
        Library.videoPlaybackActive.value = false
        showPlayer = false
        immersive(false)
        restoreSystemOrientation()
        window.attributes = window.attributes.apply { screenBrightness = -1f }
    }

    fun requestAccess() {
        val permissions =
            if (Build.VERSION.SDK_INT >= 34)
                arrayOf(
                    Manifest.permission.READ_MEDIA_VIDEO,
                    Manifest.permission.READ_MEDIA_AUDIO,
                    Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED,
                    Manifest.permission.POST_NOTIFICATIONS,
                )
            else if (Build.VERSION.SDK_INT >= 33)
                arrayOf(
                    Manifest.permission.READ_MEDIA_VIDEO,
                    Manifest.permission.READ_MEDIA_AUDIO,
                    Manifest.permission.POST_NOTIFICATIONS,
                )
            else arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        permission.launch(permissions)
    }

    fun hasLibraryPermission() =
        ContextCompat.checkSelfPermission(
            this,
            if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_VIDEO
            else Manifest.permission.READ_EXTERNAL_STORAGE,
        ) == PackageManager.PERMISSION_GRANTED || hasAllFilesAccess()

    fun reload(forceScan: Boolean = false): Job? {
        if (!forceScan && scanJob?.isActive == true) return scanJob
        scanJob?.cancel()
        if ((videos.isEmpty() || forceScan) && android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) {
            scanning = true
            libraryError = null
        }
        val job =
            lifecycleScope.launch(Dispatchers.IO) {
                withContext(Dispatchers.Main) {
                    if (videos.isEmpty() || forceScan) scanning = true
                    libraryError = null
                }
                try {
                    if (forceScan) {
                        Library.invalidateScanCache()
                        Library.retryFailedThumbnails()
                    }
                    val v = Library.scan(this@MainActivity, false, forceFull = forceScan)
                    val a = Library.scan(this@MainActivity, true, forceFull = forceScan)
                    val tree = Store.prefs(this@MainActivity).getString("tree", null)
                    val extra = if (tree != null) scanTree(Uri.parse(tree)) else emptyList()
                    val newVideos = (v + extra.filter { !it.audio }).distinctBy { it.uri }
                    val newAudios = (a + extra.filter { it.audio }).distinctBy { it.uri }
                    withContext(Dispatchers.Main) {
                        videos = newVideos
                        audios = newAudios
                    }
                    LibraryCache.save(this@MainActivity, newVideos, newAudios)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    withContext(Dispatchers.Main) {
                        libraryError = "Some files could not be scanned. ${e.message}"
                    }
                } finally {
                    withContext(Dispatchers.Main) {
                        scanning = false
                    }
                }
            }
        scanJob = job
        return job
    }

    private suspend fun scanTree(tree: Uri): List<MediaItem> =
        withContext(Dispatchers.IO) {
            val items = ArrayList<MediaItem>()
            val folders = ArrayDeque<Pair<String, String>>()
            folders.add(DocumentsContract.getTreeDocumentId(tree) to "Selected folder")
            var visited = 0
            while (folders.isNotEmpty() && visited++ < 10000 && items.size < 20000) {
                ensureActive()
                val (id, path) = folders.removeFirst()
                contentResolver
                    .query(
                        DocumentsContract.buildChildDocumentsUriUsingTree(tree, id),
                        arrayOf(
                            "document_id",
                            "_display_name",
                            "mime_type",
                            "_size",
                            "last_modified",
                        ),
                        null,
                        null,
                        null,
                    )
                    ?.use { c ->
                        while (c.moveToNext()) {
                            ensureActive()
                            val doc = c.getString(0)
                            val name = c.getString(1) ?: "Media"
                            val mime = c.getString(2) ?: ""
                            if (mime == DocumentsContract.Document.MIME_TYPE_DIR)
                                folders.add(doc to "$path/$name")
                            else {
                                val uri = DocumentsContract.buildDocumentUriUsingTree(tree, doc)
                                val detectedMime = if (!PlaybackRules.mediaFile(mime, name) && PlaybackRules.temporaryFile(name))
                                    Library.sniff(this@MainActivity, uri) else mime
                                if (PlaybackRules.mediaFile(detectedMime, name)) items += MediaItem(
                                        DocumentsContract.buildDocumentUriUsingTree(tree, doc)
                                            .toString(),
                                        name,
                                        path,
                                        c.getLong(3),
                                        added = c.getLong(4) / 1000,
                                        audio = PlaybackRules.audioFile(detectedMime, name),
                                        modified = c.getLong(4),
                                    )
                            }
                        }
                    }
            }
            items
        }

    private fun persist(uri: Uri) {
        runCatching {
            contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    fun toast(text: String) {
        Toast.makeText(this, text, Toast.LENGTH_LONG).show()
    }
}

private enum class AppScreenMode { LIBRARY, MUSIC, VIDEO }

@Composable
fun App(activity: MainActivity) {
    var versionLockState by remember { mutableStateOf(VersionLockState()) }
    LaunchedEffect(Unit) {
        val lock = VersionLockManager.checkVersionLock(activity)
        if (lock.isLocked) {
            versionLockState = lock
        }
    }

    if (versionLockState.isLocked) {
        VersionLockScreen(
            lockState = versionLockState,
            onExitApp = { activity.finish() }
        )
        return
    }

    if (activity.showIntroScreen) {
        IntroOnboardingScreen(
            onFinished = {
                activity.showIntroScreen = false
                activity.requestAccess()
                activity.reload()
            }
        )
        return
    }

    // Instant intro screen: full branding + "THE UNIVERSE OF ENTERTAINMENT" visible on frame 1,
    // minimum +1s hold gated on parallel local media scan (capped at 3500ms total).
    var splashVisible by remember { mutableStateOf(true) }
    val introProgress = remember { androidx.compose.animation.core.Animatable(1f) }
    val splashAlpha = remember { androidx.compose.animation.core.Animatable(1f) }
    LaunchedEffect(Unit) {
        val startMs = android.os.SystemClock.elapsedRealtime()
        val minHoldMs = 2350L
        val maxCapMs = 4500L
        delay(minHoldMs)
        while (activity.scanning && (android.os.SystemClock.elapsedRealtime() - startMs) < maxCapMs) {
            delay(50L)
        }
        splashVisible = false
        splashAlpha.animateTo(0f, tween(durationMillis = 260, easing = FastOutSlowInEasing))
    }
    if (splashAlpha.value > 0.01f) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(
                            Color(0xFF060B18),
                            Color(0xFF03050C),
                            Color(0xFF090717),
                        )
                    )
                )
                .drawBehind {
                    // Subtle aurora ambient glow behind emblem (zero blur shader cost)
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(Color(0x3838BDF8), Color.Transparent),
                            center = androidx.compose.ui.geometry.Offset(size.width * 0.5f, size.height * 0.43f),
                            radius = size.minDimension * 0.62f,
                        ),
                        radius = size.minDimension * 0.62f,
                        center = androidx.compose.ui.geometry.Offset(size.width * 0.5f, size.height * 0.43f),
                    )
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(Color(0x286366F1), Color.Transparent),
                            center = androidx.compose.ui.geometry.Offset(size.width * 0.65f, size.height * 0.52f),
                            radius = size.minDimension * 0.5f,
                        ),
                        radius = size.minDimension * 0.5f,
                        center = androidx.compose.ui.geometry.Offset(size.width * 0.65f, size.height * 0.52f),
                    )
                }
                .graphicsLayer { alpha = splashAlpha.value },
            contentAlignment = Alignment.Center
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.graphicsLayer {
                    val p = introProgress.value
                    alpha = p
                    val s = 0.92f + (0.08f * p)
                    scaleX = s
                    scaleY = s
                    translationY = (1f - p) * 18f
                },
            ) {
                Box(
                    modifier = Modifier
                        .size(88.dp)
                        .shadow(
                            elevation = 28.dp,
                            shape = RoundedCornerShape(24.dp),
                            spotColor = Color(0xFF38BDF8),
                            ambientColor = Color(0xFF6366F1),
                        )
                        .clip(RoundedCornerShape(24.dp))
                        .border(
                            width = 1.4.dp,
                            brush = Brush.linearGradient(
                                listOf(
                                    Color(0xFF7DD3FC),
                                    Color(0xFF818CF8),
                                    Color(0xFFF43F5E),
                                )
                            ),
                            shape = RoundedCornerShape(24.dp),
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Image(
                        painter = painterResource(R.drawable.ic_mica_app_logo),
                        contentDescription = "MICA Logo",
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                Spacer(Modifier.height(22.dp))
                Text(
                    "MICA ONE",
                    style = androidx.compose.ui.text.TextStyle(
                        brush = Brush.linearGradient(
                            listOf(
                                Color.White,
                                Color(0xFF7DD3FC),
                                Color(0xFFA5B4FC),
                            )
                        ),
                        fontSize = 40.sp,
                        fontWeight = FontWeight.Black,
                        letterSpacing = 7.sp,
                    ),
                )
                Spacer(Modifier.height(10.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(
                        Modifier
                            .width(24.dp)
                            .height(1.dp)
                            .background(
                                Brush.horizontalGradient(
                                    listOf(Color.Transparent, Color(0xFF38BDF8).copy(alpha = 0.8f))
                                )
                            )
                    )
                    Text(
                        "THE UNIVERSE OF ENTERTAINMENT",
                        color = Color(0xFFBAE6FD).copy(alpha = 0.90f),
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 3.2.sp,
                    )
                    Box(
                        Modifier
                            .width(24.dp)
                            .height(1.dp)
                            .background(
                                Brush.horizontalGradient(
                                    listOf(Color(0xFF818CF8).copy(alpha = 0.8f), Color.Transparent)
                                )
                            )
                    )
                }
                Spacer(Modifier.height(24.dp))
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(24.dp))
                        .background(Color.White.copy(alpha = 0.08f))
                        .border(1.dp, Color.White.copy(alpha = 0.35f), RoundedCornerShape(24.dp))
                        .padding(horizontal = 16.dp, vertical = 7.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            "✦",
                            color = Color.White,
                            fontSize = 11.sp,
                        )
                        Text(
                            "CREATED BY SRIRAM S",
                            color = Color.White,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 2.5.sp
                        )
                        Text(
                            "✦",
                            color = Color.White,
                            fontSize = 11.sp,
                        )
                    }
                }
            }
        }
        if (splashVisible) return
    }

    val service = activity.service
    val metadata = remember(service) { (service?.state ?: activity.emptyState).map { it.copy(position = 0) }.distinctUntilChanged() }
    val state by metadata.collectAsState(initial = service?.state?.value ?: PlayerState())

    var tab by rememberSaveable { mutableStateOf("Folders") }
    var folder by rememberSaveable { mutableStateOf<String?>(null) }
    var search by rememberSaveable { mutableStateOf("") }
    var searching by rememberSaveable { mutableStateOf(false) }
    var grid by rememberSaveable { mutableStateOf(false) }
    var sort by rememberSaveable { mutableStateOf("Name") }
    var refresh by remember { mutableIntStateOf(0) }
    var activePlaylist by rememberSaveable { mutableStateOf<String?>(null) }
    var streamDialog by remember { mutableStateOf(false) }
    var streamUrl by remember { mutableStateOf("") }
    var recentStreams by remember { mutableStateOf(Store.recentStreams(activity)) }

    LaunchedEffect(activity.targetTabTrigger) {
        activity.pendingTargetTab?.let {
            tab = it
            activity.pendingTargetTab = null
        }
    }

    LaunchedEffect(activity.playlistOpenTrigger) {
        activity.pendingOpenPlaylist?.let { plName ->
            tab = "Playlists"
            refresh++
            activePlaylist = plName
            activity.pendingOpenPlaylist = null
        }
    }

    LaunchedEffect(activity.pendingStreamPrompt) {
        val incoming = activity.pendingStreamPrompt
        if (incoming != null) {
            activity.pendingStreamPrompt = null
            streamUrl = incoming
            recentStreams = Store.recentStreams(activity)
            streamDialog = true
        }
    }

    LaunchedEffect(streamDialog) {
        if (streamDialog) {
            recentStreams = Store.recentStreams(activity)
        }
    }

    val palette = LocalAppPalette.current
    val screenMode = when {
        activity.showPlayer && service != null && state.item?.audio == true -> AppScreenMode.MUSIC
        activity.showPlayer && service != null && state.item != null -> AppScreenMode.VIDEO
        else -> AppScreenMode.LIBRARY
    }

    LaunchedEffect(palette.isLight, screenMode) {
        val controller = WindowInsetsControllerCompat(activity.window, activity.window.decorView)
        val useDarkIcons = palette.isLight && screenMode == AppScreenMode.LIBRARY
        controller.isAppearanceLightStatusBars = useDarkIcons
        controller.isAppearanceLightNavigationBars = useDarkIcons
    }

    // Clear stale PiP source rect when switching between native player and browser
    LaunchedEffect(activity.showPlayer) {
        activity.pipSourceRect = null
        activity.updatePipParams()
    }

    // Keep Android 12+ auto-PiP strictly synced: enabled ONLY during active video playback, NEVER for music
    LaunchedEffect(activity.showPlayer, state.item?.audio, state.playing) {
        activity.updatePipParams()
    }

    Box(Modifier.fillMaxSize()) {
        if (activity.activeBrowserUrl != null) {
            val (bUrl, bTitle) = activity.activeBrowserUrl!!
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        alpha = if (activity.showPlayer) 0f else 1f
                    }
            ) {
                MicaShieldBrowserScreen(
                    initialUrl = bUrl,
                    title = bTitle,
                    isInPip = activity.inPip,
                    onVideoPlaybackStateChanged = { playing, isPortrait, videoWidth, videoHeight ->
                        activity.browserVideoPlaying = playing
                        activity.browserVideoPortrait = isPortrait
                        if (videoWidth > 0 && videoHeight > 0) {
                            activity.browserVideoWidth = videoWidth
                            activity.browserVideoHeight = videoHeight
                        } else if (!playing || (activity.browserVideoHeight > activity.browserVideoWidth) != isPortrait) {
                            activity.browserVideoWidth = 0
                            activity.browserVideoHeight = 0
                        }
                        activity.updatePipParams()
                    },
                    onVideoSourceRectChanged = { rect ->
                        activity.pipSourceRect = rect
                        activity.updatePipParams()
                    },
                    onRegisterPipControl = { handler ->
                        activity.browserPipControl = handler
                    },
                    onRegisterPipPrepare = { prepare ->
                        activity.browserPipPrepare = prepare
                    },
                    onRegisterPipTransition = { transition ->
                        activity.browserPipTransition = transition
                    },
                    onRegisterPipModeChanged = { modeChanged ->
                        activity.browserPipModeChanged = modeChanged
                    },
                    onRequestEnterPip = {
                        activity.enterPip(forceBrowser = true)
                    },
                    onBack = {
                        activity.browserVideoPlaying = false
                        activity.browserVideoWidth = 0
                        activity.browserVideoHeight = 0
                        activity.browserPipControl = null
                        activity.browserPipPrepare = null
                        activity.browserPipTransition = null
                        activity.browserPipModeChanged = null
                        activity.activeBrowserUrl = null
                    },
                    onPlayInMica = { item ->
                        activity.startMedia(listOf(item), item)
                    }
                )
            }
        }

        if (activity.activeBrowserUrl == null || activity.showPlayer) {
            SharedTransitionLayout {
                AnimatedContent(
                    targetState = screenMode == AppScreenMode.VIDEO,
                    transitionSpec = {
                        if (targetState) {
                            (fadeIn(tween(180)) + scaleIn(initialScale = 0.94f, animationSpec = MicaMotion.MorphSpring)) togetherWith
                                (fadeOut(tween(150)) + scaleOut(targetScale = 0.96f, animationSpec = MicaMotion.MorphSpring))
                        } else {
                            (fadeIn(tween(180)) + scaleIn(initialScale = 0.96f, animationSpec = MicaMotion.MorphSpring)) togetherWith
                                (fadeOut(tween(150)) + scaleOut(targetScale = 0.94f, animationSpec = MicaMotion.MorphSpring))
                        }
                    },
                    label = "appScreenTransition",
                ) { isVideo ->
                    if (isVideo) {
                        val activeService = activity.service
                        if (activeService != null && state.item != null) {
                            PlayerScreen(activity, activeService, state)
                        }
                    } else {
                        Box(Modifier.fillMaxSize()) {
                            LibraryHome(
                                activity = activity,
                                service = service,
                                state = state,
                                tab = tab,
                                onTabChange = { tab = it },
                                folder = folder,
                                onFolderChange = { folder = it },
                                search = search,
                                onSearchChange = { search = it },
                                searching = searching,
                                onSearchingChange = { searching = it },
                                grid = grid,
                                onGridChange = { grid = it },
                                sort = sort,
                                onSortChange = { sort = it },
                                refresh = refresh,
                                onBumpRefresh = { refresh++ },
                                activePlaylist = activePlaylist,
                                onActivePlaylistChange = { activePlaylist = it },
                                streamDialog = streamDialog,
                                onStreamDialogChange = { streamDialog = it },
                                streamUrl = streamUrl,
                                onStreamUrlChange = { streamUrl = it },
                                recentStreams = recentStreams,
                                onRecentStreamsChange = { recentStreams = it },
                                sharedTransitionScope = this@SharedTransitionLayout,
                                animatedVisibilityScope = this@AnimatedContent,
                            )
                            AnimatedVisibility(
                                visible = screenMode == AppScreenMode.MUSIC,
                                enter = slideInVertically(
                                    initialOffsetY = { it },
                                    animationSpec = spring(
                                        stiffness = Spring.StiffnessMediumLow,
                                        dampingRatio = Spring.DampingRatioNoBouncy,
                                    ),
                                ) + fadeIn(tween(160)),
                                exit = slideOutVertically(
                                    targetOffsetY = { it },
                                    animationSpec = tween(220, easing = FastOutSlowInEasing),
                                ) + fadeOut(tween(180)),
                                label = "musicPlayerOverlay",
                            ) {
                                val activeService = activity.service
                                if (activeService != null && state.item != null) {
                                    MusicPlayerScreen(
                                        activity = activity,
                                        service = activeService,
                                        state = state,
                                        sharedTransitionScope = this@SharedTransitionLayout,
                                        animatedVisibilityScope = this@AnimatedVisibility,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

val LocalActivePlayingItem = compositionLocalOf<MediaItem?> { null }

@Composable
private fun LibraryHome(
    activity: MainActivity,
    service: PlaybackService?,
    state: PlayerState,
    tab: String,
    onTabChange: (String) -> Unit,
    folder: String?,
    onFolderChange: (String?) -> Unit,
    search: String,
    onSearchChange: (String) -> Unit,
    searching: Boolean,
    onSearchingChange: (Boolean) -> Unit,
    grid: Boolean,
    onGridChange: (Boolean) -> Unit,
    sort: String,
    onSortChange: (String) -> Unit,
    refresh: Int,
    onBumpRefresh: () -> Unit,
    activePlaylist: String?,
    onActivePlaylistChange: (String?) -> Unit,
    streamDialog: Boolean,
    onStreamDialogChange: (Boolean) -> Unit,
    streamUrl: String,
    onStreamUrlChange: (String) -> Unit,
    recentStreams: List<String>,
    onRecentStreamsChange: (List<String>) -> Unit,
    sharedTransitionScope: SharedTransitionScope,
    animatedVisibilityScope: AnimatedVisibilityScope,
) {
    var sortMenu by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf(setOf<String>()) }
    var detail by remember { mutableStateOf<MediaItem?>(null) }
    var playlistItems by remember { mutableStateOf<List<MediaItem>>(emptyList()) }
    var playlistDialog by remember { mutableStateOf(false) }
    var playlistName by remember { mutableStateOf("Favorites") }
    var folderAction by remember { mutableStateOf<String?>(null) }
    var deleteTarget by remember { mutableStateOf<MediaItem?>(null) }
    var deleteSelectedDialog by remember { mutableStateOf(false) }
    var showClearHistoryDialog by remember { mutableStateOf(false) }
    var renameActivePlaylistDialog by remember { mutableStateOf(false) }
    var renameActivePlaylistText by remember { mutableStateOf("") }
    var deleteActivePlaylistDialog by remember { mutableStateOf(false) }
    val activePlaylistThumbPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { pickedUri ->
        val plName = activePlaylist
        if (pickedUri != null && !plName.isNullOrBlank()) {
            activity.lifecycleScope.launch(Dispatchers.IO) {
                runCatching {
                    val dir = File(activity.filesDir, "playlist_covers").apply { mkdirs() }
                    val outFile = File(dir, "pl_${plName.hashCode().toUInt()}.jpg")
                    activity.contentResolver.openInputStream(pickedUri)?.use { input ->
                        outFile.outputStream().use { output -> input.copyTo(output) }
                    }
                    val fileUri = "file://${outFile.absolutePath}"
                    Store.prefs(activity).edit().putString("playlist_cover_$plName", fileUri).apply()
                    TrackArtworkStore.saveMeta(activity, "playlist://$plName", plName, "Playlist", fileUri)
                    android.graphics.BitmapFactory.decodeFile(outFile.absolutePath)?.let { bmp ->
                        OnlineImageCache.put("playlist_art::$plName".lowercase(), bmp)
                    }
                    Library.bumpThumbnailRevision()
                    withContext(Dispatchers.Main) {
                        activity.toast("Updated playlist thumbnail")
                    }
                }
            }
        }
    }
    var manualRefreshing by remember { mutableStateOf(false) }
    var lastFolderNavTime by remember { mutableLongStateOf(0L) }
    var lastBackExitPressMs by remember { mutableLongStateOf(0L) }
    LaunchedEffect(activity.scanning, activity.onlineRefreshing) {
        if (!activity.scanning && !activity.onlineRefreshing && manualRefreshing) {
            manualRefreshing = false
            onBumpRefresh()
        }
    }
    val scope = rememberCoroutineScope()
    val tabHistory = remember { mutableStateListOf<String>() }
    fun navigateToTab(newTab: String, addHistory: Boolean = true) {
        if (newTab != tab) {
            lastBackExitPressMs = TabBackNavigator.recordTabSwitch(tab, newTab, tabHistory, addHistory)
            onTabChange(newTab)
        }
    }
    var history by remember { mutableStateOf<List<SavedMedia>>(emptyList()) }
    val historyUris = remember(history) { history.asSequence().map { it.uri }.toHashSet() }
    var playlists by remember { mutableStateOf<List<String>>(emptyList()) }
    var playlistContent by remember { mutableStateOf<List<MediaItem>>(emptyList()) }
    LaunchedEffect(tab, refresh, activePlaylist) {
        withContext(Dispatchers.IO) {
            val dao = Store.db(activity).dao()
            val h = dao.history()
            val p = dao.playlists()
            val entries =
                activePlaylist
                    ?.let { plName ->
                        val list = dao.entries(plName).map { row ->
                            val openedItem = Library.opened(activity, Uri.parse(row.uri))
                            val cleanTitle = if (row.title.contains(" • ")) row.title.substringBefore(" • ") else row.title
                            val cleanArtist = if (row.title.contains(" • ")) row.title.substringAfter(" • ") else openedItem.artist
                            openedItem.copy(title = cleanTitle, artist = cleanArtist, folder = plName)
                        }
                        list
                    }
                    .orEmpty()
            withContext(Dispatchers.Main) {
                history = h
                playlists = p
                playlistContent = entries
            }
        }
    }
    LaunchedEffect(activePlaylist) {
        val plName = activePlaylist ?: return@LaunchedEffect
        withContext(Dispatchers.IO) {
            val list = Store.db(activity).dao().entries(plName).map { row ->
                val openedItem = Library.opened(activity, Uri.parse(row.uri))
                val cleanTitle = if (row.title.contains(" • ")) row.title.substringBefore(" • ") else row.title
                val cleanArtist = if (row.title.contains(" • ")) row.title.substringAfter(" • ") else openedItem.artist
                openedItem.copy(title = cleanTitle, artist = cleanArtist, folder = plName)
            }
            val plCover = Store.prefs(activity).getString("playlist_cover_$plName", null)
            var anyUpdated = false
            for (itm in list) {
                if (!kotlinx.coroutines.currentCoroutineContext().isActive) break
                if (itm.uri.startsWith("resolve://spotify/")) {
                    val meta = TrackArtworkStore.findMeta(activity, itm.uri, itm.title)
                    val isPlCover = plCover != null && meta?.thumbUrl == plCover
                    val needsArt = meta?.localCoverPath.isNullOrBlank() ||
                            meta?.thumbUrl.isNullOrBlank() ||
                            isPlCover ||
                            meta?.thumbUrl?.startsWith("spotify_track://") == true
                    if (needsArt) {
                        val tokens = itm.uri.removePrefix("resolve://spotify/").split("::")
                        val trId = if (tokens.size >= 3 && tokens[0].length in 20..24) tokens[0] else ""
                        val resolved = if (trId.isNotBlank()) SpotifyClient.resolveTrackThumbnail(trId) else null
                        val individualThumb = resolved ?: runCatching {
                            JioSaavnClient.searchSongs("${itm.title} ${itm.artist}").firstOrNull { it.thumbUrl.isNotBlank() }?.thumbUrl
                                ?: YtMusicClient.searchSongs("${itm.title} ${itm.artist}").firstOrNull { it.thumbUrl.isNotBlank() }?.thumbUrl
                        }.getOrNull()
                        if (!individualThumb.isNullOrBlank()) {
                            TrackArtworkStore.saveMeta(activity, itm.uri, itm.title, itm.artist, individualThumb)
                            TrackArtworkStore.downloadAndCacheCover(activity, itm.uri, itm.title, itm.artist, individualThumb, forceOverwrite = true)
                            anyUpdated = true
                        }
                    }
                }
            }
            if (anyUpdated) Library.bumpThumbnailRevision()
        }
    }
    BackHandler(enabled = !activity.showPlayer && activity.activeBrowserUrl == null) {
        when {
            selected.isNotEmpty() -> {
                lastBackExitPressMs = 0L
                selected = emptySet()
            }
            searching -> {
                lastBackExitPressMs = 0L
                onSearchingChange(false)
                onSearchChange("")
            }
            folder != null -> {
                lastBackExitPressMs = 0L
                lastFolderNavTime = android.os.SystemClock.uptimeMillis()
                onFolderChange(null)
            }
            activePlaylist != null -> {
                lastBackExitPressMs = 0L
                lastFolderNavTime = android.os.SystemClock.uptimeMillis()
                onActivePlaylistChange(null)
                navigateToTab("Library", addHistory = false)
            }
            else -> {
                val (action, nextExitMs) = TabBackNavigator.resolveRootBackAction(
                    currentTab = tab,
                    tabHistory = tabHistory,
                    lastBackExitPressMs = lastBackExitPressMs,
                    nowMs = android.os.SystemClock.uptimeMillis(),
                )
                lastBackExitPressMs = nextExitMs
                when (action) {
                    is TabBackNavigator.BackAction.SwitchTab -> onTabChange(action.targetTab)
                    TabBackNavigator.BackAction.ShowExitPrompt -> activity.toast("Press back again to exit")
                    TabBackNavigator.BackAction.ExitApp -> activity.finish()
                }
            }
        }
    }
    val hidden = remember(tab, refresh) { Store.prefs(activity).getStringSet("hidden", emptySet()).orEmpty() }
    val raw = remember(tab, folder, activePlaylist, activity.audios, activity.videos, history, playlistContent, hidden) {
        when (tab) {
            "Audio" -> activity.audios.filter { !it.folder.contains("MSPlayer", ignoreCase = true) && !it.uri.contains("MSPlayer", ignoreCase = true) && !it.folder.contains("Mica", ignoreCase = true) && !it.uri.contains("Mica", ignoreCase = true) && !it.uri.startsWith(AudioDownloadManager.getDownloadDir().absolutePath) }
            "History" -> history.map { saved ->
                (activity.audios + activity.videos).firstOrNull { it.uri == saved.uri }
                    ?: run {
                        val meta = TrackArtworkStore.findMeta(activity, saved.uri, saved.title)
                        val cleanTitle = if (saved.title.contains(" • ")) saved.title.substringBefore(" • ") else saved.title
                        val cleanArtist = if (saved.title.contains(" • ")) saved.title.substringAfter(" • ") else (meta?.artist ?: "")
                        val isAudio = PlaybackRules.audioFile(null, saved.title) ||
                                      PlaybackRules.audioFile(null, Uri.parse(saved.uri).lastPathSegment ?: "") ||
                                      saved.uri.startsWith("resolve://") ||
                                      saved.uri.startsWith("saavn_") ||
                                      saved.uri.startsWith("yt_")
                        MediaItem(
                            uri = saved.uri,
                            title = cleanTitle.ifBlank { saved.title },
                            artist = cleanArtist,
                            folder = if (PlaybackRules.isStreamUrl(saved.uri)) "Network Streams" else "Opened files",
                            duration = saved.position,
                            audio = isAudio,
                            thumbUri = meta?.thumbUrl
                        )
                    }
            }
            "Playlists" -> playlistContent
            else ->
                activity.videos.filter {
                    it.folder !in hidden && (folder == null || it.folder == folder)
                }
        }
    }
    val filtered = remember(raw, search) {
        raw.filter {
            search.isBlank() || it.title.contains(search, true) || it.folder.contains(search, true)
        }
    }
    val items = remember(filtered, sort) {
        when (sort) {
            "Date" -> filtered.sortedByDescending { it.added }
            "Size" -> filtered.sortedByDescending { it.size }
            "Duration" -> filtered.sortedByDescending { it.duration }
            else -> filtered.sortedBy { it.title.lowercase() }
        }
    }
    fun play(item: MediaItem, playQueue: List<MediaItem> = items) {
        val now = android.os.SystemClock.uptimeMillis()
        if (now - lastFolderNavTime >= 220L) {
            val current = service?.state?.value?.item
            if (item.audio && current?.uri == item.uri) {
                activity.showPlayer = true
                return
            }
            val finalItem = if (activePlaylist != null && item.folder != activePlaylist) item.copy(folder = activePlaylist) else item
            val finalQueue = if (activePlaylist != null) playQueue.map { if (it.folder != activePlaylist) it.copy(folder = activePlaylist) else it } else playQueue
            activity.startMedia(finalQueue, finalItem)
        }
    }
    fun overflow(item: MediaItem, action: String) {
        when (action) {
            "Details" -> detail = item
            "Playlist" -> {
                playlistItems = listOf(item)
                playlistDialog = true
            }
            "Share" ->
                runCatching {
                        activity.startActivity(
                            Intent.createChooser(
                                Intent(Intent.ACTION_SEND)
                                    .setType(if (item.audio) "audio/*" else "video/*")
                                    .putExtra(Intent.EXTRA_STREAM, Uri.parse(item.uri))
                                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
                                "Share media",
                            )
                        )
                    }
                    .onFailure { activity.toast("No app can share this file.") }
            "Remove" ->
                scope.launch {
                    withContext(Dispatchers.IO) {
                        Store.db(activity).dao().remove(activePlaylist ?: "", item.uri)
                    }
                    onBumpRefresh()
                }
            "Delete" -> deleteTarget = item
        }
    }
    val palette = LocalAppPalette.current
    val glassEnabled = palette.isGlass
    val showContinueWatching = remember(refresh, palette.mode) { Store.continueWatchingEnabled(activity) }
    val listBottomPad = 124.dp
    CompositionLocalProvider(LocalActivePlayingItem provides state.item) {
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize()) {
            LiquidGlassBackdropBackground(glassEnabled, mode = palette.mode)
            Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.systemBars.only(WindowInsetsSides.Vertical))) {
                if (tab != "Online") {
                Row(
                    Modifier.fillMaxWidth().padding(start = 16.dp, end = 6.dp, top = 4.dp, bottom = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (folder != null || activePlaylist != null) {
                        val backSrc = remember { MutableInteractionSource() }
                        IconButton(
                            onClick = {
                                onFolderChange(null)
                                if (activePlaylist != null) {
                                    onActivePlaylistChange(null)
                                    onTabChange("Library")
                                }
                            },
                            interactionSource = backSrc,
                            modifier = Modifier.size(38.dp).iosLiquidPress(backSrc, scaleDown = 0.88f),
                        ) {
                            Icon(Icons.Default.ArrowBack, "Back", tint = palette.textPrimary)
                        }
                    }
                    if (searching)
                        OutlinedTextField(
                            search,
                            { next ->
                                val trimmed = next.trim()
                                if ((trimmed.contains("youtube.com", ignoreCase = true) || trimmed.contains("youtu.be", ignoreCase = true)) &&
                                    !trimmed.contains("music.youtube.com", ignoreCase = true) &&
                                    trimmed.contains("/")
                                ) {
                                    onSearchingChange(false)
                                    onSearchChange("")
                                    val targetUrl = if (trimmed.startsWith("http", ignoreCase = true)) trimmed else "https://$trimmed"
                                    activity.openBrowser(targetUrl, "YouTube")
                                } else {
                                    onSearchChange(next)
                                }
                            },
                            Modifier.weight(1f),
                            singleLine = true,
                            placeholder = { Text("Search") },
                            trailingIcon = {
                                IconButton(
                                    onClick = {
                                        onSearchingChange(false)
                                        onSearchChange("")
                                    }
                                ) {
                                    Icon(Icons.Default.Close, "Close search")
                                }
                            },
                        )
                    else
                        Text(
                            if (selected.isNotEmpty()) "${selected.size} selected"
                            else folder?.substringAfterLast('/') ?: activePlaylist ?: tab,
                            color = palette.textPrimary,
                            fontSize = 21.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    if (selected.isNotEmpty()) {
                        IconButton(
                            onClick = {
                                playlistItems = items.filter { it.uri in selected }
                                playlistDialog = true
                            },
                            modifier = Modifier.size(40.dp),
                        ) {
                            Icon(Icons.Default.PlaylistAdd, "Add selected to playlist", tint = palette.textPrimary)
                        }
                        IconButton(
                            onClick = {
                                activity.startMedia(
                                    items.filter { it.uri in selected },
                                    items.first { it.uri in selected },
                                )
                                selected = emptySet()
                            },
                            modifier = Modifier.size(40.dp),
                        ) {
                            Icon(Icons.Default.PlayArrow, "Play selected", tint = palette.textPrimary)
                        }
                        IconButton(
                            onClick = { deleteSelectedDialog = true },
                            modifier = Modifier.size(40.dp),
                        ) {
                            Icon(Icons.Default.DeleteOutline, "Delete selected", tint = Color(0xFFE53935))
                        }
                        IconButton(onClick = { selected = emptySet() }, modifier = Modifier.size(40.dp)) {
                            Icon(Icons.Default.Close, "Clear selection", tint = palette.textPrimary)
                        }
                    } else if (tab != "Settings") {
                        IconButton(onClick = { onSearchingChange(true) }, modifier = Modifier.size(40.dp)) {
                            Icon(Icons.Default.Search, "Search", tint = palette.textPrimary, modifier = Modifier.size(21.dp))
                        }
                        Box {
                            IconButton(onClick = { sortMenu = true }, modifier = Modifier.size(40.dp)) {
                                Icon(Icons.Default.MoreVert, "Library options", tint = palette.textPrimary, modifier = Modifier.size(21.dp))
                            }
                            LiquidGlassPopupMenu(expanded = sortMenu, onDismissRequest = { sortMenu = false }) {
                                listOf("Name", "Date", "Size", "Duration").forEach { label ->
                                    LiquidGlassPopupMenuItem(
                                        text = {
                                            Text(
                                                "Sort by $label",
                                                color = if (sort == label) palette.accent else palette.textPrimary,
                                                fontWeight = if (sort == label) FontWeight.SemiBold else FontWeight.Normal,
                                            )
                                        },
                                        trailingIcon = if (sort == label) {
                                            { Icon(Icons.Default.Check, null, tint = palette.accent, modifier = Modifier.size(16.dp)) }
                                        } else null,
                                        onClick = {
                                            onSortChange(label)
                                            sortMenu = false
                                        },
                                    )
                                }
                                HorizontalDivider(Modifier.padding(vertical = 4.dp), color = palette.divider)
                                val currentPl = activePlaylist
                                if (currentPl != null) {
                                    LiquidGlassPopupMenuItem(
                                        text = { Text("Rename") },
                                        leadingIcon = { Icon(Icons.Rounded.Edit, null, tint = palette.accent, modifier = Modifier.size(18.dp)) },
                                        onClick = {
                                            sortMenu = false
                                            renameActivePlaylistText = currentPl
                                            renameActivePlaylistDialog = true
                                        },
                                    )
                                    LiquidGlassPopupMenuItem(
                                        text = { Text("Change thumbnail") },
                                        leadingIcon = { Icon(Icons.Rounded.Image, null, tint = palette.accent, modifier = Modifier.size(18.dp)) },
                                        onClick = {
                                            sortMenu = false
                                            activePlaylistThumbPicker.launch("image/*")
                                        },
                                    )
                                    LiquidGlassPopupMenuItem(
                                        text = { Text("Share MICA playlist") },
                                        leadingIcon = { Icon(Icons.Rounded.Share, null, tint = palette.accent, modifier = Modifier.size(18.dp)) },
                                        onClick = {
                                            sortMenu = false
                                            activity.toast("Creating shareable link...")
                                            scope.launch(Dispatchers.IO) {
                                                val entries = Store.db(activity).dao().entries(currentPl)
                                                val shareBody = buildMicaPlaylistShareBody(currentPl, entries)
                                                withContext(Dispatchers.Main) {
                                                    runCatching {
                                                        activity.startActivity(
                                                            Intent.createChooser(
                                                                Intent(Intent.ACTION_SEND)
                                                                    .setType("text/plain")
                                                                    .putExtra(Intent.EXTRA_SUBJECT, "MICA Playlist: $currentPl")
                                                                    .putExtra(Intent.EXTRA_TEXT, shareBody),
                                                                "Share MICA Playlist",
                                                            )
                                                        )
                                                    }
                                                }
                                            }
                                        },
                                    )
                                    HorizontalDivider(Modifier.padding(vertical = 4.dp), color = palette.divider)
                                    LiquidGlassPopupMenuItem(
                                        text = { Text("Delete", color = Color(0xFFE53935), fontWeight = FontWeight.Medium) },
                                        leadingIcon = { Icon(Icons.Rounded.DeleteOutline, null, tint = Color(0xFFE53935), modifier = Modifier.size(18.dp)) },
                                        onClick = {
                                            sortMenu = false
                                            deleteActivePlaylistDialog = true
                                        },
                                    )
                                } else {
                                    LiquidGlassPopupMenuItem(
                                        text = { Text("Stream URL") },
                                        leadingIcon = { Icon(Icons.Default.CloudQueue, null, tint = palette.accentSecondary, modifier = Modifier.size(18.dp)) },
                                        onClick = {
                                            onStreamDialogChange(true)
                                            sortMenu = false
                                        },
                                    )
                                    LiquidGlassPopupMenuItem(
                                        text = { Text("Rescan") },
                                        leadingIcon = { Icon(Icons.Default.Refresh, null, tint = palette.textPrimary, modifier = Modifier.size(18.dp)) },
                                        onClick = {
                                            activity.reload(forceScan = true)
                                            onBumpRefresh()
                                            sortMenu = false
                                        },
                                    )
                                    LiquidGlassPopupMenuItem(
                                        text = { Text("Open file") },
                                        leadingIcon = { Icon(Icons.Default.FileOpen, null, tint = palette.textPrimary, modifier = Modifier.size(18.dp)) },
                                        onClick = {
                                            activity.openFile.launch(arrayOf("*/*"))
                                            sortMenu = false
                                        },
                                    )
                                    LiquidGlassPopupMenuItem(
                                        text = { Text("Choose folder") },
                                        leadingIcon = { Icon(Icons.Default.FolderOpen, null, tint = palette.textPrimary, modifier = Modifier.size(18.dp)) },
                                        onClick = {
                                            activity.openFolder.launch(null)
                                            sortMenu = false
                                        },
                                    )
                                    LiquidGlassPopupMenuItem(
                                        text = { Text("Media permissions") },
                                        onClick = {
                                            activity.requestAccess()
                                            sortMenu = false
                                        },
                                    )
                                    LiquidGlassPopupMenuItem(
                                        text = { Text("Exit", color = Color(0xFFE53935)) },
                                        onClick = { activity.closeApp() },
                                    )
                                }
                            }
                        }
                    }
                }
                }
                if (activity.scanning && !manualRefreshing) LinearProgressIndicator(Modifier.fillMaxWidth(), color = palette.accent)
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    AnimatedContent(
                        targetState = Triple(tab, folder, activePlaylist),
                        transitionSpec = {
                            val drillingIn = (initialState.second == null && targetState.second != null) ||
                                (initialState.third == null && targetState.third != null)
                            val drillingOut = (initialState.second != null && targetState.second == null) ||
                                (initialState.third != null && targetState.third == null)
                            fun dockIndexOf(t: String): Int = when (t) {
                                "Folders" -> 0
                                "Audio" -> 1
                                "Online" -> 2
                                "Library", "Playlists" -> 3
                                else -> 0
                            }
                            when {
                                drillingIn ->
                                    (slideInHorizontally(tween(220, easing = FastOutSlowInEasing)) { it } + fadeIn(tween(180))) togetherWith
                                        (slideOutHorizontally(tween(200, easing = FastOutSlowInEasing)) { -it / 3 } + fadeOut(tween(140)))
                                drillingOut ->
                                    (slideInHorizontally(tween(220, easing = FastOutSlowInEasing)) { -it / 3 } + fadeIn(tween(180))) togetherWith
                                        (slideOutHorizontally(tween(200, easing = FastOutSlowInEasing)) { it } + fadeOut(tween(140)))
                                initialState.first != targetState.first -> {
                                    val dir = if (dockIndexOf(targetState.first) >= dockIndexOf(initialState.first)) 1 else -1
                                    (fadeIn(tween(180)) +
                                        slideInHorizontally(tween(210, easing = FastOutSlowInEasing)) { (it * 0.08f * dir).roundToInt() } +
                                        scaleIn(initialScale = 0.985f, animationSpec = tween(210))) togetherWith
                                        (fadeOut(tween(120)) +
                                            slideOutHorizontally(tween(150, easing = FastOutSlowInEasing)) { (-it * 0.06f * dir).roundToInt() })
                                }
                                else -> fadeIn(tween(110)) togetherWith fadeOut(tween(90))
                            }
                        },
                        label = "libraryContentTransition",
                    ) { (curTab, curFolder, curPlaylist) ->
                        val curRaw = when (curTab) {
                            "Audio" -> activity.audios.filter {
                                !Library.isExcludedNonMusicAudio(uri = it.uri, title = it.title, folder = it.folder) &&
                                    !it.folder.contains("MSPlayer", ignoreCase = true) &&
                                    !it.uri.contains("MSPlayer", ignoreCase = true) &&
                                    !it.folder.contains("Mica", ignoreCase = true) &&
                                    !it.uri.contains("Mica", ignoreCase = true) &&
                                    !it.uri.startsWith(AudioDownloadManager.getDownloadDir().absolutePath)
                            }
                            "History" -> history.map { saved ->
                                (activity.audios + activity.videos).firstOrNull { it.uri == saved.uri }
                                    ?: run {
                                        val meta = TrackArtworkStore.findMeta(activity, saved.uri, saved.title)
                                        val cleanTitle = if (saved.title.contains(" • ")) saved.title.substringBefore(" • ") else saved.title
                                        val cleanArtist = if (saved.title.contains(" • ")) saved.title.substringAfter(" • ") else (meta?.artist ?: "")
                                        val isAudio = PlaybackRules.audioFile(null, saved.title) ||
                                                      PlaybackRules.audioFile(null, Uri.parse(saved.uri).lastPathSegment ?: "") ||
                                                      saved.uri.startsWith("resolve://") ||
                                                      saved.uri.startsWith("saavn_") ||
                                                      saved.uri.startsWith("yt_")
                                        MediaItem(
                                            uri = saved.uri,
                                            title = cleanTitle.ifBlank { saved.title },
                                            artist = cleanArtist,
                                            folder = if (PlaybackRules.isStreamUrl(saved.uri)) "Network Streams" else "Opened files",
                                            duration = saved.position,
                                            audio = isAudio,
                                            thumbUri = meta?.thumbUrl
                                        )
                                    }
                            }
                            "Playlists" -> playlistContent
                            else ->
                                activity.videos.filter {
                                    it.folder !in hidden && (curFolder == null || it.folder == curFolder)
                                }
                        }
                        val curFiltered = remember(curRaw, search) {
                            curRaw.filter {
                                search.isBlank() || it.title.contains(search, true) || it.folder.contains(search, true)
                            }
                        }
                        val curItems = remember(curFiltered, sort) {
                            when (sort) {
                                "Date" -> curFiltered.sortedByDescending { it.added }
                                "Size" -> curFiltered.sortedByDescending { it.size }
                                "Duration" -> curFiltered.sortedByDescending { it.duration }
                                else -> curFiltered.sortedBy { it.title.lowercase() }
                            }
                        }
                        if (curTab == "Settings") {
                            SettingsScreen(activity, onSettingsChanged = { onBumpRefresh() })
                        } else {
                            val pullState = rememberPullToRefreshState()
                            val pullHaptics = LocalHapticFeedback.current
                            val pullDensity = LocalDensity.current
                            var pullHapticFired by remember { mutableStateOf(false) }
                            LaunchedEffect(activity.scanning, activity.onlineRefreshing) {
                                if (!activity.scanning && !activity.onlineRefreshing && manualRefreshing) {
                                    manualRefreshing = false
                                    runCatching { pullState.animateToHidden() }
                                    onBumpRefresh()
                                }
                            }
                            LaunchedEffect(pullState.distanceFraction) {
                                if (pullState.distanceFraction >= 1f && !pullHapticFired) {
                                    pullHapticFired = true
                                    pullHaptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                } else if (pullState.distanceFraction < 0.8f) {
                                    pullHapticFired = false
                                }
                            }
                            val pullOffsetPx = with(pullDensity) {
                                ((pullState.distanceFraction.coerceIn(0f, 1.35f)) * 44.dp.toPx()).roundToInt()
                            }
                            Box(
                                Modifier
                                    .fillMaxSize()
                                    .clipToBounds()
                                    .pullToRefresh(
                                        isRefreshing = manualRefreshing && (activity.scanning || activity.onlineRefreshing),
                                        state = pullState,
                                        enabled = true,
                                        threshold = 34.dp,
                                        onRefresh = {
                                            manualRefreshing = true
                                            scope.launch {
                                                if (curTab == "Online") {
                                                    activity.onlineRefreshing = true
                                                    activity.onlineHardRefreshTrigger++
                                                    val startMs = android.os.SystemClock.elapsedRealtime()
                                                    while (activity.onlineRefreshing && (android.os.SystemClock.elapsedRealtime() - startMs) < 12_000L) {
                                                        kotlinx.coroutines.delay(100)
                                                    }
                                                    activity.onlineRefreshing = false
                                                    manualRefreshing = false
                                                    runCatching { pullState.animateToHidden() }
                                                } else {
                                                    activity.reload(forceScan = true)
                                                    activity.scanJob?.join()
                                                    manualRefreshing = false
                                                    runCatching { pullState.animateToHidden() }
                                                    onBumpRefresh()
                                                }
                                            }
                                        },
                                    )
                            ) {
                                Box(Modifier.fillMaxSize().offset { IntOffset(0, pullOffsetPx) }) {
                                val isAudioTab = (curTab == "Audio")
                                val isOnlineTab = (curTab == "Online")
                                val isLibraryTab = (curTab == "Library" || (curTab == "Playlists" && curPlaylist == null))
                                val isOtherTab = !isAudioTab && !isOnlineTab && !isLibraryTab
                                var visitedTabs by remember { mutableStateOf(setOf(curTab)) }
                                LaunchedEffect(curTab) {
                                    if (curTab !in visitedTabs) visitedTabs = visitedTabs + curTab
                                }
                                if (curTab == "Playlists" && curPlaylist == null) {
                                    LaunchedEffect(Unit) { onTabChange("Library") }
                                }
                                // Keep the 4 primary tabs composed after first visit so switching is instant GPU fade (no 200-350ms rebuild spike).
                                Box(Modifier.fillMaxSize()) {
                                    if ("Audio" in visitedTabs) {
                                        KeepAliveTabLayer(active = isAudioTab) {
                                            OnlineMusicScreen(
                                                activity = activity,
                                                service = service,
                                                palette = palette,
                                                glassEnabled = glassEnabled,
                                                bottomPadding = listBottomPad,
                                                onNavigateToTab = { onTabChange(it) },
                                            )
                                        }
                                    }
                                    if ("Online" in visitedTabs) {
                                        KeepAliveTabLayer(active = isOnlineTab) {
                                            SearchHubScreen(
                                                activity = activity,
                                                service = service,
                                                palette = palette,
                                                glassEnabled = glassEnabled,
                                                bottomPadding = listBottomPad,
                                                onNavigateToTab = { onTabChange(it) },
                                                onOpenBrowser = { url, title ->
                                                    activity.activeBrowserUrl = Pair(url, title)
                                                }
                                            )
                                        }
                                    }
                                    if ("Library" in visitedTabs || isLibraryTab) {
                                        KeepAliveTabLayer(active = isLibraryTab) {
                                            YourLibraryScreen(
                                                activity = activity,
                                                service = service,
                                                palette = palette,
                                                glassEnabled = glassEnabled,
                                                bottomPadding = listBottomPad,
                                                onOpenPlaylist = { name ->
                                                    navigateToTab("Playlists", addHistory = true)
                                                    onActivePlaylistChange(name)
                                                },
                                                onOpenMedia = { queue, item ->
                                                    activity.startMedia(queue.ifEmpty { listOf(item) }, item)
                                                },
                                                onNavigateToOnline = {
                                                    activity.savedOnlineCategory = "#trending"
                                                    activity.onlineCategoryTrigger++
                                                    navigateToTab("Audio", addHistory = true)
                                                },
                                            )
                                        }
                                    }
                                    if ("Folders" in visitedTabs || isOtherTab) {
                                        KeepAliveTabLayer(active = isOtherTab) {
                                            when {
                            curTab == "Folders" && curFolder == null && !searching -> {
                                val folders = remember(activity.videos, hidden, sort) {
                                    val allValidVideos = activity.videos.filter { it.folder !in hidden }
                                    val groups = allValidVideos.groupBy { it.folder }.map { MediaFolder(it.key, it.value) }
                                    when (sort) {
                                        "Size" -> groups.sortedByDescending { it.size }
                                        "Date" ->
                                            groups.sortedByDescending {
                                                it.items.maxOfOrNull { i -> i.added } ?: 0
                                            }
                                        "Duration" ->
                                            groups.sortedByDescending { it.items.sumOf { i -> i.duration } }
                                        else -> groups.sortedBy { it.name.lowercase() }
                                    }
                                }
                                val isScanningLib by Library.isScanning.collectAsState()
                                if (folders.isEmpty()) {
                                    if (activity.scanning || isScanningLib) {
                                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                                CircularProgressIndicator(color = palette.accent, modifier = Modifier.size(36.dp), strokeWidth = 3.dp)
                                                Spacer(Modifier.height(14.dp))
                                                Text("Scanning media library...", color = palette.textSecondary, fontSize = 15.sp)
                                            }
                                        }
                                    } else {
                                        AccessEmpty(activity)
                                    }
                                }
                                else {
                                    val continueHero = remember(history, activity.videos, hidden) {
                                        val byUri = activity.videos.associateBy { it.uri }
                                        history.firstNotNullOfOrNull { saved ->
                                            val candidate = byUri[saved.uri] ?: return@firstNotNullOfOrNull null
                                            if (!candidate.audio && candidate.folder !in hidden && !saved.watched && saved.position > 1500L) {
                                                saved to candidate
                                            } else null
                                        }
                                    }
                                    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = listBottomPad)) {
                                        if (Build.VERSION.SDK_INT >= 30 && !activity.hasAllFilesAccess()) {
                                            item(key = "all_files_banner") {
                                                AllFilesAccessBanner(onGrant = { activity.openAllFilesAccessSettings() })
                                            }
                                        }
                                        item(key = "quick_actions") {
                                            Row(
                                                Modifier.fillMaxWidth()
                                                    .padding(horizontal = 14.dp, vertical = 6.dp),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                QuickAction("Music", Icons.Default.Headphones) { navigateToTab("Audio") }
                                                QuickAction("Online", Icons.Default.Public) { navigateToTab("Online") }
                                                QuickAction("History", Icons.Default.History) { navigateToTab("History") }
                                                QuickAction("Stream", Icons.Default.CloudQueue) { onStreamDialogChange(true) }
                                                QuickAction("Settings", Icons.Default.Settings) { navigateToTab("Settings") }
                                            }
                                        }
                                        if (showContinueWatching && continueHero != null) {
                                            item(key = "continue_watching_hero") {
                                                val (savedHero, heroVideo) = continueHero
                                                val heroSrc = remember(heroVideo.uri) { MutableInteractionSource() }
                                                val totalDur = heroVideo.duration.coerceAtLeast(1L)
                                                val progressFraction = (savedHero.position.toFloat() / totalDur).coerceIn(0.02f, 0.99f)
                                                val remMs = (heroVideo.duration - savedHero.position).coerceAtLeast(0L)
                                                Box(
                                                    Modifier
                                                        .animateItem(placementSpec = MotionSpec.ItemPlacementSpring)
                                                        .fillMaxWidth()
                                                        .padding(horizontal = 14.dp, vertical = 6.dp)
                                                        .height(148.dp)
                                                        .iosLiquidPress(heroSrc, scaleDown = 0.97f, sheenAlpha = 0.14f)
                                                        .clip(RoundedCornerShape(22.dp))
                                                        .background(if (palette.isLight) Color.White.copy(alpha = 0.70f) else Color.White.copy(alpha = 0.08f))
                                                        .border(1.dp, Brush.linearGradient(listOf(Color.White.copy(alpha = 0.28f), Color.White.copy(alpha = 0.08f))), RoundedCornerShape(22.dp))
                                                        .clickable(interactionSource = heroSrc, indication = ripple()) {
                                                            play(heroVideo)
                                                        }
                                                ) {
                                                    Thumbnail(heroVideo, Modifier.fillMaxSize(), showDuration = false)
                                                    Box(
                                                        Modifier
                                                            .fillMaxSize()
                                                            .background(
                                                                Brush.verticalGradient(
                                                                    listOf(
                                                                        Color(0x2802050B),
                                                                        Color(0x9E040A15),
                                                                        Color(0xEB030710),
                                                                    )
                                                                )
                                                            )
                                                    )
                                                    Column(
                                                        Modifier
                                                            .fillMaxSize()
                                                            .padding(horizontal = 14.dp, vertical = 12.dp),
                                                        verticalArrangement = Arrangement.SpaceBetween,
                                                    ) {
                                                        Box(
                                                            Modifier
                                                                .clip(RoundedCornerShape(50))
                                                                .background(GlassTheme.CrystalCobalt.copy(alpha = 0.85f))
                                                                .padding(horizontal = 8.dp, vertical = 3.dp)
                                                        ) {
                                                            Text(
                                                                "CONTINUE WATCHING",
                                                                color = Color.White,
                                                                fontSize = 9.5.sp,
                                                                fontWeight = FontWeight.Bold,
                                                                letterSpacing = 0.6.sp,
                                                            )
                                                        }
                                                        Row(
                                                            Modifier.fillMaxWidth(),
                                                            verticalAlignment = Alignment.Bottom,
                                                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                                                        ) {
                                                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                                                Text(
                                                                    heroVideo.title.substringBeforeLast('.'),
                                                                    color = Color.White,
                                                                    fontSize = 15.5.sp,
                                                                    fontWeight = FontWeight.Bold,
                                                                    maxLines = 1,
                                                                    overflow = TextOverflow.Ellipsis,
                                                                )
                                                                Text(
                                                                    if (remMs > 0L) "${durationText(remMs)} left" else durationText(savedHero.position),
                                                                    color = Cyan,
                                                                    fontSize = 11.5.sp,
                                                                    fontWeight = FontWeight.Medium,
                                                                )
                                                                LinearProgressIndicator(
                                                                    progress = { progressFraction },
                                                                    modifier = Modifier
                                                                        .fillMaxWidth()
                                                                        .height(3.5.dp)
                                                                        .clip(RoundedCornerShape(2.dp)),
                                                                    color = Accent,
                                                                    trackColor = Color.White.copy(alpha = 0.22f),
                                                                )
                                                            }
                                                            Box(
                                                                Modifier
                                                                    .size(40.dp)
                                                                    .clip(CircleShape)
                                                                    .background(Color.White.copy(alpha = 0.20f))
                                                                    .border(1.dp, Color.White.copy(alpha = 0.55f), CircleShape),
                                                                contentAlignment = Alignment.Center,
                                                            ) {
                                                                Icon(Icons.Default.PlayArrow, "Resume ${heroVideo.title}", tint = Color.White, modifier = Modifier.size(24.dp))
                                                            }
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                        items(folders, key = { it.name }) { entry ->
                                            val folderSrc = remember { MutableInteractionSource() }
                                            val isCurrentFolder = entry.items.any { it.uri == state.item?.uri }
                                            Row(
                                                Modifier.fillMaxWidth()
                                                    .animateItem(placementSpec = MotionSpec.ItemPlacementSpring)
                                                    .let { base ->
                                                        when {
                                                            glassEnabled ->
                                                                base
                                                                    .padding(horizontal = 12.dp, vertical = 3.5.dp)
                                                                    .clip(RoundedCornerShape(18.dp))
                                                                    .background(
                                                                        if (isCurrentFolder) palette.accent.copy(alpha = 0.16f)
                                                                        else if (palette.isLight) Color.White.copy(alpha = 0.70f)
                                                                        else Color.White.copy(alpha = 0.06f)
                                                                    )
                                                                    .border(
                                                                        0.8.dp,
                                                                        if (isCurrentFolder) Brush.linearGradient(listOf(palette.accent, palette.accentSecondary))
                                                                        else Brush.linearGradient(listOf(Color.White.copy(alpha = 0.22f), Color.White.copy(alpha = 0.06f))),
                                                                        RoundedCornerShape(18.dp)
                                                                    )
                                                            palette.isLight ->
                                                                base
                                                                    .padding(horizontal = 12.dp, vertical = 3.5.dp)
                                                                    .clip(RoundedCornerShape(16.dp))
                                                                    .background(
                                                                        if (isCurrentFolder) palette.accent.copy(alpha = 0.12f) else palette.cardFallback,
                                                                        RoundedCornerShape(16.dp),
                                                                    )
                                                                    .border(1.dp, palette.cardBorder, RoundedCornerShape(16.dp))
                                                            else ->
                                                                base
                                                                    .padding(horizontal = 12.dp, vertical = 3.5.dp)
                                                                    .clip(RoundedCornerShape(16.dp))
                                                                    .background(
                                                                        if (isCurrentFolder) palette.accent.copy(alpha = 0.18f) else Color(0xFF16181D),
                                                                        RoundedCornerShape(16.dp),
                                                                    )
                                                                    .border(0.8.dp, if (isCurrentFolder) palette.accent.copy(alpha = 0.5f) else Color(0xFF262A34), RoundedCornerShape(16.dp))
                                                        }
                                                    }
                                                    .iosLiquidPress(folderSrc, scaleDown = 0.98f, sheenAlpha = 0.10f)
                                                    .combinedClickable(
                                                        interactionSource = folderSrc,
                                                        indication = ripple(),
                                                        onClick = {
                                                            val now = android.os.SystemClock.uptimeMillis()
                                                            if (now - lastFolderNavTime >= 650L) {
                                                                lastFolderNavTime = now
                                                                onFolderChange(entry.name)
                                                            }
                                                        },
                                                        onLongClick = { folderAction = entry.name },
                                                    )
                                                    .padding(
                                                        horizontal = 12.dp,
                                                        vertical = 9.dp,
                                                    ),
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                Box(Modifier.width(56.dp).height(44.dp)) {
                                                    FolderThumbnail(entry, Modifier.fillMaxSize())
                                                }
                                                Column(Modifier.padding(start = 14.dp).weight(1f)) {
                                                    Text(
                                                        entry.name.substringAfterLast('/'),
                                                        fontSize = 15.5.sp,
                                                        fontWeight = FontWeight.Medium,
                                                        color = if (isCurrentFolder) palette.accent else palette.textPrimary,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                    )
                                                    Row(
                                                        Modifier.padding(top = 2.dp),
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                    ) {
                                                        Text(
                                                            "${entry.items.size} ${if (entry.items.size == 1) "video" else "videos"}",
                                                            fontSize = 12.sp,
                                                            color = palette.textSecondary,
                                                        )
                                                        Text(
                                                            sizeText(entry.size),
                                                            color = palette.chipText,
                                                            fontSize = 10.5.sp,
                                                            lineHeight = 12.sp,
                                                            maxLines = 1,
                                                            softWrap = false,
                                                            modifier = Modifier
                                                                .clip(RoundedCornerShape(4.dp))
                                                                .background(palette.chipBackground)
                                                                .padding(horizontal = 5.dp, vertical = 1.dp),
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                            curItems.isEmpty() ->
                                if (curTab == "Audio") AccessEmpty(activity)
                                else
                                    EmptyLibrary(
                                        "No media here",
                                        if (searching) "Try a different search."
                                        else "Open a file or choose a folder from the menu.",
                                        Icons.Default.VideoLibrary,
                                    )
                            grid ->
                                LazyVerticalGrid(
                                    modifier = Modifier.fillMaxSize(),
                                    columns = GridCells.Adaptive(160.dp),
                                    contentPadding = PaddingValues(12.dp, 0.dp, 12.dp, listBottomPad),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(16.dp),
                                ) {
                                    items(curItems, key = { it.uri }) { item ->
                                        MediaTile(
                                            item,
                                            item.uri in selected,
                                            {
                                                val now = android.os.SystemClock.uptimeMillis()
                                                if (now - lastFolderNavTime >= 650L) {
                                                    if (selected.isEmpty()) play(item, curItems)
                                                    else selected = selected.toggle(item.uri)
                                                }
                                            },
                                            { selected = selected.toggle(item.uri) },
                                            { overflow(item, it) },
                                            curPlaylist != null,
                                            modifier = Modifier.animateItem(placementSpec = MotionSpec.ItemPlacementSpring),
                                        )
                                    }
                                }
                            else ->
                                LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = listBottomPad)) {
                                    if (curTab == "History" && curItems.isNotEmpty()) {
                                        item(key = "history_header") {
                                            Row(
                                                Modifier
                                                    .fillMaxWidth()
                                                    .padding(horizontal = 14.dp, vertical = 6.dp),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    "Recently Watched & Played (${curItems.size})",
                                                    color = palette.textSecondary,
                                                    fontSize = 13.sp,
                                                    fontWeight = FontWeight.Medium
                                                )
                                                Row(
                                                    Modifier
                                                        .clip(RoundedCornerShape(12.dp))
                                                        .background(Color(0x22EF4444))
                                                        .clickable { showClearHistoryDialog = true }
                                                        .padding(horizontal = 10.dp, vertical = 5.dp),
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    Icon(Icons.Rounded.DeleteSweep, "Clear History", tint = Color(0xFFEF4444), modifier = Modifier.size(16.dp))
                                                    Spacer(Modifier.width(4.dp))
                                                    Text("Clear", color = Color(0xFFEF4444), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                                }
                                            }
                                        }
                                    }
                                    if (curTab == "History" && curItems.isEmpty()) {
                                        item(key = "history_empty") {
                                            Box(Modifier.fillMaxWidth().padding(top = 80.dp), contentAlignment = Alignment.Center) {
                                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                                    Icon(Icons.Rounded.History, null, tint = palette.textSecondary.copy(alpha = 0.4f), modifier = Modifier.size(48.dp))
                                                    Spacer(Modifier.height(10.dp))
                                                    Text("No watch or listening history yet", color = palette.textSecondary, fontSize = 14.sp)
                                                }
                                            }
                                        }
                                    }
                                    items(curItems, key = { it.uri }) { item ->
                                        MediaRow(
                                            item,
                                            item.uri in historyUris,
                                            item.uri in selected,
                                            {
                                                val now = android.os.SystemClock.uptimeMillis()
                                                if (now - lastFolderNavTime >= 650L) {
                                                    if (selected.isEmpty()) play(item, curItems)
                                                    else selected = selected.toggle(item.uri)
                                                }
                                            },
                                            { selected = selected.toggle(item.uri) },
                                            { overflow(item, it) },
                                            curPlaylist != null,
                                            modifier = Modifier.animateItem(placementSpec = MotionSpec.ItemPlacementSpring),
                                            showNewBadge = curPlaylist == null,
                                            showMenu = curPlaylist == null,
                                        )
                                    }
                                }
                        }
                                        }
                                    }
                                }
                                }
                                PullToRefreshDefaults.Indicator(
                                    state = pullState,
                                    isRefreshing = manualRefreshing && (activity.scanning || activity.onlineRefreshing),
                                    modifier = Modifier.align(Alignment.TopCenter),
                                    color = palette.accent,
                                    containerColor = if (palette.isLight) Color.White else Color(0xFF141C28),
                                )
                            }
                        }
                    }
                    activity.libraryError?.let {
                        Text(
                            it,
                            color = if (palette.isLight) Color(0xFFC62828) else Color(0xFFFFB4AB),
                            modifier = Modifier.align(Alignment.BottomStart).padding(12.dp),
                        )
                    }
                }
            }
        }
        val showResumeFab = (folder != null || activePlaylist != null) && state.item?.audio != true && tab != "Settings" && tab != "Online" && tab != "Library" &&
            !(tab == "Playlists" && activePlaylist == null) &&
            (activity.videos.isNotEmpty() || state.item != null)
        val isImeOpen = WindowInsets.isImeVisible
        if (showResumeFab && !isImeOpen) {
            val fabSrc = remember { MutableInteractionSource() }
            val fabClick = {
                val current = state.item
                if (current != null) {
                    activity.showPlayer = true
                    activity.immersive(!current.audio)
                } else {
                    val last =
                        history.firstOrNull()?.let { h ->
                            (activity.videos + activity.audios).find { it.uri == h.uri }
                        }
                    val first = last ?: items.firstOrNull()
                    if (first != null) play(first)
                }
            }
            if (glassEnabled) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .navigationBarsPadding()
                        .padding(end = 16.dp, bottom = 82.dp)
                        .size(54.dp)
                        .iosLiquidPress(fabSrc, scaleDown = 0.89f, sheenAlpha = 0.22f)
                        .graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }
                    .liquidGlassSurface(
                            backdrop = null,
                            enabled = true,
                            shape = CircleShape,
                            tint = Accent.copy(alpha = 0.78f),
                            refractionHeight = 8.dp,
                            refractionAmount = 12.dp,
                        )
                        .clickable(interactionSource = fabSrc, indication = null, onClick = fabClick),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Default.PlayArrow,
                        "Resume playback",
                        tint = Color.White,
                        modifier = Modifier.size(32.dp),
                    )
                }
            } else {
                FloatingActionButton(
                    onClick = fabClick,
                    interactionSource = fabSrc,
                    containerColor = palette.accent,
                    contentColor = Color.White,
                    shape = CircleShape,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .navigationBarsPadding()
                        .padding(end = 16.dp, bottom = 84.dp)
                        .size(54.dp)
                        .iosLiquidPress(fabSrc, scaleDown = 0.90f),
                ) {
                    Icon(
                        Icons.Default.PlayArrow,
                        "Resume playback",
                        modifier = Modifier.size(32.dp),
                    )
                }
            }
        }
        if (state.item?.audio == true && service != null && !isImeOpen) {
            val miniSrc = remember { MutableInteractionSource() }
            val morphModifier = with(sharedTransitionScope) {
                Modifier.sharedBounds(
                    sharedContentState = rememberSharedContentState("mini_to_music"),
                    animatedVisibilityScope = animatedVisibilityScope,
                    boundsTransform = { _, _ -> MotionSpec.MorphRectSpring },
                )
            }
            Row(
                Modifier.align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 82.dp)
                    .fillMaxWidth()
                    .then(morphModifier)
                    .iosLiquidPress(miniSrc, scaleDown = 0.96f, sheenAlpha = 0.14f)
                    .let {
                        when {
                            glassEnabled ->
                                it.liquidGlassSurface(
                                    backdrop = null,
                                    enabled = true,
                                    shape = RoundedCornerShape(20.dp),
                                    tint = if (palette.isLight) Color(0xE8FFFFFF) else Color(0xD80E1726),
                                    blurRadius = 10.dp,
                                    refractionHeight = 8.dp,
                                    refractionAmount = 12.dp,
                                    chromaticAberration = false,
                                    isLight = palette.isLight,
                                )
                            palette.isLight ->
                                it
                                    .clip(RoundedCornerShape(18.dp))
                                    .background(palette.surface, RoundedCornerShape(18.dp))
                                    .border(1.dp, palette.cardBorder, RoundedCornerShape(18.dp))
                            else ->
                                it
                                    .clip(RoundedCornerShape(18.dp))
                                    .background(Color(0xFF16181D), RoundedCornerShape(18.dp))
                                    .border(0.8.dp, Color(0xFF262A34), RoundedCornerShape(18.dp))
                        }
                    }
                    .clickable(interactionSource = miniSrc, indication = ripple()) {
                        activity.showPlayer = true
                        activity.immersive(false)
                    }
                    .padding(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // Rounded Square Thumbnail (NO SPINNING DISC - Matching Screenshot_20261117_054325.jpg)
                var localThumb by remember(state.item?.uri, state.item?.thumbUri) { mutableStateOf<android.graphics.Bitmap?>(null) }
                val context = LocalContext.current
                LaunchedEffect(state.item?.uri, state.item?.thumbUri) {
                    val itm = state.item ?: return@LaunchedEffect
                    withContext(Dispatchers.IO) {
                        val directBmp = if (!itm.thumbUri.isNullOrBlank()) {
                            val path = when {
                                itm.thumbUri!!.startsWith("file://") -> itm.thumbUri!!.removePrefix("file://")
                                itm.thumbUri!!.startsWith("/") -> itm.thumbUri
                                else -> null
                            }
                            path?.let { java.io.File(it) }?.takeIf { it.exists() && it.canRead() }?.let {
                                android.graphics.BitmapFactory.decodeFile(it.absolutePath)
                            }
                        } else null

                        val bmp = directBmp
                            ?: Library.thumbnail(context, itm)
                            ?: TrackArtworkStore.findMeta(context, itm.uri, itm.title)?.let { meta ->
                                if (meta.localCoverPath.isNotBlank()) android.graphics.BitmapFactory.decodeFile(meta.localCoverPath)
                                else null
                            }
                        withContext(Dispatchers.Main) { localThumb = bmp }
                    }
                }
                val remoteBmp = rememberRemoteBitmap(state.item?.thumbUri)
                val thumbBmp = remoteBmp ?: localThumb
                Box(
                    Modifier
                        .size(46.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (palette.isLight) Color(0xFFE0F2FE) else Color(0xFF222B38)),
                    contentAlignment = Alignment.Center
                ) {
                    if (thumbBmp != null) {
                        Image(thumbBmp.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    } else {
                        Icon(Icons.Default.MusicNote, null, tint = palette.accent, modifier = Modifier.size(24.dp))
                    }
                }
                Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            state.item?.title ?: "Unknown",
                            color = palette.textPrimary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (state.playing) {
                            Spacer(Modifier.width(6.dp))
                            PlayingAudioWaveBars(
                                modifier = Modifier.height(14.dp),
                                barCount = 4,
                                color = palette.accent,
                                isAnimating = true,
                            )
                        }
                    }
                    Text(
                        state.item?.artist?.ifBlank { "MICA" } ?: "MICA",
                        color = palette.textSecondary,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                IconButton(onClick = { service.toggle() }) {
                    Icon(if (state.playing) Icons.Default.Pause else Icons.Default.PlayArrow, "Play or pause", tint = palette.textPrimary, modifier = Modifier.size(26.dp))
                }
                IconButton(onClick = { service.next() }) {
                    Icon(Icons.Default.SkipNext, "Next track", tint = palette.textPrimary, modifier = Modifier.size(24.dp))
                }
                IconButton(onClick = { service.stopPlayback() }) {
                    Icon(Icons.Default.Close, "Dismiss and stop music", tint = palette.textSecondary, modifier = Modifier.size(20.dp))
                }
            }
        }
        val dockTabs = listOf(
            Triple("Folders", Icons.Rounded.PlayCircleOutline, "Video"),
            Triple("Audio", Icons.Rounded.Headphones, "Music"),
            Triple("Online", Icons.Rounded.Search, "Search"),
            Triple("Library", Icons.Rounded.VideoLibrary, "Library"),
        )
        val activeIdx = dockTabs.indexOfFirst { it.first == tab }.coerceAtLeast(0)
        val density = LocalDensity.current
        val haptics = LocalHapticFeedback.current
        fun switchDockTab(name: String) {
            val wasAlreadyCurrent = (tab == name)
            lastBackExitPressMs = TabBackNavigator.recordTabSwitch(tab, name, tabHistory, addHistory = true)
            scope.launch {
                withFrameNanos { }
                onTabChange(name)
                onFolderChange(null)
                onActivePlaylistChange(null)
                onSearchChange("")
                onSearchingChange(false)
                selected = emptySet()
                if (name == "Online" && wasAlreadyCurrent) {
                    activity.onlineResetTrigger++
                }
                if (name == "Library" && wasAlreadyCurrent) {
                    activity.libraryResetTrigger++
                }
            }
        }
        AnimatedVisibility(
            visible = !isImeOpen,
            enter = fadeIn(tween(140)),
            exit = fadeOut(tween(140)),
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            val dockShape = CircleShape
            val innerDockShape = CircleShape
            BoxWithConstraints(
                modifier = Modifier
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .fillMaxWidth()
                    .height(62.dp)
                    .liquidGlassSurface(
                        backdrop = null,
                        enabled = glassEnabled,
                        shape = dockShape,
                        tint = if (palette.isLight) Color(0xEBFFFFFF) else Color(0xDF0C1524),
                        fallbackColor = if (palette.isLight) Color.White else Color(0xFF101216),
                        fallbackBorderColor = if (palette.isLight) Color(0xFFE2E8F0) else Color.White.copy(alpha = 0.14f),
                        blurRadius = 8.dp,
                        refractionHeight = 3.dp,
                        refractionAmount = 4.dp,
                        depthEffect = false,
                        chromaticAberration = false,
                        isLight = palette.isLight,
                    )
                    .padding(horizontal = 4.dp, vertical = 4.dp),
            ) {
                val tabWidth = maxWidth / dockTabs.size
                val tabWidthPx = with(density) { tabWidth.toPx().coerceAtLeast(1f) }
                val lastSlotIdx = (dockTabs.size - 1).toFloat()
                var dragSlot by remember { mutableStateOf<Float?>(null) }
                var dragRubberX by remember { mutableStateOf(0f) }
                var visualIdx by remember { mutableIntStateOf(activeIdx) }
                val leadSlot = remember { Animatable(activeIdx.toFloat()) }
                val trailSlot = remember { Animatable(activeIdx.toFloat()) }
                val retapPulse = remember { Animatable(0f) }
                LaunchedEffect(activeIdx) {
                    if (dragSlot == null) {
                        visualIdx = activeIdx
                        launch { leadSlot.animateTo(activeIdx.toFloat(), MicaMotion.DockLeadSpring) }
                        launch { trailSlot.animateTo(activeIdx.toFloat(), MicaMotion.DockTrailSpring) }
                    }
                }
                val rubberState = animateFloatAsState(
                    targetValue = dragRubberX,
                    animationSpec = if (dragSlot != null) {
                        MicaMotion.DockDragSpring
                    } else {
                        spring(dampingRatio = 0.58f, stiffness = 480f)
                    },
                    label = "crystalDockRubber",
                )
                fun launchPillTo(targetSlot: Float, initialVelocitySlots: Float = 0f, startFrom: Float? = null) {
                    scope.launch {
                        if (startFrom != null) leadSlot.snapTo(startFrom)
                        leadSlot.animateTo(
                            targetValue = targetSlot,
                            animationSpec = MicaMotion.DockLeadSpring,
                            initialVelocity = initialVelocitySlots,
                        )
                    }
                    scope.launch {
                        if (startFrom != null) trailSlot.snapTo(startFrom)
                        trailSlot.animateTo(
                            targetValue = targetSlot,
                            animationSpec = MicaMotion.DockTrailSpring,
                            initialVelocity = initialVelocitySlots * 0.65f,
                        )
                    }
                }
                fun rubberBand(overshoot: Float, maxStretch: Float = 0.32f): Float {
                    val sign = if (overshoot >= 0f) 1f else -1f
                    val absVal = overshoot.absoluteValue
                    return sign * (maxStretch * (1f - 1f / (absVal * 2.2f + 1f)))
                }
                val lensLiftState = animateFloatAsState(
                    targetValue = if (dragSlot != null) 1f else 0f,
                    animationSpec = MicaMotion.DockIconPopSpring,
                    label = "originOsLensLift",
                )
                val lensPath = remember { Path() }
                val lensRestFill = remember(palette.isLight) {
                    if (palette.isLight) Color.Black.copy(alpha = 0.055f) else Color.White.copy(alpha = 0.09f)
                }
                val lensActiveFillBrush = remember(palette.isLight) {
                    if (palette.isLight) {
                        Brush.verticalGradient(
                            listOf(
                                Color.White.copy(alpha = 0.42f),
                                Color(0xFFBAE6FD).copy(alpha = 0.16f),
                                Color.White.copy(alpha = 0.30f),
                            )
                        )
                    } else {
                        Brush.verticalGradient(
                            listOf(
                                Color.White.copy(alpha = 0.20f),
                                Color(0xFF38BDF8).copy(alpha = 0.10f),
                                Color.White.copy(alpha = 0.14f),
                            )
                        )
                    }
                }
                val lensRimBrush = remember(palette.isLight) {
                    if (palette.isLight) {
                        Brush.verticalGradient(
                            listOf(
                                Color.White.copy(alpha = 0.92f),
                                Color(0xFF38BDF8).copy(alpha = 0.22f),
                                Color.White.copy(alpha = 0.78f),
                            )
                        )
                    } else {
                        Brush.verticalGradient(
                            listOf(
                                Color.White.copy(alpha = 0.62f),
                                Color(0xFF38BDF8).copy(alpha = 0.26f),
                                Color.White.copy(alpha = 0.44f),
                            )
                        )
                    }
                }
                val lensAccentColor = if (palette.isLight) palette.accent else Color(0xFF5FB0FF)
                val lensInactiveColor = if (palette.isLight) Color(0xFF475569) else Color.White.copy(alpha = 0.70f)
                var dockTrackSize by remember { mutableStateOf(IntSize.Zero) }
                val extraVPx = with(density) { 8.dp.toPx() }
                val extraHPx = with(density) { 5.dp.toPx() }
                val stretchSquishPx = with(density) { 3.dp.toPx() }
                val maxStretchSquishPx = with(density) { 4.dp.toPx() }
                Box(
                    Modifier
                        .fillMaxSize()
                        .onGloballyPositioned { dockTrackSize = it.size }
                        .graphicsLayer {
                            val r = rubberState.value
                            val p = retapPulse.value
                            translationX = r * 16f
                            scaleX = 1f + r.absoluteValue * 0.03f - p * 0.015f
                            scaleY = 1f - r.absoluteValue * 0.015f - p * 0.035f
                        }
                        .liquidGlassRefraction(
                            dropletCenterPx = {
                                val w = dockTrackSize.width.toFloat()
                                val h = dockTrackSize.height.toFloat()
                                val slotW = w / dockTabs.size.toFloat()
                                val activeDrag = dragSlot
                                val rawLeft = (activeDrag ?: minOf(leadSlot.value, trailSlot.value)).coerceIn(0f, lastSlotIdx)
                                val rawRight = (activeDrag ?: maxOf(leadSlot.value, trailSlot.value)).coerceIn(0f, lastSlotIdx)
                                val centerSlot = (rawLeft + rawRight + 1f) * 0.5f
                                Offset(centerSlot * slotW, h * 0.5f)
                            },
                            dropletSizePx = {
                                val w = dockTrackSize.width.toFloat()
                                val h = dockTrackSize.height.toFloat()
                                val slotW = w / dockTabs.size.toFloat()
                                val activeDrag = dragSlot
                                val rawLeft = (activeDrag ?: minOf(leadSlot.value, trailSlot.value)).coerceIn(0f, lastSlotIdx)
                                val rawRight = (activeDrag ?: maxOf(leadSlot.value, trailSlot.value)).coerceIn(0f, lastSlotIdx)
                                val lift = lensLiftState.value
                                val stretch = (rawRight - rawLeft).coerceAtLeast(0f)
                                val extraV = (lift * extraVPx) - (stretch * stretchSquishPx).coerceAtMost(maxStretchSquishPx)
                                val extraH = lift * extraHPx
                                val pillH = (h + extraV).coerceAtLeast(h * 0.90f)
                                val pillW = ((rawRight - rawLeft) + 1f) * slotW + extraH * 2f
                                Size(pillW, pillH)
                            },
                            expandProgress = {
                                val activeDrag = dragSlot
                                val rawLeft = (activeDrag ?: minOf(leadSlot.value, trailSlot.value)).coerceIn(0f, lastSlotIdx)
                                val rawRight = (activeDrag ?: maxOf(leadSlot.value, trailSlot.value)).coerceIn(0f, lastSlotIdx)
                                val stretch = (rawRight - rawLeft).coerceAtLeast(0f)
                                maxOf(lensLiftState.value, (stretch * 1.4f).coerceAtMost(1f))
                            },
                        )
                        .pointerInput(tabWidthPx, lastSlotIdx) {
                            var lastHapticSlot = -1
                            val velocityTracker = VelocityTracker()
                            detectHorizontalDragGestures(
                                onDragStart = { offset ->
                                    velocityTracker.resetTracking()
                                    val raw = offset.x / tabWidthPx - 0.5f
                                    val slot = raw.coerceIn(0f, lastSlotIdx)
                                    dragSlot = slot
                                    dragRubberX = 0f
                                    lastHapticSlot = slot.roundToInt()
                                },
                                onHorizontalDrag = { change, _ ->
                                    change.consume()
                                    velocityTracker.addPosition(change.uptimeMillis, change.position)
                                    val raw = change.position.x / tabWidthPx - 0.5f
                                    val clamped: Float
                                    val overshoot: Float
                                    when {
                                        raw < 0f -> {
                                            overshoot = rubberBand(raw)
                                            clamped = (overshoot * 0.38f).coerceIn(0f, lastSlotIdx)
                                        }
                                        raw > lastSlotIdx -> {
                                            overshoot = rubberBand(raw - lastSlotIdx)
                                            clamped = (lastSlotIdx + overshoot * 0.38f).coerceIn(0f, lastSlotIdx)
                                        }
                                        else -> {
                                            overshoot = 0f
                                            clamped = raw
                                        }
                                    }
                                    // Zero coroutine churn during active drag — update state directly.
                                    dragSlot = clamped
                                    dragRubberX = overshoot
                                    val nearest = clamped.roundToInt().coerceIn(0, dockTabs.lastIndex)
                                    if (nearest != lastHapticSlot) {
                                        lastHapticSlot = nearest
                                        runCatching { haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
                                    }
                                },
                                onDragEnd = {
                                    val velocitySlotsPerSec = (velocityTracker.calculateVelocity().x / tabWidthPx).coerceIn(-12f, 12f)
                                    val currentSlot = dragSlot ?: visualIdx.toFloat()
                                    val target = (currentSlot + velocitySlotsPerSec * 0.08f).roundToInt().coerceIn(0, dockTabs.lastIndex)
                                    dragSlot = null
                                    dragRubberX = 0f
                                    if (visualIdx != target) {
                                        visualIdx = target
                                        runCatching { haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
                                    }
                                    launchPillTo(target.toFloat(), velocitySlotsPerSec, startFrom = currentSlot)
                                    switchDockTab(dockTabs[target].first)
                                },
                                onDragCancel = {
                                    val currentSlot = dragSlot ?: visualIdx.toFloat()
                                    dragSlot = null
                                    dragRubberX = 0f
                                    launchPillTo(visualIdx.toFloat(), 0f, startFrom = currentSlot)
                                },
                            )
                        }
                        .drawBehind {
                            val slotW = size.width / dockTabs.size.toFloat()
                            val activeDrag = dragSlot
                            val rawLeft = (activeDrag ?: minOf(leadSlot.value, trailSlot.value)).coerceIn(0f, lastSlotIdx)
                            val rawRight = (activeDrag ?: maxOf(leadSlot.value, trailSlot.value)).coerceIn(0f, lastSlotIdx)
                            val lift = lensLiftState.value
                            val stretch = (rawRight - rawLeft).coerceAtLeast(0f)
                            val extraV = (lift * 8.dp.toPx()) - (stretch * 3.dp.toPx()).coerceAtMost(4.dp.toPx())
                            val extraH = lift * 5.dp.toPx()
                            val pillHeight = (size.height + extraV).coerceAtLeast(size.height * 0.90f)
                            val pillTop = (size.height - pillHeight) * 0.5f
                            val pillLeft = rawLeft * slotW - extraH
                            val pillWidth = ((rawRight - rawLeft) + 1f) * slotW + extraH * 2f
                            val radius = CornerRadius(pillHeight * 0.5f, pillHeight * 0.5f)
                            // Resting whisper-soft pill morphs into OriginOS 7 lifted liquid glass droplet on drag/glide
                            drawRoundRect(
                                color = lensRestFill,
                                topLeft = Offset(pillLeft, pillTop),
                                size = Size(pillWidth, pillHeight),
                                cornerRadius = radius,
                                alpha = (1f - lift * 0.65f).coerceIn(0f, 1f),
                            )
                            if (lift > 0.02f || stretch > 0.02f) {
                                val glassAlpha = maxOf(lift, (stretch * 1.4f).coerceAtMost(0.95f))
                                drawRoundRect(
                                    brush = lensActiveFillBrush,
                                    topLeft = Offset(pillLeft, pillTop),
                                    size = Size(pillWidth, pillHeight),
                                    cornerRadius = radius,
                                    alpha = glassAlpha,
                                )
                                val borderPx = (0.8f + lift * 0.6f).dp.toPx()
                                drawRoundRect(
                                    brush = lensRimBrush,
                                    topLeft = Offset(pillLeft + borderPx * 0.5f, pillTop + borderPx * 0.5f),
                                    size = Size((pillWidth - borderPx).coerceAtLeast(0f), (pillHeight - borderPx).coerceAtLeast(0f)),
                                    cornerRadius = CornerRadius((pillHeight * 0.5f - borderPx * 0.5f).coerceAtLeast(0f)),
                                    style = Stroke(width = borderPx),
                                    alpha = glassAlpha,
                                )
                            }
                        }
                ) {
                    // Bottom layer: muted inactive icons & labels (handles taps directly)
                    Row(
                        modifier = Modifier.fillMaxSize(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        dockTabs.forEachIndexed { idx, (name, icon, label) ->
                            DockTabItem(
                                modifier = Modifier.weight(1f),
                                name = name,
                                icon = icon,
                                label = label,
                                fixedTint = lensInactiveColor,
                                isDragging = (dragSlot != null),
                                onTap = {
                                    if (visualIdx != idx) {
                                        visualIdx = idx
                                        runCatching { haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
                                        launchPillTo(idx.toFloat(), 0f)
                                    } else {
                                        scope.launch {
                                            retapPulse.snapTo(0f)
                                            retapPulse.animateTo(1f, spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 900f))
                                            retapPulse.animateTo(0f, MicaMotion.DockIconPopSpring)
                                        }
                                    }
                                    switchDockTab(name)
                                },
                            )
                        }
                    }
                    // Top optical refraction layer: accent-tinted icons clipped to the sliding lens capsule & magnified 1.10x inside the glass
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .drawWithContent {
                                val slotW = size.width / dockTabs.size.toFloat()
                                val activeDrag = dragSlot
                                val rawLeft = (activeDrag ?: minOf(leadSlot.value, trailSlot.value)).coerceIn(0f, lastSlotIdx)
                                val rawRight = (activeDrag ?: maxOf(leadSlot.value, trailSlot.value)).coerceIn(0f, lastSlotIdx)
                                val lift = lensLiftState.value
                                val stretch = (rawRight - rawLeft).coerceAtLeast(0f)
                                val extraV = (lift * 8.dp.toPx()) - (stretch * 3.dp.toPx()).coerceAtMost(4.dp.toPx())
                                val extraH = lift * 5.dp.toPx()
                                val pillHeight = (size.height + extraV).coerceAtLeast(size.height * 0.90f)
                                val pillTop = (size.height - pillHeight) * 0.5f
                                val pillLeft = rawLeft * slotW - extraH
                                val pillWidth = ((rawRight - rawLeft) + 1f) * slotW + extraH * 2f
                                val r = pillHeight * 0.5f
                                lensPath.rewind()
                                lensPath.addRoundRect(
                                    RoundRect(
                                        left = pillLeft,
                                        top = pillTop,
                                        right = pillLeft + pillWidth,
                                        bottom = pillTop + pillHeight,
                                        cornerRadius = CornerRadius(r, r),
                                    )
                                )
                                val mag = 1f + lift * 0.11f + (stretch * 0.04f).coerceAtMost(0.05f)
                                val pivot = Offset(pillLeft + pillWidth * 0.5f, size.height * 0.5f)
                                clipPath(lensPath) {
                                    scale(scaleX = mag, scaleY = mag, pivot = pivot) {
                                        this@drawWithContent.drawContent()
                                    }
                                }
                            },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        dockTabs.forEach { (_, icon, label) ->
                            Column(
                                modifier = Modifier.weight(1f).fillMaxHeight().padding(vertical = 3.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center,
                            ) {
                                Icon(icon, null, tint = lensAccentColor, modifier = Modifier.size(19.dp))
                                Text(
                                    label,
                                    color = lensAccentColor,
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
    }
    if (renameActivePlaylistDialog && activePlaylist != null) {
        val oldPl = activePlaylist
        LiquidGlassAlertDialog(
            onDismissRequest = { renameActivePlaylistDialog = false },
            title = { Text("Rename Playlist") },
            text = {
                OutlinedTextField(
                    value = renameActivePlaylistText,
                    onValueChange = { renameActivePlaylistText = it },
                    singleLine = true,
                    placeholder = { Text("Playlist name") },
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val newName = renameActivePlaylistText.trim()
                        if (newName.isBlank() || newName == oldPl) {
                            renameActivePlaylistDialog = false
                            return@TextButton
                        }
                        scope.launch(Dispatchers.IO) {
                            Store.db(activity).dao().renamePlaylist(oldPl, newName)
                            OnlinePlaylistLikeCoordinator.syncOnLibraryRename(activity, oldPl, newName)
                            CloudLibrarySync.recordPlaylistDeleted(activity, oldPl)
                            CloudLibrarySync.notifyLibraryChanged()
                            if (CloudLibrarySync.getUsername(activity).isNotBlank()) {
                                runCatching { CloudLibrarySync.syncNow(activity) }
                            }
                            val prefs = Store.prefs(activity)
                            val oldCover = prefs.getString("playlist_cover_$oldPl", null)
                            if (!oldCover.isNullOrBlank()) {
                                prefs.edit().remove("playlist_cover_$oldPl").putString("playlist_cover_$newName", oldCover).apply()
                                TrackArtworkStore.downloadAndCacheCover(activity, "playlist://$newName", newName, "Playlist", oldCover)
                            }
                            withContext(Dispatchers.Main) {
                                onActivePlaylistChange(newName)
                                renameActivePlaylistDialog = false
                                activity.playlistOpenTrigger++
                                onBumpRefresh()
                            }
                        }
                    }
                ) {
                    Text("Save", color = palette.accent)
                }
            },
            dismissButton = {
                TextButton(onClick = { renameActivePlaylistDialog = false }) {
                    Text("Cancel", color = palette.textSecondary)
                }
            },
        )
    }
    if (deleteActivePlaylistDialog && activePlaylist != null) {
        val delPl = activePlaylist
        LiquidGlassAlertDialog(
            onDismissRequest = { deleteActivePlaylistDialog = false },
            title = { Text("Delete Playlist") },
            text = { Text("Delete \"$delPl\" from your library?") },
            confirmButton = {
                TextButton(
                    onClick = {
                        scope.launch(Dispatchers.IO) {
                            Store.db(activity).dao().deletePlaylist(delPl)
                            OnlinePlaylistLikeCoordinator.syncOnLibraryDelete(activity, delPl)
                            Store.prefs(activity).edit().remove("playlist_cover_$delPl").apply()
                            withContext(Dispatchers.Main) {
                                deleteActivePlaylistDialog = false
                                onActivePlaylistChange(null)
                                navigateToTab("Library", addHistory = false)
                                activity.playlistOpenTrigger++
                                onBumpRefresh()
                                activity.toast("Deleted \"$delPl\"")
                            }
                        }
                    }
                ) {
                    Text("Delete", color = Color(0xFFE53935))
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteActivePlaylistDialog = false }) {
                    Text("Cancel", color = palette.textSecondary)
                }
            },
        )
    }
    folderAction?.let { name ->
        LiquidGlassAlertDialog(
            onDismissRequest = { folderAction = null },
            title = { Text(name.substringAfterLast('/')) },
            text = { Text("Exclude folder from library?") },
            confirmButton = {
                TextButton(
                    onClick = {
                        Store.prefs(activity).edit().putStringSet("hidden", hidden + name).apply()
                        folderAction = null
                        activity.reload()
                        onBumpRefresh()
                    }
                ) {
                    Text("Exclude", color = palette.accent)
                }
            },
            dismissButton = { TextButton(onClick = { folderAction = null }) { Text("Cancel", color = palette.textSecondary) } },
        )
    }
    detail?.let { item ->
        val detailedInfo by produceState<MediaDetailedInfo?>(initialValue = null, item.uri) {
            value = Library.inspectDetailed(activity, activity.service?.vlc, item)
        }
        LiquidGlassAlertDialog(
            onDismissRequest = { detail = null },
            title = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(Icons.Default.Info, null, tint = palette.accent, modifier = Modifier.size(20.dp))
                    Text("Information", fontWeight = FontWeight.SemiBold)
                }
            },
            text = {
                Column(Modifier.fillMaxWidth().heightIn(max = 460.dp).verticalScroll(rememberScrollState())) {
                    val loaded = detailedInfo
                    if (loaded == null) {
                        Row(
                            Modifier.fillMaxWidth().padding(vertical = 18.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            CircularProgressIndicator(Modifier.size(20.dp), color = palette.accent, strokeWidth = 2.dp)
                            Spacer(Modifier.width(10.dp))
                            Text("Reading media info…", color = palette.textSecondary, fontSize = 13.sp)
                        }
                    } else {
                        MediaInformationContent(info = loaded, inPlayer = false)
                    }
                }
            },
            confirmButton = { TextButton(onClick = { detail = null }) { Text("Close", color = palette.accent) } },
        )
    }
    if (playlistDialog)
        LiquidGlassAlertDialog(
            onDismissRequest = { playlistDialog = false },
            title = { Text("Add to playlist") },
            text = {
                OutlinedTextField(
                    playlistName,
                    { playlistName = it },
                    label = { Text("Playlist name") },
                    singleLine = true,
                )
            },
            confirmButton = {
                TextButton(
                    enabled = playlistName.isNotBlank(),
                    onClick = {
                        scope.launch {
                            withContext(Dispatchers.IO) {
                                playlistItems.forEach { item ->
                                    Store.db(activity)
                                        .dao()
                                        .add(
                                            PlaylistEntry().apply {
                                                playlist = playlistName.trim()
                                                uri = item.uri
                                                title = item.title
                                                added = System.currentTimeMillis()
                                            }
                                        )
                                }
                            }
                            onBumpRefresh()
                            playlistDialog = false
                            selected = emptySet()
                            activity.toast("Added to ${playlistName.trim()}")
                        }
                    },
                ) {
                    Text("Add", color = palette.accent)
                }
            },
            dismissButton = { TextButton(onClick = { playlistDialog = false }) { Text("Cancel", color = palette.textSecondary) } },
        )
    if (deleteTarget != null) {
        val target = deleteTarget!!
        LiquidGlassAlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Delete file") },
            text = { Text("Delete \"${target.title}\"?") },
            confirmButton = {
                TextButton(
                    onClick = {
                        deleteTarget = null
                        activity.deleteMedia(target) {
                            Library.invalidateScanCache()
                            activity.reload()
                            onBumpRefresh()
                            activity.toast("File deleted")
                        }
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = Color(0xFFE53935))
                ) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text("Cancel", color = palette.textSecondary) } }
        )
    }
    if (deleteSelectedDialog) {
        val targets = items.filter { it.uri in selected }
        if (targets.isEmpty()) {
            deleteSelectedDialog = false
        } else {
            LiquidGlassAlertDialog(
                onDismissRequest = { deleteSelectedDialog = false },
                title = { Text("Delete ${targets.size} file${if (targets.size == 1) "" else "s"}") },
                text = { Text("Delete ${targets.size} selected item${if (targets.size == 1) "" else "s"} permanently?") },
                confirmButton = {
                    TextButton(
                        onClick = {
                            deleteSelectedDialog = false
                            activity.deleteMediaItems(targets) { count ->
                                Library.invalidateScanCache()
                                activity.reload()
                                selected = emptySet()
                                onBumpRefresh()
                                activity.toast("Deleted $count file${if (count == 1) "" else "s"}")
                            }
                        },
                        colors = ButtonDefaults.textButtonColors(contentColor = Color(0xFFE53935)),
                    ) { Text("Delete") }
                },
                dismissButton = { TextButton(onClick = { deleteSelectedDialog = false }) { Text("Cancel", color = palette.textSecondary) } },
            )
        }
    }
    if (showClearHistoryDialog) {
        LiquidGlassAlertDialog(
            onDismissRequest = { showClearHistoryDialog = false },
            title = { Text("Clear Playback History", color = palette.textPrimary) },
            text = { Text("Are you sure you want to clear your entire watch and playback history? This cannot be undone.", color = palette.textSecondary) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showClearHistoryDialog = false
                        activity.lifecycleScope.launch(Dispatchers.IO) {
                            Store.db(activity).dao().clearHistory()
                            withContext(Dispatchers.Main) {
                                onBumpRefresh()
                                activity.toast("Playback history cleared")
                            }
                        }
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = Color(0xFFE53935)),
                ) { Text("Clear") }
            },
            dismissButton = {
                TextButton(onClick = { showClearHistoryDialog = false }) {
                    Text("Cancel", color = palette.textSecondary)
                }
            },
        )
    }
    if (streamDialog) {
        StreamUrlDialog(
            activity = activity,
            streamUrl = streamUrl,
            onStreamUrlChange = onStreamUrlChange,
            recentStreams = recentStreams,
            onRemoveRecent = { url ->
                Store.removeStream(activity, url)
                onRecentStreamsChange(Store.recentStreams(activity))
            },
            onDismiss = { onStreamDialogChange(false) },
            onPlayUrl = { cleanUrl ->
                onStreamDialogChange(false)
                onStreamUrlChange("")
                if (isMicaDeepLinkText(cleanUrl)) {
                    activity.openIncomingUri(Uri.parse(extractMicaUrlFromText(cleanUrl)))
                    return@StreamUrlDialog
                }
                if (cleanUrl.contains("youtube.com", ignoreCase = true) || cleanUrl.contains("youtu.be", ignoreCase = true)) {
                    activity.activeBrowserUrl = cleanUrl to "YouTube"
                    return@StreamUrlDialog
                }
                activity.lifecycleScope.launch {
                    val resolved = StreamResolver.resolve(cleanUrl)
                    if (resolved.streamUrl.isBlank()) {
                        activity.toast("Unable to resolve playable stream")
                        return@launch
                    }
                    val isYouTubeVideo = !cleanUrl.contains("music.youtube.com") && (
                        cleanUrl.contains("youtube.com") || cleanUrl.contains("youtu.be") || resolved.streamUrl.contains("googlevideo.com")
                    )
                    val isVideo = resolved.isVideo || isYouTubeVideo
                    val item = MediaItem(
                        uri = resolved.streamUrl,
                        title = resolved.title,
                        artist = resolved.author,
                        folder = "Network Streams",
                        size = 0L,
                        audio = !isVideo,
                        thumbUri = resolved.thumbUrl.takeIf { it.isNotBlank() },
                        streamUserAgent = resolved.userAgent
                    )
                    if (item.audio && resolved.thumbUrl.isNotBlank()) {
                        TrackArtworkStore.saveMeta(activity, resolved.streamUrl, resolved.title, resolved.author, resolved.thumbUrl)
                    }
                    activity.startMedia(listOf(item), item)
                    activity.loadStreamSubtitlesAsync(resolved.subtitleUrl)
                    Store.recordStream(activity, cleanUrl)
                    onRecentStreamsChange(Store.recentStreams(activity))
                }
            },
        )
    }
}

@Composable
private fun StreamUrlDialog(
    activity: MainActivity,
    streamUrl: String,
    onStreamUrlChange: (String) -> Unit,
    recentStreams: List<String>,
    onRemoveRecent: (String) -> Unit,
    onDismiss: () -> Unit,
    onPlayUrl: (String) -> Unit,
) {
    val context = LocalContext.current
    val palette = LocalAppPalette.current
    val glassEnabled = palette.isGlass
    val useLight = palette.isLight
    var clipboardSuggestion by remember { mutableStateOf<String?>(null) }

    fun readClipboardUrl(): String? {
        val raw = runCatching {
            val cm = context.getSystemService(ClipboardManager::class.java)
            cm?.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()
        }.getOrNull() ?: return null
        val normalized = PlaybackRules.normalizeStreamUrl(raw)
        return normalized.takeIf { PlaybackRules.isStreamUrl(it) }
    }

    LaunchedEffect(Unit) {
        clipboardSuggestion = readClipboardUrl()?.takeIf { it != streamUrl.trim() }
    }

    val normalized = PlaybackRules.normalizeStreamUrl(streamUrl)
    val isValid = PlaybackRules.isStreamUrl(normalized)
    val isWebpage = PlaybackRules.isWebpageWrapperUrl(normalized)

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        BoxWithConstraints(
            Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 10.dp),
            contentAlignment = Alignment.Center,
        ) {
            val maxH = (maxHeight - 16.dp).coerceAtLeast(240.dp)
            Column(
                Modifier
                    .widthIn(min = 320.dp, max = 500.dp)
                    .heightIn(max = maxH)
                    .fillMaxWidth()
                    .frostedGlassChrome(
                        enabled = glassEnabled,
                        shape = RoundedCornerShape(if (glassEnabled) 22.dp else 16.dp),
                        tint = if (useLight) Color(0xE8FFFFFF) else Color(0xBC0B121D),
                        fallbackColor = if (useLight) Color(0xFFFFFFFF) else Color(0xFF1B1F26),
                        fallbackBorderColor = if (useLight) palette.cardBorder else Color.White.copy(alpha = 0.18f),
                        isLight = useLight,
                    )
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Icon(Icons.Default.CloudQueue, null, tint = palette.accent)
                    Text("Network Stream", color = palette.textPrimary, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                }
                Column(
                    Modifier
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        "HTTP / HTTPS / HLS (.m3u8) / DASH / RTSP",
                        color = palette.textSecondary,
                        fontSize = 12.sp,
                    )
                    clipboardSuggestion?.let { clipUrl ->
                        val clipSrc = remember { MutableInteractionSource() }
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(palette.accent.copy(alpha = 0.14f))
                                .border(0.8.dp, palette.accent.copy(alpha = 0.4f), RoundedCornerShape(12.dp))
                                .iosLiquidPress(clipSrc, scaleDown = 0.97f)
                                .clickable(interactionSource = clipSrc, indication = ripple()) {
                                    onStreamUrlChange(clipUrl)
                                    clipboardSuggestion = null
                                }
                                .padding(horizontal = 12.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(Icons.Default.ContentPaste, null, tint = palette.accent, modifier = Modifier.size(18.dp))
                            Column(Modifier.weight(1f)) {
                                Text("Paste clipboard", color = palette.accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                Text(clipUrl, color = palette.textPrimary, fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                    OutlinedTextField(
                        value = streamUrl,
                        onValueChange = onStreamUrlChange,
                        label = { Text("Stream URL") },
                        placeholder = { Text("https://example.com/video.mp4") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        trailingIcon = {
                            Row {
                                IconButton(onClick = {
                                    val pasted = readClipboardUrl()
                                        ?: runCatching {
                                            context.getSystemService(ClipboardManager::class.java)
                                                ?.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()?.trim()
                                        }.getOrNull()
                                    if (!pasted.isNullOrBlank()) onStreamUrlChange(pasted)
                                    else activity.toast("Clipboard is empty")
                                }) {
                                    Icon(Icons.Default.ContentPaste, "Paste")
                                }
                                if (streamUrl.isNotEmpty()) {
                                    IconButton(onClick = { onStreamUrlChange("") }) {
                                        Icon(Icons.Default.Close, "Clear")
                                    }
                                }
                            }
                        },
                    )
                    val isSupportedPage = normalized.contains("/watch/") || normalized.contains("dpdns.org") || normalized.contains("youtube.com") || normalized.contains("youtu.be")
                    if (isWebpage && !isSupportedPage) {
                        Text(
                            "Webpage link detected. Enter a direct stream URL.",
                            color = if (useLight) Color(0xFFB45309) else Color(0xFFFFD54F),
                            fontSize = 12.sp,
                        )
                    } else if (isSupportedPage) {
                        Text(
                            "Stream and video info will be extracted automatically.",
                            color = palette.accent,
                            fontSize = 12.sp,
                        )
                    }
                    if (recentStreams.isNotEmpty()) {
                        Text("Recent", color = palette.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                        recentStreams.take(5).forEach { recent ->
                            val recSrc = remember { MutableInteractionSource() }
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (useLight) palette.chipBackground else Color.White.copy(alpha = 0.05f))
                                    .iosLiquidPress(recSrc, scaleDown = 0.98f)
                                    .clickable(interactionSource = recSrc, indication = ripple()) {
                                        onPlayUrl(recent)
                                    }
                                    .padding(start = 10.dp, end = 2.dp, top = 4.dp, bottom = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(Icons.Default.History, null, tint = palette.accent, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    recent,
                                    color = palette.textPrimary,
                                    fontSize = 12.5.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                IconButton(
                                    onClick = { onRemoveRecent(recent) },
                                    modifier = Modifier.size(32.dp),
                                ) {
                                    Icon(Icons.Default.Close, "Remove recent stream", tint = palette.textSecondary, modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) { Text("Cancel", color = palette.textSecondary) }
                    Spacer(Modifier.width(8.dp))
                    val playSrc = remember { MutableInteractionSource() }
                    Button(
                        enabled = isValid,
                        onClick = { onPlayUrl(normalized) },
                        interactionSource = playSrc,
                        modifier = Modifier.iosLiquidPress(playSrc, enabled = isValid, scaleDown = 0.93f),
                        colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = Color.White),
                    ) {
                        Text("Play", color = Color.White, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

fun Set<String>.toggle(value: String) = if (value in this) this - value else this + value

@Composable
fun QuickAction(label: String, icon: ImageVector, action: () -> Unit) {
    val palette = LocalAppPalette.current
    val glassEnabled = palette.isGlass
    val pressSrc = remember { MutableInteractionSource() }
    val isSettings = label.equals("Settings", ignoreCase = true)
    var gearTurns by remember { mutableIntStateOf(0) }
    val gearRotation = animateFloatAsState(
        targetValue = gearTurns * 90f,
        animationSpec = MicaMotion.GearSpring,
        label = "settingsGearSpin",
    )
    Column(
        Modifier.width(58.dp)
            .iosLiquidPress(pressSrc, scaleDown = 0.89f, sheenAlpha = 0.18f)
            .clickable(
                interactionSource = pressSrc,
                indication = null,
                onClick = {
                    if (isSettings) gearTurns++
                    action()
                },
            ),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.size(38.dp)
                .frostedGlassChrome(
                    enabled = glassEnabled,
                    shape = CircleShape,
                    tint = if (palette.isLight) Color(0xCCFFFFFF) else Color(0x520F2438),
                    fallbackColor = if (palette.isLight) palette.accent.copy(alpha = 0.12f) else Color(0xFF102331),
                    fallbackBorderColor = if (palette.isLight) palette.cardBorder else Color.White.copy(alpha = 0.18f),
                    isLight = palette.isLight,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                icon,
                null,
                tint = palette.accent,
                modifier = Modifier
                    .size(21.dp)
                    .graphicsLayer {
                        if (isSettings) rotationZ = gearRotation.value
                    },
            )
        }
        Text(
            label,
            fontSize = 11.sp,
            color = if (palette.isLight) palette.textPrimary else Color(0xFFD5DCE8),
            modifier = Modifier.padding(top = 4.dp),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun AllFilesAccessBanner(onGrant: () -> Unit) {
    val palette = LocalAppPalette.current
    val glassEnabled = palette.isGlass
    var dismissed by rememberSaveable { mutableStateOf(false) }
    if (dismissed) return
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 6.dp)
            .frostedGlassChrome(
                enabled = glassEnabled,
                shape = RoundedCornerShape(16.dp),
                tint = if (palette.isLight) Color(0xCCFFFFFF) else Color(0x3500B4D8),
                fallbackColor = if (palette.isLight) palette.surface else Color(0xFF102538),
                fallbackBorderColor = palette.cardBorder,
                isLight = palette.isLight,
            )
            .padding(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.FolderSpecial, null, tint = palette.accent, modifier = Modifier.size(32.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("Unlock In-Progress Downloads", color = palette.textPrimary, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                Text(
                    "Grant All Files Access to play .pending downloads and browse all folders.",
                    color = palette.textSecondary,
                    fontSize = 12.sp,
                    lineHeight = 15.sp,
                )
            }
            Spacer(Modifier.width(8.dp))
            Button(
                onClick = onGrant,
                colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = palette.onAccent),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                shape = RoundedCornerShape(10.dp)
            ) {
                Text("Enable", color = palette.onAccent, fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
            }
            IconButton(onClick = { dismissed = true }, modifier = Modifier.size(24.dp).padding(start = 4.dp)) {
                Icon(Icons.Default.Close, null, tint = palette.textSecondary, modifier = Modifier.size(16.dp))
            }
        }
    }
}

@Composable
fun AccessEmpty(activity: MainActivity) {
    val palette = LocalAppPalette.current
    BoxWithConstraints(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier.fillMaxWidth().heightIn(min = maxHeight).padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(Icons.Default.FolderOpen, null, tint = palette.accent, modifier = Modifier.size(56.dp))
            Text(
                "No media found",
                color = palette.textPrimary,
                fontSize = 20.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(top = 16.dp),
            )
            Text(
                "Grant access or open a file.",
                color = palette.textSecondary,
                modifier = Modifier.padding(vertical = 10.dp),
            )
            Button(onClick = { activity.requestAccess() }) { Text("Allow access") }
            TextButton(onClick = { activity.openFile.launch(arrayOf("*/*")) }) { Text("Open file") }
            TextButton(onClick = { activity.openFolder.launch(null) }) { Text("Choose folder") }
        }
    }
}

@Composable
fun EmptyLibrary(title: String, description: String, icon: ImageVector) {
    val palette = LocalAppPalette.current
    BoxWithConstraints(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier.fillMaxWidth().heightIn(min = maxHeight).padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(icon, null, tint = palette.textSecondary, modifier = Modifier.size(56.dp))
            Text(title, color = palette.textPrimary, fontSize = 22.sp, modifier = Modifier.padding(top = 16.dp))
            Text(description, color = palette.textSecondary, modifier = Modifier.padding(top = 8.dp))
        }
    }
}

@Composable
fun Badge(text: String, color: Color = Color(0xFF42464D), textColor: Color = Color.White) {
    val isDefaultBg = color == Color(0xFF42464D)
    val lum = color.red * 0.299f + color.green * 0.587f + color.blue * 0.114f
    val isLightBg = lum > 0.60f
    val pillBg = if (isDefaultBg) Color.White.copy(alpha = 0.12f) else if (isLightBg) color.copy(alpha = 0.90f) else color.copy(alpha = 0.22f)
    val pillBorder = if (isDefaultBg) Color.White.copy(alpha = 0.18f) else if (isLightBg) Color(0xFF0F172A).copy(alpha = 0.20f) else color.copy(alpha = 0.45f)
    val pillTextColor = if (textColor != Color.White) textColor else if (isDefaultBg) Color.White.copy(alpha = 0.90f) else if (isLightBg) Color(0xFF0F172A) else if (lum > 0.45f) color else textColor
    Text(
        text,
        color = pillTextColor,
        fontSize = 11.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.3.sp,
        lineHeight = 13.sp,
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Ellipsis,
        modifier =
            Modifier
                .clip(RoundedCornerShape(100.dp))
                .background(pillBg)
                .border(0.5.dp, pillBorder, RoundedCornerShape(100.dp))
                .padding(horizontal = 7.dp, vertical = 2.dp),
    )
}

@Composable
fun ModernNewBadge(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(100.dp))
            .background(
                Brush.horizontalGradient(
                    colors = listOf(Color(0xFFFF3366), Color(0xFFFF6B8B))
                )
            )
            .border(0.6.dp, Color(0xFFFFB3C6).copy(alpha = 0.60f), RoundedCornerShape(100.dp))
            .padding(horizontal = 5.dp, vertical = 1.5.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.5.dp)) {
            Box(
                Modifier.size(3.5.dp)
                    .clip(CircleShape)
                    .background(Color.White)
            )
            Text(
                "NEW",
                color = Color.White,
                fontSize = 8.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = 0.5.sp,
                lineHeight = 10.sp
            )
        }
    }
}

@Composable
fun Thumbnail(item: MediaItem, modifier: Modifier, showDuration: Boolean = true) {
    val context = LocalContext.current
    val palette = LocalAppPalette.current
    val revision by Library.thumbnailRevision.collectAsState()
    var bitmap by remember(item.uri, item.thumbUri, revision) { mutableStateOf<android.graphics.Bitmap?>(null) }
    var loading by remember(item.uri, item.thumbUri, revision) { mutableStateOf(true) }
    val remoteThumb = rememberRemoteBitmap(item.thumbUri)
    LaunchedEffect(item.uri, item.thumbUri, item.size, item.modified, item.added, revision, remoteThumb) {
        loading = true
        if (remoteThumb != null) {
            bitmap = remoteThumb
            loading = false
            return@LaunchedEffect
        }
        bitmap = withTimeoutOrNull(15000L) {
            withContext(Dispatchers.IO) {
                // 1. Direct thumbUri check
                val remoteUri = item.thumbUri?.takeIf { it.isNotBlank() && it.startsWith("http") }
                if (remoteUri != null) {
                    val loaded = OnlineImageCache.get(remoteUri)
                    if (loaded != null) return@withContext loaded
                }
                // 1b. Spotify track ID resolution (audio only — never touch local videos)
                if (item.audio) {
                    val spotifyId = when {
                        item.thumbUri?.startsWith("spotify_track://") == true -> item.thumbUri.removePrefix("spotify_track://")
                        item.uri.startsWith("resolve://spotify/") -> {
                            val firstToken = item.uri.removePrefix("resolve://spotify/").substringBefore("::")
                            if (firstToken.length in 20..24 && !firstToken.contains(" ")) firstToken else ""
                        }
                        else -> ""
                    }
                    if (spotifyId.isNotBlank()) {
                        val resolvedUrl = SpotifyClient.resolveTrackThumbnail(spotifyId)
                        if (!resolvedUrl.isNullOrBlank()) {
                            TrackArtworkStore.saveMeta(context, item.uri, item.title, item.artist, resolvedUrl)
                            val loaded = OnlineImageCache.get(resolvedUrl) ?: runCatching {
                                val conn = (java.net.URL(resolvedUrl).openConnection() as java.net.HttpURLConnection).apply {
                                    connectTimeout = 4000
                                    readTimeout = 4000
                                    setRequestProperty("User-Agent", "Mozilla/5.0")
                                }
                                val bytes = conn.inputStream.use { it.readBytes() }
                                android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.also {
                                    OnlineImageCache.put(resolvedUrl, it)
                                }
                            }.getOrNull()
                            if (loaded != null) return@withContext loaded
                        }
                    }
                    // 2. TrackArtworkStore cache (audio only — local videos must use their real video frame)
                    val meta = TrackArtworkStore.findMeta(context, item.uri, item.title)
                    if (meta != null) {
                        if (meta.localCoverPath.isNotBlank()) {
                            val f = java.io.File(meta.localCoverPath)
                            if (f.exists() && f.length() > 100) {
                                val decoded = android.graphics.BitmapFactory.decodeFile(f.absolutePath)
                                if (decoded != null) return@withContext decoded
                            }
                        }
                        if (meta.thumbUrl.isNotBlank() && meta.thumbUrl.startsWith("http")) {
                            val cached = OnlineImageCache.get(meta.thumbUrl)
                            if (cached != null) return@withContext cached
                            val downloaded = runCatching {
                                val conn = (java.net.URL(meta.thumbUrl).openConnection() as java.net.HttpURLConnection).apply {
                                    connectTimeout = 4000
                                    readTimeout = 4500
                                    instanceFollowRedirects = true
                                    setRequestProperty("User-Agent", "Mozilla/5.0")
                                }
                                if (conn.responseCode in 200..299) {
                                    val bytes = conn.inputStream.use { it.readBytes() }
                                    val opts = android.graphics.BitmapFactory.Options().apply { inPreferredConfig = android.graphics.Bitmap.Config.RGB_565 }
                                    android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)?.also {
                                        OnlineImageCache.put(meta.thumbUrl, it)
                                        TrackArtworkStore.saveBitmap(context, item.uri, item.title, item.artist, it, meta.thumbUrl)
                                    }
                                } else null
                            }.getOrNull()
                            if (downloaded != null) return@withContext downloaded
                        }
                    }
                    // 2b. Missing cover fallback for online/synced playlist tracks (audio only)
                    val isOnlineAudio = item.uri.startsWith("http") ||
                        item.uri.startsWith("yt_") ||
                        item.uri.startsWith("saavn_") ||
                        item.uri.startsWith("jiosaavn:") ||
                        item.uri.startsWith("resolve://")
                    if (isOnlineAudio && item.title.isNotBlank()) {
                        val fetchedUrl = runCatching {
                            ArtworkSanitizer.fetchOfficialOstThumb(item.title, item.artist, "")
                        }.getOrNull()
                        if (!fetchedUrl.isNullOrBlank()) {
                            TrackArtworkStore.putVerifiedCover(context, item.title, item.artist, fetchedUrl)
                            TrackArtworkStore.saveMeta(context, item.uri, item.title, item.artist, fetchedUrl)
                            val cached = OnlineImageCache.get(fetchedUrl)
                            if (cached != null) return@withContext cached
                            val downloaded = runCatching {
                                val conn = (java.net.URL(fetchedUrl).openConnection() as java.net.HttpURLConnection).apply {
                                    connectTimeout = 4000
                                    readTimeout = 4500
                                    instanceFollowRedirects = true
                                    setRequestProperty("User-Agent", "Mozilla/5.0")
                                }
                                if (conn.responseCode in 200..299) {
                                    val bytes = conn.inputStream.use { it.readBytes() }
                                    val opts = android.graphics.BitmapFactory.Options().apply { inPreferredConfig = android.graphics.Bitmap.Config.RGB_565 }
                                    android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)?.also {
                                        OnlineImageCache.put(fetchedUrl, it)
                                        TrackArtworkStore.saveBitmap(context, item.uri, item.title, item.artist, it, fetchedUrl)
                                    }
                                } else null
                            }.getOrNull()
                            if (downloaded != null) return@withContext downloaded
                        }
                    }
                }
                // 3. Local media inspection
                Library.thumbnail(context, item)
            }
        }
        loading = false
    }
    Box(
        modifier.clip(RoundedCornerShape(5.dp)).background(if (palette.isLight) Color(0xFFE5EAF2) else Panel),
        contentAlignment = Alignment.Center,
    ) {
        bitmap?.let {
            Image(
                it.asImageBitmap(),
                null,
                Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
        }
            ?: Icon(
                if (item.audio) Icons.Default.Headphones else Icons.Default.Movie,
                null,
                tint = if (loading) palette.textSecondary.copy(alpha = 0.45f) else palette.textSecondary,
                modifier = Modifier.size(32.dp),
            )
        if (showDuration && item.duration > 0 && !item.audio)
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(3.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(Color.Black.copy(alpha = 0.75f))
                    .padding(horizontal = 4.dp, vertical = 2.dp)
            ) {
                Text(
                    durationText(item.duration),
                    color = Color.White,
                    fontSize = 10.5.sp,
                    lineHeight = 12.sp,
                    fontWeight = FontWeight.Medium,
                )
            }
    }
}

@Composable
fun FolderThumbnail(entry: MediaFolder, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val palette = LocalAppPalette.current
    val revision by Library.thumbnailRevision.collectAsState()
    var bitmap by remember(entry.name, entry.items.size, revision) { mutableStateOf<android.graphics.Bitmap?>(null) }
    LaunchedEffect(entry.name, entry.items.size, revision) {
        bitmap = withTimeoutOrNull(15000L) { Library.folderThumbnail(context, entry) }
    }
    Box(
        modifier.clip(RoundedCornerShape(6.dp)).background(if (palette.isLight) Color(0xFFDCE3EE) else Color(0xFF1E232B)),
        contentAlignment = Alignment.Center,
    ) {
        bitmap?.let {
            Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.65f)))))
            Icon(Icons.Default.Folder, null, tint = Accent, modifier = Modifier.align(Alignment.BottomStart).padding(4.dp).size(20.dp))
        } ?: Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val path = androidx.compose.ui.graphics.Path().apply {
                moveTo(0f, h * .2f)
                cubicTo(0f, h * .08f, w * .04f, 0f, w * .12f, 0f)
                lineTo(w * .34f, 0f)
                lineTo(w * .46f, h * .18f)
                lineTo(w * .9f, h * .18f)
                cubicTo(w * .97f, h * .18f, w, h * .22f, w, h * .31f)
                lineTo(w, h * .88f)
                cubicTo(w, h * .96f, w * .97f, h, w * .9f, h)
                lineTo(w * .1f, h)
                cubicTo(w * .03f, h, 0f, h * .96f, 0f, h * .88f)
                close()
            }
            drawPath(path, if (palette.isLight) Color(0xFF64748B) else Color(0xFF45505D))
        }
    }
}

@Composable
fun MediaRow(
    item: MediaItem,
    seen: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
    onLong: () -> Unit,
    onAction: (String) -> Unit,
    remove: Boolean,
    modifier: Modifier = Modifier,
    showNewBadge: Boolean = true,
    showMenu: Boolean = true,
) {
    val activity = LocalActivity.current as? MainActivity
    val palette = LocalAppPalette.current
    val glassEnabled = palette.isGlass
    val activePlaying = LocalActivePlayingItem.current
    val isPlaying = remember(activePlaying, item.uri, item.title, item.artist, item.sourceVideoId) {
        if (activePlaying == null) false
        else if (activePlaying.uri == item.uri) true
        else {
            val itemVid = item.sourceVideoId.ifBlank {
                when {
                    item.uri.startsWith("yt_") -> item.uri.removePrefix("yt_")
                    item.uri.startsWith("resolve://ytvideo/") -> item.uri.removePrefix("resolve://ytvideo/").substringBefore("::")
                    else -> ""
                }
            }
            val activeVid = activePlaying.sourceVideoId.ifBlank {
                if (activePlaying.uri.startsWith("yt_")) activePlaying.uri.removePrefix("yt_") else ""
            }
            (itemVid.isNotBlank() && itemVid == activeVid) ||
                (item.audio && activePlaying.audio && item.title.equals(activePlaying.title, ignoreCase = true) &&
                    (item.artist.isBlank() || activePlaying.artist.isBlank() || item.artist.equals(activePlaying.artist, ignoreCase = true)))
        }
    }
    val pressSrc = remember { MutableInteractionSource() }
    var info by remember(item.uri) { mutableStateOf<MediaInfo?>(null) }
    LaunchedEffect(item.uri, activity?.service) {
        val titleLower = item.title.lowercase()
        if (PlaybackRules.isStreamUrl(item.uri) || item.uri.startsWith("resolve://") || item.uri.startsWith("yt_") || item.uri.startsWith("saavn_") ||
            titleLower.endsWith(".tmp") || titleLower.endsWith(".crdownload") || titleLower.endsWith(".part") || titleLower.contains(".pending")) {
            return@LaunchedEffect
        }
        kotlinx.coroutines.delay(350L)
        activity?.service?.let { info = Library.inspect(activity, it.vlc, item) }
    }
    val resolved =
        item.copy(
            duration = info?.duration?.takeIf { it > 0 } ?: item.duration,
            width = info?.width?.takeIf { it > 0 } ?: item.width,
            height = info?.height?.takeIf { it > 0 } ?: item.height,
        )
    Row(
        modifier.fillMaxWidth()
            .let { base ->
                when {
                    glassEnabled ->
                        base
                            .padding(horizontal = 12.dp, vertical = 3.5.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(
                                when {
                                    selected -> palette.accent.copy(alpha = 0.25f)
                                    isPlaying -> palette.accent.copy(alpha = 0.16f)
                                    palette.isLight -> Color.White.copy(alpha = 0.70f)
                                    else -> Color.White.copy(alpha = 0.06f)
                                }
                            )
                            .border(
                                0.8.dp,
                                if (isPlaying || selected) Brush.linearGradient(listOf(palette.accent, palette.accentSecondary))
                                else Brush.linearGradient(listOf(Color.White.copy(alpha = 0.22f), Color.White.copy(alpha = 0.06f))),
                                RoundedCornerShape(16.dp)
                            )
                    palette.isLight ->
                        base
                            .padding(horizontal = 12.dp, vertical = 3.5.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(
                                when {
                                    selected || isPlaying -> palette.accent.copy(alpha = 0.12f)
                                    else -> palette.cardFallback
                                },
                                RoundedCornerShape(16.dp),
                            )
                            .border(1.dp, palette.cardBorder, RoundedCornerShape(16.dp))
                    else ->
                        base
                            .padding(horizontal = 12.dp, vertical = 3.5.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(
                                when {
                                    selected || isPlaying -> palette.accent.copy(alpha = 0.18f)
                                    else -> Color(0xFF16181D)
                                },
                                RoundedCornerShape(16.dp),
                            )
                            .border(0.8.dp, if (selected || isPlaying) palette.accent.copy(alpha = 0.5f) else Color(0xFF262A34), RoundedCornerShape(16.dp))
                }
            }
            .iosLiquidPress(pressSrc, scaleDown = 0.98f, sheenAlpha = 0.09f)
            .combinedClickable(
                interactionSource = pressSrc,
                indication = ripple(),
                onClick = onClick,
                onLongClick = onLong,
            )
            .padding(start = 10.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Thumbnail(resolved, if (item.audio) Modifier.size(48.dp) else Modifier.width(84.dp).height(48.dp))
        Column(Modifier.weight(1f).padding(start = 10.dp)) {
            val cleanDisplayTitle = item.title
                .replace(Regex("""(?i)^@[A-Za-z0-9_]+[\s\-_]*"""), "")
                .replace(Regex("""(?i)\.mkv$"""), "")
                .replace(Regex("""(?i)\.mp4$"""), "")
                .trim()
                .ifBlank { item.title }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    cleanDisplayTitle,
                    color = if (isPlaying) palette.accent else if (seen) palette.textSecondary else palette.textPrimary,
                    fontSize = 14.5.sp,
                    fontWeight = if (isPlaying) FontWeight.SemiBold else FontWeight.Normal,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (isPlaying && item.audio) {
                    Spacer(Modifier.width(6.dp))
                    PlayingAudioWaveBars(
                        modifier = Modifier.height(14.dp),
                        barCount = 4,
                        color = palette.accent,
                        isAnimating = true,
                    )
                } else if (!seen && showNewBadge) {
                    Spacer(Modifier.width(6.dp))
                    ModernNewBadge()
                }
            }
            Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                if (!item.audio && PlaybackRules.isStreamUrl(item.uri)) Badge("STREAM", Color(0xFF00838F))
                info?.subtitles?.firstOrNull()?.let { Badge(it, Color(0xFF00BE81)) }
                if (resolved.height > 0) Badge("${resolved.height}p", palette.chipBackground, palette.chipText)
                if (item.audio && item.duration > 0) Badge(durationText(item.duration), palette.chipBackground, palette.chipText)
                if (item.size > 0) Badge(sizeText(item.size), palette.chipBackground, palette.chipText)
            }
        }
        if (showMenu) ItemMenu(onAction, remove)
    }
}

@Composable
fun MediaTile(
    item: MediaItem,
    selected: Boolean,
    onClick: () -> Unit,
    onLong: () -> Unit,
    onAction: (String) -> Unit,
    remove: Boolean,
    modifier: Modifier = Modifier,
) {
    val palette = LocalAppPalette.current
    val glassEnabled = palette.isGlass
    val pressSrc = remember { MutableInteractionSource() }
    Column(
        modifier
            .let { base ->
                when {
                    glassEnabled ->
                        base
                            .clip(RoundedCornerShape(16.dp))
                            .background(
                                if (selected) palette.accent.copy(alpha = 0.22f)
                                else if (palette.isLight) Color.White.copy(alpha = 0.70f)
                                else Color.White.copy(alpha = 0.06f)
                            )
                            .border(
                                0.8.dp,
                                if (selected) Brush.linearGradient(listOf(palette.accent, palette.accentSecondary))
                                else Brush.linearGradient(listOf(Color.White.copy(alpha = 0.22f), Color.White.copy(alpha = 0.06f))),
                                RoundedCornerShape(16.dp)
                            )
                            .padding(6.dp)
                    palette.isLight ->
                        base
                            .clip(RoundedCornerShape(16.dp))
                            .background(if (selected) palette.accent.copy(alpha = 0.12f) else palette.cardFallback, RoundedCornerShape(16.dp))
                            .border(1.dp, palette.cardBorder, RoundedCornerShape(16.dp))
                            .padding(6.dp)
                    else ->
                        base.background(
                            if (selected) Color(0x55123044) else Color.Black,
                            RoundedCornerShape(6.dp),
                        )
                }
            }
            .iosLiquidPress(pressSrc, scaleDown = 0.95f, sheenAlpha = 0.12f)
            .combinedClickable(
                interactionSource = pressSrc,
                indication = ripple(),
                onClick = onClick,
                onLongClick = onLong,
            )
    ) {
        Thumbnail(item, Modifier.fillMaxWidth().height(92.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                item.title,
                Modifier.weight(1f),
                color = palette.textPrimary,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            ItemMenu(onAction, remove)
        }
    }
}

@Composable
fun ItemMenu(onAction: (String) -> Unit, remove: Boolean) {
    val palette = LocalAppPalette.current
    var expanded by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { expanded = true }, modifier = Modifier.size(36.dp)) {
            Icon(Icons.Default.MoreVert, "File options", tint = palette.textSecondary, modifier = Modifier.size(20.dp))
        }
        LiquidGlassPopupMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            listOf("Playlist", "Share", "Details", "Delete").forEach { action ->
                LiquidGlassPopupMenuItem(
                    text = {
                        Text(
                            when (action) {
                                "Playlist" -> "Add to playlist"
                                "Delete" -> "Delete"
                                else -> action
                            },
                            color = if (action == "Delete") Color(0xFFE53935) else palette.textPrimary,
                        )
                    },
                    leadingIcon = {
                        Icon(
                            when (action) {
                                "Playlist" -> Icons.Default.PlaylistAdd
                                "Share" -> Icons.Default.Share
                                "Details" -> Icons.Default.Info
                                else -> Icons.Default.DeleteOutline
                            },
                            null,
                            tint = if (action == "Delete") Color(0xFFE53935) else palette.textPrimary,
                            modifier = Modifier.size(18.dp),
                        )
                    },
                    onClick = {
                        expanded = false
                        onAction(action)
                    },
                )
            }
            if (remove) {
                LiquidGlassPopupMenuItem(
                    text = { Text("Remove", color = palette.textPrimary) },
                    leadingIcon = { Icon(Icons.Default.PlaylistRemove, null, tint = palette.textPrimary, modifier = Modifier.size(18.dp)) },
                    onClick = {
                        expanded = false
                        onAction("Remove")
                    },
                )
            }
        }
    }
}

@Composable
private fun SettingsGlassCard(
    palette: AppPalette,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(bottom = 12.dp)
            .frostedGlassChrome(
                enabled = palette.isGlass,
                shape = RoundedCornerShape(if (palette.isGlass) 18.dp else if (palette.isLight) 16.dp else 10.dp),
                tint = palette.cardTint,
                fallbackColor = palette.cardFallback,
                fallbackBorderColor = palette.cardBorder,
                isLight = palette.isLight,
            )
            .padding(horizontal = 14.dp, vertical = 12.dp),
        content = content,
    )
}

private const val MICA_GITHUB_URL = "https://github.com/AWT-SRIRAM/MICA"

@Composable
fun SettingsScreen(activity: MainActivity, onSettingsChanged: () -> Unit = {}) {
    val prefs = remember { Store.prefs(activity) }
    val palette = LocalAppPalette.current
    val glassEnabled = palette.isGlass
    val currentThemeMode by rememberAppThemeMode()
    var epoch by remember { mutableIntStateOf(0) }
    var about by remember { mutableStateOf(false) }
    var showFavAudioLangs by remember { mutableStateOf(false) }
    var showFavSubLangs by remember { mutableStateOf(false) }
    var pendingGithubRedirect by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    var checkingUpdate by remember { mutableStateOf(false) }
    var updateInfo by remember { mutableStateOf<UpdateInfo?>(null) }
    var showUpdateDialog by remember { mutableStateOf(false) }
    var notifTick by remember { mutableIntStateOf(0) }
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                notifTick++
                activity.service?.refreshNotification()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val listState = rememberLazyListState()
    key(epoch) {
        LazyColumn(
            Modifier.fillMaxSize(),
            state = listState,
            contentPadding = PaddingValues(
                start = 14.dp,
                top = 8.dp,
                end = 14.dp,
                bottom = if (glassEnabled) 126.dp else 88.dp,
            ),
        ) {
            item(key = "appearance") {
                SettingsGlassCard(palette) {
                    var expandedAppearance by remember { mutableStateOf(false) }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                            ) { expandedAppearance = !expandedAppearance },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("Appearance", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = palette.accent)
                            Text("Theme: ${currentThemeMode.label}", color = palette.textSecondary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
                            Icon(
                                if (expandedAppearance) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                                contentDescription = if (expandedAppearance) "Collapse" else "Expand",
                                tint = palette.accent,
                            )
                        }
                    }
                    AnimatedVisibility(visible = expandedAppearance) {
                        Column(Modifier.fillMaxWidth().padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            val rows = AppThemeMode.entries.chunked(2)
                            rows.forEach { pair ->
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    pair.forEach { mode ->
                                        val isSel = currentThemeMode == mode
                                        val swatchColor = when (mode) {
                                            AppThemeMode.LIGHT -> Color(0xFFF8FAFC)
                                            AppThemeMode.DARK -> Color(0xFF0B0F17)
                                            AppThemeMode.DARK_LIQUID_GLASS -> Color(0xFF0A2444)
                                            AppThemeMode.IOS_LIQUID_GLASS -> Color(0xFF38BDF8)
                                        }
                                        Row(
                                            modifier = Modifier
                                                .weight(1f)
                                                .clip(RoundedCornerShape(14.dp))
                                                .background(
                                                    if (isSel) palette.accent.copy(alpha = if (palette.isLight) 0.16f else 0.24f)
                                                    else if (palette.isLight) Color.White.copy(alpha = 0.65f)
                                                    else Color.White.copy(alpha = 0.06f)
                                                )
                                                .border(
                                                    width = if (isSel) 1.4.dp else 0.8.dp,
                                                    color = if (isSel) palette.accent else if (palette.isLight) palette.cardBorder else Color.White.copy(alpha = 0.14f),
                                                    shape = RoundedCornerShape(14.dp),
                                                )
                                                .clickable {
                                                    GlassTheme.setThemeMode(activity, mode)
                                                    epoch++
                                                }
                                                .padding(horizontal = 10.dp, vertical = 10.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Box(
                                                Modifier
                                                    .size(16.dp)
                                                    .clip(CircleShape)
                                                    .background(swatchColor)
                                                    .border(1.dp, if (isSel) palette.accent else palette.textSecondary.copy(alpha = 0.4f), CircleShape)
                                            )
                                            Spacer(Modifier.width(8.dp))
                                            Text(
                                                mode.label,
                                                color = if (isSel) palette.accent else palette.textPrimary,
                                                fontSize = 12.5.sp,
                                                fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            item(key = "notifications_island") {
                val nm = remember { activity.getSystemService(android.app.NotificationManager::class.java) }
                val notificationsOn = remember(notifTick, epoch) { nm.areNotificationsEnabled() }
                val overlayGranted = remember(notifTick, epoch) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) android.provider.Settings.canDrawOverlays(activity) else true
                }
                val warnColor = if (palette.isLight) Color(0xFFB45309) else Color(0xFFFBBF24)
                SettingsGlassCard(palette) {
                    var expandedNotifs by remember { mutableStateOf(false) }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                            ) { expandedNotifs = !expandedNotifs },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                "Notifications, Dynamic Island",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.accent,
                            )
                            Text(
                                "Control Center media card, camera pill",
                                color = palette.textSecondary,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
                            Icon(
                                if (expandedNotifs) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                                contentDescription = if (expandedNotifs) "Collapse" else "Expand",
                                tint = palette.accent,
                            )
                        }
                    }
                    AnimatedVisibility(visible = expandedNotifs) {
                        Column(Modifier.fillMaxWidth().padding(top = 6.dp)) {
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f).padding(end = 8.dp)) {
                                    Text("Control Center media card", color = palette.textPrimary, fontSize = 14.5.sp)
                                    Text("Show playback controls in notification shade", color = palette.textSecondary, fontSize = 12.sp)
                                }
                                TextButton(onClick = {
                                    val intent = Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                                        putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, activity.packageName)
                                    }
                                    runCatching { activity.startActivity(intent) }
                                }) {
                                    Text(if (notificationsOn) "Manage" else "Enable", color = palette.accent)
                                }
                            }
                            HorizontalDivider(Modifier.padding(vertical = 8.dp), color = palette.divider)
                            if (!overlayGranted) {
                                Row(
                                    Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(Modifier.weight(1f).padding(end = 8.dp)) {
                                        Text("Liquid Glass Dynamic Island", color = palette.textPrimary, fontSize = 14.5.sp)
                                        Text(
                                            "Allow display over apps for Dynamic Island without double notification",
                                            color = warnColor,
                                            fontSize = 12.sp,
                                            maxLines = 3,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    TextButton(onClick = {
                                        val overlayIntent = Intent(
                                            android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                            Uri.parse("package:${activity.packageName}"),
                                        )
                                        runCatching { activity.startActivity(overlayIntent) }
                                    }) {
                                        Text("Enable", color = palette.accent)
                                    }
                                }
                            } else {
                                var islandOn by remember(notifTick, epoch) {
                                    mutableStateOf(prefs.getBoolean("dynamic_island_overlay", false))
                                }
                                Row(
                                    Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(Modifier.weight(1f).padding(end = 12.dp)) {
                                        Text("Camera pill overlay", color = palette.textPrimary, fontSize = 14.5.sp)
                                        Text("Floating Liquid Glass mini-player pill", color = palette.textSecondary, fontSize = 12.sp)
                                    }
                                    Switch(
                                        checked = islandOn,
                                        onCheckedChange = { enabled ->
                                            islandOn = enabled
                                            prefs.edit().putBoolean("dynamic_island_overlay", enabled).apply()
                                            activity.service?.refreshNotification()
                                        },
                                    )
                                }
                                if (islandOn) {
                                    HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp), color = palette.cardBorder.copy(alpha = 0.5f))
                                    var notchLevel by remember(notifTick, epoch) {
                                        mutableStateOf(prefs.getBoolean("dynamic_island_notch_level", false))
                                    }
                                    Row(
                                        Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Column(Modifier.weight(1f).padding(end = 12.dp)) {
                                            Text("Align with camera notch", color = palette.textPrimary, fontSize = 14.sp)
                                            Text(
                                                if (notchLevel) "Positioned directly around camera cutout"
                                                else "Positioned cleanly below status bar",
                                                color = palette.textSecondary,
                                                fontSize = 12.sp,
                                            )
                                        }
                                        Switch(
                                            checked = notchLevel,
                                            onCheckedChange = { enabled ->
                                                notchLevel = enabled
                                                prefs.edit().putBoolean("dynamic_island_notch_level", enabled).apply()
                                                activity.service?.refreshNotification()
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
            item(key = "display_performance") {
                var highRefreshRate by remember(epoch) {
                    mutableStateOf(prefs.getBoolean("enable_high_refresh_rate", false))
                }
                SettingsGlassCard(palette) {
                    Text(
                        "Display, Performance",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.accent,
                    )
                    Row(
                        Modifier.fillMaxWidth().padding(top = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f).padding(end = 12.dp)) {
                            Text("High Refresh Rate (120Hz)", color = palette.textPrimary, fontSize = 14.5.sp)
                            Text("Use 120Hz for smoother scrolling", color = palette.textSecondary, fontSize = 12.sp)
                        }
                        Switch(
                            checked = highRefreshRate,
                            onCheckedChange = { enabled ->
                                highRefreshRate = enabled
                                prefs.edit().putBoolean("enable_high_refresh_rate", enabled).apply()
                                activity.applyRefreshRateSettings()
                            },
                        )
                    }
                }
            }
            item(key = "languages") {
                var expandedLanguages by remember { mutableStateOf(false) }
                val favAudioLangs = Store.favoriteAudioLanguages(activity)
                val favAudioSummary = favAudioLangs.mapNotNull { SubtitleTranslator.findLanguage(it)?.label }
                    .ifEmpty { listOf("Tamil") }
                    .joinToString(", ")
                val favSubLangs = Store.favoriteSubtitleLanguages(activity)
                val favSubSummary = favSubLangs.mapNotNull { SubtitleTranslator.findLanguage(it)?.label }
                    .ifEmpty { listOf("English") }
                    .joinToString(", ")
                SettingsGlassCard(palette) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                            ) { expandedLanguages = !expandedLanguages },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text("Languages", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = palette.accent)
                            Text(
                                "Audio: $favAudioSummary • Subtitles: $favSubSummary",
                                fontSize = 12.sp,
                                color = palette.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = 2.dp),
                            )
                        }
                        Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
                            Icon(
                                if (expandedLanguages) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                                contentDescription = if (expandedLanguages) "Collapse" else "Expand",
                                tint = palette.accent,
                            )
                        }
                    }
                    AnimatedVisibility(visible = expandedLanguages) {
                        Column(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f).padding(end = 8.dp)) {
                                    Text("Favorite audio languages", color = palette.textPrimary, fontSize = 14.5.sp)
                                    Text(favAudioSummary, color = palette.accentSecondary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                TextButton(onClick = { showFavAudioLangs = true }) { Text("Choose", color = palette.accent) }
                            }
                            Row(
                                Modifier.fillMaxWidth().padding(top = 6.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f).padding(end = 8.dp)) {
                                    Text("Favorite subtitle languages", color = palette.textPrimary, fontSize = 14.5.sp)
                                    Text(favSubSummary, color = palette.accentSecondary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                TextButton(onClick = { showFavSubLangs = true }) { Text("Choose", color = palette.accent) }
                            }
                            HorizontalDivider(Modifier.padding(vertical = 8.dp), color = palette.divider)
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f).padding(end = 12.dp)) {
                                    Text("Continue Watching card", color = palette.textPrimary, fontSize = 14.5.sp)
                                    Text("Show your last played video on the Home screen", color = palette.textSecondary, fontSize = 12.sp)
                                }
                                Switch(
                                    checked = Store.continueWatchingEnabled(activity),
                                    onCheckedChange = {
                                        Store.saveContinueWatchingEnabled(activity, it)
                                        epoch++
                                        onSettingsChanged()
                                    },
                                )
                            }
                        }
                    }
                }
            }
            item(key = "web_streaming") {
                SettingsGlassCard(palette) {
                    var expandedWebStreaming by remember { mutableStateOf(false) }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                            ) { expandedWebStreaming = !expandedWebStreaming },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Web, Streaming", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = palette.accent)
                            Text("Shorts quality, custom streaming links", color = palette.textSecondary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
                            Icon(
                                if (expandedWebStreaming) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                                contentDescription = if (expandedWebStreaming) "Collapse" else "Expand",
                                tint = palette.accent
                            )
                        }
                    }

                    AnimatedVisibility(visible = expandedWebStreaming) {
                        Column(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                            var ytQuality by remember { mutableStateOf(Store.prefs(activity).getString("yt_preferred_quality", "auto") ?: "auto") }
                            Text("YouTube / Shorts Quality", color = palette.textPrimary, fontSize = 13.5.sp, fontWeight = FontWeight.Medium)
                            Text("Preferred playback quality for Shorts, YouTube", color = palette.textSecondary, fontSize = 12.sp, modifier = Modifier.padding(bottom = 6.dp))
                            val ytQualities = listOf(
                                "auto" to "Auto",
                                "hd1080" to "1080p",
                                "hd720" to "720p",
                                "large" to "480p",
                                "medium" to "360p",
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(bottom = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                ytQualities.forEach { (key, label) ->
                                    val isSel = ytQuality == key
                                    FilterChip(
                                        selected = isSel,
                                        onClick = {
                                            ytQuality = key
                                            Store.prefs(activity).edit().putString("yt_preferred_quality", key).apply()
                                        },
                                        label = { Text(label, fontSize = 12.sp) },
                                    )
                                }
                            }
                            var animeUrl by remember { mutableStateOf(Store.prefs(activity).getString("mica_anime_url", "https://myanimes.in/") ?: "https://myanimes.in/") }
                            var cartoonUrl by remember { mutableStateOf(Store.prefs(activity).getString("mica_tamilcartoons_url", "https://tamilcartoonsrare.in/") ?: "https://tamilcartoonsrare.in/") }

                            OutlinedTextField(
                                value = animeUrl,
                                onValueChange = {
                                    animeUrl = it
                                    Store.prefs(activity).edit().putString("mica_anime_url", it.trim()).apply()
                                },
                                label = { Text("Anime Stream URL") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = palette.accent,
                                    unfocusedBorderColor = palette.cardBorder,
                                    focusedTextColor = palette.textPrimary,
                                    unfocusedTextColor = palette.textPrimary
                                )
                            )

                            OutlinedTextField(
                                value = cartoonUrl,
                                onValueChange = {
                                    cartoonUrl = it
                                    Store.prefs(activity).edit().putString("mica_tamilcartoons_url", it.trim()).apply()
                                },
                                label = { Text("Tamil Cartoons URL") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = palette.accent,
                                    unfocusedBorderColor = palette.cardBorder,
                                    focusedTextColor = palette.textPrimary,
                                    unfocusedTextColor = palette.textPrimary
                                )
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                                horizontalArrangement = Arrangement.End
                            ) {
                                TextButton(
                                    onClick = {
                                        animeUrl = "https://myanimes.in/"
                                        cartoonUrl = "https://tamilcartoonsrare.in/"
                                        Store.prefs(activity).edit()
                                            .putString("mica_anime_url", "https://myanimes.in/")
                                            .putString("mica_tamilcartoons_url", "https://tamilcartoonsrare.in/")
                                            .apply()
                                        epoch++
                                    }
                                ) {
                                    Icon(Icons.Default.Refresh, null, tint = palette.accent, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Reset to Defaults", color = palette.accent)
                                }
                            }
                        }
                    }

                }
            }
            item(key = "cloud_ai_access") {
                var expandedCloudAi by remember { mutableStateOf(false) }
                var aiUnlocked by remember(epoch) { mutableStateOf(AiAccessGate.isUnlocked(activity)) }
                var totpInput by remember { mutableStateOf("") }
                var totpError by remember { mutableStateOf<String?>(null) }
                SettingsGlassCard(palette) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                            ) { expandedCloudAi = !expandedCloudAi },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "Cloud AI Access",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.accent,
                            )
                            Text(
                                if (aiUnlocked) "Active" else "Restricted",
                                fontSize = 12.sp,
                                color = if (aiUnlocked) palette.accentSecondary else palette.textSecondary,
                                modifier = Modifier.padding(top = 2.dp),
                            )
                        }
                        Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
                            Icon(
                                if (expandedCloudAi) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                                contentDescription = if (expandedCloudAi) "Collapse" else "Expand",
                                tint = palette.accent,
                            )
                        }
                    }

                    AnimatedVisibility(visible = expandedCloudAi) {
                        Column(Modifier.fillMaxWidth().padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (aiUnlocked) {
                                Row(
                                    Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.End,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    TextButton(onClick = {
                                        AiAccessGate.lock(activity)
                                        aiUnlocked = false
                                        totpInput = ""
                                        totpError = null
                                        epoch++
                                    }) {
                                        Icon(Icons.Default.Lock, null, tint = palette.accent, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Revoke Access", color = palette.accent)
                                    }
                                }
                            } else {
                                Row(
                                    Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    OutlinedTextField(
                                        value = totpInput,
                                        onValueChange = { raw ->
                                            totpInput = raw.take(16)
                                            totpError = null
                                        },
                                        label = { Text("Authenticator code") },
                                        singleLine = true,
                                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                                            keyboardType = androidx.compose.ui.text.input.KeyboardType.Number,
                                        ),
                                        modifier = Modifier.weight(1f),
                                        colors = OutlinedTextFieldDefaults.colors(
                                            focusedBorderColor = palette.accent,
                                            unfocusedBorderColor = palette.cardBorder,
                                            focusedTextColor = palette.textPrimary,
                                            unfocusedTextColor = palette.textPrimary,
                                        ),
                                    )
                                    Button(
                                        enabled = totpInput.count { it.isDigit() } in listOf(6, 8),
                                        onClick = {
                                            when (AiAccessGate.verifyAndUnlockDetailed(activity, totpInput)) {
                                                AiAccessGate.VerifyResult.UNLOCKED -> {
                                                    aiUnlocked = true
                                                    totpInput = ""
                                                    totpError = null
                                                    expandedCloudAi = false
                                                    epoch++
                                                }
                                                AiAccessGate.VerifyResult.SECRET_NOT_CONFIGURED -> {
                                                    totpError = "No authenticator secret is configured in this APK build."
                                                }
                                                AiAccessGate.VerifyResult.SECRET_MALFORMED -> {
                                                    totpError = "Authenticator secret format in this build is invalid."
                                                }
                                                AiAccessGate.VerifyResult.INVALID_OR_EXPIRED -> {
                                                    val keyId = AiAccessGate.secretKeyFingerprint()
                                                    val utcNow = AiAccessGate.utcTimeFormatted()
                                                    totpError = "Code did not match (Key ID: $keyId • UTC $utcNow)"
                                                }
                                            }
                                        },
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = palette.accent,
                                            contentColor = Color.White,
                                        ),
                                    ) {
                                        Text("Verify", fontWeight = FontWeight.SemiBold)
                                    }
                                }
                                if (totpError != null) {
                                    Text(
                                        totpError!!,
                                        color = Color(0xFFEF4444),
                                        fontSize = 12.sp,
                                    )
                                }
                            }
                        }
                    }
                }
            }
            item(key = "cloud_sync") {
                var syncInput by remember { mutableStateOf(CloudLibrarySync.getUsername(activity)) }
                var syncActiveUser by remember { mutableStateOf(CloudLibrarySync.getUsername(activity)) }
                var syncBusy by remember { mutableStateOf(false) }
                var syncExpanded by remember { mutableStateOf(false) }
                var syncStatus by remember {
                    mutableStateOf(
                        if (syncActiveUser.isNotBlank()) "Linked as @$syncActiveUser"
                        else "Enter a username to sync Liked Songs & Playlists across Phone, Web & PC"
                    )
                }
                LaunchedEffect(syncActiveUser) {
                    if (syncActiveUser.isNotBlank()) {
                        val res = CloudLibrarySync.syncNow(activity, syncActiveUser)
                        if (res.ok) syncStatus = res.message
                        while (true) {
                            kotlinx.coroutines.delay(3000L)
                            val updated = CloudLibrarySync.pullIfChanged(activity)
                            if (updated != null && updated.ok) {
                                syncStatus = updated.message
                            }
                        }
                    }
                }
                SettingsGlassCard(palette) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                            ) { syncExpanded = !syncExpanded },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("Cross-Device Library Sync", color = palette.accent, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                            Text(
                                syncStatus,
                                color = if (syncActiveUser.isNotBlank()) palette.accentSecondary else palette.textSecondary,
                                fontSize = 12.sp,
                                maxLines = 1,
                            )
                        }
                        Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
                            Icon(
                                if (syncExpanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                                contentDescription = if (syncExpanded) "Collapse" else "Expand",
                                tint = palette.accent,
                            )
                        }
                    }
                    AnimatedVisibility(visible = syncExpanded) {
                        Column {
                            Spacer(Modifier.height(10.dp))
                            OutlinedTextField(
                                value = syncInput,
                                onValueChange = { syncInput = it },
                                singleLine = true,
                                placeholder = { Text("Username (e.g. sriram)", fontSize = 13.sp) },
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Spacer(Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    enabled = !syncBusy,
                                    onClick = {
                                        syncBusy = true
                                        scope.launch {
                                            val res = CloudLibrarySync.syncNow(activity, syncInput)
                                            syncBusy = false
                                            if (res.ok) syncActiveUser = res.username
                                            syncStatus = res.message
                                        }
                                    },
                                ) {
                                    Text(if (syncBusy) "Syncing..." else if (syncActiveUser.isNotBlank()) "Sync Now" else "Link Username")
                                }
                                if (syncActiveUser.isNotBlank()) {
                                    TextButton(
                                        onClick = {
                                            CloudLibrarySync.setUsername(activity, null)
                                            syncActiveUser = ""
                                            syncInput = ""
                                            syncStatus = "Unlinked"
                                        },
                                    ) {
                                        Text("Unlink", color = Color(0xFFF43F5E))
                                    }
                                }
                            }
                        }
                    }
                }
            }
            item(key = "about") {
                SettingsGlassCard(palette) {
                    Text("MICA ${BuildConfig.VERSION_NAME}", color = palette.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        "By SRIRAM S & ANTIGRAVITY",
                        color = palette.accentSecondary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                    Text("LibVLC 3.7.7", color = palette.textSecondary, fontSize = 12.sp, modifier = Modifier.padding(top = 2.dp))
                    HorizontalDivider(Modifier.padding(vertical = 10.dp), color = palette.divider)
                    val updateSrc = remember { MutableInteractionSource() }
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .iosLiquidPress(updateSrc, scaleDown = 0.98f)
                            .clickable(interactionSource = updateSrc, indication = ripple(), enabled = !checkingUpdate) {
                                checkingUpdate = true
                                scope.launch(Dispatchers.IO) {
                                    val info = UpdateChecker.check(BuildConfig.VERSION_NAME)
                                    withContext(Dispatchers.Main) {
                                        checkingUpdate = false
                                        updateInfo = info
                                        showUpdateDialog = true
                                    }
                                }
                            }
                            .padding(vertical = 8.dp, horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (checkingUpdate) {
                            CircularProgressIndicator(modifier = Modifier.size(20.dp), color = palette.accent, strokeWidth = 2.dp)
                        } else {
                            Icon(Icons.Default.SystemUpdate, null, tint = palette.accent, modifier = Modifier.size(20.dp))
                        }
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text("Check for updates", color = palette.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                            Text(if (checkingUpdate) "Checking releases..." else "Version ${BuildConfig.VERSION_NAME}", color = palette.accentSecondary, fontSize = 11.5.sp)
                        }
                        Icon(Icons.Default.ChevronRight, null, tint = palette.textSecondary, modifier = Modifier.size(18.dp))
                    }
                    val tourSrc = remember { MutableInteractionSource() }
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .iosLiquidPress(tourSrc, scaleDown = 0.98f)
                            .clickable(interactionSource = tourSrc, indication = ripple()) {
                                IntroManager.resetIntro(activity)
                                activity.showIntroScreen = true
                            }
                            .padding(vertical = 8.dp, horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Default.HelpOutline, null, tint = palette.accent, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text("Feature Tour, Intro", color = palette.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                            Text("Replay the MICA welcome walkthrough", color = palette.textSecondary, fontSize = 11.5.sp)
                        }
                        Icon(Icons.Default.ChevronRight, null, tint = palette.textSecondary, modifier = Modifier.size(18.dp))
                    }
                    val ghSrc = remember { MutableInteractionSource() }
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .iosLiquidPress(ghSrc, scaleDown = 0.98f)
                            .clickable(interactionSource = ghSrc, indication = ripple()) {
                                pendingGithubRedirect = true
                            }
                            .padding(vertical = 8.dp, horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Default.OpenInBrowser, null, tint = palette.accent, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text("GitHub Repository", color = palette.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                            Text("github.com/AWT-SRIRAM/MICA", color = palette.accentSecondary, fontSize = 11.5.sp)
                        }
                        Icon(Icons.Default.ChevronRight, null, tint = palette.textSecondary, modifier = Modifier.size(18.dp))
                    }
                    val licSrc = remember { MutableInteractionSource() }
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .iosLiquidPress(licSrc, scaleDown = 0.98f)
                            .clickable(interactionSource = licSrc, indication = ripple()) { about = true }
                            .padding(vertical = 8.dp, horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Default.Info, null, tint = palette.accent, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text("Open-source licenses", color = palette.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                        }
                        Icon(Icons.Default.ChevronRight, null, tint = palette.textSecondary, modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
    }
    if (pendingGithubRedirect) {
        AlertDialog(
            modifier = Modifier.fillMaxWidth(0.92f),
            properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
            onDismissRequest = { pendingGithubRedirect = false },
            title = {
                Text(
                    "Open GitHub Repository?",
                    color = palette.textPrimary,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 17.sp,
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "You will be redirected to the official repository by SRIRAM S & ANTIGRAVITY in your browser:",
                        color = palette.textSecondary,
                        fontSize = 13.sp,
                    )
                    Text(
                        MICA_GITHUB_URL,
                        color = palette.accent,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(palette.cardFallback, RoundedCornerShape(8.dp))
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        pendingGithubRedirect = false
                        runCatching {
                            activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(MICA_GITHUB_URL)))
                        }.onFailure {
                            activity.toast("No browser app found.")
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = Color.White),
                ) {
                    Text("Open in Browser", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingGithubRedirect = false }) {
                    Text("Cancel", color = palette.textSecondary)
                }
            },
            containerColor = palette.surface,
        )
    }
    if (showUpdateDialog) {
        val info = updateInfo
        AlertDialog(
            modifier = Modifier.fillMaxWidth(0.92f),
            properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
            onDismissRequest = { showUpdateDialog = false },
            title = {
                Text(
                    when {
                        info?.isAvailable == true -> "Update Available"
                        info?.checkSucceeded == true -> "MICA is up to date"
                        else -> "Unable to Check Updates"
                    },
                    color = palette.textPrimary,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 17.sp,
                )
            },
            text = {
                Column(
                    Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    when {
                        info?.isAvailable == true -> {
                            Text("A new release (${info.latestVersion}) is available on GitHub.", color = palette.textSecondary, fontSize = 13.5.sp)
                            if (info.changelog.isNotBlank()) {
                                Spacer(Modifier.height(6.dp))
                                Text("What's New", color = palette.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                Text(info.changelog, color = palette.textPrimary, fontSize = 12.5.sp)
                            }
                        }
                        info?.checkSucceeded == true -> {
                            Text("MICA v${BuildConfig.VERSION_NAME} is the latest version (GitHub latest: v${info.latestVersion}).", color = palette.textSecondary, fontSize = 13.5.sp)
                        }
                        else -> {
                            Text(
                                info?.errorMessage?.ifBlank { "Could not reach GitHub Releases right now." }
                                    ?: "Could not reach GitHub Releases right now. Check your internet connection or try again later.",
                                color = palette.textSecondary,
                                fontSize = 13.5.sp,
                            )
                        }
                    }
                }
            },
            confirmButton = {
                if (info?.isAvailable == true) {
                    val targetUrl = info.downloadUrl.takeIf { it.isNotBlank() } ?: info.releasePageUrl.takeIf { it.isNotBlank() } ?: "https://github.com/AWT-SRIRAM/MICA/releases"
                    Button(
                        onClick = {
                            showUpdateDialog = false
                            runCatching {
                                val browserIntent = Intent(Intent.ACTION_VIEW, Uri.parse(targetUrl))
                                activity.startActivity(browserIntent)
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = Color.White),
                    ) {
                        Text("Download", fontWeight = FontWeight.Bold)
                    }
                } else {
                    TextButton(onClick = { showUpdateDialog = false }) {
                        Text("OK", color = palette.accent)
                    }
                }
            },
            dismissButton = {
                if (info?.isAvailable == true) {
                    TextButton(onClick = { showUpdateDialog = false }) {
                        Text("Later", color = palette.textSecondary)
                    }
                }
            },
            containerColor = palette.surface,
        )
    }
    if (showFavAudioLangs) {
        var currentFavs by remember(showFavAudioLangs) { mutableStateOf(Store.favoriteAudioLanguages(activity)) }
        LanguagePickerDialog(
            title = "Favorite Audio Languages",
            selectedCodes = currentFavs.toSet(),
            multiSelect = true,
            inPlayer = false,
            onToggleFavorite = { spec ->
                Store.toggleFavoriteAudioLanguage(activity, spec.code)
                currentFavs = Store.favoriteAudioLanguages(activity)
            },
            onSelect = { spec ->
                Store.toggleFavoriteAudioLanguage(activity, spec.code)
                currentFavs = Store.favoriteAudioLanguages(activity)
            },
            onDismiss = {
                showFavAudioLangs = false
                epoch++
            },
        )
    }
    if (showFavSubLangs) {
        var currentFavs by remember(showFavSubLangs) { mutableStateOf(Store.favoriteSubtitleLanguages(activity)) }
        LanguagePickerDialog(
            title = "Favorite Subtitle Languages",
            selectedCodes = currentFavs.toSet(),
            multiSelect = true,
            inPlayer = false,
            onToggleFavorite = { spec ->
                val updated = if (spec.code in currentFavs) currentFavs - spec.code else listOf(spec.code) + currentFavs
                val clean = if (updated.isEmpty()) listOf("en") else updated
                Store.saveFavoriteSubtitleLanguages(activity, clean)
                currentFavs = Store.favoriteSubtitleLanguages(activity)
            },
            onSelect = { spec ->
                val updated = if (spec.code in currentFavs) currentFavs - spec.code else listOf(spec.code) + currentFavs
                val clean = if (updated.isEmpty()) listOf("en") else updated
                Store.saveFavoriteSubtitleLanguages(activity, clean)
                currentFavs = Store.favoriteSubtitleLanguages(activity)
            },
            onDismiss = {
                showFavSubLangs = false
                epoch++
            },
        )
    }
    if (about) {
        OpenSourceLicensesDialog(
            activity = activity,
            onDismiss = { about = false },
        )
    }
}

private data class LicenseSummaryEntry(
    val name: String,
    val author: String,
    val licenseBadge: String,
    val summary: String,
)

@Composable
private fun OpenSourceLicensesDialog(
    activity: MainActivity,
    onDismiss: () -> Unit,
) {
    val palette = LocalAppPalette.current
    var showFullTexts by remember { mutableStateOf(false) }
    var licenseChoice by remember { mutableStateOf("Notices") }
    var pendingGithubRedirect by remember { mutableStateOf(false) }
    val licenseText by produceState("", showFullTexts, licenseChoice) {
        if (showFullTexts) {
            value = withContext(Dispatchers.IO) {
                val file = when (licenseChoice) {
                    "LGPL" -> "LGPL-2.1.txt"
                    "Apache" -> "Apache-2.0.txt"
                    else -> "Third-party-notices.txt"
                }
                activity.assets.open("licenses/$file").bufferedReader().use { it.readText() }
            }
        }
    }
    val entries = remember {
        listOf(
            LicenseSummaryEntry(
                name = "MICA (App Source)",
                author = "SRIRAM S & ANTIGRAVITY",
                licenseBadge = "MIT",
                summary = "Ad-free offline multimedia player application source code hosted on GitHub.",
            ),
            LicenseSummaryEntry(
                name = "LibVLC Android 3.7.7",
                author = "VideoLAN & contributors",
                licenseBadge = "LGPL-2.1",
                summary = "Core video/audio decoding & playback engine. Unmodified ARM64 binary; source & build recipes are supplied for relinking.",
            ),
            LicenseSummaryEntry(
                name = "AndroidX, Compose & Room",
                author = "Android Open Source Project",
                licenseBadge = "Apache-2.0",
                summary = "Jetpack Compose UI toolkit, Material 3, Media & Room local storage.",
            ),
            LicenseSummaryEntry(
                name = "Kotlin & kotlinx.coroutines",
                author = "JetBrains & contributors",
                licenseBadge = "Apache-2.0",
                summary = "Programming language runtime and asynchronous coroutine library.",
            ),
            LicenseSummaryEntry(
                name = "AndroidLiquidGlass (Backdrop)",
                author = "Kyant0 & contributors",
                licenseBadge = "Apache-2.0",
                summary = "Real-time optical blur, refraction, and frosted Liquid Glass card surfaces.",
            ),
            LicenseSummaryEntry(
                name = "LLVM libc++ Runtime",
                author = "LLVM Project contributors",
                licenseBadge = "Apache-2.0 w/ LLVM",
                summary = "Standard C++ runtime library bundled inside the upstream LibVLC package.",
            ),
            LicenseSummaryEntry(
                name = "Icons & Reference Assets",
                author = "Third-party notices",
                licenseBadge = "Notice",
                summary = "Material UI icons come from AndroidX; the launcher icon reuses your requested reference logo (excluded from MIT).",
            ),
        )
    }

    LiquidGlassAlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Default.Info, null, tint = palette.accent, modifier = Modifier.size(20.dp))
                Text("Open-source licenses", fontWeight = FontWeight.SemiBold)
            }
        },
        text = {
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    "MICA is built with trusted open-source libraries. Here is a quick, readable summary of what each component does:",
                    color = palette.textSecondary,
                    fontSize = 12.5.sp,
                )
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(palette.accent.copy(alpha = 0.12f))
                        .border(0.8.dp, palette.accent.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
                        .clickable {
                            pendingGithubRedirect = true
                        }
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(Icons.Default.OpenInBrowser, null, tint = palette.accent, modifier = Modifier.size(18.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Source Code on GitHub", color = palette.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        Text("github.com/AWT-SRIRAM/MICA", color = palette.textPrimary, fontSize = 11.5.sp)
                    }
                    Icon(Icons.Default.ChevronRight, null, tint = palette.accent, modifier = Modifier.size(16.dp))
                }
                entries.forEach { entry ->
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (palette.isLight) palette.chipBackground.copy(alpha = 0.7f) else Color.White.copy(alpha = 0.06f))
                            .border(0.7.dp, palette.cardBorder, RoundedCornerShape(12.dp))
                            .padding(horizontal = 11.dp, vertical = 9.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                entry.name,
                                color = palette.textPrimary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.weight(1f).padding(end = 6.dp),
                            )
                            Text(
                                entry.licenseBadge,
                                color = palette.accent,
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(palette.accent.copy(alpha = 0.14f))
                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                        Text(entry.author, color = palette.accentSecondary, fontSize = 11.sp)
                        Text(entry.summary, color = palette.textSecondary, fontSize = 11.5.sp)
                    }
                }
                TextButton(
                    onClick = { showFullTexts = !showFullTexts },
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp),
                ) {
                    Text(
                        if (showFullTexts) "Hide full legal texts ▴" else "View full legal license texts ▾",
                        color = palette.accent,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                if (showFullTexts) {
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("Notices" to "Notices", "LGPL" to "LGPL 2.1", "Apache" to "Apache 2.0").forEach { (key, label) ->
                            FilterChip(
                                selected = licenseChoice == key,
                                onClick = { licenseChoice = key },
                                label = { Text(label, fontSize = 11.5.sp) },
                            )
                        }
                    }
                    Text(
                        licenseText.ifBlank { "Loading…" },
                        color = palette.textSecondary,
                        fontSize = 10.5.sp,
                        lineHeight = 14.sp,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Close", color = palette.accent, fontWeight = FontWeight.SemiBold)
            }
        },
    )
    if (pendingGithubRedirect) {
        AlertDialog(
            modifier = Modifier.fillMaxWidth(0.92f),
            properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
            onDismissRequest = { pendingGithubRedirect = false },
            title = {
                Text(
                    "Open GitHub Repository?",
                    color = palette.textPrimary,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 17.sp,
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "You will be redirected to the official repository by SRIRAM S & ANTIGRAVITY in your browser:",
                        color = palette.textSecondary,
                        fontSize = 13.sp,
                    )
                    Text(
                        MICA_GITHUB_URL,
                        color = palette.accent,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(palette.cardFallback, RoundedCornerShape(8.dp))
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        pendingGithubRedirect = false
                        runCatching {
                            activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(MICA_GITHUB_URL)))
                        }.onFailure {
                            activity.toast("No browser app found.")
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = Color.White),
                ) {
                    Text("Open in Browser", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingGithubRedirect = false }) {
                    Text("Cancel", color = palette.textSecondary)
                }
            },
            containerColor = palette.surface,
        )
    }
}

@Composable
fun PlayerScreen(activity: MainActivity, service: PlaybackService, state: PlayerState) {
    if (state.item?.audio == true) { MusicPlayerScreen(activity, service, state); return }
    val configuration = androidx.compose.ui.platform.LocalConfiguration.current
    LaunchedEffect(configuration.orientation, configuration.screenWidthDp, configuration.screenHeightDp) {
        service.refreshVideoLayoutAfterPip()
    }
    val glassEnabled by rememberGlassEnabled()
    var controls by activity::playerControlsVisible
    var locked by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf<String?>(null) }
    var touched by remember { mutableLongStateOf(SystemClock.uptimeMillis()) }
    fun touch() {
        touched = SystemClock.uptimeMillis()
        controls = true
    }
    var wasPlayingBeforeMenu by remember { mutableStateOf(false) }

    fun openPlayerMenu(name: String) {
        if (menu == null) {
            wasPlayingBeforeMenu = service.state.value.playing
            if (wasPlayingBeforeMenu) {
                service.pause(false)
            }
        }
        menu = name
        touch()
    }

    fun closePlayerMenu() {
        val wasPlaying = wasPlayingBeforeMenu
        menu = null
        wasPlayingBeforeMenu = false
        touch()
        if (wasPlaying) {
            service.play()
        }
    }
    var subtitleStyle by remember { mutableStateOf(SubtitleStyle.load(activity)) }
    var subtitleResizeMode by remember { mutableStateOf(false) }
    // Automatically disable CC resize mode after 5 seconds of video playing
    LaunchedEffect(subtitleResizeMode, state.playing) {
        if (subtitleResizeMode && state.playing) {
            delay(5000L)
            subtitleResizeMode = false
        }
    }
    var feedback by remember { mutableStateOf<PlayerFeedback?>(null) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var panX by remember { mutableFloatStateOf(0f) }
    var panY by remember { mutableFloatStateOf(0f) }
    val aspectOption by service.aspectMode.collectAsState()
    val sleepMode by service.sleepTimerMode.collectAsState()
    val sleepRemaining by service.sleepTimerRemainingMs.collectAsState()
    var dragPosition by remember { mutableStateOf<Long?>(null) }
    var attachedLayout by remember { mutableStateOf<VLCVideoLayout?>(null) }
    val latest by rememberUpdatedState(state)
    LaunchedEffect(state.item?.uri) {
        zoom = 1f
        panX = 0f
        panY = 0f
    }
    LaunchedEffect(aspectOption) {
        zoom = 1f
        panX = 0f
        panY = 0f
    }
    LaunchedEffect(activity.inPip) {
        zoom = 1f
        panX = 0f
        panY = 0f
    }
    LaunchedEffect(state.item?.uri, state.videoWidth, state.videoHeight, activity.inPip) { activity.videoOrientation(state) }
    LaunchedEffect(state.item?.uri, state.videoWidth, state.videoHeight, state.playing, state.buffering, activity.showPlayer, activity.pipSourceRect) {
        activity.updatePipParams()
    }
    LaunchedEffect(controls, state.subtitleTrack, state.plainSubtitle, subtitleStyle, activity.inPip) {
        service.updateSubtitlePlacement(controls && !activity.inPip, activity.inPip)
    }
    // Reveal top system status bar (clock, battery %, notifications) on screen tap & pause; hide when controls fade out
    val showStatusBar = (controls || !state.playing) && !activity.inPip
    LaunchedEffect(showStatusBar) {
        val insetsController = WindowInsetsControllerCompat(activity.window, activity.window.decorView)
        if (showStatusBar) {
            insetsController.show(WindowInsetsCompat.Type.statusBars())
        } else {
            insetsController.hide(WindowInsetsCompat.Type.statusBars())
        }
    }
    val audioManager = remember { activity.getSystemService(AudioManager::class.java) }
    val scope = rememberCoroutineScope()
    var feedbackJob by remember { mutableStateOf<Job?>(null) }
    val playerDarkScheme = remember {
        darkColorScheme(
            primary = Accent,
            secondary = Cyan,
            background = Color.Black,
            surface = Panel,
            onBackground = Color.White,
            onSurface = Color.White,
            surfaceVariant = Color(0xFF232934),
            onSurfaceVariant = Color(0xFFD5DCE8),
        )
    }
    fun hint(value: PlayerFeedback) {
        feedback = value
        feedbackJob?.cancel()
        feedbackJob =
            scope.launch {
                delay(650L)
                feedback = null
            }
    }
    var showQualityMenu by remember { mutableStateOf(false) }
    var selectedStreamQuality by remember { mutableStateOf("Auto (Adaptive)") }

    LaunchedEffect(service.finished, state.item?.audio) {
        if (service.finished && state.item?.audio == false && activity.activeBrowserUrl != null) {
            activity.exitPlayer()
        }
    }

    fun stepSubtitleScale(up: Boolean) {
        if (!service.areSubtitlesEnabled()) {
            service.toggleSubtitlesMaster()
        }
        val currentScale = subtitleStyle.scale
        val targetScale = if (up) {
            when {
                currentScale < 90 -> 100
                currentScale in 90..115 -> 125
                currentScale in 116..140 -> 150
                currentScale in 141..165 -> 175
                currentScale in 166..190 -> 200
                else -> 75
            }
        } else {
            when {
                currentScale > 185 -> 175
                currentScale in 160..185 -> 150
                currentScale in 135..159 -> 125
                currentScale in 110..134 -> 100
                currentScale in 85..109 -> 75
                else -> 200
            }
        }
        val updatedStyle = subtitleStyle.copy(scale = targetScale)
        updatedStyle.save(activity)
        service.subtitleStyle(updatedStyle)
        subtitleStyle = updatedStyle
        hint(PlayerFeedback.Message("Subtitle Size: ${targetScale}%"))
        touch()
        hint(PlayerFeedback.SubtitleScale(targetScale))
    }
    val videoEnteredAt = remember { android.os.SystemClock.elapsedRealtime() }
    val hardwareVolume by service.volumeKeyEvent.collectAsState()
    LaunchedEffect(hardwareVolume) {
        val ev = hardwareVolume ?: return@LaunchedEffect
        if (ev.first >= videoEnteredAt) {
            hint(PlayerFeedback.Level(brightness = false, percent = ev.second))
        }
    }
    LaunchedEffect(state.playing) {
        if (!state.playing && !locked) {
            controls = true
        }
    }
    LaunchedEffect(touched, state.playing, menu, locked) {
        if (state.playing && menu == null && !locked) {
            delay(2500)
            controls = false
        }
    }
    LaunchedEffect(state.playing, state.position, state.duration) {
        if (!state.playing && state.duration > 0 && state.position >= state.duration - 800L && state.item?.audio == false) {
            delay(350)
            activity.exitPlayer()
        }
    }
    BackHandler(!activity.inPip) {
        if (menu != null) { closePlayerMenu() } else if (locked) {
            locked = false
            controls = true
        } else activity.exitPlayer()
    }
    DisposableEffect(service) {
        activity.immersive(true)
        onDispose {
            activity.immersive(false)
            service.endTemporarySpeed()
            service.detachVideo(attachedLayout)
            activity.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            val insetsController = WindowInsetsControllerCompat(activity.window, activity.window.decorView)
            insetsController.show(WindowInsetsCompat.Type.systemBars())
            activity.restoreSystemOrientation()
        }
    }
    MaterialTheme(colorScheme = playerDarkScheme) {
        CompositionLocalProvider(LocalContentColor provides Color.White) {
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            factory = { context ->
                CenteredVLCVideoLayout(context).also { layout ->
                    attachedLayout = layout
                    service.attachVideo(layout)
                    layout.addOnLayoutChangeListener { _, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom ->
                        if (right - left != oldRight - oldLeft || bottom - top != oldBottom - oldTop) {
                            service.refreshVideoLayoutAfterPip()
                        }
                    }
                }
            },
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = zoom
                    scaleY = zoom
                    translationX = panX
                    translationY = panY
                }
                .onGloballyPositioned { coords ->
                    val b = coords.boundsInWindow()
                    if (b.width > 0f && b.height > 0f) {
                        activity.pipSourceRect = android.graphics.Rect(
                            b.left.toInt(),
                            b.top.toInt(),
                            b.right.toInt(),
                            b.bottom.toInt(),
                        )
                    }
                },
            update = { service.updateSubtitlePlacement(controls && !activity.inPip, activity.inPip) },
            onRelease = { layout -> service.detachVideo(layout) },
        )
        NativeSubtitleOverlay(
            service = service,
            controlsVisible = controls && !activity.inPip,
            isInPip = activity.inPip,
            modifier = Modifier.fillMaxSize(),
        )
        if (state.item?.audio == true)
            Column(
                Modifier.align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(Icons.Default.GraphicEq, null, tint = Accent, modifier = Modifier.size(90.dp))
                Text("Audio playback", color = Muted)
            }
        if (!activity.inPip) {
            var showUnlockPrompt by remember { mutableStateOf(false) }
            var unlockTimerJob by remember { mutableStateOf<Job?>(null) }
            val lockTapSrc = remember { MutableInteractionSource() }
            Box(
                Modifier.fillMaxSize()
                    .then(
                        if (locked) {
                            Modifier.clickable(
                                interactionSource = lockTapSrc,
                                indication = null,
                            ) {
                                showUnlockPrompt = true
                                unlockTimerJob?.cancel()
                                unlockTimerJob = scope.launch {
                                    delay(1800L)
                                    showUnlockPrompt = false
                                }
                            }
                        } else {
                            Modifier.videoGestures(
                                activity, service, locked, menu == null && !activity.inPip,
                                aspectOption.label, zoom, { z ->
                                    zoom = z
                                    if (z <= 1.02f) {
                                        panX = 0f
                                        panY = 0f
                                    }
                                }, {
                                    controls = !controls
                                    touched = SystemClock.uptimeMillis()
                                }, { dragPosition = it }, { value ->
                                    feedbackJob?.cancel()
                                    feedback = value
                                    if (value != null && value !is PlayerFeedback.Speed) {
                                        feedbackJob = scope.launch {
                                            delay(650L)
                                            feedback = null
                                        }
                                    }
                                },
                                onPan = { dx, dy ->
                                    if (zoom > 1.02f) {
                                        panX += dx
                                        panY += dy
                                    }
                                },
                                subtitlesEnabled = service.areSubtitlesEnabled(),
                                subtitleScale = subtitleStyle.scale,
                                onSubtitleScale = { newScale ->
                                    val updated = subtitleStyle.copy(scale = newScale)
                                    updated.save(activity)
                                    subtitleStyle = updated
                                    service.updateSubtitleScale(newScale)
                                },
                                subtitleResizeMode = subtitleResizeMode,
                            )
                        }
                    )
            )
            AnimatedVisibility(
                visible = locked && showUnlockPrompt,
                enter = fadeIn(tween(180)) + scaleIn(tween(180), initialScale = 0.85f),
                exit = fadeOut(tween(220)) + scaleOut(tween(220), targetScale = 0.85f),
                modifier = Modifier.align(Alignment.CenterStart).safeDrawingPadding().padding(start = 24.dp),
            ) {
                val unlockSrc = remember { MutableInteractionSource() }
                val haptics = LocalHapticFeedback.current
                Row(
                    modifier = Modifier
                        .iosLiquidPress(unlockSrc, scaleDown = 0.92f, sheenAlpha = 0f)
                        .frostedGlassChrome(
                            enabled = glassEnabled,
                            shape = RoundedCornerShape(50),
                            tint = Color(0xDE0B121D),
                            fallbackColor = Color.Black.copy(alpha = 0.75f),
                            borderWidth = 1.dp,
                            fallbackBorderColor = Color.White.copy(alpha = 0.30f),
                        )
                        .clickable(interactionSource = unlockSrc, indication = null) {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            locked = false
                            showUnlockPrompt = false
                            touch()
                        }
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(Icons.Default.Lock, "Unlock", tint = Cyan, modifier = Modifier.size(20.dp))
                    Text("Tap to Unlock", color = Color.White, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            @Composable
            fun PlayerNoMarkIcon(
                onClick: () -> Unit,
                modifier: Modifier = Modifier,
                size: androidx.compose.ui.unit.Dp = 42.dp,
                content: @Composable BoxScope.() -> Unit,
            ) {
                val src = remember { MutableInteractionSource() }
                Box(
                    modifier = modifier
                        .size(size)
                        .iosLiquidPress(src, scaleDown = 0.90f, sheenAlpha = 0f)
                        .clickable(interactionSource = src, indication = null, onClick = onClick),
                    contentAlignment = Alignment.Center,
                    content = content,
                )
            }
            @Composable
            fun PlayerNoMarkTextButton(
                onClick: () -> Unit,
                modifier: Modifier = Modifier,
                content: @Composable BoxScope.() -> Unit,
            ) {
                val src = remember { MutableInteractionSource() }
                Box(
                    modifier = modifier
                        .iosLiquidPress(src, scaleDown = 0.92f, sheenAlpha = 0f)
                        .clickable(interactionSource = src, indication = null, onClick = onClick)
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    contentAlignment = Alignment.Center,
                    content = content,
                )
            }
            AnimatedVisibility(
                visible = controls && !locked && feedback !is PlayerFeedback.Speed,
                enter = fadeIn(tween(220, easing = FastOutSlowInEasing)),
                exit = fadeOut(tween(240, easing = FastOutSlowInEasing)),
            ) {
                Column(Modifier.fillMaxSize()) {
                    Column(
                        Modifier.fillMaxWidth()
                            .animateEnterExit(
                                enter = slideInVertically(tween(240, easing = FastOutSlowInEasing)) { -it / 4 },
                                exit = slideOutVertically(tween(220, easing = FastOutSlowInEasing)) { -it / 4 },
                            )
                            .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = .78f), Color.Black.copy(alpha = .32f), Color.Transparent)))
                            .windowInsetsPadding(WindowInsets.statusBars.union(WindowInsets.displayCutout).only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top))
                            .padding(top = 2.dp, bottom = 2.dp)
                    ) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 8.dp).padding(top = 2.dp, bottom = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            PlayerNoMarkIcon(onClick = { activity.exitPlayer() }) {
                                Icon(Icons.Default.ArrowBack, "Back", tint = Color.White)
                            }
                            val rawTitle = state.item?.title.orEmpty().ifBlank {
                                state.item?.uri?.substringAfterLast('/')?.substringBefore('?') ?: ""
                            }
                            val displayTitle = if (rawTitle.contains('.')) rawTitle.substringBeforeLast('.') else rawTitle
                            val cleanDisplayTitle = displayTitle.replace(Regex("""^@[A-Za-z0-9_]+[\s\-_]*"""), "").trim().ifBlank { displayTitle }
                            val finalTitle = cleanDisplayTitle.ifBlank { state.item?.artist.orEmpty().ifBlank { "Playing Stream" } }
                            Text(
                                finalTitle,
                                color = Color.White,
                                modifier = Modifier.weight(1f).padding(horizontal = 6.dp),
                                fontSize = 17.5.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            PlayerNoMarkIcon(onClick = { activity.enterPip() }) {
                                Icon(Icons.Default.PictureInPictureAlt, "Picture-in-picture", tint = Color.White)
                            }
                            PlayerNoMarkIcon(
                                onClick = {
                                    service.refreshTracks()
                                    openPlayerMenu("Audio")
                                }
                            ) {
                                Icon(Icons.Default.MusicNote, "Audio tracks", tint = Color.White)
                            }
                            PlayerNoMarkIcon(
                                onClick = {
                                    service.refreshTracks()
                                    openPlayerMenu("Subtitles")
                                }
                            ) {
                                Icon(
                                    Icons.Default.Subtitles,
                                    contentDescription = "Subtitles",
                                    tint = Color.White
                                )
                            }
                            val decoderTag = if (state.decoder == "Software") "SW" else if (state.decoder == "Hardware") "HW" else "HW+"
                            PlayerNoMarkTextButton(
                                onClick = {
                                    openPlayerMenu("Decoder")
                                }
                            ) {
                                Text(
                                    decoderTag,
                                    color = Color.White,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 14.sp
                                )
                            }
                            val isYtStream = state.item?.let {
                                it.folder == "Network Streams" && (
                                    it.uri.contains("googlevideo.com") ||
                                    it.uri.contains("youtube.com") ||
                                    it.uri.contains("yt_") ||
                                    it.sourceVideoId.isNotBlank()
                                )
                            } ?: false
                            val currentVTrack = service.currentVideoTrackId()
                            val vTracks = service.availableVideoTracks()
                            if (isYtStream && vTracks.size > 1) {
                                val currentQuality = vTracks.firstOrNull { it.first == currentVTrack }?.second ?: "Auto"
                                val qualityLabel = when {
                                    currentQuality.contains("1080", ignoreCase = true) -> "1080p"
                                    currentQuality.contains("720", ignoreCase = true) -> "720p"
                                    currentQuality.contains("480", ignoreCase = true) -> "480p"
                                    currentQuality.contains("360", ignoreCase = true) -> "360p"
                                    currentQuality.contains("2160", ignoreCase = true) || currentQuality.contains("4k", ignoreCase = true) -> "4K"
                                    else -> "Quality"
                                }
                                PlayerNoMarkTextButton(
                                    onClick = {
                                        service.refreshTracks()
                                        openPlayerMenu("Quality")
                                    }
                                ) {
                                    Text(
                                        qualityLabel,
                                        color = Accent,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 13.5.sp
                                    )
                                }
                            }
                            PlayerNoMarkIcon(
                                onClick = {
                                    openPlayerMenu("Options")
                                }
                            ) {
                                Icon(Icons.Default.MoreVert, "Player options", tint = Color.White)
                            }
                        }
                        Row(
                            Modifier.padding(start = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            val spdSrc = remember { MutableInteractionSource() }
                            Box(
                                Modifier
                                    .iosLiquidPress(spdSrc, scaleDown = 0.92f, sheenAlpha = 0f)
                                    .frostedGlassChrome(
                                        enabled = glassEnabled,
                                        shape = RoundedCornerShape(16.dp),
                                        tint = Color(0x5A0D1828),
                                        fallbackColor = Color(0x9912161E),
                                    )
                                    .clickable(interactionSource = spdSrc, indication = null) {
                                        openPlayerMenu("Speed")
                                    }
                                    .padding(horizontal = 12.dp, vertical = 6.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    if ((state.rate * 100f).roundToInt() % 10 == 0)
                                        String.format(java.util.Locale.ROOT, "%.1f×", state.rate)
                                    else
                                        String.format(java.util.Locale.ROOT, "%.2f×", state.rate),
                                    color = Color.White,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                            if (sleepMode != "Off") {
                                val slpSrc = remember { MutableInteractionSource() }
                                Box(
                                    Modifier
                                        .iosLiquidPress(slpSrc, scaleDown = 0.92f, sheenAlpha = 0f)
                                        .frostedGlassChrome(
                                            enabled = glassEnabled,
                                            shape = RoundedCornerShape(16.dp),
                                            tint = GlassTheme.CrystalCobalt.copy(alpha = 0.42f),
                                            fallbackColor = Color(0x9912243A),
                                        )
                                        .clickable(interactionSource = slpSrc, indication = null) {
                                            openPlayerMenu("Sleep")
                                        }
                                        .padding(horizontal = 10.dp, vertical = 6.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Icon(Icons.Default.Bedtime, null, tint = Color.White, modifier = Modifier.size(14.dp))
                                        Text(formatSleepCountdown(sleepRemaining, sleepMode), color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                    }
                                }
                            }
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .animateEnterExit(
                                enter = slideInVertically(tween(240, easing = FastOutSlowInEasing)) { it / 4 },
                                exit = slideOutVertically(tween(220, easing = FastOutSlowInEasing)) { it / 4 },
                            )
                            .safeDrawingPadding()
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .frostedGlassChrome(
                                    enabled = glassEnabled,
                                    shape = RoundedCornerShape(22.dp),
                                    tint = Color(0xCC0D1117),
                                    fallbackColor = Color(0xD90D1117),
                                    borderWidth = 1.dp,
                                    fallbackBorderColor = Color.White.copy(alpha = 0.14f),
                                )
                                .padding(top = 6.dp, bottom = 6.dp)
                        ) {
                            PlayerTimeline(
                                service = service,
                                dragPosition = dragPosition,
                                onDrag = { dragPosition = it },
                                onTouch = { touch() },
                            )
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .height(58.dp)
                                    .padding(horizontal = 12.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                // Left Zone (Lock)
                                Row(
                                    modifier = Modifier.align(Alignment.CenterStart),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    PlayerNoMarkIcon(
                                        onClick = {
                                            locked = true
                                            controls = false
                                        },
                                    ) {
                                        Icon(Icons.Default.LockOpen, "Lock controls", tint = Color.White)
                                    }
                                }

                                // Center Zone (Prev | Play/Pause | Next) - Mathematically Locked at Display 50% Midpoint
                                Row(
                                    modifier = Modifier.align(Alignment.Center),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    PlayerNoMarkIcon(
                                        onClick = {
                                            service.previous()
                                            touch()
                                        },
                                        size = 44.dp,
                                    ) {
                                        Icon(
                                            Icons.Default.SkipPrevious,
                                            "Previous",
                                            tint = Color.White,
                                            modifier = Modifier.size(30.dp),
                                        )
                                    }
                                    val playSrc = remember { MutableInteractionSource() }
                                    Box(
                                        modifier = Modifier
                                            .padding(horizontal = 6.dp)
                                            .size(50.dp)
                                            .iosLiquidPress(playSrc, scaleDown = 0.90f, sheenAlpha = 0f)
                                            .background(Color.White.copy(alpha = 0.12f), CircleShape)
                                            .border(
                                                width = 1.5.dp,
                                                color = if (state.playing) Accent.copy(alpha = 0.85f) else Color.White.copy(alpha = 0.35f),
                                                shape = CircleShape,
                                            )
                                            .clickable(interactionSource = playSrc, indication = null) {
                                                service.toggle()
                                                touch()
                                            },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(
                                            if (state.playing) Icons.Default.Pause else Icons.Default.PlayArrow,
                                            if (state.playing) "Pause" else "Play",
                                            tint = Color.White,
                                            modifier = Modifier.size(32.dp),
                                        )
                                    }
                                    PlayerNoMarkIcon(
                                        onClick = {
                                            service.next()
                                            touch()
                                        },
                                        size = 44.dp,
                                    ) {
                                        Icon(Icons.Default.SkipNext, "Next", tint = Color.White, modifier = Modifier.size(30.dp))
                                    }
                                }

                                // Right Zone (CC | AspectRatio | ScreenRotation)
                                Row(
                                    modifier = Modifier.align(Alignment.CenterEnd),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    val hasSubtitles = state.subtitles.any { it.first >= 0 } || state.subtitleTrack >= 0
                                    if (hasSubtitles) {
                                        val ccSrc = remember { MutableInteractionSource() }
                                        val isCcActive = subtitleResizeMode
                                        Box(
                                            modifier = Modifier
                                                .size(34.dp)
                                                .iosLiquidPress(ccSrc, scaleDown = 0.90f, sheenAlpha = 0f)
                                                .background(if (isCcActive) Color(0xFF00A8FF).copy(alpha = 0.25f) else Color.Transparent, RoundedCornerShape(8.dp))
                                                .border(
                                                    1.5.dp,
                                                    if (isCcActive) Color(0xFF00A8FF) else Color.White.copy(alpha = 0.85f),
                                                    RoundedCornerShape(8.dp)
                                                )
                                                .clickable(
                                                    interactionSource = ccSrc,
                                                    indication = null,
                                                ) {
                                                    touch()
                                                    subtitleResizeMode = !subtitleResizeMode
                                                    if (subtitleResizeMode) {
                                                        hint(PlayerFeedback.Message("Subtitle Resize ON • Drag screen up/down"))
                                                    } else {
                                                        hint(PlayerFeedback.Message("Subtitle Resize OFF"))
                                                    }
                                                },
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                "CC",
                                                color = if (isCcActive) Color(0xFF00A8FF) else Color.White,
                                                fontSize = 11.5.sp,
                                                fontWeight = FontWeight.ExtraBold,
                                                letterSpacing = 0.5.sp
                                            )
                                        }
                                    }
                                    PlayerNoMarkIcon(
                                        onClick = {
                                            val nextAspect = aspectOption.next()
                                            zoom = 1f
                                            panX = 0f
                                            panY = 0f
                                            service.setAspectMode(nextAspect)
                                            touch()
                                            hint(PlayerFeedback.AspectRatio(nextAspect.label))
                                        },
                                    ) {
                                        Icon(Icons.Default.AspectRatio, "Aspect ratio", tint = Color.White)
                                    }
                                    PlayerNoMarkIcon(
                                        onClick = { activity.rotateVideo() },
                                    ) {
                                        Icon(Icons.Default.ScreenRotation, "Rotate screen", tint = Color.White)
                                    }
                                }
                            }
                        }
                    }
                }
            }
            PlayerFeedbackHost(feedback)
        }
        if (state.buffering)
            CircularProgressIndicator(Modifier.align(Alignment.Center), color = Accent)
        state.error?.let { error ->
            val needsAllFiles by service.requiresAllFilesPermission.collectAsState()
            val isStorageIssue = needsAllFiles ||
                error.contains("pending", ignoreCase = true) ||
                error.contains("Only owner", ignoreCase = true) ||
                error.contains("All files access", ignoreCase = true)
            Column(
                Modifier.align(Alignment.Center)
                    .padding(24.dp)
                    .frostedGlassChrome(glassEnabled, RoundedCornerShape(18.dp), tint = Color(0x50101826), fallbackColor = Panel)
                    .padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (isStorageIssue) {
                    Icon(Icons.Default.FolderSpecial, null, tint = Cyan, modifier = Modifier.size(38.dp))
                    Spacer(Modifier.height(10.dp))
                    Text("All Files Access Required", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Android requires 'All files access' permission to play in-progress downloads (.pending) and external files from Telegram or Chrome.",
                        color = Color(0xFFD0D7E2),
                        fontSize = 13.sp,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    )
                    Spacer(Modifier.height(14.dp))
                    Button(
                        onClick = { activity.openAllFilesAccessSettings() },
                        colors = ButtonDefaults.buttonColors(containerColor = Cyan),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Default.LockOpen, null, tint = Color.Black, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Grant All Files Access", color = Color.Black, fontWeight = FontWeight.Bold)
                    }
                    Spacer(Modifier.height(4.dp))
                } else {
                    Text(error, color = Color.White, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                    Spacer(Modifier.height(10.dp))
                    TextButton(onClick = { service.decoder("Software") }) {
                        Text("Use SW decoder", color = Accent)
                    }
                }
                TextButton(onClick = { activity.exitPlayer() }) { Text("Back", color = Color.LightGray) }
            }
        }
    }
    if (menu in listOf("Audio", "Subtitles", "Sleep") && !activity.inPip) {
        val sideTitle = when (menu) {
            "Audio" -> "Audio Track"
            "Subtitles" -> "Subtitle"
            "Sleep" -> "Sleep Timer"
            else -> "Audio"
        }
        PlayerSidePanel(sideTitle, { closePlayerMenu() }) {
            var expanded by remember(menu) { mutableStateOf(false) }
            when (menu) {
                "Audio" -> {
                    state.audioTracks.filter { it.first >= 0 }.forEach { (id, name) ->
                        TrackChoice(name, id == state.audioTrack) { service.audioTrack(id, name) }
                    }
                    TrackChoice("Disable", state.audioTrack < 0) { service.audioTrack(-1, "Disable") }
                    Spacer(Modifier.height(6.dp))
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable {
                                val nextDecoder = if (state.decoder == "Software") "Hardware" else "Software"
                                service.decoder(nextDecoder)
                            }
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = state.decoder == "Software",
                            onCheckedChange = {
                                val nextDecoder = if (it) "Software" else "Hardware"
                                service.decoder(nextDecoder)
                            },
                            colors = CheckboxDefaults.colors(
                                checkedColor = Color(0xFF2196F3),
                                uncheckedColor = Color.White.copy(alpha = 0.6f)
                            )
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("Use SW audio decoder", color = Color.White, fontSize = 15.sp)
                    }
                    HorizontalDivider(Modifier.padding(vertical = 8.dp), color = Muted.copy(alpha = .3f))
                    DelayControls("Synchronization", state.audioDelay) { service.audioDelay(it) }
                }
                "Subtitles" -> {
                    val context = LocalContext.current
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        TextButton(
                            colors = ButtonDefaults.textButtonColors(contentColor = Color.White),
                            onClick = { activity.subtitleFile.launch(arrayOf("*/*")); closePlayerMenu() }
                        ) {
                            Icon(Icons.Default.FolderOpen, null)
                            Spacer(Modifier.width(10.dp))
                            Text("Open (.srt / .zip)")
                        }
                    }
                    val validSubs = state.subtitles.filter { it.first >= 0 }
                    val favLangs = remember(menu) { Store.favoriteSubtitleLanguages(context) }
                    val sortedSubs = remember(validSubs, favLangs) {
                        validSubs.withIndex().sortedWith(
                            compareBy<IndexedValue<Pair<Int, String>>> { iv ->
                                val idx = favLangs.indexOfFirst { code ->
                                    SubtitleTranslator.matchesLanguage(iv.value.second, code)
                                }
                                if (idx >= 0) idx else favLangs.size
                            }.thenBy { iv -> iv.index }
                        ).map { it.value }
                    }
                    if (sortedSubs.isNotEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .frostedGlassChrome(
                                    enabled = glassEnabled,
                                    shape = RoundedCornerShape(12.dp),
                                    tint = Color(0x400A121D),
                                    fallbackColor = Color.White.copy(alpha = 0.04f),
                                )
                                .padding(vertical = 4.dp, horizontal = 4.dp)
                        ) {
                            Column {
                                sortedSubs.forEach { (id, name) ->
                                    val isSelected = id in state.selectedSubtitleTracks
                                    TrackChoice(name, isSelected, subtitle = true) {
                                        service.toggleSubtitleTrack(id, name)
                                    }
                                }
                            }
                        }
                    } else {
                        Text("No subtitle tracks", color = Muted, modifier = Modifier.padding(vertical = 6.dp))
                    }
                    Spacer(Modifier.height(6.dp))
                    TextButton(
                        colors = ButtonDefaults.textButtonColors(contentColor = Cyan),
                        onClick = { openPlayerMenu("OnlineSubtitles") }
                    ) {
                        Icon(Icons.Default.CloudDownload, null)
                        Spacer(Modifier.width(10.dp))
                        Text("Online Subtitles")
                    }
                    val trSrc = remember { MutableInteractionSource() }
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp, vertical = 4.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .frostedGlassChrome(
                                enabled = glassEnabled,
                                shape = RoundedCornerShape(12.dp),
                                tint = Color(0x5212243A),
                                fallbackColor = Color(0xFF1A222E),
                            )
                            .iosLiquidPress(trSrc, scaleDown = 0.96f)
                            .clickable(interactionSource = trSrc, indication = ripple()) {
                                openPlayerMenu("TranslateSubtitles")
                            }
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(Icons.Default.Translate, null, tint = Cyan, modifier = Modifier.size(18.dp))
                        Column(Modifier.weight(1f)) {
                            Text("Translate Subtitles", color = Color.White, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                        }
                        Icon(Icons.Default.ChevronRight, null, tint = Cyan, modifier = Modifier.size(18.dp))
                    }
                    TextButton(
                        colors = ButtonDefaults.textButtonColors(contentColor = Color(0xFF64B5F6)),
                        onClick = { openPlayerMenu("AutoSub") }
                    ) {
                        Icon(Icons.Default.AutoAwesome, null)
                        Spacer(Modifier.width(10.dp))
                        Text("Transcribe")
                    }
                    TextButton(
                        colors = ButtonDefaults.textButtonColors(contentColor = Color.White),
                        onClick = { expanded = !expanded }
                    ) {
                        Icon(Icons.Default.Settings, null)
                        Spacer(Modifier.width(10.dp))
                        Text("Settings ${if (expanded) "▴" else "▾"}")
                    }
                    if (expanded) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text("Subtitle Size", color = Color.White, fontSize = 14.sp)
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                IconButton(
                                    modifier = Modifier.size(32.dp),
                                    onClick = {
                                        val currentScale = SubtitleStyle.load(activity).scale
                                        val newScale = (currentScale - 10).coerceAtLeast(50)
                                        service.updateSubtitleScale(newScale)
                                        subtitleStyle = subtitleStyle.copy(scale = newScale)
                                    }
                                ) {
                                    Text("－", color = Cyan, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                                }
                                Text("${subtitleStyle.scale}%", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                IconButton(
                                    modifier = Modifier.size(32.dp),
                                    onClick = {
                                        val currentScale = SubtitleStyle.load(activity).scale
                                        val newScale = (currentScale + 10).coerceAtMost(250)
                                        service.updateSubtitleScale(newScale)
                                        subtitleStyle = subtitleStyle.copy(scale = newScale)
                                    }
                                ) {
                                    Text("＋", color = Cyan, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                        DelayControls("Delay", state.subtitleDelay) { service.subtitleDelay(it) }
                        TextButton(
                            onClick = {
                                val syncedMs = service.syncSubtitleToHeardLineNow()
                                if (syncedMs != null) {
                                    activity.toast(String.format(java.util.Locale.ROOT, "Synced %+.1fs", syncedMs / 1000.0))
                                } else {
                                    activity.toast("Load text subtitles first")
                                }
                            },
                            colors = ButtonDefaults.textButtonColors(contentColor = Cyan),
                        ) {
                            Icon(Icons.Default.Sync, null, modifier = Modifier.size(17.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Instant Sync (Heard Line Now)")
                        }
                        TextButton(onClick = { openPlayerMenu("Subtitle appearance") }) { Text("Appearance") }
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable {
                                    val updated = subtitleStyle.copy(secondaryTop = !subtitleStyle.secondaryTop)
                                    subtitleStyle = updated
                                    service.subtitleStyle(updated)
                                }
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(
                                checked = subtitleStyle.secondaryTop,
                                onCheckedChange = { checked ->
                                    val updated = subtitleStyle.copy(secondaryTop = checked)
                                    subtitleStyle = updated
                                    service.subtitleStyle(updated)
                                },
                                colors = CheckboxDefaults.colors(
                                    checkedColor = Color(0xFF2196F3),
                                    uncheckedColor = Color.White.copy(alpha = 0.6f),
                                ),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("Top dock (2nd sub)", color = Color.White, fontSize = 14.sp)
                        }
                    }
                }
                "Sleep" -> SleepTimerPanelContent(service = service, onDismiss = { closePlayerMenu() })
            }
        }
    } else if (menu == "Subtitle appearance" && !activity.inPip) {
        SubtitleTextDialog(subtitleStyle, cancel = { closePlayerMenu() }, apply = { value ->
            service.subtitleStyle(value)
            subtitleStyle = value
            closePlayerMenu()
        })
    } else if (menu == "AutoSub" && !activity.inPip) {
        AutoSubDialog(
            service = service,
            activity = activity,
            onOpenTranslator = { openPlayerMenu("TranslateSubtitles") },
            onDismiss = { closePlayerMenu() }
        )
    } else if (menu == "TranslateSubtitles" && !activity.inPip) {
        TranslateSubtitlesDialog(
            service = service,
            activity = activity,
            onDismiss = { closePlayerMenu() }
        )
    } else if (menu == "OnlineSubtitles" && !activity.inPip) {
        OnlineSubtitlesDialog(
            service = service,
            activity = activity,
            onDismiss = { closePlayerMenu() }
        )
    } else if (menu == "Decoder" && !activity.inPip) {
        SelectDecoderDialog(
            current = state.decoder,
            onSelect = { mode ->
                service.decoder(mode)
                closePlayerMenu()
            },
            onDismiss = { closePlayerMenu() }
        )
    } else if (menu == "Speed" && !activity.inPip) {
        PlayerSpeedBar(
            rate = state.rate,
            onRateChange = { service.rate(it) },
            onDismiss = { closePlayerMenu() },
        )
    } else if (menu == "Information" && !activity.inPip) {
        PlayerSidePanel("Information", { closePlayerMenu() }) {
            val info = remember(state.item?.uri, state.duration, state.audioTracks.size, state.subtitles.size) {
                service.currentMediaDetailedInfo()
            }
            if (info != null) {
                MediaInformationContent(info = info, inPlayer = true)
            } else {
                Text("Media information unavailable", color = Muted, fontSize = 13.sp)
            }
        }
    } else if (menu == "Quality" && !activity.inPip) {
        PlayerSidePanel("Video Quality", { closePlayerMenu() }) {
            val currentVTrack = service.currentVideoTrackId()
            val vTracks = service.availableVideoTracks()
            TrackChoice("Auto (Adaptive)", currentVTrack == -1 || vTracks.isEmpty()) {
                service.setVideoTrack(-1)
                closePlayerMenu()
            }
            vTracks.forEach { (id, label) ->
                val displayLabel = when {
                    label.contains("x", ignoreCase = true) || label.contains("p", ignoreCase = true) -> label
                    else -> "Quality ($label)"
                }
                TrackChoice(displayLabel, id == currentVTrack) {
                    service.setVideoTrack(id)
                    closePlayerMenu()
                }
            }
        }
    } else if (menu == "Options" && !activity.inPip) {
        PlayerMenuDialog(
            onDismissRequest = {
                closePlayerMenu()
            },
            title = { Text(menu ?: "Options", fontSize = 18.sp, fontWeight = FontWeight.SemiBold) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    when (menu) {
                        "Options" -> {
                            val isYtStream = state.item?.let {
                                it.folder == "Network Streams" && (
                                    it.uri.contains("googlevideo.com") ||
                                    it.uri.contains("youtube.com") ||
                                    it.uri.contains("yt_") ||
                                    it.sourceVideoId.isNotBlank()
                                )
                            } ?: false
                            val vTracks = service.availableVideoTracks()
                            if (isYtStream && vTracks.size > 1) {
                                LiquidGlassPopupMenuItem(
                                    text = { Text("Quality") },
                                    leadingIcon = { Icon(Icons.Default.HighQuality, null, tint = Cyan, modifier = Modifier.size(18.dp)) },
                                    onClick = { openPlayerMenu("Quality") },
                                )
                            }
                            LiquidGlassPopupMenuItem(
                                text = { Text("Information") },
                                leadingIcon = { Icon(Icons.Default.Info, null, tint = Cyan, modifier = Modifier.size(18.dp)) },
                                onClick = { openPlayerMenu("Information") },
                            )
                            LiquidGlassPopupMenuItem(
                                text = { Text("Online Subtitles") },
                                leadingIcon = { Icon(Icons.Default.CloudDownload, null, tint = Cyan, modifier = Modifier.size(18.dp)) },
                                onClick = { openPlayerMenu("OnlineSubtitles") },
                            )
                            LiquidGlassPopupMenuItem(
                                text = { Text("Load external subtitle") },
                                leadingIcon = { Icon(Icons.Default.FolderOpen, null, tint = Color.White, modifier = Modifier.size(18.dp)) },
                                onClick = { closePlayerMenu(); activity.subtitleFile.launch(arrayOf("*/*")) },
                            )
                            LiquidGlassPopupMenuItem(
                                text = { Text("Translate Subtitles (Full-Length)") },
                                leadingIcon = { Icon(Icons.Default.Translate, null, tint = Cyan, modifier = Modifier.size(18.dp)) },
                                onClick = { openPlayerMenu("TranslateSubtitles") },
                            )
                            LiquidGlassPopupMenuItem(
                                text = {
                                    Text(
                                        if (sleepMode == "Off") "Sleep Timer"
                                        else "Sleep Timer (${formatSleepCountdown(sleepRemaining, sleepMode)})"
                                    )
                                },
                                leadingIcon = { Icon(Icons.Default.Bedtime, null, tint = Color.White, modifier = Modifier.size(18.dp)) },
                                onClick = { openPlayerMenu("Sleep") },
                            )
                            LiquidGlassPopupMenuItem(
                                text = { Text("Sync Subtitles (Heard Line)") },
                                leadingIcon = { Icon(Icons.Default.Sync, null, tint = Cyan, modifier = Modifier.size(18.dp)) },
                                onClick = {
                                    val syncedMs = service.syncSubtitleToHeardLineNow()
                                    closePlayerMenu()
                                    if (syncedMs != null) {
                                        activity.toast(String.format(java.util.Locale.ROOT, "Synced %+.1fs", syncedMs / 1000.0))
                                    } else {
                                        activity.toast("Load text subtitles first")
                                    }
                                },
                            )
                            LiquidGlassPopupMenuItem(
                                text = {
                                    Text(
                                        if (Store.prefs(activity).getBoolean("diagnostics", false)) "Disable diagnostics"
                                        else "Enable diagnostics"
                                    )
                                },
                                onClick = {
                                    closePlayerMenu()
                                    service.diagnosticsEnabled(!Store.prefs(activity).getBoolean("diagnostics", false))
                                },
                            )
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { closePlayerMenu() }) { Text("Close", color = Accent) } },
        )
    }

    if (showQualityMenu && !activity.inPip) {
        AlertDialog(
            onDismissRequest = { showQualityMenu = false },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showQualityMenu = false }) {
                    Text("Close", color = Cyan)
                }
            },
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(painterResource(R.drawable.ic_hd_flaticon), "HD", tint = Accent, modifier = Modifier.size(24.dp))
                    Spacer(Modifier.width(10.dp))
                    Text("Stream Quality", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("Auto (Adaptive)", "1080p Full HD", "720p HD", "480p SD", "360p Data Saver").forEach { q ->
                        val isSel = selectedStreamQuality == q
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (isSel) Accent.copy(alpha = 0.25f) else Color.White.copy(alpha = 0.06f))
                                .clickable {
                                    selectedStreamQuality = q
                                    showQualityMenu = false
                                    touch()
                                    hint(PlayerFeedback.Message("Quality: $q"))
                                    val vTracks = service.availableVideoTracks()
                                    val qClean = when {
                                        q.contains("1080") -> "1080"
                                        q.contains("720") -> "720"
                                        q.contains("480") -> "480"
                                        q.contains("360") -> "360"
                                        else -> ""
                                    }
                                    if (qClean.isNotEmpty()) {
                                        val match = vTracks.firstOrNull { it.second.contains(qClean, ignoreCase = true) }
                                        if (match != null) {
                                            service.setVideoTrack(match.first)
                                        }
                                    } else if (q.contains("Auto", ignoreCase = true)) {
                                        service.setVideoTrack(-1)
                                    }
                                }
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(q, color = if (isSel) Accent else Color.White, fontSize = 14.sp, fontWeight = if (isSel) FontWeight.Bold else FontWeight.Normal)
                            if (isSel) {
                                Icon(Icons.Default.Check, null, tint = Accent, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            },
            containerColor = Color(0xFF141923),
            shape = RoundedCornerShape(20.dp)
        )
    }
        }
    }
}

@Composable
fun DelayControls(label: String, value: Long, onChange: (Long) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, color = Color.White, fontSize = 15.sp)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .background(Color.White.copy(alpha = 0.12f), CircleShape)
                    .clickable { onChange((value - 100).coerceAtLeast(-10000)) },
                contentAlignment = Alignment.Center
            ) {
                Text("−", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            }
            Box(
                modifier = Modifier
                    .widthIn(min = 64.dp)
                    .height(34.dp)
                    .background(Color.White.copy(alpha = 0.08f), RoundedCornerShape(6.dp))
                    .clickable { onChange(0) }
                    .padding(horizontal = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                val secStr = String.format(java.util.Locale.ROOT, "%.2fs", value / 1000.0)
                Text(secStr, color = Color.White, fontSize = 13.5.sp, fontWeight = FontWeight.Medium)
            }
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .background(Color.White.copy(alpha = 0.12f), CircleShape)
                    .clickable { onChange((value + 100).coerceAtMost(10000)) },
                contentAlignment = Alignment.Center
            ) {
                Text("+", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
fun PlayerTimeline(
    service: PlaybackService,
    dragPosition: Long?,
    onDrag: (Long?) -> Unit,
    onTouch: () -> Unit,
) {
    val state by service.timeline.collectAsState()
    val glassEnabled by rememberGlassEnabled()
    // Own the commit value: a tap can finish before the caller recomposes.
    var sliderTarget by remember(service) { mutableStateOf<Long?>(null) }
    val moves = remember { intArrayOf(0) } // value changes in the current gesture
    val touchSlop = LocalViewConfiguration.current.touchSlop
    var dragDistancePx by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(state.seekable) { if (!state.seekable) { sliderTarget = null; onDrag(null) } }
    val seekPos = sliderTarget ?: dragPosition
    var previewBitmap by remember { mutableStateOf<android.graphics.Bitmap?>(null) }
    LaunchedEffect(seekPos) {
        if (seekPos != null) {
            delay(50)
            val bmp = withContext(Dispatchers.IO) { service.seekThumbnail(seekPos) }
            previewBitmap = bmp
        } else {
            previewBitmap = null
        }
    }
    Column(
        Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        AnimatedVisibility(
            visible = seekPos != null && previewBitmap != null,
            enter = fadeIn(tween(100)),
            exit = fadeOut(tween(150)),
        ) {
            previewBitmap?.let { bitmap ->
                Card(
                    modifier = Modifier.padding(bottom = 6.dp),
                    shape = RoundedCornerShape(8.dp),
                    colors = CardDefaults.cardColors(containerColor = Color.Black.copy(alpha = .85f)),
                    border = BorderStroke(1.dp, Color(0x6600A8FF)),
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(4.dp),
                    ) {
                        Image(
                            bitmap = bitmap.asImageBitmap(),
                            contentDescription = "Seek preview",
                            modifier = Modifier
                                .size(width = 128.dp, height = 72.dp)
                                .clip(RoundedCornerShape(6.dp)),
                            contentScale = ContentScale.Crop,
                        )
                        Text(
                            durationText(seekPos ?: 0),
                            fontSize = 11.sp,
                            color = Accent,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                }
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp).onGloballyPositioned { service.subtitleControlsTop(it.positionInWindow().y) },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val isScrubbing = sliderTarget != null || dragPosition != null
            val thumbSize by animateDpAsState(
                targetValue = if (isScrubbing) 24.dp else 18.dp,
                animationSpec = MotionSpec.DpSpring,
                label = "timelineThumbSize",
            )
            Text(durationText(sliderTarget ?: dragPosition ?: state.position), color = Color.White, fontSize = 14.sp)
            Slider(
                thumb = {
                    Box(
                        Modifier
                            .size(thumbSize)
                            .background(
                                if (isScrubbing && state.seekable) Accent.copy(alpha = 0.28f) else Color.Transparent,
                                CircleShape,
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            Modifier
                                .size(if (isScrubbing) 18.dp else thumbSize)
                                .background(
                                    if (state.seekable) Accent else Muted,
                                    CircleShape,
                                )
                        )
                    }
                },
                track = { slider ->
                    Canvas(Modifier.fillMaxWidth().height(6.dp)) {
                        val y = size.height / 2
                        drawLine(
                            Color.Gray,
                            Offset(0f, y),
                            Offset(size.width, y),
                            strokeWidth = 3.dp.toPx(),
                        )
                        val span = (slider.valueRange.endInclusive - slider.valueRange.start).coerceAtLeast(1f)
                        val fraction = ((slider.value - slider.valueRange.start) / span).coerceIn(0f, 1f)
                        drawLine(
                            Accent,
                            Offset(0f, y),
                            Offset(size.width * fraction, y),
                            strokeWidth = 3.dp.toPx(),
                        )
                    }
                },
                value =
                    (sliderTarget ?: dragPosition ?: state.position)
                        .toFloat()
                        .coerceIn(0f, state.duration.coerceAtLeast(1).toFloat()),
                onValueChange = {
                    moves[0]++
                    sliderTarget = it.toLong()
                    onDrag(it.toLong())
                    onTouch()
                },
                onValueChangeFinished = {
                    val isTap = dragDistancePx <= touchSlop * 1.25f || moves[0] <= 1
                    moves[0] = 0
                    dragDistancePx = 0f
                    // A tap lands exactly where touched; dragging keeps the quick keyframe seek.
                    sliderTarget?.let { if (isTap) service.seek(it, false) else service.seek(it) }
                    sliderTarget = null
                    onDrag(null)
                },
                valueRange = 0f..state.duration.coerceAtLeast(1).toFloat(),
                enabled = state.seekable,
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 12.dp)
                    .pointerInput(state.seekable, touchSlop) {
                        if (!state.seekable) return@pointerInput
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                            dragDistancePx = 0f
                            var prev = down.position
                            while (true) {
                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                val ch = event.changes.firstOrNull { it.id == down.id } ?: event.changes.firstOrNull() ?: break
                                if (!ch.pressed) break
                                dragDistancePx += (ch.position - prev).getDistance()
                                prev = ch.position
                            }
                        }
                    }
                    .semantics { contentDescription = "Playback timeline" },
                colors =
                    SliderDefaults.colors(
                        thumbColor = Accent,
                        activeTrackColor = Accent,
                        inactiveTrackColor = Color.Gray,
                    ),
            )
            Text(durationText(state.duration), color = Color.White, fontSize = 14.sp)
        }
    }

}

@Composable
fun NativeSubtitleOverlay(
    service: PlaybackService,
    controlsVisible: Boolean,
    isInPip: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val subtitleText by service.activeSubtitleText.collectAsState()
    val dualLines by service.dualSubtitleLines.collectAsState()
    val playerState by service.state.collectAsState()
    val controlsTopPx by service.subtitleControlsTopPx.collectAsState()
    val revision by service.subtitleStyleRevision.collectAsState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val style = remember(service, revision) { SubtitleStyle.load(context) }
    var totalDragX by remember { mutableFloatStateOf(0f) }
    var totalDragY by remember { mutableFloatStateOf(0f) }
    var hudText by remember { mutableStateOf<String?>(null) }
    var hudJob by remember { mutableStateOf<Job?>(null) }
    val hasActiveSub = !subtitleText.isNullOrBlank() || !dualLines.primary.isNullOrBlank() || !dualLines.secondary.isNullOrBlank()

    Box(
        modifier = modifier
    ) {
        AndroidView(
            factory = { ctx ->
                StrokeView(ctx).apply {
                    applyStyle(
                        style = style,
                        isControlsVisible = controlsVisible,
                        dockTop = style.secondaryTop,
                        liftAbovePrimarySpu = playerState.hasPrimaryHwSubtitle,
                        controlsBottomReservedPx = controlsTopPx,
                        compactInPip = isInPip,
                    )
                    val effectivePrimary = dualLines.primary ?: subtitleText
                    setDualSubtitleText(effectivePrimary, dualLines.secondary)
                }
            },
            update = { view ->
                view.applyStyle(
                    style = style,
                    isControlsVisible = controlsVisible,
                    dockTop = style.secondaryTop,
                    liftAbovePrimarySpu = playerState.hasPrimaryHwSubtitle,
                    controlsBottomReservedPx = controlsTopPx,
                    compactInPip = isInPip,
                )
                val effectivePrimary = dualLines.primary ?: subtitleText
                view.setDualSubtitleText(effectivePrimary, dualLines.secondary)
            },
            modifier = Modifier.fillMaxSize(),
        )

        hudText?.let { text ->
            Box(
                Modifier
                    .align(Alignment.Center)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color.Black.copy(alpha = 0.78f))
                    .border(1.dp, Accent.copy(alpha = 0.6f), RoundedCornerShape(16.dp))
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                Text(text, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
fun OnlineSubtitlesDialog(
    service: PlaybackService,
    activity: MainActivity,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val glassEnabled by rememberGlassEnabled()
    val playerState by service.state.collectAsState()
    val currentItem = playerState.item
    val isStream = currentItem?.uri?.let { PlaybackRules.isStreamUrl(it) } == true
    val initialHints = remember(currentItem?.uri) {
        OnlineSubtitlesClient.parseMediaHints(currentItem?.title ?: "")
    }
    var query by remember(currentItem?.uri) {
        val parts = listOfNotNull(
            initialHints.title.takeIf { it.isNotBlank() },
            initialHints.season?.let { s ->
                initialHints.episode?.let { e -> String.format(java.util.Locale.ROOT, "S%02dE%02d", s, e) }
            } ?: initialHints.episode?.let { e -> String.format(java.util.Locale.ROOT, "E%02d", e) },
            initialHints.year?.takeIf { initialHints.season == null }?.toString(),
        )
        mutableStateOf(parts.joinToString(" ").ifBlank { OpenSubtitlesClient.cleanMediaQuery(currentItem?.title ?: "") })
    }
    val initialLangFilter = remember(currentItem?.uri) {
        val favCode = Store.favoriteSubtitleLanguages(context).firstOrNull()
            ?: SubtitleTranslator.defaultOwnLanguage().code
        OpenSubtitlesClient.filterForLanguage(favCode)
    }
    var selectedLang by remember(currentItem?.uri) { mutableStateOf(initialLangFilter) }
    var showLangPicker by remember { mutableStateOf(false) }
    var favEpoch by remember { mutableIntStateOf(0) }
    var selectedProvider by remember { mutableStateOf<OnlineSubtitlesClient.OnlineProvider?>(null) }
    var movieHash by remember(currentItem?.uri) { mutableStateOf<String?>(null) }
    var summary by remember { mutableStateOf<OnlineSubtitlesClient.SearchSummary?>(null) }
    var searching by remember { mutableStateOf(false) }
    var downloadingId by remember { mutableStateOf<String?>(null) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var pendingExternalUrl by remember { mutableStateOf<String?>(null) }
    val hasAnySubKey = remember {
        OpenSubtitlesClient.activeApiKey(context).isNotBlank() ||
            OnlineSubtitlesClient.activeSubDlKey(context).isNotBlank() ||
            OnlineSubtitlesClient.activeSubSourceKey(context).isNotBlank() ||
            OnlineSubtitlesClient.activeTmdbKey(context).isNotBlank() ||
            OnlineSubtitlesClient.activeWyzieKey(context).isNotBlank()
    }
    val scope = rememberCoroutineScope()

    fun runSearch(
        customHash: String? = movieHash,
        lang: OpenSubtitlesClient.LanguageFilter = selectedLang,
    ) {
        if (searching) return
        if (query.isBlank() && customHash.isNullOrBlank()) {
            errorMsg = "Enter title"
            return
        }
        searching = true
        errorMsg = null
        scope.launch {
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    OnlineSubtitlesClient.searchAll(
                        context = context,
                        rawTitleOrQuery = query,
                        languageCode2 = lang.code2,
                        movieHash = customHash,
                    )
                }
            }
            searching = false
            res.fold(
                { result ->
                    summary = result
                    if (result.candidates.isEmpty() && result.providerErrors.isNotEmpty()) {
                        errorMsg = result.providerErrors.entries.joinToString(" · ") { "${it.key.badge}: ${it.value}" }
                    }
                },
                { err ->
                    errorMsg = err.message ?: "Search failed"
                },
            )
        }
    }

    LaunchedEffect(currentItem?.uri) {
        if (currentItem != null) {
            val hash = if (!isStream) {
                withContext(Dispatchers.IO) {
                    service.currentLocalMediaFile()?.let { OpenSubtitlesClient.computeMovieHash(it) }
                        ?: OpenSubtitlesClient.computeMovieHash(context, Uri.parse(currentItem.uri))
                }
            } else null
            movieHash = hash
            if (hasAnySubKey && summary == null) {
                runSearch(hash, selectedLang)
            }
        }
    }

    val allCandidates = summary?.candidates.orEmpty()
    val visibleCandidates = remember(allCandidates, selectedProvider) {
        if (selectedProvider == null) allCandidates
        else allCandidates.filter { it.provider == selectedProvider }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        ImmersivePlayerDialog()
        BoxWithConstraints(
            Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 8.dp),
            contentAlignment = Alignment.Center,
        ) {
            val dialogWidth = if (maxWidth > 650.dp) (maxWidth * 0.94f).coerceAtMost(880.dp) else (maxWidth - 20.dp)
            val dialogHeight = (maxHeight * 0.90f).coerceAtLeast(300.dp)
            Column(
                Modifier
                    .width(dialogWidth)
                    .height(dialogHeight)
                    .frostedGlassChrome(
                        enabled = glassEnabled,
                        shape = RoundedCornerShape(if (glassEnabled) 22.dp else 12.dp),
                        tint = Color(0xCC0B121D),
                        fallbackColor = Color(0xFF1B1F26),
                    )
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(Icons.Default.CloudDownload, null, tint = Cyan)
                    Text(
                        "Online Subtitles",
                        color = Color.White,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                // Fixed Search Bar
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        label = { Text("Title / SxxExx", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        placeholder = { Text("Movie or Series S01E01") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                        trailingIcon = {
                            if (query.isNotEmpty()) {
                                IconButton(onClick = { query = "" }) {
                                    Icon(Icons.Default.Close, "Clear query")
                                }
                            }
                        },
                    )
                    val searchSrc = remember { MutableInteractionSource() }
                    Button(
                        onClick = { runSearch() },
                        enabled = !searching,
                        interactionSource = searchSrc,
                        modifier = Modifier
                            .padding(top = 6.dp)
                            .heightIn(min = 48.dp)
                            .iosLiquidPress(searchSrc, enabled = !searching, scaleDown = 0.93f),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = Color.White),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                    ) {
                        Text("Search", color = Color.White, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
                    }
                }

                // Compact Single-Row Filter Strip (Language + Providers)
                Row(
                    Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    FilterChip(
                        selected = false,
                        onClick = { showLangPicker = true },
                        label = { Text("🌐 ${selectedLang.label} ▾", fontSize = 11.5.sp, color = Cyan) },
                    )
                    FilterChip(
                        selected = selectedProvider == null,
                        onClick = { selectedProvider = null },
                        label = { Text("All (${allCandidates.size})", fontSize = 11.5.sp) },
                    )
                    OnlineSubtitlesClient.OnlineProvider.entries.forEach { prov ->
                        val count = allCandidates.count { it.provider == prov }
                        FilterChip(
                            selected = selectedProvider == prov,
                            onClick = { selectedProvider = if (selectedProvider == prov) null else prov },
                            label = { Text("${prov.badge} ($count)", fontSize = 11.5.sp) },
                        )
                    }
                }

                // 120fps Fluid Virtualized Subtitle Candidate List
                LazyColumn(
                    Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    errorMsg?.let { err ->
                        item(key = "err_notice") {
                            Text(err, color = Color(0xFFFF8A80), fontSize = 12.sp)
                        }
                    }

                    if (searching) {
                        item(key = "searching_indicator") {
                            Row(
                                Modifier.fillMaxWidth().padding(vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = Accent)
                                Text("Searching subtitle providers...", color = Color.White, fontSize = 13.sp)
                            }
                        }
                    }

                    if (!searching && visibleCandidates.isEmpty()) {
                        item(key = "empty_box") {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(Color.White.copy(alpha = 0.05f))
                                    .border(0.8.dp, Cyan.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
                                    .padding(12.dp),
                            ) {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Icon(Icons.Default.OpenInBrowser, null, tint = Cyan, modifier = Modifier.size(20.dp))
                                        Text("Open External Subtitles", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp)
                                    }
                                    Text("Online search returned no files or requires API keys. Open pre-filled web search or community repositories directly.", color = Muted, fontSize = 11.5.sp)
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Button(
                                            onClick = {
                                                pendingExternalUrl = OpenSubtitlesClient.browserSearchUrl(query, selectedLang.code3)
                                            },
                                            colors = ButtonDefaults.buttonColors(containerColor = Cyan.copy(alpha = 0.22f), contentColor = Cyan),
                                            shape = RoundedCornerShape(8.dp),
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                            modifier = Modifier.weight(1f),
                                        ) {
                                            Text("OpenSubtitles Web", fontSize = 11.5.sp, fontWeight = FontWeight.Medium)
                                        }
                                        Button(
                                            onClick = {
                                                val q = java.net.URLEncoder.encode("$query subtitles", "UTF-8")
                                                pendingExternalUrl = "https://github.com/search?q=$q&type=repositories"
                                            },
                                            colors = ButtonDefaults.buttonColors(containerColor = Color.White.copy(alpha = 0.12f), contentColor = Color.White),
                                            shape = RoundedCornerShape(8.dp),
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                            modifier = Modifier.weight(1f),
                                        ) {
                                            Text("GitHub Search", fontSize = 11.5.sp, fontWeight = FontWeight.Medium)
                                        }
                                    }
                                }
                            }
                        }
                    }

                    items(visibleCandidates, key = { it.id }) { cand ->
                        val itemSrc = remember(cand.id) { MutableInteractionSource() }
                        val isBusy = downloadingId == cand.id
                        fun triggerDownload() {
                            if (downloadingId != null) return
                            downloadingId = cand.id
                            errorMsg = null
                            scope.launch {
                                val res = withContext(Dispatchers.IO) {
                                    runCatching {
                                        OnlineSubtitlesClient.downloadCandidate(
                                            context = context,
                                            candidate = cand,
                                            videoTitle = currentItem?.title ?: query,
                                            videoFile = service.currentLocalMediaFile(),
                                        )
                                    }
                                }
                                downloadingId = null
                                res.fold(
                                    { dl ->
                                        val itemUri = currentItem?.uri
                                        var loaded = false
                                        dl.allExtracted.take(5).forEachIndexed { idx, file ->
                                            if (service.addSubtitle(file.absolutePath, selectExtra = idx == 0)) {
                                                loaded = true
                                                if (itemUri != null) {
                                                    service.rememberImportedSubtitle(itemUri, file.absolutePath)
                                                }
                                            }
                                        }
                                        if (loaded) {
                                            activity.toast("Loaded ${dl.file.name}")
                                            onDismiss()
                                        } else {
                                            errorMsg = "Could not load ${dl.file.name}"
                                        }
                                    },
                                    { err ->
                                        errorMsg = err.message ?: "Download failed"
                                    },
                                )
                            }
                        }
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color.White.copy(alpha = 0.06f))
                                .border(
                                    0.7.dp,
                                    Color.White.copy(alpha = if (cand.isBestMatch || cand.hashMatch) 0.55f else 0.14f),
                                    RoundedCornerShape(10.dp),
                                )
                                .iosLiquidPress(itemSrc, enabled = downloadingId == null, scaleDown = 0.98f)
                                .clickable(
                                    interactionSource = itemSrc,
                                    indication = ripple(),
                                    enabled = downloadingId == null,
                                ) {
                                    triggerDownload()
                                }
                                .padding(horizontal = 12.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    cand.release,
                                    color = Color.White,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 3,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                                    if (cand.isBestMatch) Badge("Best match", color = Color(0xFF00897B))
                                    else if (cand.hashMatch) Badge("Exact Match", color = Color(0xFF00796B))
                                    Badge(cand.provider.badge, color = Color(0xFF283546))
                                    if (cand.language.isNotBlank()) Badge(cand.language, color = Color(0xFF1976D2))
                                    if (cand.hearingImpaired) Badge("HI")
                                    if (cand.rating > 0.0) {
                                        Text("★ ${String.format(java.util.Locale.US, "%.1f", cand.rating)}", color = Color(0xFFFFD54F), fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                    }
                                    if (cand.downloadCount > 0) {
                                        Text(OnlineSubtitlesClient.formatDownloadCount(cand.downloadCount), color = Muted, fontSize = 11.sp)
                                    }
                                }
                            }
                            Button(
                                onClick = { triggerDownload() },
                                enabled = downloadingId == null,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (cand.isBestMatch || cand.hashMatch) Cyan else Cyan.copy(alpha = 0.22f),
                                    contentColor = if (cand.isBestMatch || cand.hashMatch) Color.Black else Cyan,
                                ),
                                shape = RoundedCornerShape(8.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            ) {
                                if (isBusy) {
                                    CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = if (cand.isBestMatch || cand.hashMatch) Color.Black else Cyan)
                                } else {
                                    Icon(Icons.Default.Download, null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Download", fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                    }
                }

                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(
                        onClick = {
                            pendingExternalUrl = OpenSubtitlesClient.browserSearchUrl(query, selectedLang.code3)
                        },
                        contentPadding = PaddingValues(horizontal = 8.dp),
                    ) {
                        Icon(Icons.Default.OpenInBrowser, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Browser Search", color = Cyan, fontSize = 12.5.sp, maxLines = 1, softWrap = false)
                    }
                    TextButton(onClick = onDismiss) {
                        Text("Close", color = Color.LightGray, maxLines = 1, softWrap = false)
                    }
                }
            }
        }
    }
    pendingExternalUrl?.let { targetUrl ->
        AlertDialog(
            onDismissRequest = { pendingExternalUrl = null },
            title = {
                Text(
                    "Open External Link?",
                    color = Color.White,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 17.sp,
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "You will be redirected to an external website in your browser:",
                        color = Color.White.copy(alpha = 0.85f),
                        fontSize = 13.sp,
                    )
                    Text(
                        targetUrl,
                        color = Cyan,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color.White.copy(alpha = 0.08f), RoundedCornerShape(6.dp))
                            .padding(8.dp),
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val toOpen = targetUrl
                        pendingExternalUrl = null
                        runCatching {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(toOpen)))
                        }.onFailure {
                            activity.toast("No browser app found")
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Cyan, contentColor = Color.Black),
                ) {
                    Text("Open Browser", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingExternalUrl = null }) {
                    Text("Cancel", color = Color.LightGray)
                }
            },
            containerColor = Color(0xFF1E2430),
        )
    }
    if (showLangPicker) {
        LanguagePickerDialog(
            title = "Online Subtitle Language",
            selectedCodes = setOf(selectedLang.code2.ifBlank { "all" }),
            multiSelect = false,
            includeAll = true,
            favoriteCodes = Store.favoriteSubtitleLanguages(context).toSet(),
            onToggleFavorite = { spec ->
                Store.toggleFavoriteSubtitleLanguage(context, spec.code)
                favEpoch++
            },
            onSelect = { spec ->
                val filter = OpenSubtitlesClient.filterForLanguage(spec.code)
                selectedLang = filter
                showLangPicker = false
                runSearch(lang = filter)
            },
            onSelectSpecial = { special ->
                if (special == "all") {
                    val filter = OpenSubtitlesClient.filterForLanguage("all")
                    selectedLang = filter
                    showLangPicker = false
                    runSearch(lang = filter)
                }
            },
            onDismiss = { showLangPicker = false },
        )
    }
}

@Composable
fun AutoSubDialog(
    service: PlaybackService,
    activity: MainActivity,
    onOpenTranslator: (() -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val glassEnabled by rememberGlassEnabled()
    val subStatus by service.autoSubStatus.collectAsState()
    val defaultOwn = remember {
        val fav = Store.favoriteSubtitleLanguages(context).firstOrNull()
        SubtitleTranslator.findLanguage(fav) ?: SubtitleTranslator.defaultOwnLanguage()
    }
    var mode by rememberSaveable { mutableStateOf("original") } // "original", "en", "translate_own"
    var outputFormat by rememberSaveable { mutableStateOf("ass") } // "ass", "srt"
    var spokenHintCode by rememberSaveable { mutableStateOf<String?>(null) }
    var ownTargetCode by rememberSaveable { mutableStateOf(defaultOwn.code) }
    var pickLangMode by remember { mutableStateOf<String?>(null) } // "spoken", "target", "translate_now"
    var favEpoch by remember { mutableIntStateOf(0) }
    val ownTargetSpec = remember(ownTargetCode) {
        SubtitleTranslator.findLanguage(ownTargetCode) ?: SubtitleTranslator.defaultOwnLanguage()
    }
    val spokenHintSpec = remember(spokenHintCode) {
        spokenHintCode?.let { SubtitleTranslator.findLanguage(it) }
    }
    val primaryActive = remember { SpeechToTextClient.activeGroqKey(context).isNotBlank() }
    val backupActive = remember { SpeechToTextClient.activeDeepgramKey(context).isNotBlank() }
    var hfTokenInput by remember { mutableStateOf(CloudSubtitleClient.activeHfToken(context)) }
    var micaApiTokenInput by remember { mutableStateOf(CloudSubtitleClient.activeApiToken(context)) }
    var showCloudConfig by remember {
        mutableStateOf(
            CloudSubtitleClient.activeHfToken(context).isBlank() ||
                CloudSubtitleClient.activeApiToken(context).isBlank()
        )
    }
    val cloudReady = hfTokenInput.isNotBlank() && micaApiTokenInput.isNotBlank()
    val ready = cloudReady || primaryActive || backupActive
    val isProcessing = subStatus is AutoSubStatus.Processing
    val progressPercent = (subStatus as? AutoSubStatus.Processing)?.percent ?: 0
    val progressStage = (subStatus as? AutoSubStatus.Processing)?.stage ?: "Ready"

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        ImmersivePlayerDialog()
        BoxWithConstraints(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
            contentAlignment = Alignment.Center,
        ) {
            val maxH = (maxHeight - 8.dp).coerceAtLeast(260.dp)
            Column(
                Modifier
                    .widthIn(min = 320.dp, max = 660.dp)
                    .heightIn(max = maxH)
                    .fillMaxWidth()
                    .frostedGlassChrome(
                        enabled = glassEnabled,
                        shape = RoundedCornerShape(if (glassEnabled) 22.dp else 12.dp),
                        tint = Color(0xCC0B121D),
                        fallbackColor = Color(0xFF1B1F26),
                    )
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(Icons.Default.AutoAwesome, null, tint = Accent)
                    Text("Transcribe", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    if (onOpenTranslator != null && service.translatableSubtitleTracks().isNotEmpty()) {
                        TextButton(
                            onClick = onOpenTranslator,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                        ) {
                            Text("Translate Track", color = Cyan, fontSize = 12.sp)
                        }
                    }
                }
                Column(
                    Modifier
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (!isProcessing) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            FilterChip(
                                selected = mode == "original",
                                onClick = { mode = "original" },
                                label = { Text("Original speech", fontSize = 12.sp) },
                            )
                            FilterChip(
                                selected = mode == "en",
                                onClick = { mode = "en" },
                                label = { Text("Speech → English", fontSize = 12.sp) },
                            )
                            FilterChip(
                                selected = mode == "translate_own",
                                onClick = { mode = "translate_own" },
                                label = { Text("→ ${ownTargetSpec.label}", fontSize = 12.sp) },
                            )
                        }
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("Format:", color = Color.LightGray, fontSize = 12.sp)
                            FilterChip(
                                selected = outputFormat == "ass",
                                onClick = { outputFormat = "ass" },
                                label = { Text("Styled .ass", fontSize = 12.sp) },
                            )
                            FilterChip(
                                selected = outputFormat == "srt",
                                onClick = { outputFormat = "srt" },
                                label = { Text("Plain .srt", fontSize = 12.sp) },
                            )
                        }
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            FilterChip(
                                selected = spokenHintSpec != null,
                                onClick = { pickLangMode = "spoken" },
                                label = { Text("Spoken: ${spokenHintSpec?.label ?: "Auto"}", fontSize = 11.5.sp) },
                            )
                            FilterChip(
                                selected = mode == "translate_own",
                                onClick = { pickLangMode = "target" },
                                label = { Text("Target: ${ownTargetSpec.label}", fontSize = 11.5.sp) },
                            )
                        }
                        when (val currentStatus = subStatus) {
                            is AutoSubStatus.Success -> {
                                Text(
                                    "${currentStatus.count} lines · ${currentStatus.file?.name ?: "Saved"}",
                                    color = Color(0xFF81C784),
                                    fontSize = 13.sp,
                                )
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    currentStatus.file?.takeIf { it.exists() }?.let { srtFile ->
                                        val shareSrc = remember { MutableInteractionSource() }
                                        Box(
                                            Modifier
                                                .clip(RoundedCornerShape(10.dp))
                                                .frostedGlassChrome(
                                                    enabled = glassEnabled,
                                                    shape = RoundedCornerShape(10.dp),
                                                    tint = Accent.copy(alpha = 0.28f),
                                                )
                                                .iosLiquidPress(shareSrc, scaleDown = 0.94f)
                                                .clickable(interactionSource = shareSrc, indication = ripple()) {
                                                    val uri = service.exportSubtitleShareUri(context, srtFile)
                                                    if (uri == null) {
                                                        activity.toast("Cannot share file")
                                                    } else {
                                                        val send = Intent(Intent.ACTION_SEND).apply {
                                                            type = "*/*"
                                                            putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("application/x-subrip", "text/plain"))
                                                            putExtra(Intent.EXTRA_STREAM, uri)
                                                            putExtra(Intent.EXTRA_SUBJECT, srtFile.name)
                                                            clipData = ClipData.newUri(context.contentResolver, srtFile.name, uri)
                                                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                                        }
                                                        runCatching {
                                                            context.startActivity(Intent.createChooser(send, "Share .srt"))
                                                        }.onFailure {
                                                            activity.toast("No share app found")
                                                        }
                                                    }
                                                }
                                                .padding(horizontal = 10.dp, vertical = 6.dp),
                                        ) {
                                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                                Icon(Icons.Default.Share, null, tint = Color.White, modifier = Modifier.size(15.dp))
                                                val extLabel = srtFile.extension.lowercase(java.util.Locale.ROOT).ifBlank { "srt" }
                                                Text("Share .$extLabel", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                            }
                                        }
                                    }
                                    val quickTargets = listOfNotNull(
                                        ownTargetSpec,
                                        SubtitleTranslator.findLanguage("en"),
                                        SubtitleTranslator.findLanguage("ta"),
                                    ).distinctBy { it.code }
                                    quickTargets.forEach { targetSpec ->
                                        val trSrc = remember(targetSpec.code) { MutableInteractionSource() }
                                        Box(
                                            Modifier
                                                .clip(RoundedCornerShape(10.dp))
                                                .frostedGlassChrome(
                                                    enabled = glassEnabled,
                                                    shape = RoundedCornerShape(10.dp),
                                                    tint = Color(0x4E12243A),
                                                )
                                                .iosLiquidPress(trSrc, scaleDown = 0.94f)
                                                .clickable(interactionSource = trSrc, indication = ripple()) {
                                                    service.translateSubtitleTrack(context, targetSpec)
                                                }
                                                .padding(horizontal = 10.dp, vertical = 6.dp),
                                        ) {
                                            Text("→ ${targetSpec.label}", color = Cyan, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                        }
                                    }
                                    val moreSrc = remember { MutableInteractionSource() }
                                    Box(
                                        Modifier
                                            .clip(RoundedCornerShape(10.dp))
                                            .frostedGlassChrome(
                                                enabled = glassEnabled,
                                                shape = RoundedCornerShape(10.dp),
                                                tint = Color(0x4E12243A),
                                            )
                                            .iosLiquidPress(moreSrc, scaleDown = 0.94f)
                                            .clickable(interactionSource = moreSrc, indication = ripple()) {
                                                pickLangMode = "translate_now"
                                            }
                                            .padding(horizontal = 10.dp, vertical = 6.dp),
                                    ) {
                                        Text("All (${SubtitleTranslator.supportedLanguages.size})...", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                    }
                                }
                            }
                            is AutoSubStatus.Error -> {
                                Text(
                                    currentStatus.message,
                                    color = Color(0xFFE57373),
                                    fontSize = 13.sp,
                                )
                            }
                            else -> {}
                        }
                    } else {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    progressStage,
                                    color = Color.White,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                Text(
                                    "$progressPercent%",
                                    color = Accent,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                            LinearProgressIndicator(
                                progress = { progressPercent / 100f },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(6.dp)
                                    .clip(RoundedCornerShape(3.dp)),
                                color = Accent,
                                trackColor = Color.White.copy(alpha = 0.15f),
                            )
                        }
                    }
                }
                if (!isProcessing && mode != "en" && mode != "translate_own") {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            if (showCloudConfig) "SRM Cloud v1.0 Tokens (Hide)"
                            else if (cloudReady) "SRM Cloud v1.0 Tokens: Configured (Edit)"
                            else "SRM Cloud v1.0 Tokens: Missing (Tap to set)",
                            color = if (cloudReady) Color(0xFF7CE8A6) else Color(0xFFFFB74D),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.clickable { showCloudConfig = !showCloudConfig },
                        )
                        if (showCloudConfig) {
                            OutlinedTextField(
                                value = hfTokenInput,
                                onValueChange = { hfTokenInput = it },
                                label = { Text("HF Token (hf_...)", fontSize = 11.sp) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                                visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                            )
                            OutlinedTextField(
                                value = micaApiTokenInput,
                                onValueChange = { micaApiTokenInput = it },
                                label = { Text("MICA API Key (X-Mica-Key)", fontSize = 11.sp) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                                visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                            )
                            TextButton(
                                onClick = {
                                    CloudSubtitleClient.saveConfig(
                                        context = context,
                                        baseUrl = CloudSubtitleClient.activeBaseUrl(context),
                                        hfToken = hfTokenInput,
                                        apiToken = micaApiTokenInput,
                                    )
                                    showCloudConfig = false
                                    Toast.makeText(activity, "SRM Cloud tokens saved", Toast.LENGTH_SHORT).show()
                                },
                                modifier = Modifier.align(Alignment.End),
                            ) {
                                Text("Save Tokens", color = Cyan, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.End,
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (!isProcessing) {
                            TextButton(onClick = onDismiss) {
                                Text("Close", color = Color.LightGray)
                            }
                            val genSrc = remember { MutableInteractionSource() }
                            Button(
                                onClick = {
                                    val item = service.state.value.item
                                    if (item == null) {
                                        Toast.makeText(activity, "No active video", Toast.LENGTH_SHORT).show()
                                        return@Button
                                    }
                                    service.startAutoSubtitles(
                                        context = context,
                                        translateToEnglish = (mode == "en"),
                                        spokenLanguageHint = spokenHintSpec?.code,
                                        translateAfterTo = if (mode == "translate_own") ownTargetSpec else null,
                                        outputFormat = outputFormat,
                                    )
                                },
                                interactionSource = genSrc,
                                modifier = Modifier.iosLiquidPress(genSrc, scaleDown = 0.93f),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = Accent,
                                    contentColor = Color.White,
                                ),
                            ) {
                                Text("Generate", color = Color.White, fontWeight = FontWeight.SemiBold)
                            }
                        } else {
                            TextButton(onClick = onDismiss) {
                                Text("Hide", color = Accent)
                            }
                        }
                    }
                }
            }
        }
    }
    if (pickLangMode != null) {
        val currentPickMode = pickLangMode!!
        val pickerTitle = when (currentPickMode) {
            "spoken" -> "Spoken Video Language"
            "translate_now" -> "Translate Subtitles To"
            else -> "Target Subtitle Language"
        }
        val selectedCode = when (currentPickMode) {
            "spoken" -> spokenHintCode ?: "auto"
            else -> ownTargetCode
        }
        LanguagePickerDialog(
            title = pickerTitle,
            selectedCodes = setOf(selectedCode),
            multiSelect = false,
            includeAutoDetect = (currentPickMode == "spoken"),
            favoriteCodes = remember(favEpoch) { Store.favoriteSubtitleLanguages(context).toSet() },
            onToggleFavorite = { spec ->
                Store.toggleFavoriteSubtitleLanguage(context, spec.code)
                favEpoch++
            },
            onSelect = { spec ->
                when (currentPickMode) {
                    "spoken" -> spokenHintCode = spec.code
                    "translate_now" -> {
                        ownTargetCode = spec.code
                        service.translateSubtitleTrack(context, spec)
                    }
                    else -> {
                        ownTargetCode = spec.code
                        mode = "translate_own"
                    }
                }
                pickLangMode = null
            },
            onSelectSpecial = { special ->
                if (special == "auto" && currentPickMode == "spoken") {
                    spokenHintCode = null
                    pickLangMode = null
                }
            },
            onDismiss = { pickLangMode = null },
        )
    }
}

@Composable
fun SelectDecoderDialog(
    current: String,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val glassEnabled by rememberGlassEnabled()
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        ImmersivePlayerDialog()
        Column(
            Modifier
                .padding(horizontal = 24.dp, vertical = 12.dp)
                .widthIn(min = 320.dp, max = 440.dp)
                .frostedGlassChrome(
                    enabled = glassEnabled,
                    shape = RoundedCornerShape(if (glassEnabled) 18.dp else 12.dp),
                    tint = Color(0x9C0B121C),
                    fallbackColor = Color.Black.copy(alpha = 0.50f),
                )
                .padding(20.dp)
        ) {
            Text(
                "Select decoder",
                color = Color.White,
                fontSize = 20.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(bottom = 12.dp)
            )
            val options = listOf(
                "HW decoder" to "Hardware",
                "HW+ decoder" to "HW+",
                "SW decoder" to "Software"
            )
            val activeMode = if (current == "Auto") "HW+" else current
            options.forEach { (label, mode) ->
                val isSelected = activeMode == mode
                val pressSrc = remember { MutableInteractionSource() }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .iosLiquidPress(pressSrc, scaleDown = 0.97f)
                        .clickable(interactionSource = pressSrc, indication = ripple()) { onSelect(mode) }
                        .padding(vertical = 10.dp, horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RadioButton(
                        selected = isSelected,
                        onClick = { onSelect(mode) },
                        colors = RadioButtonDefaults.colors(
                            selectedColor = Color(0xFF2196F3),
                            unselectedColor = Color.White.copy(alpha = 0.7f)
                        )
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        label,
                        color = Color.White,
                        fontSize = 16.sp,
                        fontWeight = if (isSelected) FontWeight.Medium else FontWeight.Normal
                    )
                }
            }
        }
    }
}

@Composable
fun TranslateSubtitlesDialog(
    service: PlaybackService,
    activity: MainActivity,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val glassEnabled by rememberGlassEnabled()
    val playerState by service.state.collectAsState()
    val subStatus by service.autoSubStatus.collectAsState()
    val cueRevision by service.subtitleCuesRevision.collectAsState()
    val demuxing by service.subtitleDemuxing.collectAsState()
    val sourceTracks = remember(playerState.subtitles, cueRevision) { service.translatableSubtitleTracks() }
    val fallbackCues = remember(playerState.subtitles, cueRevision) { service.activeSubtitleCues() }
    var selectedSourceId by remember {
        mutableStateOf<Int?>(null)
    }
    LaunchedEffect(sourceTracks, playerState.selectedSubtitleTracks) {
        if (selectedSourceId == null || sourceTracks.none { it.first == selectedSourceId }) {
            selectedSourceId = playerState.selectedSubtitleTracks.firstOrNull { id -> sourceTracks.any { it.first == id } }
                ?: sourceTracks.firstOrNull()?.first
        }
    }
    var favEpoch by remember { mutableIntStateOf(0) }
    val defaultTarget = remember {
        val favCode = Store.favoriteSubtitleLanguages(context).firstOrNull { it != "en" }
            ?: Store.favoriteSubtitleLanguages(context).firstOrNull()
        SubtitleTranslator.findLanguage(favCode) ?: SubtitleTranslator.defaultOwnLanguage()
    }
    var targetCode by rememberSaveable { mutableStateOf(defaultTarget.code) }
    var dualMode by rememberSaveable { mutableStateOf(true) }
    var showLangPicker by remember { mutableStateOf(false) }
    val targetSpec = remember(targetCode) {
        SubtitleTranslator.findLanguage(targetCode) ?: SubtitleTranslator.defaultOwnLanguage()
    }
    val quickTargets = remember(favEpoch, targetSpec) {
        val favSpecs = Store.favoriteSubtitleLanguages(context).mapNotNull { SubtitleTranslator.findLanguage(it) }
        (listOf(targetSpec) + favSpecs + listOfNotNull(
            SubtitleTranslator.defaultOwnLanguage(),
            SubtitleTranslator.findLanguage("en"),
            SubtitleTranslator.findLanguage("ta"),
        )).distinctBy { it.code }.take(6)
    }
    val isProcessing = subStatus is AutoSubStatus.Processing
    val progressPercent = (subStatus as? AutoSubStatus.Processing)?.percent ?: 0
    val progressStage = (subStatus as? AutoSubStatus.Processing)?.stage ?: "Ready"
    val aiUnlocked = remember { AiAccessGate.isUnlocked(context) }
    val canTranslate = aiUnlocked && !isProcessing && (selectedSourceId != null || fallbackCues.isNotEmpty())

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        ImmersivePlayerDialog()
        BoxWithConstraints(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
            contentAlignment = Alignment.Center,
        ) {
            val maxH = (maxHeight - 8.dp).coerceAtLeast(280.dp)
            Column(
                Modifier
                    .widthIn(min = 320.dp, max = 660.dp)
                    .heightIn(max = maxH)
                    .fillMaxWidth()
                    .frostedGlassChrome(
                        enabled = glassEnabled,
                        shape = RoundedCornerShape(if (glassEnabled) 22.dp else 12.dp),
                        tint = Color(0xCC0B121D),
                        fallbackColor = Color(0xFF1B1F26),
                    )
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(Icons.Default.Translate, null, tint = Cyan)
                    Column(Modifier.weight(1f)) {
                        Text("Translate Subtitles", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
                Column(
                    Modifier
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (!isProcessing) {
                        if (sourceTracks.isEmpty() && fallbackCues.isEmpty()) {
                            if (demuxing) {
                                Row(
                                    Modifier.fillMaxWidth().padding(vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = Accent)
                                    Text("Scanning embedded subtitles…", color = Color.White, fontSize = 13.sp)
                                }
                            } else {
                                Text(
                                    "No text subtitle track loaded yet. Open an .srt/.vtt/.ass file or MKV/MP4 soft subtitle track first.",
                                    color = Color(0xFFFFD54F),
                                    fontSize = 13.sp,
                                )
                                OutlinedButton(
                                    onClick = {
                                        onDismiss()
                                        activity.subtitleFile.launch(arrayOf("*/*"))
                                    },
                                    border = BorderStroke(1.dp, Cyan.copy(alpha = 0.5f)),
                                ) {
                                    Icon(Icons.Default.FolderOpen, null, tint = Cyan, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text("Open (.srt / .vtt / .ass)", color = Cyan)
                                }
                            }
                        } else {
                            Text("Source Track", color = Muted, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                            Row(
                                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                if (sourceTracks.isNotEmpty()) {
                                    sourceTracks.forEach { (id, name) ->
                                        val cueCount = remember(id, sourceTracks, cueRevision) { service.cuesForSubtitleTrack(id).size }
                                        FilterChip(
                                            selected = selectedSourceId == id,
                                            onClick = { selectedSourceId = id },
                                            label = { Text("$name ($cueCount)", fontSize = 12.sp, maxLines = 1) },
                                        )
                                    }
                                } else {
                                    FilterChip(
                                        selected = true,
                                        onClick = {},
                                        label = { Text("Active Subtitles (${fallbackCues.size})", fontSize = 12.sp) },
                                    )
                                }
                            }

                            Text("Target Language", color = Muted, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                            Row(
                                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                quickTargets.forEach { spec ->
                                    FilterChip(
                                        selected = targetSpec.code == spec.code,
                                        onClick = { targetCode = spec.code },
                                        label = { Text(spec.label, fontSize = 12.sp) },
                                    )
                                }
                                FilterChip(
                                    selected = false,
                                    onClick = { showLangPicker = true },
                                    label = { Text("All ${SubtitleTranslator.supportedLanguages.size}...", fontSize = 12.sp, color = Cyan) },
                                )
                            }
                        }

                        when (val currentStatus = subStatus) {
                            is AutoSubStatus.Success -> {
                                Text(
                                    "${currentStatus.count} lines · ${currentStatus.file?.name ?: "Ready"}",
                                    color = Color(0xFF81C784),
                                    fontSize = 13.sp,
                                )
                                currentStatus.file?.takeIf { it.exists() }?.let { srtFile ->
                                    val shareSrc = remember { MutableInteractionSource() }
                                    Box(
                                        Modifier
                                            .clip(RoundedCornerShape(10.dp))
                                            .frostedGlassChrome(
                                                enabled = glassEnabled,
                                                shape = RoundedCornerShape(10.dp),
                                                tint = Accent.copy(alpha = 0.28f),
                                            )
                                            .iosLiquidPress(shareSrc, scaleDown = 0.94f)
                                            .clickable(interactionSource = shareSrc, indication = ripple()) {
                                                val uri = service.exportSubtitleShareUri(context, srtFile)
                                                if (uri == null) {
                                                    activity.toast("Cannot share file")
                                                } else {
                                                    val send = Intent(Intent.ACTION_SEND).apply {
                                                        type = "*/*"
                                                        putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("application/x-subrip", "text/plain"))
                                                        putExtra(Intent.EXTRA_STREAM, uri)
                                                        putExtra(Intent.EXTRA_SUBJECT, srtFile.name)
                                                        clipData = ClipData.newUri(context.contentResolver, srtFile.name, uri)
                                                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                                    }
                                                    runCatching {
                                                        context.startActivity(Intent.createChooser(send, "Share .srt"))
                                                    }.onFailure {
                                                        activity.toast("No share app found")
                                                    }
                                                }
                                            }
                                            .padding(horizontal = 10.dp, vertical = 6.dp),
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                            Icon(Icons.Default.Share, null, tint = Color.White, modifier = Modifier.size(15.dp))
                                            Text("Share .srt", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                        }
                                    }
                                }
                            }
                            is AutoSubStatus.Error -> {
                                Text(currentStatus.message, color = Color(0xFFE57373), fontSize = 13.sp)
                            }
                            else -> Unit
                        }
                    } else {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    progressStage,
                                    color = Color.White,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                Text(
                                    "$progressPercent%",
                                    color = Accent,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                            LinearProgressIndicator(
                                progress = { progressPercent / 100f },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(6.dp)
                                    .clip(RoundedCornerShape(3.dp)),
                                color = Accent,
                                trackColor = Color.White.copy(alpha = 0.15f),
                            )
                        }
                    }
                }
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (!isProcessing) {
                        TextButton(onClick = onDismiss) { Text("Close", color = Color.LightGray) }
                        Spacer(Modifier.width(8.dp))
                        val runSrc = remember { MutableInteractionSource() }
                        Button(
                            enabled = canTranslate,
                            onClick = {
                                service.translateSubtitleTrack(
                                    context = context,
                                    target = targetSpec,
                                    sourceTrackId = selectedSourceId,
                                    dualMode = dualMode,
                                )
                            },
                            interactionSource = runSrc,
                            modifier = Modifier.iosLiquidPress(runSrc, enabled = canTranslate, scaleDown = 0.93f),
                            colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = Color.White),
                        ) {
                            Text(
                                "Translate to ${targetSpec.label}",
                                color = Color.White,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    } else {
                        TextButton(onClick = onDismiss) { Text("Hide", color = Accent) }
                    }
                }
            }
        }
    }
    if (showLangPicker) {
        LanguagePickerDialog(
            title = "Translate Subtitles To",
            selectedCodes = setOf(targetSpec.code),
            multiSelect = false,
            favoriteCodes = remember(favEpoch) { Store.favoriteSubtitleLanguages(context).toSet() },
            onToggleFavorite = { spec ->
                Store.toggleFavoriteSubtitleLanguage(context, spec.code)
                favEpoch++
            },
            onSelect = { spec ->
                targetCode = spec.code
                showLangPicker = false
            },
            onDismiss = { showLangPicker = false },
        )
    }
}

@Composable
fun LanguagePickerDialog(
    title: String,
    selectedCodes: Set<String>,
    multiSelect: Boolean = false,
    includeAll: Boolean = false,
    includeAutoDetect: Boolean = false,
    inPlayer: Boolean = true,
    favoriteCodes: Set<String> = emptySet(),
    onToggleFavorite: ((SubtitleTranslator.LanguageSpec) -> Unit)? = null,
    onSelect: (SubtitleTranslator.LanguageSpec) -> Unit,
    onSelectSpecial: ((String) -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    val palette = LocalAppPalette.current
    val useLight = palette.isLight && !inPlayer
    val glassEnabled = palette.isGlass
    val dialogText = if (useLight) palette.textPrimary else Color.White
    val dialogSubText = if (useLight) palette.textSecondary else Muted
    val rowBg = if (useLight) palette.chipBackground else Color.White.copy(alpha = 0.05f)
    val accentColor = if (useLight) palette.accent else Accent
    var query by remember { mutableStateOf("") }
    val filteredLanguages = remember(query, favoriteCodes, selectedCodes) {
        val q = query.trim().lowercase(java.util.Locale.ROOT)
        val base = if (q.isEmpty()) {
            SubtitleTranslator.supportedLanguages
        } else {
            SubtitleTranslator.supportedLanguages.filter { spec ->
                spec.label.lowercase(java.util.Locale.ROOT).contains(q) ||
                    spec.nativeName.lowercase(java.util.Locale.ROOT).contains(q) ||
                    spec.code.lowercase(java.util.Locale.ROOT).contains(q) ||
                    spec.code3.lowercase(java.util.Locale.ROOT).contains(q) ||
                    spec.aliases.any { it.lowercase(java.util.Locale.ROOT).contains(q) }
            }
        }
        base.sortedWith(
            compareByDescending<SubtitleTranslator.LanguageSpec> {
                it.code in favoriteCodes || (multiSelect && it.code in selectedCodes)
            }.thenBy { it.label }
        )
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        if (inPlayer) ImmersivePlayerDialog()
        BoxWithConstraints(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
            contentAlignment = Alignment.Center,
        ) {
            val maxH = (maxHeight - 16.dp).coerceAtLeast(260.dp)
            Column(
                Modifier
                    .widthIn(min = 320.dp, max = 500.dp)
                    .heightIn(max = maxH)
                    .fillMaxWidth()
                    .frostedGlassChrome(
                        enabled = glassEnabled,
                        shape = RoundedCornerShape(if (glassEnabled) 22.dp else 16.dp),
                        tint = Color(0xCC0B121D),
                        fallbackColor = if (useLight) Color(0xFFFFFFFF) else Color(0xFF1B1F26),
                        fallbackBorderColor = if (useLight) palette.cardBorder else Color.White.copy(alpha = 0.18f),
                    )
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(title, color = dialogText, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("Search language or ISO code (e.g. ta, es, ja)...") },
                    singleLine = true,
                    leadingIcon = { Icon(Icons.Default.Search, null) },
                    trailingIcon = {
                        if (query.isNotEmpty()) {
                            IconButton(onClick = { query = "" }) {
                                Icon(Icons.Default.Close, "Clear search")
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
                LazyColumn(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (includeAll && (query.isBlank() || "all languages".contains(query.trim(), ignoreCase = true))) {
                        item(key = "__all") {
                            val selectedAll = "all" in selectedCodes
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (selectedAll) accentColor.copy(alpha = if (useLight) 0.14f else 0.22f) else rowBg)
                                    .clickable { onSelectSpecial?.invoke("all") }
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text("All Languages", color = dialogText, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                                if (selectedAll) Icon(Icons.Default.Check, null, tint = accentColor, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                    if (includeAutoDetect && (query.isBlank() || "auto detect".contains(query.trim(), ignoreCase = true))) {
                        item(key = "__auto") {
                            val selectedAuto = "auto" in selectedCodes
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (selectedAuto) accentColor.copy(alpha = if (useLight) 0.14f else 0.22f) else rowBg)
                                    .clickable { onSelectSpecial?.invoke("auto") }
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text("Auto-detect Spoken Language", color = dialogText, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                                if (selectedAuto) Icon(Icons.Default.Check, null, tint = accentColor, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                    items(filteredLanguages, key = { it.code }) { spec ->
                        val isSelected = spec.code in selectedCodes
                        val isFav = spec.code in favoriteCodes || (multiSelect && isSelected)
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (isSelected) accentColor.copy(alpha = if (useLight) 0.14f else 0.22f) else rowBg)
                                .clickable { onSelect(spec) }
                                .padding(start = 12.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    spec.label,
                                    color = if (isSelected) (if (useLight) accentColor else Color.White) else if (useLight) dialogText else Color(0xFFE6ECF4),
                                    fontSize = 14.5.sp,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                )
                                Text(
                                    "${spec.nativeName} · ${spec.code.uppercase(java.util.Locale.ROOT)}",
                                    color = if (isSelected) (if (useLight) palette.accentSecondary else Cyan) else dialogSubText,
                                    fontSize = 11.5.sp,
                                )
                            }
                            if (isSelected) {
                                Icon(Icons.Default.Check, null, tint = accentColor, modifier = Modifier.padding(end = 4.dp).size(18.dp))
                            }
                            if (onToggleFavorite != null) {
                                IconButton(
                                    onClick = { onToggleFavorite(spec) },
                                    modifier = Modifier.size(34.dp),
                                ) {
                                    Icon(
                                        imageVector = if (isFav) Icons.Default.Star else Icons.Default.StarBorder,
                                        contentDescription = if (isFav) "Remove favorite" else "Favorite language",
                                        tint = if (isFav) Color(0xFFEAB308) else dialogSubText,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                        }
                    }
                }
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    TextButton(onClick = onDismiss) {
                        Text(if (multiSelect) "Done" else "Cancel", color = accentColor, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

@Composable
fun ChaptersDialog(
    chapters: List<ContainerDemuxer.ChapterMarker>,
    currentPos: Long,
    onSelect: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val glassEnabled by rememberGlassEnabled()
    val activeIdx = remember(chapters, currentPos) {
        chapters.indexOfLast { it.startMs <= currentPos }.coerceAtLeast(0)
    }
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = activeIdx)

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        ImmersivePlayerDialog()
        BoxWithConstraints(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
            contentAlignment = Alignment.Center,
        ) {
            val maxH = (maxHeight - 16.dp).coerceAtLeast(240.dp)
            Column(
                Modifier
                    .widthIn(min = 320.dp, max = 480.dp)
                    .heightIn(max = maxH)
                    .fillMaxWidth()
                    .frostedGlassChrome(
                        enabled = glassEnabled,
                        shape = RoundedCornerShape(if (glassEnabled) 22.dp else 12.dp),
                        tint = Color(0xCC0B121D),
                        fallbackColor = Color(0xFF1B1F26),
                    )
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Default.Menu, null, tint = Cyan)
                    Text("Chapters (${chapters.size})", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                }
                LazyColumn(
                    state = listState,
                    modifier = Modifier.weight(1f, fill = false).fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    items(chapters.size, key = { it }) { idx ->
                        val ch = chapters[idx]
                        val isActive = idx == activeIdx
                        val chSrc = remember(idx) { MutableInteractionSource() }
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (isActive) Accent.copy(alpha = 0.24f) else Color.White.copy(alpha = 0.05f))
                                .iosLiquidPress(chSrc, scaleDown = 0.98f)
                                .clickable(interactionSource = chSrc, indication = ripple()) { onSelect(idx) }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                "${idx + 1}.",
                                color = if (isActive) Accent else Muted,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                ch.title,
                                color = Color.White,
                                fontSize = 14.sp,
                                fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                durationText(ch.startMs),
                                color = if (isActive) Cyan else Muted,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) { Text("Close", color = Accent) }
                }
            }
        }
    }
}

@Composable
private fun KeepAliveTabLayer(
    active: Boolean,
    content: @Composable () -> Unit,
) {
    val alphaState = animateFloatAsState(
        targetValue = if (active) 1f else 0f,
        animationSpec = tween(durationMillis = 150, easing = FastOutSlowInEasing),
        label = "keepAliveTabAlpha",
    )
    val scaleState = animateFloatAsState(
        targetValue = if (active) 1f else 0.985f,
        animationSpec = MicaMotion.DockLeadSpring,
        label = "keepAliveTabScale",
    )
    val gateModifier = if (active) {
        Modifier
    } else {
        Modifier.pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) {
                    awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
                }
            }
        }
    }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .zIndex(if (active) 1f else 0f)
            .graphicsLayer {
                alpha = alphaState.value
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .then(gateModifier),
    ) {
        content()
    }
}

@Composable
private fun DockTabItem(
    modifier: Modifier = Modifier,
    name: String,
    icon: ImageVector,
    label: String,
    fixedTint: Color,
    isDragging: Boolean,
    onTap: () -> Unit,
) {
    val tabSrc = remember { MutableInteractionSource() }
    val itemScope = rememberCoroutineScope()
    val latestIsDragging by rememberUpdatedState(isDragging)
    val latestOnTap by rememberUpdatedState(onTap)
    Column(
        modifier = modifier
            .fillMaxHeight()
            .clip(CircleShape)
            .iosLiquidPress(tabSrc, scaleDown = 0.92f, sheenAlpha = 0f)
            .pointerInput(name) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val press = PressInteraction.Press(down.position)
                    itemScope.launch { tabSrc.emit(press) }
                    val up = waitForUpOrCancellation()
                    if (up != null && !latestIsDragging) {
                        latestOnTap()
                    }
                    itemScope.launch {
                        tabSrc.emit(if (up != null) PressInteraction.Release(press) else PressInteraction.Cancel(press))
                    }
                }
            }
            .padding(vertical = 3.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            icon,
            label,
            tint = fixedTint,
            modifier = Modifier.size(19.dp),
        )
        Text(
            label,
            color = fixedTint,
            fontSize = 10.5.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
        )
    }
}
