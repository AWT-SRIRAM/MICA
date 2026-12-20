package app.mica

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class UpdateInfo(
    val isAvailable: Boolean,
    val latestVersion: String,
    val releaseTitle: String,
    val changelog: String,
    val downloadUrl: String,
    val releasePageUrl: String,
    val checkSucceeded: Boolean = true,
    val errorMessage: String = "",
)

object UpdateChecker {

    private const val GITHUB_RELEASES_URL = "https://api.github.com/repos/AWT-SRIRAM/MICA/releases/latest"
    private const val GITHUB_ALL_RELEASES_URL = "https://api.github.com/repos/AWT-SRIRAM/MICA/releases?per_page=1"

    fun isNewerVersion(remoteTag: String, currentVer: String): Boolean {
        val cleanRemote = remoteTag.trim().removePrefix("v").removePrefix("V")
        val cleanCurrent = currentVer.trim().removePrefix("v").removePrefix("V")
        if (cleanRemote.isBlank() || cleanCurrent.isBlank()) return false
        if (cleanRemote == cleanCurrent) return false

        val remoteParts = cleanRemote.split('.').mapNotNull { it.toIntOrNull() }
        val currentParts = cleanCurrent.split('.').mapNotNull { it.toIntOrNull() }

        val maxLen = maxOf(remoteParts.size, currentParts.size)
        for (i in 0 until maxLen) {
            val r = remoteParts.getOrElse(i) { 0 }
            val c = currentParts.getOrElse(i) { 0 }
            if (r > c) return true
            if (r < c) return false
        }
        return false
    }

    private fun extractLatestSection(rawBody: String, currentVer: String): String {
        val versionHeaderRegex = Regex("""^(?:#{1,6}\s*)?(v?\d+\.\d+\.\d+.*)$""", RegexOption.IGNORE_CASE)
        val lines = rawBody.lines()
            .filterNot { it.contains("Full Changelog", ignoreCase = true) || it.trimStart().startsWith("https://github.com/") }
            .map { line ->
                val t = line.trim().replace("**", "").replace("`", "")
                if (t.startsWith("#")) t.trimStart('#', ' ') else t
            }
        val hasHeaders = lines.any { versionHeaderRegex.matches(it.trim()) }
        val bulletLines = mutableListOf<String>()
        val newerVersions = mutableListOf<String>()

        if (!hasHeaders) {
            bulletLines += lines.filter { it.isNotBlank() }
        } else {
            var includeCurrentSection = false
            for (line in lines) {
                val trimmed = line.trim()
                val match = versionHeaderRegex.matchEntire(trimmed)
                if (match != null) {
                    val verToken = match.groupValues[1].trim().split(' ').firstOrNull().orEmpty()
                    includeCurrentSection = isNewerVersion(verToken, currentVer)
                    if (includeCurrentSection && verToken.isNotBlank()) newerVersions.add(verToken)
                } else if (includeCurrentSection && trimmed.isNotBlank()) {
                    bulletLines.add(trimmed)
                }
            }
        }

        // Summarize all missed versions into a clean 5-7 line update preview.
        val deduped = linkedSetOf<String>()
        for (raw in bulletLines) {
            val cleaned = raw.trimStart('-', '*', '•', ' ').trim()
            if (cleaned.isBlank()) continue
            val compact = if (cleaned.length > 96) cleaned.take(93).trimEnd() + "…" else cleaned
            deduped.add("• $compact")
            if (deduped.size >= 6) break
        }
        if (deduped.isEmpty()) return ""
        return if (newerVersions.size > 1) {
            val fromLabel = currentVer.trim().trimStart('v', 'V').ifBlank { "previous" }
            "Highlights since v$fromLabel:\n" + deduped.joinToString("\n")
        } else {
            deduped.joinToString("\n")
        }
    }

    private fun fetchReleaseJson(urlStr: String): Pair<Int, JSONObject?> {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            connectTimeout = 7000
            readTimeout = 7000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "MICA-Android")
            setRequestProperty("Accept", "application/vnd.github.v3+json")
        }
        val code = conn.responseCode
        if (code != 200) {
            conn.disconnect()
            return code to null
        }
        val body = conn.inputStream.bufferedReader().use { it.readText() }
        conn.disconnect()
        val trimmed = body.trim()
        val obj = when {
            trimmed.startsWith("{") -> JSONObject(trimmed)
            trimmed.startsWith("[") -> org.json.JSONArray(trimmed).optJSONObject(0)
            else -> null
        }
        return code to obj
    }

    private fun checkViaWebRedirect(currentVer: String): UpdateInfo? {
        return runCatching {
            val conn = (URL("https://github.com/AWT-SRIRAM/MICA/releases/latest").openConnection() as HttpURLConnection).apply {
                connectTimeout = 6000
                readTimeout = 6000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "MICA-Android")
            }
            val code = conn.responseCode
            val finalUrl = conn.url?.toString().orEmpty()
            conn.disconnect()
            if (code in 200..399 && finalUrl.contains("/releases/tag/")) {
                val tagName = finalUrl.substringAfter("/releases/tag/").substringBefore("?").substringBefore("#").trim()
                val cleanVer = tagName.removePrefix("v").removePrefix("V")
                if (cleanVer.isNotBlank()) {
                    val hasUpdate = isNewerVersion(tagName, currentVer)
                    return@runCatching UpdateInfo(
                        isAvailable = hasUpdate,
                        latestVersion = cleanVer,
                        releaseTitle = "MICA v$cleanVer",
                        changelog = "",
                        downloadUrl = "https://github.com/AWT-SRIRAM/MICA/releases/download/$tagName/MICA-$tagName-arm64.apk",
                        releasePageUrl = finalUrl,
                        checkSucceeded = true,
                    )
                }
            }
            null
        }.getOrNull()
    }

    suspend fun check(currentVer: String = BuildConfig.VERSION_NAME): UpdateInfo? = withContext(Dispatchers.IO) {
        runCatching {
            var (code, json) = fetchReleaseJson(GITHUB_RELEASES_URL)
            if (json == null && code == 404) {
                val fallback = fetchReleaseJson(GITHUB_ALL_RELEASES_URL)
                code = fallback.first
                json = fallback.second
            }
            if (json == null) {
                checkViaWebRedirect(currentVer)?.let { return@withContext it }
                return@withContext UpdateInfo(
                    isAvailable = false,
                    latestVersion = "",
                    releaseTitle = "",
                    changelog = "",
                    downloadUrl = "",
                    releasePageUrl = "https://github.com/AWT-SRIRAM/MICA/releases",
                    checkSucceeded = false,
                    errorMessage = if (code == 404) "No releases published on GitHub yet." else "Unable to check GitHub right now (HTTP $code).",
                )
            }

            val tagName = json.optString("tag_name", "").trim()
            val releaseTitle = json.optString("name", tagName).trim()
            val changelog = extractLatestSection(json.optString("body", ""), currentVer)
            val htmlUrl = json.optString("html_url", "https://github.com/AWT-SRIRAM/MICA/releases").trim()

            var apkDownloadUrl = ""
            val assets = json.optJSONArray("assets")
            if (assets != null) {
                for (i in 0 until assets.length()) {
                    val asset = assets.optJSONObject(i) ?: continue
                    val name = asset.optString("name", "").lowercase()
                    if (name.endsWith(".apk")) {
                        apkDownloadUrl = asset.optString("browser_download_url", "")
                        if (name.contains("arm64")) break
                    }
                }
            }
            if (apkDownloadUrl.isBlank()) apkDownloadUrl = htmlUrl

            val hasUpdate = isNewerVersion(tagName, currentVer)
            UpdateInfo(
                isAvailable = hasUpdate,
                latestVersion = tagName.removePrefix("v").removePrefix("V"),
                releaseTitle = releaseTitle,
                changelog = changelog,
                downloadUrl = apkDownloadUrl,
                releasePageUrl = htmlUrl,
                checkSucceeded = true,
            )
        }.getOrElse {
            checkViaWebRedirect(currentVer)?.let { return@withContext it }
            UpdateInfo(
                isAvailable = false,
                latestVersion = "",
                releaseTitle = "",
                changelog = "",
                downloadUrl = "",
                releasePageUrl = "https://github.com/AWT-SRIRAM/MICA/releases",
                checkSucceeded = false,
                errorMessage = "Unable to reach GitHub right now. Please check your internet connection.",
            )
        }
    }
}
