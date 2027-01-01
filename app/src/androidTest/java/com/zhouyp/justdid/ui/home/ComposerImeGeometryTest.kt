package com.zhouyp.justdid.ui.home

import android.content.ComponentName
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.navigation.compose.rememberNavController
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import com.zhouyp.justdid.MainActivity
import com.zhouyp.justdid.data.theme.StrictJson
import com.zhouyp.justdid.domain.model.*
import com.zhouyp.justdid.domain.repository.*
import com.zhouyp.justdid.ui.theme.*
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs

/** Real keyboard/insets with the shipped dynamic home and simulated repositories.
 * A dedicated test Activity avoids privacy consent and any user diary mutation.
 */
@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = 30)
class ComposerImeGeometryTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private data class Geometry(
        val imeVisible:Boolean, val imeTop:Float, val usableBottom:Float,
        val density:Float, val statusTop:Float,
    )

    private fun geometry():Geometry {
        val result=AtomicReference<Geometry>()
        compose.activityRule.scenario.onActivity { a ->
            val decor=a.window.decorView
            val insets=requireNotNull(ViewCompat.getRootWindowInsets(decor))
            val ime=insets.getInsets(WindowInsetsCompat.Type.ime()).bottom
            val nav=insets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom
            val status=insets.getInsets(WindowInsetsCompat.Type.statusBars()).top
            val height=a.windowManager.currentWindowMetrics.bounds.height().toFloat()
            result.set(Geometry(insets.isVisible(WindowInsetsCompat.Type.ime()),height-ime,
                height-maxOf(ime,nav),a.resources.displayMetrics.density,status.toFloat()))
        }
        return requireNotNull(result.get())
    }

    @Test fun actualDynamicComposerStaysAtImeEdgeAndRestoresAfterHide() {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        @Suppress("DEPRECATION")
        val declaration=context.packageManager.getActivityInfo(ComponentName(context, MainActivity::class.java),0)
        val resize=WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
        assertEquals("MainActivity declares adjustResize",resize,
            declaration.softInputMode and WindowManager.LayoutParams.SOFT_INPUT_MASK_ADJUST)
        compose.activityRule.scenario.onActivity { a ->
            a.enableEdgeToEdge()
            a.window.setSoftInputMode(resize)
        }
        val snapshot=BuiltInTheme.load(context)
        val resolved=DtcgResolver().resolve(snapshot.globalJson,false)
        val style=resolvedHomeStyle(resolved)
        val local=ThemeLayout.localColors(snapshot.homeJson,false)
        val prepared=PreparedTheme(snapshot,resolved,
            ThemeLayout.check(snapshot.homeJson,LayoutScope.HOME,snapshot.assetDir,true,local.keys),
            ThemeLayout.check(requireNotNull(snapshot.dayHeaderJson),LayoutScope.DAY,snapshot.assetDir,true,local.keys),
            ThemeLayout.check(requireNotNull(snapshot.entryJson),LayoutScope.ENTRY,snapshot.assetDir,true,local.keys),
            HomeVisualStyle.parse(StrictJson.parse(snapshot.homeJson).asJsonObject,false,style.bindings(),snapshot.assetDir),
            local,false)
        val failed=AtomicReference<String?>(null)
        val session=ThemeSession(prepared,1,false,{true},{},{failed.set(it)})
        val saved=AtomicReference<String?>(null)
        val vm=HomeViewModel(
            homeRepository=object:HomeRepository {
                override suspend fun saveRecord(content:String){saved.set(content)}
                override suspend fun getContentDates()=listOf(LocalDate.now())
                override suspend fun getDailyDisplay(date:LocalDate)=DailyDisplay(date,emptyList())
            },
            connectionRepository=object:ConnectionRepository {
                override val isConnected=MutableStateFlow(false)
                override suspend fun connectToMaster(url:String)=false
                override fun startPolling()=Unit
                override fun stopPolling()=Unit
            },
            pushRepository=object:PushRepository {
                override suspend fun push():PushResult=PushResult.NoData
                override suspend fun discardBatch(batchId:String)=Unit
            },
            dailyReportRepository=object:DailyReportRepository {
                override val cacheUsage=MutableStateFlow(0L)
                override suspend fun refreshCacheUsage()=Unit
                override suspend fun fetch(dates:List<LocalDate>)=FetchResult.Success
                override suspend fun fetchIndex(dates:List<LocalDate>)=FetchIndexResult.Success(emptyList())
                override suspend fun clear(dates:List<LocalDate>)=Unit
                override suspend fun clearBefore(cutoff:LocalDate)=Unit
                override suspend fun getReportStatus():Map<LocalDate,Int> = emptyMap()
            })
        compose.setContent {
            MaterialTheme(colorScheme=resolved.colors,typography=resolved.typography,shapes=resolved.shapes){
                CompositionLocalProvider(LocalThemeSession provides session){
                    HomeScreen(rememberNavController(),vm,singleDateMode=false,collapseTimeHeaders=true,
                        visualStyle=prepared.visualStyle,renderer={scope->DynamicHome(scope,session,true,{true})})
                }
            }
        }
        val input=compose.onNodeWithTag("home-compose-input")
        compose.waitUntil(10_000){compose.onAllNodesWithTag("home-compose-input").fetchSemanticsNodes().isNotEmpty()}
        input.assertIsDisplayed()
        val before=geometry()
        assertFalse("Initially no keyboard",before.imeVisible)
        val oldBottom=input.fetchSemanticsNode().boundsInWindow.bottom
        val normalGap=(before.usableBottom-oldBottom)/before.density
        assertTrue("Ordinary composer gap: ${normalGap}dp",normalGap in -3f..28f)
        input.performClick()
        compose.activityRule.scenario.onActivity { a ->
            WindowInsetsControllerCompat(a.window,a.window.decorView).show(WindowInsetsCompat.Type.ime())
        }
        compose.waitUntil(15_000){geometry().imeVisible}
        compose.waitForIdle()
        val open=geometry()
        val box=input.fetchSemanticsNode().boundsInWindow
        val gap=(open.imeTop-box.bottom)/open.density
        assertTrue("Visible real IME; composer-to-keyboard gap: ${gap}dp",gap in -3f..28f)
        assertTrue("Composer must move above keyboard",box.bottom<oldBottom)
        val title=compose.onNodeWithText("刚刚做了什么").fetchSemanticsNode().boundsInWindow
        assertTrue("Title stays within visible window",title.top>=open.statusTop-3*open.density && title.bottom<open.imeTop)
        input.performTextInput("IME fixture")
        compose.onNodeWithTag("home-record").assertIsDisplayed().assertIsEnabled()
        compose.activityRule.scenario.onActivity { a ->
            WindowInsetsControllerCompat(a.window,a.window.decorView).hide(WindowInsetsCompat.Type.ime())
        }
        compose.waitUntil(15_000){!geometry().imeVisible}
        compose.waitForIdle()
        val restored=input.fetchSemanticsNode().boundsInWindow.bottom
        assertTrue("Closed IME restores old composer position",abs(restored-oldBottom)<=3*before.density)
        input.assertTextContains("IME fixture")
        compose.onNodeWithTag("home-record").performClick()
        compose.waitUntil(10_000){saved.get()=="IME fixture"}
        assertNull("Actual DivKit renderer should not fail",failed.get())
    }
}
