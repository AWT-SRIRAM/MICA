package app.mica

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Automatic alternative music engines (Invidious + Audius) used seamlessly when
 * primary engines (JioSaavn / YouTube Music) are unreachable on restricted networks.
 */
object AltMusicEngineClient {
    private const val TAG = "AltMusicEngine"

    private val invidiousHosts = listOf(
        "https://inv.nadeko.net",
        "https://invidious.nerdvpn.de",
        "https://yewtu.be",
    )

    private const val AUDIUS_DISCOVERY = "https://discoveryprovider.audius.co/v1"

    private fun fetchJson(urlStr: String, timeoutMs: Int = 3500): String? = runCatching {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            connectTimeout = timeoutMs
            readTimeout = timeoutMs
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "MICA-Android/1.0")
            setRequestProperty("Accept", "application/json")
        }
        val code = conn.responseCode
        if (code in 200..299) {
            conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } else {
            conn.disconnect()
            null
        }
    }.getOrNull()

    suspend fun searchTracks(query: String, limit: Int = 15): List<YtTrack> = withContext(Dispatchers.IO) {
        val cleanQ = query.trim()
        if (cleanQ.isBlank()) return@withContext emptyList()
        val enc = URLEncoder.encode(cleanQ, "UTF-8")

        // 1. Try public Invidious search API
        for (host in invidiousHosts) {
            val body = fetchJson("$host/api/v1/search?q=$enc&type=video") ?: continue
            val arr = runCatching { JSONArray(body) }.getOrNull() ?: continue
            val out = mutableListOf<YtTrack>()
            for (i in 0 until minOf(arr.length(), limit)) {
                val obj = arr.optJSONObject(i) ?: continue
                val vid = obj.optString("videoId", "").trim()
                val title = obj.optString("title", "").trim()
                val author = obj.optString("author", "").trim()
                if (vid.isBlank() || title.isBlank()) continue
                val thumbs = obj.optJSONArray("videoThumbnails")
                val thumb = thumbs?.optJSONObject(0)?.optString("url", "")?.let {
                    if (it.startsWith("//")) "https:$it" else if (it.startsWith("/")) "$host$it" else it
                }.orEmpty().ifBlank { "https://i.ytimg.com/vi/$vid/hqdefault.jpg" }
                out.add(
                    YtTrack(
                        videoId = vid,
                        title = title,
                        artist = author.ifBlank { "Music" },
                        thumbUrl = thumb,
                    )
                )
            }
            if (out.isNotEmpty()) return@withContext out
        }

        // 2. Fallback to Audius public discovery API
        val audiusBody = fetchJson("$AUDIUS_DISCOVERY/tracks/search?query=$enc&app_name=MICA") ?: return@withContext emptyList()
        val data = runCatching { JSONObject(audiusBody).optJSONArray("data") }.getOrNull() ?: return@withContext emptyList()
        val out = mutableListOf<YtTrack>()
        for (i in 0 until minOf(data.length(), limit)) {
            val obj = data.optJSONObject(i) ?: continue
            val id = obj.optString("id", "").trim()
            val title = obj.optString("title", "").trim()
            val artist = obj.optJSONObject("user")?.optString("name", "")?.trim().orEmpty()
            if (id.isBlank() || title.isBlank()) continue
            val artwork = obj.optJSONObject("artwork")
            val thumb = artwork?.optString("480x480", "")?.ifBlank { artwork.optString("150x150", "") }.orEmpty()
            out.add(
                YtTrack(
                    videoId = "audius_$id",
                    title = title,
                    artist = artist.ifBlank { "Audius" },
                    thumbUrl = thumb,
                    directStreamUrl = "$AUDIUS_DISCOVERY/tracks/$id/stream?app_name=MICA",
                )
            )
        }
        out
    }

    suspend fun resolveAudioStream(title: String, artist: String, videoId: String = ""): ResolvedAudio? = withContext(Dispatchers.IO) {
        if (videoId.startsWith("audius_")) {
            val id = videoId.removePrefix("audius_")
            return@withContext ResolvedAudio(
                streamUrl = "$AUDIUS_DISCOVERY/tracks/$id/stream?app_name=MICA",
                sourceQuality = "Audius MP3 Stream",
                hdThumbUrl = "",
                userAgent = "MICA-Android/1.0",
            )
        }

        val cleanVid = videoId.takeIf { it.isNotBlank() && !it.startsWith("saavn_") && !it.startsWith("audius_") }.orEmpty()
        val q = "$title $artist".trim()
        val enc = URLEncoder.encode(q, "UTF-8")

        for (host in invidiousHosts) {
            try {
                val targetVid = cleanVid.ifBlank {
                    val sBody = fetchJson("$host/api/v1/search?q=$enc&type=video", 3000) ?: ""
                    runCatching { JSONArray(sBody).optJSONObject(0)?.optString("videoId", "") }.getOrNull().orEmpty()
                }
                if (targetVid.isBlank()) continue

                val vBody = fetchJson("$host/api/v1/videos/$targetVid", 3500) ?: continue
                val vJson = JSONObject(vBody)
                val adaptive = vJson.optJSONArray("adaptiveFormats")
                var bestAudioUrl = ""
                var bestBitrate = 0
                if (adaptive != null) {
                    for (i in 0 until adaptive.length()) {
                        val fmt = adaptive.optJSONObject(i) ?: continue
                        val type = fmt.optString("type", "")
                        if (!type.startsWith("audio/", ignoreCase = true)) continue
                        val url = fmt.optString("url", "").trim()
                        val bitrate = fmt.optInt("bitrate", 0)
                        if (url.isNotBlank() && bitrate >= bestBitrate) {
                            bestBitrate = bitrate
                            bestAudioUrl = url
                        }
                    }
                }
                if (bestAudioUrl.isNotBlank()) {
                    Log.d(TAG, "Resolved audio via Invidious ($host): $title")
                    return@withContext ResolvedAudio(
                        streamUrl = bestAudioUrl,
                        sourceQuality = "Invidious Audio Stream",
                        hdThumbUrl = "https://i.ytimg.com/vi/$targetVid/hqdefault.jpg",
                        userAgent = "MICA-Android/1.0",
                    )
                }
            } catch (_: Exception) {}
        }

        // Last-resort Audius search
        val audiusMatch = searchTracks(q, limit = 1).firstOrNull { it.directStreamUrl.isNotBlank() }
        if (audiusMatch != null) {
            return@withContext ResolvedAudio(
                streamUrl = audiusMatch.directStreamUrl,
                sourceQuality = "Audius MP3 Stream",
                hdThumbUrl = audiusMatch.thumbUrl,
                userAgent = "MICA-Android/1.0",
            )
        }
        null
    }

    suspend fun resolveVideoStream(videoId: String): YtResolvedStream? = withContext(Dispatchers.IO) {
        val cleanVid = videoId.trim()
        if (cleanVid.isBlank()) return@withContext null
        for (host in invidiousHosts) {
            try {
                val vBody = fetchJson("$host/api/v1/videos/$cleanVid", 4000) ?: continue
                val vJson = JSONObject(vBody)
                val vTitle = vJson.optString("title", "").trim()
                val vAuthor = vJson.optString("author", "").trim()
                val vThumb = "https://i.ytimg.com/vi/$cleanVid/hqdefault.jpg"
                val hls = vJson.optString("hlsUrl", "").trim()
                if (hls.isNotBlank()) {
                    return@withContext YtResolvedStream(hls, "MICA-Android/1.0", isVideo = true, title = vTitle, author = vAuthor, thumbUrl = vThumb)
                }
                val formats = vJson.optJSONArray("formatStreams")
                var bestUrl = ""
                var bestHeight = 0
                if (formats != null) {
                    for (i in 0 until formats.length()) {
                        val f = formats.optJSONObject(i) ?: continue
                        val u = f.optString("url", "").trim()
                        val res = f.optString("resolution", "")
                        val h = Regex("""\d+""").find(res)?.value?.toIntOrNull() ?: 0
                        if (u.isNotBlank() && h >= bestHeight) {
                            bestHeight = h
                            bestUrl = u
                        }
                    }
                }
                if (bestUrl.isNotBlank()) {
                    Log.d(TAG, "Resolved video via Invidious ($host): $cleanVid")
                    return@withContext YtResolvedStream(bestUrl, "MICA-Android/1.0", isVideo = true, title = vTitle, author = vAuthor, thumbUrl = vThumb)
                }
            } catch (_: Exception) {}
        }
        null
    }
}
