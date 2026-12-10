package app.mica

import androidx.activity.compose.BackHandler
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import android.widget.Toast
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

object OnlineImageCache {
    private val memoryCache = LruCache<String, Bitmap>(80)

    fun get(url: String): Bitmap? = memoryCache.get(url)
    fun put(url: String, bitmap: Bitmap) {
        memoryCache.put(url, bitmap)
    }
    fun evict(url: String) {
        memoryCache.remove(url)
    }
}

@Composable
fun rememberRemoteBitmap(url: String?): Bitmap? {
    if (url.isNullOrBlank()) return null
    var bitmap by remember(url) { mutableStateOf(OnlineImageCache.get(url)) }

    LaunchedEffect(url) {
        if (bitmap == null) {
            withContext(Dispatchers.IO) {
                val realUrl = if (url.startsWith("spotify_track://")) {
                    val trId = url.removePrefix("spotify_track://")
                    SpotifyClient.resolveTrackThumbnail(trId)
                } else url

                val localFilePath = when {
                    realUrl?.startsWith("file://") == true -> realUrl.removePrefix("file://")
                    realUrl?.startsWith("/") == true -> realUrl
                    else -> null
                }
                if (localFilePath != null) {
                    val file = java.io.File(localFilePath)
                    if (file.exists() && file.canRead()) {
                        val loaded = runCatching {
                            BitmapFactory.decodeFile(file.absolutePath)
                        }.getOrNull()
                        if (loaded != null) {
                            OnlineImageCache.put(url, loaded)
                            withContext(Dispatchers.Main) { bitmap = loaded }
                            return@withContext
                        }
                    }
                }

                if (!realUrl.isNullOrBlank() && realUrl.startsWith("http")) {
                    val cached = OnlineImageCache.get(realUrl)
                    if (cached != null) {
                        OnlineImageCache.put(url, cached)
                        withContext(Dispatchers.Main) { bitmap = cached }
                        return@withContext
                    }
                    val fetchBitmap: (String) -> Bitmap? = { targetUrl ->
                        runCatching {
                            val conn = (URL(targetUrl).openConnection() as HttpURLConnection).apply {
                                connectTimeout = 4000
                                readTimeout = 4000
                                instanceFollowRedirects = true
                                setRequestProperty("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36")
                                setRequestProperty("Connection", "keep-alive")
                            }
                            if (conn.responseCode in 200..299) {
                                val bytes = conn.inputStream.use { it.readBytes() }
                                val opts = BitmapFactory.Options().apply {
                                    inPreferredConfig = Bitmap.Config.RGB_565
                                }
                                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
                            } else null
                        }.getOrNull()
                    }

                    var loaded = fetchBitmap(realUrl)
                    // If 500x500 fails (e.g. JioSaavn CDN returns 404 for older tracks), fallback to 150x150
                    if (loaded == null && realUrl.contains("500x500.jpg")) {
                        loaded = fetchBitmap(realUrl.replace("500x500.jpg", "150x150.jpg"))
                    }
                    // If YouTube maxresdefault fails, fallback to hqdefault
                    if (loaded == null && realUrl.contains("maxresdefault.jpg")) {
                        loaded = fetchBitmap(realUrl.replace("maxresdefault.jpg", "hqdefault.jpg"))
                    }

                    if (loaded != null) {
                        OnlineImageCache.put(realUrl, loaded)
                        OnlineImageCache.put(url, loaded)
                        withContext(Dispatchers.Main) {
                            bitmap = loaded
                        }
                    }
                }
            }
        }
    }
    return bitmap
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OnlineMusicScreen(
    activity: MainActivity,
    service: PlaybackService?,
    palette: AppPalette,
    glassEnabled: Boolean,
    bottomPadding: Dp,
    onNavigateToTab: (String) -> Unit = {},
) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    val activeDownloads by AudioDownloadManager.activeDownloads.collectAsState()
    val fallbackPlayerState = remember { MutableStateFlow(PlayerState()) }
    val playerState by (service?.state ?: fallbackPlayerState).collectAsState()

    var searchQuery by rememberSaveable { mutableStateOf("") }
    var searchSuggestions by remember { mutableStateOf<List<String>>(emptyList()) }
    var showSuggestions by remember { mutableStateOf(false) }
    var isSearchFocused by remember { mutableStateOf(false) }
    var userSelectedSuggestion by remember { mutableStateOf(false) }
    var isSearching by remember { mutableStateOf(false) }
    // Persistent language preferences (Default: Tamil)
    val availableLanguages = listOf("Tamil", "English", "Telugu", "Hindi", "Malayalam", "Punjabi", "Kannada")
    var selectedLanguages by remember {
        val saved = Store.prefs(context).getStringSet("online_languages_v1", setOf("Tamil")) ?: setOf("Tamil")
        mutableStateOf(saved)
    }
    var searchResults by remember { mutableStateOf<List<YtTrack>>(SessionFeedStore.get(activity.savedOnlineCategory, selectedLanguages) ?: FeedCacheManager.cachedTopHits.value.ifEmpty { FeedCacheManager.defaultCuratedHits() }.let { FeedCacheManager.run { it.deduplicated() } }) }
    var homeQuickPicks by remember { mutableStateOf<List<YtTrack>>(SessionFeedStore.get("Home", selectedLanguages) ?: FeedCacheManager.cachedTopHits.value.ifEmpty { FeedCacheManager.defaultCuratedHits() }.let { FeedCacheManager.run { it.deduplicated() } }) }
    var activeCategory by rememberSaveable { mutableStateOf(activity.savedOnlineCategory) }
    LaunchedEffect(activeCategory) { activity.savedOnlineCategory = activeCategory }

    var searchHistory by remember {
        val raw = Store.prefs(context).getString("online_search_history_v1", "") ?: ""
        mutableStateOf(raw.split("\n").map { it.trim() }.filter { it.isNotBlank() })
    }

    fun saveToSearchHistory(q: String) {
        val clean = q.trim()
        if (clean.isBlank()) return
        val updated = (listOf(clean) + searchHistory.filter { !it.equals(clean, ignoreCase = true) }).take(25)
        searchHistory = updated
        Store.prefs(context).edit().putString("online_search_history_v1", updated.joinToString("\n")).apply()
    }

    fun removeFromSearchHistory(item: String) {
        val updated = searchHistory.filter { it != item }
        searchHistory = updated
        Store.prefs(context).edit().putString("online_search_history_v1", updated.joinToString("\n")).apply()
    }

    LaunchedEffect(searchQuery, isSearchFocused) {
        showSuggestions = false
    }
    var showLanguageModal by remember { mutableStateOf(false) }
    var showJamDialog by remember { mutableStateOf(false) }
    var showGoogleAuthModal by remember { mutableStateOf(false) }
    var showGoogleSignOutConfirm by remember { mutableStateOf(false) }
    var googleSignedIn by remember { mutableStateOf(YtMusicClient.isGoogleSignedIn(context)) }
    var loadingTrackId by remember { mutableStateOf<String?>(null) }
    var activePlayJob by remember { mutableStateOf<Job?>(null) }

    // Interactive Playlist View state
    var selectedPlaylist by remember { mutableStateOf<PlaylistCard?>(null) }
    var playlistTracks by remember { mutableStateOf<List<YtTrack>>(emptyList()) }
    var isLoadingPlaylistTracks by remember { mutableStateOf(false) }
    var searchedPlaylists by remember { mutableStateOf<List<PlaylistCard>>(emptyList()) }

    // Track user's favorite / recently played artists for personalized "For You" recommendations
    var topPersonalArtists by remember { mutableStateOf<List<String>>(emptyList()) }
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            val savedArtists = Store.prefs(context).getString("recent_online_artists_v1", "")
                ?.split("|")?.map { it.trim() }?.filter { it.isNotBlank() }.orEmpty()
            val historyArtists = runCatching {
                val dao = Store.db(activity).dao()
                val allMedia = activity.audios
                val favEntries = dao.entries("Favorites")
                val histEntries = dao.history().take(50)
                val favUris = favEntries.map { it.uri }.toSet()
                val histUris = histEntries.map { it.uri }
                val fromMedia = (allMedia.filter { it.uri in favUris } + histUris.mapNotNull { u -> allMedia.find { it.uri == u } })
                    .mapNotNull { it.artist.substringBefore(",").substringBefore("&").substringBefore("•").trim().takeIf { a -> a.length > 2 && !a.equals("Unknown", true) && !a.equals("Unknown Artist", true) } }
                val fromEntryTitles = favEntries
                    .mapNotNull { e ->
                        e.title.substringAfter("•", "").substringAfter(" - ", "").trim()
                            .substringBefore(",").substringBefore("&").trim()
                            .takeIf { a -> a.length > 2 && !a.equals("Unknown", true) && !a.equals("YouTube Music", true) }
                    }
                fromMedia + fromEntryTitles
            }.getOrDefault(emptyList())
            val merged = (savedArtists + historyArtists).distinct().take(10)
            withContext(Dispatchers.Main) { topPersonalArtists = merged }
        }
    }

    val themeVibeLabel = when (palette.mode) {
        AppThemeMode.WHITE_LIQUID_GLASS -> "Crystal Light Vibes • Personalized"
        AppThemeMode.LIGHT -> "Daylight Energy • Personalized"
        AppThemeMode.DARK_LIQUID_GLASS -> "Midnight Glass Vibes • Personalized"
        AppThemeMode.DARK -> "Deep Obsidian Mix • Personalized"
    }

    val categories = remember(palette.mode) {
        listOf(
            "✨ For You",
            "🎬 Videos",
            "💎 Hi-Res FLAC",
            "#tamil dance",
            "#tamil pop",
            "🎵 Feel Good",
            "#trending",
            "Popular Artists",
            "Kollywood",
            "Spotify"
        )
    }

    fun recordPlayedArtist(artistName: String) {
        val primary = artistName.substringBefore(",").substringBefore("•").trim()
        if (primary.length < 3 || primary.equals("Unknown", true) || primary.equals("YouTube Music", true)) return
        val updated = (listOf(primary) + topPersonalArtists.filterNot { it.equals(primary, true) }).take(6)
        topPersonalArtists = updated
        Store.prefs(context).edit().putString("recent_online_artists_v1", updated.joinToString("|")).apply()
    }

    fun openPlaylist(playlist: PlaylistCard) {
        selectedPlaylist = playlist
        isLoadingPlaylistTracks = true
        scope.launch {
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

            // If upstream playlist ID was sparse or expired, hydrate from live JioSaavn playlists + multi-source songs to 100+ tracks
            var deduped = FeedCacheManager.run { collected.deduplicated() }
            if (deduped.size < 100) {
                val matchingPlaylists = runCatching { JioSaavnClient.searchPlaylists(baseQuery) }.getOrDefault(emptyList())
                for (cand in matchingPlaylists.take(3)) {
                    if (deduped.size >= 100) break
                    if (cand.listId.isNotBlank() && cand.listId != playlist.listId) {
                        collected += runCatching { JioSaavnClient.fetchPlaylistTracks(cand.listId) }.getOrDefault(emptyList())
                        deduped = FeedCacheManager.run { collected.deduplicated() }
                    }
                }
            }
            if (deduped.size < 100) {
                val queries = listOf(
                    baseQuery,
                    "$baseQuery Tamil",
                    "${playlist.title} Hits",
                    "Latest Tamil Hit Songs 2026",
                ).distinct()
                for (q in queries) {
                    if (deduped.size >= 100) break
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
            playlistTracks = if (deduped.isNotEmpty()) deduped else FeedCacheManager.defaultCuratedHits()
            isLoadingPlaylistTracks = false
        }
    }

    fun playTrack(track: YtTrack, contextTracks: List<YtTrack> = emptyList()) {
        // Cancel any previous pending tap resolution so rapid taps never collide or fail silently
        activePlayJob?.cancel()
        val requestId = track.videoId
        loadingTrackId = requestId
        recordPlayedArtist(track.artist)
        activePlayJob = activity.lifecycleScope.launch {
            try {
                // High-speed Backend Dual Engine (JioSaavn 320k primary + YT Music iOS/Android/VR fallback)
                val resolved = AudioStreamResolver.resolveBestStream(
                    title = track.title,
                    artist = track.artist,
                    ytVideoId = track.videoId,
                    rawThumbUrl = track.thumbUrl,
                    directStreamUrl = track.directStreamUrl
                )
                val currentFolderName = selectedPlaylist?.title?.ifBlank { null }
                    ?: if (searchQuery.isNotBlank()) searchQuery else "Top Hits"
                if (resolved != null) {
                    val mediaItem = MediaItem(
                        uri = resolved.streamUrl,
                        title = track.title,
                        artist = track.artist,
                        audio = true,
                        thumbUri = resolved.hdThumbUrl.ifBlank { track.thumbUrl },
                        sourceVideoId = track.videoId,
                        streamUserAgent = resolved.userAgent,
                        folder = currentFolderName,
                    )
                    val queueItems = if (contextTracks.isNotEmpty()) {
                        val startIdx = contextTracks.indexOfFirst { it.videoId == track.videoId }.coerceAtLeast(0)
                        val subsequent = contextTracks.drop(startIdx + 1).take(50).map { t ->
                            val lazyUri = t.directStreamUrl.takeIf { it.startsWith("http") }
                                ?: if (t.videoId.startsWith("saavn_")) t.videoId else "yt_${t.videoId}"
                            MediaItem(
                                uri = lazyUri,
                                title = t.title,
                                artist = t.artist,
                                audio = true,
                                thumbUri = t.thumbUrl,
                                sourceVideoId = t.videoId,
                                folder = currentFolderName,
                            )
                        }
                        listOf(mediaItem) + subsequent
                    } else {
                        listOf(mediaItem)
                    }
                    activity.startMedia(queueItems, mediaItem)
                } else {
                    Toast.makeText(context, "Could not stream audio track — retrying alternate engine", Toast.LENGTH_SHORT).show()
                }
            } catch (e: CancellationException) {
                throw e
            } finally {
                if (loadingTrackId == requestId) {
                    loadingTrackId = null
                }
            }
        }
    }

    fun playAllPlaylist(tracks: List<YtTrack>, customTitle: String? = null) {
        if (tracks.isEmpty()) return
        activePlayJob?.cancel()
        val first = tracks.first()
        loadingTrackId = first.videoId
        recordPlayedArtist(first.artist)
        val playlistFolder = customTitle ?: selectedPlaylist?.title ?: "Featured Playlist"
        activePlayJob = activity.lifecycleScope.launch {
            try {
                val items = tracks.map { t ->
                    val lazyUri = t.directStreamUrl.takeIf { it.startsWith("http") }
                        ?: if (t.videoId.startsWith("saavn_")) t.videoId else "yt_${t.videoId}"
                    MediaItem(
                        uri = lazyUri,
                        title = t.title,
                        artist = t.artist,
                        audio = true,
                        thumbUri = t.thumbUrl,
                        sourceVideoId = t.videoId,
                        folder = playlistFolder,
                    )
                }
                val resolved = AudioStreamResolver.resolveBestStream(
                    first.title, first.artist, first.videoId, first.thumbUrl, first.directStreamUrl
                )
                if (resolved != null) {
                    val playable = items.toMutableList()
                    playable[0] = MediaItem(
                        uri = resolved.streamUrl,
                        title = first.title,
                        artist = first.artist,
                        audio = true,
                        thumbUri = resolved.hdThumbUrl.ifBlank { first.thumbUrl },
                        sourceVideoId = first.videoId,
                        streamUserAgent = resolved.userAgent,
                        folder = playlistFolder,
                    )
                    activity.startMedia(playable, playable[0])
                } else {
                    Toast.makeText(context, "Could not start playlist playback", Toast.LENGTH_SHORT).show()
                }
            } catch (e: CancellationException) {
                throw e
            } finally {
                if (loadingTrackId == first.videoId) loadingTrackId = null
            }
        }
    }

    fun performSearch(q: String, forceRefresh: Boolean = false, userInitiated: Boolean = false) {
        if (q.isBlank()) return
        if (userInitiated) {
            saveToSearchHistory(q)
        }
        showSuggestions = false
        focusManager.clearFocus()

        // Direct Stream & YouTube Link Interception
        val isLink = q.contains("http://") || q.contains("https://") ||
                q.contains("youtube.com") || q.contains("youtu.be") || q.contains("spotify.com")
        if (isLink) {
            Store.recordStream(context, q)
            val listId = Regex("""[?&]list=([\w-]+)""").find(q)?.groupValues?.getOrNull(1)
            val isYouTubeVideo = !q.contains("music.youtube.com", ignoreCase = true) &&
                listId == null &&
                (q.contains("youtube.com", ignoreCase = true) || q.contains("youtu.be", ignoreCase = true))
            if (isYouTubeVideo) {
                val url = q.trim().let { if (it.startsWith("http", true)) it else "https://$it" }
                activity.openBrowser(url, "YouTube")
                return
            }
            if (listId != null) {
                scope.launch {
                    isSearching = true
                    val tracks = YtMusicClient.fetchPlaylistTracks(listId)
                    if (tracks.isNotEmpty()) {
                        playlistTracks = FeedCacheManager.run { tracks.deduplicated() }
                        selectedPlaylist = PlaylistCard("Imported Playlist", "${tracks.size} tracks", tracks.first().thumbUrl, q, listId = listId, songCount = tracks.size)
                        playAllPlaylist(tracks)
                    } else {
                        Toast.makeText(context, "Could not load YouTube playlist", Toast.LENGTH_SHORT).show()
                    }
                    isSearching = false
                }
                return
            }

            scope.launch {
                isSearching = true
                try {
                    val resolved = StreamResolver.resolve(q)
                    if (resolved.streamUrl.isNotBlank()) {
                        if (resolved.isVideo) {
                            activity.playStream(
                                url = resolved.streamUrl,
                                title = resolved.title,
                                thumbUrl = resolved.thumbUrl,
                                isVideo = true,
                                userAgent = resolved.userAgent,
                                subtitleUrl = resolved.subtitleUrl
                            )
                        } else {
                            val track = YtTrack(
                                videoId = resolved.streamUrl,
                                title = resolved.title,
                                artist = resolved.author.ifBlank { "Online Stream" },
                                thumbUrl = resolved.thumbUrl,
                                directStreamUrl = resolved.streamUrl
                            )
                            playTrack(track)
                        }
                    } else {
                        Toast.makeText(context, "Could not resolve stream from link", Toast.LENGTH_SHORT).show()
                    }
                } catch (e: Exception) {
                    Toast.makeText(context, "Stream resolution error: ${e.message}", Toast.LENGTH_SHORT).show()
                } finally {
                    isSearching = false
                }
            }
            return
        }

        if (activeCategory != "Playlists") {
            val cached = if (!forceRefresh) OnlineMusicCache.get(context, q) else null
            val cleanCached = if (!userInitiated && cached != null) {
                val primaryLang = selectedLanguages.firstOrNull { it.equals("Tamil", true) } ?: selectedLanguages.firstOrNull() ?: "Tamil"
                cached.filter { YtMusicClient.isPreferredLanguageTrack(it, primaryLang) }
                    .filterNot { YtMusicClient.isLongMixOrJukebox(it.title, it.durationText, it.artist) }
            } else cached
            if (cleanCached != null && cleanCached.isNotEmpty()) {
                searchResults = FeedCacheManager.run { cleanCached.deduplicated() }
                isSearching = false
                return
            }
        }
        isSearching = true
        scope.launch {
            val primaryLang = selectedLanguages.firstOrNull { it.equals("Tamil", true) } ?: selectedLanguages.firstOrNull() ?: "Tamil"
            val langQuery = if (!q.contains(primaryLang, ignoreCase = true)) "$q $primaryLang" else ""

            if (activeCategory == "Playlists") {
                val jioDef = async { JioSaavnClient.searchPlaylists(q) }
                val ytDef = async { YtMusicClient.searchPlaylists(q) }
                val jioLangDef = async { if (langQuery.isNotBlank()) JioSaavnClient.searchPlaylists(langQuery) else emptyList() }
                val ytLangDef = async { if (langQuery.isNotBlank()) YtMusicClient.searchPlaylists(langQuery) else emptyList() }
                val jio = runCatching { jioDef.await() }.getOrDefault(emptyList())
                val yt = runCatching { ytDef.await() }.getOrDefault(emptyList())
                val jioLang = runCatching { jioLangDef.await() }.getOrDefault(emptyList())
                val ytLang = runCatching { ytLangDef.await() }.getOrDefault(emptyList())
                searchedPlaylists = (jioLang + ytLang + jio + yt).distinctBy { it.title.lowercase() }
            } else {
                val ytDef = async { runCatching { YtMusicClient.searchSongs(q) }.getOrDefault(emptyList()) }
                val ytLangDef = async {
                    if (langQuery.isNotBlank()) runCatching { YtMusicClient.searchSongs(langQuery) }.getOrDefault(emptyList())
                    else emptyList()
                }
                val jioDef = async {
                    runCatching {
                        JioSaavnClient.searchSongs(q).map { s ->
                            YtTrack(
                                videoId = "saavn_${s.id}",
                                title = s.title,
                                artist = s.artist,
                                thumbUrl = s.thumbUrl,
                                directStreamUrl = s.streamUrl,
                                language = s.language
                            )
                        }
                    }.getOrDefault(emptyList())
                }
                val jioLangDef = async {
                    if (langQuery.isNotBlank()) {
                        runCatching {
                            JioSaavnClient.searchSongs(langQuery).map { s ->
                                YtTrack(
                                    videoId = "saavn_${s.id}",
                                    title = s.title,
                                    artist = s.artist,
                                    thumbUrl = s.thumbUrl,
                                    directStreamUrl = s.streamUrl,
                                    language = s.language
                                )
                            }
                        }.getOrDefault(emptyList())
                    } else emptyList()
                }

                val ytResults = ytDef.await()
                val ytLangResults = ytLangDef.await()
                val jioResults = jioDef.await()
                val jioLangResults = jioLangDef.await()

                val allBaseYt = if (userInitiated) {
                    (ytResults + ytLangResults).distinctBy { it.videoId }
                } else {
                    (ytLangResults + ytResults)
                        .filterNot { YtMusicClient.isLongMixOrJukebox(it.title, it.durationText, it.artist) }
                        .distinctBy { it.videoId }
                }
                val allBaseJio = if (userInitiated) {
                    (jioResults + jioLangResults).distinctBy { it.videoId }
                } else {
                    (jioLangResults + jioResults).distinctBy { it.videoId }
                }

                val enrichedYt = allBaseYt.map { yt ->
                    if (yt.artist.equals("Unknown", true) || yt.artist.isBlank()) {
                        val match = allBaseJio.find { it.title.equals(yt.title, true) || it.title.contains(yt.title, true) || yt.title.contains(it.title, true) }
                        if (match != null && match.artist.isNotBlank() && !match.artist.equals("Unknown", true)) {
                            yt.copy(artist = match.artist)
                        } else yt
                    } else yt
                }

                // For user queries: put direct search query matches first, followed by language expanded results
                val directMatches = if (userInitiated) {
                    (enrichedYt + allBaseJio).distinctBy { it.videoId }
                } else emptyList()

                // Language-preferred tracks
                val langFiltered = (allBaseJio + enrichedYt).filter {
                    it.language.equals(primaryLang, ignoreCase = true) ||
                    it.title.contains(primaryLang, ignoreCase = true) ||
                    it.artist.contains(primaryLang, ignoreCase = true)
                }
                val preferredLanguageTracks = (jioLangResults + ytLangResults + langFiltered).distinctBy { it.title.lowercase().trim() }

                val combined = if (userInitiated) {
                    (directMatches + preferredLanguageTracks).distinctBy { it.videoId }
                } else {
                    (allBaseJio + preferredLanguageTracks + enrichedYt)
                        .filter { YtMusicClient.isPreferredLanguageTrack(it, primaryLang) }
                        .filterNot { YtMusicClient.isLongMixOrJukebox(it.title, it.durationText, it.artist) }
                        .distinctBy { it.videoId }
                }

                var results = FeedCacheManager.run { combined.deduplicated() }
                if (!userInitiated && results.size < 25) {
                    val topUpQueries = listOf(
                        "$primaryLang Top Hits 2026",
                        "Latest $primaryLang Hit Songs 2026",
                        "$primaryLang Melody Hits 2026",
                    ).distinct()
                    val extra = mutableListOf<YtTrack>()
                    extra += results
                    for (tq in topUpQueries) {
                        if (FeedCacheManager.run { extra.deduplicated() }.size >= 25) break
                        val jioMore = runCatching {
                            JioSaavnClient.searchSongs(tq).map { s ->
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
                        val ytMore = runCatching {
                            YtMusicClient.searchSongs(tq)
                                .filterNot { YtMusicClient.isLongMixOrJukebox(it.title, it.durationText, it.artist) }
                        }.getOrDefault(emptyList())
                        extra += (jioMore + ytMore).filter { YtMusicClient.isPreferredLanguageTrack(it, primaryLang) }
                    }
                    results = FeedCacheManager.run { extra.deduplicated() }
                }
                if (results.isEmpty()) {
                    val altHits = runCatching { AltMusicEngineClient.searchTracks(q) }.getOrDefault(emptyList())
                    if (altHits.isNotEmpty()) {
                        results = FeedCacheManager.run { altHits.deduplicated() }
                    }
                }
                if (results.isEmpty() && userInitiated) {
                    val geminiQueries = GeminiRecommender.recommendMusicQueries(context, topPersonalArtists, preferredLanguage = primaryLang, mood = q)
                    val topRec = geminiQueries.firstOrNull()
                    if (!topRec.isNullOrBlank()) {
                        val recYt = runCatching { YtMusicClient.searchSongs(topRec) }.getOrDefault(emptyList())
                        val recJio = runCatching {
                            JioSaavnClient.searchSongs(topRec).map { s ->
                                YtTrack(videoId = "saavn_${s.id}", title = s.title, artist = s.artist, thumbUrl = s.thumbUrl, directStreamUrl = s.streamUrl, language = s.language)
                            }
                        }.getOrDefault(emptyList())
                        results = FeedCacheManager.run { (recJio + recYt).deduplicated() }
                    }
                }
                if (results.isNotEmpty()) {
                    searchResults = results
                    if (!userInitiated) {
                        SessionFeedStore.put(activeCategory, selectedLanguages, results)
                        if (activeCategory == "Home") {
                            homeQuickPicks = results
                        }
                    }
                    OnlineMusicCache.put(context, q, results)
                }
                // Background pre-fetch playlists for seamless instant filter toggle
                launch {
                    val jioDef = async { JioSaavnClient.searchPlaylists(q) }
                    val ytDef = async { YtMusicClient.searchPlaylists(q) }
                    val jio = runCatching { jioDef.await() }.getOrDefault(emptyList())
                    val yt = runCatching { ytDef.await() }.getOrDefault(emptyList())
                    searchedPlaylists = (yt + jio).distinctBy { it.title.lowercase() }
                }
                // High-speed pre-resolution of top 3 tracks in background for instant 0ms tap start
                activity.lifecycleScope.launch(Dispatchers.IO) {
                    results.take(3).forEach { track ->
                        AudioStreamResolver.resolveBestStream(track.title, track.artist, track.videoId, track.thumbUrl, track.directStreamUrl)
                    }
                }
            }
            isSearching = false
        }
    }

    fun loadCategoryTracks(cat: String) {
        if (cat != "Playlists") {
            val sessionCached = SessionFeedStore.get(cat, selectedLanguages)
            if (sessionCached != null && sessionCached.isNotEmpty()) {
                searchResults = sessionCached
                if (cat == "Home") homeQuickPicks = sessionCached
                isSearching = false
                return
            }
        }
        if (cat == "Playlists") {
            selectedPlaylist = null
            if (searchQuery.isNotBlank()) {
                performSearch(searchQuery)
            }
            return
        }
        if (cat == "💎 Hi-Res FLAC") {
            val flacStations = listOf(
                YtTrack(
                    videoId = "flac_rp_main",
                    title = "Radio Paradise (Main Mix)",
                    artist = "Audiophile 16-bit / 44.1 kHz FLAC",
                    durationText = "Live Hi-Res",
                    thumbUrl = "https://upload.wikimedia.org/wikipedia/commons/7/78/Radio_Paradise_logo.png",
                    directStreamUrl = "https://stream.radioparadise.com/flac"
                ),
                YtTrack(
                    videoId = "flac_rp_mellow",
                    title = "Radio Paradise (Mellow Mix)",
                    artist = "Audiophile 16-bit / 44.1 kHz FLAC",
                    durationText = "Live Hi-Res",
                    thumbUrl = "https://upload.wikimedia.org/wikipedia/commons/7/78/Radio_Paradise_logo.png",
                    directStreamUrl = "https://stream.radioparadise.com/mellow-flac"
                ),
                YtTrack(
                    videoId = "flac_rp_rock",
                    title = "Radio Paradise (Rock Mix)",
                    artist = "Audiophile 16-bit / 44.1 kHz FLAC",
                    durationText = "Live Hi-Res",
                    thumbUrl = "https://upload.wikimedia.org/wikipedia/commons/7/78/Radio_Paradise_logo.png",
                    directStreamUrl = "https://stream.radioparadise.com/rock-flac"
                ),
                YtTrack(
                    videoId = "flac_mother_earth",
                    title = "Mother Earth Radio (Vinyl Master)",
                    artist = "Ultra HD 24-bit / 96 kHz Master FLAC",
                    durationText = "Live Master",
                    thumbUrl = "https://cdn-profiles.tunein.com/s341094/images/logoq.jpg",
                    directStreamUrl = "https://motherearth.stream:8443/motherearth"
                ),
                YtTrack(
                    videoId = "flac_jb_radio",
                    title = "JB Radio-2 (Audiophile Acoustic)",
                    artist = "FLAC 24-bit / 96 kHz Live Stream",
                    durationText = "Live Hi-Res",
                    thumbUrl = "https://cdn-profiles.tunein.com/s341094/images/logoq.jpg",
                    directStreamUrl = "http://199.189.111.30:8010/flac"
                )
            )
            searchResults = flacStations
            isSearching = false
            return
        }
        if (cat == "✨ For You") {
            scope.launch {
                val userLang = selectedLanguages.firstOrNull()?.takeIf { it.isNotBlank() } ?: "Tamil"
                val geminiQueries = GeminiRecommender.recommendMusicQueries(context, topPersonalArtists, userLang)
                val chosenQuery = geminiQueries.randomOrNull() ?: run {
                    val discoverySeeds = listOf("Melody Hits", "Radio Mix", "Unplugged", "Chill Vibes", "Acoustic Hits", "Essentials", "Top Tracks", "Latest Hits")
                    val seedVibe = discoverySeeds.random()
                    val pickedArtists = if (topPersonalArtists.isNotEmpty()) topPersonalArtists.shuffled().take(2).joinToString(" ") else "Trending"
                    "$userLang $pickedArtists $seedVibe 2026"
                }
                isSearching = true
                val freshYt = withContext(Dispatchers.IO) {
                    val collected = mutableListOf<YtTrack>()
                    collected += runCatching {
                        YtMusicClient.searchSongs(chosenQuery)
                            .filter { YtMusicClient.isPreferredLanguageTrack(it, userLang) }
                            .filterNot { YtMusicClient.isLongMixOrJukebox(it.title, it.durationText, it.artist) }
                    }.getOrDefault(emptyList())
                    if (collected.size < 25) {
                        val fallbackQueries = listOf("$userLang Top Hits 2026", "$userLang Melody Hits 2026")
                        for (fq in fallbackQueries) {
                            if (FeedCacheManager.run { collected.deduplicated() }.size >= 25) break
                            collected += runCatching {
                                JioSaavnClient.searchSongs(fq).map { s ->
                                    YtTrack(videoId = "saavn_${s.id}", title = s.title, artist = s.artist, thumbUrl = s.thumbUrl, directStreamUrl = s.streamUrl, language = s.language)
                                }
                            }.getOrDefault(emptyList())
                            collected += runCatching {
                                YtMusicClient.searchSongs(fq)
                                    .filter { YtMusicClient.isPreferredLanguageTrack(it, userLang) }
                                    .filterNot { YtMusicClient.isLongMixOrJukebox(it.title, it.durationText, it.artist) }
                            }.getOrDefault(emptyList())
                        }
                    }
                    FeedCacheManager.run { collected.deduplicated() }
                }
                if (freshYt.isNotEmpty()) {
                    val shuffled = freshYt.shuffled()
                    searchResults = shuffled
                    SessionFeedStore.put("✨ For You", selectedLanguages, shuffled)
                    isSearching = false
                } else {
                    performSearch(chosenQuery, userInitiated = false)
                }
            }
            return
        }
        val cached = OnlineMusicCache.get(context, cat)
        if (cached != null && cached.isNotEmpty()) {
            val deduped = FeedCacheManager.run { cached.deduplicated() }
            searchResults = deduped
            SessionFeedStore.put(cat, selectedLanguages, deduped)
            if (cat == "Home") homeQuickPicks = deduped
            isSearching = false
            return
        }
        val langHint = selectedLanguages.take(2).joinToString(" ")
        val query = when (cat) {
            "Home" -> {
                if ("Tamil" in selectedLanguages && "English" in selectedLanguages) "Top Tamil English Hits 2026 Anirudh"
                else if ("Tamil" in selectedLanguages) "Latest Tamil Hit Songs 2026"
                else "${selectedLanguages.firstOrNull() ?: "Tamil"} Top Hit Songs 2026"
            }
            "Top Hits" -> "Top Tamil Hit Songs 2026 Anirudh"
            "Playlists" -> "Tamil Hit Playlists 2026"
            "🎬 Videos" -> "Tamil HD Video Songs 2026 Anirudh"
            "#tamil dance", "Tamil Dance" -> "Tamil Dance Hit Songs 2026"
            "#tamil pop", "Tamil Pop" -> "Tamil Indie Pop Songs 2026"
            "#feel good", "Feel Good", "🎵 Feel Good" -> "Tamil Feel Good Melody Songs 2026"
            "#trending", "Trending" -> "Tamil Trending Viral Songs 2026"
            "Popular Artists" -> "Anirudh AR Rahman Harris Jayaraj Best Hits"
            "Kollywood" -> "Kollywood Hitlist Anirudh AR Rahman Yuvan"
            "Spotify" -> "Spotify Global Top Hits 2026 Viral"
            "☀️ Crystal Pop", "☀️ Daylight Hits" -> "$langHint Bright Pop Feel Good Songs 2026"
            "🎸 Acoustic Glass", "🎸 Acoustic" -> "$langHint Acoustic Unplugged Melody Hits"
            "🌿 Fresh Morning" -> "$langHint Fresh Morning Chill Melodies"
            "🌙 Midnight Glass" -> "$langHint Late Night Chill Slowed Melodies"
            "🌌 Lo-Fi Chill", "Lo-Fi" -> "$langHint Lo-Fi Chill Slowed Reverb"
            "🔊 Deep Bass" -> "$langHint Deep Bass Boosted EDM Hits"
            "🖤 Night Drive" -> "$langHint Night Drive Synthwave Chill Hits"
            "🔥 Mass BGM", "Tamil OST & BGM" -> "Anirudh Vikram Jailer Leo Mass BGM OST"
            "🎧 Hip-Hop & EDM" -> "Top Hip Hop EDM Party Hits 2026"
            "Tamil Hits" -> "Latest Tamil Hit Songs 2026 Anirudh"
            "English Pop" -> "Top English Pop Hits 2026"
            "Bollywood" -> "Top Bollywood Songs Arijit Singh"
            "EDM" -> "EDM Party Hits 2026"
            else -> "$cat Tamil Songs 2026"
        }
        performSearch(query, userInitiated = false)
    }

    // Initial load & refresh only when no session-cached feed exists for the active category & language
    LaunchedEffect(selectedLanguages) {
        val existing = SessionFeedStore.get(activeCategory, selectedLanguages)
        if (existing == null || existing.isEmpty()) {
            loadCategoryTracks(activeCategory)
        } else {
            searchResults = existing
            if (activeCategory == "Home") homeQuickPicks = existing
        }
    }

    // Dock tab tap returns to root
    LaunchedEffect(activity.onlineResetTrigger) {
        if (activity.onlineResetTrigger > 0) {
            searchQuery = ""
            selectedPlaylist = null
            activeCategory = "Home"
            loadCategoryTracks("Home")
        }
    }

    BackHandler(enabled = searchQuery.isNotBlank() || showSuggestions || isSearchFocused || selectedPlaylist != null) {
        if (showSuggestions || isSearchFocused) {
            showSuggestions = false
            isSearchFocused = false
            focusManager.clearFocus()
        } else if (selectedPlaylist != null) {
            selectedPlaylist = null
        } else if (searchQuery.isNotBlank()) {
            searchQuery = ""
            loadCategoryTracks(activeCategory)
        }
    }

    Box(Modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxSize()
        ) {
        // Clean, Full-Width Liquid Glass Search Bar
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                shape = RoundedCornerShape(26.dp),
                modifier = Modifier
                    .weight(1f)
                    .onFocusChanged { isSearchFocused = it.isFocused },
                placeholder = {
                    Text(
                        if (activeCategory == "Playlists") "Search Playlists or paste URL..." else "Search Songs, Artists or paste link...",
                        color = palette.textSecondary.copy(alpha = 0.7f),
                        fontSize = 14.sp
                    )
                },
                leadingIcon = {
                    IconButton(onClick = { performSearch(searchQuery, userInitiated = true) }) {
                        Icon(Icons.Rounded.Search, "Search", tint = palette.accent)
                    }
                },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = {
                            searchQuery = ""
                            selectedPlaylist = null
                            showSuggestions = false
                            focusManager.clearFocus()
                            loadCategoryTracks(activeCategory)
                        }) {
                            Icon(Icons.Rounded.Close, "Clear search", tint = palette.accent, modifier = Modifier.size(22.dp))
                        }
                    }
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { performSearch(searchQuery, userInitiated = true) }),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = palette.accent,
                    unfocusedBorderColor = if (glassEnabled && palette.isLight) Color.White.copy(alpha = 0.90f) else if (glassEnabled) Color.White.copy(alpha = 0.18f) else palette.cardBorder,
                    focusedContainerColor = if (glassEnabled && palette.isLight) Color.White.copy(alpha = 0.80f) else if (glassEnabled) Color.White.copy(alpha = 0.08f) else palette.surface,
                    unfocusedContainerColor = if (glassEnabled && palette.isLight) Color.White.copy(alpha = 0.65f) else if (glassEnabled) Color.White.copy(alpha = 0.04f) else palette.surface,
                    focusedTextColor = palette.textPrimary,
                    unfocusedTextColor = palette.textPrimary,
                ),
            )
        }



        // Category & Language Chips Row with Liquid Glass Surfaces
        LazyRow(
            Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val chipShape = RoundedCornerShape(18.dp)

            // 1. Dedicated [🏠 Home] Chip
            item(key = "home_chip") {
                val isHome = activeCategory == "Home" && searchQuery.isBlank() && selectedPlaylist == null
                Box(
                    modifier = Modifier
                        .liquidGlassSurface(
                            backdrop = null,
                            enabled = glassEnabled,
                            shape = chipShape,
                            tint = if (isHome) palette.accent.copy(alpha = if (palette.isLight) 0.20f else 0.32f) else if (palette.isLight) Color.White.copy(alpha = 0.78f) else Color.White.copy(alpha = 0.08f),
                            blurRadius = 8.dp,
                            refractionHeight = 8.dp,
                            refractionAmount = 14.dp,
                            fallbackColor = if (isHome) palette.accent else palette.surface,
                            isLight = palette.isLight,
                        )
                        .border(
                            width = if (isHome) 1.2.dp else 0.8.dp,
                            brush = if (isHome) Brush.linearGradient(listOf(palette.accent, palette.accentSecondary)) else liquidSpecularBrush(isLight = palette.isLight),
                            shape = chipShape
                        )
                        .clickable {
                            activeCategory = "Home"
                            searchQuery = ""
                            selectedPlaylist = null
                            loadCategoryTracks("Home")
                        }
                        .padding(horizontal = 14.dp, vertical = 7.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        MusicTabGlyph(MusicTabIconType.HOME, palette.accent, palette.accentSecondary, isHome)
                        Text(
                            "Home",
                            color = if (isHome) (if (!glassEnabled) palette.onAccent else if (palette.isLight) palette.accent else Color.White) else palette.textPrimary,
                            fontSize = 13.sp,
                            maxLines = 1,
                            fontWeight = if (isHome) FontWeight.Bold else FontWeight.Medium
                        )
                    }
                }
            }

            // 2. Dedicated [🔥 Top Hits] Chip
            item(key = "top_hits_chip") {
                val isTop = activeCategory == "Top Hits" && searchQuery.isBlank() && selectedPlaylist == null
                Box(
                    modifier = Modifier
                        .liquidGlassSurface(
                            backdrop = null,
                            enabled = glassEnabled,
                            shape = chipShape,
                            tint = if (isTop) palette.accent.copy(alpha = if (palette.isLight) 0.20f else 0.32f) else if (palette.isLight) Color.White.copy(alpha = 0.78f) else Color.White.copy(alpha = 0.08f),
                            blurRadius = 8.dp,
                            refractionHeight = 8.dp,
                            refractionAmount = 14.dp,
                            fallbackColor = if (isTop) palette.accent else palette.surface,
                            isLight = palette.isLight,
                        )
                        .border(
                            width = if (isTop) 1.2.dp else 0.8.dp,
                            brush = if (isTop) Brush.linearGradient(listOf(palette.accent, palette.accentSecondary)) else liquidSpecularBrush(isLight = palette.isLight),
                            shape = chipShape
                        )
                        .clickable {
                            activeCategory = "Top Hits"
                            searchQuery = ""
                            selectedPlaylist = null
                            loadCategoryTracks("Top Hits")
                        }
                        .padding(horizontal = 14.dp, vertical = 7.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        MusicTabGlyph(MusicTabIconType.TOP_HITS, Color(0xFFFF5722), Color(0xFFFFB300), isTop)
                        Text(
                            "Top Hits",
                            color = if (isTop) (if (!glassEnabled) palette.onAccent else if (palette.isLight) palette.accent else Color.White) else palette.textPrimary,
                            fontSize = 13.sp,
                            maxLines = 1,
                            fontWeight = if (isTop) FontWeight.Bold else FontWeight.Medium
                        )
                    }
                }
            }

            // 3. Dedicated [📁 Playlists] Chip
            item(key = "playlists_chip") {
                val isPlaylists = activeCategory == "Playlists" && selectedPlaylist == null
                Box(
                    modifier = Modifier
                        .liquidGlassSurface(
                            backdrop = null,
                            enabled = glassEnabled,
                            shape = chipShape,
                            tint = if (isPlaylists) palette.accent.copy(alpha = if (palette.isLight) 0.20f else 0.32f) else if (palette.isLight) Color.White.copy(alpha = 0.78f) else Color.White.copy(alpha = 0.08f),
                            blurRadius = 8.dp,
                            refractionHeight = 8.dp,
                            refractionAmount = 14.dp,
                            fallbackColor = if (isPlaylists) palette.accent else palette.surface,
                            isLight = palette.isLight,
                        )
                        .border(
                            width = if (isPlaylists) 1.2.dp else 0.8.dp,
                            brush = if (isPlaylists) Brush.linearGradient(listOf(palette.accent, palette.accentSecondary)) else liquidSpecularBrush(isLight = palette.isLight),
                            shape = chipShape
                        )
                        .clickable {
                            if (activeCategory == "Playlists") {
                                activeCategory = "Home"
                                if (searchQuery.isNotBlank()) performSearch(searchQuery) else loadCategoryTracks("Home")
                            } else {
                                activeCategory = "Playlists"
                                selectedPlaylist = null
                                if (searchQuery.isNotBlank() && searchedPlaylists.isEmpty()) {
                                    performSearch(searchQuery)
                                }
                            }
                        }
                        .padding(horizontal = 14.dp, vertical = 7.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        MusicTabGlyph(MusicTabIconType.PLAYLISTS, Color(0xFF8B5CF6), Color(0xFFC4B5FD), isPlaylists)
                        Text(
                            "Playlists",
                            color = if (isPlaylists) (if (!glassEnabled) palette.onAccent else if (palette.isLight) palette.accent else Color.White) else palette.textPrimary,
                            fontSize = 13.sp,
                            maxLines = 1,
                            fontWeight = if (isPlaylists) FontWeight.Bold else FontWeight.Medium
                        )
                    }
                }
            }

            // 4. Theme-Aware & Personalized Category Chips
            items(categories, key = { it }) { cat ->
                val isSelected = activeCategory == cat && searchQuery.isBlank() && selectedPlaylist == null
                val chipSrc = remember { MutableInteractionSource() }
                Box(
                    modifier = Modifier
                        .liquidGlassSurface(
                            backdrop = null,
                            enabled = glassEnabled,
                            shape = chipShape,
                            tint = if (isSelected) palette.accent.copy(alpha = if (palette.isLight) 0.20f else 0.32f) else if (palette.isLight) Color.White.copy(alpha = 0.78f) else Color.White.copy(alpha = 0.08f),
                            blurRadius = 8.dp,
                            refractionHeight = 8.dp,
                            refractionAmount = 14.dp,
                            fallbackColor = if (isSelected) palette.accent else palette.surface,
                            isLight = palette.isLight,
                        )
                        .border(
                            width = if (isSelected) 1.2.dp else 0.8.dp,
                            brush = if (isSelected) Brush.linearGradient(listOf(palette.accent, palette.accentSecondary)) else liquidSpecularBrush(isLight = palette.isLight),
                            shape = chipShape
                        )
                        .clickable(interactionSource = chipSrc, indication = null) {
                            if (cat == "🎬 Videos") {
                                activity.openBrowser("https://m.youtube.com", "YouTube")
                            } else {
                                activeCategory = cat
                                searchQuery = ""
                                selectedPlaylist = null
                                loadCategoryTracks(cat)
                            }
                        }
                        .padding(horizontal = 14.dp, vertical = 7.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        val (catType, catPrimary, catSecondary) = musicTabIconSpec(cat, palette.accent, palette.accentSecondary)
                        MusicTabGlyph(catType, catPrimary, catSecondary, isSelected)
                        Text(
                            musicTabDisplayLabel(cat),
                            color = if (isSelected) (if (!glassEnabled) palette.onAccent else if (palette.isLight) palette.accent else Color.White) else palette.textPrimary,
                            fontSize = 13.sp,
                            maxLines = 1,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium
                        )
                    }
                }
            }

            // 5. Clean Universal [🌐 Languages ▾] Chip (At the end)
            item(key = "lang_filter") {
                Box(
                    modifier = Modifier
                        .liquidGlassSurface(
                            backdrop = null,
                            enabled = glassEnabled,
                            shape = chipShape,
                            tint = palette.accent.copy(alpha = 0.16f),
                            blurRadius = 8.dp,
                            fallbackColor = palette.surface,
                        )
                        .border(1.dp, palette.accent.copy(alpha = 0.5f), chipShape)
                        .clickable { showLanguageModal = true }
                        .padding(horizontal = 12.dp, vertical = 7.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        MusicTabGlyph(MusicTabIconType.LANGUAGES, palette.accent, palette.accentSecondary, false)
                        Text(
                            "Languages ▾",
                            color = palette.accent,
                            fontSize = 13.sp,
                            maxLines = 1,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }

            // MICA Jam — Listen Together Chip
            item(key = "ms_jam_chip") {
                val jamState by JamSyncController.sessionState.collectAsState()
                val isJamActive = jamState.role != JamRole.NONE && jamState.isConnected
                Box(
                    modifier = Modifier
                        .liquidGlassSurface(
                            backdrop = null,
                            enabled = glassEnabled,
                            shape = chipShape,
                            tint = if (isJamActive) Color(0xFF10B981).copy(alpha = 0.2f) else palette.accent.copy(alpha = 0.16f),
                            blurRadius = 8.dp,
                            fallbackColor = palette.surface,
                        )
                        .border(1.dp, if (isJamActive) Color(0xFF10B981) else palette.accent.copy(alpha = 0.5f), chipShape)
                        .clickable { showJamDialog = true }
                        .padding(horizontal = 12.dp, vertical = 7.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.SpeakerGroup,
                            contentDescription = null,
                            tint = if (isJamActive) Color(0xFF10B981) else palette.accent,
                            modifier = Modifier.size(15.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            if (isJamActive) "Jam: ${jamState.roomCode}" else "MICA JAM",
                            color = if (isJamActive) Color(0xFF10B981) else palette.accent,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }

            // 6. Google Account Status Chip (At the end)
            item(key = "google_auth") {
                Box(
                    modifier = Modifier
                        .liquidGlassSurface(
                            backdrop = null,
                            enabled = glassEnabled,
                            shape = chipShape,
                            tint = if (googleSignedIn) palette.accent.copy(alpha = 0.20f) else if (palette.isLight) Color.White.copy(alpha = 0.70f) else Color.White.copy(alpha = 0.08f),
                            blurRadius = 8.dp,
                            fallbackColor = palette.surface,
                        )
                        .border(
                            1.dp,
                            if (googleSignedIn) palette.accent.copy(alpha = 0.5f) else Color.White.copy(alpha = 0.15f),
                            chipShape
                        )
                        .clickable {
                            if (googleSignedIn) {
                                showGoogleSignOutConfirm = true
                            } else {
                                showGoogleAuthModal = true
                            }
                        }
                        .padding(horizontal = 12.dp, vertical = 7.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            if (googleSignedIn) "👤 Google: Active" else "👤 Google Sign In",
                            color = if (googleSignedIn) palette.accent else palette.textPrimary,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }

            // 7. [⬇️ Downloads] Chip (At the end)
            item(key = "downloads_chip") {
                Box(
                    modifier = Modifier
                        .liquidGlassSurface(
                            backdrop = null,
                            enabled = glassEnabled,
                            shape = chipShape,
                            tint = if (palette.isLight) Color.White.copy(alpha = 0.70f) else Color.White.copy(alpha = 0.08f),
                            blurRadius = 8.dp,
                            fallbackColor = palette.surface,
                        )
                        .border(1.dp, Color.White.copy(alpha = 0.15f), chipShape)
                        .clickable { onNavigateToTab("Library") }
                        .padding(horizontal = 12.dp, vertical = 7.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("⬇️ ", fontSize = 12.sp)
                        Text(
                            "Downloads",
                            color = palette.textPrimary,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }

        // Loading or Results
        if (isSearching && searchResults.isEmpty() && searchedPlaylists.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(bottom = bottomPadding), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(
                        color = palette.accent,
                        modifier = Modifier.size(36.dp),
                        strokeWidth = 3.dp
                    )
                    Spacer(Modifier.height(14.dp))
                    Text(
                        "Connecting to Online Music...",
                        color = palette.textSecondary,
                        fontSize = 13.sp
                    )
                }
            }
        } else {
            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, top = 8.dp, end = 16.dp, bottom = bottomPadding),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (selectedPlaylist != null) {
                    // Dedicated Playlist Detail View
                    val playlist = selectedPlaylist!!
                    item(key = "playlist_detail_header") {
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .padding(vertical = 6.dp)
                        ) {
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                IconButton(onClick = { selectedPlaylist = null }) {
                                    Icon(Icons.Rounded.ArrowBack, "Back", tint = palette.textPrimary)
                                }
                                Spacer(Modifier.width(4.dp))
                                Text("Featured Playlist", color = palette.textSecondary, fontSize = 13.sp)
                            }

                            Spacer(Modifier.height(6.dp))

                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                val bmp = rememberRemoteBitmap(playlist.coverUrl)
                                val coverShape = RoundedCornerShape(16.dp)
                                Box(
                                    Modifier
                                        .size(108.dp)
                                        .clip(coverShape)
                                        .background(Color(0xFF1E293B))
                                        .border(1.2.dp, liquidSpecularBrush(), coverShape),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (bmp != null) {
                                        Image(bmp.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                                    } else {
                                        Icon(Icons.Rounded.QueueMusic, null, tint = palette.accent, modifier = Modifier.size(44.dp))
                                    }
                                }

                                Spacer(Modifier.width(14.dp))

                                Column(Modifier.weight(1f)) {
                                    Text(
                                        playlist.title,
                                        color = palette.textPrimary,
                                        fontSize = 18.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        playlist.subtitle,
                                        color = palette.textSecondary,
                                        fontSize = 12.5.sp,
                                        maxLines = 1
                                    )
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        "${if (playlistTracks.isNotEmpty()) playlistTracks.size else playlist.songCount.coerceAtLeast(1)} Tracks • 320kbps High Fidelity",
                                        color = palette.accent,
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }

                            Spacer(Modifier.height(12.dp))

                            Button(
                                onClick = { playAllPlaylist(playlistTracks) },
                                colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = palette.onAccent),
                                shape = RoundedCornerShape(24.dp),
                                modifier = Modifier.fillMaxWidth().height(46.dp)
                            ) {
                                Icon(Icons.Rounded.PlayArrow, null, tint = palette.onAccent, modifier = Modifier.size(22.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Play All (${playlistTracks.size} Tracks)", color = palette.onAccent, fontSize = 14.5.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }

                    if (isLoadingPlaylistTracks) {
                        item(key = "playlist_loading") {
                            Box(
                                Modifier.fillMaxWidth().height(180.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                CircularProgressIndicator(color = palette.accent, modifier = Modifier.size(32.dp))
                            }
                        }
                    } else {
                        items(playlistTracks, key = { it.videoId }) { track ->
                            val dlProgress = activeDownloads[track.videoId]
                            val isPlaying = playerState.playing && playerState.item?.title == track.title
                            OnlineTrackRow(
                                track = track,
                                palette = palette,
                                glassEnabled = glassEnabled,
                                isLoading = loadingTrackId == track.videoId,
                                isDownloading = dlProgress != null && !dlProgress.isComplete && !dlProgress.isFailed,
                                isDlComplete = dlProgress?.isComplete == true || AudioDownloadManager.isDownloaded(track.title, track.artist),
                                dlProgress = dlProgress?.progress ?: 0f,
                                isPlaying = isPlaying,
                                onPlay = { playTrack(track, playlistTracks) },
                                onDownload = {
                                    AudioDownloadManager.downloadSong(context, scope, track.videoId, track.title, track.artist, track.thumbUrl)
                                }
                            )
                        }
                    }
                } else if (activeCategory == "Playlists") {
                    val playlistsToShow = if (searchQuery.isNotBlank() && searchedPlaylists.isNotEmpty()) searchedPlaylists else YtMusicClient.getCuratedPlaylists()
                    item(key = "curated_playlists_hdr") {
                        Column(Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 4.dp)) {
                            Text("Curated Collections & Playlists", color = palette.textSecondary, fontSize = 12.sp)
                            Spacer(Modifier.height(2.dp))
                            Text(
                                if (searchQuery.isNotBlank()) "Playlist Results for \"$searchQuery\"" else "Featured Playlists",
                                color = palette.textPrimary,
                                fontSize = 20.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                    items(playlistsToShow, key = { it.title + it.listId }) { playlist ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .background(if (glassEnabled && palette.isLight) Color.White.copy(alpha = 0.72f) else if (glassEnabled) Color.White.copy(alpha = 0.05f) else palette.surface)
                                .border(0.8.dp, if (glassEnabled && palette.isLight) Color.White.copy(alpha = 0.92f) else if (glassEnabled) Color.White.copy(alpha = 0.10f) else palette.cardBorder, RoundedCornerShape(16.dp))
                                .clickable {
                                    openPlaylist(playlist)
                                }
                                .padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val bmp = rememberRemoteBitmap(playlist.coverUrl)
                            Box(
                                Modifier
                                    .size(60.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (palette.isLight) Color(0xFFE0F2FE) else Color(0xFF222B38)),
                                contentAlignment = Alignment.Center
                            ) {
                                if (bmp != null) {
                                    Image(bmp.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                                } else {
                                    Icon(Icons.Rounded.QueueMusic, null, tint = palette.accent, modifier = Modifier.size(28.dp))
                                }
                            }
                            Spacer(Modifier.width(14.dp))
                            Column(Modifier.weight(1f)) {
                                Text(playlist.title, color = palette.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                                Spacer(Modifier.height(2.dp))
                                Text(playlist.subtitle, color = palette.textSecondary, fontSize = 12.sp)
                            }
                            Icon(Icons.Rounded.ChevronRight, null, tint = palette.textSecondary, modifier = Modifier.size(20.dp))
                        }
                    }
                } else if (activeCategory == "Top Hits" && searchQuery.isBlank() && searchResults.isNotEmpty()) {
                    // Dedicated Top 50 Chartbusters Leaderboard (#1 - #50)
                    item(key = "top_hits_hdr") {
                        Row(
                            Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text("🔥 Top 50 Chartbusters", color = palette.textPrimary, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                                Text("Global trending hits & live ranks", color = palette.textSecondary, fontSize = 12.sp)
                            }
                            IconButton(onClick = { loadCategoryTracks("Top Hits") }) {
                                Icon(Icons.Rounded.Refresh, "Refresh charts", tint = palette.accent)
                            }
                        }
                    }

                    itemsIndexed(searchResults, key = { idx, trk -> "top_chart_${idx}_${trk.videoId}" }) { index, track ->
                        val rank = index + 1
                        val dlProgress = activeDownloads[track.videoId]
                        val isPlaying = playerState.playing && playerState.item?.title == track.title
                        val rankColor = when (rank) {
                            1 -> Color(0xFFFFD700) // Gold
                            2 -> Color(0xFFC0C0C0) // Silver
                            3 -> Color(0xFFCD7F32) // Bronze
                            else -> palette.accent.copy(alpha = 0.75f)
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            // Rank Badge Number
                            Box(
                                modifier = Modifier
                                    .width(36.dp)
                                    .padding(end = 4.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "#$rank",
                                    color = rankColor,
                                    fontSize = if (rank in 1..9) 15.sp else 13.sp,
                                    fontWeight = FontWeight.Black
                                )
                            }
                            Box(Modifier.weight(1f)) {
                                OnlineTrackRow(
                                    track = track,
                                    palette = palette,
                                    glassEnabled = glassEnabled,
                                    isLoading = loadingTrackId == track.videoId,
                                    isDownloading = dlProgress != null && !dlProgress.isComplete && !dlProgress.isFailed,
                                    isDlComplete = dlProgress?.isComplete == true || AudioDownloadManager.isDownloaded(track.title, track.artist),
                                    dlProgress = dlProgress?.progress ?: 0f,
                                    isPlaying = isPlaying,
                                    onPlay = { playTrack(track, searchResults) },
                                    onDownload = {
                                        AudioDownloadManager.downloadSong(context, scope, track.videoId, track.title, track.artist, track.thumbUrl)
                                    }
                                )
                            }
                        }
                    }
                } else if (activeCategory == "Home" && searchQuery.isBlank() && homeQuickPicks.isNotEmpty()) {
                    // Section 1: "Quick Picks"
                    item(key = "home_start_listening_hdr") {
                        Column(Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 4.dp)) {
                            Text("Quick Picks", color = palette.textPrimary, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                        }
                    }

                    val topPicks = homeQuickPicks.take(8)
                    items(topPicks, key = { "pick_${it.videoId}" }) { track ->
                        val dlProgress = activeDownloads[track.videoId]
                        val isPlaying = playerState.playing && playerState.item?.title == track.title
                        OnlineTrackRow(
                            track = track,
                            palette = palette,
                            glassEnabled = glassEnabled,
                            isLoading = loadingTrackId == track.videoId,
                            isDownloading = dlProgress != null && !dlProgress.isComplete && !dlProgress.isFailed,
                            isDlComplete = dlProgress?.isComplete == true || AudioDownloadManager.isDownloaded(track.title, track.artist),
                            dlProgress = dlProgress?.progress ?: 0f,
                            isPlaying = isPlaying,
                            onPlay = { playTrack(track, homeQuickPicks) },
                            onDownload = {
                                AudioDownloadManager.downloadSong(context, scope, track.videoId, track.title, track.artist, track.thumbUrl)
                            }
                        )
                    }

                    // Section 2: "Popular Artists" (Real portrait headshots)
                    item(key = "home_popular_artists_hdr") {
                        Column(Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 8.dp)) {
                            Text("Popular Artists", color = palette.textPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    item(key = "home_popular_artists_row") {
                        LazyRow(
                            Modifier.fillMaxWidth(),
                            contentPadding = PaddingValues(horizontal = 2.dp),
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            items(YtMusicClient.getPopularArtists(), key = { it.name }) { artist ->
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    modifier = Modifier
                                        .width(96.dp)
                                        .clickable {
                                            userSelectedSuggestion = true
                                            showSuggestions = false
                                            isSearchFocused = false
                                            searchQuery = artist.searchQuery
                                            performSearch(artist.searchQuery)
                                        }
                                ) {
                                    val bmp = rememberRemoteBitmap(artist.avatarUrl)
                                    Box(
                                        Modifier
                                            .size(80.dp)
                                            .clip(CircleShape)
                                            .background(Color(0xFF222B38))
                                            .border(1.5.dp, palette.accent.copy(alpha = 0.5f), CircleShape),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        if (bmp != null) {
                                            Image(bmp.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                                        } else {
                                            Icon(Icons.Rounded.AccountCircle, null, tint = palette.accent, modifier = Modifier.size(36.dp))
                                        }
                                    }
                                    Spacer(Modifier.height(6.dp))
                                    Text(artist.name, color = palette.textPrimary, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(artist.subtitle, color = palette.textSecondary, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }

                    // Section 3: "Featured Playlists Carousel"
                    item(key = "home_playlists_carousel_hdr") {
                        Column(Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 8.dp)) {
                            Text("Featured Playlists & Collections", color = palette.textPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    item(key = "home_playlists_carousel_row") {
                        LazyRow(
                            Modifier.fillMaxWidth(),
                            contentPadding = PaddingValues(horizontal = 2.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            items(YtMusicClient.getCuratedPlaylists(), key = { it.listId + it.title }) { playlist ->
                                Column(
                                    modifier = Modifier
                                        .width(136.dp)
                                        .clickable {
                                            openPlaylist(playlist)
                                        }
                                ) {
                                    val bmp = rememberRemoteBitmap(playlist.coverUrl)
                                    val plShape = RoundedCornerShape(16.dp)
                                    Box(
                                        Modifier
                                            .size(136.dp)
                                            .clip(plShape)
                                            .background(Color(0xFF222B38))
                                            .border(1.dp, liquidSpecularBrush(), plShape),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        if (bmp != null) {
                                            Image(bmp.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                                        } else {
                                            Icon(Icons.Rounded.QueueMusic, null, tint = palette.accent, modifier = Modifier.size(36.dp))
                                        }
                                    }
                                    Spacer(Modifier.height(6.dp))
                                    Text(playlist.title, color = palette.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(playlist.subtitle, color = palette.textSecondary, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }

                    // Section 4: "Trending Hits" (Remaining 20+ songs)
                    item(key = "home_trending_hdr") {
                        Column(Modifier.fillMaxWidth().padding(top = 18.dp, bottom = 8.dp)) {
                            Text("Trending & Recommended Hits", color = palette.textPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    val remaining = searchResults.drop(8)
                    items(remaining, key = { it.videoId }) { track ->
                        val dlProgress = activeDownloads[track.videoId]
                        val isPlaying = playerState.playing && playerState.item?.title == track.title
                        OnlineTrackRow(
                            track = track,
                            palette = palette,
                            glassEnabled = glassEnabled,
                            isLoading = loadingTrackId == track.videoId,
                            isDownloading = dlProgress != null && !dlProgress.isComplete && !dlProgress.isFailed,
                            isDlComplete = dlProgress?.isComplete == true || AudioDownloadManager.isDownloaded(track.title, track.artist),
                            dlProgress = dlProgress?.progress ?: 0f,
                            isPlaying = isPlaying,
                            onPlay = { playTrack(track, searchResults) },
                            onDownload = {
                                AudioDownloadManager.downloadSong(context, scope, track.videoId, track.title, track.artist, track.thumbUrl)
                            }
                        )
                    }

                    // Section 5: "Popular albums and singles"
                    item(key = "home_popular_albums_hdr") {
                        Column(Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 8.dp)) {
                            Text("Popular albums and singles", color = palette.textPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    item(key = "home_popular_albums_row") {
                        LazyRow(
                            Modifier.fillMaxWidth(),
                            contentPadding = PaddingValues(horizontal = 2.dp),
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            items(YtMusicClient.getPopularAlbums(), key = { it.title + it.artist }) { album ->
                                Column(
                                    modifier = Modifier
                                        .width(130.dp)
                                        .clickable {
                                            userSelectedSuggestion = true
                                            showSuggestions = false
                                            isSearchFocused = false
                                            searchQuery = album.searchQuery
                                            performSearch(album.searchQuery)
                                        }
                                ) {
                                    val bmp = rememberRemoteBitmap(album.coverUrl)
                                    Box(
                                        Modifier
                                            .size(130.dp)
                                            .clip(RoundedCornerShape(16.dp))
                                            .background(Color(0xFF222B38))
                                            .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(16.dp)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        if (bmp != null) {
                                            Image(bmp.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                                        } else {
                                            Icon(Icons.Rounded.Album, null, tint = palette.accent, modifier = Modifier.size(40.dp))
                                        }
                                    }
                                    Spacer(Modifier.height(6.dp))
                                    Text(album.title, color = palette.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(album.artist, color = palette.textSecondary, fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                } else {
                    // Category / Search Results List
                    if (activeCategory == "✨ For You" && searchQuery.isBlank()) {
                        item(key = "for_you_hdr") {
                            Row(
                                Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column {
                                    Text("For You", color = palette.textPrimary, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                                    Text("Fresh mix based on your listening", color = palette.textSecondary, fontSize = 12.sp)
                                }
                                IconButton(onClick = { loadCategoryTracks("✨ For You") }) {
                                    Icon(Icons.Rounded.Refresh, "Refresh", tint = palette.accent, modifier = Modifier.size(22.dp))
                                }
                            }
                        }
                    }
                    if (searchQuery.isNotBlank()) {
                        item(key = "search_active_hdr") {
                            Row(
                                Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    "Results for \"$searchQuery\"",
                                    color = palette.textPrimary,
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false).padding(end = 8.dp)
                                )
                                AssistChip(
                                    onClick = {
                                        searchQuery = ""
                                        selectedPlaylist = null
                                        loadCategoryTracks(activeCategory)
                                    },
                                    label = {
                                        Text(
                                            "Clear ✕",
                                            color = palette.accent,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    },
                                    colors = AssistChipDefaults.assistChipColors(containerColor = palette.accent.copy(alpha = 0.12f)),
                                    border = BorderStroke(1.dp, palette.accent.copy(alpha = 0.35f)),
                                    modifier = Modifier.wrapContentWidth()
                                )
                            }
                        }
                    }
                    items(searchResults, key = { it.videoId }) { track ->
                        val dlProgress = activeDownloads[track.videoId]
                        val isPlaying = playerState.playing && playerState.item?.title == track.title
                        OnlineTrackRow(
                            track = track,
                            palette = palette,
                            glassEnabled = glassEnabled,
                            isLoading = loadingTrackId == track.videoId,
                            isDownloading = dlProgress != null && !dlProgress.isComplete && !dlProgress.isFailed,
                            isDlComplete = dlProgress?.isComplete == true || AudioDownloadManager.isDownloaded(track.title, track.artist),
                            dlProgress = dlProgress?.progress ?: 0f,
                            isPlaying = isPlaying,
                            onPlay = { playTrack(track, searchResults) },
                            onDownload = {
                                AudioDownloadManager.downloadSong(context, scope, track.videoId, track.title, track.artist, track.thumbUrl)
                            }
                        )
                    }
                }
            }
        }
    }

    // Floating Random Pick Dice FAB (Matching Screenshot_20261121_105558.jpg)
    // Positioned in the bottom-right corner, directly above mini-player
    val miniPlayerActive = playerState.item != null
    val diceOffsetBottom = bottomPadding + (if (miniPlayerActive) 70.dp else 10.dp)

    Box(
        modifier = Modifier
            .align(Alignment.BottomEnd)
            .padding(end = 20.dp, bottom = diceOffsetBottom)
    ) {
        val diceBg = if (palette.isLight) {
            Brush.linearGradient(listOf(Color(0xF0FFFFFF), Color(0xD9E2E8F0)))
        } else {
            Brush.linearGradient(listOf(Color(0xD91E293B), Color(0xB30F172A)))
        }
        val diceBorder = if (palette.isLight) Color(0x603B82F6) else Color(0x6060A5FA)
        val diceIconTint = if (palette.isLight) Color(0xFF1D4ED8) else Color(0xFF93C5FD)

        Box(
            modifier = Modifier
                .size(54.dp)
                .clip(CircleShape)
                .background(diceBg)
                .border(1.5.dp, diceBorder, CircleShape)
                .clickable {
                    val hits = FeedCacheManager.cachedTopHits.value.ifEmpty { FeedCacheManager.defaultCuratedHits() }
                    if (hits.isNotEmpty()) {
                        val randomPick = hits.random()
                        playTrack(randomPick, hits)
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_dice_random),
                contentDescription = "Random Pick / Surprise Me",
                tint = diceIconTint,
                modifier = Modifier.size(28.dp)
            )
        }
    }
}

    // Language Selector Modal BottomSheet
    if (showLanguageModal) {
        ModalBottomSheet(
            onDismissRequest = { showLanguageModal = false },
            containerColor = if (palette.isLight) Color(0xF8F8FBFF) else if (glassEnabled) Color(0xF0121A28) else palette.surface,
            contentColor = palette.textPrimary,
            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 12.dp)
            ) {
                Text(
                    "Preferred Music Languages",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = palette.textPrimary
                )
                Text(
                    "Select the languages you want to appear in your trending feed.",
                    fontSize = 13.sp,
                    color = palette.textSecondary,
                    modifier = Modifier.padding(top = 4.dp, bottom = 16.dp)
                )

                availableLanguages.forEach { lang ->
                    val isChecked = lang in selectedLanguages
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable {
                                val updated = if (isChecked) {
                                    if (selectedLanguages.size > 1) selectedLanguages - lang else selectedLanguages
                                } else {
                                    selectedLanguages + lang
                                }
                                selectedLanguages = updated
                                Store.prefs(context).edit().putStringSet("online_languages_v1", updated).apply()
                                loadCategoryTracks(activeCategory)
                            }
                            .padding(vertical = 12.dp, horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            lang,
                            fontSize = 15.sp,
                            fontWeight = if (isChecked) FontWeight.SemiBold else FontWeight.Normal,
                            color = palette.textPrimary,
                            modifier = Modifier.weight(1f)
                        )
                        Checkbox(
                            checked = isChecked,
                            onCheckedChange = null,
                            colors = CheckboxDefaults.colors(
                                checkedColor = palette.accent,
                                checkmarkColor = palette.onAccent
                            )
                        )
                    }
                }

                Spacer(Modifier.height(16.dp))
                Button(
                    onClick = {
                        showLanguageModal = false
                    },
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = palette.onAccent),
                    shape = RoundedCornerShape(24.dp)
                ) {
                    Text("Done", fontWeight = FontWeight.Bold, color = palette.onAccent)
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }

    if (showJamDialog) {
        JamSyncDialog(
            service = service,
            onDismiss = { showJamDialog = false }
        )
    }

    if (showGoogleAuthModal) {
        GoogleAuthDialog(
            onDismiss = { showGoogleAuthModal = false },
            onAuthSuccess = {
                googleSignedIn = true
                showGoogleAuthModal = false
                loadCategoryTracks(activeCategory)
            }
        )
    }

    if (showGoogleSignOutConfirm) {
        LiquidGlassAlertDialog(
            onDismissRequest = { showGoogleSignOutConfirm = false },
            title = { Text("Google Account", fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    "You are currently signed in with Google. Signing out will switch YouTube Music back to high-speed guest mode.",
                    fontSize = 14.sp
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    YtMusicClient.setGoogleAuthCookies(context, null)
                    googleSignedIn = false
                    showGoogleSignOutConfirm = false
                    Toast.makeText(context, "Signed out of Google", Toast.LENGTH_SHORT).show()
                    loadCategoryTracks(activeCategory)
                }) {
                    Text("Sign Out", color = Color(0xFFE53935), fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showGoogleSignOutConfirm = false }) {
                    Text("Cancel", color = palette.textPrimary)
                }
            },
        )
    }
}

@Composable
private fun OnlineTrackRow(
    track: YtTrack,
    palette: AppPalette,
    glassEnabled: Boolean,
    isLoading: Boolean,
    isDownloading: Boolean = false,
    isDlComplete: Boolean = false,
    dlProgress: Float = 0f,
    isPlaying: Boolean = false,
    onPlay: () -> Unit,
    onDownload: () -> Unit = {},
) {
    val rowBg = when {
        glassEnabled && palette.isLight -> Color.White.copy(alpha = 0.72f)
        glassEnabled -> Color.White.copy(alpha = 0.05f)
        else -> palette.surface
    }
    val rowBorder = when {
        glassEnabled && palette.isLight -> Color.White.copy(alpha = 0.92f)
        glassEnabled -> Color.White.copy(alpha = 0.10f)
        else -> palette.cardBorder
    }
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(rowBg)
            .border(0.8.dp, rowBorder, RoundedCornerShape(16.dp))
            .clickable { onPlay() }
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val bmp = rememberRemoteBitmap(track.thumbUrl)
        Box(
            Modifier
                .size(54.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(if (palette.isLight) Color(0xFFE0F2FE) else Color(0xFF222B38)),
            contentAlignment = Alignment.Center
        ) {
            if (bmp != null) {
                Image(bmp.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            } else {
                Icon(Icons.Rounded.MusicNote, null, tint = palette.accent, modifier = Modifier.size(24.dp))
            }
            if (isLoading) {
                Box(
                    Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f)),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(color = Color.White, modifier = Modifier.size(24.dp), strokeWidth = 2.5.dp)
                }
            }
        }

        Spacer(Modifier.width(12.dp))

        Column(Modifier.weight(1f)) {
            Text(
                track.title,
                color = if (isPlaying) palette.accent else palette.textPrimary,
                fontSize = 14.5.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(2.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    track.artist,
                    color = palette.textSecondary,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (track.durationText.isNotBlank()) {
                    Text(" • ${track.durationText}", color = palette.textSecondary.copy(alpha = 0.7f), fontSize = 11.5.sp)
                }
            }
        }

        // Circular Liquid Glass Play Action Button
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(CircleShape)
                .background(
                    when {
                        isPlaying -> palette.accent
                        palette.isLight -> Color.White.copy(alpha = 0.90f)
                        else -> Color.White.copy(alpha = 0.08f)
                    }
                )
                .border(
                    width = 0.9.dp,
                    color = if (isPlaying) palette.accent else if (palette.isLight) palette.accent.copy(alpha = 0.25f) else Color.White.copy(alpha = 0.18f),
                    shape = CircleShape
                )
                .clickable { onPlay() },
            contentAlignment = Alignment.Center
        ) {
            if (isLoading) {
                CircularProgressIndicator(
                    color = palette.accent,
                    modifier = Modifier.size(20.dp),
                    strokeWidth = 2.dp
                )
            } else if (isPlaying) {
                PlayingAudioWaveBars(
                    modifier = Modifier.size(18.dp),
                    barCount = 4,
                    color = palette.onAccent,
                    isAnimating = true
                )
            } else {
                Icon(
                    Icons.Rounded.PlayArrow,
                    contentDescription = "Play song",
                    tint = if (palette.isLight) palette.accent else Color.White,
                    modifier = Modifier.size(22.dp)
                )
            }
        }
    }
}

@Composable
fun PlayingAudioWaveBars(
    modifier: Modifier = Modifier,
    barCount: Int = 4,
    color: Color = Color.White,
    isAnimating: Boolean = true
) {
    val infiniteTransition = rememberInfiniteTransition(label = "waveBars")
    val animValues = List(barCount) { index ->
        val duration = remember(index) { 550 + (index * 130) }
        val minH = 0.25f
        val maxH = when (index % 4) {
            0 -> 0.95f
            1 -> 0.60f
            2 -> 1.00f
            else -> 0.75f
        }
        if (isAnimating) {
            infiniteTransition.animateFloat(
                initialValue = minH,
                targetValue = maxH,
                animationSpec = infiniteRepeatable(
                    animation = tween(durationMillis = duration, easing = FastOutSlowInEasing),
                    repeatMode = RepeatMode.Reverse
                ),
                label = "bar_$index"
            )
        } else {
            remember { mutableFloatStateOf(minH) }
        }
    }

    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        animValues.forEach { anim ->
            Box(
                modifier = Modifier
                    .width(2.5.dp)
                    .fillMaxHeight(anim.value)
                    .clip(RoundedCornerShape(2.dp))
                    .background(color)
            )
        }
    }
}

internal enum class MusicTabIconType {
    HOME,
    TOP_HITS,
    PLAYLISTS,
    FOR_YOU,
    VIDEOS,
    FLAC,
    FEEL_GOOD,
    BGM_OST,
    ACOUSTIC,
    LANGUAGES,
    DEFAULT,
}

internal fun musicTabDisplayLabel(rawCategory: String): String =
    rawCategory.replace(Regex("""^[^\p{L}\p{N}#]+"""), "").trim().ifBlank { rawCategory }

internal fun musicTabIconTypeFor(category: String): MusicTabIconType = when {
    category.equals("Home", ignoreCase = true) -> MusicTabIconType.HOME
    category.contains("Top Hits", ignoreCase = true) || category.contains("Trending", ignoreCase = true) -> MusicTabIconType.TOP_HITS
    category.contains("Playlist", ignoreCase = true) -> MusicTabIconType.PLAYLISTS
    category.contains("For You", ignoreCase = true) -> MusicTabIconType.FOR_YOU
    category.contains("Videos", ignoreCase = true) -> MusicTabIconType.VIDEOS
    category.contains("FLAC", ignoreCase = true) -> MusicTabIconType.FLAC
    category.contains("Feel Good", ignoreCase = true) -> MusicTabIconType.FEEL_GOOD
    category.contains("BGM", ignoreCase = true) || category.contains("OST", ignoreCase = true) -> MusicTabIconType.BGM_OST
    category.contains("Acoustic", ignoreCase = true) -> MusicTabIconType.ACOUSTIC
    category.contains("Language", ignoreCase = true) -> MusicTabIconType.LANGUAGES
    else -> MusicTabIconType.DEFAULT
}

private fun musicTabIconSpec(category: String, defaultPrimary: Color, defaultSecondary: Color): Triple<MusicTabIconType, Color, Color> =
    when (val type = musicTabIconTypeFor(category)) {
        MusicTabIconType.FOR_YOU -> Triple(type, Color(0xFFEC4899), Color(0xFFF9A8D4))
        MusicTabIconType.VIDEOS -> Triple(type, Color(0xFFEF4444), Color(0xFFFCA5A5))
        MusicTabIconType.FLAC -> Triple(type, Color(0xFF0EA5E9), Color(0xFF7DD3FC))
        MusicTabIconType.FEEL_GOOD -> Triple(type, Color(0xFF10B981), Color(0xFF6EE7B7))
        MusicTabIconType.BGM_OST -> Triple(type, Color(0xFFF97316), Color(0xFFFDBA74))
        MusicTabIconType.ACOUSTIC -> Triple(type, Color(0xFFA855F7), Color(0xFFD8B4FE))
        else -> Triple(type, defaultPrimary, defaultSecondary)
    }

@Composable
private fun MusicTabGlyph(
    type: MusicTabIconType,
    primaryTint: Color,
    secondaryTint: Color,
    active: Boolean,
) {
    val secondary = if (active) secondaryTint else secondaryTint.copy(alpha = 0.85f)
    Canvas(modifier = Modifier.size(20.dp)) {
        val s = size.width / 24f
        when (type) {
            MusicTabIconType.HOME -> {
                val roof = Path().apply {
                    moveTo(12f * s, 3f * s)
                    lineTo(21.5f * s, 10.5f * s)
                    lineTo(19f * s, 10.5f * s)
                    lineTo(19f * s, 20.5f * s)
                    lineTo(5f * s, 20.5f * s)
                    lineTo(5f * s, 10.5f * s)
                    lineTo(2.5f * s, 10.5f * s)
                    close()
                }
                drawPath(roof, color = primaryTint)
                drawRoundRect(
                    color = secondary,
                    topLeft = Offset(9.5f * s, 13f * s),
                    size = Size(5f * s, 7.5f * s),
                    cornerRadius = CornerRadius(1.5f * s, 1.5f * s),
                )
            }
            MusicTabIconType.TOP_HITS -> {
                val outer = Path().apply {
                    moveTo(12.5f * s, 2.2f * s)
                    cubicTo(12.5f * s, 2.2f * s, 19.5f * s, 7.5f * s, 19.5f * s, 13.8f * s)
                    cubicTo(19.5f * s, 18.4f * s, 16.2f * s, 21.8f * s, 12f * s, 21.8f * s)
                    cubicTo(7.8f * s, 21.8f * s, 4.5f * s, 18.4f * s, 4.5f * s, 13.8f * s)
                    cubicTo(4.5f * s, 10.3f * s, 6.6f * s, 7.2f * s, 8.2f * s, 5.8f * s)
                    cubicTo(8.0f * s, 8.0f * s, 9.5f * s, 9.2f * s, 9.5f * s, 9.2f * s)
                    cubicTo(9.5f * s, 6.5f * s, 12.5f * s, 2.2f * s, 12.5f * s, 2.2f * s)
                    close()
                }
                drawPath(outer, color = primaryTint)
                val inner = Path().apply {
                    moveTo(12.2f * s, 11.2f * s)
                    cubicTo(14.5f * s, 12.8f * s, 15.8f * s, 14.8f * s, 15.8f * s, 16.6f * s)
                    cubicTo(15.8f * s, 19.0f * s, 14.1f * s, 20.6f * s, 12f * s, 20.6f * s)
                    cubicTo(9.9f * s, 20.6f * s, 8.2f * s, 19.0f * s, 8.2f * s, 16.6f * s)
                    cubicTo(8.2f * s, 14.5f * s, 9.8f * s, 12.6f * s, 12.2f * s, 11.2f * s)
                    close()
                }
                drawPath(inner, color = secondary)
            }
            MusicTabIconType.PLAYLISTS -> {
                drawRoundRect(
                    color = secondary,
                    topLeft = Offset(3f * s, 4f * s),
                    size = Size(14f * s, 14f * s),
                    cornerRadius = CornerRadius(3f * s, 3f * s),
                )
                drawRoundRect(
                    color = primaryTint,
                    topLeft = Offset(6f * s, 7f * s),
                    size = Size(15f * s, 14f * s),
                    cornerRadius = CornerRadius(3f * s, 3f * s),
                )
                val play = Path().apply {
                    moveTo(11.5f * s, 10.8f * s)
                    lineTo(16.8f * s, 14f * s)
                    lineTo(11.5f * s, 17.2f * s)
                    close()
                }
                drawPath(play, color = Color.White.copy(alpha = 0.92f))
            }
            MusicTabIconType.FOR_YOU -> {
                val star = Path().apply {
                    moveTo(11f * s, 2.5f * s)
                    lineTo(13.4f * s, 8.6f * s)
                    lineTo(19.5f * s, 11f * s)
                    lineTo(13.4f * s, 13.4f * s)
                    lineTo(11f * s, 19.5f * s)
                    lineTo(8.6f * s, 13.4f * s)
                    lineTo(2.5f * s, 11f * s)
                    lineTo(8.6f * s, 8.6f * s)
                    close()
                }
                drawPath(star, color = primaryTint)
                val mini = Path().apply {
                    moveTo(18.5f * s, 14.5f * s)
                    lineTo(19.6f * s, 17.4f * s)
                    lineTo(22f * s, 18.5f * s)
                    lineTo(19.6f * s, 19.6f * s)
                    lineTo(18.5f * s, 22f * s)
                    lineTo(17.4f * s, 19.6f * s)
                    lineTo(15f * s, 18.5f * s)
                    lineTo(17.4f * s, 17.4f * s)
                    close()
                }
                drawPath(mini, color = secondary)
            }
            MusicTabIconType.VIDEOS -> {
                drawRoundRect(
                    color = primaryTint,
                    topLeft = Offset(2.5f * s, 4.5f * s),
                    size = Size(19f * s, 15f * s),
                    cornerRadius = CornerRadius(4f * s, 4f * s),
                )
                val tri = Path().apply {
                    moveTo(10f * s, 8.5f * s)
                    lineTo(16.2f * s, 12f * s)
                    lineTo(10f * s, 15.5f * s)
                    close()
                }
                drawPath(tri, color = secondary)
            }
            MusicTabIconType.FLAC -> {
                drawRoundRect(
                    color = primaryTint,
                    topLeft = Offset(2.5f * s, 4.5f * s),
                    size = Size(19f * s, 15f * s),
                    cornerRadius = CornerRadius(4f * s, 4f * s),
                )
                drawRoundRect(color = secondary, topLeft = Offset(6.5f * s, 10f * s), size = Size(2.2f * s, 4f * s), cornerRadius = CornerRadius(1f * s, 1f * s))
                drawRoundRect(color = secondary, topLeft = Offset(10.9f * s, 7.5f * s), size = Size(2.2f * s, 9f * s), cornerRadius = CornerRadius(1f * s, 1f * s))
                drawRoundRect(color = secondary, topLeft = Offset(15.3f * s, 9.5f * s), size = Size(2.2f * s, 5f * s), cornerRadius = CornerRadius(1f * s, 1f * s))
            }
            MusicTabIconType.FEEL_GOOD -> {
                drawCircle(color = primaryTint, radius = 3.4f * s, center = Offset(7.2f * s, 17.6f * s))
                drawCircle(color = secondary, radius = 3.4f * s, center = Offset(16.8f * s, 16f * s))
                drawRoundRect(color = primaryTint, topLeft = Offset(8.6f * s, 5f * s), size = Size(2.2f * s, 12.6f * s), cornerRadius = CornerRadius(1f * s, 1f * s))
                drawRoundRect(color = secondary, topLeft = Offset(18.2f * s, 3.6f * s), size = Size(2.2f * s, 12.4f * s), cornerRadius = CornerRadius(1f * s, 1f * s))
                val beam = Path().apply {
                    moveTo(8.6f * s, 5f * s)
                    lineTo(20.4f * s, 3.2f * s)
                    lineTo(20.4f * s, 6.4f * s)
                    lineTo(8.6f * s, 8.2f * s)
                    close()
                }
                drawPath(beam, color = primaryTint)
            }
            MusicTabIconType.BGM_OST, MusicTabIconType.ACOUSTIC -> {
                drawRoundRect(color = secondary, topLeft = Offset(3.5f * s, 10f * s), size = Size(3.2f * s, 9.5f * s), cornerRadius = CornerRadius(1.6f * s, 1.6f * s))
                drawRoundRect(color = primaryTint, topLeft = Offset(8.2f * s, 4.5f * s), size = Size(3.2f * s, 15f * s), cornerRadius = CornerRadius(1.6f * s, 1.6f * s))
                drawRoundRect(color = secondary, topLeft = Offset(12.9f * s, 7.5f * s), size = Size(3.2f * s, 12f * s), cornerRadius = CornerRadius(1.6f * s, 1.6f * s))
                drawRoundRect(color = primaryTint, topLeft = Offset(17.6f * s, 11.5f * s), size = Size(3.2f * s, 8f * s), cornerRadius = CornerRadius(1.6f * s, 1.6f * s))
            }
            MusicTabIconType.LANGUAGES -> {
                drawRoundRect(
                    color = primaryTint,
                    topLeft = Offset(3f * s, 4f * s),
                    size = Size(12.5f * s, 10.5f * s),
                    cornerRadius = CornerRadius(2.8f * s, 2.8f * s),
                )
                drawRoundRect(
                    color = secondary,
                    topLeft = Offset(8.5f * s, 9.5f * s),
                    size = Size(12.5f * s, 10.5f * s),
                    cornerRadius = CornerRadius(2.8f * s, 2.8f * s),
                )
                drawCircle(color = Color.White.copy(alpha = 0.9f), radius = 1.6f * s, center = Offset(9.2f * s, 9.2f * s))
                drawCircle(color = Color.White.copy(alpha = 0.9f), radius = 1.6f * s, center = Offset(14.8f * s, 14.8f * s))
            }
            MusicTabIconType.DEFAULT -> {
                drawCircle(color = primaryTint, radius = 4f * s, center = Offset(9.2f * s, 17f * s))
                drawRoundRect(color = primaryTint, topLeft = Offset(11f * s, 4f * s), size = Size(2.4f * s, 13f * s), cornerRadius = CornerRadius(1.2f * s, 1.2f * s))
                val flag = Path().apply {
                    moveTo(11f * s, 4f * s)
                    lineTo(19f * s, 6.5f * s)
                    lineTo(19f * s, 10f * s)
                    lineTo(11f * s, 7.5f * s)
                    close()
                }
                drawPath(flag, color = secondary)
            }
        }
    }
}
