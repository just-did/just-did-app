package com.zhouyp.justdid.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.zhouyp.justdid.data.theme.StrictJson
import com.zhouyp.justdid.ui.home.HomeVisualStyle
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.atomic.AtomicInteger

/** Verifies the actual one-shot presentation gate and actual foreground admission
 * helper; persistence callbacks, not the security or runtime renderer, are faked. */
@RunWith(AndroidJUnit4::class)
class ThemeStartupAdmissionTest {
    @get:Rule val compose=createComposeRule()

    @Test fun firstContentWaitsAndLaterThemeChangesDoNotDisposeIt(){
        val ready=mutableStateOf(false)
        val mounts=AtomicInteger()
        val disposals=AtomicInteger()
        compose.setContent {
            MaterialTheme {
                if(rememberInitialContentAdmission(ready.value)){
                    DisposableEffect(Unit){mounts.incrementAndGet();onDispose{disposals.incrementAndGet()}}
                    Text("Actual content")
                }else ThemeStartupScreen(false)
            }
        }
        compose.onNodeWithTag("theme.startup.loading").assertIsDisplayed()
        compose.onNodeWithText("Actual content").assertDoesNotExist()
        assertEquals(0,mounts.get())
        compose.runOnIdle{ready.value=true}
        compose.onNodeWithText("Actual content").assertIsDisplayed()
        assertEquals(1,mounts.get())
        compose.runOnIdle{ready.value=false}
        compose.onNodeWithText("Actual content").assertIsDisplayed()
        compose.onNodeWithTag("theme.startup.loading").assertDoesNotExist()
        assertEquals(1,mounts.get())
        assertEquals(0,disposals.get())
    }

    @Test fun firstPendingHomeStaysNeutralUntilPersistedForegroundAdmission(){
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val snapshot=BuiltInTheme.load(context)
        val resolved=DtcgResolver().resolve(snapshot.globalJson,false)
        val local=ThemeLayout.localColors(snapshot.homeJson,false)
        val prepared=PreparedTheme(snapshot,resolved,
            ThemeLayout.check(snapshot.homeJson,LayoutScope.HOME,snapshot.assetDir,true,local.keys),
            ThemeLayout.check(requireNotNull(snapshot.dayHeaderJson),LayoutScope.DAY,snapshot.assetDir,true,local.keys),
            ThemeLayout.check(requireNotNull(snapshot.entryJson),LayoutScope.ENTRY,snapshot.assetDir,true,local.keys),
            HomeVisualStyle.parse(StrictJson.parse(snapshot.homeJson).asJsonObject,false,
                resolvedHomeStyle(resolved).bindings(),snapshot.assetDir),local,false)
        val foreground=mutableStateOf(false)
        val beginCalls=AtomicInteger()
        val decision=CompletableDeferred<Boolean>()
        val pending=ThemeSession(prepared,31,true,{beginCalls.incrementAndGet();decision.await()},{},{})
        val session=mutableStateOf<ThemeSession?>(pending)
        val mounts=AtomicInteger()
        compose.setContent {
            MaterialTheme {
                val admitted=rememberAdmittedTheme(session.value,foreground.value,{foreground.value})
                if(rememberInitialContentAdmission(admitted!=null)){
                    DisposableEffect(Unit){mounts.incrementAndGet();onDispose{}}
                    Text("Actual home")
                }else ThemeStartupScreen(false)
            }
        }
        compose.onNodeWithTag("theme.startup.loading").assertIsDisplayed()
        assertEquals(0,beginCalls.get())
        compose.runOnIdle{foreground.value=true}
        compose.waitUntil(5_000){beginCalls.get()==1}
        compose.onNodeWithTag("theme.startup.loading").assertIsDisplayed()
        compose.onNodeWithText("Actual home").assertDoesNotExist()
        assertEquals(0,mounts.get())
        decision.complete(true)
        compose.onNodeWithText("Actual home").assertIsDisplayed()
        compose.onNodeWithTag("theme.startup.loading").assertDoesNotExist()
        assertEquals(1,mounts.get())
        compose.runOnIdle{session.value=null}
        compose.onNodeWithText("Actual home").assertIsDisplayed()
        assertEquals(1,mounts.get())
    }
}
