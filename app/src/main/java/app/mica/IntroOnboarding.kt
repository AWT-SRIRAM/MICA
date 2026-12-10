package app.mica

import android.content.Context
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

data class IntroSlide(
    val title: String,
    val subtitle: String,
    val description: String,
    val icon: ImageVector,
    val accentColor: Color,
    val isPermissionSlide: Boolean = false,
)

val introSlides = listOf(
    IntroSlide(
        title = "Welcome to MICA",
        subtitle = "The Universe of Entertainment",
        description = "Crafted for pristine lossless music, cinematic 4K video with PiP, and ad-free YouTube in one fast liquid-glass player.",
        icon = Icons.Rounded.GraphicEq,
        accentColor = Color(0xFF6366F1),
    ),
    IntroSlide(
        title = "Ad-Free YouTube & PiP",
        subtitle = "Instant Play, Zero Interruptions",
        description = "Skip pre-roll and Shorts ads automatically, keep YouTube playing in PiP or background, and stream web videos in 4K.",
        icon = Icons.Rounded.Shield,
        accentColor = Color(0xFF06B6D4),
    ),
    IntroSlide(
        title = "Lossless Music & Short Links",
        subtitle = "100+ Playlists & Branded Sharing",
        description = "Stream curated Tamil & global collections and share any song or playlist with a clean MICA link that opens straight in-app.",
        icon = Icons.Rounded.MusicNote,
        accentColor = Color(0xFFEC4899),
    ),
    IntroSlide(
        title = "Studio Subtitles & Gestures",
        subtitle = "Dual Captions & Fluid Controls",
        description = "Pinch to zoom, slide for brightness & volume, and enjoy dual-language subtitles synced automatically.",
        icon = Icons.Rounded.Subtitles,
        accentColor = Color(0xFFF59E0B),
    ),
    IntroSlide(
        title = "Honest Permissions & Storage",
        subtitle = "Privacy-First On Your Device",
        description = "MICA only requests local media access to organize your library and notifications for lock-screen playback controls.",
        icon = Icons.Rounded.FolderOpen,
        accentColor = Color(0xFF10B981),
        isPermissionSlide = true,
    ),
)

object IntroManager {
    private const val PREF_KEY = "intro_completed_v081"

    fun isIntroCompleted(context: Context): Boolean {
        return Store.prefs(context).getBoolean(PREF_KEY, false)
    }

    fun markIntroCompleted(context: Context) {
        Store.prefs(context).edit().putBoolean(PREF_KEY, true).apply()
    }

    fun resetIntro(context: Context) {
        Store.prefs(context).edit().putBoolean(PREF_KEY, false).apply()
    }
}

@Composable
fun IntroOnboardingScreen(
    onFinished: () -> Unit,
) {
    val context = LocalContext.current
    val pagerState = rememberPagerState(pageCount = { introSlides.size })
    val scope = rememberCoroutineScope()

    val targetAccent = introSlides[pagerState.currentPage].accentColor
    val currentAccent by animateColorAsState(
        targetValue = targetAccent,
        animationSpec = tween(420, easing = FastOutSlowInEasing),
        label = "intro_accent",
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF070A12))
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        // Animated atmospheric radial glow
        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .height(420.dp)
                .background(
                    Brush.radialGradient(
                        colors = listOf(
                            currentAccent.copy(alpha = 0.28f),
                            Color.Transparent,
                        ),
                        radius = 850f,
                    )
                )
        )

        Column(modifier = Modifier.fillMaxSize()) {
            // Top Bar with MICA wordmark & Skip
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "MICA",
                    color = Color.White,
                    fontSize = 19.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = 3.sp,
                )

                if (pagerState.currentPage < introSlides.size - 1) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(20.dp))
                            .background(Color.White.copy(alpha = 0.1f))
                            .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(20.dp))
                            .clickable {
                                IntroManager.markIntroCompleted(context)
                                (context as? MainActivity)?.requestAccess()
                                onFinished()
                            }
                            .padding(horizontal = 14.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = "Skip",
                            color = Color.White.copy(alpha = 0.8f),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
            }

            // Carousel Pager
            HorizontalPager(
                state = pagerState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) { page ->
                val slide = introSlides[page]
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    // Glowing Glass Crest
                    Box(
                        modifier = Modifier
                            .size(106.dp)
                            .clip(CircleShape)
                            .background(slide.accentColor.copy(alpha = 0.14f))
                            .border(1.dp, slide.accentColor.copy(alpha = 0.35f), CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(74.dp)
                                .clip(CircleShape)
                                .background(slide.accentColor.copy(alpha = 0.26f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = slide.icon,
                                contentDescription = null,
                                tint = slide.accentColor,
                                modifier = Modifier.size(40.dp),
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(24.dp))

                    Text(
                        text = slide.title,
                        color = Color.White,
                        fontSize = 27.sp,
                        fontWeight = FontWeight.ExtraBold,
                        textAlign = TextAlign.Center,
                    )

                    Spacer(modifier = Modifier.height(6.dp))

                    Text(
                        text = slide.subtitle,
                        color = slide.accentColor,
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center,
                    )

                    Spacer(modifier = Modifier.height(14.dp))

                    Text(
                        text = slide.description,
                        color = Color.White.copy(alpha = 0.7f),
                        fontSize = 13.5.sp,
                        lineHeight = 20.sp,
                        textAlign = TextAlign.Center,
                    )

                    Spacer(modifier = Modifier.height(22.dp))

                    // Interactive slide mini-widget
                    IntroSlideDemoCard(
                        page = page,
                        accentColor = slide.accentColor,
                        context = context,
                    )
                }
            }

            // Bottom Navigation and Action Button
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 22.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    repeat(introSlides.size) { index ->
                        val isSelected = pagerState.currentPage == index
                        val dotWidth by animateDpAsState(
                            targetValue = if (isSelected) 26.dp else 7.dp,
                            animationSpec = tween(260),
                            label = "dot_w",
                        )
                        Box(
                            modifier = Modifier
                                .height(7.dp)
                                .width(dotWidth)
                                .clip(RoundedCornerShape(4.dp))
                                .background(
                                    if (isSelected) currentAccent else Color.White.copy(alpha = 0.25f)
                                )
                        )
                    }
                }

                Spacer(modifier = Modifier.height(22.dp))

                val isLastPage = pagerState.currentPage == introSlides.size - 1
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(
                            Brush.horizontalGradient(
                                colors = listOf(
                                    currentAccent,
                                    currentAccent.copy(alpha = 0.82f),
                                )
                            )
                        )
                        .clickable {
                            if (isLastPage) {
                                IntroManager.markIntroCompleted(context)
                                (context as? MainActivity)?.requestAccess()
                                onFinished()
                            } else {
                                scope.launch {
                                    pagerState.animateScrollToPage(pagerState.currentPage + 1)
                                }
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = if (isLastPage) "Enter MICA" else "Continue",
                        color = Color.White,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }
    }
}

@Composable
private fun IntroSlideDemoCard(
    page: Int,
    accentColor: Color,
    context: Context,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(Color.White.copy(alpha = 0.06f))
            .border(1.dp, accentColor.copy(alpha = 0.3f), RoundedCornerShape(18.dp))
            .padding(14.dp),
    ) {
        when (page) {
            0 -> {
                var selectedVibe by remember { mutableIntStateOf(0) }
                val vibes = listOf("Tamil Hits", "4K Cinema", "Ad-Free")
                val infinite = rememberInfiniteTransition(label = "eq")
                val bar1 by infinite.animateFloat(0.35f, 1f, infiniteRepeatable(tween(420), RepeatMode.Reverse), label = "b1")
                val bar2 by infinite.animateFloat(0.95f, 0.3f, infiniteRepeatable(tween(520), RepeatMode.Reverse), label = "b2")
                val bar3 by infinite.animateFloat(0.45f, 0.9f, infiniteRepeatable(tween(380), RepeatMode.Reverse), label = "b3")
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            modifier = Modifier.height(22.dp),
                            verticalAlignment = Alignment.Bottom,
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            listOf(bar1, bar2, bar3).forEach { frac ->
                                Box(
                                    Modifier
                                        .width(4.dp)
                                        .height((22f * frac).dp)
                                        .clip(RoundedCornerShape(2.dp))
                                        .background(accentColor)
                                )
                            }
                        }
                        Text("Tap to preview MICA modes", color = Color.White.copy(alpha = 0.85f), fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        vibes.forEachIndexed { idx, label ->
                            val active = selectedVibe == idx
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (active) accentColor.copy(alpha = 0.28f) else Color.White.copy(alpha = 0.07f))
                                    .border(1.dp, if (active) accentColor else Color.White.copy(alpha = 0.14f), RoundedCornerShape(10.dp))
                                    .clickable { selectedVibe = idx }
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                            ) {
                                Text(label, color = Color.White, fontSize = 12.sp, fontWeight = if (active) FontWeight.Bold else FontWeight.Normal)
                            }
                        }
                    }
                }
            }
            1 -> {
                var shieldOn by remember { mutableStateOf(true) }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { shieldOn = !shieldOn },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(Icons.Rounded.Security, null, tint = if (shieldOn) accentColor else Color.Gray, modifier = Modifier.size(22.dp))
                        Column {
                            Text(if (shieldOn) "MicaShield Active • 0s Pre-Roll" else "Shield Paused (Tap to enable)", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                            Text("Auto PiP & Background Audio ready", color = Color.White.copy(alpha = 0.6f), fontSize = 11.5.sp)
                        }
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (shieldOn) accentColor.copy(alpha = 0.25f) else Color.White.copy(alpha = 0.1f))
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                    ) {
                        Text(if (shieldOn) "ON" else "OFF", color = Color.White, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
            2 -> {
                var liked by remember { mutableStateOf(true) }
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("Thalapathy Kacheri", color = Color.White, fontSize = 13.5.sp, fontWeight = FontWeight.Bold)
                            Text("Anirudh Ravichander • 320 kbps", color = Color.White.copy(alpha = 0.65f), fontSize = 11.5.sp)
                        }
                        Icon(
                            imageVector = if (liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                            contentDescription = "Like preview",
                            tint = if (liked) accentColor else Color.White.copy(alpha = 0.7f),
                            modifier = Modifier
                                .size(24.dp)
                                .clickable { liked = !liked },
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Icons.Rounded.Link, null, tint = accentColor, modifier = Modifier.size(16.dp))
                        Text("awt-sriram.github.io/MICA/s", color = accentColor, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                    }
                }
            }
            3 -> {
                var dualOn by remember { mutableStateOf(true) }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { dualOn = !dualOn },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(Icons.Rounded.TouchApp, null, tint = accentColor, modifier = Modifier.size(22.dp))
                        Column {
                            Text(if (dualOn) "Dual Subtitles: EN + TA" else "Single Subtitle: EN", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                            Text("Tap to toggle • Double-tap +10s seek", color = Color.White.copy(alpha = 0.6f), fontSize = 11.5.sp)
                        }
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(accentColor.copy(alpha = 0.25f))
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                    ) {
                        Text(if (dualOn) "DUAL" else "SINGLE", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
            else -> {
                val hasAllFiles = (context as? MainActivity)?.hasAllFilesAccess() == true
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Rounded.CheckCircle, null, tint = if (hasAllFiles) accentColor else Color.White.copy(alpha = 0.5f), modifier = Modifier.size(16.dp))
                            Text(if (hasAllFiles) "All Files Access: Granted" else "All Files Access: Optional", color = Color.White, fontSize = 12.sp)
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(12.dp))
                                .background(accentColor.copy(alpha = 0.25f))
                                .border(1.dp, accentColor, RoundedCornerShape(12.dp))
                                .clickable { (context as? MainActivity)?.requestAccess() }
                                .padding(horizontal = 10.dp, vertical = 10.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text("Grant Media & Alerts", color = Color.White, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                        }
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color.White.copy(alpha = 0.12f))
                                .border(1.dp, Color.White.copy(alpha = 0.25f), RoundedCornerShape(12.dp))
                                .clickable { (context as? MainActivity)?.openAllFilesAccessSettings() }
                                .padding(horizontal = 10.dp, vertical = 10.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text("All Files Access", color = Color.White, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
    }
}
