package app.mica.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.ContentScale
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxHeight
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import app.mica.R

private val KEY_TRACK_ID = ActionParameters.Key<String>("track_id")

class MicaQuickPicksWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val nowPlaying = WidgetStateRepository.loadNowPlaying(context)
        val tiles = WidgetStateRepository.loadQuickPickTiles(context, limit = 4).map { tile ->
            tile.copy(
                coverBitmap = WidgetGradientUtil.createCroppedCoverWithScrim(
                    coverBitmap = tile.coverBitmap,
                    width = 180,
                    height = 240,
                    scrimBottomAlpha = 185,
                    midnightFallback = false,
                )
            )
        }
        provideContent {
            QuickPicksWidgetContent(tiles = tiles, nowPlaying = nowPlaying)
        }
    }
}

@Composable
private fun QuickPicksWidgetContent(
    tiles: List<WidgetTrackTile>,
    nowPlaying: WidgetNowPlayingState,
) {
    val activeTitleLower = nowPlaying.title.trim().lowercase()
    Row(
        modifier = GlanceModifier
            .fillMaxSize()
            .cornerRadius(22.dp)
            .background(ColorProvider(Color(0xFF14161F)))
            .padding(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        tiles.take(4).forEachIndexed { index, tile ->
            val isThisTrack = activeTitleLower.isNotBlank() &&
                tile.title.trim().lowercase() == activeTitleLower
            val isThisPlaying = isThisTrack && nowPlaying.isPlaying
            Box(
                modifier = GlanceModifier
                    .defaultWeight()
                    .fillMaxHeight()
                    .cornerRadius(15.dp)
                    .clickable(
                        if (isThisTrack) {
                            actionRunCallback<TogglePlayAction>()
                        } else {
                            actionRunCallback<PlayTrackTileAction>(
                                actionParametersOf(KEY_TRACK_ID to tile.id)
                            )
                        }
                    ),
                contentAlignment = Alignment.BottomStart,
            ) {
                if (tile.coverBitmap != null) {
                    Image(
                        provider = ImageProvider(tile.coverBitmap),
                        contentDescription = tile.title,
                        contentScale = ContentScale.Crop,
                        modifier = GlanceModifier.fillMaxSize(),
                    )
                } else {
                    Box(
                        modifier = GlanceModifier
                            .fillMaxSize()
                            .background(ColorProvider(Color(0xFF262A38))),
                        contentAlignment = Alignment.Center,
                    ) {
                        Image(
                            provider = ImageProvider(
                                if (isThisPlaying) R.drawable.ic_notif_pause else R.drawable.ic_notif_play
                            ),
                            contentDescription = if (isThisPlaying) "Pause" else "Play",
                            modifier = GlanceModifier.size(20.dp),
                        )
                    }
                }
                if (isThisTrack) {
                    Box(
                        modifier = GlanceModifier
                            .fillMaxSize()
                            .padding(6.dp),
                        contentAlignment = Alignment.TopEnd,
                    ) {
                        Box(
                            modifier = GlanceModifier
                                .size(24.dp)
                                .cornerRadius(12.dp)
                                .background(ColorProvider(Color.Black.copy(alpha = 0.62f))),
                            contentAlignment = Alignment.Center,
                        ) {
                            Image(
                                provider = ImageProvider(
                                    if (isThisPlaying) R.drawable.ic_notif_pause else R.drawable.ic_notif_play
                                ),
                                contentDescription = if (isThisPlaying) "Pause" else "Play",
                                modifier = GlanceModifier.size(14.dp),
                            )
                        }
                    }
                }
                Text(
                    text = tile.title,
                    maxLines = 1,
                    modifier = GlanceModifier
                        .fillMaxWidth()
                        .padding(horizontal = 7.dp, vertical = 7.dp),
                    style = TextStyle(
                        color = ColorProvider(Color.White),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                    ),
                )
            }
            if (index < 3) Spacer(GlanceModifier.width(6.dp))
        }
    }
}

class PlayTrackTileAction : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters,
    ) {
        val trackId = parameters[KEY_TRACK_ID] ?: return
        WidgetStateRepository.playQuickPick(context, trackId)
    }
}

class MicaQuickPicksWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = MicaQuickPicksWidget()
}
