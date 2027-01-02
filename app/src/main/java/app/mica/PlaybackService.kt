package app.mica

import android.app.*
import android.content.*
import android.graphics.Bitmap
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.net.Uri
import android.os.*
import android.provider.MediaStore
import android.support.v4.media.MediaBrowserCompat
import android.support.v4.media.MediaDescriptionCompat
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import android.view.KeyEvent
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.media.MediaBrowserServiceCompat
import androidx.media.app.NotificationCompat.MediaStyle as CompatMediaStyle
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.flow.MutableStateFlow
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer

data class PlaybackTimeline(val position: Long = 0, val duration: Long = 0, val seekable: Boolean = false, val seeking: Boolean = false)

data class SubtitleOverlayLines(val primary: String? = null, val secondary: String? = null)

sealed class AutoSubStatus {
    object Idle : AutoSubStatus()
    data class Processing(val stage: String, val percent: Int) : AutoSubStatus()
    data class Success(val file: java.io.File?, val count: Int, val provider: String = "", val note: String? = null) : AutoSubStatus()
    data class Error(val message: String) : AutoSubStatus()
}

data class PlayerState(
    val item: MediaItem? = null,
    val closed: Boolean = false,
    val videoWidth: Int = 0,
    val videoHeight: Int = 0,
    val plainSubtitle: Boolean = true,
    val playing: Boolean = false,
    val position: Long = 0,
    val duration: Long = 0,
    val seekable: Boolean = false,
    val buffering: Boolean = false,
    val error: String? = null,
    val rate: Float = 1f,
    val decoder: String = "Auto",
    val audioTracks: List<Pair<Int, String>> = emptyList(),
    val subtitles: List<Pair<Int, String>> = emptyList(),
    val audioTrack: Int = -1,
    val subtitleTrack: Int = -1,
    val selectedSubtitleTracks: Set<Int> = emptySet(),
    val audioDelay: Long = 0,
    val subtitleDelay: Long = 0,
    val videoCodec: String = "",
    val hasPrimaryHwSubtitle: Boolean = false,
    val audioFormatRevision: Int = 0,
)

data class SavedLastPlayback(
    val uri: String,
    val title: String,
    val artist: String,
    val thumbUri: String?,
    val sourceVideoId: String,
    val streamUserAgent: String,
    val folder: String,
    val audio: Boolean,
    val positionMs: Long,
    val updatedAt: Long,
)

object LastPlaybackStore {
    private const val PREFS_NAME = "mica_last_playback"
    private const val KEY_URI = "uri"
    private const val KEY_TITLE = "title"
    private const val KEY_ARTIST = "artist"
    private const val KEY_THUMB_URI = "thumb_uri"
    private const val KEY_SOURCE_VIDEO_ID = "source_video_id"
    private const val KEY_STREAM_UA = "stream_ua"
    private const val KEY_FOLDER = "folder"
    private const val KEY_AUDIO = "audio"
    private const val KEY_POSITION_MS = "position_ms"
    private const val KEY_UPDATED_AT = "updated_at"

    fun save(context: Context, item: MediaItem, positionMs: Long) {
        if (!item.audio || item.uri.isBlank()) return
        val safePos = positionMs.coerceAtLeast(0L)
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_URI, item.uri)
            .putString(KEY_TITLE, item.title)
            .putString(KEY_ARTIST, item.artist)
            .putString(KEY_THUMB_URI, item.thumbUri.orEmpty())
            .putString(KEY_SOURCE_VIDEO_ID, item.sourceVideoId)
            .putString(KEY_STREAM_UA, item.streamUserAgent)
            .putString(KEY_FOLDER, item.folder)
            .putBoolean(KEY_AUDIO, item.audio)
            .putLong(KEY_POSITION_MS, safePos)
            .putLong(KEY_UPDATED_AT, System.currentTimeMillis())
            .apply()
    }

    fun load(context: Context): SavedLastPlayback? {
        val prefs = context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val uri = prefs.getString(KEY_URI, null)?.takeIf { it.isNotBlank() } ?: return null
        val title = prefs.getString(KEY_TITLE, null).orEmpty()
        val artist = prefs.getString(KEY_ARTIST, null).orEmpty()
        val thumbUri = prefs.getString(KEY_THUMB_URI, null)?.takeIf { it.isNotBlank() }
        val sourceVideoId = prefs.getString(KEY_SOURCE_VIDEO_ID, null).orEmpty()
        val streamUserAgent = prefs.getString(KEY_STREAM_UA, null).orEmpty()
        val folder = prefs.getString(KEY_FOLDER, null)?.takeIf { it.isNotBlank() } ?: "MICA"
        val audio = prefs.getBoolean(KEY_AUDIO, true)
        val positionMs = prefs.getLong(KEY_POSITION_MS, 0L).coerceAtLeast(0L)
        val updatedAt = prefs.getLong(KEY_UPDATED_AT, 0L)
        if (!audio) return null
        return SavedLastPlayback(
            uri = uri,
            title = title,
            artist = artist,
            thumbUri = thumbUri,
            sourceVideoId = sourceVideoId,
            streamUserAgent = streamUserAgent,
            folder = folder,
            audio = audio,
            positionMs = positionMs,
            updatedAt = updatedAt,
        )
    }
}

class MediaButtonReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_MEDIA_BUTTON) return
        val keyEvent: KeyEvent? = if (Build.VERSION.SDK_INT >= 33) {
            intent.getParcelableExtra(Intent.EXTRA_KEY_EVENT, KeyEvent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(Intent.EXTRA_KEY_EVENT)
        }
        if (keyEvent?.action != KeyEvent.ACTION_DOWN) return
        val cmd = when (keyEvent.keyCode) {
            KeyEvent.KEYCODE_MEDIA_PLAY -> "play"
            KeyEvent.KEYCODE_MEDIA_PAUSE -> "pause"
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_HEADSETHOOK -> "toggle"
            KeyEvent.KEYCODE_MEDIA_NEXT -> "next"
            KeyEvent.KEYCODE_MEDIA_PREVIOUS -> "previous"
            KeyEvent.KEYCODE_MEDIA_STOP -> "stop"
            else -> return
        }
        val serviceIntent = Intent(context, PlaybackService::class.java).setAction(cmd)
        runCatching {
            if (cmd == "play" || cmd == "toggle") {
                ContextCompat.startForegroundService(context, serviceIntent)
            } else {
                context.startService(serviceIntent)
            }
        }
    }
}

class PlaybackService : MediaBrowserServiceCompat() {
    inner class LocalBinder : Binder() {
        val service
            get() = this@PlaybackService
    }

    private val binder = LocalBinder()
    val state = MutableStateFlow(PlayerState())
    val timeline = MutableStateFlow(PlaybackTimeline())
    val activeSubtitleText = MutableStateFlow<String?>(null)
    val dualSubtitleLines = MutableStateFlow(SubtitleOverlayLines())
    val aspectMode = MutableStateFlow(PlaybackRules.AspectOption.BEST_FIT)
    var userPausedAudio: Boolean = false
    val activeDisplayFps = MutableStateFlow(60)
    val chapters = MutableStateFlow<List<ContainerDemuxer.ChapterMarker>>(emptyList())
    val subtitleStyleRevision = MutableStateFlow(0)
    val subtitleCuesRevision = MutableStateFlow(0)
    val subtitleDemuxing = MutableStateFlow(false)
    val autoSubStatus = MutableStateFlow<AutoSubStatus>(AutoSubStatus.Idle)
    val requiresAllFilesPermission = MutableStateFlow(false)
    private var parsedCues: List<PlaybackRules.SubtitleCue> = emptyList()
    private val selectedSubTracks = LinkedHashSet<Int>()
    private var userModifiedSubtitles = false
    private var initialSubRestored = false
    private var autoSubCues: List<PlaybackRules.SubtitleCue> = emptyList()
    private var embeddedCuesByTrack: Map<Int, List<PlaybackRules.SubtitleCue>> = emptyMap()
    private var embeddedTracks: Map<Int, ContainerDemuxer.EmbeddedTrack> = emptyMap()
    private var internalSpuIdsOrdered: List<Int> = emptyList()
    private data class ExternalAddRequest(
        val path: String,
        val label: String,
        val cues: List<PlaybackRules.SubtitleCue>,
        val selectExtra: Boolean,
        val knownIdsBeforeAdd: Set<Int> = emptySet(),
    )
    private val pendingExternalAdds = ArrayDeque<ExternalAddRequest>()
    private val externalSpuPathsById = LinkedHashMap<Int, String>()
    private val externalCuesBySpuId = LinkedHashMap<Int, List<PlaybackRules.SubtitleCue>>()
    private val externalLabelsBySpuId = LinkedHashMap<Int, String>()
    private var released = false
    private var controlsVisible = true
    private var subtitleControlsTop: Float? = null
    val subtitleControlsTopPx = MutableStateFlow(0f)
    fun subtitleControlsTop(top: Float) {
        if (subtitleControlsTop == top) return
        subtitleControlsTop = top
        subtitleControlsTopPx.value = top
        updateSubtitlePlacement(controlsVisible)
    }
    private val audioEffects = AudioEffects()
    val effectSettings = MutableStateFlow(AudioEffectSettings())
    private val diagnostics = PlaybackDiagnostics()

    fun effects(value: AudioEffectSettings) {
        if (released) return
        val previous = effectSettings.value
        val needVlcRebuild = ::vlc.isInitialized &&
            previous.spatializerOptions() != value.spatializerOptions()
        effectSettings.value = value
        value.save(this)
        if (needVlcRebuild && state.value.item != null) {
            rebuildVlcKeepingPosition(value)
        } else {
            audioEffects.apply(player, value)
        }
    }

    private fun rebuildVlcKeepingPosition(settings: AudioEffectSettings) {
        endTemporarySpeed()
        val prior = state.value.copy(playing = state.value.playing && !requestedPause)
        if (prior.item == null) return
        opening?.cancel()
        pendingStyleRestore = prior
        pendingStyleTracks = prior
        player.setEventListener(null)
        player.stop()
        if (videoAttached) player.detachViews()
        activeDescriptor?.close()
        activeDescriptor = null
        player.release()
        vlc.release()
        vlc = createVlc(settings)
        player = MediaPlayer(vlc).apply { setUseOrientationFromBounds(true) }
        audioEffects.apply(player, settings)
        applyVolume()
        bindPlayerEvents()
        val useTexture = Store.prefs(this).getBoolean("use_texture_view", false)
        videoLayout?.takeIf { !surfaceSuspended }?.let {
            player.attachViews(it, null, true, useTexture)
            it.findViewById<android.view.SurfaceView>(org.videolan.R.id.surface_subtitles)?.apply {
                setZOrderMediaOverlay(true)
                holder.setFormat(android.graphics.PixelFormat.TRANSLUCENT)
            }
        }
        openCurrent(prior.position, restore = false, keepSubtitleChoice = true)
    }

    fun diagnosticsEnabled(enabled: Boolean) {
        Store.prefs(this).edit().putBoolean("diagnostics", enabled).apply()
        diagnostics.enabled = enabled
    }

    fun exportDiagnostics(): java.io.File = diagnostics.export(this, state.value, effectSettings.value)

    fun updateSubtitlePlacement(visible: Boolean, inPip: Boolean = false) {
        controlsVisible = visible
        val layout = videoLayout ?: return
        layout.post {
            val surface = layout.findViewById<android.view.SurfaceView>(org.videolan.R.id.surface_subtitles) ?: return@post
            surface.translationY = 0f
            val currentScale = SubtitleStyle.load(this@PlaybackService).scale
            val baseScale = (currentScale / 100f).coerceIn(0.5f, 3.0f)
            val scaleFactor = if (inPip) (baseScale * 0.55f).coerceIn(0.45f, 0.72f) else baseScale
            surface.pivotX = surface.width / 2f
            surface.pivotY = surface.height * 0.92f
            surface.scaleX = scaleFactor
            surface.scaleY = scaleFactor
        }
    }

    lateinit var vlc: LibVLC
        private set

    lateinit var player: MediaPlayer
        private set

    private var musicEngine: MicaMedia3MusicEngine? = null
    private var usingMusicEngine = false
    private var activeTrackId: String = ""
    private var preloadedTrackId: String? = null
    private var preloadedResolvedAtMs: Long = 0L
    private val preloadedRetried403Ids = mutableSetOf<String>()
    private val resolvedLoudnessByTrackId = LinkedHashMap<String, Float>()
    private var lastAudioSourcePref: String = "auto"

    private fun extractTrackId(item: MediaItem): String =
        extractVideoId(item).ifBlank { item.uri.trim() }

    private fun isHlsOrLiveStream(item: MediaItem): Boolean =
        item.uri.contains(".m3u8", ignoreCase = true) ||
            item.uri.contains(".mpd", ignoreCase = true) ||
            item.uri.startsWith("rtsp://", ignoreCase = true) ||
            item.sourceVideoId.startsWith("radio_", ignoreCase = true) ||
            item.sourceVideoId.startsWith("flac_", ignoreCase = true)

    private fun currentAudioSourceMode(): AudioSourceMode =
        AudioSourceMode.fromPref(Store.prefs(this).getString("audio_source_mode", "auto"))

    private fun streamMismatchesSourceMode(uri: String, mode: AudioSourceMode): Boolean {
        if (!PlaybackRules.isStreamUrl(uri)) return false
        val isSaavn = uri.contains("saavn", ignoreCase = true)
        val isYt = uri.contains("googlevideo", ignoreCase = true) || uri.contains("youtube", ignoreCase = true)
        return when (mode) {
            AudioSourceMode.YT_OPUS -> isSaavn
            AudioSourceMode.JIOSAAVN -> isYt
            AudioSourceMode.AUTO -> false
        }
    }

    private fun lazyUriForTrack(item: MediaItem): String {
        val vid = extractVideoId(item)
        return when {
            vid.startsWith("saavn_") -> vid
            vid.isNotBlank() -> "yt_$vid"
            else -> "resolve://audio/${item.title}::${item.artist}"
        }
    }

    private fun shouldUseMusicEngine(item: MediaItem): Boolean =
        item.audio &&
            !isHlsOrLiveStream(item) &&
            (PlaybackRules.isStreamUrl(item.uri) || isLazyOnlineUri(item.uri))

    private fun activeIsPlaying(): Boolean =
        if (usingMusicEngine) musicEngine?.isPlaying() == true else (::player.isInitialized && player.isPlaying)

    private fun activePosition(): Long =
        if (usingMusicEngine) musicEngine?.currentPosition() ?: 0L else nativePosition()

    private fun activeDuration(): Long =
        if (usingMusicEngine) musicEngine?.duration() ?: 0L else if (::player.isInitialized) player.length.coerceAtLeast(0L) else 0L

    private fun activeIsSeekable(): Boolean =
        if (usingMusicEngine) musicEngine?.isSeekable() == true else (::player.isInitialized && player.isSeekable)

    private fun stopInactiveEngine(forMusicEngine: Boolean) {
        if (forMusicEngine) {
            pendingPlayback = false
            Library.videoPlaybackActive.value = false
            if (::player.isInitialized) {
                runCatching { if (player.isPlaying) player.pause() }
                val fd = activeDescriptor
                activeDescriptor = null
                scope.launch(Dispatchers.IO) {
                    vlcMutex.withLock {
                        if (!released) runCatching { player.stop() }
                        runCatching { fd?.close() }
                    }
                }
            }
            usingMusicEngine = true
        } else {
            musicEngine?.clearGaplessQueue()
            musicEngine?.stop()
            preloadedTrackId = null
            preloadedResolvedAtMs = 0L
            usingMusicEngine = false
        }
    }

    private fun invalidateGaplessPreload() {
        preResolveJob?.cancel()
        preloadedTrackId = null
        preloadedResolvedAtMs = 0L
        musicEngine?.clearGaplessQueue()
    }

    private val prefChangeListener = SharedPreferences.OnSharedPreferenceChangeListener { prefs, key ->
        if (released) return@OnSharedPreferenceChangeListener
        when (key) {
            "audio_volume_leveling" -> {
                val enabled = prefs.getBoolean("audio_volume_leveling", true)
                scope.launch(Dispatchers.Main) {
                    musicEngine?.setNormalizationEnabled(enabled)
                }
            }
            "audio_source_mode" -> {
                val nextMode = prefs.getString("audio_source_mode", "auto") ?: "auto"
                if (nextMode != lastAudioSourcePref) {
                    lastAudioSourcePref = nextMode
                    scope.launch(Dispatchers.Main) {
                        invalidateGaplessPreload()
                        AudioStreamResolver.clearCache()
                        // Reset pre-populated future queue URLs so Next/gapless resolves under the new Audio Source.
                        if (queue.isNotEmpty() && index + 1 < queue.size) {
                            val resetQueue = queue.mapIndexed { idx, qItem ->
                                if (idx > index && qItem.audio && !isHlsOrLiveStream(qItem) && PlaybackRules.isStreamUrl(qItem.uri)) {
                                    qItem.copy(uri = lazyUriForTrack(qItem))
                                } else qItem
                            }
                            queue = resetQueue
                            queueItems.value = queue
                        }
                        val cur = state.value.item
                        if (usingMusicEngine && cur != null && cur.audio && !isHlsOrLiveStream(cur)) {
                            val wasPlaying = activeIsPlaying()
                            val resumePos = activePosition()
                            retried = false
                            preloadedRetried403Ids.remove(extractTrackId(cur))
                            // Preserve playWhenReady / pause state when switching Audio Source
                            openCurrent(resumePos, restore = false, autoPlay = wasPlaying, forceReResolve = true)
                        }
                    }
                }
            }
        }
    }

    private lateinit var session: MediaSessionCompat
    val mediaSessionToken: MediaSessionCompat.Token
        get() = session.sessionToken

    private lateinit var audioManager: AudioManager
    private lateinit var focus: AudioFocusRequest
    private val coroutineExceptionHandler = CoroutineExceptionHandler { _, throwable ->
        android.util.Log.e("MSPlayer", "Unhandled PlaybackService coroutine exception", throwable)
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate + coroutineExceptionHandler)
    private val vlcMutex = kotlinx.coroutines.sync.Mutex()
    private var queue = emptyList<MediaItem>()
    val queueItems = MutableStateFlow<List<MediaItem>>(emptyList())
    val shuffleEnabled = MutableStateFlow(false)
    val repeatMode = MutableStateFlow("off")
    val volumeLevel = MutableStateFlow(100)
    val volumeKeyEvent = MutableStateFlow<Pair<Long, Int>?>(null)
    private var boostedVolume = 100
    private var ducked = false
    val sleepTimerRemainingMs = MutableStateFlow<Long?>(null)
    val sleepTimerMode = MutableStateFlow("Off")
    private var sleepEndAtElapsed: Long? = null
    private var sleepStopOnEndOfTrack = false
    private var sleepFadeActive = false
    private var temporaryBaseRate: Float? = null
    private var lastTempSpeedWriteAt = 0L
    private var repeatA: Long? = null
    private var repeatB: Long? = null
    val abPoints = MutableStateFlow<Pair<Long?, Long?>>(null to null)

    fun volumePercent(): Int {
        if (boostedVolume > 100) return boostedVolume
        val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        return audioManager.getStreamVolume(AudioManager.STREAM_MUSIC) * 100 / max
    }
    fun setVolumePercent(value: Int): Int {
        if (released) return 0
        sleepFadeActive = false
        val target = value.coerceIn(0, 200)
        val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, if (target >= 100) max else kotlin.math.round(target * max / 100f).toInt(), 0)
        boostedVolume = target.coerceAtLeast(100)
        applyVolume()
        if (player.volume < boostedVolume && !ducked) { boostedVolume = 100; applyVolume() }
        return volumePercent().also { volumeLevel.value = it }
    }
    private fun effectiveVolume(): Int = if (ducked) boostedVolume / 4 else boostedVolume
    private fun applyVolume() {
        if (released || sleepFadeActive) return
        if (usingMusicEngine) {
            musicEngine?.setDuckMultiplier(if (ducked) 0.25f else 1.0f)
        } else {
            player.volume = effectiveVolume()
        }
    }
    fun cancelSleepTimer() {
        sleepEndAtElapsed = null
        sleepStopOnEndOfTrack = false
        sleepFadeActive = false
        sleepTimerRemainingMs.value = null
        sleepTimerMode.value = "Off"
        if (::player.isInitialized && !released) player.volume = effectiveVolume()
    }
    fun setSleepTimer(minutes: Int?, endOfTrack: Boolean = false) {
        if (endOfTrack) {
            sleepEndAtElapsed = null
            sleepStopOnEndOfTrack = true
            sleepFadeActive = false
            sleepTimerRemainingMs.value = null
            sleepTimerMode.value = "End of track"
            if (::player.isInitialized && !released) player.volume = effectiveVolume()
        } else if (minutes != null && minutes > 0) {
            val totalMs = minutes * 60_000L
            sleepStopOnEndOfTrack = false
            sleepFadeActive = false
            sleepEndAtElapsed = SystemClock.elapsedRealtime() + totalMs
            sleepTimerRemainingMs.value = totalMs
            sleepTimerMode.value = "${minutes}m"
            if (::player.isInitialized && !released) player.volume = effectiveVolume()
        } else {
            cancelSleepTimer()
        }
    }
    fun seekToChapter(chapterIndex: Int): Boolean {
        val marker = chapters.value.getOrNull(chapterIndex) ?: return false
        return seek(marker.startMs, fast = false)
    }
    fun nextChapter(): Boolean {
        val list = chapters.value
        if (list.isEmpty()) return false
        val pos = timeline.value.position
        val next = list.firstOrNull { it.startMs > pos + 1500L } ?: return false
        return seek(next.startMs, fast = false)
    }
    fun previousChapter(): Boolean {
        val list = chapters.value
        if (list.isEmpty()) return false
        val pos = timeline.value.position
        val prev = list.lastOrNull { it.startMs < pos - 3000L } ?: list.first()
        return seek(prev.startMs, fast = false)
    }
    fun volumeKey(up: Boolean) {
        val current = volumePercent()
        val updated = if (current > 100 || (up && current >= 100)) {
            setVolumePercent((current + if (up) 5 else -5).coerceIn(0, 200))
        } else {
            audioManager.adjustStreamVolume(AudioManager.STREAM_MUSIC, if (up) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER, 0)
            volumePercent().also { volumeLevel.value = it }
        }
        volumeKeyEvent.value = SystemClock.elapsedRealtime() to updated
    }
    private val routeCallback = object : android.media.AudioDeviceCallback() {
        override fun onAudioDevicesAdded(devices: Array<out android.media.AudioDeviceInfo>) { resetBoost() }
        override fun onAudioDevicesRemoved(devices: Array<out android.media.AudioDeviceInfo>) { resetBoost() }
    }
    private fun resetBoost() { boostedVolume = 100; sleepFadeActive = false; if (::player.isInitialized && !released) { player.volume = effectiveVolume(); volumeLevel.value = volumePercent() } }
    fun beginTemporarySpeed(): Boolean {
        if (released || !player.isPlaying) return false
        if (temporaryBaseRate == null) temporaryBaseRate = player.rate
        lastTempSpeedWriteAt = 0L
        return true
    }
    fun temporarySpeed(value: Float): Float {
        if (temporaryBaseRate == null || released) return state.value.rate
        val target = value.coerceIn(.25f, 4f)
        val delta = kotlin.math.abs(player.rate - target)
        val now = SystemClock.elapsedRealtime()
        if (delta >= 0.04f && (now - lastTempSpeedWriteAt >= 45L || delta >= 0.24f)) {
            player.rate = target
            lastTempSpeedWriteAt = now
        }
        if (kotlin.math.abs(state.value.rate - target) > 0.005f) {
            state.value = state.value.copy(rate = target)
        }
        return state.value.rate
    }
    fun endTemporarySpeed() {
        val base = temporaryBaseRate ?: return
        temporaryBaseRate = null
        lastTempSpeedWriteAt = 0L
        if (!released && kotlin.math.abs(player.rate - base) > 0.01f) {
            player.rate = base
            state.value = state.value.copy(rate = player.rate)
        }
    }
    fun setRepeat(value: String) {
        repeatMode.value = value
        Store.prefs(this).edit().putString("repeat", value).apply()
    }
    fun toggleRepeat() {
        val next = when (repeatMode.value) {
            "off" -> "all"
            "all" -> "one"
            else -> "off"
        }
        setRepeat(next)
        invalidateGaplessPreload()
        updateSession(forceState = true)
        updateNotification()
    }
    private val playedShuffleHistory = mutableSetOf<Int>()
    fun toggleShuffle() {
        shuffleEnabled.value = !shuffleEnabled.value
        playedShuffleHistory.clear()
        playedShuffleHistory.add(index)
        invalidateGaplessPreload()
        session.setShuffleMode(if (shuffleEnabled.value) PlaybackStateCompat.SHUFFLE_MODE_ALL else PlaybackStateCompat.SHUFFLE_MODE_NONE)
        updateSession(forceState = true)
        updateDynamicIsland()
        updateNotification()
    }
    val autoQueueActive = MutableStateFlow(false)
    val autoQueueLoading = MutableStateFlow(false)
    val autoQueueSeedTitle = MutableStateFlow<String?>(null)
    private var autoQueueJob: Job? = null
    private var preResolveJob: Job? = null
    private var coldStartResolveJob: Job? = null
    private var lastAutoQueueSeedKey: String? = null

    private fun isLazyOnlineUri(uri: String): Boolean =
        uri.startsWith("yt_") ||
            uri.startsWith("yt:") ||
            uri.startsWith("ytmusic:") ||
            uri.startsWith("saavn_") ||
            uri.startsWith("jiosaavn:") ||
            uri.startsWith("resolve://")

    private fun extractVideoId(item: MediaItem): String =
        item.sourceVideoId.ifBlank {
            when {
                item.uri.startsWith("yt_") -> item.uri.removePrefix("yt_")
                item.uri.startsWith("yt:") -> item.uri.removePrefix("yt:")
                item.uri.startsWith("ytmusic:") -> item.uri.removePrefix("ytmusic:")
                item.uri.startsWith("resolve://yt/") -> item.uri.removePrefix("resolve://yt/")
                item.uri.startsWith("saavn_") -> item.uri
                item.uri.startsWith("jiosaavn:") -> "saavn_${item.uri.removePrefix("jiosaavn:")}"
                else -> ""
            }
        }

    companion object {
        private const val RECENT_MEDIA_ROOT_ID = "mica_recent_root"
        @Volatile private var activeService: PlaybackService? = null
        @Volatile var isServiceRunning = false
        @Volatile var isCurrentlyPlaying = false
            private set

        fun onMedia3SessionReady() {
            val svc = activeService ?: return
            svc.scope.launch(Dispatchers.Main) {
                if (!svc.released && svc::session.isInitialized) {
                    svc.session.isActive = false
                    if (svc.state.value.item != null) {
                        svc.updateSession(forceMetadata = true, forceState = true)
                    }
                }
            }
        }
        @Volatile var liveTrackTitle: String? = null
        @Volatile var liveTrackArtist: String? = null
        @Volatile var liveTrackUri: String? = null
        @Volatile var liveTrackThumbUri: String? = null
        @Volatile var liveTrackArtwork: Bitmap? = null

        fun normalizeSongTitle(title: String): String {
            if (title.isBlank()) return ""
            var t = title.lowercase()
            // 1. Remove bracketed / parenthetical expressions
            t = t.replace(Regex("""\s*[\(\[][^()\[\]]*[\)\]]"""), " ")
            // 2. Remove common video/audio suffixes
            val suffixes = listOf(
                "- official video", "- official music video", "- official audio",
                "- video song", "- full song", "- lyric video", "- lyrical video",
                "- audio song", "- hd video", "- 4k", "- from "
            )
            for (s in suffixes) {
                val idx = t.indexOf(s)
                if (idx != -1) t = t.substring(0, idx)
            }
            // 3. Remove non-alphanumeric chars
            t = t.replace(Regex("""[^a-z0-9\s]"""), " ").replace(Regex("""\s+"""), " ").trim()
            return t
        }

        fun normalizeArtistName(artist: String): String {
            if (artist.isBlank()) return ""
            var a = artist.lowercase()
            val delimiters = listOf(",", "&", "feat.", "ft.", "feat", "ft", "|", "/")
            for (d in delimiters) {
                val idx = a.indexOf(d)
                if (idx != -1) a = a.substring(0, idx)
            }
            return a.replace(Regex("""[^a-z0-9\s]"""), " ").replace(Regex("""\s+"""), " ").trim()
        }

        fun isDuplicateTrack(titleA: String, artistA: String, titleB: String, artistB: String): Boolean {
            val normA = normalizeSongTitle(titleA)
            val normB = normalizeSongTitle(titleB)
            if (normA.isNotBlank() && normA == normB) return true
            if (normA.length >= 4 && normB.length >= 4) {
                if (normA.contains(normB) || normB.contains(normA)) {
                    val artA = normalizeArtistName(artistA)
                    val artB = normalizeArtistName(artistB)
                    if (artA.isBlank() || artB.isBlank() || artA == artB || artA.contains(artB) || artB.contains(artA)) {
                        return true
                    }
                }
            }
            return false
        }
    }

    fun appendToQueue(items: List<MediaItem>) {
        if (items.isEmpty()) return
        val currentSeed = queue.getOrNull(index)
        val existingNormalized = queue.map { normalizeSongTitle(it.title) to normalizeArtistName(it.artist) }.toMutableList()
        val existingUris = queue.map { it.uri }.toMutableSet()
        val existingVids = queue.mapNotNull { it.sourceVideoId.takeIf { v -> v.isNotBlank() } }.toMutableSet()

        val toAdd = mutableListOf<MediaItem>()
        for (candidate in items) {
            val normTitle = normalizeSongTitle(candidate.title)
            val normArtist = normalizeArtistName(candidate.artist)
            val vid = candidate.sourceVideoId

            if (currentSeed != null && isDuplicateTrack(currentSeed.title, currentSeed.artist, candidate.title, candidate.artist)) {
                continue
            }
            if (candidate.uri in existingUris || (vid.isNotBlank() && vid in existingVids)) {
                continue
            }
            val isDup = existingNormalized.any { (exTitle, exArtist) ->
                isDuplicateTrack(exTitle, exArtist, normTitle, normArtist)
            }
            if (!isDup) {
                existingNormalized.add(normTitle to normArtist)
                existingUris.add(candidate.uri)
                if (vid.isNotBlank()) existingVids.add(vid)
                toAdd.add(candidate)
            }
        }
        if (toAdd.isNotEmpty()) {
            val prevNextId = queue.getOrNull(index + 1)?.let { extractTrackId(it) }
            queue = queue + toAdd
            queueItems.value = queue
            autoQueueActive.value = true
            val newNextId = queue.getOrNull(index + 1)?.let { extractTrackId(it) }
            if (prevNextId != newNextId) invalidateGaplessPreload()
            preResolveNextTrack()
        }
    }

    fun triggerAutoQueueIfNeeded(seed: MediaItem) {
        if (!seed.audio) return
        val isOnline = PlaybackRules.isStreamUrl(seed.uri) || isLazyOnlineUri(seed.uri) || seed.sourceVideoId.isNotBlank()
        if (!isOnline) return
        val remaining = (queue.size - 1 - index).coerceAtLeast(0)
        if (remaining >= 3) return
        val seedKey = "${seed.title.lowercase().trim()}::${seed.artist.lowercase().trim()}::${extractVideoId(seed)}"
        if (lastAutoQueueSeedKey == seedKey && autoQueueLoading.value) return
        lastAutoQueueSeedKey = seedKey
        autoQueueJob?.cancel()
        autoQueueLoading.value = true
        autoQueueSeedTitle.value = seed.title
        autoQueueJob = scope.launch(Dispatchers.IO) {
            try {
                val vid = extractVideoId(seed)
                val savedLangs = Store.prefs(this@PlaybackService)
                    .getStringSet("online_languages_v1", setOf("Tamil"))
                    ?.filter { it.isNotBlank() }
                    ?.toSet()
                    ?.ifEmpty { setOf("Tamil") }
                    ?: setOf("Tamil")
                val rawSimilar = if (vid.startsWith("saavn_")) {
                    val jioRecs = JioSaavnClient.fetchSimilarSongs(vid, seed.title, seed.artist)
                    if (jioRecs.size >= 5) jioRecs
                    else (jioRecs + YtMusicClient.fetchUpNextRadio("", seed.title, seed.artist))
                        .distinctBy { it.title.lowercase().trim() }
                } else {
                    val ytRecs = YtMusicClient.fetchUpNextRadio(vid, seed.title, seed.artist)
                    if (ytRecs.size >= 5) ytRecs
                    else (ytRecs + JioSaavnClient.fetchSimilarSongs("", seed.title, seed.artist))
                        .distinctBy { it.title.lowercase().trim() }
                }
                val langTags = listOf("telugu", "hindi", "malayalam", "kannada", "punjabi", "bhojpuri", "bengali", "marathi")
                val nonPrefLangRegex = Regex("""\b(telugu|hindi|malayalam|kannada|punjabi|bhojpuri|bengali|marathi)\b""", RegexOption.IGNORE_CASE)
                val savedLangLower = savedLangs.map { it.lowercase() }.toSet()
                val seedText = "${seed.title} ${seed.artist} ${seed.folder}".lowercase()
                val allowedNonPref = langTags.filter { it in savedLangLower || nonPrefLangRegex.findAll(seedText).any { m -> m.value.lowercase() == it } }.toSet()
                val strictFiltered = rawSimilar.filter { tr ->
                    val trLang = tr.language.trim().lowercase()
                    if (trLang.isNotBlank() && trLang in langTags && trLang !in allowedNonPref) return@filter false
                    val trMeta = "${tr.title} ${tr.artist}".lowercase()
                    val taggedLangs = nonPrefLangRegex.findAll(trMeta).map { it.value.lowercase() }.toSet()
                    if (taggedLangs.any { it !in allowedNonPref }) return@filter false
                    savedLangs.any { lang -> YtMusicClient.isPreferredLanguageTrack(tr, lang) }
                }
                val similarTracks = strictFiltered.ifEmpty {
                    // Never fall back to unfiltered rawSimilar (prevents Telugu/Hindi dubs leaking into Tamil queues).
                    rawSimilar.filter { tr ->
                        val trLang = tr.language.trim().lowercase()
                        if (trLang.isNotBlank() && trLang in langTags && trLang !in allowedNonPref) return@filter false
                        val trMeta = "${tr.title} ${tr.artist}".lowercase()
                        nonPrefLangRegex.findAll(trMeta).none { it.value.lowercase() !in allowedNonPref }
                    }
                }
                android.util.Log.i("MicaAutoQueue", "seed='${seed.title}' langs=$savedLangLower raw=${rawSimilar.size} strict=${strictFiltered.size} final=${similarTracks.size}")

                val mediaItems = similarTracks.mapNotNull { t ->
                    if (isDuplicateTrack(seed.title, seed.artist, t.title, t.artist)) return@mapNotNull null
                    val lazyUri = t.directStreamUrl.takeIf { it.startsWith("http") }
                        ?: if (t.videoId.startsWith("saavn_")) t.videoId else "yt_${t.videoId}"
                    MediaItem(
                        uri = lazyUri,
                        title = t.title,
                        artist = t.artist,
                        audio = true,
                        thumbUri = t.thumbUrl,
                        sourceVideoId = t.videoId,
                    )
                }
                withContext(Dispatchers.Main) {
                    if (mediaItems.isNotEmpty()) {
                        appendToQueue(mediaItems)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            } finally {
                withContext(Dispatchers.Main) {
                    autoQueueLoading.value = false
                }
            }
        }
    }

    private fun preResolveNextTrack() {
        if (released || shuffleEnabled.value) return
        val seedItem = state.value.item ?: return
        val requestSeedTrackId = activeTrackId
        val nextIdx = index + 1
        val nextItem = queue.getOrNull(nextIdx) ?: return
        if (!nextItem.audio || isHlsOrLiveStream(nextItem)) return
        val nextTrackId = extractTrackId(nextItem)
        val nowMs = System.currentTimeMillis()
        if (preloadedTrackId == nextTrackId &&
            preloadedResolvedAtMs > 0L &&
            (nowMs - preloadedResolvedAtMs) <= MicaMedia3MusicEngine.PRELOAD_MAX_AGE_MS &&
            (!usingMusicEngine || musicEngine?.hasValidPreload(nextTrackId, nowMs) == true)
        ) {
            return
        }
        // If next item already has a direct HTTP URL matching the active Audio Source, queue it directly
        val sourceMode = currentAudioSourceMode()
        if (!isLazyOnlineUri(nextItem.uri) &&
            PlaybackRules.isStreamUrl(nextItem.uri) &&
            !streamMismatchesSourceMode(nextItem.uri, sourceMode)
        ) {
            if (usingMusicEngine && shouldUseMusicEngine(seedItem)) {
                val loudDb = resolvedLoudnessByTrackId[nextTrackId]
                musicEngine?.queueNextGapless(
                    nextStreamUrl = nextItem.uri,
                    trackId = nextTrackId,
                    trackLoudnessDb = loudDb,
                    userAgent = nextItem.streamUserAgent,
                    resolvedAtMs = nowMs,
                )
                preloadedTrackId = nextTrackId
                preloadedResolvedAtMs = nowMs
            }
            return
        }
        preResolveJob?.cancel()
        preResolveJob = scope.launch(Dispatchers.IO) {
            try {
                val vid = extractVideoId(nextItem)
                val resolved = AudioStreamResolver.resolveBestStream(
                    title = nextItem.title,
                    artist = nextItem.artist,
                    ytVideoId = vid,
                    rawThumbUrl = nextItem.thumbUri ?: "",
                    directStreamUrl = "",
                    context = this@PlaybackService,
                )
                if (resolved != null && resolved.streamUrl.isNotBlank()) {
                    withContext(Dispatchers.Main) {
                        if (released || activeTrackId != requestSeedTrackId) return@withContext
                        val currentAtIdx = queue.getOrNull(nextIdx)
                        if (currentAtIdx != null && extractTrackId(currentAtIdx) == nextTrackId) {
                            resolved.loudnessDb?.let { resolvedLoudnessByTrackId[nextTrackId] = it }
                            val updated = currentAtIdx.copy(
                                uri = resolved.streamUrl,
                                thumbUri = resolved.hdThumbUrl.ifBlank { currentAtIdx.thumbUri ?: "" },
                                streamUserAgent = resolved.userAgent,
                            )
                            val mutable = queue.toMutableList()
                            mutable[nextIdx] = updated
                            queue = mutable
                            queueItems.value = queue
                            if (usingMusicEngine && shouldUseMusicEngine(seedItem)) {
                                musicEngine?.queueNextGapless(
                                    nextStreamUrl = resolved.streamUrl,
                                    trackId = nextTrackId,
                                    trackLoudnessDb = resolved.loudnessDb,
                                    userAgent = resolved.userAgent,
                                    resolvedAtMs = resolved.resolvedAtMs,
                                )
                                preloadedTrackId = nextTrackId
                                preloadedResolvedAtMs = resolved.resolvedAtMs
                            }
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {}
        }
    }

    fun playQueueItem(item: MediaItem) {
        val next = queue.indexOfFirst {
            it.uri == item.uri || (item.sourceVideoId.isNotBlank() && it.sourceVideoId == item.sourceVideoId)
        }
        if (next >= 0) {
            savePosition()
            invalidateGaplessPreload()
            index = next
            retried = false
            openCurrent(null)
        }
    }
    fun markAB() {
        val time = player.time.coerceAtLeast(0)
        val a = repeatA
        when {
            a == null -> repeatA = time
            repeatB == null && time > a + 500 -> repeatB = time
            else -> { repeatA = null; repeatB = null }
        }
        abPoints.value = repeatA to repeatB
    }
    val queueIndex = MutableStateFlow(0)
    private var index = 0
        set(value) {
            field = value
            queueIndex.value = value
        }
    private var retried = false
    var finished = false
    private var decoderMode = "Auto"
    private var metadataDimensions: Pair<Int, Int>? = null
    private var resumeAnchor: Long? = null
    private var seekTarget: Long? = null
    private var seekStarted = 0L
    private var seekOrigin = 0L
    private var seekCorrection: Job? = null
    private var dimensionProbe: Job? = null
    private var trackPlayStartTime = 0L

    private fun clearSeek() { seekTarget = null; seekStarted = 0L; seekCorrection?.cancel(); seekCorrection = null }
    private fun nativePosition(): Long {
        val time = player.time.coerceAtLeast(0)
        val target = seekTarget
        if (target != null) {
            val elapsed = SystemClock.elapsedRealtime() - seekStarted
            val settledByTime = elapsed > 150 && (kotlin.math.abs(time - seekOrigin) > 500 || kotlin.math.abs(time - target) <= 1500)
            val maxWaitMs = if (player.isPlaying) 1800L else 4000L
            if (settledByTime || elapsed > maxWaitMs) {
                diagnostics.event("seek-settled target=$target actual=$time elapsedMs=$elapsed")
                clearSeek()
            } else return target
        }
        return time.let { if (it > 0) { resumeAnchor = null; it } else resumeAnchor ?: it }
    }
    private var focusHeld = false
    private var sessionMediaKey: String? = null
    private var sessionTitle: String? = null
    private var sessionArtist: String? = null
    private var sessionDuration = -1L
    private var sessionArtKey: String? = null
    private var sessionArtIdentity: String = "none"
    private var sessionArtworkBitmap: Bitmap? = null
    private var sessionArtworkColor: Int = android.graphics.Color.rgb(12, 24, 42)
    private var artworkJob: Job? = null
    private var notifSyncJob: Job? = null
    private var bufferingWatchdog: Job? = null
    private var lastIslandTickAt = 0L
    private var lastWidgetTickAt = 0L
    private var currentTrackLiked = false
    val isCurrentTrackLiked = MutableStateFlow(false)
    private var likedTrackUri: String? = null
    private var appInForeground = true
    private lateinit var dynamicIsland: DynamicIslandController
    private var sessionStatus = -1
    private var sessionRate = -1f
    private var sessionSentAt = 0L
    private var sessionPosition = -1L
    private var resumeOnFocus = false
    private var ticker: Job? = null
    private var opening: Job? = null
    private var demuxJob: Job? = null
    private var currentContainerInfo = ContainerDemuxer.ContainerInfo()
    private var activeDescriptor: android.os.ParcelFileDescriptor? = null
    private var videoAttached = false
    private var requestedPause = false
    private var pendingPlayback = false
    private var videoLayout: org.videolan.libvlc.util.VLCVideoLayout? = null
    private var pendingStyleRestore: PlayerState? = null
    private var pendingStyleTracks: PlayerState? = null
    private val externalSubtitles = mutableListOf<String>()

    private var surfaceSuspended = false
    private var wasVideoEnabledBeforeStop = false
    @Volatile private var lastVoutCount = 0
    private var voutWatchdogJob: Job? = null
    private var surfaceHolderCallback: android.view.SurfaceHolder.Callback? = null
    private var pendingSurfaceView: android.view.SurfaceView? = null

    private fun startVoutWatchdog() {
        voutWatchdogJob?.cancel()
        if (released || surfaceSuspended || state.value.item?.audio != false || !player.isPlaying) return
        val layout = videoLayout ?: return
        voutWatchdogJob = scope.launch {
            delay(800L)
            if (
                released ||
                surfaceSuspended ||
                state.value.item?.audio != false ||
                lastVoutCount > 0 ||
                !player.isPlaying
            ) return@launch
            withContext(Dispatchers.Main) {
                if (released || surfaceSuspended || lastVoutCount > 0) return@withContext
                val resumePos = nativePosition()
                val shouldPlay = player.isPlaying || !requestedPause
                val useTex = Store.prefs(this@PlaybackService).getBoolean("use_texture_view", false)
                runCatching {
                    player.stop()
                    if (player.vlcVout.areViewsAttached()) player.detachViews()
                    player.attachViews(layout, null, true, useTex)
                    if (layout.width > 0 && layout.height > 0) {
                        player.vlcVout.setWindowSize(layout.width, layout.height)
                    }
                    player.updateVideoSurfaces()
                    enforceCenterGravity(layout)
                    if (shouldPlay) player.play()
                    if (resumePos > 0L) player.setTime(resumePos, false)
                    wasVideoEnabledBeforeStop = false
                }
            }
        }
    }

    private fun clearSurfaceCallback() {
        val cb = surfaceHolderCallback
        val sv = pendingSurfaceView
        if (cb != null && sv != null) {
            runCatching { sv.holder?.removeCallback(cb) }
        }
        surfaceHolderCallback = null
        pendingSurfaceView = null
    }

    /** The app left the screen: cleanly disable MediaCodec video track BEFORE releasing the surface while audio keeps playing. */
    fun suspendVideoSurface() {
        if (released || !videoAttached || surfaceSuspended) return
        clearSurfaceCallback()
        voutWatchdogJob?.cancel()
        surfaceSuspended = true
        wasVideoEnabledBeforeStop = state.value.item?.audio == false && player.videoTrack >= 0
        if (wasVideoEnabledBeforeStop) {
            runCatching { player.setVideoTrackEnabled(false) }
        }
        player.detachViews()
    }

    /** The app is visible again: wait for a valid Surface if needed and attach cleanly so video never stays black. */
    fun resumeVideoSurface() {
        if (released || !surfaceSuspended) return
        surfaceSuspended = false
        clearSurfaceCallback()
        val layout = videoLayout ?: return
        val useTexture = Store.prefs(this@PlaybackService).getBoolean("use_texture_view", false)
        val textureView = if (useTexture) {
            layout.findViewById<android.view.TextureView>(org.videolan.R.id.texture_video)
        } else null
        val videoSurface = layout.findViewById<android.view.SurfaceView>(org.videolan.R.id.surface_video)

        fun performAttachAndRedraw() {
            if (released || surfaceSuspended) return
            val shouldReenableVideo = wasVideoEnabledBeforeStop || (state.value.item?.audio == false && player.videoTrack >= 0)
            if (runCatching { player.vlcVout.areViewsAttached() }.getOrDefault(false)) {
                runCatching { player.detachViews() }
            }
            player.attachViews(layout, null, true, useTexture)
            if (layout.width > 0 && layout.height > 0) {
                runCatching { player.vlcVout.setWindowSize(layout.width, layout.height) }
            }
            runCatching { player.updateVideoSurfaces() }
            enforceCenterGravity(layout)
            layout.findViewById<android.view.SurfaceView>(org.videolan.R.id.surface_subtitles)?.apply {
                setZOrderMediaOverlay(true)
                holder.setFormat(android.graphics.PixelFormat.TRANSLUCENT)
            }
            videoAttached = true
            layout.post {
                if (!released && !surfaceSuspended) {
                    if (layout.width > 0 && layout.height > 0) {
                        runCatching { player.vlcVout.setWindowSize(layout.width, layout.height) }
                    }
                    runCatching { player.updateVideoSurfaces() }
                    enforceCenterGravity(layout)
                    setAspectMode(aspectMode.value, persistFolder = false)
                    updateSubtitlePlacement(controlsVisible)
                    // Re-enabling video track forces LibVLC to spin up a fresh MediaCodec on the new surface
                    if (shouldReenableVideo && state.value.item?.audio == false) {
                        runCatching { player.setVideoTrackEnabled(true) }
                        wasVideoEnabledBeforeStop = false
                    }
                    val resumePos = nativePosition()
                    if (player.length > 0 && player.isSeekable && resumePos > 0L) {
                        runCatching { player.setTime((resumePos - 50L).coerceAtLeast(0L), false) }
                    }
                }
            }
            scope.launch {
                delay(240)
                if (!released && !surfaceSuspended && videoAttached && state.value.item?.audio == false) {
                    if (layout.width > 0 && layout.height > 0) {
                        runCatching { player.vlcVout.setWindowSize(layout.width, layout.height) }
                    }
                    runCatching { player.updateVideoSurfaces() }
                    enforceCenterGravity(layout)
                    if (player.length > 0 && player.isSeekable && !player.isPlaying) {
                        player.setTime(nativePosition(), false)
                    }
                    setAspectMode(aspectMode.value, persistFolder = false)
                    updateSubtitlePlacement(controlsVisible)
                }
            }
        }

        if (useTexture) {
            if (textureView == null || textureView.isAvailable) {
                performAttachAndRedraw()
            } else {
                // Wait for RenderThread to allocate SurfaceTexture after screen-on,
                // then release listener so LibVLC's AWindow owns it cleanly.
                textureView.surfaceTextureListener = object : android.view.TextureView.SurfaceTextureListener {
                    override fun onSurfaceTextureAvailable(
                        surface: android.graphics.SurfaceTexture,
                        width: Int,
                        height: Int,
                    ) {
                        textureView.surfaceTextureListener = null
                        performAttachAndRedraw()
                    }
                    override fun onSurfaceTextureSizeChanged(
                        surface: android.graphics.SurfaceTexture,
                        width: Int,
                        height: Int,
                    ) = Unit
                    override fun onSurfaceTextureDestroyed(
                        surface: android.graphics.SurfaceTexture,
                    ): Boolean = true
                    override fun onSurfaceTextureUpdated(
                        surface: android.graphics.SurfaceTexture,
                    ) = Unit
                }
            }
            return
        }

        val holder = videoSurface?.holder
        if (holder == null) {
            // Safety fallback: never leave the video permanently detached if SurfaceView isn't inflated
            performAttachAndRedraw()
            return
        }
        val cb = object : android.view.SurfaceHolder.Callback {
            override fun surfaceCreated(h: android.view.SurfaceHolder) {
                layout.post { performAttachAndRedraw() }
            }
            override fun surfaceChanged(h: android.view.SurfaceHolder, format: Int, width: Int, height: Int) {
                if (width > 0 && height > 0) {
                    runCatching {
                        player.vlcVout.setWindowSize(width, height)
                        enforceCenterGravity(layout)
                    }
                }
            }
            override fun surfaceDestroyed(h: android.view.SurfaceHolder) {}
        }
        pendingSurfaceView = videoSurface
        surfaceHolderCallback = cb
        holder.addCallback(cb)
        if (holder.surface?.isValid == true) {
            performAttachAndRedraw()
        }
    }

    fun enforceCenterGravity(layout: org.videolan.libvlc.util.VLCVideoLayout?) {
        val l = layout ?: return
        try {
            l.foregroundGravity = android.view.Gravity.CENTER
            val frame = l.findViewById<android.widget.FrameLayout>(org.videolan.R.id.player_surface_frame)
            frame?.let { f ->
                val lp = f.layoutParams as? android.widget.FrameLayout.LayoutParams
                if (lp != null) {
                    if (lp.gravity != android.view.Gravity.CENTER) {
                        lp.gravity = android.view.Gravity.CENTER
                        f.layoutParams = lp
                    }
                } else {
                    f.layoutParams = android.widget.FrameLayout.LayoutParams(
                        f.layoutParams?.width ?: android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                        f.layoutParams?.height ?: android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                        android.view.Gravity.CENTER,
                    )
                }
            }
            val videoSurface = l.findViewById<android.view.View>(org.videolan.R.id.surface_video)
                ?: l.findViewById<android.view.View>(org.videolan.R.id.texture_video)
            videoSurface?.let { v ->
                val lp = v.layoutParams as? android.widget.FrameLayout.LayoutParams
                if (lp != null) {
                    if (lp.gravity != android.view.Gravity.CENTER) {
                        lp.gravity = android.view.Gravity.CENTER
                        v.layoutParams = lp
                    }
                } else {
                    v.layoutParams = android.widget.FrameLayout.LayoutParams(
                        v.layoutParams?.width ?: android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                        v.layoutParams?.height ?: android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                        android.view.Gravity.CENTER,
                    )
                }
            }
        } catch (_: Exception) {}
    }

    private fun applyHighRefreshPresentation(layout: org.videolan.libvlc.util.VLCVideoLayout?) {
        val l = layout ?: return
        val videoSurface = l.findViewById<android.view.SurfaceView>(org.videolan.R.id.surface_video)
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R && videoSurface != null) {
            runCatching {
                val wm = getSystemService(android.content.Context.WINDOW_SERVICE) as? android.view.WindowManager
                val maxRate = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
                    val d = runCatching { display }.getOrNull() ?: @Suppress("DEPRECATION") wm?.defaultDisplay
                    d?.supportedModes?.maxOfOrNull { it.refreshRate } ?: 120.0f
                } else {
                    120.0f
                }
                val highRefresh = Store.prefs(this).getBoolean("enable_high_refresh_rate", false)
                val targetFps = if (highRefresh && maxRate >= 118.0f) maxRate else 60.0f
                activeDisplayFps.value = targetFps.toInt()
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
                    videoSurface.holder.surface?.setFrameRate(
                        targetFps,
                        android.view.Surface.FRAME_RATE_COMPATIBILITY_DEFAULT,
                        android.view.Surface.CHANGE_FRAME_RATE_ALWAYS,
                    )
                } else {
                    videoSurface.holder.surface?.setFrameRate(
                        targetFps,
                        android.view.Surface.FRAME_RATE_COMPATIBILITY_DEFAULT,
                    )
                }
            }
        }
    }

    fun refreshVideoLayoutAfterPip() {
        val layout = videoLayout ?: return
        if (released) return
        if (surfaceSuspended) {
            resumeVideoSurface()
            return
        }
        val doRefresh = Runnable {
            if (!released && !surfaceSuspended) {
                player.setUseOrientationFromBounds(true)
                if (layout.width > 0 && layout.height > 0) {
                    runCatching { player.vlcVout.setWindowSize(layout.width, layout.height) }
                }
                runCatching { player.updateVideoSurfaces() }
                enforceCenterGravity(layout)
                setAspectMode(aspectMode.value, persistFolder = false)
                updateSubtitlePlacement(controlsVisible)
                layout.requestLayout()
            }
        }
        layout.post(doRefresh)
        layout.postDelayed(doRefresh, 60L)
        layout.postDelayed(doRefresh, 150L)
        layout.postDelayed(doRefresh, 300L)
        layout.postDelayed(doRefresh, 600L)
    }

    fun attachVideo(layout: org.videolan.libvlc.util.VLCVideoLayout) {
        if (released) return
        videoLayout = layout
        surfaceSuspended = false
        player.setUseOrientationFromBounds(true)
        val useTexture = Store.prefs(this).getBoolean("use_texture_view", false)
        player.attachViews(layout, null, true, useTexture)
        startVoutWatchdog()
        enforceCenterGravity(layout)
        applyHighRefreshPresentation(layout)
        layout.findViewById<android.view.SurfaceView>(org.videolan.R.id.surface_subtitles)?.apply {
            setZOrderMediaOverlay(true)
            holder.setFormat(android.graphics.PixelFormat.TRANSLUCENT)
            val currentScale = SubtitleStyle.load(this@PlaybackService).scale
            val scaleFactor = (currentScale / 100f).coerceIn(0.5f, 3.0f)
            pivotX = width / 2f
            pivotY = height * 0.92f
            scaleX = scaleFactor
            scaleY = scaleFactor
            addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> updateSubtitlePlacement(controlsVisible) }
        }
        videoAttached = true
        layout.addOnLayoutChangeListener { _, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom ->
            if (right - left != oldRight - oldLeft || bottom - top != oldBottom - oldTop) {
                if (right - left > 0 && bottom - top > 0) {
                    player.setUseOrientationFromBounds(true)
                    runCatching { player.vlcVout.setWindowSize(right - left, bottom - top) }
                    runCatching { player.updateVideoSurfaces() }
                }
            }
            enforceCenterGravity(layout)
            updateSubtitlePlacement(controlsVisible)
        }
        setAspectMode(aspectMode.value, persistFolder = false)
        updateSubtitlePlacement(controlsVisible)
        refreshVideoLayoutAfterPip()
        if (pendingPlayback) {
            pendingPlayback = false
            if (requestFocus()) player.play()
        }
    }

    fun detachVideo(layout: org.videolan.libvlc.util.VLCVideoLayout? = null) {
        if (layout != null && videoLayout != null && videoLayout !== layout) return
        clearSurfaceCallback()
        videoAttached = false
        surfaceSuspended = false
        Library.videoPlaybackActive.value = false
        videoLayout = null
        if (!released) player.detachViews()
    }

    private val noisy =
        object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                pause()
            }
        }
    private val screenOffReceiver =
        object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                if (intent?.action != Intent.ACTION_SCREEN_OFF) return
                val item = state.value.item ?: return
                // Stop ONLY local video on screen-off BEFORE Surface destruction; Music Player keeps playing.
                if (!item.audio && !PlaybackRules.isStreamUrl(item.uri) && player.isPlaying) {
                    saveFinalPosition()
                    pause()
                }
            }
        }
    private val focusListener =
        AudioManager.OnAudioFocusChangeListener { change ->
            if (released) return@OnAudioFocusChangeListener
            when (change) {
                AudioManager.AUDIOFOCUS_LOSS -> {
                    resumeOnFocus = false
                    pause()
                    focusHeld = false
                }
                AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                    resumeOnFocus = activeIsPlaying()
                    pause(false)
                }
                AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> { ducked = true; endTemporarySpeed(); applyVolume() }
                AudioManager.AUDIOFOCUS_GAIN -> {
                    ducked = false
                    applyVolume()
                    if (resumeOnFocus) {
                        resumeOnFocus = false
                        play()
                    }
                }
            }
        }

    override fun onCreate() {
        super.onCreate()
        activeService = this
        isServiceRunning = true
        app.mica.config.MicaRemoteConfig.initFromCache(this)
        val nm = getSystemService(NotificationManager::class.java)
        val playbackChannel = NotificationChannel("playback", "Media Playback", NotificationManager.IMPORTANCE_LOW).apply {
            lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
            setShowBadge(false)
            setSound(null, null)
            enableLights(false)
            enableVibration(false)
        }
        nm.createNotificationChannel(playbackChannel)
        // Always clear any legacy second capsule notification so only one clean media card shows
        nm.cancel(11)
        if (Build.VERSION.SDK_INT >= 26) {
            runCatching { nm.deleteNotificationChannel("live_island") }
        }
        dynamicIsland = DynamicIslandController(
            this,
            object : DynamicIslandController.Callbacks {
                override fun onPlayPause() = toggle()
                override fun onNext() = next()
                override fun onPrevious() = previous()
                override fun onSeekTo(positionMs: Long) { seek(positionMs) }
                override fun onToggleLike() = toggleCurrentTrackLike()
                override fun onToggleShuffle() {
                    toggleShuffle()
                    updateSession(forceState = true)
                    updateDynamicIsland()
                }
                override fun onOpenApp() {
                    runCatching {
                        startActivity(
                            Intent(this@PlaybackService, MainActivity::class.java)
                                .putExtra("show_player", true)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                        )
                    }
                }
            },
        )
        val initialEffects = AudioEffectSettings.load(this)
        effectSettings.value = initialEffects
        vlc = createVlc(initialEffects)
        player = MediaPlayer(vlc).apply { setUseOrientationFromBounds(true) }
        val prefs = Store.prefs(this)
        lastAudioSourcePref = prefs.getString("audio_source_mode", "auto") ?: "auto"
        prefs.registerOnSharedPreferenceChangeListener(prefChangeListener)
        musicEngine = MicaMedia3MusicEngine(
            context = this,
            callbacks = object : MicaMedia3MusicEngine.Callbacks {
                override fun onPlayingChanged(playing: Boolean) {
                    if (released || !usingMusicEngine) return
                    updateQuickTileState(playing)
                    if (playing) {
                        acquirePlaybackWakeLock()
                        bufferingWatchdog?.cancel()
                    } else {
                        releasePlaybackWakeLock()
                    }
                    state.value = state.value.copy(
                        playing = playing,
                        buffering = if (playing) false else state.value.buffering,
                        error = if (playing) null else state.value.error,
                    )
                    updateSession(forceState = true)
                    updateNotification()
                }

                override fun onBufferingChanged(buffering: Boolean) {
                    if (released || !usingMusicEngine || requestedPause) return
                    if (state.value.buffering != buffering) {
                        state.value = state.value.copy(buffering = buffering)
                        updateSession(forceState = true)
                    }
                }

                override fun onMediaItemTransition(mediaId: String?, reason: Int) {
                    if (released || !usingMusicEngine || reason != androidx.media3.common.Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) return
                    val matchedIdx = if (!mediaId.isNullOrBlank()) {
                        queue.indexOfFirst { extractTrackId(it) == mediaId }
                    } else -1
                    val nextIdx = if (matchedIdx >= 0) matchedIdx else (index + 1)
                    val nextItem = queue.getOrNull(nextIdx) ?: return
                    if (sleepStopOnEndOfTrack) {
                        cancelSleepTimer()
                        musicEngine?.pause()
                        state.value = state.value.copy(playing = false, position = state.value.duration)
                        timeline.value = PlaybackTimeline(state.value.duration, state.value.duration, state.value.seekable)
                        updateNotification()
                        abandonFocus()
                        stopForeground(STOP_FOREGROUND_DETACH)
                        return
                    }
                    savePosition(true)
                    index = nextIdx
                    activeTrackId = extractTrackId(nextItem)
                    preloadedTrackId = null
                    preloadedResolvedAtMs = 0L
                    retried = false
                    finished = false
                    trackPlayStartTime = SystemClock.elapsedRealtime()
                    val dur = activeDuration().takeIf { it > 0L } ?: nextItem.duration
                    state.value = PlayerState(
                        item = nextItem,
                        playing = musicEngine?.isPlaying() == true,
                        buffering = false,
                        position = 0L,
                        duration = dur,
                        seekable = activeIsSeekable(),
                        decoder = "Media3",
                    )
                    timeline.value = PlaybackTimeline(0L, dur, state.value.seekable)
                    LastPlaybackStore.save(applicationContext, nextItem, 0L)
                    scope.launch(Dispatchers.IO) {
                        val historyTitle = if (nextItem.artist.isNotBlank()) "${nextItem.title} • ${nextItem.artist}" else nextItem.title
                        Store.db(this@PlaybackService).dao().save(SavedMedia().apply {
                            this.uri = nextItem.uri
                            this.title = historyTitle
                            this.position = 0L
                            this.updated = System.currentTimeMillis()
                            this.watched = false
                        })
                    }
                    loadNotificationArtwork(nextItem)
                    updateSession(forceMetadata = true, forceState = true)
                    updateNotification()
                    triggerAutoQueueIfNeeded(nextItem)
                }

                override fun onEnded() {
                    if (released || !usingMusicEngine) return
                    updateQuickTileState(false)
                    val durMs = activeDuration().takeIf { it > 0L } ?: state.value.duration
                    if (durMs > 0L) {
                        state.value = state.value.copy(position = durMs, duration = durMs)
                        timeline.value = PlaybackTimeline(durMs, durMs, state.value.seekable)
                    }
                    finished = true
                    savePosition(true)
                    if (sleepStopOnEndOfTrack) {
                        cancelSleepTimer()
                        state.value = state.value.copy(playing = false, position = durMs)
                        updateNotification()
                        abandonFocus()
                        stopForeground(STOP_FOREGROUND_DETACH)
                        return
                    }
                    val mode = repeatMode.value.ifBlank {
                        Store.prefs(this@PlaybackService).getString("repeat", "off") ?: "off"
                    }
                    if (shuffleEnabled.value && queue.size > 1 && mode != "one") {
                        next()
                        return
                    }
                    when (mode) {
                        "one" -> {
                            retried = false
                            openCurrent(0L, restore = false, autoPlay = true)
                        }
                        "all" -> {
                            index = (index + 1) % queue.size.coerceAtLeast(1)
                            retried = false
                            openCurrent(0L, restore = false, autoPlay = true)
                        }
                        else -> if (index + 1 < queue.size) {
                            index++
                            retried = false
                            openCurrent(0L, restore = false, autoPlay = true)
                        } else {
                            state.value = state.value.copy(playing = false, position = durMs)
                            updateNotification()
                            abandonFocus()
                            stopForeground(STOP_FOREGROUND_DETACH)
                        }
                    }
                }

                override fun onAudioFormatChanged(info: MicaMedia3MusicEngine.ActiveAudioFormatInfo?) {
                    if (released || !usingMusicEngine) return
                    state.value = state.value.copy(audioFormatRevision = state.value.audioFormatRevision + 1)
                }

                override fun onError(mediaId: String?, isHttp403: Boolean, error: androidx.media3.common.PlaybackException) {
                    if (released || !usingMusicEngine) return
                    updateQuickTileState(false)
                    val currentItem = state.value.item ?: return
                    val tid = extractTrackId(currentItem)
                    if (isHttp403 && tid !in preloadedRetried403Ids) {
                        preloadedRetried403Ids.add(tid)
                        android.util.Log.w("MSPlayer", "HTTP 403 on Media3 stream (possible Wi-Fi/4G IP switch) — evicting & re-resolving once for ${currentItem.title}")
                        AudioStreamResolver.invalidate(currentItem.title, currentItem.artist, extractVideoId(currentItem))
                        invalidateGaplessPreload()
                        val resumePos = activePosition()
                        openCurrent(resumePos, restore = false, autoPlay = !requestedPause, forceReResolve = true)
                        return
                    }
                    AudioStreamResolver.invalidate(currentItem.title, currentItem.artist, extractVideoId(currentItem))
                    if (!retried) {
                        handleOnlineAudioFallback(currentItem)
                    } else {
                        val pos = activePosition()
                        state.value = state.value.copy(
                            playing = false,
                            buffering = false,
                            error = "Connection interrupted — tap Play to retry",
                        )
                        timeline.value = PlaybackTimeline(pos, state.value.duration, state.value.seekable)
                        updateSession(forceState = true)
                        updateNotification()
                    }
                }
            },
        )
        audioManager = getSystemService(AudioManager::class.java)
        audioManager.registerAudioDeviceCallback(routeCallback, Handler(Looper.getMainLooper()))
        repeatMode.value = Store.prefs(this).getString("repeat", "off") ?: "off"
        userPausedAudio = Store.prefs(this).getBoolean("user_paused_audio", false)
        val mediaAudioAttributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
            .build()
        focus =
            AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(mediaAudioAttributes)
                .setOnAudioFocusChangeListener(focusListener)
                .build()
        // Do NOT register the legacy MediaButtonReceiver PendingIntent here —
        // let Media3's MicaMediaLibraryService own Last MediaButtonReceiver / resumption on Android 17 / OriginOS 7.
        session = MediaSessionCompat(this, "MICA")
        session.setFlags(
            MediaSessionCompat.FLAG_HANDLES_TRANSPORT_CONTROLS
        )
        session.setPlaybackToLocal(AudioManager.STREAM_MUSIC)
        // Single-session Media3 consolidation: do NOT publish legacy MediaSessionCompat token
        // or activate it — MicaMediaLibraryService is the sole active session owner.
        runCatching { startService(Intent(this, MicaMediaLibraryService::class.java)) }
        val openActivityIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).putExtra("show_player", true),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        session.setSessionActivity(openActivityIntent)
        session.setCallback(
            object : MediaSessionCompat.Callback() {
                override fun onPlay() {
                    if (state.value.item == null) ensureForegroundForColdStart()
                    play()
                }

                override fun onPlayFromMediaId(mediaId: String?, extras: Bundle?) {
                    if (state.value.item == null) ensureForegroundForColdStart()
                    play()
                }

                override fun onPause() = pause()

                override fun onStop() = stopPlayback()

                override fun onSeekTo(pos: Long) { seek(pos) }

                override fun onSkipToNext() = next()

                override fun onSkipToPrevious() = previous()

                override fun onSetShuffleMode(shuffleMode: Int) {
                    val enabled = shuffleMode != PlaybackStateCompat.SHUFFLE_MODE_NONE
                    shuffleEnabled.value = enabled
                    session.setShuffleMode(if (enabled) PlaybackStateCompat.SHUFFLE_MODE_ALL else PlaybackStateCompat.SHUFFLE_MODE_NONE)
                    updateSession(forceState = true)
                    updateDynamicIsland()
                    updateNotification()
                }

                override fun onSetRepeatMode(newRepeatMode: Int) {
                    val modeStr = when (newRepeatMode) {
                        PlaybackStateCompat.REPEAT_MODE_ONE -> "one"
                        PlaybackStateCompat.REPEAT_MODE_ALL -> "all"
                        else -> "off"
                    }
                    repeatMode.value = modeStr
                    session.setRepeatMode(newRepeatMode)
                    updateSession(forceState = true)
                    updateDynamicIsland()
                    updateNotification()
                }

                override fun onCustomAction(action: String?, extras: Bundle?) {
                    when (action) {
                        "toggle_like" -> toggleCurrentTrackLike()
                        "toggle_shuffle", "toggle_repeat" -> {
                            val nextRepeat = !shuffleEnabled.value
                            toggleShuffle()
                            if (nextRepeat) {
                                setRepeat("all")
                            } else {
                                setRepeat("off")
                            }
                            updateSession(forceState = true)
                            scheduleMediaNotificationSync()
                        }
                    }
                }
            }
        )
        // Keep legacy MediaSessionCompat inactive so only Media3's MicaMediaLibraryService is registered.
        session.isActive = false
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(
                noisy,
                IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),
                RECEIVER_NOT_EXPORTED,
            )
            registerReceiver(
                screenOffReceiver,
                IntentFilter(Intent.ACTION_SCREEN_OFF),
                RECEIVER_NOT_EXPORTED,
            )
        } else {
            @Suppress("DEPRECATION")
            registerReceiver(noisy, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY))
            @Suppress("DEPRECATION")
            registerReceiver(screenOffReceiver, IntentFilter(Intent.ACTION_SCREEN_OFF))
        }
        bindPlayerEvents()
        audioEffects.apply(player, initialEffects)
        diagnostics.enabled = Store.prefs(this).getBoolean("diagnostics", false)
        ticker =
            scope.launch {
                var lastTimelineAt = 0L
                var lastDiagAt = 0L
                var lastSaveAt = SystemClock.elapsedRealtime()
                while (isActive) {
                    val hasSubOverlay = !usingMusicEngine && (selectedSubTracks.isNotEmpty() || parsedCues.isNotEmpty() || legacyFolderCues.isNotEmpty())
                    val isPlayingNow = activeIsPlaying()
                    delay(if (hasSubOverlay && isPlayingNow) 16L else 48L)
                    val now = SystemClock.elapsedRealtime()
                    val sleepEndAt = sleepEndAtElapsed
                    if (sleepEndAt != null) {
                        val rem = sleepEndAt - now
                        if (rem <= 0L) {
                            cancelSleepTimer()
                            if (activeIsPlaying()) pause()
                        } else {
                            if (rem <= 5000L && activeIsPlaying()) {
                                sleepFadeActive = true
                                val frac = (rem / 5000f).coerceIn(0f, 1f)
                                if (usingMusicEngine) {
                                    musicEngine?.setSleepFadeMultiplier(frac)
                                } else {
                                    player.volume = kotlin.math.round(effectiveVolume() * frac).toInt().coerceAtLeast(0)
                                }
                            }
                            if (now - lastTimelineAt >= 450L) {
                                sleepTimerRemainingMs.value = rem
                            }
                        }
                    }
                    if (state.value.item != null && !finished) {
                        val posNow = activePosition()
                        // A-B repeat is checked on every tick, not the slower timeline update.
                        if (!usingMusicEngine && activeIsPlaying()) PlaybackRules.abLoopTarget(posNow, repeatA, repeatB)?.let { seek(it, false) }
                        if (hasSubOverlay) {
                            updateSubtitleTextAt(posNow)
                        } else if (activeSubtitleText.value != null || dualSubtitleLines.value.primary != null || dualSubtitleLines.value.secondary != null) {
                            activeSubtitleText.value = null
                            dualSubtitleLines.value = SubtitleOverlayLines()
                        }
                        if (now - lastTimelineAt >= 250L) {
                            lastTimelineAt = now
                            if (!usingMusicEngine && state.value.videoWidth == 0 && state.value.item?.audio == false) {
                                player.currentVideoTrack?.let { video ->
                                    val dimensions = metadataDimensions ?: PlaybackRules.displayDimensions(video.width, video.height, video.orientation, video.sarNum, video.sarDen)
                                    if (dimensions.first > 0 && dimensions.second > 0) {
                                        state.value = state.value.copy(videoWidth = dimensions.first, videoHeight = dimensions.second)
                                    }
                                }
                            }
                            val durNow = activeDuration()
                            state.value =
                                state.value.copy(
                                    position = posNow,
                                    duration = durNow,
                                    seekable = activeIsSeekable(),
                                )
                            timeline.value = PlaybackTimeline(state.value.position, state.value.duration, state.value.seekable, seekTarget != null)
                            Library.videoPlaybackActive.value = !usingMusicEngine && videoAttached && state.value.item?.audio == false
                            if (usingMusicEngine && durNow > 10_000L && durNow - posNow <= 20_000L) {
                                preResolveNextTrack()
                            }
                            updateSession()
                            if (!appInForeground && state.value.item?.audio == true && now - lastIslandTickAt >= 500L) {
                                lastIslandTickAt = now
                                updateDynamicIsland()
                            }
                            if (state.value.item?.audio == true && state.value.playing && now - lastWidgetTickAt >= 950L) {
                                lastWidgetTickAt = now
                                MicaMusicWidgetProvider.updateTimeline(this@PlaybackService, posNow, state.value.duration)
                            }
                        }
                        if (now - lastDiagAt >= 1000L && !usingMusicEngine) {
                            lastDiagAt = now
                            diagnostics.sample(player, state.value)
                        }
                        if (now - lastSaveAt >= 10000L) {
                            lastSaveAt = now
                            savePosition()
                        }
                    }
                }
            }
    }

    private fun createVlc(eff: AudioEffectSettings = effectSettings.value): LibVLC {
        val baseOptions = arrayListOf(
            "--no-video-title-show",
            "--audio-time-stretch",
            "--aout=android_audiotrack",
            "--file-caching=300",
            "--no-mkv-preload-local-dir",
            "--no-sub-autodetect-file",
            "--network-caching=2500",
            "--live-caching=1500",
            "--http-reconnect",
            "--drop-late-frames",
            "--skip-frames",
            "--no-stats",
            "--codec=mediacodec_ndk,mediacodec_jni,all",
            "--mediacodec-dr",
            "--avcodec-hw=any",
            "--avcodec-threads=0",
            "--avcodec-fast",
            // Native surfaces keep text subtitles independently positionable.
            // GLES remains available for projections the Android output cannot handle.
            "--vout=android-display,android-opaque,gles2",
            "--avcodec-skiploopfilter=0",
        ).apply {
            addAll(SubtitleStyle.load(this@PlaybackService).options())
            addAll(eff.spatializerOptions())
            if (BuildConfig.DEBUG && Store.prefs(this@PlaybackService).getBoolean("native_verbose", false)) add("--verbose=2")
        }
        val dspOptions = ArrayList(baseOptions).apply {
            // Optional HQ audio DSP flags (only valid if compiled into libvlc-all)
            add("--audio-resampler=soxr")
            add("--soxr-resampler-quality=3")
            add("--audio-filter=compressor")
            add("--compressor-threshold=-1.5")
            add("--compressor-ratio=20.0")
            add("--compressor-attack=2.0")
            add("--compressor-release=150.0")
        }
        return try {
            LibVLC(this, dspOptions)
        } catch (t: Throwable) {
            android.util.Log.w("PlaybackService", "DSP LibVLC flags rejected, falling back to safe baseline", t)
            LibVLC(this, baseOptions)
        }
    }

    private fun bindPlayerEvents() {
        player.setEventListener { event ->
            if (released) return@setEventListener
            if (event.type == MediaPlayer.Event.EncounteredError || event.type == MediaPlayer.Event.Buffering)
                diagnostics.event("event=${event.type} buffering=${event.buffering} mode=$decoderMode")
            if (
                event.type in
                    listOf(
                        MediaPlayer.Event.Playing,
                        MediaPlayer.Event.Paused,
                        MediaPlayer.Event.EncounteredError,
                        MediaPlayer.Event.Opening,
                    )
            )
                android.util.Log.i("MSPlayer", "Playback event ${event.type}")
            when (event.type) {
                MediaPlayer.Event.Opening -> {
                    state.value = state.value.copy(buffering = true, error = null)
                    updateSession(forceMetadata = true, forceState = true)
                    updateNotification()
                    scheduleMediaNotificationSync()
                }
                MediaPlayer.Event.LengthChanged -> {
                    val len = event.lengthChanged.coerceAtLeast(0L)
                    if (len > 0L && len != state.value.duration) {
                        state.value = state.value.copy(duration = len)
                        timeline.value = timeline.value.copy(duration = len)
                        updateSession(forceMetadata = true)
                        updateNotification()
                    }
                }
                MediaPlayer.Event.Playing -> {
                    updateQuickTileState(true)
                    acquirePlaybackWakeLock()
                    bufferingWatchdog?.cancel()
                    Library.videoPlaybackActive.value = state.value.item?.audio == false
                    val realLen = player.length.takeIf { it > 0L } ?: state.value.duration
                    val curItm = state.value.item
                    val curTitle = curItm?.title.orEmpty()
                    val isGeneric = curTitle.isBlank() || curTitle.equals("Network Stream", true) ||
                        curTitle.equals("Playing Stream", true) || curTitle.equals("Stream Sniffer", true) ||
                        curTitle.matches(Regex("""^[0-9a-fA-F_ -]+$""")) ||
                        curTitle.endsWith(".mp4", ignoreCase = true) || curTitle.endsWith(".mkv", ignoreCase = true)
                    var effectiveItem = curItm
                    // Clean local file title from spam tags like @Filmbox_Studios or extensions
                    if (curItm != null && !PlaybackRules.isStreamUrl(curItm.uri)) {
                        val base = curItm.title
                            .replace(Regex("""(?i)^@[A-Za-z0-9_]+[\s\-_]*"""), "")
                            .replace(Regex("""(?i)\.mkv$"""), "")
                            .replace(Regex("""(?i)\.mp4$"""), "")
                            .trim()
                        if (base.isNotBlank() && base != curItm.title) {
                            effectiveItem = curItm.copy(title = base)
                        }
                    } else if (isGeneric) {
                        val metaTitle = player.media?.getMeta(org.videolan.libvlc.interfaces.IMedia.Meta.Title)?.trim()
                        if (!metaTitle.isNullOrBlank()) {
                            val isSpamMeta = metaTitle.contains("join", ignoreCase = true) ||
                                    metaTitle.contains("@") ||
                                    metaTitle.contains("t.me", ignoreCase = true) ||
                                    metaTitle.contains("telegram", ignoreCase = true) ||
                                    metaTitle.contains("http", ignoreCase = true) ||
                                    metaTitle.contains("www", ignoreCase = true) ||
                                    metaTitle.contains("filmbox", ignoreCase = true)
                            if (!isSpamMeta) {
                                val clean = metaTitle
                                    .replace(Regex("""(?i)\s*[-|]\s*reaper.*"""), "")
                                    .replace(Regex("""(?i)^watch\s+"""), "")
                                    .replace('_', ' ')
                                    .replace(".mkv", "", true)
                                    .replace(".mp4", "", true)
                                    .trim()
                                if (clean.isNotBlank() && !clean.startsWith("@") && curItm != null) {
                                    effectiveItem = curItm.copy(title = clean)
                                }
                            }
                        }
                    }
                    state.value = state.value.copy(
                        playing = true,
                        buffering = false,
                        error = null,
                        duration = realLen,
                        item = effectiveItem ?: state.value.item
                    )
                    refreshTracks()
                    player.currentVideoTrack?.let { video ->
                        val dimensions = metadataDimensions ?: PlaybackRules.displayDimensions(video.width, video.height, video.orientation, video.sarNum, video.sarDen)
                        if (dimensions.first > 0 && dimensions.second > 0) {
                            state.value = state.value.copy(videoWidth = dimensions.first, videoHeight = dimensions.second)
                        }
                    }
                    setAspectMode(aspectMode.value, persistFolder = false)
                    updateSubtitlePlacement(controlsVisible)
                    pendingStyleRestore?.let { prior ->
                        pendingStyleRestore = null
                        val savedExternals = externalSubtitles.toList()
                        externalSubtitles.clear()
                        savedExternals.forEach { path -> addSubtitle(path, selectExtra = false) }
                        refreshTracks(false)
                        player.rate = prior.rate
                        player.setAudioDelay(prior.audioDelay * 1000)
                        player.setSpuDelay(prior.subtitleDelay * 1000)
                        state.value = state.value.copy(rate = prior.rate, audioDelay = prior.audioDelay, subtitleDelay = prior.subtitleDelay)
                        if (!prior.playing) pause(false)
                    }
                    updateSession(forceMetadata = true, forceState = true)
                    updateNotification()
                    scheduleMediaNotificationSync()
                }
                MediaPlayer.Event.Paused -> {
                    updateQuickTileState(false)
                    releasePlaybackWakeLock()
                    Library.videoPlaybackActive.value = videoAttached && state.value.item?.audio == false
                    state.value = state.value.copy(playing = false, buffering = false)
                    updateSession(forceState = true)
                    updateNotification()
                }
                MediaPlayer.Event.ESAdded,
                MediaPlayer.Event.ESDeleted ->
                    scope.launch {
                        delay(150)
                        refreshTracks(false)
                    }
                MediaPlayer.Event.Vout ->
                    if (event.voutCount.also { lastVoutCount = it } > 0 && !surfaceSuspended) {
                        voutWatchdogJob?.cancel()
                        videoLayout?.post {
                            if (!released && !surfaceSuspended) {
                                player.setUseOrientationFromBounds(true)
                                videoLayout?.let { vl ->
                                    if (vl.width > 0 && vl.height > 0) {
                                        runCatching { player.vlcVout.setWindowSize(vl.width, vl.height) }
                                    }
                                }
                                runCatching { player.updateVideoSurfaces() }
                                enforceCenterGravity(videoLayout)
                                setAspectMode(aspectMode.value, persistFolder = false)
                                updateSubtitlePlacement(controlsVisible)
                            }
                        }
                        videoLayout?.postDelayed({
                            if (!released && !surfaceSuspended) {
                                player.setUseOrientationFromBounds(true)
                                videoLayout?.let { vl ->
                                    if (vl.width > 0 && vl.height > 0) {
                                        runCatching { player.vlcVout.setWindowSize(vl.width, vl.height) }
                                    }
                                }
                                runCatching { player.updateVideoSurfaces() }
                                enforceCenterGravity(videoLayout)
                                setAspectMode(aspectMode.value, persistFolder = false)
                                updateSubtitlePlacement(controlsVisible)
                            }
                        }, 150L)
                    }
                MediaPlayer.Event.Buffering ->
                    if (!requestedPause) state.value = state.value.copy(buffering = event.buffering < 100f)
                MediaPlayer.Event.TimeChanged ->
                    if (!finished && (selectedSubTracks.isNotEmpty() || parsedCues.isNotEmpty() || legacyFolderCues.isNotEmpty())) {
                        updateSubtitleTextAt(nativePosition())
                    }
                MediaPlayer.Event.EndReached -> {
                    updateQuickTileState(false)
                    val elapsedPlaybackMs = SystemClock.elapsedRealtime() - trackPlayStartTime
                    val currentItem = state.value.item
                    val isStream = currentItem != null && (PlaybackRules.isStreamUrl(currentItem.uri) || isLazyOnlineUri(currentItem.uri))
                    // Always prefer the decoder's actual stream length over stale search-result metadata
                    val durMs = player.length.takeIf { it > 0L } ?: state.value.duration
                    val posMs = maxOf(player.time.coerceAtLeast(0L), state.value.position)
                    val reachedEndOfShortLocal = !isStream && durMs > 0L && posMs >= (durMs - 1500L).coerceAtLeast(0L)
                    val isImmediateFailure = elapsedPlaybackMs in 1..2500L && !reachedEndOfShortLocal
                    // Tightened grace window (~4%, min 8s) so a real 10-12s early cut (e.g. 3:01 of 3:13)
                    // retries from posMs instead of silently skipping to the next track.
                    val endGraceMs = maxOf(8_000L, (durMs * 0.04).toLong())
                    val isPrematureStreamDrop =
                        isStream && durMs > 45_000L && posMs in 5_000L..(durMs - endGraceMs)
                    if (isImmediateFailure || isPrematureStreamDrop) {
                        android.util.Log.w("MSPlayer", "EndReached early (elapsed=${elapsedPlaybackMs}ms, pos=$posMs/$durMs, drop=$isPrematureStreamDrop)")
                        if (isStream && !retried) {
                            if (isPrematureStreamDrop) {
                                retried = true
                                openCurrent(posMs, restore = false)
                            } else {
                                handleOnlineAudioFallback(currentItem)
                            }
                            return@setEventListener
                        }
                        // Pause at current position instead of silently skipping on weak network
                        state.value = state.value.copy(
                            playing = false,
                            buffering = false,
                            error = if (isPrematureStreamDrop) "Connection interrupted — tap Play to resume" else null,
                        )
                        timeline.value = PlaybackTimeline(posMs.coerceAtLeast(0L), durMs, state.value.seekable)
                        updateSession(forceState = true)
                        updateNotification()
                        return@setEventListener
                    }
                    // Snap scrubber to the actual end before advancing so the bar finishes cleanly
                    if (durMs > 0L) {
                        state.value = state.value.copy(position = durMs, duration = durMs)
                        timeline.value = PlaybackTimeline(durMs, durMs, state.value.seekable)
                    }
                    Library.videoPlaybackActive.value = false
                    finished = true
                    savePosition(true)
                    endTemporarySpeed()
                    if (sleepStopOnEndOfTrack) {
                        cancelSleepTimer()
                        state.value =
                            state.value.copy(
                                playing = false,
                                position = state.value.duration,
                            )
                        timeline.value = PlaybackTimeline(state.value.duration, state.value.duration, state.value.seekable)
                        updateNotification()
                        abandonFocus()
                        stopForeground(STOP_FOREGROUND_DETACH)
                        return@setEventListener
                    }
                    val endedUri = currentItem?.uri
                    val endedIndex = index
                    scope.launch(Dispatchers.Main) {
                        if (released || !finished || index != endedIndex || state.value.item?.uri != endedUri) return@launch
                        val mode = repeatMode.value.ifBlank {
                            Store.prefs(this@PlaybackService).getString("repeat", "off") ?: "off"
                        }
                        if (shuffleEnabled.value && queue.size > 1 && mode != "one") {
                            next()
                            return@launch
                        }
                        when (mode) {
                            "one" -> {
                                val prior = state.value.copy(playing = true)
                                pendingStyleRestore = prior
                                pendingStyleTracks = prior
                                openCurrent(0, restore = false, keepSubtitleChoice = true)
                            }
                            "all" -> {
                                index = (index + 1) % queue.size.coerceAtLeast(1)
                                retried = false
                                openCurrent(0)
                            }
                            else ->
                                if (index + 1 < queue.size) {
                                    index++
                                    retried = false
                                    openCurrent(0)
                                } else {
                                    state.value =
                                        state.value.copy(
                                            playing = false,
                                            position = state.value.duration,
                                        )
                                    timeline.value = PlaybackTimeline(state.value.duration, state.value.duration, state.value.seekable)
                                    updateNotification()
                                    abandonFocus()
                                    stopForeground(STOP_FOREGROUND_DETACH)
                                }
                        }
                    }
                }
                MediaPlayer.Event.EncounteredError -> {
                    updateQuickTileState(false)
                    val currentItem = state.value.item
                    val isOnlineAudio = currentItem?.audio == true && (PlaybackRules.isStreamUrl(currentItem.uri) || isLazyOnlineUri(currentItem.uri))
                    if (isOnlineAudio) {
                        AudioStreamResolver.invalidate(currentItem!!.title, currentItem.artist, extractVideoId(currentItem))
                    }
                    if (isOnlineAudio && !retried) {
                        handleOnlineAudioFallback(currentItem)
                        return@setEventListener
                    }
                    val is4kOrLarge = state.value.videoWidth >= 3840 || state.value.videoHeight >= 2160 || (state.value.item?.size ?: 0L) > 2L * 1024 * 1024 * 1024
                    if (!retried && decoderMode != "Software" && !is4kOrLarge && !isOnlineAudio) {
                        retried = true
                        decoderMode = "Software"
                        openCurrent(state.value.position, false)
                    } else if (isOnlineAudio) {
                        // Do not silently chain-skip the queue on weak Wi-Fi / cellular drops.
                        val pos = state.value.position.coerceAtLeast(0L)
                        state.value = state.value.copy(
                            playing = false,
                            buffering = false,
                            error = "Connection interrupted — tap Play to retry",
                        )
                        timeline.value = PlaybackTimeline(pos, state.value.duration, state.value.seekable)
                        updateSession(forceState = true)
                        updateNotification()
                    } else {
                        decoderMode = Store.prefs(this).getString("decoder", "Auto") ?: "Auto"
                        Library.videoPlaybackActive.value = false
                        clearSeek()
                        val itemUri = state.value.item?.uri ?: ""
                        state.value =
                            state.value.copy(
                                error = when {
                                    PlaybackRules.isStreamUrl(itemUri) ->
                                        "Unable to play stream URL. Verify it is a direct media or manifest link (.mp4, .mkv, .m3u8, .mpd, rtsp://)."
                                    PlaybackRules.temporaryFile(state.value.item?.title ?: "") ->
                                        "This temporary download is incomplete or unsupported. Refresh and reopen after the download finishes."
                                    else -> "Unable to play this file. Check file access and format support."
                                },
                                playing = false,
                                buffering = false,
                            )
                        abandonFocus()
                        updateNotification()
                        stopForeground(STOP_FOREGROUND_DETACH)
                    }
                }
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? {
        if (intent?.action == SERVICE_INTERFACE) {
            return super.onBind(intent)
        }
        return binder
    }

    override fun onGetRoot(
        clientPackageName: String,
        clientUid: Int,
        rootHints: Bundle?,
    ): BrowserRoot {
        val isRecentRequest = rootHints?.getBoolean(BrowserRoot.EXTRA_RECENT) == true
        return if (isRecentRequest) {
            BrowserRoot(
                RECENT_MEDIA_ROOT_ID,
                Bundle().apply { putBoolean(BrowserRoot.EXTRA_RECENT, true) }
            )
        } else {
            BrowserRoot("msplayer_root", null)
        }
    }

    override fun onLoadChildren(
        parentId: String,
        result: Result<MutableList<MediaBrowserCompat.MediaItem>>,
    ) {
        if (parentId == RECENT_MEDIA_ROOT_ID) {
            val saved = LastPlaybackStore.load(this)
            if (saved != null) {
                val descBuilder = MediaDescriptionCompat.Builder()
                    .setMediaId(saved.sourceVideoId.ifBlank { saved.uri })
                    .setTitle(saved.title.ifBlank { "MICA" })
                    .setSubtitle(saved.artist.ifBlank { saved.folder })
                if (!saved.thumbUri.isNullOrBlank()) {
                    runCatching { Uri.parse(saved.thumbUri) }.getOrNull()?.let {
                        descBuilder.setIconUri(it)
                    }
                }
                val item = MediaBrowserCompat.MediaItem(
                    descBuilder.build(),
                    MediaBrowserCompat.MediaItem.FLAG_PLAYABLE
                )
                result.sendResult(mutableListOf(item))
                return
            }
        }
        result.sendResult(mutableListOf())
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            "play" -> {
                if (state.value.item == null) ensureForegroundForColdStart()
                play()
            }
            "pause" -> pause()
            "seek" -> {
                val posMs = intent.getLongExtra("position_ms", -1L)
                if (posMs >= 0L) seek(posMs)
            }
            "toggle" -> {
                if (state.value.item == null) ensureForegroundForColdStart()
                toggle()
            }
            "next" -> next()
            "previous" -> previous()
            "dismiss_notif" -> {
                // Keep PlaybackService, LastPlaybackStore & Media3 session alive when user swipes the notification away
                if (!state.value.playing) {
                    if (Build.VERSION.SDK_INT >= 24) {
                        stopForeground(STOP_FOREGROUND_REMOVE)
                    } else {
                        @Suppress("DEPRECATION")
                        stopForeground(true)
                    }
                    getSystemService(NotificationManager::class.java).cancel(10)
                    if (::dynamicIsland.isInitialized) dynamicIsland.hide()
                }
            }
            "stop" -> stopPlayback()
            "shuffle", "toggle_shuffle" -> toggleShuffle()
            "repeat", "toggle_repeat" -> toggleRepeat()
            "like", "toggle_like" -> toggleCurrentTrackLike()
            "widget_play_pick" -> {
                val pickIndex = intent.getIntExtra(MicaMusicWidgetProvider.EXTRA_PICK_INDEX, 0)
                val hits = FeedCacheManager.cachedTopHits.value.ifEmpty { FeedCacheManager.defaultCuratedHits() }
                val selectedTrack = hits.getOrNull(pickIndex) ?: hits.firstOrNull()
                if (selectedTrack != null) {
                    scope.launch {
                        val resolved = AudioStreamResolver.resolveBestStream(
                            title = selectedTrack.title,
                            artist = selectedTrack.artist,
                            ytVideoId = selectedTrack.videoId,
                            rawThumbUrl = selectedTrack.thumbUrl,
                            directStreamUrl = selectedTrack.directStreamUrl,
                            context = this@PlaybackService,
                        )
                        if (resolved != null) {
                            val item = MediaItem(
                                uri = resolved.streamUrl,
                                title = selectedTrack.title,
                                artist = selectedTrack.artist,
                                audio = true,
                                thumbUri = resolved.hdThumbUrl.ifBlank { selectedTrack.thumbUrl },
                                sourceVideoId = selectedTrack.videoId,
                                folder = "MICA Quick Pick"
                            )
                            open(listOf(item), item, autoPlay = true)
                        }
                    }
                }
            }
        }
        return START_NOT_STICKY
    }

    fun open(items: List<MediaItem>, selected: MediaItem, autoPlay: Boolean = true, startPosition: Long? = null) {
        coldStartResolveJob?.cancel()
        coldStartResolveJob = null
        endTemporarySpeed()
        resetBoost()
        savePosition()
        autoQueueJob?.cancel()
        invalidateGaplessPreload()
        preloadedRetried403Ids.clear()
        autoQueueActive.value = false
        autoQueueLoading.value = false
        autoQueueSeedTitle.value = null
        lastAutoQueueSeedKey = null
        externalSubtitles.clear()
        pendingStyleTracks = null
        val hasSelected = items.any { it.uri == selected.uri }
        queue = if (hasSelected) items else listOf(selected)
        queueItems.value = queue
        index = queue.indexOfFirst { it.uri == selected.uri }.coerceAtLeast(0)
        retried = false
        decoderMode = Store.prefs(this).getString("decoder", "Auto") ?: "Auto"
        openCurrent(startPosition, autoPlay = autoPlay)
    }

    private fun openCurrent(
        position: Long?,
        restore: Boolean = true,
        keepSubtitleChoice: Boolean = false,
        autoPlay: Boolean = true,
        forceReResolve: Boolean = false,
    ) {
        trackPlayStartTime = SystemClock.elapsedRealtime()
        endTemporarySpeed()
        sleepFadeActive = false
        musicEngine?.setSleepFadeMultiplier(1.0f)
        if (::player.isInitialized && !released) player.volume = effectiveVolume()
        repeatA = null; repeatB = null; abPoints.value = null to null
        val item = queue.getOrNull(index) ?: return
        val requestTrackId = extractTrackId(item)
        activeTrackId = requestTrackId
        if (item.audio) {
            LastPlaybackStore.save(applicationContext, item, position?.coerceAtLeast(0L) ?: 0L)
        }
        opening?.cancel()
        dimensionProbe?.cancel()
        demuxJob?.cancel()
        currentContainerInfo = ContainerDemuxer.ContainerInfo()
        clearSeek()
        seekThumbCache.evictAll()
        finished = false
        activeSubtitleText.value = null
        dualSubtitleLines.value = SubtitleOverlayLines()
        chapters.value = emptyList()
        selectedSubTracks.clear()
        userModifiedSubtitles = keepSubtitleChoice
        initialSubRestored = keepSubtitleChoice && pendingStyleTracks?.selectedSubtitleTracks.isNullOrEmpty()
        autoSubCues = emptyList()
        parsedCues = emptyList()
        activeCues = emptyList()
        embeddedCuesByTrack = emptyMap()
        embeddedTracks = emptyMap()
        internalSpuIdsOrdered = emptyList()
        pendingExternalAdds.clear()
        externalSpuPathsById.clear()
        externalCuesBySpuId.clear()
        externalLabelsBySpuId.clear()
        requestedPause = false
        Library.videoPlaybackActive.value = item.audio.not()
        val isOnlineAudioItem = item.audio && (PlaybackRules.isStreamUrl(item.uri) || isLazyOnlineUri(item.uri))
        // Auto-detect embedded MKV/MP4 subtitle cues, saved AI subtitles, and sidecar files (skip for remote online audio)
        if (!isOnlineAudioItem) {
        subtitleDemuxing.value = true
        subtitleCuesRevision.value++
        demuxJob = scope.launch(Dispatchers.IO) {
            try {
                // Defer disk-heavy sniffing/container parsing on local videos until LibVLC gets
                // initial read bandwidth for frame 1 (critical on 2-4 GB MKV/MP4 files).
                if (!item.audio) {
                    val waitStart = SystemClock.elapsedRealtime()
                    while (isActive && !state.value.playing && SystemClock.elapsedRealtime() - waitStart < 700L) {
                        delay(80L)
                    }
                }
                if (!isActive) return@launch
                runCatching {
                    val uri = Uri.parse(item.uri)
                    val localFile = resolveLocalFile(uri)
                    val sniffed = if (localFile != null) Library.sniffFile(localFile) else Library.sniff(this@PlaybackService, uri)
                    val extLower = PlaybackRules.containerExtensionHint(localFile?.name ?: item.title, sniffed)

                    if (extLower in listOf("mkv", "webm", "mp4", "m4v", "mov")) {
                        val onBatch: (Map<Int, ContainerDemuxer.EmbeddedTrack>, Map<Int, List<PlaybackRules.SubtitleCue>>) -> Unit = { batchTracks, batchCues ->
                            scope.launch(Dispatchers.Main) {
                                if (state.value.item?.uri == item.uri) {
                                    embeddedTracks = batchTracks
                                    embeddedCuesByTrack = batchCues
                                    subtitleCuesRevision.value++
                                    refreshTracks(restore = false)
                                    if (selectedSubTracks.isNotEmpty()) {
                                        syncSubtitleTracks(persistName = false)
                                    } else {
                                        maybeAutoSelectPrimarySubtitle()
                                    }
                                }
                            }
                        }
                        val demux = ContainerDemuxer.parseContainer(
                            context = this@PlaybackService,
                            uri = uri,
                            localFile = localFile,
                            extHint = extLower,
                            onProgressBatch = onBatch,
                            isCancelled = { !isActive },
                        )
                        if (!isActive) return@runCatching
                        withContext(Dispatchers.Main) {
                            if (state.value.item?.uri == item.uri) {
                                currentContainerInfo = demux.containerInfo
                                embeddedTracks = demux.tracks
                                embeddedCuesByTrack = demux.cuesByTrack
                                if (demux.chapters.isNotEmpty()) {
                                    chapters.value = demux.chapters
                                }
                                subtitleCuesRevision.value++
                                refreshTracks(restore = false)
                                if (selectedSubTracks.isNotEmpty()) {
                                    syncSubtitleTracks(persistName = false)
                                } else {
                                    maybeAutoSelectPrimarySubtitle()
                                }
                            }
                        }
                    }

                    // Discover saved AI subtitles or matching sidecar SRT/ASS/VTT in folder
                    val savedCustomSub = Store.prefs(this@PlaybackService).getString("custom_sub_${item.uri}", null)
                    val baseName = localFile?.nameWithoutExtension ?: item.title.substringBeforeLast('.')
                    val sanitizedBase = baseName.replace(Regex("""[^a-zA-Z0-9._ -]"""), "_").trim()
                    val baseCandidates = listOf(baseName, sanitizedBase).filter { it.isNotBlank() }.distinct()
                    val aiSrtCandidates = buildList {
                        savedCustomSub?.let { add(java.io.File(it)) }
                        for (name in baseCandidates) {
                            localFile?.parentFile?.let { add(java.io.File(it, "$name.srt")) }
                            add(java.io.File(android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS), "$name.srt"))
                            add(java.io.File(android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_MOVIES), "MSPlayer/$name.srt"))
                        }
                    }
                    val matchingAiSrt = aiSrtCandidates.firstOrNull { it.exists() && it.isFile && it.length() > 0 }
                    if (matchingAiSrt != null) {
                        val parsedAi = runCatching { PlaybackRules.parseSubtitleCues(readSubtitleText(matchingAiSrt)) }.getOrDefault(emptyList())
                        if (parsedAi.isNotEmpty()) {
                            withContext(Dispatchers.Main) {
                                if (state.value.item?.uri == item.uri) {
                                    autoSubCues = parsedAi.sortedBy { it.startMs }
                                    subtitleCuesRevision.value++
                                    // Auto-select saved AI / exact-stem subtitles on initial open, preserving user uncheck on decoder/style reload
                                    if (!userModifiedSubtitles && pendingStyleTracks == null) {
                                        selectedSubTracks.clear()
                                        selectedSubTracks.add(9999)
                                        initialSubRestored = true
                                    }
                                    refreshTracks(false)
                                    if (9999 in selectedSubTracks) {
                                        syncSubtitleTracks("AI Subtitles", persistName = false)
                                    }
                                }
                            }
                        }
                    }

                    // Fetch and load remote stream subtitles if provided (rendered exclusively via StrokeView engine)
                    if (!item.subtitleUri.isNullOrBlank()) {
                        scope.launch(Dispatchers.IO) {
                            runCatching {
                                val conn = (java.net.URL(item.subtitleUri).openConnection() as java.net.HttpURLConnection).apply {
                                    connectTimeout = 5000
                                    readTimeout = 5000
                                    setRequestProperty("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36")
                                    runCatching {
                                        val u = android.net.Uri.parse(item.subtitleUri)
                                        setRequestProperty("Referer", "${u.scheme}://${u.host}/")
                                        setRequestProperty("Origin", "${u.scheme}://${u.host}")
                                    }
                                    val cookie = runCatching { android.webkit.CookieManager.getInstance().getCookie(item.subtitleUri) }.getOrNull()
                                    if (!cookie.isNullOrBlank()) {
                                        setRequestProperty("Cookie", cookie)
                                    }
                                }
                                if (conn.responseCode in 200..299) {
                                    val body = conn.inputStream.bufferedReader().use { it.readText() }
                                    val isAss = item.subtitleUri.substringBefore('?').lowercase().let { it.endsWith(".ass") || it.endsWith(".ssa") } ||
                                        body.contains("[Script Info]", ignoreCase = true)
                                    if (isAss) {
                                        val assFile = java.io.File(cacheDir, "stream_sub_native_${System.currentTimeMillis()}.ass")
                                        runCatching { assFile.writeText(body) }
                                        withContext(Dispatchers.Main) {
                                            if (state.value.item?.uri == item.uri && assFile.exists() && assFile.length() > 0) {
                                                addSubtitle(assFile.absolutePath, selectExtra = true)
                                            }
                                        }
                                    } else {
                                        val cues = PlaybackRules.parseSubtitleCues(body)
                                        if (cues.isNotEmpty()) {
                                            withContext(Dispatchers.Main) {
                                                if (state.value.item?.uri == item.uri) {
                                                    loadAutoSubCues(cues, userTriggered = false)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Expose other external sidecar subtitle files in video folder and Subs/Subtitles subfolders
                    val parentDir = localFile?.parentFile
                    val isPrivateAppFilesDir = localFile?.absolutePath?.startsWith(filesDir.absolutePath) == true
                    if (parentDir != null && parentDir.isDirectory && !isPrivateAppFilesDir) {
                        val aiPath = matchingAiSrt?.absolutePath
                        val scanDirs = buildList {
                            add(parentDir to true) // primary folder requires matching base prefix
                            listOf("Subs", "subs", "Subtitles", "subtitles").forEach { subName ->
                                val d = java.io.File(parentDir, subName)
                                if (d.exists() && d.isDirectory) add(d to false)
                            }
                            baseCandidates.forEach { base ->
                                val d = java.io.File(parentDir, base)
                                if (d.exists() && d.isDirectory) add(d to false)
                            }
                        }
                        val sidecars = scanDirs.flatMap { (dir, requirePrefix) ->
                            dir.listFiles()
                                ?.filter { f ->
                                    val stem = f.nameWithoutExtension
                                    f.isFile &&
                                        f.absolutePath != aiPath &&
                                        f.extension.lowercase() in listOf("srt", "vtt", "ass", "ssa") &&
                                        (!requirePrefix || baseCandidates.any { base ->
                                            stem.equals(base, ignoreCase = true) ||
                                                stem.startsWith("$base.", ignoreCase = true) ||
                                                stem.startsWith("$base-", ignoreCase = true) ||
                                                stem.startsWith("$base ", ignoreCase = true) ||
                                                stem.startsWith("${base}_", ignoreCase = true)
                                        })
                                }.orEmpty()
                        }
                            .distinctBy { it.absolutePath }
                            .sortedBy { it.name.lowercase() }
                            .take(12)
                        if (sidecars.isNotEmpty()) {
                            withContext(Dispatchers.Main) {
                                if (state.value.item?.uri == item.uri) {
                                    sidecars.forEach { sidecar ->
                                        addSubtitle(sidecar.absolutePath, selectExtra = false)
                                    }
                                }
                            }
                        }
                    }

                    // Restore previously imported OpenSubtitles / picked subtitle files for this item
                    val savedImports = Store.prefs(this@PlaybackService)
                        .getStringSet("imported_subs_${item.uri}", emptySet())
                        .orEmpty()
                        .map { java.io.File(it) }
                        .filter { it.exists() && it.isFile && it.length() > 0 && it.absolutePath != matchingAiSrt?.absolutePath }
                    if (savedImports.isNotEmpty()) {
                        withContext(Dispatchers.Main) {
                            if (state.value.item?.uri == item.uri) {
                                savedImports.forEach { imp ->
                                    addSubtitle(imp.absolutePath, selectExtra = false)
                                }
                            }
                        }
                    }
                }
            } finally {
                withContext(Dispatchers.Main) {
                    if (state.value.item?.uri == item.uri) {
                        subtitleDemuxing.value = false
                        subtitleCuesRevision.value++
                    }
                }
            }
        }
        } else {
            subtitleDemuxing.value = false
        }
        opening =
            scope.launch {
                var activeItem = item
                val currentIdx = index
                var resolvedLoudnessDb: Float? = resolvedLoudnessByTrackId[requestTrackId]
                val sourceMode = currentAudioSourceMode()
                val needsResolve = activeItem.audio && !isHlsOrLiveStream(activeItem) && (
                    isLazyOnlineUri(activeItem.uri) ||
                    forceReResolve ||
                    streamMismatchesSourceMode(activeItem.uri, sourceMode)
                )
                if (needsResolve) {
                    // Stop the inactive engine immediately before resolving the next song
                    if (shouldUseMusicEngine(activeItem)) {
                        stopInactiveEngine(forMusicEngine = true)
                    } else {
                        stopInactiveEngine(forMusicEngine = false)
                        withContext(Dispatchers.IO) {
                            vlcMutex.withLock {
                                if (!released) runCatching { player.stop() }
                            }
                        }
                    }
                    state.value = PlayerState(item = activeItem, buffering = true, decoder = if (usingMusicEngine) "Media3" else decoderMode)
                    timeline.value = PlaybackTimeline(0L, activeItem.duration, false)
                    loadNotificationArtwork(activeItem)
                    updateSession(forceMetadata = true, forceState = true)
                    foreground()
                    scheduleMediaNotificationSync()
                    var searchTitle = activeItem.title
                    var searchArtist = activeItem.artist
                    if (activeItem.uri.startsWith("resolve://spotify/")) {
                        val payload = activeItem.uri.removePrefix("resolve://spotify/")
                        val parts = payload.split("::")
                        if (parts.size >= 3) {
                            searchTitle = parts[1]
                            searchArtist = parts[2]
                        } else {
                            if (parts.isNotEmpty() && parts[0].isNotBlank()) searchTitle = parts[0]
                            if (parts.size > 1 && parts[1].isNotBlank()) searchArtist = parts[1]
                        }
                    } else if (activeItem.uri.startsWith("resolve://audio/")) {
                        val payload = activeItem.uri.removePrefix("resolve://audio/")
                        val parts = payload.split("::")
                        if (parts.isNotEmpty() && parts[0].isNotBlank()) searchTitle = parts[0]
                        if (parts.size > 1 && parts[1].isNotBlank()) searchArtist = parts[1]
                    } else if (searchTitle.contains(" • ")) {
                        val parts = searchTitle.split(" • ")
                        if (parts.isNotEmpty() && parts[0].isNotBlank()) searchTitle = parts[0]
                        if (parts.size > 1 && searchArtist.isBlank()) searchArtist = parts[1]
                    }

                    val resolved = AudioStreamResolver.resolveBestStream(
                        title = searchTitle,
                        artist = searchArtist,
                        ytVideoId = extractVideoId(activeItem),
                        rawThumbUrl = activeItem.thumbUri ?: "",
                        directStreamUrl = "",
                        context = this@PlaybackService,
                    )
                    // Discard stale async resolution if user already switched tracks
                    if (released || activeTrackId != requestTrackId) return@launch
                    if (resolved == null || resolved.streamUrl.isBlank()) {
                        if (sourceMode == AudioSourceMode.YT_OPUS) {
                            bufferingWatchdog?.cancel()
                            requestedPause = true
                            state.value = PlayerState(
                                item = activeItem,
                                playing = false,
                                buffering = false,
                                position = position ?: 0L,
                                duration = activeItem.duration,
                                error = "YouTube Opus stream unavailable right now. Switch to Auto or JioSaavn in Settings.",
                            )
                            updateSession(forceMetadata = true, forceState = true)
                            updateNotification()
                            stopForeground(STOP_FOREGROUND_DETACH)
                            return@launch
                        }
                        if (currentIdx + 1 < queue.size) {
                            index = currentIdx + 1
                            retried = false
                            openCurrent(null, autoPlay = autoPlay)
                        } else {
                            state.value = PlayerState(item = activeItem, error = "Unable to stream this track right now.")
                            stopForeground(STOP_FOREGROUND_DETACH)
                        }
                        return@launch
                    }
                    resolvedLoudnessDb = resolved.loudnessDb
                    resolved.loudnessDb?.let { resolvedLoudnessByTrackId[requestTrackId] = it }
                    activeItem = activeItem.copy(
                        title = searchTitle,
                        artist = searchArtist.ifBlank { activeItem.artist },
                        uri = resolved.streamUrl,
                        thumbUri = resolved.hdThumbUrl.ifBlank { activeItem.thumbUri ?: "" },
                        streamUserAgent = resolved.userAgent,
                    )
                    val mutable = queue.toMutableList()
                    if (currentIdx in mutable.indices) {
                        mutable[currentIdx] = activeItem
                        queue = mutable
                        queueItems.value = queue
                    }
                } else if (!activeItem.audio && activeItem.uri.startsWith("resolve://ytvideo/")) {
                    state.value = PlayerState(item = activeItem, buffering = true, decoder = decoderMode)
                    timeline.value = PlaybackTimeline(0L, activeItem.duration, false)
                    val payload = activeItem.uri.removePrefix("resolve://ytvideo/")
                    val parts = payload.split("::")
                    val vid = parts.getOrNull(0)?.trim().orEmpty().ifBlank { activeItem.sourceVideoId }
                    val resolvedVid = if (vid.isNotBlank()) withContext(Dispatchers.IO) { YtMusicClient.resolveVideoStreamUrlWithUa(vid) } else null
                    if (resolvedVid == null || resolvedVid.url.isBlank()) {
                        if (currentIdx + 1 < queue.size) {
                            index = currentIdx + 1
                            retried = false
                            openCurrent(null, autoPlay = autoPlay)
                        } else {
                            state.value = PlayerState(item = activeItem, error = "Unable to stream this video right now.")
                            stopForeground(STOP_FOREGROUND_DETACH)
                        }
                        return@launch
                    }
                    activeItem = activeItem.copy(
                        uri = resolvedVid.url,
                        sourceVideoId = vid,
                        streamUserAgent = resolvedVid.userAgent,
                    )
                    val mutable = queue.toMutableList()
                    if (currentIdx in mutable.indices) {
                        mutable[currentIdx] = activeItem
                        queue = mutable
                        queueItems.value = queue
                    }
                }
                val saved =
                    if (restore && Store.prefs(this@PlaybackService).getBoolean("resume", true) && !activeItem.audio)
                        withContext(Dispatchers.IO) {
                            Store.db(this@PlaybackService).dao().saved(activeItem.uri)
                        }
                    else null
                try {
                    metadataDimensions = null
                    clearSeek()
                    dimensionProbe?.cancel()
                    val start =
                        position
                            ?: saved?.let {
                                PlaybackRules.resume(it.position, activeItem.duration, it.watched)
                            }
                            ?: 0
                    resumeAnchor = start.takeIf { it > 0 }
                    val folderPrefs = if (!activeItem.audio && !PlaybackRules.isStreamUrl(activeItem.uri) && Store.folderMemoryEnabled(this@PlaybackService) && activeItem.folder.isNotBlank()) {
                        Store.folderMemory(this@PlaybackService, activeItem.folder)
                    } else null
                    val initialRate = if (!activeItem.audio && !PlaybackRules.isStreamUrl(activeItem.uri) && restore && pendingStyleRestore == null && folderPrefs?.rate != null && folderPrefs.rate in 0.25f..4f) {
                        folderPrefs.rate
                    } else 1f
                    if (restore && pendingStyleRestore == null && !keepSubtitleChoice) {
                        aspectMode.value = folderPrefs?.aspectName
                            ?.let { runCatching { PlaybackRules.AspectOption.valueOf(it) }.getOrNull() }
                            ?: PlaybackRules.AspectOption.BEST_FIT
                    }
                    state.value =
                        PlayerState(
                            item = activeItem,
                            videoWidth = metadataDimensions?.first ?: 0,
                            videoHeight = metadataDimensions?.second ?: 0,
                            buffering = true,
                            rate = initialRate,
                            decoder = decoderMode,
                            position = start,
                            duration = activeItem.duration,
                        )
                    timeline.value = PlaybackTimeline(start, activeItem.duration, false)
                    loadNotificationArtwork(activeItem)
                    updateSession(forceMetadata = true, forceState = true)
                    foreground()
                    scheduleMediaNotificationSync()
                    val hasFocus = requestFocus()
                    val routeToMedia3 = shouldUseMusicEngine(activeItem) && musicEngine != null
                    if (released || activeTrackId != requestTrackId) return@launch
                    if (routeToMedia3) {
                        stopInactiveEngine(forMusicEngine = true)
                        requestedPause = !autoPlay
                        val engine = musicEngine!!
                        engine.setNormalizationEnabled(Store.prefs(this@PlaybackService).getBoolean("audio_volume_leveling", true))
                        engine.setDuckMultiplier(if (ducked) 0.25f else 1.0f)
                        engine.setSleepFadeMultiplier(1.0f)
                        state.value = state.value.copy(decoder = "Media3")
                        if (hasFocus) {
                            engine.playTrack(
                                streamUrl = activeItem.uri,
                                trackLoudnessDb = resolvedLoudnessDb,
                                userAgent = activeItem.streamUserAgent,
                                trackId = requestTrackId,
                                startPositionMs = start,
                                autoPlay = autoPlay,
                            )
                            if (!autoPlay) {
                                state.value = state.value.copy(playing = false, buffering = false)
                            }
                        } else {
                            state.value = state.value.copy(
                                buffering = false,
                                error = "Audio focus is currently unavailable. Tap play to retry.",
                            )
                        }
                        scope.launch(Dispatchers.IO) {
                            val historyTitle = if (activeItem.artist.isNotBlank()) "${activeItem.title} • ${activeItem.artist}" else activeItem.title
                            Store.db(this@PlaybackService).dao().save(SavedMedia().apply {
                                this.uri = activeItem.uri
                                this.title = historyTitle
                                this.position = start
                                this.updated = System.currentTimeMillis()
                                this.watched = false
                            })
                        }
                        bufferingWatchdog?.cancel()
                        bufferingWatchdog = scope.launch {
                            delay(5500)
                            if (usingMusicEngine && activeTrackId == requestTrackId && state.value.buffering && !state.value.playing && !requestedPause) {
                                android.util.Log.w("MSPlayer", "Buffering timeout >5.5s on Media3 audio, triggering fallback from ${activeItem.uri}")
                                handleOnlineAudioFallback(activeItem)
                            }
                        }
                        triggerAutoQueueIfNeeded(activeItem)
                        preResolveNextTrack()
                        return@launch
                    }
                    stopInactiveEngine(forMusicEngine = false)
                    val startedOnVlc = withContext(Dispatchers.IO) {
                        vlcMutex.withLock {
                            if (released || !kotlinx.coroutines.currentCoroutineContext().isActive) {
                                return@withLock false
                            }
                            player.stop()
                            activeDescriptor?.close()
                            activeDescriptor = null
                            // Parcel file descriptors preserve provider permissions and support local
                            // seekable content.
                            val uri = Uri.parse(activeItem.uri)
                            val directFile = if (PlaybackRules.isStreamUrl(activeItem.uri)) null else {
                                resolveLocalFile(uri, activeItem)
                                    ?: Library.resolvePathFile(this@PlaybackService, uri, activeItem)
                                    ?: Library.findPhysicalMediaFile(activeItem)
                            }
                            val m = if (directFile != null && directFile.canRead()) {
                                Media(vlc, directFile.absolutePath)
                            } else if (uri.scheme == "content") {
                                try {
                                    val desc =
                                        contentResolver.openFileDescriptor(uri, "r")
                                            ?: throw IllegalStateException("File unavailable")
                                    activeDescriptor = desc
                                    Media(vlc, desc.fileDescriptor)
                                } catch (sec: SecurityException) {
                                    if (android.os.Build.VERSION.SDK_INT >= 30 && !android.os.Environment.isExternalStorageManager()) {
                                        requiresAllFilesPermission.value = true
                                    }
                                    throw sec
                                }
                            } else Media(vlc, uri)
                            m.setHWDecoderEnabled(decoderMode != "Software", decoderMode == "Hardware")
                            if (activeItem.audio) {
                                // Bypass LibVLC scaletempo time-stretch filter at 1.0x music playback for clean transients & vocals
                                m.addOption(":no-audio-time-stretch")
                                m.addOption(":audio-replay-gain-mode=none")
                            }
                            if (PlaybackRules.isStreamUrl(activeItem.uri)) {
                                val remoteCfg = app.mica.config.MicaRemoteConfig.current
                                val cachingMs = when {
                                    activeItem.folder == "MICA Jam Room" -> 600
                                    activeItem.audio -> remoteCfg.remoteNetworkCachingMs
                                    else -> maxOf(remoteCfg.remoteNetworkCachingMs, 2500)
                                }
                                m.addOption(":network-caching=$cachingMs")
                                m.addOption(":live-caching=1500")
                                m.addOption(":clock-jitter=0")
                                m.addOption(":clock-synchro=0")
                                m.addOption(":http-reconnect=1")
                                m.addOption(":http-forward-cookies")
                                // Fast-start adaptive ramp-up up to 4K / 2160p without stalling on frame 1
                                m.addOption(":adaptive-maxheight=2160")
                                m.addOption(":adaptive-logic=nearoptimal")
                                // Force HLS VOD streams to start at the first segment, not the live edge
                                m.addOption(":no-hls-live-edge")
                                m.addOption(":hls-live-edge=0")
                                val streamUa = activeItem.streamUserAgent.ifBlank {
                                    if (activeItem.uri.contains("manifest/hls_variant") || activeItem.uri.contains("googlevideo.com")) {
                                        "com.google.ios.youtube/19.29.1 (iPhone16,2; U; CPU iOS 17_5_1 like Mac OS X; en_US)"
                                    } else if (activeItem.folder == "Stream Sniffer") {
                                        "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36"
                                    } else {
                                        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36"
                                    }
                                }
                                m.addOption(":http-user-agent=$streamUa")
                            } else {
                                val leanFileCachingMs = app.mica.config.MicaRemoteConfig.current.localFileCachingMs.coerceIn(150, 300)
                                m.addOption(":file-caching=$leanFileCachingMs")
                                m.addOption(":clock-jitter=0")
                                m.addOption(":clock-synchro=0")
                            }
                            // Always set :start-time explicitly, including 0.0, so HLS never defaults to live edge
                            m.addOption(":start-time=${(start / 1000.0).coerceAtLeast(0.0)}")
                            if (activeItem.audio) {
                                m.addOption(":no-video")
                                m.addOption(":clock-jitter=0")
                            }
                            player.media = m
                            // Lock music playback rate to 1.0f so video speed preferences never leak scaletempo artifacts
                            player.rate = if (activeItem.audio) 1.0f else initialRate
                            m.release()
                            if (hasFocus && autoPlay) {
                                if (activeItem.audio || videoAttached) player.play() else pendingPlayback = true
                            }
                            true
                        }
                    }
                    if (!startedOnVlc) return@launch
                    // Immediately record played media to History database
                    scope.launch(Dispatchers.IO) {
                        val historyTitle = if (activeItem.artist.isNotBlank()) "${activeItem.title} • ${activeItem.artist}" else activeItem.title
                        Store.db(this@PlaybackService).dao().save(SavedMedia().apply {
                            this.uri = activeItem.uri
                            this.title = historyTitle
                            this.position = start
                            this.updated = System.currentTimeMillis()
                            this.watched = false
                        })
                    }
                    bufferingWatchdog?.cancel()
                    if (activeItem.audio && (PlaybackRules.isStreamUrl(activeItem.uri) || isLazyOnlineUri(activeItem.uri))) {
                        val isLiveFlac = activeItem.sourceVideoId.startsWith("flac_") || activeItem.uri.contains("flac", true) || activeItem.uri.contains("motherearth", true)
                        if (!isLiveFlac) {
                            bufferingWatchdog = scope.launch {
                                delay(3500)
                                if (state.value.buffering && !state.value.playing && !requestedPause) {
                                    android.util.Log.w("MSPlayer", "Buffering timeout >3.5s on online audio, triggering fallback from ${activeItem.uri}")
                                    handleOnlineAudioFallback(activeItem)
                                }
                            }
                        }
                    }
                    // Trigger Auto-Queue Radio & background next-track pre-resolution for online audio
                    if (activeItem.audio && PlaybackRules.isStreamUrl(activeItem.uri)) {
                        triggerAutoQueueIfNeeded(activeItem)
                        preResolveNextTrack()
                    }
                    // Native rotation/SAR is available with the first track event. Avoid
                    // a second demux/metadata reader before high-bitrate playback starts.
                    dimensionProbe = scope.launch {
                        delay(2000)
                        if (!activeItem.audio && state.value.videoWidth == 0) {
                            val dimensions = Library.videoDimensions(this@PlaybackService, activeItem.uri)
                            if (state.value.item?.uri == activeItem.uri && dimensions != null && dimensions.first > 0 && dimensions.second > 0) {
                                metadataDimensions = dimensions
                                state.value = state.value.copy(videoWidth = dimensions.first, videoHeight = dimensions.second)
                            }
                        }
                    }
                    if (hasFocus) {
                        if (!autoPlay) {
                            requestedPause = true
                            state.value = state.value.copy(playing = false, buffering = false)
                        }
                    } else
                        state.value =
                            state.value.copy(
                                buffering = false,
                                error = "Audio focus is currently unavailable. Tap play to retry.",
                            )
                } catch (e: CancellationException) { throw e
                } catch (e: Exception) {
                    Library.videoPlaybackActive.value = false
                    val isPendingOrSecurity = e is SecurityException ||
                        e.message?.contains("pending", ignoreCase = true) == true ||
                        e.message?.contains("Only owner", ignoreCase = true) == true ||
                        PlaybackRules.temporaryFile(activeItem.title)
                    if (isPendingOrSecurity && android.os.Build.VERSION.SDK_INT >= 30 && !android.os.Environment.isExternalStorageManager()) {
                        requiresAllFilesPermission.value = true
                    }
                    val errorMsg = if (requiresAllFilesPermission.value) {
                        "All files access required to play in-progress downloads (.pending)."
                    } else if (PlaybackRules.temporaryFile(activeItem.title)) {
                        "This download is unavailable or still private to its downloader. Open a completed copy or choose an accessible folder."
                    } else {
                        "Cannot open file: ${e.message}"
                    }
                    state.value = PlayerState(item = activeItem, error = errorMsg)
                    stopForeground(STOP_FOREGROUND_DETACH)
                }
            }
    }

    fun retryCurrent(pos: Long? = null) {
        requiresAllFilesPermission.value = false
        openCurrent(pos ?: timeline.value.position, restore = false)
    }

    fun play() {
        if (released) return
        userPausedAudio = false
        Store.prefs(this).edit().putBoolean("user_paused_audio", false).apply()
        sleepFadeActive = false
        player.volume = effectiveVolume()
        requestedPause = false
        pendingStyleRestore = pendingStyleRestore?.copy(playing = true)
        Library.videoPlaybackActive.value = state.value.item?.audio == false
        if (state.value.item == null) {
            if (queue.isNotEmpty()) {
                openCurrent(null, autoPlay = true)
                return
            }
            val savedLast = LastPlaybackStore.load(this)
            if (savedLast != null) {
                ensureForegroundForColdStart()
                coldStartResolveJob?.cancel()
                coldStartResolveJob = scope.launch {
                    val isOnlineStream = savedLast.sourceVideoId.isNotBlank() ||
                        savedLast.uri.startsWith("http://") ||
                        savedLast.uri.startsWith("https://") ||
                        isLazyOnlineUri(savedLast.uri)
                    var resolvedUrl = savedLast.uri
                    var resolvedThumb = savedLast.thumbUri
                    var resolvedUa = savedLast.streamUserAgent
                    if (isOnlineStream) {
                        // Resolve on Dispatchers.IO without passing stale signed URLs as directStreamUrl
                        // so expired YT/Saavn links always refresh cleanly before starting MicaMedia3MusicEngine.
                        val refreshed = withContext(Dispatchers.IO) {
                            runCatching {
                                AudioStreamResolver.resolveBestStream(
                                    title = savedLast.title,
                                    artist = savedLast.artist,
                                    ytVideoId = savedLast.sourceVideoId,
                                    rawThumbUrl = savedLast.thumbUri.orEmpty(),
                                    directStreamUrl = "",
                                    context = this@PlaybackService,
                                )
                            }.getOrNull()
                        }
                        if (!isActive || released) return@launch
                        if (refreshed != null && refreshed.streamUrl.isNotBlank()) {
                            resolvedUrl = refreshed.streamUrl
                            resolvedThumb = refreshed.hdThumbUrl.ifBlank { savedLast.thumbUri.orEmpty() }
                            resolvedUa = refreshed.userAgent.ifBlank { savedLast.streamUserAgent }
                            refreshed.loudnessDb?.let {
                                val key = savedLast.sourceVideoId.ifBlank { resolvedUrl }
                                resolvedLoudnessByTrackId[key] = it
                            }
                        }
                    }
                    if (!isActive || released) return@launch
                    if (resolvedUrl.isNotBlank() && !isLazyOnlineUri(resolvedUrl)) {
                        val resumedItem = MediaItem(
                            uri = resolvedUrl,
                            title = savedLast.title,
                            artist = savedLast.artist,
                            thumbUri = resolvedThumb,
                            sourceVideoId = savedLast.sourceVideoId,
                            streamUserAgent = resolvedUa,
                            audio = true,
                            folder = savedLast.folder
                        )
                        open(
                            listOf(resumedItem),
                            resumedItem,
                            autoPlay = true,
                            startPosition = savedLast.positionMs.takeIf { it > 0L }
                        )
                        return@launch
                    }
                    playColdStartFallbackHit()
                }
                return
            }
            playColdStartFallbackHit()
            return
        }
        if (::dynamicIsland.isInitialized) dynamicIsland.resetDismiss()
        if (finished) {
            openCurrent(0, false)
            return
        }
        foreground()
        if (requestFocus()) {
            if (usingMusicEngine) musicEngine?.resume() else player.play()
        }
    }

    private fun playColdStartFallbackHit() {
        val hits = FeedCacheManager.cachedTopHits.value.ifEmpty { FeedCacheManager.defaultCuratedHits() }
        val firstHit = hits.firstOrNull() ?: return
        scope.launch {
            val resolved = AudioStreamResolver.resolveBestStream(
                title = firstHit.title,
                artist = firstHit.artist,
                ytVideoId = firstHit.videoId,
                rawThumbUrl = firstHit.thumbUrl,
                directStreamUrl = firstHit.directStreamUrl,
                context = this@PlaybackService,
            )
            val sUrl = resolved?.streamUrl ?: firstHit.directStreamUrl
            if (sUrl.isNotBlank()) {
                val item = MediaItem(
                    uri = sUrl,
                    title = firstHit.title,
                    artist = firstHit.artist,
                    thumbUri = resolved?.hdThumbUrl?.ifBlank { firstHit.thumbUrl } ?: firstHit.thumbUrl,
                    sourceVideoId = firstHit.videoId,
                    streamUserAgent = resolved?.userAgent.orEmpty(),
                    audio = true,
                    folder = "Top Trending Hits"
                )
                open(listOf(item), item, autoPlay = true)
            }
        }
    }

    fun pause(abandon: Boolean = true) {
        coldStartResolveJob?.cancel()
        coldStartResolveJob = null
        endTemporarySpeed()
        if (released) return
        if (state.value.item?.audio == true) {
            userPausedAudio = true
            Store.prefs(this).edit().putBoolean("user_paused_audio", true).apply()
        }
        Library.videoPlaybackActive.value = videoAttached && state.value.item?.audio == false
        requestedPause = true
        pendingStyleRestore = pendingStyleRestore?.copy(playing = false)
        if (usingMusicEngine) {
            if (musicEngine?.isPlaying() == true) musicEngine?.pause()
        } else if (player.isPlaying) {
            player.pause()
        }
        state.value = state.value.copy(buffering = false)
        savePosition()
        if (abandon) abandonFocus()
    }

    fun toggle() {
        if (activeIsPlaying()) pause() else play()
    }

    fun next() {
        invalidateGaplessPreload()
        if (shuffleEnabled.value && queue.size > 1) {
            savePosition()
            val unplayed = queue.indices.filter { it !in playedShuffleHistory && it != index }
            val nextIdx = if (unplayed.isNotEmpty()) {
                unplayed.random()
            } else {
                playedShuffleHistory.clear()
                playedShuffleHistory.add(index)
                val fresh = queue.indices.filter { it != index }
                if (fresh.isNotEmpty()) fresh.random() else 0
            }
            playedShuffleHistory.add(nextIdx)
            index = nextIdx
            retried = false
            openCurrent(null)
            return
        }
        if (index + 1 >= queue.size && repeatMode.value == "all" && queue.isNotEmpty()) { savePosition(); index = 0; openCurrent(null); return }
        if (index + 1 < queue.size) {
            savePosition()
            index++
            retried = false
            openCurrent(null)
        }
    }

    fun previous() {
        if (activePosition() > 3000 && activeIsSeekable()) seek(0)
        else if (index > 0) {
            savePosition()
            invalidateGaplessPreload()
            index--
            retried = false
            openCurrent(null)
        }
    }

    fun seek(position: Long, fast: Boolean = Store.prefs(this).getBoolean("fast_seek", true)): Boolean {
        if (released) return false
        if (usingMusicEngine) {
            val dur = activeDuration()
            if (!activeIsSeekable() || dur <= 0L) return false
            val target = PlaybackRules.safeSeek(position, dur)
            musicEngine?.seekTo(target)
            state.value = state.value.copy(position = target, duration = dur)
            timeline.value = PlaybackTimeline(target, dur, true, false)
            MicaMusicWidgetProvider.updateTimeline(this@PlaybackService, target, dur)
            if (dur > 10_000L && dur - target <= 20_000L) preResolveNextTrack()
            updateSession()
            return true
        }
        if (!player.isSeekable || player.length <= 0) return false
        resumeAnchor = null
        seekCorrection?.cancel()
        val target = PlaybackRules.safeSeek(position, player.length)
        seekOrigin = player.time.coerceAtLeast(0)
        seekTarget = target
        seekStarted = SystemClock.elapsedRealtime()
        // Accurate seeking may decode a whole HEVC GOP before displaying a frame.
        // For audio files, keyframe snapping causes 5-10s jumps, so enforce fast=false.
        val isAudio = state.value.item?.audio == true
        val actualFast = if (isAudio) false else fast
        val result = player.setTime(target, actualFast)
        if (result < 0) { clearSeek(); return false }
        state.value = state.value.copy(position = target)
        timeline.value = PlaybackTimeline(target, player.length, true, true)
        if (isAudio) {
            MicaMusicWidgetProvider.updateTimeline(this@PlaybackService, target, player.length)
        }
        if (parsedCues.isNotEmpty() || selectedSubTracks.isNotEmpty()) {
            updateSubtitleTextAt(target)
        }
        diagnostics.event("seek-request from=$seekOrigin target=$target fast=$actualFast")
        if (actualFast) seekCorrection = scope.launch {
            delay(900)
            if (!released && seekTarget == target) {
                val actual = player.time
                // A long GOP can map a tap to the same keyframe it started from.
                // Correct that one no-movement case once, without a retry loop.
                if (kotlin.math.abs(actual - target) > 2000 && kotlin.math.abs(actual - seekOrigin) < 1500) {
                    diagnostics.event("seek-precise-correction target=$target actual=$actual")
                    player.setTime(target, false)
                }
            }
        }
        updateSession()
        return true
    }

    private val seekThumbCache = object : android.util.LruCache<Long, android.graphics.Bitmap>(16) {}

    fun seekThumbnail(position: Long): android.graphics.Bitmap? {
        if (released) return null
        val item = state.value.item ?: return null
        if (item.audio) return null
        val bucket = (position / 1000L) * 1000L
        seekThumbCache.get(bucket)?.let { return it }
        return try {
            val retriever = android.media.MediaMetadataRetriever()
            try {
                val uri = Uri.parse(item.uri)
                var frame: android.graphics.Bitmap? = null
                if (uri.scheme == "content") {
                    contentResolver.openFileDescriptor(uri, "r")?.use { fd ->
                        retriever.setDataSource(fd.fileDescriptor)
                        frame = if (Build.VERSION.SDK_INT >= 27) {
                            retriever.getScaledFrameAtTime(position * 1000, android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 160, 90)
                        } else {
                            retriever.getFrameAtTime(position * 1000, android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                        }
                    }
                } else if (uri.scheme == "file") {
                    retriever.setDataSource(uri.path)
                    frame = if (Build.VERSION.SDK_INT >= 27) {
                        retriever.getScaledFrameAtTime(position * 1000, android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 160, 90)
                    } else {
                        retriever.getFrameAtTime(position * 1000, android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    }
                }
                if (frame != null) {
                    seekThumbCache.put(bucket, frame)
                }
                frame
            } finally {
                retriever.release()
            }
        } catch (_: Exception) { null }
    }

    fun rate(value: Float) {
        endTemporarySpeed()
        player.rate = value.coerceIn(.25f, 4f)
        state.value = state.value.copy(rate = player.rate)
        state.value.item?.folder?.takeIf { it.isNotBlank() && Store.folderMemoryEnabled(this) }?.let { folder ->
            Store.updateFolderMemory(this, folder, rate = player.rate)
        }
    }

    fun setAspectMode(option: PlaybackRules.AspectOption, persistFolder: Boolean = true) {
        aspectMode.value = option
        if (persistFolder) {
            state.value.item?.folder?.takeIf { it.isNotBlank() && Store.folderMemoryEnabled(this) }?.let { folder ->
                Store.updateFolderMemory(this, folder, aspectName = option.name)
            }
        }
        if (released) return
        player.setScale(0f)
        player.setAspectRatio(null)
        val scaleType = when (option) {
            PlaybackRules.AspectOption.BEST_FIT -> MediaPlayer.ScaleType.SURFACE_BEST_FIT
            PlaybackRules.AspectOption.CROP -> MediaPlayer.ScaleType.SURFACE_FIT_SCREEN
            PlaybackRules.AspectOption.STRETCH -> MediaPlayer.ScaleType.SURFACE_FILL
            PlaybackRules.AspectOption.RATIO_16_9 -> MediaPlayer.ScaleType.SURFACE_16_9
            PlaybackRules.AspectOption.RATIO_4_3 -> MediaPlayer.ScaleType.SURFACE_4_3
            PlaybackRules.AspectOption.ORIGINAL -> MediaPlayer.ScaleType.SURFACE_ORIGINAL
        }
        player.setVideoScale(scaleType)
        enforceCenterGravity(videoLayout)
        when (option) {
            PlaybackRules.AspectOption.RATIO_16_9 -> player.setAspectRatio("16:9")
            PlaybackRules.AspectOption.RATIO_4_3 -> player.setAspectRatio("4:3")
            else -> player.setAspectRatio(null)
        }
    }

    fun decoder(mode: String) {
        val prior = state.value.copy(playing = state.value.playing && !requestedPause)
        Store.prefs(this).edit().putString("decoder", mode).apply()
        decoderMode = mode
        retried = mode == "Software"
        state.value = state.value.copy(decoder = mode)
        pendingStyleRestore = prior
        pendingStyleTracks = prior
        openCurrent(state.value.position, restore = false, keepSubtitleChoice = true)
    }

    private fun maybeAutoSelectPrimarySubtitle() {
        if (userModifiedSubtitles || initialSubRestored || selectedSubTracks.isNotEmpty() || pendingStyleTracks != null) return
        val item = state.value.item
        val folderPrefSub = if (item != null && item.folder.isNotBlank() && Store.folderMemoryEnabled(this)) {
            Store.folderMemory(this, item.folder)?.subLang
        } else null
        val preferredSub = folderPrefSub ?: Store.prefs(this).getString("subtitle_name", null)
        val target = PlaybackRules.choosePrimarySubtitle(
            tracks = state.value.subtitles,
            preferredName = preferredSub,
            favoriteLanguages = Store.favoriteSubtitleLanguages(this),
            starredTracks = Store.starredSubtitles(this),
        ) ?: state.value.subtitles.firstOrNull { it.first >= 0 } ?: return
        initialSubRestored = true
        selectedSubTracks.clear()
        selectedSubTracks.add(target.first)
        syncSubtitleTracks(target.second, persistName = false)
    }

    fun refreshTracks(restore: Boolean = true) {
        player.currentVideoTrack?.let { video ->
            val dimensions = metadataDimensions ?: PlaybackRules.displayDimensions(video.width, video.height, video.orientation, video.sarNum, video.sarDen)
            if (dimensions.first > 0 && dimensions.second > 0) {
                state.value = state.value.copy(videoWidth = dimensions.first, videoHeight = dimensions.second)
            }
        }
        val media = player.media
        val nativeTextIds = try {
            media?.let { m ->
                (0 until m.trackCount).mapNotNull { m.getTrack(it) }
                    .filter { it.type == org.videolan.libvlc.interfaces.IMedia.Track.Type.Text }
                    .map { it.id }
                    .toSet()
            }.orEmpty()
        } finally {
            media?.release()
        }

        val spuRawList = player.spuTracks?.map { it.id to it.name }.orEmpty().toMutableList()
        val subTracks = embeddedTracks.values.filter { it.type == 17 }.sortedBy { it.trackNumber }

        // Associate any newly registered external LibVLC slave SPU IDs with queued addSubtitle() requests
        var autoSelectedExternal = false
        for ((id, rawName) in spuRawList) {
            if (id < 0 || id == 9999 || id in externalSpuPathsById) continue
            val matchedReq = pendingExternalAdds.firstOrNull { req ->
                id !in req.knownIdsBeforeAdd ||
                    (nativeTextIds.isNotEmpty() && id !in nativeTextIds) ||
                    (rawName.isNotBlank() && rawName.contains(req.label, ignoreCase = true))
            }
            if (matchedReq != null) {
                pendingExternalAdds.remove(matchedReq)
                externalSpuPathsById[id] = matchedReq.path
                externalLabelsBySpuId[id] = matchedReq.label
                externalCuesBySpuId[id] = matchedReq.cues
                subtitleCuesRevision.value++
                if (matchedReq.selectExtra) {
                    userModifiedSubtitles = true
                    selectedSubTracks.clear()
                    selectedSubTracks.add(id)
                    autoSelectedExternal = true
                }
            }
        }

        internalSpuIdsOrdered = spuRawList.map { it.first }.filter { id ->
            id >= 0 && id != 9999 && id !in externalSpuPathsById &&
                (nativeTextIds.isEmpty() || id in nativeTextIds)
        }

        if (autoSubCues.isNotEmpty() && spuRawList.none { it.first == 9999 }) {
            spuRawList.add(9999 to "AI Subtitles")
        }

        val mappedList = spuRawList.map { (id, name) ->
            when {
                id < 0 -> id to name
                id == 9999 -> id to "AI Subtitles"
                id in externalLabelsBySpuId -> id to externalLabelsBySpuId[id]!!
                else -> {
                    val internalIdx = internalSpuIdsOrdered.indexOf(id)
                    val trackInfo = if (internalIdx in subTracks.indices) subTracks[internalIdx] else null
                    val cleanName = when {
                        trackInfo != null && trackInfo.name.isNotBlank() -> trackInfo.name
                        name.isNotBlank() && !name.startsWith("Track ") && name != "Disable" -> name
                        trackInfo != null -> "Track ${internalIdx + 1} [${trackInfo.language}]"
                        else -> name.ifBlank { "Track $id" }
                    }
                    id to cleanName
                }
            }
        }

        state.value =
            state.value.copy(
                audioTracks = player.audioTracks?.map { it.id to it.name }.orEmpty(),
                subtitles = mappedList,
                audioTrack = player.audioTrack,
                subtitleTrack = selectedSubTracks.firstOrNull() ?: player.spuTrack,
                selectedSubtitleTracks = selectedSubTracks.toSet()
            )
        updateSubtitleKind()

        val prefs = Store.prefs(this)
        val itemFolder = state.value.item?.folder.orEmpty()
        val folderAudio = if (itemFolder.isNotBlank() && Store.folderMemoryEnabled(this)) {
            Store.folderMemory(this, itemFolder)?.audioLang
        } else null
        val preferredAudio = folderAudio ?: prefs.getString("audio_name", null)
        if (restore) {
            PlaybackRules.choosePrimaryAudio(
                tracks = state.value.audioTracks,
                preferredName = preferredAudio,
                favoriteLanguages = Store.favoriteAudioLanguages(this),
            )?.let { chosen ->
                player.setAudioTrack(chosen.first)
            }
            state.value =
                state.value.copy(audioTrack = player.audioTrack, subtitleTrack = selectedSubTracks.firstOrNull() ?: player.spuTrack)
        }
        pendingStyleTracks?.let { prior ->
            if (prior.item?.uri != state.value.item?.uri) pendingStyleTracks = null
            else {
                val audioReady = prior.audioTrack < 0 || state.value.audioTracks.any { it.first == prior.audioTrack }
                val targetSubs = prior.selectedSubtitleTracks
                val targetNames = prior.subtitles.filter { it.first in targetSubs }.map { it.second }.toSet()
                val resolvedSubIds = LinkedHashSet<Int>().apply {
                    for (oldId in targetSubs) {
                        if (state.value.subtitles.any { it.first == oldId }) {
                            add(oldId)
                        } else {
                            val oldName = prior.subtitles.firstOrNull { it.first == oldId }?.second
                            val byName = oldName?.let { n ->
                                state.value.subtitles.firstOrNull { it.first >= 0 && it.second == n }?.first
                            }
                            if (byName != null) add(byName)
                        }
                    }
                }
                val subsReady = targetSubs.all { oldId ->
                    state.value.subtitles.any { it.first == oldId } ||
                        prior.subtitles.firstOrNull { it.first == oldId }?.second in state.value.subtitles.filter { it.first >= 0 }.map { it.second }
                }
                if (audioReady) player.setAudioTrack(prior.audioTrack)
                if (resolvedSubIds.isNotEmpty()) {
                    selectedSubTracks.clear()
                    selectedSubTracks.addAll(resolvedSubIds)
                    syncSubtitleTracks(persistName = false)
                } else if (prior.subtitleTrack < 0 || state.value.subtitles.any { it.first == prior.subtitleTrack }) {
                    if (prior.subtitleTrack >= 0) {
                        selectedSubTracks.clear()
                        selectedSubTracks.add(prior.subtitleTrack)
                    } else if (targetSubs.isEmpty() && targetNames.isEmpty()) {
                        selectedSubTracks.clear()
                    }
                    syncSubtitleTracks(persistName = false)
                }
                state.value = state.value.copy(
                    audioTrack = player.audioTrack,
                    subtitleTrack = selectedSubTracks.firstOrNull() ?: player.spuTrack,
                    selectedSubtitleTracks = selectedSubTracks.toSet()
                )
                if (audioReady && (subsReady || targetSubs.isEmpty())) pendingStyleTracks = null
            }
        }
        if (autoSelectedExternal && pendingStyleTracks == null) {
            syncSubtitleTracks(persistName = false)
        }
        maybeAutoSelectPrimarySubtitle()
        updateSubtitleKind()
    }

    fun rememberImportedSubtitle(mediaUri: String, path: String) {
        val prefs = Store.prefs(this)
        val updated = (prefs.getStringSet("imported_subs_$mediaUri", emptySet()).orEmpty() + path).take(12).toSet()
        prefs.edit().putStringSet("imported_subs_$mediaUri", updated).apply()
    }

    fun currentLocalMediaFile(): java.io.File? =
        state.value.item?.uri?.let { runCatching { resolveLocalFile(Uri.parse(it)) }.getOrNull() }

    fun activeAudioFormatInfo(): MicaMedia3MusicEngine.ActiveAudioFormatInfo? =
        if (usingMusicEngine) musicEngine?.activeAudioFormatInfo() else null

    fun currentMediaDetailedInfo(): MediaDetailedInfo? {
        val current = state.value.item ?: return null
        val uri = Uri.parse(current.uri)
        val localFile = runCatching { resolveLocalFile(uri) }.getOrNull()
        val media = if (!usingMusicEngine && ::player.isInitialized && !released) player.media else null
        return try {
            val activeAudioFmt = activeAudioFormatInfo()
            val effectiveUri = activeAudioFmt?.streamUrl?.ifBlank { current.uri } ?: current.uri
            val vlcTracks = media?.let { m -> (0 until m.trackCount).mapNotNull { m.getTrack(it) } }.orEmpty()
            val encodedBy = media?.getMeta(org.videolan.libvlc.interfaces.IMedia.Meta.EncodedBy).orEmpty()
            val subStatus = when {
                autoSubCues.isNotEmpty() -> "AI Subtitles"
                externalSubtitles.isNotEmpty() || externalCuesBySpuId.isNotEmpty() -> "External subtitle"
                vlcTracks.any { it.type == org.videolan.libvlc.interfaces.IMedia.Track.Type.Text } ||
                    embeddedTracks.values.any { it.type == 17 } -> "Embedded subtitle"
                else -> "None"
            }
            val location = localFile?.parentFile?.absolutePath ?: when {
                effectiveUri.contains("googlevideo.com", true) || effectiveUri.contains("youtube", true) -> "YouTube Music"
                effectiveUri.contains("saavncdn.com", true) || effectiveUri.contains("jiosaavn", true) -> "JioSaavn"
                else -> current.folder.ifBlank { "Storage" }
            }
            val ext = if (localFile != null) {
                PlaybackRules.containerExtensionHint(localFile.name, null)
            } else {
                when {
                    activeAudioFmt?.sampleMimeType?.contains("opus", true) == true -> "OPUS"
                    activeAudioFmt?.sampleMimeType?.contains("flac", true) == true -> "FLAC"
                    activeAudioFmt?.sampleMimeType?.contains("mpeg", true) == true -> "MP3"
                    activeAudioFmt?.sampleMimeType?.contains("mp4a", true) == true ||
                        activeAudioFmt?.sampleMimeType?.contains("aac", true) == true -> "M4A"
                    effectiveUri.contains(".opus", true) || effectiveUri.contains(".webm", true) -> "OPUS"
                    effectiveUri.contains(".flac", true) -> "FLAC"
                    effectiveUri.contains(".mp3", true) -> "MP3"
                    effectiveUri.contains("saavn", true) || effectiveUri.contains(".m4a", true) || effectiveUri.contains(".mp4", true) -> "M4A"
                    else -> null
                }
            }
            val built = Library.buildDetailedInfo(
                item = current,
                location = location,
                resolvedFile = localFile,
                containerInfo = currentContainerInfo,
                vlcTracks = vlcTracks,
                vlcEncodedBy = encodedBy,
                durationMs = state.value.duration.takeIf { it > 0 } ?: current.duration,
                width = state.value.videoWidth.takeIf { it > 0 } ?: current.width,
                height = state.value.videoHeight.takeIf { it > 0 } ?: current.height,
                extHint = ext.orEmpty(),
                subtitleSummary = subStatus,
            )
            if (activeAudioFmt != null && activeAudioFmt.bitrateBps > 0) {
                built.copy(overallBitrateKbps = (activeAudioFmt.bitrateBps + 500) / 1000)
            } else built
        } finally {
            media?.release()
        }
    }

    fun audioTrack(id: Int, name: String) {
        pendingStyleTracks = pendingStyleTracks?.copy(audioTrack=id)
        pendingStyleRestore = pendingStyleRestore?.copy(audioTrack=id)
        player.setAudioTrack(id)
        Store.prefs(this).edit().putString("audio_name", name).apply()
        state.value.item?.folder?.takeIf { it.isNotBlank() && Store.folderMemoryEnabled(this) }?.let { folder ->
            Store.updateFolderMemory(this, folder, audioLang = name)
        }
        state.value = state.value.copy(audioTrack = id)
    }

    fun availableVideoTracks(): List<Pair<Int, String>> = runCatching {
        if (!::player.isInitialized || released) emptyList()
        else player.videoTracks?.map { it.id to it.name }?.filter { it.first >= 0 }.orEmpty()
    }.getOrDefault(emptyList())

    fun currentVideoTrackId(): Int = runCatching {
        if (!::player.isInitialized || released) -1 else player.videoTrack
    }.getOrDefault(-1)

    fun setVideoTrack(id: Int) {
        if (!::player.isInitialized || released) return
        player.setVideoTrack(id)
    }

    private fun updateSubtitleKind() {
        val media = player.media
        try {
            val nativeTracks = media?.let { m -> (0 until m.trackCount).mapNotNull { m.getTrack(it) }.filter { it.type == org.videolan.libvlc.interfaces.IMedia.Track.Type.Text } }.orEmpty()
            val track = nativeTracks.firstOrNull { it.id == player.spuTrack }
            val codec = track?.let { PlaybackRules.fourcc(it.fourcc).lowercase() } ?: ""
            val nativeIds = nativeTracks.map { it.id }.toSet()
            val externalIds = player.spuTracks.orEmpty().map { it.id }.filter { it >= 0 && it !in nativeIds }.sorted()
            val externalPath = externalSpuPathsById[player.spuTrack] ?: externalSubtitles.getOrNull(externalIds.indexOf(player.spuTrack))
            val authoredExternal = track == null && externalPath?.substringAfterLast('.')?.lowercase() in listOf("ass", "ssa", "sup", "sub", "idx")
            val vTrack = media?.let { m -> (0 until m.trackCount).mapNotNull { m.getTrack(it) }.filterIsInstance<org.videolan.libvlc.interfaces.IMedia.VideoTrack>().firstOrNull() }
            val vCodec = vTrack?.let { PlaybackRules.fourcc(it.fourcc).uppercase() } ?: ""
            state.value = state.value.copy(
                plainSubtitle = !authoredExternal && codec !in listOf("ssa", "ass", "pgs", "pgss", "bdpg", "spu", "dvbs", "dvd"),
                videoCodec = vCodec.takeIf { it.isNotBlank() } ?: state.value.videoCodec
            )
        } finally { media?.release() }
        updateSubtitlePlacement(controlsVisible)
    }

    private fun resolveEmbeddedTrackForSpuId(tId: Int): ContainerDemuxer.EmbeddedTrack? {
        val subTracks = embeddedTracks.values.filter { it.type == 17 }.sortedBy { it.trackNumber }
        if (subTracks.isEmpty()) return null
        val internalIdx = internalSpuIdsOrdered.indexOf(tId)
        val positional = if (internalIdx in subTracks.indices) subTracks[internalIdx] else null
        if (positional != null) {
            // Confirm cues or match when names align cleanly
            val label = state.value.subtitles.firstOrNull { it.first == tId }?.second.orEmpty()
            if (embeddedCuesByTrack[positional.trackNumber]?.isNotEmpty() == true ||
                label.isBlank() ||
                (positional.name.isNotBlank() && label.contains(positional.name, ignoreCase = true))
            ) {
                return positional
            }
        }
        // Fallback: match by track name or language code in display label
        val displayName = state.value.subtitles.firstOrNull { it.first == tId }?.second.orEmpty()
        if (displayName.isNotBlank()) {
            subTracks.firstOrNull { t ->
                t.name.isNotBlank() && displayName.contains(t.name, ignoreCase = true)
            }?.let { return it }
            subTracks.firstOrNull { t ->
                t.language.isNotBlank() && t.language != "und" &&
                    SubtitleTranslator.matchesLanguage(displayName, t.language)
            }?.let { return it }
        }
        return positional
    }

    private fun cuesForTrackId(tId: Int): List<PlaybackRules.SubtitleCue> {
        if (tId == 9999) return autoSubCues
        externalCuesBySpuId[tId]?.let { if (it.isNotEmpty()) return it }
        val resolved = resolveEmbeddedTrackForSpuId(tId) ?: return emptyList()
        return embeddedCuesByTrack[resolved.trackNumber].orEmpty()
    }

    fun cuesForSubtitleTrack(trackId: Int): List<PlaybackRules.SubtitleCue> = cuesForTrackId(trackId)

    fun subtitlePathForTrack(trackId: Int): String? = externalSpuPathsById[trackId]

    fun translatableSubtitleTracks(): List<Pair<Int, String>> =
        state.value.subtitles.filter { (id, _) -> id >= 0 && cuesForTrackId(id).isNotEmpty() }

    fun syncSubtitleToHeardLineNow(): Long? {
        val cues = activeSubtitleCues()
        if (cues.isEmpty()) return null
        val pos = nativePosition().coerceAtLeast(0L)
        val nearby = cues.filter { it.startMs in (pos - 12000L)..(pos + 4000L) }
        val targetCue = nearby.minByOrNull { kotlin.math.abs(it.startMs - pos) }
            ?: cues.lastOrNull { it.startMs <= pos }
            ?: cues.firstOrNull()
            ?: return null
        val newDelay = (pos - targetCue.startMs).coerceIn(-15000L, 15000L)
        subtitleDelay(newDelay)
        return newDelay
    }

    fun areSubtitlesEnabled(): Boolean = selectedSubTracks.isNotEmpty() || autoSubCues.isNotEmpty()

    fun toggleSubtitlesMaster(): Boolean {
        userModifiedSubtitles = true
        if (areSubtitlesEnabled()) {
            val primary = selectedSubTracks.firstOrNull() ?: -1
            if (primary >= 0) Store.prefs(this).edit().putInt("last_sub_track_${state.value.item?.uri.hashCode()}", primary).apply()
            selectedSubTracks.clear()
            autoSubCues = emptyList()
            syncSubtitleTracks(persistName = false)
            return false
        } else {
            val savedLast = Store.prefs(this).getInt("last_sub_track_${state.value.item?.uri.hashCode()}", -1)
            val available = state.value.subtitles.filter { it.first >= 0 }
            val trackToSelect = if (available.any { it.first == savedLast }) savedLast else available.firstOrNull()?.first ?: -1
            if (trackToSelect >= 0) {
                selectedSubTracks.clear()
                selectedSubTracks.add(trackToSelect)
                syncSubtitleTracks(persistName = false)
                return true
            } else {
                maybeAutoSelectPrimarySubtitle()
                return areSubtitlesEnabled()
            }
        }
    }

    fun toggleSubtitleTrack(id: Int, name: String) {
        userModifiedSubtitles = true
        if (id < 0) {
            selectedSubTracks.clear()
        } else {
            if (id in selectedSubTracks) {
                selectedSubTracks.remove(id)
            } else {
                if (selectedSubTracks.size >= 2) {
                    selectedSubTracks.firstOrNull()?.let { selectedSubTracks.remove(it) }
                }
                selectedSubTracks.add(id)
            }
        }
        syncSubtitleTracks(name, persistName = id >= 0)
    }

    fun subtitleTrack(id: Int, name: String) {
        userModifiedSubtitles = true
        pendingStyleTracks = pendingStyleTracks?.copy(subtitleTrack = id)
        pendingStyleRestore = pendingStyleRestore?.copy(subtitleTrack = id)
        selectedSubTracks.clear()
        if (id >= 0) selectedSubTracks.add(id)
        syncSubtitleTracks(name, persistName = true)
    }

    private val convertedStreamSubPaths = mutableSetOf<String>()

    private fun isAuthoredOrBitmapTrack(tId: Int): Boolean {
        if (tId == 9999 || tId < 0) return false
        val cues = cuesForTrackId(tId)
        if (cues.isEmpty()) return true
        val extPath = externalSpuPathsById[tId]
        if (extPath != null && extPath in convertedStreamSubPaths) return false
        val ext = extPath?.substringAfterLast('.')?.lowercase()
        if (ext in listOf("ass", "ssa", "sup", "sub", "idx")) return true
        val subTracks = embeddedTracks.values.filter { it.type == 17 }.sortedBy { it.trackNumber }
        val internalIdx = internalSpuIdsOrdered.indexOf(tId)
        val codec = if (internalIdx in subTracks.indices) subTracks[internalIdx].codecId.lowercase() else ""
        return codec.contains("ass") || codec.contains("ssa") || codec.contains("pgs") ||
            codec.contains("vob") || codec.contains("dvb") || codec.contains("spu")
    }

    private fun resolvePrimaryHwTrack(): Int {
        // If 9999 (AI or Stream Subtitles) is selected or autoSubCues are present, force software StrokeView rendering!
        if (9999 in selectedSubTracks || autoSubCues.isNotEmpty()) return -1

        // Route plain-text SRT/VTT/AI tracks through StrokeView Canvas so fill, border,
        // and shadow stay pixel-locked with zero LibVLC FreeType drift. Keep bitmap
        // PGS/VobSub and authored ASS/SSA tracks on LibVLC native SPU.
        val authoredOrBitmap = selectedSubTracks.firstOrNull { isAuthoredOrBitmapTrack(it) }
        if (authoredOrBitmap != null) return authoredOrBitmap

        // If track has NO software demuxed cues (e.g. streaming Telegram files, network streams),
        // LibVLC native SPU MUST be used so subtitles render on screen!
        val cueLackingTrack = selectedSubTracks.firstOrNull { tId ->
            tId >= 0 && cuesForTrackId(tId).isEmpty()
        }
        if (cueLackingTrack != null) return cueLackingTrack

        return -1
    }

    private fun syncSubtitleTracks(name: String = "", persistName: Boolean = true) {
        val position = nativePosition()
        val primaryHwTrack = resolvePrimaryHwTrack()
        player.setSpuTrack(primaryHwTrack)

        val secondaryTracks = selectedSubTracks.filter { it != primaryHwTrack }
        val secondaryCues = mutableListOf<PlaybackRules.SubtitleCue>()
        for (tId in secondaryTracks) {
            secondaryCues.addAll(cuesForTrackId(tId))
        }
        if (secondaryCues.isEmpty() && selectedSubTracks.isEmpty() && legacyFolderCues.isNotEmpty()) {
            secondaryCues.addAll(legacyFolderCues)
        }

        parsedCues = secondaryCues.sortedBy { it.startMs }
        val jumpTimestamps = mutableListOf<Long>()
        for (tId in selectedSubTracks) {
            cuesForTrackId(tId).forEach { jumpTimestamps.add(it.startMs) }
        }
        activeCues = jumpTimestamps.sorted().distinct()

        updateSubtitleTextAt(position)

        if (persistName && name.isNotBlank()) {
            Store.prefs(this).edit().putString("subtitle_name", name).apply()
            state.value.item?.folder?.takeIf { it.isNotBlank() && Store.folderMemoryEnabled(this) }?.let { folder ->
                Store.updateFolderMemory(this, folder, subLang = name)
            }
        }
        state.value = state.value.copy(
            subtitleTrack = selectedSubTracks.firstOrNull() ?: -1,
            selectedSubtitleTracks = selectedSubTracks.toSet(),
            hasPrimaryHwSubtitle = primaryHwTrack >= 0
        )
        updateSubtitleKind()
    }

    fun updateSubtitleTextAt(position: Long) {
        val primaryHwTrack = resolvePrimaryHwTrack()
        val secondaryTracks = selectedSubTracks.filter { it != primaryHwTrack }
        val hasSecondarySoftwareCues = secondaryTracks.any { cuesForTrackId(it).isNotEmpty() } ||
            (selectedSubTracks.isEmpty() && legacyFolderCues.isNotEmpty())
        val hasSoftwareCues = autoSubCues.isNotEmpty() || legacyFolderCues.isNotEmpty() || selectedSubTracks.any { cuesForTrackId(it).isNotEmpty() }
        if ((primaryHwTrack >= 0 && !hasSecondarySoftwareCues) || (primaryHwTrack < 0 && player.spuTrack >= 0 && !hasSoftwareCues)) {
            // When LibVLC native SPU is rendering subtitles alone, mute StrokeView so subtitles never render twice!
            if (activeSubtitleText.value != null || dualSubtitleLines.value.primary != null || dualSubtitleLines.value.secondary != null) {
                activeSubtitleText.value = null
                dualSubtitleLines.value = SubtitleOverlayLines(primary = null, secondary = null)
            }
            return
        }
        // Only turn off LibVLC native SPU when no primary hardware track is selected
        if (primaryHwTrack < 0 && hasSoftwareCues && player.spuTrack >= 0) {
            player.spuTrack = -1
        }
        val effectivePos = position - state.value.subtitleDelay
        val primaryLines = mutableListOf<String>()
        val extraLines = mutableListOf<String>()

        secondaryTracks.forEachIndexed { idx, tId ->
            val cues = cuesForTrackId(tId)
            if (cues.isNotEmpty()) {
                val targetList = if (idx == 0) primaryLines else extraLines
                for (line in PlaybackRules.findActiveCueLines(cues, effectivePos)) {
                    if (line !in targetList && (idx == 0 || line !in primaryLines)) targetList.add(line)
                }
            }
        }

        if (secondaryTracks.isEmpty() && selectedSubTracks.isEmpty() && legacyFolderCues.isNotEmpty()) {
            for (line in PlaybackRules.findActiveCueLines(legacyFolderCues, effectivePos)) {
                if (line !in primaryLines) primaryLines.add(line)
            }
        }

        val cleanExtraLines = extraLines.filter { line ->
            primaryLines.none { it.trim().equals(line.trim(), ignoreCase = true) }
        }
        val primaryStr = if (primaryLines.isEmpty()) null else primaryLines.joinToString("\n")
        val secondaryStr = if (cleanExtraLines.isEmpty()) null else cleanExtraLines.joinToString("\n")
        if (dualSubtitleLines.value.primary != primaryStr || dualSubtitleLines.value.secondary != secondaryStr) {
            dualSubtitleLines.value = SubtitleOverlayLines(primary = primaryStr, secondary = secondaryStr)
        }
        val allLines = primaryLines + cleanExtraLines
        val combined = if (allLines.isEmpty()) null else allLines.joinToString("\n")
        if (activeSubtitleText.value != combined) {
            activeSubtitleText.value = combined
        }
    }

    fun activeSubtitleCues(): List<PlaybackRules.SubtitleCue> {
        for (tId in selectedSubTracks) {
            val cues = cuesForTrackId(tId)
            if (cues.isNotEmpty()) return cues
        }
        if (autoSubCues.isNotEmpty()) return autoSubCues
        if (parsedCues.isNotEmpty()) return parsedCues
        if (legacyFolderCues.isNotEmpty()) return legacyFolderCues
        externalCuesBySpuId.values.firstOrNull { it.isNotEmpty() }?.let { return it }
        embeddedCuesByTrack.values.firstOrNull { it.isNotEmpty() }?.let { return it }
        return emptyList()
    }

    fun exportSubtitleShareUri(context: Context, file: java.io.File): Uri? {
        if (!file.exists()) return null
        val authority = "${context.packageName}.fileprovider"
        return runCatching {
            androidx.core.content.FileProvider.getUriForFile(context, authority, file)
        }.getOrElse {
            runCatching {
                val staged = java.io.File(context.cacheDir, file.name)
                file.copyTo(staged, overwrite = true)
                androidx.core.content.FileProvider.getUriForFile(context, authority, staged)
            }.getOrNull()
        }
    }

    fun audioDelay(ms: Long) {
        player.setAudioDelay(ms * 1000)
        state.value = state.value.copy(audioDelay = ms)
    }

    fun subtitleDelay(ms: Long) {
        player.setSpuDelay(ms * 1000)
        state.value = state.value.copy(subtitleDelay = ms)
        updateSubtitleTextAt(nativePosition())
    }

    private var activeCues: List<Long> = emptyList()
    private var legacyFolderCues: List<PlaybackRules.SubtitleCue> = emptyList()

    fun loadCues(text: String) {
        legacyFolderCues = PlaybackRules.parseSubtitleCues(text)
        activeCues = legacyFolderCues.map { it.startMs }
        if (legacyFolderCues.isNotEmpty()) {
            player.spuTrack = -1
        }
        updateSubtitleTextAt(nativePosition())
    }

    fun loadAutoSubCues(cues: List<PlaybackRules.SubtitleCue>, userTriggered: Boolean = true) {
        autoSubCues = cues.sortedBy { it.startMs }
        selectedSubTracks.clear()
        selectedSubTracks.add(9999)
        if (userTriggered) {
            userModifiedSubtitles = true
        }
        refreshTracks(false)
        syncSubtitleTracks("AI Subtitles", persistName = false)
    }

    private fun resolveLocalFile(uri: Uri, item: MediaItem? = null): java.io.File? {
        if (uri.scheme == "file") {
            return uri.path?.let { java.io.File(it) }?.takeIf { it.exists() && it.canRead() }
        }
        if (uri.scheme == "content" && uri.authority == "media") {
            runCatching {
                val id = ContentUris.parseId(uri)
                val isAudio = uri.toString().contains("audio")
                val tableUri = if (isAudio) MediaStore.Audio.Media.EXTERNAL_CONTENT_URI else MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                Library.queryCursorWithPending(
                    this,
                    tableUri,
                    arrayOf(MediaStore.MediaColumns.DATA),
                    "${MediaStore.MediaColumns._ID} = ?",
                    arrayOf(id.toString()),
                    null,
                )?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val path = cursor.getString(0)
                        if (!path.isNullOrBlank()) {
                            val file = java.io.File(path)
                            if (file.exists() && file.canRead()) return file
                        }
                    }
                }
            }
            runCatching {
                Library.queryCursorWithPending(
                    this,
                    uri,
                    arrayOf(android.provider.MediaStore.MediaColumns.DATA),
                    null,
                    null,
                    null,
                )?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val path = cursor.getString(0)
                        if (!path.isNullOrBlank()) {
                            val file = java.io.File(path)
                            if (file.exists() && file.canRead()) return file
                        }
                    }
                }
            }
        }
        if (item != null) {
            val candidate = Library.findPhysicalMediaFile(item)
            if (candidate != null && candidate.exists() && candidate.canRead()) return candidate
        }
        val path = uri.path
        if (!path.isNullOrBlank()) {
            val file = java.io.File(path)
            if (file.exists() && file.canRead()) return file
        }
        return null
    }

    private fun readSubtitleText(file: java.io.File): String {
        val bytes = file.readBytes()
        if (bytes.size >= 2) {
            if (bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) {
                return String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
            }
            if (bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) {
                return String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
            }
        }
        val offset = if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) 3 else 0
        val encoding = SubtitleStyle.load(this).encoding
        val charset = if (encoding.isNotBlank() && encoding != "UTF-16") {
            runCatching { java.nio.charset.Charset.forName(encoding) }.getOrDefault(Charsets.UTF_8)
        } else Charsets.UTF_8
        return String(bytes, offset, bytes.size - offset, charset)
    }

    fun startAutoSubtitles(
        context: Context,
        translateToEnglish: Boolean = false,
        spokenLanguageHint: String? = null,
        translateAfterTo: SubtitleTranslator.LanguageSpec? = null,
        outputFormat: String = "ass",
    ) {
        val item = state.value.item ?: return
        if (autoSubStatus.value is AutoSubStatus.Processing) return
        if (!AiAccessGate.isUnlocked(context)) {
            autoSubStatus.value = AutoSubStatus.Error("Cloud AI restricted")
            return
        }

        val useDirectWhisperEnglish = translateToEnglish ||
            (translateAfterTo?.code == "en" && spokenLanguageHint.isNullOrBlank())
        val targetAfter = if (useDirectWhisperEnglish) null else translateAfterTo

        val useSrmCloud = !useDirectWhisperEnglish && targetAfter == null
        val cloudBaseUrl = CloudSubtitleClient.activeBaseUrl(context)
        val cloudHfToken = CloudSubtitleClient.activeHfToken(context)
        val cloudApiToken = CloudSubtitleClient.activeApiToken(context)
        if (useSrmCloud) {
            if (cloudHfToken.isBlank() || cloudApiToken.isBlank()) {
                val msg = "Configure HF Token & MICA API Key in AI Subtitles to use SRM Cloud v1.0"
                autoSubStatus.value = AutoSubStatus.Error(msg)
                android.widget.Toast.makeText(context, msg, android.widget.Toast.LENGTH_LONG).show()
                return
            }
        } else {
            val groqKey = SpeechToTextClient.activeGroqKey(context)
            val deepgramKey = SpeechToTextClient.activeDeepgramKey(context)
            if (useDirectWhisperEnglish && groqKey.isBlank()) {
                autoSubStatus.value = AutoSubStatus.Error("Add AI Primary key for Direct English mode")
                return
            }
            if (groqKey.isBlank() && deepgramKey.isBlank()) {
                autoSubStatus.value = AutoSubStatus.Error("Configure an AI Subtitles API key in Settings or AI Subtitles")
                return
            }
        }
        val groqKey = SpeechToTextClient.activeGroqKey(context)
        val deepgramKey = SpeechToTextClient.activeDeepgramKey(context)

        val validAudioTracks = state.value.audioTracks.filter { it.first >= 0 }
        val englishOrdinal = validAudioTracks.indexOfFirst { (_, label) ->
            val lower = label.lowercase(java.util.Locale.ROOT)
            lower.contains("english") || Regex("""\b(en|eng)\b""").containsMatchIn(lower)
        }
        val selectedOrdinal = validAudioTracks.indexOfFirst { it.first == state.value.audioTrack }
        val preferredOrdinal = if (useDirectWhisperEnglish || !spokenLanguageHint.isNullOrBlank()) {
            selectedOrdinal
        } else if (englishOrdinal >= 0) {
            englishOrdinal
        } else {
            selectedOrdinal
        }

        val targetUri = item.uri
        val targetTitle = item.title
        val livePct = java.util.concurrent.atomic.AtomicInteger(1)
        val ceilingPct = java.util.concurrent.atomic.AtomicInteger(16)
        val stageLabel = java.util.concurrent.atomic.AtomicReference("Preparing audio...")
        fun emitSmoothProgress(label: String, floorPct: Int, nextCeiling: Int) {
            stageLabel.set(label)
            ceilingPct.updateAndGet { cur -> maxOf(cur, nextCeiling.coerceIn(1, 99)) }
            val next = livePct.updateAndGet { cur -> maxOf(cur, floorPct.coerceIn(1, 99)) }
            if (!released && state.value.item?.uri == targetUri) {
                autoSubStatus.value = AutoSubStatus.Processing(label, next)
            }
        }
        emitSmoothProgress("Preparing audio...", 1, 16)
        val tickerJob = scope.launch(Dispatchers.Default) {
            while (livePct.get() < 99) {
                kotlinx.coroutines.delay(260)
                if (released || state.value.item?.uri != targetUri) break
                val ceil = ceilingPct.get()
                val cur = livePct.get()
                if (cur < ceil && livePct.compareAndSet(cur, cur + 1)) {
                    autoSubStatus.value = AutoSubStatus.Processing(stageLabel.get(), cur + 1)
                }
            }
        }
        scope.launch(Dispatchers.IO) {
            this.coroutineContext[kotlinx.coroutines.Job]?.invokeOnCompletion { tickerJob.cancel() }
            val shownPartial = java.util.concurrent.atomic.AtomicBoolean(false)
            try {
                val uri = Uri.parse(targetUri)
                if (useSrmCloud) {
                    val useAss = outputFormat.equals("ass", ignoreCase = true)
                    val ext = if (useAss) "ass" else "vtt"
                    val tempAudio = java.io.File(context.cacheDir, "mica_cloud_${System.currentTimeMillis()}.m4a")
                    try {
                        emitSmoothProgress("Extracting audio for SRM Cloud...", 8, 28)
                        val extractedChunks = SpeechToTextClient.extractAudioChunks(
                            context = context,
                            uri = uri,
                            cacheDir = context.cacheDir,
                            maxChunkBytes = Long.MAX_VALUE,
                            preferredAudioOrdinal = preferredOrdinal,
                            preferEnglishFirst = true,
                            singleFileFullDuration = true,
                            onProgress = { pct ->
                                val mapped = (8 + (pct.coerceIn(0, 100) * 0.28)).toInt().coerceIn(8, 36)
                                emitSmoothProgress("Extracting audio for SRM Cloud...", mapped, 38)
                            },
                        )
                        val firstChunk = extractedChunks.firstOrNull()
                            ?: throw RuntimeException("Failed to extract audio from media.")
                        try {
                            firstChunk.file.copyTo(tempAudio, overwrite = true)
                        } finally {
                            extractedChunks.forEach { runCatching { it.file.delete() } }
                        }

                        if (released || state.value.item?.uri != targetUri) return@launch
                        val subtitleText = CloudSubtitleClient.transcribeAudioFile(
                            audioFile = tempAudio,
                            filename = targetTitle.ifBlank { "episode.mp4" },
                            outputFormat = ext,
                            baseUrl = cloudBaseUrl,
                            hfToken = cloudHfToken,
                            apiToken = cloudApiToken,
                            onStatus = { st ->
                                when (st) {
                                    "checking-cache" -> emitSmoothProgress("Checking SRM Cloud cache...", 40, 48)
                                    "uploading" -> emitSmoothProgress("Uploading audio to SRM Cloud...", 50, 68)
                                    "processing" -> emitSmoothProgress("Transcribing (Deepgram + Gemini + QC)...", 70, 94)
                                    "done" -> emitSmoothProgress("Loading verified subtitles...", 96, 99)
                                }
                            },
                        )
                        if (released || state.value.item?.uri != targetUri) return@launch

                        val finalCues = PlaybackRules.parseSubtitleCues(subtitleText)
                        if (finalCues.isEmpty()) {
                            throw RuntimeException("SRM Cloud returned no readable subtitle cues.")
                        }
                        val safeName = targetTitle.replace(Regex("[^a-zA-Z0-9._\\- ]"), "_").trim().ifBlank { "episode" }
                        val videoFile = resolveLocalFile(uri)
                        val outDir = videoFile?.parentFile?.takeIf { it.canWrite() } ?: context.getExternalFilesDir(null) ?: context.filesDir
                        val savedFile = java.io.File(outDir, "$safeName.srm.$ext")
                        savedFile.writeText(subtitleText, Charsets.UTF_8)
                        Store.prefs(this@PlaybackService).edit().putString("custom_sub_$targetUri", savedFile.absolutePath).apply()

                        withContext(Dispatchers.Main) {
                            if (released || state.value.item?.uri != targetUri) return@withContext
                            autoSubStatus.value = AutoSubStatus.Success(
                                file = savedFile,
                                count = finalCues.size,
                                provider = "SRM Cloud v1.0",
                                note = if (useAss) "Verified (.ass)" else "Verified (.vtt)"
                            )
                            loadAutoSubCues(finalCues, userTriggered = true)
                            android.widget.Toast.makeText(
                                context,
                                "SRM Cloud ready (${finalCues.size} lines)",
                                android.widget.Toast.LENGTH_LONG
                            ).show()
                        }
                        return@launch
                    } finally {
                        runCatching { if (tempAudio.exists()) tempAudio.delete() }
                    }
                }
                val result = SpeechToTextClient.extractAndTranscribeCascade(
                    context = context,
                    uri = uri,
                    cacheDir = context.cacheDir,
                    preferredAudioOrdinal = preferredOrdinal,
                    preferEnglishFirst = !useDirectWhisperEnglish && spokenLanguageHint.isNullOrBlank(),
                    groqKey = groqKey,
                    deepgramKey = deepgramKey,
                    translateToEnglish = useDirectWhisperEnglish,
                    languageHint = spokenLanguageHint,
                    fallbackChunkProvider = {
                        val fallbackFile = resolveLocalFile(uri)?.takeIf { it.length() <= SpeechToTextClient.MAX_GROQ_CHUNK_BYTES }
                        fallbackFile?.let { SpeechToTextClient.ExtractedChunk(it, 0L, "audio/m4a") }
                    },
                    isCancelled = { released || state.value.item?.uri != targetUri },
                    onStageProgress = { label, pct ->
                        val hasPolish = SpeechToTextClient.activeGeminiKey(this@PlaybackService).isNotBlank()
                        val asrMax = when {
                            targetAfter != null && hasPolish -> 54
                            targetAfter != null -> 64
                            hasPolish -> 76
                            else -> 92
                        }
                        val scaledPct = ((pct.coerceIn(1, 100) / 100.0) * asrMax).toInt().coerceIn(1, asrMax)
                        val nextCeil = (scaledPct + 14).coerceAtMost(asrMax)
                        emitSmoothProgress(label, scaledPct, nextCeil)
                    },
                    onPartialCues = { partialCues ->
                        if (targetAfter == null && partialCues.isNotEmpty() && !released && state.value.item?.uri == targetUri) {
                            val firstLive = shownPartial.compareAndSet(false, true)
                            scope.launch(Dispatchers.Main) {
                                if (!released && state.value.item?.uri == targetUri) {
                                    loadAutoSubCues(partialCues, userTriggered = firstLive)
                                }
                            }
                        }
                    }
                )

                if (released || state.value.item?.uri != targetUri) return@launch
                val videoFile = resolveLocalFile(uri)
                val geminiCleanupKey = SpeechToTextClient.activeGeminiKey(this@PlaybackService)
                val polishStart = if (targetAfter != null) 56 else 78
                val polishEnd = if (targetAfter != null) 66 else 92
                if (geminiCleanupKey.isNotBlank()) {
                    emitSmoothProgress("Polishing subtitles with Gemini...", polishStart, polishEnd - 2)
                }
                val baseCues = SpeechToTextClient.buildSubtitleCues(
                    words = result.words,
                    geminiKey = geminiCleanupKey,
                    showContext = targetTitle,
                    onPolishProgress = { pct ->
                        val mapped = polishStart + ((pct.coerceIn(0, 100) / 100.0) * (polishEnd - polishStart)).toInt()
                        emitSmoothProgress("Polishing subtitles with Gemini...", mapped, polishEnd)
                    },
                )

                val useAss = outputFormat.equals("ass", ignoreCase = true)
                val finalCues: List<PlaybackRules.SubtitleCue>
                val savedFile: java.io.File?
                val noteLabel: String?
                if (targetAfter != null) {
                    emitSmoothProgress("Translating to ${targetAfter.label}...", 68, 94)
                    val tr = SubtitleTranslator.translateCues(
                        context = context,
                        cues = baseCues,
                        target = targetAfter,
                        videoTitle = targetTitle,
                        videoFile = videoFile,
                        isCancelled = { released || state.value.item?.uri != targetUri },
                        onProgress = { label, pct ->
                            val scaledPct = 68 + ((pct.coerceIn(0, 100) / 100.0) * 28.0).toInt()
                            emitSmoothProgress(label, scaledPct, 97)
                        },
                        onPartialCues = { liveCues ->
                            if (liveCues.isNotEmpty() && !released && state.value.item?.uri == targetUri) {
                                val firstLive = shownPartial.compareAndSet(false, true)
                                scope.launch(Dispatchers.Main) {
                                    if (!released && state.value.item?.uri == targetUri) {
                                        loadAutoSubCues(liveCues, userTriggered = firstLive)
                                    }
                                }
                            }
                        },
                    )
                    finalCues = tr.cues
                    savedFile = if (useAss) {
                        SpeechToTextClient.saveAssFile(
                            context = context,
                            videoTitle = targetTitle,
                            cues = tr.cues,
                            videoFile = videoFile,
                            langSuffix = targetAfter.code,
                        ) ?: tr.savedFile
                    } else {
                        tr.savedFile
                    }
                    noteLabel = "${targetAfter.label} ${if (useAss) "ASS" else "SRT"}"
                } else {
                    emitSmoothProgress("Syncing subtitle timestamps...", 94, 98)
                    finalCues = baseCues
                    val langTag = if (useDirectWhisperEnglish) "en" else spokenLanguageHint
                    savedFile = if (useAss) {
                        SpeechToTextClient.saveAssFile(
                            context = context,
                            videoTitle = targetTitle,
                            cues = baseCues,
                            videoFile = videoFile,
                            langSuffix = langTag,
                        )
                    } else {
                        SpeechToTextClient.saveSrtFile(
                            context = context,
                            videoTitle = targetTitle,
                            cues = baseCues,
                            videoFile = videoFile,
                            langSuffix = langTag,
                        )
                    }
                    noteLabel = when {
                        useDirectWhisperEnglish && useAss -> "Direct English (.ass)"
                        useDirectWhisperEnglish -> "Direct English (.srt)"
                        useAss -> "Styled (.ass)"
                        else -> null
                    }
                }

                if (savedFile != null && savedFile.exists()) {
                    Store.prefs(this@PlaybackService).edit().putString("custom_sub_$targetUri", savedFile.absolutePath).apply()
                }

                withContext(Dispatchers.Main) {
                    if (released || state.value.item?.uri != targetUri) return@withContext
                    autoSubStatus.value = AutoSubStatus.Success(
                        file = savedFile,
                        count = finalCues.size,
                        provider = result.provider,
                        note = noteLabel
                    )
                    loadAutoSubCues(finalCues, userTriggered = !shownPartial.get() || 9999 in selectedSubTracks)
                    val polishTag = SpeechToTextClient.lastGeminiPolishStatus
                    android.widget.Toast.makeText(
                        context,
                        "AI Subtitles ready (${finalCues.size} lines • $polishTag)",
                        android.widget.Toast.LENGTH_LONG
                    ).show()
                }
            } catch (e: Exception) {
                if (released || state.value.item?.uri != targetUri) {
                    autoSubStatus.value = AutoSubStatus.Idle
                    return@launch
                }
                val cleanErr = SpeechToTextClient.sanitizeErrorMessage(e.message)
                autoSubStatus.value = AutoSubStatus.Error(cleanErr)
                withContext(Dispatchers.Main) {
                    android.widget.Toast.makeText(context, "AI Subtitles error: $cleanErr", android.widget.Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    fun translateActiveSubtitles(context: Context, target: SubtitleTranslator.TargetLanguage) {
        translateSubtitleTrack(context, target.toLanguageSpec(), sourceTrackId = null, dualMode = false)
    }

    fun translateSubtitleTrack(
        context: Context,
        target: SubtitleTranslator.LanguageSpec,
        sourceTrackId: Int? = null,
        dualMode: Boolean = false,
    ) {
        val item = state.value.item ?: return
        if (autoSubStatus.value is AutoSubStatus.Processing) return
        if (!AiAccessGate.isUnlocked(context)) {
            autoSubStatus.value = AutoSubStatus.Error("Cloud AI restricted")
            return
        }
        val sourceCues = if (sourceTrackId != null) {
            cuesForTrackId(sourceTrackId).ifEmpty { activeSubtitleCues() }
        } else {
            activeSubtitleCues()
        }
        if (sourceCues.isEmpty()) {
            autoSubStatus.value = AutoSubStatus.Error("Load or generate subtitles first")
            return
        }
        val targetUri = item.uri
        val targetTitle = item.title
        autoSubStatus.value = AutoSubStatus.Processing("Translating to ${target.label}...", 5)
        scope.launch(Dispatchers.IO) {
            val shownPartial = java.util.concurrent.atomic.AtomicBoolean(false)
            try {
                val uri = Uri.parse(targetUri)
                val videoFile = resolveLocalFile(uri)
                val res = SubtitleTranslator.translateCues(
                    context = context,
                    cues = sourceCues,
                    target = target,
                    videoTitle = targetTitle,
                    videoFile = videoFile,
                    isCancelled = { released || state.value.item?.uri != targetUri },
                    onProgress = { label, pct ->
                        if (!released && state.value.item?.uri == targetUri) {
                            autoSubStatus.value = AutoSubStatus.Processing(label, pct)
                        }
                    },
                    onPartialCues = { liveCues ->
                        if (liveCues.isNotEmpty() && !released && state.value.item?.uri == targetUri) {
                            val first = shownPartial.compareAndSet(false, true)
                            scope.launch(Dispatchers.Main) {
                                if (!released && state.value.item?.uri == targetUri) {
                                    if (!dualMode && first) {
                                        selectedSubTracks.clear()
                                    } else if (dualMode && sourceTrackId != null) {
                                        selectedSubTracks.add(sourceTrackId)
                                    }
                                    loadAutoSubCues(liveCues, userTriggered = first)
                                }
                            }
                        }
                    },
                )
                if (released || state.value.item?.uri != targetUri) return@launch
                withContext(Dispatchers.Main) {
                    if (released || state.value.item?.uri != targetUri) return@withContext
                    val savedFile = res.savedFile
                    if (savedFile != null && savedFile.exists()) {
                        rememberImportedSubtitle(targetUri, savedFile.absolutePath)
                        if (!dualMode) {
                            selectedSubTracks.clear()
                        } else {
                            selectedSubTracks.remove(9999)
                            if (sourceTrackId != null) selectedSubTracks.add(sourceTrackId)
                        }
                        val existingId = externalSpuPathsById.entries.firstOrNull { it.value == savedFile.absolutePath }?.key
                        if (existingId != null) {
                            externalCuesBySpuId[existingId] = res.cues
                            selectedSubTracks.add(existingId)
                            syncSubtitleTracks(savedFile.nameWithoutExtension, persistName = !dualMode)
                        } else {
                            addSubtitle(savedFile.absolutePath, selectExtra = true)
                        }
                    } else {
                        if (!dualMode) selectedSubTracks.clear()
                        loadAutoSubCues(res.cues, userTriggered = true)
                    }
                    autoSubStatus.value = AutoSubStatus.Success(
                        file = savedFile,
                        count = res.cues.size,
                        provider = res.engineLabel,
                        note = "${target.label} SRT",
                    )
                    android.widget.Toast.makeText(
                        context,
                        "${target.label} subtitles ready (${res.cues.size})",
                        android.widget.Toast.LENGTH_SHORT
                    ).show()
                }
            } catch (e: Exception) {
                if (released || state.value.item?.uri != targetUri) {
                    autoSubStatus.value = AutoSubStatus.Idle
                    return@launch
                }
                val cleanErr = SpeechToTextClient.sanitizeErrorMessage(e.message)
                autoSubStatus.value = AutoSubStatus.Error(cleanErr)
            }
        }
    }

    fun seekCue(forward: Boolean): Boolean {
        val current = timeline.value.position
        val target = if (forward) {
            PlaybackRules.findNextCue(activeCues, current) ?: (current + 5000L)
        } else {
            PlaybackRules.findPrevCue(activeCues, current) ?: (current - 5000L)
        }
        val safe = PlaybackRules.safeSeek(target, timeline.value.duration)
        seek(safe)
        return true
    }

    fun addSubtitle(path: String, selectExtra: Boolean = false): Boolean {
        if (path in externalSubtitles) {
            if (selectExtra) {
                val existingId = externalSpuPathsById.entries.firstOrNull { it.value == path }?.key
                if (existingId != null) {
                    userModifiedSubtitles = true
                    selectedSubTracks.add(existingId)
                    syncSubtitleTracks(persistName = false)
                }
            }
            return true
        }

        val parsed = runCatching {
            val file = java.io.File(path)
            if (file.isFile && file.length() < 5 * 1024 * 1024) {
                PlaybackRules.parseSubtitleCues(readSubtitleText(file))
            } else emptyList()
        }.getOrDefault(emptyList())

        val effectivePath = if (
            parsed.isNotEmpty() &&
            (path.endsWith(".srt", ignoreCase = true) || path.endsWith(".vtt", ignoreCase = true))
        ) {
            runCatching {
                val assContent = SubtitleStyle.load(this).toAssDocument(parsed)
                val baseName = java.io.File(path).nameWithoutExtension.replace(Regex("[^A-Za-z0-9_-]"), "_")
                val assFile = java.io.File(cacheDir, "${baseName}_${System.currentTimeMillis()}.ass")
                assFile.writeText(assContent)
                convertedStreamSubPaths.add(assFile.absolutePath)
                assFile.absolutePath
            }.getOrDefault(path)
        } else {
            path
        }

        if (selectExtra && parsed.isNotEmpty() && PlaybackRules.isStreamUrl(state.value.item?.uri ?: "")) {
            loadAutoSubCues(parsed, userTriggered = true)
            externalSubtitles.add(path)
            return true
        }

        val existingBefore = player.spuTracks?.map { it.id }?.filter { it >= 0 }?.toSet().orEmpty()
        val req = ExternalAddRequest(
            path = effectivePath,
            label = java.io.File(path).nameWithoutExtension,
            cues = parsed,
            selectExtra = selectExtra,
            knownIdsBeforeAdd = existingBefore,
        )
        pendingExternalAdds.addLast(req)

        val result = player.addSlave(org.videolan.libvlc.interfaces.IMedia.Slave.Type.Subtitle, effectivePath, false)
        if (!result) {
            pendingExternalAdds.remove(req)
            return false
        }

        externalSubtitles.add(path)
        refreshTracks(false)
        subtitleCuesRevision.value++
        if (selectExtra) syncSubtitleTracks(persistName = false)
        return true
    }

    /** FreeType is configured at LibVLC construction, so reopen the current item in place. */
    fun subtitleStyle(style: SubtitleStyle) {
        val previous = SubtitleStyle.load(this)
        if (previous == style) return
        style.save(this)
        subtitleStyleRevision.value++
        if (previous.options() == style.options() || (resolvePrimaryHwTrack() < 0 && previous.encoding == style.encoding)) {
            updateSubtitlePlacement(controlsVisible)
            return
        }
        // For active network streams, do NOT tear down LibVLC — it destroys the HTTP connection.
        // Instead, just update the subtitle placement and let LibVLC handle the style natively.
        val currentItem = state.value.item
        if (currentItem != null && PlaybackRules.isStreamUrl(currentItem.uri)) {
            updateSubtitlePlacement(controlsVisible)
            return
        }
        endTemporarySpeed()
        val prior = state.value.copy(playing = state.value.playing && !requestedPause)
        if (prior.item == null) return
        opening?.cancel()
        pendingStyleRestore = prior
        pendingStyleTracks = prior
        player.setEventListener(null)
        player.stop()
        if (videoAttached) player.detachViews()
        activeDescriptor?.close()
        activeDescriptor = null
        player.release()
        vlc.release()
        val initialEffects = AudioEffectSettings.load(this)
        effectSettings.value = initialEffects
        vlc = createVlc(initialEffects)
        player = MediaPlayer(vlc).apply { setUseOrientationFromBounds(true) }
        audioEffects.apply(player, effectSettings.value)
        applyVolume()
        bindPlayerEvents()
        val useTexture = Store.prefs(this).getBoolean("use_texture_view", false)
        videoLayout?.takeIf { !surfaceSuspended }?.let {
            player.attachViews(it, null, true, useTexture)
            it.findViewById<android.view.SurfaceView>(org.videolan.R.id.surface_subtitles)?.apply {
                setZOrderMediaOverlay(true)
                holder.setFormat(android.graphics.PixelFormat.TRANSLUCENT)
            }
        }
        openCurrent(prior.position, restore = false, keepSubtitleChoice = true)
    }

    fun updateSubtitlePosition(bottomPercent: Int) {
        val style = SubtitleStyle.load(this).copy(bottomMargin = bottomPercent.coerceIn(0, 40), legacyMargin = null)
        style.save(this)
        subtitleStyleRevision.value++
        updateSubtitlePlacement(controlsVisible)
    }

    fun updateSubtitleScale(scalePercent: Int) {
        val style = SubtitleStyle.load(this).copy(scale = scalePercent.coerceIn(50, 300))
        style.save(this)
        subtitleStyleRevision.value++
        val layout = videoLayout ?: return
        layout.post {
            val surface = layout.findViewById<android.view.SurfaceView>(org.videolan.R.id.surface_subtitles) ?: return@post
            val scaleFactor = (scalePercent / 100f).coerceIn(0.5f, 3.0f)
            surface.pivotX = surface.width / 2f
            surface.pivotY = surface.height * 0.92f
            surface.scaleX = scaleFactor
            surface.scaleY = scaleFactor
        }
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        val currentItem = state.value.item
        val isAudio = currentItem?.audio == true
        val isPlaying = state.value.playing
        if (currentItem != null && currentItem.audio) {
            val pos = state.value.position.coerceAtLeast(timeline.value.position)
            LastPlaybackStore.save(applicationContext, currentItem, pos)
        }
        if (isAudio && isPlaying) {
            // Keep music playing in background foreground service just like Spotify
            updateNotification()
        } else if (isAudio) {
            // Keep paused audio session & notification anchored so Control Center resumes Mica
            updateSession(forceState = true)
            updateNotification()
        } else {
            stopPlayback()
        }
        super.onTaskRemoved(rootIntent)
    }

    fun isReleased(): Boolean = released

    fun stopPlayback() {
        if (released) return
        endTemporarySpeed()
        saveFinalPosition()
        Library.videoPlaybackActive.value = false
        opening?.cancel()
        dimensionProbe?.cancel()
        demuxJob?.cancel()
        artworkJob?.cancel()
        notifSyncJob?.cancel()
        bufferingWatchdog?.cancel()
        autoQueueJob?.cancel()
        coldStartResolveJob?.cancel()
        coldStartResolveJob = null
        invalidateGaplessPreload()
        musicEngine?.stop()
        usingMusicEngine = false
        activeTrackId = ""
        preloadedRetried403Ids.clear()
        autoQueueActive.value = false
        autoQueueLoading.value = false
        autoQueueSeedTitle.value = null
        lastAutoQueueSeedKey = null
        pendingStyleRestore = null
        pendingPlayback = false
        requestedPause = false
        finished = false
        clearSeek()
        queue = emptyList()
        queueItems.value = emptyList()
        index = 0
        if (::player.isInitialized) {
            player.detachViews()
            val fd = activeDescriptor
            activeDescriptor = null
            scope.launch(Dispatchers.IO) {
                vlcMutex.withLock {
                    if (!released) runCatching { player.stop() }
                    runCatching { fd?.close() }
                }
            }
        }
        abandonFocus()
        session.isActive = false
        stopForeground(STOP_FOREGROUND_REMOVE)
        val nm = getSystemService(NotificationManager::class.java)
        nm.cancel(10)
        nm.cancel(11)
        if (::dynamicIsland.isInitialized) dynamicIsland.hide()
        state.value = PlayerState(closed = false)
        timeline.value = PlaybackTimeline()
        stopSelf()
    }

    private fun saveFinalPosition() {
        val value = state.value
        val item = value.item ?: return
        val done = finished || PlaybackRules.completed(value.position, value.duration)
        if (item.audio) {
            LastPlaybackStore.save(applicationContext, item, if (done) 0L else value.position)
        }
        Thread {
            Store.db(applicationContext).dao().save(SavedMedia().apply {
                uri = item.uri; title = item.title; watched = done
                position = if (done) 0 else value.position; updated = System.currentTimeMillis()
            })
        }.start()
    }

    private fun releasePlayback() {
        if (released) return
        endTemporarySpeed()
        released = true
        coldStartResolveJob?.cancel()
        coldStartResolveJob = null
        runCatching { Store.prefs(this).unregisterOnSharedPreferenceChangeListener(prefChangeListener) }
        audioManager.unregisterAudioDeviceCallback(routeCallback)
        invalidateGaplessPreload()
        musicEngine?.release()
        musicEngine = null
        usingMusicEngine = false
        Library.videoPlaybackActive.value = false
        opening?.cancel()
        pendingStyleRestore = null
        pendingPlayback = false
        clearSeek()
        dimensionProbe?.cancel()
        artworkJob?.cancel()
        notifSyncJob?.cancel()
        bufferingWatchdog?.cancel()
        scope.cancel()
        player.setEventListener(null)
        player.detachViews()
        val p = player
        val v = vlc
        val fd = activeDescriptor
        activeDescriptor = null
        Thread {
            runCatching { p.stop() }
            runCatching { p.release() }
            runCatching { v.release() }
            runCatching { fd?.close() }
        }.start()
        abandonFocus()
        session.isActive = false
        stopForeground(STOP_FOREGROUND_REMOVE)
        val nm = getSystemService(NotificationManager::class.java)
        nm.cancel(10)
        nm.cancel(11)
        if (::dynamicIsland.isInitialized) dynamicIsland.hide()
    }

    private fun requestFocus(): Boolean {
        if (focusHeld) return true
        focusHeld = audioManager.requestAudioFocus(focus) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        return focusHeld
    }

    private fun abandonFocus() {
        audioManager.abandonAudioFocusRequest(focus)
        focusHeld = false
    }

    private fun savePosition(watched: Boolean = false) {
        val current = state.value
        val item = current.item ?: return
        val complete =
            watched || finished || PlaybackRules.completed(current.position, current.duration)
        // For stream URLs, never save a near-end position that would cause resume at the live edge
        val isStream = PlaybackRules.isStreamUrl(item.uri)
        val effectivePosition = if (isStream && (complete || current.duration <= 0L || current.position >= current.duration - 5000L)) 0L
            else if (complete) 0 else current.position
        if (item.audio) {
            LastPlaybackStore.save(applicationContext, item, effectivePosition)
        }
        val row =
            SavedMedia().apply {
                uri = item.uri
                title = item.title
                position = effectivePosition
                updated = System.currentTimeMillis()
                this.watched = complete
            }
        scope.launch(Dispatchers.IO) { Store.db(this@PlaybackService).dao().save(row) }
    }

    private fun action(action: String): PendingIntent {
        val intent = Intent(this, PlaybackService::class.java).setAction(action)
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        val needsForeground = action == "play" || action == "toggle" || action == "next" || action == "previous"
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && needsForeground) {
            PendingIntent.getForegroundService(this, action.hashCode(), intent, flags)
        } else {
            PendingIntent.getService(this, action.hashCode(), intent, flags)
        }
    }

    private fun trimNotificationDarkBorders(src: Bitmap): Bitmap {
        if (Build.VERSION.SDK_INT >= 26 && src.config == Bitmap.Config.HARDWARE) return src
        val w = src.width
        val h = src.height
        if (w < 32 || h < 32) return src

        fun isSolidDarkLine(isRow: Boolean, fixedIdx: Int): Boolean {
            val len = if (isRow) w else h
            val step = (len / 16).coerceAtLeast(1)
            var sum = 0L
            var sumSq = 0L
            var minLum = 255
            var maxLum = 0
            var count = 0
            var i = 0
            while (i < len) {
                val px = if (isRow) src.getPixel(i, fixedIdx) else src.getPixel(fixedIdx, i)
                val lum = (((px shr 16) and 0xFF) * 3 + ((px shr 8) and 0xFF) * 6 + (px and 0xFF)) / 10
                sum += lum
                sumSq += lum.toLong() * lum.toLong()
                if (lum < minLum) minLum = lum
                if (lum > maxLum) maxLum = lum
                count++
                i += step
            }
            if (count == 0) return false
            val mean = sum.toDouble() / count
            if (mean >= 18.0) return false
            val variance = (sumSq.toDouble() / count) - (mean * mean)
            return variance <= 25.0 && (maxLum - minLum) <= 20
        }

        val maxTrimY = (h * 0.22f).toInt()
        val maxTrimX = (w * 0.22f).toInt()
        var top = 0
        while (top < maxTrimY && isSolidDarkLine(true, top)) top++
        var bottom = h - 1
        while (bottom > h - 1 - maxTrimY && isSolidDarkLine(true, bottom)) bottom--
        var left = 0
        while (left < maxTrimX && isSolidDarkLine(false, left)) left++
        var right = w - 1
        while (right > w - 1 - maxTrimX && isSolidDarkLine(false, right)) right--
        if (top < 4 && (h - 1 - bottom) < 4 && left < 4 && (w - 1 - right) < 4) return src
        val newW = (right - left + 1).coerceAtLeast(1)
        val newH = (bottom - top + 1).coerceAtLeast(1)
        if (newW < w / 2 || newH < h / 2) return src
        return runCatching { Bitmap.createBitmap(src, left, top, newW, newH) }.getOrDefault(src)
    }

    /**
     * Produces a crisp 1:1 square notification / MediaSession bitmap safely under Android's 1 MB Binder IPC cap:
     * - Trims solid dark letterbox/pillarbox borders (low-variance guard protects dark covers)
     * - Center-crops to exact 1:1 square
     * - Bilinear scales to 512x512 RGB_565 (524 KB) or 384x384 ARGB_8888 (589 KB) if alpha is needed
     */
    private fun scaleForNotification(source: Bitmap): Bitmap {
        if (source.width <= 0 || source.height <= 0) return source
        val trimmed = trimNotificationDarkBorders(source)
        val side = minOf(trimmed.width, trimmed.height)
        val cropX = ((trimmed.width - side) / 2).coerceAtLeast(0)
        val cropY = ((trimmed.height - side) / 2).coerceAtLeast(0)
        val square = if (trimmed.width == trimmed.height) trimmed else {
            runCatching { Bitmap.createBitmap(trimmed, cropX, cropY, side, side) }.getOrDefault(trimmed)
        }
        val useAlpha = square.hasAlpha()
        val targetDim = if (useAlpha) 384 else 512
        val targetConfig = if (useAlpha) Bitmap.Config.ARGB_8888 else Bitmap.Config.RGB_565
        return runCatching {
            val scaled = if (square.width == targetDim && square.height == targetDim) {
                square
            } else {
                Bitmap.createScaledBitmap(square, targetDim, targetDim, /* filter = */ true)
            }
            if (scaled.config != targetConfig) {
                scaled.copy(targetConfig, false) ?: scaled
            } else {
                scaled
            }
        }.getOrDefault(square)
    }

    private fun handleOnlineAudioFallback(currentItem: MediaItem) {
        if (retried) return
        val isLiveFlac = currentItem.sourceVideoId.startsWith("flac_") || currentItem.uri.contains("flac", true) || currentItem.uri.contains("motherearth", true)
        if (isLiveFlac) return
        retried = true
        opening?.cancel()
        AudioStreamResolver.invalidate(currentItem.title, currentItem.artist, extractVideoId(currentItem))
        state.value = state.value.copy(buffering = true, error = null)
        val failedIndex = index
        val failedUri = currentItem.uri
        val requestTrackId = activeTrackId
        val wasPlaying = !requestedPause
        scope.launch(Dispatchers.IO) {
            val fallback = AudioStreamResolver.resolveAlternateStream(
                title = currentItem.title,
                artist = currentItem.artist,
                ytVideoId = extractVideoId(currentItem),
                rawThumbUrl = currentItem.thumbUri ?: "",
                excludeUrl = failedUri,
                context = this@PlaybackService,
            )
            withContext(Dispatchers.Main) {
                if (released || activeTrackId != requestTrackId) return@withContext
                if (fallback != null && fallback.streamUrl.isNotBlank() && fallback.streamUrl != failedUri) {
                    fallback.loudnessDb?.let { resolvedLoudnessByTrackId[requestTrackId] = it }
                    val updated = currentItem.copy(
                        uri = fallback.streamUrl,
                        thumbUri = fallback.hdThumbUrl.ifBlank { currentItem.thumbUri ?: "" },
                        streamUserAgent = fallback.userAgent,
                    )
                    val mutable = queue.toMutableList()
                    if (failedIndex in mutable.indices) {
                        mutable[failedIndex] = updated
                        queue = mutable
                    } else {
                        queue = listOf(updated)
                        index = 0
                    }
                    queueItems.value = queue
                    openCurrent(0L, restore = false, autoPlay = wasPlaying)
                } else if (index + 1 < queue.size) {
                    next()
                } else {
                    state.value = state.value.copy(
                        error = "Unable to stream this track right now. Tap to retry or pick another song.",
                        playing = false,
                        buffering = false,
                    )
                    abandonFocus()
                    updateNotification()
                    stopForeground(STOP_FOREGROUND_DETACH)
                }
            }
        }
    }

    fun currentSessionArtwork(item: MediaItem): Bitmap? {
        val key = "${item.uri}::${item.title}"
        return if (sessionArtKey == key) sessionArtworkBitmap else null
    }

    private fun loadNotificationArtwork(targetItem: MediaItem) {
        val targetKey = "${targetItem.uri}::${targetItem.title}"
        if (sessionArtKey == targetKey && sessionArtworkBitmap != null) return
        artworkJob?.cancel()
        sessionArtKey = targetKey

        // 0ms instant RAM cache check — reject small (<300px) list-row thumbnails so notifications stay crisp
        val needsOstUpgrade = targetItem.audio && ArtworkSanitizer.isCompilationArtworkUrl(targetItem.thumbUri, targetItem.title)
        val instantCandidate = if (needsOstUpgrade) null else {
            targetItem.thumbUri?.takeIf { it.isNotBlank() }?.let { OnlineImageCache.get(it) }
                ?: OnlineImageCache.get("libart::${targetItem.uri}::${targetItem.title}".lowercase())
        }
        val instantBmp = instantCandidate?.takeIf { minOf(it.width, it.height) >= 300 }
        if (instantBmp != null) {
            val scaled = scaleForNotification(instantBmp)
            sessionArtworkBitmap = scaled
            val mood = extractAdaptiveMoodColors(scaled)
            sessionArtworkColor = android.graphics.Color.rgb(
                (mood.primary.red * 255).toInt(),
                (mood.primary.green * 255).toInt(),
                (mood.primary.blue * 255).toInt(),
            )
            if (targetItem.audio) {
                app.mica.widget.MicaWidgetUpdater.refreshAll(applicationContext)
            }
            return
        }

        // Clear stale artwork from the previous track immediately so old art never lingers
        sessionArtworkBitmap = null
        sessionArtworkColor = android.graphics.Color.rgb(12, 24, 42)
        if (targetItem.audio) {
            app.mica.widget.MicaWidgetUpdater.refreshAll(applicationContext)
        }

        artworkJob = scope.launch(Dispatchers.IO) {
            try {
                val effectiveThumbUri = if (needsOstUpgrade) {
                    ArtworkSanitizer.fetchOfficialOstThumb(
                        trackTitle = targetItem.title,
                        artist = targetItem.artist,
                        currentThumbUrl = targetItem.thumbUri.orEmpty(),
                    )?.also { upgraded ->
                        withContext(Dispatchers.Main) {
                            val active = state.value.item
                            if (!released && active != null && "${active.uri}::${active.title}" == targetKey) {
                                state.value = state.value.copy(item = active.copy(thumbUri = upgraded))
                            }
                        }
                    } ?: targetItem.thumbUri
                } else {
                    targetItem.thumbUri
                }
                val loaded: Bitmap? = if (targetItem.audio) {
                    TrackArtworkStore.resolveAndCacheCover(
                        context = this@PlaybackService,
                        uri = targetItem.uri,
                        title = targetItem.title,
                        artist = targetItem.artist,
                        existingThumbUri = effectiveThumbUri,
                    )
                } else {
                    runCatching { Library.thumbnail(this@PlaybackService, targetItem) }.getOrNull()
                }
                if (loaded != null) {
                    val scaled = scaleForNotification(loaded)
                    val mood = extractAdaptiveMoodColors(scaled)
                    val dominantArgb = android.graphics.Color.rgb(
                        (mood.primary.red * 255).toInt(),
                        (mood.primary.green * 255).toInt(),
                        (mood.primary.blue * 255).toInt(),
                    )
                    withContext(Dispatchers.Main) {
                        val active = state.value.item
                        if (!released && active != null && "${active.uri}::${active.title}" == targetKey) {
                            sessionArtworkBitmap = scaled
                            sessionArtworkColor = dominantArgb
                            updateSession(forceMetadata = true)
                            updateNotification()
                            if (active.audio) {
                                app.mica.widget.MicaWidgetUpdater.refreshAll(applicationContext)
                            }
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {}
        }
    }

    private fun notification(): android.app.Notification {
        val open =
            PendingIntent.getActivity(
                this,
                0,
                Intent(this, MainActivity::class.java).putExtra("show_player", true),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        val curItem = state.value.item
        val title = curItem?.title?.takeIf { it.isNotBlank() } ?: "MICA"
        val artist = curItem?.artist?.takeIf { it.isNotBlank() && !it.equals("Unknown", true) && !it.equals("Unknown Artist", true) }
            ?: "MICA"
        val builder = NotificationCompat.Builder(this, "playback")
            .setSmallIcon(R.drawable.ic_launcher)
            .setContentTitle(title)
            .setContentText(artist)
            .setSubText("MICA")
            .setCategory(NotificationCompat.CATEGORY_TRANSPORT)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setColor(sessionArtworkColor)
            .setColorized(true)
            .setContentIntent(open)
            .setDeleteIntent(action("dismiss_notif"))
            .setOnlyAlertOnce(true)
            .setWhen(System.currentTimeMillis())
            .setShowWhen(false)
            .setSilent(true)
            .setOngoing(state.value.playing || state.value.buffering)
            .addAction(
                if (shuffleEnabled.value) R.drawable.ic_notif_shuffle else R.drawable.ic_notif_repeat,
                if (shuffleEnabled.value) "Shuffle" else "Repeat",
                action(if (shuffleEnabled.value) "toggle_repeat" else "toggle_shuffle")
            )
            .addAction(R.drawable.ic_notif_prev, "Previous", action("previous"))
            .addAction(
                if (state.value.playing) R.drawable.ic_notif_pause
                else R.drawable.ic_notif_play,
                if (state.value.playing) "Pause" else "Play",
                action(if (state.value.playing) "pause" else "play"),
            )
            .addAction(R.drawable.ic_notif_next, "Next", action("next"))
            .addAction(
                if (currentTrackLiked) R.drawable.ic_notif_liked else R.drawable.ic_notif_like_add,
                if (currentTrackLiked) "Unlike" else "Like",
                action("toggle_like")
            )
            .setStyle(
                CompatMediaStyle()
                    .setMediaSession(MicaMediaLibraryService.activeCompatToken() ?: session.sessionToken)
                    .setShowActionsInCompactView(1, 2, 3)
            )
        sessionArtworkBitmap?.let { builder.setLargeIcon(it) }
        return builder.build()
    }

    private fun shouldShowNotification(): Boolean {
        val itm = state.value.item ?: return false
        // Only show notification for audio playback; video stays inside the app with no notification
        return itm.audio
    }

    private fun ensureForegroundForColdStart() {
        if (released || !::session.isInitialized) return
        session.isActive = false
        runCatching {
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(
                    10,
                    notification(),
                    android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK,
                )
            } else {
                startForeground(10, notification())
            }
        }.onFailure { err ->
            android.util.Log.e("MSPlayer", "startForeground failed on cold start", err)
        }
    }

    private fun foreground() {
        if (!shouldShowNotification()) {
            session.isActive = false
            val nm = getSystemService(NotificationManager::class.java)
            nm.cancel(10)
            nm.cancel(11)
            if (Build.VERSION.SDK_INT >= 24) {
                stopForeground(STOP_FOREGROUND_REMOVE)
            } else {
                @Suppress("DEPRECATION")
                stopForeground(true)
            }
            if (::dynamicIsland.isInitialized) dynamicIsland.hide()
            return
        }
        val media3Ready = MicaMediaLibraryService.activeCompatToken() != null
        session.isActive = !media3Ready
        if (Build.VERSION.SDK_INT >= 29)
            startForeground(
                10,
                notification(),
                android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK,
            )
        else startForeground(10, notification())
        updateDynamicIsland()
    }

    fun setAppInForeground(inForeground: Boolean) {
        appInForeground = inForeground
        if (inForeground) {
            if (::dynamicIsland.isInitialized) dynamicIsland.hide()
        } else {
            updateDynamicIsland()
        }
    }

    fun refreshNotification() {
        if (released) return
        if (state.value.item != null) {
            updateNotification()
        } else if (::dynamicIsland.isInitialized) {
            dynamicIsland.hide()
        }
    }

    private fun refreshLikedStatus(item: MediaItem) {
        if (likedTrackUri == item.uri) return
        likedTrackUri = item.uri
        scope.launch(Dispatchers.IO) {
            val liked = runCatching {
                Store.db(this@PlaybackService).dao().entries("Favorites").any { it.uri == item.uri }
            }.getOrDefault(false)
            withContext(Dispatchers.Main) {
                if (!released && state.value.item?.uri == item.uri && currentTrackLiked != liked) {
                    currentTrackLiked = liked
                    isCurrentTrackLiked.value = liked
                    updateSession(forceState = true)
                    updateDynamicIsland()
                }
            }
        }
    }

    fun toggleCurrentTrackLike() {
        val item = state.value.item ?: return
        val newLiked = !currentTrackLiked
        currentTrackLiked = newLiked
        isCurrentTrackLiked.value = newLiked
        likedTrackUri = item.uri
        updateSession(forceState = true)
        updateDynamicIsland()
        updateNotification()
        scope.launch(Dispatchers.IO) {
            runCatching {
                val dao = Store.db(this@PlaybackService).dao()
                if (newLiked) {
                    dao.add(PlaylistEntry().apply {
                        playlist = "Favorites"
                        uri = item.uri
                        title = item.title
                        added = System.currentTimeMillis()
                    })
                    sessionArtworkBitmap?.let { bmp ->
                        TrackArtworkStore.saveBitmap(
                            this@PlaybackService,
                            item.uri,
                            item.title,
                            item.artist,
                            bmp,
                            item.thumbUri ?: "",
                        )
                    }
                } else {
                    dao.remove("Favorites", item.uri)
                }
            }
            CloudLibrarySync.notifyLibraryChanged()
            if (CloudLibrarySync.getUsername(this@PlaybackService).isNotBlank()) {
                runCatching { CloudLibrarySync.syncNow(this@PlaybackService) }
            }
        }
    }

    private fun scheduleMediaNotificationSync() {
        notifSyncJob?.cancel()
        notifSyncJob = scope.launch {
            delay(180L)
            if (released || state.value.item == null) return@launch
            if (!shouldShowNotification()) {
                session.isActive = false
                val nm = getSystemService(NotificationManager::class.java)
                nm.cancel(10)
                nm.cancel(11)
                return@launch
            }
            updateSession(forceMetadata = true, forceState = true)
            getSystemService(NotificationManager::class.java).notify(10, notification())
            updateDynamicIsland()
        }
    }

    private fun updateDynamicIsland() {
        if (!::dynamicIsland.isInitialized) return
        val cur = state.value
        val curItem = cur.item
        if (curItem == null || !curItem.audio) {
            dynamicIsland.hide()
            return
        }
        refreshLikedStatus(curItem)
        val title = curItem.title.takeIf { it.isNotBlank() } ?: "MICA"
        val artist = curItem.artist.takeIf { it.isNotBlank() && !it.equals("Unknown", true) && !it.equals("Unknown Artist", true) }
            ?: "MICA"
        dynamicIsland.update(
            DynamicIslandController.Snapshot(
                title = title,
                artist = artist,
                playing = cur.playing,
                positionMs = cur.position.coerceAtLeast(0L),
                durationMs = cur.duration.coerceAtLeast(0L),
                artwork = sessionArtworkBitmap,
                accentColor = sessionArtworkColor,
                liked = currentTrackLiked,
                shuffle = shuffleEnabled.value,
            ),
            appInForeground = appInForeground,
        )
    }

    private fun updateNotification() {
        state.value.item?.let { refreshLikedStatus(it) }
        val nm = getSystemService(NotificationManager::class.java)
        if (!shouldShowNotification()) {
            session.isActive = false
            nm.cancel(10)
            nm.cancel(11)
            if (Build.VERSION.SDK_INT >= 24) {
                stopForeground(STOP_FOREGROUND_REMOVE)
            } else {
                @Suppress("DEPRECATION")
                stopForeground(true)
            }
            if (::dynamicIsland.isInitialized) dynamicIsland.hide()
            return
        }
        updateSession()
        nm.notify(10, notification())
        nm.cancel(11)
        updateDynamicIsland()
        val curItem = state.value.item
        if (curItem?.audio == true) {
            liveTrackTitle = curItem.title
            liveTrackArtist = curItem.artist
            liveTrackUri = curItem.uri
            liveTrackThumbUri = curItem.thumbUri
            liveTrackArtwork = sessionArtworkBitmap
        }
        // The MICA Music Widget strictly updates for music/audio playback, NEVER for video streams!
        if (curItem?.audio == true) {
            MicaMusicWidgetProvider.updateWidget(
                this,
                state.value.playing,
                curItem.title.takeIf { it.isNotBlank() } ?: "MICA",
                curItem.artist.takeIf { it.isNotBlank() && !it.equals("Unknown", true) } ?: "The Universe of Entertainment",
                sessionArtworkBitmap,
                posMs = state.value.position,
                durMs = state.value.duration,
                isLiked = currentTrackLiked,
                isRepeat = repeatMode.value != "off",
                trackUri = curItem.uri
            )
            app.mica.widget.MicaWidgetUpdater.refreshAll(applicationContext)
        }
    }

    private fun updateSession(forceMetadata: Boolean = false, forceState: Boolean = false) {
        val value = state.value
        val curItem = value.item
        // Single-session guarantee (never 2, never 0): keep legacy MediaSessionCompat active
        // ONLY while Media3's MicaMediaLibraryService isn't attached yet; once attached, hand off cleanly.
        val media3Ready = MicaMediaLibraryService.activeCompatToken() != null
        val wantLegacyActive = !media3Ready && curItem != null
        if (session.isActive != wantLegacyActive) {
            session.isActive = wantLegacyActive
        }
        val title = curItem?.title?.takeIf { it.isNotBlank() } ?: "MICA"
        val artist = curItem?.artist?.takeIf { it.isNotBlank() && !it.equals("Unknown", true) && !it.equals("Unknown Artist", true) }
            ?: "MICA"
        val album = curItem?.folder?.takeIf { it.isNotBlank() && it != "Opened files" } ?: "MICA"
        val dur = value.duration.coerceAtLeast(0L)
        val art = sessionArtworkBitmap
        val artIdentity = if (art != null) "${sessionArtKey}#${art.hashCode()}" else "none"

        val metadataChanged = forceMetadata ||
            sessionMediaKey != curItem?.uri ||
            sessionTitle != title ||
            sessionArtist != artist ||
            sessionDuration != dur ||
            sessionArtIdentity != artIdentity

        if (curItem != null && metadataChanged) {
            val compactMediaId = "${curItem.uri.hashCode()}_${title.hashCode()}"
            val metaBuilder = MediaMetadataCompat.Builder()
                .putString(MediaMetadataCompat.METADATA_KEY_MEDIA_ID, compactMediaId)
                .putString(MediaMetadataCompat.METADATA_KEY_TITLE, title)
                .putString(MediaMetadataCompat.METADATA_KEY_DISPLAY_TITLE, title)
                .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, artist)
                .putString(MediaMetadataCompat.METADATA_KEY_ALBUM_ARTIST, artist)
                .putString(MediaMetadataCompat.METADATA_KEY_DISPLAY_SUBTITLE, artist)
                .putString(MediaMetadataCompat.METADATA_KEY_ALBUM, album)
                .putLong(MediaMetadataCompat.METADATA_KEY_DURATION, dur)
            if (art != null) {
                metaBuilder.putBitmap(MediaMetadataCompat.METADATA_KEY_ALBUM_ART, art)
            }
            curItem.thumbUri?.takeIf { it.startsWith("http") }?.let { httpArt ->
                metaBuilder.putString(MediaMetadataCompat.METADATA_KEY_ALBUM_ART_URI, httpArt)
            }
            session.setMetadata(metaBuilder.build())
            sessionMediaKey = curItem.uri
            sessionTitle = title
            sessionArtist = artist
            sessionDuration = dur
            sessionArtIdentity = artIdentity
        }
        val status = when {
            curItem == null -> PlaybackStateCompat.STATE_STOPPED
            value.buffering && !value.playing -> PlaybackStateCompat.STATE_BUFFERING
            value.playing -> PlaybackStateCompat.STATE_PLAYING
            else -> PlaybackStateCompat.STATE_PAUSED
        }
        val now = SystemClock.elapsedRealtime()
        // Android extrapolates the position from speed and timestamp. Avoid
        // rebroadcasting unchanged state on every UI timeline tick unless forced.
        if (
            !forceState &&
                status == sessionStatus &&
                value.rate == sessionRate &&
                kotlin.math.abs(value.position - sessionPosition) < 2000 &&
                now - sessionSentAt < 2000
        )
            return
        session.setShuffleMode(if (shuffleEnabled.value) PlaybackStateCompat.SHUFFLE_MODE_ALL else PlaybackStateCompat.SHUFFLE_MODE_NONE)
        val repMode = when (repeatMode.value) {
            "one" -> PlaybackStateCompat.REPEAT_MODE_ONE
            "all" -> PlaybackStateCompat.REPEAT_MODE_ALL
            else -> PlaybackStateCompat.REPEAT_MODE_NONE
        }
        session.setRepeatMode(repMode)
        session.setPlaybackState(
            PlaybackStateCompat.Builder()
                .setActions(
                    PlaybackStateCompat.ACTION_PLAY or
                        PlaybackStateCompat.ACTION_PAUSE or
                        PlaybackStateCompat.ACTION_PLAY_PAUSE or
                        PlaybackStateCompat.ACTION_SEEK_TO or
                        PlaybackStateCompat.ACTION_SKIP_TO_NEXT or
                        PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS or
                        PlaybackStateCompat.ACTION_STOP or
                        PlaybackStateCompat.ACTION_SET_SHUFFLE_MODE or
                        PlaybackStateCompat.ACTION_SET_REPEAT_MODE
                )
                .addCustomAction(
                    "toggle_like",
                    if (currentTrackLiked) "Unlike" else "Like",
                    if (currentTrackLiked) R.drawable.ic_notif_liked else R.drawable.ic_notif_like_add,
                )
                .addCustomAction(
                    if (shuffleEnabled.value) "toggle_repeat" else "toggle_shuffle",
                    if (shuffleEnabled.value) "Shuffle On (Tap for Repeat)" else "Repeat On (Tap for Shuffle)",
                    if (shuffleEnabled.value) R.drawable.ic_notif_shuffle else R.drawable.ic_notif_repeat,
                )
                .setState(
                    status,
                    value.position.coerceAtLeast(0L),
                    if (status == PlaybackStateCompat.STATE_PLAYING) value.rate else 0f,
                    now,
                )
                .build()
        )
        sessionStatus = status
        sessionRate = value.rate
        sessionSentAt = now
        sessionPosition = value.position
        MicaMediaLibraryService.syncFromPlaybackService(
            title = if (curItem != null) title else "MICA",
            artist = if (curItem != null) artist else "",
            album = if (curItem != null) album else "",
            uri = curItem?.uri.orEmpty(),
            mediaId = if (curItem != null) extractTrackId(curItem) else "",
            thumbUri = curItem?.thumbUri,
            positionMs = value.position.coerceAtLeast(0L),
            durationMs = dur,
            playing = curItem != null && status == PlaybackStateCompat.STATE_PLAYING,
            buffering = curItem != null && status == PlaybackStateCompat.STATE_BUFFERING,
            artworkBitmap = if (curItem != null) art else null,
        )
        MicaMediaLibraryService.updateCustomActions(currentTrackLiked, shuffleEnabled.value)
    }

    private val playbackWakeLock: android.os.PowerManager.WakeLock? by lazy {
        runCatching {
            val pm = getSystemService(Context.POWER_SERVICE) as android.os.PowerManager
            pm.newWakeLock(android.os.PowerManager.PARTIAL_WAKE_LOCK, "Mica::PlaybackWakeLock").apply {
                setReferenceCounted(false)
            }
        }.getOrNull()
    }

    private fun acquirePlaybackWakeLock() {
        runCatching {
            playbackWakeLock?.let { wl ->
                if (!wl.isHeld) wl.acquire(4 * 60 * 60 * 1000L)
            }
        }
    }

    private fun releasePlaybackWakeLock() {
        runCatching {
            playbackWakeLock?.let { wl ->
                if (wl.isHeld) wl.release()
            }
        }
    }

    private fun updateQuickTileState(playing: Boolean) {
        val changed = isCurrentlyPlaying != playing
        isCurrentlyPlaying = playing
        if (changed) {
            runCatching {
                android.service.quicksettings.TileService.requestListeningState(
                    applicationContext,
                    android.content.ComponentName(applicationContext, MicaQuickPlayTileService::class.java),
                )
            }
        }
        app.mica.widget.MicaWidgetUpdater.refreshAll(applicationContext)
    }

    override fun onDestroy() {
        if (activeService === this) activeService = null
        isServiceRunning = false
        updateQuickTileState(false)
        releasePlaybackWakeLock()
        demuxJob?.cancel()
        if (!released) {
            saveFinalPosition()
            releasePlayback()
        }
        runCatching { unregisterReceiver(noisy) }
        runCatching { unregisterReceiver(screenOffReceiver) }
        if (::dynamicIsland.isInitialized) dynamicIsland.hide()
        session.release()
        super.onDestroy()
    }
}
