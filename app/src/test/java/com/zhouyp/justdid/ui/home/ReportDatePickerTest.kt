package com.zhouyp.justdid.ui.home

import java.time.LocalDate
import java.time.YearMonth
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReportDatePickerTest {
    @Test
    fun reverseCoordinatesDoNotMoveAnAlreadyTopAlignedHeader() {
        assertEquals(0f, reverseReportJumpDelta(600, 572, 28), 0f)
        assertEquals(-572f, reverseReportJumpDelta(600, 0, 28), 0f)
    }
    @Test
    fun leapMonthIncludesFebruary29AndStartsAtMonday() {
        val cells = reportMonthCells(YearMonth.of(2024, 2))
        assertEquals(0, cells.size % 7)
        assertEquals(3, cells.indexOfFirst { it != null })
        assertEquals(LocalDate.of(2024, 2, 29), cells.filterNotNull().last())
    }

    @Test
    fun adjacentMonthsOnlyOccupyEmptyCells() {
        val december = reportMonthCells(YearMonth.of(2024, 12))
        val january = reportMonthCells(YearMonth.of(2025, 1))
        assertNull(december.first())
        assertEquals(31, december.count { it != null })
        assertEquals(LocalDate.of(2025, 1, 1), january.filterNotNull().first())
        assertTrue(january.filterNotNull().all { it.year == 2025 && it.monthValue == 1 })
    }

    @Test
    fun emptyTodayIsNotSelectableButRealTodayIs() {
        val today = LocalDate.of(2025, 1, 1)
        val dateWithLocalRecords = today.minusDays(4)
        val future = today.plusDays(1)
        val dates = listOf(dateWithLocalRecords, today, future)
        assertEquals(setOf(dateWithLocalRecords), selectableReportDates(dates, today, false))
        val available = selectableReportDates(dates, today, true)
        assertEquals(setOf(dateWithLocalRecords, today), available)
        assertFalse(future in available)
    }
}
