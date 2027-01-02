package app.mica

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.support.v4.media.session.MediaSessionCompat
import android.util.Log
import android.view.KeyEvent
import androidx.annotation.OptIn
import androidx.core.content.ContextCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem as Media3Item
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.SimpleBasePlayer.PositionSupplier
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.CommandButton
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture

/**
 * Single AndroidX Media3 [MediaLibraryService] owning Mica's media session,
 * cold-start playback resumption, and Control Center state.
 * Delegates actual audio decoding / DSP directly to LibVLC inside [PlaybackService].
 */
@OptIn(UnstableApi::class)
class MicaMediaLibraryService : MediaLibraryService() {
    companion object {
        private const val TAG = "MicaMediaLibraryService"
        private const val ROOT_ID = "mica_media3_root"
        private const val CMD_TOGGLE_LIKE = "app.mica.CMD_TOGGLE_LIKE"
        private const val CMD_TOGGLE_LOOP_SHUFFLE = "app.mica.CMD_TOGGLE_LOOP_SHUFFLE"
        private val mainHandler = Handler(Looper.getMainLooper())

        @Volatile
        private var activeInstance: MicaMediaLibraryService? = null

        @Volatile
        private var currentLiked = false

        @Volatile
        private var currentShuffle = false

        @Volatile
        private var lastAppliedLiked: Boolean? = null

        @Volatile
        private var lastAppliedShuffle: Boolean? = null

        fun updateCustomActions(liked: Boolean, shuffle: Boolean) {
            currentLiked = liked
            currentShuffle = shuffle
            val svc = activeInstance ?: return
            if (lastAppliedLiked == liked && lastAppliedShuffle == shuffle) return
            mainHandler.post {
                runCatching {
                    svc.mediaLibrarySession?.setCustomLayout(svc.buildCustomLayout(liked, shuffle))
                    lastAppliedLiked = liked
                    lastAppliedShuffle = shuffle
                }
            }
        }

        fun activeCompatToken(): MediaSessionCompat.Token? {
            val platformToken = activeInstance?.mediaLibrarySession?.platformToken ?: return null
            return runCatching { MediaSessionCompat.Token.fromToken(platformToken) }.getOrNull()
        }

        @Volatile private var lastEncodedArtKey: String = ""
        @Volatile private var lastEncodedArtBytes: ByteArray? = null

        private fun encodeArtwork512Jpeg(src: Bitmap): ByteArray? = runCatching {
            val readable = if (android.os.Build.VERSION.SDK_INT >= 26 && src.config == Bitmap.Config.HARDWARE) {
                src.copy(Bitmap.Config.ARGB_8888, false) ?: return null
            } else {
                src
            }
            val side = minOf(readable.width, readable.height)
            if (side <= 0) return null
            val cropX = ((readable.width - side) / 2).coerceAtLeast(0)
            val cropY = ((readable.height - side) / 2).coerceAtLeast(0)
            val square = if (readable.width == readable.height) readable else Bitmap.createBitmap(readable, cropX, cropY, side, side)
            val scaled = if (square.width == 512 && square.height == 512) square else Bitmap.createScaledBitmap(square, 512, 512, true)
            java.io.ByteArrayOutputStream().use { out ->
                scaled.compress(Bitmap.CompressFormat.JPEG, 90, out)
                out.toByteArray()
            }
        }.getOrNull()

        private fun cachedArtwork512Jpeg(cacheKey: String, src: Bitmap): ByteArray? {
            val fullKey = "$cacheKey#${src.generationId}#${src.width}x${src.height}"
            if (fullKey == lastEncodedArtKey && lastEncodedArtBytes != null) {
                return lastEncodedArtBytes
            }
            val encoded = encodeArtwork512Jpeg(src)
            if (encoded != null && encoded.isNotEmpty()) {
                lastEncodedArtKey = fullKey
                lastEncodedArtBytes = encoded
            }
            return encoded
        }

        fun syncFromPlaybackService(
            title: String,
            artist: String,
            album: String,
            uri: String,
            mediaId: String,
            thumbUri: String?,
            positionMs: Long,
            durationMs: Long,
            playing: Boolean,
            buffering: Boolean,
            artworkBitmap: Bitmap? = null,
        ) {
            val update = Runnable {
                val svc = activeInstance ?: return@Runnable
                val metaBuilder = MediaMetadata.Builder()
                    .setTitle(title.ifBlank { "MICA" })
                    .setArtist(artist.ifBlank { album.ifBlank { "MICA" } })
                    .setAlbumTitle(album.ifBlank { "MICA" })
                    .setIsBrowsable(false)
                    .setIsPlayable(true)
                val artCacheKey = "${mediaId.ifBlank { uri }}::${thumbUri.orEmpty()}"
                val jpegBytes = artworkBitmap?.let { cachedArtwork512Jpeg(artCacheKey, it) }
                if (jpegBytes != null && jpegBytes.isNotEmpty()) {
                    metaBuilder.setArtworkData(jpegBytes, MediaMetadata.PICTURE_TYPE_FRONT_COVER)
                }
                if (!thumbUri.isNullOrBlank()) {
                    runCatching { Uri.parse(thumbUri) }.getOrNull()?.let {
                        metaBuilder.setArtworkUri(it)
                    }
                }
                val item = Media3Item.Builder()
                    .setMediaId(mediaId.ifBlank { uri.ifBlank { "mica_track" } })
                    .setUri(uri)
                    .setMediaMetadata(metaBuilder.build())
                    .build()
                svc.bridgePlayer?.updateLiveState(
                    item = if (uri.isNotBlank()) item else null,
                    positionMs = positionMs,
                    durationMs = durationMs,
                    playing = playing,
                    buffering = buffering,
                )
                if (lastAppliedLiked == null || lastAppliedShuffle == null) {
                    runCatching {
                        svc.mediaLibrarySession?.setCustomLayout(svc.buildCustomLayout(currentLiked, currentShuffle))
                        lastAppliedLiked = currentLiked
                        lastAppliedShuffle = currentShuffle
                    }
                }
            }
            if (Looper.myLooper() == Looper.getMainLooper()) {
                update.run()
            } else {
                mainHandler.post(update)
            }
        }
    }

    private var bridgePlayer: MicaBridgePlayer? = null
    private var mediaLibrarySession: MediaLibrarySession? = null

    override fun onCreate() {
        super.onCreate()
        Log.i(TAG, "onCreate()")
        activeInstance = this
        val player = MicaBridgePlayer(applicationContext).also { bridgePlayer = it }
        mediaLibrarySession = MediaLibrarySession.Builder(
            this,
            player,
            object : MediaLibrarySession.Callback {
                override fun onGetLibraryRoot(
                    session: MediaLibrarySession,
                    browser: MediaSession.ControllerInfo,
                    params: LibraryParams?,
                ): ListenableFuture<LibraryResult<Media3Item>> {
                    Log.i(TAG, "onGetLibraryRoot() from ${browser.packageName}")
                    val root = Media3Item.Builder()
                        .setMediaId(ROOT_ID)
                        .setMediaMetadata(
                            MediaMetadata.Builder()
                                .setTitle("MICA")
                                .setIsBrowsable(true)
                                .setIsPlayable(false)
                                .build()
                        )
                        .build()
                    return Futures.immediateFuture(LibraryResult.ofItem(root, params))
                }

                override fun onGetChildren(
                    session: MediaLibrarySession,
                    browser: MediaSession.ControllerInfo,
                    parentId: String,
                    page: Int,
                    pageSize: Int,
                    params: LibraryParams?,
                ): ListenableFuture<LibraryResult<ImmutableList<Media3Item>>> {
                    val saved = LastPlaybackStore.load(applicationContext)
                    val items = if (parentId == ROOT_ID && saved != null) {
                        ImmutableList.of(toMedia3Item(saved))
                    } else {
                        ImmutableList.of()
                    }
                    return Futures.immediateFuture(LibraryResult.ofItemList(items, params))
                }

                override fun onConnect(
                    session: MediaSession,
                    controller: MediaSession.ControllerInfo,
                ): MediaSession.ConnectionResult {
                    val base = super.onConnect(session, controller)
                    val sessionCommands = base.availableSessionCommands.buildUpon()
                        .add(SessionCommand(CMD_TOGGLE_LIKE, android.os.Bundle.EMPTY))
                        .add(SessionCommand(CMD_TOGGLE_LOOP_SHUFFLE, android.os.Bundle.EMPTY))
                        .build()
                    return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                        .setAvailableSessionCommands(sessionCommands)
                        .setAvailablePlayerCommands(base.availablePlayerCommands)
                        .setCustomLayout(buildCustomLayout(currentLiked, currentShuffle))
                        .build()
                }

                override fun onCustomCommand(
                    session: MediaSession,
                    controller: MediaSession.ControllerInfo,
                    customCommand: SessionCommand,
                    args: android.os.Bundle,
                ): ListenableFuture<SessionResult> {
                    when (customCommand.customAction) {
                        CMD_TOGGLE_LIKE -> {
                            currentLiked = !currentLiked
                            dispatchPlaybackCommand(applicationContext, "like", foreground = false)
                            session.setCustomLayout(buildCustomLayout(currentLiked, currentShuffle))
                        }
                        CMD_TOGGLE_LOOP_SHUFFLE -> {
                            currentShuffle = !currentShuffle
                            dispatchPlaybackCommand(
                                applicationContext,
                                if (currentShuffle) "toggle_shuffle" else "toggle_repeat",
                                foreground = false,
                            )
                            session.setCustomLayout(buildCustomLayout(currentLiked, currentShuffle))
                        }
                    }
                    return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                }

                override fun onPlaybackResumption(
                    mediaSession: MediaSession,
                    controller: MediaSession.ControllerInfo,
                ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
                    Log.i(TAG, "onPlaybackResumption() from ${controller.packageName}")
                    val saved = LastPlaybackStore.load(applicationContext)
                        ?: return Futures.immediateFailedFuture(
                            UnsupportedOperationException("No saved Mica playback state")
                        )
                    val item = toMedia3Item(saved)
                    // Never fake STATE_PLAYING before PlaybackService starts an active AudioTrack.
                    bridgePlayer?.updateLiveState(
                        item = item,
                        positionMs = saved.positionMs,
                        durationMs = 0L,
                        playing = false,
                        buffering = true,
                    )
                    dispatchPlaybackCommand(applicationContext, "play", foreground = true)
                    return Futures.immediateFuture(
                        MediaSession.MediaItemsWithStartPosition(
                            listOf(item),
                            0,
                            saved.positionMs,
                        )
                    )
                }

                override fun onMediaButtonEvent(
                    session: MediaSession,
                    controllerInfo: MediaSession.ControllerInfo,
                    intent: Intent,
                ): Boolean {
                    val event = if (android.os.Build.VERSION.SDK_INT >= 33) {
                        intent.getParcelableExtra(Intent.EXTRA_KEY_EVENT, KeyEvent::class.java)
                    } else {
                        @Suppress("DEPRECATION")
                        intent.getParcelableExtra(Intent.EXTRA_KEY_EVENT)
                    }
                    if (event?.action == KeyEvent.ACTION_DOWN) {
                        when (event.keyCode) {
                            KeyEvent.KEYCODE_MEDIA_PLAY -> {
                                Log.i(TAG, "onMediaButtonEvent(PLAY) -> forwarding to PlaybackService")
                                if (LastPlaybackStore.load(applicationContext) != null || PlaybackService.isServiceRunning) {
                                    bridgePlayer?.markBuffering(true)
                                    dispatchPlaybackCommand(applicationContext, "play", foreground = true)
                                }
                                return true
                            }
                            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
                            KeyEvent.KEYCODE_HEADSETHOOK -> {
                                val cmd = if (PlaybackService.isCurrentlyPlaying) "pause" else "play"
                                Log.i(TAG, "onMediaButtonEvent(${event.keyCode}) -> forwarding '$cmd' to PlaybackService")
                                if (cmd == "pause" || LastPlaybackStore.load(applicationContext) != null || PlaybackService.isServiceRunning) {
                                    if (cmd == "play") bridgePlayer?.markBuffering(true)
                                    dispatchPlaybackCommand(applicationContext, cmd, foreground = (cmd == "play"))
                                }
                                return true
                            }
                            KeyEvent.KEYCODE_MEDIA_PAUSE -> {
                                dispatchPlaybackCommand(applicationContext, "pause", foreground = false)
                                return true
                            }
                            KeyEvent.KEYCODE_MEDIA_NEXT -> {
                                dispatchPlaybackCommand(applicationContext, "next", foreground = true)
                                return true
                            }
                            KeyEvent.KEYCODE_MEDIA_PREVIOUS -> {
                                dispatchPlaybackCommand(applicationContext, "previous", foreground = true)
                                return true
                            }
                        }
                    }
                    return super.onMediaButtonEvent(session, controllerInfo, intent)
                }
            }
        ).build()
        mediaLibrarySession?.setCustomLayout(buildCustomLayout(currentLiked, currentShuffle))
        PlaybackService.onMedia3SessionReady()
    }

    private fun buildCustomLayout(liked: Boolean, shuffle: Boolean): ImmutableList<CommandButton> {
        val likeBtn = CommandButton.Builder()
            .setDisplayName(if (liked) "Unlike" else "Like")
            .setIconResId(if (liked) R.drawable.ic_notif_liked else R.drawable.ic_notif_like_add)
            .setSessionCommand(SessionCommand(CMD_TOGGLE_LIKE, android.os.Bundle.EMPTY))
            .setEnabled(true)
            .build()
        val loopBtn = CommandButton.Builder()
            .setDisplayName(if (shuffle) "Shuffle" else "Repeat")
            .setIconResId(if (shuffle) R.drawable.ic_notif_shuffle else R.drawable.ic_notif_repeat)
            .setSessionCommand(SessionCommand(CMD_TOGGLE_LOOP_SHUFFLE, android.os.Bundle.EMPTY))
            .setEnabled(true)
            .build()
        return ImmutableList.of(likeBtn, loopBtn)
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? =
        mediaLibrarySession

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Keep the lightweight Media3 session alive when a resumable track is saved so
        // Control Center stays anchored to Mica instead of falling back to Spotify.
        val hasSaved = LastPlaybackStore.load(applicationContext) != null
        Log.i(TAG, "onTaskRemoved(hasSaved=$hasSaved)")
        if (!hasSaved) {
            stopSelf()
        }
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        Log.i(TAG, "onDestroy()")
        if (activeInstance === this) activeInstance = null
        mediaLibrarySession?.release()
        mediaLibrarySession = null
        bridgePlayer?.release()
        bridgePlayer = null
        super.onDestroy()
    }

    private fun toMedia3Item(saved: SavedLastPlayback): Media3Item {
        val metaBuilder = MediaMetadata.Builder()
            .setTitle(saved.title.ifBlank { "MICA" })
            .setArtist(saved.artist.ifBlank { saved.folder })
            .setIsBrowsable(false)
            .setIsPlayable(true)
        if (!saved.thumbUri.isNullOrBlank()) {
            runCatching { Uri.parse(saved.thumbUri) }.getOrNull()?.let {
                metaBuilder.setArtworkUri(it)
            }
        }
        runCatching {
            val meta = TrackArtworkStore.findMeta(applicationContext, saved.uri, saved.title)
            val coverFile = meta?.localCoverPath?.takeIf { it.isNotBlank() }?.let { java.io.File(it) }
            if (coverFile != null && coverFile.exists() && coverFile.length() > 512) {
                val bmp = android.graphics.BitmapFactory.decodeFile(coverFile.absolutePath)
                bmp?.let(::encodeArtwork512Jpeg)?.takeIf { it.isNotEmpty() }?.let { bytes ->
                    metaBuilder.setArtworkData(bytes, MediaMetadata.PICTURE_TYPE_FRONT_COVER)
                }
            }
        }
        return Media3Item.Builder()
            .setMediaId(saved.sourceVideoId.ifBlank { saved.uri })
            .setUri(saved.uri)
            .setMediaMetadata(metaBuilder.build())
            .build()
    }

    private fun dispatchPlaybackCommand(context: Context, action: String, foreground: Boolean) {
        val intent = Intent(context, PlaybackService::class.java).setAction(action)
        runCatching {
            if (foreground) {
                ContextCompat.startForegroundService(context, intent)
            } else {
                context.startService(intent)
            }
        }.onFailure { err ->
            Log.e(TAG, "Failed dispatching '$action' to PlaybackService", err)
        }
    }

    private inner class MicaBridgePlayer(
        private val appContext: Context,
    ) : SimpleBasePlayer(Looper.getMainLooper()) {
        private var currentItem: Media3Item? = LastPlaybackStore.load(appContext)?.let(::toMedia3Item)
        private var currentPositionMs: Long = LastPlaybackStore.load(appContext)?.positionMs ?: 0L
        private var currentDurationMs: Long = 0L
        private var isPlayingNow: Boolean = false
        private var isBufferingNow: Boolean = false

        fun updateLiveState(
            item: Media3Item?,
            positionMs: Long,
            durationMs: Long,
            playing: Boolean,
            buffering: Boolean,
        ) {
            currentItem = item
            currentPositionMs = positionMs.coerceAtLeast(0L)
            currentDurationMs = if (item == null) 0L else if (durationMs > 0L) durationMs else currentDurationMs
            isPlayingNow = playing
            isBufferingNow = buffering
            invalidateState()
        }

        fun markBuffering(buffering: Boolean) {
            if (!isPlayingNow) {
                isBufferingNow = buffering
                invalidateState()
            }
        }

        override fun getState(): State {
            val saved = currentItem ?: LastPlaybackStore.load(appContext)?.let {
                currentPositionMs = it.positionMs
                toMedia3Item(it).also { item -> currentItem = item }
            }
            val commands = Player.Commands.Builder()
                .addAll(
                    Player.COMMAND_PLAY_PAUSE,
                    Player.COMMAND_PREPARE,
                    Player.COMMAND_STOP,
                    Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM,
                    Player.COMMAND_SEEK_TO_NEXT,
                    Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
                    Player.COMMAND_SEEK_TO_PREVIOUS,
                    Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
                    Player.COMMAND_GET_CURRENT_MEDIA_ITEM,
                    Player.COMMAND_GET_MEDIA_ITEMS_METADATA,
                    Player.COMMAND_SET_MEDIA_ITEM,
                    Player.COMMAND_CHANGE_MEDIA_ITEMS,
                )
                .build()

            val playbackState = when {
                saved == null -> Player.STATE_IDLE
                isBufferingNow && !isPlayingNow -> Player.STATE_BUFFERING
                else -> Player.STATE_READY
            }

            val builder = State.Builder()
                .setAvailableCommands(commands)
                .setPlayWhenReady(isPlayingNow, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
                .setPlaybackState(playbackState)
                .setContentPositionMs(PositionSupplier { currentPositionMs })

            if (saved != null) {
                val itemBuilder = MediaItemData.Builder(saved.mediaId)
                    .setMediaItem(saved)
                    .setMediaMetadata(saved.mediaMetadata)
                    .setIsSeekable(currentDurationMs > 0L)
                if (currentDurationMs > 0L) {
                    itemBuilder.setDurationUs(currentDurationMs * 1000L)
                } else {
                    itemBuilder.setDurationUs(C.TIME_UNSET)
                }
                builder
                    .setPlaylist(listOf(itemBuilder.build()))
                    .setCurrentMediaItemIndex(0)
            }
            return builder.build()
        }

        override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> {
            // Never optimistically report STATE_PLAYING until PlaybackService opens an active AudioTrack.
            if (playWhenReady) {
                isPlayingNow = false
                isBufferingNow = true
            } else {
                isPlayingNow = false
                isBufferingNow = false
            }
            Log.i(TAG, "handleSetPlayWhenReady($playWhenReady)")
            dispatchPlaybackCommand(
                appContext,
                if (playWhenReady) "play" else "pause",
                foreground = playWhenReady,
            )
            invalidateState()
            return Futures.immediateVoidFuture()
        }

        override fun handlePrepare(): ListenableFuture<*> {
            invalidateState()
            return Futures.immediateVoidFuture()
        }

        override fun handleRelease(): ListenableFuture<*> = Futures.immediateVoidFuture()

        override fun handleStop(): ListenableFuture<*> {
            isPlayingNow = false
            dispatchPlaybackCommand(appContext, "pause", foreground = false)
            invalidateState()
            return Futures.immediateVoidFuture()
        }

        override fun handleSetMediaItems(
            mediaItems: List<Media3Item>,
            startIndex: Int,
            startPositionMs: Long,
        ): ListenableFuture<*> {
            currentItem = mediaItems.getOrNull(startIndex.coerceAtLeast(0))
            if (startPositionMs >= 0L) {
                currentPositionMs = startPositionMs
            }
            invalidateState()
            return Futures.immediateVoidFuture()
        }

        override fun handleSeek(
            mediaItemIndex: Int,
            positionMs: Long,
            seekCommand: Int,
        ): ListenableFuture<*> {
            when (seekCommand) {
                Player.COMMAND_SEEK_TO_NEXT,
                Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM -> {
                    dispatchPlaybackCommand(appContext, "next", foreground = true)
                }
                Player.COMMAND_SEEK_TO_PREVIOUS,
                Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM -> {
                    dispatchPlaybackCommand(appContext, "previous", foreground = true)
                }
                else -> {
                    if (positionMs >= 0L) {
                        currentPositionMs = positionMs
                        runCatching {
                            val seekIntent = Intent(appContext, PlaybackService::class.java).apply {
                                action = "seek"
                                putExtra("position_ms", positionMs)
                            }
                            ContextCompat.startForegroundService(appContext, seekIntent)
                        }
                    }
                }
            }
            invalidateState()
            return Futures.immediateVoidFuture()
        }
    }
}
