package app.mica

/**
 * Central artwork isolation guard preventing artist/channel portraits from
 * leaking onto song rows, Quick Picks, Top 50 entries, or cached feeds.
 */
object ArtworkSanitizer {

    private val artistHostOrPathFragments = listOf(
        "/artists/",
        "yt3.ggpht.com",
        "yt3.googleusercontent.com",
    )

    fun isArtistPortraitUrl(
        url: String?,
        knownArtistUrls: Set<String> = emptySet(),
    ): Boolean {
        val clean = url?.trim().orEmpty()
        if (clean.isEmpty()) return false
        val lower = clean.lowercase()
        if (artistHostOrPathFragments.any { lower.contains(it) }) return true
        if (knownArtistUrls.any { it.isNotBlank() && clean.equals(it.trim(), ignoreCase = true) }) {
            return true
        }
        return false
    }

    private val canonicalThumbByTitle = java.util.concurrent.ConcurrentHashMap<String, String>()

    fun cleanTrackTitleForDisplay(title: String): String =
        title
            .replace(Regex("""\s*\(\s*from\s+["']?[^)]*["']?\s*\)""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\s*\[\s*from\s+["']?[^\]]*["']?\s*\]""", RegexOption.IGNORE_CASE), "")
            .trim()
            .ifBlank { title }

    fun resolveUniqueTrackThumb(
        rawUrl: String?,
        videoId: String,
        knownArtistUrls: Set<String> = emptySet(),
        trackTitle: String = "",
    ): String {
        val clean = rawUrl?.trim().orEmpty()
        val key = cleanTrackTitleForDisplay(trackTitle).lowercase().replace(Regex("""[^a-z0-9]"""), "")
        if (clean.isNotEmpty() && !isArtistPortraitUrl(clean, knownArtistUrls)) {
            if (key.length >= 4) {
                // Keep one canonical cover per song across Home, Top Hits, Search & Player
                val existing = canonicalThumbByTitle.putIfAbsent(key, clean)
                if (existing != null) return existing
            }
            return clean
        }
        if (key.length >= 4) {
            canonicalThumbByTitle[key]?.let { return it }
        }
        val cleanVid = videoId.trim()
        return if (
            cleanVid.isNotEmpty() &&
            !cleanVid.startsWith("saavn_") &&
            !cleanVid.startsWith("flac_") &&
            !cleanVid.startsWith("hit_")
        ) {
            "https://i.ytimg.com/vi/$cleanVid/hqdefault.jpg"
        } else {
            ""
        }
    }
}
