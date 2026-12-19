package app.mica

import android.content.Context
import android.media.audiofx.DynamicsProcessing
import android.os.Build
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem as Media3Item
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink

/**
 * Dedicated Phase 5/6 music playback engine running alongside LibVLC.
 * - Lossy streams (AAC/Opus): 32-bit float PCM -> DynamicsProcessing
 *   (InputGain -> 3-Band Pre-EQ -> -1.5 dB Limiter)
 * - Lossless masters (FLAC/ALAC/WAV/RAW): automatic DSP bypass + Android 14+
 *   USB-C DAC MIXER_BEHAVIOR_BIT_PERFECT when supported.
 */
@OptIn(UnstableApi::class)
class MicaMedia3MusicEngine(private val context: Context) {

    companion object {
        private const val TAG = "MicaMedia3MusicEngine"
    }

    private val bitPerfect = BitPerfectAudioController(context)
    private var dynamicsProcessing: DynamicsProcessing? = null
    private var currentLoudnessDb: Float = 0.0f
    private var isLosslessBypassActive: Boolean = false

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
            override fun onAudioSessionIdChanged(audioSessionId: Int) {
                if (audioSessionId != C.AUDIO_SESSION_ID_UNSET && !isLosslessBypassActive) {
                    attachDynamicsProcessing(audioSessionId, currentLoudnessDb)
                }
            }

            override fun onTracksChanged(tracks: Tracks) {
                inspectFormatForLosslessBypass(tracks)
            }
        })
    }

    private fun inspectFormatForLosslessBypass(tracks: Tracks) {
        val audioGroup = tracks.groups.firstOrNull { it.type == C.TRACK_TYPE_AUDIO && it.isSelected }
        val format = if (audioGroup != null && audioGroup.length > 0) audioGroup.getTrackFormat(0) else null
        val isLossless = bitPerfect.isLosslessMime(format?.sampleMimeType) ||
            (format?.pcmEncoding == C.ENCODING_PCM_24BIT || format?.pcmEncoding == C.ENCODING_PCM_32BIT)

        if (isLossless) {
            isLosslessBypassActive = true
            runCatching { dynamicsProcessing?.enabled = false }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && format != null && format.sampleRate > 0) {
                val enabled = bitPerfect.enableBitPerfectUsbIfAvailable(format.sampleRate)
                Log.i(TAG, "Lossless DSP bypass active (${format.sampleMimeType}, ${format.sampleRate} Hz, usbBitPerfect=$enabled)")
            } else {
                Log.i(TAG, "Lossless DSP bypass active (${format?.sampleMimeType})")
            }
        } else {
            isLosslessBypassActive = false
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                bitPerfect.clearBitPerfectPreference()
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val sessionId = player.audioSessionId
                if (sessionId != C.AUDIO_SESSION_ID_UNSET) {
                    if (dynamicsProcessing == null) {
                        attachDynamicsProcessing(sessionId, currentLoudnessDb)
                    } else {
                        runCatching {
                            dynamicsProcessing?.setInputGainAllChannelsTo((-currentLoudnessDb - 2.0f).coerceIn(-12.0f, 6.0f))
                            dynamicsProcessing?.enabled = true
                        }
                    }
                }
            }
        }
    }

    private fun attachDynamicsProcessing(sessionId: Int, lufsDb: Float) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return
        runCatching {
            dynamicsProcessing?.release()
            val config = DynamicsProcessing.Config.Builder(
                DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION,
                2,
                true, 3,
                false, 0,
                false, 0,
                true,
            ).build()

            dynamicsProcessing = DynamicsProcessing(0, sessionId, config).apply {
                // 1. -14 LUFS Normalization + -2.0 dB headroom
                setInputGainAllChannelsTo((-lufsDb - 2.0f).coerceIn(-12.0f, 6.0f))

                // 2. 3-Band Mastering Pre-EQ (matching Mica Web Phase 3A)
                val preEq = DynamicsProcessing.Eq(true, true, 3).apply {
                    getBand(0).apply { isEnabled = true; cutoffFrequency = 80f; gain = 2.0f }
                    getBand(1).apply { isEnabled = true; cutoffFrequency = 300f; gain = -1.2f }
                    getBand(2).apply { isEnabled = true; cutoffFrequency = 10500f; gain = 1.5f }
                }
                setPreEqAllChannelsTo(preEq)

                // 3. True-Peak Safety Limiter (-1.5 dB, 20:1, 2 ms attack, 150 ms release)
                val limiter = DynamicsProcessing.Limiter(
                    true, true, 0,
                    2.0f,
                    150.0f,
                    20.0f,
                    -1.5f,
                    0.0f,
                )
                setLimiterAllChannelsTo(limiter)
                enabled = true
            }
            Log.i(TAG, "Attached DynamicsProcessing on session=$sessionId (loudnessDb=$lufsDb)")
        }.onFailure { err ->
            Log.w(TAG, "DynamicsProcessing unavailable on session=$sessionId", err)
        }
    }

    fun playTrack(streamUrl: String, trackLoudnessDb: Float = 0.0f) {
        currentLoudnessDb = trackLoudnessDb
        if (!isLosslessBypassActive && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            runCatching {
                dynamicsProcessing?.setInputGainAllChannelsTo((-trackLoudnessDb - 2.0f).coerceIn(-12.0f, 6.0f))
            }
        }
        player.setMediaItem(Media3Item.fromUri(streamUrl))
        player.prepare()
        player.play()
    }

    /** Queue next track immediately for sample-accurate gapless transitions */
    fun queueNextGapless(nextStreamUrl: String) {
        player.addMediaItem(Media3Item.fromUri(nextStreamUrl))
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
        player.stop()
    }

    fun release() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            bitPerfect.clearBitPerfectPreference()
        }
        runCatching { dynamicsProcessing?.release() }
        dynamicsProcessing = null
        player.release()
    }
}
