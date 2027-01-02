package app.mica

import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import androidx.core.content.ContextCompat

class MicaQuickPlayTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        syncTileState(isPlaying = PlaybackService.isCurrentlyPlaying)
    }

    override fun onClick() {
        super.onClick()
        // Explicitly send "play" when idle so PlaybackService cold-starts & resumes the last track
        // (autoPlay = true) instead of just launching MainActivity idle or flipping a stale toggle state.
        val isPlayingNow = PlaybackService.isCurrentlyPlaying
        val serviceAction = if (isPlayingNow) "pause" else "play"
        val intent = Intent(this, PlaybackService::class.java).apply {
            action = serviceAction
        }
        val started = runCatching {
            ContextCompat.startForegroundService(this, intent)
            true
        }.getOrDefault(false)

        if (!started) {
            val openIntent = Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
                putExtra("show_player", true)
                if (!isPlayingNow) putExtra("auto_play", true)
            }
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    val pi = android.app.PendingIntent.getActivity(
                        this,
                        0,
                        openIntent,
                        android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT,
                    )
                    startActivityAndCollapse(pi)
                } else {
                    @Suppress("DEPRECATION")
                    startActivityAndCollapse(openIntent)
                }
            }
            syncTileState(isPlaying = isPlayingNow)
            return
        }

        // Optimistically flip based on actual current playback state for instant feedback.
        syncTileState(isPlaying = !isPlayingNow)
    }

    private fun syncTileState(isPlaying: Boolean) {
        qsTile?.let { tile ->
            tile.label = "MICA"
            tile.icon = Icon.createWithResource(this, R.drawable.ic_mica_qs_tile)
            tile.state = if (isPlaying) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                tile.subtitle = if (isPlaying) "Playing" else "Tap to play"
            }
            tile.updateTile()
        }
    }
}
