package app.mica

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MicaV1104FixesTest {

    @Test
    fun updateChecker_recognizesV1104AsNewerThanV1103() {
        assertTrue(UpdateChecker.isNewerVersion("1.1.0.4", "1.1.0.3"))
        assertFalse(UpdateChecker.isNewerVersion("1.1.0.4", "1.1.0.4"))
        assertFalse(UpdateChecker.isNewerVersion("1.1.0.3", "1.1.0.4"))
    }

    @Test
    fun extractMicaUrlFromText_handlesCapitalizedSchemeAndPreservesExactIdCase() {
        val raw = "Https://awt-sriram.github.io/MICA/p?id=3rRx6Xa"
        assertTrue(isMicaDeepLinkText(raw))
        assertEquals(
            "https://awt-sriram.github.io/MICA/p?id=3rRx6Xa",
            extractMicaUrlFromText(raw),
        )

        val chatMsg = "Listen to my playlist!\nHTTP://AWT-SRIRAM.GITHUB.IO/MICA/p?id=3rRx6Xa."
        assertTrue(isMicaDeepLinkText(chatMsg))
        assertEquals(
            "http://AWT-SRIRAM.GITHUB.IO/MICA/p?id=3rRx6Xa",
            extractMicaUrlFromText(chatMsg),
        )

        val micaScheme = "Mica://p?k=AbC123xYz!"
        assertTrue(isMicaDeepLinkText(micaScheme))
        assertEquals("mica://p?k=AbC123xYz", extractMicaUrlFromText(micaScheme))

        val workerDirect = "Https://mica-paste.tgbsri2006.workers.dev/p/3rRx6Xa"
        assertTrue(isMicaDeepLinkText(workerDirect))
        assertEquals(
            "https://mica-paste.tgbsri2006.workers.dev/p/3rRx6Xa",
            extractMicaUrlFromText(workerDirect),
        )

        val dpasteCom = "Https://dpaste.com/XyZ98765)"
        assertTrue(isMicaDeepLinkText(dpasteCom))
        assertEquals("https://dpaste.com/XyZ98765", extractMicaUrlFromText(dpasteCom))
    }

    @Test
    fun encodeAndDecodeMicaPlaylistPayload_roundTrips1And60And200Tracks() {
        for (count in listOf(1, 60, 200)) {
            val entries = (1..count).map { i ->
                PlaylistEntry().apply {
                    playlist = "Tamil vibe songs $count"
                    uri = when (i % 3) {
                        0 -> "resolve://spotify/sp$i::Song $i::Artist $i"
                        1 -> "resolve://audio/Track $i::Singer $i"
                        else -> "file:///storage/emulated/0/Music/MSPlayer/Local_$i.m4a"
                    }
                    title = "Track $i • Artist $i"
                }
            }
            val encoded = encodeMicaPlaylistPayload("Tamil vibe songs $count", entries)
            assertTrue(encoded.isNotBlank())
            val decoded = decodeMicaPlaylistPayload(encoded)
            assertNotNull("Expected decoded playlist for $count tracks", decoded)
            assertEquals("Tamil vibe songs $count", decoded!!.name)
            assertEquals(count, decoded.tracks.size)
        }
    }

    @Test
    fun decodeMicaPlaylistPayload_returnsNullForMalformedInput() {
        assertNull(decodeMicaPlaylistPayload(""))
        assertNull(decodeMicaPlaylistPayload("!!!not-valid-base64!!!"))
        assertNull(decodeMicaPlaylistPayload("AAAA"))
    }

    @Test
    fun subtitleAndBrowserCaptionStabilityChecks() {
        assertEquals("", SubtitleStyle().toBrowserOverlayCss())
        assertTrue(MicaAdShield.COSMETIC_CSS.contains("object-fit: contain"))
        assertTrue(MicaAdShield.YOUTUBE_SKIP_SCRIPT.contains("loadModule('captions')"))
        assertFalse(MicaAdShield.YOUTUBE_SKIP_SCRIPT.contains("MutationObserver"))
    }
}
