package org.schabi.newpipe.music.ui.components

import org.junit.Assert.assertEquals
import org.junit.Test

class SwipeGestureTest {

    @Test
    fun swipeLeftBeyondThresholdRequestsNext() {
        assertEquals(SwipeDirection.NEXT, resolveHorizontalSwipe(totalDragPx = -120f, widthPx = 400f))
    }

    @Test
    fun swipeRightBeyondThresholdRequestsPrevious() {
        assertEquals(
            SwipeDirection.PREVIOUS,
            resolveHorizontalSwipe(totalDragPx = 120f, widthPx = 400f)
        )
    }

    @Test
    fun shortDragAndZeroWidthDoNothing() {
        assertEquals(SwipeDirection.NONE, resolveHorizontalSwipe(totalDragPx = -70f, widthPx = 400f))
        assertEquals(SwipeDirection.NONE, resolveHorizontalSwipe(totalDragPx = 70f, widthPx = 400f))
        assertEquals(SwipeDirection.NONE, resolveHorizontalSwipe(totalDragPx = -500f, widthPx = 0f))
    }

    @Test
    fun dragAtThresholdTriggersAction() {
        assertEquals(SwipeDirection.NEXT, resolveHorizontalSwipe(totalDragPx = -80f, widthPx = 400f))
        assertEquals(
            SwipeDirection.PREVIOUS,
            resolveHorizontalSwipe(totalDragPx = 80f, widthPx = 400f)
        )
    }

    @Test
    fun minimumThresholdWinsWhenTheSurfaceIsSmall() {
        assertEquals(
            SwipeDirection.NONE,
            resolveHorizontalSwipe(totalDragPx = -30f, widthPx = 100f, minThresholdPx = 48f)
        )
        assertEquals(
            SwipeDirection.NEXT,
            resolveHorizontalSwipe(totalDragPx = -48f, widthPx = 100f, minThresholdPx = 48f)
        )
    }
}
