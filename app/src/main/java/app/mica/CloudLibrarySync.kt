package app.mica

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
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
    private const val BASE_URL = "https://mica-gateway.tgbsri2006.workers.dev"
    private const val PREF_SYNC_USER = "cloud_sync_username_v1"
    private const val PREF_LAST_LIKED = "cloud_sync_last_liked_v1"
    private const val PREF_DELETED_PLAYLISTS = "cloud_sync_deleted_playlists_v1"
    val syncRevision = MutableStateFlow(0)
    @Volatile private var lastEtag: String? = null

    fun recordPlaylistDeleted(context: Context, name: String, deletedAt: Long = System.currentTimeMillis()) {
        val clean = name.trim()
        if (clean.isBlank()) return
        val prefs = Store.prefs(context)
        val map = runCatching {
            JSONObject(prefs.getString(PREF_DELETED_PLAYLISTS, "{}") ?: "{}")
        }.getOrDefault(JSONObject())
        map.put(slug(clean), JSONObject().apply {
            put("name", clean)
            put("deletedAt", deletedAt)
        })
        prefs.edit().putString(PREF_DELETED_PLAYLISTS, map.toString()).apply()
    }

    fun notifyLibraryChanged() {
        syncRevision.value = syncRevision.value + 1
    }

    suspend fun pullIfChanged(context: Context): CloudSyncResult? = withContext(Dispatchers.IO) {
        val targetUser = normalizeUsername(getUsername(context)) ?: return@withContext null
        runCatching {
            val encodedUser = URLEncoder.encode(targetUser, "UTF-8")
            val conn = (URL("$BASE_URL/sync/$encodedUser").openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 5000
                readTimeout = 5000
                lastEtag?.let { setRequestProperty("If-None-Match", it) }
            }
            val code = conn.responseCode
            if (code == 304) {
                conn.disconnect()
                return@withContext null
            }
            val newEtag = conn.getHeaderField("ETag")
            val body = (if (code in 200..299) conn.inputStream else null)?.bufferedReader()?.use { it.readText() }.orEmpty()
            conn.disconnect()
            if (code !in 200..299 || body.isBlank()) return@withContext null
            lastEtag = newEtag
            applyMergedSnapshot(context, targetUser, JSONObject(body))
        }.getOrNull()
    }

    fun normalizeUsername(raw: String): String? {
        val clean = raw.trim().trimStart('@')
        return if (Regex("^[a-zA-Z0-9._-]{3,32}$").matches(clean)) clean else null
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
        return u.startsWith("http://") ||
            u.startsWith("https://") ||
            u.startsWith("/api/") ||
            u.startsWith("yt_") ||
            u.startsWith("yt:") ||
            u.startsWith("ytmusic:") ||
            u.startsWith("saavn_") ||
            u.startsWith("jiosaavn:") ||
            u.startsWith("resolve://")
    }

    private fun stripBaseTitle(title: String): String {
        val raw = title.trim().lowercase().replace(Regex("\\s+"), " ")
        if (raw.isBlank()) return ""
        val bullet = raw.split(Regex("[•·|]")).firstOrNull()?.trim().orEmpty()
        val stripped = bullet
            .replace(Regex("\\s*\\([^)]*from\\s+[^)]*\\)", RegexOption.IGNORE_CASE), "")
            .replace(Regex("\\s*\\[[^\\]]*\\]"), "")
            .replace(Regex("\\s+-\\s+(?:from|ost|tamil|single|theme|version).*$", RegexOption.IGNORE_CASE), "")
            .trim()
        return if (stripped.length >= 3) stripped else raw
    }

    private fun resolvePlayableUri(tr: JSONObject): String {
        val rawStream = tr.optString("streamUrl").trim()
        val rawId = tr.optString("id").trim()
        val provider = tr.optString("provider").trim().lowercase()
        val candidate = rawStream.ifBlank { rawId }
        if (candidate.startsWith("/api/")) return "$BASE_URL$candidate"
        if (
            candidate.startsWith("http://") ||
            candidate.startsWith("https://") ||
            candidate.startsWith("yt_") ||
            candidate.startsWith("saavn_") ||
            candidate.startsWith("jiosaavn:") ||
            candidate.startsWith("resolve://")
        ) {
            return if (candidate.startsWith("jiosaavn:")) "saavn_${candidate.removePrefix("jiosaavn:")}" else candidate
        }
        if (candidate.startsWith("yt:") || candidate.startsWith("ytmusic:")) {
            return "yt_${candidate.substringAfter(':').trim()}"
        }
        if (provider == "youtube" && rawId.isNotBlank()) {
            return if (rawId.startsWith("yt_")) rawId else "yt_${rawId.substringAfter(':').trim()}"
        }
        if (provider == "jiosaavn" && rawId.isNotBlank()) {
            val cleanId = rawId.removePrefix("jiosaavn:").removePrefix("saavn_").trim()
            return "saavn_$cleanId"
        }
        // Fallback for bare YouTube/Saavn IDs when provider field is blank or omitted
        if (candidate.isNotBlank() && !candidate.contains("/") && !candidate.contains(":") && !candidate.contains(" ")) {
            if (Regex("""^[A-Za-z0-9_-]{11}$""").matches(candidate)) {
                return "yt_$candidate"
            }
            if (Regex("""^[A-Za-z0-9_-]{6,10}$""").matches(candidate)) {
                return "saavn_$candidate"
            }
        }
        return candidate
    }

    private fun trackKey(uri: String, title: String): String {
        val cleanUri = uri.trim()
        if (cleanUri.startsWith("jiosaavn:", ignoreCase = true)) {
            return cleanUri.lowercase()
        }
        if (cleanUri.startsWith("yt_", ignoreCase = true) || cleanUri.startsWith("yt:", ignoreCase = true)) {
            return "yt:${cleanUri.removePrefix("yt_").removePrefix("YT_").substringAfter(':').lowercase()}"
        }
        if (!cleanUri.contains("/") && cleanUri.isNotBlank()) {
            return "yt:${cleanUri.lowercase()}"
        }
        return "meta:${stripBaseTitle(title)}::"
    }

    private fun slug(name: String): String =
        name.trim().lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-').ifBlank { "playlist" }

    suspend fun syncNow(context: Context, rawUsername: String? = null): CloudSyncResult = withContext(Dispatchers.IO) {
        val previousUser = normalizeUsername(getUsername(context))
        val targetUser = normalizeUsername(rawUsername ?: previousUser.orEmpty())
            ?: return@withContext CloudSyncResult(false, "", message = "Username must be 3-32 chars (a-z, A-Z, 0-9, ., _, -)")
        val isSwitchingUser = previousUser != null && rawUsername != null && !previousUser.equals(targetUser, ignoreCase = true)

        runCatching {
            val dao = Store.db(context).dao()
            if (isSwitchingUser) {
                // Isolate accounts: never merge previousUser's local tracks into targetUser's cloud library.
                lastEtag = null
                Store.prefs(context).edit()
                    .remove(PREF_LAST_LIKED)
                    .remove(PREF_DELETED_PLAYLISTS)
                    .apply()
                for (plName in dao.playlists()) {
                    dao.entries(plName).filter { isSyncableUri(it.uri) }.forEach { entry ->
                        runCatching { dao.remove(plName, entry.uri) }
                    }
                }
                setUsername(context, targetUser)
                val encodedUser = URLEncoder.encode(targetUser, "UTF-8")
                val conn = (URL("$BASE_URL/sync/$encodedUser").openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 8000
                    readTimeout = 8000
                }
                val code = conn.responseCode
                val body = (if (code in 200..299) conn.inputStream else null)?.bufferedReader()?.use { it.readText() }.orEmpty()
                val newEtag = conn.getHeaderField("ETag")
                conn.disconnect()
                if (code == 404 || (code in 200..299 && body.isBlank())) {
                    notifyLibraryChanged()
                    return@withContext CloudSyncResult(
                        ok = true,
                        username = targetUser,
                        likedCount = 0,
                        playlistCount = 0,
                        message = "Switched to @$targetUser",
                    )
                }
                if (code !in 200..299) {
                    return@withContext CloudSyncResult(false, targetUser, message = "Switch failed ($code)")
                }
                lastEtag = newEtag
                return@withContext applyMergedSnapshot(context, targetUser, JSONObject(body))
            }

            if (rawUsername != null) setUsername(context, targetUser)
            val now = System.currentTimeMillis()
            val likedJson = JSONObject()
            val playlistsJson = JSONObject()
            val historyJson = JSONObject()

            val allPlaylists = dao.playlists()
            val prevLikedMap = runCatching {
                JSONObject(Store.prefs(context).getString(PREF_LAST_LIKED, "{}") ?: "{}")
            }.getOrDefault(JSONObject())
            val currentLikedKeys = mutableSetOf<String>()
            val currentLikedTitles = mutableSetOf<String>()
            val nextLastLiked = JSONObject()

            for (plName in allPlaylists) {
                val entries = dao.entries(plName).filter { isSyncableUri(it.uri) }
                if (plName.equals("Favorites", ignoreCase = true) || plName.equals("Liked Songs", ignoreCase = true)) {
                    for (e in entries) {
                        val key = trackKey(e.uri, e.title)
                        currentLikedKeys.add(key)
                        val baseTitle = stripBaseTitle(e.title)
                        if (baseTitle.isNotBlank()) currentLikedTitles.add(baseTitle)
                        val artMeta = TrackArtworkStore.findMeta(context, e.uri, e.title)
                        val tObj = JSONObject().apply {
                            put("id", e.uri)
                            put("provider", "youtube")
                            put("title", e.title)
                            put("artist", artMeta?.artist?.takeIf { it.isNotBlank() } ?: "MICA")
                            put("artworkUrl", artMeta?.thumbUrl ?: "")
                            put("durationSec", 0)
                            put("streamUrl", e.uri)
                        }
                        val prevEntry = prevLikedMap.optJSONObject(key)
                        val ts = if (prevEntry != null && prevEntry.optLong("updatedAt", 0L) > 0L) {
                            prevEntry.optLong("updatedAt", now)
                        } else if (e.added > 0) e.added else now
                        likedJson.put(key, JSONObject().apply {
                            put("track", tObj)
                            put("active", true)
                            put("updatedAt", ts)
                        })
                        nextLastLiked.put(key, JSONObject().apply {
                            put("track", tObj)
                            put("updatedAt", ts)
                        })
                    }
                } else if (entries.isNotEmpty()) {
                    val arr = JSONArray()
                    for (e in entries) {
                        val artMeta = TrackArtworkStore.findMeta(context, e.uri, e.title)
                        arr.put(JSONObject().apply {
                            put("id", e.uri)
                            put("provider", "youtube")
                            put("title", e.title)
                            put("artist", artMeta?.artist?.takeIf { it.isNotBlank() } ?: "MICA")
                            put("artworkUrl", artMeta?.thumbUrl ?: "")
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

            // Include tombstones for renamed/deleted playlists so the server never restores the old name
            val deletedPlsMap = runCatching {
                JSONObject(Store.prefs(context).getString(PREF_DELETED_PLAYLISTS, "{}") ?: "{}")
            }.getOrDefault(JSONObject())
            val delKeys = deletedPlsMap.keys()
            while (delKeys.hasNext()) {
                val sl = delKeys.next()
                if (playlistsJson.has(sl)) continue
                val dObj = deletedPlsMap.optJSONObject(sl) ?: continue
                val dName = dObj.optString("name").trim()
                val dAt = dObj.optLong("deletedAt", now)
                if (dName.isNotBlank()) {
                    playlistsJson.put(sl, JSONObject().apply {
                        put("name", dName)
                        put("tracks", JSONArray())
                        put("updatedAt", dAt)
                        put("deletedAt", dAt)
                    })
                }
            }

            val prevKeys = prevLikedMap.keys()
            val allowTombstones = currentLikedKeys.isNotEmpty() || prevLikedMap.length() <= 2
            while (allowTombstones && prevKeys.hasNext()) {
                val oldKey = prevKeys.next()
                val oldObj = prevLikedMap.optJSONObject(oldKey) ?: continue
                val oldTrack = oldObj.optJSONObject("track") ?: continue
                val oldBaseTitle = stripBaseTitle(oldTrack.optString("title"))
                if (!currentLikedKeys.contains(oldKey) && (oldBaseTitle.isBlank() || !currentLikedTitles.contains(oldBaseTitle))) {
                    likedJson.put(oldKey, JSONObject().apply {
                        put("track", oldTrack)
                        put("active", false)
                        put("updatedAt", now)
                    })
                }
            }

            for (h in dao.history().take(100)) {
                if (!isSyncableUri(h.uri)) continue
                val key = trackKey(h.uri, h.title)
                val artMeta = TrackArtworkStore.findMeta(context, h.uri, h.title)
                historyJson.put(key, JSONObject().apply {
                    put("track", JSONObject().apply {
                        put("id", h.uri)
                        put("provider", if (h.uri.startsWith("saavn_") || h.uri.contains("saavn")) "jiosaavn" else "youtube")
                        put("title", h.title)
                        put("artist", artMeta?.artist?.takeIf { it.isNotBlank() } ?: "MICA")
                        put("artworkUrl", artMeta?.thumbUrl ?: "")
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
            val newEtag = conn.getHeaderField("ETag")
            val body = (if (code in 200..299) conn.inputStream else conn.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
            conn.disconnect()
            if (code !in 200..299) {
                return@withContext CloudSyncResult(false, targetUser, message = "Sync failed ($code)")
            }

            lastEtag = newEtag
            applyMergedSnapshot(context, targetUser, JSONObject(body))
        }.getOrElse { err ->
            CloudSyncResult(false, targetUser, message = "Sync error: ${err.message ?: "offline"}")
        }
    }

    private fun applyMergedSnapshot(context: Context, targetUser: String, merged: JSONObject): CloudSyncResult {
            val dao = Store.db(context).dao()
            val now = System.currentTimeMillis()
            val nextLastLiked = JSONObject()
            val mLiked = merged.optJSONObject("liked")
            val existingFavs = dao.entries("Favorites")
            val existingFavTitles = existingFavs.map { stripBaseTitle(it.title) }.filter { it.isNotBlank() }.toMutableSet()
            var likedCount = existingFavs.count { isSyncableUri(it.uri) }
            var remoteLikedCount = 0
            var parsedLikedCount = 0
            var droppedBadUri = 0
            var droppedBlankTitle = 0
            if (mLiked != null) {
                val keys = mLiked.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val item = mLiked.optJSONObject(k) ?: continue
                    val tr = item.optJSONObject("track") ?: item
                    remoteLikedCount++
                    val uri = resolvePlayableUri(tr)
                    val title = tr.optString("title").trim()
                    if (title.isBlank()) {
                        droppedBlankTitle++
                        continue
                    }
                    if (uri.isBlank() || !isSyncableUri(uri)) {
                        droppedBadUri++
                        continue
                    }
                    parsedLikedCount++
                    val active = item.optBoolean("active", true)
                    val titleLower = stripBaseTitle(title)
                    if (active) {
                        nextLastLiked.put(k, JSONObject().apply {
                            put("track", tr)
                            put("updatedAt", item.optLong("updatedAt", now))
                        })
                        if (titleLower.isNotBlank() && !existingFavTitles.contains(titleLower)) {
                            dao.add(PlaylistEntry().apply {
                                this.playlist = "Favorites"
                                this.uri = uri
                                this.title = title
                                this.added = item.optLong("updatedAt", now)
                            })
                            existingFavTitles.add(titleLower)
                            likedCount++
                        }
                        val artUrl = tr.optString("artworkUrl").trim()
                        val artistName = tr.optString("artist").trim()
                        if (artUrl.isNotBlank() || artistName.isNotBlank()) {
                            TrackArtworkStore.saveMeta(context, uri, title, artistName, artUrl)
                        }
                    } else {
                        nextLastLiked.remove(k)
                        existingFavs.filter { stripBaseTitle(it.title) == titleLower && isSyncableUri(it.uri) }.forEach { rem ->
                            runCatching { dao.remove("Favorites", rem.uri) }
                            existingFavTitles.remove(titleLower)
                            likedCount = (likedCount - 1).coerceAtLeast(0)
                        }
                    }
                }
            }
            Store.prefs(context).edit().putString(PREF_LAST_LIKED, nextLastLiked.toString()).apply()
            android.util.Log.d(
                "MicaSync",
                "Liked remote=$remoteLikedCount, parsed=$parsedLikedCount, localCount=$likedCount, droppedBadUri=$droppedBadUri, droppedBlankTitle=$droppedBlankTitle"
            )

            val mPls = merged.optJSONObject("playlists")
            var plCount = 0
            if (mPls != null) {
                val keys = mPls.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val pl = mPls.optJSONObject(k) ?: continue
                    val plName = pl.optString("name").trim()
                    if (plName.isBlank()) continue
                    if (pl.optLong("deletedAt", 0L) > 0L) {
                        runCatching { dao.deletePlaylist(plName) }
                        runCatching {
                            val prefs = Store.prefs(context)
                            val cur = prefs.getStringSet("custom_playlists_v1", emptySet()).orEmpty().toMutableSet()
                            if (cur.removeAll { it.equals(plName, ignoreCase = true) }) {
                                prefs.edit().putStringSet("custom_playlists_v1", cur).apply()
                            }
                            prefs.edit().remove("playlist_cover_$plName").apply()
                        }
                        continue
                    }
                    val tracks = pl.optJSONArray("tracks") ?: continue
                    plCount++
                    val existingEntries = dao.entries(plName)
                    val seenUris = mutableSetOf<String>()
                    val seenBaseTitles = mutableSetOf<String>()
                    for (ex in existingEntries) {
                        val exBase = stripBaseTitle(ex.title)
                        val dupUri = !seenUris.add(ex.uri)
                        val dupTitle = exBase.isNotBlank() && !seenBaseTitles.add(exBase)
                        if (dupUri || dupTitle) {
                            runCatching { dao.remove(plName, ex.uri) }
                        }
                    }
                    for (i in 0 until tracks.length()) {
                        val tr = tracks.optJSONObject(i) ?: continue
                        val uri = resolvePlayableUri(tr)
                        val title = tr.optString("title").trim()
                        val baseTitle = stripBaseTitle(title)
                        if (
                            uri.isNotBlank() &&
                            title.isNotBlank() &&
                            isSyncableUri(uri) &&
                            seenUris.add(uri) &&
                            (baseTitle.isBlank() || seenBaseTitles.add(baseTitle))
                        ) {
                            dao.add(PlaylistEntry().apply {
                                this.playlist = plName
                                this.uri = uri
                                this.title = title
                                this.added = now + i
                            })
                            val artUrl = tr.optString("artworkUrl").trim()
                            val artistName = tr.optString("artist").trim()
                            if (artUrl.isNotBlank() || artistName.isNotBlank()) {
                                TrackArtworkStore.saveMeta(context, uri, title, artistName, artUrl)
                            }
                        }
                    }
                }
            }

            notifyLibraryChanged()
            return CloudSyncResult(
                ok = true,
                username = targetUser,
                likedCount = likedCount,
                playlistCount = plCount,
                message = "Linked as @$targetUser",
            )
    }
}
