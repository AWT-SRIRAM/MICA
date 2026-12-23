package app.mica

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

object OnlinePlaylistLikeCoordinator {
    const val PREF_LIKED_MAP = "liked_online_playlists_v1"
    const val PREF_CUSTOM_PLAYLISTS = "custom_playlists_v1"

    fun canonicalPlaylistKey(playlist: PlaylistCard): String =
        canonicalPlaylistKey(playlist.listId, playlist.title)

    fun canonicalPlaylistKey(listId: String, title: String): String {
        val cleanId = listId.trim().lowercase()
        if (cleanId.isNotBlank()) return "id:$cleanId"
        val normTitle = title.trim().lowercase().replace(Regex("""\s+"""), " ")
        return "title:$normTitle"
    }

    fun safeLikedPlaylistName(rawTitle: String): String {
        val t = rawTitle.trim()
        return when {
            t.isBlank() -> "Saved Playlist"
            t.equals("Favorites", ignoreCase = true) -> "Saved Favorites"
            t.equals("Liked Songs", ignoreCase = true) -> "Saved Liked Songs"
            else -> t
        }
    }

    fun toDurableTrackUri(track: YtTrack): String {
        val vid = track.videoId.trim()
        return when {
            vid.startsWith("saavn_") || vid.startsWith("yt_") || vid.startsWith("resolve://") -> vid
            vid.isNotBlank() -> "yt_$vid"
            else -> "resolve://audio/${track.title.trim()}::${track.artist.trim()}"
        }
    }

    fun decodeLikedRegistry(rawJson: String?): Map<String, String> {
        if (rawJson.isNullOrBlank()) return emptyMap()
        return runCatching {
            val obj = JSONObject(rawJson)
            val out = LinkedHashMap<String, String>()
            val keys = obj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val v = obj.optString(k, "").trim()
                if (k.isNotBlank() && v.isNotBlank()) out[k] = v
            }
            out
        }.getOrDefault(emptyMap())
    }

    fun encodeLikedRegistry(map: Map<String, String>): String {
        val obj = JSONObject()
        map.forEach { (k, v) ->
            if (k.isNotBlank() && v.isNotBlank()) obj.put(k, v)
        }
        return obj.toString()
    }

    fun pruneLikedRegistry(map: Map<String, String>, livePlaylistNames: Set<String>): Map<String, String> =
        map.filterValues { name -> name in livePlaylistNames }

    fun renameInLikedRegistry(map: Map<String, String>, oldName: String, newName: String): Map<String, String> =
        map.mapValues { (_, v) -> if (v == oldName) newName else v }

    fun removeByPlaylistNameFromLikedRegistry(map: Map<String, String>, playlistName: String): Map<String, String> =
        map.filterValues { v -> v != playlistName }

    suspend fun loadValidLikedPlaylistMap(context: Context): Map<String, String> = withContext(Dispatchers.IO) {
        val prefs = Store.prefs(context)
        val rawMap = decodeLikedRegistry(prefs.getString(PREF_LIKED_MAP, null))
        if (rawMap.isEmpty()) return@withContext emptyMap()
        val liveNames = buildSet {
            addAll(runCatching { Store.db(context).dao().playlists() }.getOrDefault(emptyList()))
            addAll(prefs.getStringSet(PREF_CUSTOM_PLAYLISTS, emptySet()).orEmpty())
        }
        val pruned = pruneLikedRegistry(rawMap, liveNames)
        if (pruned.size != rawMap.size) {
            prefs.edit().putString(PREF_LIKED_MAP, encodeLikedRegistry(pruned)).apply()
        }
        pruned
    }

    suspend fun fetchOnlinePlaylistTracks(playlist: PlaylistCard): List<YtTrack> = withContext(Dispatchers.IO) {
        val collected = mutableListOf<YtTrack>()
        val baseQuery = playlist.searchQuery.ifBlank { playlist.title }
        val isYtId = playlist.listId.startsWith("VL") ||
            playlist.listId.startsWith("PL") ||
            playlist.listId.startsWith("RD") ||
            playlist.listId.startsWith("MPREb_")
        if (isYtId) {
            collected += runCatching { YtMusicClient.fetchPlaylistTracks(playlist.listId) }.getOrDefault(emptyList())
        } else if (playlist.listId.isNotBlank()) {
            collected += runCatching { JioSaavnClient.fetchPlaylistTracks(playlist.listId) }.getOrDefault(emptyList())
        }

        var deduped = FeedCacheManager.run { collected.deduplicated() }
        // Keep EVERY track from the real playlist itself without any hard cap.
        // Only pull supplemental matching playlists / searches if the primary playlist came back empty or sparse.
        if (deduped.size < 30) {
            val matchingPlaylists = runCatching { JioSaavnClient.searchPlaylists(baseQuery) }.getOrDefault(emptyList())
            for (cand in matchingPlaylists.take(8)) {
                if (cand.listId.isNotBlank() && cand.listId != playlist.listId) {
                    collected += runCatching { JioSaavnClient.fetchPlaylistTracks(cand.listId) }.getOrDefault(emptyList())
                    deduped = FeedCacheManager.run { collected.deduplicated() }
                }
            }
        }
        if (deduped.size < 30) {
            val queries = listOf(
                baseQuery,
                "$baseQuery Tamil",
                "${playlist.title} Hits",
                "Latest Tamil Hit Songs 2026",
            ).distinct()
            for (q in queries) {
                val jio = runCatching {
                    JioSaavnClient.searchSongs(q).map { s ->
                        YtTrack(
                            videoId = "saavn_${s.id}",
                            title = s.title,
                            artist = s.artist,
                            thumbUrl = s.thumbUrl,
                            directStreamUrl = s.streamUrl,
                            language = s.language,
                        )
                    }
                }.getOrDefault(emptyList())
                val yt = runCatching {
                    YtMusicClient.searchSongs(q)
                        .filterNot { YtMusicClient.isLongMixOrJukebox(it.title, it.durationText, it.artist) }
                }.getOrDefault(emptyList())
                collected += jio + yt
                deduped = FeedCacheManager.run { collected.deduplicated() }
            }
        }
        deduped
    }

    suspend fun likeOnlinePlaylist(
        context: Context,
        playlist: PlaylistCard,
        preloadedTracks: List<YtTrack> = emptyList(),
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val resolvedTracks = if (preloadedTracks.isNotEmpty()) {
                FeedCacheManager.run { preloadedTracks.deduplicated() }
            } else {
                fetchOnlinePlaylistTracks(playlist)
            }
            check(resolvedTracks.isNotEmpty()) { "No tracks resolved" }

            val key = canonicalPlaylistKey(playlist)
            val targetName = safeLikedPlaylistName(playlist.title)
            val db = Store.db(context)
            val dao = db.dao()
            val pendingMeta = mutableListOf<Triple<String, YtTrack, String>>()

            db.runInTransaction(Runnable {
                val existingUris = dao.entries(targetName).map { it.uri }.toHashSet()
                val existingKeys = dao.entries(targetName)
                    .mapNotNull { normalizeTrackDedupeKey(it.title).takeIf { k -> k.isNotBlank() } }
                    .toHashSet()
                val now = System.currentTimeMillis()
                resolvedTracks.forEachIndexed { idx, tr ->
                    val durableUri = toDurableTrackUri(tr)
                    val dedupeKey = normalizeTrackDedupeKey(tr.title, tr.artist)
                    if ((dedupeKey.isBlank() || existingKeys.add(dedupeKey)) && existingUris.add(durableUri)) {
                        val displayTitle = if (tr.artist.isNotBlank()) {
                            "${tr.title.trim()} • ${tr.artist.trim()}"
                        } else {
                            tr.title.trim()
                        }
                        dao.add(
                            PlaylistEntry().apply {
                                this.playlist = targetName
                                uri = durableUri
                                title = displayTitle
                                added = now + idx
                            }
                        )
                        if (tr.thumbUrl.isNotBlank()) {
                            pendingMeta += Triple(durableUri, tr, tr.thumbUrl)
                        }
                    }
                }
            })

            val prefs = Store.prefs(context)
            if (playlist.coverUrl.isNotBlank()) {
                prefs.edit().putString("playlist_cover_$targetName", playlist.coverUrl).apply()
                TrackArtworkStore.downloadAndCacheCover(
                    context = context,
                    uri = "playlist://$targetName",
                    title = targetName,
                    artist = playlist.subtitle.ifBlank { "Playlist" },
                    thumbUrl = playlist.coverUrl,
                )
            }
            pendingMeta.forEach { (durableUri, tr, thumb) ->
                TrackArtworkStore.saveMeta(context, durableUri, tr.title, tr.artist, thumb)
            }

            val customSet = prefs.getStringSet(PREF_CUSTOM_PLAYLISTS, emptySet()).orEmpty().toMutableSet()
            customSet.add(targetName)
            val likedMap = decodeLikedRegistry(prefs.getString(PREF_LIKED_MAP, null)).toMutableMap()
            likedMap[key] = targetName
            prefs.edit()
                .putStringSet(PREF_CUSTOM_PLAYLISTS, customSet)
                .putString(PREF_LIKED_MAP, encodeLikedRegistry(likedMap))
                .apply()

            Library.bumpThumbnailRevision()
            targetName
        }
    }

    suspend fun unlikeOnlinePlaylist(
        context: Context,
        playlist: PlaylistCard,
    ): String? = withContext(Dispatchers.IO) {
        val prefs = Store.prefs(context)
        val key = canonicalPlaylistKey(playlist)
        val likedMap = decodeLikedRegistry(prefs.getString(PREF_LIKED_MAP, null)).toMutableMap()
        val savedName = likedMap.remove(key) ?: safeLikedPlaylistName(playlist.title)
        Store.db(context).dao().deletePlaylist(savedName)
        CloudLibrarySync.recordPlaylistDeleted(context, savedName)
        CloudLibrarySync.notifyLibraryChanged()
        val customSet = prefs.getStringSet(PREF_CUSTOM_PLAYLISTS, emptySet()).orEmpty().toMutableSet()
        customSet.remove(savedName)
        prefs.edit()
            .remove("playlist_cover_$savedName")
            .putStringSet(PREF_CUSTOM_PLAYLISTS, customSet)
            .putString(PREF_LIKED_MAP, encodeLikedRegistry(likedMap))
            .apply()
        Library.bumpThumbnailRevision()
        savedName
    }

    fun syncOnLibraryDelete(context: Context, playlistName: String) {
        val prefs = Store.prefs(context)
        val customSet = prefs.getStringSet(PREF_CUSTOM_PLAYLISTS, emptySet()).orEmpty().toMutableSet()
        customSet.remove(playlistName)
        val likedMap = decodeLikedRegistry(prefs.getString(PREF_LIKED_MAP, null))
        val updatedMap = removeByPlaylistNameFromLikedRegistry(likedMap, playlistName)
        prefs.edit()
            .putStringSet(PREF_CUSTOM_PLAYLISTS, customSet)
            .putString(PREF_LIKED_MAP, encodeLikedRegistry(updatedMap))
            .apply()
    }

    fun syncOnLibraryRename(context: Context, oldName: String, newName: String) {
        val prefs = Store.prefs(context)
        val customSet = prefs.getStringSet(PREF_CUSTOM_PLAYLISTS, emptySet()).orEmpty().toMutableSet()
        val removed = customSet.removeAll { it.equals(oldName, ignoreCase = true) }
        if (removed) customSet.add(newName)
        val likedMap = decodeLikedRegistry(prefs.getString(PREF_LIKED_MAP, null))
        val updatedMap = renameInLikedRegistry(likedMap, oldName, newName)
        prefs.edit()
            .putStringSet(PREF_CUSTOM_PLAYLISTS, customSet)
            .putString(PREF_LIKED_MAP, encodeLikedRegistry(updatedMap))
            .apply()
    }
}
