package app.mica

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.spring
import androidx.compose.ui.util.lerp
import kotlin.math.PI
import kotlin.math.abs

/**
 * Shared physics-driven motion tokens for Mica Android (120 FPS safe).
 * Always read animated values inside graphicsLayer / offset lambdas to avoid
 * per-frame recompositions.
 */
object MicaMotion {
    /**
     * Converts iOS-style (duration, bounce) parameters into a Compose SpringSpec.
     */
    fun <T> iosSpring(duration: Float = 0.5f, bounce: Float = 0f): SpringSpec<T> {
        val safeDuration = duration.coerceAtLeast(0.08f)
        val omega = (2f * PI.toFloat()) / safeDuration
        return spring(
            dampingRatio = (1f - bounce).coerceIn(0.1f, 1.0f),
            stiffness = omega * omega,
        )
    }

    /**
     * OriginOS 7-style speed-adaptive spring: slow drags settle softly,
     * fast flicks respond crisply without feeling sluggish.
     */
    fun adaptiveSpring(velocityPxPerSec: Float): SpringSpec<Float> {
        val v = (abs(velocityPxPerSec) / 3000f).coerceIn(0f, 1f)
        return spring(
            dampingRatio = lerp(0.90f, 0.72f, v),
            stiffness = lerp(300f, 700f, v),
            visibilityThreshold = 0.001f,
        )
    }

    // Standard iOS-inspired spring presets
    val Smooth: SpringSpec<Float> = iosSpring(duration = 0.48f, bounce = 0f)
    val Snappy: SpringSpec<Float> = iosSpring(duration = 0.34f, bounce = 0.12f)
    val Bouncy: SpringSpec<Float> = iosSpring(duration = 0.46f, bounce = 0.28f)

    // Effortless bouncy liquid dock pill glide (matches web cubic-bezier(0.34, 1.56, 0.64, 1))
    val LiquidSpring = spring<Float>(
        dampingRatio = 0.56f,
        stiffness = 400f,
        visibilityThreshold = 0.001f,
    )

    // 3-dots popup & settings container morph bloom
    val MorphSpring = spring<Float>(
        dampingRatio = 0.78f,
        stiffness = 420f,
    )

    // Library sub-tabs shared-axis transition
    val TabSpring = spring<Float>(
        dampingRatio = 0.85f,
        stiffness = 500f,
    )

    // 120 Hz dual-edge liquid dock pill springs (leading edge snaps ahead, trailing edge catches up)
    val DockLeadSpring = spring<Float>(
        dampingRatio = 0.74f,
        stiffness = 720f,
        visibilityThreshold = 0.001f,
    )
    val DockTrailSpring = spring<Float>(
        dampingRatio = 0.66f,
        stiffness = 390f,
        visibilityThreshold = 0.001f,
    )
    val DockDragSpring = spring<Float>(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = 1600f,
        visibilityThreshold = 0.001f,
    )
    val DockIconPopSpring = spring<Float>(
        dampingRatio = 0.58f,
        stiffness = 540f,
        visibilityThreshold = 0.001f,
    )

    // Settings gear press rotation spring
    val GearSpring = spring<Float>(
        dampingRatio = 0.75f,
        stiffness = 350f,
    )
}
