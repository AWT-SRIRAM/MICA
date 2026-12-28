package app.mica.config

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class MicaConfig(
    val remoteNetworkCachingMs: Int = 1800,
    val localFileCachingMs: Int = 300,
    val useTextureViewDefault: Boolean = false,
    val enableYtMusicCoverFallback: Boolean = true,
    val extraCompilationPatterns: List<String> = emptyList(),
    val altInvidiousHosts: List<String> = emptyList(),
    val latestVersionCode: Int = 142,
    val minRequiredVersionCode: Int = 100,
)

/**
 * Lightweight, zero-dependency Remote Config loader backed by GitHub Pages
 * with ETag (If-None-Match) caching and safe offline defaults.
 */
object MicaRemoteConfig {
    private const val PREFS_NAME = "mica_remote_config"
    private const val KEY_JSON = "cached_json"
    private const val KEY_ETAG = "cached_etag"
    private const val CONFIG_URL = "https://awt-sriram.github.io/MICA/config.json"

    @Volatile
    var current: MicaConfig = MicaConfig()
        private set

    @Volatile
    private var lastRawPatterns: List<String> = emptyList()

    @Volatile
    private var compiledExtraRegexes: List<Regex> = emptyList()

    /** Pre-compiled extra compilation regexes from Remote Config (safe against invalid patterns). */
    fun extraCompilationRegexes(): List<Regex> {
        val raw = current.extraCompilationPatterns
        if (raw === lastRawPatterns || raw == lastRawPatterns) return compiledExtraRegexes
        val compiled = raw.mapNotNull { pattern ->
            runCatching { Regex(pattern, RegexOption.IGNORE_CASE) }.getOrNull()
        }
        lastRawPatterns = raw
        compiledExtraRegexes = compiled
        return compiled
    }

    /** Load cached config synchronously at startup so boot never blocks on network. */
    fun initFromCache(context: Context) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val cached = prefs.getString(KEY_JSON, null) ?: return
        runCatching { current = parseConfig(cached) }
    }

    /** Refresh asynchronously in background using ETag (304 Not Modified costs ~0 bytes). */
    suspend fun refreshAsync(context: Context) = withContext(Dispatchers.IO) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val savedEtag = prefs.getString(KEY_ETAG, null)

        runCatching {
            val conn = (URL(CONFIG_URL).openConnection() as HttpURLConnection).apply {
                connectTimeout = 4000
                readTimeout = 4000
                if (!savedEtag.isNullOrBlank()) setRequestProperty("If-None-Match", savedEtag)
            }

            try {
                if (conn.responseCode == HttpURLConnection.HTTP_OK) {
                    val body = conn.inputStream.bufferedReader().use { it.readText() }
                    val newEtag = conn.getHeaderField("ETag")
                    current = parseConfig(body)
                    prefs.edit()
                        .putString(KEY_JSON, body)
                        .putString(KEY_ETAG, newEtag)
                        .apply()
                }
            } finally {
                conn.disconnect()
            }
        }
    }

    private fun parseConfig(rawJson: String): MicaConfig {
        val json = JSONObject(rawJson)
        val patternsArray = json.optJSONArray("extraCompilationPatterns")
        val patterns = buildList {
            if (patternsArray != null) {
                for (i in 0 until patternsArray.length()) {
                    val item = patternsArray.optString(i).trim()
                    if (item.isNotBlank()) add(item)
                }
            }
        }

        val altHostsArray = json.optJSONArray("altInvidiousHosts")
        val altHosts = buildList {
            if (altHostsArray != null) {
                for (i in 0 until altHostsArray.length()) {
                    val item = altHostsArray.optString(i).trim().trimEnd('/')
                    if (item.startsWith("https://")) add(item)
                }
            }
        }

        return MicaConfig(
            remoteNetworkCachingMs = json.optInt("remoteNetworkCachingMs", 1800).coerceIn(300, 10_000),
            localFileCachingMs = json.optInt("localFileCachingMs", 300).coerceIn(100, 5_000),
            useTextureViewDefault = json.optBoolean("useTextureViewDefault", false),
            enableYtMusicCoverFallback = json.optBoolean("enableYtMusicCoverFallback", true),
            extraCompilationPatterns = patterns,
            altInvidiousHosts = altHosts,
            latestVersionCode = json.optInt("latestVersionCode", 142),
            minRequiredVersionCode = json.optInt("minRequiredVersionCode", 100),
        )
    }
}
