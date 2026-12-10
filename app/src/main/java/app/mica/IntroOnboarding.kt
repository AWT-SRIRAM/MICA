package app.mica

import android.content.Context
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

data class IntroSlide(
    val title: String,
    val subtitle: String,
    val description: String,
    val icon: ImageVector,
    val accentColor: Color,
    val secondaryColor: Color = accentColor,
    val isPermissionSlide: Boolean = false,
)

data class HeroMorphSpec(
    val widthDp: Float,
    val heightDp: Float,
    val cornerRadiusDp: Float,
)

private val heroStops = listOf(
    HeroMorphSpec(widthDp = 188f, heightDp = 188f, cornerRadiusDp = 44f), // Stop 0: Soundstage Orb
    HeroMorphSpec(widthDp = 136f, heightDp = 228f, cornerRadiusDp = 26f), // Stop 1: 9:16 Shorts PiP
    HeroMorphSpec(widthDp = 216f, heightDp = 166f, cornerRadiusDp = 28f), // Stop 2: 3D Vinyl & EQ Stage
    HeroMorphSpec(widthDp = 252f, heightDp = 148f, cornerRadiusDp = 22f), // Stop 3: 16:9 Cinema Frame
    HeroMorphSpec(widthDp = 182f, heightDp = 182f, cornerRadiusDp = 42f), // Stop 4: Emerald Shield Crest
)

internal fun interpolateHeroMorph(progress: Float): HeroMorphSpec {
    val clamped = progress.coerceIn(0f, (heroStops.size - 1).toFloat())
    val idx = clamped.toInt().coerceIn(0, heroStops.size - 2)
    val frac = (clamped - idx).coerceIn(0f, 1f)
    val a = heroStops[idx]
    val b = heroStops[idx + 1]
    return HeroMorphSpec(
        widthDp = a.widthDp + (b.widthDp - a.widthDp) * frac,
        heightDp = a.heightDp + (b.heightDp - a.heightDp) * frac,
        cornerRadiusDp = a.cornerRadiusDp + (b.cornerRadiusDp - a.cornerRadiusDp) * frac,
    )
}

val introSlides = listOf(
    IntroSlide(
        title = "Welcome to MICA",
        subtitle = "Cinematic Soundstage",
        description = "Pristine lossless music, hardware-accelerated 4K video with PiP, and ad-free YouTube in one liquid-glass player.",
        icon = Icons.Rounded.GraphicEq,
        accentColor = Color(0xFF6366F1),
        secondaryColor = Color(0xFF22D3EE),
    ),
    IntroSlide(
        title = "Zero-Delay Ad Shield & Shorts PiP",
        subtitle = "Vertical 9:16 Chromeless PiP",
        description = "Document-start ad stripping starts your first video instantly, while Shorts play unzoomed in clean 9:16 PiP or background.",
        icon = Icons.Rounded.Shield,
        accentColor = Color(0xFFFF5722),
        secondaryColor = Color(0xFFFFB300),
    ),
    IntroSlide(
        title = "Lossless Music & Branded Links",
        subtitle = "100+ Playlists & Short URLs",
        description = "Stream curated Tamil & global collections and share any song or playlist with a clean MICA link.",
        icon = Icons.Rounded.MusicNote,
        accentColor = Color(0xFF10B981),
        secondaryColor = Color(0xFF06B6D4),
    ),
    IntroSlide(
        title = "Cinema PiP & Compact Subtitles",
        subtitle = "Dual Captions & Smart Gestures",
        description = "Movies keep crisp video in PiP with compact 1–2 line bottom subtitles, and restore full styling on return.",
        icon = Icons.Rounded.Subtitles,
        accentColor = Color(0xFFF43F5E),
        secondaryColor = Color(0xFFA855F7),
    ),
    IntroSlide(
        title = "Privacy-First Launchpad",
        subtitle = "Strictly On Your Device",
        description = "Media access organizes your local library and notifications power lock-screen controls—nothing leaves your phone.",
        icon = Icons.Rounded.FolderOpen,
        accentColor = Color(0xFF10B981),
        secondaryColor = Color(0xFF38BDF8),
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

    val scrollProgress = (pagerState.currentPage + pagerState.currentPageOffsetFraction)
        .coerceIn(0f, (introSlides.size - 1).toFloat())
    val baseIdx = scrollProgress.toInt().coerceIn(0, introSlides.size - 2)
    val frac = (scrollProgress - baseIdx).coerceIn(0f, 1f)
    val currentAccent = lerp(introSlides[baseIdx].accentColor, introSlides[baseIdx + 1].accentColor, frac)
    val currentSecondary = lerp(introSlides[baseIdx].secondaryColor, introSlides[baseIdx + 1].secondaryColor, frac)
    val heroSpec = interpolateHeroMorph(scrollProgress)

    val infinite = rememberInfiniteTransition(label = "aurora")
    val wavePhase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI).toFloat(),
        animationSpec = infiniteRepeatable(tween(7200, easing = LinearEasing), RepeatMode.Restart),
        label = "wave",
    )
    val floatTilt by infinite.animateFloat(
        initialValue = -4f,
        targetValue = 4f,
        animationSpec = infiniteRepeatable(tween(2600, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "tilt",
    )

    var moodOverride by remember { mutableIntStateOf(-1) }
    val displayAccent = when (moodOverride) {
        0 -> Color(0xFF6366F1)
        1 -> Color(0xFF06B6D4)
        2 -> Color(0xFFEC4899)
        else -> currentAccent
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF05070E))
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        // Living Aurora & Bokeh Parallax Canvas
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val shiftX = -scrollProgress * w * 0.12f

            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(displayAccent.copy(alpha = 0.28f), Color.Transparent),
                    center = Offset(w * 0.35f + shiftX * 0.25f, h * 0.24f),
                    radius = w * 0.85f,
                ),
                radius = w * 0.85f,
                center = Offset(w * 0.35f + shiftX * 0.25f, h * 0.24f),
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(currentSecondary.copy(alpha = 0.22f), Color.Transparent),
                    center = Offset(w * 0.72f - shiftX * 0.18f, h * 0.38f),
                    radius = w * 0.75f,
                ),
                radius = w * 0.75f,
                center = Offset(w * 0.72f - shiftX * 0.18f, h * 0.38f),
            )

            // 3 sine-drifting aurora ribbons
            for (r in 0 until 3) {
                val path = Path()
                val baseY = h * (0.20f + r * 0.08f)
                path.moveTo(0f, baseY)
                var x = 0f
                while (x <= w + 40f) {
                    val y = baseY + sin(x * 0.008f + wavePhase + r * 1.4f) * (36f + r * 12f)
                    path.lineTo(x, y)
                    x += 40f
                }
                drawPath(
                    path = path,
                    color = (if (r % 2 == 0) displayAccent else currentSecondary).copy(alpha = 0.16f),
                    style = Stroke(width = (26f - r * 5f)),
                )
            }

            // Floating starlight bokeh particles
            for (i in 0 until 14) {
                val px = ((i * 97 + scrollProgress * 45f) % w)
                val py = ((i * 131 + cos(wavePhase + i) * 18f).toFloat() % (h * 0.65f)).coerceAtLeast(24f)
                drawCircle(
                    color = Color.White.copy(alpha = 0.08f + (i % 3) * 0.04f),
                    radius = (2.5f + (i % 4) * 1.6f),
                    center = Offset(px, py),
                )
            }
        }

        Column(modifier = Modifier.fillMaxSize()) {
            // Top segmented story-style progress + Skip
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 14.dp),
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
                Row(
                    modifier = Modifier.weight(1f).padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    repeat(introSlides.size) { idx ->
                        val active = idx <= pagerState.currentPage
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(3.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(if (active) displayAccent else Color.White.copy(alpha = 0.18f))
                        )
                    }
                }
                if (pagerState.currentPage < introSlides.size - 1) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(20.dp))
                            .background(Color.White.copy(alpha = 0.1f))
                            .border(1.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(20.dp))
                            .clickable {
                                IntroManager.markIntroCompleted(context)
                                (context as? MainActivity)?.requestAccess()
                                onFinished()
                            }
                            .padding(horizontal = 13.dp, vertical = 5.dp)
                    ) {
                        Text("Skip", color = Color.White.copy(alpha = 0.85f), fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
                    }
                }
            }

            // Morphing 3D Hero Stage (centered above pager text)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(250.dp),
                contentAlignment = Alignment.Center,
            ) {
                // Orbital Parallax Ring
                Box(
                    modifier = Modifier
                        .size(230.dp)
                        .graphicsLayer {
                            rotationZ = wavePhase * 12f
                            translationX = -pagerState.currentPageOffsetFraction * 36f
                        }
                        .border(1.dp, displayAccent.copy(alpha = 0.22f), CircleShape)
                )

                val heroShape = RoundedCornerShape(heroSpec.cornerRadiusDp.dp)
                Box(
                    modifier = Modifier
                        .width(heroSpec.widthDp.dp)
                        .height(heroSpec.heightDp.dp)
                        .graphicsLayer {
                            cameraDistance = 14f * density
                            rotationY = (-pagerState.currentPageOffsetFraction * 26f).coerceIn(-24f, 24f)
                            rotationX = floatTilt
                        }
                        .clip(heroShape)
                        .background(
                            Brush.linearGradient(
                                colors = listOf(
                                    displayAccent.copy(alpha = 0.28f),
                                    Color(0xFF0E1424).copy(alpha = 0.85f),
                                    currentSecondary.copy(alpha = 0.20f),
                                )
                            )
                        )
                        .border(
                            1.4.dp,
                            Brush.linearGradient(
                                listOf(Color.White.copy(alpha = 0.45f), displayAccent.copy(alpha = 0.55f), Color.White.copy(alpha = 0.12f))
                            ),
                            heroShape,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    HeroStopScene(
                        page = pagerState.currentPage,
                        accentColor = displayAccent,
                        secondaryColor = currentSecondary,
                        wavePhase = wavePhase,
                    )
                }
            }

            // Editorial Copy & Interactive Stop Demo
            HorizontalPager(
                state = pagerState,
                modifier = Modifier.weight(1f).fillMaxWidth(),
            ) { page ->
                val slide = introSlides[page]
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 26.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text(
                        text = slide.title,
                        color = Color.White,
                        fontSize = 26.sp,
                        fontWeight = FontWeight.ExtraBold,
                        textAlign = TextAlign.Center,
                        letterSpacing = (-0.4).sp,
                    )
                    Spacer(modifier = Modifier.height(5.dp))
                    Text(
                        text = slide.subtitle,
                        color = slide.accentColor,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = slide.description,
                        color = Color.White.copy(alpha = 0.72f),
                        fontSize = 13.5.sp,
                        lineHeight = 19.sp,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    IntroSlideDemoCard(
                        page = page,
                        accentColor = slide.accentColor,
                        context = context,
                        onSelectMood = { moodOverride = it },
                    )
                }
            }

            // Kinetic CTA Dock
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 18.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                val isLastPage = pagerState.currentPage == introSlides.size - 1
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(
                            Brush.horizontalGradient(
                                colors = listOf(displayAccent, currentSecondary.copy(alpha = 0.9f))
                            )
                        )
                        .clickable {
                            if (isLastPage) {
                                IntroManager.markIntroCompleted(context)
                                (context as? MainActivity)?.requestAccess()
                                onFinished()
                            } else {
                                scope.launch { pagerState.animateScrollToPage(pagerState.currentPage + 1) }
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
private fun HeroStopScene(
    page: Int,
    accentColor: Color,
    secondaryColor: Color,
    wavePhase: Float,
) {
    when (page) {
        0 -> {
            // 24-bar animated spectrum wave inside Soundstage Orb
            Row(
                horizontalArrangement = Arrangement.spacedBy(3.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(horizontal = 16.dp),
            ) {
                for (b in 0 until 18) {
                    val h = (18f + 38f * kotlin.math.abs(sin(wavePhase * 1.8f + b * 0.45f))).dp
                    Box(
                        Modifier
                            .width(4.dp)
                            .height(h)
                            .clip(RoundedCornerShape(2.dp))
                            .background(Brush.verticalGradient(listOf(secondaryColor, accentColor)))
                    )
                }
            }
        }
        1 -> {
            // Vertical 9:16 Shorts PiP Preview
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(Icons.Rounded.Shield, null, tint = accentColor, modifier = Modifier.size(44.dp))
                Text("9:16 PiP", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                Text("0.0s Ad Wait", color = secondaryColor, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        2 -> {
            // Tilted 3D Vinyl & EQ Stage
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(72.dp)
                        .graphicsLayer { rotationZ = (wavePhase * 57.3f) }
                        .clip(CircleShape)
                        .background(Brush.radialGradient(listOf(Color(0xFF0A0D16), accentColor.copy(alpha = 0.65f))))
                        .border(2.dp, Color.White.copy(alpha = 0.3f), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(Modifier.size(18.dp).clip(CircleShape).background(Color.White))
                }
                Column {
                    Text("320 kbps", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    Text("MICA/s", color = secondaryColor, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
        3 -> {
            // Widescreen 16:9 Cinema Frame with 2-line PiP subtitle preview
            Column(
                modifier = Modifier.fillMaxSize().padding(14.dp),
                verticalArrangement = Arrangement.SpaceBetween,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(Icons.Rounded.Subtitles, null, tint = accentColor, modifier = Modifier.size(32.dp))
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("Compact 2-Line PiP", color = Color.White, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                    Text("Seamless TextureView", color = secondaryColor, fontSize = 10.5.sp)
                }
            }
        }
        else -> {
            Icon(Icons.Rounded.Security, null, tint = accentColor, modifier = Modifier.size(58.dp))
        }
    }
}

@Composable
private fun IntroSlideDemoCard(
    page: Int,
    accentColor: Color,
    context: Context,
    onSelectMood: (Int) -> Unit,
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
                val vibes = listOf("Indigo Wave", "Cyan Aurora", "Rose Glow")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    vibes.forEachIndexed { idx, label ->
                        val active = selectedVibe == idx
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (active) accentColor.copy(alpha = 0.30f) else Color.White.copy(alpha = 0.07f))
                                .border(1.dp, if (active) accentColor else Color.White.copy(alpha = 0.14f), RoundedCornerShape(10.dp))
                                .clickable {
                                    selectedVibe = idx
                                    onSelectMood(idx)
                                }
                                .padding(horizontal = 8.dp, vertical = 7.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(label, color = Color.White, fontSize = 11.5.sp, fontWeight = if (active) FontWeight.Bold else FontWeight.Normal)
                        }
                    }
                }
            }
            1 -> {
                var pulseCount by remember { mutableIntStateOf(1) }
                Row(
                    modifier = Modifier.fillMaxWidth().clickable { pulseCount++ },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column {
                        Text("Ad Blocked · 0.0s Delay", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        Text("Tap to test shockwave ($pulseCount)", color = Color.White.copy(alpha = 0.65f), fontSize = 11.5.sp)
                    }
                    Icon(Icons.Rounded.Shield, null, tint = accentColor, modifier = Modifier.size(22.dp))
                }
            }
            2 -> {
                var liked by remember { mutableStateOf(true) }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Thalapathy Kacheri", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            Icon(Icons.Rounded.Link, null, tint = accentColor, modifier = Modifier.size(14.dp))
                            Text("awt-sriram.github.io/MICA/s", color = accentColor, fontSize = 11.5.sp)
                        }
                    }
                    Icon(
                        imageVector = if (liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                        contentDescription = "Like preview",
                        tint = if (liked) accentColor else Color.White.copy(alpha = 0.7f),
                        modifier = Modifier.size(24.dp).clickable { liked = !liked },
                    )
                }
            }
            3 -> {
                var compactPip by remember { mutableStateOf(true) }
                Row(
                    modifier = Modifier.fillMaxWidth().clickable { compactPip = !compactPip },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(Icons.Rounded.TouchApp, null, tint = accentColor, modifier = Modifier.size(22.dp))
                        Column {
                            Text(if (compactPip) "PiP Subtitles: 2-Line Compact" else "Full Cinema: Dual EN + TA", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                            Text("Tap to switch subtitle preview", color = Color.White.copy(alpha = 0.6f), fontSize = 11.5.sp)
                        }
                    }
                }
            }
            else -> {
                val hasAllFiles = (context as? MainActivity)?.hasAllFilesAccess() == true
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Icons.Rounded.CheckCircle, null, tint = if (hasAllFiles) accentColor else Color.White.copy(alpha = 0.55f), modifier = Modifier.size(16.dp))
                        Text(if (hasAllFiles) "Media, PiP & All Files Ready" else "Media & PiP Ready • Tap below", color = Color.White, fontSize = 12.sp)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(12.dp))
                                .background(accentColor.copy(alpha = 0.25f))
                                .border(1.dp, accentColor, RoundedCornerShape(12.dp))
                                .clickable { (context as? MainActivity)?.requestAccess() }
                                .padding(horizontal = 10.dp, vertical = 9.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text("Grant Media & Alerts", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color.White.copy(alpha = 0.12f))
                                .border(1.dp, Color.White.copy(alpha = 0.25f), RoundedCornerShape(12.dp))
                                .clickable { (context as? MainActivity)?.openAllFilesAccessSettings() }
                                .padding(horizontal = 10.dp, vertical = 9.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text("All Files Access", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
    }
}
