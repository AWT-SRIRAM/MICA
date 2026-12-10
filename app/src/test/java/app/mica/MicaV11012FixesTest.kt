package app.mica

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MicaV11012FixesTest {

    @Test
    fun updateChecker_recognizesV11012AsNewerThanV11011() {
        assertTrue(UpdateChecker.isNewerVersion("1.1.0.12", "1.1.0.11"))
        assertFalse(UpdateChecker.isNewerVersion("1.1.0.12", "1.1.0.12"))
    }

    @Test
    fun pipCssAndSkipScript_resetAncestorTransformsHideWatchControlsAndPausePollingInPip() {
        assertTrue(MicaAdShield.COSMETIC_CSS.contains("transform: none !important;"))
        assertTrue(MicaAdShield.COSMETIC_CSS.contains("contain: none !important;"))
        assertTrue(MicaAdShield.COSMETIC_CSS.contains(".ytp-settings-button"))
        assertTrue(MicaAdShield.COSMETIC_CSS.contains(".ytp-autonav-toggle-button"))
        assertTrue(MicaAdShield.COSMETIC_CSS.contains(".ytp-play-button"))
        assertTrue(MicaAdShield.COSMETIC_CSS.contains(".ytp-next-button"))
        assertTrue(MicaAdShield.YOUTUBE_SKIP_SCRIPT.contains("document.documentElement.classList.contains('mica-pip-mode')"))
        assertTrue(MicaAdShield.YOUTUBE_SKIP_SCRIPT.contains("_micaLastPlayingState"))
    }

    @Test
    fun pinkMinimalIntroSlides_usePinkAccentsAndNoTechnicalTags() {
        assertEquals(5, introSlides.size)
        val pinkAccents = setOf(0xFFEC4899L, 0xFFF43F5EL, 0xFFD946EFL, 0xFFFB7185L, 0xFFF472B6L)
        introSlides.forEach { slide ->
            val rgb = (slide.accentColor.value shr 32) and 0xFFFFFFFFL
            assertTrue("Expected pink/rose accent for ${slide.title}", pinkAccents.contains(rgb))
            assertFalse(slide.title.contains("9:16"))
            assertFalse(slide.description.contains("9:16"))
            assertFalse(slide.description.contains("0.0s"))
            assertFalse(slide.description.contains("Compact 2-Line"))
        }
    }
}
