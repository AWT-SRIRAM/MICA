package app.mica

import android.graphics.RenderEffect as AndroidRenderEffect
import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

data class DockTab(val route: String, val label: String, val icon: ImageVector)

private val DockCapsule = RoundedCornerShape(50)
private val DockHeight = 64.dp
private val HeldLensHeight = 78.dp

private const val LENS_SHADER = """
uniform shader content;
uniform float2 size;
uniform float band;
uniform float amount;
uniform float rimPx;
uniform float rimStrength;
half4 main(float2 p) {
    float r = size.y * 0.5;
    float2 d = p - float2(clamp(p.x, r, max(r, size.x - r)), r);
    float dist = length(d);
    float t = clamp((dist - (r - band)) / band, 0.0, 1.0);
    float2 off = -(d / max(dist, 0.001)) * t * t * amount;
    half4 col = content.eval(p + off);
    col.r = content.eval(p + off * 1.18).r;
    col.b = content.eval(p + off * 0.82).b;
    col.rgb += half3(smoothstep(r - rimPx, r, dist) * rimStrength);
    return col;
}
"""

@RequiresApi(33)
private fun buildLensEffect(
    shader: RuntimeShader,
    size: Size,
    band: Float,
    amount: Float,
    rimPx: Float,
    rimStrength: Float,
): RenderEffect {
    shader.setFloatUniform("size", size.width, size.height)
    shader.setFloatUniform("band", band)
    shader.setFloatUniform("amount", amount)
    shader.setFloatUniform("rimPx", rimPx)
    shader.setFloatUniform("rimStrength", rimStrength)
    return AndroidRenderEffect.createRuntimeShaderEffect(shader, "content").asComposeRenderEffect()
}

private class DockGlassPalette(
    val card: Color,
    val dim: Color,
    val accent: Color,
    val pill: Color,
    val edge: Color,
    val rim: Float,
)

@Composable
private fun rememberDockGlassPalette(isLight: Boolean, accentColor: Color): DockGlassPalette =
    remember(isLight, accentColor) {
        if (isLight) {
            DockGlassPalette(
                card = Color.White,
                dim = Color(0xFF475569),
                accent = accentColor,
                pill = Color(0xFFDEDEE8),
                edge = Color.White.copy(alpha = 0.90f),
                rim = 0.30f,
            )
        } else {
            DockGlassPalette(
                card = Color(0xFF0C1524),
                dim = Color(0xFFAAAAB8),
                accent = Color(0xFF5FB0FF),
                pill = Color(0xFF1F2B40),
                edge = Color.White.copy(alpha = 0.20f),
                rim = 0.16f,
            )
        }
    }

/**
 * OriginOS 7 / iOS 26 liquid glass dock with real GraphicsLayer backdrop blur (API 31+)
 * and AGSL optical lens refraction + RGB chromatic edge dispersion (API 33+).
 * Zero recompositions per frame; safe for locked 120 Hz R8 Release builds.
 */
@Composable
fun MicaLiquidDock(
    tabs: List<DockTab>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    backdrop: GraphicsLayer,
    backdropOrigin: () -> Offset,
    isLight: Boolean,
    accentColor: Color,
    modifier: Modifier = Modifier,
) {
    val p = rememberDockGlassPalette(isLight = isLight, accentColor = accentColor)
    val haptics = LocalHapticFeedback.current
    val select by rememberUpdatedState(onSelect)
    val current by rememberUpdatedState(selectedIndex)
    var origin by remember { mutableStateOf(Offset.Zero) }

    BoxWithConstraints(
        modifier
            .fillMaxWidth()
            .height(DockHeight)
            .onGloballyPositioned { origin = it.positionInRoot() }
    ) {
        val density = LocalDensity.current
        val dockW = maxWidth
        val width = constraints.maxWidth.toFloat().coerceAtLeast(1f)
        val tabW = width / tabs.size
        fun px(dp: Dp) = with(density) { dp.toPx() }

        var target by remember(width) { mutableFloatStateOf(selectedIndex * tabW) }
        var pressed by remember { mutableStateOf(false) }
        var popKey by remember { mutableIntStateOf(0) }
        val x = remember(width) { Animatable(selectedIndex * tabW) }
        val pop = remember { Animatable(1f) }

        LaunchedEffect(selectedIndex, width) { target = selectedIndex * tabW }
        LaunchedEffect(x) {
            snapshotFlow { target }.collect { t ->
                launch { x.animateTo(t, spring(dampingRatio = 0.73f, stiffness = 320f)) }
            }
        }

        val moving by remember(x) { derivedStateOf { pressed || abs(x.value - target) > px(3.dp) } }
        val lift = animateFloatAsState(
            targetValue = if (moving) 1f else 0f,
            animationSpec = spring(dampingRatio = 0.64f, stiffness = 300f),
            label = "micaDockLift",
        )
        fun up() = lift.value.coerceIn(0f, 1f)

        fun lens(): IntRect {
            if (width <= 1f) return IntRect(0, 0, 1, 1)
            val stretch = min(abs(x.velocity) / 40f, px(26.dp))
            val pad = px(3.dp)
            val w = (tabW + stretch + up() * px(8.dp) - pad * 2f).coerceIn(1f, (width - pad * 2f).coerceAtLeast(1f))
            val h = (px(54.dp) + up() * px(HeldLensHeight - 54.dp) - stretch * 0.15f).coerceAtLeast(1f)
            val left = (x.value + tabW * 0.5f - w * 0.5f).coerceIn(pad, (width - w - pad).coerceAtLeast(pad)).roundToInt()
            val top = (px(DockHeight) * 0.5f - h * 0.5f).roundToInt()
            return IntRect(left, top, left + w.roundToInt(), top + h.roundToInt())
        }

        var firstRun by remember { mutableStateOf(true) }
        LaunchedEffect(popKey, selectedIndex) {
            if (firstRun) {
                firstRun = false
                return@LaunchedEffect
            }
            snapshotFlow { !pressed && lift.value < 0.15f && abs(x.value - selectedIndex * tabW) < px(2.dp) }
                .first { it }
            pop.snapTo(0.88f)
            pop.animateTo(1f, spring(dampingRatio = 0.45f, stiffness = 500f))
        }

        // Frosted dock capsule: live blurred window onto the content behind (API 31+)
        Box(
            Modifier
                .matchParentSize()
                .shadow(10.dp, DockCapsule)
                .clip(DockCapsule)
        ) {
            Canvas(
                Modifier
                    .matchParentSize()
                    .graphicsLayer {
                        if (Build.VERSION.SDK_INT >= 31) {
                            renderEffect = BlurEffect(20.dp.toPx(), 20.dp.toPx(), TileMode.Clamp)
                        }
                    }
            ) {
                val shift = origin - backdropOrigin()
                translate(-shift.x, -shift.y) { drawLayer(backdrop) }
            }
            val tintAlpha = if (Build.VERSION.SDK_INT >= 31) 0.60f else 0.94f
            Box(
                Modifier
                    .matchParentSize()
                    .background(p.card.copy(alpha = tintAlpha))
                    .border(1.dp, p.edge, DockCapsule)
            )
        }

        // Base inactive icon/label layer
        Row(Modifier.fillMaxSize()) {
            tabs.forEachIndexed { i, tab ->
                val isCurrent = (i == selectedIndex)
                LiquidDockTabItem(
                    tab = tab,
                    color = p.dim,
                    modifier = Modifier
                        .weight(1f)
                        .semantics(mergeDescendants = true) {
                            role = Role.Tab
                            selected = isCurrent
                            onClick {
                                popKey++
                                select(i)
                                true
                            }
                        },
                )
            }
        }

        // Scoped optical lens box: flat pill at rest, real AGSL refracting glass droplet while moving/held
        val shader = remember { if (Build.VERSION.SDK_INT >= 33) RuntimeShader(LENS_SHADER) else null }
        Box(
            Modifier
                .matchParentSize()
                .layout { measurable, c ->
                    val g = lens()
                    val child = measurable.measure(Constraints.fixed(g.width, g.height))
                    layout(c.maxWidth, c.maxHeight) { child.place(g.left, g.top) }
                }
                .clearAndSetSemantics { }
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        shape = DockCapsule
                        clip = true
                        if (Build.VERSION.SDK_INT >= 33) {
                            renderEffect = if (shader != null && lift.value > 0.08f) {
                                buildLensEffect(
                                    shader = shader,
                                    size = size,
                                    band = 18.dp.toPx(),
                                    amount = up() * 14.dp.toPx(),
                                    rimPx = 1.2.dp.toPx(),
                                    rimStrength = p.rim,
                                )
                            } else {
                                null
                            }
                        }
                    }
            ) {
                Canvas(Modifier.fillMaxSize()) {
                    val g = lens()
                    if (lift.value > 0.08f) {
                        val shift = origin - backdropOrigin()
                        translate(-(shift.x + g.left), -(shift.y + g.top)) { drawLayer(backdrop) }
                        translate(-g.left.toFloat(), -g.top.toFloat()) {
                            val r = DockHeight.toPx() * 0.5f
                            drawRoundRect(
                                color = p.card.copy(alpha = 0.35f),
                                size = Size(width, DockHeight.toPx()),
                                cornerRadius = CornerRadius(r, r),
                            )
                            drawRoundRect(
                                color = p.edge,
                                size = Size(width, DockHeight.toPx()),
                                cornerRadius = CornerRadius(r, r),
                                style = Stroke(2.dp.toPx()),
                            )
                        }
                    } else {
                        drawRect(p.pill)
                    }
                }
                Row(
                    Modifier
                        .wrapContentSize(Alignment.TopStart, unbounded = true)
                        .offset {
                            val g = lens()
                            IntOffset(-g.left, -g.top)
                        }
                        .requiredSize(dockW, DockHeight)
                ) {
                    tabs.forEachIndexed { i, tab ->
                        LiquidDockTabItem(
                            tab = tab,
                            color = p.accent,
                            modifier = Modifier.weight(1f),
                            grow = { up() },
                            pop = { if (i == selectedIndex) pop.value else 1f },
                        )
                    }
                }
            }
        }

        // Top touch capture layer: tap or drag seamlessly with vertical-drift lock
        Box(
            Modifier
                .matchParentSize()
                .pointerInput(width, tabs.size) {
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        fun slotAt(posX: Float) = (posX / tabW).toInt().coerceIn(0, tabs.lastIndex)
                        fun follow(posX: Float) {
                            target = (posX - tabW * 0.5f).coerceIn(0f, width - tabW)
                        }
                        var lastHapticSlot = slotAt(down.position.x)
                        pressed = true
                        follow(down.position.x)
                        var completed = false
                        try {
                            while (true) {
                                val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                                if (!change.pressed) {
                                    completed = !change.isConsumed
                                    break
                                }
                                follow(change.position.x)
                                val hovered = slotAt(change.position.x)
                                if (hovered != lastHapticSlot) {
                                    lastHapticSlot = hovered
                                    runCatching { haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
                                }
                                change.consume()
                            }
                        } finally {
                            pressed = false
                            val finalIdx = if (completed) (target / tabW).roundToInt().coerceIn(0, tabs.lastIndex) else current
                            target = finalIdx * tabW
                            if (completed) {
                                if (finalIdx != current) {
                                    runCatching { haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
                                }
                                popKey++
                                select(finalIdx)
                            }
                        }
                    }
                }
        )
    }
}

@Composable
private fun LiquidDockTabItem(
    tab: DockTab,
    color: Color,
    modifier: Modifier,
    grow: () -> Float = { 0f },
    pop: () -> Float = { 1f },
) {
    Column(
        modifier = modifier.fillMaxHeight(),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            tab.icon,
            null,
            tint = color,
            modifier = Modifier
                .size(21.dp)
                .graphicsLayer {
                    val s = (1f + 0.08f * grow()) * pop()
                    scaleX = s
                    scaleY = s
                },
        )
        Text(
            tab.label,
            color = color,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            modifier = Modifier.graphicsLayer {
                val s = 1f + 0.08f * grow()
                scaleX = s
                scaleY = s
            },
        )
    }
}
