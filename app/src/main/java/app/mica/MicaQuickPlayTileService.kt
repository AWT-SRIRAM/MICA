package app.mica

import android.content.Intent
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import androidx.core.content.ContextCompat

class MicaQuickPlayTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        syncTileState()
    }

    override fun onClick() {
        super.onClick()
        // Trigger PlaybackService via foreground-service path (works from cold start).
        val intent = Intent(this, PlaybackService::class.java).apply {
            action = "toggle"
        }
        ContextCompat.startForegroundService(this, intent)

        // Optimistically toggle tile visual state for instant feedback.
        qsTile?.let { tile ->
            tile.label = "Mica Play"
            tile.state = if (tile.state == Tile.STATE_ACTIVE) Tile.STATE_INACTIVE else Tile.STATE_ACTIVE
            tile.updateTile()
        }
    }

    private fun syncTileState() {
        qsTile?.let { tile ->
            tile.label = "Mica Play"
            tile.state = Tile.STATE_INACTIVE
            tile.updateTile()
        }
    }
}
