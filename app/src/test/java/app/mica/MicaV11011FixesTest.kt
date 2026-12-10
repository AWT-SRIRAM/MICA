package app.mica

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MicaV11011FixesTest {

    @Test
    fun updateChecker_recognizesV11011AsNewerThanV11010() {
        assertTrue(UpdateChecker.isNewerVersion("1.1.0.11", "1.1.0.10"))
        assertFalse(UpdateChecker.isNewerVersion("1.1.0.11", "1.1.0.11"))
    }

    @Test
    fun pipCssAndKeepalive_isolateActiveVideoAndHideAllWatchAndShortsOverlays() {
        assertTrue(MicaAdShield.COSMETIC_CSS.contains("""video[data-mica-pip-active="1"]"""))
        assertTrue(MicaAdShield.COSMETIC_CSS.contains("ytm-reel-channel-bar-renderer"))
        assertTrue(MicaAdShield.COSMETIC_CSS.contains("yt-reel-channel-bar-view-model"))
        assertTrue(MicaAdShield.COSMETIC_CSS.contains("#player-control-overlay"))
        assertTrue(MicaAdShield.COSMETIC_CSS.contains(".ytp-chrome-top"))
        assertTrue(MicaAdShield.COSMETIC_CSS.contains(".ytp-caption-window-container"))
        assertTrue(MicaAdShield.BACKGROUND_PLAY_SCRIPT.contains("_micaPipSeek"))
        assertTrue(MicaAdShield.BACKGROUND_PLAY_SCRIPT.contains("_micaPipTogglePlay"))
        assertTrue(MicaAdShield.BACKGROUND_PLAY_SCRIPT.contains("_micaUserPaused"))
    }

    @Test
    fun minimalIntroSlides_haveFiveConcisePlainLanguageSlides() {
        assertEquals(5, introSlides.size)
        introSlides.forEach { slide ->
            assertTrue("Title too long: ${slide.title}", slide.title.split(" ").size <= 4)
            assertTrue("Description too long: ${slide.description}", slide.description.length <= 75)
            assertTrue("Subtitle should be empty: ${slide.subtitle}", slide.subtitle.isEmpty())
        }
    }

    @Test
    fun musicTabIconsAndLabels_stripEmojisAndMapAllCategories() {
        assertEquals("For You", musicTabDisplayLabel("✨ For You"))
        assertEquals("Videos", musicTabDisplayLabel("🎬 Videos"))
        assertEquals(MusicTabIconType.HOME, musicTabIconTypeFor("Home"))
        assertEquals(MusicTabIconType.TOP_HITS, musicTabIconTypeFor("Top Hits"))
        assertEquals(MusicTabIconType.PLAYLISTS, musicTabIconTypeFor("Playlists"))
        assertEquals(MusicTabIconType.FOR_YOU, musicTabIconTypeFor("✨ For You"))
        assertEquals(MusicTabIconType.VIDEOS, musicTabIconTypeFor("🎬 Videos"))
        assertEquals(MusicTabIconType.FLAC, musicTabIconTypeFor("Hi-Res FLAC"))
        assertEquals(MusicTabIconType.FEEL_GOOD, musicTabIconTypeFor("Feel Good"))
        assertEquals(MusicTabIconType.BGM_OST, musicTabIconTypeFor("BGM / OST"))
        assertEquals(MusicTabIconType.ACOUSTIC, musicTabIconTypeFor("Acoustic"))
        assertEquals(MusicTabIconType.LANGUAGES, musicTabIconTypeFor("Languages"))
    }
}
