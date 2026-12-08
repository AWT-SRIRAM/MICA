package app.mica

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AiAccessGateTest {

    // RFC 6238 Appendix B SHA1 test vector: ASCII "12345678901234567890" -> Base32 "GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ"
    private val rfcSecretBase32 = "GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ"

    @Test
    fun verifyTotp_matchesRfc6238Vector() {
        // At epoch = 59s, step = 1 -> 8-digit 94287082, 6-digit = 287082
        assertTrue(AiAccessGate.verifyTotp(rfcSecretBase32, "287082", epochSeconds = 59L))
        // Within +/- 2 steps (+/- 60s) clock skew window
        assertTrue(AiAccessGate.verifyTotp(rfcSecretBase32, "287082", epochSeconds = 89L))
        assertTrue(AiAccessGate.verifyTotp(rfcSecretBase32, "287082", epochSeconds = 119L))
        assertTrue(AiAccessGate.verifyTotp(rfcSecretBase32, "287082", epochSeconds = 29L))
        // Outside +/- 2 step window (step = 4 -> offset +3)
        assertFalse(AiAccessGate.verifyTotp(rfcSecretBase32, "287082", epochSeconds = 120L))
    }

    @Test
    fun verifyTotp_rejectsInvalidCodesAndEmptySecret() {
        assertFalse(AiAccessGate.verifyTotp("", "287082", epochSeconds = 59L))
        assertFalse(AiAccessGate.verifyTotp(rfcSecretBase32, "12345", epochSeconds = 59L))
        assertFalse(AiAccessGate.verifyTotp(rfcSecretBase32, "000000", epochSeconds = 59L))
        assertFalse(AiAccessGate.verifyTotp("INVALID!SECRET", "287082", epochSeconds = 59L))
    }

    @Test
    fun diagnoseAndVerifyTotp_reportsClearReasons() {
        assertEquals(
            AiAccessGate.VerifyResult.SECRET_NOT_CONFIGURED,
            AiAccessGate.diagnoseAndVerifyTotp("", "287082", epochSeconds = 59L),
        )
        assertEquals(
            AiAccessGate.VerifyResult.SECRET_MALFORMED,
            AiAccessGate.diagnoseAndVerifyTotp("INVALID!SECRET", "287082", epochSeconds = 59L),
        )
        assertEquals(
            AiAccessGate.VerifyResult.INVALID_OR_EXPIRED,
            AiAccessGate.diagnoseAndVerifyTotp(rfcSecretBase32, "000000", epochSeconds = 59L),
        )
        assertEquals(
            AiAccessGate.VerifyResult.UNLOCKED,
            AiAccessGate.diagnoseAndVerifyTotp(rfcSecretBase32, "287082", epochSeconds = 59L),
        )
    }

    @Test
    fun verifyTotp_normalizesOtpauthUriAndQuotedWhitespaceSecrets() {
        val otpauth = "otpauth://totp/MICA:user@example.com?secret=$rfcSecretBase32&issuer=MICA"
        assertTrue(AiAccessGate.verifyTotp(otpauth, "287082", epochSeconds = 59L))

        val messy = "  \"gezd-gnbv gy3t qojq gezd gnbv gy3t qojq\" \n"
        assertTrue(AiAccessGate.verifyTotp(messy, "287082", epochSeconds = 59L))
    }

    @Test
    fun verifyTotp_handlesStandardBase32SecretFormat() {
        val secret = "JBSWY3DPEHPK3PXP"
        val bytes = AiAccessGate.decodeBase32(secret)!!
        val code = AiAccessGate.generateTotpAtStep(bytes, 1_000_000L)
        assertTrue(AiAccessGate.verifyTotp(secret, code, epochSeconds = 30_000_000L))
    }

    @Test
    fun backupPasscodeHash_verifiesMatchingPasscodeAndRejectsMismatches() {
        val salt = "0123456789abcdef0123456789abcdef"
        val hash = AiAccessGate.hashPasscode("mica2026", salt)
        assertNotEquals("mica2026", hash)
        assertTrue(AiAccessGate.verifyPasscodeHash("mica2026", salt, hash))
        assertTrue(AiAccessGate.verifyPasscodeHash("  mica2026  ", salt, hash))
        assertFalse(AiAccessGate.verifyPasscodeHash("wrongpass", salt, hash))
        assertFalse(AiAccessGate.verifyPasscodeHash("123", salt, hash))
    }
}
