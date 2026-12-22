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
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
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

class MicaQuickPlayWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val state = WidgetStateRepository.loadNowPlaying(context)
        val gradient = WidgetGradientUtil.createAlbumGradientBitmap(
            coverBitmap = state.coverBitmap,
            width = 160,
            height = 160,
            midnightFallback = !state.isPlaying,
        )
        val openIntent = WidgetStateRepository.openAppIntent(context)
        provideContent {
            QuickPlayContent(state = state, gradient = gradient, openIntent = openIntent)
        }
    }
}

@Composable
private fun QuickPlayContent(
    state: WidgetNowPlayingState,
    gradient: android.graphics.Bitmap,
    openIntent: android.content.Intent,
) {
    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .cornerRadius(26.dp)
            .background(ImageProvider(gradient))
            .clickable(actionRunCallback<TogglePlayAction>())
            .padding(12.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Row(
            modifier = GlanceModifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = GlanceModifier
                    .size(24.dp)
                    .cornerRadius(8.dp)
                    .clickable(actionStartActivity(openIntent)),
                contentAlignment = Alignment.Center,
            ) {
                Image(
                    provider = ImageProvider(R.drawable.ic_mica_qs_tile),
                    contentDescription = "Open MICA",
                    modifier = GlanceModifier.size(20.dp),
                )
            }
            Spacer(GlanceModifier.width(6.dp))
            Text(
                text = if (state.isPlaying) "Playing" else "Resume?",
                maxLines = 1,
                style = TextStyle(
                    color = ColorProvider(Color.White),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                ),
            )
        }
        Spacer(GlanceModifier.height(4.dp))
        Text(
            text = state.title,
            maxLines = 1,
            style = TextStyle(
                color = ColorProvider(Color.White.copy(alpha = 0.85f)),
                fontSize = 11.5.sp,
            ),
        )
        Spacer(GlanceModifier.defaultWeight())
        Box(
            modifier = GlanceModifier.fillMaxWidth(),
            contentAlignment = Alignment.Center,
        ) {
            if (state.coverBitmap != null) {
                Image(
                    provider = ImageProvider(state.coverBitmap),
                    contentDescription = state.title,
                    contentScale = ContentScale.Crop,
                    modifier = GlanceModifier.size(72.dp).cornerRadius(16.dp),
                )
            } else {
                Box(
                    modifier = GlanceModifier
                        .size(72.dp)
                        .cornerRadius(16.dp)
                        .background(ColorProvider(Color.White.copy(alpha = 0.16f))),
                    contentAlignment = Alignment.Center,
                ) {
                    Image(
                        provider = ImageProvider(R.drawable.ic_notif_play),
                        contentDescription = "Play",
                        modifier = GlanceModifier.size(30.dp),
                    )
                }
            }
        }
    }
}

class MicaQuickPlayWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = MicaQuickPlayWidget()
}
