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

    fun resolveUniqueTrackThumb(
        rawUrl: String?,
        videoId: String,
        knownArtistUrls: Set<String> = emptySet(),
    ): String {
        val clean = rawUrl?.trim().orEmpty()
        if (clean.isNotEmpty() && !isArtistPortraitUrl(clean, knownArtistUrls)) {
            return clean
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
