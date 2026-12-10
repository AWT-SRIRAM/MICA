package app.mica

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MicaV11014FixesTest {

    @Test
    fun updateChecker_recognizesV11014AsNewerThanV11013() {
        assertTrue(UpdateChecker.isNewerVersion("1.1.0.14", "1.1.0.13"))
        assertFalse(UpdateChecker.isNewerVersion("1.1.0.14", "1.1.0.14"))
    }

    @Test
    fun geminiRecommender_usesActiveModelsAndNoDeprecatedFlashModels() {
        assertTrue(GeminiRecommender.MODELS.contains("gemini-4-hydrogen"))
        assertTrue(GeminiRecommender.MODELS.contains("gemini-3.5-flash-lite"))
        assertFalse(GeminiRecommender.MODELS.contains("gemini-2.0-flash"))
        assertFalse(GeminiRecommender.MODELS.contains("gemini-1.5-flash"))
    }

    @Test
    fun musicTabIcons_mapMoodTabsAndChartsWithoutEmojis() {
        assertEquals(MusicTabIconType.FEEL_GOOD, musicTabIconTypeFor("Feel Good"))
        assertEquals(MusicTabIconType.WORKOUT, musicTabIconTypeFor("Workout"))
        assertEquals(MusicTabIconType.RELAX, musicTabIconTypeFor("Relax"))
        assertEquals(MusicTabIconType.SLEEP, musicTabIconTypeFor("Sleep"))
        assertEquals(MusicTabIconType.FOCUS, musicTabIconTypeFor("Focus"))
        assertEquals(MusicTabIconType.TOP_HITS, musicTabIconTypeFor("Top Hits"))
        assertEquals(MusicTabIconType.TRENDING, musicTabIconTypeFor("#trending"))
        assertEquals("For You", musicTabDisplayLabel("✨ For You"))
    }
}
