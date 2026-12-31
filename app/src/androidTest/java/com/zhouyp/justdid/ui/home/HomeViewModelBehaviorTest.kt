package com.zhouyp.justdid.ui.home

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.espresso.Espresso
import android.util.Log
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.text.TextLayoutResult
import android.graphics.Bitmap
import java.io.File
import java.nio.file.Files
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.geometry.Rect
import androidx.test.platform.app.InstrumentationRegistry
import com.zhouyp.justdid.data.theme.StrictJson
import com.zhouyp.justdid.ui.theme.DtcgResolver
import com.zhouyp.justdid.ui.theme.resolvedHomeStyle
import java.util.concurrent.atomic.AtomicInteger
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.performTextInput
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.Modifier
import java.util.concurrent.atomic.AtomicReference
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
    fun dateReadsDeduplicateFailRetryAndRetainSparseNeighbours() = runBlocking {
        val today = LocalDate.now()
        val old = today.minusDays(45)
        val empty = today.minusDays(90)
        val calls = AtomicInteger()
        val gate = CompletableDeferred<Unit>()
        val started = CompletableDeferred<Unit>()
        val vm = createViewModel(object : HomeRepository {
            override suspend fun saveRecord(content: String) = Unit
            override suspend fun getContentDates() = listOf(today, old, empty)
            override suspend fun getDailyDisplay(date: LocalDate): DailyDisplay {
                if(date==old && calls.incrementAndGet()==1) {
                    started.complete(Unit);gate.await();throw IllegalStateException("fixture")
                }
                return DailyDisplay(date, if(date==old) listOf(RecordGroup("09:00",listOf("retry success"),RecordSource.REPORT)) else emptyList())
            }
        })
        vm.refreshDailyReport()
        withTimeout(4_000){vm.uiState.first{today in it.displays && !it.historyRefreshing}}
        vm.loadDisplay(old);withTimeout(4_000){started.await()}
        repeat(20){vm.loadDisplay(old)}
        assertEquals(1,calls.get())
        assertEquals(HistoryLoadStatus.LOADING,vm.uiState.value.historyLoads[old])
        gate.complete(Unit)
        withTimeout(4_000){vm.uiState.first{it.historyLoads[old]==HistoryLoadStatus.FAILED}}
        repeat(10){vm.loadDisplay(old)}
        assertEquals(1,calls.get())
        vm.retryDisplay(old)
        vm.loadDisplay(empty)
        withTimeout(4_000){vm.uiState.first{old in it.displays && empty in it.displays && it.historyLoads.isEmpty()}}
        assertEquals(2,calls.get())
        assertTrue(vm.uiState.value.displays.getValue(empty).groups.isEmpty())
        vm.evictWindow(emptySet())
        assertTrue(old in vm.uiState.value.displays && empty in vm.uiState.value.displays)
    }

    @Test
    fun refreshCancelsOldDateReadAndClearsItsStatus() = runBlocking {
        val today=LocalDate.now();val history=today.minusDays(8)
        val started=CompletableDeferred<Unit>();val canceled=CompletableDeferred<Unit>()
        val attempt=AtomicInteger()
        val vm=createViewModel(object:HomeRepository {
            override suspend fun saveRecord(content:String)=Unit
            override suspend fun getContentDates()=listOf(today,history)
            override suspend fun getDailyDisplay(date:LocalDate):DailyDisplay {
                if(date==history && attempt.incrementAndGet()==1){
                    started.complete(Unit)
                    try { delay(60_000) } finally { canceled.complete(Unit) }
                }
                return DailyDisplay(date,emptyList())
            }
        })
        vm.refreshDailyReport()
        withTimeout(4_000){vm.uiState.first{today in it.displays && !it.historyRefreshing}}
        vm.loadDisplay(history)
        withTimeout(4_000){started.await()}
        vm.refreshDailyReport()
        withTimeout(4_000){canceled.await();vm.uiState.first{!it.historyRefreshing&&it.historyLoads.isEmpty()}}
        assertFalse(history in vm.uiState.value.displays)
        vm.loadDisplay(history)
        withTimeout(4_000){vm.uiState.first{history in it.displays && it.historyLoads.isEmpty()}}
        assertEquals(2,attempt.get())
    }

    @Test
    fun slowLocalReadTimesOutAndDoesNotAutoRetry() = runBlocking {
        val today=LocalDate.now();val history=today.minusDays(2)
        val calls=AtomicInteger()
        val vm=createViewModel(object:HomeRepository {
            override suspend fun saveRecord(content:String)=Unit
            override suspend fun getContentDates()=listOf(today,history)
            override suspend fun getDailyDisplay(date:LocalDate):DailyDisplay {
                if(date==history && calls.incrementAndGet()==1) delay(HomeViewModel.HISTORY_TIMEOUT_MS*3)
                return DailyDisplay(date,emptyList())
            }
        })
        vm.refreshDailyReport()
        withTimeout(4_000){vm.uiState.first{today in it.displays&&!it.historyRefreshing}}
        vm.loadDisplay(history)
        withTimeout(HomeViewModel.HISTORY_TIMEOUT_MS+5_000){vm.uiState.first{it.historyLoads[history]==HistoryLoadStatus.FAILED}}
        vm.loadDisplay(history);assertEquals(1,calls.get())
        vm.retryDisplay(history)
        withTimeout(4_000){vm.uiState.first{history in it.displays&&it.historyLoads.isEmpty()}}
        assertEquals(2,calls.get())
    }
    @Test
    fun compactVisibleHistoryLoadsBeyondTwoAndFailedDateCanBeRetried() {
        val today=LocalDate.now()
        val dates=(0..8).map{today.minusDays(it.toLong())}
        val victim=dates[1]
        val retries=AtomicInteger()
        val vm=createViewModel(object:HomeRepository {
            override suspend fun saveRecord(content:String)=Unit
            override suspend fun getContentDates()=dates
            override suspend fun getDailyDisplay(date:LocalDate):DailyDisplay {
                if(date==victim && retries.incrementAndGet()==1) throw IllegalStateException("fixture")
                return DailyDisplay(date,emptyList())
            }
        })
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val root="themes/builtin-v1"
        val home=StrictJson.parse(context.assets.open("$root/home.json").bufferedReader().use{it.readText()}).asJsonObject
        val resolved=DtcgResolver().resolve(context.assets.open("$root/global.json").bufferedReader().use{it.readText()},false)
        val visual=requireNotNull(HomeVisualStyle.parse(home,false,resolvedHomeStyle(resolved).bindings(),null))
        reportCompose.setContent{
            MaterialTheme(colorScheme=resolved.colors,typography=resolved.typography,shapes=resolved.shapes){
                HomeScreen(rememberNavController(),vm,collapseTimeHeaders=true,visualStyle=visual,renderer={scope->
                    Column{
                        scope.registry.render(HomeSlot.TOPBAR)
                        scope.registry.render(HomeSlot.FEED,Modifier.weight(1f))
                        scope.registry.render(HomeSlot.COMPOSER)
                    }
                })
            }
        }
        reportCompose.waitUntil(10_000){
            vm.uiState.value.displays.keys.count{it!=today}>=3 &&
                vm.uiState.value.historyLoads[victim]==HistoryLoadStatus.FAILED
        }
        assertEquals(1,retries.get())
        reportCompose.onNodeWithTag("history-retry-$victim").assertIsDisplayed().assertHasClickAction().performClick()
        reportCompose.waitUntil(10_000){victim in vm.uiState.value.displays && victim !in vm.uiState.value.historyLoads}
        reportCompose.onNodeWithTag("history-empty-$victim").assertIsDisplayed()
        assertEquals(2,retries.get())
        assertEquals(today,vm.uiState.value.anchorDate)
    }
    @Test
    fun userDateJumpSurvivesConcurrentRefreshInvalidatingItsSharedRead()=runBlocking{
        val today=LocalDate.now()
        val target=today.minusDays(38)
        val entered=CompletableDeferred<Unit>()
        val canceled=CompletableDeferred<Unit>()
        val reads=AtomicInteger()
        val vm=createViewModel(object:HomeRepository{
            override suspend fun saveRecord(content:String)=Unit
            override suspend fun getContentDates()=listOf(today,target)
            override suspend fun getDailyDisplay(date:LocalDate):DailyDisplay{
                if(date==target&&reads.incrementAndGet()==1){
                    entered.complete(Unit)
                    try{delay(60_000)}finally{canceled.complete(Unit)}
                }
                return DailyDisplay(date,if(date==target)listOf(RecordGroup("08:30",listOf("Refresh-safe target"),RecordSource.REPORT))else emptyList())
            }
        })
        vm.refreshDailyReport()
        withTimeout(4_000){vm.uiState.first{today in it.displays&&!it.historyRefreshing}}
        vm.jumpToReport(target)
        withTimeout(4_000){entered.await()}
        val token=vm.uiState.value.pendingReportJump!!.token
        vm.refreshDailyReport()
        withTimeout(5_000){canceled.await();vm.uiState.first{it.pendingReportJump?.let{jump->jump.token==token&&jump.ready}==true}}
        assertEquals(target,vm.uiState.value.anchorDate)
        assertTrue(vm.uiState.value.displays.getValue(target).groups.isNotEmpty())
        assertTrue(reads.get()>=2)
        vm.finishReportJump(token)
        assertNull(vm.uiState.value.pendingReportJump)
    }
    @Test
    fun unrelatedDateLoadReusesUnchangedRowsAndEvictionReleasesDayCache()=runBlocking{
        val today=LocalDate.now()
        val dates=(0..12).map{today.minusDays(it*8L)}
        val vm=createViewModel(object:HomeRepository{
            override suspend fun saveRecord(content:String)=Unit
            override suspend fun getContentDates()=dates
            override suspend fun getDailyDisplay(date:LocalDate)=DailyDisplay(date,
                listOf(RecordGroup("09:00",listOf("fixture "+date),RecordSource.REPORT)))
        })
        vm.refreshDailyReport()
        withTimeout(4_000){vm.uiState.first{today in it.displays&&!it.historyRefreshing}}
        val rows=vm.uiState.value.cachedDayRows.getValue(today).second
        val far=dates.last()
        vm.loadDisplay(far)
        withTimeout(4_000){vm.uiState.first{far in it.displays&&it.historyLoads.isEmpty()}}
        assertTrue(rows===vm.uiState.value.cachedDayRows.getValue(today).second)
        assertTrue(vm.uiState.value.displayRows.any{it===rows.first()})
        vm.evictWindow(emptySet())
        assertFalse(far in vm.uiState.value.displays)
        assertFalse(far in vm.uiState.value.cachedDayRows)
        assertTrue(rows===vm.uiState.value.cachedDayRows.getValue(today).second)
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

    @Test
    fun collapsedLargeDayFeedShowsFirstContentWithoutManualSwipe() {
        val today = LocalDate.now()
        val target = today.minusDays(14)
        val vm = createViewModel(object : HomeRepository {
            override suspend fun saveRecord(content: String) = Unit
            override suspend fun getContentDates() = listOf(target.minusDays(1), target, today)
            override suspend fun getDailyDisplay(date: LocalDate): DailyDisplay {
                val groups = if(date == target) List(800) { group ->
                    RecordGroup("09:00", List(4) { line ->
                        "Alignment fixture ${group * 4 + line + 1} " + "Long diary body ".repeat(12)
                    }, RecordSource.REPORT)
                } else emptyList()
                return DailyDisplay(date, groups)
            }
        })
        reportCompose.setContent {
            MaterialTheme {
                HomeScreen(rememberNavController(),vm,collapseTimeHeaders=true,renderer={ scope ->
                    Column {
                        scope.registry.render(HomeSlot.TOPBAR)
                        scope.registry.render(HomeSlot.FEED,Modifier.weight(1f),rowRenderer={ row, openDay ->
                            RenderNativeProjectedRow(row,openDay)
                        })
                        scope.registry.render(HomeSlot.COMPOSER)
                    }
                })
            }
        }
        reportCompose.waitUntil(timeoutMillis=10_000) {
            reportCompose.onAllNodesWithTag("home-action-calendar").fetchSemanticsNodes().isNotEmpty()
        }
        reportCompose.onNodeWithTag("home-action-calendar").performClick()
        if(today.monthValue != target.monthValue) {
            reportCompose.onNodeWithContentDescription("上个月").performClick()
        }
        reportCompose.onNodeWithTag("report-date-$target").performClick()
        val first = "Alignment fixture 1 " + "Long diary body ".repeat(12)
        reportCompose.waitUntil(timeoutMillis=15_000) {
            runCatching { reportCompose.onNodeWithText(first).isDisplayed() }.getOrDefault(false)
        }
        reportCompose.onNodeWithText(first).assertIsDisplayed()
    }

    @Test
    fun crossMonthCalendarKeepsShortTargetBeyondLargeNeighbourAfterIdle() {
        val today=LocalDate.now()
        val large=today.minusDays(1)
        val old=today.withDayOfMonth(1).minusDays(3)
        val older=today.withDayOfMonth(1).minusMonths(1).minusDays(7)
        val marker="Cross-month first short diary"
        val olderMarker="Second cross-month short diary"
        val entered=CompletableDeferred<Unit>()
        val released=CompletableDeferred<Unit>()
        val reads=AtomicInteger()
        val vm=createViewModel(object:HomeRepository {
            override suspend fun saveRecord(content:String)=Unit
            override suspend fun getContentDates()=listOf(today,large,old,older).distinct()
            override suspend fun getDailyDisplay(date:LocalDate):DailyDisplay {
                val groups=when(date){
                    large->{
                        if(reads.incrementAndGet()==1){entered.complete(Unit);released.await()}
                        List(800){group->RecordGroup("09:00",List(4){line->
                            "Neighbour diary ${group*4+line+1} "+"Long actual test row ".repeat(12)
                        },RecordSource.REPORT)}
                    }
                    old->listOf(RecordGroup("08:30",listOf(marker),RecordSource.REPORT))
                    older->listOf(RecordGroup("08:30",listOf(olderMarker),RecordSource.REPORT))
                    else->emptyList()
                }
                return DailyDisplay(date,groups)
            }
        })
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val root="themes/builtin-v1"
        val home=StrictJson.parse(context.assets.open("$root/home.json").bufferedReader().use{it.readText()}).asJsonObject
        val resolved=DtcgResolver().resolve(context.assets.open("$root/global.json").bufferedReader().use{it.readText()},false)
        val visual=requireNotNull(HomeVisualStyle.parse(home,false,resolvedHomeStyle(resolved).bindings(),null))
        reportCompose.setContent{
            MaterialTheme(colorScheme=resolved.colors,typography=resolved.typography,shapes=resolved.shapes){
                HomeScreen(rememberNavController(),vm,collapseTimeHeaders=true,visualStyle=visual,renderer={scope->
                    Column{
                        scope.registry.render(HomeSlot.TOPBAR)
                        scope.registry.render(HomeSlot.FEED,Modifier.weight(1f),rowRenderer={row,openDay->RenderNativeProjectedRow(row,openDay)})
                        scope.registry.render(HomeSlot.COMPOSER)
                    }
                })
            }
        }
        reportCompose.waitUntil(10_000){today in vm.uiState.value.displays}
        vm.loadDisplay(large)
        reportCompose.waitUntil(5_000){entered.isCompleted}
        fun select(from:LocalDate,to:LocalDate){
            reportCompose.onNodeWithTag("home-action-calendar").performClick()
            var current=java.time.YearMonth.from(from)
            val wanted=java.time.YearMonth.from(to)
            while(current>wanted){reportCompose.onNodeWithContentDescription("上个月").performClick();current=current.minusMonths(1)}
            while(current<wanted){reportCompose.onNodeWithContentDescription("下个月").performClick();current=current.plusMonths(1)}
            reportCompose.onNodeWithTag("report-date-$to").assertIsEnabled().performClick()
        }
        fun visible(text:String,date:LocalDate){
            reportCompose.waitUntil(15_000){
                vm.uiState.value.pendingReportJump==null && vm.uiState.value.anchorDate==date &&
                    runCatching{reportCompose.onNodeWithText(text).isDisplayed()}.getOrDefault(false)
            }
            reportCompose.onNodeWithText(text).assertIsDisplayed()
        }
        try{
            select(today,old);visible(marker,old)
            released.complete(Unit)
            reportCompose.waitForIdle()
            reportCompose.onNodeWithText(marker).assertIsDisplayed()
            // Load the actual 3,200 lines, then navigate to an older month across them.
            select(old,large)
            reportCompose.waitUntil(15_000){vm.uiState.value.pendingReportJump==null&&vm.uiState.value.anchorDate==large&&
                vm.uiState.value.displays[large]?.groups?.size==800}
            select(large,older);visible(olderMarker,older)
            reportCompose.waitForIdle()
            reportCompose.onNodeWithText(olderMarker).assertIsDisplayed()
        }finally{released.complete(Unit)}
    }
    @Test
    fun remountedThemeHomeKeepsHistoricalDateAndDraftAfterConsumedTodayTick() {
        val today = LocalDate.now()
        val history = today.minusDays(1)
        val marker = "Remount retained historical diary"
        val draft = "Retained unsaved draft"
        val vm = createViewModel(object : HomeRepository {
            override suspend fun saveRecord(content: String) = Unit
            override suspend fun getContentDates() = listOf(history,today)
            override suspend fun getDailyDisplay(date: LocalDate) =
                DailyDisplay(date, listOf(RecordGroup("09:00",
                    listOf(if(date == history) marker else "Current day record"),RecordSource.REPORT)))
        })
        val mounted = mutableStateOf(true)
        reportCompose.setContent {
            MaterialTheme {
                if(mounted.value) {
                    HomeScreen(rememberNavController(),vm,collapseTimeHeaders=true,renderer={ scope ->
                        Column {
                            scope.registry.render(HomeSlot.TOPBAR)
                            scope.registry.render(HomeSlot.FEED,Modifier.weight(1f),rowRenderer={ row, openDay ->
                                RenderNativeProjectedRow(row,openDay)
                            })
                            scope.registry.render(HomeSlot.COMPOSER)
                        }
                    })
                } else Text("Away from home")
            }
        }
        reportCompose.waitUntil(timeoutMillis=10_000) {
            runCatching { reportCompose.onNodeWithTag("home-action-calendar").isDisplayed() }.getOrDefault(false)
        }
        reportCompose.runOnIdle { vm.returnToToday() }
        reportCompose.waitUntil(timeoutMillis=5_000) { vm.uiState.value.scrollToTodayTick > 0 }
        reportCompose.onNodeWithTag("home-action-calendar").performClick()
        if(today.monthValue != history.monthValue) {
            reportCompose.onNodeWithContentDescription("上个月").performClick()
        }
        reportCompose.onNodeWithTag("report-date-$history").performClick()
        reportCompose.waitUntil(timeoutMillis=15_000) {
            runCatching { reportCompose.onNodeWithText(marker).isDisplayed() }.getOrDefault(false) &&
                vm.uiState.value.pendingReportJump == null
        }
        reportCompose.onNodeWithTag("home-compose-input").performTextInput(draft)
        val tick = vm.uiState.value.scrollToTodayTick
        reportCompose.runOnIdle { mounted.value=false }
        reportCompose.onNodeWithText("Away from home").assertIsDisplayed()
        reportCompose.runOnIdle { mounted.value=true }
        reportCompose.waitUntil(timeoutMillis=15_000) {
            runCatching { reportCompose.onNodeWithText(marker).isDisplayed() }.getOrDefault(false)
        }
        reportCompose.onNodeWithText(marker).assertIsDisplayed()
        assertEquals(history,vm.uiState.value.anchorDate)
        assertEquals(draft,vm.uiState.value.inputText)
        assertEquals(tick,vm.uiState.value.scrollToTodayTick)
        // An actual new Today action still changes the anchor and renders today.
        reportCompose.runOnIdle { vm.returnToToday() }
        reportCompose.waitUntil(timeoutMillis=10_000) {
            runCatching { reportCompose.onNodeWithText("Current day record").isDisplayed() }.getOrDefault(false)
        }
        assertEquals(today,vm.uiState.value.anchorDate)
    }

    @Test
    fun recordsMultilingualContentThroughRegisteredNativeComposer() {
        val today = LocalDate.now()
        val saved = AtomicReference<String?>(null)
        val recordVm = createViewModel(object : HomeRepository {
            override suspend fun saveRecord(content: String) { saved.set(content) }
            override suspend fun getContentDates(): List<LocalDate> = listOf(today)
            override suspend fun getDailyDisplay(date: LocalDate): DailyDisplay {
                val content = saved.get()
                return DailyDisplay(date, if(content == null) emptyList() else
                    listOf(RecordGroup("09:15",listOf(content),RecordSource.STAGING)))
            }
        })
        reportCompose.setContent {
            MaterialTheme {
                HomeScreen(rememberNavController(),recordVm,renderer = { scope ->
                    Column {
                        scope.registry.render(HomeSlot.TOPBAR)
                        scope.registry.render(HomeSlot.FEED,Modifier.weight(1f))
                        scope.registry.render(HomeSlot.COMPOSER)
                    }
                })
            }
        }
        reportCompose.waitUntil(timeoutMillis=5_000) {
            reportCompose.onAllNodesWithTag("report-header-$today").fetchSemanticsNodes().isNotEmpty()
        }
        val text = "JustDid contract test 中文合成记录 literal @{date}"
        reportCompose.onNodeWithTag("home-compose-input").performTextInput(text)
        reportCompose.onNodeWithTag("home-record").performClick()
        reportCompose.waitUntil(timeoutMillis=5_000) { saved.get() == text }
        reportCompose.waitUntil(timeoutMillis=5_000) {
            reportCompose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
        }
        reportCompose.onNodeWithText(text).assertIsDisplayed()
        assertEquals("",recordVm.uiState.value.inputText)
        reportCompose.onNodeWithTag("home-action-calendar").performClick()
        reportCompose.onNodeWithTag("report-date-picker").assertIsDisplayed()
    }

    /** Real styled native slots and dispatcher, with a test-only connection
     * StateFlow/repositories. This does not establish or claim a LAN connection. */
    @Test
    fun styledHomeConnectionAreaRetainsAnchorsAtNormalAnd320Dp() {
        val assets=InstrumentationRegistry.getInstrumentation().targetContext.assets
        val root="themes/builtin-v1"
        val raw=assets.open("$root/home.json").bufferedReader().use{it.readText()}
        val global=assets.open("$root/global.json").bufferedReader().use{it.readText()}
        val resolved=DtcgResolver().resolve(global,false)
        val visual=requireNotNull(HomeVisualStyle.parse(StrictJson.parse(raw).asJsonObject,false,
            resolvedHomeStyle(resolved).bindings(),null))
        val today=LocalDate.now()
        val saved=AtomicReference<String?>(null)
        val connection=FakeConnectionRepository()
        val push=FakePushRepository()
        val vm=HomeViewModel(object:HomeRepository {
            override suspend fun saveRecord(content:String){saved.set(content)}
            override suspend fun getContentDates()=listOf(today)
            override suspend fun getDailyDisplay(date:LocalDate)=DailyDisplay(date,
                if(date==today)saved.get()?.let{listOf(RecordGroup("09:15",listOf(it),RecordSource.STAGING))}?:emptyList()
                else emptyList())
        },connection,push,FakeDailyReportRepository())
        val narrow=mutableStateOf(false)
        reportCompose.setContent {
            MaterialTheme(colorScheme=resolved.colors,typography=resolved.typography,shapes=resolved.shapes) {
                Box(Modifier.width(if(narrow.value)320.dp else 390.dp).fillMaxHeight()) {
                    HomeScreen(rememberNavController(),vm,collapseTimeHeaders=true,visualStyle=visual,renderer={scope->
                        Column {
                            scope.registry.render(HomeSlot.TOPBAR)
                            scope.registry.render(HomeSlot.FEED,Modifier.weight(1f))
                            scope.registry.render(HomeSlot.COMPOSER)
                        }
                    })
                }
            }
        }
        fun bounds(tag:String):Rect = reportCompose.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot
        fun title():Rect = reportCompose.onNodeWithText("刚刚做了什么").fetchSemanticsNode().boundsInRoot
        fun stable(a:Rect,b:Rect) {
            assertTrue("Expected fixed action/title position: $a -> $b",
                kotlin.math.abs(a.left-b.left)<=1f&&kotlin.math.abs(a.top-b.top)<=1f)
        }
        fun spaced(left:Rect,right:Rect) {
            assertTrue("Overlapping actions: $left vs $right",
                left.width>0f&&right.width>0f&&left.right<=right.left+1f)
        }
        fun checkWidth() {
            reportCompose.runOnIdle {connection.isConnected.value=false}
            reportCompose.waitUntil(timeoutMillis=10_000) {
                !vm.uiState.value.isConnected &&
                    reportCompose.onAllNodesWithTag("home-action-push").fetchSemanticsNodes().isEmpty()
            }
            reportCompose.onNodeWithTag("home-action-scan").assertIsDisplayed().assertIsEnabled().assertHasClickAction()
                .assertContentDescriptionEquals("扫码连接")
            reportCompose.onNodeWithTag("home-action-calendar").assertIsDisplayed().assertIsEnabled().assertHasClickAction()
            reportCompose.onNodeWithTag("home-action-manage").assertIsDisplayed().assertIsEnabled().assertHasClickAction()
            val oldTitle=title();val oldScan=bounds("home-action-scan")
            val oldCalendar=bounds("home-action-calendar");val oldManage=bounds("home-action-manage")
            spaced(oldTitle,oldScan);spaced(oldScan,oldCalendar);spaced(oldCalendar,oldManage)
            reportCompose.runOnIdle {connection.isConnected.value=true}
            reportCompose.waitUntil(timeoutMillis=10_000) {
                vm.uiState.value.isConnected&&runCatching {
                    reportCompose.onNodeWithTag("home-action-push").isDisplayed()
                }.getOrDefault(false)
            }
            reportCompose.onNodeWithTag("home-action-scan").assertIsDisplayed().assertIsEnabled().assertHasClickAction()
                .assertContentDescriptionEquals("重新扫码")
            reportCompose.onNodeWithTag("home-action-push").assertIsDisplayed().assertIsEnabled().assertHasClickAction()
            stable(oldTitle,title());stable(oldCalendar,bounds("home-action-calendar"));stable(oldManage,bounds("home-action-manage"))
            val scan=bounds("home-action-scan");val pushBounds=bounds("home-action-push")
            spaced(title(),scan);spaced(scan,pushBounds);spaced(pushBounds,bounds("home-action-calendar"))
            val oldCalls=push.calls.get()
            reportCompose.onNodeWithTag("home-action-push").performClick()
            reportCompose.waitUntil(timeoutMillis=10_000) {push.calls.get()==oldCalls+1&&!vm.uiState.value.isPushing}
        }
        checkWidth()
        reportCompose.runOnIdle {narrow.value=true}
        checkWidth()
        val text="Styled host 中文 draft literal @{date}"
        reportCompose.onNodeWithTag("home-compose-input").performTextInput(text)
        assertEquals(text,vm.uiState.value.inputText)
        reportCompose.onNodeWithTag("home-record").assertIsEnabled().performClick()
        reportCompose.waitUntil(timeoutMillis=10_000) {
            val state=vm.uiState.value
            saved.get()==text&&state.inputText.isEmpty()&&state.anchorDate==today&&
                state.displays[today]?.groups?.any{it.contents.contains(text)}==true&&
                state.displayRows.any{it is com.zhouyp.justdid.domain.model.DisplayRow.ContentLine&&it.date==today&&it.text==text}
        }
        // Inspect the real on-screen receipt, not only the fake storage result.
        // Close the software keyboard as a normal user can after recording;
        // a narrow test Activity can otherwise consume the whole feed viewport.
        // No scroll, date jump, repository reset or synthetic UI injection.
        val matches=reportCompose.onAllNodesWithText(text,useUnmergedTree=true)
        fun displayedIndex():Int? {
            val count=matches.fetchSemanticsNodes().size
            return (0 until count).firstOrNull{runCatching{matches[it].isDisplayed()}.getOrDefault(false)}
        }
        reportCompose.waitForIdle()
        val before=displayedIndex()
        Log.i("StyledHomeReceipt","Saved staging row verified; physically displayed before IME close=${before!=null}; matches=${matches.fetchSemanticsNodes().size}")
        if(before==null)Espresso.closeSoftKeyboard()
        reportCompose.waitUntil(timeoutMillis=10_000){displayedIndex()!=null}
        matches[requireNotNull(displayedIndex())].assertIsDisplayed()
        assertEquals(today,vm.uiState.value.anchorDate)
    }

    @Test
    fun styledTitleFitsActualTextWithLeadingAndEndDecorationAt320And390() {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val root="themes/builtin-v1"
        val home=StrictJson.parse(context.assets.open("$root/home.json").bufferedReader().use{it.readText()}).asJsonObject
        val global=context.assets.open("$root/global.json").bufferedReader().use{it.readText()}
        val resolved=DtcgResolver().resolve(global,false)
        val dir=Files.createTempDirectory(context.cacheDir.toPath(),"jd-test-title-").toFile()
        val icon=File(dir,"decoration.png")
        try {
            val bitmap=Bitmap.createBitmap(24,24,Bitmap.Config.ARGB_8888)
            try {
                bitmap.eraseColor(android.graphics.Color.RED)
                icon.outputStream().use{assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG,100,it))}
            } finally {bitmap.recycle()}
            val top=home.getAsJsonObject("jd_style").getAsJsonObject("topbar")
            top.addProperty("leading_asset",icon.name);top.addProperty("leading_size",44)
            top.addProperty("title_end_asset",icon.name);top.addProperty("title_end_size",30)
            top.addProperty("title_size",22);top.addProperty("padding_horizontal",19)
            val visual=requireNotNull(HomeVisualStyle.parse(home,false,resolvedHomeStyle(resolved).bindings(),dir))
            val narrow=mutableStateOf(false)
            val connection=FakeConnectionRepository()
            val vm=HomeViewModel(FakeHomeRepository(),connection,FakePushRepository(),FakeDailyReportRepository())
            reportCompose.setContent {
                MaterialTheme(colorScheme=resolved.colors,typography=resolved.typography,shapes=resolved.shapes) {
                    Box(Modifier.width(if(narrow.value)320.dp else 390.dp).fillMaxHeight()) {
                        HomeScreen(rememberNavController(),vm,collapseTimeHeaders=true,visualStyle=visual,renderer={scope->
                            Column {
                                scope.registry.render(HomeSlot.TOPBAR)
                                scope.registry.render(HomeSlot.FEED,Modifier.weight(1f))
                                scope.registry.render(HomeSlot.COMPOSER)
                            }
                        })
                    }
                }
            }
            for(w in listOf(false,true)) {
                reportCompose.runOnIdle{narrow.value=w}
                for(online in listOf(false,true)) {
                    reportCompose.runOnIdle{connection.isConnected.value=online}
                    reportCompose.waitUntil(timeoutMillis=10_000){vm.uiState.value.isConnected==online}
                    val title=reportCompose.onNodeWithText("刚刚做了什么")
                    title.assertIsDisplayed()
                    title.performSemanticsAction(SemanticsActions.GetTextLayoutResult){get->
                        val layouts=mutableListOf<TextLayoutResult>()
                        assertTrue(get(layouts))
                        val measured=layouts.first()
                        assertFalse("Title must render without clipping: narrow=$w online=$online " +
                            "fontScale=${context.resources.configuration.fontScale} font=${measured.layoutInput.style.fontSize} " +
                            "constraints=${measured.layoutInput.constraints} size=${measured.size} lines=${measured.lineCount} " +
                            "widthOverflow=${measured.didOverflowWidth} heightOverflow=${measured.didOverflowHeight}",measured.hasVisualOverflow)
                        if(context.resources.configuration.fontScale<=1.3f)assertEquals(1,measured.lineCount)
                    }
                    val titleBounds=title.fetchSemanticsNode().boundsInRoot
                    val scan=reportCompose.onNodeWithTag("home-action-scan").fetchSemanticsNode().boundsInRoot
                    assertTrue("Title and real scan target overlap",titleBounds.right<=scan.left+1f)
                }
            }
        } finally {
            // Only the test-created PNG and its own empty cache directory.
            icon.delete();dir.delete()
        }
    }

    /** Exercises the actual HomeScreen week/feed slots and its real date dispatcher with in-memory reports. */
    @Test
    fun weekSwipeMovesFromEmptyTodayToReportAndKeepsLongReportScrollLocal() {
        val today = LocalDate.now()
        val short = today.minusDays(1)
        val long = today.minusDays(3)
        val assets=InstrumentationRegistry.getInstrumentation().targetContext.assets
        val root="themes/builtin-v1"
        val resolved=DtcgResolver().resolve(assets.open("$root/global.json").bufferedReader().use{it.readText()},false)
        val raw=StrictJson.parse(assets.open("$root/home.json").bufferedReader().use{it.readText()}).asJsonObject
        raw.getAsJsonObject("jd_style").add("week",com.google.gson.JsonObject().apply{
            addProperty("show_swipe_hint",true)
        })
        val visual=requireNotNull(HomeVisualStyle.parse(raw,false,resolvedHomeStyle(resolved).bindings(),null))
        val vm=createViewModel(object: HomeRepository {
            override suspend fun saveRecord(content:String)=Unit
            override suspend fun getContentDates()=listOf(today,short,long)
            override suspend fun getDailyDisplay(date:LocalDate)=DailyDisplay(date,when(date){
                short->listOf(RecordGroup("09:00",listOf("Week short fixture"),RecordSource.REPORT))
                long->List(80){i->RecordGroup("09:"+((i%60).toString().padStart(2,'0')),
                    listOf("Week long fixture "+(i+1)+" "+ "Long body ".repeat(4)),RecordSource.REPORT)}
                else->emptyList()
            })
        })
        reportCompose.setContent {
            MaterialTheme(colorScheme=resolved.colors,typography=resolved.typography,shapes=resolved.shapes) {
                HomeScreen(rememberNavController(),vm,singleDateMode=true,collapseTimeHeaders=true,
                    visualStyle=visual,renderer={scope->
                        Column {
                            scope.registry.render(HomeSlot.TOPBAR)
                            scope.registry.render(HomeSlot.WEEK)
                            scope.registry.render(HomeSlot.FEED,Modifier.weight(1f),singleDate=true)
                            scope.registry.render(HomeSlot.COMPOSER)
                        }
                    })
            }
        }
        reportCompose.waitUntil(timeoutMillis=10_000) {
            !vm.uiState.value.historyRefreshing && today in vm.uiState.value.displays &&
                vm.uiState.value.contentDates.contains(short)
        }
        fun gesture(tag:String,up:Boolean,fraction:Float){
            reportCompose.onNodeWithTag(tag).performTouchInput {
                val d=height*fraction
                swipe(Offset(center.x,center.y+if(up)d/2 else -d/2),
                    Offset(center.x,center.y+if(up)-d/2 else d/2),durationMillis=700)
            }
        }
        fun settled(date:LocalDate){
            reportCompose.waitUntil(timeoutMillis=15_000){
                vm.uiState.value.anchorDate==date && vm.uiState.value.pendingReportJump==null
            }
        }
        // Header no longer selects another date by a vertical drag.
        gesture("week-date-bar",true,.75f)
        reportCompose.waitForIdle()
        assertEquals(today,vm.uiState.value.anchorDate)

        gesture("week-report-feed",false,.45f)
        settled(short)
        reportCompose.onNodeWithText("Week short fixture").assertIsDisplayed()

        gesture("week-report-feed",false,.45f)
        settled(long)
        val header=reportCompose.onNodeWithTag("report-header-$long").fetchSemanticsNode().boundsInRoot
        val feed=reportCompose.onNodeWithTag("week-report-feed").fetchSemanticsNode().boundsInRoot
        assertTrue("A new long report must open at its visual top: $header in $feed",
            header.top>=feed.top-2f && header.top-feed.top<feed.height*.2f)
        gesture("week-report-feed",true,.30f)
        reportCompose.waitForIdle()
        assertEquals(long,vm.uiState.value.anchorDate)
        assertNull(vm.uiState.value.pendingReportJump)

        // Calendar day taps still select the genuine date independently.
        reportCompose.onNodeWithContentDescription(short.toString()).performClick()
        settled(short)
        gesture("week-report-feed",true,.45f)
        reportCompose.waitForIdle()
        // Today has no report and is intentionally not a swipe target.
        assertEquals(short,vm.uiState.value.anchorDate)
        assertNull(vm.uiState.value.pendingReportJump)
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
        val calls=AtomicInteger(0)
        override suspend fun push(): PushResult {calls.incrementAndGet();return PushResult.NoData}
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
