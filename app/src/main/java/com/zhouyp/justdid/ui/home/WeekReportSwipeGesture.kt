package com.zhouyp.justdid.ui.home

import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.max

internal enum class WeekReportSwipeDirection { EARLIER, LATER }

/**
 * One instance per pointer gesture. Feed actual pointer deltas, including moves
 * that native scrolling can consume. Do not feed fling/animation deltas.
 *
 * The axis is chosen from total displacement since down. Only the portion of
 * the gesture spent at the applicable native scroll boundary is eligible for
 * a date change; reversing direction subtracts from that net displacement.
 */
internal class WeekReportSwipeGesture(
    thresholdPx: Float,
    private val touchSlopPx: Float,
) {
    private val triggerPx = max(thresholdPx, touchSlopPx)
    private enum class Axis { UNDECIDED, VERTICAL, REJECTED }
    private var axis = Axis.UNDECIDED
    private var totalX = 0f
    private var totalY = 0f
    private var boundaryY = 0f
    private var ended = false

    init {
        require(thresholdPx.isFinite() && thresholdPx > 0f)
        require(touchSlopPx.isFinite() && touchSlopPx >= 0f)
    }

    fun move(dx: Float, dy: Float, atBoundary: Boolean): WeekReportSwipeDirection? {
        if (ended) return null
        if (!dx.isFinite() || !dy.isFinite()) {
            cancel()
            return null
        }
        totalX += dx
        totalY += dy
        if (axis == Axis.UNDECIDED) {
            val x = abs(totalX)
            val y = abs(totalY)
            if (max(x, y) >= touchSlopPx) {
                when {
                    y > x * 1.2f -> axis = Axis.VERTICAL
                    x > y * 1.2f -> axis = Axis.REJECTED
                }
            }
        }
        if (axis == Axis.REJECTED || !atBoundary) {
            boundaryY = 0f
        } else {
            boundaryY += dy
        }
        return direction()
    }

    private fun direction(): WeekReportSwipeDirection? {
        if (axis != Axis.VERTICAL || abs(totalY) < abs(totalX) * 1.2f) return null
        return when {
            boundaryY <= -triggerPx -> WeekReportSwipeDirection.EARLIER
            boundaryY >= triggerPx -> WeekReportSwipeDirection.LATER
            else -> null
        }
    }

    /** A completed gesture can request at most one adjacent date. */
    fun finish(): WeekReportSwipeDirection? {
        if (ended) return null
        val result = direction()
        ended = true
        return result
    }

    fun cancel() {
        ended = true
        boundaryY = 0f
    }
}

internal fun adjacentWeekReportDate(
    active: LocalDate,
    direction: WeekReportSwipeDirection,
    available: Set<LocalDate>,
): LocalDate? = when (direction) {
    WeekReportSwipeDirection.EARLIER -> available.asSequence()
        .filter { it < active }.maxOrNull()
    WeekReportSwipeDirection.LATER -> available.asSequence()
        .filter { it > active }.minOrNull()
}
