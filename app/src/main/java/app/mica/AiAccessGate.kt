package app.mica

import android.content.Context
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Centralized TOTP (RFC 6238, 30s period, 6 digits, HMAC-SHA1) + optional backup passcode
 * access gate for MICA's bundled Cloud AI services (Speech-to-Text, Translation, AI Personalize).
 *
 * Restricted by default on install. Can be unlocked or re-locked from Settings.
 */
object AiAccessGate {

    enum class VerifyResult {
        UNLOCKED,
        SECRET_NOT_CONFIGURED,
        SECRET_MALFORMED,
        INVALID_OR_EXPIRED,
    }

    private const val PREF_UNLOCKED = "ai_services_unlocked"
    private const val PREF_BACKUP_PASSCODE_HASH = "ai_backup_passcode_hash"
    private const val PREF_BACKUP_PASSCODE_SALT = "ai_backup_passcode_salt"
    private const val TOTP_PERIOD_SECONDS = 30L
    private const val TOTP_DIGITS = 6
    private const val CLOCK_SKEW_STEPS = 2L
    private const val MIN_PASSCODE_LENGTH = 4

    fun isUnlocked(context: Context): Boolean =
        Store.prefs(context).getBoolean(PREF_UNLOCKED, false)

    fun lock(context: Context) {
        Store.prefs(context).edit().putBoolean(PREF_UNLOCKED, false).apply()
    }

    fun unlockDirect(context: Context) {
        Store.prefs(context).edit().putBoolean(PREF_UNLOCKED, true).apply()
    }

    fun hasBackupPasscode(context: Context): Boolean {
        val prefs = Store.prefs(context)
        return !prefs.getString(PREF_BACKUP_PASSCODE_HASH, null).isNullOrBlank() &&
            !prefs.getString(PREF_BACKUP_PASSCODE_SALT, null).isNullOrBlank()
    }

    fun setBackupPasscode(context: Context, passcode: String): Boolean {
        val clean = passcode.trim()
        if (clean.length < MIN_PASSCODE_LENGTH) return false
        val saltBytes = ByteArray(16)
        SecureRandom().nextBytes(saltBytes)
        val saltHex = bytesToHex(saltBytes)
        val hashHex = hashPasscode(clean, saltHex)
        Store.prefs(context).edit()
            .putString(PREF_BACKUP_PASSCODE_SALT, saltHex)
            .putString(PREF_BACKUP_PASSCODE_HASH, hashHex)
            .apply()
        return true
    }

    fun clearBackupPasscode(context: Context) {
        Store.prefs(context).edit()
            .remove(PREF_BACKUP_PASSCODE_SALT)
            .remove(PREF_BACKUP_PASSCODE_HASH)
            .apply()
    }

    fun verifyBackupPasscode(context: Context, passcode: String): Boolean {
        val prefs = Store.prefs(context)
        val saltHex = prefs.getString(PREF_BACKUP_PASSCODE_SALT, null)?.takeIf { it.isNotBlank() } ?: return false
        val expectedHash = prefs.getString(PREF_BACKUP_PASSCODE_HASH, null)?.takeIf { it.isNotBlank() } ?: return false
        return verifyPasscodeHash(passcode, saltHex, expectedHash)
    }

    fun verifyAndUnlock(
        context: Context,
        code: String,
        secretBase32: String = BuildConfig.AI_TOTP_SECRET,
        epochSeconds: Long = System.currentTimeMillis() / 1000L,
    ): Boolean = verifyAndUnlockDetailed(context, code, secretBase32, epochSeconds) == VerifyResult.UNLOCKED

    fun verifyAndUnlockDetailed(
        context: Context,
        input: String,
        secretBase32: String = BuildConfig.AI_TOTP_SECRET,
        epochSeconds: Long = System.currentTimeMillis() / 1000L,
    ): VerifyResult {
        if (verifyBackupPasscode(context, input)) {
            Store.prefs(context).edit().putBoolean(PREF_UNLOCKED, true).apply()
            return VerifyResult.UNLOCKED
        }
        val result = diagnoseAndVerifyTotp(secretBase32, input, epochSeconds)
        if (result == VerifyResult.UNLOCKED) {
            Store.prefs(context).edit().putBoolean(PREF_UNLOCKED, true).apply()
        }
        return result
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
    ): Boolean = diagnoseAndVerifyTotp(secretBase32, code, epochSeconds) == VerifyResult.UNLOCKED

    fun diagnoseAndVerifyTotp(
        secretBase32: String,
        code: String,
        epochSeconds: Long = System.currentTimeMillis() / 1000L,
    ): VerifyResult {
        val normalizedSecret = normalizeSecretBase32(secretBase32)
        if (normalizedSecret.isEmpty()) return VerifyResult.SECRET_NOT_CONFIGURED
        val secretBytes = decodeBase32(normalizedSecret) ?: return VerifyResult.SECRET_MALFORMED
        if (secretBytes.isEmpty()) return VerifyResult.SECRET_MALFORMED

        val cleanCode = code.filter { it.isDigit() }
        if (cleanCode.length != TOTP_DIGITS) return VerifyResult.INVALID_OR_EXPIRED

        val currentStep = epochSeconds / TOTP_PERIOD_SECONDS
        val codeBytes = cleanCode.toByteArray(Charsets.US_ASCII)
        for (offset in -CLOCK_SKEW_STEPS..CLOCK_SKEW_STEPS) {
            val expected = generateTotpAtStep(secretBytes, currentStep + offset)
            if (MessageDigest.isEqual(expected.toByteArray(Charsets.US_ASCII), codeBytes)) {
                return VerifyResult.UNLOCKED
            }
        }
        return VerifyResult.INVALID_OR_EXPIRED
    }

    internal fun normalizeSecretBase32(raw: String): String {
        var s = raw.trim().trim('"', '\'')
        if (s.isEmpty()) return ""
        if (s.contains("otpauth://", ignoreCase = true)) {
            val secretParam = Regex("""[?&]secret=([^&\s]+)""", RegexOption.IGNORE_CASE)
                .find(s)?.groupValues?.getOrNull(1).orEmpty()
            s = if (secretParam.contains('%')) {
                runCatching { java.net.URLDecoder.decode(secretParam, "UTF-8") }.getOrDefault(secretParam)
            } else {
                secretParam
            }
        }
        return s.trim()
            .trim('"', '\'')
            .uppercase()
            .replace("=", "")
            .replace("-", "")
            .replace(Regex("""\s+"""), "")
    }

    internal fun hashPasscode(passcode: String, saltHex: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest("mica-ai-v1:$saltHex:${passcode.trim()}".toByteArray(Charsets.UTF_8))
        return bytesToHex(digest)
    }

    internal fun verifyPasscodeHash(passcode: String, saltHex: String, expectedHashHex: String): Boolean {
        val clean = passcode.trim()
        if (clean.length < MIN_PASSCODE_LENGTH || saltHex.isBlank() || expectedHashHex.isBlank()) return false
        val actual = hashPasscode(clean, saltHex)
        return MessageDigest.isEqual(
            actual.toByteArray(Charsets.US_ASCII),
            expectedHashHex.lowercase().toByteArray(Charsets.US_ASCII),
        )
    }

    private fun bytesToHex(bytes: ByteArray): String =
        bytes.joinToString("") { "%02x".format(it.toInt() and 0xFF) }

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
        val cleaned = normalizeSecretBase32(input)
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
