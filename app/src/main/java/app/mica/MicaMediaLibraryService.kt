package app.mica

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Looper
import android.util.Log
import androidx.annotation.OptIn
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem as Media3Item
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.SimpleBasePlayer.PositionSupplier
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture

/**
 * Thin AndroidX Media3 bridge that delegates cold-start playback resumption and
 * transport controls directly to the existing LibVLC-backed [PlaybackService]
 * without duplicating player state.
 */
@OptIn(UnstableApi::class)
class MicaMediaLibraryService : MediaLibraryService() {
    companion object {
        private const val TAG = "MicaMediaLibraryService"
        private const val ROOT_ID = "mica_media3_root"
    }

    private var bridgePlayer: MicaBridgePlayer? = null
    private var mediaLibrarySession: MediaLibrarySession? = null

    override fun onCreate() {
        super.onCreate()
        Log.i(TAG, "onCreate()")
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
                    bridgePlayer?.updateSavedItem(item, saved.positionMs, playing = true)
                    dispatchPlaybackCommand(applicationContext, "play", foreground = true)
                    return Futures.immediateFuture(
                        MediaSession.MediaItemsWithStartPosition(
                            listOf(item),
                            0,
                            saved.positionMs,
                        )
                    )
                }
            }
        ).build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? =
        mediaLibrarySession

    override fun onTaskRemoved(rootIntent: Intent?) {
        Log.i(TAG, "onTaskRemoved() -> stopSelf()")
        stopSelf()
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        Log.i(TAG, "onDestroy()")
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
        private var isPlayingNow: Boolean = false

        fun updateSavedItem(item: Media3Item, positionMs: Long, playing: Boolean) {
            currentItem = item
            currentPositionMs = positionMs.coerceAtLeast(0L)
            isPlayingNow = playing
            invalidateState()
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

            val builder = State.Builder()
                .setAvailableCommands(commands)
                .setPlayWhenReady(isPlayingNow, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
                .setPlaybackState(if (saved != null) Player.STATE_READY else Player.STATE_IDLE)
                .setContentPositionMs(PositionSupplier { currentPositionMs })

            if (saved != null) {
                val itemData = MediaItemData.Builder(saved.mediaId)
                    .setMediaItem(saved)
                    .setMediaMetadata(saved.mediaMetadata)
                    .build()
                builder
                    .setPlaylist(listOf(itemData))
                    .setCurrentMediaItemIndex(0)
            }
            return builder.build()
        }

        override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> {
            isPlayingNow = playWhenReady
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
                    if (positionMs >= 0L) currentPositionMs = positionMs
                }
            }
            invalidateState()
            return Futures.immediateVoidFuture()
        }
    }
}
