package app.mica

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class MicaV11017FixesTest {

    private fun resolveSourceFile(name: String): File {
        val candidates = listOf(
            File("app/src/main/java/app/mica/$name"),
            File("src/main/java/app/mica/$name"),
            File("../app/src/main/java/app/mica/$name"),
        )
        return candidates.firstOrNull { it.exists() } ?: candidates.first()
    }

    @Test
    fun updateChecker_recognizesV11017AsNewerThanV11016() {
        assertTrue(UpdateChecker.isNewerVersion("1.1.0.17", "1.1.0.16"))
        assertFalse(UpdateChecker.isNewerVersion("1.1.0.17", "1.1.0.17"))
    }

    @Test
    fun excludedNonMusicAudio_filtersWhatsAppAndRecordings_keepsRealMusic() {
        assertTrue(Library.isExcludedNonMusicAudio("content://media/1", "Song.mp3", "WhatsApp Audio"))
        assertTrue(Library.isExcludedNonMusicAudio("content://media/2", "Note.opus", "WhatsApp Voice Notes"))
        assertTrue(Library.isExcludedNonMusicAudio("content://media/3", "PTT-20261212-WA0001.opus", "WhatsApp/Media/WhatsApp Voice Notes"))
        assertTrue(Library.isExcludedNonMusicAudio("content://media/4", "AUD-20261212-WA0004.m4a", "Download"))
        assertTrue(Library.isExcludedNonMusicAudio("file:///storage/emulated/0/Recordings/Call_123.m4a", "Call_123.m4a", "Recordings"))
        assertTrue(Library.isExcludedNonMusicAudio("file:///storage/emulated/0/MIUI/sound_recorder/rec.mp3", "rec.mp3", "sound_recorder"))
        assertTrue(Library.isExcludedNonMusicAudio("content://media/5", "voice.amr", "Download"))
        assertTrue(Library.isExcludedNonMusicAudio("content://media/6", "clip.3gp", "Download"))
        assertTrue(Library.isExcludedNonMusicAudio("content://media/7", "Normal.mp3", "Music", isRecordingFlag = true))

        assertFalse(Library.isExcludedNonMusicAudio("file:///storage/emulated/0/Music/Anirudh - Leo.mp3", "Anirudh - Leo.mp3", "Music"))
        assertFalse(Library.isExcludedNonMusicAudio("file:///storage/emulated/0/Download/Song.flac", "Song.flac", "Download"))
    }

    @Test
    fun libraryScreen_removesTopFilterChips_andHandlesBackFromDownloaded() {
        val libSrc = resolveSourceFile("YourLibraryScreen.kt").readText()
        assertFalse(libSrc.contains("""val filters = listOf("All", "Playlists", "Songs", "Downloaded", "Albums", "Artists")"""))
        assertTrue(libSrc.contains("BackHandler("))
        assertTrue(libSrc.contains("selectedSection != null -> selectedSection = null"))

        val mainSrc = resolveSourceFile("MainActivity.kt").readText()
        assertTrue(mainSrc.contains("""activity.savedOnlineCategory = "#trending""""))
        assertTrue(mainSrc.contains("""navigateToTab("Audio", addHistory = true)"""))
    }

    @Test
    fun foldersScreen_removesRecentlyAddedSection() {
        val mainSrc = resolveSourceFile("MainActivity.kt").readText()
        assertFalse(mainSrc.contains("""key = "recently_added""""))
        assertFalse(mainSrc.contains(""""Recently Added""""))
    }

    @Test
    fun searchHubAndMusicScreens_registerSingleStepBackHandlers() {
        val searchSrc = resolveSourceFile("SearchHubScreen.kt").readText()
        val musicSrc = resolveSourceFile("OnlineMusicScreen.kt").readText()
        assertTrue(searchSrc.contains("BackHandler("))
        assertTrue(musicSrc.contains("BackHandler("))
        assertTrue(musicSrc.contains("categoryHistory"))
    }
}
