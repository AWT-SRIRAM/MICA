package app.mica

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.Base64
import java.util.zip.Deflater
import java.util.zip.DeflaterOutputStream
import java.util.zip.Inflater
import java.util.zip.InflaterInputStream

class MicaV1103FixesTest {

    @Test
    fun `toBrowserOverlayCss is empty so native web captions are never hidden`() {
        assertEquals("", SubtitleStyle().toBrowserOverlayCss())
    }

    @Test
    fun `ad shield css keeps shorts object-fit contain without custom caption overlay`() {
        assertTrue(MicaAdShield.COSMETIC_CSS.contains("object-fit: contain"))
        assertFalse(MicaAdShield.COSMETIC_CSS.contains("#mica-yt-captions"))
    }

    @Test
    fun `youtube skip script avoids MutationObserver and wakes captions after ads`() {
        assertFalse(MicaAdShield.YOUTUBE_SKIP_SCRIPT.contains("MutationObserver"))
        assertTrue(MicaAdShield.YOUTUBE_SKIP_SCRIPT.contains("loadModule('captions')"))
    }

    @Test
    fun `sixty-track playlist deflate base64url round-trip succeeds`() {
        val sb = StringBuilder("Chill Mix\n")
        for (i in 1..60) {
            sb.append("q\tSong $i\tArtist $i\n")
        }
        val bos = ByteArrayOutputStream()
        val deflater = Deflater(Deflater.BEST_COMPRESSION, true)
        try {
            DeflaterOutputStream(bos, deflater).use { it.write(sb.toString().toByteArray(Charsets.UTF_8)) }
        } finally {
            deflater.end()
        }
        val encoded = Base64.getUrlEncoder().withoutPadding().encodeToString(bos.toByteArray())
        val decodedBytes = Base64.getUrlDecoder().decode(encoded)
        val inflater = Inflater(true)
        val restored = try {
            InflaterInputStream(ByteArrayInputStream(decodedBytes), inflater).bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            inflater.end()
        }
        val lines = restored.lines().filter { it.isNotBlank() }
        assertEquals("Chill Mix", lines.first())
        assertEquals(61, lines.size)
    }
}
