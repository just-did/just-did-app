package com.zhouyp.justdid.ui.home

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.zhouyp.justdid.domain.model.DisplayRow
import com.zhouyp.justdid.domain.model.RecordSource
import java.time.LocalDate
import java.util.Collections

/** Stable versioned display-only API; never expose a ViewModel, repository or draft to a theme. */
object HomeUiContract {
    const val VERSION = 1
    fun supports(version: Int) = version == VERSION
}

enum class HomeSlot(val id: String, val required: Boolean) {
    TOPBAR("justdid.topbar", true), FEED("justdid.feed", true),
    COMPOSER("justdid.composer", true), WEEK("justdid.week", false);
    companion object {
        fun fromId(id: String) = entries.firstOrNull { it.id == id }
        fun validate(ids: List<String>): Boolean =
            ids.distinct().size == ids.size && ids.all { fromId(it) != null } &&
                entries.filter { it.required }.all { it.id in ids }
    }
}

data class HomeStyle(
    val surface: String = "#FFFFFFFF", val onSurface: String = "#FF18202B",
    val statusColor: String = "#FF24558F", val bodyFontSp: Int = 16,
    val titleSmallSp: Int = 14, val labelSp: Int = 12,
    val primary: String = "#FF24558F", val onPrimary: String = "#FFFFFFFF",
    val background: String = "#FFF5F7FA", val onBackground: String = "#FF18202B",
    val surfaceVariant: String = "#FFDFE5EC", val onSurfaceVariant: String = "#FF485360",
    val outline: String = "#FF74808C", val secondary: String = "#FF435D78",
    val onSecondary: String = "#FFFFFFFF", val pending: String = "#FF24558F"
) {
    fun bindings(): Map<String, Any> = mapOf(
        "jd_surface" to surface, "jd_on_surface" to onSurface,
        "jd_status_color" to statusColor, "jd_body_font_sp" to bodyFontSp,
        "jd_title_small_sp" to titleSmallSp, "jd_label_sp" to labelSp,
        "jd_primary" to primary, "jd_on_primary" to onPrimary, "jd_background" to background,
        "jd_on_background" to onBackground, "jd_surface_variant" to surfaceVariant,
        "jd_on_surface_variant" to onSurfaceVariant, "jd_outline" to outline,
        "jd_secondary" to secondary, "jd_on_secondary" to onSecondary, "jd_pending" to pending)
}

enum class HomeRowKind { DAY_HEADER, PLACEHOLDER, TIME_HEADER, CONTENT_LINE }

data class HomeRowProjection(
    val key: String, val date: LocalDate, val kind: HomeRowKind, val title: String,
    val weekday: String, val isToday: Boolean, val hasReport: Boolean,
    val time: String = "", val text: String = "", val source: String = "",
    val continuation: Boolean = false, val status: String = "",
    val hasFollowingContent: Boolean = false,
    val relative: String = "", val lastInGroup: Boolean = true,
    val firstInDay:Boolean = false, val lastInDay:Boolean = false,
    val recordCount:Int? = null, val groupTime:String = ""
) {
    fun bindings(): Map<String, Any> = when (kind) {
        HomeRowKind.DAY_HEADER, HomeRowKind.PLACEHOLDER -> mapOf(
            "jd_day_date" to date.toString(), "jd_day_title" to title,
            "jd_weekday" to weekday, "jd_is_today" to isToday, "jd_has_report" to hasReport,
            "jd_day_number" to date.dayOfMonth.toString(), "jd_day_month" to "${date.monthValue}月",
            "jd_day_month_zh" to listOf("一","二","三","四","五","六","七","八","九","十","十一","十二")[date.monthValue-1]+"月",
            "jd_weekday_label" to "周${weekday.takeLast(1)}",
            "jd_day_short" to "${date.monthValue.toString().padStart(2,'0')}.${date.dayOfMonth.toString().padStart(2,'0')}",
            "jd_day_short_slash" to "${date.monthValue.toString().padStart(2,'0')}/${date.dayOfMonth.toString().padStart(2,'0')}",
            "jd_day_relative_weekday" to if(relative.isNotBlank()) "$relative · 周${weekday.takeLast(1)}" else "周${weekday.takeLast(1)}",
            "jd_day_relative" to relative, "jd_weekday_short" to weekday.takeLast(1),
            "jd_day_detail" to if(relative.isNotBlank()) "${date.monthValue}月${date.dayOfMonth}日 周${weekday.takeLast(1)}" else "周${weekday.takeLast(1)}",
            "jd_relative_visibility" to if(relative.isNotBlank()) "visible" else "gone",
            "jd_today_visibility" to if(isToday) "visible" else "gone",
            "jd_history_visibility" to if(!isToday) "visible" else "gone",
            "jd_day_record_count_label" to (recordCount?.let{"$it 条记录"}?:""),
            "jd_day_empty_text" to if(isToday&&recordCount==0) "今天还没有记录" else "",
            "jd_day_empty_visibility" to if(isToday&&recordCount==0) "visible" else "gone")
        else -> mapOf(
            "jd_entry_time" to time, "jd_entry_text" to text, "jd_entry_status" to status,
            "jd_entry_source" to source, "jd_is_continuation" to continuation,
            "jd_entry_sync_label" to if(continuation) "" else when(source) {
                RecordSource.STAGING.name -> "未同步"
                RecordSource.REPORT.name -> "已同步"
                else -> ""
            },
            "jd_entry_is_first" to !continuation, "jd_entry_is_last" to lastInGroup,
            "jd_entry_group_time" to groupTime,
            "jd_entry_group_sync_label" to when(source){
                RecordSource.STAGING.name -> "未同步"
                RecordSource.REPORT.name -> "已同步"
                else -> ""
            },
            "jd_entry_group_footer_visibility" to if(kind==HomeRowKind.CONTENT_LINE&&lastInGroup) "visible" else "gone",
            "jd_entry_group_pending_visibility" to if(kind==HomeRowKind.CONTENT_LINE&&lastInGroup&&source==RecordSource.STAGING.name) "visible" else "gone",
            "jd_entry_group_synced_visibility" to if(kind==HomeRowKind.CONTENT_LINE&&lastInGroup&&source==RecordSource.REPORT.name) "visible" else "gone",
            "jd_entry_is_day_first" to firstInDay, "jd_entry_is_day_last" to lastInDay,
            "jd_day_separator_visibility" to if(kind==HomeRowKind.CONTENT_LINE&&!lastInDay) "visible" else "gone",
            "jd_status_visibility" to if(status.isNotBlank()) "visible" else "gone",
            "jd_time_visibility" to if(time.isNotBlank()) "visible" else "gone",
            "jd_synced_visibility" to if(source == RecordSource.REPORT.name && !continuation) "visible" else "gone")
    }
}

data class HomePresentation(
    val today: LocalDate, val selectedDate: LocalDate, val connected: Boolean,
    val pushing: Boolean, val canRecord: Boolean, val canPush: Boolean,
    val loading: Boolean, val empty: Boolean, val dates: List<LocalDate>,
    val rows: List<HomeRowProjection>, val style: HomeStyle
) {
    fun bindings(): Map<String, Any> = mapOf(
        "jd_home_date" to today.toString(), "jd_selected_date" to selectedDate.toString(),
        "jd_connected" to connected, "jd_pushing" to pushing, "jd_can_record" to canRecord,
        "jd_can_push" to canPush, "jd_loading" to loading, "jd_empty" to empty)
}

object HomeContractAdapter {
    private val weekdayNames = listOf("星期一","星期二","星期三","星期四","星期五","星期六","星期日")
    data class SmallContentGroup(val text: String,val hiddenKeys: Set<String>)

    /** Only merge bounded, whole-line groups. The first visual content key stays stable;
     * 500-character VM chunks and large groups remain individually virtualized. */
    fun smallGroups(rows: List<DisplayRow>): Map<String,SmallContentGroup> {
        val visual=rows.asReversed()
        val result=linkedMapOf<String,SmallContentGroup>()
        var i=0
        while(i<visual.size) {
            val header=visual[i++] as? DisplayRow.TimeHeader ?: continue
            val first=i
            while(i<visual.size) {
                val item=visual[i] as? DisplayRow.ContentLine ?: break
                if(item.date!=header.date||item.source!=header.source)break
                i++
            }
            val count=i-first
            if(count !in 2..4)continue
            val entries=visual.subList(first,i).map{it as DisplayRow.ContentLine}
            if(entries.any{it.text.length>=500}||entries.sumOf{it.text.length}>1500)continue
            result[entries.first().key]=SmallContentGroup(entries.joinToString("\n"){it.text},entries.drop(1).map{it.key}.toSet())
        }
        return result
    }

    fun visibleRows(rows: List<DisplayRow>, date: LocalDate?, collapseTimeHeaders: Boolean,
                    hiddenKeys:Set<String> = emptySet()): List<DisplayRow> {
        if (date == null && !collapseTimeHeaders && hiddenKeys.isEmpty()) return rows
        return rows.filterIndexed { index, row ->
            val preceding = rows.getOrNull(index - 1)
            (date == null || row.date == date) && row.key !in hiddenKeys &&
                !(collapseTimeHeaders && row is DisplayRow.TimeHeader &&
                    preceding is DisplayRow.ContentLine && preceding.date == row.date &&
                    preceding.source == row.source)
        }
    }

    fun projectRows(state: HomeUiState, today: LocalDate,
                    smallGroups:Map<String,SmallContentGroup> = emptyMap()): List<HomeRowProjection> {
        val yesterday = today.minusDays(1)
        val titles = mutableMapOf<LocalDate, String>()
        val reportDates = state.displays.filterValues { it.groups.isNotEmpty() }.keys
        val countByDay=state.displays.mapValues { (_,display)->display.groups.sumOf{it.contents.size} }
        var time = ""
        var contentSeen = false
        val visualRows = state.displayRows.asReversed()
        val hidden=smallGroups.values.flatMap{it.hiddenKeys}.toHashSet()
        val firstByDay=mutableMapOf<LocalDate,String>()
        val lastByDay=mutableMapOf<LocalDate,String>()
        for(r in visualRows)if(r is DisplayRow.ContentLine&&r.key !in hidden){
            firstByDay.putIfAbsent(r.date,r.key)
            lastByDay[r.date]=r.key
        }
        val rows = visualRows.mapIndexed { index, row ->
            val kind = when(row) {
                is DisplayRow.DayHeader -> { time = ""; contentSeen = false; HomeRowKind.DAY_HEADER }
                is DisplayRow.Placeholder -> { time = ""; contentSeen = false; HomeRowKind.PLACEHOLDER }
                is DisplayRow.TimeHeader -> { time = row.time; contentSeen = false; HomeRowKind.TIME_HEADER }
                is DisplayRow.ContentLine -> HomeRowKind.CONTENT_LINE
            }
            val source = when(row) {
                is DisplayRow.TimeHeader -> row.source.name
                is DisplayRow.ContentLine -> row.source.name
                else -> ""
            }
            val title = titles.getOrPut(row.date) { when(row.date) {
                today -> "今天"
                yesterday -> "昨天"
                else -> if(row.date.year == today.year) "${row.date.monthValue}月${row.date.dayOfMonth}日"
                    else "${row.date.year}年${row.date.monthValue}月${row.date.dayOfMonth}日"
            } }
            val continued = kind == HomeRowKind.CONTENT_LINE && contentSeen
            if(kind == HomeRowKind.CONTENT_LINE) contentSeen = true
            val next = visualRows.getOrNull(index+1)
            val followingContent = row is DisplayRow.TimeHeader && next is DisplayRow.ContentLine && next.date == row.date && next.source == row.source
            HomeRowProjection(row.key,row.date,kind,title,weekdayNames[row.date.dayOfWeek.value-1],
                row.date == today, row.date in reportDates,
                time = if(kind == HomeRowKind.TIME_HEADER || (kind == HomeRowKind.CONTENT_LINE && !continued)) time else "",
                text = smallGroups[row.key]?.text ?: (row as? DisplayRow.ContentLine)?.text.orEmpty(), source=source,
                continuation=continued,
                status=if(source == RecordSource.STAGING.name && !continued) "未同步" else "",
                hasFollowingContent=followingContent,
                relative=when(row.date){today->"今天";yesterday->"昨天";else->""},
                lastInGroup=row.key in smallGroups || kind!=HomeRowKind.CONTENT_LINE || next !is DisplayRow.ContentLine ||
                    next.date!=row.date || next.source.name!=source,
                firstInDay=kind==HomeRowKind.CONTENT_LINE&&firstByDay[row.date]==row.key,
                lastInDay=kind==HomeRowKind.CONTENT_LINE&&lastByDay[row.date]==row.key,
                recordCount=countByDay[row.date],
                groupTime=if(kind==HomeRowKind.TIME_HEADER||kind==HomeRowKind.CONTENT_LINE) time else "")
        }.asReversed()
        return Collections.unmodifiableList(rows.toList())
    }

    fun project(
        state: HomeUiState, today: LocalDate, style: HomeStyle = HomeStyle(),
        projectedRows: List<HomeRowProjection> = projectRows(state, today)
    ): HomePresentation {
        val selected = state.anchorDate ?: today
        return HomePresentation(today,selected,state.isConnected,state.isPushing,state.inputText.isNotBlank(),
            state.isConnected && !state.isPushing, state.historyLoads.values.any { it == HistoryLoadStatus.LOADING },
            state.displays[selected]?.groups?.isEmpty() == true,
            Collections.unmodifiableList(state.contentDates.toList()),
            projectedRows, style)
    }
}

sealed interface HomeAction {
    data object Scan : HomeAction
    data object Push : HomeAction
    data object Manage : HomeAction
    data object Calendar : HomeAction
    data object Record : HomeAction
    data object Today : HomeAction
    data class Input(val text: String) : HomeAction
    data class OpenDay(val date: LocalDate) : HomeAction
    data class SelectDate(val date: LocalDate) : HomeAction
}
sealed interface HomeActionResult {
    data object Accepted : HomeActionResult
    data class Rejected(val reason: String) : HomeActionResult
    data class Error(val reason: String) : HomeActionResult
}
data class HomeActionHandlers(
    val scan: () -> Unit, val push: () -> Unit, val manage: () -> Unit, val record: () -> Unit,
    val today: () -> Unit, val input: (String) -> Unit, val openDay: (LocalDate) -> Unit,
    val selectDate: (LocalDate) -> Unit
)

class TypedActionDispatcher(
    private val state: () -> HomeUiState, private val handlers: HomeActionHandlers,
    private val today: () -> LocalDate = { LocalDate.now() }
) {
    fun dispatch(action: HomeAction): HomeActionResult {
        val current = state()
        val available = selectableReportDates(current.contentDates,today(),current.todayHasRecords)
        val reject = when(action) {
            HomeAction.Scan -> if(current.isPushing) "busy" else null
            HomeAction.Push -> if(!current.isConnected || current.isPushing) "unavailable" else null
            HomeAction.Record -> if(current.inputText.isBlank()) "empty draft" else null
            is HomeAction.OpenDay -> if(current.displayRows.none { it is DisplayRow.DayHeader && it.date == action.date }) "unknown day" else null
            is HomeAction.SelectDate -> if(action.date !in available) "unavailable date" else null
            else -> null
        }
        if(reject != null) return HomeActionResult.Rejected(reject)
        return try {
            when(action) {
                HomeAction.Scan -> handlers.scan()
                HomeAction.Push -> handlers.push()
                HomeAction.Manage -> handlers.manage()
                HomeAction.Calendar -> handlers.openDay(current.anchorDate ?: today())
                HomeAction.Record -> handlers.record()
                HomeAction.Today -> handlers.today()
                is HomeAction.Input -> handlers.input(action.text)
                is HomeAction.OpenDay -> handlers.openDay(action.date)
                is HomeAction.SelectDate -> handlers.selectDate(action.date)
            }
            HomeActionResult.Accepted
        } catch (_: Exception) { HomeActionResult.Error("action failed") }
    }
    /** Templates cannot supply business actions or raw dates. Only the visible bound day identity authorizes a tap. */
    fun dispatchTemplate(eventId: String, boundKey: String, claimedDate: String? = null): HomeActionResult {
        if(eventId != "open_day") return HomeActionResult.Rejected("unknown action")
        val row = state().displayRows.find { it is DisplayRow.DayHeader && it.key == boundKey }
            ?: return HomeActionResult.Rejected("invalid binding")
        if(claimedDate != null && claimedDate != row.date.toString())
            return HomeActionResult.Rejected("date mismatch")
        return dispatch(HomeAction.OpenDay(row.date))
    }
}

typealias HomeRowRenderer = @Composable (HomeRowProjection, () -> Unit) -> Unit
class ComponentRegistry internal constructor(
    private val topbar: @Composable (Modifier) -> Unit,
    private val feed: @Composable (Modifier, HomeRowRenderer?, Boolean) -> Unit,
    private val composer: @Composable (Modifier) -> Unit,
    private val week: @Composable (Modifier) -> Unit
) {
    @Composable
    fun render(slot: HomeSlot, modifier: Modifier = Modifier, rowRenderer: HomeRowRenderer? = null, singleDate: Boolean = false) {
        when(slot) {
            HomeSlot.TOPBAR -> topbar(modifier)
            HomeSlot.FEED -> feed(modifier,rowRenderer,singleDate)
            HomeSlot.COMPOSER -> composer(modifier)
            HomeSlot.WEEK -> week(modifier)
        }
    }
}

data class HomeRenderScope(
    val presentation: HomePresentation, val registry: ComponentRegistry,
    val dispatchTemplate: (String, String, String?) -> HomeActionResult
)
