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
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import app.mica.R

class MicaNowPlayingWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val state = WidgetStateRepository.loadNowPlaying(context)
        val backdrop = WidgetGradientUtil.createCroppedCoverWithScrim(
            coverBitmap = state.coverBitmap,
            width = 480,
            height = 240,
            scrimBottomAlpha = 195,
            midnightFallback = !state.hasSavedTrack,
        )
        val openIntent = WidgetStateRepository.openAppIntent(context)
        provideContent {
            NowPlayingContent(state = state, backdrop = backdrop, openIntent = openIntent)
        }
    }
}

@Composable
private fun NowPlayingContent(
    state: WidgetNowPlayingState,
    backdrop: android.graphics.Bitmap,
    openIntent: android.content.Intent,
) {
    Box(
        modifier = GlanceModifier
            .fillMaxSize()
            .cornerRadius(24.dp),
        contentAlignment = Alignment.BottomStart,
    ) {
        Image(
            provider = ImageProvider(backdrop),
            contentDescription = state.title,
            contentScale = ContentScale.Crop,
            modifier = GlanceModifier.fillMaxSize(),
        )
        Row(
            modifier = GlanceModifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            Column(
                modifier = GlanceModifier
                    .defaultWeight()
                    .clickable(actionStartActivity(openIntent)),
            ) {
                Text(
                    text = state.title,
                    maxLines = 1,
                    style = TextStyle(
                        color = ColorProvider(Color.White),
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                )
                Text(
                    text = state.artist,
                    maxLines = 1,
                    style = TextStyle(
                        color = ColorProvider(Color.White.copy(alpha = 0.78f)),
                        fontSize = 12.sp,
                    ),
                )
            }
            Spacer(GlanceModifier.width(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = GlanceModifier
                        .size(34.dp)
                        .cornerRadius(17.dp)
                        .background(ColorProvider(Color.Black.copy(alpha = 0.34f)))
                        .clickable(actionRunCallback<PrevTrackAction>()),
                    contentAlignment = Alignment.Center,
                ) {
                    Image(
                        provider = ImageProvider(R.drawable.ic_notif_prev),
                        contentDescription = "Previous",
                        modifier = GlanceModifier.size(16.dp),
                    )
                }
                Spacer(GlanceModifier.width(6.dp))
                Box(
                    modifier = GlanceModifier
                        .size(40.dp)
                        .cornerRadius(20.dp)
                        .background(ColorProvider(Color.White.copy(alpha = 0.28f)))
                        .clickable(actionRunCallback<TogglePlayAction>()),
                    contentAlignment = Alignment.Center,
                ) {
                    Image(
                        provider = ImageProvider(
                            if (state.isPlaying) R.drawable.ic_notif_pause else R.drawable.ic_notif_play
                        ),
                        contentDescription = if (state.isPlaying) "Pause" else "Play",
                        modifier = GlanceModifier.size(20.dp),
                    )
                }
                Spacer(GlanceModifier.width(6.dp))
                Box(
                    modifier = GlanceModifier
                        .size(34.dp)
                        .cornerRadius(17.dp)
                        .background(ColorProvider(Color.Black.copy(alpha = 0.34f)))
                        .clickable(actionRunCallback<NextTrackAction>()),
                    contentAlignment = Alignment.Center,
                ) {
                    Image(
                        provider = ImageProvider(R.drawable.ic_notif_next),
                        contentDescription = "Next",
                        modifier = GlanceModifier.size(16.dp),
                    )
                }
            }
        }
    }
}

class PrevTrackAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        WidgetStateRepository.sendPlaybackAction(context, "previous")
    }
}

class TogglePlayAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        WidgetStateRepository.sendPlaybackAction(context, "toggle")
    }
}

class NextTrackAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        WidgetStateRepository.sendPlaybackAction(context, "next")
    }
}

class MicaNowPlayingWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = MicaNowPlayingWidget()
}
