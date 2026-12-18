package com.zhouyp.justdid.ui.home

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavController
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import com.zhouyp.justdid.domain.model.DisplayRow
import com.zhouyp.justdid.domain.model.RecordSource
import com.zhouyp.justdid.domain.model.UpdatedIndexEntry
import com.zhouyp.justdid.ui.navigation.Route
import com.zhouyp.justdid.ui.qrcode.CustomScannerActivity
import java.time.LocalDate
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.distinctUntilChanged

private data class DiscardPrompt(val batchId: String, val message: String)
private data class ScrollSnapshot(
    val index: Int,
    val scrolling: Boolean,
    val userDragging: Boolean,
    val date: LocalDate?
)

@Composable
fun HomeScreen(
    navController: NavController,
    viewModel: HomeViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsState()

    val scanLauncher = rememberLauncherForActivityResult(ScanContract()) { result ->
        val contents = result.contents
        if (!contents.isNullOrEmpty()) {
            viewModel.connectToMaster(contents)
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(viewModel, lifecycleOwner) {
        lifecycleOwner.lifecycle.addObserver(viewModel)
        onDispose { lifecycleOwner.lifecycle.removeObserver(viewModel) }
    }

    val context = LocalContext.current
    var successEntries by remember { mutableStateOf<List<UpdatedIndexEntry>?>(null) }
    var discardPrompt by remember { mutableStateOf<DiscardPrompt?>(null) }

    LaunchedEffect(viewModel) {
        viewModel.pushUiEvents.collect { event ->
            when (event) {
                is PushUiEvent.Toast ->
                    Toast.makeText(context, event.message, Toast.LENGTH_SHORT).show()
                is PushUiEvent.SuccessDialog -> successEntries = event.entries
                is PushUiEvent.DiscardDialog -> discardPrompt = DiscardPrompt(event.batchId, event.message)
            }
        }
    }

    val listState = rememberLazyListState()
    var userDragging by remember { mutableStateOf(false) }

    LaunchedEffect(listState.interactionSource) {
        listState.interactionSource.interactions.collect { interaction ->
            when (interaction) {
                is DragInteraction.Start -> userDragging = true
                is DragInteraction.Stop, is DragInteraction.Cancel -> userDragging = false
                else -> Unit
            }
        }
    }

    // 记录后（或当前阅读日期消失后）跳回今天（reverseLayout 下索引 0 即底部=今天）
    LaunchedEffect(uiState.scrollToTodayTick) {
        if (uiState.scrollToTodayTick > 0 && uiState.contentDates.isNotEmpty()) {
            listState.animateScrollToItem(0)
        }
    }

    // 滚动锚点上报（窗口缓存中心）；仅在用户滚动时触发，初始锚点由 ViewModel 定为今天；
    // 日期与索引在 snapshotFlow 内原子捕获；按视口行进方向预取前方相邻日期
    LaunchedEffect(listState) {
        var previousIndex: Int? = null
        snapshotFlow {
            val index = listState.firstVisibleItemIndex
            val scrolling = listState.isScrollInProgress
            ScrollSnapshot(
                index = index,
                scrolling = scrolling,
                userDragging = userDragging,
                date = uiState.displayRows.getOrNull(index)?.date
            )
        }
            .distinctUntilChanged()
            .collect { (index, scrolling, dragging, date) ->
                when {
                    scrolling -> {
                        date?.let { viewModel.onAnchorChanged(it) }
                        val prev = previousIndex
                        if (prev != null && index != prev) {
                            // 索引增大=向更早方向行进（预取更早），索引减小=向今天方向行进（预取更新）
                            val direction = if (index > prev) 1 else -1
                            if (dragging && direction == 1) {
                                viewModel.onHistoryNavigationStarted()
                            }
                            viewModel.prefetch(direction)
                        }
                        previousIndex = index
                    }
                    else -> {
                        // 滚动停止：仅淘汰不可见且超出窗口的日期，避免可见行被重建导致视口跳变
                        val visibleDates = listState.layoutInfo.visibleItemsInfo
                            .mapNotNull { info -> uiState.displayRows.getOrNull(info.index)?.date }
                            .toSet()
                        viewModel.evictWindow(visibleDates)
                    }
                }
            }
    }

    val colors = MaterialTheme.colorScheme
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .imePadding()
            .padding(horizontal = 14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = "刚刚做了什么",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                color = colors.onBackground,
                modifier = Modifier.weight(1f)
            )
            TextButton(onClick = { navController.navigate(Route.Settings.route) }) {
                Text("数据管理")
            }
        }

        Surface(
            shape = RoundedCornerShape(14.dp),
            color = colors.surfaceContainerLow,
            border = BorderStroke(1.dp, colors.outlineVariant)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = 10.dp, end = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (uiState.isConnected) "已连接电脑" else "未连接电脑",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (uiState.isConnected) colors.tertiary else colors.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                TextButton(
                    enabled = !uiState.isPushing,
                    onClick = {
                        scanLauncher.launch(ScanOptions().apply {
                            setCaptureActivity(CustomScannerActivity::class.java)
                            setDesiredBarcodeFormats(ScanOptions.QR_CODE)
                            setPrompt("扫描电脑端的同步二维码")
                            setBeepEnabled(false)
                            setOrientationLocked(true)
                        })
                    }
                ) { Text("扫码连接") }
                Button(
                    onClick = { viewModel.pushStaging() },
                    enabled = uiState.isConnected && !uiState.isPushing,
                    contentPadding = PaddingValues(horizontal = 12.dp)
                ) {
                    Text(if (uiState.isPushing) "推送中" else "推送")
                }
            }
        }

        // Keep the original reverse-layout and row keys so scroll/prefetch anchoring is unchanged.
        Surface(
            modifier = Modifier.fillMaxWidth().weight(1f),
            shape = RoundedCornerShape(16.dp),
            color = colors.surface,
            border = BorderStroke(1.dp, colors.outlineVariant)
        ) {
            LazyColumn(
                state = listState,
                reverseLayout = true,
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(uiState.displayRows, key = { it.key }) { row ->
                    when (row) {
                        is DisplayRow.DayHeader -> DayHeaderItem(row)
                        is DisplayRow.Placeholder ->
                            PlaceholderItem(
                                row = row,
                                showLoadingIndicator = uiState.historyLoadingIndicatorEnabled,
                                modifier = Modifier.fillParentMaxHeight()
                            )
                        is DisplayRow.TimeHeader -> TimeHeaderItem(row)
                        is DisplayRow.ContentLine -> ContentLineItem(row)
                    }
                }
            }
        }

        Surface(
            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
            shape = RoundedCornerShape(14.dp),
            color = colors.surface,
            border = BorderStroke(1.dp, colors.outlineVariant)
        ) {
            Column(Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "随手记录",
                        style = MaterialTheme.typography.titleSmall,
                        color = colors.primary,
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        onClick = { viewModel.record() },
                        enabled = uiState.inputText.isNotBlank(),
                        contentPadding = PaddingValues(horizontal = 14.dp)
                    ) { Text("记录") }
                }
                OutlinedTextField(
                    value = uiState.inputText,
                    onValueChange = viewModel::onInputTextChange,
                    modifier = Modifier.fillMaxWidth().semantics { contentDescription = "记录内容" },
                    placeholder = { Text("刚刚做了什么？") },
                    maxLines = 3,
                    shape = RoundedCornerShape(10.dp)
                )
            }
        }
    }

    successEntries?.let { entries ->
        val dates = entries.map { LocalDate.of(it.year, it.month, it.day) }
        AlertDialog(
            onDismissRequest = { successEntries = null },
            title = { Text("同步成功") },
            text = {
                Column {
                    Text("是否拉取更新后的日报？")
                    dates.forEach { date ->
                        Text(
                            text = date.toString(),
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        successEntries = null
                        viewModel.fetchDailyReports(dates)
                    }
                ) {
                    Text("拉取")
                }
            },
            dismissButton = {
                TextButton(onClick = { successEntries = null }) {
                    Text("不拉取")
                }
            }
        )
    }

    discardPrompt?.let { prompt ->
        AlertDialog(
            onDismissRequest = { discardPrompt = null },
            title = { Text("批数据错误") },
            text = { Text(prompt.message) },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.discardBatch(prompt.batchId)
                        discardPrompt = null
                    }
                ) {
                    Text("丢弃")
                }
            },
            dismissButton = {
                TextButton(onClick = { discardPrompt = null }) {
                    Text("保留")
                }
            }
        )
    }
}

@Composable
private fun DayHeaderItem(row: DisplayRow.DayHeader) {
    Column {
        Text(
            text = dayHeaderText(row.date),
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 10.dp)
        )
        if (row.isEmptyToday) {
            Text(
                text = "今天还没有记录",
                fontSize = 14.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp)
            )
        }
    }
}

@Composable
internal fun PlaceholderItem(
    row: DisplayRow.Placeholder,
    showLoadingIndicator: Boolean,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier) {
        Text(
            text = dayHeaderText(row.date),
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 10.dp)
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            contentAlignment = Alignment.Center
        ) {
            if (showLoadingIndicator) {
                CircularProgressIndicator(
                    modifier = Modifier
                        .size(24.dp)
                        .semantics { contentDescription = "正在加载历史日报" },
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun TimeHeaderItem(row: DisplayRow.TimeHeader) {
    val isStaging = row.source == RecordSource.STAGING
    val accent = MaterialTheme.colorScheme.primary
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.padding(top = 10.dp, end = 6.dp)
                .size(width = 4.dp, height = 10.dp)
                .background(MaterialTheme.colorScheme.primaryContainer, RoundedCornerShape(3.dp))
        )
        Text(
            text = row.time,
            fontSize = 14.sp,
            color = if (isStaging) accent else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 10.dp)
        )
        if (isStaging) {
            Text(
                text = "未同步",
                fontSize = 10.sp,
                color = accent,
                modifier = Modifier.padding(start = 4.dp, top = 8.dp)
            )
        }
    }
}

@Composable
private fun ContentLineItem(row: DisplayRow.ContentLine) {
    val isStaging = row.source == RecordSource.STAGING
    val accent = MaterialTheme.colorScheme.primary
    Text(
        text = row.text,
        fontSize = 16.sp,
        color = if (isStaging) accent else MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.padding(start = 10.dp, bottom = 5.dp)
    )
}

private fun dayHeaderText(date: LocalDate): String {
    val today = LocalDate.now()
    return when (date) {
        today -> "今天"
        today.minusDays(1) -> "昨天"
        else -> if (date.year == today.year) {
            "${date.monthValue}月${date.dayOfMonth}日"
        } else {
            "${date.year}年${date.monthValue}月${date.dayOfMonth}日"
        }
    }
}
