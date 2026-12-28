package app.mica

import android.util.Log
import app.mica.config.MicaRemoteConfig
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

    private const val ALT_TIMEOUT_MS = 7000

    private fun activeInvidiousHosts(): List<String> =
        MicaRemoteConfig.current.altInvidiousHosts.filter { it.startsWith("https://") }

    private fun fetchJson(urlStr: String, timeoutMs: Int = ALT_TIMEOUT_MS): String? = runCatching {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            connectTimeout = timeoutMs
            readTimeout = timeoutMs
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "MICA-Android/1.0")
            setRequestProperty("Accept", "application/json")
        }
        try {
            val code = conn.responseCode
            // Fail fast on auth/block responses so we never stall fallback resolution
            if (code == 401 || code == 403 || code !in 200..299) {
                Log.w(TAG, "Alt host rejected ($code): $urlStr")
                return@runCatching null
            }
            val contentType = conn.contentType.orEmpty().lowercase()
            if (contentType.isNotBlank() && !contentType.contains("json")) {
                Log.w(TAG, "Alt host returned non-JSON ($contentType): $urlStr")
                return@runCatching null
            }
            conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }.getOrNull()

    suspend fun searchTracks(query: String, limit: Int = 15): List<YtTrack> = withContext(Dispatchers.IO) {
        val cleanQ = query.trim()
        if (cleanQ.isBlank()) return@withContext emptyList()
        val enc = URLEncoder.encode(cleanQ, "UTF-8")

        val hosts = activeInvidiousHosts()
        if (hosts.isEmpty()) return@withContext emptyList()
        for (host in hosts) {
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

        emptyList()
    }

    suspend fun resolveAudioStream(title: String, artist: String, videoId: String = ""): ResolvedAudio? = withContext(Dispatchers.IO) {
        val hosts = activeInvidiousHosts()
        if (hosts.isEmpty()) return@withContext null

        val cleanVid = videoId.takeIf { it.isNotBlank() && !it.startsWith("saavn_") && !it.startsWith("audius_") }.orEmpty()
        val q = "$title $artist".trim()
        val enc = URLEncoder.encode(q, "UTF-8")

        for (host in hosts) {
            try {
                val targetVid = cleanVid.ifBlank {
                    val sBody = fetchJson("$host/api/v1/search?q=$enc&type=video", ALT_TIMEOUT_MS) ?: ""
                    runCatching { JSONArray(sBody).optJSONObject(0)?.optString("videoId", "") }.getOrNull().orEmpty()
                }
                if (targetVid.isBlank()) continue

                val vBody = fetchJson("$host/api/v1/videos/$targetVid", ALT_TIMEOUT_MS) ?: continue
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

        null
    }

    suspend fun resolveVideoStream(videoId: String): YtResolvedStream? = withContext(Dispatchers.IO) {
        val hosts = activeInvidiousHosts()
        if (hosts.isEmpty()) return@withContext null
        val cleanVid = videoId.trim()
        if (cleanVid.isBlank()) return@withContext null
        for (host in hosts) {
            try {
                val vBody = fetchJson("$host/api/v1/videos/$cleanVid", ALT_TIMEOUT_MS) ?: continue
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
