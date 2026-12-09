package app.mica

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MicaV1108FixesTest {

    @Test
    fun updateChecker_recognizesV1108AsNewerThanV1107() {
        assertTrue(UpdateChecker.isNewerVersion("1.1.0.8", "1.1.0.7"))
        assertFalse(UpdateChecker.isNewerVersion("1.1.0.8", "1.1.0.8"))
        assertFalse(UpdateChecker.isNewerVersion("1.1.0.7", "1.1.0.8"))
    }

    @Test
    fun earlyAdStripperAndBackgroundScript_includeDocumentStartHooksAndVisibilityGuard() {
        assertTrue(MicaAdShield.EARLY_AD_PAYLOAD_STRIPPER.contains("ytInitialPlayerResponse"))
        assertTrue(MicaAdShield.EARLY_AD_PAYLOAD_STRIPPER.contains("JSON.parse"))
        assertTrue(MicaAdShield.EARLY_AD_PAYLOAD_STRIPPER.contains("XMLHttpRequest"))
        assertTrue(MicaAdShield.BACKGROUND_PLAY_SCRIPT.contains("visibilityState"))
        assertTrue(MicaAdShield.BACKGROUND_PLAY_SCRIPT.contains("visibilitychange"))
    }

    @Test
    fun tamilTitleFilter_rejectsExplicitTeluguTaggedTracksWhenTamilSelected() {
        val teluguTagged = YtTrack("yt_1", "Kollagottey (From \"Remo (Telugu)\")", "Anirudh Ravichander")
        val tamilTrack = YtTrack("yt_2", "Thalapathy Kacheri (From \"Jana Nayagan\")", "Anirudh Ravichander")
        assertFalse(YtMusicClient.isPreferredLanguageTrack(teluguTagged, "Tamil"))
        assertTrue(YtMusicClient.isPreferredLanguageTrack(tamilTrack, "Tamil"))
    }

    @Test
    fun sessionFeedStore_preservesHomeAndForYouListsAcrossNavigation() {
        SessionFeedStore.clear()
        val sampleHome = listOf(YtTrack("t1", "Song 1", "Anirudh"))
        val sampleForYou = listOf(YtTrack("t2", "Song 2", "AR Rahman"))
        SessionFeedStore.put("Home", setOf("Tamil"), sampleHome)
        SessionFeedStore.put("✨ For You", setOf("Tamil"), sampleForYou)

        assertEquals(sampleHome, SessionFeedStore.get("Home", setOf("Tamil")))
        assertEquals(sampleForYou, SessionFeedStore.get("✨ For You", setOf("Tamil")))
    }
}
