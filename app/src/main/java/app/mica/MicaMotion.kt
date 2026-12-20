package app.mica

import androidx.compose.animation.core.spring

/**
 * Shared physics-driven motion tokens for Mica Android (120 FPS safe).
 * Always read animated values inside graphicsLayer / offset lambdas to avoid
 * per-frame recompositions.
 */
object MicaMotion {
    // Effortless liquid dock pill glide (snappy, gentle settle, stays inside bar)
    val LiquidSpring = spring<Float>(
        dampingRatio = 0.72f,
        stiffness = 380f,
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

    // Settings gear press rotation spring
    val GearSpring = spring<Float>(
        dampingRatio = 0.75f,
        stiffness = 350f,
    )
}
