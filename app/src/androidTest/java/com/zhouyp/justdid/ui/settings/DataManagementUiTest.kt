package com.zhouyp.justdid.ui.settings

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.zhouyp.justdid.domain.model.AppConfig
import com.zhouyp.justdid.domain.model.FetchIndexResult
import com.zhouyp.justdid.domain.model.FetchResult
import com.zhouyp.justdid.domain.model.PrivacyConsentStatus
import com.zhouyp.justdid.domain.repository.*
import com.zhouyp.justdid.ui.navigation.Route
import com.zhouyp.justdid.ui.theme.DtcgResolver
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate
import java.time.YearMonth
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

@RunWith(AndroidJUnit4::class)
class DataManagementUiTest {
    @get:Rule val compose=createComposeRule()
    private val today=LocalDate.now()
    private val connected=MutableStateFlow(false)
    private val cacheUsageFlow=MutableStateFlow(4096L)
    private val refreshed=AtomicInteger()
    private val fetched=AtomicReference<List<LocalDate>>(emptyList())
    private val cleared=AtomicReference<List<LocalDate>>(emptyList())
    private val clearedBefore=AtomicReference<LocalDate?>(null)
    private val withdrawn=AtomicInteger()

    private fun fakeVm()=SettingsViewModel(
        object:SettingsRepository{
            override suspend fun getMasterRootUrl():String?=null
            override suspend fun setMasterRootUrl(url:String)=Unit
        },
        object:ConnectionRepository{
            override val isConnected=connected
            override suspend fun connectToMaster(url:String)=true
            override fun startPolling()=Unit
            override fun stopPolling()=Unit
        },
        object:DailyReportRepository{
            override val cacheUsage=cacheUsageFlow
            override suspend fun refreshCacheUsage(){cacheUsageFlow.value=4096L+refreshed.incrementAndGet()}
            override suspend fun fetchIndex(dates:List<LocalDate>):FetchIndexResult=FetchIndexResult.Success(dates)
            override suspend fun fetch(dates:List<LocalDate>):FetchResult{fetched.set(dates);return FetchResult.Success}
            override suspend fun clear(dates:List<LocalDate>){cleared.set(dates)}
            override suspend fun clearBefore(cutoff:LocalDate){clearedBefore.set(cutoff)}
            override suspend fun getReportStatus()=mapOf(today to 0,today.minusDays(1) to 1)
        },
        object:ConfigRepository{override suspend fun getConfig()=AppConfig.DEFAULT},
        object:PrivacyConsentRepository{
            override val consentStatus=MutableStateFlow(PrivacyConsentStatus.ACCEPTED)
            override suspend fun acceptCurrentPolicy()=Unit
            override suspend fun withdrawConsent(){withdrawn.incrementAndGet()}
        }
    )

    @Test
    fun actualManagementRoutesAndReportActionsAt320And390UseRealViewModelAndGlobalTheme(){
        val vm=fakeVm()
        assertFalse(vm.uiState.value.isConnected) // Synchronous repository snapshot, before collectors.
        val raw=InstrumentationRegistry.getInstrumentation().targetContext.assets.open(
            "themes/builtin-v1/global.json").bufferedReader().use{it.readText()}
        val resolver=DtcgResolver()
        val light=resolver.resolve(raw,false)
        val dark=resolver.resolve(raw,true)
        val narrow=mutableStateOf(false)
        val isDark=mutableStateOf(false)
        val enlarged=mutableStateOf(false)
        compose.setContent{
            val theme=if(isDark.value)dark else light
            val density=LocalDensity.current
            CompositionLocalProvider(LocalDensity provides if(enlarged.value) Density(density.density,2f) else density){
            MaterialTheme(colorScheme=theme.colors,typography=theme.typography,shapes=theme.shapes){
                Box(Modifier.width(if(narrow.value)320.dp else 390.dp).fillMaxHeight()){
                    val nav=rememberNavController()
                    NavHost(nav,startDestination=Route.Settings.route){
                        composable(Route.Settings.route){SettingsScreen(nav,vm)}
                        listOf(Route.Migration,Route.ThemeManagement).forEach{route->
                            composable(route.route){
                                Button(onClick={nav.popBackStack()}){Text("test-back-${route.route}")}
                            }
                        }
                    }
                }
            }
            }
        }
        compose.waitUntil(10_000){!vm.uiState.value.isConnected}
        compose.onNodeWithText("数据管理").assertIsDisplayed()
        // Both actual modes draw the resolved background inside the same page.
        fun backgroundPixel():Int{
            val image=compose.onNodeWithTag("management-page-root").captureToImage()
            return image.toPixelMap()[2,image.height/2].toArgb()
        }
        assertEquals(light.colors.background.toArgb(),backgroundPixel())
        compose.runOnIdle{isDark.value=true;narrow.value=true}
        compose.waitForIdle()
        assertEquals(dark.colors.background.toArgb(),backgroundPixel())
        // At 320dp x 200%, title and capacity are physically separate full-width rows.
        compose.runOnIdle{enlarged.value=true}
        compose.onNodeWithTag("data-report-title").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("data-refresh").performScrollTo().assertIsDisplayed().assertHasClickAction()
        val titleBounds=compose.onNodeWithTag("data-report-title").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val refreshBounds=compose.onNodeWithTag("data-refresh").fetchSemanticsNode().boundsInRoot
        assertTrue("Report title must be above cache refresh at 200%",titleBounds.bottom<=refreshBounds.top)
        assertTrue("Report title must not collapse to a narrow column",titleBounds.width>=refreshBounds.width*.8f)
        compose.onNodeWithTag("data-mode-fetch").performScrollTo().assertIsDisplayed().assertHasClickAction()
        compose.onNodeWithTag("data-mode-clear").performScrollTo().assertIsDisplayed().assertHasClickAction()
        compose.onNodeWithTag("data-policy").performScrollTo().assertIsDisplayed().assertHasClickAction()
        compose.onNodeWithTag("data-withdraw").performScrollTo().assertIsDisplayed().assertHasClickAction()
        compose.runOnIdle{enlarged.value=false}
        compose.waitForIdle()
        compose.onNodeWithTag("data-scan").performScrollTo()
        fun click(tag:String){compose.onNodeWithTag(tag).performScrollTo().assertIsDisplayed().performClick()}
        compose.onNodeWithTag("data-scan").assertIsDisplayed().assertHasClickAction().assertIsEnabled()
        compose.onNodeWithTag("data-submit").performScrollTo().assertIsNotEnabled()
        click("data-refresh");compose.waitUntil(10_000){refreshed.get()>0&&vm.uiState.value.cacheUsedBytes==4097L};assertFalse(vm.uiState.value.isConnected)
        click("data-month-prev")
        assertEquals(YearMonth.now().minusMonths(1),vm.uiState.value.currentMonth)
        click("data-month-today");assertEquals(YearMonth.now(),vm.uiState.value.currentMonth)
        click("data-all");assertEquals(today.dayOfMonth,vm.uiState.value.selectedDates.size)
        click("data-all");assertTrue(vm.uiState.value.selectedDates.isEmpty())
        click("data-date-$today")
        assertEquals(setOf(today),vm.uiState.value.selectedDates)
        click("data-reset-selection");assertTrue(vm.uiState.value.selectedDates.isEmpty())
        val future=today.plusDays(1)
        if(YearMonth.from(future)==YearMonth.now())compose.onNodeWithTag("data-date-$future").performScrollTo().assertIsNotEnabled()
        compose.runOnIdle{connected.value=true}
        compose.waitUntil(10_000){vm.uiState.value.isConnected}
        click("data-refresh")
        compose.waitUntil(10_000){vm.uiState.value.cacheUsedBytes==4098L}
        assertTrue(vm.uiState.value.isConnected)
        compose.runOnIdle{connected.value=false}
        compose.waitUntil(10_000){!vm.uiState.value.isConnected}
        click("data-refresh")
        compose.waitUntil(10_000){vm.uiState.value.cacheUsedBytes==4099L}
        assertFalse(vm.uiState.value.isConnected)
        compose.onNodeWithTag("data-scan").performScrollTo().assertIsDisplayed()
        compose.runOnIdle{connected.value=true}
        compose.waitUntil(10_000){vm.uiState.value.isConnected}
        click("data-date-$today")
        click("data-submit")
        compose.waitUntil(10_000){fetched.get()==listOf(today)&&!vm.uiState.value.isFetching}
        click("data-mode-clear");assertEquals(CalendarMode.CLEAR,vm.uiState.value.mode)
        click("data-date-$today")
        click("data-submit")
        compose.onNodeWithText("清理本机缓存？").assertIsDisplayed()
        assertTrue(cleared.get().isEmpty()) // No deletion before explicit confirmation.
        compose.onNodeWithText("取消").performClick()
        assertTrue(cleared.get().isEmpty())
        click("data-submit")
        compose.onNodeWithText("确认清理").performClick()
        compose.waitUntil(10_000){cleared.get()==listOf(today)&&!vm.uiState.value.isClearing}
        click("data-clear-range")
        compose.onNodeWithText("清理一周前的缓存").performClick()
        assertNull(clearedBefore.get())
        compose.onNodeWithText("确认清理").performClick()
        compose.waitUntil(10_000){clearedBefore.get()==today.minusDays(7)&&!vm.uiState.value.isClearing}
        // Real Settings navigation routes, with inert test destinations (no installs/scans).
        listOf("data-migration" to Route.Migration,"data-theme-management" to Route.ThemeManagement).forEach{(tag,route)->
            click(tag)
            compose.onNodeWithText("test-back-${route.route}").assertIsDisplayed().performClick()
        }
        click("data-policy")
        compose.onNodeWithText("隐私权政策").assertIsDisplayed()
        compose.onNodeWithText("关闭").performClick()
        click("data-withdraw")
        compose.onNodeWithText("撤回隐私同意？").assertIsDisplayed()
        assertEquals(0,withdrawn.get())
        compose.onNodeWithText("取消").performClick()
        assertEquals(0,withdrawn.get())
        click("data-withdraw")
        compose.onNodeWithText("确认撤回").performClick()
        compose.waitUntil(10_000){withdrawn.get()==1}
    }
}
