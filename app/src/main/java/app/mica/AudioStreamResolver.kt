package app.mica

import android.content.Context
import android.util.Log
import android.util.LruCache
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

enum class AudioSourceMode(val prefValue: String, val label: String) {
    AUTO("auto", "Auto (YT Opus → JioSaavn)"),
    YT_OPUS("yt_opus", "YouTube Opus (160k)"),
    JIOSAAVN("jiosaavn", "JioSaavn (320k AAC)");

    companion object {
        fun fromPref(value: String?): AudioSourceMode =
            entries.firstOrNull { it.prefValue == value } ?: AUTO
    }
}

data class ResolvedAudio(
    val streamUrl: String,
    val sourceQuality: String, // "JioSaavn 320kbps AAC" or "YouTube 160kbps Opus"
    val hdThumbUrl: String = "",
    val userAgent: String = "",
    val resolvedAtMs: Long = System.currentTimeMillis(),
    val loudnessDb: Float? = null,
    val codec: String = "",
    val bitrateKbps: Int = 0,
)

object AudioStreamResolver {
    private const val TAG = "AudioStreamResolver"
    private const val CACHE_TTL_MS = 2 * 3600 * 1000L
    private const val DEFAULT_WEB_UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36"
    private val resolutionCache = LruCache<String, ResolvedAudio>(200)

    private fun cacheKey(title: String, artist: String, ytVideoId: String): String =
        "$title::$artist::$ytVideoId".lowercase()

    fun clearCache() {
        resolutionCache.evictAll()
        NewPipeAudioClient.clearCache()
    }

    fun invalidate(title: String, artist: String, ytVideoId: String = "") {
        resolutionCache.remove(cacheKey(title, artist, ytVideoId))
        resolutionCache.remove(cacheKey(title, artist, ""))
        val cleanYtId = if (ytVideoId.startsWith("saavn_")) "" else ytVideoId
        if (cleanYtId.isNotBlank()) {
            NewPipeAudioClient.invalidate(cleanYtId)
            YtMusicClient.invalidateStreamCache(cleanYtId)
        }
    }

    private fun isStreamReachable(streamUrl: String): Boolean {
        if (!streamUrl.contains("saavn", ignoreCase = true)) return true
        return runCatching {
            val conn = (URL(streamUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 1200
                readTimeout = 1200
                instanceFollowRedirects = true
                setRequestProperty("Range", "bytes=0-1")
                setRequestProperty("User-Agent", DEFAULT_WEB_UA)
            }
            val code = conn.responseCode
            conn.disconnect()
            code in 200..399
        }.getOrDefault(false)
    }

    /**
     * Resolves the highest quality stream with 100% backend fallback:
     * 1. JioSaavn 320kbps AAC primary
     * 2. YouTube Music iOS / Android / Android VR fallback with exact matched User-Agent
     */
    suspend fun resolveBestStream(
        title: String,
        artist: String,
        ytVideoId: String = "",
        rawThumbUrl: String = "",
        directStreamUrl: String = "",
        context: Context? = null,
        expectedDurationSec: Int? = null,
    ): ResolvedAudio? = withContext(Dispatchers.IO) {
        if (context != null) {
            val (_, localAudios) = LibraryCache.load(context)
            val flacMatch = localAudios.firstOrNull { audio ->
                (audio.uri.endsWith(".flac", ignoreCase = true) || audio.title.contains("FLAC", ignoreCase = true)) &&
                PlaybackService.isDuplicateTrack(audio.title, audio.artist, title, artist)
            }
            if (flacMatch != null) {
                Log.d(TAG, "Lossless FLAC upgrade auto-selected from local storage: ${flacMatch.title}")
                return@withContext ResolvedAudio(
                    streamUrl = flacMatch.uri,
                    sourceQuality = "Lossless FLAC (Local Storage)",
                    hdThumbUrl = flacMatch.thumbUri ?: rawThumbUrl,
                    userAgent = "",
                )
            }
        }
        if (directStreamUrl.isNotBlank() && directStreamUrl.startsWith("http")) {
            val isSaavn = directStreamUrl.contains("saavn", ignoreCase = true)
            if (!isSaavn || isStreamReachable(directStreamUrl)) {
                return@withContext ResolvedAudio(
                    streamUrl = directStreamUrl,
                    sourceQuality = if (directStreamUrl.contains("flac", ignoreCase = true) || title.contains("FLAC", ignoreCase = true)) "Lossless FLAC" else "JioSaavn 320kbps AAC",
                    hdThumbUrl = if (rawThumbUrl.isNotBlank()) rawThumbUrl else YtMusicClient.boostThumbResolution(rawThumbUrl, ytVideoId),
                    userAgent = DEFAULT_WEB_UA,
                )
            }
        }
        val key = cacheKey(title, artist, ytVideoId)
        val now = System.currentTimeMillis()
        resolutionCache.get(key)?.let { cached ->
            if (now - cached.resolvedAtMs < CACHE_TTL_MS) {
                return@withContext cached
            } else {
                resolutionCache.remove(key)
            }
        }

        val cleanYtId = if (ytVideoId.startsWith("saavn_")) "" else ytVideoId

        val preferredLangs = context?.let {
            runCatching { Store.prefs(it).getStringSet("online_languages_v1", setOf("Tamil")) }.getOrNull()
        }?.map { it.lowercase() }?.toSet()?.ifEmpty { setOf("tamil") } ?: setOf("tamil")
        val lowerTitleArtist = "$title $artist".lowercase()
        val explicitOtherLang = listOf("hindi", "kannada", "telugu", "malayalam", "punjabi", "bengali", "marathi")
            .firstOrNull { lowerTitleArtist.contains(it) }

        val sourceMode = context?.let {
            runCatching { AudioSourceMode.fromPref(Store.prefs(it).getString("audio_source_mode", "auto")) }.getOrNull()
        } ?: AudioSourceMode.AUTO

        // Fast concurrent race when a valid YouTube ID or title is present
        if (cleanYtId.isNotBlank() || title.isNotBlank()) {
            val jioDeferred = async {
                if (sourceMode == AudioSourceMode.YT_OPUS) return@async null
                withTimeoutOrNull(4500) {
                    try {
                        JioSaavnClient.resolve320kbps(title, artist, preferredLangs, expectedDurationSec = expectedDurationSec)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        null
                    }
                }
            }
            val ytDeferred = async {
                if (sourceMode == AudioSourceMode.JIOSAAVN) return@async null
                withTimeoutOrNull(6000) {
                    try {
                        val vid = cleanYtId.ifBlank {
                            val cleanTitle = title.replace(Regex("""\(.*?\)|\[.*?\]"""), "").trim()
                            YtMusicClient.searchSongs("$cleanTitle $artist").firstOrNull()?.videoId.orEmpty()
                        }
                        if (vid.isBlank()) return@withTimeoutOrNull null
                        // 1. Primary on-device extractor: NewPipeExtractor (itag=251 Opus, rejects DUBBED)
                        val np = NewPipeAudioClient.resolveStream(vid)
                        if (np != null && np.url.isNotBlank()) {
                            return@withTimeoutOrNull YtResolvedStream(
                                url = np.url,
                                userAgent = np.userAgent,
                                itag = np.itag,
                                codec = np.codec,
                                bitrateKbps = np.bitrateKbps,
                                loudnessDb = np.loudnessDb,
                            )
                        }
                        // 2. Fallback: existing InnerTube client resolver
                        YtMusicClient.resolveStreamUrlWithUa(vid)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        null
                    }
                }
            }

            if (sourceMode == AudioSourceMode.AUTO || sourceMode == AudioSourceMode.YT_OPUS) {
                // AUTO / YT_OPUS: Prefer YouTube Music itag=251 Opus first (2.5s budget in AUTO)
                val ytBudget = if (sourceMode == AudioSourceMode.AUTO) 2500L else 6000L
                val ytStream = withTimeoutOrNull(ytBudget) { ytDeferred.await() }
                if (ytStream != null && ytStream.url.isNotBlank()) {
                    val resolved = ResolvedAudio(
                        streamUrl = ytStream.url,
                        sourceQuality = if (ytStream.codec == "opus") "YouTube Music 160kbps Opus" else "YouTube Music ${ytStream.bitrateKbps.coerceAtLeast(128)}kbps AAC",
                        hdThumbUrl = YtMusicClient.boostThumbResolution(rawThumbUrl, cleanYtId),
                        userAgent = ytStream.userAgent,
                        loudnessDb = ytStream.loudnessDb,
                        codec = ytStream.codec,
                        bitrateKbps = ytStream.bitrateKbps,
                    )
                    resolutionCache.put(key, resolved)
                    Log.d(TAG, "Audio resolved [$sourceMode]: source=YouTube itag=${ytStream.itag} codec=${ytStream.codec} bitrate=${ytStream.bitrateKbps}kbps loudnessDb=${ytStream.loudnessDb} title=$title")
                    return@withContext resolved
                }
                if (sourceMode == AudioSourceMode.YT_OPUS) {
                    return@withContext null
                }
            }

            // JioSaavn 320k AAC (primary when JIOSAAVN mode, fallback when AUTO YT misses/times out)
            val jio = withTimeoutOrNull(2500) { jioDeferred.await() }
            val jioLang = jio?.language?.lowercase().orEmpty()
            val jioLangAcceptable = jio != null && (
                jioLang.isBlank() ||
                jioLang == "english" ||
                jioLang in preferredLangs ||
                (explicitOtherLang != null && jioLang == explicitOtherLang)
            )
            if (jio != null && jio.streamUrl.isNotBlank() && jioLangAcceptable) {
                val resolved = ResolvedAudio(
                    streamUrl = jio.streamUrl,
                    sourceQuality = "JioSaavn 320kbps AAC",
                    hdThumbUrl = rawThumbUrl.takeIf { it.startsWith("http") }
                        ?: jio.thumbUrl.ifBlank { YtMusicClient.boostThumbResolution(rawThumbUrl, cleanYtId) },
                    userAgent = DEFAULT_WEB_UA,
                    codec = "aac",
                    bitrateKbps = 320,
                )
                resolutionCache.put(key, resolved)
                Log.d(TAG, "Audio resolved [$sourceMode]: source=JioSaavn codec=aac bitrate=320kbps loudnessDb=null title=${jio.title}")
                return@withContext resolved
            }

            // If JioSaavn finishes slightly later
            val jioLate = jioDeferred.await()
            val jioLateLang = jioLate?.language?.lowercase().orEmpty()
            val jioLateAcceptable = jioLate != null && (
                jioLateLang.isBlank() ||
                jioLateLang == "english" ||
                jioLateLang in preferredLangs ||
                (explicitOtherLang != null && jioLateLang == explicitOtherLang)
            )
            if (jioLate != null && jioLate.streamUrl.isNotBlank() && jioLateAcceptable) {
                val resolved = ResolvedAudio(
                    streamUrl = jioLate.streamUrl,
                    sourceQuality = "JioSaavn 320kbps AAC",
                    hdThumbUrl = rawThumbUrl.takeIf { it.startsWith("http") }
                        ?: jioLate.thumbUrl.ifBlank { YtMusicClient.boostThumbResolution(rawThumbUrl, cleanYtId) },
                    userAgent = DEFAULT_WEB_UA,
                )
                resolutionCache.put(key, resolved)
                Log.d(TAG, "Resolved via JioSaavn 320kbps (delayed): ${jioLate.title}")
                return@withContext resolved
            }
        }

        // Sequential fallback when resolving by title/artist text only (3-sec timeout for college Wi-Fi)
        withTimeoutOrNull(3000) {
            try {
                val jio = JioSaavnClient.resolve320kbps(title, artist, preferredLangs, expectedDurationSec = expectedDurationSec)
                val jioLang = jio?.language?.lowercase().orEmpty()
                val ok = jio != null && jio.streamUrl.isNotBlank() && (
                    jioLang.isBlank() ||
                    jioLang == "english" ||
                    jioLang in preferredLangs ||
                    (explicitOtherLang != null && jioLang == explicitOtherLang)
                )
                if (ok && jio != null) {
                    val resolved = ResolvedAudio(
                        streamUrl = jio.streamUrl,
                        sourceQuality = "JioSaavn 320kbps AAC",
                        hdThumbUrl = rawThumbUrl.takeIf { it.startsWith("http") }
                            ?: jio.thumbUrl.ifBlank { YtMusicClient.boostThumbResolution(rawThumbUrl, ytVideoId) },
                        userAgent = DEFAULT_WEB_UA,
                    )
                    resolutionCache.put(key, resolved)
                    return@withTimeoutOrNull resolved
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {}
            null
        }?.let { return@withContext it }

        withTimeoutOrNull(5000) {
            try {
                val cleanTitle = title.replace(Regex("""\(.*?\)|\[.*?\]"""), "").trim()
                val primaryLang = context?.let { Store.favoriteAudioLanguages(it).firstOrNull() }?.takeIf { it.isNotBlank() && it != "all" }
                val langQuery = if (primaryLang != null && !cleanTitle.contains(primaryLang, true) && !artist.contains(primaryLang, true)) {
                    "$cleanTitle $artist $primaryLang"
                } else {
                    "$cleanTitle $artist"
                }
                val ytResults = YtMusicClient.searchSongs(langQuery).ifEmpty {
                    if (langQuery != "$cleanTitle $artist") YtMusicClient.searchSongs("$cleanTitle $artist") else emptyList()
                }
                val vid = ytResults.firstOrNull()?.videoId ?: ""
                if (vid.isNotBlank()) {
                    val ytStream = YtMusicClient.resolveStreamUrlWithUa(vid)
                    if (ytStream != null && ytStream.url.isNotBlank()) {
                        val resolved = ResolvedAudio(
                            streamUrl = ytStream.url,
                            sourceQuality = "YouTube Music 160kbps Opus",
                            hdThumbUrl = YtMusicClient.boostThumbResolution(rawThumbUrl, vid),
                            userAgent = ytStream.userAgent,
                        )
                        resolutionCache.put(key, resolved)
                        return@withTimeoutOrNull resolved
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {}
            null
        }?.let { return@withContext it }

        // Automatic fallback to remotely configured alternative music engines (empty by default to avoid dead-host stalls)
        withTimeoutOrNull(8500) {
            AltMusicEngineClient.resolveAudioStream(title, artist, ytVideoId)?.also {
                resolutionCache.put(key, it)
            }
        }
    }

    /**
     * Resolves an alternate engine URL after a playback error, strictly avoiding the failed URL/host.
     */
    suspend fun resolveAlternateStream(
        title: String,
        artist: String,
        ytVideoId: String = "",
        rawThumbUrl: String = "",
        excludeUrl: String,
    ): ResolvedAudio? = withContext(Dispatchers.IO) {
        invalidate(title, artist, ytVideoId)
        val isLiveFlac = ytVideoId.startsWith("flac_") || excludeUrl.contains("flac", ignoreCase = true) || excludeUrl.contains("motherearth", ignoreCase = true)
        if (isLiveFlac) return@withContext null

        val failedWasSaavn = excludeUrl.contains("saavn", ignoreCase = true)
        val cleanYtId = if (ytVideoId.startsWith("saavn_")) "" else ytVideoId
        val cleanTitle = title.replace(Regex("""\(.*?\)|\[.*?\]"""), "").trim()

        if (failedWasSaavn) {
            // Try YouTube Music first since JioSaavn failed
            val yt = withTimeoutOrNull(5500) {
                val vid = cleanYtId.ifBlank {
                    YtMusicClient.searchSongs("$cleanTitle $artist").firstOrNull()?.videoId ?: ""
                }
                if (vid.isNotBlank()) {
                    val np = NewPipeAudioClient.resolveStream(vid, forceRefresh = true)
                    if (np != null && np.url.isNotBlank()) {
                        YtResolvedStream(
                            url = np.url,
                            userAgent = np.userAgent,
                            itag = np.itag,
                            codec = np.codec,
                            bitrateKbps = np.bitrateKbps,
                            loudnessDb = np.loudnessDb,
                        )
                    } else {
                        YtMusicClient.resolveStreamUrlWithUa(vid, forceRefresh = true)
                    }
                } else null
            }
            if (yt != null && yt.url.isNotBlank() && yt.url != excludeUrl) {
                val resolved = ResolvedAudio(
                    streamUrl = yt.url,
                    sourceQuality = "YouTube Music 160kbps Opus",
                    hdThumbUrl = YtMusicClient.boostThumbResolution(rawThumbUrl, cleanYtId),
                    userAgent = yt.userAgent,
                )
                resolutionCache.put(cacheKey(title, artist, ytVideoId), resolved)
                return@withContext resolved
            }
        } else {
            // Try JioSaavn first since YouTube failed
            val jio = withTimeoutOrNull(4500) {
                JioSaavnClient.resolve320kbps(title, artist)
            }
            if (jio != null && jio.streamUrl.isNotBlank() && jio.streamUrl != excludeUrl) {
                val resolved = ResolvedAudio(
                    streamUrl = jio.streamUrl,
                    sourceQuality = "JioSaavn 320kbps AAC",
                    hdThumbUrl = if (jio.thumbUrl.isNotBlank()) jio.thumbUrl else YtMusicClient.boostThumbResolution(rawThumbUrl, cleanYtId),
                    userAgent = DEFAULT_WEB_UA,
                )
                resolutionCache.put(cacheKey(title, artist, ytVideoId), resolved)
                return@withContext resolved
            }
            // Retry YouTube while blacklisting the exact InnerTube client (e.g. c=IOS) that returned HTTP 403 in LibVLC
            val failedClient = Regex("""[?&]c=([A-Z0-9_]+)""").find(excludeUrl)?.groupValues?.getOrNull(1)
            val excluded = if (!failedClient.isNullOrBlank()) setOf(failedClient) else emptySet()
            val ytFresh = withTimeoutOrNull(5500) {
                val vid = cleanYtId.ifBlank {
                    YtMusicClient.searchSongs("$cleanTitle $artist").firstOrNull()?.videoId ?: ""
                }
                if (vid.isNotBlank()) YtMusicClient.resolveStreamUrlWithUa(vid, forceRefresh = true, excludeClients = excluded) else null
            }
            if (ytFresh != null && ytFresh.url.isNotBlank() && ytFresh.url != excludeUrl) {
                val resolved = ResolvedAudio(
                    streamUrl = ytFresh.url,
                    sourceQuality = "YouTube Music 160kbps Opus",
                    hdThumbUrl = YtMusicClient.boostThumbResolution(rawThumbUrl, cleanYtId),
                    userAgent = ytFresh.userAgent,
                )
                resolutionCache.put(cacheKey(title, artist, ytVideoId), resolved)
                return@withContext resolved
            }
        }
        null
    }
}
