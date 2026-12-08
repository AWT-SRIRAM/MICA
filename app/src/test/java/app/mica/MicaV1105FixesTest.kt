package app.mica

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MicaV1105FixesTest {

    @Test
    fun updateChecker_recognizesV1105AsNewerThanV1104() {
        assertTrue(UpdateChecker.isNewerVersion("1.1.0.5", "1.1.0.4"))
        assertFalse(UpdateChecker.isNewerVersion("1.1.0.5", "1.1.0.5"))
        assertFalse(UpdateChecker.isNewerVersion("1.1.0.4", "1.1.0.5"))
    }

    @Test
    fun extractMicaPlaylistParam_handlesOpaque60TrackPayloadWithoutUriCrash() {
        val entries = (1..60).map { i ->
            PlaylistEntry().apply {
                playlist = "Tamil 60 Mix"
                uri = "resolve://audio/Track $i::Artist $i"
                title = "Track $i • Artist $i"
            }
        }
        val encoded = encodeMicaPlaylistPayload("Tamil 60 Mix", entries)
        val opaquePayload = "MICA:PLAYLIST:$encoded"

        val extracted = extractMicaPlaylistParam(opaquePayload)
        assertEquals(encoded, extracted)

        val decoded = decodeMicaPlaylistPayload(extracted!!)
        assertNotNull(decoded)
        assertEquals("Tamil 60 Mix", decoded!!.name)
        assertEquals(60, decoded.tracks.size)
    }
}
