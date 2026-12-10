package app.mica

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MicaV1109FixesTest {

    @Test
    fun updateChecker_recognizesV1109AsNewerThanV1108() {
        assertTrue(UpdateChecker.isNewerVersion("1.1.0.9", "1.1.0.8"))
        assertFalse(UpdateChecker.isNewerVersion("1.1.0.9", "1.1.0.9"))
        assertFalse(UpdateChecker.isNewerVersion("1.1.0.8", "1.1.0.9"))
    }

    @Test
    fun introOnboardingSlides_useFullCapsMicaBranding() {
        assertEquals("Welcome to MICA", introSlides.first().title)
        assertTrue(introSlides.none { it.title.contains("MICA ONE") })
        assertEquals(5, introSlides.size)
    }

    @Test
    fun musicTabDisplayLabel_stripsPlainEmojisForVectorBadges() {
        assertEquals("For You", musicTabDisplayLabel("✨ For You"))
        assertEquals("Videos", musicTabDisplayLabel("🎬 Videos"))
        assertEquals("Hi-Res FLAC", musicTabDisplayLabel("💎 Hi-Res FLAC"))
        assertEquals("Feel Good", musicTabDisplayLabel("🎵 Feel Good"))
        assertEquals("#trending", musicTabDisplayLabel("#trending"))
    }
}
