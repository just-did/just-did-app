package com.zhouyp.justdid.ui.settings

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckBox
import androidx.compose.material.icons.filled.IndeterminateCheckBox
import androidx.compose.material.icons.outlined.CheckBoxOutlineBlank
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavController
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import com.zhouyp.justdid.ui.navigation.Route
import com.zhouyp.justdid.ui.privacy.PrivacyPolicyDialog
import com.zhouyp.justdid.ui.qrcode.CustomScannerActivity
import java.time.LocalDate
import java.time.YearMonth

private sealed interface PendingClear {
    val message: String

    data object SelectedDates : PendingClear {
        override val message = "删除所选日期在这部手机上的日报缓存？电脑上的记录不会删除。"
    }

    data class TimeRange(val label: String, val cutoff: LocalDate) : PendingClear {
        override val message = "删除${label}前的本机日报缓存？电脑上的记录不会删除。"
    }
}

@Composable
fun SettingsScreen(
    navController: NavController,
    viewModel: SettingsViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsState()
    val scanLauncher = rememberLauncherForActivityResult(ScanContract()) { result ->
        result.contents?.takeIf { it.isNotEmpty() }?.let(viewModel::connectToMaster)
    }
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(viewModel) {
        viewModel.settingsUiEvents.collect { event ->
            when (event) {
                is SettingsUiEvent.Toast ->
                    Toast.makeText(context, event.message, Toast.LENGTH_SHORT).show()
            }
        }
    }
    DisposableEffect(viewModel, lifecycleOwner) {
        lifecycleOwner.lifecycle.addObserver(viewModel)
        onDispose { lifecycleOwner.lifecycle.removeObserver(viewModel) }
    }

    var pendingClearDialog by remember { mutableStateOf<PendingClear?>(null) }
    var showWithdrawDialog by remember { mutableStateOf(false) }
    var showPrivacyPolicy by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme

    Column(
        modifier = Modifier.fillMaxSize()
            .background(colors.background)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(22.dp)
    ) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { navController.popBackStack() }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                }
                Text("数据管理", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
            }
            Text("连接电脑、管理缓存，或把记录搬到新电脑。", style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
        }

        SettingsGroup("同步与迁移") {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Surface(
                    modifier = Modifier.size(8.dp),
                    shape = CircleShape,
                    color = if (uiState.isConnected) colors.primary else colors.outline
                ) {}
                Column(Modifier.weight(1f)) {
                    Text("电脑连接", style = MaterialTheme.typography.titleSmall)
                    Text(
                        if (uiState.isConnected) "已连接，可以获取日报" else "未连接，扫描电脑端连接码",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant
                    )
                }
                if (!uiState.isConnected) {
                    TextButton(onClick = {
                        scanLauncher.launch(ScanOptions().apply {
                            setCaptureActivity(CustomScannerActivity::class.java)
                            setDesiredBarcodeFormats(ScanOptions.QR_CODE)
                            setPrompt("扫描电脑端二维码以连接")
                            setBeepEnabled(false)
                            setOrientationLocked(true)
                        })
                    }) { Text("扫码连接") }
                }
            }
            HorizontalDivider(color = colors.outlineVariant)
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("数据迁移", style = MaterialTheme.typography.titleSmall)
                Text("用手机把旧电脑的记录转交给新电脑。", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                FilledTonalButton(
                    onClick = { navController.navigate(Route.Migration.route) },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("开始数据迁移") }
            }
        }

        SettingsGroup("本机存储") {
            val usedRatio = if (uiState.cacheTotalBytes > 0L) {
                (uiState.cacheUsedBytes.toDouble() / uiState.cacheTotalBytes).toFloat().coerceIn(0f, 1f)
            } else 0f
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("日报缓存", style = MaterialTheme.typography.titleSmall)
                    val used = android.text.format.Formatter.formatShortFileSize(context, uiState.cacheUsedBytes)
                    val total = android.text.format.Formatter.formatShortFileSize(context, uiState.cacheTotalBytes)
                    Text("已缓存 $used / 总空间 $total", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                }
                TextButton(onClick = viewModel::refreshCacheUsage) { Text("刷新") }
            }
            LinearProgressIndicator(progress = { usedRatio }, modifier = Modifier.fillMaxWidth())
            HorizontalDivider(color = colors.outlineVariant)

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CalendarModeButton("获取日报", CalendarMode.FETCH, uiState.mode, viewModel::toggleMode, Modifier.weight(1f))
                CalendarModeButton("清理缓存", CalendarMode.CLEAR, uiState.mode, viewModel::toggleMode, Modifier.weight(1f))
            }
            val isAtCurrentMonth = !uiState.currentMonth.isBefore(YearMonth.now())
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("${uiState.currentMonth.year}年${uiState.currentMonth.monthValue}月", modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                IconButton(onClick = { viewModel.navigateMonth(-1) }) { Text("‹", style = MaterialTheme.typography.titleLarge) }
                IconButton(onClick = { viewModel.navigateMonth(1) }, enabled = !isAtCurrentMonth) { Text("›", style = MaterialTheme.typography.titleLarge) }
                SelectAllCheckbox(uiState.currentMonth, uiState.selectedDates, viewModel::toggleSelectAllInMonth)
            }
            CalendarGrid(uiState.currentMonth, uiState.selectedDates, uiState.reportStatus, viewModel::selectDate)

            val buttonText = when (uiState.mode) {
                CalendarMode.CLEAR -> if (uiState.isClearing) "正在清理…" else "清理所选日期"
                CalendarMode.FETCH -> when {
                    uiState.isFetching -> "正在获取…"
                    !uiState.isConnected -> "获取日报（未连接）"
                    else -> "获取所选日报"
                }
            }
            Button(
                onClick = {
                    if (uiState.mode == CalendarMode.FETCH) viewModel.fetchSelected()
                    else if (uiState.selectedDates.isEmpty()) viewModel.clearSelected()
                    else pendingClearDialog = PendingClear.SelectedDates
                },
                enabled = when (uiState.mode) {
                    CalendarMode.CLEAR -> !uiState.isClearing
                    CalendarMode.FETCH -> uiState.isConnected && !uiState.isFetching
                },
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
            ) { Text(buttonText) }
            androidx.compose.foundation.layout.Box {
                TextButton(
                    onClick = { viewModel.toggleDropdownMenu(true) },
                    enabled = !uiState.isClearing
                ) { Text("按时间范围清理…") }
                DropdownMenu(
                    expanded = uiState.showDropdownMenu,
                    onDismissRequest = { viewModel.toggleDropdownMenu(false) }
                ) {
                    listOf(
                        "一周" to LocalDate.now().minusDays(7),
                        "一月" to LocalDate.now().minusMonths(1),
                        "一年" to LocalDate.now().minusYears(1)
                    ).forEach { (label, cutoff) ->
                        DropdownMenuItem(text = { Text("清理${label}前的缓存") }, onClick = {
                            viewModel.toggleDropdownMenu(false)
                            pendingClearDialog = PendingClear.TimeRange(label, cutoff)
                        })
                    }
                }
            }
        }

        SettingsGroup("隐私") {
            Text("查看数据如何使用，或管理已授予的同意。", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            TextButton(onClick = { showPrivacyPolicy = true }) { Text("隐私政策") }
            HorizontalDivider(color = colors.outlineVariant)
            TextButton(onClick = { showWithdrawDialog = true }) {
                Text("撤回隐私同意", color = colors.error)
            }
        }
    }

    pendingClearDialog?.let { pending ->
        AlertDialog(
            onDismissRequest = { pendingClearDialog = null },
            title = { Text("清理本机缓存？") },
            text = { Text(pending.message) },
            confirmButton = {
                TextButton(onClick = {
                    pendingClearDialog = null
                    when (pending) {
                        PendingClear.SelectedDates -> viewModel.clearSelected()
                        is PendingClear.TimeRange -> viewModel.clearBefore(pending.cutoff)
                    }
                }) { Text("确认清理", color = colors.error) }
            },
            dismissButton = { TextButton(onClick = { pendingClearDialog = null }) { Text("取消") } }
        )
    }
    if (showWithdrawDialog) {
        AlertDialog(
            onDismissRequest = { showWithdrawDialog = false },
            title = { Text("撤回隐私同意？") },
            text = { Text("撤回后将停用记录、同步等核心功能。现有记录、缓存日报和电脑连接地址不会自动删除。") },
            confirmButton = {
                TextButton(onClick = {
                    showWithdrawDialog = false
                    viewModel.withdrawPrivacyConsent()
                }) { Text("确认撤回", color = colors.error) }
            },
            dismissButton = { TextButton(onClick = { showWithdrawDialog = false }) { Text("取消") } }
        )
    }
    if (showPrivacyPolicy) PrivacyPolicyDialog(onDismiss = { showPrivacyPolicy = false })
}

@Composable
private fun SettingsGroup(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            title,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(horizontal = 2.dp)
        )
        Surface(modifier = Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(18.dp),
            border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                content()
            }
        }
    }
}

@Composable
private fun CalendarModeButton(
    label: String,
    mode: CalendarMode,
    current: CalendarMode,
    onSelect: (CalendarMode) -> Unit,
    modifier: Modifier = Modifier
) {
    if (mode == current) {
        FilledTonalButton(onClick = { onSelect(mode) }, modifier = modifier) { Text(label) }
    } else {
        OutlinedButton(onClick = { onSelect(mode) }, modifier = modifier) { Text(label) }
    }
}

@Composable
private fun SelectAllCheckbox(
    currentMonth: YearMonth,
    selectedDates: Set<LocalDate>,
    onToggle: () -> Unit
) {
    val allDates = (1..currentMonth.lengthOfMonth()).map(currentMonth::atDay).toSet()
    val selectedCount = selectedDates.count { it in allDates }
    val (icon, description) = when (selectedCount) {
        0 -> Icons.Outlined.CheckBoxOutlineBlank to "全选"
        allDates.size -> Icons.Filled.CheckBox to "取消全选"
        else -> Icons.Filled.IndeterminateCheckBox to "切换日期选择"
    }
    IconButton(onClick = onToggle) {
        Icon(icon, contentDescription = description, modifier = Modifier.size(20.dp))
    }
}
