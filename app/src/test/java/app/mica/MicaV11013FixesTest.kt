package app.mica

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MicaV11013FixesTest {

    @Test
    fun updateChecker_recognizesV11013AsNewerThanV11012() {
        assertTrue(UpdateChecker.isNewerVersion("1.1.0.13", "1.1.0.12"))
        assertFalse(UpdateChecker.isNewerVersion("1.1.0.13", "1.1.0.13"))
    }

    @Test
    fun backgroundPlayScript_allowsImmediatePipResumeWithoutTapBlocking() {
        assertFalse(MicaAdShield.BACKGROUND_PLAY_SCRIPT.contains("_micaLastUserTap"))
        assertTrue(MicaAdShield.BACKGROUND_PLAY_SCRIPT.contains("Document.prototype.hasFocus"))
        assertTrue(MicaAdShield.BACKGROUND_PLAY_SCRIPT.contains("_micaUserPaused"))
    }

    @Test
    fun musicTabDrawableRes_mapsEveryMusicDiscoveryTabToSolarDrawable() {
        val mapped = MusicTabIconType.values().map { musicTabDrawableRes(it) }
        assertEquals(MusicTabIconType.values().size, mapped.size)
        assertEquals(R.drawable.ic_tab_home, musicTabDrawableRes(MusicTabIconType.HOME))
        assertEquals(R.drawable.ic_tab_trending, musicTabDrawableRes(MusicTabIconType.TOP_HITS))
        assertEquals(R.drawable.ic_tab_playlists, musicTabDrawableRes(MusicTabIconType.PLAYLISTS))
    }
}
