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
import androidx.glance.layout.fillMaxHeight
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

class MicaNowPlayingWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val state = WidgetStateRepository.loadNowPlaying(context)
        val gradient = WidgetGradientUtil.createAlbumGradientBitmap(
            coverBitmap = state.coverBitmap,
            width = 240,
            height = 120,
            midnightFallback = !state.hasSavedTrack,
        )
        val openIntent = WidgetStateRepository.openAppIntent(context)
        provideContent {
            NowPlayingContent(state = state, gradient = gradient, openIntent = openIntent)
        }
    }
}

@Composable
private fun NowPlayingContent(
    state: WidgetNowPlayingState,
    gradient: android.graphics.Bitmap,
    openIntent: android.content.Intent,
) {
    Box(
        modifier = GlanceModifier
            .fillMaxSize()
            .cornerRadius(26.dp)
            .background(ImageProvider(gradient))
            .clickable(actionStartActivity(openIntent))
            .padding(14.dp),
    ) {
        Row(
            modifier = GlanceModifier.fillMaxSize(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                modifier = GlanceModifier.defaultWeight().fillMaxHeight(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = if (state.isPlaying) "MICA  •  PLAYING" else "MICA",
                    style = TextStyle(
                        color = ColorProvider(Color.White.copy(alpha = 0.8f)),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                )
                Spacer(GlanceModifier.height(4.dp))
                Text(
                    text = state.title,
                    maxLines = 1,
                    style = TextStyle(
                        color = ColorProvider(Color.White),
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                )
                Text(
                    text = state.artist,
                    maxLines = 1,
                    style = TextStyle(
                        color = ColorProvider(Color.White.copy(alpha = 0.82f)),
                        fontSize = 12.sp,
                    ),
                )
                Spacer(GlanceModifier.height(10.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(
                        modifier = GlanceModifier
                            .size(34.dp)
                            .cornerRadius(17.dp)
                            .background(ColorProvider(Color.White.copy(alpha = 0.22f)))
                            .clickable(actionRunCallback<PrevTrackAction>()),
                        contentAlignment = Alignment.Center,
                    ) {
                        Image(
                            provider = ImageProvider(R.drawable.ic_notif_prev),
                            contentDescription = "Previous",
                            modifier = GlanceModifier.size(18.dp),
                        )
                    }
                    Spacer(GlanceModifier.width(8.dp))
                    Box(
                        modifier = GlanceModifier
                            .size(40.dp)
                            .cornerRadius(20.dp)
                            .background(ColorProvider(Color.White.copy(alpha = 0.34f)))
                            .clickable(actionRunCallback<TogglePlayAction>()),
                        contentAlignment = Alignment.Center,
                    ) {
                        Image(
                            provider = ImageProvider(
                                if (state.isPlaying) R.drawable.ic_notif_pause else R.drawable.ic_notif_play
                            ),
                            contentDescription = if (state.isPlaying) "Pause" else "Play",
                            modifier = GlanceModifier.size(22.dp),
                        )
                    }
                    Spacer(GlanceModifier.width(8.dp))
                    Box(
                        modifier = GlanceModifier
                            .size(34.dp)
                            .cornerRadius(17.dp)
                            .background(ColorProvider(Color.White.copy(alpha = 0.22f)))
                            .clickable(actionRunCallback<NextTrackAction>()),
                        contentAlignment = Alignment.Center,
                    ) {
                        Image(
                            provider = ImageProvider(R.drawable.ic_notif_next),
                            contentDescription = "Next",
                            modifier = GlanceModifier.size(18.dp),
                        )
                    }
                }
            }
            Spacer(GlanceModifier.width(12.dp))
            if (state.coverBitmap != null) {
                Image(
                    provider = ImageProvider(state.coverBitmap),
                    contentDescription = state.title,
                    contentScale = ContentScale.Crop,
                    modifier = GlanceModifier.size(86.dp).cornerRadius(18.dp),
                )
            } else {
                Box(
                    modifier = GlanceModifier
                        .size(86.dp)
                        .cornerRadius(18.dp)
                        .background(ColorProvider(Color.White.copy(alpha = 0.16f))),
                    contentAlignment = Alignment.Center,
                ) {
                    Image(
                        provider = ImageProvider(R.drawable.ic_mica_qs_tile),
                        contentDescription = "MICA",
                        modifier = GlanceModifier.size(40.dp),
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
