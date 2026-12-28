package app.mica

import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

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
    private val attemptedOstLookups = java.util.concurrent.ConcurrentHashMap<String, String>()
    private val ostLookupSemaphore = Semaphore(permits = 6)
    private val compilationYearSlugRegex = Regex("""-(songs|hits)-202\d""")

    private fun trackCacheKey(title: String, artist: String = "", videoId: String = ""): String {
        val cleanVid = videoId.trim()
        if (cleanVid.isNotBlank()) return "vid:$cleanVid"
        val t = cleanTrackTitleForDisplay(title).lowercase().replace(Regex("""[^a-z0-9]"""), "")
        val a = artist.split(",").firstOrNull()?.trim()?.lowercase()?.replace(Regex("""[^a-z0-9]"""), "").orEmpty()
        return if (a.isNotBlank() && a != "unknown") "$t|$a" else t
    }

    private val releaseYearRegex = Regex("""-(19\d{2}|20\d{2})-""")
    private val fromMovieRegex = Regex("""\(\s*from\s+["'“”‘’]*([^"'“”‘’)\]]+)["'“”‘’]*\s*\)""", RegexOption.IGNORE_CASE)

    private val strictCompilationRegexes = listOf(
        // 1. Bidirectional year + compilation nouns ("2026 Tamil Hits Songs" AND "Tamil on Repeat 2026")
        Regex("""\b20(1\d|2\d)\b.*(hits|songs|repeat|dance|party|mix|special|melod|classic|rewind|best)"""),
        Regex("""(hits|songs|repeat|dance|party|mix|special|melod|classic|rewind|best).*\b20(1\d|2\d)\b"""),
        // 2. Decade & Retro
        Regex("""\b(70|80|90|2000)-?s\b|retro|evergreen|throwback|flashback|nostalgia|old-is-gold"""),
        // 3. Artist Anthologies
        Regex("""best-?of|hits-?of|top-?\d+|essentials|greatest-?hits|anthology|collection|love-?notes|indie-?isai|magic-?of|voice-?of"""),
        // 4. Seasonal, weather & regional festival collages ("Beat The Heat Dance Hits", "Namma Pongal", "Romantic Hits", "Blockbuster Hits")
        Regex("""beat-?the-?heat|dance-?hits|party-?hits|summer-?hits|monsoon-?hits|winter-?hits|romantic-?melod|romantic-?hits|blockbuster-?(hits?|pongal)|world-?music-?day|mu(l)?tilingual|(violin|flute|piano|guitar|instrumental)-?cover"""),
        Regex("""(namma|happy|special)-?(pongal|diwali|deepavali|onam|vishu|ugadi|sankranti|navratri|holi|christmas|new-?year)"""),
        Regex("""\b(pongal|diwali|deepavali|onam|sankranti|ugadi|holi)\b.*(hits|songs|special|mix|beats)"""),
        // 5. Regional Hubs, Charts, Social Media & Format Collages
        Regex("""(kollywood|tollywood|mollywood|bollywood|sandalwood)-|on-?repeat|repeat-?20|chartbusters|superhits|year-?ender|patriotic|geethangal|jukebox|non-?stop|megamix|various-?artists|compilation|\bvol(ume)?-\d+\b|hits-?songs"""),
        // 5b. Social media / Reels / Status / Shorts & Pop Remix / Love Vibes / Feelings editorial covers
        Regex("""social-?media|instagram|insta-?reels?|reels?-?(hits|songs|trending|viral|special|mix|audio|bgm)?|whatsapp-?status|status-?(songs|video|hits|mix)|tik-?tok|yt-?shorts|youtube-?shorts|shorts-?(songs|hits|bgm|viral|mix)|snapchat|facebook-?reels?|viral-?(hits|songs|reels?|audio)|feelings-?pop(-?songs)?|tamil-?love-?vibes|love-?vibes|pop-?remix"""),
        // 5c. Explicit Dance Hits, Beat The Heat, Tamil On Repeat, Top Tamil Hits & compilation-bound 2026 variants
        Regex("""dance[-_ ]?hits|beat[-_ ]?the[-_ ]?heat|tamil[-_ ]?on[-_ ]?repeat|top[-_ ]?tamil[-_ ]?hits|(?:hits|top|best|party|remix|mashup|trending|playlist)[-_ ]?(?:of[-_ ]?)?2026|2026[-_ ]?(?:hits|top|best|party|remix|mashup|special)"""),
        // 6. Star / Year-Slug Catch-All (prefix or suffix year)
        Regex("""-(songs|hits|special|classics|melody|melodies|mix)-202\d|202\d-(tamil|hindi|telugu|malayalam|kannada)-"""),
    )

    private val contextualCompilationWords = listOf(
        "romantic", "melody", "melodies", "heartbreak", "workout", "vibes",
        "soothing", "monsoon", "late-night", "lofi", "lo-fi", "paattu",
        "kadhal", "classic", "party", "chill", "valentine", "tribute",
    )

    fun isCompilationSlug(urlSlug: String, trackTitle: String = ""): Boolean {
        val slug = urlSlug.lowercase()
        val title = trackTitle.lowercase()
        if (strictCompilationRegexes.any { it.containsMatchIn(slug) }) return true
        return contextualCompilationWords.any { word ->
            slug.contains(word) && (title.isBlank() || !title.contains(word.replace("-", " ")))
        }
    }

    internal fun extractMovieNameFromTitle(title: String): String {
        val m = fromMovieRegex.find(title) ?: return ""
        return m.groupValues.getOrNull(1)?.trim().orEmpty()
    }

    internal fun extractReleaseYear(url: String): Int? =
        releaseYearRegex.find(url)?.groupValues?.getOrNull(1)?.toIntOrNull()

    internal fun structuralCoverScore(
        expectedTitle: String,
        candidateAlbum: String,
        candidateThumbUrl: String,
    ): Int {
        var score = artworkQualityScore(candidateThumbUrl)
        val albumLower = candidateAlbum.trim().lowercase()
        val thumbLower = candidateThumbUrl.trim().lowercase()
        val fromMovie = extractMovieNameFromTitle(expectedTitle).lowercase()
        if (fromMovie.length >= 3) {
            val movieSlug = fromMovie.replace(Regex("""[^a-z0-9]+"""), "-").trim('-')
            val matchesMovie = albumLower.contains(fromMovie) || (movieSlug.length >= 3 && thumbLower.contains(movieSlug))
            score += if (matchesMovie) 120 else -60
        }
        val cleanTitle = cleanTrackTitleForDisplay(expectedTitle).lowercase()
        val cleanSlug = cleanTitle.replace(Regex("""[^a-z0-9]+"""), "-").trim('-')
        if (cleanTitle.length >= 4 && (albumLower == cleanTitle || albumLower.startsWith(cleanTitle) || (cleanSlug.length >= 4 && thumbLower.contains("/$cleanSlug-")))) {
            score += 80
        }
        extractReleaseYear(candidateThumbUrl)?.let { year ->
            if (year in 1950..2030) {
                score += (2030 - year).coerceIn(0, 40) * 2
            }
        }
        return score
    }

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
            lower.contains("kollywood-patriotic") ||
            lower.contains("on-repeat") ||
            lower.contains("repeat-20") ||
            lower.contains("think-indie") ||
            lower.contains("indie-isai") ||
            lower.contains("love-notes") ||
            lower.contains("love-anthem") ||
            lower.contains("-anthems-") ||
            lower.contains("certified-bangers") ||
            lower.contains("-bangers") ||
            lower.contains("this-is-") ||
            lower.contains("tamil-classic") ||
            lower.contains("-classics") ||
            lower.contains("romantic-songs") ||
            lower.contains("-for-you") ||
            lower.contains("-for-u") ||
            lower.contains("always-with-") ||
            lower.contains("relax-is-here") ||
            lower.contains("-is-here") ||
            lower.contains("konjam-") ||
            lower.contains("paattu") ||
            lower.contains("kadhal-") ||
            lower.contains("geethangal") ||
            lower.contains("melodies") ||
            lower.contains("essentials") ||
            lower.contains("konjam-paatu") ||
            lower.contains("konjam-kadhal") ||
            lower.contains("mazhaiyum-naanum") ||
            lower.contains("mazhaikaalam") ||
            lower.contains("superhits") ||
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
            lower.contains("mashup") ||
            lower.contains("social-media") ||
            lower.contains("instagram") ||
            lower.contains("insta-reel") ||
            lower.contains("whatsapp-status") ||
            lower.contains("tiktok") ||
            lower.contains("yt-shorts") ||
            lower.contains("youtube-shorts") ||
            lower.contains("feelings-pop") ||
            lower.contains("love-vibes") ||
            lower.contains("pop-remix") ||
            compilationYearSlugRegex.containsMatchIn(lower)
        ) {
            score -= 45
        }
        return score
    }

    fun isCompilationArtwork(imageUrl: String?, albumName: String?, trackTitle: String = ""): Boolean {
        val cleanUrl = imageUrl?.trim().orEmpty()
        val cleanAlbum = albumName?.trim().orEmpty()
        if (cleanUrl.isEmpty() && cleanAlbum.isEmpty()) return false
        val haystack = "$cleanAlbum $cleanUrl"
            .lowercase()
            .replace(Regex("""[_\s]+"""), "-")
        val normalizedTitle = trackTitle.lowercase().replace(Regex("""[_\s]+"""), "-")

        if (strictCompilationRegexes.any { it.containsMatchIn(haystack) }) return true
        if (app.mica.config.MicaRemoteConfig.extraCompilationRegexes().any { it.containsMatchIn(haystack) }) return true
        if (cleanUrl.isNotEmpty() && artworkQualityScore(cleanUrl) < 0) return true
        if (isCompilationSlug(haystack, trackTitle)) return true

        // Structural check: if the track names a movie (From "X") and neither album nor URL contains it,
        // it is guaranteed to be a compilation/playlist cover on JioSaavn.
        // Skip for YouTube Music CDN URLs (lh3.googleusercontent.com / i.ytimg.com) which use opaque hashes!
        val isYtCdnUrl = cleanUrl.contains("googleusercontent.com", ignoreCase = true) ||
            cleanUrl.contains("i.ytimg.com", ignoreCase = true) ||
            cleanUrl.contains("ggpht.com", ignoreCase = true)
        if (!isYtCdnUrl) {
            val movie = extractMovieNameFromTitle(trackTitle).lowercase()
            if (movie.length >= 3) {
                val movieSlug = movie.replace(Regex("""[^a-z0-9]+"""), "-").trim('-')
                if (movieSlug.length >= 3 && !haystack.contains(movieSlug)) return true
            }
        }

        // Generic standalone recent year (2024-2029) in a non-single album
        val hasGenericYear = Regex("""(^|-)202[4-9](-|$)""").containsMatchIn(haystack)
        val cleanTitleOnly = cleanTrackTitleForDisplay(trackTitle).lowercase().trim()
        val looksLikeOfficialSingle = cleanAlbum.isNotEmpty() &&
            cleanTitleOnly.length >= 3 &&
            cleanAlbum.lowercase().contains(cleanTitleOnly)
        if (hasGenericYear && !looksLikeOfficialSingle && !normalizedTitle.contains("202")) {
            return true
        }
        return false
    }

    fun isCompilationArtworkUrl(url: String?, trackTitle: String = ""): Boolean =
        isCompilationArtwork(imageUrl = url, albumName = null, trackTitle = trackTitle)

    suspend fun fetchOfficialOstThumb(
        trackTitle: String,
        artist: String,
        currentThumbUrl: String,
    ): String? {
        val cleanTitle = cleanTrackTitleForDisplay(trackTitle)
            .replace(Regex("""\s*[\(\[]\s*(trending|afro\s*pop|hyper\s*pop|slowed|reverb|lofi|lo-?fi|remix|version|sped\s*up|nightcore|8d|bass\s*boosted)[^)\]]*[\)\]]""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\s*-\s*(trending|afro\s*pop|hyper\s*pop|slowed|reverb|remix).*$""", RegexOption.IGNORE_CASE), "")
            .trim()
        if (cleanTitle.length < 3) return null
        val key = trackCacheKey(cleanTitle, artist)
        canonicalThumbByTitle[key]?.let { existing ->
            if (!isCompilationArtworkUrl(existing)) return existing
        }
        attemptedOstLookups[key]?.let { cached ->
            return cached.takeIf { it.isNotBlank() }
        }
        return ostLookupSemaphore.withPermit {
            // Re-check after acquiring permit to deduplicate concurrent requests
            canonicalThumbByTitle[key]?.let { existing ->
                if (!isCompilationArtworkUrl(existing)) return@withPermit existing
            }
            attemptedOstLookups[key]?.let { cached ->
                return@withPermit cached.takeIf { it.isNotBlank() }
            }
            val primaryArtist = artist.split(",").firstOrNull()?.trim().orEmpty()
            val isGenericArtist = primaryArtist.isBlank() ||
                primaryArtist.equals("Unknown", true) ||
                primaryArtist.equals("MICA", true) ||
                primaryArtist.equals("Online Stream", true) ||
                primaryArtist.equals("YouTube Music", true) ||
                primaryArtist.equals("Playlist", true) ||
                primaryArtist.contains("Trending", true) ||
                primaryArtist.contains("Tamil Songs", true)
            val query = if (!isGenericArtist) {
                "$cleanTitle $primaryArtist"
            } else {
                cleanTitle
            }
            val candidates = runCatching { JioSaavnClient.searchSongs(query, page = 1) }
                .getOrDefault(emptyList())
            val titleNorm = cleanTitle.lowercase().replace(Regex("""[^a-z0-9]"""), "")
            val matching = candidates.filter { s ->
                val candNorm = cleanTrackTitleForDisplay(s.title).lowercase().replace(Regex("""[^a-z0-9]"""), "")
                s.thumbUrl.isNotBlank() && (candNorm == titleNorm || candNorm.startsWith(titleNorm) || titleNorm.startsWith(candNorm))
            }
            val currentScore = structuralCoverScore(trackTitle, "", currentThumbUrl)
            val best = matching.maxByOrNull { structuralCoverScore(trackTitle, it.album, it.thumbUrl) }
            val bestScore = best?.let { structuralCoverScore(trackTitle, it.album, it.thumbUrl) } ?: Int.MIN_VALUE
            val movieFromTitle = extractMovieNameFromTitle(trackTitle).lowercase()
            val jioHasTrustedAlbum = best != null && run {
                val cTitle = cleanTrackTitleForDisplay(trackTitle).lowercase()
                val aLower = best.album.trim().lowercase()
                val matchesMovie = movieFromTitle.length >= 3 && aLower.contains(movieFromTitle)
                val matchesSingle = cTitle.length >= 4 && (aLower == cTitle || aLower.startsWith(cTitle))
                matchesMovie || matchesSingle
            }
            val jioChosen = if (
                best != null &&
                jioHasTrustedAlbum &&
                !isCompilationArtwork(best.thumbUrl, best.album, trackTitle)
            ) {
                best.thumbUrl.trim()
            } else {
                ""
            }
            // Prefer YouTube Music ATV square cover (w544-h544) whenever JioSaavn doesn't prove an official OST/single
            val chosen = if (jioChosen.isNotBlank()) {
                jioChosen
            } else if (!app.mica.config.MicaRemoteConfig.current.enableYtMusicCoverFallback) {
                if (best != null && bestScore > currentScore && !isCompilationArtwork(best.thumbUrl, best.album, trackTitle)) {
                    best.thumbUrl.trim()
                } else {
                    ""
                }
            } else {
                val ytCandidates = runCatching { YtMusicClient.searchSongs(query) }
                    .getOrDefault(emptyList())
                val ytMatch = ytCandidates.firstOrNull { yt ->
                    val yNorm = cleanTrackTitleForDisplay(yt.title).lowercase().replace(Regex("""[^a-z0-9]"""), "")
                    yt.thumbUrl.isNotBlank() &&
                        !isArtistPortraitUrl(yt.thumbUrl) &&
                        (yNorm == titleNorm || yNorm.startsWith(titleNorm) || titleNorm.startsWith(yNorm))
                } ?: ytCandidates.firstOrNull { yt ->
                    // Short/generic titles like "POP" or "Popopo" may return album/single variants
                    titleNorm.length <= 6 &&
                        yt.thumbUrl.isNotBlank() &&
                        !isArtistPortraitUrl(yt.thumbUrl)
                }
                val ytUrl = ytMatch?.let {
                    YtMusicClient.boostThumbResolution(it.thumbUrl, it.videoId)
                        .replace(Regex("""=w\d+-h\d+"""), "=w544-h544")
                        .trim()
                }.orEmpty()
                // Last-resort fallback: use the best non-compilation JioSaavn candidate if YT Music had no match
                ytUrl.ifBlank {
                    best?.let { cand ->
                        val url = cand.thumbUrl.trim()
                        if (url.isNotBlank() && !isCompilationArtwork(url, cand.album, trackTitle)) url else ""
                    }.orEmpty()
                }
            }
            // Cache positive AND negative results so scrolling never retries a track in the same session
            attemptedOstLookups[key] = chosen
            if (chosen.isNotBlank()) {
                canonicalThumbByTitle[key] = chosen
                chosen
            } else {
                null
            }
        }
    }

    private val stripFromParenRegex = Regex("""\s*\(\s*from\s+["'“”‘’]*[^)]*["'“”‘’]*\s*\)""", RegexOption.IGNORE_CASE)
    private val stripFromBracketRegex = Regex("""\s*\[\s*from\s+["'“”‘’]*[^\]]*["'“”‘’]*\s*\]""", RegexOption.IGNORE_CASE)
    private val strayTrailingCloseRegex = Regex("""["'“”‘’]+\s*[\)\]]+\s*$""")

    fun cleanTrackTitleForDisplay(title: String): String =
        title
            .replace(stripFromParenRegex, "")
            .replace(stripFromBracketRegex, "")
            .replace(strayTrailingCloseRegex, "")
            .trim()
            .ifBlank { title }

    fun resolveUniqueTrackThumb(
        rawUrl: String?,
        videoId: String,
        knownArtistUrls: Set<String> = emptySet(),
        trackTitle: String = "",
        artist: String = "",
    ): String {
        val clean = rawUrl?.trim().orEmpty()
        val titleOnly = cleanTrackTitleForDisplay(trackTitle).lowercase().replace(Regex("""[^a-z0-9]"""), "")
        val key = trackCacheKey(trackTitle, artist, videoId)
        if (clean.isNotEmpty() && !isArtistPortraitUrl(clean, knownArtistUrls)) {
            if (titleOnly.length >= 4) {
                // Keep one canonical cover per (title, primaryArtist) with a monotonic latch:
                // a verified non-compilation cover can NEVER be overwritten by a compilation cover.
                val resolved = canonicalThumbByTitle.compute(key) { _, existing ->
                    val existingIsComp = existing != null && isCompilationArtwork(existing, null, trackTitle)
                    val cleanIsComp = isCompilationArtwork(clean, null, trackTitle)
                    when {
                        existing == null -> clean
                        !existingIsComp && cleanIsComp -> existing
                        existingIsComp && !cleanIsComp -> clean
                        artworkQualityScore(clean) > artworkQualityScore(existing) -> clean
                        else -> existing
                    }
                }
                if (resolved != null) return resolved
            }
            return clean
        }
        if (titleOnly.length >= 4) {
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
