package app.mica

import android.content.Context
import java.nio.ByteBuffer
import java.security.MessageDigest
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Centralized TOTP (RFC 6238, 30s period, 6 digits, HMAC-SHA1) access gate
 * for MICA's bundled Cloud AI services (Speech-to-Text, Translation, AI Personalize).
 *
 * Restricted by default on install. Can only be unlocked or re-locked from Settings.
 */
object AiAccessGate {

    private const val PREF_UNLOCKED = "ai_services_unlocked"
    private const val TOTP_PERIOD_SECONDS = 30L
    private const val TOTP_DIGITS = 6
    private const val CLOCK_SKEW_STEPS = 1L

    fun isUnlocked(context: Context): Boolean =
        Store.prefs(context).getBoolean(PREF_UNLOCKED, false)

    fun lock(context: Context) {
        Store.prefs(context).edit().putBoolean(PREF_UNLOCKED, false).apply()
    }

    fun verifyAndUnlock(
        context: Context,
        code: String,
        secretBase32: String = BuildConfig.AI_TOTP_SECRET,
        epochSeconds: Long = System.currentTimeMillis() / 1000L,
    ): Boolean {
        if (!verifyTotp(secretBase32, code, epochSeconds)) return false
        Store.prefs(context).edit().putBoolean(PREF_UNLOCKED, true).apply()
        return true
    }

    /**
     * Single helper used by API key providers so restriction logic is never duplicated.
     */
    fun gatedKey(context: Context, prefKey: String, defaultKey: String): String {
        if (!isUnlocked(context)) return ""
        return Store.prefs(context).getString(prefKey, null)?.takeIf { it.isNotBlank() } ?: defaultKey
    }

    fun verifyTotp(
        secretBase32: String,
        code: String,
        epochSeconds: Long = System.currentTimeMillis() / 1000L,
    ): Boolean {
        val cleanCode = code.filter { it.isDigit() }
        if (cleanCode.length != TOTP_DIGITS) return false
        val secretBytes = decodeBase32(secretBase32) ?: return false
        if (secretBytes.isEmpty()) return false

        val currentStep = epochSeconds / TOTP_PERIOD_SECONDS
        val codeBytes = cleanCode.toByteArray(Charsets.US_ASCII)
        for (offset in -CLOCK_SKEW_STEPS..CLOCK_SKEW_STEPS) {
            val expected = generateTotpAtStep(secretBytes, currentStep + offset)
            if (MessageDigest.isEqual(expected.toByteArray(Charsets.US_ASCII), codeBytes)) {
                return true
            }
        }
        return false
    }

    internal fun generateTotpAtStep(secretBytes: ByteArray, step: Long): String {
        val msg = ByteBuffer.allocate(8).putLong(step).array()
        val mac = Mac.getInstance("HmacSHA1")
        mac.init(SecretKeySpec(secretBytes, "HmacSHA1"))
        val hash = mac.doFinal(msg)
        val offset = hash[hash.size - 1].toInt() and 0x0F
        val binary = ((hash[offset].toInt() and 0x7F) shl 24) or
            ((hash[offset + 1].toInt() and 0xFF) shl 16) or
            ((hash[offset + 2].toInt() and 0xFF) shl 8) or
            (hash[offset + 3].toInt() and 0xFF)
        val otp = binary % 1_000_000
        return otp.toString().padStart(TOTP_DIGITS, '0')
    }

    internal fun decodeBase32(input: String): ByteArray? {
        val cleaned = input.trim().uppercase().replace("=", "").replace(" ", "").replace("-", "")
        if (cleaned.isEmpty()) return null
        val out = ArrayList<Byte>((cleaned.length * 5) / 8)
        var buffer = 0
        var bitsLeft = 0
        for (ch in cleaned) {
            val value = when (ch) {
                in 'A'..'Z' -> ch - 'A'
                in '2'..'7' -> ch - '2' + 26
                else -> return null
            }
            buffer = (buffer shl 5) or value
            bitsLeft += 5
            if (bitsLeft >= 8) {
                out.add(((buffer shr (bitsLeft - 8)) and 0xFF).toByte())
                bitsLeft -= 8
            }
        }
        return out.toByteArray()
    }
}
