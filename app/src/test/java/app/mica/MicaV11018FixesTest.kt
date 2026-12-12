package app.mica

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class MicaV11018FixesTest {

    private fun resolveSourceFile(name: String): File {
        val candidates = listOf(
            File("app/src/main/java/app/mica/$name"),
            File("src/main/java/app/mica/$name"),
            File("../app/src/main/java/app/mica/$name"),
        )
        return candidates.firstOrNull { it.exists() } ?: candidates.first()
    }

    @Test
    fun updateChecker_recognizesV11018AsNewerThanV11017() {
        assertTrue(UpdateChecker.isNewerVersion("1.1.0.18", "1.1.0.17"))
        assertFalse(UpdateChecker.isNewerVersion("1.1.0.18", "1.1.0.18"))
    }

    @Test
    fun onlinePlaylistLikeCoordinator_keysNamesUrisAndRegistryStayConsistent() {
        assertEquals("id:1170578779", OnlinePlaylistLikeCoordinator.canonicalPlaylistKey("1170578779", "Tamil Hits"))
        assertEquals("title:tamil 90s hits", OnlinePlaylistLikeCoordinator.canonicalPlaylistKey("", "  Tamil   90s   Hits "))

        assertEquals("Saved Favorites", OnlinePlaylistLikeCoordinator.safeLikedPlaylistName("Favorites"))
        assertEquals("Saved Liked Songs", OnlinePlaylistLikeCoordinator.safeLikedPlaylistName("Liked Songs"))
        assertEquals("Saved Playlist", OnlinePlaylistLikeCoordinator.safeLikedPlaylistName("   "))
        assertEquals("Anirudh Hits", OnlinePlaylistLikeCoordinator.safeLikedPlaylistName("  Anirudh Hits "))

        assertEquals("saavn_123", OnlinePlaylistLikeCoordinator.toDurableTrackUri(YtTrack("saavn_123", "Leo", "Anirudh")))
        assertEquals("yt_abc", OnlinePlaylistLikeCoordinator.toDurableTrackUri(YtTrack("yt_abc", "Leo", "Anirudh")))
        assertEquals("yt_xyz99", OnlinePlaylistLikeCoordinator.toDurableTrackUri(YtTrack("xyz99", "Leo", "Anirudh")))
        assertEquals("resolve://audio/Leo::Anirudh", OnlinePlaylistLikeCoordinator.toDurableTrackUri(YtTrack("", "Leo", "Anirudh")))

        val initial = mapOf("id:1" to "Old Mix", "id:2" to "Ghost Mix")
        val pruned = OnlinePlaylistLikeCoordinator.pruneLikedRegistry(initial, setOf("Old Mix"))
        assertEquals(mapOf("id:1" to "Old Mix"), pruned)

        val renamed = OnlinePlaylistLikeCoordinator.renameInLikedRegistry(pruned, "Old Mix", "New Mix")
        assertEquals(mapOf("id:1" to "New Mix"), renamed)

        val removed = OnlinePlaylistLikeCoordinator.removeByPlaylistNameFromLikedRegistry(renamed, "New Mix")
        assertTrue(removed.isEmpty())
    }

    @Test
    fun tabBackNavigator_stepsBackClearsOnDefaultAndEnforcesDoubleBackExit() {
        val history = mutableListOf<String>()
        TabBackNavigator.recordTabSwitch("Folders", "Audio", history)
        TabBackNavigator.recordTabSwitch("Audio", "Online", history)
        TabBackNavigator.recordTabSwitch("Online", "Library", history)
        assertEquals(listOf("Folders", "Audio", "Online"), history)

        val (a1, _) = TabBackNavigator.resolveRootBackAction("Library", history, 0L, 1000L)
        assertEquals(TabBackNavigator.BackAction.SwitchTab("Online"), a1)
        val (a2, _) = TabBackNavigator.resolveRootBackAction("Online", history, 0L, 1100L)
        assertEquals(TabBackNavigator.BackAction.SwitchTab("Audio"), a2)
        val (a3, _) = TabBackNavigator.resolveRootBackAction("Audio", history, 0L, 1200L)
        assertEquals(TabBackNavigator.BackAction.SwitchTab("Folders"), a3)
        assertTrue(history.isEmpty())

        // Manual return to Folders clears stack immediately
        TabBackNavigator.recordTabSwitch("Folders", "Audio", history)
        TabBackNavigator.recordTabSwitch("Audio", "Library", history)
        TabBackNavigator.recordTabSwitch("Library", "Folders", history)
        assertTrue(history.isEmpty())

        // Ping-pong deduplication
        TabBackNavigator.recordTabSwitch("Folders", "Audio", history)
        TabBackNavigator.recordTabSwitch("Audio", "Online", history)
        TabBackNavigator.recordTabSwitch("Online", "Audio", history)
        assertEquals(listOf("Folders", "Online"), history)

        // Empty history on non-default falls back to Folders
        val emptyHist = mutableListOf<String>()
        val (fallback, _) = TabBackNavigator.resolveRootBackAction("Online", emptyHist, 0L, 2000L)
        assertEquals(TabBackNavigator.BackAction.SwitchTab("Folders"), fallback)

        // Double-back exit on Folders root
        val (first, t1) = TabBackNavigator.resolveRootBackAction("Folders", emptyHist, 0L, 5000L)
        assertEquals(TabBackNavigator.BackAction.ShowExitPrompt, first)
        assertEquals(5000L, t1)

        val (withinWindow, _) = TabBackNavigator.resolveRootBackAction("Folders", emptyHist, t1, 6500L)
        assertEquals(TabBackNavigator.BackAction.ExitApp, withinWindow)

        val (atBoundary, _) = TabBackNavigator.resolveRootBackAction("Folders", emptyHist, t1, 7000L)
        assertEquals(TabBackNavigator.BackAction.ExitApp, atBoundary)

        val (expired, t2) = TabBackNavigator.resolveRootBackAction("Folders", emptyHist, t1, 7500L)
        assertEquals(TabBackNavigator.BackAction.ShowExitPrompt, expired)
        assertEquals(7500L, t2)
    }

    @Test
    fun uiSources_wireLikePlaylistHeartsAndTabBackNavigator() {
        val musicSrc = resolveSourceFile("OnlineMusicScreen.kt").readText()
        assertTrue(musicSrc.contains("Icons.Rounded.Favorite"))
        assertTrue(musicSrc.contains("Icons.Rounded.FavoriteBorder"))
        assertTrue(musicSrc.contains("OnlinePlaylistLikeCoordinator.likeOnlinePlaylist"))

        val mainSrc = resolveSourceFile("MainActivity.kt").readText()
        assertTrue(mainSrc.contains("TabBackNavigator.resolveRootBackAction"))
        assertTrue(mainSrc.contains(""""Press back again to exit""""))
    }
}
