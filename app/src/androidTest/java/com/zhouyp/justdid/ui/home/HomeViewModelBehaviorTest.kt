package com.zhouyp.justdid.ui.home

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.navigation.compose.rememberNavController
import com.zhouyp.justdid.domain.model.DailyDisplay
import com.zhouyp.justdid.domain.model.FetchIndexResult
import com.zhouyp.justdid.domain.model.FetchResult
import com.zhouyp.justdid.domain.model.PushResult
import com.zhouyp.justdid.domain.model.RecordGroup
import com.zhouyp.justdid.domain.model.RecordSource
import com.zhouyp.justdid.domain.repository.ConnectionRepository
import com.zhouyp.justdid.domain.repository.DailyReportRepository
import com.zhouyp.justdid.domain.repository.HomeRepository
import com.zhouyp.justdid.domain.repository.PushRepository
import java.time.LocalDate
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class HomeViewModelBehaviorTest {
    @get:Rule val reportCompose = createComposeRule()
    @Test
    fun consecutiveLineBreaksAreRejectedWithOneEvent() = runBlocking {
        val viewModel = createViewModel()
        viewModel.onInputTextChange("第一行")
        val event = async(start = CoroutineStart.UNDISPATCHED) {
            viewModel.pushUiEvents.first()
        }

        viewModel.onInputTextChange("第一行\n\n第二行")

        assertEquals("第一行", viewModel.uiState.value.inputText)
        assertEquals(PushUiEvent.Toast("不支持连续换行"), event.await())
        assertNull(withTimeoutOrNull(100) { viewModel.pushUiEvents.first() })
    }

    @Test
    fun singleLineBreakIsAccepted() {
        val viewModel = createViewModel()

        viewModel.onInputTextChange("第一行\n第二行")

        assertEquals("第一行\n第二行", viewModel.uiState.value.inputText)
    }

    @Test
    fun refreshResetsHistoryLoadingIndicator() = runBlocking {
        val viewModel = createViewModel()
        viewModel.onHistoryNavigationStarted()
        assertTrue(viewModel.uiState.value.historyLoadingIndicatorEnabled)

        viewModel.refreshDailyReport()

        withTimeout(2_000) {
            while (viewModel.uiState.value.historyLoadingIndicatorEnabled) {
                delay(10)
            }
        }
        assertFalse(viewModel.uiState.value.historyLoadingIndicatorEnabled)
    }

    @Test
    fun newDateJumpSupersedesLateLoadAndResetKeepsNewAnchor() = runBlocking {
        val today = LocalDate.now()
        val first = today.minusDays(4)
        val second = today.minusDays(2)
        val firstStarted = CompletableDeferred<Unit>()
        val releaseFirst = CompletableDeferred<Unit>()
        val viewModel = createViewModel(object : HomeRepository {
            override suspend fun saveRecord(content: String) = Unit
            override suspend fun getContentDates(): List<LocalDate> = listOf(first, second, today)
            override suspend fun getDailyDisplay(date: LocalDate): DailyDisplay {
                if (date == first) {
                    firstStarted.complete(Unit)
                    withContext(NonCancellable) { releaseFirst.await() }
                }
                val groups = if (date == today) emptyList() else {
                    listOf(RecordGroup("09:00", listOf("合成日报"), RecordSource.REPORT))
                }
                return DailyDisplay(date, groups)
            }
        })
        viewModel.refreshDailyReport()
        withTimeout(2_000) { viewModel.uiState.first { today in it.contentDates } }

        viewModel.jumpToReport(first)
        withTimeout(2_000) { firstStarted.await() }
        val firstToken = viewModel.uiState.value.pendingReportJump?.token
        try {
            viewModel.jumpToReport(second)
            val secondJump = withTimeout(2_000) {
                viewModel.uiState.first { it.pendingReportJump?.let { jump -> jump.date == second && jump.ready } == true }
                    .pendingReportJump!!
            }
            viewModel.evictWindow(emptySet())
            assertTrue(second in viewModel.uiState.value.displays)
            firstToken?.let(viewModel::finishReportJump)
            assertEquals(secondJump, viewModel.uiState.value.pendingReportJump)
            viewModel.finishReportJump(secondJump.token)
            assertNull(viewModel.uiState.value.pendingReportJump)
            assertEquals(second, viewModel.uiState.value.anchorDate)
        } finally {
            releaseFirst.complete(Unit)
        }
    }

    @Test
    fun staleSelectedDateClearsJumpAfterFileIsRemoved() = runBlocking {
        val today = LocalDate.now()
        val deletedDate = today.minusDays(1)
        val viewModel = createViewModel(object : HomeRepository {
            override suspend fun saveRecord(content: String) = Unit
            override suspend fun getContentDates(): List<LocalDate> = listOf(deletedDate, today)
            override suspend fun getDailyDisplay(date: LocalDate) = DailyDisplay(date, emptyList())
        })
        viewModel.refreshDailyReport()
        withTimeout(2_000) { viewModel.uiState.first { deletedDate in it.contentDates } }
        val feedback = async(start = CoroutineStart.UNDISPATCHED) { viewModel.pushUiEvents.first() }
        viewModel.jumpToReport(deletedDate)
        assertEquals(PushUiEvent.Toast("这一天没有可查看的日报"), withTimeout(2_000) { feedback.await() })
        assertNull(viewModel.uiState.value.pendingReportJump)
        assertEquals(today, viewModel.uiState.value.anchorDate)
    }

    @Test
    fun opensCalendarFromHomeHeaderAndShowsBeginningOfSelectedReport() {
        val today = LocalDate.now()
        val previous = today.minusDays(1)
        val dateChangeViewModel = createViewModel(object : HomeRepository {
            override suspend fun saveRecord(content: String) = Unit
            override suspend fun getContentDates(): List<LocalDate> = listOf(previous, today)
            override suspend fun getDailyDisplay(date: LocalDate): DailyDisplay {
                val rows = if (date == previous) {
                    (0..25).map { index ->
                        RecordGroup("09:${index.toString().padStart(2, '0')}", listOf("目标日报第 ${index + 1} 条"), RecordSource.REPORT)
                    }
                } else emptyList()
                return DailyDisplay(date, rows)
            }
        })
        reportCompose.setContent {
            MaterialTheme { HomeScreen(rememberNavController(), dateChangeViewModel) }
        }
        reportCompose.waitUntil(timeoutMillis = 5_000) {
            reportCompose.onAllNodesWithTag("report-header-$today").fetchSemanticsNodes().isNotEmpty()
        }
        reportCompose.onNodeWithTag("report-header-$today").performClick()
        reportCompose.onNodeWithTag("report-date-$today").assertIsNotEnabled()
        if (today.monthValue != previous.monthValue) {
            reportCompose.onNodeWithContentDescription("上个月").performClick()
        }
        reportCompose.onNodeWithTag("report-date-$previous").performClick()
        reportCompose.waitUntil(timeoutMillis = 5_000) {
            reportCompose.onAllNodesWithText("目标日报第 1 条").fetchSemanticsNodes().isNotEmpty()
        }
        reportCompose.onNodeWithTag("report-header-$previous").assertIsDisplayed()
        reportCompose.onNodeWithText("目标日报第 1 条").assertIsDisplayed()
    }

    private fun createViewModel(homeRepository: HomeRepository = FakeHomeRepository()): HomeViewModel = HomeViewModel(
        homeRepository = homeRepository,
        connectionRepository = FakeConnectionRepository(),
        pushRepository = FakePushRepository(),
        dailyReportRepository = FakeDailyReportRepository()
    )

    private class FakeHomeRepository : HomeRepository {
        override suspend fun saveRecord(content: String) = Unit
        override suspend fun getContentDates(): List<LocalDate> = listOf(LocalDate.now())
        override suspend fun getDailyDisplay(date: LocalDate): DailyDisplay =
            DailyDisplay(date, emptyList())
    }

    private class FakeConnectionRepository : ConnectionRepository {
        override val isConnected = MutableStateFlow(false)
        override suspend fun connectToMaster(url: String): Boolean = true
        override fun startPolling() = Unit
        override fun stopPolling() = Unit
    }

    private class FakePushRepository : PushRepository {
        override suspend fun push(): PushResult = PushResult.NoData
        override suspend fun discardBatch(batchId: String) = Unit
    }

    private class FakeDailyReportRepository : DailyReportRepository {
        override val cacheUsage = MutableStateFlow(0L)
        override suspend fun refreshCacheUsage() = Unit
        override suspend fun fetch(dates: List<LocalDate>): FetchResult = FetchResult.Success
        override suspend fun fetchIndex(dates: List<LocalDate>): FetchIndexResult =
            FetchIndexResult.Success(emptyList())
        override suspend fun clear(dates: List<LocalDate>) = Unit
        override suspend fun clearBefore(cutoff: LocalDate) = Unit
        override suspend fun getReportStatus(): Map<LocalDate, Int> = emptyMap()
    }
}
