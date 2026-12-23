package app.mica.widget

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.core.content.ContextCompat
import app.mica.ArtworkSanitizer
import app.mica.FeedCacheManager
import app.mica.LastPlaybackStore
import app.mica.MainActivity
import app.mica.OnlineImageCache
import app.mica.PlaybackService
import app.mica.TrackArtworkStore
import java.io.File

data class WidgetTrackTile(
    val id: String,
    val title: String,
    val artist: String,
    val coverBitmap: Bitmap?,
)

data class WidgetNowPlayingState(
    val title: String,
    val artist: String,
    val isPlaying: Boolean,
    val coverBitmap: Bitmap?,
    val hasSavedTrack: Boolean,
)

object WidgetStateRepository {
    private fun loadBitmapForTrack(context: Context, uri: String, title: String, thumbUrl: String?): Bitmap? {
        if (!thumbUrl.isNullOrBlank()) {
            OnlineImageCache.get(thumbUrl)?.let { return it }
        }
        val meta = runCatching { TrackArtworkStore.findMeta(context, uri, title) }.getOrNull()
        if (meta != null && meta.localCoverPath.isNotBlank()) {
            val f = File(meta.localCoverPath)
            if (f.exists() && f.length() > 100L) {
                runCatching { BitmapFactory.decodeFile(f.absolutePath) }.getOrNull()?.let { return it }
            }
        }
        if (meta != null && meta.thumbUrl.isNotBlank()) {
            OnlineImageCache.get(meta.thumbUrl)?.let { return it }
        }
        return null
    }

    fun loadNowPlaying(context: Context): WidgetNowPlayingState {
        val saved = LastPlaybackStore.load(context)
        val liveUri = PlaybackService.liveTrackUri
        val liveTitle = PlaybackService.liveTrackTitle
        val liveArtist = PlaybackService.liveTrackArtist
        val liveThumb = PlaybackService.liveTrackThumbUri
        val useLive = !liveTitle.isNullOrBlank() && !liveUri.isNullOrBlank()
        val effectiveUri = if (useLive) liveUri!! else saved?.uri.orEmpty()
        val rawTitle = (if (useLive) liveTitle else saved?.title)?.takeIf { it.isNotBlank() } ?: "MICA"
        val cleanTitle = ArtworkSanitizer.cleanTrackTitleForDisplay(rawTitle)
        val artist = (if (useLive) liveArtist else saved?.artist)?.takeIf { it.isNotBlank() }
            ?: if (useLive || saved != null) "Tap to resume" else "Ready to play"
        val thumb = if (useLive) liveThumb else saved?.thumbUri
        val cover = (if (useLive) PlaybackService.liveTrackArtwork else null)
            ?: if (effectiveUri.isNotBlank()) {
                loadBitmapForTrack(context, effectiveUri, rawTitle, thumb)
            } else {
                null
            }
        return WidgetNowPlayingState(
            title = cleanTitle,
            artist = artist,
            isPlaying = PlaybackService.isCurrentlyPlaying,
            coverBitmap = cover,
            hasSavedTrack = useLive || saved != null,
        )
    }

    fun loadQuickPickTiles(context: Context, limit: Int = 4): List<WidgetTrackTile> {
        val hits = FeedCacheManager.cachedTopHits.value.ifEmpty { FeedCacheManager.defaultCuratedHits() }
        val result = hits.take(limit).map { t ->
            val cover = loadBitmapForTrack(context, t.videoId, t.title, t.thumbUrl)
            WidgetTrackTile(
                id = t.videoId,
                title = ArtworkSanitizer.cleanTrackTitleForDisplay(t.title),
                artist = t.artist,
                coverBitmap = cover,
            )
        }
        return result
    }

    fun sendPlaybackAction(context: Context, action: String) {
        // Resolve "toggle" explicitly to "pause" or "play" so rapid taps never invert state
        val resolvedAction = if (action == "toggle") {
            if (PlaybackService.isCurrentlyPlaying) "pause" else "play"
        } else {
            action
        }
        val intent = Intent(context, PlaybackService::class.java).apply {
            this.action = resolvedAction
        }
        if (PlaybackService.isServiceRunning) {
            runCatching { context.startService(intent) }
                .onFailure { runCatching { ContextCompat.startForegroundService(context, intent) } }
        } else {
            runCatching { ContextCompat.startForegroundService(context, intent) }
        }
        MicaWidgetUpdater.refreshAll(context)
    }

    fun playQuickPick(context: Context, trackId: String) {
        val hits = FeedCacheManager.cachedTopHits.value.ifEmpty { FeedCacheManager.defaultCuratedHits() }
        val idx = hits.indexOfFirst { it.videoId == trackId }.coerceAtLeast(0)
        val intent = Intent(context, PlaybackService::class.java).apply {
            action = "widget_play_pick"
            putExtra(app.mica.MicaMusicWidgetProvider.EXTRA_PICK_INDEX, idx)
        }
        if (PlaybackService.isServiceRunning) {
            runCatching { context.startService(intent) }
                .onFailure { runCatching { ContextCompat.startForegroundService(context, intent) } }
        } else {
            runCatching { ContextCompat.startForegroundService(context, intent) }
        }
    }

    fun openAppIntent(context: Context): Intent =
        Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra("target_tab", "Audio")
        }
}
