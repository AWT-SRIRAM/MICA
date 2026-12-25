package app.mica

import android.util.Base64
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec

data class JioTrack(
    val id: String,
    val title: String,
    val artist: String,
    val durationText: String = "",
    val thumbUrl: String = "",
    val streamUrl: String = "",
    val language: String = "",
    val album: String = "",
)

object JioSaavnClient {
    private const val TAG = "JioSaavnClient"
    private const val DES_KEY = "38346591"

    /**
     * Decrypts JioSaavn encrypted_media_url to direct CDN stream link (ending in _320.mp4)
     */
    fun decryptMediaUrl(encryptedUrl: String): String? {
        if (encryptedUrl.isBlank()) return null
        try {
            val keyBytes = DES_KEY.toByteArray(Charsets.UTF_8)
            val keySpec = SecretKeySpec(keyBytes, "DES")
            val cipher = Cipher.getInstance("DES/ECB/PKCS5Padding")
            cipher.init(Cipher.DECRYPT_MODE, keySpec)
            val decodedBytes = Base64.decode(encryptedUrl, Base64.DEFAULT)
            val decryptedBytes = cipher.doFinal(decodedBytes)
            val decryptedUrl = String(decryptedBytes, Charsets.UTF_8)
            // Ensure highest quality 320kbps format
            return decryptedUrl
                .replace("_96.mp4", "_320.mp4")
                .replace("_160.mp4", "_320.mp4")
        } catch (e: Exception) {
            Log.e(TAG, "DES Decryption error: ${e.message}")
            return null
        }
    }

    /**
     * Searches JioSaavn for songs and resolves direct 320kbps streams
     */
    fun extractArtist(item: JSONObject): String {
        val moreInfo = item.optJSONObject("more_info")

        // 1. Direct string in more_info or item (ensure it is NOT a JSON string starting with { or [)
        val pStr = moreInfo?.optString("primary_artists")?.takeIf { it.isNotBlank() && !it.startsWith("{") && !it.startsWith("[") }
            ?: item.optString("primary_artists").takeIf { it.isNotBlank() && !it.startsWith("{") && !it.startsWith("[") }
        if (!pStr.isNullOrBlank()) {
            return cleanHtml(pStr)
        }

        val sStr = moreInfo?.optString("singers")?.takeIf { it.isNotBlank() && !it.startsWith("{") && !it.startsWith("[") }
            ?: item.optString("singers").takeIf { it.isNotBlank() && !it.startsWith("{") && !it.startsWith("[") }
        if (!sStr.isNullOrBlank()) {
            return cleanHtml(sStr)
        }

        // 2. Parse artistMap object
        val artistMap = moreInfo?.optJSONObject("artistMap") ?: item.optJSONObject("artistMap")
        if (artistMap != null) {
            val primaryArr = artistMap.optJSONArray("primary_artists")
                ?: artistMap.optJSONArray("artists")
                ?: artistMap.optJSONArray("singers")
            if (primaryArr != null && primaryArr.length() > 0) {
                val names = mutableListOf<String>()
                for (i in 0 until primaryArr.length()) {
                    val aObj = primaryArr.optJSONObject(i)
                    val aName = aObj?.optString("name")?.takeIf { it.isNotBlank() }
                    if (aName != null) names.add(aName)
                }
                if (names.isNotEmpty()) {
                    return cleanHtml(names.joinToString(", "))
                }
            }
        }

        // 3. Check if primary_artists or singers is a JSONArray
        val pArr = moreInfo?.optJSONArray("primary_artists") ?: item.optJSONArray("primary_artists")
            ?: moreInfo?.optJSONArray("singers") ?: item.optJSONArray("singers")
        if (pArr != null && pArr.length() > 0) {
            val names = mutableListOf<String>()
            for (i in 0 until pArr.length()) {
                val aObj = pArr.optJSONObject(i)
                val aName = aObj?.optString("name") ?: pArr.optString(i)
                if (aName.isNotBlank() && !aName.startsWith("{")) names.add(aName)
            }
            if (names.isNotEmpty()) {
                return cleanHtml(names.joinToString(", "))
            }
        }

        // 4. Music director
        val mStr = moreInfo?.optString("music")?.takeIf { it.isNotBlank() && !it.startsWith("{") }
            ?: item.optString("music").takeIf { it.isNotBlank() && !it.startsWith("{") }
        if (!mStr.isNullOrBlank()) return cleanHtml(mStr)

        return "Unknown"
    }

    private fun cleanHtml(s: String): String =
        s.replace("&quot;", "\"").replace("&#039;", "'").replace("&amp;", "&").trim()

    suspend fun searchSongs(query: String, page: Int = 1): List<JioTrack> = withContext(Dispatchers.IO) {
        val cleanQuery = query.trim()
        if (cleanQuery.isBlank()) return@withContext emptyList()
        val safePage = page.coerceAtLeast(1)
        val results = mutableListOf<JioTrack>()

        try {
            val encodedQuery = URLEncoder.encode(cleanQuery, "UTF-8")
            val searchUrl = "https://www.jiosaavn.com/api.php?__call=search.getResults&_format=json&n=20&p=$safePage&q=$encodedQuery&_marker=0&api_version=4&ctx=web6dot0"
            val conn = (URL(searchUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 3500
                readTimeout = 4000
                setRequestProperty("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36")
                setRequestProperty("Accept-Language", "en-IN,ta-IN;q=0.9,en;q=0.8")
                setRequestProperty("Connection", "keep-alive")
            }

            if (conn.responseCode in 200..299) {
                val resp = BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use { it.readText() }
                val root = JSONObject(resp)
                val list = root.optJSONArray("results")
                if (list != null) {
                    for (i in 0 until list.length()) {
                        val item = list.optJSONObject(i) ?: continue
                        val id = item.optString("id", "")
                        var title = item.optString("song", item.optString("title", ""))
                        title = cleanHtml(title)
                        val moreInfo = item.optJSONObject("more_info")
                        val artist = extractArtist(item)
                        val durationSec = item.optInt("duration", 0)
                        val durationText = if (durationSec > 0) "${durationSec / 60}:${(durationSec % 60).toString().padStart(2, '0')}" else ""
                        val language = item.optString("language", "").lowercase(Locale.ROOT)
                        var img = item.optString("image", "")
                        // Upgrade to 500x500 HD
                        img = img.replace("150x150.jpg", "500x500.jpg")
                            .replace("50x50.jpg", "500x500.jpg")

                        val encUrl = moreInfo?.optString("encrypted_media_url", "") ?: ""
                        var directStream = if (encUrl.isNotBlank()) decryptMediaUrl(encUrl) ?: "" else ""

                        if (directStream.isBlank()) {
                            val vlink = moreInfo?.optString("vlink", "") ?: ""
                            if (vlink.isNotBlank()) {
                                directStream = vlink.replace("_96.mp4", "_320.mp4")
                            }
                        }

                        val album = cleanHtml(
                            moreInfo?.optString("album", "").orEmpty()
                                .ifBlank { item.optString("album", "") }
                                .ifBlank { item.optString("subtitle", "") }
                        )
                        if (id.isNotBlank() && title.isNotBlank()) {
                            results.add(
                                JioTrack(
                                    id = id,
                                    title = title,
                                    artist = artist,
                                    durationText = durationText,
                                    thumbUrl = img,
                                    streamUrl = directStream,
                                    language = language,
                                    album = album,
                                )
                            )
                        }
                    }
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Search error: ${e.message}")
        }
        results
    }

    /**
     * Resolves direct 320kbps stream URL for a given title and artist.
     */
    private val blockedKeywords = listOf(
        "karaoke", "tribute", "originally performed", "instrumental",
        "cover version", "8d audio", "slowed", "reverb", "ringtone",
    )

    private fun normalizeTokens(text: String): Set<String> =
        text.lowercase(Locale.ROOT)
            .replace(Regex("""\(.*?\)|\[.*?\]"""), " ")
            .replace(Regex("""[^a-z0-9\s]"""), " ")
            .split(Regex("""\s+"""))
            .filter { it.length > 1 }
            .toSet()

    private fun parseDurationSec(durationText: String): Int? {
        val clean = durationText.trim()
        if (clean.isEmpty()) return null
        clean.toIntOrNull()?.let { return it.takeIf { d -> d > 0 } }
        val parts = clean.split(":").mapNotNull { it.toIntOrNull() }
        return when (parts.size) {
            2 -> (parts[0] * 60 + parts[1]).takeIf { it > 0 }
            3 -> (parts[0] * 3600 + parts[1] * 60 + parts[2]).takeIf { it > 0 }
            else -> null
        }
    }

    private val strictVersionModifiers = listOf(
        "remix", "slowed", "reverb", "lofi", "lo-fi", "instrumental", "karaoke", "8d",
    )

    private val knownRecordLabelRegex = Regex(
        """\b(sony\s*music(\s*south|\s*india)?|think\s*music(\s*india)?|saregama(\s*tamil|\s*south)?|aditya\s*music|lahari\s*music|t-?series|zee\s*music(\s*company)?|junglee\s*music|times\s*music|tips(\s*official|\s*tamil)?|yrf|dharma|sun\s*tv|topic)\b""",
        RegexOption.IGNORE_CASE,
    )

    private val videoCutRegex = Regex(
        """\b(lyric|lyrics|lyrical|music\s*video|video\s*song|official\s*video|full\s*video)\b""",
        RegexOption.IGNORE_CASE,
    )

    private fun stripArtistNoise(raw: String): String =
        raw.replace(Regex("""\s*-\s*topic\b""", RegexOption.IGNORE_CASE), " ")
            .replace(knownRecordLabelRegex, " ")
            .trim()

    /**
     * Validates that a JioSaavn candidate actually matches the requested track
     * before accepting its 320kbps stream; otherwise forces fallback to YT Music exact videoId.
     */
    fun isValidJioSaavnMatch(
        expectedTitle: String,
        expectedArtist: String,
        expectedDurationSec: Int? = null,
        candidateTitle: String,
        candidateArtist: String,
        candidateDurationSec: Int? = null,
    ): Boolean {
        val expectedTitleLower = expectedTitle.lowercase(Locale.ROOT)
        val candidateTitleLower = candidateTitle.lowercase(Locale.ROOT)
        val combined = "$candidateTitleLower ${candidateArtist.lowercase(Locale.ROOT)}"
        val queryCombined = "$expectedTitleLower ${expectedArtist.lowercase(Locale.ROOT)}"

        // 1. Reject tribute / cover spam unless explicitly requested
        if (blockedKeywords.any { kw -> combined.contains(kw) && !queryCombined.contains(kw) }) {
            return false
        }

        // 2. Hard-reject mismatched version modifiers (adds OR drops relative to source title)
        for (mod in strictVersionModifiers) {
            val expectedHas = expectedTitleLower.contains(mod)
            val candidateHas = candidateTitleLower.contains(mod)
            if (expectedHas != candidateHas) return false
        }

        // 3. Title token overlap
        val expectedTitleTokens = normalizeTokens(expectedTitle)
        val candidateTitleTokens = normalizeTokens(candidateTitle)
        val titleOverlap = if (expectedTitleTokens.isNotEmpty()) {
            expectedTitleTokens.intersect(candidateTitleTokens).size.toFloat() / expectedTitleTokens.size
        } else 1f
        if (expectedTitleTokens.isNotEmpty() && titleOverlap < 0.6f) return false

        // 4. Normalized artist matching: strip "- Topic" and record-label suffixes, check token overlap;
        //    if the source artist is purely a label/empty, fall back to high title similarity (>= 0.85).
        val expectedArtistClean = stripArtistNoise(expectedArtist)
        val expectedArtistTokens = normalizeTokens(expectedArtistClean)
        val candidateArtistTokens = normalizeTokens(stripArtistNoise(candidateArtist))
        if (expectedArtistTokens.isNotEmpty()) {
            if (expectedArtistTokens.intersect(candidateArtistTokens).isEmpty()) return false
        } else if (expectedArtist.isNotBlank() && titleOverlap < 0.85f) {
            return false
        }

        // 5. Smart duration guard: ±5s for clean audio, ±12s for Lyric/Music Video uploads
        if (expectedDurationSec != null && candidateDurationSec != null && expectedDurationSec > 0 && candidateDurationSec > 0) {
            val maxDiffSec = if (videoCutRegex.containsMatchIn(expectedTitle)) 12 else 5
            if (kotlin.math.abs(expectedDurationSec - candidateDurationSec) > maxDiffSec) return false
        }

        return true
    }

    private val compilationAlbumKeywords = listOf(
        "hits", "best of", "top ", "melody", "patriotic", "on repeat", "think indie", "indie isai", "love notes", "love anthem", "anthems", "certified bangers", "bangers", "this is ", "tamil classic", "romantic songs", "for you", "for u", "always with", "relax is here", "superhits", "non-stop", "nonstop",
        "collection", "evergreen", "playlist", "vol.", "essentials", "romantic ",
        "konjam paatu", "party mix", "super hits", "golden ", "classics", "mix ",
        "chartbusters", "trending", "love songs", "sad songs", "dance ", "songs 20",
    )

    private fun albumPreferenceScore(candidate: JioTrack, expectedTitle: String): Int {
        val albumLower = candidate.album.lowercase(Locale.ROOT)
        val thumbLower = candidate.thumbUrl.lowercase(Locale.ROOT)
        val combined = "$albumLower $thumbLower"
        var score = ArtworkSanitizer.structuralCoverScore(expectedTitle, candidate.album, candidate.thumbUrl)
        if (compilationAlbumKeywords.any { combined.contains(it) }) {
            score -= 60
        }
        return score
    }

    suspend fun resolve320kbps(
        title: String,
        artist: String,
        preferredLanguages: Set<String> = setOf("tamil"),
        expectedDurationSec: Int? = null,
    ): JioTrack? = withContext(Dispatchers.IO) {
        val cleanTitle = title.replace(Regex("""\(.*?\)|\[.*?\]"""), "").trim()
        val songs = searchSongs("$cleanTitle $artist").take(5)
        if (songs.isEmpty()) return@withContext null

        val validated = songs.filter { candidate ->
            val ok = candidate.streamUrl.isNotBlank() && isValidJioSaavnMatch(
                expectedTitle = title,
                expectedArtist = artist,
                expectedDurationSec = expectedDurationSec,
                candidateTitle = candidate.title,
                candidateArtist = candidate.artist,
                candidateDurationSec = parseDurationSec(candidate.durationText),
            )
            if (!ok) {
                Log.d(TAG, "Rejected JioSaavn candidate '${candidate.title}' by '${candidate.artist}' for '$title' by '$artist'")
            }
            ok
        }

        if (validated.isEmpty()) {
            Log.d(TAG, "No valid JioSaavn 320kbps match for '$title' by '$artist' — falling back to YT Music itag 251")
            return@withContext null
        }

        val lowerFull = "$title $artist".lowercase(Locale.ROOT)
        val explicitOtherLang = listOf("hindi", "kannada", "telugu", "malayalam", "punjabi", "bengali", "marathi")
            .firstOrNull { lowerFull.contains(it) }
        val targetLangs = if (explicitOtherLang != null) {
            setOf(explicitOtherLang)
        } else {
            preferredLanguages.map { it.lowercase(Locale.ROOT) }.toSet().ifEmpty { setOf("tamil") }
        }

        val langFiltered = validated.filter { it.language.lowercase(Locale.ROOT) in targetLangs }
            .ifEmpty { validated.filter { it.language.isBlank() || it.language.lowercase(Locale.ROOT) == "english" } }
            .ifEmpty { validated }

        // Prefer official movie OST / single covers over compilation albums ("Kollywood Patriotic Songs 2026", "Romantic Melody", etc.)
        val selected = langFiltered.maxByOrNull { albumPreferenceScore(it, title) }

        if (selected != null) {
            Log.d(TAG, "Selected JioSaavn 320kbps match '${selected.title}' by '${selected.artist}' for '$title'")
        }
        selected
    }

    /**
     * Searches JioSaavn for curated playlists matching query.
     */
    suspend fun searchPlaylists(query: String): List<PlaylistCard> = withContext(Dispatchers.IO) {
        val clean = query.trim()
        if (clean.isBlank()) return@withContext emptyList()
        val list = mutableListOf<PlaylistCard>()
        try {
            val enc = URLEncoder.encode(clean, "UTF-8")
            val url = "https://www.jiosaavn.com/api.php?__call=search.getPlaylistResults&q=$enc&_format=json&_marker=0&ctx=android&n=20"
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 4000
                readTimeout = 4500
                setRequestProperty("User-Agent", "Mozilla/5.0")
            }
            if (conn.responseCode in 200..299) {
                val text = BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use { it.readText() }
                val root = JSONObject(text)
                val resultsArr = root.optJSONArray("results")
                if (resultsArr != null) {
                    for (i in 0 until resultsArr.length()) {
                        val p = resultsArr.optJSONObject(i) ?: continue
                        val listId = p.optString("listid", p.optString("id", ""))
                        val title = p.optString("listname", p.optString("title", ""))
                            .replace("&quot;", "\"").replace("&#039;", "'").replace("&amp;", "&")
                        val subtitle = p.optString("artist_name", p.optString("subtitle", "${p.optString("numsongs", "50")} Songs"))
                            .replace("&quot;", "\"").replace("&#039;", "'").replace("&amp;", "&")
                        var img = p.optString("image", "")
                            .replace("150x150.jpg", "500x500.jpg")
                            .replace("50x50.jpg", "500x500.jpg")
                        val count = p.optInt("count", p.optInt("numsongs", 0))
                        if (listId.isNotBlank() && title.isNotBlank()) {
                            list.add(
                                PlaylistCard(
                                    title = title,
                                    subtitle = subtitle,
                                    coverUrl = img,
                                    searchQuery = title,
                                    listId = listId,
                                    songCount = count
                                )
                            )
                        }
                    }
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "searchPlaylists error: ${e.message}")
        }
        list
    }

    private fun parsePlaylistSongJson(s: JSONObject): YtTrack? {
        val id = s.optString("id", "").trim()
        val songTitle = s.optString("song", s.optString("title", ""))
            .replace("&quot;", "\"").replace("&#039;", "'").replace("&amp;", "&").trim()
        if (id.isBlank() || songTitle.isBlank()) return null
        val artist = extractArtist(s)
        val durSec = s.optInt("duration", 0)
        val durText = if (durSec > 0) "${durSec / 60}:${(durSec % 60).toString().padStart(2, '0')}" else ""
        val img = s.optString("image", "")
            .replace("150x150.jpg", "500x500.jpg")
            .replace("50x50.jpg", "500x500.jpg")
        val encUrl = s.optString("encrypted_media_url", "")
        val directStream = if (encUrl.isNotBlank()) decryptMediaUrl(encUrl) ?: "" else ""
        return YtTrack(
            videoId = "saavn_$id",
            title = songTitle,
            artist = artist,
            durationText = durText,
            thumbUrl = img,
            directStreamUrl = directStream,
        )
    }

    /**
     * Fetches 100+ individual songs with 320kbps streams from a JioSaavn playlist.
     */
    suspend fun fetchPlaylistTracks(listId: String): List<YtTrack> = withContext(Dispatchers.IO) {
        if (listId.isBlank()) return@withContext emptyList()
        val tracks = mutableListOf<YtTrack>()
        val seenIds = mutableSetOf<String>()
        try {
            val pageSize = 500
            for (page in 1..10) {
                val url = "https://www.jiosaavn.com/api.php?__call=playlist.getDetails&listid=$listId&_format=json&_marker=0&ctx=android&n=$pageSize&p=$page"
                val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 5000
                    readTimeout = 7000
                    setRequestProperty("User-Agent", "Mozilla/5.0")
                }
                if (conn.responseCode !in 200..299) break
                val text = BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use { it.readText() }.trim()
                val root = JSONObject(text)
                var pageAdded = 0
                var rawPageCount = 0
                val listArr = root.optJSONArray("list") ?: root.optJSONArray("songs")
                if (listArr != null) {
                    rawPageCount = listArr.length()
                    for (i in 0 until listArr.length()) {
                        val s = listArr.optJSONObject(i) ?: continue
                        parsePlaylistSongJson(s)?.let { t ->
                            if (seenIds.add(t.videoId)) {
                                tracks.add(t)
                                pageAdded++
                            }
                        }
                    }
                } else {
                    for (i in 0 until pageSize) {
                        val s = root.optJSONObject(i.toString()) ?: continue
                        rawPageCount++
                        parsePlaylistSongJson(s)?.let { t ->
                            if (seenIds.add(t.videoId)) {
                                tracks.add(t)
                                pageAdded++
                            }
                        }
                    }
                }
                if (rawPageCount < pageSize || pageAdded == 0) break
            }
        } catch (e: Exception) {
            Log.e(TAG, "fetchPlaylistTracks error: ${e.message}")
        }
        tracks
    }

    /**
     * Fetches similar / recommended 320kbps tracks based on a JioSaavn song ID or artist.
     */
    suspend fun fetchSimilarSongs(saavnId: String, title: String, artist: String): List<YtTrack> = withContext(Dispatchers.IO) {
        val cleanId = saavnId.removePrefix("saavn_").trim()
        val tracks = mutableListOf<YtTrack>()
        val seedLower = title.lowercase().trim()
        if (cleanId.isNotBlank()) {
            try {
                val url = "https://www.jiosaavn.com/api.php?__call=reco.getreco&pid=$cleanId&_format=json&_marker=0&ctx=android"
                val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 3500
                    readTimeout = 4500
                    setRequestProperty("User-Agent", "Mozilla/5.0")
                }
                if (conn.responseCode in 200..299) {
                    val text = BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use { it.readText() }.trim()
                    val arr = if (text.startsWith("[")) org.json.JSONArray(text) else JSONObject(text).optJSONArray("list")
                    if (arr != null) {
                        for (i in 0 until arr.length()) {
                            val s = arr.optJSONObject(i) ?: continue
                            val id = s.optString("id", "")
                            val songTitle = s.optString("song", s.optString("title", ""))
                                .replace("&quot;", "\"").replace("&#039;", "'").replace("&amp;", "&")
                            val moreInfo = s.optJSONObject("more_info")
                            val songArtist = extractArtist(s).let { if (it == "Unknown" && artist.isNotBlank()) artist else it }
                            val durSec = s.optInt("duration", 0)
                            val durText = if (durSec > 0) "${durSec / 60}:${(durSec % 60).toString().padStart(2, '0')}" else ""
                            val img = s.optString("image", "")
                                .replace("150x150.jpg", "500x500.jpg")
                                .replace("50x50.jpg", "500x500.jpg")
                            val encUrl = s.optString("encrypted_media_url", moreInfo?.optString("encrypted_media_url", "") ?: "")
                            val directStream = if (encUrl.isNotBlank()) decryptMediaUrl(encUrl) ?: "" else ""
                            if (id.isNotBlank() && songTitle.isNotBlank() && songTitle.lowercase().trim() != seedLower) {
                                tracks.add(
                                    YtTrack(
                                        videoId = "saavn_$id",
                                        title = songTitle,
                                        artist = songArtist,
                                        durationText = durText,
                                        thumbUrl = img,
                                        directStreamUrl = directStream,
                                    )
                                )
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "fetchSimilarSongs reco error: ${e.message}")
            }
        }
        if (tracks.size < 6) {
            val primaryArtist = artist.substringBefore(",").substringBefore("•").trim()
            val fallbackQuery = if (primaryArtist.isNotBlank() && !primaryArtist.equals("Unknown", ignoreCase = true)) {
                "$primaryArtist hit songs"
            } else {
                title.replace(Regex("""\(.*?\)|\[.*?\]"""), "").trim()
            }
            val searched = searchSongs(fallbackQuery)
            searched.forEach { j ->
                if (j.title.lowercase().trim() != seedLower && tracks.none { it.title.equals(j.title, ignoreCase = true) }) {
                    tracks.add(
                        YtTrack(
                            videoId = "saavn_${j.id}",
                            title = j.title,
                            artist = j.artist,
                            durationText = j.durationText,
                            thumbUrl = j.thumbUrl,
                            directStreamUrl = j.streamUrl,
                        )
                    )
                }
            }
        }
        tracks.take(15)
    }
}
