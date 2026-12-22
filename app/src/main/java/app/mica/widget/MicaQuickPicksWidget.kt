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
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ContentScale
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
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
        val tiles = WidgetStateRepository.loadQuickPickTiles(context, limit = 4)
        val openIntent = WidgetStateRepository.openAppIntent(context)
        provideContent {
            QuickPicksWidgetContent(tiles = tiles, openIntent = openIntent)
        }
    }
}

@Composable
private fun QuickPicksWidgetContent(
    tiles: List<WidgetTrackTile>,
    openIntent: android.content.Intent,
) {
    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .cornerRadius(24.dp)
            .background(ColorProvider(Color(0xFF14161F)))
            .clickable(actionStartActivity(openIntent))
            .padding(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Image(
                provider = ImageProvider(R.drawable.ic_mica_qs_tile),
                contentDescription = "MICA",
                modifier = GlanceModifier.size(16.dp),
            )
            Spacer(GlanceModifier.width(6.dp))
            Text(
                text = "MICA  •  Quick Picks",
                style = TextStyle(
                    color = ColorProvider(Color.White),
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Bold,
                ),
            )
        }
        Spacer(GlanceModifier.height(10.dp))
        Row(
            modifier = GlanceModifier.fillMaxWidth().defaultWeight(),
            horizontalAlignment = Alignment.Horizontal.CenterHorizontally,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            tiles.take(4).forEachIndexed { index, tile ->
                Column(
                    modifier = GlanceModifier
                        .defaultWeight()
                        .clickable(
                            actionRunCallback<PlayTrackTileAction>(
                                actionParametersOf(KEY_TRACK_ID to tile.id)
                            )
                        ),
                    horizontalAlignment = Alignment.Horizontal.CenterHorizontally,
                ) {
                    if (tile.coverBitmap != null) {
                        Image(
                            provider = ImageProvider(tile.coverBitmap),
                            contentDescription = tile.title,
                            contentScale = ContentScale.Crop,
                            modifier = GlanceModifier.size(62.dp).cornerRadius(14.dp),
                        )
                    } else {
                        Box(
                            modifier = GlanceModifier
                                .size(62.dp)
                                .cornerRadius(14.dp)
                                .background(ColorProvider(Color(0xFF262A38))),
                            contentAlignment = Alignment.Center,
                        ) {
                            Image(
                                provider = ImageProvider(R.drawable.ic_notif_play),
                                contentDescription = "Play",
                                modifier = GlanceModifier.size(20.dp),
                            )
                        }
                    }
                    Spacer(GlanceModifier.height(5.dp))
                    Text(
                        text = tile.title,
                        maxLines = 1,
                        style = TextStyle(
                            color = ColorProvider(Color(0xFFD0D5E2)),
                            fontSize = 10.5.sp,
                        ),
                    )
                }
                if (index < 3) Spacer(GlanceModifier.width(8.dp))
            }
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
