package app.mica

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.os.Build
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity

/**
 * OriginOS 7 / iOS 26-style optical liquid glass refraction shader (Android 13+ AGSL).
 *
 * Features:
 * - Tight outer-meniscus Snell's Law UV pinch (8.5dp rim, pow(rimFactor, 3.2))
 * - Crystal-clear 1.04x center magnification (no milky wash)
 * - Micro-subtle RGB chromatic dispersion (±1.15dp) strictly along the curved rim
 * - Razor-thin directional Fresnel highlight (top-left & bottom-right)
 * - Idle shader bypass: renderEffect = null when expandProgress <= 0.005f (0% GPU cost at rest)
 *
 * Safe for 120 Hz R8 Release builds. Never wrap active LibVLC video surfaces inside this modifier.
 */
private const val LIQUID_GLASS_AGSL = """
    uniform shader content;
    uniform float2 uCenter;
    uniform float2 uHalfSize;
    uniform float uRadius;
    uniform float uProgress;
    uniform float uDensity;

    float sdRoundedBox(float2 p, float2 b, float r) {
        float2 q = abs(p) - b + r;
        return min(max(q.x, q.y), 0.0) + length(max(q, 0.0)) - r;
    }

    float2 calcNormal(float2 p, float2 b, float r) {
        float eps = 0.75 * uDensity;
        float dx = sdRoundedBox(p + float2(eps, 0.0), b, r) - sdRoundedBox(p - float2(eps, 0.0), b, r);
        float dy = sdRoundedBox(p + float2(0.0, eps), b, r) - sdRoundedBox(p - float2(0.0, eps), b, r);
        float2 g = float2(dx, dy);
        float len = length(g);
        return len > 0.0001 ? g / len : float2(0.0, 0.0);
    }

    half4 main(float2 fragCoord) {
        if (uProgress <= 0.005) {
            return content.eval(fragCoord);
        }

        float2 p = fragCoord - uCenter;
        float shadowSpread = 16.0 * uDensity;

        if (abs(p.x) > uHalfSize.x + shadowSpread || abs(p.y) > uHalfSize.y + shadowSpread) {
            return content.eval(fragCoord);
        }

        float d = sdRoundedBox(p, uHalfSize, uRadius);

        if (d > 0.0) {
            float shadowAlpha = exp(-d / (5.5 * uDensity)) * 0.075 * uProgress;
            float yBias = smoothstep(-uHalfSize.y, uHalfSize.y, p.y);
            shadowAlpha *= (0.75 + 0.45 * yBias);
            half4 base = content.eval(fragCoord);
            float3 darkened = base.rgb * (1.0 - shadowAlpha);
            return half4(darkened, base.a);
        }

        float rimWidth = 8.5 * uDensity;
        float edgeDist = clamp(-d / rimWidth, 0.0, 1.0);
        float rimFactor = 1.0 - edgeDist;
        float meniscus = pow(rimFactor, 3.2);

        float2 n = calcNormal(p, uHalfSize, uRadius);

        float magScale = mix(1.0, 1.04, uProgress);
        float2 magPos = uCenter + (p / magScale);
        float refractStrength = 13.5 * uDensity * uProgress;
        float2 refractedPos = magPos - n * meniscus * refractStrength;

        float chroma = 1.15 * uDensity * meniscus * uProgress;
        half r = content.eval(refractedPos + n * chroma).r;
        half g = content.eval(refractedPos).g;
        half b = content.eval(refractedPos - n * chroma).b;
        float3 glassColor = float3(r, g, b);

        float rimLine = smoothstep(1.1 * uDensity, 0.0, -d);
        float2 lightDir = normalize(float2(-0.55, -0.83));
        float topLeftSpec = pow(max(dot(n, lightDir), 0.0), 2.2);
        float bottomRightSpec = pow(max(dot(n, -lightDir), 0.0), 3.0) * 0.55;
        float fresnel = (topLeftSpec + bottomRightSpec) * rimLine * 0.65 * uProgress;

        float topSheen = smoothstep(0.0, -uHalfSize.y, p.y) * rimFactor * 0.045 * uProgress;
        float hairline = smoothstep(0.7 * uDensity, 0.0, -d) * 0.04 * uProgress;

        float3 finalRgb = glassColor + float3(fresnel + topSheen) - float3(hairline);
        return half4(clamp(finalRgb, 0.0, 1.0), 1.0);
    }
"""

fun Modifier.liquidGlassRefraction(
    dropletCenterPx: () -> Offset,
    dropletSizePx: () -> Size,
    expandProgress: () -> Float,
): Modifier = composed {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
        return@composed this
    }

    val density = LocalDensity.current.density
    val shader = remember { RuntimeShader(LIQUID_GLASS_AGSL) }

    this.graphicsLayer {
        val progress = expandProgress()
        if (progress <= 0.005f) {
            renderEffect = null
            return@graphicsLayer
        }

        val size = dropletSizePx()
        if (size.width <= 1f || size.height <= 1f) {
            renderEffect = null
            return@graphicsLayer
        }

        val center = dropletCenterPx()
        val halfW = size.width * 0.5f
        val halfH = size.height * 0.5f

        shader.setFloatUniform("uCenter", center.x, center.y)
        shader.setFloatUniform("uHalfSize", halfW, halfH)
        shader.setFloatUniform("uRadius", halfH)
        shader.setFloatUniform("uProgress", progress)
        shader.setFloatUniform("uDensity", density)

        renderEffect = RenderEffect
            .createRuntimeShaderEffect(shader, "content")
            .asComposeRenderEffect()
    }
}
