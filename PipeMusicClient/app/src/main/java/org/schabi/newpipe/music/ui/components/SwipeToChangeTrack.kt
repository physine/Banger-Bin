package org.schabi.newpipe.music.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs

private const val SWIPE_EXIT_DURATION_MS = 160
private const val SWIPE_VISUAL_RANGE_FRACTION = 0.45f

/**
 * Adds a left/right swipe to skip the queue: swipe left for the next song, swipe right for the
 * previous one. The swiped content follows the finger, shrinks and tilts slightly, then either
 * springs back or slides out before the track changes. Vertical scrolling and taps pass through
 * because only a completed horizontal drag beyond the threshold changes the track.
 */
@Composable
internal fun Modifier.swipeToChangeTrack(
    enabled: Boolean = true,
    rotationEnabled: Boolean = false,
    scaleDown: Float = 0.05f,
    fade: Float = 0.18f,
    onNext: () -> Unit,
    onPrevious: () -> Unit
): Modifier {
    val currentEnabled by rememberUpdatedState(enabled)
    val currentOnNext by rememberUpdatedState(onNext)
    val currentOnPrevious by rememberUpdatedState(onPrevious)
    val scope = rememberCoroutineScope()
    var swipeOffset by remember { mutableFloatStateOf(0f) }
    var animationJob by remember { mutableStateOf<Job?>(null) }

    val settleSpec = remember {
        spring<Float>(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMediumLow
        )
    }
    val exitSpec = remember {
        tween<Float>(SWIPE_EXIT_DURATION_MS, easing = FastOutSlowInEasing)
    }

    val visualModifier = Modifier.graphicsLayer {
        val width = size.width.coerceAtLeast(1f)
        val progress = (abs(swipeOffset) / (width * SWIPE_VISUAL_RANGE_FRACTION))
            .coerceIn(0f, 1f)
        translationX = swipeOffset
        val scale = 1f - progress * scaleDown
        scaleX = scale
        scaleY = scale
        alpha = 1f - progress * fade
        rotationZ = if (rotationEnabled) (swipeOffset / width) * 5f else 0f
    }

    val gestureModifier = Modifier.pointerInput(Unit) {
        var dragStartOffset = 0f
        var dragDelta = 0f
        var dragWidth = 1f
        detectHorizontalDragGestures(
            onDragStart = {
                animationJob?.cancel()
                dragStartOffset = swipeOffset
                dragDelta = 0f
                dragWidth = size.width.toFloat().coerceAtLeast(1f)
            },
            onDragEnd = {
                val direction = if (currentEnabled) {
                    resolveHorizontalSwipe(
                        totalDragPx = dragDelta,
                        widthPx = dragWidth,
                        minThresholdPx = 24.dp.toPx()
                    )
                } else {
                    SwipeDirection.NONE
                }
                animationJob = scope.launch {
                    if (direction == SwipeDirection.NONE) {
                        animate(swipeOffset, 0f, animationSpec = settleSpec) { value, _ ->
                            swipeOffset = value
                        }
                    } else {
                        val exitTarget = if (direction == SwipeDirection.NEXT) {
                            -dragWidth
                        } else {
                            dragWidth
                        }
                        animate(
                            swipeOffset,
                            exitTarget,
                            animationSpec = exitSpec
                        ) { value, _ ->
                            swipeOffset = value
                        }
                        when (direction) {
                            SwipeDirection.NEXT -> currentOnNext()
                            SwipeDirection.PREVIOUS -> currentOnPrevious()
                            SwipeDirection.NONE -> Unit
                        }
                        // The next track is already at the center; it appears as the old one
                        // slides off rather than replaying the gesture from the opposite edge.
                        swipeOffset = 0f
                    }
                }
            },
            onDragCancel = {
                animationJob = scope.launch {
                    animate(swipeOffset, 0f, animationSpec = settleSpec) { value, _ ->
                        swipeOffset = value
                    }
                }
            }
        ) { change, dragAmount ->
            if (currentEnabled) {
                dragDelta += dragAmount
                swipeOffset = (dragStartOffset + dragDelta).coerceIn(-dragWidth, dragWidth)
                change.consume()
            }
        }
    }

    return gestureModifier.then(visualModifier)
}
