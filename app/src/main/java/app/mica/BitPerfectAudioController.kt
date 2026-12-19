package app.mica

import android.content.Context
import android.media.AudioAttributes as PlatformAudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioMixerAttributes
import android.os.Build
import androidx.annotation.RequiresApi

/**
 * Android 14+ (API 34+) Bit-Perfect USB DAC & lossless format detector.
 * Bypasses AudioFlinger resampling when playing native FLAC/ALAC/WAV masters
 * over an external USB-C DAC.
 */
class BitPerfectAudioController(context: Context) {

    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    fun isLosslessMime(mimeType: String?): Boolean {
        if (mimeType.isNullOrBlank()) return false
        return mimeType.lowercase() in setOf(
            "audio/flac",
            "audio/alac",
            "audio/raw",
            "audio/x-wav",
            "audio/wav",
        )
    }

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    fun enableBitPerfectUsbIfAvailable(
        sampleRateHz: Int,
        channelMask: Int = AudioFormat.CHANNEL_OUT_STEREO,
    ): Boolean {
        if (sampleRateHz <= 0) return false
        val usbDac = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).firstOrNull {
            it.type == AudioDeviceInfo.TYPE_USB_DEVICE || it.type == AudioDeviceInfo.TYPE_USB_HEADSET
        } ?: return false

        val attrs = PlatformAudioAttributes.Builder()
            .setUsage(PlatformAudioAttributes.USAGE_MEDIA)
            .setContentType(PlatformAudioAttributes.CONTENT_TYPE_MUSIC)
            .build()

        val supported = runCatching { audioManager.getSupportedMixerAttributes(usbDac) }
            .getOrDefault(emptyList())
        val bitPerfectMatch = supported.firstOrNull { mixer ->
            mixer.mixerBehavior == AudioMixerAttributes.MIXER_BEHAVIOR_BIT_PERFECT &&
                mixer.format.sampleRate == sampleRateHz &&
                mixer.format.channelMask == channelMask
        } ?: return false

        return runCatching {
            audioManager.setPreferredMixerAttributes(attrs, usbDac, bitPerfectMatch)
        }.getOrDefault(false)
    }

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    fun clearBitPerfectPreference() {
        val usbDac = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).firstOrNull {
            it.type == AudioDeviceInfo.TYPE_USB_DEVICE || it.type == AudioDeviceInfo.TYPE_USB_HEADSET
        } ?: return

        val attrs = PlatformAudioAttributes.Builder()
            .setUsage(PlatformAudioAttributes.USAGE_MEDIA)
            .setContentType(PlatformAudioAttributes.CONTENT_TYPE_MUSIC)
            .build()

        runCatching { audioManager.clearPreferredMixerAttributes(attrs, usbDac) }
    }
}
