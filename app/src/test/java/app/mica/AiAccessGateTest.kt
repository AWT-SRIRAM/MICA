package app.mica

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AiAccessGateTest {

    // RFC 6238 Appendix B SHA1 test vector: ASCII "12345678901234567890" -> Base32 "GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ"
    private val rfcSecretBase32 = "GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ"

    @Test
    fun verifyTotp_matchesRfc6238Vector() {
        // At epoch = 59s, step = 1 -> 8-digit 94287082, 6-digit = 287082
        assertTrue(AiAccessGate.verifyTotp(rfcSecretBase32, "287082", epochSeconds = 59L))
        // Within +/- 1 step (30s) clock skew window
        assertTrue(AiAccessGate.verifyTotp(rfcSecretBase32, "287082", epochSeconds = 89L))
        assertTrue(AiAccessGate.verifyTotp(rfcSecretBase32, "287082", epochSeconds = 29L))
        // Outside +/- 1 step window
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
    fun verifyTotp_handlesStandardBase32SecretFormat() {
        val secret = "JBSWY3DPEHPK3PXP"
        val bytes = AiAccessGate.decodeBase32(secret)!!
        val code = AiAccessGate.generateTotpAtStep(bytes, 1_000_000L)
        assertTrue(AiAccessGate.verifyTotp(secret, code, epochSeconds = 30_000_000L))
    }
}
