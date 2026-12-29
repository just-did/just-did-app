package com.zhouyp.justdid.ui.home

import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class WeekReportSwipeGestureTest {
    private fun gesture() = WeekReportSwipeGesture(thresholdPx = 34f, touchSlopPx = 8f)

    @Test fun tapAndShortVerticalNeverTrigger() {
        assertNull(gesture().finish())
        val short = gesture()
        assertNull(short.move(0f, -33f, true))
        assertNull(short.finish())
    }

    @Test fun exactThresholdDoesNotAddTouchSlop() {
        val g = gesture()
        assertNull(g.move(0f, -6f, true))
        assertEquals(WeekReportSwipeDirection.EARLIER, g.move(0f, -28f, true))
        assertEquals(WeekReportSwipeDirection.EARLIER, g.finish())
    }

    @Test fun upwardBoundaryMoveTriggersEarlierExactlyOnce() {
        val g = gesture()
        assertEquals(WeekReportSwipeDirection.EARLIER, g.move(2f, -40f, true))
        assertEquals(WeekReportSwipeDirection.EARLIER, g.finish())
        assertNull(g.finish())
        assertNull(g.move(0f, -100f, true))
    }

    @Test fun downwardBoundaryMoveTriggersLater() {
        val g = gesture()
        assertNull(g.move(1f, 20f, true))
        assertEquals(WeekReportSwipeDirection.LATER, g.move(0f, 15f, true))
        assertEquals(WeekReportSwipeDirection.LATER, g.finish())
    }

    @Test fun longNativeConsumedScrollNeverTriggers() {
        val g = gesture()
        repeat(20) { assertNull(g.move(0f, -40f, false)) }
        assertNull(g.finish())
    }

    @Test fun nativeScrollDistanceDoesNotCountTowardBoundaryThreshold() {
        val g = gesture()
        assertNull(g.move(0f, -500f, false))
        assertNull(g.move(0f, -33f, true))
        assertNull(g.finish())
        val next = gesture()
        next.move(0f, -500f, false)
        assertEquals(WeekReportSwipeDirection.EARLIER, next.move(0f, -34f, true))
        assertEquals(WeekReportSwipeDirection.EARLIER, next.finish())
    }

    @Test fun leavingBoundaryClearsFeedbackAndAccumulatedDistance() {
        val g = gesture()
        assertEquals(WeekReportSwipeDirection.EARLIER, g.move(0f, -40f, true))
        assertNull(g.move(0f, -2f, false))
        assertNull(g.move(0f, -10f, true))
        assertNull(g.finish())
    }

    @Test fun horizontalAxisCannotBeConvertedIntoDateSwipe() {
        val g = gesture()
        assertNull(g.move(30f, 2f, true))
        assertNull(g.move(0f, -200f, true))
        assertNull(g.finish())
    }

    @Test fun diagonalMotionDoesNotLockVerticalAxis() {
        val g = gesture()
        repeat(4) { assertNull(g.move(20f, -20f, true)) }
        assertNull(g.finish())
    }

    @Test fun reversingBeforeReleaseCancelsPriorThresholdFeedback() {
        val g = gesture()
        assertEquals(WeekReportSwipeDirection.EARLIER, g.move(0f, -40f, true))
        assertNull(g.move(0f, 10f, true))
        assertNull(g.finish())
    }

    @Test fun deliberateOppositeBoundarySwipeUsesNetDistance() {
        val g = gesture()
        g.move(0f, -40f, true)
        assertEquals(WeekReportSwipeDirection.LATER, g.move(0f, 75f, true))
        assertEquals(WeekReportSwipeDirection.LATER, g.finish())
    }

    @Test fun cancelledGestureCannotTrigger() {
        val g = gesture()
        assertEquals(WeekReportSwipeDirection.LATER, g.move(0f, 45f, true))
        g.cancel()
        assertNull(g.finish())
        assertNull(g.move(0f, 100f, true))
    }

    @Test fun flingWithoutPointerMovementCannotTrigger() {
        val g = gesture()
        // Native consumed pointer movement ends; inertia must not call move().
        g.move(0f, -100f, false)
        assertNull(g.finish())
        assertNull(gesture().finish())
    }

    @Test fun nonfiniteDeltaCancelsGesture() {
        val g = gesture()
        g.move(0f, -40f, true)
        assertNull(g.move(Float.NaN, 0f, true))
        assertNull(g.finish())
    }

    @Test fun reportsChooseNearestActualDateAcrossSparseMonths() {
        val active = LocalDate.of(2026, 12, 29)
        val earlier = active.minusDays(18)
        val later = active.plusDays(25)
        val available = setOf(active.minusMonths(3), earlier, active, later, active.plusMonths(3))
        assertEquals(earlier, adjacentWeekReportDate(active, WeekReportSwipeDirection.EARLIER, available))
        assertEquals(later, adjacentWeekReportDate(active, WeekReportSwipeDirection.LATER, available))
    }

    @Test fun noAdjacentDateDoesNotInventEmptyDay() {
        val active = LocalDate.of(2026, 12, 29)
        assertNull(adjacentWeekReportDate(active, WeekReportSwipeDirection.EARLIER, emptySet()))
        assertNull(adjacentWeekReportDate(active, WeekReportSwipeDirection.LATER, setOf(active, active.minusDays(2))))
        assertNull(adjacentWeekReportDate(active, WeekReportSwipeDirection.EARLIER, setOf(active, active.plusDays(2))))
    }
}
