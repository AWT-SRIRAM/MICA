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
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.pow

/**
 * Clean zero-grain music playback engine (ExoPlayer).
 * - Zero DynamicsProcessing, zero 3-band EQ, zero compressor, zero LoudnessEnhancer.
 * - Attenuation-only -14 LUFS leveling via player.volume = (duckMultiplier * gainSafe).coerceIn(0f, 1f)
 *   with a 30 ms ramp only when the gain jump exceeds 3 dB.
 * - Lossless masters (FLAC/ALAC/WAV/RAW): automatic Android 14+ USB-C DAC
 *   MIXER_BEHAVIOR_BIT_PERFECT when supported via BitPerfectAudioController.
 */
@OptIn(UnstableApi::class)
class MicaMedia3MusicEngine(private val context: Context) {

    companion object {
        private const val TAG = "MicaMedia3MusicEngine"
        private const val DEFAULT_WEB_UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36"
        private const val RAMP_DURATION_MS = 30L
        private const val RAMP_THRESHOLD_DB = 3.0f
    }

    private val bitPerfect = BitPerfectAudioController(context)
    private val mainHandler = Handler(Looper.getMainLooper())
    private var rampRunnable: Runnable? = null

    private var normalizationEnabled: Boolean = true
    private var currentGainSafe: Float = 1.0f
    private var duckMultiplier: Float = 1.0f
    private var isLosslessBypassActive: Boolean = false
    private var activeUserAgent: String = DEFAULT_WEB_UA

    private val httpDataSourceFactory = DefaultHttpDataSource.Factory()
        .setUserAgent(DEFAULT_WEB_UA)
        .setConnectTimeoutMs(8_000)
        .setReadTimeoutMs(10_000)
        .setAllowCrossProtocolRedirects(true)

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
        .setMediaSourceFactory(DefaultMediaSourceFactory(httpDataSourceFactory))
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
        applyVolume(if (enabled) currentGainSafe else 1.0f)
    }

    fun setDuckMultiplier(multiplier: Float) {
        duckMultiplier = multiplier.coerceIn(0f, 1f)
        applyVolume(currentGainSafe, immediate = true)
    }

    private fun applyVolume(targetGainSafe: Float, immediate: Boolean = false) {
        val targetVol = (duckMultiplier * targetGainSafe).coerceIn(0f, 1f)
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

    private fun applyHeadersForStream(streamUrl: String, userAgent: String) {
        val ua = userAgent.ifBlank { DEFAULT_WEB_UA }
        activeUserAgent = ua
        httpDataSourceFactory.setUserAgent(ua)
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
        httpDataSourceFactory.setDefaultRequestProperties(headers)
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
    ) {
        applyHeadersForStream(streamUrl, userAgent)
        currentGainSafe = computeSafeGain(trackLoudnessDb, trackPeak)
        applyVolume(currentGainSafe)
        player.setMediaItem(Media3Item.fromUri(streamUrl))
        player.prepare()
        player.play()
    }

    /** Queue or replace next track in-place without calling prepare() for native gapless transitions. */
    fun queueNextGapless(nextStreamUrl: String, userAgent: String = activeUserAgent) {
        applyHeadersForStream(nextStreamUrl, userAgent)
        val item = Media3Item.fromUri(nextStreamUrl)
        val nextIndex = player.currentMediaItemIndex + 1
        if (nextIndex < player.mediaItemCount) {
            player.replaceMediaItem(nextIndex, item)
        } else {
            player.addMediaItem(item)
        }
    }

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
        player.stop()
    }

    fun release() {
        rampRunnable?.let { mainHandler.removeCallbacks(it) }
        rampRunnable = null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            bitPerfect.clearBitPerfectPreference()
        }
        player.release()
    }
}
