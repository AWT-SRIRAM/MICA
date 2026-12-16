package app.mica

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

data class CloudSyncResult(
    val ok: Boolean,
    val username: String,
    val likedCount: Int = 0,
    val playlistCount: Int = 0,
    val message: String = "",
)

object CloudLibrarySync {
    private const val BASE_URL = "https://mica-paste.tgbsri2006.workers.dev"
    private const val PREF_SYNC_USER = "cloud_sync_username_v1"

    fun normalizeUsername(raw: String): String? {
        val clean = raw.trim().trimStart('@').lowercase()
        return if (Regex("^[a-z0-9._-]{3,32}$").matches(clean)) clean else null
    }

    fun getUsername(context: Context): String =
        Store.prefs(context).getString(PREF_SYNC_USER, "").orEmpty()

    fun setUsername(context: Context, username: String?) {
        Store.prefs(context).edit().apply {
            if (username.isNullOrBlank()) remove(PREF_SYNC_USER)
            else putString(PREF_SYNC_USER, username)
        }.apply()
    }

    private fun isSyncableUri(uri: String): Boolean {
        val u = uri.trim().lowercase()
        if (u.isBlank()) return false
        if (u.startsWith("content://") || u.startsWith("file://") || u.startsWith("/storage/") || u.startsWith("/data/")) {
            return false
        }
        return true
    }

    private fun trackKey(uri: String, title: String): String {
        val cleanUri = uri.trim()
        if (cleanUri.startsWith("yt_") || !cleanUri.contains("/")) {
            return "yt:${cleanUri.lowercase()}"
        }
        return "meta:${title.trim().lowercase()}::"
    }

    private fun slug(name: String): String =
        name.trim().lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-').ifBlank { "playlist" }

    suspend fun syncNow(context: Context, rawUsername: String? = null): CloudSyncResult = withContext(Dispatchers.IO) {
        val targetUser = normalizeUsername(rawUsername ?: getUsername(context))
            ?: return@withContext CloudSyncResult(false, "", message = "Username must be 3-32 chars (a-z, 0-9, ., _, -)")
        if (rawUsername != null) setUsername(context, targetUser)

        runCatching {
            val dao = Store.db(context).dao()
            val now = System.currentTimeMillis()
            val likedJson = JSONObject()
            val playlistsJson = JSONObject()
            val historyJson = JSONObject()

            val allPlaylists = dao.playlists()
            for (plName in allPlaylists) {
                val entries = dao.entries(plName).filter { isSyncableUri(it.uri) }
                if (plName.equals("Favorites", ignoreCase = true) || plName.equals("Liked Songs", ignoreCase = true)) {
                    for (e in entries) {
                        val key = trackKey(e.uri, e.title)
                        val tObj = JSONObject().apply {
                            put("id", e.uri)
                            put("provider", "youtube")
                            put("title", e.title)
                            put("artist", "MICA")
                            put("durationSec", 0)
                            put("streamUrl", e.uri)
                        }
                        likedJson.put(key, JSONObject().apply {
                            put("track", tObj)
                            put("active", true)
                            put("updatedAt", if (e.added > 0) e.added else now)
                        })
                    }
                } else {
                    val arr = JSONArray()
                    for (e in entries) {
                        arr.put(JSONObject().apply {
                            put("id", e.uri)
                            put("provider", "youtube")
                            put("title", e.title)
                            put("artist", "MICA")
                            put("durationSec", 0)
                            put("streamUrl", e.uri)
                        })
                    }
                    playlistsJson.put(slug(plName), JSONObject().apply {
                        put("name", plName)
                        put("tracks", arr)
                        put("updatedAt", now)
                    })
                }
            }

            for (h in dao.history().take(100)) {
                if (!isSyncableUri(h.uri)) continue
                val key = trackKey(h.uri, h.title)
                historyJson.put(key, JSONObject().apply {
                    put("track", JSONObject().apply {
                        put("id", h.uri)
                        put("provider", "youtube")
                        put("title", h.title)
                        put("artist", "MICA")
                        put("durationSec", 0)
                        put("streamUrl", h.uri)
                    })
                    put("playedAt", if (h.updated > 0) h.updated else now)
                })
            }

            val payload = JSONObject().apply {
                put("liked", likedJson)
                put("playlists", playlistsJson)
                put("history", historyJson)
            }

            val encodedUser = URLEncoder.encode(targetUser, "UTF-8")
            val conn = (URL("$BASE_URL/sync/$encodedUser/merge").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = 8000
                readTimeout = 8000
                setRequestProperty("Content-Type", "application/json")
            }
            conn.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val body = (if (code in 200..299) conn.inputStream else conn.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
            conn.disconnect()
            if (code !in 200..299) {
                return@withContext CloudSyncResult(false, targetUser, message = "Sync failed ($code)")
            }

            val merged = JSONObject(body)
            val mLiked = merged.optJSONObject("liked")
            var likedCount = 0
            if (mLiked != null) {
                val keys = mLiked.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val item = mLiked.optJSONObject(k) ?: continue
                    if (!item.optBoolean("active", true)) continue
                    val tr = item.optJSONObject("track") ?: continue
                    val uri = tr.optString("streamUrl").ifBlank { tr.optString("id") }
                    val title = tr.optString("title")
                    if (uri.isNotBlank() && title.isNotBlank() && isSyncableUri(uri)) {
                        dao.add(PlaylistEntry().apply {
                            this.playlist = "Favorites"
                            this.uri = uri
                            this.title = title
                            this.added = item.optLong("updatedAt", now)
                        })
                        likedCount++
                    }
                }
            }

            val mPls = merged.optJSONObject("playlists")
            var plCount = 0
            if (mPls != null) {
                val keys = mPls.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val pl = mPls.optJSONObject(k) ?: continue
                    val plName = pl.optString("name").trim()
                    if (plName.isBlank() || pl.optLong("deletedAt", 0L) > 0L) continue
                    val tracks = pl.optJSONArray("tracks") ?: continue
                    plCount++
                    for (i in 0 until tracks.length()) {
                        val tr = tracks.optJSONObject(i) ?: continue
                        val uri = tr.optString("streamUrl").ifBlank { tr.optString("id") }
                        val title = tr.optString("title")
                        if (uri.isNotBlank() && title.isNotBlank() && isSyncableUri(uri)) {
                            dao.add(PlaylistEntry().apply {
                                this.playlist = plName
                                this.uri = uri
                                this.title = title
                                this.added = now + i
                            })
                        }
                    }
                }
            }

            CloudSyncResult(
                ok = true,
                username = targetUser,
                likedCount = likedCount,
                playlistCount = plCount,
                message = "Synced @$targetUser · $likedCount Liked · $plCount Playlists",
            )
        }.getOrElse { err ->
            CloudSyncResult(false, targetUser, message = "Sync error: ${err.message ?: "offline"}")
        }
    }
}
