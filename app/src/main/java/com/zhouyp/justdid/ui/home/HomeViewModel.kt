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
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.yield
import kotlinx.coroutines.Job
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.launch
import javax.inject.Inject

data class HomeUiState(
    val isConnected: Boolean = false,
    val inputText: String = "",
    val isPushing: Boolean = false,
    val contentDates: List<LocalDate> = emptyList(),
    val displays: Map<LocalDate, DailyDisplay> = emptyMap(),
    val displayRows: List<DisplayRow> = emptyList(),
    val anchorDate: LocalDate? = null,
    val scrollToTodayTick: Int = 0,
    val todayHasRecords: Boolean = false,
    val pendingReportJump: PendingReportJump? = null,
    val historyLoads: Map<LocalDate, HistoryLoadStatus> = emptyMap(),
    val historyRefreshing: Boolean = false,
    val cachedDayRows: Map<LocalDate,Pair<DailyDisplay,List<DisplayRow>>> = emptyMap()
)

enum class HistoryLoadStatus { LOADING, FAILED }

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

    private val _uiState = MutableStateFlow(HomeUiState(isConnected = connectionRepository.isConnected.value))
    val uiState: StateFlow<HomeUiState> = _uiState

    private val _pushUiEvents = MutableSharedFlow<PushUiEvent>(extraBufferCapacity = 1)
    val pushUiEvents: SharedFlow<PushUiEvent> = _pushUiEvents

    private val dataRevision = AtomicLong()
    private var jumpToken = 0L
    private var jumpJob: Job? = null
    private val refreshMutex = Mutex()
    private val historyLock = Any()
    private val historyPermits = Semaphore(HISTORY_PARALLELISM)
    private val historyJobs = mutableMapOf<LocalDate, Deferred<DailyDisplay?>>()

    companion object {
        private const val CONTENT_CHUNK_SIZE = 500
        internal const val HISTORY_PARALLELISM = 2
        internal const val HISTORY_TIMEOUT_MS = 10_000L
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
                try { homeRepository.saveRecord(content) }
                catch (cancel: CancellationException) { throw cancel }
                catch (_: Exception) {
                    _pushUiEvents.tryEmit(PushUiEvent.Toast("记录保存失败，请重试"))
                    return@withLock
                }
                val revision = beginHistoryRevision()
                try {
                val today = LocalDate.now()
                val dates = withTimeoutOrNull(HISTORY_TIMEOUT_MS) { homeRepository.getContentDates().sortedDescending() } ?: error("Local index read timed out")
                val display = withTimeoutOrNull(HISTORY_TIMEOUT_MS) { historyPermits.withPermit { homeRepository.getDailyDisplay(today) } } ?: error("Local report read timed out")
                _uiState.update { current ->
                    current.copy(
                        inputText = "",
                        contentDates = dates,
                        displays = mapOf(today to display),
                        anchorDate = today,
                        scrollToTodayTick = current.scrollToTodayTick + 1,
                        todayHasRecords = display.groups.isNotEmpty(),
                        pendingReportJump = null
                    ).withRows()
                }
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (_: Exception) {
                    _uiState.update { if(it.inputText.trim()==content) it.copy(inputText="") else it }
                    _pushUiEvents.tryEmit(PushUiEvent.Toast("记录已保存，暂时无法刷新日报"))
                } finally { endHistoryRevision(revision) }
            }
        }
    }

    private fun buildDayRows(date:LocalDate,display:DailyDisplay,today:LocalDate):List<DisplayRow>{
        val rows=mutableListOf<DisplayRow>()
        // reverseLayout: actual visual order is day header, then time header
        // and its chronological content. Only this changed date is rebuilt.
        var seq=0
        display.groups.asReversed().forEach{group->
            val chunks=group.contents.flatMap{content->
                if(content.length>CONTENT_CHUNK_SIZE)content.chunked(CONTENT_CHUNK_SIZE)else listOf(content)
            }
            chunks.asReversed().forEach{chunk->rows.add(DisplayRow.ContentLine(date,seq++,chunk,group.source))}
            rows.add(DisplayRow.TimeHeader(date,seq++,group.time,group.source))
        }
        rows.add(DisplayRow.DayHeader(date,isEmptyToday=display.groups.isEmpty()&&date==today))
        return rows
    }

    /** Keep immutable row objects for unchanged loaded dates; eviction drops
     * their cache together with the DailyDisplay. The visible LazyColumn still
     * receives a fresh ordered index, without reconstructing every historical
     * row when an unrelated day is loaded. */
    private fun HomeUiState.withRows(): HomeUiState {
        val today=LocalDate.now()
        val refreshed=linkedMapOf<LocalDate,Pair<DailyDisplay,List<DisplayRow>>>()
        val rows=mutableListOf<DisplayRow>()
        contentDates.forEach{date->
            val display=displays[date]
            if(display==null)rows.add(DisplayRow.Placeholder(date))
            else{
                val cached=cachedDayRows[date]
                val expectedEmpty=display.groups.isEmpty()&&date==today
                val items=if(cached!=null&&cached.first===display&&(cached.second.lastOrNull() as? DisplayRow.DayHeader)?.isEmptyToday==expectedEmpty)
                    cached.second else buildDayRows(date,display,today)
                refreshed[date]=display to items
                rows.addAll(items)
            }
        }
        return copy(displayRows=rows,cachedDayRows=refreshed)
    }
    private fun beginHistoryRevision(): Long = synchronized(historyLock) {
        val revision = dataRevision.incrementAndGet()
        val old = historyJobs.values.toList()
        historyJobs.clear()
        _uiState.update { it.copy(historyLoads = emptyMap(), historyRefreshing = true) }
        old.forEach { it.cancel() }
        revision
    }

    private fun endHistoryRevision(revision: Long) = synchronized(historyLock) {
        if (revision == dataRevision.get()) _uiState.update { it.copy(historyRefreshing = false) }
    }

    /** One shared local read per date/revision, including foreground calendar requests. */
    private fun requestHistory(date: LocalDate, retry: Boolean = false,
                               foreground: Boolean = false): Deferred<DailyDisplay?>? = synchronized(historyLock) {
        val state = _uiState.value
        if (state.historyRefreshing || date !in state.contentDates) return@synchronized null
        if (state.pendingReportJump?.date?.let { it != date } == true) return@synchronized null
        historyJobs[date]?.let { return@synchronized it }
        if (date in state.displays && !foreground) return@synchronized null
        if (state.historyLoads[date] == HistoryLoadStatus.FAILED && !retry) return@synchronized null
        if (historyJobs.size >= HISTORY_PARALLELISM) return@synchronized null
        val revision = dataRevision.get()
        lateinit var job: Deferred<DailyDisplay?>
        job = viewModelScope.async(Dispatchers.IO, start = CoroutineStart.LAZY) {
            var display: DailyDisplay? = null
            var preparedRows:List<DisplayRow>?=null
            var failed = false
            try {
                display = withTimeoutOrNull(HISTORY_TIMEOUT_MS) { historyPermits.withPermit { homeRepository.getDailyDisplay(date) } }
                failed = display == null
                display?.let{preparedRows=buildDayRows(date,it,LocalDate.now())}
                currentCoroutineContext().ensureActive()
                display
            } catch (cancel: CancellationException) {
                display=null
                throw cancel
            } catch (_: Exception) {
                failed = true
                display=null
                null
            } finally {
                synchronized(historyLock) {
                    if (historyJobs[date] === job && revision == dataRevision.get()) {
                        historyJobs.remove(date)
                        _uiState.update { current ->
                            val result = display
                            val remaining = current.historyLoads - date
                            val valid = date in current.contentDates
                            val nextLoads = if (failed && valid) remaining + (date to HistoryLoadStatus.FAILED) else remaining
                            val next = current.copy(historyLoads = nextLoads)
                            if (result != null && valid) next.copy(
                                displays = next.displays + (date to result),
                                cachedDayRows=preparedRows?.let{next.cachedDayRows+(date to (result to it))}?:next.cachedDayRows,
                                todayHasRecords = if (date == LocalDate.now()) result.groups.isNotEmpty() else next.todayHasRecords
                            ).withRows() else next
                        }
                    }
                }
            }
        }
        historyJobs[date] = job
        _uiState.update { it.copy(historyLoads = it.historyLoads + (date to HistoryLoadStatus.LOADING)) }
        job.start()
        job
    }

    fun loadDisplay(date: LocalDate) { requestHistory(date) }

    fun retryDisplay(date: LocalDate) {
        if (requestHistory(date, retry = true) != null) return
        // If both bounded slots are occupied, re-arm only this failed date.
        // The real visible-date scheduler picks it up when a slot is released.
        synchronized(historyLock) {
            if (_uiState.value.historyLoads[date] == HistoryLoadStatus.FAILED) {
                _uiState.update { it.copy(historyLoads = it.historyLoads - date) }
                _pushUiEvents.tryEmit(PushUiEvent.Toast("等待本地读取"))
            }
        }
    }

    private data class JumpRead(val revision:Long,val display:DailyDisplay)

    /** A background refresh may invalidate a shared read but must not consume
     * the user's still-current date request. Retry that token in the next revision. */
    private suspend fun readForJump(request:PendingReportJump): JumpRead? =
        withTimeoutOrNull(HISTORY_TIMEOUT_MS * 2) {
            val date=request.date
            while(true){
                currentCoroutineContext().ensureActive()
                val state=_uiState.first{
                    it.pendingReportJump?.token!=request.token || date !in it.contentDates ||
                        (!it.historyRefreshing&&(it.historyLoads[date]==HistoryLoadStatus.LOADING ||
                            it.historyLoads.values.count{status->status==HistoryLoadStatus.LOADING}<HISTORY_PARALLELISM))
                }
                if(state.pendingReportJump?.token!=request.token||date !in state.contentDates)
                    return@withTimeoutOrNull null
                val revision=dataRevision.get()
                val read=requestHistory(date,retry=true,foreground=true)
                if(read==null){yield();continue}
                val display=try{read.await()}catch(cancel:CancellationException){
                    currentCoroutineContext().ensureActive() // caller cancellation still wins
                    continue // only the shared worker was invalidated by refresh
                }
                if(revision!=dataRevision.get()||_uiState.value.historyRefreshing)continue
                if(display==null)return@withTimeoutOrNull null
                return@withTimeoutOrNull JumpRead(revision,display)
            }
            @Suppress("UNREACHABLE_CODE")
            null
        }
    fun jumpToReport(date: LocalDate) {
        val state = _uiState.value
        if (date !in selectableReportDates(state.contentDates, LocalDate.now(), state.todayHasRecords)) return
        jumpJob?.cancel()
        val request = PendingReportJump(date, ++jumpToken)
        synchronized(historyLock) {
            // An explicit date action owns the index space until it is displayed.
            // Unrelated in-flight prefetch must not expand a compact placeholder
            // between the requested row and the viewport's stable anchor.
            val unrelated = historyJobs.filterKeys { it != date }
            unrelated.keys.forEach { historyJobs.remove(it) }
            _uiState.update { it.copy(historyLoads = it.historyLoads - unrelated.keys,
                pendingReportJump = request) }
            unrelated.values.forEach { it.cancel() }
        }

        jumpJob = viewModelScope.launch(Dispatchers.IO) {
            try {
                val completed=withTimeoutOrNull(HISTORY_TIMEOUT_MS*3) {
                    while(_uiState.value.pendingReportJump?.token==request.token){
                        val loaded=readForJump(request)?:return@withTimeoutOrNull false
                        val applied=synchronized(historyLock){
                            val current=_uiState.value
                            if(current.pendingReportJump?.token!=request.token)return@synchronized 2
                            if(loaded.revision!=dataRevision.get()||current.historyRefreshing)return@synchronized 0
                            if(date !in current.contentDates)return@synchronized 0
                            _uiState.update { latest ->
                                if(latest.pendingReportJump?.token!=request.token)latest
                                else if(loaded.display.groups.isEmpty())latest.copy(pendingReportJump=null)
                                else latest.copy(anchorDate=date,displays=latest.displays+(date to loaded.display),
                                    pendingReportJump=request.copy(ready=true)).withRows()
                            }
                            1
                        }
                        if(applied==2)return@withTimeoutOrNull true
                        if(applied==0){yield();continue}
                        if(loaded.display.groups.isEmpty()&&_uiState.value.pendingReportJump==null){
                            _pushUiEvents.emit(PushUiEvent.Toast("这一天没有可查看的日报"))
                            refreshDailyReport()
                        }
                        return@withTimeoutOrNull true
                    }
                    true
                }
                if(completed!=true&&_uiState.value.pendingReportJump?.token==request.token){
                    finishReportJump(request.token)
                    _pushUiEvents.emit(PushUiEvent.Toast("暂时无法读取这一天的日报"))
                }
            } catch (cancel: CancellationException) {
                finishReportJump(request.token)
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
                scrollToTodayTick = state.scrollToTodayTick + 1
            ).withRows()
        }
        loadDisplay(today)
    }

    fun finishReportJump(token: Long) {
        _uiState.update { state ->
            if (state.pendingReportJump?.token == token) state.copy(pendingReportJump = null) else state
        }
    }

    fun failReportJump(token: Long) {
        if (_uiState.value.pendingReportJump?.token != token) return
        finishReportJump(token)
        _pushUiEvents.tryEmit(PushUiEvent.Toast("未能定位该日报，请重新选择日期"))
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

    fun evictWindow(visibleDates: Set<LocalDate>) {
        _uiState.update { state ->
            if (state.pendingReportJump != null) return@update state
            val anchor = state.anchorDate ?: return@update state
            val index = state.contentDates.indexOf(anchor)
            val neighbours = if (index < 0) emptySet() else state.contentDates
                .subList((index - 5).coerceAtLeast(0), (index + 6).coerceAtMost(state.contentDates.size)).toSet()
            val filtered = state.displays.filterKeys {
                it == anchor || it == state.pendingReportJump?.date || it in visibleDates || it in neighbours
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
                val revision = beginHistoryRevision()
                try {
                val today = LocalDate.now()
                val dates = withTimeoutOrNull(HISTORY_TIMEOUT_MS) { homeRepository.getContentDates().sortedDescending() } ?: error("Local index read timed out")
                val initial = _uiState.value
                val preferred = initial.pendingReportJump?.date ?: initial.anchorDate
                val target = preferred?.takeIf { it in dates } ?: today
                val display = withTimeoutOrNull(HISTORY_TIMEOUT_MS) { historyPermits.withPermit { homeRepository.getDailyDisplay(target) } } ?: error("Local report read timed out")
                val todayDisplay = if (target == today) display else withTimeoutOrNull(HISTORY_TIMEOUT_MS) { historyPermits.withPermit { homeRepository.getDailyDisplay(today) } } ?: error("Local report read timed out")

                _uiState.update { current ->
                    if (revision != dataRevision.get()) return@update current
                    val pending = current.pendingReportJump?.takeIf { it.date in dates }
                    val anchor = (pending?.takeIf { it.ready }?.date ?: current.anchorDate)?.takeIf { it in dates }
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
                        todayHasRecords = todayDisplay.groups.isNotEmpty()
                    ).withRows()
                }
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (_: Exception) {
                    _pushUiEvents.tryEmit(PushUiEvent.Toast("暂时无法读取日报"))
                } finally { endHistoryRevision(revision) }
            }
        }
    }
}
