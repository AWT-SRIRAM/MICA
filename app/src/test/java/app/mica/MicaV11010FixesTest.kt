package app.mica

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MicaV11010FixesTest {

    @Test
    fun updateChecker_recognizesV11010AsNewerThanV1109() {
        assertTrue(UpdateChecker.isNewerVersion("1.1.0.10", "1.1.0.9"))
        assertFalse(UpdateChecker.isNewerVersion("1.1.0.10", "1.1.0.10"))
        assertFalse(UpdateChecker.isNewerVersion("1.1.0.9", "1.1.0.10"))
    }

    @Test
    fun interpolateHeroMorph_smoothlyTransitionsAcrossAllFiveStops() {
        val stop0 = interpolateHeroMorph(0f)
        val stop1 = interpolateHeroMorph(1f)
        val mid = interpolateHeroMorph(0.5f)
        assertEquals(stop0.widthDp, stop0.heightDp, 0.1f)
        assertTrue(stop1.heightDp > stop1.widthDp) // 9:16 vertical Shorts frame
        assertTrue(mid.heightDp > stop0.heightDp && mid.heightDp < stop1.heightDp)
    }

    @Test
    fun strokeViewPipSubtitles_scaleDownAndCapToTwoLinesInPip() {
        val normalSp = StrokeView.computeCompactPipSubtitleSizeSp(22f, 100, compactInPip = false)
        val pipSp = StrokeView.computeCompactPipSubtitleSizeSp(22f, 100, compactInPip = true)
        assertEquals(22f, normalSp, 0.01f)
        assertTrue(pipSp in 8.5f..11.0f)
        assertEquals(2, StrokeView.pipMaxLines(compactInPip = true))
        assertEquals(12, StrokeView.pipMaxLines(compactInPip = false))
    }

    @Test
    fun shortsPipCssAndKeepalive_hideOverlaysAndPreservePlayback() {
        assertTrue(MicaAdShield.COSMETIC_CSS.contains("html.mica-pip-mode"))
        assertTrue(MicaAdShield.COSMETIC_CSS.contains("like-button-view-model"))
        assertTrue(MicaAdShield.BACKGROUND_PLAY_SCRIPT.contains("mica-pip-mode"))
    }
}
