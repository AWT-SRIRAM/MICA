package app.mica

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * OriginOS 7-style elastic jelly micro-interaction for hero buttons (Play/Pause,
 * primary action pills, floating controls).
 *
 * Uses PointerEventPass.Final with requireUnconsumed = false so underlying
 * Modifier.clickable handlers continue firing reliably without interruption.
 * All animated reads happen strictly inside graphicsLayer (0 recompositions).
 */
fun Modifier.micaJelly(
    enabled: Boolean = true,
    maxOffsetPx: Float = 18f,
): Modifier = if (!enabled) this else composed {
    val scope = rememberCoroutineScope()
    val sx = remember { Animatable(1f) }
    val sy = remember { Animatable(1f) }
    val ox = remember { Animatable(0f) }
    val oy = remember { Animatable(0f) }
    val wobble = remember { spring<Float>(dampingRatio = 0.48f, stiffness = 420f) }

    this
        .pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Final)
                scope.launch { sx.animateTo(1.06f, wobble) }
                scope.launch { sy.animateTo(0.94f, wobble) }

                while (true) {
                    val event = awaitPointerEvent(pass = PointerEventPass.Final)
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    if (!change.pressed) break
                    val d = change.positionChange()
                    if (abs(d.x) > 0.1f || abs(d.y) > 0.1f) {
                        scope.launch {
                            ox.snapTo((ox.value + d.x * 0.25f).coerceIn(-maxOffsetPx, maxOffsetPx))
                            oy.snapTo((oy.value + d.y * 0.25f).coerceIn(-maxOffsetPx, maxOffsetPx))
                            sx.snapTo(1f + (abs(d.x) * 0.008f).coerceAtMost(0.10f))
                            sy.snapTo(1f + (abs(d.y) * 0.008f).coerceAtMost(0.10f))
                        }
                    }
                }

                // Elastic rebound back to rest
                scope.launch { sx.animateTo(1f, wobble) }
                scope.launch { sy.animateTo(1f, wobble) }
                scope.launch { ox.animateTo(0f, wobble) }
                scope.launch { oy.animateTo(0f, wobble) }
            }
        }
        .graphicsLayer {
            scaleX = sx.value
            scaleY = sy.value
            translationX = ox.value
            translationY = oy.value
        }
}
