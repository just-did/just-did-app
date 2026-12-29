package com.zhouyp.justdid.ui.settings

import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.zhouyp.justdid.domain.model.AppConfig
import com.zhouyp.justdid.domain.model.FetchIndexResult
import com.zhouyp.justdid.domain.model.FetchResult
import com.zhouyp.justdid.domain.repository.ConfigRepository
import com.zhouyp.justdid.domain.repository.ConnectionRepository
import com.zhouyp.justdid.domain.repository.DailyReportRepository
import com.zhouyp.justdid.domain.repository.PrivacyConsentRepository
import com.zhouyp.justdid.domain.repository.SettingsRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.YearMonth
import javax.inject.Inject

enum class CalendarMode { CLEAR, FETCH }

data class SettingsUiState(
    val isConnected: Boolean = false,
    val mode: CalendarMode = CalendarMode.FETCH,
    val selectedDates: Set<LocalDate> = emptySet(),
    val currentMonth: YearMonth = YearMonth.now(),
    val cacheUsedBytes: Long = 0L,
    val cacheTotalBytes: Long = AppConfig.DEFAULT.cacheTotalBytes,
    val showDropdownMenu: Boolean = false,
    val isFetching: Boolean = false,
    val isClearing: Boolean = false,
    val reportStatus: Map<LocalDate, Int> = emptyMap()
)

sealed interface SettingsUiEvent {
    data class Toast(val message: String) : SettingsUiEvent
}

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val settingsRepository: SettingsRepository,
    private val connectionRepository: ConnectionRepository,
    private val dailyReportRepository: DailyReportRepository,
    private val configRepository: ConfigRepository,
    private val privacyConsentRepository: PrivacyConsentRepository
) : ViewModel(), DefaultLifecycleObserver {

    private val _uiState = MutableStateFlow(SettingsUiState(isConnected = connectionRepository.isConnected.value))
    val uiState: StateFlow<SettingsUiState> = _uiState

    private val _settingsUiEvents = MutableSharedFlow<SettingsUiEvent>()
    val settingsUiEvents: SharedFlow<SettingsUiEvent> = _settingsUiEvents

    init {
        viewModelScope.launch(Dispatchers.IO) {
            connectionRepository.isConnected.collect { connected ->
                _uiState.update { it.copy(isConnected = connected) }
            }
        }
        viewModelScope.launch(Dispatchers.IO) {
            dailyReportRepository.cacheUsage.collect { usage ->
                _uiState.update { it.copy(cacheUsedBytes = usage) }
            }
        }
        viewModelScope.launch(Dispatchers.IO) {
            val total = configRepository.getConfig().cacheTotalBytes
            _uiState.update { it.copy(cacheTotalBytes = total) }
        }
    }

    override fun onStart(owner: LifecycleOwner) {
        loadReportStatus()
    }

    fun refreshCacheUsage() {
        viewModelScope.launch(Dispatchers.IO) {
            dailyReportRepository.refreshCacheUsage()
        }
    }

    private fun loadReportStatus() {
        viewModelScope.launch(Dispatchers.IO) {
            val status = dailyReportRepository.getReportStatus()
            _uiState.update { it.copy(reportStatus = status) }
        }
    }

    fun connectToMaster(url: String) {
        viewModelScope.launch(Dispatchers.IO) {
            connectionRepository.connectToMaster(url)
        }
    }

    fun toggleMode(mode: CalendarMode) {
        _uiState.update { it.copy(mode = mode) }
    }

    fun selectDate(date: LocalDate) {
        _uiState.update { state ->
            val current = state.selectedDates
            val updated = if (date in current) current - date else current + date
            state.copy(selectedDates = updated)
        }
    }

    fun navigateMonth(direction: Int) {
        _uiState.update { it.copy(currentMonth = it.currentMonth.plusMonths(direction.toLong())) }
    }

    fun goToCurrentMonth() {
        _uiState.update { it.copy(currentMonth = YearMonth.now()) }
    }

    fun clearSelection() {
        _uiState.update { it.copy(selectedDates = emptySet()) }
    }

    fun toggleDropdownMenu(show: Boolean) {
        _uiState.update { it.copy(showDropdownMenu = show) }
    }

    fun withdrawPrivacyConsent() {
        connectionRepository.stopPolling()
        viewModelScope.launch(Dispatchers.IO) {
            privacyConsentRepository.withdrawConsent()
        }
    }

    fun fetchSelected() {
        if (_uiState.value.isFetching) return
        val dates = _uiState.value.selectedDates.sorted()
        if (dates.isEmpty()) {
            viewModelScope.launch {
                _settingsUiEvents.emit(SettingsUiEvent.Toast("请先选择日期"))
            }
            return
        }

        _uiState.update { it.copy(isFetching = true) }
        viewModelScope.launch(Dispatchers.IO) {
            try {
                when (val indexResult = dailyReportRepository.fetchIndex(dates)) {
                    is FetchIndexResult.Success -> {
                        when (val fetchResult = dailyReportRepository.fetch(indexResult.existingDates)) {
                            FetchResult.Success -> {
                                _settingsUiEvents.emit(SettingsUiEvent.Toast("拉取成功"))
                                _uiState.update { it.copy(selectedDates = emptySet()) }
                                loadReportStatus()
                            }
                            FetchResult.NotFound ->
                                _settingsUiEvents.emit(SettingsUiEvent.Toast("无文件"))
                            is FetchResult.Error ->
                                _settingsUiEvents.emit(SettingsUiEvent.Toast(fetchResult.message))
                        }
                    }
                    FetchIndexResult.NotFound ->
                        _settingsUiEvents.emit(SettingsUiEvent.Toast("无文件"))
                    is FetchIndexResult.Error ->
                        _settingsUiEvents.emit(SettingsUiEvent.Toast(indexResult.message))
                }
            } finally {
                _uiState.update { it.copy(isFetching = false) }
            }
        }
    }

    fun clearSelected() {
        if (_uiState.value.isClearing) return
        val dates = _uiState.value.selectedDates.sorted()
        if (dates.isEmpty()) {
            viewModelScope.launch {
                _settingsUiEvents.emit(SettingsUiEvent.Toast("请先选择日期"))
            }
            return
        }

        _uiState.update { it.copy(isClearing = true) }
        viewModelScope.launch(Dispatchers.IO) {
            try {
                dailyReportRepository.clear(dates)
                _settingsUiEvents.emit(SettingsUiEvent.Toast("清理成功"))
                _uiState.update { it.copy(selectedDates = emptySet()) }
                loadReportStatus()
            } finally {
                _uiState.update { it.copy(isClearing = false) }
            }
        }
    }

    fun clearBefore(cutoff: LocalDate) {
        if (_uiState.value.isClearing) return
        _uiState.update { it.copy(isClearing = true) }
        viewModelScope.launch(Dispatchers.IO) {
            try {
                dailyReportRepository.clearBefore(cutoff)
                _settingsUiEvents.emit(SettingsUiEvent.Toast("清理成功"))
                loadReportStatus()
            } finally {
                _uiState.update { it.copy(isClearing = false) }
            }
        }
    }

    fun toggleSelectAllInMonth() {
        _uiState.update { current ->
            val month = current.currentMonth
            val today = LocalDate.now()
            val allDatesInMonth = (1..month.lengthOfMonth())
                .map { month.atDay(it) }
                .filter { !it.isAfter(today) }
                .toSet()
            val selectedInMonth = current.selectedDates intersect allDatesInMonth

            val updated = if (selectedInMonth.size == allDatesInMonth.size) {
                // 全选状态 → 取消全部
                current.selectedDates - allDatesInMonth
            } else {
                // 未选或部分选 → 全选
                current.selectedDates + allDatesInMonth
            }
            current.copy(selectedDates = updated)
        }
    }
}
