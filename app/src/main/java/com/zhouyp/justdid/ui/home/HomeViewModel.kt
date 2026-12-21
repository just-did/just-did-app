package com.zhouyp.justdid.ui.home

import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.zhouyp.justdid.domain.model.DailyDisplay
import com.zhouyp.justdid.domain.model.DisplayRow
import com.zhouyp.justdid.domain.model.FetchResult
import com.zhouyp.justdid.domain.model.PushResult
import com.zhouyp.justdid.domain.model.UpdatedIndexEntry
import com.zhouyp.justdid.domain.RecordContentRules
import com.zhouyp.justdid.domain.repository.ConnectionRepository
import com.zhouyp.justdid.domain.repository.DailyReportRepository
import com.zhouyp.justdid.domain.repository.HomeRepository
import com.zhouyp.justdid.domain.repository.PushRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.LocalDate
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.launch
import javax.inject.Inject

data class HomeUiState(
    val isConnected: Boolean = true,
    val inputText: String = "",
    val isPushing: Boolean = false,
    val contentDates: List<LocalDate> = emptyList(),
    val displays: Map<LocalDate, DailyDisplay> = emptyMap(),
    val displayRows: List<DisplayRow> = emptyList(),
    val anchorDate: LocalDate? = null,
    val scrollToTodayTick: Int = 0,
    val historyLoadingIndicatorEnabled: Boolean = false,
    val todayHasRecords: Boolean = false,
    val pendingReportJump: PendingReportJump? = null
)

data class PendingReportJump(val date: LocalDate, val token: Long, val ready: Boolean = false)

sealed interface PushUiEvent {
    data class Toast(val message: String) : PushUiEvent
    data class SuccessDialog(val entries: List<UpdatedIndexEntry>) : PushUiEvent
    data class DiscardDialog(val batchId: String, val message: String) : PushUiEvent
}

@HiltViewModel
class HomeViewModel @Inject constructor(
    private val homeRepository: HomeRepository,
    private val connectionRepository: ConnectionRepository,
    private val pushRepository: PushRepository,
    private val dailyReportRepository: DailyReportRepository
) : ViewModel(), DefaultLifecycleObserver {

    private val _uiState = MutableStateFlow(HomeUiState())
    val uiState: StateFlow<HomeUiState> = _uiState

    private val _pushUiEvents = MutableSharedFlow<PushUiEvent>(extraBufferCapacity = 1)
    val pushUiEvents: SharedFlow<PushUiEvent> = _pushUiEvents

    private val dataRevision = AtomicLong()
    private var jumpToken = 0L
    private var jumpJob: Job? = null
    private val refreshMutex = Mutex()

    companion object {
        private const val CONTENT_CHUNK_SIZE = 500
    }

    init {
        viewModelScope.launch(Dispatchers.IO) {
            connectionRepository.isConnected.collect { connected ->
                _uiState.update { it.copy(isConnected = connected) }
            }
        }
    }

    override fun onStart(owner: LifecycleOwner) {
        connectionRepository.startPolling()
        refreshDailyReport()
    }

    override fun onStop(owner: LifecycleOwner) {
        connectionRepository.stopPolling()
    }

    fun onInputTextChange(text: String) {
        if (RecordContentRules.hasConsecutiveLineBreaks(text)) {
            _pushUiEvents.tryEmit(PushUiEvent.Toast("不支持连续换行"))
            return
        }
        _uiState.update { it.copy(inputText = text) }
    }

    fun record() {
        val content = _uiState.value.inputText.trim()
        if (content.isEmpty()) return
        cancelReportJump()

        viewModelScope.launch(Dispatchers.IO) {
            refreshMutex.withLock {
                homeRepository.saveRecord(content)
                dataRevision.incrementAndGet()
                val today = LocalDate.now()
                val dates = homeRepository.getContentDates().sortedDescending()
                val display = homeRepository.getDailyDisplay(today)
                _uiState.update { current ->
                    current.copy(
                        inputText = "",
                        contentDates = dates,
                        displays = mapOf(today to display),
                        anchorDate = today,
                        scrollToTodayTick = current.scrollToTodayTick + 1,
                        historyLoadingIndicatorEnabled = false,
                        todayHasRecords = display.groups.isNotEmpty(),
                        pendingReportJump = null
                    ).withRows()
                }
            }
        }
    }

    private fun buildDisplayRows(
        contentDates: List<LocalDate>,
        displays: Map<LocalDate, DailyDisplay>
    ): List<DisplayRow> {
        val today = LocalDate.now()
        val rows = mutableListOf<DisplayRow>()
        contentDates.forEach { date ->
            val display = displays[date]
            if (display == null) {
                rows.add(DisplayRow.Placeholder(date))
                return@forEach
            }
            // reverseLayout 下数据顺序与视觉顺序相反：
            // 分组按时间倒序排放（视觉上时间升序、同时间日报在前），日期头最后排放（视觉上在内容上方）
            var seq = 0
            display.groups.asReversed().forEach { group ->
                // 组内数据倒序排放（reverseLayout 视觉相反）：视觉上时间头在上、内容按序在下
                val chunksList = group.contents.flatMap { content ->
                    if (content.length > CONTENT_CHUNK_SIZE) {
                        content.chunked(CONTENT_CHUNK_SIZE)
                    } else {
                        listOf(content)
                    }
                }
                chunksList.asReversed().forEach { chunk ->
                    rows.add(
                        DisplayRow.ContentLine(
                            date = date,
                            seq = seq++,
                            text = chunk,
                            source = group.source
                        )
                    )
                }
                rows.add(DisplayRow.TimeHeader(date, seq++, group.time, group.source))
            }
            rows.add(
                DisplayRow.DayHeader(
                    date = date,
                    isEmptyToday = display.groups.isEmpty() && date == today
                )
            )
        }
        return rows
    }

    private fun HomeUiState.withRows(): HomeUiState =
        copy(displayRows = buildDisplayRows(contentDates, displays))

    fun loadDisplay(date: LocalDate) {
        viewModelScope.launch(Dispatchers.IO) {
            val revision = dataRevision.get()
            if (_uiState.value.displays.containsKey(date)) return@launch
            val display = homeRepository.getDailyDisplay(date)
            _uiState.update { state ->
                if (revision != dataRevision.get() || date !in state.contentDates || date in state.displays) {
                    return@update state
                }
                state.copy(
                    displays = state.displays + (date to display),
                    todayHasRecords = if (date == LocalDate.now()) display.groups.isNotEmpty() else state.todayHasRecords
                ).withRows()
            }
        }
    }

    fun jumpToReport(date: LocalDate) {
        val state = _uiState.value
        if (date !in selectableReportDates(state.contentDates, LocalDate.now(), state.todayHasRecords)) return
        jumpJob?.cancel()
        val request = PendingReportJump(date, ++jumpToken)
        _uiState.update { it.copy(pendingReportJump = request) }

        jumpJob = viewModelScope.launch(Dispatchers.IO) {
            try {
                val display = homeRepository.getDailyDisplay(date)
                if (display.groups.isEmpty()) {
                    if (_uiState.value.pendingReportJump?.token == request.token) {
                        _uiState.update { current ->
                            if (current.pendingReportJump?.token != request.token) return@update current
                            current.copy(pendingReportJump = null)
                        }
                        _pushUiEvents.emit(PushUiEvent.Toast("这一天没有可查看的日报"))
                        refreshDailyReport()
                    }
                    return@launch
                }
                _uiState.update { current ->
                    if (current.pendingReportJump?.token != request.token) return@update current
                    if (date !in current.contentDates) return@update current.copy(pendingReportJump = null)
                    current.copy(
                        anchorDate = date,
                        displays = current.displays + (date to display),
                        pendingReportJump = request.copy(ready = true)
                    ).withRows()
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                if (_uiState.value.pendingReportJump?.token == request.token) {
                    finishReportJump(request.token)
                    _pushUiEvents.emit(PushUiEvent.Toast("暂时无法读取这一天的日报"))
                }
            }
        }
    }

    fun returnToToday() {
        cancelReportJump()
        val today = LocalDate.now()
        _uiState.update { state ->
            state.copy(
                contentDates = (state.contentDates + today).distinct().sortedDescending(),
                anchorDate = today,
                scrollToTodayTick = state.scrollToTodayTick + 1,
                historyLoadingIndicatorEnabled = false
            ).withRows()
        }
        loadDisplay(today)
    }

    fun finishReportJump(token: Long) {
        _uiState.update { state ->
            if (state.pendingReportJump?.token == token) state.copy(pendingReportJump = null) else state
        }
    }

    fun cancelReportJump() {
        jumpJob?.cancel()
        _uiState.update { it.copy(pendingReportJump = null) }
    }

    fun onAnchorChanged(date: LocalDate) {
        val before = _uiState.value
        if (before.anchorDate == date || before.pendingReportJump != null) return
        _uiState.update { state ->
            if (state.pendingReportJump != null) state else state.copy(anchorDate = date)
        }
        loadDisplay(date)
    }

    fun prefetch(direction: Int) {
        val state = _uiState.value
        if (state.pendingReportJump != null) return
        val anchor = state.anchorDate ?: state.contentDates.firstOrNull() ?: return
        val index = state.contentDates.indexOf(anchor)
        val target = state.contentDates.getOrNull(index + direction) ?: return
        loadDisplay(target)
    }

    fun onHistoryNavigationStarted() {
        _uiState.update { state ->
            if (state.historyLoadingIndicatorEnabled) state else state.copy(historyLoadingIndicatorEnabled = true)
        }
    }

    fun evictWindow(visibleDates: Set<LocalDate>) {
        _uiState.update { state ->
            val anchor = state.anchorDate ?: return@update state
            val windowStart = anchor.minusDays(5)
            val windowEnd = anchor.plusDays(5)
            val filtered = state.displays.filterKeys {
                it == state.pendingReportJump?.date || it in visibleDates || (it in windowStart..windowEnd)
            }
            if (filtered.size == state.displays.size) state else state.copy(displays = filtered).withRows()
        }
    }

    fun connectToMaster(url: String) {
        viewModelScope.launch(Dispatchers.IO) {
            connectionRepository.connectToMaster(url)
        }
    }

    fun pushStaging() {
        if (_uiState.value.isPushing) return
        _uiState.update { it.copy(isPushing = true) }
        viewModelScope.launch(Dispatchers.IO) {
            try {
                when (val result = pushRepository.push()) {
                    PushResult.NoData -> _pushUiEvents.emit(PushUiEvent.Toast("暂无可推送的数据"))
                    is PushResult.Success -> _pushUiEvents.emit(PushUiEvent.SuccessDialog(result.entries))
                    is PushResult.DiscardableError ->
                        _pushUiEvents.emit(PushUiEvent.DiscardDialog(result.batchId, result.message))
                    is PushResult.Error -> _pushUiEvents.emit(PushUiEvent.Toast(result.message))
                }
            } finally {
                _uiState.update { it.copy(isPushing = false) }
                refreshDailyReport()
            }
        }
    }

    fun discardBatch(batchId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            pushRepository.discardBatch(batchId)
        }
    }

    fun fetchDailyReports(dates: List<LocalDate>) {
        viewModelScope.launch(Dispatchers.IO) {
            when (val result = dailyReportRepository.fetch(dates)) {
                FetchResult.Success -> {
                    _pushUiEvents.emit(PushUiEvent.Toast("拉取成功"))
                    refreshDailyReport()
                }
                FetchResult.NotFound -> _pushUiEvents.emit(PushUiEvent.Toast("无文件"))
                is FetchResult.Error -> _pushUiEvents.emit(PushUiEvent.Toast(result.message))
            }
        }
    }

    fun refreshDailyReport() {
        viewModelScope.launch(Dispatchers.IO) {
            refreshMutex.withLock {
                val revision = dataRevision.incrementAndGet()
                val today = LocalDate.now()
                val dates = homeRepository.getContentDates().sortedDescending()
                val initial = _uiState.value
                val preferred = initial.pendingReportJump?.date ?: initial.anchorDate
                val target = preferred?.takeIf { it in dates } ?: today
                val display = homeRepository.getDailyDisplay(target)
                val todayDisplay = if (target == today) display else homeRepository.getDailyDisplay(today)

                _uiState.update { current ->
                    if (revision != dataRevision.get()) return@update current
                    val pending = current.pendingReportJump?.takeIf { it.date in dates }
                    val anchor = (pending?.date ?: current.anchorDate)?.takeIf { it in dates }
                    // 刷新若与新的日期跳转交错，不用旧目标覆盖新选择。
                    val nextDisplays = if (pending == null && (anchor == null || anchor == target)) {
                        mapOf(target to display)
                    } else {
                        current.displays.filterKeys { it in dates } + (target to display)
                    }
                    current.copy(
                        contentDates = dates,
                        displays = nextDisplays,
                        anchorDate = anchor ?: target,
                        pendingReportJump = pending,
                        scrollToTodayTick = if (anchor == null) current.scrollToTodayTick + 1 else current.scrollToTodayTick,
                        historyLoadingIndicatorEnabled = false,
                        todayHasRecords = todayDisplay.groups.isNotEmpty()
                    ).withRows()
                }
            }
        }
    }
}
