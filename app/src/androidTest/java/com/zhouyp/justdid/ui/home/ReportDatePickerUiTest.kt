package com.zhouyp.justdid.ui.home

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class ReportDatePickerUiTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun emptyMonthDoesNotPreventBrowsingToOlderReports() {
        val header = LocalDate.of(2025, 1, 3)
        val older = LocalDate.of(2024, 11, 17)
        compose.setContent {
            MaterialTheme {
                ReportDatePickerDialog(header, setOf(older), onSelect = {}, onDismissRequest = {})
            }
        }
        compose.onNodeWithContentDescription("上个月").performClick()
        compose.onNodeWithText("2024年12月 ▾").assertIsDisplayed()
        compose.onNodeWithTag("report-date-2024-12-17").assertIsNotEnabled()
        compose.onNodeWithContentDescription("上个月").performClick()
        compose.onNodeWithText("2024年11月 ▾").assertIsDisplayed()
    }

    @Test
    fun returnToTodayIsSeparateFromDisabledEmptyDate() {
        val today = LocalDate.of(2025, 1, 3)
        var selected: LocalDate? = null
        var returned = false
        compose.setContent {
            MaterialTheme {
                ReportDatePickerDialog(
                    initialDate = today,
                    availableDates = emptySet(),
                    onSelect = { selected = it },
                    onReturnToToday = { returned = true },
                    onDismissRequest = {}
                )
            }
        }
        compose.onNodeWithTag("report-date-2025-01-03").assertIsNotEnabled()
        compose.onNodeWithTag("report-picker-today").performClick()
        compose.runOnIdle {
            assertEquals(null, selected)
            assertEquals(true, returned)
        }
    }

    @Test
    fun opensInHeaderMonthAndSelectsOnlyAvailableDatesAcrossYearBoundary() {
        val header = LocalDate.of(2025, 1, 3)
        val older = LocalDate.of(2024, 12, 17)
        var selected: LocalDate? = null
        compose.setContent {
            MaterialTheme {
                ReportDatePickerDialog(
                    initialDate = header,
                    availableDates = setOf(header, older),
                    onSelect = { selected = it },
                    onDismissRequest = {}
                )
            }
        }
        compose.onNodeWithTag("report-date-picker").assertIsDisplayed()
        compose.onNodeWithText("2025年1月 ▾").assertIsDisplayed()
        compose.onNodeWithTag("report-date-2025-01-04").assertIsNotEnabled()
        compose.onNodeWithContentDescription("上个月").performClick()
        compose.onNodeWithText("2024年12月 ▾").assertIsDisplayed()
        compose.onNodeWithTag("report-date-2024-12-17").performClick()
        compose.runOnIdle { assertEquals(older, selected) }
    }
}
