package app.mica

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Animation
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class SearchCategoryTile(
    val id: String,
    val title: String,
    val icon: ImageVector,
    val gradientColors: List<Color>,
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SearchHubScreen(
    activity: MainActivity,
    service: PlaybackService?,
    palette: AppPalette,
    glassEnabled: Boolean,
    bottomPadding: Dp,
    onNavigateToTab: (String) -> Unit,
    onOpenBrowser: (url: String, title: String) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current

    var searchQuery by rememberSaveable { mutableStateOf("") }
    var isSearching by remember { mutableStateOf(false) }
    var searchSuggestions by remember { mutableStateOf<List<String>>(emptyList()) }
    var showSuggestions by remember { mutableStateOf(false) }
    var searchResults by remember { mutableStateOf<List<YtTrack>>(emptyList()) }
    var isLoadingResults by remember { mutableStateOf(false) }
    var editingUrlTile by remember { mutableStateOf<SearchCategoryTile?>(null) }
    var editingUrlText by remember { mutableStateOf("") }

    BackHandler(
        enabled = editingUrlTile != null || showSuggestions || searchQuery.isNotBlank() || searchResults.isNotEmpty()
    ) {
        when {
            editingUrlTile != null -> editingUrlTile = null
            showSuggestions -> {
                showSuggestions = false
                focusManager.clearFocus()
            }
            searchQuery.isNotBlank() || searchResults.isNotEmpty() -> {
                searchQuery = ""
                searchResults = emptyList()
                searchSuggestions = emptyList()
                showSuggestions = false
                focusManager.clearFocus()
            }
        }
    }

    // Preloaded feeds from FeedCacheManager
    val cachedTopHits by FeedCacheManager.cachedTopHits.collectAsState()
    val cachedPlaylists by FeedCacheManager.cachedTrendingPlaylists.collectAsState()

    // 2x3 Grid definition (matching Screenshot_20261121_095620.jpg)
    val categoryTiles = remember {
        listOf(
            SearchCategoryTile("music", "Music", Icons.Rounded.Headphones, listOf(Color(0xFFE11D48), Color(0xFFF43F5E))),
            SearchCategoryTile("videos", "Videos", Icons.Rounded.PlayCircle, listOf(Color(0xFF059669), Color(0xFF10B981))),
            SearchCategoryTile("anime", "Anime", Icons.Rounded.Tv, listOf(Color(0xFF2563EB), Color(0xFF3B82F6))),
            SearchCategoryTile("tamilcartoons", "Tamilcartoons", Icons.Rounded.Animation, listOf(Color(0xFF7C3AED), Color(0xFF8B5CF6))),
            SearchCategoryTile("playlist", "Playlist", Icons.Rounded.QueueMusic, listOf(Color(0xFF4F46E5), Color(0xFF6366F1))),
            SearchCategoryTile("made_for_you", "Made for you", Icons.Rounded.AutoAwesome, listOf(Color(0xFFD946EF), Color(0xFFA855F7))),
        )
    }

    // Discover cards
    val discoverPicks = remember {
        listOf(
            Triple("Workout", "Energy Booster", listOf(Color(0xFFFF5722), Color(0xFFFF9800))),
            Triple("Relax", "Calm & Unwind", listOf(Color(0xFFE91E63), Color(0xFFFF4081))),
            Triple("Feel Good", "Breezy Hits", listOf(Color(0xFF009688), Color(0xFF4DB6AC))),
            Triple("#trending", "Viral 2026", listOf(Color(0xFF3F51B5), Color(0xFF7986CB))),
            Triple("#lo-fi chill", "Midnight Beats", listOf(Color(0xFF673AB7), Color(0xFF9575CD))),
        )
    }

    LaunchedEffect(searchQuery) {
        val trimmed = searchQuery.trim()
        if (trimmed.isEmpty()) {
            searchSuggestions = emptyList()
            showSuggestions = false
            searchResults = emptyList()
            isSearching = false
            return@LaunchedEffect
        }
        if (trimmed.length < 2) {
            searchSuggestions = emptyList()
            showSuggestions = false
            return@LaunchedEffect
        }
        // Instant local matches from cached Top Hits (0 ms) while fetching live suggestions
        val localMatches = cachedTopHits
            .asSequence()
            .filter {
                it.title.contains(trimmed, ignoreCase = true) ||
                    it.artist.contains(trimmed, ignoreCase = true)
            }
            .map { it.title }
            .distinctBy { it.lowercase() }
            .take(4)
            .toList()
        if (localMatches.isNotEmpty() && !isLoadingResults) {
            searchSuggestions = localMatches
            showSuggestions = true
        }
        kotlinx.coroutines.delay(140L)
        val live = runCatching { YtMusicClient.getSearchSuggestions(trimmed) }
            .getOrDefault(emptyList())
        val merged = (localMatches + live).distinctBy { it.lowercase() }.take(6)
        if (merged.isNotEmpty() && searchQuery.trim() == trimmed && !isLoadingResults) {
            searchSuggestions = merged
            showSuggestions = true
        }
    }

    fun executeSearch(q: String) {
        val query = q.trim()
        if (query.isBlank()) return
        if ((query.contains("youtube.com", ignoreCase = true) || query.contains("youtu.be", ignoreCase = true)) &&
            !query.contains("music.youtube.com", ignoreCase = true)
        ) {
            focusManager.clearFocus()
            showSuggestions = false
            val targetUrl = if (query.startsWith("http", ignoreCase = true)) query else "https://$query"
            onOpenBrowser(targetUrl, "YouTube")
            return
        }
        focusManager.clearFocus()
        showSuggestions = false
        isSearching = true
        isLoadingResults = true
        scope.launch {
            val results = withContext(Dispatchers.IO) {
                runCatching {
                    val langQuery = if (!query.contains("tamil", ignoreCase = true)) "$query Tamil" else query
                    val jioLangDef = async {
                        runCatching {
                            JioSaavnClient.searchSongs(langQuery).map { s ->
                                YtTrack(
                                    videoId = "saavn_${s.id}",
                                    title = s.title,
                                    artist = s.artist,
                                    thumbUrl = ArtworkSanitizer.resolveUniqueTrackThumb(s.thumbUrl, "saavn_${s.id}", trackTitle = s.title, artist = s.artist),
                                    directStreamUrl = s.streamUrl,
                                    language = s.language
                                )
                            }
                        }.getOrDefault(emptyList())
                    }
                    val ytLangDef = async {
                        runCatching { YtMusicClient.searchSongs(langQuery) }.getOrDefault(emptyList())
                    }
                    val jioRawDef = async {
                        runCatching {
                            JioSaavnClient.searchSongs(query).map { s ->
                                YtTrack(
                                    videoId = "saavn_${s.id}",
                                    title = s.title,
                                    artist = s.artist,
                                    thumbUrl = ArtworkSanitizer.resolveUniqueTrackThumb(s.thumbUrl, "saavn_${s.id}", trackTitle = s.title, artist = s.artist),
                                    directStreamUrl = s.streamUrl,
                                    language = s.language
                                )
                            }
                        }.getOrDefault(emptyList())
                    }
                    val ytRawDef = async {
                        runCatching { YtMusicClient.searchSongs(query) }.getOrDefault(emptyList())
                    }
                    val jioLang = jioLangDef.await()
                    val ytLang = ytLangDef.await()
                    val jioRaw = jioRawDef.await()
                    val ytRaw = ytRawDef.await()
                    val rawCombined = (jioLang + jioRaw + ytLang + ytRaw).distinctBy { it.videoId }
                    val spamRegex = Regex("""karaoke|ringtone|originally performed|by request|pristine karaoke""", RegexOption.IGNORE_CASE)
                    val cleaned = rawCombined.filterNot { spamRegex.containsMatchIn("${it.title} ${it.artist}") }
                        .ifEmpty { rawCombined }

                    // Collapse repeated letters so Tamil romanization typos ("assa kooda" vs "aasa kooda") match identically
                    fun normFuzzy(text: String): String =
                        ArtworkSanitizer.cleanTrackTitleForDisplay(text)
                            .lowercase()
                            .replace(Regex("""\(.*?\)|\[.*?\]"""), "")
                            .replace(Regex("""[^a-z0-9\s]"""), " ")
                            .replace(Regex("""(.)\1+"""), "$1")
                            .replace(Regex("""\s+"""), " ")
                            .trim()

                    fun bigramSim(a: String, b: String): Double {
                        val s1 = normFuzzy(a)
                        val s2 = normFuzzy(b)
                        if (s1.isEmpty() || s2.isEmpty()) return 0.0
                        if (s1 == s2) return 1.0
                        if (s1.length < 2 || s2.length < 2) return if (s2.contains(s1)) 0.6 else 0.0
                        val m1 = mutableMapOf<String, Int>()
                        for (i in 0 until s1.length - 1) {
                            val bg = s1.substring(i, i + 2)
                            m1[bg] = (m1[bg] ?: 0) + 1
                        }
                        val m2 = mutableMapOf<String, Int>()
                        for (i in 0 until s2.length - 1) {
                            val bg = s2.substring(i, i + 2)
                            m2[bg] = (m2[bg] ?: 0) + 1
                        }
                        var matches = 0
                        for ((bg, count) in m1) {
                            matches += minOf(count, m2[bg] ?: 0)
                        }
                        return (2.0 * matches) / ((s1.length - 1) + (s2.length - 1)).coerceAtLeast(1)
                    }

                    // Deduplicate only exact mirrors (same normalized title, full artist, and duration text)
                    // so distinct movie/artist/cover versions (e.g. multiple Aeroplane tracks) stay visible.
                    val bestByKey = LinkedHashMap<String, YtTrack>()
                    for (tr in cleaned) {
                        val artistNorm = normFuzzy(tr.artist)
                        val durKey = tr.durationText.trim()
                        val key = "${normFuzzy(tr.title)}::$artistNorm::$durKey"
                        val prev = bestByKey[key]
                        if (prev == null || ArtworkSanitizer.artworkQualityScore(tr.thumbUrl) > ArtworkSanitizer.artworkQualityScore(prev.thumbUrl)) {
                            bestByKey[key] = tr
                        }
                    }

                    val qNorm = normFuzzy(query)
                    val combined = bestByKey.values.sortedByDescending { tr ->
                        val tNorm = normFuzzy(tr.title)
                        val sim = bigramSim(query, tr.title)
                        var score = sim * 100.0
                        if (tNorm == qNorm) score += 80.0
                        else if (tNorm.startsWith(qNorm)) score += 45.0
                        else if (tNorm.contains(qNorm)) score += 20.0
                        score += ArtworkSanitizer.artworkQualityScore(tr.thumbUrl) * 0.25
                        if (tr.directStreamUrl.isNotBlank()) score += 8.0
                        score
                    }
                    android.util.Log.d(
                        "MicaSearch",
                        "q='$query' saavn=${jioLang.size + jioRaw.size} yt=${ytLang.size + ytRaw.size} raw=${rawCombined.size} final=${combined.size}"
                    )
                    if (combined.isNotEmpty()) combined else {
                        // Gemini Preference Recommendations Fallback
                        val geminiRecs = GeminiRecommender.recommendMusicQueries(context, emptyList(), preferredLanguage = "Tamil", mood = query)
                        val recQuery = geminiRecs.firstOrNull()
                        if (!recQuery.isNullOrBlank()) {
                            val recYt = runCatching { YtMusicClient.searchSongs(recQuery) }.getOrDefault(emptyList())
                            val recJio = runCatching {
                                JioSaavnClient.searchSongs(recQuery).map { s ->
                                    YtTrack(videoId = "saavn_${s.id}", title = s.title, artist = s.artist, thumbUrl = s.thumbUrl, directStreamUrl = s.streamUrl, language = s.language)
                                }
                            }.getOrDefault(emptyList())
                            (recJio + recYt).distinctBy { it.videoId }
                        } else emptyList()
                    }
                }.getOrDefault(emptyList())
            }
            searchResults = results
            isLoadingResults = false
        }
    }

    fun handleCategoryClick(tile: SearchCategoryTile) {
        when (tile.id) {
            "music" -> onNavigateToTab("Audio")
            "videos" -> {
                onOpenBrowser("https://m.youtube.com", "YouTube")
            }
            "anime" -> {
                val animeUrl = Store.prefs(context).getString("mica_anime_url", "https://myanimes.in/") ?: "https://myanimes.in/"
                onOpenBrowser(animeUrl, "MyAnimes")
            }
            "tamilcartoons" -> {
                val cartoonUrl = Store.prefs(context).getString("mica_tamilcartoons_url", "https://tamilcartoonsrare.in/") ?: "https://tamilcartoonsrare.in/"
                onOpenBrowser(cartoonUrl, "Tamil Cartoons Rare")
            }
            "playlist" -> onNavigateToTab("Library")
            "made_for_you" -> onNavigateToTab("Audio")
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(bottom = bottomPadding)
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = bottomPadding + 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Top Search Bar: "What do you want to listen or watch?"
            item(key = "search_dock_bar") {
                Column(Modifier.fillMaxWidth()) {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(56.dp)
                            .clip(RoundedCornerShape(28.dp))
                            .background(
                                if (palette.isLight) Color.White else Color(0xFF1E2633)
                            )
                            .border(
                                1.dp,
                                if (palette.isLight) Color(0xFFE2E8F0) else Color.White.copy(alpha = 0.15f),
                                RoundedCornerShape(28.dp)
                            ),
                        placeholder = {
                            Text(
                                "What do you want to listen or watch?",
                                color = palette.textSecondary,
                                fontSize = 14.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        leadingIcon = {
                            Icon(Icons.Rounded.Search, "Search", tint = palette.accent, modifier = Modifier.size(22.dp))
                        },
                        trailingIcon = {
                            if (searchQuery.isNotEmpty()) {
                                IconButton(onClick = {
                                    searchQuery = ""
                                    isSearching = false
                                    searchResults = emptyList()
                                }) {
                                    Icon(Icons.Rounded.Close, "Clear", tint = palette.textSecondary, modifier = Modifier.size(18.dp))
                                }
                            }
                        },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { executeSearch(searchQuery) }),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = Color.Transparent,
                            unfocusedBorderColor = Color.Transparent,
                            focusedTextColor = palette.textPrimary,
                            unfocusedTextColor = palette.textPrimary
                        ),
                    )

                    // Autocomplete Suggestions Dropdown
                    AnimatedVisibility(visible = showSuggestions && searchSuggestions.isNotEmpty()) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 4.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(if (palette.isLight) Color.White else Color(0xFF161E2D))
                                .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(16.dp))
                                .padding(vertical = 4.dp)
                        ) {
                            searchSuggestions.take(6).forEach { sug ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            searchQuery = sug
                                            executeSearch(sug)
                                        }
                                        .padding(horizontal = 14.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(Icons.Rounded.Search, null, tint = palette.textSecondary, modifier = Modifier.size(16.dp))
                                    Text(
                                        sug,
                                        color = palette.textPrimary,
                                        fontSize = 13.5.sp,
                                        fontWeight = FontWeight.Medium,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (!isSearching) {
                // Section: Browse all / 2x3 Grid (matching Screenshot_20261121_095620.jpg)
                item(key = "browse_all_header") {
                    Text(
                        "Browse all",
                        color = palette.textPrimary,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(top = 6.dp, bottom = 4.dp)
                    )
                }

                // 2x3 Grid with 6 colorful cards
                items(categoryTiles.chunked(2), key = { it.first().id }, contentType = { "category_pair" }) { pair ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        pair.forEach { tile ->
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(98.dp)
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(Brush.linearGradient(tile.gradientColors))
                                    .combinedClickable(
                                        onClick = { handleCategoryClick(tile) },
                                        onLongClick = {
                                            if (tile.id == "anime" || tile.id == "tamilcartoons") {
                                                val def = if (tile.id == "anime") "https://myanimes.in/" else "https://tamilcartoonsrare.in/"
                                                editingUrlTile = tile
                                                editingUrlText = Store.prefs(context).getString("mica_${tile.id}_url", def) ?: def
                                            }
                                        }
                                    )
                                    .padding(14.dp)
                            ) {
                                Text(
                                    tile.title,
                                    color = Color.White,
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.align(Alignment.TopStart)
                                )

                                Icon(
                                    tile.icon,
                                    contentDescription = tile.title,
                                    tint = Color.White.copy(alpha = 0.85f),
                                    modifier = Modifier
                                        .size(38.dp)
                                        .align(Alignment.BottomEnd)
                                )
                            }
                        }
                        if (pair.size == 1) {
                            Spacer(Modifier.weight(1f))
                        }
                    }
                }

                // Section: Discover something new (matching Screenshot_20261121_095620.jpg)
                item(key = "discover_header") {
                    Text(
                        "Discover something new",
                        color = palette.textPrimary,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(top = 10.dp)
                    )
                }

                item(key = "discover_carousel") {
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        contentPadding = PaddingValues(end = 8.dp)
                    ) {
                        items(discoverPicks, key = { it.first }) { pick ->
                            Box(
                                modifier = Modifier
                                    .width(140.dp)
                                    .height(152.dp)
                                    .clip(RoundedCornerShape(18.dp))
                                    .background(Brush.verticalGradient(pick.third))
                                    .clickable {
                                        searchQuery = pick.first.removePrefix("#")
                                        executeSearch(searchQuery)
                                    }
                                    .padding(14.dp)
                            ) {
                                Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
                                    Text(
                                        pick.first,
                                        color = Color.White,
                                        fontSize = 16.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Column {
                                        Text(
                                            pick.second,
                                            color = Color.White.copy(alpha = 0.85f),
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Medium
                                        )
                                        Spacer(Modifier.height(6.dp))
                                        Box(
                                            modifier = Modifier
                                                .size(32.dp)
                                                .clip(CircleShape)
                                                .background(Color.White),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(Icons.Rounded.PlayArrow, "Play", tint = pick.third.first(), modifier = Modifier.size(20.dp))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                // Active Search Results View
                if (isLoadingResults) {
                    item(key = "loading_results") {
                        Box(Modifier.fillMaxWidth().height(160.dp), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(color = palette.accent)
                        }
                    }
                } else if (searchResults.isEmpty()) {
                    item(key = "empty_results") {
                        Box(Modifier.fillMaxWidth().padding(top = 60.dp), contentAlignment = Alignment.Center) {
                            Text("No results found for \"$searchQuery\"", color = palette.textSecondary, fontSize = 14.sp)
                        }
                    }
                } else {
                    item(key = "results_header") {
                        Text(
                            "Top Results for \"$searchQuery\"",
                            color = palette.textPrimary,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(vertical = 4.dp)
                        )
                    }

                    items(searchResults, key = { it.videoId }, contentType = { "track_row" }) { track ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .clickable {
                                    scope.launch {
                                        var resolved = AudioStreamResolver.resolveBestStream(
                                            track.title, track.artist, track.videoId, track.thumbUrl, track.directStreamUrl, context = context
                                        )
                                        if (resolved == null) {
                                            resolved = AudioStreamResolver.resolveAlternateStream(
                                                title = track.title,
                                                artist = track.artist,
                                                ytVideoId = track.videoId,
                                                rawThumbUrl = track.thumbUrl,
                                                excludeUrl = track.directStreamUrl,
                                                context = context,
                                            )
                                        }
                                        if (resolved != null && service != null) {
                                            val item = MediaItem(
                                                uri = resolved.streamUrl,
                                                title = track.title,
                                                artist = track.artist,
                                                audio = true,
                                                thumbUri = resolved.hdThumbUrl.takeIf { it.isNotBlank() && !ArtworkSanitizer.isCompilationArtworkUrl(it, track.title) } ?: track.thumbUrl,
                                                folder = "Search Results",
                                                streamUserAgent = resolved.userAgent,
                                                sourceVideoId = track.videoId,
                                            )
                                            service.open(listOf(item), item, autoPlay = true)
                                            service.triggerAutoQueueIfNeeded(item)
                                            activity.showPlayer = true
                                        } else {
                                            Toast.makeText(context, "Could not stream audio track", Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                }
                                .padding(vertical = 8.dp, horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            val baseThumb = remember(track.videoId, track.thumbUrl, track.title, track.artist) {
                                ArtworkSanitizer.resolveUniqueTrackThumb(track.thumbUrl, track.videoId, trackTitle = track.title, artist = track.artist)
                            }
                            var upgradedThumb by remember(track.videoId, track.title) { mutableStateOf<String?>(null) }
                            LaunchedEffect(baseThumb, track.title, track.artist) {
                                if (ArtworkSanitizer.isCompilationArtworkUrl(baseThumb, track.title)) {
                                    val better = ArtworkSanitizer.fetchOfficialOstThumb(track.title, track.artist, baseThumb)
                                    if (better != null) upgradedThumb = better
                                }
                            }
                            val thumbBitmap = rememberRemoteBitmap(upgradedThumb ?: baseThumb)
                            Box(
                                modifier = Modifier
                                    .size(52.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(Color(0xFF1E293B)),
                                contentAlignment = Alignment.Center
                            ) {
                                if (thumbBitmap != null) {
                                    androidx.compose.foundation.Image(
                                        bitmap = thumbBitmap.asImageBitmap(),
                                        contentDescription = track.title,
                                        modifier = Modifier.fillMaxSize(),
                                        contentScale = androidx.compose.ui.layout.ContentScale.Crop
                                    )
                                } else {
                                    Icon(Icons.Rounded.Headphones, null, tint = Color.White.copy(alpha = 0.5f))
                                }
                            }

                            Column(Modifier.weight(1f)) {
                                Text(
                                    ArtworkSanitizer.cleanTrackTitleForDisplay(track.title),
                                    color = palette.textPrimary,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    track.artist,
                                    color = palette.textSecondary,
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            Icon(Icons.Rounded.PlayArrow, "Play", tint = palette.accent, modifier = Modifier.size(24.dp))
                        }
                    }
                }
            }

            item(key = "mica_creator_footer_search") {
                MicaCreatorFooter(palette)
            }
        }
    }

    if (editingUrlTile != null) {
        val targetTile = editingUrlTile!!
        val defaultUrl = if (targetTile.id == "anime") "https://myanimes.in/" else "https://tamilcartoonsrare.in/"
        AlertDialog(
            onDismissRequest = { editingUrlTile = null },
            title = { Text("Edit ${targetTile.title} URL") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Enter website URL to stream ${targetTile.title} directly into MICA:", fontSize = 13.sp)
                    OutlinedTextField(
                        value = editingUrlText,
                        onValueChange = { editingUrlText = it },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        placeholder = { Text(defaultUrl) }
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val clean = editingUrlText.trim().ifBlank { defaultUrl }
                    Store.prefs(context).edit().putString("mica_${targetTile.id}_url", clean).apply()
                    Toast.makeText(context, "${targetTile.title} URL updated", Toast.LENGTH_SHORT).show()
                    editingUrlTile = null
                }) {
                    Text("Save")
                }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = {
                        Store.prefs(context).edit().putString("mica_${targetTile.id}_url", defaultUrl).apply()
                        Toast.makeText(context, "Reset to default URL", Toast.LENGTH_SHORT).show()
                        editingUrlTile = null
                    }) {
                        Text("Reset Default")
                    }
                    TextButton(onClick = { editingUrlTile = null }) {
                        Text("Cancel")
                    }
                }
            }
        )
    }
}
