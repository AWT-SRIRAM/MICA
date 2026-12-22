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
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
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

class MicaQuickPlayWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val state = WidgetStateRepository.loadNowPlaying(context)
        val backdrop = WidgetGradientUtil.createCroppedCoverWithScrim(
            coverBitmap = state.coverBitmap,
            width = 280,
            height = 280,
            scrimBottomAlpha = 180,
            midnightFallback = !state.isPlaying,
        )
        provideContent {
            QuickPlayContent(state = state, backdrop = backdrop)
        }
    }
}

@Composable
private fun QuickPlayContent(
    state: WidgetNowPlayingState,
    backdrop: android.graphics.Bitmap,
) {
    Box(
        modifier = GlanceModifier
            .fillMaxSize()
            .cornerRadius(24.dp)
            .clickable(actionRunCallback<TogglePlayAction>()),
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
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = state.title,
                maxLines = 1,
                modifier = GlanceModifier.defaultWeight(),
                style = TextStyle(
                    color = ColorProvider(Color.White),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                ),
            )
            Spacer(GlanceModifier.width(8.dp))
            Box(
                modifier = GlanceModifier
                    .size(34.dp)
                    .cornerRadius(17.dp)
                    .background(ColorProvider(Color.White.copy(alpha = 0.28f))),
                contentAlignment = Alignment.Center,
            ) {
                Image(
                    provider = ImageProvider(
                        if (state.isPlaying) R.drawable.ic_notif_pause else R.drawable.ic_notif_play
                    ),
                    contentDescription = if (state.isPlaying) "Pause" else "Play",
                    modifier = GlanceModifier.size(18.dp),
                )
            }
        }
    }
}

class MicaQuickPlayWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = MicaQuickPlayWidget()
}
