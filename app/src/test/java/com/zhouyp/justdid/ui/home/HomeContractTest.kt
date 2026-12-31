package com.zhouyp.justdid.ui.home

import com.zhouyp.justdid.domain.model.DisplayRow
import com.zhouyp.justdid.domain.model.DailyDisplay
import com.zhouyp.justdid.domain.model.RecordSource
import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class HomeContractTest {
    private val today = LocalDate.of(2026,12,28)
    private val earlier = today.minusDays(1)

    @Test fun projectionUsesLiteralContentAndIsolatedBindings() {
        val rows = mutableListOf<DisplayRow>(
            DisplayRow.ContentLine(earlier,0,"literal @{secret} <html>\n中文",RecordSource.STAGING),
            DisplayRow.TimeHeader(earlier,1,"09:00",RecordSource.STAGING),
            DisplayRow.DayHeader(earlier)
        )
        val dates = mutableListOf(earlier)
        val state = HomeUiState(inputText="private draft", contentDates=dates,displayRows=rows,anchorDate=earlier)
        val shown = HomeContractAdapter.project(state,today)
        rows.clear()
        dates.clear()
        assertEquals(3,shown.rows.size)
        assertEquals(earlier,shown.dates.single())
        assertFalse(shown.bindings().values.contains("private draft"))
        assertEquals(true,shown.bindings()["jd_can_record"])
        val entry = shown.rows.first()
        assertEquals("literal @{secret} <html>\n中文",entry.bindings()["jd_entry_text"])
        assertEquals("09:00",entry.bindings()["jd_entry_time"])
        assertEquals("未同步",entry.bindings()["jd_entry_status"])
        assertFalse(entry.bindings().containsKey("jd_day_date"))
        assertEquals(earlier.toString(),shown.rows.last().bindings()["jd_day_date"])
        assertFalse(shown.rows.last().bindings().containsKey("jd_entry_text"))
    }

    @Test fun entryTimeAndStatusOnlyOnFirstVisualChunk() {
        val rows = listOf(
            DisplayRow.ContentLine(earlier,0,"continued",RecordSource.STAGING),
            DisplayRow.ContentLine(earlier,1,"first",RecordSource.STAGING),
            DisplayRow.TimeHeader(earlier,2,"09:00",RecordSource.STAGING),
            DisplayRow.DayHeader(earlier)
        )
        val shown = HomeContractAdapter.project(HomeUiState(displayRows=rows),today)
        assertTrue(shown.rows[0].continuation)
        assertEquals("",shown.rows[0].time)
        assertEquals("",shown.rows[0].status)
        assertEquals("STAGING",shown.rows[0].source)
        assertFalse(shown.rows[1].continuation)
        assertEquals("09:00",shown.rows[1].time)
        assertEquals("未同步",shown.rows[1].status)
        assertTrue(shown.rows[2].hasFollowingContent)
    }

    @Test fun collapsedFeedKeepsRealContentKeysAndStandaloneTimeHeaders() {
        val rows = listOf(
            DisplayRow.ContentLine(today,0,"today",RecordSource.STAGING),
            DisplayRow.TimeHeader(today,1,"10:00",RecordSource.STAGING),
            DisplayRow.DayHeader(today),
            DisplayRow.ContentLine(earlier,0,"continued",RecordSource.REPORT),
            DisplayRow.ContentLine(earlier,1,"first",RecordSource.REPORT),
            DisplayRow.TimeHeader(earlier,2,"09:00",RecordSource.REPORT),
            DisplayRow.TimeHeader(earlier,3,"08:00",RecordSource.REPORT),
            DisplayRow.DayHeader(earlier)
        )
        assertSame(rows, HomeContractAdapter.visibleRows(rows,null,false))
        val collapsed = HomeContractAdapter.visibleRows(rows,null,true)
        assertEquals(listOf(rows[0],rows[2],rows[3],rows[4],rows[6],rows[7]),collapsed)
        assertEquals(listOf(rows[3],rows[4],rows[6],rows[7]),
            HomeContractAdapter.visibleRows(rows,earlier,true))
        val state = HomeUiState(displayRows=rows)
        val projected = HomeContractAdapter.projectRows(state,today)
        val changedDraft = HomeContractAdapter.project(state.copy(inputText="draft"),today,projectedRows=projected)
        assertSame(projected,changedDraft.rows)
        assertEquals("09:00",projected.first { it.key == rows[4].key }.time)
    }

    @Test fun smallMinuteGroupPreservesFirstStableKeyAndSeparatesLargeChunks() {
        val rows = listOf(
            DisplayRow.ContentLine(earlier,0,"second",RecordSource.REPORT),
            DisplayRow.ContentLine(earlier,1,"first",RecordSource.REPORT),
            DisplayRow.TimeHeader(earlier,2,"09:00",RecordSource.REPORT),
            DisplayRow.ContentLine(earlier,3,"tail",RecordSource.REPORT),
            DisplayRow.ContentLine(earlier,4,"x".repeat(500),RecordSource.REPORT),
            DisplayRow.TimeHeader(earlier,5,"08:00",RecordSource.REPORT),
            DisplayRow.DayHeader(earlier)
        )
        val groups=HomeContractAdapter.smallGroups(rows)
        assertEquals(setOf(rows[1].key),groups.keys)
        val group=groups.getValue(rows[1].key)
        assertEquals("first\nsecond",group.text)
        assertEquals(setOf(rows[0].key),group.hiddenKeys)
        val visible=HomeContractAdapter.visibleRows(rows,null,true,group.hiddenKeys)
        assertTrue(visible.contains(rows[1]))
        assertFalse(visible.contains(rows[0]))
        assertTrue(visible.contains(rows[3]))
        assertTrue(visible.contains(rows[4]))
        val projections=HomeContractAdapter.projectRows(HomeUiState(displayRows=rows),today,groups)
        val first=projections.first{it.key==rows[1].key}.bindings()
        assertEquals("09:00",first["jd_entry_time"])
        assertEquals("first\nsecond",first["jd_entry_text"])
        assertEquals(true,first["jd_entry_is_day_last"])
        assertEquals("gone",first["jd_day_separator_visibility"])
        assertEquals(true,first["jd_entry_is_last"])
        assertEquals("已同步",first["jd_entry_sync_label"])
        val tail=projections.first{it.key==rows[3].key}.bindings()
        assertEquals("",tail["jd_entry_sync_label"])
        assertEquals("gone",tail["jd_time_visibility"])
        val day=projections.last().bindings()
        assertEquals("12.27",day["jd_day_short"])
        assertEquals("12/27",day["jd_day_short_slash"])
        assertEquals("昨天 · 周日",day["jd_day_relative_weekday"])
        assertEquals("十二月",day["jd_day_month_zh"])
        assertEquals("周日",day["jd_weekday_label"])
        assertEquals("昨天",day["jd_day_relative"])
        assertEquals("visible",day["jd_relative_visibility"])
    }


    @Test fun minuteGroupingBoundariesAndContinuationBindingsRemainStable() {
        data class Case(val lengths: List<Int>,val combined:Boolean)
        val cases=listOf(
            Case(listOf(10,10),true),Case(listOf(10,10,10),true),
            Case(listOf(10,10,10,10),true),Case(listOf(10,10,10,10,10),false),
            Case(listOf(499,1),true),Case(listOf(500,1),false),Case(listOf(501,1),false),
            Case(listOf(375,375,375,375),true),Case(listOf(376,375,375,375),false)
        )
        for(source in listOf(RecordSource.REPORT,RecordSource.STAGING)) for(case in cases){
            val entries=case.lengths.mapIndexed{index,length->
                DisplayRow.ContentLine(earlier,index,('a'+index).toString().repeat(length),source)
            }
            val rows=(listOf(DisplayRow.DayHeader(earlier),DisplayRow.TimeHeader(earlier,entries.size,"09:15",source))+entries).asReversed()
            val groups=HomeContractAdapter.smallGroups(rows)
            assertEquals("source=$source lengths=${case.lengths}",case.combined,groups.containsKey(entries.first().key))
            val group=groups[entries.first().key]
            if(case.combined){
                assertEquals(entries.drop(1).map{it.key}.toSet(),group!!.hiddenKeys)
                assertEquals(entries.joinToString("\n"){it.text},group.text)
            }
            val state=HomeUiState(displayRows=rows)
            val projections=HomeContractAdapter.projectRows(state,today,groups).associateBy{it.key}
            val first=projections.getValue(entries.first().key).bindings()
            assertEquals("09:15",first["jd_entry_time"])
            assertEquals("visible",first["jd_time_visibility"])
            assertEquals(if(source==RecordSource.STAGING)"\u672a\u540c\u6b65" else "\u5df2\u540c\u6b65",first["jd_entry_sync_label"])
            assertEquals(if(source==RecordSource.STAGING)"visible" else "gone",first["jd_status_visibility"])
            assertEquals(if(source==RecordSource.REPORT)"visible" else "gone",first["jd_synced_visibility"])
            for(entry in entries.drop(1)){
                val binding=projections.getValue(entry.key).bindings()
                assertEquals("",binding["jd_entry_time"])
                assertEquals("",binding["jd_entry_status"])
                assertEquals("",binding["jd_entry_sync_label"])
                assertEquals("gone",binding["jd_time_visibility"])
                assertEquals("gone",binding["jd_status_visibility"])
                assertEquals("gone",binding["jd_synced_visibility"])
            }
            val visible=HomeContractAdapter.visibleRows(rows,null,true,group?.hiddenKeys.orEmpty())
            assertEquals(if(case.combined)1 else entries.size,visible.count{it is DisplayRow.ContentLine})
        }
    }

    @Test fun sameMinuteReportAndStagingAreIndependentGroups() {
        val reportFirst=DisplayRow.ContentLine(earlier,0,"report-first",RecordSource.REPORT)
        val reportNext=DisplayRow.ContentLine(earlier,1,"report-next",RecordSource.REPORT)
        val stagingFirst=DisplayRow.ContentLine(earlier,2,"staging-first",RecordSource.STAGING)
        val stagingNext=DisplayRow.ContentLine(earlier,3,"staging-next",RecordSource.STAGING)
        val rows=listOf(DisplayRow.DayHeader(earlier),
            DisplayRow.TimeHeader(earlier,4,"09:15",RecordSource.REPORT),reportFirst,reportNext,
            DisplayRow.TimeHeader(earlier,5,"09:15",RecordSource.STAGING),stagingFirst,stagingNext).asReversed()
        val state=HomeUiState(displayRows=rows)
        val groups=HomeContractAdapter.smallGroups(rows)
        assertEquals(setOf(reportFirst.key,stagingFirst.key),groups.keys)
        assertEquals("report-first\nreport-next",groups.getValue(reportFirst.key).text)
        assertEquals("staging-first\nstaging-next",groups.getValue(stagingFirst.key).text)
        for(projected in listOf(HomeContractAdapter.projectRows(state,today),HomeContractAdapter.projectRows(state,today,groups))){
            val byKey=projected.associateBy{it.key}
            assertEquals("09:15",byKey.getValue(reportFirst.key).time)
            assertEquals("09:15",byKey.getValue(stagingFirst.key).time)
            assertEquals("",byKey.getValue(reportNext.key).time)
            assertEquals("",byKey.getValue(stagingNext.key).time)
            assertEquals("REPORT",byKey.getValue(reportNext.key).source)
            assertEquals("STAGING",byKey.getValue(stagingNext.key).source)
        }
    }

    @Test fun groupFooterUsesActualLastEntryWithRealTimeAndSourceInBothModes() {
        val rows=listOf(
            DisplayRow.ContentLine(earlier,0,"two",RecordSource.STAGING),
            DisplayRow.ContentLine(earlier,1,"one",RecordSource.STAGING),
            DisplayRow.TimeHeader(earlier,2,"12:34",RecordSource.STAGING),
            DisplayRow.DayHeader(earlier)
        )
        val state=HomeUiState(displayRows=rows)
        val separate=HomeContractAdapter.projectRows(state,today)
        val first=separate.first{it.key==rows[1].key}.bindings()
        val last=separate.first{it.key==rows[0].key}.bindings()
        assertEquals("12:34",first["jd_entry_time"])
        assertEquals("",last["jd_entry_time"])
        assertEquals("12:34",first["jd_entry_group_time"])
        assertEquals("12:34",last["jd_entry_group_time"])
        assertEquals("未同步",last["jd_entry_group_sync_label"])
        assertEquals("gone",first["jd_entry_group_footer_visibility"])
        assertEquals("visible",last["jd_entry_group_footer_visibility"])
        assertEquals("visible",last["jd_entry_group_pending_visibility"])
        assertEquals("gone",last["jd_entry_group_synced_visibility"])
        val merged=HomeContractAdapter.smallGroups(rows)
        val one=HomeContractAdapter.projectRows(state,today,merged).first{it.key==rows[1].key}.bindings()
        assertEquals("one\ntwo",one["jd_entry_text"])
        assertEquals("12:34",one["jd_entry_group_time"])
        assertEquals("visible",one["jd_entry_group_footer_visibility"])
        assertEquals("visible",one["jd_entry_group_pending_visibility"])
    }

    @Test fun emptyLoadingAndStyleScopesRemainSeparate() {
        val shown=HomeContractAdapter.project(HomeUiState(
            isConnected=false,displays=mapOf(today to DailyDisplay(today,emptyList())),
            anchorDate=today),today,
            HomeStyle(surface="#FF000000"))
        assertTrue(shown.empty)
        assertFalse(shown.loading)
        assertFalse(shown.canPush)
        assertFalse(shown.bindings().containsKey("jd_surface"))
        assertEquals("#FF000000",shown.style.bindings()["jd_surface"])
    }

    @Test fun actualLoadedRecordCountAndEmptyDayDoNotInventHistoryData() {
        val state=HomeUiState(displayRows=listOf(DisplayRow.DayHeader(today),DisplayRow.Placeholder(earlier)),
            displays=mapOf(today to DailyDisplay(today,emptyList())))
        val shown=HomeContractAdapter.projectRows(state,today)
        assertEquals("0 条记录",shown.first().bindings()["jd_day_record_count_label"])
        assertEquals("今天还没有记录",shown.first().bindings()["jd_day_empty_text"])
        assertEquals("visible",shown.first().bindings()["jd_day_empty_visibility"])
        assertEquals("",shown.last().bindings()["jd_day_record_count_label"])
        assertEquals("gone",shown.last().bindings()["jd_day_empty_visibility"])
    }

    @Test fun dispatcherRejectsUnknownOrForgedActionsAndDispatchesBoundDay() {
        var calls = 0
        var date: LocalDate? = null
        var state = HomeUiState(isConnected=false,contentDates=listOf(earlier),displayRows=listOf(DisplayRow.DayHeader(earlier)))
        val handler = HomeActionHandlers({calls++},{calls++},{calls++},{calls++},{calls++},{calls++},{date=it},{date=it})
        val dispatcher = TypedActionDispatcher({state},handler,{today})
        assertTrue(dispatcher.dispatchTemplate("push","h:$earlier") is HomeActionResult.Rejected)
        assertTrue(dispatcher.dispatchTemplate("open_day","h:$earlier",today.toString()) is HomeActionResult.Rejected)
        assertTrue(dispatcher.dispatchTemplate("open_day","h:$today") is HomeActionResult.Rejected)
        assertNull(date)
        assertEquals(HomeActionResult.Accepted,dispatcher.dispatchTemplate("open_day","h:$earlier"))
        assertEquals(earlier,date)
        assertTrue(dispatcher.dispatch(HomeAction.Push) is HomeActionResult.Rejected)
        assertTrue(dispatcher.dispatch(HomeAction.Record) is HomeActionResult.Rejected)
        assertEquals(0,calls)
        state = state.copy(isConnected=true,inputText="safe")
        assertEquals(HomeActionResult.Accepted,dispatcher.dispatch(HomeAction.Push))
        assertEquals(HomeActionResult.Accepted,dispatcher.dispatch(HomeAction.Record))
        assertEquals(2,calls)
    }

    @Test fun slotsAndVersionRequireCoreComponentsExactlyOnce() {
        assertTrue(HomeUiContract.supports(1))
        assertFalse(HomeUiContract.supports(2))
        val required = listOf("justdid.topbar","justdid.feed","justdid.composer")
        assertTrue(HomeSlot.validate(required))
        assertTrue(HomeSlot.validate(required+"justdid.week"))
        assertFalse(HomeSlot.validate(required+"justdid.feed"))
        assertFalse(HomeSlot.validate(required.dropLast(1)))
        assertFalse(HomeSlot.validate(required+"arbitrary"))
    }
}
