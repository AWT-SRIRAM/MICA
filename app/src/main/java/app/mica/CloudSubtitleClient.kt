package app.mica

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedOutputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * Shared SRM Subtitle Engine Gradio API client for Mica Android.
 * Uploads client-extracted audio only (never sends stream URLs to Hugging Face)
 * using `/gradio_api/upload` and `/gradio_api/call/mica_transcribe`.
 */
object CloudSubtitleClient {
    const val DEFAULT_BASE_URL = "https://sriiiii7777-srm-online-bot.hf.space"
    private const val PREF_BASE_URL = "mica_cloud_url"
    private const val PREF_HF_TOKEN = "mica_hf_token"
    private const val PREF_API_TOKEN = "mica_api_token"
    private const val SSE_TIMEOUT_MS = 120_000

    fun activeBaseUrl(context: Context): String =
        Store.prefs(context).getString(PREF_BASE_URL, null)
            ?.trim()
            ?.takeIf { it.isNotBlank() }
            ?: DEFAULT_BASE_URL

    fun activeHfToken(context: Context): String =
        Store.prefs(context).getString(PREF_HF_TOKEN, null)
            ?.trim()
            ?.takeIf { it.isNotBlank() }
            ?: BuildConfig.DEFAULT_HF_TOKEN.trim()

    fun activeApiToken(context: Context): String =
        Store.prefs(context).getString(PREF_API_TOKEN, null)
            ?.trim()
            ?.takeIf { it.isNotBlank() }
            ?: BuildConfig.DEFAULT_MICA_API_TOKEN.trim()

    fun saveConfig(context: Context, baseUrl: String, hfToken: String, apiToken: String) {
        Store.prefs(context).edit()
            .putString(PREF_BASE_URL, baseUrl.trim().ifBlank { DEFAULT_BASE_URL })
            .putString(PREF_HF_TOKEN, hfToken.trim())
            .putString(PREF_API_TOKEN, apiToken.trim())
            .apply()
    }

    fun sha256OfFile(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { fis ->
            val buf = ByteArray(1024 * 64)
            var n: Int
            while (fis.read(buf).also { n = it } > 0) {
                digest.update(buf, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun applyAuthHeaders(conn: HttpURLConnection, hfToken: String, apiToken: String) {
        if (hfToken.isNotBlank()) {
            conn.setRequestProperty("Authorization", "Bearer ${hfToken.trim()}")
        }
        if (apiToken.isNotBlank()) {
            conn.setRequestProperty("X-Mica-Key", apiToken.trim())
        }
    }

    private fun callGradioSse(
        baseUrl: String,
        apiName: String,
        data: JSONArray,
        hfToken: String,
        apiToken: String,
        retries: Int = 1,
    ): String {
        val cleanBase = baseUrl.trimEnd('/')
        val startConn = URL("$cleanBase/gradio_api/call/$apiName").openConnection() as HttpURLConnection
        startConn.requestMethod = "POST"
        startConn.doOutput = true
        startConn.doInput = true
        startConn.connectTimeout = 30_000
        startConn.readTimeout = SSE_TIMEOUT_MS
        startConn.setRequestProperty("Content-Type", "application/json")
        applyAuthHeaders(startConn, hfToken, apiToken)

        val payload = JSONObject().put("data", data).toString()
        startConn.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }

        val startCode = startConn.responseCode
        val startBody = (if (startCode in 200..299) startConn.inputStream else startConn.errorStream)
            ?.bufferedReader()?.use { it.readText() }.orEmpty()
        startConn.disconnect()

        if ((startCode == 503 || startCode == 504) && retries > 0) {
            Thread.sleep(6000L)
            return callGradioSse(baseUrl, apiName, data, hfToken, apiToken, retries - 1)
        }
        if (startCode !in 200..299) {
            throw RuntimeException("Gradio $apiName failed (HTTP $startCode): ${startBody.take(180)}")
        }
        val eventId = JSONObject(startBody).getString("event_id")

        val sseConn = URL("$cleanBase/gradio_api/call/$apiName/$eventId").openConnection() as HttpURLConnection
        sseConn.requestMethod = "GET"
        sseConn.connectTimeout = 30_000
        sseConn.readTimeout = SSE_TIMEOUT_MS
        applyAuthHeaders(sseConn, hfToken, apiToken)

        val sseCode = sseConn.responseCode
        if ((sseCode == 503 || sseCode == 504) && retries > 0) {
            sseConn.disconnect()
            Thread.sleep(6000L)
            return callGradioSse(baseUrl, apiName, data, hfToken, apiToken, retries - 1)
        }
        if (sseCode !in 200..299) {
            val errBody = sseConn.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
            sseConn.disconnect()
            throw RuntimeException("Gradio $apiName SSE failed (HTTP $sseCode): ${errBody.take(180)}")
        }

        val sseText = sseConn.inputStream.bufferedReader().use { it.readText() }
        sseConn.disconnect()

        var lastEvent = ""
        for (line in sseText.lineSequence()) {
            when {
                line.startsWith("event:") -> lastEvent = line.removePrefix("event:").trim()
                line.startsWith("data:") -> {
                    val eventData = line.removePrefix("data:").trim()
                    if (lastEvent == "error") {
                        throw RuntimeException(eventData.ifBlank { "Gradio $apiName error" })
                    }
                    if (lastEvent == "complete") {
                        val arr = JSONArray(eventData)
                        return arr.optString(0, "")
                    }
                }
            }
        }
        throw RuntimeException("Gradio $apiName SSE ended without complete event")
    }

    fun checkCache(
        audioSha256: String,
        outputFormat: String = "vtt",
        baseUrl: String = DEFAULT_BASE_URL,
        hfToken: String = "",
        apiToken: String = "",
    ): String? {
        return try {
            val raw = callGradioSse(
                baseUrl = baseUrl,
                apiName = "mica_cache_check",
                data = JSONArray().put(audioSha256).put(outputFormat),
                hfToken = hfToken,
                apiToken = apiToken,
            )
            val json = JSONObject(raw)
            if (json.optBoolean("hit", false)) json.optString("subtitle").ifBlank { null } else null
        } catch (e: Exception) {
            val msg = e.message.orEmpty()
            if (msg.contains("Unauthorized", ignoreCase = true) ||
                msg.contains("HTTP 401") ||
                msg.contains("HTTP 403")
            ) {
                throw e
            }
            null
        }
    }

    private fun uploadAudioFile(
        audioFile: File,
        baseUrl: String,
        hfToken: String,
        apiToken: String,
        retries: Int = 1,
    ): String {
        val cleanBase = baseUrl.trimEnd('/')
        val boundary = "----MicaBoundary${System.currentTimeMillis()}"
        val conn = URL("$cleanBase/gradio_api/upload").openConnection() as HttpURLConnection
        conn.requestMethod = "POST"
        conn.doOutput = true
        conn.doInput = true
        conn.connectTimeout = 30_000
        conn.readTimeout = SSE_TIMEOUT_MS
        conn.setChunkedStreamingMode(64 * 1024)
        conn.setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
        applyAuthHeaders(conn, hfToken, apiToken)

        DataOutputStream(BufferedOutputStream(conn.outputStream, 64 * 1024)).use { out ->
            out.writeBytes("--$boundary\r\n")
            out.writeBytes("Content-Disposition: form-data; name=\"files\"; filename=\"${audioFile.name}\"\r\n")
            out.writeBytes("Content-Type: application/octet-stream\r\n\r\n")
            FileInputStream(audioFile).use { fis ->
                val buf = ByteArray(64 * 1024)
                var n: Int
                while (fis.read(buf).also { n = it } > 0) out.write(buf, 0, n)
            }
            out.writeBytes("\r\n--$boundary--\r\n")
            out.flush()
        }

        val code = conn.responseCode
        val body = (if (code in 200..299) conn.inputStream else conn.errorStream)
            ?.bufferedReader()?.use { it.readText() }.orEmpty()
        conn.disconnect()
        if ((code == 503 || code == 504) && retries > 0) {
            Thread.sleep(6000L)
            return uploadAudioFile(audioFile, baseUrl, hfToken, apiToken, retries - 1)
        }
        if (code !in 200..299) {
            throw RuntimeException("Gradio audio upload failed (HTTP $code): ${body.take(180)}")
        }
        return JSONArray(body).getString(0)
    }

    fun transcribeAudioFile(
        audioFile: File,
        filename: String,
        shotCuts: List<Double> = emptyList(),
        genre: String = "anime",
        outputFormat: String = "vtt",
        baseUrl: String = DEFAULT_BASE_URL,
        hfToken: String = "",
        apiToken: String = "",
        onStatus: ((String) -> Unit)? = null,
    ): String {
        onStatus?.invoke("checking-cache")
        val sha256 = sha256OfFile(audioFile)
        val cached = checkCache(sha256, outputFormat, baseUrl, hfToken, apiToken)
        if (cached != null) {
            onStatus?.invoke("done")
            return cached
        }

        onStatus?.invoke("uploading")
        val serverPath = uploadAudioFile(audioFile, baseUrl, hfToken, apiToken)
        val fileData = JSONObject().apply {
            put("path", serverPath)
            put("orig_name", audioFile.name)
            put("meta", JSONObject().put("_type", "gradio.FileData"))
        }

        onStatus?.invoke("processing")
        val subtitle = callGradioSse(
            baseUrl = baseUrl,
            apiName = "mica_transcribe",
            data = JSONArray()
                .put(fileData)
                .put(filename)
                .put(JSONArray(shotCuts).toString())
                .put(genre)
                .put(outputFormat),
            hfToken = hfToken,
            apiToken = apiToken,
        )
        if (subtitle.isBlank()) {
            throw RuntimeException("SRM Cloud returned an empty subtitle payload.")
        }
        onStatus?.invoke("done")
        return subtitle
    }
}
