package app.mica

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import kotlinx.coroutines.launch
import kotlin.math.min

/**
 * Global zero-recomposition tactile press physics (DrawModifierNode).
 * Provided once at the root via LocalIndication inside MaterialTheme so every
 * clickable button, chip, icon, card, and row inherits spring squish + glass sheen.
 */
object MicaGlassIndication : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode =
        MicaGlassIndicationNode(interactionSource)

    override fun hashCode(): Int = -1
    override fun equals(other: Any?): Boolean = other === this
}

private class MicaGlassIndicationNode(
    private val interactionSource: InteractionSource,
) : Modifier.Node(), DrawModifierNode {

    private val pressScale = Animatable(1f)
    private val glowAlpha = Animatable(0f)

    override fun onAttach() {
        coroutineScope.launch {
            interactionSource.interactions.collect { interaction ->
                when (interaction) {
                    is PressInteraction.Press -> {
                        launch {
                            pressScale.animateTo(
                                targetValue = 0.95f,
                                animationSpec = spring(
                                    dampingRatio = 0.7f,
                                    stiffness = 600f,
                                ),
                            )
                        }
                        launch {
                            glowAlpha.animateTo(0.14f, tween(90))
                        }
                    }
                    is PressInteraction.Release,
                    is PressInteraction.Cancel -> {
                        launch {
                            pressScale.animateTo(
                                targetValue = 1f,
                                animationSpec = spring(
                                    dampingRatio = 0.55f,
                                    stiffness = 450f,
                                ),
                            )
                        }
                        launch {
                            glowAlpha.animateTo(0f, tween(220))
                        }
                    }
                }
            }
        }
    }

    override fun ContentDrawScope.draw() {
        scale(scale = pressScale.value) {
            this@draw.drawContent()
        }
        if (glowAlpha.value > 0.001f) {
            val radius = (min(size.width, size.height) * 0.58f).coerceAtLeast(1f)
            val corner = (min(size.width, size.height) * 0.28f).coerceAtLeast(0f)
            drawRoundRect(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color.White.copy(alpha = glowAlpha.value),
                        Color.Transparent,
                    ),
                    center = Offset(size.width / 2f, size.height / 2f),
                    radius = radius,
                ),
                cornerRadius = CornerRadius(corner, corner),
            )
        }
    }
}
