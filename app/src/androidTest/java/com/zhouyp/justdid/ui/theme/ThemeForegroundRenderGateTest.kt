package com.zhouyp.justdid.ui.theme

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.zhouyp.justdid.data.theme.StrictJson
import com.zhouyp.justdid.ui.home.*
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate
import java.util.concurrent.atomic.AtomicInteger

/** Exercises the actual foreground admission helper and real DivKit HOME composition.
 * Only the manager's persistence callbacks and native business slots are test fixtures. */
@RunWith(AndroidJUnit4::class)
class ThemeForegroundRenderGateTest {
    @get:Rule val compose=createComposeRule()

    @Test fun pendingThemeRequiresForegroundAndPersistedAdmissionBeforeActualHomeReportsHealthy(){
        val context=InstrumentationRegistry.getInstrumentation().targetContext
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
        val admitted=CompletableDeferred<Boolean>()
        val beginCalls=AtomicInteger()
        val healthyCalls=AtomicInteger()
        val failedCalls=AtomicInteger()
        val foreground=mutableStateOf(false)
        val trial=ThemeSession(prepared,41,true,{beginCalls.incrementAndGet();admitted.await()},
            {healthyCalls.incrementAndGet()},{failedCalls.incrementAndGet()})
        val selected=mutableStateOf<ThemeSession?>(trial)
        val presentation=HomeContractAdapter.project(HomeUiState(isConnected=false),LocalDate.now(),style)
        val scope=HomeRenderScope(presentation,ComponentRegistry(
            {m->Box(m.height(56.dp)){Text("Actual top slot")}},
            {m,_,_->Box(m.fillMaxSize()){Text("Actual feed slot")}},
            {m->Box(m.height(56.dp)){Text("Actual composer slot")}},
            {m->Box(m.height(48.dp))}
        ),{_,_,_->HomeActionResult.Rejected("fixture")})
        compose.setContent{
            MaterialTheme(colorScheme=resolved.colors,typography=resolved.typography,shapes=resolved.shapes){
                val shown=rememberAdmittedTheme(selected.value,foreground.value,{foreground.value})
                if(shown!=null)key(shown.prepared.snapshot.key,shown.revision){
                    DynamicHome(scope,shown,foreground.value,{foreground.value})
                }else Text("Not rendering trial")
            }
        }
        compose.onNodeWithText("Not rendering trial").assertIsDisplayed()
        assertEquals(0,beginCalls.get())
        assertEquals(0,healthyCalls.get())
        compose.runOnIdle{foreground.value=true}
        compose.waitUntil(5_000){beginCalls.get()==1}
        compose.onNodeWithText("Not rendering trial").assertIsDisplayed()
        assertEquals(0,healthyCalls.get())
        admitted.complete(true)
        compose.waitUntil(10_000){healthyCalls.get()>0||failedCalls.get()>0}
        compose.onNodeWithText("Actual top slot",useUnmergedTree=true).assertIsDisplayed()
        compose.onNodeWithText("Actual feed slot",useUnmergedTree=true).assertIsDisplayed()
        compose.onNodeWithText("Actual composer slot",useUnmergedTree=true).assertIsDisplayed()
        assertEquals(1,healthyCalls.get())
        assertEquals(0,failedCalls.get())
        val denied=ThemeSession(prepared,42,true,{beginCalls.incrementAndGet();false},
            {healthyCalls.incrementAndGet()},{failedCalls.incrementAndGet()})
        compose.runOnIdle{selected.value=denied}
        compose.waitUntil(5_000){beginCalls.get()==2}
        compose.onNodeWithText("Not rendering trial").assertIsDisplayed()
        assertEquals(1,healthyCalls.get())
        compose.runOnIdle{foreground.value=false}
        compose.onNodeWithText("Not rendering trial").assertIsDisplayed()
        assertEquals(1,healthyCalls.get())
    }
}