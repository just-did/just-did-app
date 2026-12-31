package com.zhouyp.justdid.ui.theme

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import com.zhouyp.justdid.data.theme.ThemePackageVerifier
import com.zhouyp.justdid.data.theme.ThemeTrust
import com.zhouyp.justdid.domain.model.DisplayRow
import com.zhouyp.justdid.domain.model.RecordSource
import com.zhouyp.justdid.domain.theme.ThemeSnapshot
import com.zhouyp.justdid.domain.theme.ThemeVerification
import com.zhouyp.justdid.ui.home.HomeContractAdapter
import com.zhouyp.justdid.ui.home.HomeRowProjection
import com.zhouyp.justdid.ui.home.HomeUiState
import java.io.File
import java.nio.file.Files
import java.time.LocalDate
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.math.abs
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Real DivKit Compose geometry from the installed built-in entry template.
 * The opt-in external fixture path is available only on a disposable .visual
 * test target. Nothing from a production diary or network is used.
 */
@RunWith(AndroidJUnit4::class)
class DiaryAlignmentRenderingTest {
    @get:Rule val compose=createComposeRule()

    private data class Case(
        val snapshot:ThemeSnapshot,val dark:Boolean,val width:Int,val fontScale:Float,
        val source:RecordSource,val serial:Int
    )
    private val instrumentation=InstrumentationRegistry.getInstrumentation()
    private val context get()=instrumentation.targetContext
    private val date=LocalDate.of(2026,12,28)
    private val firstText="FIRST 012345"
    private val continuationText="CONTINUATION 012345"
    private val time="09:15"

    private fun projected(source:RecordSource):List<HomeRowProjection> {
        val first=DisplayRow.ContentLine(date,0,firstText,source)
        val next=DisplayRow.ContentLine(date,1,continuationText,source)
        val rows=listOf(next,first,DisplayRow.TimeHeader(date,2,time,source),DisplayRow.DayHeader(date))
        // Deliberately use the actual unmerged projections to exercise the
        // continuation path; merged groups are separately checked by HomeContractTest.
        return HomeContractAdapter.projectRows(HomeUiState(displayRows=rows),date)
            .associateBy{it.key}.let{listOf(it.getValue(first.key),it.getValue(next.key))}
    }

    @Test fun actualEntryTemplatesKeepSameMinuteBodyColumn() {
        val external=InstrumentationRegistry.getArguments().getString("alignmentExternalThemes")=="true"
        val snapshots=mutableListOf(BuiltInTheme.load(context))
        val extracted=mutableListOf<File>()
        var chosen by mutableStateOf<Case?>(null)
        try {
            if(external){
                check(context.packageName=="com.zhouyp.justdid.visual"){
                    "External fixture validation is only allowed on a disposable .visual target"
                }
                val fixtureRoot=File(context.filesDir.canonicalFile,"diary-alignment")
                for(id in listOf("justdid.list","justdid.scifi")){
                    val candidate=File(fixtureRoot,"$id-2-unsigned.jdtheme")
                    check(candidate.isFile){"Explicit external fixture missing: $id"}
                    val dir=Files.createTempDirectory(context.cacheDir.canonicalFile.toPath(),"day-alignment-").toFile().canonicalFile
                    extracted.add(dir)
                    val validator=ThemeRuntimeValidator(DtcgResolver(),context)
                    val snapshot=ThemePackageVerifier(ThemeTrust{null},8,validator::validate)
                        .verifyAndExtract(candidate,dir,true)
                    assertEquals(id,snapshot.manifest.id)
                    assertEquals(2,snapshot.manifest.version)
                    assertEquals(ThemeVerification.UNVERIFIED,snapshot.verification)
                    snapshots.add(snapshot)
                }
            }
            val errors=ConcurrentLinkedQueue<String>()
            var actualDensity=0f
            compose.setContent {
                val density=LocalDensity.current
                val base=LocalContext.current
                actualDensity=density.density
                val div=remember(base){DivContext(base,divConfiguration{reporter=object:DivReporter(){
                    override fun reportError(message:String){errors.add(message)}
                    override fun reportError(e:Exception){errors.add(e.javaClass.name)}
                }})}
                chosen?.let { config ->
                    key(config.serial) {
                        val snapshot=config.snapshot
                        val resolved=remember(config){DtcgResolver().resolve(snapshot.globalJson,config.dark)}
                        val local=remember(config){ThemeLayout.localColors(snapshot.homeJson,config.dark)}
                        val layout=remember(config){ThemeLayout.check(requireNotNull(snapshot.entryJson),LayoutScope.ENTRY,
                            snapshot.assetDir,true,local.keys)}
                        val style=resolvedHomeStyle(resolved).bindings()+local
                        val entries=remember(config){projected(config.source)}
                        CompositionLocalProvider(LocalDensity provides Density(density.density,config.fontScale),
                            LocalContext provides div) {
                            MaterialTheme(colorScheme=resolved.colors,typography=resolved.typography,shapes=resolved.shapes) {
                                Box(Modifier.width(config.width.dp).testTag("alignment-width")) {
                                    Column {
                                        for(row in entries){
                                            val data=remember(config,row){
                                                ThemeLayout.makeData(layout,style+entryStyleBindings(style,row.source)+
                                                    entryDayCornersBindings(row.firstInDay,row.lastInDay,0)+row.bindings(),
                                                    "alignment-proof-"+config.serial+"-"+row.key,snapshot.assetDir,
                                                    roleStyles=themeTextRoleStyles(resolved))
                                            }
                                            DivView(data,Modifier.fillMaxWidth())
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            var serial=0
            for(snapshot in snapshots) for(dark in listOf(false,true)) for(width in listOf(320,390))
                for(scale in listOf(1f,1.3f)) for(source in listOf(RecordSource.REPORT,RecordSource.STAGING)){
                    val config=Case(snapshot,dark,width,scale,source,++serial)
                    val label="${snapshot.manifest.id} dark=$dark width=$width fontScale=$scale source=$source"
                    compose.runOnIdle{chosen=config}
                    compose.waitForIdle()
                    val panel=compose.onNodeWithTag("alignment-width",useUnmergedTree=true).fetchSemanticsNode().boundsInRoot
                    assertTrue("$label test viewport must actually support width=$width",
                        actualDensity>0f&&abs(panel.width/actualDensity-width)<=1f)
                    val first=compose.onNodeWithText(firstText,useUnmergedTree=true)
                    val next=compose.onNodeWithText(continuationText,useUnmergedTree=true)
                    first.assertIsDisplayed();next.assertIsDisplayed()
                    val firstBounds=first.fetchSemanticsNode().boundsInRoot
                    val nextBounds=next.fetchSemanticsNode().boundsInRoot
                    val errorDp=abs(firstBounds.left-nextBounds.left)/actualDensity
                    assertTrue("$label first/continuation body X delta=${errorDp}dp",errorDp<=1f)
                    val times=compose.onAllNodesWithText(time,useUnmergedTree=true).fetchSemanticsNodes()
                    assertEquals("$label must show time once",1,times.size)
                    assertTrue("$label time must be on first entry",times.single().boundsInRoot.top<nextBounds.top)
                    val pending=compose.onAllNodesWithText("\u672a\u540c\u6b65",useUnmergedTree=true).fetchSemanticsNodes()
                    assertEquals("$label pending status must be first only",if(source==RecordSource.STAGING)1 else 0,pending.size)
                    if(pending.isNotEmpty())assertTrue("$label pending status not on continuation",pending.single().boundsInRoot.top<nextBounds.top)
                    val marker=when(snapshot.manifest.id){
                        "builtin.v1"->"\u25cf"
                        "justdid.scifi"->"\u2022"
                        else->null
                    }
                    if(marker!=null)assertEquals("$label marker only on first",1,
                        compose.onAllNodesWithText(marker,useUnmergedTree=true).fetchSemanticsNodes().size)
                    val actual=projected(source)
                    assertEquals(time,actual.first().time)
                    assertEquals("",actual.last().time)
                    assertEquals("",actual.last().status)
                    assertEquals("gone",actual.last().bindings()["jd_time_visibility"])
                    assertEquals("gone",actual.last().bindings()["jd_status_visibility"])
                    assertTrue("$label real DivKit reporter errors: $errors",errors.isEmpty())
                    android.util.Log.i("DiaryAlignment", "$label deltaDp=$errorDp time=1 pending=${pending.size}")
                }
            assertEquals(if(external)48 else 16,serial)
        } finally {
            compose.runOnIdle { chosen=null }
            extracted.forEach{it.deleteRecursively()}
        }
    }
}
