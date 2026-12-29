package org.schabi.newpipe.music.ui.components

import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp

/**
 * Adds a left/right swipe to skip the queue: swipe left for the next song, swipe right for the
 * previous one. Vertical scrolling and taps pass through because only a completed horizontal drag
 * beyond the threshold changes the track.
 */
@Composable
internal fun Modifier.swipeToChangeTrack(
    enabled: Boolean = true,
    onNext: () -> Unit,
    onPrevious: () -> Unit
): Modifier {
    val currentEnabled by rememberUpdatedState(enabled)
    val currentOnNext by rememberUpdatedState(onNext)
    val currentOnPrevious by rememberUpdatedState(onPrevious)
    return pointerInput(Unit) {
        var totalDrag = 0f
        detectHorizontalDragGestures(
            onDragStart = { totalDrag = 0f },
            onDragEnd = {
                if (currentEnabled) {
                    val direction = resolveHorizontalSwipe(
                        totalDragPx = totalDrag,
                        widthPx = size.width.toFloat(),
                        minThresholdPx = 24.dp.toPx()
                    )
                    when (direction) {
                        SwipeDirection.NEXT -> currentOnNext()
                        SwipeDirection.PREVIOUS -> currentOnPrevious()
                        SwipeDirection.NONE -> Unit
                    }
                }
                totalDrag = 0f
            },
            onDragCancel = { totalDrag = 0f }
        ) { change, dragAmount ->
            if (currentEnabled) {
                totalDrag += dragAmount
                change.consume()
            }
        }
    }
}
