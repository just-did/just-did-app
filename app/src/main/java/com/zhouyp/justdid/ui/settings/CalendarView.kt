package com.zhouyp.justdid.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.zhouyp.justdid.ui.theme.justDidTokens
import java.time.LocalDate
import java.time.YearMonth

/** V1 calendar layout; blank adjacent-month cells, real selection and index state.
 * The underlying fetch/clear eligibility stays as before: current-month dates <=today. */
@Composable
fun CalendarGrid(
    currentMonth:YearMonth,
    selectedDates:Set<LocalDate>,
    reportStatus:Map<LocalDate,Int>,
    onDateClick:(LocalDate)->Unit,
    mode:CalendarMode=CalendarMode.FETCH
) {
    val today=LocalDate.now()
    val offset=currentMonth.atDay(1).dayOfWeek.value-1
    val count=((offset+currentMonth.lengthOfMonth()+6)/7)*7
    val rowHeight=if(LocalDensity.current.fontScale>1.3f)48.dp else 40.dp
    val weekdays=listOf("一","二","三","四","五","六","日")
    Column(Modifier.fillMaxWidth().testTag("data-calendar")) {
        Row(Modifier.fillMaxWidth().heightIn(min=24.dp)) {
            weekdays.forEach{day->
                Text(day,Modifier.weight(1f),textAlign=TextAlign.Center,
                    style=MaterialTheme.typography.labelMedium,color=MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        for(week in 0 until count/7) {
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                for(column in 0..6) {
                    val day=week*7+column-offset+1
                    if(day !in 1..currentMonth.lengthOfMonth()) {
                        Box(Modifier.weight(1f).heightIn(min=rowHeight))
                    } else {
                        val date=currentMonth.atDay(day)
                        DateCell(date,date==today,date in selectedDates,date>today,reportStatus[date],mode,
                            Modifier.weight(1f).heightIn(min=rowHeight)){onDateClick(date)}
                    }
                }
            }
        }
    }
}
@Composable
private fun DateCell(date:LocalDate,isToday:Boolean,isSelected:Boolean,isDisabled:Boolean,dotStatus:Int?,
                     mode:CalendarMode,modifier:Modifier,onClick:()->Unit) {
    val colors=MaterialTheme.colorScheme
    val semantic=justDidTokens()
    val accent=if(mode==CalendarMode.CLEAR)colors.error else colors.primary
    val onAccent=if(mode==CalendarMode.CLEAR)colors.onError else colors.onPrimary
    val shape=MaterialTheme.shapes.small
    val contentColor=when{
        isSelected->onAccent
        isDisabled->colors.onSurfaceVariant.copy(alpha=.45f)
        isToday->accent
        else->colors.onSurface
    }
    // The index stores 1=cached, 0=exists/refresh needed, -1=absent.
    // It is not an unsynchronized note counter.
    val dot=when(dotStatus){
        1->if(isSelected)onAccent else semantic.successForeground
        0->if(isSelected)onAccent else semantic.pendingForeground
        else->null
    }
    val label=when(dotStatus){
        1->"已缓存历史日报"
        0->"当天日报或索引数据，可获取更新"
        -1->"未找到日报"
        else->"尚未查询"
    }
    Box(modifier.semantics{
        contentDescription="${date.year}年${date.monthValue}月${date.dayOfMonth}日，$label";selected=isSelected
    }.testTag("data-date-$date").clickable(enabled=!isDisabled,role=Role.Button,onClick=onClick),
        contentAlignment=Alignment.Center) {
        Column(Modifier.widthIn(max=36.dp).fillMaxWidth().heightIn(min=34.dp).clip(shape)
            .then(when{
                isSelected->Modifier.background(accent)
                isToday&&!isDisabled->Modifier.border(1.5.dp,accent,shape)
                else->Modifier
            }).padding(vertical=3.dp),horizontalAlignment=Alignment.CenterHorizontally,
            verticalArrangement=Arrangement.Center) {
            Text(date.dayOfMonth.toString(),style=MaterialTheme.typography.bodyMedium,
                color=contentColor,fontWeight=if(isSelected||isToday)FontWeight.SemiBold else FontWeight.Normal,
                textAlign=TextAlign.Center)
            // Reserve the same little slot for every date, so digits stay aligned.
            Box(Modifier.size(5.dp).clip(CircleShape).then(
                if(dot==null)Modifier else if(dotStatus==0)Modifier.border(1.dp,dot,CircleShape)
                else Modifier.background(dot)))
        }
    }
}
