package app.mica

import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem as Media3Item
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.pow

/**
 * Clean zero-grain music playback engine (ExoPlayer).
 * - Zero DynamicsProcessing, zero 3-band EQ, zero compressor, zero LoudnessEnhancer.
 * - Attenuation-only -14 LUFS leveling via player.volume = (duckMultiplier * gainSafe * sleepFade).coerceIn(0f, 1f)
 *   with a 30 ms ramp only when the gain jump exceeds 3 dB.
 * - Per-item isolated HTTP headers so a preloaded YouTube track never overwrites a JioSaavn track's Referer/UA.
 * - Lossless masters (FLAC/ALAC/WAV/RAW): automatic Android 14+ USB-C DAC
 *   MIXER_BEHAVIOR_BIT_PERFECT when supported via BitPerfectAudioController.
 */
@OptIn(UnstableApi::class)
class MicaMedia3MusicEngine(
    private val context: Context,
    private val callbacks: Callbacks? = null,
) {

    interface Callbacks {
        fun onPlayingChanged(playing: Boolean) {}
        fun onBufferingChanged(buffering: Boolean) {}
        fun onMediaItemTransition(mediaId: String?, reason: Int) {}
        fun onEnded() {}
        fun onError(mediaId: String?, isHttp403: Boolean, error: PlaybackException) {}
        fun onAudioFormatChanged(info: ActiveAudioFormatInfo?) {}
    }

    data class QueuedTrackMeta(
        val trackId: String,
        val streamUrl: String,
        val loudnessDb: Float? = null,
        val peak: Float? = null,
        val userAgent: String = DEFAULT_WEB_UA,
        val resolvedAtMs: Long = System.currentTimeMillis(),
    )

    companion object {
        private const val TAG = "MicaMedia3MusicEngine"
        private const val DEFAULT_WEB_UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36"
        private const val RAMP_DURATION_MS = 30L
        private const val RAMP_THRESHOLD_DB = 3.0f
        const val PRELOAD_MAX_AGE_MS = 15L * 60_000L
    }

    private val bitPerfect = BitPerfectAudioController(context)
    private val mainHandler = Handler(Looper.getMainLooper())
    private var rampRunnable: Runnable? = null

    private var normalizationEnabled: Boolean =
        Store.prefs(context).getBoolean("audio_volume_leveling", true)
    private var currentGainSafe: Float = 1.0f
    private var duckMultiplier: Float = 1.0f
    private var sleepFadeMultiplier: Float = 1.0f
    private var isLosslessBypassActive: Boolean = false
    private var activeUserAgent: String = DEFAULT_WEB_UA

    private val queuedMetaByMediaId = LinkedHashMap<String, QueuedTrackMeta>()
    @Volatile
    private var activeAudioFormatSnapshot: ActiveAudioFormatInfo? = null
    var preloadedTrackId: String? = null
        private set
    var preloadedResolvedAtMs: Long = 0L
        private set

    private val renderersFactory = object : DefaultRenderersFactory(context) {
        override fun buildAudioSink(
            context: Context,
            enableFloatOutput: Boolean,
            enableAudioTrackPlaybackParams: Boolean,
        ): AudioSink {
            // Preserve full 32-bit float headroom before hardware DAC conversion
            return DefaultAudioSink.Builder(context)
                .setEnableFloatOutput(true)
                .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                .build()
        }
    }

    val player: ExoPlayer = ExoPlayer.Builder(context, renderersFactory)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                .build(),
            /* handleAudioFocus = */ false, // PlaybackService centralizes AudioFocusRequest
        )
        .setHandleAudioBecomingNoisy(true)
        .build()

    init {
        player.addListener(object : Player.Listener {
            override fun onTracksChanged(tracks: Tracks) {
                inspectFormatForLosslessBypass(tracks)
                publishAudioFormatSnapshot()
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                callbacks?.onPlayingChanged(isPlaying)
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                when (playbackState) {
                    Player.STATE_BUFFERING -> callbacks?.onBufferingChanged(true)
                    Player.STATE_READY -> {
                        publishAudioFormatSnapshot()
                        callbacks?.onBufferingChanged(false)
                    }
                    Player.STATE_ENDED -> {
                        callbacks?.onBufferingChanged(false)
                        callbacks?.onEnded()
                    }
                    Player.STATE_IDLE -> callbacks?.onBufferingChanged(false)
                }
            }

            override fun onMediaItemTransition(mediaItem: Media3Item?, reason: Int) {
                val mediaId = mediaItem?.mediaId
                val meta = if (mediaId != null) queuedMetaByMediaId[mediaId] else null
                // Immediately re-apply target track's -14 LUFS gain on gapless auto-transition
                // so track 2 never inherits track 1's attenuation level.
                currentGainSafe = computeSafeGain(meta?.loudnessDb, meta?.peak)
                sleepFadeMultiplier = 1.0f
                applyVolume(currentGainSafe)
                if (mediaId != null && mediaId == preloadedTrackId) {
                    preloadedTrackId = null
                    preloadedResolvedAtMs = 0L
                }
                publishAudioFormatSnapshot()
                if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) {
                    Log.i(TAG, "Gapless auto-transition to mediaId=$mediaId gainSafe=$currentGainSafe (norm=$normalizationEnabled)")
                }
                callbacks?.onMediaItemTransition(mediaId, reason)
            }

            override fun onPlayerError(error: PlaybackException) {
                val mediaId = player.currentMediaItem?.mediaId
                val httpCause = error.cause as? HttpDataSource.InvalidResponseCodeException
                val isHttp403 = httpCause?.responseCode == 403 ||
                    (error.errorCode == PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS &&
                        error.message?.contains("403") == true)
                Log.w(TAG, "Player error mediaId=$mediaId code=${error.errorCode} isHttp403=$isHttp403 msg=${error.message}")
                callbacks?.onError(mediaId, isHttp403, error)
            }
        })
    }

    /** Attenuation-only gain multiplier for -14 LUFS target (zero boost when peak unknown). */
    private fun computeSafeGain(loudnessDb: Float?, peak: Float? = null): Float {
        if (!normalizationEnabled) return 1.0f
        val deltaDb = if (loudnessDb != null && loudnessDb.isFinite()) -loudnessDb else -1.5f
        val raw = 10.0.pow(deltaDb / 20.0).toFloat()
        return if (peak != null && peak > 0f) {
            minOf(raw, 0.98f / peak, 1.5f)
        } else {
            minOf(raw, 1.0f)
        }.coerceIn(0.05f, 1.0f)
    }

    fun setNormalizationEnabled(enabled: Boolean) {
        normalizationEnabled = enabled
        val activeMeta = player.currentMediaItem?.mediaId?.let { queuedMetaByMediaId[it] }
        currentGainSafe = computeSafeGain(activeMeta?.loudnessDb, activeMeta?.peak)
        applyVolume(currentGainSafe)
    }

    fun setDuckMultiplier(multiplier: Float) {
        duckMultiplier = multiplier.coerceIn(0f, 1f)
        applyVolume(currentGainSafe, immediate = true)
    }

    fun setSleepFadeMultiplier(multiplier: Float) {
        sleepFadeMultiplier = multiplier.coerceIn(0f, 1f)
        applyVolume(currentGainSafe, immediate = true)
    }

    private fun applyVolume(targetGainSafe: Float, immediate: Boolean = false) {
        val targetVol = (duckMultiplier * targetGainSafe * sleepFadeMultiplier).coerceIn(0f, 1f)
        val currentVol = player.volume.coerceIn(0.0001f, 1f)
        rampRunnable?.let { mainHandler.removeCallbacks(it) }
        rampRunnable = null

        val jumpDb = if (targetVol > 0.0001f) {
            abs(20.0 * log10((targetVol / currentVol).toDouble())).toFloat()
        } else {
            0f
        }

        if (immediate || jumpDb <= RAMP_THRESHOLD_DB) {
            player.volume = targetVol
            return
        }

        val startVol = player.volume
        val startTime = System.currentTimeMillis()
        val runnable = object : Runnable {
            override fun run() {
                val t = ((System.currentTimeMillis() - startTime).toFloat() / RAMP_DURATION_MS).coerceIn(0f, 1f)
                player.volume = (startVol + (targetVol - startVol) * t).coerceIn(0f, 1f)
                if (t < 1f) {
                    mainHandler.postDelayed(this, 8L)
                } else {
                    rampRunnable = null
                }
            }
        }
        rampRunnable = runnable
        mainHandler.post(runnable)
    }

    private fun buildMediaSource(mediaId: String, streamUrl: String, userAgent: String): MediaSource {
        val ua = userAgent.ifBlank { DEFAULT_WEB_UA }
        val headers = when {
            streamUrl.contains("googlevideo", ignoreCase = true) ||
                streamUrl.contains("youtube", ignoreCase = true) -> mapOf(
                "Referer" to "https://music.youtube.com/",
                "Origin" to "https://music.youtube.com",
            )
            streamUrl.contains("saavn", ignoreCase = true) -> mapOf(
                "Referer" to "https://www.jiosaavn.com/",
            )
            else -> emptyMap()
        }
        val factory = DefaultHttpDataSource.Factory()
            .setUserAgent(ua)
            .setDefaultRequestProperties(headers)
            .setConnectTimeoutMs(8_000)
            .setReadTimeoutMs(10_000)
            .setAllowCrossProtocolRedirects(true)
        val item = Media3Item.Builder()
            .setMediaId(mediaId)
            .setUri(streamUrl)
            .build()
        return DefaultMediaSourceFactory(factory).createMediaSource(item)
    }

    private fun inspectFormatForLosslessBypass(tracks: Tracks) {
        val audioGroup = tracks.groups.firstOrNull { it.type == C.TRACK_TYPE_AUDIO && it.isSelected }
        val format = if (audioGroup != null && audioGroup.length > 0) audioGroup.getTrackFormat(0) else null
        val isLossless = bitPerfect.isLosslessMime(format?.sampleMimeType) ||
            (format?.pcmEncoding == C.ENCODING_PCM_24BIT || format?.pcmEncoding == C.ENCODING_PCM_32BIT)

        if (isLossless) {
            isLosslessBypassActive = true
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && format != null && format.sampleRate > 0) {
                val enabled = bitPerfect.enableBitPerfectUsbIfAvailable(format.sampleRate)
                Log.i(TAG, "Lossless bit-perfect path (${format.sampleMimeType}, ${format.sampleRate} Hz, usbBitPerfect=$enabled)")
            }
        } else {
            isLosslessBypassActive = false
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                bitPerfect.clearBitPerfectPreference()
            }
        }
    }

    fun playTrack(
        streamUrl: String,
        trackLoudnessDb: Float? = null,
        trackPeak: Float? = null,
        userAgent: String = DEFAULT_WEB_UA,
        trackId: String = streamUrl,
        startPositionMs: Long = 0L,
        autoPlay: Boolean = true,
    ) {
        val mediaId = trackId.ifBlank { streamUrl }
        val ua = userAgent.ifBlank { DEFAULT_WEB_UA }
        activeUserAgent = ua
        queuedMetaByMediaId.clear()
        queuedMetaByMediaId[mediaId] = QueuedTrackMeta(
            trackId = mediaId,
            streamUrl = streamUrl,
            loudnessDb = trackLoudnessDb,
            peak = trackPeak,
            userAgent = ua,
        )
        preloadedTrackId = null
        preloadedResolvedAtMs = 0L
        sleepFadeMultiplier = 1.0f
        currentGainSafe = computeSafeGain(trackLoudnessDb, trackPeak)
        applyVolume(currentGainSafe, immediate = true)
        val source = buildMediaSource(mediaId, streamUrl, ua)
        player.setMediaSource(source, startPositionMs.coerceAtLeast(0L))
        player.playWhenReady = autoPlay
        player.prepare()
    }

    /** Queue or replace next track in-place without calling prepare() for native gapless transitions. */
    fun queueNextGapless(
        nextStreamUrl: String,
        trackId: String = nextStreamUrl,
        trackLoudnessDb: Float? = null,
        trackPeak: Float? = null,
        userAgent: String = activeUserAgent,
        resolvedAtMs: Long = System.currentTimeMillis(),
    ) {
        if (player.mediaItemCount == 0 || nextStreamUrl.isBlank()) return
        val mediaId = trackId.ifBlank { nextStreamUrl }
        val ua = userAgent.ifBlank { DEFAULT_WEB_UA }
        val nextIndex = player.currentMediaItemIndex + 1
        // Prune any stale items beyond the single preloaded slot
        while (player.mediaItemCount > nextIndex) {
            val staleId = player.getMediaItemAt(player.mediaItemCount - 1).mediaId
            queuedMetaByMediaId.remove(staleId)
            player.removeMediaItem(player.mediaItemCount - 1)
        }
        queuedMetaByMediaId[mediaId] = QueuedTrackMeta(
            trackId = mediaId,
            streamUrl = nextStreamUrl,
            loudnessDb = trackLoudnessDb,
            peak = trackPeak,
            userAgent = ua,
            resolvedAtMs = resolvedAtMs,
        )
        preloadedTrackId = mediaId
        preloadedResolvedAtMs = resolvedAtMs
        player.addMediaSource(nextIndex, buildMediaSource(mediaId, nextStreamUrl, ua))
        Log.i(TAG, "Gapless preload queued at idx=$nextIndex mediaId=$mediaId loudnessDb=$trackLoudnessDb")
    }

    fun clearGaplessQueue() {
        val nextIndex = (player.currentMediaItemIndex + 1).coerceAtLeast(0)
        while (player.mediaItemCount > nextIndex) {
            val staleId = player.getMediaItemAt(player.mediaItemCount - 1).mediaId
            queuedMetaByMediaId.remove(staleId)
            player.removeMediaItem(player.mediaItemCount - 1)
        }
        preloadedTrackId = null
        preloadedResolvedAtMs = 0L
    }

    fun hasValidPreload(trackId: String, nowMs: Long = System.currentTimeMillis()): Boolean =
        preloadedTrackId == trackId &&
            preloadedResolvedAtMs > 0L &&
            (nowMs - preloadedResolvedAtMs) <= PRELOAD_MAX_AGE_MS

    data class ActiveAudioFormatInfo(
        val streamUrl: String,
        val sampleMimeType: String,
        val sampleRate: Int,
        val bitrateBps: Int,
        val channelCount: Int,
    )

    /** Called strictly on ExoPlayer's main looper to update the @Volatile format snapshot safely. */
    private fun publishAudioFormatSnapshot() {
        val fmt = player.audioFormat
        val url = player.currentMediaItem?.localConfiguration?.uri?.toString().orEmpty()
        val next = if (fmt == null && url.isBlank()) {
            null
        } else {
            ActiveAudioFormatInfo(
                streamUrl = url,
                sampleMimeType = fmt?.sampleMimeType.orEmpty(),
                sampleRate = fmt?.sampleRate?.takeIf { it > 0 } ?: 0,
                bitrateBps = fmt?.bitrate?.takeIf { it > 0 } ?: 0,
                channelCount = fmt?.channelCount?.takeIf { it > 0 } ?: 0,
            )
        }
        if (next != activeAudioFormatSnapshot) {
            activeAudioFormatSnapshot = next
            callbacks?.onAudioFormatChanged(next)
        }
    }

    /** Safe to read from any thread (returns latest @Volatile snapshot from ExoPlayer main looper). */
    fun activeAudioFormatInfo(): ActiveAudioFormatInfo? = activeAudioFormatSnapshot

    fun isPlaying(): Boolean = player.isPlaying
    fun currentPosition(): Long = player.currentPosition.coerceAtLeast(0L)
    fun duration(): Long = player.duration.takeIf { it != C.TIME_UNSET && it > 0L } ?: 0L
    fun isSeekable(): Boolean = player.isCurrentMediaItemSeekable

    fun pause() {
        player.pause()
    }

    fun resume() {
        player.play()
    }

    fun seekTo(positionMs: Long) {
        player.seekTo(positionMs.coerceAtLeast(0L))
    }

    fun stop() {
        rampRunnable?.let { mainHandler.removeCallbacks(it) }
        rampRunnable = null
        sleepFadeMultiplier = 1.0f
        preloadedTrackId = null
        preloadedResolvedAtMs = 0L
        queuedMetaByMediaId.clear()
        activeAudioFormatSnapshot = null
        player.stop()
        player.clearMediaItems()
    }

    fun release() {
        rampRunnable?.let { mainHandler.removeCallbacks(it) }
        rampRunnable = null
        activeAudioFormatSnapshot = null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            bitPerfect.clearBitPerfectPreference()
        }
        player.release()
    }
}
