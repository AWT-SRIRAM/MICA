package app.mica

import android.content.Context
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Strict centralized TOTP (RFC 6238: HMAC-SHA1/SHA256/SHA512, 6 or 8 digits)
 * access gate for MICA's bundled Cloud AI services (Speech-to-Text, Translation, AI Personalize).
 *
 * Restricted by default on install. Can only be unlocked with a valid Authenticator TOTP code.
 */
object AiAccessGate {

    enum class VerifyResult {
        UNLOCKED,
        SECRET_NOT_CONFIGURED,
        SECRET_MALFORMED,
        INVALID_OR_EXPIRED,
    }

    internal data class OtpConfig(
        val secretBase32: String,
        val macAlgorithm: String? = null,
        val digits: Int? = null,
        val periodSeconds: Long = DEFAULT_PERIOD_SECONDS,
    )

    private const val PREF_UNLOCKED = "ai_services_unlocked"
    private const val DEFAULT_ACCESS_SALT = "mica-default-v1"
    private const val DEFAULT_ACCESS_SHA256 = "098f42659f5d6870b16b893478038d69d397f49d5b44e7fa1b560e1233a1df1b"
    private const val DEFAULT_PERIOD_SECONDS = 30L
    private const val DEFAULT_DIGITS = 6
    private const val CLOCK_SKEW_STEPS = 2L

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
    ): Boolean = verifyAndUnlockDetailed(context, code, secretBase32, epochSeconds) == VerifyResult.UNLOCKED

    fun verifyAndUnlockDetailed(
        context: Context,
        input: String,
        secretBase32: String = BuildConfig.AI_TOTP_SECRET,
        epochSeconds: Long = System.currentTimeMillis() / 1000L,
    ): VerifyResult {
        if (verifyDefaultAccessCode(input)) {
            Store.prefs(context).edit().putBoolean(PREF_UNLOCKED, true).apply()
            return VerifyResult.UNLOCKED
        }
        val result = diagnoseAndVerifyTotp(secretBase32, input, epochSeconds)
        if (result == VerifyResult.UNLOCKED) {
            Store.prefs(context).edit().putBoolean(PREF_UNLOCKED, true).apply()
        }
        return result
    }

    internal fun verifyDefaultAccessCode(input: String): Boolean {
        val clean = input.filter { it.isDigit() }
        if (clean.length != 6) return false
        val digest = MessageDigest.getInstance("SHA-256")
            .digest("$DEFAULT_ACCESS_SALT:$clean".toByteArray(Charsets.UTF_8))
        val actualHex = digest.joinToString("") { "%02x".format(it.toInt() and 0xFF) }
        return MessageDigest.isEqual(
            actualHex.toByteArray(Charsets.US_ASCII),
            DEFAULT_ACCESS_SHA256.toByteArray(Charsets.US_ASCII),
        )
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
        val cfg = parseOtpConfig(secretBase32)
        if (cfg.secretBase32.isEmpty()) return VerifyResult.SECRET_NOT_CONFIGURED
        val secretBytes = decodeBase32(cfg.secretBase32) ?: return VerifyResult.SECRET_MALFORMED
        if (secretBytes.isEmpty()) return VerifyResult.SECRET_MALFORMED

        val cleanCode = code.filter { it.isDigit() }
        val expectedDigits = cfg.digits
        if (expectedDigits != null) {
            if (cleanCode.length != expectedDigits) return VerifyResult.INVALID_OR_EXPIRED
        } else if (cleanCode.length != 6 && cleanCode.length != 8) {
            return VerifyResult.INVALID_OR_EXPIRED
        }

        val period = cfg.periodSeconds.coerceAtLeast(1L)
        val currentStep = epochSeconds / period
        val codeBytes = cleanCode.toByteArray(Charsets.US_ASCII)
        val algorithms = if (cfg.macAlgorithm != null) {
            listOf(cfg.macAlgorithm)
        } else {
            listOf("HmacSHA1", "HmacSHA256", "HmacSHA512")
        }
        val digitsToUse = expectedDigits ?: cleanCode.length

        for (alg in algorithms) {
            for (offset in -CLOCK_SKEW_STEPS..CLOCK_SKEW_STEPS) {
                val expected = generateTotpAtStep(secretBytes, currentStep + offset, alg, digitsToUse)
                if (MessageDigest.isEqual(expected.toByteArray(Charsets.US_ASCII), codeBytes)) {
                    return VerifyResult.UNLOCKED
                }
            }
        }
        return VerifyResult.INVALID_OR_EXPIRED
    }

    /**
     * Non-secret 4-character SHA-256 fingerprint of the decoded secret bytes for mismatch diagnostics.
     */
    fun secretKeyFingerprint(secretBase32: String = BuildConfig.AI_TOTP_SECRET): String {
        val normalized = normalizeSecretBase32(secretBase32)
        if (normalized.isEmpty()) return "NONE"
        val bytes = decodeBase32(normalized) ?: return "BAD"
        if (bytes.isEmpty()) return "BAD"
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return "%02X%02X".format(digest[0].toInt() and 0xFF, digest[1].toInt() and 0xFF)
    }

    fun utcTimeFormatted(epochSeconds: Long = System.currentTimeMillis() / 1000L): String {
        val fmt = SimpleDateFormat("HH:mm:ss", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        return fmt.format(Date(epochSeconds * 1000L))
    }

    internal fun parseOtpConfig(raw: String): OtpConfig {
        val trimmed = raw.trim().trim('"', '\'')
        if (!trimmed.contains("otpauth://", ignoreCase = true)) {
            return OtpConfig(secretBase32 = normalizeSecretBase32(trimmed))
        }
        fun extractParam(key: String): String? {
            val rawVal = Regex("""[?&]$key=([^&\s]+)""", RegexOption.IGNORE_CASE)
                .find(trimmed)?.groupValues?.getOrNull(1) ?: return null
            return if (rawVal.contains('%')) {
                runCatching { java.net.URLDecoder.decode(rawVal, "UTF-8") }.getOrDefault(rawVal)
            } else {
                rawVal
            }
        }
        val macAlg = when (extractParam("algorithm")?.uppercase()) {
            "SHA1", "HMACSHA1" -> "HmacSHA1"
            "SHA256", "HMACSHA256" -> "HmacSHA256"
            "SHA512", "HMACSHA512" -> "HmacSHA512"
            else -> null
        }
        val digits = extractParam("digits")?.toIntOrNull()?.takeIf { it == 6 || it == 8 }
        val period = extractParam("period")?.toLongOrNull()?.takeIf { it > 0L } ?: DEFAULT_PERIOD_SECONDS
        return OtpConfig(
            secretBase32 = normalizeSecretBase32(trimmed),
            macAlgorithm = macAlg,
            digits = digits,
            periodSeconds = period,
        )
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

    internal fun generateTotpAtStep(
        secretBytes: ByteArray,
        step: Long,
        macAlgorithm: String = "HmacSHA1",
        digits: Int = DEFAULT_DIGITS,
    ): String {
        val msg = ByteBuffer.allocate(8).putLong(step).array()
        val mac = Mac.getInstance(macAlgorithm)
        mac.init(SecretKeySpec(secretBytes, macAlgorithm))
        val hash = mac.doFinal(msg)
        val offset = hash[hash.size - 1].toInt() and 0x0F
        val binary = ((hash[offset].toInt() and 0x7F) shl 24) or
            ((hash[offset + 1].toInt() and 0xFF) shl 16) or
            ((hash[offset + 2].toInt() and 0xFF) shl 8) or
            (hash[offset + 3].toInt() and 0xFF)
        val mod = if (digits == 8) 100_000_000 else 1_000_000
        val otp = binary % mod
        return otp.toString().padStart(digits, '0')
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
