package org.schabi.newpipe.music.ui.components

/** The queue action requested by a horizontal swipe on the currently playing song. */
internal enum class SwipeDirection {
    NONE,
    PREVIOUS,
    NEXT
}

private const val SWIPE_THRESHOLD_FRACTION = 0.18f

/**
 * Resolves a completed horizontal drag into a queue action. Swiping left advances to the next
 * song, swiping right returns to the previous one. The drag must cover at least 18% of the swiped
 * surface or [minThresholdPx], whichever is larger, so a small accidental movement does nothing.
 */
internal fun resolveHorizontalSwipe(
    totalDragPx: Float,
    widthPx: Float,
    minThresholdPx: Float = 0f
): SwipeDirection {
    if (widthPx <= 0f) {
        return SwipeDirection.NONE
    }
    val threshold = maxOf(widthPx * SWIPE_THRESHOLD_FRACTION, minThresholdPx)
    return when {
        totalDragPx <= -threshold -> SwipeDirection.NEXT
        totalDragPx >= threshold -> SwipeDirection.PREVIOUS
        else -> SwipeDirection.NONE
    }
}
