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

    internal fun artworkQualityScore(url: String): Int {
        val lower = url.lowercase()
        var score = 0
        when {
            lower.contains("saavncdn.com") && lower.contains("500x500") -> score += 35
            lower.contains("saavncdn.com") -> score += 20
            lower.contains("googleusercontent.com") -> score += 18
            lower.contains("i.ytimg.com") && lower.contains("maxres") -> score += 16
            lower.contains("i.ytimg.com") -> score += 10
        }
        if (lower.contains("original-motion-picture") || lower.contains("soundtrack") || lower.contains("-from-")) {
            score += 25
        }
        if (
            lower.contains("top-50") ||
            lower.contains("best-of") ||
            lower.contains("super-hits") ||
            lower.contains("party-hits") ||
            lower.contains("mass-hits") ||
            lower.contains("patriotic") ||
            lower.contains("on-repeat") ||
            lower.contains("think-indie") ||
            lower.contains("kollywood-") ||
            lower.contains("tollywood-") ||
            lower.contains("bollywood-") ||
            lower.contains("mollywood-") ||
            lower.contains("sandalwood-") ||
            lower.contains("tamil-on-") ||
            lower.contains("telugu-on-") ||
            lower.contains("hindi-on-") ||
            lower.contains("malayalam-on-") ||
            lower.contains("kannada-on-") ||
            lower.contains("-songs-20") ||
            lower.contains("-hits-20") ||
            lower.contains("love-songs") ||
            lower.contains("sad-songs") ||
            lower.contains("dance-songs") ||
            lower.contains("party-songs") ||
            lower.contains("mass-songs") ||
            lower.contains("romantic-") ||
            lower.contains("melody-") ||
            lower.contains("trending-") ||
            lower.contains("feel-good") ||
            lower.contains("workout-") ||
            lower.contains("collection") ||
            lower.contains("playlist") ||
            lower.contains("jukebox") ||
            lower.contains("nonstop") ||
            lower.contains("non-stop") ||
            lower.contains("mashup")
        ) {
            score -= 45
        }
        return score
    }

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
                // Keep one canonical cover per song, but always let a higher-quality
                // official movie OST cover replace a compilation/lower-quality thumb.
                val resolved = canonicalThumbByTitle.compute(key) { _, existing ->
                    if (existing == null || artworkQualityScore(clean) > artworkQualityScore(existing)) {
                        clean
                    } else {
                        existing
                    }
                }
                if (resolved != null) return resolved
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
