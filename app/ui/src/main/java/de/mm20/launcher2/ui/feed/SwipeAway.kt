// SPDX-License-Identifier: GPL-3.0-or-later
package de.mm20.launcher2.ui.feed

import androidx.compose.animation.core.animate
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * A card that is swiped away to the right. Only that way: a swipe to the left is left alone, as it
 * goes back to the home screen. [label] names the action for screen readers.
 */
@Composable
internal fun SwipeAway(label: String, onAway: () -> Unit, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val scope = rememberCoroutineScope()
    val away by rememberUpdatedState(onAway)
    var x by remember { mutableFloatStateOf(0f) }
    Box(
        modifier
            .semantics { customActions = listOf(CustomAccessibilityAction(label) { away(); true }) }
            .pointerInput(Unit) {
                var settling: Job? = null
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    var from = 0f
                    val start = awaitHorizontalTouchSlopOrCancellation(down.id) { change, over ->
                        if (over > 0f) {
                            change.consume()
                            from = over
                        }
                    } ?: return@awaitEachGesture
                    settling?.cancel()
                    x += from
                    val tracker = VelocityTracker()
                    tracker.addPointerInputChange(start)
                    val lifted = horizontalDrag(start.id) { change ->
                        tracker.addPointerInputChange(change)
                        x = (x + change.positionChange().x).coerceAtLeast(0f)
                        change.consume()
                    }
                    val speed = tracker.calculateVelocity().x
                    val gone = lifted && (x > size.width * 0.4f && speed > -FLING.toPx() || x > 48.dp.toPx() && speed > FLING.toPx())
                    settling = scope.launch {
                        animate(x, if (gone) size.width.toFloat() else 0f, if (gone) speed.coerceAtLeast(0f) else 0f) { value, _ -> x = value.coerceAtLeast(0f) }
                        if (gone) away()
                    }
                }
            }
            .graphicsLayer {
                translationX = x
                alpha = if (size.width > 0f) (1f - x / size.width).coerceIn(0f, 1f) else 1f
            },
    ) { content() }
}

/** Per second. */
private val FLING = 600.dp
