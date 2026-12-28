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

// v1.1.0.58 concentric rounded-rectangle dock silhouette (24dp outer - 4dp pad = 20dp inner lens)
private val DockOuterRadiusDp = 24.dp
private val DockInnerRadiusDp = 20.dp
private val DockInnerPadDp = 4.dp
private val DockOuterShape = RoundedCornerShape(DockOuterRadiusDp)
private val DockInnerShape = RoundedCornerShape(DockInnerRadiusDp)
private val DockHeight = 64.dp
private val HeldLensHeight = 56.dp // strictly inside dock bar (64 - 4*2 = 56dp)

// Rounded-rectangle SDF refraction shader (corner radius synced with 20dp inner lens, zero corner artifacts)
private const val LENS_SHADER = """
uniform shader content;
uniform float2 size;
uniform float uRadius;
uniform float band;
uniform float amount;
uniform float rimPx;
uniform float rimStrength;
half4 main(float2 p) {
    float2 halfSize = size * 0.5;
    float r = clamp(uRadius, 1.0, min(halfSize.x, halfSize.y));
    float2 rel = p - halfSize;
    float2 q = abs(rel) - (halfSize - r);
    float2 qMax = max(q, 0.0);
    float sd = length(qMax) + min(max(q.x, q.y), 0.0) - r;
    float2 grad = qMax.x > 0.0 || qMax.y > 0.0
        ? normalize(qMax) * sign(rel)
        : (q.x > q.y ? float2(sign(rel.x), 0.0) : float2(0.0, sign(rel.y)));
    float t = clamp((sd + band) / band, 0.0, 1.0);
    float2 off = -grad * t * t * amount;
    half4 col = content.eval(p + off);
    col.r = content.eval(p + off * 1.18).r;
    col.b = content.eval(p + off * 0.82).b;
    col.rgb += half3(smoothstep(-rimPx, 0.0, sd) * rimStrength);
    return col;
}
"""

@RequiresApi(33)
private fun buildLensEffect(
    shader: RuntimeShader,
    size: Size,
    radiusPx: Float,
    band: Float,
    amount: Float,
    rimPx: Float,
    rimStrength: Float,
): RenderEffect {
    shader.setFloatUniform("size", size.width, size.height)
    shader.setFloatUniform("uRadius", radiusPx)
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
                rim = 0.28f,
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
 * v1.1.0.58 rounded-rectangle dock (24dp outer / 20dp inner lens strictly inside the dock).
 * Live GraphicsLayer BlurEffect (API 31+) and AGSL rounded-box refraction (API 33+)
 * run ONLY when enableRefraction is true (Liquid Glass & Light themes), keeping Dark mode ultra-light.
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
    enableRefraction: Boolean,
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
                launch { x.animateTo(t, spring(dampingRatio = 0.74f, stiffness = 360f)) }
            }
        }

        val moving by remember(x) { derivedStateOf { pressed || abs(x.value - target) > px(3.dp) } }
        val lift = animateFloatAsState(
            targetValue = if (moving) 1f else 0f,
            animationSpec = spring(dampingRatio = 0.68f, stiffness = 340f),
            label = "micaDockLift",
        )
        fun up() = lift.value.coerceIn(0f, 1f)

        // Lens stays strictly inside the dock bar (4dp concentric padding on all sides)
        fun lens(): IntRect {
            if (width <= 1f) return IntRect(0, 0, 1, 1)
            val pad = px(DockInnerPadDp)
            val maxLensW = (width - pad * 2f).coerceAtLeast(1f)
            val stretch = min(abs(x.velocity) / 48f, px(22.dp))
            val w = (tabW + stretch - pad * 2f).coerceIn(1f, maxLensW)
            val h = px(HeldLensHeight).coerceAtLeast(1f)
            val left = (x.value + tabW * 0.5f - w * 0.5f).coerceIn(pad, (width - w - pad).coerceAtLeast(pad)).roundToInt()
            val top = ((px(DockHeight) - h) * 0.5f).roundToInt()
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
            pop.snapTo(0.90f)
            pop.animateTo(1f, spring(dampingRatio = 0.50f, stiffness = 520f))
        }

        // Outer rounded-rectangle dock (24dp) — live blur only on Liquid Glass / Light themes
        Box(
            Modifier
                .matchParentSize()
                .shadow(10.dp, DockOuterShape)
                .clip(DockOuterShape)
        ) {
            if (enableRefraction && Build.VERSION.SDK_INT >= 31) {
                Canvas(
                    Modifier
                        .matchParentSize()
                        .graphicsLayer {
                            renderEffect = BlurEffect(20.dp.toPx(), 20.dp.toPx(), TileMode.Clamp)
                        }
                ) {
                    val shift = origin - backdropOrigin()
                    translate(-shift.x, -shift.y) { drawLayer(backdrop) }
                }
            }
            val tintAlpha = if (enableRefraction && Build.VERSION.SDK_INT >= 31) 0.62f else 0.94f
            Box(
                Modifier
                    .matchParentSize()
                    .background(p.card.copy(alpha = tintAlpha))
                    .border(1.dp, p.edge, DockOuterShape)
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

        // Inner concentric rounded-rectangle lens (20dp) strictly inside the dock bar
        val shader = remember(enableRefraction) {
            if (enableRefraction && Build.VERSION.SDK_INT >= 33) RuntimeShader(LENS_SHADER) else null
        }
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
                        shape = DockInnerShape
                        clip = true
                        if (enableRefraction && Build.VERSION.SDK_INT >= 33) {
                            renderEffect = if (shader != null && lift.value > 0.08f) {
                                buildLensEffect(
                                    shader = shader,
                                    size = size,
                                    radiusPx = DockInnerRadiusDp.toPx(),
                                    band = 14.dp.toPx(),
                                    amount = up() * 11.dp.toPx(),
                                    rimPx = 1.1.dp.toPx(),
                                    rimStrength = p.rim,
                                )
                            } else {
                                null
                            }
                        } else {
                            renderEffect = null
                        }
                    }
            ) {
                Canvas(Modifier.fillMaxSize()) {
                    val g = lens()
                    if (enableRefraction && lift.value > 0.08f) {
                        val shift = origin - backdropOrigin()
                        translate(-(shift.x + g.left), -(shift.y + g.top)) { drawLayer(backdrop) }
                        translate(-g.left.toFloat(), -g.top.toFloat()) {
                            val outerR = DockOuterRadiusDp.toPx()
                            drawRoundRect(
                                color = p.card.copy(alpha = 0.34f),
                                size = Size(width, DockHeight.toPx()),
                                cornerRadius = CornerRadius(outerR, outerR),
                            )
                            drawRoundRect(
                                color = p.edge,
                                size = Size(width, DockHeight.toPx()),
                                cornerRadius = CornerRadius(outerR, outerR),
                                style = Stroke(1.5.dp.toPx()),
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

        // Top touch capture layer: tap or drag with vertical-drift lock & single haptic detent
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
