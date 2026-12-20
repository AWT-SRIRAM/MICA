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
        syncTileState(isPlaying = PlaybackService.isServiceRunning)
    }

    override fun onClick() {
        super.onClick()
        // Trigger PlaybackService via foreground-service path (works from cold start).
        val intent = Intent(this, PlaybackService::class.java).apply {
            action = "toggle"
        }
        ContextCompat.startForegroundService(this, intent)

        // Optimistically toggle tile visual state for instant feedback.
        val nextActive = qsTile?.state != Tile.STATE_ACTIVE
        syncTileState(isPlaying = nextActive)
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
