package app.mica

import android.util.Log
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.toRequestBody
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import org.schabi.newpipe.extractor.localization.ContentCountry
import org.schabi.newpipe.extractor.localization.Localization
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.AudioTrackType
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.StreamInfo
import java.util.concurrent.TimeUnit

data class NewPipeAudioResult(
    val url: String,
    val codec: String, // "opus" or "aac"
    val bitrateKbps: Int,
    val itag: Int,
    val userAgent: String,
    val loudnessDb: Float? = null,
    val resolvedAtMs: Long = System.currentTimeMillis(),
)

/**
 * On-device YouTube audio extractor powered by NewPipeExtractor.
 * Runs directly on the user's phone IP (zero datacenter/Piped bot-check issues),
 * rejects dubbed tracks via AudioTrackType.DUBBED, and prioritizes itag=251 Opus.
 */
object NewPipeAudioClient {
    private const val TAG = "NewPipeAudioClient"
    const val BROWSER_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
    private const val CACHE_TTL_MS = 15 * 60_000L // Safe expiry window for signed googlevideo URLs

    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private val cache = LruCache<String, NewPipeAudioResult>(100)

    @Volatile
    private var initialized = false

    private object OkHttpDownloader : Downloader() {
        override fun execute(request: Request): Response {
            val data = request.dataToSend()
            val method = request.httpMethod()
            val body = data?.toRequestBody()
                ?: if (method.equals("POST", ignoreCase = true)) ByteArray(0).toRequestBody() else null
            val builder = okhttp3.Request.Builder()
                .url(request.url())
                .method(method, body)
                .header("User-Agent", BROWSER_UA)
            for ((key, values) in request.headers()) {
                builder.removeHeader(key)
                values.forEach { v -> builder.addHeader(key, v) }
            }
            httpClient.newCall(builder.build()).execute().use { res ->
                if (res.code == 429) {
                    throw ReCaptchaException("Too many requests", request.url())
                }
                return Response(
                    res.code,
                    res.message,
                    res.headers.toMultimap(),
                    res.body?.string().orEmpty(),
                    res.request.url.toString(),
                )
            }
        }
    }

    private fun ensureInit() {
        if (initialized) return
        synchronized(this) {
            if (!initialized) {
                NewPipe.init(OkHttpDownloader, Localization("en", "IN"), ContentCountry("IN"))
                initialized = true
                Log.i(TAG, "NewPipeExtractor initialized (en/IN)")
            }
        }
    }

    fun invalidate(videoId: String) {
        if (videoId.isNotBlank()) cache.remove(videoId.trim())
    }

    fun clearCache() {
        cache.evictAll()
    }

    suspend fun resolveStream(videoId: String, forceRefresh: Boolean = false): NewPipeAudioResult? =
        withContext(Dispatchers.IO) {
            val cleanId = videoId.trim()
            if (cleanId.isBlank() || cleanId.startsWith("saavn_")) return@withContext null
            val now = System.currentTimeMillis()
            if (!forceRefresh) {
                cache.get(cleanId)?.let { cached ->
                    if (now - cached.resolvedAtMs < CACHE_TTL_MS) {
                        return@withContext cached
                    } else {
                        cache.remove(cleanId)
                    }
                }
            }
            val startedAtMs = System.currentTimeMillis()
            runCatching {
                ensureInit()
                val info = runInterruptible {
                    StreamInfo.getInfo(ServiceList.YouTube, "https://www.youtube.com/watch?v=$cleanId")
                }
                val candidates = info.audioStreams.filter { s ->
                    s.isUrl &&
                        s.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP &&
                        s.audioTrackType != AudioTrackType.DUBBED
                }
                val best = pickBestAudio(candidates) ?: return@runCatching null
                val codecName = if (best.codec.orEmpty().contains("opus", ignoreCase = true) || best.itag == 251) {
                    "opus"
                } else {
                    "aac"
                }
                val kbps = when {
                    best.bitrate > 0 -> best.bitrate / 1000
                    best.averageBitrate > 0 -> best.averageBitrate
                    codecName == "opus" -> 160
                    else -> 128
                }
                val result = NewPipeAudioResult(
                    url = best.content,
                    codec = codecName,
                    bitrateKbps = kbps,
                    itag = best.itag,
                    userAgent = BROWSER_UA,
                    loudnessDb = null,
                    resolvedAtMs = now,
                )
                cache.put(cleanId, result)
                Log.i(TAG, "Resolved on-device via NewPipe in ${System.currentTimeMillis() - startedAtMs}ms: vid=$cleanId itag=${result.itag} codec=$codecName kbps=$kbps")
                result
            }.onFailure { err ->
                Log.w(TAG, "NewPipe extract failed in ${System.currentTimeMillis() - startedAtMs}ms for vid=$cleanId: ${err.javaClass.simpleName}: ${err.message}")
            }.getOrNull()
        }

    private fun pickBestAudio(streams: List<AudioStream>): AudioStream? {
        if (streams.isEmpty()) return null
        // Explicit preference for itag=251 Opus (~160k); otherwise weight Opus 1.25x over AAC.
        streams.firstOrNull { it.itag == 251 }?.let { return it }
        return streams.maxByOrNull { s ->
            val kbps = if (s.bitrate > 0) s.bitrate / 1000.0 else s.averageBitrate.toDouble().coerceAtLeast(0.0)
            val isOpus = s.codec.orEmpty().contains("opus", ignoreCase = true)
            kbps * if (isOpus) 1.25 else 1.0
        }
    }
}
