package com.zhouyp.justdid.ui.theme

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.yandex.div.compose.DivContext
import com.yandex.div.compose.DivReporter
import com.yandex.div.compose.DivView
import com.yandex.div.compose.divConfiguration
import com.zhouyp.justdid.data.theme.StrictJson
import com.zhouyp.justdid.domain.model.DailyDisplay
import com.zhouyp.justdid.domain.model.DisplayRow
import com.zhouyp.justdid.domain.model.RecordGroup
import com.zhouyp.justdid.domain.model.RecordSource
import com.zhouyp.justdid.ui.home.HomeContractAdapter
import com.zhouyp.justdid.ui.home.HomeRowProjection
import com.zhouyp.justdid.ui.home.HomeUiState
import com.zhouyp.justdid.ui.home.HomeVisualStyle
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.math.abs

/** Real DivKit geometry for the embedded V1 templates, without external assets,
 * user records, a network connection, or altered Android system settings. */
@RunWith(AndroidJUnit4::class)
class ThemeEmptyDiaryAlignmentTest {
    @get:Rule val compose=createComposeRule()
    private val today=LocalDate.of(2026,12,28)
    private val firstText="FIRST 012345"
    private val nextText="CONTINUATION 012345"
    private val emptyText="今天还没有记录"
    private val time="09:15"
    private data class Case(val dark:Boolean,val width:Int,val scale:Float,val source:RecordSource,val index:Int)

    private fun emptyHeader(date:LocalDate):HomeRowProjection =
        HomeContractAdapter.projectRows(HomeUiState(
            displayRows=listOf(DisplayRow.DayHeader(date,date==today)),
            displays=mapOf(date to DailyDisplay(date,emptyList()))),today).single()

    private fun populated(source:RecordSource):List<HomeRowProjection> {
        val first=DisplayRow.ContentLine(today,0,firstText,source)
        val next=DisplayRow.ContentLine(today,1,nextText,source)
        val header=DisplayRow.DayHeader(today)
        val rows=listOf(next,first,DisplayRow.TimeHeader(today,2,time,source),header)
        val state=HomeUiState(displayRows=rows,displays=mapOf(today to DailyDisplay(today,
            listOf(RecordGroup(time,listOf(firstText,nextText),source)))))
        val lookup=HomeContractAdapter.projectRows(state,today).associateBy{it.key}
        return listOf(lookup.getValue(header.key),lookup.getValue(first.key),lookup.getValue(next.key))
    }

    @Test fun emptyTodayAndBothSourcesShareActualBodyColumnWithoutChangingVisibility() {
        val ctx=InstrumentationRegistry.getInstrumentation().targetContext
        val snapshot=BuiltInTheme.load(ctx)
        val errors=ConcurrentLinkedQueue<String>()
        val empty=emptyHeader(today)
        val history=emptyHeader(today.minusDays(2))
        assertEquals(emptyText,empty.bindings()["jd_day_empty_text"])
        assertEquals("visible",empty.bindings()["jd_day_empty_visibility"])
        assertEquals("",history.bindings()["jd_day_empty_text"])
        assertEquals("gone",history.bindings()["jd_day_empty_visibility"])
        var config by mutableStateOf<Case?>(null)
        var densityValue=0f
        compose.setContent {
            val density=LocalDensity.current
            densityValue=density.density
            val base=LocalContext.current
            val div=remember(base){DivContext(base,divConfiguration{reporter=object:DivReporter(){
                override fun reportError(message:String){errors.add(message)}
                override fun reportError(e:Exception){errors.add(e.javaClass.name)}
            }})}
            config?.let{case->key(case.index){
                val resolved=remember(case){DtcgResolver().resolve(snapshot.globalJson,case.dark)}
                val colors=remember(case){ThemeLayout.localColors(snapshot.homeJson,case.dark)}
                val globals=resolvedHomeStyle(resolved).bindings()
                val style=globals+colors
                val visual=remember(case){HomeVisualStyle.parse(StrictJson.parse(snapshot.homeJson).asJsonObject,case.dark,globals,snapshot.assetDir)}
                val pad=visual?.feed?.number("padding_horizontal",0)?:14
                val day=remember(case){ThemeLayout.check(requireNotNull(snapshot.dayHeaderJson),LayoutScope.DAY,null,true,colors.keys)}
                val entry=remember(case){ThemeLayout.check(requireNotNull(snapshot.entryJson),LayoutScope.ENTRY,null,true,colors.keys)}
                val rows=remember(case){populated(case.source)}
                CompositionLocalProvider(LocalDensity provides Density(density.density,case.scale),LocalContext provides div) {
                    MaterialTheme(colorScheme=resolved.colors,typography=resolved.typography,shapes=resolved.shapes){
                        Box(Modifier.width(case.width.dp).testTag("empty-alignment-width")){
                            Column(Modifier.fillMaxWidth().padding(horizontal=pad.dp)){
                                for((index,row) in listOf(empty,rows[0],history).withIndex()){
                                    val card=remember(case,row,index){ThemeLayout.makeData(day,style+dayStyleBindings(style,row.isToday)+row.bindings(),
                                        "empty-day-${case.index}-$index",null,row.key,row.date.toString(),roleStyles=themeTextRoleStyles(resolved))}
                                    DivView(card,Modifier.fillMaxWidth())
                                }
                                for(row in rows.drop(1)){
                                    val card=remember(case,row){ThemeLayout.makeData(entry,style+entryStyleBindings(style,row.source)+
                                        entryDayCornersBindings(row.firstInDay,row.lastInDay,0)+row.bindings(),
                                        "empty-entry-${case.index}-${row.key}",null,roleStyles=themeTextRoleStyles(resolved))}
                                    DivView(card,Modifier.fillMaxWidth())
                                }
                            }
                        }
                    }
                }
            }}
        }
        var count=0
        try {
            for(dark in listOf(false,true))for(width in listOf(320,390))for(scale in listOf(1f,1.3f))
                for(source in listOf(RecordSource.REPORT,RecordSource.STAGING)){
                    val case=Case(dark,width,scale,source,++count)
                    val label="dark=$dark width=$width fontScale=$scale source=$source"
                    compose.runOnIdle{config=case}
                    compose.waitForIdle()
                    val panel=compose.onNodeWithTag("empty-alignment-width",useUnmergedTree=true).fetchSemanticsNode().boundsInRoot
                    assertTrue("$label actual viewport",densityValue>0f&&abs(panel.width/densityValue-width)<=1f)
                    val emptyNode=compose.onNodeWithText(emptyText,useUnmergedTree=true)
                    val first=compose.onNodeWithText(firstText,useUnmergedTree=true)
                    val next=compose.onNodeWithText(nextText,useUnmergedTree=true)
                    emptyNode.assertIsDisplayed();first.assertIsDisplayed();next.assertIsDisplayed()
                    val x=emptyNode.fetchSemanticsNode().boundsInRoot.left
                    val a=first.fetchSemanticsNode().boundsInRoot.left
                    val b=next.fetchSemanticsNode().boundsInRoot.left
                    val deltaA=abs(x-a)/densityValue
                    val deltaB=abs(x-b)/densityValue
                    assertTrue("$label empty/first delta=${deltaA}dp",deltaA<=1f)
                    assertTrue("$label empty/continuation delta=${deltaB}dp",deltaB<=1f)
                    assertEquals("$label only real empty today displays the message",1,
                        compose.onAllNodesWithText(emptyText,useUnmergedTree=true).fetchSemanticsNodes().size)
                    assertEquals("$label normal time only once",1,
                        compose.onAllNodesWithText(time,useUnmergedTree=true).fetchSemanticsNodes().size)
                    assertEquals("$label true staging status only",if(source==RecordSource.STAGING)1 else 0,
                        compose.onAllNodesWithText("未同步",useUnmergedTree=true).fetchSemanticsNodes().size)
                    val actual=populated(source)
                    assertEquals("gone",actual[0].bindings()["jd_day_empty_visibility"])
                    assertEquals(today.toString(),actual[0].bindings()["jd_day_date"])
                    assertEquals(time,actual[1].time)
                    assertEquals("",actual[2].time)
                    assertTrue("$label real DivKit errors: $errors",errors.isEmpty())
                    android.util.Log.i("EmptyDiaryAlignment","$label firstDeltaDp=$deltaA nextDeltaDp=$deltaB")
                }
            assertEquals(16,count)
        }finally{compose.runOnIdle{config=null}}
    }
}
