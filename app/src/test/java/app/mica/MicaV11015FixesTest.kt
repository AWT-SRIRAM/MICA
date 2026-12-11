package app.mica

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.SelfImprovement
import androidx.compose.material.icons.rounded.Whatshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MicaV11015FixesTest {

    @Test
    fun updateChecker_recognizesV11015AsNewerThanV11014() {
        assertTrue(UpdateChecker.isNewerVersion("1.1.0.15", "1.1.0.14"))
        assertFalse(UpdateChecker.isNewerVersion("1.1.0.15", "1.1.0.15"))
    }

    @Test
    fun bravePipScriptlet_stripsDisablePictureInPictureWithMutationObserver() {
        assertTrue(MicaAdShield.DISABLE_PIP_STRIPPER_SCRIPT.contains("disablePictureInPicture"))
        assertTrue(MicaAdShield.DISABLE_PIP_STRIPPER_SCRIPT.contains("MutationObserver"))
        assertTrue(MicaAdShield.BACKGROUND_PLAY_SCRIPT.contains("visibilityState"))
        assertTrue(MicaAdShield.YOUTUBE_SKIP_SCRIPT.contains("_micaInPip"))
    }

    @Test
    fun artworkSanitizer_blocksArtistPortraitsAndResolvesUniqueTrackCovers() {
        val artistUrls = FeedCacheManager.defaultCuratedArtists().map { it.avatarUrl }.toSet()
        assertTrue(ArtworkSanitizer.isArtistPortraitUrl("https://c.saavncdn.com/artists/Anirudh_500x500.jpg", artistUrls))
        assertTrue(ArtworkSanitizer.isArtistPortraitUrl("https://yt3.ggpht.com/abc123", artistUrls))
        assertTrue(ArtworkSanitizer.isArtistPortraitUrl("https://yt3.googleusercontent.com/xyz", artistUrls))
        assertFalse(ArtworkSanitizer.isArtistPortraitUrl("https://c.saavncdn.com/978/Jailer-500x500.jpg", artistUrls))
        assertEquals(
            "https://i.ytimg.com/vi/dQw4w9WgXcQ/hqdefault.jpg",
            ArtworkSanitizer.resolveUniqueTrackThumb("https://yt3.ggpht.com/abc", "dQw4w9WgXcQ", artistUrls),
        )
        FeedCacheManager.defaultCuratedPlaylists().forEach { playlist ->
            assertFalse("Playlist ${playlist.title} uses artist URL", ArtworkSanitizer.isArtistPortraitUrl(playlist.coverUrl, artistUrls))
        }
    }

    @Test
    fun musicTabVectorFor_usesAuthenticMaterialIconsForTopHitsAndRelax() {
        assertEquals(Icons.Rounded.Whatshot, musicTabVectorFor(MusicTabIconType.TOP_HITS))
        assertEquals(Icons.Rounded.SelfImprovement, musicTabVectorFor(MusicTabIconType.RELAX))
    }

    @Test
    fun pipContinuousPlaybackAndFullBleedIsolation_coverShortsAndFullVideo() {
        assertTrue(MicaAdShield.COSMETIC_CSS.contains("data-mica-pip-anc=\"1\""))
        assertTrue(MicaAdShield.COSMETIC_CSS.contains("mica-pip-locked"))
        assertTrue(MicaAdShield.COSMETIC_CSS.contains(".player-controls-background-container"))
        assertTrue(MicaAdShield.BACKGROUND_PLAY_SCRIPT.contains("HTMLMediaElement.prototype.pause"))
        assertTrue(MicaAdShield.BACKGROUND_PLAY_SCRIPT.contains("_micaSetPipMode"))
        assertTrue(MicaAdShield.BACKGROUND_PLAY_SCRIPT.contains("_micaApplyPipLayout"))
        assertTrue(MicaAdShield.BACKGROUND_PLAY_SCRIPT.contains("advanceNextFullVideoInPip"))
        assertTrue(MicaAdShield.BACKGROUND_PLAY_SCRIPT.contains("v.loop = true"))
    }
}
