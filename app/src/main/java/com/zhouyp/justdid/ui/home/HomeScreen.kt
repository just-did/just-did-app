package com.zhouyp.justdid.ui.home

import android.widget.Toast
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.text.font.FontFamily
import kotlin.math.cos
import kotlin.math.sin
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.IconButton
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.scrollBy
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
import androidx.compose.foundation.layout.width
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
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.graphics.toArgb
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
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
import com.zhouyp.justdid.ui.theme.justDidTokens
import com.zhouyp.justdid.ui.theme.LocalThemeSession
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

private data class DiscardPrompt(val batchId: String, val message: String)
private data class ScrollSnapshot(
    val index: Int,
    val scrolling: Boolean,
    val date: LocalDate?,
    val jumping: Boolean
)

@Composable
fun HomeScreen(
    navController: NavController,
    viewModel: HomeViewModel = hiltViewModel(),
    singleDateMode: Boolean = false,
    renderer: (@Composable (HomeRenderScope) -> Unit)? = null,
    collapseTimeHeaders: Boolean = false,
    visualStyle: HomeVisualStyle? = null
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
                is PushUiEvent.Toast -> kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main.immediate) {
                    Toast.makeText(context, event.message, Toast.LENGTH_SHORT).show()
                }
                is PushUiEvent.SuccessDialog -> successEntries = event.entries
                is PushUiEvent.DiscardDialog -> discardPrompt = DiscardPrompt(event.batchId, event.message)
            }
        }
    }

    val listState = rememberLazyListState()
    var pickerDateIso by rememberSaveable { mutableStateOf<String?>(null) }
    val today = LocalDate.now()
    val availableDates = remember(uiState.contentDates, today, uiState.todayHasRecords) {
        selectableReportDates(uiState.contentDates, today, uiState.todayHasRecords)
    }
    val activeDate = uiState.anchorDate ?: today
    val dayTemplateRefs=LocalThemeSession.current?.prepared?.day?.refs
    val groupMode=visualStyle?.feed?.option("group_content","combine")
    val smallGroups = remember(uiState.displayRows, groupMode, collapseTimeHeaders) {
        if (groupMode=="combine" && collapseTimeHeaders) HomeContractAdapter.smallGroups(uiState.displayRows)
        else emptyMap()
    }
    val hiddenGroupKeys = remember(smallGroups) { smallGroups.values.flatMap { it.hiddenKeys }.toSet() }
    val visibleRows = remember(uiState.displayRows, singleDateMode, activeDate.takeIf { singleDateMode }, collapseTimeHeaders,hiddenGroupKeys) {
        HomeContractAdapter.visibleRows(uiState.displayRows, activeDate.takeIf { singleDateMode }, collapseTimeHeaders,hiddenGroupKeys)
    }
    val currentState = rememberUpdatedState(uiState)
    val currentRows = rememberUpdatedState(visibleRows)
    val dispatcher = TypedActionDispatcher(
        state = { currentState.value },
        handlers = HomeActionHandlers(
            scan = {
                scanLauncher.launch(ScanOptions().apply {
                    setCaptureActivity(CustomScannerActivity::class.java)
                    setDesiredBarcodeFormats(ScanOptions.QR_CODE)
                    setPrompt("扫描电脑端同步二维码")
                    setBeepEnabled(false)
                    setOrientationLocked(true)
                })
            },
            push = viewModel::pushStaging,
            manage = { navController.navigate(Route.Settings.route) },
            record = viewModel::record,
            today = viewModel::returnToToday,
            input = viewModel::onInputTextChange,
            openDay = { pickerDateIso = it.toString() },
            selectDate = viewModel::jumpToReport
        ),
        today = { today }
    )
    pickerDateIso?.let { date ->
        ReportDatePickerDialog(
            initialDate = LocalDate.parse(date),
            availableDates = availableDates,
            onSelect = { selected ->
                pickerDateIso = null
                dispatcher.dispatch(HomeAction.SelectDate(selected))
            },
            onReturnToToday = {
                pickerDateIso = null
                dispatcher.dispatch(HomeAction.Today)
            },
            onDismissRequest = { pickerDateIso = null }
        )
    }

    fun openingIndex(rows: List<DisplayRow>, date: LocalDate): Int {
        val header = rows.indexOfFirst { it is DisplayRow.DayHeader && it.date == date }
        if (header < 0) return -1
        return (header - 1 downTo 0).asSequence().takeWhile { rows[it].date == date }
            .firstOrNull { rows[it] is DisplayRow.ContentLine } ?: header
    }

    val jump = uiState.pendingReportJump
    val probeKey = if (collapseTimeHeaders && jump?.ready == true) {
        visibleRows.getOrNull(openingIndex(visibleRows, jump.date))?.key
    } else null
    var feedBounds by remember { mutableStateOf<Rect?>(null) }
    var probeBounds by remember(jump?.token, probeKey) { mutableStateOf<Rect?>(null) }
    suspend fun showDynamicOpening(date: LocalDate, verifyPhysical: Boolean):Boolean {
        // The layout can have consumed a preceding placeholder dataset. Re-resolve
        // the actual opening key after every frame/attempt; a matching item count
        // alone is not proof that the right key occupies the requested index.
        withTimeoutOrNull(2_000L) {
            snapshotFlow { listState.layoutInfo.totalItemsCount == currentRows.value.size }.first { it }
        }
        val key = currentRows.value.getOrNull(openingIndex(currentRows.value,date))?.key ?: return false
        suspend fun visible() = withTimeoutOrNull(1_500L) {
            snapshotFlow {
                val info=listState.layoutInfo
                val item=info.visibleItemsInfo.firstOrNull { it.key==key }
                val inList=item!=null&&item.size>0&&minOf(item.offset+item.size,info.viewportEndOffset)>
                    maxOf(item.offset,info.viewportStartOffset)
                val b=probeBounds;val v=feedBounds
                inList && (!verifyPhysical || (b!=null && v!=null && key==probeKey &&
                    minOf(b.right,v.right)>maxOf(b.left,v.left) &&
                    minOf(b.bottom,v.bottom)-maxOf(b.top,v.top)>=minOf(8f,b.height) && b.height>0f))
            }.first{it}
        } != null
        repeat(3){attempt->
            // A single-date feed should open at its visual top (the last
            // index in this reverse-layout list), not in the middle of a day.
            val index=if(singleDateMode) currentRows.value.indexOfFirst {
                it is DisplayRow.DayHeader && it.date==date
            } else currentRows.value.indexOfFirst{it.key==key}
            if(index<0)return false
            val extent=listState.layoutInfo.viewportEndOffset-listState.layoutInfo.viewportStartOffset
            val offset=if(!singleDateMode&&attempt==0) -(extent.coerceAtLeast(0)/3) else 0
            if(attempt==1) listState.requestScrollToItem(index,offset)
            else listState.scrollToItem(index,scrollOffset=offset)
            if(visible())return true
        }
        return false
    }
    // A week layout filters the same native list to the selected date. Re-align its
    // retained list index when crossing between filtered/unfiltered index spaces,
    // without resetting draft, ViewModel, or issuing another report request.
    val indexMode = Triple(singleDateMode,collapseTimeHeaders,groupMode)
    var alignedIndexMode by remember { mutableStateOf(indexMode) }
    // Navigation can dispose HOME while its ViewModel retains a historical date.
    // Re-entering the destination creates a new list (or restores old indices);
    // indices from a different template cannot be used to overwrite that date.
    val initialHistoryDate = remember(viewModel) {
        uiState.anchorDate?.takeIf { it != today }
    }
    var restoreHistoryPending by remember(viewModel) { mutableStateOf(initialHistoryDate != null) }
    var todayAutoScrolling by remember { mutableStateOf(false) }
    var holdSelectedOpening by remember { mutableStateOf(false) }
    LaunchedEffect(indexMode) {
        val restoring = collapseTimeHeaders && restoreHistoryPending
        if (!restoring && alignedIndexMode == indexMode) return@LaunchedEffect
        holdSelectedOpening = false
        try {
            if (currentState.value.pendingReportJump == null) {
                val anchor = if (restoring) initialHistoryDate ?: today else currentState.value.anchorDate ?: today
                if (collapseTimeHeaders) {
                    withTimeoutOrNull(6_000L) {
                        snapshotFlow {
                            val state = currentState.value
                            state.pendingReportJump != null || state.anchorDate != anchor ||
                                (state.displays.containsKey(anchor) &&
                                    currentRows.value.any { it is DisplayRow.DayHeader && it.date == anchor })
                        }.first { it }
                        // A genuine newer date action always supersedes restoration.
                        if (currentState.value.pendingReportJump == null &&
                            (currentState.value.anchorDate ?: today) == anchor) {
                            holdSelectedOpening = showDynamicOpening(anchor, verifyPhysical = false) && anchor != today
                        }
                    }
                } else {
                    val index = currentRows.value.indexOfFirst { it.date == anchor && it is DisplayRow.DayHeader }
                    if (index >= 0) {
                        withTimeoutOrNull(1_000L) {
                            snapshotFlow { listState.layoutInfo.totalItemsCount }.first { it > index }
                            listState.scrollToItem(index)
                        }
                    }
                }
            }
        } finally {
            alignedIndexMode = indexMode
            if (collapseTimeHeaders) restoreHistoryPending = false
        }
    }

    LaunchedEffect(jump, indexMode) {
        if (jump?.ready != true) return@LaunchedEffect
        if (collapseTimeHeaders) {
            holdSelectedOpening=true
            val positioned=withTimeoutOrNull(8_000L) { showDynamicOpening(jump.date, verifyPhysical = true) }==true
            if(!positioned){
                holdSelectedOpening=false
                viewModel.failReportJump(jump.token)
                return@LaunchedEffect
            }
        } else {
            val deadline = 1_500L
            val jumpKey = DisplayRow.DayHeader(jump.date).key
            // 反向列表的项索引会在加载正文后变化，始终用当前日期行的稳定键定位。
            withTimeoutOrNull(deadline) {
                repeat(3) {
                    val index = visibleRows.indexOfFirst { row ->
                        row is DisplayRow.DayHeader && row.key == jumpKey
                    }
                    if (index < 0) return@withTimeoutOrNull
                    listState.scrollToItem(index)
                    val header = withTimeoutOrNull(300L) {
                        snapshotFlow { listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == jumpKey } }
                            .filterNotNull().first()
                    } ?: return@repeat
                    val layout = listState.layoutInfo
                    val rows = visibleRows
                    val currentHeader = rows.indexOfFirst { it is DisplayRow.DayHeader && it.key == jumpKey }
                    if (currentHeader < 0) return@repeat
                    val openingKey = (currentHeader - 1 downTo 0).asSequence().map(rows::get)
                        .takeWhile { it.date == jump.date }
                        .firstOrNull { it is DisplayRow.ContentLine }?.key
                    // 最早的日报在列表边界可能已经正常贴顶，不要把可见的正文再次滚走。
                    if (layout.visibleItemsInfo.none { it.key == openingKey }) {
                        val delta = reverseReportJumpDelta(layout.viewportEndOffset, header.offset, header.size)
                        if (delta != 0f) listState.scrollBy(delta)
                    }
                    return@withTimeoutOrNull
                }
            }
        }
        viewModel.finishReportJump(jump.token)
    }

    LaunchedEffect(listState.interactionSource, singleDateMode) {
        listState.interactionSource.interactions.collect { interaction ->
            when (interaction) {
                is DragInteraction.Start -> {
                    holdSelectedOpening=false
                    if (!singleDateMode && currentState.value.pendingReportJump != null) viewModel.cancelReportJump()
                }
                else -> Unit
            }
        }
    }

    // 记录后（或当前阅读日期消失后）跳回今天（reverseLayout 下索引 0 即底部=今天）
    // A tick is an event, not permanent state to replay on every remount.
    // On a freshly composed destination, the ViewModel's current tick is already
    // consumed; the authoritative historical anchor must not be changed to today.
    var consumedTodayTick by rememberSaveable { mutableStateOf(uiState.scrollToTodayTick) }
    LaunchedEffect(uiState.scrollToTodayTick) {
        val state = currentState.value
        val tick = state.scrollToTodayTick
        if (tick == consumedTodayTick) return@LaunchedEffect
        consumedTodayTick = tick
        if (tick > 0 && (state.anchorDate ?: today) == today &&
            state.pendingReportJump == null && state.contentDates.isNotEmpty()) {
            holdSelectedOpening=false
            todayAutoScrolling = true
            try {
                listState.animateScrollToItem(0)
            } finally {
                todayAutoScrolling = false
            }
        }
    }

    // 滚动锚点上报（窗口缓存中心）；仅在用户滚动时触发，初始锚点由 ViewModel 定为今天；
    // 日期与索引在 snapshotFlow 内原子捕获；按视口行进方向预取前方相邻日期
    LaunchedEffect(listState, indexMode, activeDate.takeIf { singleDateMode }) {
        var previousIndex: Int? = null
        snapshotFlow {
            val index = listState.firstVisibleItemIndex
            val scrolling = listState.isScrollInProgress
            ScrollSnapshot(
                index = index,
                scrolling = scrolling,
                date = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == index }?.let { item -> (currentRows.value.getOrNull(item.index)?.takeIf { it.key == item.key } ?: currentRows.value.firstOrNull { it.key == item.key })?.date },
                jumping = currentState.value.pendingReportJump != null || alignedIndexMode != indexMode ||
                    (collapseTimeHeaders && restoreHistoryPending) || todayAutoScrolling
            )
        }
            .distinctUntilChanged()
            .collect { (index, scrolling, date, jumping) ->
                when {
                    jumping -> previousIndex = index
                    scrolling -> {
                        holdSelectedOpening=false
                        if (!singleDateMode) date?.let { viewModel.onAnchorChanged(it) }
                        val prev = previousIndex
                        if (!singleDateMode && prev != null && index != prev) {
                            // 索引增大=向更早方向行进（预取更早），索引减小=向今天方向行进（预取更新）
                            val direction = if (index > prev) 1 else -1
                            viewModel.prefetch(direction)
                        }
                        previousIndex = index
                    }
                    else -> {
                        // 滚动停止：仅淘汰不可见且超出窗口的日期，避免可见行被重建导致视口跳变
                        val visibleDates = listState.layoutInfo.visibleItemsInfo
                            .mapNotNull { info -> (currentRows.value.getOrNull(info.index)?.takeIf { it.key == info.key } ?: currentRows.value.firstOrNull { it.key == info.key })?.date }
                            .toSet()
                        viewModel.evictWindow(visibleDates)
                    }
                }
            }
    }

    // The real visible placeholder set, not a per-anchor historical quota.
    // A completed/failed/canceled read changes the snapshot and releases a slot.
    // Failed dates are not automatically retried; the native row exposes Retry.
    LaunchedEffect(listState, indexMode) {
        snapshotFlow {
            val state = currentState.value
            if(state.historyRefreshing || state.pendingReportJump != null || restoreHistoryPending ||
                todayAutoScrolling || holdSelectedOpening || listState.isScrollInProgress) emptyList()
            else {
                val remaining = (HomeViewModel.HISTORY_PARALLELISM -
                    state.historyLoads.values.count { it == HistoryLoadStatus.LOADING }).coerceAtLeast(0)
                val info = listState.layoutInfo
                val rows = currentRows.value
                info.visibleItemsInfo.asSequence().filter {
                    it.size > 0 && minOf(it.offset + it.size, info.viewportEndOffset) >
                        maxOf(it.offset, info.viewportStartOffset)
                }.mapNotNull { item -> (rows.getOrNull(item.index)?.takeIf { it.key == item.key } ?: rows.firstOrNull { it.key == item.key }) as? DisplayRow.Placeholder }
                    .map { it.date }.distinct()
                    .filter { it in state.contentDates && it !in state.displays && it !in state.historyLoads }
                    .take(remaining).toList()
            }
        }.distinctUntilChanged().collect { dates -> dates.forEach(viewModel::loadDisplay) }
    }
    val colors = MaterialTheme.colorScheme
    val semantic = justDidTokens()
    val typography = MaterialTheme.typography
    fun roleSp(value: Float, fallback: Int) = if(value.isFinite() && value > 0f) value.toInt().coerceAtLeast(1) else fallback
    val style = remember(colors, typography) { HomeStyle(
        bodyFontSp = roleSp(typography.bodyMedium.fontSize.value, 16),
        titleSmallSp = roleSp(typography.titleSmall.fontSize.value, 14),
        labelSp = roleSp(typography.labelMedium.fontSize.value, 12),
        surface = "#%08X".format(colors.surface.toArgb()),
        onSurface = "#%08X".format(colors.onSurface.toArgb()),
        statusColor = "#%08X".format(semantic.pending.toArgb()),
        primary = "#%08X".format(colors.primary.toArgb()),
        onPrimary = "#%08X".format(colors.onPrimary.toArgb()),
        background = "#%08X".format(colors.background.toArgb()),
        onBackground = "#%08X".format(colors.onBackground.toArgb()),
        surfaceVariant = "#%08X".format(colors.surfaceVariant.toArgb()),
        onSurfaceVariant = "#%08X".format(colors.onSurfaceVariant.toArgb()),
        outline = "#%08X".format(colors.outline.toArgb()),
        secondary = "#%08X".format(colors.secondary.toArgb()),
        onSecondary = "#%08X".format(colors.onSecondary.toArgb()),
        pending = "#%08X".format(semantic.pending.toArgb())
    )
    }
    val projectedRows = remember(uiState.displayRows, uiState.displays, today,smallGroups) {
        HomeContractAdapter.projectRows(uiState, today,smallGroups)
    }
    val presentation = remember(uiState, today, style, projectedRows) {
        HomeContractAdapter.project(uiState, today, style, projectedRows)
    }
    val projections = remember(presentation.rows) { presentation.rows.associateBy { it.key } }
    val topbar: @Composable (Modifier) -> Unit = { modifier ->
      if (renderer != null && visualStyle != null) {
        StyledTopbar(modifier,visualStyle.topbar,presentation,dispatcher)
      } else if (renderer != null) {
        Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("刚刚做了什么", modifier = Modifier.weight(1f), fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold, color = colors.onBackground,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            CompactAction("scan", if (presentation.connected) "重新扫码" else "扫码连接",
                enabled = !presentation.pushing, connected = presentation.connected) {
                dispatcher.dispatch(HomeAction.Scan)
            }
            if (presentation.connected) {
                CompactAction("push", if(presentation.pushing) "推送中" else "推送",
                    enabled = presentation.canPush) { dispatcher.dispatch(HomeAction.Push) }
            } else Box(Modifier.size(48.dp))
            CompactAction("calendar", "日历") { dispatcher.dispatch(HomeAction.Calendar) }
            CompactAction("manage", "数据管理") { dispatcher.dispatch(HomeAction.Manage) }
        }
      } else Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
            TextButton(onClick = { dispatcher.dispatch(HomeAction.Manage) }) {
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
                    text = if (presentation.connected) "已连接电脑" else "未连接电脑",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (presentation.connected) semantic.successForeground else colors.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                TextButton(
                    enabled = !presentation.pushing,
                    onClick = { dispatcher.dispatch(HomeAction.Scan) }
                ) { Text("扫码连接") }
                Button(
                    onClick = { dispatcher.dispatch(HomeAction.Push) },
                    enabled = presentation.canPush,
                    contentPadding = PaddingValues(horizontal = 12.dp)
                ) {
                    Text(if (presentation.pushing) "推送中" else "推送")
                }
            }
        }

      }
    }
    val activeThemeKey = LocalThemeSession.current?.prepared?.snapshot?.key
    val feed: @Composable (Modifier, HomeRowRenderer?, Boolean) -> Unit = { modifier, rowRenderer, _ ->
        // Keep the original reverse-layout and row keys so scroll/prefetch anchoring is unchanged.
        val f = visualStyle?.feed
        var swipeFeedback by remember(singleDateMode,activeDate,activeThemeKey) {
            mutableStateOf<WeekReportSwipeDirection?>(null)
        }
        val weekSwipe = if(singleDateMode) Modifier.testTag("week-report-feed").weekReportBoundarySwipe(
            listState=listState,
            gestureKey=Triple(activeDate,availableDates,activeThemeKey),
            ready={
                val state=currentState.value
                state.pendingReportJump==null && !state.historyRefreshing &&
                    state.historyLoads[activeDate]!=HistoryLoadStatus.LOADING &&
                    !restoreHistoryPending && !todayAutoScrolling && alignedIndexMode==indexMode &&
                    (state.anchorDate?:today)==activeDate
            },
            onFeedback={swipeFeedback=it},
            onSwitch={direction->
                val state=currentState.value
                val selected=state.anchorDate?:today
                val target=adjacentWeekReportDate(selected,direction,
                    selectableReportDates(state.contentDates,today,state.todayHasRecords))
                if(target==null) {
                    Toast.makeText(context,if(direction==WeekReportSwipeDirection.EARLIER)
                        "没有更早的日报" else "没有更新的日报",Toast.LENGTH_SHORT).show()
                } else if(dispatcher.dispatch(HomeAction.SelectDate(target))!=HomeActionResult.Accepted) {
                    Toast.makeText(context,"暂时无法切换日报",Toast.LENGTH_SHORT).show()
                }
            }
        ) else Modifier
        Surface(
            modifier = modifier.fillMaxWidth(),
            shape = if(f==null) RoundedCornerShape(16.dp) else visualShape(f,"radius","shape",0),
            color = if(f==null) colors.surface else Color.Transparent,
            border = if(f==null) BorderStroke(1.dp, colors.outlineVariant) else null
        ) {
            val backdrop = if(f==null) Modifier else Modifier.visualFrame(f,colors.background,0,grid=true)
            val gap = f?.number("entry_spacing",0) ?: 0
            Box(Modifier.fillMaxSize()) {
            LazyColumn(
                state = listState,
                reverseLayout = true,
                // A selected day owns the list while its opening is located;
                // repeated gestures cannot cancel that pending date transition.
                userScrollEnabled = !singleDateMode || jump == null,
                contentPadding = PaddingValues(horizontal = (f?.number("padding_horizontal",0) ?: 14).dp,
                    vertical = (f?.number("padding_vertical",0) ?: 8).dp),
                verticalArrangement = if(f==null) Arrangement.Bottom else Arrangement.spacedBy(gap.dp,
                    if(f.flag("align_short_top",true)) Alignment.Top else Alignment.Bottom),
                modifier = Modifier.fillMaxSize().then(backdrop).then(weekSwipe).then(
                    if (collapseTimeHeaders) Modifier.onGloballyPositioned { feedBounds = it.boundsInWindow() }
                    else Modifier
                )
            ) {
                items(visibleRows, key = { it.key }) { row ->
                    val projection = projections[row.key]
                    if (row is DisplayRow.Placeholder) {
                        PlaceholderItem(row, uiState.historyLoads[row.date], { viewModel.retryDisplay(row.date) },
                            if(f==null) Modifier.fillParentMaxHeight() else Modifier.heightIn(min=36.dp))
                    } else {
                        val renderBody: @Composable () -> Unit = {
                            if (rowRenderer != null && projection != null && row !is DisplayRow.Placeholder) {
                                rowRenderer(projection) {
                                    if (row is DisplayRow.DayHeader) dispatcher.dispatch(HomeAction.OpenDay(row.date))
                                }
                            } else when (row) {
                                is DisplayRow.DayHeader -> DayHeaderItem(
                                    row = row,
                                    projection = projection,
                                    onClick = { dispatcher.dispatch(HomeAction.OpenDay(row.date)) }
                                )
                                is DisplayRow.Placeholder -> Unit
                                is DisplayRow.TimeHeader -> TimeHeaderItem(row,projection)
                                is DisplayRow.ContentLine -> if (collapseTimeHeaders && projection != null)
                                    RenderNativeProjectedRow(projection) else ContentLineItem(row,projection)
                            }
                        }
                        val addYear=row is DisplayRow.DayHeader&&rowRenderer!=null&&
                            dayTemplateRefs?.let{needsHostYearBadge(row.date,today,it)}==true
                        val historicalEmpty=row is DisplayRow.DayHeader&&row.date!=today&&uiState.displays[row.date]?.groups?.isEmpty()==true
                        val renderRow:@Composable ()->Unit={
                            if(addYear||historicalEmpty)Column{
                                if(addYear)HostYearBadge(row.date)
                                renderBody()
                                if(historicalEmpty)HistoricalEmpty(row.date)
                            }else renderBody()
                        }
                        if (collapseTimeHeaders) {
                            // Keep a stable container for dynamic rows; only the requested
                            // opening row receives a physical-window position observer.
                            Box(Modifier.fillMaxWidth().then(
                                if(f!=null&&row is DisplayRow.ContentLine&&projection!=null)
                                    Modifier.entryRail(f,projection) else Modifier
                            ).then(
                                if (row.key == probeKey) Modifier.onGloballyPositioned {
                                    probeBounds = it.boundsInWindow()
                                } else Modifier
                            )) { renderRow() }
                        } else renderRow()
                    }
                }
            }
            if(singleDateMode) swipeFeedback?.let{direction->
                val target=adjacentWeekReportDate(activeDate,direction,availableDates)
                val label=when(direction) {
                    WeekReportSwipeDirection.EARLIER->if(target!=null) "松手查看更早的日报" else "没有更早的日报"
                    WeekReportSwipeDirection.LATER->if(target!=null) "松手查看较新的日报" else "没有更新的日报"
                }
                Surface(modifier=Modifier.align(Alignment.Center).testTag("week-report-swipe-feedback"),
                    color=colors.surface,contentColor=colors.onSurface,
                    border=BorderStroke(1.dp,colors.outlineVariant),shape=MaterialTheme.shapes.medium) {
                    Text(label,modifier=Modifier.padding(horizontal=16.dp,vertical=10.dp),
                        style=MaterialTheme.typography.labelMedium)
                }
            }
            if(f!=null) {
                val scrollThreshold=with(androidx.compose.ui.platform.LocalDensity.current){60.dp.toPx().toInt()}
                val showToday by remember(listState,activeDate,today,singleDateMode,scrollThreshold) {
                    derivedStateOf {
                        activeDate!=today || (!singleDateMode&&
                            (listState.firstVisibleItemIndex>0||listState.firstVisibleItemScrollOffset>=scrollThreshold))
                    }
                }
                if(showToday) {
                    val shape=RoundedCornerShape(f.number("today_button_radius",18).dp)
                    val bg=f.color("today_button_background",colors.surface)
                    val fg=f.color("today_button_foreground",colors.onSurface)
                    val edge=f.number("today_button_border_width",1)
                    Box(Modifier.align(if(f.option("today_button_align","center")=="end")Alignment.BottomEnd else Alignment.BottomCenter)
                        .padding(horizontal=12.dp,vertical=8.dp)
                        .heightIn(min=48.dp)
                        .clickable(role=Role.Button){dispatcher.dispatch(HomeAction.Today)}
                        .semantics{contentDescription="回到今天"}.testTag("home-return-today"),contentAlignment=Alignment.Center) {
                        Row(Modifier.clip(shape).background(bg)
                            .then(if(edge>0)Modifier.border(edge.dp,f.color("today_button_border_color",colors.outlineVariant),shape)else Modifier)
                            .padding(horizontal=14.dp,vertical=8.dp),verticalAlignment=Alignment.CenterVertically,
                            horizontalArrangement=Arrangement.spacedBy(5.dp)) {
                            Text("↓",color=fg,fontWeight=FontWeight.SemiBold)
                            Text("回到今天",color=fg,style=MaterialTheme.typography.labelLarge)
                        }
                    }
                }
            }
            }
        }

    }
    val composer: @Composable (Modifier) -> Unit = { modifier ->
        if(visualStyle!=null) {
            StyledComposer(modifier,visualStyle.composer,uiState.inputText,presentation.canRecord,dispatcher)
        } else Surface(
            modifier = modifier.fillMaxWidth().padding(bottom = 8.dp),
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
                        onClick = { dispatcher.dispatch(HomeAction.Record) },
                        modifier = Modifier.testTag("home-record"),
                        enabled = presentation.canRecord,
                        contentPadding = PaddingValues(horizontal = 14.dp)
                    ) { Text("记录") }
                }
                OutlinedTextField(
                    value = uiState.inputText,
                    onValueChange = { dispatcher.dispatch(HomeAction.Input(it)) },
                    modifier = Modifier.fillMaxWidth().testTag("home-compose-input").semantics { contentDescription = "记录内容" },
                    placeholder = { Text("刚刚做了什么？") },
                    maxLines = 3,
                    colors=OutlinedTextFieldDefaults.colors(focusedBorderColor=semantic.focus),
                    shape = RoundedCornerShape(10.dp)
                )
            }
        }
    }

    val week: @Composable (Modifier) -> Unit = { modifier ->
        if(visualStyle!=null) {
            StyledWeek(modifier,visualStyle.week,activeDate,today,availableDates,dispatcher)
        } else {
        val end = if(activeDate <= today && activeDate >= today.minusDays(6)) today else activeDate.plusDays(6).coerceAtMost(today)
        val dates = (6 downTo 0).map { end.minusDays(it.toLong()) }
        Row(modifier.fillMaxWidth().testTag("week-date-bar"), horizontalArrangement = Arrangement.SpaceEvenly) {
            dates.forEach { date ->
                val enabled = date == today || date in availableDates
                Box(Modifier.weight(1f).heightIn(min=48.dp).clickable(enabled=enabled, role=Role.Button) {
                    if (date == today) dispatcher.dispatch(HomeAction.Today)
                    else dispatcher.dispatch(HomeAction.SelectDate(date))
                }.semantics { contentDescription=date.toString() }, contentAlignment=Alignment.Center) {
                    Text(if(date == activeDate) "• ${date.dayOfMonth}" else date.dayOfMonth.toString(),
                        color=if(enabled) colors.onSurface else colors.onSurfaceVariant.copy(alpha=.5f))
                }
            }
        }
    }
        }
    val registry = ComponentRegistry(topbar, feed, composer, week)
    val scope = HomeRenderScope(presentation,registry,dispatcher::dispatchTemplate)
    Column(
        modifier = Modifier.fillMaxSize().background(colors.background)
            .windowInsetsPadding(WindowInsets.safeDrawing).imePadding()
            .padding(horizontal = if(visualStyle==null)14.dp else 0.dp),
        verticalArrangement = Arrangement.spacedBy(if(visualStyle==null)8.dp else 0.dp)
    ) {
        if (renderer == null) {
            registry.render(HomeSlot.TOPBAR)
            registry.render(HomeSlot.FEED, Modifier.weight(1f))
            registry.render(HomeSlot.COMPOSER)
        } else {
            renderer(scope)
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
private fun CompactAction(
    kind: String,
    label: String,
    enabled: Boolean = true,
    connected: Boolean = false,
    onClick: () -> Unit
) {
    val iconColor = if(enabled) MaterialTheme.colorScheme.onBackground else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha=.5f)
    val statusColor = MaterialTheme.colorScheme.primary
    IconButton(onClick = onClick, enabled = enabled,
        modifier=Modifier.size(48.dp).semantics { contentDescription=label }.testTag("home-action-$kind")) {
        HomeIcon(kind,iconColor,statusColor,connected,22,1.7f)

    }
}

private fun visualShape(style:HomeSlotVisual,radiusKey:String,shapeKey:String,default:Int):Shape {
    val r=style.number(radiusKey,default).dp
    return if(style.option(shapeKey,"rounded")=="cut") CutCornerShape(r) else RoundedCornerShape(r)
}

/** A shared bounded paint implementation; no theme-controlled drawing code runs. */
private fun Modifier.visualFrame(style:HomeSlotVisual, fallback:Color, defaultRadius:Int,
                                 grid:Boolean=false):Modifier {
    val shape=visualShape(style,"radius","shape",defaultRadius)
    val fill=style.color("background",fallback)
    val gradient=style.gradient.map{Color(it)}
    val edge=style.number("border_width",0)
    val borderColor=style.color("border_color",fill)
    val borderEdge=style.option("border_edge","all")
    return clip(shape).drawWithCache {
        val angle=style.number("gradient_angle",90)*Math.PI/180
        val dx=cos(angle).toFloat();val dy=sin(angle).toFloat()
        val extent=(kotlin.math.abs(dx)*size.width+kotlin.math.abs(dy)*size.height)/2
        val center=Offset(size.width/2,size.height/2)
        val brush=if(gradient.isEmpty())null else Brush.linearGradient(gradient,
            center-Offset(dx*extent,dy*extent),center+Offset(dx*extent,dy*extent))
        val gridColor=style.argb("grid_color")?.let{Color(it)}
        val spacing=style.number("grid_spacing",48).dp.toPx().coerceAtLeast(1f)
        val axes=style.option("grid_axes","both")
        val verticalColor=style.argb("grid_vertical_color")?.let{Color(it)}
        val verticalOffset=style.number("grid_vertical_offset",0).dp.toPx()
        onDrawBehind {
            if(brush==null)drawRect(fill) else drawRect(brush)
            if(edge>0&&(borderEdge=="top"||borderEdge=="bottom")) {
                val thickness=edge.dp.toPx()
                val y=if(borderEdge=="top")thickness/2 else size.height-thickness/2
                drawLine(borderColor,Offset(0f,y),Offset(size.width,y),thickness)
            }
            if(grid&&verticalColor!=null)drawLine(verticalColor,Offset(verticalOffset,0f),Offset(verticalOffset,size.height),1.dp.toPx())
            if(grid&&gridColor!=null) {
                if(axes=="x"||axes=="both") {
                    var x=spacing
                    while(x<size.width){drawLine(gridColor,Offset(x,0f),Offset(x,size.height),1f);x+=spacing}
                }
                if(axes=="y"||axes=="both") {
                    var y=spacing
                    while(y<size.height){drawLine(gridColor,Offset(0f,y),Offset(size.width,y),1f);y+=spacing}
                }
            }
        }
    }.then(if(edge>0&&borderEdge=="all")Modifier.border(edge.dp,borderColor,shape)else Modifier)
}

/** A bounded continuous rail inside real content rows only. Date headers and
 * placeholders never draw it; single-entry days show only their theme dot. */
private fun Modifier.entryRail(style:HomeSlotVisual,row:HomeRowProjection):Modifier {
    val paint=style.argb("entry_rail_color")?.let{Color(it)}
    val gridColor=style.argb("entry_grid_color")?.let{Color(it)}
    val railToBottom=style.option("entry_rail_end","anchor")=="bottom"
    val showRail=paint!=null&&(railToBottom||!(row.firstInDay&&row.lastInDay))
    if(!showRail&&gridColor==null)return this
    return drawWithCache {
        val x=style.number("entry_rail_offset",0).dp.toPx().coerceIn(0f,size.width)
        val anchor=style.number("entry_rail_anchor",12).dp.toPx().coerceIn(0f,size.height)
        val start=if(row.firstInDay)anchor else 0f
        val end=if(row.lastInDay&&!railToBottom)anchor else size.height
        val gridSpacing=style.number("entry_grid_spacing",28)
        val gridOffset=style.number("entry_grid_offset",gridSpacing).dp.toPx()
        val gridStep=gridSpacing.dp.toPx().coerceAtLeast(1f)
        onDrawBehind {
            if(gridColor!=null) {
                var y=gridOffset
                while(y<size.height){drawLine(gridColor,Offset(0f,y),Offset(size.width,y),1f);y+=gridStep}
            }
            if(showRail&&paint!=null&&end>start)drawLine(paint,Offset(x,start),Offset(x,end),1.dp.toPx())
        }
    }
}

private data class TopbarTitleFit(val font:Int,val leading:Int,val trailing:Int,val leadingGap:Int,val textWidthPx:Int)

@Composable
private fun StyledTopbar(modifier:Modifier,s:HomeSlotVisual,p:HomePresentation,d:TypedActionDispatcher) {
    val c=MaterialTheme.colorScheme
    val fg=s.color("foreground",c.onBackground)
    BoxWithConstraints(modifier.fillMaxWidth().visualFrame(s,c.background,0)) {
        val compact=maxWidth<350.dp
        // Preserve enough space for six Chinese title characters and four
        // 48dp real targets on narrow phones. Only decorative gutter shrinks.
        val hPadding=s.number("padding_horizontal",8).coerceAtMost(if(compact)12 else 24)
        Box(Modifier.fillMaxWidth().padding(horizontal=hPadding.dp,vertical=s.number("padding_vertical",2).dp)) {
        val enlarged=androidx.compose.ui.platform.LocalDensity.current.fontScale>1.3f
        val mode=s.option("layout","single")
        val split=mode=="split"||mode=="stacked"
        val subtitle=mode=="title_subtitle"
        val status=if(p.connected)"已连接电脑" else "未连接电脑"
        val statusText=s.color("status_foreground",fg)
        val connectedText=s.color("connected_foreground",statusText)
        val statusColor=if(p.connected)connectedText else statusText
        val dotColor=if(p.connected)s.color("status_connected_dot_color",connectedText)else s.color("status_dot_color",statusText)
        val statusLabel:@Composable (Modifier,Int)->Unit={m,defaultSize->
            Row(m,verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp)){
                Canvas(Modifier.size(6.dp)){drawCircle(dotColor)}
                Text(status,color=statusColor,fontSize=s.number("status_size",defaultSize).sp,maxLines=2)
            }
        }
        val assetDensity=androidx.compose.ui.platform.LocalDensity.current
        val leadTarget=with(assetDensity){s.number("leading_size",32).dp.roundToPx()}
        val endTarget=with(assetDensity){s.number("title_end_size",20).dp.roundToPx()}
        val image=rememberSampledThemeImage(s.leadingAsset,leadTarget,leadTarget)
        val titleEnd=rememberSampledThemeImage(s.titleEndAsset,endTarget,endTarget)
        val titleFont=when(s.option("title_font","sans-serif")){
            "serif"->FontFamily.Serif;"monospace"->FontFamily.Monospace;else->FontFamily.SansSerif
        }
        val title: @Composable (Modifier)->Unit = { m ->
            BoxWithConstraints(m) {
                val density=androidx.compose.ui.platform.LocalDensity.current
                val measurer=rememberTextMeasurer()
                val titleText="刚刚做了什么"
                val desired=s.number("title_size",20).coerceAtMost(if(compact&&!split)16 else 22)
                val fit=remember(maxWidth,density,measurer,desired,titleFont,compact,split,enlarged,s) {
                    fun measurement(sp:Int,width:Int?=null)=measurer.measure(AnnotatedString(titleText),
                        style=TextStyle(fontSize=sp.sp,fontFamily=titleFont,fontWeight=FontWeight.SemiBold),
                        softWrap=false,maxLines=1,overflow=TextOverflow.Clip,
                        constraints=if(width==null)androidx.compose.ui.unit.Constraints()
                            else androidx.compose.ui.unit.Constraints(maxWidth=width.coerceAtLeast(0)))
                    val available=with(density){maxWidth.roundToPx()}
                    fun px(n:Int)=with(density){n.dp.roundToPx()}
                    var lead=if(s.leadingAsset==null)0 else s.number("leading_size",32).coerceAtMost(if(compact&&!split)28 else 54)
                    var end=if(s.titleEndAsset==null)0 else s.number("title_end_size",20).coerceAtMost(if(compact&&!split)16 else 42)
                    var font=desired
                    var leadGap=if(lead>0)8 else 0
                    // Compose rounds each sibling's dp dimensions independently.
                    // Budget exactly the same rounding plus a small glyph fallback
                    // guard instead of rounding their sum (a 1px underestimate can
                    // turn a one-line CJK title into a visually clipped line).
                    fun remaining()=available-px(lead)-px(leadGap)-px(end)-px(if(end>0)2 else 0)
                    val guard=px(3).coerceAtLeast(2)
                    fun fits():Boolean {
                        val width=remaining()-guard
                        return width>0&&!measurement(font,width).hasVisualOverflow &&
                            measurement(font).size.width<=width
                    }
                    if(!enlarged) {
                        while(!fits()&&leadGap>2)leadGap--
                        while(!fits()&&(lead>12||end>10)) {
                            if(lead>12&&lead>=end)lead-- else if(end>10)end-- else lead--
                        }
                        while(!fits()&&font>14)font--
                        if(!fits()&&end>0)end=0
                        if(!fits()&&lead>0){lead=0;leadGap=0}
                    }
                    // Give the real Text the measured width, not another weighted
                    // intrinsic negotiation with the trailing decoration.
                    val textWidth=(measurement(font).size.width+guard).coerceAtMost(remaining().coerceAtLeast(0))
                    TopbarTitleFit(font,lead,end,leadGap,textWidth)
                }
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                    if(fit.leading>0) {
                        if(image!=null)Image(image,null,Modifier.size(fit.leading.dp)) else Box(Modifier.size(fit.leading.dp))
                        Box(Modifier.size(width=fit.leadingGap.dp,height=1.dp))
                    }
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment=Alignment.CenterVertically) {
                            Text(titleText,if(enlarged)Modifier.weight(1f,fill=false)
                                else Modifier.width(with(density){fit.textWidthPx.toDp()}),
                                color=s.color("title_color",fg),style=TextStyle(fontSize=fit.font.sp,fontFamily=titleFont,fontWeight=FontWeight.SemiBold),
                                maxLines=if(enlarged)Int.MAX_VALUE else 1,softWrap=enlarged,
                                overflow=TextOverflow.Clip)
                            if(fit.trailing>0){if(titleEnd!=null)Image(titleEnd,null,Modifier.padding(start=2.dp).size(fit.trailing.dp)) else Box(Modifier.padding(start=2.dp).size(fit.trailing.dp))}
                        }
                        if(subtitle)statusLabel(Modifier,11)
                    }
                }
            }
        }
        val connection: @Composable ()->Unit = {
            // One stable reservation per state, not a narrow scan action plus an
            // empty push cell. The offline button spans this area; online uses
            // a narrower real re-scan action and the real push action.
            val groupWidth=if(subtitle)if(p.connected)96 else 48 else if(compact&&!split)96 else 112
            val scanWidth=if(p.connected)groupWidth-48 else groupWidth
            Row(Modifier.size(groupWidth.dp,48.dp),verticalAlignment=Alignment.CenterVertically) {
                StyledTopbarAction(s,fg,"scan",if(p.connected)"重新扫码" else "扫码连接",!p.pushing,p.connected,
                    showLabel=!subtitle&&!enlarged&&s.flag("scan_label",true)&&s.option("scan_style","label")!="icon-only",
                    stacked=false,action=HomeAction.Scan,d=d,widthDp=scanWidth,
                    visualLabel=if(p.connected)"已连接" else "扫码连接")
                if(p.connected)StyledTopbarAction(s,fg,"push",if(p.pushing)"推送中" else "推送",p.canPush,false,false,false,HomeAction.Push,d,widthDp=48)
            }
        }
        val right: @Composable ()->Unit = {
            StyledTopbarAction(s,fg,"calendar","日历",true,false,false,false,HomeAction.Calendar,d)
            StyledTopbarAction(s,fg,"manage","数据管理",true,false,false,false,HomeAction.Manage,d)
        }
        if(split)Column(Modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {title(Modifier.weight(1f));right()}
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                statusLabel(Modifier.weight(1f),13)
                connection()
            }
        } else Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            title(Modifier.weight(1f));connection();right()
        }
        }
    }
}

@Composable
private fun StyledTopbarAction(s:HomeSlotVisual,fg:Color,kind:String,label:String,enabled:Boolean,connected:Boolean,
                             showLabel:Boolean,stacked:Boolean,action:HomeAction,d:TypedActionDispatcher,
                             widthDp:Int=48,visualLabel:String=label) {
    val c=MaterialTheme.colorScheme
    val role=if(connected&&kind=="scan")"connected" else kind
    val background=s.color("${role}_background",s.color("action_background",Color.Transparent))
    val color=s.color("${role}_foreground",s.color("action_foreground",fg))
    val shape=visualShape(s,"action_radius","action_shape",8)
    val border=s.number("${role}_border_width",s.number("action_border_width",0))
    val width=widthDp.dp
    val inner=Modifier.size(width,34.dp).padding(horizontal=2.dp).clip(shape).background(background)
        .then(if(border>0)Modifier.border(border.dp,s.color("${role}_border_color",s.color("action_border_color",color)),shape)else Modifier)
    Box(Modifier.size(width,48.dp).clickable(enabled=enabled,role=Role.Button){d.dispatch(action)}
        .semantics{contentDescription=label}.testTag("home-action-$kind"),contentAlignment=Alignment.Center) {
        val drawIcon: @Composable () -> Unit = {
            HomeIcon(kind,if(enabled)color else color.copy(alpha=.45f),c.primary,connected,
                if(showLabel)s.number("icon_size",18).coerceAtMost(if(widthDp<=48)14 else 18) else s.number("icon_size",22),
                s.number("icon_stroke",2).toFloat())
        }
        val drawLabel: @Composable ()->Unit = {
            if(showLabel)Text(visualLabel,
                color=if(enabled)color else color.copy(alpha=.45f),
                fontWeight=FontWeight.SemiBold,fontSize=if(widthDp<=48)9.sp else 12.sp,maxLines=1)
        }
        if(stacked)Column(inner,verticalArrangement=Arrangement.Center,horizontalAlignment=Alignment.CenterHorizontally) {
            drawIcon();drawLabel()
        } else Row(inner,verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.Center){
            drawIcon()
            if(showLabel&&widthDp>=64) Box(Modifier.size(3.dp))
            drawLabel()
        }
    }
}

@Composable
private fun StyledComposer(modifier:Modifier,s:HomeSlotVisual,value:String,enabled:Boolean,d:TypedActionDispatcher) {
    val c=MaterialTheme.colorScheme
    val fg=s.color("foreground",c.onSurface)
    val inputFg=s.color("input_foreground",fg)
    val inputBg=s.color("input_background",c.surface)
    val inputBorder=s.color("input_border_color",c.outline)
    val inputShape=visualShape(s,"input_radius","input_shape",12)
    val buttonShape=visualShape(s,"button_radius","button_shape",12)
    val inputStyle=s.option("input_style","outline")
    val mode=s.option("button_style","text")
    val bg=if(enabled)s.color("button_background",c.primary) else s.color("button_disabled_background",c.surfaceVariant)
    val buttonFg=if(enabled)s.color("button_foreground",c.onPrimary) else s.color("button_disabled_foreground",c.onSurfaceVariant)
    val buttonBorderWidth=if(enabled)s.number("button_border_width",0)else s.number("button_disabled_border_width",s.number("button_border_width",0))
    val buttonBorderColor=if(enabled)s.color("button_border_color",buttonFg)else s.color("button_disabled_border_color",s.color("button_border_color",buttonFg))
    Row(modifier.fillMaxWidth().visualFrame(s,c.surface,0)
        .padding(horizontal=s.number("padding_horizontal",12).dp,vertical=s.number("padding_vertical",10).dp),
        verticalAlignment=Alignment.Bottom,horizontalArrangement=Arrangement.spacedBy(s.number("gap",8).dp)) {
        val fieldFrame=Modifier.weight(1f).heightIn(min=s.number("input_height",48).dp)
            .clip(inputShape).background(inputBg)
            .then(if(inputStyle=="outline")Modifier.border(1.dp,inputBorder,inputShape) else Modifier)
            .then(if(inputStyle=="underline")Modifier.drawWithCache {
                onDrawBehind {drawLine(inputBorder,Offset(0f,size.height-1),Offset(size.width,size.height-1),1.dp.toPx())}
            } else Modifier)
        BasicTextField(value=value,onValueChange={d.dispatch(HomeAction.Input(it))},textStyle=MaterialTheme.typography.bodyMedium.copy(color=inputFg),
            cursorBrush=SolidColor(inputFg),modifier=fieldFrame.testTag("home-compose-input").semantics{contentDescription="记录内容"},
            maxLines=3,decorationBox={inner->
                Row(Modifier.fillMaxWidth().padding(horizontal=10.dp,vertical=11.dp),verticalAlignment=Alignment.CenterVertically) {
                    if(s.option("leading_icon","none")=="pen")Canvas(Modifier.size(20.dp).padding(end=3.dp)){
                        val w=size.width;val h=size.height;val stroke=1.25.dp.toPx()
                        val body=androidx.compose.ui.graphics.Path().apply{
                            moveTo(w*.25f,h*.72f);lineTo(w*.68f,h*.12f);lineTo(w*.88f,h*.28f)
                            lineTo(w*.43f,h*.84f);lineTo(w*.12f,h*.94f);close()
                        }
                        drawPath(body,inputFg,style=Stroke(stroke))
                        drawLine(inputFg,Offset(w*.58f,h*.26f),Offset(w*.75f,h*.42f),stroke)
                        drawLine(inputFg,Offset(w*.25f,h*.72f),Offset(w*.43f,h*.84f),stroke)
                        drawLine(inputFg,Offset(w*.12f,h*.94f),Offset(w*.52f,h*.94f),stroke)
                    }
                    Box(Modifier.weight(1f),contentAlignment=Alignment.CenterStart) {
                        if(value.isEmpty())Text(if(s.option("placeholder_variant","default")=="today_note")
                            "记下今天刚做的事..." else "刚刚做了什么？",style=MaterialTheme.typography.bodyMedium,color=inputFg.copy(alpha=.72f))
                        inner()
                    }
                }
            })
        Box(Modifier.size(width=s.number("button_width",if(mode=="send")48 else 68).dp,
            height=s.number("input_height",48).dp).clip(buttonShape)
            .then(if(enabled&&s.buttonGradient.isNotEmpty()) Modifier.drawWithCache {
                val angle=s.number("button_gradient_angle",90)*Math.PI/180
                val dx=cos(angle).toFloat();val dy=sin(angle).toFloat()
                val extent=(kotlin.math.abs(dx)*size.width+kotlin.math.abs(dy)*size.height)/2
                val center=Offset(size.width/2,size.height/2)
                val brush=Brush.linearGradient(s.buttonGradient.map{Color(it)},
                    center-Offset(dx*extent,dy*extent),center+Offset(dx*extent,dy*extent))
                onDrawBehind{drawRect(brush)}
            }else Modifier.background(bg))
            .then(if(buttonBorderWidth>0)Modifier.border(buttonBorderWidth.dp,buttonBorderColor,buttonShape)else Modifier)
            .clickable(enabled=enabled,role=Role.Button){d.dispatch(HomeAction.Record)}
            .semantics{contentDescription="记录"}.testTag("home-record"),contentAlignment=Alignment.Center) {
            if(mode=="send")Canvas(Modifier.size(23.dp)) {
                val path=androidx.compose.ui.graphics.Path().apply{
                    moveTo(size.width*.1f,size.height*.13f);lineTo(size.width*.93f,size.height*.5f)
                    lineTo(size.width*.1f,size.height*.87f);lineTo(size.width*.28f,size.height*.5f);close()
                }
                if(s.option("button_icon_style","filled")=="outline") {
                    drawPath(path,buttonFg,style=Stroke(1.6.dp.toPx()))
                    drawLine(buttonFg,Offset(size.width*.28f,size.height*.5f),Offset(size.width*.93f,size.height*.5f),1.3.dp.toPx())
                } else drawPath(path,buttonFg)
            } else Text("记录",color=buttonFg,fontWeight=FontWeight.SemiBold)
        }
    }
}

@Composable
private fun StyledWeek(modifier:Modifier,s:HomeSlotVisual,active:LocalDate,today:LocalDate,
                       available:Set<LocalDate>,d:TypedActionDispatcher) {
    val c=MaterialTheme.colorScheme
    val fg=s.color("foreground",c.onSurface)
    val selected=s.color("selected_background",c.primary)
    val selectedFg=s.color("selected_foreground",c.onPrimary)
    val indicator=s.color("indicator_color",c.primary)
    val initialEnd=if(active<=today&&active>=today.minusDays(6))today else active.plusDays(6).coerceAtMost(today)
    var end by remember{mutableStateOf(initialEnd)}
    var requestedWeek by remember{mutableStateOf<Pair<LocalDate,LocalDate>?>(null)}
    val context=LocalContext.current
    LaunchedEffect(active){
        if(active !in end.minusDays(6)..end){
            end=requestedWeek?.takeIf{it.second==active}?.first?:initialEnd
        }
        requestedWeek=null
    }
    fun navigateWeek(direction:Int){
        val target=weekNavigationTarget(end,active,direction,today,available)
        if(target==null){Toast.makeText(context,"该周暂无日报",Toast.LENGTH_SHORT).show();return}
        requestedWeek=target
        if(d.dispatch(if(target.second==today)HomeAction.Today else HomeAction.SelectDate(target.second))!=HomeActionResult.Accepted)
            requestedWeek=null
    }
    val dates=(6 downTo 0).map{end.minusDays(it.toLong())}
    val weekdays=listOf("一","二","三","四","五","六","日")
    val horizontal=s.number("padding_horizontal",6).dp
    val hasMonthBanner=s.monthBackgroundAsset!=null
    val innerHorizontal=if(hasMonthBanner)horizontal else 0.dp
    Column(modifier.fillMaxWidth().visualFrame(s,c.surface,0)
        .padding(horizontal=if(hasMonthBanner)0.dp else horizontal,vertical=s.number("padding_vertical",4).dp)
        .testTag("week-date-bar")) {
        val density=androidx.compose.ui.platform.LocalDensity.current
        val screenWidth=androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp.dp
        val monthImage=rememberSampledThemeImage(s.monthBackgroundAsset,
            with(density){screenWidth.roundToPx()},with(density){s.number("month_area_height",48).dp.roundToPx()})
        Box(Modifier.fillMaxWidth()) {
            if(monthImage!=null)Image(monthImage,null,Modifier.matchParentSize(),
                contentScale=androidx.compose.ui.layout.ContentScale.Crop)
            val startMonth=s.option("month_alignment","center")=="start"
            val monthTitle:@Composable (Modifier)->Unit={m->
                Row(m.heightIn(min=48.dp).clickable(role=Role.Button){d.dispatch(HomeAction.Calendar)}
                    .semantics{contentDescription="选择日期"},verticalAlignment=Alignment.CenterVertically,
                    horizontalArrangement=if(startMonth)Arrangement.Start else Arrangement.Center) {
                    Text("${end.year}年${end.monthValue}月",fontSize=s.number("month_size",18).sp,color=fg,fontWeight=FontWeight.SemiBold)
                    if(startMonth)Text(" ⌄",color=fg,fontSize=16.sp)
                }
            }
            val prior:@Composable ()->Unit={
                IconButton(onClick={navigateWeek(-1)},modifier=Modifier.size(48.dp).semantics{contentDescription="上一周"}){Text("‹",color=fg,fontSize=24.sp)}
            }
            val next:@Composable ()->Unit={
                IconButton(onClick={navigateWeek(1)},enabled=end<today,modifier=Modifier.size(48.dp).semantics{contentDescription="下一周"}){Text("›",color=fg,fontSize=24.sp)}
            }
            Row(Modifier.fillMaxWidth().padding(horizontal=innerHorizontal).heightIn(min=s.number("month_area_height",48).dp),verticalAlignment=Alignment.CenterVertically) {
                if(startMonth){monthTitle(Modifier.weight(1f));prior();next()}
                else {prior();monthTitle(Modifier.weight(1f));next()}
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal=innerHorizontal),horizontalArrangement=Arrangement.SpaceEvenly) {
            dates.forEach{date->
                val enabled=date==today||date in available;val isSelected=date==active
                val text=if(isSelected)selectedFg else fg
                Column(Modifier.weight(1f).heightIn(min=s.number("cell_height",56).dp).padding(1.dp)
                    .clip(RoundedCornerShape(s.number("cell_radius",14).dp))
                    .background(if(isSelected)selected else Color.Transparent)
                    .clickable(enabled=enabled,role=Role.Button){d.dispatch(if(date==today)HomeAction.Today else HomeAction.SelectDate(date))}
                    .semantics{contentDescription=date.toString()},verticalArrangement=Arrangement.Center,horizontalAlignment=Alignment.CenterHorizontally) {
                    Text(weekdays[date.dayOfWeek.value-1],color=text.copy(alpha=if(enabled)1f else s.number("disabled_date_alpha",45)/100f),fontSize=s.number("weekday_size",12).sp)
                    Text(date.dayOfMonth.toString(),color=text.copy(alpha=if(enabled)1f else s.number("disabled_date_alpha",45)/100f),
                        fontSize=18.sp,fontWeight=FontWeight.Bold)
                    Box(Modifier.size(4.dp).background(if(date in available)if(isSelected)selectedFg else indicator else Color.Transparent,RoundedCornerShape(2.dp)))
                }
            }
        }
        if(s.flag("show_swipe_hint",false)) {
            val earlier=available.any{it<active}
            val later=available.any{it>active}
            Row(Modifier.fillMaxWidth().padding(horizontal=innerHorizontal,vertical=5.dp),horizontalArrangement=Arrangement.Center,
                verticalAlignment=Alignment.CenterVertically) {
                Text("日报区 ",color=fg,fontSize=s.number("hint_size",12).sp)
                Text("↑ 上滑较新",color=fg.copy(alpha=if(later)1f else .55f),fontSize=s.number("hint_size",12).sp)
                Text("  ·  ",color=fg,fontSize=s.number("hint_size",12).sp)
                Text("↓ 下滑更早",color=fg.copy(alpha=if(earlier)1f else .55f),fontSize=s.number("hint_size",12).sp)
            }
        }
    }
}

@Composable
private fun HomeIcon(kind:String,iconColor:Color,statusColor:Color,connected:Boolean,iconSize:Int,stroke:Float) {
    Canvas(Modifier.size(iconSize.dp)) {
            val u = size.width / 22f
            fun line(x1: Float,y1: Float,x2: Float,y2: Float) =
                drawLine(iconColor,Offset(x1*u,y1*u),Offset(x2*u,y2*u),stroke*u)
            fun rect(x: Float,y: Float,w: Float,h: Float) =
                drawRect(iconColor,Offset(x*u,y*u),Size(w*u,h*u),style=Stroke(stroke*u))
            when(kind) {
                "scan" -> {
                    line(2f,7f,2f,2f);line(2f,2f,7f,2f);line(15f,2f,20f,2f);line(20f,2f,20f,7f)
                    line(2f,15f,2f,20f);line(2f,20f,7f,20f);line(15f,20f,20f,20f);line(20f,20f,20f,15f)
                    line(2f,11f,20f,11f)
                    if(connected) drawCircle(statusColor,2.9f*u,Offset(19f*u,3f*u))
                }
                "push" -> {
                    line(11f,3f,11f,15f);line(11f,3f,6f,8f);line(11f,3f,16f,8f)
                    line(2f,15f,2f,20f);line(2f,20f,20f,20f);line(20f,20f,20f,15f)
                }
                "calendar" -> {
                    drawRoundRect(iconColor,Offset(2f*u,4f*u),Size(18f*u,16f*u),
                        cornerRadius=androidx.compose.ui.geometry.CornerRadius(2.2f*u),style=Stroke(stroke*.78f*u))
                    line(2f,9f,20f,9f);line(7f,2f,7f,6f);line(15f,2f,15f,6f)
                    for(x in listOf(7f,11f,15f))for(y in listOf(13f,16f))drawCircle(iconColor,.75f*u,Offset(x*u,y*u))
                }
                "manage" -> {
                    val gear=androidx.compose.ui.graphics.Path()
                    for(i in 0 until 32) {
                        val angle=i*Math.PI/16-Math.PI/2
                        val radius=if(i%4==1||i%4==2)10f else 7.8f
                        val x=(11f+cos(angle).toFloat()*radius)*u
                        val y=(11f+sin(angle).toFloat()*radius)*u
                        if(i==0)gear.moveTo(x,y)else gear.lineTo(x,y)
                    }
                    gear.close()
                    drawPath(gear,iconColor,style=Stroke(stroke*.78f*u))
                    drawCircle(iconColor,3.2f*u,Offset(11f*u,11f*u),style=Stroke(stroke*.78f*u))
                }
            }
        }
}

/** Native single-row fallback for dynamic layout failures. Time and status remain visible
 * even if the standalone time header was omitted by the dynamic renderer. */
@Composable
fun RenderNativeProjectedRow(row: HomeRowProjection, onDayClick: () -> Unit = {}) {
    val colors = MaterialTheme.colorScheme
    val semantic = justDidTokens()
    val typography = MaterialTheme.typography
    val pending = row.source == RecordSource.STAGING.name
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp, horizontal = 6.dp)) {
        when(row.kind) {
            HomeRowKind.DAY_HEADER -> {
                Text(row.title, style=typography.titleSmall, color=colors.onSurface,
                    modifier=Modifier.fillMaxWidth().clickable(role=Role.Button,onClick=onDayClick)
                        .testTag("report-header-${row.date}"))
                if(row.isToday && !row.hasReport) {
                    Text("今天还没有记录", style=typography.bodyMedium,color=colors.onSurfaceVariant)
                }
            }
            HomeRowKind.PLACEHOLDER -> Text(row.title, style=typography.titleSmall,color=colors.onSurfaceVariant)
            HomeRowKind.TIME_HEADER, HomeRowKind.CONTENT_LINE -> {
                if(row.time.isNotBlank() || row.status.isNotBlank()) {
                    Row(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                        if(row.time.isNotBlank()) Text(row.time,style=typography.labelMedium,color=colors.onSurfaceVariant)
                        if(row.status.isNotBlank()) Text(row.status,style=typography.labelMedium,color=semantic.pendingForeground)
                    }
                }
                if(row.kind == HomeRowKind.CONTENT_LINE) {
                    Text(row.text,style=typography.bodyMedium,color=if(pending) semantic.pendingForeground else colors.onSurface)
                }
            }
        }
    }
}

@Composable
private fun DayHeaderItem(row: DisplayRow.DayHeader, projection: HomeRowProjection? = null, onClick: () -> Unit) {
    Column {
        Text(
            text = projection?.title ?: dayHeaderText(row.date),
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.fillMaxWidth()
                .testTag("report-header-${row.date}")
                .clickable(role = Role.Button, onClickLabel = "选择日报日期", onClick = onClick)
                .padding(top = 10.dp)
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
    loadStatus: HistoryLoadStatus?,
    onRetry: () -> Unit,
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
                .fillMaxWidth().heightIn(min=30.dp),
            contentAlignment = Alignment.Center
        ) {
            if (loadStatus == HistoryLoadStatus.LOADING) {
                CircularProgressIndicator(
                    modifier = Modifier
                        .size(24.dp)
                        .semantics { contentDescription = "正在加载历史日报" },
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else if(loadStatus == HistoryLoadStatus.FAILED) {
                TextButton(onClick=onRetry,modifier=Modifier.testTag("history-retry-${row.date}")){
                    Text("读取失败，点击重试",color=MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}

/** A full year is already in host jd_day_title for historical years or ISO jd_day_date.
 * Short month/day-only templates receive a neutral, accessible native year badge. */
internal fun needsHostYearBadge(date:LocalDate,today:LocalDate,refs:Set<String>):Boolean =
    date.year!=today.year&&"jd_day_title" !in refs&&"jd_day_date" !in refs

@Composable
private fun HostYearBadge(date:LocalDate){
    val colors=MaterialTheme.colorScheme
    Surface(color=colors.surface,contentColor=colors.onSurface,shape=MaterialTheme.shapes.small,
        modifier=Modifier.padding(vertical=3.dp).testTag("report-year-${date.year}")){
        Text("${date.year}年",style=MaterialTheme.typography.labelMedium,
            modifier=Modifier.padding(horizontal=7.dp,vertical=2.dp))
    }
}

/** Page arrows select a genuine available report in the target seven-day window,
 * nearest the previous weekday, with deterministic tie ordering. */
internal fun weekNavigationTarget(end:LocalDate,active:LocalDate,direction:Int,today:LocalDate,
                                  available:Set<LocalDate>):Pair<LocalDate,LocalDate>?{
    require(direction==-1||direction==1)
    val targetEnd=end.plusDays(direction*7L).coerceAtMost(today)
    if(targetEnd==end)return null
    val start=targetEnd.minusDays(6)
    val preferred=active.plusDays(direction*7L)
    val selected=available.asSequence().filter{it in start..targetEnd && if(direction<0)it<active else it>active}
        .minWithOrNull(compareBy<LocalDate>{kotlin.math.abs(java.time.temporal.ChronoUnit.DAYS.between(preferred,it))}
            .thenBy{it})?:return null
    return targetEnd to selected
}

/** Power-of-two downsampling preserves aspect ratio and caps native slot
 * decode memory. The actual bitmap decode is performed only on Dispatchers.IO. */
internal fun themeImageSample(width:Int,height:Int,targetWidth:Int,targetHeight:Int):Int{
    require(width>0&&height>0)
    val tw=targetWidth.coerceAtLeast(1);val th=targetHeight.coerceAtLeast(1)
    var sample=1
    while(width/sample>tw*2L&&height/sample>th*2L)sample*=2
    while((width/sample).toLong()*(height/sample)>2_000_000L)sample*=2
    return sample
}
@Composable
private fun rememberSampledThemeImage(file:File?,targetWidth:Int,targetHeight:Int):ImageBitmap?{
    var image by remember(file,targetWidth,targetHeight){mutableStateOf<ImageBitmap?>(null)}
    LaunchedEffect(file,targetWidth,targetHeight){
        if(file==null)return@LaunchedEffect
        image=withContext(Dispatchers.IO){
            runCatching{
                val bounds=BitmapFactory.Options().apply{inJustDecodeBounds=true}
                BitmapFactory.decodeFile(file.path,bounds)
                if(bounds.outWidth<=0||bounds.outHeight<=0)null
                else BitmapFactory.decodeFile(file.path,BitmapFactory.Options().apply{
                    inSampleSize=themeImageSample(bounds.outWidth,bounds.outHeight,targetWidth,targetHeight)
                })?.asImageBitmap()
            }.getOrNull()
        }
    }
    return image
}
@Composable
private fun HistoricalEmpty(date:LocalDate) {
    Text("该日暂无日报",modifier=Modifier.testTag("history-empty-$date").padding(vertical=4.dp),
        style=MaterialTheme.typography.bodyMedium,color=MaterialTheme.colorScheme.onSurfaceVariant)
}
@Composable
private fun TimeHeaderItem(row: DisplayRow.TimeHeader, projection: HomeRowProjection? = null) {
    val isStaging = (projection?.source ?: row.source.name) == RecordSource.STAGING.name
    val accent = MaterialTheme.colorScheme.primary
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.padding(top = 10.dp, end = 6.dp)
                .size(width = 4.dp, height = 10.dp)
                .background(MaterialTheme.colorScheme.primaryContainer, RoundedCornerShape(3.dp))
        )
        Text(
            text = projection?.time ?: row.time,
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
private fun ContentLineItem(row: DisplayRow.ContentLine, projection: HomeRowProjection? = null) {
    val isStaging = (projection?.source ?: row.source.name) == RecordSource.STAGING.name
    val accent = MaterialTheme.colorScheme.primary
    Text(
        text = projection?.text ?: row.text,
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
