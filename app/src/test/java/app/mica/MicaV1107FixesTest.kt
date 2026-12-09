package app.mica

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MicaV1107FixesTest {

    @Test
    fun updateChecker_recognizesV1107AsNewerThanV1106() {
        assertTrue(UpdateChecker.isNewerVersion("1.1.0.7", "1.1.0.6"))
        assertFalse(UpdateChecker.isNewerVersion("1.1.0.7", "1.1.0.7"))
        assertFalse(UpdateChecker.isNewerVersion("1.1.0.6", "1.1.0.7"))
    }

    @Test
    fun micaAdShield_blocksPreRollAndShortsAdsWithoutBreakingVideoOrCaptions() {
        assertTrue(MicaAdShield.isAdRequest("https://www.youtube.com/ptracking?pltype=adhost", "www.youtube.com"))
        assertTrue(MicaAdShield.isAdRequest("https://rr1---sn.googlevideo.com/videoplayback?oad=1&itag=18", "rr1---sn.googlevideo.com"))
        assertFalse(MicaAdShield.isAdRequest("https://rr1---sn.googlevideo.com/videoplayback?itag=140&clen=1234", "rr1---sn.googlevideo.com"))
        assertFalse(MicaAdShield.isAdRequest("https://www.youtube.com/api/timedtext?v=abc123&lang=en", "www.youtube.com"))

        assertTrue(MicaAdShield.EARLY_AD_PAYLOAD_STRIPPER.contains("adPlacements"))
        assertTrue(MicaAdShield.EARLY_AD_PAYLOAD_STRIPPER.contains("reel_watch_sequence"))
        assertTrue(MicaAdShield.YOUTUBE_SKIP_SCRIPT.contains("skipShortsAd"))
        assertTrue(MicaAdShield.YOUTUBE_SKIP_SCRIPT.contains("loadedmetadata"))
    }

    @Test
    fun quickPicksFilters_rejectMixArtistsAndNonTamilTracks() {
        assertTrue(YtMusicClient.isLongMixOrJukebox("Tamil Latest Hit Songs 2026 | Latest...", "", "Music DJ Mix"))
        assertFalse(YtMusicClient.isLongMixOrJukebox("Raavana Mavandaa", "3:45", "Anirudh Ravichander, Vivek"))

        val hindiTrack = YtTrack("saavn_1", "Dudh Ke Factory", "Samar Singh, Neha Raj", language = "Bhojpuri")
        val tamilTrack = YtTrack("saavn_2", "Pavazha Malli", "Sai Abhyankkar", language = "Tamil")
        assertFalse(YtMusicClient.isPreferredLanguageTrack(hindiTrack, "Tamil"))
        assertTrue(YtMusicClient.isPreferredLanguageTrack(tamilTrack, "Tamil"))
    }
}
