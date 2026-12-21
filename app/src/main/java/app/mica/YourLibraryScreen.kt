package app.mica

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Base64
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun YourLibraryScreen(
    activity: MainActivity,
    service: PlaybackService?,
    palette: AppPalette,
    glassEnabled: Boolean,
    bottomPadding: Dp,
    onOpenPlaylist: (String) -> Unit,
    onOpenMedia: (List<MediaItem>, MediaItem) -> Unit,
    onNavigateToOnline: () -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var selectedSection by rememberSaveable { mutableStateOf<String?>(null) } // "Liked", "Downloaded", "Cached", "Top50"

    // Tapping Library on the bottom dock resets nested sub-screens back to the main Library page
    LaunchedEffect(activity.libraryResetTrigger) {
        if (activity.libraryResetTrigger > 0) {
            selectedSection = null
        }
    }

    var playlists by remember { mutableStateOf<List<String>>(emptyList()) }
    var likedTracks by remember { mutableStateOf<List<MediaItem>>(emptyList()) }
    var downloadedTracks by remember { mutableStateOf<List<MediaItem>>(emptyList()) }
    var top50Tracks by remember { mutableStateOf<List<MediaItem>>(emptyList()) }
    var localAudios by remember { mutableStateOf<List<MediaItem>>(emptyList()) }
    var showImportSpotifyDialog by remember { mutableStateOf(false) }
    var importSpotifyUrl by remember { mutableStateOf("") }
    var customPlaylistName by remember { mutableStateOf("") }
    var showCreatePlaylistDialog by remember { mutableStateOf(false) }
    var newPlaylistName by remember { mutableStateOf("") }
    var addToPlaylistTarget by remember { mutableStateOf<MediaItem?>(null) }
    var renamingPlaylist by remember { mutableStateOf<String?>(null) }
    var renameText by remember { mutableStateOf("") }
    var deletingPlaylist by remember { mutableStateOf<String?>(null) }
    var pendingThumbPlaylist by remember { mutableStateOf<String?>(null) }
    val thumbPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { pickedUri ->
        val plName = pendingThumbPlaylist
        pendingThumbPlaylist = null
        if (pickedUri != null && !plName.isNullOrBlank()) {
            scope.launch(Dispatchers.IO) {
                runCatching {
                    val dir = File(context.filesDir, "playlist_covers").apply { mkdirs() }
                    val outFile = File(dir, "pl_${plName.hashCode().toUInt()}.jpg")
                    context.contentResolver.openInputStream(pickedUri)?.use { input ->
                        outFile.outputStream().use { output -> input.copyTo(output) }
                    }
                    val fileUri = "file://${outFile.absolutePath}"
                    Store.prefs(context).edit().putString("playlist_cover_$plName", fileUri).apply()
                    TrackArtworkStore.saveMeta(context, "playlist://$plName", plName, "Playlist", fileUri)
                    android.graphics.BitmapFactory.decodeFile(outFile.absolutePath)?.let { bmp ->
                        OnlineImageCache.put("playlist_art::$plName".lowercase(), bmp)
                    }
                    Library.bumpThumbnailRevision()
                }
            }
        }
    }
    var isImportingSpotify by remember { mutableStateOf(false) }
    var importError by remember { mutableStateOf<String?>(null) }
    var showJamDialog by remember { mutableStateOf(false) }

    val hasOpenDialog = showCreatePlaylistDialog ||
        showImportSpotifyDialog ||
        showJamDialog ||
        addToPlaylistTarget != null ||
        renamingPlaylist != null ||
        deletingPlaylist != null

    BackHandler(enabled = hasOpenDialog || selectedSection != null) {
        when {
            showCreatePlaylistDialog -> showCreatePlaylistDialog = false
            showImportSpotifyDialog -> showImportSpotifyDialog = false
            showJamDialog -> showJamDialog = false
            addToPlaylistTarget != null -> addToPlaylistTarget = null
            renamingPlaylist != null -> renamingPlaylist = null
            deletingPlaylist != null -> deletingPlaylist = null
            selectedSection != null -> selectedSection = null
        }
    }

    // Load library content (refresh when returning from an imported/opened shared playlist or sync/like change)
    val syncRev by CloudLibrarySync.syncRevision.collectAsState()
    LaunchedEffect(activity.playlistOpenTrigger) {
        if (CloudLibrarySync.getUsername(activity).isNotBlank()) {
            runCatching { CloudLibrarySync.pullIfChanged(activity) }
        }
    }
    LaunchedEffect(activity.playlistOpenTrigger, syncRev) {
        withContext(Dispatchers.IO) {
            val dao = Store.db(activity).dao()
            val p = loadAllMicaPlaylists(activity, dao)
            val favEntries = dao.entries("Favorites").filter { it.title.isNotBlank() && it.title != "Opened files" }
            val allMedia = activity.videos + activity.audios
            val localOnlyAudios = activity.audios.filter { song ->
                !Library.isExcludedNonMusicAudio(uri = song.uri, title = song.title, folder = song.folder) &&
                    !song.folder.contains("MSPlayer", ignoreCase = true) &&
                    !song.folder.contains("Mica", ignoreCase = true) &&
                    !song.uri.contains("MSPlayer", ignoreCase = true) &&
                    !song.uri.contains("Mica", ignoreCase = true) &&
                    !song.uri.startsWith(AudioDownloadManager.getDownloadDir().absolutePath)
            }
            fun enrich(base: MediaItem): MediaItem {
                val meta = TrackArtworkStore.findMeta(activity, base.uri, base.title) ?: return base
                val bestThumb = meta.localCoverPath.takeIf { it.isNotBlank() && File(it).exists() }?.let { "file://$it" }
                    ?: base.thumbUri?.takeIf { it.isNotBlank() }
                    ?: meta.thumbUrl.takeIf { it.isNotBlank() }
                val bestArtist = base.artist.takeIf { it.isNotBlank() && !it.equals("MS Player", true) }
                    ?: meta.artist.takeIf { it.isNotBlank() }
                    ?: base.artist
                return base.copy(artist = bestArtist, thumbUri = bestThumb)
            }

            val favItems = favEntries.mapNotNull { entry ->
                val base = allMedia.find { it.uri == entry.uri } ?: MediaItem(entry.uri, entry.title, audio = true)
                enrich(base)
            }

            // Downloaded songs strictly from MICA's Music/MSPlayer directory, newest first
            val dlDir = AudioDownloadManager.getDownloadDir()
            val allowedDlExt = setOf("m4a", "mp3", "flac", "aac", "ogg", "wav")
            val dlFiles = (dlDir.listFiles { file ->
                file.isFile &&
                    !file.name.startsWith(".") &&
                    !file.name.endsWith(".part", ignoreCase = true) &&
                    file.extension.lowercase() in allowedDlExt
            } ?: emptyArray()).sortedByDescending { it.lastModified() }
            val dlItems = dlFiles.map { file ->
                val base = MediaItem(
                    uri = Uri.fromFile(file).toString(),
                    title = file.nameWithoutExtension.substringBefore(" - "),
                    artist = file.nameWithoutExtension.substringAfter(" - ", "MS Player"),
                    folder = "MSPlayer",
                    size = file.length(),
                    audio = true,
                )
                enrich(base)
            }

            // Top 50 from history
            val hist = Store.db(activity).dao().history()
            val topItems = hist.take(50).mapNotNull { h ->
                val base = allMedia.find { it.uri == h.uri } ?: MediaItem(h.uri, h.title, audio = true)
                enrich(base)
            }

            withContext(Dispatchers.Main) {
                playlists = p
                likedTracks = favItems
                downloadedTracks = dlItems
                top50Tracks = topItems
                localAudios = localOnlyAudios
            }
        }
    }

    Column(
        Modifier.fillMaxSize()
    ) {
        AnimatedContent(
            targetState = selectedSection,
            transitionSpec = {
                val forward = targetState != null
                val enter = fadeIn(tween(190)) +
                    scaleIn(initialScale = 0.96f, animationSpec = MicaMotion.TabSpring) +
                    slideInHorizontally { fullWidth -> if (forward) fullWidth / 10 else -fullWidth / 10 }
                val exit = fadeOut(tween(130)) +
                    slideOutHorizontally { fullWidth -> if (forward) -fullWidth / 12 else fullWidth / 12 }
                enter togetherWith exit
            },
            label = "librarySectionLiquidFlow",
        ) { activeSection ->
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, top = 8.dp, end = 16.dp, bottom = bottomPadding + 32.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // 4 Quick Navigation Tiles
            if (activeSection == null) {
                item(key = "quick_tiles") {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            // 1. Liked Songs (Purple gradient card)
                            LibraryTile(
                                title = "Liked Songs",
                                subtitle = "${likedTracks.size} tracks",
                                icon = Icons.Rounded.Favorite,
                                gradient = Brush.linearGradient(listOf(Color(0xFF5B21B6), Color(0xFF7C3AED))),
                                modifier = Modifier.weight(1f),
                                onClick = { selectedSection = "Liked" }
                            )

                            // 2. Downloaded (Dark glass card with download arrow)
                            LibraryTile(
                                title = "Downloaded",
                                subtitle = "${downloadedTracks.size} tracks",
                                icon = Icons.Rounded.DownloadDone,
                                gradient = Brush.linearGradient(listOf(Color(0xFF1E293B), Color(0xFF334155))),
                                modifier = Modifier.weight(1f),
                                onClick = { selectedSection = "Downloaded" }
                            )
                        }

                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            // 3. Trending Hits (Vibrant Orange-Coral Flame Card)
                            LibraryTile(
                                title = "Trending Hits",
                                subtitle = "Viral charts 🔥",
                                icon = Icons.Rounded.Whatshot,
                                gradient = Brush.linearGradient(listOf(Color(0xFFEA580C), Color(0xFFF97316))),
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    onNavigateToOnline()
                                }
                            )

                            // 4. My Top 50 (Trending arrow card)
                            LibraryTile(
                                title = "My Top 50",
                                subtitle = "Most played",
                                icon = Icons.Rounded.TrendingUp,
                                gradient = Brush.linearGradient(listOf(Color(0xFF0F766E), Color(0xFF14B8A6))),
                                modifier = Modifier.weight(1f),
                                onClick = { selectedSection = "Top50" }
                            )
                        }
                    }
                }
            }

            // Display Tracks depending on Selected Section or Filter
            when (activeSection) {
                "Songs", "LocalAudio" -> {
                    item { SectionHeader("All Device Songs (${localAudios.size})", palette) { selectedSection = null } }
                    if (localAudios.isEmpty()) {
                        item { EmptyNotice("No local audio files found on device.", palette) }
                    } else {
                        items(localAudios, key = { it.uri }) { song ->
                            Box(Modifier.animateItem(placementSpec = MotionSpec.ItemPlacementSpring)) {
                                MediaRow(song, palette, glassEnabled, onLongClick = { addToPlaylistTarget = song }) { onOpenMedia(localAudios, song) }
                            }
                        }
                    }
                }
                "Liked" -> {
                    item {
                        SectionHeader(
                            title = "Liked Songs (${likedTracks.size})",
                            palette = palette,
                            onShare = if (likedTracks.isEmpty()) null else ({
                                android.widget.Toast.makeText(context, "Creating shareable link...", android.widget.Toast.LENGTH_SHORT).show()
                                scope.launch(Dispatchers.IO) {
                                    val favEntries = Store.db(context).dao().entries("Favorites").filter { it.title.isNotBlank() && it.title != "Opened files" }
                                    val shareBody = buildMicaPlaylistShareBody("Liked Songs", favEntries)
                                    withContext(Dispatchers.Main) {
                                        runCatching {
                                            context.startActivity(
                                                Intent.createChooser(
                                                    Intent(Intent.ACTION_SEND)
                                                        .setType("text/plain")
                                                        .putExtra(Intent.EXTRA_SUBJECT, "MICA Playlist: Liked Songs")
                                                        .putExtra(Intent.EXTRA_TEXT, shareBody),
                                                    "Share Liked Songs",
                                                )
                                            )
                                        }
                                    }
                                }
                            }),
                        ) { selectedSection = null }
                    }
                    if (likedTracks.isEmpty()) {
                        item { EmptyNotice("No liked songs yet. Tap ♡ on any song to add it here.", palette) }
                    } else {
                        items(likedTracks, key = { it.uri }) { song ->
                            Box(Modifier.animateItem(placementSpec = MotionSpec.ItemPlacementSpring)) {
                                MediaRow(song, palette, glassEnabled, onLongClick = { addToPlaylistTarget = song }) { onOpenMedia(likedTracks, song) }
                            }
                        }
                    }
                }
                "Downloaded" -> {
                    item { SectionHeader("Downloaded Songs (${downloadedTracks.size})", palette) { selectedSection = null } }
                    if (downloadedTracks.isEmpty()) {
                        item { EmptyNotice("No downloaded tracks found in Music/MSPlayer.", palette) }
                    } else {
                        items(downloadedTracks, key = { it.uri }) { song ->
                            Box(Modifier.animateItem(placementSpec = MotionSpec.ItemPlacementSpring)) {
                                MediaRow(song, palette, glassEnabled, onLongClick = { addToPlaylistTarget = song }) { onOpenMedia(downloadedTracks, song) }
                            }
                        }
                    }
                }
                "Top50" -> {
                    item { SectionHeader("My Top 50 Songs", palette) { selectedSection = null } }
                    if (top50Tracks.isEmpty()) {
                        item { EmptyNotice("No listening history yet.", palette) }
                    } else {
                        items(top50Tracks, key = { it.uri }) { song ->
                            Box(Modifier.animateItem(placementSpec = MotionSpec.ItemPlacementSpring)) {
                                MediaRow(song, palette, glassEnabled, onLongClick = { addToPlaylistTarget = song }) { onOpenMedia(top50Tracks, song) }
                            }
                        }
                    }
                }
                "Cached" -> {
                    item { SectionHeader("Cached Audio Streams", palette) { selectedSection = null } }
                    item { EmptyNotice("Streams are automatically cached for instant playback.", palette) }
                }
                else -> {
                    // Playlists View
                    if (activeSection == null) {
                        item {
                            Row(
                                Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 4.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    "Your Playlists",
                                    color = palette.textPrimary,
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Bold,
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Box(
                                        Modifier
                                            .clip(RoundedCornerShape(16.dp))
                                            .background(palette.accent.copy(alpha = 0.15f))
                                            .clickable {
                                                newPlaylistName = ""
                                                showCreatePlaylistDialog = true
                                            }
                                            .padding(horizontal = 10.dp, vertical = 5.dp)
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Icon(Icons.Rounded.Add, null, tint = palette.accent, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("Create", color = palette.accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                        }
                                    }
                                    Box(
                                        Modifier
                                            .clip(RoundedCornerShape(16.dp))
                                            .background(palette.accent.copy(alpha = 0.15f))
                                            .clickable {
                                                importSpotifyUrl = ""
                                                customPlaylistName = ""
                                                importError = null
                                                showImportSpotifyDialog = true
                                            }
                                            .padding(horizontal = 10.dp, vertical = 5.dp)
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Icon(Icons.Rounded.Add, null, tint = palette.accent, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("Import", color = palette.accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                        }
                                    }
                                }
                            }
                        }

                        item(key = "quick_library_tiles") {
                            Row(
                                Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                // Emerald Mica Jam Tile
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(16.dp))
                                        .background(Brush.linearGradient(listOf(Color(0xFF059669), Color(0xFF10B981))))
                                        .clickable { showJamDialog = true }
                                        .padding(14.dp)
                                ) {
                                    Column {
                                        Icon(Icons.Rounded.SpeakerGroup, null, tint = Color.White, modifier = Modifier.size(24.dp))
                                        Spacer(Modifier.height(8.dp))
                                        Text("MICA Jam", color = Color.White, fontSize = 14.5.sp, fontWeight = FontWeight.Bold)
                                        Text("Listen together worldwide", color = Color.White.copy(alpha = 0.85f), fontSize = 11.sp, maxLines = 1)
                                    }
                                }
                                // Deep Cobalt Local Audio Tile
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(16.dp))
                                        .background(Brush.linearGradient(listOf(Color(0xFF1E3A8A), Color(0xFF2563EB))))
                                        .clickable { selectedSection = "LocalAudio" }
                                        .padding(14.dp)
                                ) {
                                    Column {
                                        Icon(Icons.Rounded.Headphones, null, tint = Color.White, modifier = Modifier.size(24.dp))
                                        Spacer(Modifier.height(8.dp))
                                        Text("Local Audio", color = Color.White, fontSize = 14.5.sp, fontWeight = FontWeight.Bold)
                                        Text("${localAudios.size} device songs", color = Color.White.copy(alpha = 0.85f), fontSize = 11.sp, maxLines = 1)
                                    }
                                }
                            }
                        }

                        // Liked Songs row pinned to top of playlists
                        item(key = "pinned_liked_songs") {
                            PlaylistRow(
                                title = "Liked Songs",
                                subtitle = "Pinned • ${likedTracks.size} songs",
                                icon = Icons.Rounded.Favorite,
                                isLikedPin = true,
                                palette = palette,
                                glassEnabled = glassEnabled,
                                onShare = if (likedTracks.isEmpty()) null else ({
                                    android.widget.Toast.makeText(context, "Creating shareable link...", android.widget.Toast.LENGTH_SHORT).show()
                                    scope.launch(Dispatchers.IO) {
                                        val favEntries = Store.db(context).dao().entries("Favorites").filter { it.title.isNotBlank() && it.title != "Opened files" }
                                        val shareBody = buildMicaPlaylistShareBody("Liked Songs", favEntries)
                                        withContext(Dispatchers.Main) {
                                            runCatching {
                                                context.startActivity(
                                                    Intent.createChooser(
                                                        Intent(Intent.ACTION_SEND)
                                                            .setType("text/plain")
                                                            .putExtra(Intent.EXTRA_SUBJECT, "MICA Playlist: Liked Songs")
                                                            .putExtra(Intent.EXTRA_TEXT, shareBody),
                                                        "Share Liked Songs",
                                                    )
                                                )
                                            }
                                        }
                                    }
                                }),
                                onClick = { selectedSection = "Liked" }
                            )
                        }

                        items(playlists, key = { it }) { name ->
                            PlaylistRow(
                                title = name,
                                subtitle = "Playlist",
                                icon = Icons.Rounded.QueueMusic,
                                isLikedPin = false,
                                palette = palette,
                                glassEnabled = glassEnabled,
                                onRename = {
                                    renamingPlaylist = name
                                    renameText = name
                                },
                                onChangeThumbnail = {
                                    pendingThumbPlaylist = name
                                    thumbPicker.launch("image/*")
                                },
                                onShare = {
                                    android.widget.Toast.makeText(context, "Creating shareable link...", android.widget.Toast.LENGTH_SHORT).show()
                                    scope.launch(Dispatchers.IO) {
                                        val entries = Store.db(context).dao().entries(name)
                                        val shareBody = buildMicaPlaylistShareBody(name, entries)
                                        withContext(Dispatchers.Main) {
                                            runCatching {
                                                context.startActivity(
                                                    Intent.createChooser(
                                                        Intent(Intent.ACTION_SEND)
                                                            .setType("text/plain")
                                                            .putExtra(Intent.EXTRA_SUBJECT, "MICA Playlist: $name")
                                                            .putExtra(Intent.EXTRA_TEXT, shareBody),
                                                        "Share MICA Playlist",
                                                    )
                                                )
                                            }
                                        }
                                    }
                                },
                                onDelete = {
                                    deletingPlaylist = name
                                },
                                onClick = { onOpenPlaylist(name) }
                            )
                        }
                    }
                }
            }

            item(key = "mica_creator_footer_library") {
                MicaCreatorFooter(palette)
            }
        }
        }
    }

    if (showImportSpotifyDialog) {
        val isYtLink = importSpotifyUrl.contains("youtube.com", ignoreCase = true) ||
            importSpotifyUrl.contains("youtu.be", ignoreCase = true) ||
            importSpotifyUrl.contains("list=", ignoreCase = true)
        var importAsVideo by remember(importSpotifyUrl) { mutableStateOf(false) }
        AlertDialog(
            modifier = Modifier.fillMaxWidth(0.92f),
            properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
            shape = RoundedCornerShape(22.dp),
            onDismissRequest = { if (!isImportingSpotify) showImportSpotifyDialog = false },
            title = {
                Text(
                    "Import Playlist",
                    color = palette.textPrimary,
                    fontWeight = FontWeight.Bold,
                    fontSize = 18.sp,
                )
            },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        "Paste a Spotify, YouTube Music, or YouTube playlist link to import tracks as audio.",
                        color = palette.textSecondary,
                        fontSize = 13.sp,
                        lineHeight = 18.sp,
                    )
                    OutlinedTextField(
                        value = importSpotifyUrl,
                        onValueChange = { importSpotifyUrl = it; importError = null },
                        placeholder = {
                            Text(
                                "Paste YouTube or Spotify link...",
                                fontSize = 13.sp,
                                color = palette.textSecondary.copy(alpha = 0.55f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        trailingIcon = {
                            if (importSpotifyUrl.isNotEmpty()) {
                                IconButton(onClick = { importSpotifyUrl = ""; importError = null }) {
                                    Icon(Icons.Rounded.Close, "Clear", tint = palette.textSecondary, modifier = Modifier.size(18.dp))
                                }
                            } else {
                                IconButton(onClick = {
                                    val cm = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                                    val clip = cm?.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()?.trim().orEmpty()
                                    if (clip.isNotBlank()) {
                                        importSpotifyUrl = clip
                                        importError = null
                                    }
                                }) {
                                    Icon(Icons.Rounded.ContentPaste, "Paste", tint = palette.accent, modifier = Modifier.size(18.dp))
                                }
                            }
                        },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = palette.accent,
                            unfocusedBorderColor = palette.textSecondary.copy(alpha = 0.28f),
                            focusedTextColor = palette.textPrimary,
                            unfocusedTextColor = palette.textPrimary,
                        ),
                        shape = RoundedCornerShape(14.dp),
                    )
                    OutlinedTextField(
                        value = customPlaylistName,
                        onValueChange = { customPlaylistName = it },
                        placeholder = {
                            Text(
                                "Playlist name (optional — auto if blank)",
                                fontSize = 13.sp,
                                color = palette.textSecondary.copy(alpha = 0.55f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = palette.accent,
                            unfocusedBorderColor = palette.textSecondary.copy(alpha = 0.28f),
                            focusedTextColor = palette.textPrimary,
                            unfocusedTextColor = palette.textPrimary,
                        ),
                        shape = RoundedCornerShape(14.dp),
                    )
                    if (isYtLink) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(palette.textSecondary.copy(alpha = 0.10f))
                                .padding(4.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            listOf(false to "Audio / Music", true to "Video").forEach { (asVideo, label) ->
                                val selectedMode = (importAsVideo == asVideo)
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(9.dp))
                                        .background(if (selectedMode) palette.accent else Color.Transparent)
                                        .clickable { importAsVideo = asVideo }
                                        .padding(vertical = 8.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        label,
                                        color = if (selectedMode) Color.White else palette.textSecondary,
                                        fontSize = 12.5.sp,
                                        fontWeight = if (selectedMode) FontWeight.SemiBold else FontWeight.Medium,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                    }
                    if (importError != null) {
                        Text(importError ?: "", color = Color(0xFFE53935), fontSize = 12.sp)
                    }
                    if (isImportingSpotify) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), color = palette.accent, strokeWidth = 2.dp)
                            Spacer(Modifier.width(10.dp))
                            Text("Fetching playlist tracks...", color = palette.textSecondary, fontSize = 12.5.sp)
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val url = importSpotifyUrl.trim()
                        if (url.isBlank()) {
                            importError = "Please enter a valid Spotify or YouTube link"
                            return@Button
                        }
                        isImportingSpotify = true
                        importError = null
                        scope.launch(Dispatchers.IO) {
                            try {
                            val resolvedInput = url.trim()
                            if (isMicaDeepLinkText(resolvedInput)) {
                                val deep = resolveMicaDeepLink(context, resolvedInput)
                                if (deep is MicaDeepLinkResult.Playlist) {
                                    val targetPl = customPlaylistName.trim().ifBlank { deep.name }
                                    val (savedName, addedCount) = saveSharedPlaylistToLibrary(context, targetPl, deep.tracks)
                                    val dao = Store.db(context).dao()
                                    val updatedPlaylists = loadAllMicaPlaylists(context, dao)
                                    withContext(Dispatchers.Main) {
                                        playlists = updatedPlaylists
                                        isImportingSpotify = false
                                        showImportSpotifyDialog = false
                                        android.widget.Toast.makeText(
                                            context,
                                            if (addedCount > 0) "Imported $addedCount songs into \"$savedName\""
                                            else "Opened \"$savedName\"",
                                            android.widget.Toast.LENGTH_SHORT,
                                        ).show()
                                        onOpenPlaylist(savedName)
                                    }
                                    return@launch
                                }
                                // Legacy mica://playlist?gz=... or ?data=... fallback
                                val normalizedLegacy = extractMicaUrlFromText(resolvedInput)
                                val legacyMatch = Regex("""mica://(?:playlist|p)\?(gz|data)=([A-Za-z0-9_-]+)""", RegexOption.IGNORE_CASE)
                                    .find(normalizedLegacy)
                                if (legacyMatch != null) {
                                    val importedOk = runCatching {
                                        val mode = legacyMatch.groupValues[1].lowercase()
                                        val b64 = legacyMatch.groupValues[2]
                                        val rawBytes = java.util.Base64.getUrlDecoder().decode(b64)
                                        val jsonStr = if (mode == "gz") {
                                            java.util.zip.GZIPInputStream(java.io.ByteArrayInputStream(rawBytes)).bufferedReader(Charsets.UTF_8).use { it.readText() }
                                        } else {
                                            String(rawBytes, Charsets.UTF_8)
                                        }
                                        val obj = org.json.JSONObject(jsonStr)
                                        val plTitle = customPlaylistName.trim().ifBlank {
                                            obj.optString("name", "").trim().ifBlank { "Shared MICA Playlist" }
                                        }
                                        val arr = obj.optJSONArray("tracks") ?: org.json.JSONArray()
                                        val tracks = buildList {
                                            for (i in 0 until arr.length()) {
                                                val tr = arr.optJSONObject(i) ?: continue
                                                val u = tr.optString("u", "").trim()
                                                val t = tr.optString("t", "").trim()
                                                if (u.isNotBlank() && t.isNotBlank()) {
                                                    add(SharedPlaylistTrack(u, t))
                                                }
                                            }
                                        }
                                        if (tracks.isEmpty()) return@runCatching 0
                                        val (savedName, addedCount) = saveSharedPlaylistToLibrary(context, plTitle, tracks)
                                        val updatedPlaylists = loadAllMicaPlaylists(context, Store.db(context).dao())
                                        withContext(Dispatchers.Main) {
                                            playlists = updatedPlaylists
                                            isImportingSpotify = false
                                            showImportSpotifyDialog = false
                                            android.widget.Toast.makeText(
                                                context,
                                                if (addedCount > 0) "Imported $addedCount songs into \"$savedName\""
                                                else "Opened \"$savedName\"",
                                                android.widget.Toast.LENGTH_SHORT,
                                            ).show()
                                            onOpenPlaylist(savedName)
                                        }
                                        tracks.size
                                    }.getOrDefault(0)
                                    if (importedOk > 0) return@launch
                                }
                                withContext(Dispatchers.Main) {
                                    isImportingSpotify = false
                                    importError = "Could not load this MICA playlist link. Check your connection and try again."
                                }
                                return@launch
                            }
                            if (url.contains("youtube.com", ignoreCase = true) || url.contains("youtu.be", ignoreCase = true) || url.contains("list=", ignoreCase = true)) {
                                val ytRes = YtMusicClient.importPlaylistUrl(url)
                                if (ytRes == null || ytRes.tracks.isEmpty()) {
                                    withContext(Dispatchers.Main) {
                                        isImportingSpotify = false
                                        importError = "Could not load YouTube playlist. Check the link."
                                    }
                                    return@launch
                                }
                                val targetName = customPlaylistName.trim().ifBlank { ytRes.title }
                                val dao = Store.db(context).dao()
                                val now = System.currentTimeMillis()
                                if (ytRes.thumbUrl.isNotBlank()) {
                                    Store.prefs(context).edit().putString("playlist_cover_$targetName", ytRes.thumbUrl).apply()
                                    TrackArtworkStore.downloadAndCacheCover(context, "playlist://$targetName", targetName, "YouTube Playlist", ytRes.thumbUrl)
                                }
                                val existingUris = dao.entries(targetName).map { it.uri }.toHashSet()
                                val existingKeys = dao.entries(targetName).mapNotNull {
                                    normalizeTrackDedupeKey(it.title).takeIf { k -> k.isNotBlank() }
                                }.toHashSet()
                                ytRes.tracks.forEachIndexed { idx, tr ->
                                    val lazyUri = if (importAsVideo) {
                                        "resolve://ytvideo/${tr.videoId}::${tr.title}::${tr.artist}"
                                    } else {
                                        "yt_${tr.videoId}"
                                    }
                                    val dedupeKey = normalizeTrackDedupeKey(tr.title, tr.artist)
                                    val isDupKey = dedupeKey.isNotBlank() && !existingKeys.add(dedupeKey)
                                    if (!existingUris.add(lazyUri) || isDupKey) return@forEachIndexed
                                    dao.add(PlaylistEntry().apply {
                                        playlist = targetName
                                        uri = lazyUri
                                        this.title = "${tr.title} • ${tr.artist}"
                                        added = now + idx
                                    })
                                    if (tr.thumbUrl.isNotBlank()) {
                                        TrackArtworkStore.saveMeta(context, lazyUri, tr.title, tr.artist, tr.thumbUrl)
                                    }
                                }
                                Library.bumpThumbnailRevision()
                                val updatedPlaylists = dao.playlists().filter { it != "Favorites" }
                                withContext(Dispatchers.Main) {
                                    playlists = updatedPlaylists
                                    isImportingSpotify = false
                                    showImportSpotifyDialog = false
                                    android.widget.Toast.makeText(context, "Imported ${ytRes.tracks.size} items into \"$targetName\"", android.widget.Toast.LENGTH_SHORT).show()
                                }
                                return@launch
                            }
                            val result = SpotifyClient.importUrl(url)
                            if (result == null || result.tracks.isEmpty()) {
                                withContext(Dispatchers.Main) {
                                    isImportingSpotify = false
                                    importError = "Could not load Spotify playlist. Check the link."
                                }
                                return@launch
                            }
                            val targetName = customPlaylistName.trim().ifBlank { result.title }
                            val dao = Store.db(context).dao()
                            val now = System.currentTimeMillis()
                            if (result.thumbUrl.isNotBlank()) {
                                Store.prefs(context).edit().putString("playlist_cover_$targetName", result.thumbUrl).apply()
                                TrackArtworkStore.downloadAndCacheCover(context, "playlist://$targetName", targetName, "Spotify Playlist", result.thumbUrl)
                            }
                            val existingSpotifyUris = dao.entries(targetName).map { it.uri }.toHashSet()
                            val existingSpotifyKeys = dao.entries(targetName).mapNotNull {
                                normalizeTrackDedupeKey(it.title).takeIf { k -> k.isNotBlank() }
                            }.toHashSet()
                            result.tracks.forEachIndexed { idx, tr ->
                                val trId = tr.trackId
                                val lazyUri = if (trId.isNotBlank()) "resolve://spotify/${trId}::${tr.title}::${tr.artist}" else "resolve://spotify/${tr.title}::${tr.artist}"
                                val dedupeKey = normalizeTrackDedupeKey(tr.title, tr.artist)
                                val isDupKey = dedupeKey.isNotBlank() && !existingSpotifyKeys.add(dedupeKey)
                                if (!existingSpotifyUris.add(lazyUri) || isDupKey) return@forEachIndexed
                                val specificThumb = if (trId.isNotBlank()) "spotify_track://$trId" else tr.thumbUrl
                                dao.add(PlaylistEntry().apply {
                                    playlist = targetName
                                    uri = lazyUri
                                    this.title = "${tr.title} • ${tr.artist}"
                                    added = now + idx
                                })
                                if (specificThumb.isNotBlank()) {
                                    TrackArtworkStore.saveMeta(context, lazyUri, tr.title, tr.artist, specificThumb)
                                }
                            }
                            // Asynchronously prefetch authentic oEmbed track artwork in the background
                            scope.launch(Dispatchers.IO) {
                                result.tracks.forEach { tr ->
                                    if (tr.trackId.isNotBlank()) {
                                        val resolvedUrl = SpotifyClient.resolveTrackThumbnail(tr.trackId)
                                        if (!resolvedUrl.isNullOrBlank()) {
                                            val uriStr = "resolve://spotify/${tr.trackId}::${tr.title}::${tr.artist}"
                                            TrackArtworkStore.saveMeta(context, uriStr, tr.title, tr.artist, resolvedUrl)
                                            TrackArtworkStore.downloadAndCacheCover(context, uriStr, tr.title, tr.artist, resolvedUrl, forceOverwrite = true)
                                        }
                                    }
                                }
                                Library.bumpThumbnailRevision()
                            }
                            val updatedPlaylists = dao.playlists().filter { it != "Favorites" }
                            withContext(Dispatchers.Main) {
                                playlists = updatedPlaylists
                                isImportingSpotify = false
                                showImportSpotifyDialog = false
                                android.widget.Toast.makeText(context, "Imported ${result.tracks.size} tracks into \"$targetName\"", android.widget.Toast.LENGTH_SHORT).show()
                            }
                            } catch (e: kotlinx.coroutines.CancellationException) {
                                throw e
                            } catch (t: Throwable) {
                                android.util.Log.e("MICA_IMPORT", "Playlist import failed", t)
                                withContext(Dispatchers.Main) {
                                    isImportingSpotify = false
                                    importError = "Could not import playlist. Check the link and try again."
                                }
                            }
                        }
                    },
                    enabled = !isImportingSpotify,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = palette.accent,
                        contentColor = Color.White,
                    ),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Text("Import", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                if (!isImportingSpotify) {
                    TextButton(onClick = { showImportSpotifyDialog = false }) {
                        Text("Cancel", color = palette.textSecondary)
                    }
                }
            },
            containerColor = palette.surface
        )
    }

    renamingPlaylist?.let { oldName ->
        AlertDialog(
            modifier = Modifier.fillMaxWidth(0.92f),
            properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
            shape = RoundedCornerShape(22.dp),
            onDismissRequest = { renamingPlaylist = null },
            title = { Text("Rename Playlist", color = palette.textPrimary, fontWeight = FontWeight.Bold, fontSize = 18.sp) },
            text = {
                OutlinedTextField(
                    value = renameText,
                    onValueChange = { renameText = it },
                    placeholder = { Text("Playlist name", fontSize = 13.sp, color = palette.textSecondary.copy(alpha = 0.55f)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = palette.accent,
                        unfocusedBorderColor = palette.textSecondary.copy(alpha = 0.28f),
                        focusedTextColor = palette.textPrimary,
                        unfocusedTextColor = palette.textPrimary,
                    ),
                    shape = RoundedCornerShape(14.dp),
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val newName = renameText.trim()
                        if (newName.isBlank() || newName == oldName) {
                            renamingPlaylist = null
                            return@Button
                        }
                        scope.launch(Dispatchers.IO) {
                            val dao = Store.db(context).dao()
                            dao.renamePlaylist(oldName, newName)
                            renameCustomMicaPlaylist(context, oldName, newName)
                            OnlinePlaylistLikeCoordinator.syncOnLibraryRename(context, oldName, newName)
                            CloudLibrarySync.recordPlaylistDeleted(context, oldName)
                            CloudLibrarySync.notifyLibraryChanged()
                            if (CloudLibrarySync.getUsername(context).isNotBlank()) {
                                runCatching { CloudLibrarySync.syncNow(context) }
                            }
                            val prefs = Store.prefs(context)
                            val oldCover = prefs.getString("playlist_cover_$oldName", null)
                            if (!oldCover.isNullOrBlank()) {
                                prefs.edit().remove("playlist_cover_$oldName").putString("playlist_cover_$newName", oldCover).apply()
                                TrackArtworkStore.downloadAndCacheCover(context, "playlist://$newName", newName, "Playlist", oldCover)
                            }
                            val updated = loadAllMicaPlaylists(context, dao)
                            withContext(Dispatchers.Main) {
                                playlists = updated
                                renamingPlaylist = null
                                activity.playlistOpenTrigger++
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = Color.White),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Text("Save", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { renamingPlaylist = null }) {
                    Text("Cancel", color = palette.textSecondary)
                }
            },
            containerColor = palette.surface,
        )
    }

    deletingPlaylist?.let { plName ->
        AlertDialog(
            modifier = Modifier.fillMaxWidth(0.92f),
            properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
            shape = RoundedCornerShape(22.dp),
            onDismissRequest = { deletingPlaylist = null },
            title = { Text("Delete Playlist", color = palette.textPrimary, fontWeight = FontWeight.Bold, fontSize = 18.sp) },
            text = { Text("Delete \"$plName\" from your library?", color = palette.textSecondary, fontSize = 14.sp) },
            confirmButton = {
                Button(
                    onClick = {
                        scope.launch(Dispatchers.IO) {
                            val dao = Store.db(context).dao()
                            dao.deletePlaylist(plName)
                            removeCustomMicaPlaylist(context, plName)
                            OnlinePlaylistLikeCoordinator.syncOnLibraryDelete(context, plName)
                            CloudLibrarySync.recordPlaylistDeleted(context, plName)
                            CloudLibrarySync.notifyLibraryChanged()
                            if (CloudLibrarySync.getUsername(context).isNotBlank()) {
                                runCatching { CloudLibrarySync.syncNow(context) }
                            }
                            Store.prefs(context).edit().remove("playlist_cover_$plName").apply()
                            val updated = loadAllMicaPlaylists(context, dao)
                            withContext(Dispatchers.Main) {
                                playlists = updated
                                deletingPlaylist = null
                                activity.playlistOpenTrigger++
                                android.widget.Toast.makeText(context, "Deleted \"$plName\"", android.widget.Toast.LENGTH_SHORT).show()
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFE53935), contentColor = Color.White),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Text("Delete", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { deletingPlaylist = null }) {
                    Text("Cancel", color = palette.textSecondary)
                }
            },
            containerColor = palette.surface,
        )
    }

    if (showCreatePlaylistDialog) {
        AlertDialog(
            modifier = Modifier.fillMaxWidth(0.92f),
            properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
            shape = RoundedCornerShape(22.dp),
            onDismissRequest = { showCreatePlaylistDialog = false },
            title = { Text("Create Playlist", color = palette.textPrimary, fontWeight = FontWeight.Bold, fontSize = 18.sp) },
            text = {
                OutlinedTextField(
                    value = newPlaylistName,
                    onValueChange = { newPlaylistName = it },
                    label = { Text("Playlist name") },
                    placeholder = { Text("e.g., Night Drive") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val clean = newPlaylistName.trim()
                        if (clean.isBlank() || clean.equals("Favorites", ignoreCase = true)) return@Button
                        addCustomMicaPlaylist(context, clean)
                        playlists = (playlists + clean).distinct()
                        showCreatePlaylistDialog = false
                        android.widget.Toast.makeText(context, "Created \"$clean\". Long-press any song to add it!", android.widget.Toast.LENGTH_SHORT).show()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = Color.White),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Text("Create", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showCreatePlaylistDialog = false }) {
                    Text("Cancel", color = palette.textSecondary)
                }
            },
            containerColor = palette.surface,
        )
    }

    addToPlaylistTarget?.let { targetSong ->
        AlertDialog(
            modifier = Modifier.fillMaxWidth(0.92f),
            properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
            shape = RoundedCornerShape(22.dp),
            onDismissRequest = { addToPlaylistTarget = null },
            title = { Text("Add to Playlist", color = palette.textPrimary, fontWeight = FontWeight.Bold, fontSize = 18.sp) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(targetSong.title, color = palette.textSecondary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (playlists.isEmpty()) {
                        Text("No playlists yet. Create one first!", color = palette.textSecondary, fontSize = 13.sp)
                    } else {
                        playlists.forEach { plName ->
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(palette.accent.copy(alpha = 0.08f))
                                    .clickable {
                                        scope.launch(Dispatchers.IO) {
                                            Store.db(context).dao().add(PlaylistEntry().apply {
                                                playlist = plName
                                                uri = targetSong.uri
                                                title = if (targetSong.artist.isNotBlank()) "${targetSong.title} • ${targetSong.artist}" else targetSong.title
                                                added = System.currentTimeMillis()
                                            })
                                            withContext(Dispatchers.Main) {
                                                addToPlaylistTarget = null
                                                android.widget.Toast.makeText(context, "Added to \"$plName\"", android.widget.Toast.LENGTH_SHORT).show()
                                            }
                                        }
                                    }
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(plName, color = palette.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                                Icon(Icons.Rounded.Add, null, tint = palette.accent, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    addToPlaylistTarget = null
                    newPlaylistName = ""
                    showCreatePlaylistDialog = true
                }) {
                    Text("+ New Playlist", color = palette.accent, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { addToPlaylistTarget = null }) {
                    Text("Close", color = palette.textSecondary)
                }
            },
            containerColor = palette.surface,
        )
    }

    if (showJamDialog) {
        JamSyncDialog(service = service, onDismiss = { showJamDialog = false })
    }
}

@Composable
fun LibraryTile(
    title: String,
    subtitle: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    gradient: Brush,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Box(
        modifier = modifier
            .height(96.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(gradient)
            .clickable { onClick() }
            .padding(14.dp),
        contentAlignment = Alignment.BottomStart
    ) {
        Icon(
            icon,
            null,
            tint = Color.White.copy(alpha = 0.28f),
            modifier = Modifier.size(54.dp).align(Alignment.TopEnd)
        )
        Column {
            Text(title, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(2.dp))
            Text(subtitle, color = Color.White.copy(alpha = 0.75f), fontSize = 12.sp)
        }
    }
}

@Composable
fun SectionHeader(
    title: String,
    palette: AppPalette,
    onShare: (() -> Unit)? = null,
    onBack: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onBack, modifier = Modifier.size(36.dp)) {
            Icon(Icons.Rounded.ArrowBack, "Back", tint = palette.textPrimary)
        }
        Spacer(Modifier.width(8.dp))
        Text(title, color = palette.textPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        if (onShare != null) {
            IconButton(onClick = onShare, modifier = Modifier.size(36.dp)) {
                Icon(Icons.Rounded.Share, "Share", tint = palette.accent)
            }
        }
    }
}

@Composable
fun PlaylistRow(
    title: String,
    subtitle: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    isLikedPin: Boolean,
    palette: AppPalette,
    glassEnabled: Boolean,
    onRename: (() -> Unit)? = null,
    onChangeThumbnail: (() -> Unit)? = null,
    onShare: (() -> Unit)? = null,
    onDelete: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    val context = LocalContext.current
    val thumbRev by Library.thumbnailRevision.collectAsState()
    var coverBitmap by remember(title, isLikedPin, thumbRev) {
        mutableStateOf(if (isLikedPin) null else OnlineImageCache.get("playlist_art::$title".lowercase()))
    }
    LaunchedEffect(title, isLikedPin, thumbRev) {
        if (!isLikedPin && coverBitmap == null) {
            val savedCover = Store.prefs(context).getString("playlist_cover_$title", null)
            if (!savedCover.isNullOrBlank()) {
                val bmp = TrackArtworkStore.resolveAndCacheCover(
                    context = context,
                    uri = "playlist://$title",
                    title = title,
                    artist = "Playlist",
                    existingThumbUri = savedCover,
                )
                if (bmp != null) {
                    OnlineImageCache.put("playlist_art::$title".lowercase(), bmp)
                    coverBitmap = bmp
                }
            } else {
                val firstEntry = withContext(Dispatchers.IO) {
                    Store.db(context).dao().entries(title).firstOrNull()
                }
                if (firstEntry != null) {
                    val bmp = TrackArtworkStore.resolveAndCacheCover(
                        context = context,
                        uri = firstEntry.uri,
                        title = firstEntry.title,
                        artist = "",
                        existingThumbUri = null,
                    )
                    if (bmp != null) {
                        OnlineImageCache.put("playlist_art::$title".lowercase(), bmp)
                        coverBitmap = bmp
                    }
                }
            }
        }
    }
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
    val hasOptions = onRename != null || onChangeThumbnail != null || onShare != null || onDelete != null
    var menuExpanded by remember { mutableStateOf(false) }
    Box {
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(rowBg)
                .border(0.8.dp, rowBorder, RoundedCornerShape(14.dp))
                .combinedClickable(
                    onClick = { onClick() },
                    onLongClick = if (hasOptions) ({ menuExpanded = true }) else null,
                )
                .padding(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier
                    .size(54.dp)
                    .aspectRatio(1f)
                    .clip(RoundedCornerShape(12.dp))
                    .background(
                        if (isLikedPin) Brush.linearGradient(listOf(Color(0xFF5B21B6), Color(0xFF7C3AED)))
                        else Brush.linearGradient(listOf(Color.Black, Color.Black))
                    ),
                contentAlignment = Alignment.Center
            ) {
                if (!isLikedPin && coverBitmap != null) {
                    Image(
                        bitmap = coverBitmap!!.asImageBitmap(),
                        contentDescription = title,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop,
                    )
                } else if (!isLikedPin) {
                    Image(
                        painter = androidx.compose.ui.res.painterResource(R.drawable.ic_mica_app_logo),
                        contentDescription = title,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop,
                    )
                } else {
                    Icon(icon, null, tint = Color.White, modifier = Modifier.size(24.dp))
                }
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(title, color = palette.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(2.dp))
                Text(subtitle, color = palette.textSecondary, fontSize = 12.5.sp)
            }
            Icon(Icons.Rounded.ChevronRight, null, tint = palette.textSecondary.copy(alpha = 0.6f))
        }
        if (hasOptions) {
            LiquidGlassPopupMenu(
                expanded = menuExpanded,
                onDismissRequest = { menuExpanded = false },
            ) {
                if (onRename != null) {
                    DropdownMenuItem(
                        text = { Text("Rename", color = palette.textPrimary, fontSize = 14.sp) },
                        leadingIcon = { Icon(Icons.Rounded.Edit, null, tint = palette.accent, modifier = Modifier.size(18.dp)) },
                        onClick = { menuExpanded = false; onRename() },
                    )
                }
                if (onChangeThumbnail != null) {
                    DropdownMenuItem(
                        text = { Text("Change thumbnail", color = palette.textPrimary, fontSize = 14.sp) },
                        leadingIcon = { Icon(Icons.Rounded.Image, null, tint = palette.accent, modifier = Modifier.size(18.dp)) },
                        onClick = { menuExpanded = false; onChangeThumbnail() },
                    )
                }
                if (onShare != null) {
                    DropdownMenuItem(
                        text = { Text("Share MICA playlist", color = palette.textPrimary, fontSize = 14.sp) },
                        leadingIcon = { Icon(Icons.Rounded.Share, null, tint = palette.accent, modifier = Modifier.size(18.dp)) },
                        onClick = { menuExpanded = false; onShare() },
                    )
                }
                if (onDelete != null) {
                    HorizontalDivider(Modifier.padding(vertical = 4.dp), color = palette.divider)
                    DropdownMenuItem(
                        text = { Text("Delete", color = Color(0xFFE53935), fontSize = 14.sp, fontWeight = FontWeight.Medium) },
                        leadingIcon = { Icon(Icons.Rounded.DeleteOutline, null, tint = Color(0xFFE53935), modifier = Modifier.size(18.dp)) },
                        onClick = { menuExpanded = false; onDelete() },
                    )
                }
            }
        }
    }
}

@Composable
fun MediaRow(
    song: MediaItem,
    palette: AppPalette,
    glassEnabled: Boolean,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    val context = LocalContext.current
    val activePlaying = LocalActivePlayingItem.current
    val isPlaying = remember(activePlaying, song.uri, song.title, song.artist, song.sourceVideoId) {
        if (activePlaying == null) false
        else if (activePlaying.uri == song.uri) true
        else {
            val itemVid = song.sourceVideoId.ifBlank {
                if (song.uri.startsWith("yt_")) song.uri.removePrefix("yt_") else ""
            }
            val activeVid = activePlaying.sourceVideoId.ifBlank {
                if (activePlaying.uri.startsWith("yt_")) activePlaying.uri.removePrefix("yt_") else ""
            }
            (itemVid.isNotBlank() && itemVid == activeVid) ||
                (song.audio && activePlaying.audio && song.title.equals(activePlaying.title, ignoreCase = true) &&
                    (song.artist.isBlank() || activePlaying.artist.isBlank() || song.artist.equals(activePlaying.artist, ignoreCase = true)))
        }
    }
    var thumbBitmap by remember(song.uri, song.thumbUri) {
        mutableStateOf(OnlineImageCache.get("libart::${song.uri}::${song.title}".lowercase()))
    }
    LaunchedEffect(song.uri, song.thumbUri) {
        if (thumbBitmap == null) {
            thumbBitmap = TrackArtworkStore.resolveAndCacheCover(
                context = context,
                uri = song.uri,
                title = song.title,
                artist = song.artist,
                existingThumbUri = song.thumbUri,
            )
        }
    }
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
            .clip(RoundedCornerShape(12.dp))
            .background(rowBg)
            .border(0.8.dp, rowBorder, RoundedCornerShape(12.dp))
            .combinedClickable(
                onClick = { onClick() },
                onLongClick = onLongClick,
            )
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(48.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(if (palette.isLight) Color(0xFFE0F2FE) else Color(0xFF222B38)),
            contentAlignment = Alignment.Center
        ) {
            val bmp = thumbBitmap
            if (bmp != null) {
                Image(
                    bitmap = bmp.asImageBitmap(),
                    contentDescription = song.title,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                )
            } else {
                Icon(Icons.Rounded.MusicNote, null, tint = palette.accent, modifier = Modifier.size(22.dp))
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    song.title,
                    color = if (isPlaying) palette.accent else palette.textPrimary,
                    fontSize = 14.sp,
                    fontWeight = if (isPlaying) FontWeight.SemiBold else FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (isPlaying) {
                    Spacer(Modifier.width(6.dp))
                    PlayingAudioWaveBars(
                        modifier = Modifier.height(14.dp),
                        barCount = 4,
                        color = palette.accent,
                        isAnimating = true,
                    )
                }
            }
            Spacer(Modifier.height(2.dp))
            Text(song.artist.ifBlank { song.folder }, color = palette.textSecondary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        IconButton(onClick = onClick) {
            Icon(Icons.Rounded.PlayArrow, "Play", tint = palette.accent, modifier = Modifier.size(24.dp))
        }
    }
}

@Composable
fun EmptyNotice(text: String, palette: AppPalette) {
    Box(
        Modifier.fillMaxWidth().padding(vertical = 32.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(text, color = palette.textSecondary, fontSize = 13.5.sp)
    }
}

private val MICA_PASTE_BASE_URL: String get() = BuildConfig.MICA_PASTE_BASE_URL
private const val MICA_HTTP_UA = "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
private val playlistShareLinkCache = android.util.LruCache<String, String>(32)

fun isMicaDeepLinkText(raw: String): Boolean {
    val s = raw.trim()
    if (s.isEmpty()) return false
    return s.contains("awt-sriram.github.io/MICA", ignoreCase = true) ||
        s.contains("mica://", ignoreCase = true) ||
        s.contains("MICA:PLAYLIST:", ignoreCase = true) ||
        s.contains("MICA:SONG:", ignoreCase = true) ||
        s.contains("mica-paste.", ignoreCase = true) ||
        s.contains("dpaste.com/", ignoreCase = true) ||
        s.contains("dpaste.org/", ignoreCase = true) ||
        s.contains("paste.rs/", ignoreCase = true)
}

fun extractMicaUrlFromText(raw: String): String {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return ""
    val found = Regex(
        """(?:https?://[^\s]+|mica://[^\s]+|MICA:(?:PLAYLIST|SONG):[A-Za-z0-9_%-]+)""",
        RegexOption.IGNORE_CASE,
    ).find(trimmed)?.value ?: trimmed
    val cleaned = found
        .trimStart('.', ',', '(', '[', '<', '"', '\'', ';', '!')
        .trimEnd('.', ',', ')', ']', '>', '"', '\'', ';', '!')
    return when {
        cleaned.startsWith("https://", ignoreCase = true) -> "https://" + cleaned.substring(8)
        cleaned.startsWith("http://", ignoreCase = true) -> "http://" + cleaned.substring(7)
        cleaned.startsWith("mica://", ignoreCase = true) -> "mica://" + cleaned.substring(7)
        cleaned.startsWith("MICA:PLAYLIST:", ignoreCase = true) -> "MICA:PLAYLIST:" + cleaned.substring(14)
        cleaned.startsWith("MICA:SONG:", ignoreCase = true) -> "MICA:SONG:" + cleaned.substring(10)
        else -> cleaned
    }
}

internal fun normalizeTrackDedupeKey(title: String, artist: String = ""): String {
    val rawTitle = title.substringBefore(" • ")
    val rawArtist = artist.ifBlank { if (title.contains(" • ")) title.substringAfter(" • ") else "" }
    val cleanTitle = rawTitle
        .replace(Regex("""\s*[\(\[][^\)\]]*[\)\]]"""), " ")
        .lowercase()
        .replace(Regex("""[^a-z0-9]+"""), " ")
        .trim()
    val cleanArtist = rawArtist
        .substringBefore(',')
        .substringBefore('&')
        .lowercase()
        .replace(Regex("""[^a-z0-9]+"""), " ")
        .trim()
    return if (cleanArtist.isNotBlank()) "$cleanTitle|$cleanArtist" else cleanTitle
}

fun formatNowPlayingShareCaption(title: String, artist: String): String {
    val cleanTitle = title.trim()
    val cleanArtist = artist.trim()
    if (cleanArtist.isBlank() ||
        cleanArtist.equals(cleanTitle, ignoreCase = true) ||
        cleanTitle.contains(cleanArtist, ignoreCase = true)
    ) {
        return "Now playing: $cleanTitle"
    }
    return "Now playing: $cleanTitle - $cleanArtist"
}

fun encodeMicaSongPayload(
    title: String,
    artist: String = "",
    thumbUrl: String = "",
    videoId: String = "",
): String {
    val clean = listOf(
        title.replace('\n', ' ').replace('\t', ' ').trim(),
        artist.replace('\n', ' ').replace('\t', ' ').trim(),
        thumbUrl.replace('\n', ' ').replace('\t', ' ').trim(),
        videoId.replace('\n', ' ').replace('\t', ' ').trim(),
    ).joinToString("\t")
    val bos = java.io.ByteArrayOutputStream()
    val deflater = java.util.zip.Deflater(java.util.zip.Deflater.BEST_COMPRESSION, true)
    try {
        java.util.zip.DeflaterOutputStream(bos, deflater).use {
            it.write(clean.toByteArray(Charsets.UTF_8))
        }
    } finally {
        deflater.end()
    }
    return java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(bos.toByteArray())
}

fun decodeMicaSongPayload(encoded: String): MicaDeepLinkResult.Song? {
    return runCatching {
        val clean = encoded.trim().trimEnd('.', ',', ')', ']', '>', '"', '\'', ';', '!')
        if (clean.isBlank()) return@runCatching null
        val rawBytes = java.util.Base64.getUrlDecoder().decode(clean)
        val inflater = java.util.zip.Inflater(true)
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(2048)
        try {
            java.util.zip.InflaterInputStream(java.io.ByteArrayInputStream(rawBytes), inflater).use { iis ->
                var total = 0
                while (true) {
                    val read = iis.read(buf)
                    if (read <= 0) break
                    total += read
                    if (total > 256 * 1024) error("Payload too large")
                    out.write(buf, 0, read)
                }
            }
        } finally {
            inflater.end()
        }
        val cols = out.toString("UTF-8").split('\t')
        val songTitle = cols.getOrNull(0)?.trim().orEmpty()
        if (songTitle.isBlank()) return@runCatching null
        val songArtist = cols.getOrNull(1)?.trim().orEmpty()
        val songThumb = cols.getOrNull(2)?.trim().orEmpty()
        MicaDeepLinkResult.Song(songTitle, songArtist, songThumb)
    }.getOrNull()
}

fun encodeMicaPlaylistPayload(name: String, entries: List<PlaylistEntry>): String {
    val sb = StringBuilder()
    sb.append(name.replace('\n', ' ').replace('\t', ' ')).append('\n')
    entries.forEach { row ->
        val u = row.uri.trim()
        val t = row.title.replace('\n', ' ').replace('\t', ' ').trim()
        if (u.startsWith("resolve://spotify/")) {
            val parts = u.removePrefix("resolve://spotify/").split("::")
            val id = parts.getOrNull(0).orEmpty()
            val title = parts.getOrNull(1).orEmpty().ifBlank { t.substringBefore(" • ") }
            val fullArtist = parts.getOrNull(2).orEmpty().ifBlank { if (t.contains(" • ")) t.substringAfter(" • ") else "" }
            val primaryArtist = fullArtist.substringBefore(',').substringBefore('&').trim()
            sb.append("s\t").append(id).append('\t').append(title).append('\t').append(primaryArtist).append('\n')
        } else if (u.startsWith("resolve://audio/") || u.contains("saavncdn.com", ignoreCase = true) || u.contains("googlevideo.com", ignoreCase = true)) {
            val songTitle = if (u.startsWith("resolve://audio/")) u.removePrefix("resolve://audio/").substringBefore("::").ifBlank { t.substringBefore(" • ") } else t.substringBefore(" • ")
            val songArtist = if (u.startsWith("resolve://audio/")) u.removePrefix("resolve://audio/").substringAfter("::", "").substringBefore(',').trim() else if (t.contains(" • ")) t.substringAfter(" • ").substringBefore(',').trim() else ""
            sb.append("q\t").append(songTitle).append('\t').append(songArtist).append('\n')
        } else {
            sb.append(u).append('\t').append(t).append('\n')
        }
    }
    val bos = java.io.ByteArrayOutputStream()
    val deflater = java.util.zip.Deflater(java.util.zip.Deflater.BEST_COMPRESSION, true)
    try {
        java.util.zip.DeflaterOutputStream(bos, deflater).use {
            it.write(sb.toString().toByteArray(Charsets.UTF_8))
        }
    } finally {
        deflater.end()
    }
    return java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(bos.toByteArray())
}

fun decodeMicaPlaylistPayload(encoded: String): MicaDeepLinkResult.Playlist? {
    val cleanEncoded = runCatching {
        if (encoded.contains('%')) java.net.URLDecoder.decode(encoded, "UTF-8") else encoded
    }.getOrDefault(encoded).trim()
    if (cleanEncoded.isBlank()) return null
    return runCatching {
        val rawBytes = java.util.Base64.getUrlDecoder().decode(cleanEncoded)
        val inflater = java.util.zip.Inflater(true)
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(4096)
        try {
            java.util.zip.InflaterInputStream(java.io.ByteArrayInputStream(rawBytes), inflater).use { iis ->
                var total = 0
                while (true) {
                    val read = iis.read(buf)
                    if (read <= 0) break
                    total += read
                    if (total > 2 * 1024 * 1024) error("Payload too large")
                    out.write(buf, 0, read)
                }
            }
        } finally {
            inflater.end()
        }
        val text = out.toString("UTF-8")
        val lines = text.split('\n')
        val plTitle = lines.firstOrNull()?.trim()?.ifBlank { "Shared MICA Playlist" } ?: "Shared MICA Playlist"
        val trackLines = lines.drop(1).filter { it.isNotBlank() }
        if (trackLines.isEmpty()) return@runCatching null
        val tracks = trackLines.mapNotNull { line ->
            val cols = line.split('\t')
            when {
                cols.firstOrNull() == "s" && cols.size >= 4 -> {
                    val id = cols[1]
                    val songT = cols[2]
                    val songA = cols[3]
                    val display = if (songA.isNotBlank()) "$songT • $songA" else songT
                    SharedPlaylistTrack("resolve://spotify/$id::$songT::$songA", display, songA)
                }
                cols.firstOrNull() == "q" && cols.size >= 3 -> {
                    val songT = cols[1].trim()
                    val songA = cols.getOrNull(2).orEmpty().trim()
                    val display = if (songA.isNotBlank()) "$songT • $songA" else songT
                    SharedPlaylistTrack("resolve://audio/$songT::$songA", display, songA)
                }
                cols.firstOrNull() == "y" && cols.size >= 3 -> {
                    val songT = cols[1].trim()
                    val songA = cols.getOrNull(2).orEmpty().trim()
                    val display = if (songA.isNotBlank()) "$songT • $songA" else songT
                    SharedPlaylistTrack("resolve://audio/$songT::$songA", display, songA)
                }
                cols.size >= 2 -> {
                    val u = cols[0].trim()
                    val t = cols[1].trim()
                    val a = if (t.contains(" • ")) t.substringAfter(" • ").trim() else ""
                    if (u.isNotBlank() && t.isNotBlank()) SharedPlaylistTrack(u, t, a) else null
                }
                else -> null
            }
        }
        if (tracks.isNotEmpty()) MicaDeepLinkResult.Playlist(plTitle, tracks) else null
    }.getOrNull()
}

private fun readBoundedHttpText(stream: java.io.InputStream, maxBytes: Int = 1024 * 1024): String {
    val out = java.io.ByteArrayOutputStream()
    val buf = ByteArray(4096)
    stream.use { input ->
        var total = 0
        while (true) {
            val read = input.read(buf)
            if (read <= 0) break
            total += read
            if (total > maxBytes) error("Response too large")
            out.write(buf, 0, read)
        }
    }
    return out.toString("UTF-8").trim()
}

private fun uploadShortFallbackPaste(payload: String): String? {
    // Fallback 1: dpaste.com (?k=)
    val dpasteComId = runCatching {
        val body = "content=" + java.net.URLEncoder.encode(payload, "UTF-8") + "&syntax=text&expiry_days=365"
        val bodyBytes = body.toByteArray(Charsets.UTF_8)
        val conn = (java.net.URL("https://dpaste.com/api/v2/").openConnection() as java.net.HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 3500
            readTimeout = 3500
            doOutput = true
            setFixedLengthStreamingMode(bodyBytes.size)
            setRequestProperty("User-Agent", MICA_HTTP_UA)
            setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=utf-8")
        }
        conn.outputStream.use { it.write(bodyBytes) }
        if (conn.responseCode in 200..299) {
            val resp = readBoundedHttpText(conn.inputStream, 4096)
            Regex("""dpaste\.com/([A-Za-z0-9_-]+)""", RegexOption.IGNORE_CASE).find(resp)?.groupValues?.getOrNull(1)
        } else null
    }.getOrNull()
    if (!dpasteComId.isNullOrBlank()) {
        return "https://awt-sriram.github.io/MICA/p?k=$dpasteComId"
    }

    // Fallback 2: paste.rs (?r=)
    val pasteRsId = runCatching {
        val payloadBytes = payload.toByteArray(Charsets.UTF_8)
        val conn = (java.net.URL("https://paste.rs/").openConnection() as java.net.HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 3500
            readTimeout = 3500
            doOutput = true
            setFixedLengthStreamingMode(payloadBytes.size)
            setRequestProperty("User-Agent", MICA_HTTP_UA)
            setRequestProperty("Content-Type", "text/plain; charset=utf-8")
        }
        conn.outputStream.use { it.write(payloadBytes) }
        if (conn.responseCode in 200..299) {
            val resp = readBoundedHttpText(conn.inputStream, 4096)
            Regex("""paste\.rs/([A-Za-z0-9_-]+)""", RegexOption.IGNORE_CASE).find(resp)?.groupValues?.getOrNull(1)
        } else null
    }.getOrNull()
    if (!pasteRsId.isNullOrBlank()) {
        return "https://awt-sriram.github.io/MICA/p?r=$pasteRsId"
    }

    // Fallback 3: dpaste.org (?d=)
    val dpasteOrgId = runCatching {
        val body = "content=" + java.net.URLEncoder.encode(payload, "UTF-8") + "&lexer=_text&expires=2592000&format=url"
        val bodyBytes = body.toByteArray(Charsets.UTF_8)
        val conn = (java.net.URL("https://dpaste.org/api/").openConnection() as java.net.HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 3500
            readTimeout = 3500
            doOutput = true
            setFixedLengthStreamingMode(bodyBytes.size)
            setRequestProperty("User-Agent", MICA_HTTP_UA)
            setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=utf-8")
        }
        conn.outputStream.use { it.write(bodyBytes) }
        if (conn.responseCode in 200..299) {
            val resp = readBoundedHttpText(conn.inputStream, 4096)
            Regex("""dpaste\.org/([A-Za-z0-9_-]+)""", RegexOption.IGNORE_CASE).find(resp)?.groupValues?.getOrNull(1)
        } else null
    }.getOrNull()
    if (!dpasteOrgId.isNullOrBlank()) {
        return "https://awt-sriram.github.io/MICA/p?d=$dpasteOrgId"
    }
    return null
}

private fun postPayloadToMicaWorker(payload: String): String? {
    val workerBase = MICA_PASTE_BASE_URL.trimEnd('/')
    if (workerBase.isBlank()) return null
    return runCatching {
        val payloadBytes = payload.toByteArray(Charsets.UTF_8)
        val conn = (java.net.URL("$workerBase/p").openConnection() as java.net.HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 4000
            readTimeout = 4000
            doOutput = true
            setFixedLengthStreamingMode(payloadBytes.size)
            setRequestProperty("User-Agent", MICA_HTTP_UA)
            setRequestProperty("Content-Type", "text/plain; charset=utf-8")
        }
        conn.outputStream.use { it.write(payloadBytes) }
        if (conn.responseCode in 200..299) {
            val respText = readBoundedHttpText(conn.inputStream, 8192)
            org.json.JSONObject(respText).optString("id").takeIf { it.isNotBlank() }
        } else null
    }.getOrNull()
}

/** Builds a short clickable https:// link for a single MICA song (Worker -> offline /s?t=... fallback). */
fun buildMicaSongShareLink(
    title: String,
    artist: String = "",
    thumbUrl: String = "",
    videoId: String = "",
): String {
    val encoded = encodeMicaSongPayload(title, artist, thumbUrl, videoId)
    val payload = "MICA:SONG:$encoded"
    playlistShareLinkCache.get(payload)?.let { return it }
    val workerId = postPayloadToMicaWorker(payload)
    if (workerId != null) {
        val shortUrl = "https://awt-sriram.github.io/MICA/s?id=$workerId"
        playlistShareLinkCache.put(payload, shortUrl)
        return shortUrl
    }
    val enc = { v: String -> java.net.URLEncoder.encode(v.trim(), "UTF-8") }
    val sb = StringBuilder("https://awt-sriram.github.io/MICA/s?t=").append(enc(title))
    if (artist.isNotBlank()) sb.append("&a=").append(enc(artist))
    if (videoId.isNotBlank()) sb.append("&v=").append(enc(videoId))
    return sb.toString()
}

/** Builds a short clickable https:// link for any MICA playlist (Worker -> free paste fallback -> offline inline link). */
fun buildMicaPlaylistShareBody(name: String, entries: List<PlaylistEntry>): String {
    val encoded = encodeMicaPlaylistPayload(name, entries)
    val payload = "MICA:PLAYLIST:$encoded"
    playlistShareLinkCache.get(payload)?.let { return it }
    val inlineUrl = if (encoded.length <= 2400) {
        "https://awt-sriram.github.io/MICA/p?c=$encoded"
    } else {
        "https://awt-sriram.github.io/MICA/p#c=$encoded"
    }
    if (inlineUrl.length <= 41) {
        playlistShareLinkCache.put(payload, inlineUrl)
        return inlineUrl
    }
    val workerId = postPayloadToMicaWorker(payload)
    if (workerId != null) {
        val shortUrl = "https://awt-sriram.github.io/MICA/p?id=$workerId"
        playlistShareLinkCache.put(payload, shortUrl)
        return shortUrl
    }
    val fallbackShort = uploadShortFallbackPaste(payload)
    if (fallbackShort != null) {
        playlistShareLinkCache.put(payload, fallbackShort)
        return fallbackShort
    }
    // Never cache the offline inline fallback so the next share attempt retries short-link services
    return inlineUrl
}

private fun loadAllMicaPlaylists(context: Context, dao: PlayerDao): List<String> {
    val dbLists = dao.playlists().filter { !it.equals("Favorites", ignoreCase = true) && !it.equals("Liked Songs", ignoreCase = true) }
    val customLists = Store.prefs(context).getStringSet("custom_playlists_v1", emptySet()).orEmpty()
    return (dbLists + customLists)
        .filter { it.isNotBlank() && !it.equals("Favorites", ignoreCase = true) && !it.equals("Liked Songs", ignoreCase = true) }
        .distinct()
}

private fun addCustomMicaPlaylist(context: Context, name: String) {
    val prefs = Store.prefs(context)
    val cur = prefs.getStringSet("custom_playlists_v1", emptySet()).orEmpty().toMutableSet()
    cur.add(name)
    prefs.edit().putStringSet("custom_playlists_v1", cur).apply()
}

private fun renameCustomMicaPlaylist(context: Context, oldName: String, newName: String) {
    val prefs = Store.prefs(context)
    val cur = prefs.getStringSet("custom_playlists_v1", emptySet()).orEmpty().toMutableSet()
    if (cur.removeAll { it.equals(oldName, ignoreCase = true) }) {
        cur.add(newName)
        prefs.edit().putStringSet("custom_playlists_v1", cur).apply()
    }
}

private fun removeCustomMicaPlaylist(context: Context, name: String) {
    val prefs = Store.prefs(context)
    val cur = prefs.getStringSet("custom_playlists_v1", emptySet()).orEmpty().toMutableSet()
    if (cur.removeAll { it.equals(name, ignoreCase = true) }) {
        prefs.edit().putStringSet("custom_playlists_v1", cur).apply()
    }
}

private val songShareLinkCache = android.util.LruCache<String, String>(48)

fun peekMicaSongShareLink(title: String, artist: String): String? =
    songShareLinkCache.get("${title.trim()}||${artist.trim()}")

/** Builds a short clickable https:// link (paste.rs -> dpaste.org -> awt-sriram.github.io/MICA/s) that opens and plays the song in MICA. */
fun buildMicaSongShareLink(title: String, artist: String, thumbUri: String = ""): String {
    val key = "${title.trim()}||${artist.trim()}"
    songShareLinkCache.get(key)?.let { return it }
    val encTitle = java.net.URLEncoder.encode(title.trim(), "UTF-8")
    val encArtist = java.net.URLEncoder.encode(artist.trim(), "UTF-8")
    val query = buildString {
        append("t=").append(encTitle)
        if (encArtist.isNotBlank()) append("&a=").append(encArtist)
    }
    val httpsDeepLink = "https://awt-sriram.github.io/MICA/s?$query"
    songShareLinkCache.put(key, httpsDeepLink)
    return httpsDeepLink
}

data class SharedPlaylistTrack(
    val uri: String,
    val title: String,
    val artist: String = "",
)

sealed class MicaDeepLinkResult {
    data class Song(val title: String, val artist: String, val thumbUri: String) : MicaDeepLinkResult()
    data class Playlist(val name: String, val tracks: List<SharedPlaylistTrack>) : MicaDeepLinkResult()
}

fun saveSharedPlaylistToLibrary(
    context: Context,
    name: String,
    tracks: List<SharedPlaylistTrack>,
): Pair<String, Int> {
    val targetName = when {
        name.equals("Liked Songs", ignoreCase = true) -> "Shared Liked Songs"
        name.equals("Favorites", ignoreCase = true) -> "Shared Favorites"
        else -> name.ifBlank { "Shared MICA Playlist" }
    }
    val db = Store.db(context)
    val dao = db.dao()
    val now = System.currentTimeMillis()
    var addedCount = 0
    db.runInTransaction {
        val existingUris = dao.entries(targetName).map { it.uri }.toHashSet()
        val existingKeys = dao.entries(targetName).mapNotNull {
            normalizeTrackDedupeKey(it.title).takeIf { k -> k.isNotBlank() }
        }.toHashSet()
        tracks.forEachIndexed { i, tr ->
            val dedupeKey = normalizeTrackDedupeKey(tr.title, tr.artist)
            val isDupKey = dedupeKey.isNotBlank() && !existingKeys.add(dedupeKey)
            if (tr.uri.isNotBlank() && tr.title.isNotBlank() && existingUris.add(tr.uri) && !isDupKey) {
                dao.add(PlaylistEntry().apply {
                    playlist = targetName
                    uri = tr.uri
                    title = tr.title
                    added = now + i
                })
                addedCount++
            }
        }
    }
    addCustomMicaPlaylist(context, targetName)
    return targetName to addedCount
}

internal fun safeQueryParameter(uri: Uri?, key: String): String? {
    if (uri == null || !uri.isHierarchical) return null
    return runCatching { uri.getQueryParameter(key) }.getOrNull()?.takeIf { it.isNotBlank() }
}

internal fun extractMicaPlaylistParam(text: String): String? {
    val directMatch = Regex("""MICA:PLAYLIST:([A-Za-z0-9_%-]+)""", RegexOption.IGNORE_CASE)
        .find(text)?.groupValues?.getOrNull(1)
    if (!directMatch.isNullOrBlank()) return directMatch
    val parsed = runCatching { Uri.parse(text) }.getOrNull()
    return safeQueryParameter(parsed, "c")
        ?: Regex("""[?&#]c=([A-Za-z0-9_%-]+)""", RegexOption.IGNORE_CASE).find(text)?.groupValues?.getOrNull(1)
}

/** Resolves a mica://, Worker, dpaste.com, paste.rs, dpaste.org, or awt-sriram.github.io/MICA link into a MICA song or playlist. */
fun resolveMicaDeepLink(context: Context, rawUri: String): MicaDeepLinkResult? {
    var resolved = extractMicaUrlFromText(rawUri)
    if (resolved.isBlank()) return null
    val parsedInput = runCatching { Uri.parse(resolved) }.getOrNull()
    val customPasteId = safeQueryParameter(parsedInput, "id")
        ?: Regex("""[?&]id=([A-Za-z0-9_-]+)""", RegexOption.IGNORE_CASE).find(resolved)?.groupValues?.getOrNull(1)
    val shortDpasteComId = safeQueryParameter(parsedInput, "k")
        ?: Regex("""[?&]k=([A-Za-z0-9_-]+)""", RegexOption.IGNORE_CASE).find(resolved)?.groupValues?.getOrNull(1)
    val shortDpasteId = safeQueryParameter(parsedInput, "d")
        ?: Regex("""[?&]d=([A-Za-z0-9_-]+)""", RegexOption.IGNORE_CASE).find(resolved)?.groupValues?.getOrNull(1)
    val shortPasteRsId = safeQueryParameter(parsedInput, "r")
        ?: Regex("""[?&]r=([A-Za-z0-9_-]+)""", RegexOption.IGNORE_CASE).find(resolved)?.groupValues?.getOrNull(1)
    val workerBase = MICA_PASTE_BASE_URL.trimEnd('/')
    val shortFetchUrl = when {
        customPasteId != null && workerBase.isNotBlank() -> "$workerBase/p/$customPasteId"
        shortDpasteComId != null -> "https://dpaste.com/$shortDpasteComId.txt"
        shortDpasteId != null -> "https://dpaste.org/$shortDpasteId/raw"
        shortPasteRsId != null -> "https://paste.rs/$shortPasteRsId"
        resolved.contains("mica-paste.", ignoreCase = true) && resolved.contains("/p/", ignoreCase = true) -> resolved
        resolved.startsWith("https://dpaste.com/", ignoreCase = true) ||
            resolved.startsWith("http://dpaste.com/", ignoreCase = true) ->
            if (!resolved.endsWith(".txt", ignoreCase = true)) resolved.trimEnd('/') + ".txt" else resolved
        resolved.startsWith("https://paste.rs/", ignoreCase = true) ||
            resolved.startsWith("http://paste.rs/", ignoreCase = true) -> resolved
        resolved.startsWith("https://dpaste.org/", ignoreCase = true) ||
            resolved.startsWith("http://dpaste.org/", ignoreCase = true) ->
            if (!resolved.endsWith("/raw", ignoreCase = true)) resolved.trimEnd('/') + "/raw" else resolved
        else -> null
    }
    if (shortFetchUrl != null) {
        var fetched: String? = null
        for (attempt in 0..1) {
            fetched = runCatching {
                val c = (java.net.URL(shortFetchUrl).openConnection() as java.net.HttpURLConnection).apply {
                    connectTimeout = 6000
                    readTimeout = 6000
                    instanceFollowRedirects = true
                    setRequestProperty("User-Agent", MICA_HTTP_UA)
                    setRequestProperty("Accept", "text/plain,*/*;q=0.8")
                }
                if (c.responseCode in 200..299) readBoundedHttpText(c.inputStream) else null
            }.getOrNull()
            if (!fetched.isNullOrBlank()) break
        }
        if (!fetched.isNullOrBlank()) resolved = fetched
    }

    // Check opaque MICA:SONG: / MICA:PLAYLIST: payloads and Web /s/#<token> URLs before hierarchical Uri.getQueryParameter calls
    Regex("""MICA:SONG:([A-Za-z0-9_%-]+)""", RegexOption.IGNORE_CASE)
        .find(resolved)?.groupValues?.getOrNull(1)?.let { songParam ->
            return decodeMicaSongPayload(songParam)
        }
    Regex("""/s/#([A-Za-z0-9_%-]+)""", RegexOption.IGNORE_CASE)
        .find(resolved)?.groupValues?.getOrNull(1)?.let { songParam ->
            return decodeMicaSongPayload(songParam)
        }
    extractMicaPlaylistParam(resolved)?.let { cParam ->
        return decodeMicaPlaylistPayload(cParam)
    }

    val parsedResolved = runCatching { Uri.parse(resolved) }.getOrNull()
    val songTitleParam = safeQueryParameter(parsedResolved, "t")?.trim().orEmpty()
    if (songTitleParam.isNotBlank() && (resolved.contains("/s?", ignoreCase = true) || resolved.startsWith("mica://s", ignoreCase = true))) {
        val songArtist = safeQueryParameter(parsedResolved, "a").orEmpty().trim()
        val songThumb = safeQueryParameter(parsedResolved, "i").orEmpty().trim()
        return MicaDeepLinkResult.Song(songTitleParam, songArtist, songThumb)
    }

    return null
}
