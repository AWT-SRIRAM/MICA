package app.mica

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
 * Shared SRM Subtitle Engine API client for Mica Android.
 * Sends extracted audio (or stream URL + headers) to the shared Hugging Face Space
 * so Deepgram/Gemini API keys never need to live inside the APK.
 */
object CloudSubtitleClient {
    const val DEFAULT_BASE_URL = "https://sriiiii7777-srm-online-bot.hf.space"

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

    fun checkCache(
        audioSha256: String,
        outputFormat: String = "vtt",
        baseUrl: String = DEFAULT_BASE_URL,
        apiToken: String = "",
    ): String? {
        val cleanBase = baseUrl.trimEnd('/')
        val conn = URL("$cleanBase/api/v1/cache/$audioSha256?output_format=$outputFormat").openConnection() as HttpURLConnection
        conn.requestMethod = "GET"
        conn.connectTimeout = 15000
        conn.readTimeout = 20000
        if (apiToken.isNotBlank()) conn.setRequestProperty("X-Mica-Key", apiToken.trim())
        return try {
            if (conn.responseCode != 200) return null
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            val json = JSONObject(body)
            if (json.optBoolean("hit", false)) json.optString("subtitle").ifBlank { null } else null
        } catch (_: Exception) {
            null
        } finally {
            conn.disconnect()
        }
    }

    fun submitAudioJob(
        audioFile: File,
        filename: String,
        shotCuts: List<Double> = emptyList(),
        outputFormat: String = "vtt",
        baseUrl: String = DEFAULT_BASE_URL,
        apiToken: String = "",
    ): String {
        val cleanBase = baseUrl.trimEnd('/')
        val boundary = "----MicaBoundary${System.currentTimeMillis()}"
        val conn = URL("$cleanBase/api/v1/jobs/audio").openConnection() as HttpURLConnection
        conn.requestMethod = "POST"
        conn.doOutput = true
        conn.doInput = true
        conn.connectTimeout = 30000
        conn.readTimeout = 120000
        conn.setChunkedStreamingMode(64 * 1024)
        conn.setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
        if (apiToken.isNotBlank()) conn.setRequestProperty("X-Mica-Key", apiToken.trim())

        fun DataOutputStream.writeField(name: String, value: String) {
            writeBytes("--$boundary\r\n")
            writeBytes("Content-Disposition: form-data; name=\"$name\"\r\n\r\n")
            write(value.toByteArray(Charsets.UTF_8))
            writeBytes("\r\n")
        }

        DataOutputStream(BufferedOutputStream(conn.outputStream, 64 * 1024)).use { out ->
            out.writeField("filename", filename)
            out.writeField("shot_cuts_json", JSONArray(shotCuts).toString())
            out.writeField("genre", "anime")
            out.writeField("output_format", outputFormat)
            out.writeBytes("--$boundary\r\n")
            out.writeBytes("Content-Disposition: form-data; name=\"audio\"; filename=\"${audioFile.name}\"\r\n")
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
        if (code !in 200..299) {
            throw RuntimeException("Cloud subtitle upload failed (HTTP $code): ${body.take(180)}")
        }
        return JSONObject(body).getString("job_id")
    }

    fun submitUrlJob(
        streamUrl: String,
        filename: String,
        headers: Map<String, String> = emptyMap(),
        outputFormat: String = "vtt",
        baseUrl: String = DEFAULT_BASE_URL,
        apiToken: String = "",
    ): String {
        val cleanBase = baseUrl.trimEnd('/')
        val conn = URL("$cleanBase/api/v1/jobs/url").openConnection() as HttpURLConnection
        conn.requestMethod = "POST"
        conn.doOutput = true
        conn.doInput = true
        conn.connectTimeout = 20000
        conn.readTimeout = 30000
        conn.setRequestProperty("Content-Type", "application/json")
        if (apiToken.isNotBlank()) conn.setRequestProperty("X-Mica-Key", apiToken.trim())

        val payload = JSONObject().apply {
            put("stream_url", streamUrl)
            put("filename", filename)
            put("headers", JSONObject(headers))
            put("genre", "anime")
            put("output_format", outputFormat)
        }
        conn.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }

        val code = conn.responseCode
        val body = (if (code in 200..299) conn.inputStream else conn.errorStream)
            ?.bufferedReader()?.use { it.readText() }.orEmpty()
        conn.disconnect()
        if (code !in 200..299) {
            throw RuntimeException("Cloud stream subtitle request failed (HTTP $code): ${body.take(180)}")
        }
        return JSONObject(body).getString("job_id")
    }

    fun pollJob(
        jobId: String,
        baseUrl: String = DEFAULT_BASE_URL,
        apiToken: String = "",
        pollIntervalMs: Long = 2000L,
        timeoutMs: Long = 240_000L,
        onStatus: ((String) -> Unit)? = null,
    ): String {
        val cleanBase = baseUrl.trimEnd('/')
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            val conn = URL("$cleanBase/api/v1/jobs/$jobId").openConnection() as HttpURLConnection
            conn.requestMethod = "GET"
            conn.connectTimeout = 15000
            conn.readTimeout = 20000
            if (apiToken.isNotBlank()) conn.setRequestProperty("X-Mica-Key", apiToken.trim())
            val code = conn.responseCode
            val body = (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader()?.use { it.readText() }.orEmpty()
            conn.disconnect()
            if (code !in 200..299) {
                throw RuntimeException("Cloud subtitle poll failed (HTTP $code): ${body.take(180)}")
            }
            val json = JSONObject(body)
            val status = json.optString("status", "queued")
            onStatus?.invoke(status)
            if (status == "done") {
                return json.getString("subtitle")
            }
            if (status == "failed") {
                throw RuntimeException(json.optString("error", "Cloud subtitle job failed"))
            }
            Thread.sleep(pollIntervalMs)
        }
        throw RuntimeException("Cloud subtitle job timed out")
    }
}
