package com.zhouyp.justdid.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.ViewConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import java.time.LocalDate
import java.time.YearMonth

/** 月历只消费已加载的本机日期索引；翻月和选年月不执行同步查询。 */
@Composable
internal fun ReportDatePickerDialog(
    initialDate: LocalDate,
    availableDates: Set<LocalDate>,
    onSelect: (LocalDate) -> Unit,
    onReturnToToday: () -> Unit = {},
    onDismissRequest: () -> Unit
) {
    val initialMonth = YearMonth.from(initialDate)
    val earliest = remember(availableDates, initialMonth) {
        minOf(initialMonth, availableDates.minOrNull()?.let(YearMonth::from) ?: initialMonth)
    }
    val newest = maxOf(initialMonth, YearMonth.now())
    var shownMonthIso by rememberSaveable(initialDate) { mutableStateOf(initialMonth.toString()) }
    val month = YearMonth.parse(shownMonthIso).coerceIn(earliest, newest)
    var choosingMonth by rememberSaveable(initialDate) { mutableStateOf(false) }
    var year by rememberSaveable(initialDate) { mutableStateOf(initialMonth.year) }
    var yearMenuOpen by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme

    Dialog(onDismissRequest = onDismissRequest) {
        Surface(shape = RoundedCornerShape(18.dp), color = colors.surfaceContainerLow) {
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 8.dp)
                    .semantics { paneTitle = "跳转到日报" }
                    .testTag("report-date-picker"),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                if (choosingMonth) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f)) {
                            TextButton(onClick = { yearMenuOpen = true }) { Text("${year}年 ▾") }
                            DropdownMenu(expanded = yearMenuOpen, onDismissRequest = { yearMenuOpen = false }) {
                                for (value in newest.year downTo earliest.year) {
                                    DropdownMenuItem(text = { Text("${value}年") }, onClick = {
                                        year = value
                                        yearMenuOpen = false
                                    })
                                }
                            }
                        }
                        TextButton(onClick = { choosingMonth = false }) { Text("返回日历") }
                    }
                    (1..12).chunked(3).forEach { months ->
                        Row(Modifier.fillMaxWidth()) {
                            months.forEach { value ->
                                val option = YearMonth.of(year, value)
                                TextButton(
                                    onClick = {
                                        shownMonthIso = option.toString()
                                        choosingMonth = false
                                    },
                                    enabled = option in earliest..newest,
                                    modifier = Modifier.weight(1f)
                                ) { Text("${value}月") }
                            }
                        }
                    }
                } else {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = { shownMonthIso = month.minusMonths(1).toString() },
                            enabled = month > earliest,
                            modifier = Modifier.semantics { contentDescription = "上个月" }) { Text("‹") }
                        TextButton(
                            onClick = { year = month.year; choosingMonth = true },
                            modifier = Modifier.weight(1f).testTag("report-picker-month")
                        ) { Text("${month.year}年${month.monthValue}月 ▾") }
                        TextButton(onClick = { shownMonthIso = month.plusMonths(1).toString() },
                            enabled = month < newest,
                            modifier = Modifier.semantics { contentDescription = "下个月" }) { Text("›") }
                    }
                    val days = remember(month) { reportMonthCells(month) }

                    val systemViewConfiguration = LocalViewConfiguration.current
                    val calendarViewConfiguration = remember(systemViewConfiguration) {
                        // 紧凑日期格按实际边界命中，避免向相邻日期自动扩大触控区。
                        object : ViewConfiguration by systemViewConfiguration {
                            override val minimumTouchTargetSize = DpSize.Zero
                        }
                    }
                    CompositionLocalProvider(LocalViewConfiguration provides calendarViewConfiguration) {
                        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(0.dp)) {
                            Row(Modifier.fillMaxWidth()) {
                                listOf("一", "二", "三", "四", "五", "六", "日").forEach { day ->
                                    Box(Modifier.weight(1f).heightIn(min = 18.dp), contentAlignment = Alignment.Center) {
                                        Text(day, style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                                    }
                                }
                            }
                            days.chunked(7).forEach { week ->
                                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).heightIn(min = 36.dp)) {
                                    week.forEach { date ->
                                        if (date == null) {
                                            Spacer(Modifier.weight(1f).fillMaxHeight())
                                        } else {
                                            val enabled = date in availableDates
                                            val selected = enabled && date == initialDate
                                            Box(
                                                Modifier.weight(1f).fillMaxHeight()
                                                    .testTag("report-date-$date")
                                                    .semantics { contentDescription = "${date.monthValue}月${date.dayOfMonth}日，${if (enabled) "有日报" else "无日报"}" }
                                                    .clip(RoundedCornerShape(10.dp))
                                                    .clickable(enabled = enabled, role = Role.Button) { onSelect(date) },
                                                contentAlignment = Alignment.Center
                                            ) {
                                                if (enabled) {
                                                    Box(
                                                        Modifier.size(32.dp).background(
                                                            color = if (selected) colors.primaryContainer else colors.surfaceContainerHigh,
                                                            shape = RoundedCornerShape(8.dp)
                                                        )
                                                    )
                                                }
                                                Text(
                                                    date.dayOfMonth.toString(),
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    color = when {
                                                        selected -> colors.onPrimaryContainer
                                                        enabled -> colors.onSurface
                                                        else -> colors.onSurfaceVariant.copy(alpha = 0.50f)
                                                    }
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.65f))
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(onClick = onDismissRequest) { Text("取消") }
                    FilledTonalButton(onClick = onReturnToToday, modifier = Modifier.testTag("report-picker-today")) {
                        Text("回到今天")
                    }
                }
            }
        }
    }
}

internal fun reportMonthCells(month: YearMonth): List<LocalDate?> {
    val first = month.atDay(1).dayOfWeek.value - 1
    val days = month.lengthOfMonth()
    val cells = (first + days + 6) / 7 * 7
    return List(cells) { index ->
        val day = index - first + 1
        day.takeIf { it in 1..days }?.let(month::atDay)
    }
}

internal fun selectableReportDates(
    dates: List<LocalDate>,
    today: LocalDate,
    todayHasRecords: Boolean
): Set<LocalDate> = dates.filterTo(mutableSetOf()) { date ->
    date < today || (date == today && todayHasRecords)
}

/** 反向列表的 offset 从逻辑起点计算，不能直接当成距屏幕顶端的 y。 */
internal fun reverseReportJumpDelta(viewportEnd: Int, headerOffset: Int, headerSize: Int): Float =
    -(viewportEnd - headerOffset - headerSize).coerceAtLeast(0).toFloat()
