package app.mica

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MicaV1106FixesTest {

    @Test
    fun updateChecker_recognizesV1106AsNewerThanV1105() {
        assertTrue(UpdateChecker.isNewerVersion("1.1.0.6", "1.1.0.5"))
        assertFalse(UpdateChecker.isNewerVersion("1.1.0.6", "1.1.0.6"))
        assertFalse(UpdateChecker.isNewerVersion("1.1.0.5", "1.1.0.6"))
    }

    @Test
    fun encodeAndDecodeMicaSongPayload_roundTripsAndTrimsLeadingDotUrls() {
        val encoded = encodeMicaSongPayload(
            title = "Ratata (From \"Leo\")",
            artist = "Anirudh Ravichander",
            thumbUrl = "https://example.com/art.jpg",
            videoId = "abc123XYZ90",
        )
        val decoded = decodeMicaSongPayload(encoded)
        assertNotNull(decoded)
        assertEquals("Ratata (From \"Leo\")", decoded!!.title)
        assertEquals("Anirudh Ravichander", decoded.artist)

        assertEquals(
            "Now playing: Ratata - Anirudh Ravichander",
            formatNowPlayingShareCaption("Ratata", "Anirudh Ravichander"),
        )
        assertEquals(
            "Now playing: Ratata - Anirudh Ravichander",
            formatNowPlayingShareCaption("Ratata - Anirudh Ravichander", "Anirudh Ravichander"),
        )
        assertEquals(
            "https://awt-sriram.github.io/MICA/p?id=U14Atxv",
            extractMicaUrlFromText(".https://awt-sriram.github.io/MICA/p?id=U14Atxv"),
        )
    }

    @Test
    fun normalizeTrackDedupeKey_collapsesDuplicateTitlesAcrossFormats() {
        val k1 = normalizeTrackDedupeKey("Aaya Sher (From \"The Paradise\") • Anirudh Ravichander")
        val k2 = normalizeTrackDedupeKey("Aaya Sher", "Anirudh Ravichander, Arjun Chandy")
        assertEquals(k1, k2)
    }

    @Test
    fun isLongMixOrJukebox_filtersHourlyMixesAndKeepsSingleSongs() {
        assertTrue(YtMusicClient.isLongMixOrJukebox("Tamil Latest Hit Songs 2026 | Latest Mix", "1:05:28"))
        assertTrue(YtMusicClient.isLongMixOrJukebox("Top 20 Master Blaster Anirudh Superhits", "45:10"))
        assertFalse(YtMusicClient.isLongMixOrJukebox("Aaya Sher", "3:42"))
        assertFalse(YtMusicClient.isLongMixOrJukebox("Pavazha Malli", "4:11"))
    }

    @Test
    fun shortsCssAndScript_enforceUnzoomedContainFit() {
        assertTrue(MicaAdShield.COSMETIC_CSS.contains("reel-video-in-sequence-new video"))
        assertTrue(MicaAdShield.COSMETIC_CSS.contains("object-fit: contain !important"))
        assertTrue(MicaAdShield.YOUTUBE_SKIP_SCRIPT.contains("fitShortsVideo"))
    }
}
