package app.yougram.core.ui

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.composed
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import kotlinx.coroutines.channels.Channel
import kotlin.math.abs

private class MotionBlurState {
    // Scroll distance accumulated between animation frames.
    var acc = 0f
    var blur by mutableFloatStateOf(0f)
    val wake = Channel<Unit>(Channel.CONFLATED)
}

// Baseline values at 100% intensity.
private const val DEAD_ZONE = 1.5f
private const val BLUR_GAIN = 0.82f
private const val MAX_BLUR = 26f

/** Motion blur intensity from settings: 0 disables it, 1 is standard, MAX is twice as strong. */
object MotionBlurIntensity {
    const val DEFAULT = 1f
    const val MAX = 2f
    var value by mutableFloatStateOf(DEFAULT)
}

/**
 * Applies motion blur only to the scrollable content layer.
 * Attach it outside the scrolling modifier. Vertical scrolling blurs vertically;
 * horizontal scrolling blurs horizontally. The frame loop runs only while scrolling.
 */
fun Modifier.motionBlurVertical(): Modifier = motionBlur(Orientation.Vertical)

fun Modifier.motionBlurHorizontal(): Modifier = motionBlur(Orientation.Horizontal)

private fun Modifier.motionBlur(axis: Orientation): Modifier = composed {
    val fancy = rememberDeviceTier() != DeviceTier.Low && !rememberReduceMotion()
    val off by remember { derivedStateOf { MotionBlurIntensity.value <= 0f } }
    if (!fancy || off) return@composed Modifier

    val state = remember { MotionBlurState() }
    val connection = remember(state, axis) {
        object : NestedScrollConnection {
            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource
            ): Offset {
                val delta = if (axis == Orientation.Vertical) consumed.y else consumed.x
                if (delta != 0f) {
                    state.acc += delta
                    state.wake.trySend(Unit)
                }
                return Offset.Zero
            }
        }
    }

    LaunchedEffect(state) {
        for (ignored in state.wake) {
            var smooth = 0f
            state.acc = 0f
            while (true) {
                withFrameNanos { }
                val distance = abs(state.acc)
                state.acc = 0f

                // React faster to acceleration, then ease out smoothly as scrolling slows.
                val response = if (distance > smooth) 0.45f else 0.22f
                smooth += (distance - smooth) * response

                val intensity = MotionBlurIntensity.value.coerceAtLeast(0f)
                state.blur = ((smooth - DEAD_ZONE) * BLUR_GAIN)
                    .coerceIn(0f, MAX_BLUR) * intensity

                if (smooth < 0.5f) break
            }
            state.blur = 0f
        }
    }

    Modifier
        .nestedScroll(connection)
        .graphicsLayer {
            val blur = state.blur
            renderEffect = if (blur > 0.3f) {
                if (axis == Orientation.Vertical) {
                    BlurEffect(0f, blur, TileMode.Decal)
                } else {
                    BlurEffect(blur, 0f, TileMode.Decal)
                }
            } else {
                null
            }
        }
}
