package app.mica

import android.content.Context
import android.util.Log
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

data class YtResolvedStream(
    val url: String,
    val userAgent: String,
    val isVideo: Boolean = false,
    val title: String = "",
    val author: String = "",
    val thumbUrl: String = "",
    val subtitleUrl: String? = null,
    val loudnessDb: Float? = null,
    val itag: Int = 0,
    val bitrateKbps: Int = 0,
    val codec: String = "",
)

data class YtTrack(
    val videoId: String,
    val title: String,
    val artist: String,
    val durationText: String = "",
    val thumbUrl: String = "",
    val directStreamUrl: String = "",
    val language: String = "",
)

data class ArtistCard(
    val name: String,
    val subtitle: String,
    val avatarUrl: String,
    val searchQuery: String,
)

data class AlbumCard(
    val title: String,
    val artist: String,
    val coverUrl: String,
    val searchQuery: String,
)

data class PlaylistCard(
    val title: String,
    val subtitle: String,
    val coverUrl: String,
    val searchQuery: String = "",
    val listId: String = "",
    val songCount: Int = 0,
)

object YtMusicClient {

    fun boostThumbResolution(rawUrl: String, videoId: String = ""): String {
        if (rawUrl.isBlank()) {
            return if (videoId.isNotBlank()) "https://i.ytimg.com/vi/$videoId/maxresdefault.jpg" else ""
        }
        var url = rawUrl
        if (url.contains("googleusercontent.com") || url.contains("ggpht.com")) {
            // Force crisp 1:1 square artwork crop for album art rows
            url = url.replace(Regex("""=w\d+-h\d+.*"""), "=w544-h544-l90-rj")
                .replace(Regex("""=s\d+.*"""), "=w544-h544-l90-rj")
        }
        if (url.contains("saavncdn.com")) {
            url = url.replace("150x150.jpg", "500x500.jpg")
                .replace("50x50.jpg", "500x500.jpg")
        }
        if (url.contains("i.ytimg.com") && videoId.isNotBlank()) {
            // Prefer 16:9 maxresdefault (no baked-in 4:3 black bars) over default/hqdefault/sddefault
            if (url.endsWith("/default.jpg") || url.endsWith("/hqdefault.jpg") || url.endsWith("/sddefault.jpg")) {
                url = "https://i.ytimg.com/vi/$videoId/maxresdefault.jpg"
            }
        }
        return url
    }

    internal fun isNonSongLeak(title: String, artistOrSubtitle: String, pageType: String = ""): Boolean {
        if (pageType.contains("PODCAST", ignoreCase = true) || pageType.contains("EPISODE", ignoreCase = true)) {
            return true
        }
        val sub = artistOrSubtitle.trim()
        if (sub.startsWith("Episode,", ignoreCase = true) ||
            sub.contains("Episode, ", ignoreCase = true) ||
            sub.contains("Podcast", ignoreCase = true)
        ) {
            return true
        }
        val t = title.trim()
        if (t.contains(Regex("""tamil\s+hits\s+songs\s*\|""", RegexOption.IGNORE_CASE)) ||
            t.contains(Regex("""\bjukebox\b""", RegexOption.IGNORE_CASE)) ||
            t.contains(Regex("""\bnon[\s-]?stop\b""", RegexOption.IGNORE_CASE))
        ) {
            return true
        }
        return false
    }

    private fun isLyricOrChannelUpload(t: YtTrack): Boolean {
        val titleLower = t.title.lowercase()
        val artistLower = t.artist.lowercase()
        return titleLower.contains("|") ||
            titleLower.contains("lyric") ||
            artistLower.contains("musicaspace")
    }

    private fun canonicalBaseTitleForDedupe(rawTitle: String): String {
        val beforePipe = rawTitle.substringBefore("|").substringBefore("•")
        val ascii = beforePipe
            .replace(Regex("""\([^)]*\)|\[[^\]]*\]"""), " ")
            .replace(Regex("""[^a-zA-Z0-9\s]"""), " ")
            .lowercase()
            .replace(Regex("""\s+"""), "")
            .trim()
        return ascii.ifBlank { beforePipe.lowercase().replace(Regex("""\s+"""), "").trim() }
    }

    private fun primaryArtistKeyForDedupe(rawArtist: String): String {
        val first = rawArtist
            .split(",", "&", "•", "feat.", "Feat.", "ft.")
            .firstOrNull { it.isNotBlank() }
            ?.trim()
            .orEmpty()
        val norm = first.lowercase().replace(Regex("""[^a-z0-9]"""), "")
        return if (norm in setOf("unknown", "song", "video", "variousartists", "various", "")) "" else norm
    }

    private fun trackPriorityScore(t: YtTrack): Int {
        var score = 0
        val thumb = t.thumbUrl.lowercase()
        val title = t.title.lowercase()
        val artist = t.artist.lowercase()
        if (thumb.contains("googleusercontent.com") || thumb.contains("saavncdn.com")) score += 80
        else if (thumb.contains("maxresdefault.jpg") || thumb.contains("mqdefault.jpg")) score += 30
        if (title.contains("lyric") || title.contains("|") || artist.contains("musicaspace")) score -= 45
        if (artist.contains("episode") || artist.contains("podcast")) score -= 120
        if (artist.contains("ilaiyaraaja") || artist.contains("rahman") || artist.contains("anirudh") || artist.contains("shweta")) score += 10
        return score
    }

    /**
     * Collapses duplicate uploads of the same song+artist (e.g. multiple Shweta Mohan "Muthumani"
     * uploads) to 1 highest-priority entry, and drops third-party lyric/channel uploads
     * (e.g. "Muthumani முத்துமணி | Tamil L..." by Musicaspace) when a cleaner non-lyric entry
     * with the same canonical base title exists, while keeping distinct clean songs sharing a title
     * separate (e.g. SPB/S. Janaki "Muthu Mani").
     */
    fun dedupeTracksBySongAndArtist(tracks: List<YtTrack>): List<YtTrack> {
        val bestByKey = LinkedHashMap<String, YtTrack>()
        for (t in tracks) {
            if (isNonSongLeak(t.title, t.artist)) continue
            val baseTitle = canonicalBaseTitleForDedupe(t.title)
            val primaryArt = primaryArtistKeyForDedupe(t.artist)
            val key = if (baseTitle.isNotBlank()) "$baseTitle::$primaryArt" else "id:${t.videoId}"
            val existing = bestByKey[key]
            if (existing == null || trackPriorityScore(t) > trackPriorityScore(existing)) {
                bestByKey[key] = t
            }
        }
        val merged = bestByKey.values.toList()
        val cleanBaseTitles = merged
            .filterNot { isLyricOrChannelUpload(it) }
            .map { canonicalBaseTitleForDedupe(it.title) }
            .filter { it.isNotBlank() }
            .toSet()
        return merged.filterNot { t ->
            isLyricOrChannelUpload(t) && canonicalBaseTitleForDedupe(t.title) in cleanBaseTitles
        }
    }

    fun getPopularArtists(): List<ArtistCard> = listOf(
        ArtistCard("Anirudh", "Composer • Hits", "https://c.saavncdn.com/artists/Anirudh_Ravichander_003_20260121134149_500x500.jpg", "Anirudh Ravichander Hit Songs"),
        ArtistCard("A.R. Rahman", "Maestro • Hits", "https://c.saavncdn.com/artists/AR_Rahman_002_20210120084455_500x500.jpg", "A.R. Rahman Greatest Tamil Hits"),
        ArtistCard("Harris Jayaraj", "Melody King", "https://c.saavncdn.com/artists/Harris_Jayaraj_002_20230718071330_500x500.jpg", "Harris Jayaraj Best Songs"),
        ArtistCard("Sai Abhyankkar", "Think Indie", "https://c.saavncdn.com/artists/Sai_Abhyankkar_003_20250707122433_500x500.jpg", "Sai Abhyankkar Songs"),
        ArtistCard("Arijit Singh", "Top Hits", "https://c.saavncdn.com/artists/Arijit_Singh_004_20241118063717_500x500.jpg", "Arijit Singh Best Songs"),
        ArtistCard("Yuvan Shankar", "BGM King", "https://c.saavncdn.com/artists/Yuvan_Shankar_Raja_002_20180802174245_500x500.jpg", "Yuvan Shankar Raja Hits"),
        ArtistCard("Sid Sriram", "Soulful Vocals", "https://c.saavncdn.com/artists/Sid_Sriram_005_20240425180600_500x500.jpg", "Sid Sriram Tamil Hits")
    )

    fun getPopularAlbums(): List<AlbumCard> = listOf(
        AlbumCard("Jailer", "Anirudh", "https://c.saavncdn.com/187/Jailer-Tamil-2023-20230728081443-500x500.jpg", "Jailer Songs Anirudh"),
        AlbumCard("Think Indie Hits", "Sai Abhyankkar", "https://c.saavncdn.com/696/Veezha-Veera-From-OM-Chapter-1-Udhiram-The-Blood-Wood-Tamil-Tamil-2026-20261019161818-500x500.jpg", "Think Indie Tamil Songs"),
        AlbumCard("Ramayana", "A.R. Rahman", "https://c.saavncdn.com/316/Mangal-Rang-From-Ramayana-Hindi-2026-20261024141033-500x500.jpg", "Ramayana Songs AR Rahman"),
        AlbumCard("KING Hits", "Arijit Singh", "https://c.saavncdn.com/320/Tu-Mil-Jaaye-From-KING-Hindi-2026-20261031131042-500x500.jpg", "King Songs Arijit Singh"),
        AlbumCard("Awaara Hits", "Yuvan Shankar", "https://c.saavncdn.com/612/Awaara-Telugu-2013-500x500.jpg", "Awaara Songs Yuvan Shankar Raja")
    )

    fun getCuratedPlaylists(): List<PlaylistCard> = listOf(
        PlaylistCard("Tamil 1990s Chartbusters", "100 Golden Retro Hits", "https://c.saavncdn.com/editorial/charts_Tamil1990s_190250_20240408062124_500x500.jpg", "Tamil 1990s Classic Golden Hits", listId = "1170578779", songCount = 100),
        PlaylistCard("Tamil 2000s Melodies", "100 Romantic & Dance Beats", "https://c.saavncdn.com/editorial/charts_Tamil2000s_171230_20240408062044_500x500.jpg", "Tamil 2000s Hits Harris AR Rahman", listId = "1170578783", songCount = 100),
        PlaylistCard("Tamil 2010s Viral Hits", "100 Modern Chartbusters", "https://c.saavncdn.com/editorial/charts_Tamil2010s_138543_20240408061942_500x500.jpg", "Tamil 2010s Anirudh Yuvan Hits", listId = "1170578788", songCount = 100),
        PlaylistCard("Top 100 Tamil Today", "Weekly Most Streamed Hits", "https://c.saavncdn.com/artists/Anirudh_Ravichander_003_20260121134149_500x500.jpg", "Top Tamil Songs 2026 Anirudh", listId = "1302055776", songCount = 100),
        PlaylistCard("A.R. Rahman Maestro", "Oscar Winning Melodies", "https://c.saavncdn.com/artists/AR_Rahman_002_20210120084455_500x500.jpg", "A.R. Rahman Greatest Tamil Hits", listId = "158221976", songCount = 100),
        PlaylistCard("Harris Jayaraj Magic", "Melody & Romance", "https://c.saavncdn.com/artists/Harris_Jayaraj_002_20230718071330_500x500.jpg", "Harris Jayaraj Best Tamil Songs", listId = "82903723", songCount = 100),
        PlaylistCard("Top 100 Global & Tamil Hits", "Viral Chartbusters", "https://c.saavncdn.com/artists/Arijit_Singh_004_20241118063717_500x500.jpg", "Tamil & Global Top Hit Songs 2026", listId = "1134543202", songCount = 100),
    )

    private val MIX_OR_JUKEBOX_KEYWORDS = listOf(
        "dj mix", "jukebox", "nonstop", "non-stop", "mashup",
        "compilation", "full album", "top 20", "top 50", "megamix",
        "1 hour", "audio jukebox", "back to back",
        "latest hit songs", "hit songs 2026 |",
    )

    private val MIX_OR_JUKEBOX_ARTISTS = listOf(
        "music dj mix", "classic maxi music", "jukebox", "nonstop",
    )

    fun isLongMixOrJukebox(title: String, durationText: String = "", artist: String = ""): Boolean {
        val lower = title.lowercase()
        val lowerArtist = artist.lowercase()
        if (MIX_OR_JUKEBOX_KEYWORDS.any { lower.contains(it) }) return true
        if (lowerArtist.isNotBlank() && MIX_OR_JUKEBOX_ARTISTS.any { lowerArtist.contains(it) }) return true
        val parts = durationText.trim().split(':').mapNotNull { it.toIntOrNull() }
        if (parts.size >= 3) return true // >= 1 hour
        if (parts.size == 2 && parts[0] >= 12) return true // >= 12 minutes
        return false
    }

    private val NON_TAMIL_TITLE_TAGS = listOf(
        "(telugu)", "(hindi)", "(malayalam)", "(kannada)", "(punjabi)", "telugu)",
    )

    fun isPreferredLanguageTrack(track: YtTrack, primaryLang: String): Boolean {
        val lang = track.language.trim()
        if (lang.isNotBlank() && !lang.equals(primaryLang, ignoreCase = true)) return false
        if (primaryLang.equals("Tamil", ignoreCase = true)) {
            val lowerTitle = track.title.lowercase()
            if (NON_TAMIL_TITLE_TAGS.any { lowerTitle.contains(it) }) return false
        }
        return true
    }

    private const val YT_MUSIC_SEARCH = "https://music.youtube.com/youtubei/v1/search"
    private const val YT_MUSIC_BROWSE = "https://music.youtube.com/youtubei/v1/browse"
    private const val YT_MUSIC_NEXT = "https://music.youtube.com/youtubei/v1/next"
    private const val YT_PLAYER = "https://www.youtube.com/youtubei/v1/player"
    private const val LRCLIB_API = "https://lrclib.net/api/get"

    private const val USER_AGENT_WEB = "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:128.0) Gecko/20100101 Firefox/128.0"
    private const val USER_AGENT_IOS = "com.google.ios.youtube/20.10.4 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X;)"
    private const val USER_AGENT_ANDROID = "com.google.android.youtube/21.26.364 (Linux; U; Android 14)"
    private const val USER_AGENT_ANDROID_VR = "com.google.android.apps.youtube.vr.oculus/1.61.48 (Linux; U; Android 12; en_US; Oculus Quest 3; Build/SQ3A.220605.009.A1; Cronet/132.0.6808.3)"
    private const val USER_AGENT_VISIONOS = "com.google.ios.youtube/1.02 (RealityDevice17,1; U; visionOS 2_3)"
    private const val USER_AGENT_VISIONOS_1_04 = "com.google.visionos.youtube/1.04(RealityDevice17,1; U; CPU visionOS 26_6_0 like Mac OS X; US)"

    // InterTune-inspired adaptive client memory: remembers working client & backs off refused clients (30m -> 2h -> 6h)
    @Volatile private var lastWorkedClient: String? = null
    private val refusedClientUntil = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, Int>>()
    private val backoffDurationsMs = longArrayOf(30 * 60 * 1000L, 2 * 60 * 60 * 1000L, 6 * 60 * 60 * 1000L)

    private fun orderedClients(base: List<String>): List<String> {
        val now = System.currentTimeMillis()
        val worked = lastWorkedClient
        val ready = base.filter { c -> (refusedClientUntil[c]?.first ?: 0L) <= now }
        val resting = base.filter { c -> (refusedClientUntil[c]?.first ?: 0L) > now }
        val combined = if (worked != null && worked in base) {
            listOf(worked) + (ready - worked) + (resting - worked)
        } else {
            ready + resting
        }
        return combined.distinct()
    }

    private fun markClientWorked(client: String) {
        lastWorkedClient = client
        refusedClientUntil.remove(client)
    }

    private fun markClientRefused(client: String) {
        val prevStrikes = refusedClientUntil[client]?.second ?: 0
        val nextStrikes = (prevStrikes + 1).coerceAtMost(backoffDurationsMs.size)
        val waitMs = backoffDurationsMs[(nextStrikes - 1).coerceIn(0, backoffDurationsMs.lastIndex)]
        refusedClientUntil[client] = (System.currentTimeMillis() + waitMs) to nextStrikes
        if (lastWorkedClient == client) lastWorkedClient = null
    }

    private fun userAgentForClient(clientType: String): String = when (clientType) {
        "VISIONOS" -> USER_AGENT_VISIONOS
        "VISIONOS_1_04" -> USER_AGENT_VISIONOS_1_04
        "TV_EMBEDDED" -> USER_AGENT_WEB
        "IOS" -> USER_AGENT_IOS
        "ANDROID_TESTSUITE" -> "com.google.android.youtube/1.9 (Linux; U; Android 11; en_IN)"
        "ANDROID_VR" -> USER_AGENT_ANDROID_VR
        else -> USER_AGENT_ANDROID
    }

    private fun buildInnerTubeClientJson(clientType: String): JSONObject = JSONObject().apply {
        when (clientType) {
            "VISIONOS" -> {
                put("clientName", "VISIONOS")
                put("clientVersion", "1.02")
                put("deviceMake", "Apple")
                put("deviceModel", "RealityDevice17,1")
                put("osName", "visionOS")
                put("osVersion", "2.3.21O5565d")
            }
            "VISIONOS_1_04" -> {
                put("clientName", "VISIONOS")
                put("clientVersion", "1.04")
                put("deviceMake", "Apple")
                put("deviceModel", "RealityDevice17,1")
                put("osName", "visionOS")
                put("osVersion", "26.6.0.23O770")
            }
            "TV_EMBEDDED" -> {
                put("clientName", "TVHTML5_SIMPLY_EMBEDDED_PLAYER")
                put("clientVersion", "2.0")
            }
            "IOS" -> {
                put("clientName", "IOS")
                put("clientVersion", "20.10.4")
                put("deviceMake", "Apple")
                put("deviceModel", "iPhone16,2")
                put("osName", "iPhone")
                put("osVersion", "18.3.2.22D82")
            }
            "ANDROID_TESTSUITE" -> {
                put("clientName", "ANDROID_TESTSUITE")
                put("clientVersion", "1.9")
                put("androidSdkVersion", 30)
            }
            "ANDROID_VR" -> {
                put("clientName", "ANDROID_VR")
                put("clientVersion", "1.61.48")
                put("deviceMake", "Oculus")
                put("deviceModel", "Quest 3")
                put("androidSdkVersion", 32)
                put("osName", "Android")
                put("osVersion", "12")
            }
            else -> {
                put("clientName", "ANDROID")
                put("clientVersion", "21.26.364")
                put("androidSdkVersion", 30)
                put("osName", "Android")
                put("osVersion", "11")
            }
        }
        put("hl", "en")
        put("gl", "IN")
    }

    /** Fast Range probe with WebStreamHeaders so 403/PoToken-blocked URLs are caught before playback. */
    private fun verifyStreamReachable(streamUrl: String, userAgent: String, client: String = ""): Boolean {
        if (streamUrl.isBlank()) return false
        if (streamUrl.contains(".m3u8", ignoreCase = true) || client.startsWith("VISIONOS")) return true
        return runCatching {
            val conn = (URL(streamUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 1500
                readTimeout = 1500
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", userAgent)
                setRequestProperty("Range", "bytes=0-1")
                if (streamUrl.contains("c=WEB_REMIX")) {
                    setRequestProperty("Origin", "https://music.youtube.com")
                    setRequestProperty("Referer", "https://music.youtube.com/")
                } else if (streamUrl.contains("c=WEB_EMBEDDED_PLAYER")) {
                    setRequestProperty("Origin", "https://www.youtube.com")
                    setRequestProperty("Referer", "https://www.youtube.com/")
                }
            }
            val code = conn.responseCode
            conn.disconnect()
            code in 200..299
        }.getOrDefault(false)
    }

    // In-memory cache for instant 0ms responses on repeated searches and tab switches
    private val searchCache = LruCache<String, List<YtTrack>>(80)
    private val streamUrlCache = LruCache<String, Pair<YtResolvedStream, Long>>(150) // videoId -> (stream, expiryMs)
    private val lyricsCache = LruCache<String, String>(100)

    // Optional Google Auth cookies (from InnerTune/OuterTune style login)
    private var googleAuthCookies: String? = null

    fun setGoogleAuthCookies(context: Context, cookies: String?) {
        googleAuthCookies = cookies
        Store.prefs(context).edit().putString("yt_google_cookies", cookies).apply()
    }

    fun getGoogleAuthCookies(context: Context): String? {
        if (googleAuthCookies == null) {
            googleAuthCookies = Store.prefs(context).getString("yt_google_cookies", null)
        }
        return googleAuthCookies
    }

    fun isGoogleSignedIn(context: Context): Boolean = !getGoogleAuthCookies(context).isNullOrBlank()

    init {
        // Enable persistent HTTP keep-alive connection pooling
        System.setProperty("http.keepAlive", "true")
        System.setProperty("http.maxConnections", "10")
    }

    suspend fun searchSongs(query: String, forceRefresh: Boolean = false): List<YtTrack> = withContext(Dispatchers.IO) {
        val cleanQuery = query.trim()
        if (cleanQuery.isBlank()) return@withContext emptyList()

        if (!forceRefresh) {
            searchCache.get(cleanQuery.lowercase())?.let { cached ->
                if (cached.isNotEmpty()) return@withContext cached
            }
        }

        val results = mutableListOf<YtTrack>()
        try {
            val url = URL(YT_MUSIC_SEARCH)
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 5000
                readTimeout = 6000
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("User-Agent", USER_AGENT_WEB)
                setRequestProperty("Origin", "https://music.youtube.com")
                setRequestProperty("Referer", "https://music.youtube.com/")
                setRequestProperty("Connection", "keep-alive")
                googleAuthCookies?.let { setRequestProperty("Cookie", it) }
            }

            val payload = JSONObject().apply {
                put("context", JSONObject().apply {
                    put("client", JSONObject().apply {
                        put("clientName", "WEB_REMIX")
                        put("clientVersion", "1.20260101.01.00")
                        put("hl", "en")
                        put("gl", "IN")
                    })
                })
                put("query", cleanQuery)
            }

            OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { it.write(payload.toString()) }

            if (conn.responseCode in 200..299) {
                val respText = BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use { it.readText() }
                val root = JSONObject(respText)
                val tabs = root.optJSONObject("contents")
                    ?.optJSONObject("tabbedSearchResultsRenderer")
                    ?.optJSONArray("tabs")
                val tab0 = tabs?.optJSONObject(0)?.optJSONObject("tabRenderer")?.optJSONObject("content")
                val sections = tab0?.optJSONObject("sectionListRenderer")?.optJSONArray("contents")

                if (sections != null) {
                    val seenVids = mutableSetOf<String>()

                    for (s in 0 until sections.length()) {
                        val sec = sections.optJSONObject(s) ?: continue

                        // 1. Top Result Card (musicCardShelfRenderer) — skip Artist/Channel Top Result cards
                        val card = sec.optJSONObject("musicCardShelfRenderer")
                        val cardPageType = card?.optJSONObject("onTap")
                            ?.optJSONObject("browseEndpoint")
                            ?.optJSONObject("browseEndpointContextSupportedConfigs")
                            ?.optJSONObject("browseEndpointContextMusicConfig")
                            ?.optString("pageType", "")
                            .orEmpty()
                        val cardSubText = card?.optJSONObject("subtitle")?.optJSONArray("runs")
                            ?.let { arr -> (0 until arr.length()).joinToString(" ") { arr.optJSONObject(it)?.optString("text", "").orEmpty() } }
                            .orEmpty()
                        val isArtistTopResult = cardPageType.contains("ARTIST", ignoreCase = true) ||
                            cardSubText.contains("Artist", ignoreCase = true)
                        if (card != null && !isArtistTopResult) {
                            val cardTitle = card.optJSONObject("title")?.optJSONArray("runs")
                                ?.optJSONObject(0)?.optString("text", "").orEmpty()

                            var cardVid = card.optJSONObject("onTap")?.optJSONObject("watchEndpoint")?.optString("videoId").orEmpty()
                            if (cardVid.isBlank()) {
                                val buttons = card.optJSONArray("buttons")
                                if (buttons != null) {
                                    for (b in 0 until buttons.length()) {
                                        val bObj = buttons.optJSONObject(b)?.optJSONObject("buttonRenderer")
                                        val bNav = bObj?.optJSONObject("command") ?: bObj?.optJSONObject("navigationEndpoint")
                                        val bVid = bNav?.optJSONObject("watchEndpoint")?.optString("videoId").orEmpty()
                                        if (bVid.isNotBlank()) {
                                            cardVid = bVid
                                            break
                                        }
                                    }
                                }
                            }
                            if (cardVid.isBlank()) {
                                cardVid = card.optJSONObject("thumbnailOverlay")
                                    ?.optJSONObject("musicItemThumbnailOverlayRenderer")
                                    ?.optJSONObject("content")
                                    ?.optJSONObject("musicPlayButtonRenderer")
                                    ?.optJSONObject("playNavigationEndpoint")
                                    ?.optJSONObject("watchEndpoint")
                                    ?.optString("videoId").orEmpty()
                            }

                            val subRuns = card.optJSONObject("subtitle")?.optJSONArray("runs")
                            var cardArtist = "Unknown"
                            var cardDur = ""
                            if (subRuns != null) {
                                val artists = mutableListOf<String>()
                                val skip = setOf("song", "video", "single", "album", "ep", "•", "·", "|", "/", "-")
                                for (r in 0 until subRuns.length()) {
                                    val t = subRuns.optJSONObject(r)?.optString("text", "").orEmpty().trim()
                                    if (t.isBlank() || t.lowercase() in skip) continue
                                    if (t.matches(Regex("""^\d+:\d+$"""))) {
                                        cardDur = t
                                    } else if (!t.contains("views", true) && !t.contains("plays", true) && !t.matches(Regex("""^\d{4}$"""))) {
                                        artists.add(t)
                                    }
                                }
                                if (artists.isNotEmpty()) cardArtist = artists.joinToString(", ")
                            }

                            val thumbs = card.optJSONObject("thumbnail")
                                ?.optJSONObject("musicThumbnailRenderer")
                                ?.optJSONObject("thumbnail")?.optJSONArray("thumbnails")
                            var cardThumb = ""
                            if (thumbs != null && thumbs.length() > 0) {
                                cardThumb = thumbs.optJSONObject(thumbs.length() - 1)?.optString("url", "").orEmpty()
                            }
                            if (cardThumb.isNotBlank() && cardVid.isNotBlank()) {
                                cardThumb = boostThumbResolution(cardThumb, cardVid)
                            }
                            cardThumb = ArtworkSanitizer.resolveUniqueTrackThumb(cardThumb, cardVid, trackTitle = cardTitle)

                            if (cardVid.isNotBlank() && cardTitle.isNotBlank() &&
                                !isNonSongLeak(cardTitle, cardArtist, cardPageType) &&
                                seenVids.add(cardVid)
                            ) {
                                results.add(
                                    YtTrack(
                                        videoId = cardVid,
                                        title = cardTitle,
                                        artist = cardArtist,
                                        durationText = cardDur,
                                        thumbUrl = cardThumb,
                                    )
                                )
                            }
                        }

                        // 2. Collect list items from musicShelfRenderer and itemSectionRenderer
                        val listItems = mutableListOf<JSONObject>()
                        val directShelf = sec.optJSONObject("musicShelfRenderer")
                        if (directShelf != null) {
                            val contents = directShelf.optJSONArray("contents")
                            if (contents != null) {
                                for (c in 0 until contents.length()) {
                                    contents.optJSONObject(c)?.let { listItems.add(it) }
                                }
                            }
                        }

                        val itemSec = sec.optJSONObject("itemSectionRenderer")
                        if (itemSec != null) {
                            val contents = itemSec.optJSONArray("contents")
                            if (contents != null) {
                                for (c in 0 until contents.length()) {
                                    val cObj = contents.optJSONObject(c) ?: continue
                                    val innerShelf = cObj.optJSONObject("musicShelfRenderer")
                                    if (innerShelf != null) {
                                        val innerContents = innerShelf.optJSONArray("contents")
                                        if (innerContents != null) {
                                            for (ic in 0 until innerContents.length()) {
                                                innerContents.optJSONObject(ic)?.let { listItems.add(it) }
                                            }
                                        }
                                    } else {
                                        listItems.add(cObj)
                                    }
                                }
                            }
                        }

                        for (rawItem in listItems) {
                            val item = rawItem.optJSONObject("musicResponsiveListItemRenderer") ?: rawItem
                            val flexCols = item.optJSONArray("flexColumns") ?: continue

                            var trackTitle = "Unknown"
                            var artistName = "Unknown"
                            var dur = ""

                            if (flexCols.length() > 0) {
                                val col0Runs = flexCols.optJSONObject(0)
                                    ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
                                    ?.optJSONObject("text")?.optJSONArray("runs")
                                if (col0Runs != null && col0Runs.length() > 0) {
                                    trackTitle = col0Runs.optJSONObject(0)?.optString("text", "Unknown") ?: "Unknown"
                                }
                            }

                            val nonBadgeArtists = mutableListOf<String>()
                            val skipBadges = setOf("song", "video", "single", "album", "ep", "•", "·", "|", "/", "-")
                            for (fc in 1 until flexCols.length()) {
                                val colRuns = flexCols.optJSONObject(fc)
                                    ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
                                    ?.optJSONObject("text")?.optJSONArray("runs") ?: continue
                                for (r in 0 until colRuns.length()) {
                                    val rObj = colRuns.optJSONObject(r) ?: continue
                                    val rText = rObj.optString("text", "").trim()
                                    if (rText.isBlank() || rText.lowercase() in skipBadges || rText.matches(Regex("""^[,&•·|/.\-–—]+$"""))) continue
                                    val isDurationOrViews = rText.matches(Regex("""^\d+:\d+$""")) ||
                                            rText.contains("views", true) ||
                                            rText.contains("plays", true) ||
                                            rText.matches(Regex("""^\d{4}$"""))
                                    if (!isDurationOrViews) {
                                        nonBadgeArtists.add(rText)
                                    } else if (rText.matches(Regex("""^\d+:\d+$"""))) {
                                        dur = rText
                                    }
                                }
                            }
                            if (nonBadgeArtists.isNotEmpty()) {
                                artistName = nonBadgeArtists.joinToString(", ").replace(Regex("""(?:\s*,\s*)+"""), ", ").trim(',', ' ')
                            }

                            if (artistName.equals("Unknown", true) || artistName.equals("Song", true) || artistName.equals("Video", true)) {
                                val subRuns = item.optJSONObject("subtitle")?.optJSONArray("runs")
                                if (subRuns != null && subRuns.length() > 0) {
                                    val subArtists = mutableListOf<String>()
                                    for (r in 0 until subRuns.length()) {
                                        val t = subRuns.optJSONObject(r)?.optString("text", "").orEmpty().trim()
                                        if (t.isNotBlank() && t.lowercase() !in skipBadges && !t.matches(Regex("""^[,&•·|/.\-–—]+$"""))) {
                                            subArtists.add(t)
                                        }
                                    }
                                    if (subArtists.isNotEmpty()) {
                                        artistName = subArtists.joinToString(", ").replace(Regex("""(?:\s*,\s*)+"""), ", ").trim(',', ' ')
                                    }
                                }
                            }

                            if (artistName.equals("Unknown", true) || artistName.equals("Song", true) || artistName.equals("Video", true)) {
                                if (trackTitle.contains(" - ")) {
                                    val parts = trackTitle.split(" - ")
                                    if (parts.size >= 2) {
                                        artistName = parts[1].trim()
                                        trackTitle = parts[0].trim()
                                    }
                                } else if (trackTitle.contains(" | ")) {
                                    val parts = trackTitle.split(" | ")
                                    if (parts.size >= 2) {
                                        artistName = parts[1].trim()
                                        trackTitle = parts[0].trim()
                                    }
                                }
                            }

                            val playNav = item.optJSONObject("overlay")
                                ?.optJSONObject("musicItemThumbnailOverlayRenderer")
                                ?.optJSONObject("content")
                                ?.optJSONObject("musicPlayButtonRenderer")
                                ?.optJSONObject("playNavigationEndpoint")
                            var vid = playNav?.optJSONObject("watchEndpoint")?.optString("videoId").orEmpty()
                            if (vid.isBlank()) {
                                vid = item.optJSONObject("navigationEndpoint")?.optJSONObject("watchEndpoint")?.optString("videoId").orEmpty()
                            }
                            if (vid.isBlank() && flexCols.length() > 0) {
                                vid = flexCols.optJSONObject(0)
                                    ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
                                    ?.optJSONObject("text")?.optJSONArray("runs")
                                    ?.optJSONObject(0)?.optJSONObject("navigationEndpoint")
                                    ?.optJSONObject("watchEndpoint")?.optString("videoId").orEmpty()
                            }

                            val thumbs = item.optJSONObject("thumbnail")
                                ?.optJSONObject("musicThumbnailRenderer")
                                ?.optJSONObject("thumbnail")?.optJSONArray("thumbnails")
                            var thumbUrl = ""
                            if (thumbs != null && thumbs.length() > 0) {
                                thumbUrl = thumbs.optJSONObject(thumbs.length() - 1)?.optString("url", "") ?: ""
                            }
                            if (thumbUrl.isNotBlank() && vid.isNotBlank()) {
                                thumbUrl = boostThumbResolution(thumbUrl, vid)
                            }

                            if (vid.isNotBlank() && trackTitle != "Unknown" &&
                                !isNonSongLeak(trackTitle, artistName) &&
                                seenVids.add(vid)
                            ) {
                                results.add(
                                    YtTrack(
                                        videoId = vid,
                                        title = trackTitle,
                                        artist = artistName,
                                        durationText = dur,
                                        thumbUrl = ArtworkSanitizer.resolveUniqueTrackThumb(thumbUrl, vid, trackTitle = trackTitle),
                                    )
                                )
                            }
                        }
                    }
                }
            }
        } catch (_: Exception) {}

        val deduped = dedupeTracksBySongAndArtist(results)
        if (deduped.isNotEmpty()) {
            searchCache.put(cleanQuery.lowercase(), deduped)
        }
        deduped
    }

    /**
     * Searches YouTube Music for playlists & albums matching a search query.
     */
    suspend fun searchPlaylists(query: String): List<PlaylistCard> = withContext(Dispatchers.IO) {
        val cleanQuery = query.trim()
        if (cleanQuery.isBlank()) return@withContext emptyList()
        val results = mutableListOf<PlaylistCard>()
        try {
            val url = URL(YT_MUSIC_SEARCH)
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 5000
                readTimeout = 6000
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("User-Agent", USER_AGENT_WEB)
                setRequestProperty("Origin", "https://music.youtube.com")
                setRequestProperty("Referer", "https://music.youtube.com/")
                setRequestProperty("Connection", "keep-alive")
                googleAuthCookies?.let { setRequestProperty("Cookie", it) }
            }

            val payload = JSONObject().apply {
                put("context", JSONObject().apply {
                    put("client", JSONObject().apply {
                        put("clientName", "WEB_REMIX")
                        put("clientVersion", "1.20241028.01.00")
                        put("hl", "en")
                        put("gl", "IN")
                    })
                })
                put("query", if (cleanQuery.contains("playlist", ignoreCase = true)) cleanQuery else "$cleanQuery playlist")
            }

            OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { it.write(payload.toString()) }

            if (conn.responseCode in 200..299) {
                val respText = BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use { it.readText() }
                val root = JSONObject(respText)
                val sections = root.optJSONObject("contents")
                    ?.optJSONObject("tabbedSearchResultsRenderer")
                    ?.optJSONArray("tabs")?.optJSONObject(0)
                    ?.optJSONObject("tabRenderer")
                    ?.optJSONObject("content")
                    ?.optJSONObject("sectionListRenderer")
                    ?.optJSONArray("contents")

                if (sections != null) {
                    for (i in 0 until sections.length()) {
                        val sec = sections.optJSONObject(i) ?: continue
                        val itemSec = sec.optJSONObject("itemSectionRenderer") ?: continue
                        val contents = itemSec.optJSONArray("contents") ?: continue
                        for (j in 0 until contents.length()) {
                            val card = contents.optJSONObject(j)?.optJSONObject("musicResponsiveListItemRenderer") ?: continue
                            val flexCols = card.optJSONArray("flexColumns") ?: continue
                            val titleCol = flexCols.optJSONObject(0)?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
                            val titleRuns = titleCol?.optJSONObject("text")?.optJSONArray("runs")
                            val title = (0 until (titleRuns?.length() ?: 0)).joinToString("") {
                                titleRuns?.optJSONObject(it)?.optString("text", "") ?: ""
                            }
                            val subCol = flexCols.optJSONObject(1)?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
                            val subRuns = subCol?.optJSONObject("text")?.optJSONArray("runs")
                            val subtitle = (0 until (subRuns?.length() ?: 0)).joinToString("") {
                                subRuns?.optJSONObject(it)?.optString("text", "") ?: ""
                            }

                            val navEndpoint = card.optJSONObject("navigationEndpoint")
                            val browseId = navEndpoint?.optJSONObject("browseEndpoint")?.optString("browseId", "") ?: ""
                            val isPlaylistOrAlbum = browseId.startsWith("VL") || browseId.startsWith("MPREb_") || subtitle.contains("Playlist", ignoreCase = true) || subtitle.contains("Album", ignoreCase = true)

                            if (isPlaylistOrAlbum && browseId.isNotBlank() && title.isNotBlank()) {
                                var thumbUrl = ""
                                val thumbs = card.optJSONObject("thumbnail")
                                    ?.optJSONObject("musicThumbnailRenderer")
                                    ?.optJSONObject("thumbnail")
                                    ?.optJSONArray("thumbnails")
                                if (thumbs != null && thumbs.length() > 0) {
                                    val lastThumb = thumbs.optJSONObject(thumbs.length() - 1)
                                    thumbUrl = lastThumb?.optString("url", "") ?: ""
                                }
                                results.add(
                                    PlaylistCard(
                                        title = title,
                                        subtitle = subtitle.ifBlank { "YouTube Music Collection" },
                                        coverUrl = boostThumbResolution(thumbUrl),
                                        searchQuery = title,
                                        listId = browseId,
                                        songCount = 0
                                    )
                                )
                            }
                        }
                    }
                }
            }
        } catch (e: Exception) {
            Log.e("YtMusicClient", "searchPlaylists error: ${e.message}")
        }
        results
    }

    /**
     * Fetches tracks from a YouTube Music playlist or album browse endpoint.
     */
    suspend fun fetchPlaylistTracks(browseId: String): List<YtTrack> =
        fetchPlaylistTitleAndTracks(browseId).second

    /**
     * Fetches both the real playlist title and tracks from a YouTube Music playlist or album browse endpoint.
     */
    suspend fun fetchPlaylistTitleAndTracks(browseId: String): Pair<String, List<YtTrack>> = withContext(Dispatchers.IO) {
        if (browseId.isBlank()) return@withContext "" to emptyList()
        val tracks = mutableListOf<YtTrack>()
        var resolvedTitle = ""
        try {
            val url = URL(YT_MUSIC_BROWSE)
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 5000
                readTimeout = 6500
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("User-Agent", USER_AGENT_WEB)
                setRequestProperty("Origin", "https://music.youtube.com")
                setRequestProperty("Referer", "https://music.youtube.com/")
                setRequestProperty("Connection", "keep-alive")
                googleAuthCookies?.let { setRequestProperty("Cookie", it) }
            }

            val payload = JSONObject().apply {
                put("context", JSONObject().apply {
                    put("client", JSONObject().apply {
                        put("clientName", "WEB_REMIX")
                        put("clientVersion", "1.20241028.01.00")
                        put("hl", "en")
                        put("gl", "IN")
                    })
                })
                put("browseId", if (browseId.startsWith("VL") || browseId.startsWith("MPREb_") || browseId.startsWith("OLAK")) browseId else "VL$browseId")
            }

            OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { it.write(payload.toString()) }

            if (conn.responseCode in 200..299) {
                val respText = BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use { it.readText() }
                val root = JSONObject(respText)
                val twoCol = root.optJSONObject("contents")?.optJSONObject("twoColumnBrowseResultsRenderer")
                val headerTitleRuns = twoCol?.optJSONObject("tabs")?.optJSONArray("tabs")?.optJSONObject(0)
                    ?.optJSONObject("tabRenderer")?.optJSONObject("content")
                    ?.optJSONObject("sectionListRenderer")?.optJSONArray("contents")?.optJSONObject(0)
                    ?.optJSONObject("musicResponsiveHeaderRenderer")?.optJSONObject("title")?.optJSONArray("runs")
                    ?: root.optJSONObject("header")?.optJSONObject("musicDetailHeaderRenderer")
                        ?.optJSONObject("title")?.optJSONArray("runs")
                if (headerTitleRuns != null) {
                    resolvedTitle = (0 until headerTitleRuns.length()).joinToString("") {
                        headerTitleRuns.optJSONObject(it)?.optString("text", "") ?: ""
                    }.trim()
                }
                val sections = twoCol?.optJSONObject("secondaryContents")
                    ?.optJSONObject("sectionListRenderer")
                    ?.optJSONArray("contents")

                val playlistShelf = if (sections != null && sections.length() > 0) {
                    sections.optJSONObject(0)?.optJSONObject("musicPlaylistShelfRenderer")
                } else {
                    root.optJSONObject("contents")
                        ?.optJSONObject("singleColumnBrowseResultsRenderer")
                        ?.optJSONArray("tabs")?.optJSONObject(0)
                        ?.optJSONObject("tabRenderer")
                        ?.optJSONObject("content")
                        ?.optJSONObject("sectionListRenderer")
                        ?.optJSONArray("contents")?.optJSONObject(0)
                        ?.optJSONObject("musicPlaylistShelfRenderer")
                }

                val contents = playlistShelf?.optJSONArray("contents")
                val seenIds = mutableSetOf<String>()

                fun parseItems(items: org.json.JSONArray?): String? {
                    if (items == null) return null
                    var nextToken: String? = null
                    for (i in 0 until items.length()) {
                        val entry = items.optJSONObject(i) ?: continue
                        val contToken = entry.optJSONObject("continuationItemRenderer")
                            ?.optJSONObject("continuationEndpoint")
                            ?.optJSONObject("continuationCommand")
                            ?.optString("token", "")
                        if (!contToken.isNullOrBlank()) {
                            nextToken = contToken
                            continue
                        }
                        val card = entry.optJSONObject("musicResponsiveListItemRenderer") ?: continue
                        val flexCols = card.optJSONArray("flexColumns") ?: continue
                        val titleCol = flexCols.optJSONObject(0)?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
                        val titleRuns = titleCol?.optJSONObject("text")?.optJSONArray("runs")
                        val title = (0 until (titleRuns?.length() ?: 0)).joinToString("") {
                            titleRuns?.optJSONObject(it)?.optString("text", "") ?: ""
                        }
                        val artistCol = flexCols.optJSONObject(1)?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
                        val artistRuns = artistCol?.optJSONObject("text")?.optJSONArray("runs")
                        val artist = (0 until (artistRuns?.length() ?: 0)).joinToString("") {
                            artistRuns?.optJSONObject(it)?.optString("text", "") ?: ""
                        }

                        val durationCol = if (flexCols.length() > 2) flexCols.optJSONObject(2)?.optJSONObject("musicResponsiveListItemFlexColumnRenderer") else null
                        val durationRuns = durationCol?.optJSONObject("text")?.optJSONArray("runs")
                        val durationText = (0 until (durationRuns?.length() ?: 0)).joinToString("") {
                            durationRuns?.optJSONObject(it)?.optString("text", "") ?: ""
                        }

                        val playlistItemData = card.optJSONObject("playlistItemData")
                        var videoId = playlistItemData?.optString("videoId", "") ?: ""
                        if (videoId.isBlank()) {
                            val playNav = card.optJSONObject("navigationEndpoint")?.optJSONObject("watchEndpoint")
                            videoId = playNav?.optString("videoId", "") ?: ""
                        }

                        var thumbUrl = ""
                        val thumbs = card.optJSONObject("thumbnail")
                            ?.optJSONObject("musicThumbnailRenderer")
                            ?.optJSONObject("thumbnail")
                            ?.optJSONArray("thumbnails")
                        if (thumbs != null && thumbs.length() > 0) {
                            val lastThumb = thumbs.optJSONObject(thumbs.length() - 1)
                            thumbUrl = lastThumb?.optString("url", "") ?: ""
                        }

                        if (videoId.isNotBlank() && title.isNotBlank() && seenIds.add(videoId)) {
                            tracks.add(
                                YtTrack(
                                    videoId = videoId,
                                    title = title,
                                    artist = artist.ifBlank { "YouTube Music" },
                                    durationText = durationText,
                                    thumbUrl = boostThumbResolution(thumbUrl, videoId),
                                    directStreamUrl = ""
                                )
                            )
                        }
                    }
                    return nextToken
                }

                var nextContinuation = parseItems(contents)
                if (nextContinuation.isNullOrBlank()) {
                    nextContinuation = playlistShelf?.optJSONArray("continuations")
                        ?.optJSONObject(0)
                        ?.optJSONObject("nextContinuationData")
                        ?.optString("continuation", "")
                        ?.takeIf { it.isNotBlank() }
                }

                // Follow YouTube Music InnerTube continuation pages (up to 15 pages = ~1500+ tracks)
                var page = 0
                while (!nextContinuation.isNullOrBlank() && page < 15) {
                    page++
                    val contUrl = URL("$YT_MUSIC_BROWSE?continuation=$nextContinuation")
                    val contConn = (contUrl.openConnection() as HttpURLConnection).apply {
                        requestMethod = "POST"
                        connectTimeout = 5000
                        readTimeout = 6500
                        doOutput = true
                        setRequestProperty("Content-Type", "application/json")
                        setRequestProperty("User-Agent", USER_AGENT_WEB)
                        setRequestProperty("Origin", "https://music.youtube.com")
                        setRequestProperty("Referer", "https://music.youtube.com/")
                        googleAuthCookies?.let { setRequestProperty("Cookie", it) }
                    }
                    val contPayload = JSONObject().apply {
                        put("context", JSONObject().apply {
                            put("client", JSONObject().apply {
                                put("clientName", "WEB_REMIX")
                                put("clientVersion", "1.20241028.01.00")
                                put("hl", "en")
                                put("gl", "IN")
                            })
                        })
                        put("continuation", nextContinuation)
                    }
                    OutputStreamWriter(contConn.outputStream, Charsets.UTF_8).use { it.write(contPayload.toString()) }
                    if (contConn.responseCode !in 200..299) break
                    val contText = BufferedReader(InputStreamReader(contConn.inputStream, Charsets.UTF_8)).use { it.readText() }
                    val contRoot = JSONObject(contText)
                    val contShelf = contRoot.optJSONObject("continuationContents")?.optJSONObject("musicPlaylistShelfContinuation")
                    val contItems = contShelf?.optJSONArray("contents")
                        ?: contRoot.optJSONArray("onResponseReceivedActions")
                            ?.optJSONObject(0)
                            ?.optJSONObject("appendContinuationItemsAction")
                            ?.optJSONArray("continuationItems")
                    val parsedNext = parseItems(contItems)
                    nextContinuation = parsedNext ?: contShelf?.optJSONArray("continuations")
                        ?.optJSONObject(0)
                        ?.optJSONObject("nextContinuationData")
                        ?.optString("continuation", "")
                        ?.takeIf { it.isNotBlank() && it != nextContinuation }
                }
            }
        } catch (e: Exception) {
            Log.e("YtMusicClient", "fetchPlaylistTracks error: ${e.message}")
        }
        resolvedTitle to tracks
    }

    data class YtPlaylistImportResult(
        val title: String,
        val thumbUrl: String,
        val tracks: List<YtTrack>,
    )

    /**
     * Imports any YouTube or YouTube Music playlist URL (including standard Video playlists)
     * by extracting the `list=` ID and querying Piped / InnerTube APIs.
     */
    suspend fun importPlaylistUrl(rawUrl: String): YtPlaylistImportResult? = withContext(Dispatchers.IO) {
        val trimmed = rawUrl.trim()
        if (trimmed.isBlank()) return@withContext null
        val listId = Regex("""[?&]list=([A-Za-z0-9_-]+)""").find(trimmed)?.groupValues?.get(1)
            ?: Regex("""^(?:VL)?((?:PL|OLAK|RDCLAK|UU|LL|FL)[A-Za-z0-9_-]+)$""").find(trimmed)?.groupValues?.get(1)
            ?: return@withContext null

        // 1. Try direct YouTube playlist HTML extraction (works for both YT Music & Video playlists with zero auth)
        fetchPlaylistFromYouTubeHtml(listId)?.let { return@withContext it }

        // 2. Try YouTube Music InnerTube browse endpoint (extracting real header title too)
        val (ytTitle, ytTracks) = fetchPlaylistTitleAndTracks(listId)
        if (ytTracks.isNotEmpty()) {
            return@withContext YtPlaylistImportResult(
                title = ytTitle.ifBlank { "YouTube Playlist ($listId)" },
                thumbUrl = ytTracks.first().thumbUrl,
                tracks = ytTracks,
            )
        }

        // 3. Fallback to working Piped instance
        val pipedBases = listOf("https://cf.piped.video")
        for (base in pipedBases) {
            runCatching {
                val conn = (URL("$base/playlists/$listId").openConnection() as HttpURLConnection).apply {
                    connectTimeout = 3500
                    readTimeout = 4500
                    setRequestProperty("User-Agent", USER_AGENT_WEB)
                }
                if (conn.responseCode in 200..299) {
                    val body = conn.inputStream.bufferedReader().use { it.readText() }
                    if (body.trimStart().startsWith("{")) {
                        val json = JSONObject(body)
                        val plTitle = json.optString("name", "").trim().ifBlank { "YouTube Playlist" }
                        val plThumb = json.optString("thumbnailUrl", "").trim()
                        val streams = json.optJSONArray("relatedStreams")
                        val items = mutableListOf<YtTrack>()
                        if (streams != null) {
                            for (i in 0 until streams.length()) {
                                val obj = streams.optJSONObject(i) ?: continue
                                val itemUrl = obj.optString("url", "")
                                val vid = Regex("""[?&]v=([A-Za-z0-9_-]{11})""").find(itemUrl)?.groupValues?.get(1)
                                    ?: itemUrl.substringAfterLast("/").takeIf { it.length == 11 }
                                    ?: continue
                                val t = obj.optString("title", "").trim().ifBlank { continue }
                                val uploader = obj.optString("uploaderName", "").trim().ifBlank { "YouTube" }
                                val durSec = obj.optLong("duration", 0L)
                                val durText = if (durSec > 0) String.format("%d:%02d", durSec / 60, durSec % 60) else ""
                                val thumb = obj.optString("thumbnail", "").trim().ifBlank {
                                    "https://i.ytimg.com/vi/$vid/hqdefault.jpg"
                                }
                                items.add(
                                    YtTrack(
                                        videoId = vid,
                                        title = t,
                                        artist = uploader,
                                        durationText = durText,
                                        thumbUrl = boostThumbResolution(thumb, vid),
                                        directStreamUrl = "",
                                    )
                                )
                            }
                        }
                        if (items.isNotEmpty()) {
                            return@withContext YtPlaylistImportResult(
                                title = plTitle,
                                thumbUrl = plThumb.ifBlank { items.first().thumbUrl },
                                tracks = items,
                            )
                        }
                    }
                }
            }
        }
        null
    }

    private fun fetchPlaylistFromYouTubeHtml(listId: String): YtPlaylistImportResult? {
        return runCatching {
            val conn = (URL("https://www.youtube.com/playlist?list=$listId").openConnection() as HttpURLConnection).apply {
                connectTimeout = 5000
                readTimeout = 6000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", USER_AGENT_WEB)
                setRequestProperty("Accept-Language", "en-US,en;q=0.9")
            }
            if (conn.responseCode !in 200..299) return@runCatching null
            val html = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            conn.disconnect()

            val marker = "var ytInitialData = "
            val startIdx = html.indexOf(marker).takeIf { it >= 0 } ?: return@runCatching null
            val jsonStart = startIdx + marker.length
            val endIdx = html.indexOf(";</script>", jsonStart).takeIf { it > jsonStart } ?: return@runCatching null
            val root = JSONObject(html.substring(jsonStart, endIdx))

            val plTitle = root.optJSONObject("header")
                ?.optJSONObject("playlistHeaderRenderer")
                ?.optJSONObject("title")
                ?.optString("simpleText", "")
                ?.trim()
                ?.ifBlank { null }
                ?: root.optJSONObject("metadata")
                    ?.optJSONObject("playlistMetadataRenderer")
                    ?.optString("title", "")
                    ?.trim()
                    ?.ifBlank { null }
                ?: "YouTube Playlist"

            val items = mutableListOf<YtTrack>()
            val tabs = root.optJSONObject("contents")
                ?.optJSONObject("twoColumnBrowseResultsRenderer")
                ?.optJSONArray("tabs")
            val tabContent = tabs?.optJSONObject(0)
                ?.optJSONObject("tabRenderer")
                ?.optJSONObject("content")
                ?.optJSONObject("sectionListRenderer")
                ?.optJSONArray("contents")
                ?.optJSONObject(0)
                ?.optJSONObject("itemSectionRenderer")
                ?.optJSONArray("contents")
                ?.optJSONObject(0)
                ?.optJSONObject("playlistVideoListRenderer")
                ?.optJSONArray("contents")

            if (tabContent != null) {
                for (i in 0 until tabContent.length()) {
                    val renderer = tabContent.optJSONObject(i)?.optJSONObject("playlistVideoRenderer") ?: continue
                    val vid = renderer.optString("videoId", "").trim()
                    if (vid.isBlank()) continue
                    val titleObj = renderer.optJSONObject("title")
                    val title = titleObj?.optJSONArray("runs")?.optJSONObject(0)?.optString("text", "")
                        ?: titleObj?.optString("simpleText", "")
                        ?: ""
                    if (title.isBlank()) continue
                    val artist = renderer.optJSONObject("shortBylineText")
                        ?.optJSONArray("runs")?.optJSONObject(0)?.optString("text", "")
                        ?.ifBlank { "YouTube" } ?: "YouTube"
                    val durText = renderer.optJSONObject("lengthText")?.optString("simpleText", "") ?: ""
                    val thumbs = renderer.optJSONObject("thumbnail")?.optJSONArray("thumbnails")
                    val thumb = if (thumbs != null && thumbs.length() > 0) {
                        thumbs.optJSONObject(thumbs.length() - 1)?.optString("url", "").orEmpty()
                    } else ""
                    val cleanThumb = "https://i.ytimg.com/vi/$vid/mqdefault.jpg"
                    items.add(
                        YtTrack(
                            videoId = vid,
                            title = title.trim(),
                            artist = artist.trim(),
                            durationText = durText.trim(),
                            thumbUrl = if (thumb.contains("hqdefault")) cleanThumb else boostThumbResolution(thumb, vid),
                            directStreamUrl = "",
                        )
                    )
                }
            }
            if (items.isNotEmpty()) {
                YtPlaylistImportResult(
                    title = plTitle,
                    thumbUrl = items.first().thumbUrl,
                    tracks = items,
                )
            } else null
        }.getOrNull()
    }

    /**
     * Resolves Tamil and English top trending hits.
     */
    suspend fun getTrending(languages: Set<String> = setOf("Tamil", "English")): List<YtTrack> = withContext(Dispatchers.IO) {
        val query = when {
            "Tamil" in languages && "English" in languages -> "Latest Tamil English Hit Songs 2026"
            "Tamil" in languages -> "Latest Tamil Songs 2026 Anirudh AR Rahman"
            "Telugu" in languages -> "Latest Telugu Hit Songs 2026"
            "Hindi" in languages -> "Top Bollywood Songs 2026"
            "Malayalam" in languages -> "Latest Malayalam Songs 2026"
            else -> "Top Trending Global Songs 2026"
        }
        searchSongs(query)
    }

    fun invalidateStreamCache(videoId: String) {
        if (videoId.isNotBlank()) streamUrlCache.remove(videoId)
    }

    /**
     * Fetches official YouTube Music "Up Next" radio queue of similar tracks based on the currently playing song.
     */
    suspend fun fetchUpNextRadio(videoId: String, title: String, artist: String): List<YtTrack> = withContext(Dispatchers.IO) {
        val cleanVid = if (videoId.startsWith("saavn_")) "" else videoId.trim()
        val seedLower = title.lowercase().trim()
        val tracks = mutableListOf<YtTrack>()

        val resolvedVid = cleanVid.ifBlank {
            val cleanTitle = title.replace(Regex("""\(.*?\)|\[.*?\]"""), "").trim()
            searchSongs("$cleanTitle $artist").firstOrNull()?.videoId ?: ""
        }

        if (resolvedVid.isNotBlank()) {
            try {
                val conn = (URL(YT_MUSIC_NEXT).openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 4500
                    readTimeout = 5500
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json")
                    setRequestProperty("User-Agent", USER_AGENT_WEB)
                    setRequestProperty("Origin", "https://music.youtube.com")
                    setRequestProperty("Referer", "https://music.youtube.com/")
                    setRequestProperty("Connection", "keep-alive")
                    googleAuthCookies?.let { setRequestProperty("Cookie", it) }
                }

                val payload = JSONObject().apply {
                    put("context", JSONObject().apply {
                        put("client", JSONObject().apply {
                            put("clientName", "WEB_REMIX")
                            put("clientVersion", "1.20241028.01.00")
                            put("hl", "en")
                            put("gl", "IN")
                        })
                    })
                    put("videoId", resolvedVid)
                    put("playlistId", "RDAMVM$resolvedVid")
                    put("isAudioOnly", true)
                }

                OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { it.write(payload.toString()) }

                if (conn.responseCode in 200..299) {
                    val respText = BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use { it.readText() }
                    val root = JSONObject(respText)
                    val tabs = root.optJSONObject("contents")
                        ?.optJSONObject("singleColumnMusicWatchNextResultsRenderer")
                        ?.optJSONObject("tabbedRenderer")
                        ?.optJSONObject("watchNextTabbedResultsRenderer")
                        ?.optJSONArray("tabs")
                    val contents = tabs?.optJSONObject(0)
                        ?.optJSONObject("tabRenderer")
                        ?.optJSONObject("content")
                        ?.optJSONObject("musicQueueRenderer")
                        ?.optJSONObject("content")
                        ?.optJSONObject("playlistPanelRenderer")
                        ?.optJSONArray("contents")

                    if (contents != null) {
                        for (i in 0 until contents.length()) {
                            val itemObj = contents.optJSONObject(i) ?: continue
                            val panelItem = itemObj.optJSONObject("playlistPanelVideoRenderer")
                                ?: itemObj.optJSONObject("playlistPanelVideoWrapperRenderer")
                                    ?.optJSONObject("primaryRenderer")
                                    ?.optJSONObject("playlistPanelVideoRenderer")
                                ?: continue
                            val vid = panelItem.optString("videoId", "")
                            if (vid.isBlank() || vid == resolvedVid) continue

                            val titleRuns = panelItem.optJSONObject("title")?.optJSONArray("runs")
                            val t = titleRuns?.optJSONObject(0)?.optString("text", "") ?: ""
                            val bylineRuns = panelItem.optJSONObject("shortBylineText")?.optJSONArray("runs")
                                ?: panelItem.optJSONObject("longBylineText")?.optJSONArray("runs")
                            val a = bylineRuns?.optJSONObject(0)?.optString("text", artist.ifBlank { "YouTube Music" })
                                ?: artist.ifBlank { "YouTube Music" }
                            val dur = panelItem.optJSONObject("lengthText")?.optJSONArray("runs")
                                ?.optJSONObject(0)?.optString("text", "") ?: ""
                            val thumbs = panelItem.optJSONObject("thumbnail")?.optJSONArray("thumbnails")
                            val rawThumb = if (thumbs != null && thumbs.length() > 0) {
                                thumbs.optJSONObject(thumbs.length() - 1)?.optString("url", "") ?: ""
                            } else ""

                            if (t.isNotBlank() && t.lowercase().trim() != seedLower && tracks.none { it.videoId == vid || it.title.equals(t, ignoreCase = true) }) {
                                tracks.add(
                                    YtTrack(
                                        videoId = vid,
                                        title = t,
                                        artist = a,
                                        durationText = dur,
                                        thumbUrl = boostThumbResolution(rawThumb, vid),
                                    )
                                )
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                Log.e("YtMusicClient", "fetchUpNextRadio error: ${e.message}")
            }
        }

        // Fallback to smart artist/vibe search if radio returned fewer than 5 items
        if (tracks.size < 5) {
            val primaryArtist = artist.substringBefore(",").substringBefore("•").trim()
            val query = if (primaryArtist.isNotBlank() && !primaryArtist.equals("Unknown", ignoreCase = true) && !primaryArtist.equals("YouTube Music", ignoreCase = true)) {
                "$primaryArtist best songs"
            } else {
                "${title.replace(Regex("""\(.*?\)|\[.*?\]"""), "").trim()} similar songs"
            }
            searchSongs(query).forEach { hit ->
                if (hit.videoId != resolvedVid && hit.title.lowercase().trim() != seedLower &&
                    tracks.none { it.videoId == hit.videoId || it.title.equals(hit.title, ignoreCase = true) }
                ) {
                    tracks.add(hit)
                }
            }
        }
        tracks.take(16)
    }

    /**
     * Ultra-fast direct audio stream resolution returning stream URL + exact matching User-Agent.
     * 3-tier fallback: iOS -> Android -> Android VR.
     */
    suspend fun resolveStreamUrlWithUa(
        videoId: String,
        forceRefresh: Boolean = false,
        excludeClients: Set<String> = emptySet(),
    ): YtResolvedStream? = withContext(Dispatchers.IO) {
        if (videoId.isBlank()) return@withContext null

        val now = System.currentTimeMillis()
        if (!forceRefresh && excludeClients.isEmpty()) {
            streamUrlCache.get(videoId)?.let { (cached, expiry) ->
                if (now < expiry) return@withContext cached
            }
        }

        // NEVER try IOS for LibVLC (Google CDN rejects c=IOS URLs with HTTP 403 inside LibVLC).
        // Keep ANDROID_VR / ANDROID / VISIONOS strictly ahead.
        if (excludeClients.isNotEmpty()) {
            excludeClients.forEach { markClientRefused(it) }
        }
        val clients = orderedClients(listOf("ANDROID_VR", "ANDROID", "VISIONOS", "VISIONOS_1_04"))
            .filterNot { it in excludeClients }
        for (client in clients) {
            val resolved = fetchStreamWithClient(videoId, client)
            if (resolved != null && resolved.url.isNotBlank() && verifyStreamReachable(resolved.url, resolved.userAgent, client)) {
                markClientWorked(client)
                streamUrlCache.put(videoId, resolved to (now + 2 * 3600 * 1000L))
                return@withContext resolved
            } else {
                markClientRefused(client)
            }
        }
        val pipedAudio = fetchAudioStreamFromPiped(videoId)
        if (pipedAudio != null && pipedAudio.url.isNotBlank()) {
            streamUrlCache.put(videoId, pipedAudio to (now + 2 * 3600 * 1000L))
            return@withContext pipedAudio
        }
        null
    }

    suspend fun resolveStreamUrl(videoId: String): String? = resolveStreamUrlWithUa(videoId)?.url

    /**
     * Public, zero-auth YouTube search suggestion predictions.
     * No Google account or cookies needed.
     */
    suspend fun getSearchSuggestions(query: String): List<String> = withContext(Dispatchers.IO) {
        val q = query.trim()
        if (q.isBlank()) return@withContext emptyList()
        runCatching {
            val enc = java.net.URLEncoder.encode(q, "UTF-8")
            val url = URL("https://suggestqueries.google.com/complete/search?client=firefox&ds=yt&q=$enc")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                connectTimeout = 1500
                readTimeout = 1500
                setRequestProperty("User-Agent", "Mozilla/5.0")
            }
            if (conn.responseCode in 200..299) {
                val json = conn.inputStream.bufferedReader().use { it.readText() }
                val arr = org.json.JSONArray(json)
                val suggestions = arr.optJSONArray(1) ?: return@runCatching emptyList<String>()
                val list = mutableListOf<String>()
                for (i in 0 until suggestions.length()) {
                    val s = suggestions.optString(i, "").trim()
                    if (s.isNotBlank() && !s.equals(q, ignoreCase = true)) {
                        list.add(s)
                    }
                }
                list.take(7)
            } else emptyList()
        }.getOrDefault(emptyList())
    }

    private val videoStreamCache = ConcurrentHashMap<String, Pair<YtResolvedStream, Long>>()
    private const val VIDEO_CACHE_TTL_MS = 2L * 60L * 60L * 1000L

    suspend fun resolveVideoStreamUrlWithUa(videoId: String): YtResolvedStream? = withContext(Dispatchers.IO) {
        if (videoId.isBlank()) return@withContext null
        val cached = videoStreamCache[videoId]
        if (cached != null && (System.currentTimeMillis() - cached.second) < VIDEO_CACHE_TTL_MS) {
            return@withContext cached.first
        }
        val winner: YtResolvedStream? = coroutineScope {
            val clients = orderedClients(listOf("VISIONOS", "IOS", "ANDROID_VR", "VISIONOS_1_04", "TV_EMBEDDED", "ANDROID_TESTSUITE", "ANDROID"))
            // True first-winner parallel racing across top 3 clients for instant startup
            if (clients.size >= 3) {
                val top3 = clients.take(3)
                val ch = Channel<Pair<String, YtResolvedStream>>(Channel.UNLIMITED)
                val jobs = top3.map { c ->
                    launch {
                        val r = runCatching { fetchVideoStreamWithClient(videoId, c) }.getOrNull()
                        if (r != null && r.url.isNotBlank() && r.isVideo) {
                            ch.trySend(c to r)
                        }
                    }
                }
                launch {
                    jobs.forEach { it.join() }
                    ch.close()
                }
                val first = ch.receiveCatching().getOrNull()
                if (first != null) {
                    jobs.forEach { it.cancel() }
                    markClientWorked(first.first)
                    return@coroutineScope first.second
                }
            }
            for (client in clients.drop(3)) {
                val resolved = fetchVideoStreamWithClient(videoId, client)
                if (resolved != null && resolved.url.isNotBlank() && resolved.isVideo) {
                    markClientWorked(client)
                    return@coroutineScope resolved
                } else {
                    markClientRefused(client)
                }
            }
            val pipedRes = fetchVideoStreamFromPiped(videoId)
            if (pipedRes != null && pipedRes.url.isNotBlank()) return@coroutineScope pipedRes
            val invRes = AltMusicEngineClient.resolveVideoStream(videoId)
            if (invRes != null && invRes.url.isNotBlank()) return@coroutineScope invRes
            fetchVideoFromWatchHtml(videoId)
        }
        if (winner != null && winner.url.isNotBlank()) {
            videoStreamCache[videoId] = winner to System.currentTimeMillis()
        }
        winner
    }

    private fun fetchVideoFromWatchHtml(videoId: String): YtResolvedStream? {
        return runCatching {
            val conn = (URL("https://www.youtube.com/watch?v=$videoId").openConnection() as HttpURLConnection).apply {
                connectTimeout = 4500
                readTimeout = 5500
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", USER_AGENT_WEB)
                setRequestProperty("Accept-Language", "en-US,en;q=0.9")
            }
            if (conn.responseCode !in 200..299) return@runCatching null
            val html = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            conn.disconnect()
            val marker = "var ytInitialPlayerResponse = "
            val startIdx = html.indexOf(marker).takeIf { it >= 0 } ?: return@runCatching null
            val jsonStart = startIdx + marker.length
            val endIdx = html.indexOf(";</script>", jsonStart).takeIf { it > jsonStart } ?: return@runCatching null
            val root = JSONObject(html.substring(jsonStart, endIdx))
            val vd = root.optJSONObject("videoDetails")
            val title = vd?.optString("title", "")?.trim().orEmpty()
            val author = vd?.optString("author", "")?.trim().orEmpty()
            val streaming = root.optJSONObject("streamingData") ?: return@runCatching null
            val hls = streaming.optString("hlsManifestUrl", "")
            if (hls.isNotBlank()) {
                return@runCatching YtResolvedStream(hls, USER_AGENT_WEB, isVideo = true, title = title, author = author)
            }
            val formats = streaming.optJSONArray("formats")
            if (formats != null) {
                for (i in formats.length() - 1 downTo 0) {
                    val f = formats.optJSONObject(i) ?: continue
                    val u = f.optString("url", "")
                    if (u.isNotBlank()) {
                        return@runCatching YtResolvedStream(u, USER_AGENT_WEB, isVideo = true, title = title, author = author)
                    }
                }
            }
            null
        }.getOrNull()
    }

    private fun fetchVideoStreamWithClient(videoId: String, clientType: String): YtResolvedStream? {
        try {
            val ua = userAgentForClient(clientType)
            val url = URL(YT_PLAYER)
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 3500
                readTimeout = 4000
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("User-Agent", ua)
                setRequestProperty("Connection", "keep-alive")
                googleAuthCookies?.let { setRequestProperty("Cookie", it) }
            }

            val payload = JSONObject().apply {
                put("context", JSONObject().apply {
                    put("client", buildInnerTubeClientJson(clientType))
                    if (clientType == "TV_EMBEDDED") {
                        put("thirdParty", JSONObject().apply {
                            put("embedUrl", "https://www.youtube.com")
                        })
                    }
                })
                put("videoId", videoId)
                put("racyCheckOk", true)
                put("contentCheckOk", true)
            }

            OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { it.write(payload.toString()) }

            if (conn.responseCode in 200..299) {
                val respText = BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use { it.readText() }
                val root = JSONObject(respText)
                val videoDetails = root.optJSONObject("videoDetails")
                val videoTitle = videoDetails?.optString("title", "")?.trim().orEmpty()
                val videoAuthor = videoDetails?.optString("author", "")?.trim().orEmpty()
                val videoThumb = videoDetails?.optJSONObject("thumbnail")?.optJSONArray("thumbnails")?.let { arr ->
                    if (arr.length() > 0) arr.optJSONObject(arr.length() - 1)?.optString("url", "") else ""
                }.orEmpty().ifBlank { "https://img.youtube.com/vi/$videoId/hqdefault.jpg" }

                val streamingData = root.optJSONObject("streamingData") ?: return null

                var subUrl: String? = null
                val captions = root.optJSONObject("captions")
                val captionTracks = captions?.optJSONObject("playerCaptionsTracklistRenderer")?.optJSONArray("captionTracks")
                if (captionTracks != null && captionTracks.length() > 0) {
                    // Prefer manual non-ASR track if present, otherwise include AI ASR track, requested in json3 for full cue fidelity
                    var picked: JSONObject? = null
                    for (idx in 0 until captionTracks.length()) {
                        val tr = captionTracks.optJSONObject(idx) ?: continue
                        val kind = tr.optString("kind", "")
                        if (picked == null || (!kind.equals("asr", ignoreCase = true) && picked.optString("kind", "").equals("asr", ignoreCase = true))) {
                            picked = tr
                        }
                    }
                    val rawBase = picked?.optString("baseUrl", "")
                    if (!rawBase.isNullOrBlank()) {
                        subUrl = if (rawBase.contains("fmt=")) {
                            rawBase.replace(Regex("""fmt=[^&]+"""), "fmt=json3")
                        } else {
                            "$rawBase&fmt=json3"
                        }
                    }
                }

                // 1. Apple HLS manifest first (adaptive multi-resolution up to 1080p, 1440p, 4K with HW+ acceleration in LibVLC)
                val hlsUrl = streamingData.optString("hlsManifestUrl", "")
                if (hlsUrl.isNotBlank()) {
                    return YtResolvedStream(hlsUrl, ua, isVideo = true, title = videoTitle, author = videoAuthor, thumbUrl = videoThumb, subtitleUrl = subUrl)
                }

                // 2. High-resolution adaptive video formats (1080p / 1440p / 2160p)
                val adaptive = streamingData.optJSONArray("adaptiveFormats")
                if (adaptive != null) {
                    var bestAdaptiveUrl: String? = null
                    var bestAdaptHeight = 0
                    for (i in 0 until adaptive.length()) {
                        val f = adaptive.optJSONObject(i) ?: continue
                        val mime = f.optString("mimeType", "")
                        if (mime.contains("video")) {
                            val directUrl = f.optString("url", "")
                            val height = f.optInt("height", 0)
                            if (directUrl.isNotBlank() && height >= bestAdaptHeight) {
                                bestAdaptiveUrl = directUrl
                                bestAdaptHeight = height
                            }
                        }
                    }
                    if (bestAdaptiveUrl != null && bestAdaptHeight >= 1080) {
                        return YtResolvedStream(bestAdaptiveUrl, ua, isVideo = true, title = videoTitle, author = videoAuthor, thumbUrl = videoThumb, subtitleUrl = subUrl)
                    }
                }

                // 3. Multiplexed combined formats fallback (itag 22 = 720p, itag 18 = 360p)
                val formats = streamingData.optJSONArray("formats")
                if (formats != null) {
                    var bestVideoUrl: String? = null
                    var bestHeight = 0
                    for (i in 0 until formats.length()) {
                        val f = formats.optJSONObject(i) ?: continue
                        val directUrl = f.optString("url", "")
                        val height = f.optInt("height", 0)
                        if (directUrl.isNotBlank() && height >= bestHeight) {
                            bestVideoUrl = directUrl
                            bestHeight = height
                        }
                    }
                    if (bestVideoUrl != null) return YtResolvedStream(bestVideoUrl, ua, isVideo = true, title = videoTitle, author = videoAuthor, thumbUrl = videoThumb, subtitleUrl = subUrl)
                }

                // 4. Any remaining adaptive video format fallback
                if (adaptive != null) {
                    var bestAdaptiveUrl: String? = null
                    var bestAdaptHeight = 0
                    for (i in 0 until adaptive.length()) {
                        val f = adaptive.optJSONObject(i) ?: continue
                        val mime = f.optString("mimeType", "")
                        if (mime.contains("video")) {
                            val directUrl = f.optString("url", "")
                            val height = f.optInt("height", 0)
                            if (directUrl.isNotBlank() && height >= bestAdaptHeight) {
                                bestAdaptiveUrl = directUrl
                                bestAdaptHeight = height
                            }
                        }
                    }
                    if (bestAdaptiveUrl != null) return YtResolvedStream(bestAdaptiveUrl, ua, isVideo = true, title = videoTitle, author = videoAuthor, thumbUrl = videoThumb, subtitleUrl = subUrl)
                }
            }
        } catch (_: Exception) {}
        return null
    }

    private fun fetchStreamWithClient(videoId: String, clientType: String): YtResolvedStream? {
        try {
            val ua = userAgentForClient(clientType)
            val url = URL(YT_PLAYER)
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 4500
                readTimeout = 5000
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("User-Agent", ua)
                setRequestProperty("Connection", "keep-alive")
                googleAuthCookies?.let { setRequestProperty("Cookie", it) }
            }

            val payload = JSONObject().apply {
                put("context", JSONObject().apply {
                    put("client", buildInnerTubeClientJson(clientType))
                })
                put("videoId", videoId)
                put("racyCheckOk", true)
                put("contentCheckOk", true)
            }

            OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { it.write(payload.toString()) }

            if (conn.responseCode in 200..299) {
                val respText = BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use { it.readText() }
                val root = JSONObject(respText)
                val streamingData = root.optJSONObject("streamingData") ?: return null
                val loudnessDb = root.optJSONObject("playerConfig")
                    ?.optJSONObject("audioConfig")
                    ?.takeIf { it.has("loudnessDb") }
                    ?.optDouble("loudnessDb")
                    ?.takeIf { it.isFinite() }
                    ?.toFloat()

                // A. Prefer adaptive audio-only formats: itag 251 (Opus) > other Opus > itag 140 (AAC) > highest bitrate
                val adaptive = streamingData.optJSONArray("adaptiveFormats")
                if (adaptive != null) {
                    var bestAudioUrl: String? = null
                    var bestScore = -1
                    var bestBitrate = 0
                    var bestItag = 0
                    var bestCodec = ""

                    for (i in 0 until adaptive.length()) {
                        val f = adaptive.optJSONObject(i) ?: continue
                        val mime = f.optString("mimeType", "")
                        if (!mime.contains("audio", ignoreCase = true)) continue
                        val directUrl = f.optString("url", "")
                        if (directUrl.isBlank()) continue
                        val itag = f.optInt("itag", 0)
                        val bitrate = f.optInt("bitrate", 0)
                        val isOpus = itag == 251 || mime.contains("opus", ignoreCase = true)
                        val tier = when {
                            itag == 251 -> 3_000_000
                            isOpus -> 2_000_000
                            itag == 140 -> 1_000_000
                            else -> 0
                        }
                        val score = tier + bitrate
                        if (score > bestScore) {
                            bestScore = score
                            bestAudioUrl = directUrl
                            bestBitrate = bitrate
                            bestItag = itag
                            bestCodec = if (isOpus) "opus" else "aac"
                        }
                    }
                    if (bestAudioUrl != null) {
                        return YtResolvedStream(
                            url = bestAudioUrl,
                            userAgent = ua,
                            loudnessDb = loudnessDb,
                            itag = bestItag,
                            bitrateKbps = bestBitrate / 1000,
                            codec = bestCodec,
                        )
                    }
                }

                // B. Fallback to combined formats (Format 18: AAC audio 44.1kHz)
                val formats = streamingData.optJSONArray("formats")
                if (formats != null) {
                    for (i in 0 until formats.length()) {
                        val f = formats.optJSONObject(i) ?: continue
                        val directUrl = f.optString("url", "")
                        if (directUrl.isNotBlank()) {
                            return YtResolvedStream(
                                url = directUrl,
                                userAgent = ua,
                                loudnessDb = loudnessDb,
                                itag = f.optInt("itag", 18),
                                bitrateKbps = f.optInt("bitrate", 0) / 1000,
                                codec = "aac",
                            )
                        }
                    }
                }
            }
        } catch (_: Exception) {}
        return null
    }

    fun fetchVideoStreamFromPiped(videoId: String): YtResolvedStream? {
        val pipedEndpoints = listOf(
            "https://cf.piped.video/streams/",
            "https://pipedapi.adminforge.de/streams/",
        )
        for (base in pipedEndpoints) {
            try {
                val conn = (URL("$base$videoId").openConnection() as HttpURLConnection).apply {
                    connectTimeout = 3000
                    readTimeout = 3500
                    setRequestProperty("User-Agent", USER_AGENT_WEB)
                }
                if (conn.responseCode in 200..299) {
                    val resp = conn.inputStream.bufferedReader().use { it.readText() }
                    val obj = JSONObject(resp)
                    val pTitle = obj.optString("title", "").trim()
                    val pAuthor = obj.optString("uploader", "").trim()
                    val pThumb = obj.optString("thumbnailUrl", "").trim().ifBlank { "https://img.youtube.com/vi/$videoId/hqdefault.jpg" }
                    var pSubUrl: String? = null
                    val subArr = obj.optJSONArray("subtitles")
                    if (subArr != null && subArr.length() > 0) {
                        pSubUrl = subArr.optJSONObject(0)?.optString("url", "")?.takeIf { it.isNotBlank() }
                    }
                    val hlsUrl = obj.optString("hls", "")
                    if (hlsUrl.isNotBlank()) {
                        return YtResolvedStream(hlsUrl, USER_AGENT_WEB, isVideo = true, title = pTitle, author = pAuthor, thumbUrl = pThumb, subtitleUrl = pSubUrl)
                    }
                    val videoStreams = obj.optJSONArray("videoStreams")
                    if (videoStreams != null && videoStreams.length() > 0) {
                        var bestStream: YtResolvedStream? = null
                        var bestScore = 0
                        for (i in 0 until videoStreams.length()) {
                            val v = videoStreams.optJSONObject(i) ?: continue
                            val streamUrl = v.optString("url", "")
                            if (streamUrl.isBlank()) continue
                            val isVideoOnly = v.optBoolean("videoOnly", false)
                            val quality = v.optString("quality", "")
                            val qNum = Regex("""\d+""").find(quality)?.value?.toIntOrNull() ?: 0
                            val score = if (!isVideoOnly) qNum + 10000 else qNum
                            if (score > bestScore) {
                                bestScore = score
                                bestStream = YtResolvedStream(streamUrl, USER_AGENT_WEB, isVideo = true, title = pTitle, author = pAuthor, thumbUrl = pThumb, subtitleUrl = pSubUrl)
                            }
                        }
                        if (bestStream != null) return bestStream
                    }
                }
            } catch (_: Exception) {}
        }
        return null
    }

    fun fetchAudioStreamFromPiped(videoId: String): YtResolvedStream? {
        val pipedEndpoints = listOf(
            "https://pipedapi.adminforge.de/streams/",
            "https://piped-api.lunar.icu/streams/",
            "https://api.piped.yt/streams/",
            "https://cf.piped.video/streams/"
        )
        for (base in pipedEndpoints) {
            try {
                val conn = (URL("$base$videoId").openConnection() as HttpURLConnection).apply {
                    connectTimeout = 4000
                    readTimeout = 4000
                    setRequestProperty("User-Agent", USER_AGENT_WEB)
                }
                if (conn.responseCode in 200..299) {
                    val resp = conn.inputStream.bufferedReader().use { it.readText() }
                    val obj = JSONObject(resp)
                    val audioStreams = obj.optJSONArray("audioStreams")
                    if (audioStreams != null && audioStreams.length() > 0) {
                        for (i in audioStreams.length() - 1 downTo 0) {
                            val a = audioStreams.optJSONObject(i) ?: continue
                            val streamUrl = a.optString("url", "")
                            if (streamUrl.isNotBlank()) {
                                return YtResolvedStream(streamUrl, USER_AGENT_WEB, isVideo = false)
                            }
                        }
                    }
                }
            } catch (_: Exception) {}
        }
        return null
    }

    suspend fun fetchLyrics(title: String, artist: String): String? = withContext(Dispatchers.IO) {
        val cacheKey = "$title::$artist".lowercase()
        lyricsCache.get(cacheKey)?.let { return@withContext it }

        fun parseLrcJson(json: JSONObject): String? {
            val synced = if (!json.isNull("syncedLyrics")) json.optString("syncedLyrics", "").trim() else ""
            if (synced.isNotBlank() && !synced.equals("null", ignoreCase = true)) return synced
            val plain = if (!json.isNull("plainLyrics")) json.optString("plainLyrics", "").trim() else ""
            if (plain.isNotBlank() && !plain.equals("null", ignoreCase = true)) return plain
            return null
        }

        fun getJson(urlStr: String): String? = runCatching {
            val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                connectTimeout = 3000
                readTimeout = 3500
                setRequestProperty("User-Agent", "MICA/1.0 (Android; OpenSource)")
                setRequestProperty("Connection", "keep-alive")
            }
            if (conn.responseCode in 200..299) {
                BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use { it.readText() }
            } else {
                conn.disconnect()
                null
            }
        }.getOrNull()

        try {
            val cleanTitle = title
                .replace(Regex("""\(.*?\)|\[.*?\]"""), "")
                .replace(Regex("""(?i)\s*[-–|•]\s*from\s+.*$"""), "")
                .substringBefore(" • ")
                .trim()
                .ifBlank { title.trim() }
            val cleanArtist = artist
                .replace(Regex("""\(.*?\)|\[.*?\]"""), "")
                .substringBefore(',')
                .substringBefore('&')
                .trim()
            val ignoreArtist = cleanArtist.isBlank() ||
                cleanArtist.equals("Unknown", true) ||
                cleanArtist.equals("Unknown artist", true) ||
                cleanArtist.equals("YouTube Music", true)

            // 1. Exact LRCLIB lookup
            if (!ignoreArtist) {
                val exactUrl = "$LRCLIB_API?track_name=${URLEncoder.encode(cleanTitle, "UTF-8")}&artist_name=${URLEncoder.encode(cleanArtist, "UTF-8")}"
                getJson(exactUrl)?.let { body ->
                    parseLrcJson(JSONObject(body))?.let { found ->
                        lyricsCache.put(cacheKey, found)
                        return@withContext found
                    }
                }
            }

            // 2. Fuzzy LRCLIB search (title + primary artist, then title-only)
            val queries = buildList {
                if (!ignoreArtist) add("$cleanTitle $cleanArtist")
                add(cleanTitle)
            }
            for (q in queries) {
                val searchUrl = "https://lrclib.net/api/search?q=${URLEncoder.encode(q, "UTF-8")}"
                val arrBody = getJson(searchUrl) ?: continue
                val arr = runCatching { JSONArray(arrBody) }.getOrNull() ?: continue
                for (i in 0 until minOf(arr.length(), 5)) {
                    val obj = arr.optJSONObject(i) ?: continue
                    parseLrcJson(obj)?.let { found ->
                        lyricsCache.put(cacheKey, found)
                        return@withContext found
                    }
                }
            }
        } catch (_: Exception) {}
        null
    }
}
