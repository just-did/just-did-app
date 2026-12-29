package com.zhouyp.justdid.ui.theme

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.yandex.div.compose.DivContext
import com.yandex.div.compose.DivReporter
import com.yandex.div.compose.DivView
import com.yandex.div.compose.divConfiguration
import com.zhouyp.justdid.ui.home.HomeStyle
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.ConcurrentLinkedQueue

@RunWith(AndroidJUnit4::class)
class ThemeRuntimeRenderingTest {
    @get:Rule val compose=createComposeRule()
    @Test fun realDivKitComposeDisplaysLiteralBoundBody(){
        val raw=InstrumentationRegistry.getInstrumentation().targetContext.assets.open("themes/legacy-v1/diary/entry.json").bufferedReader().use{it.readText()}
        val layout=ThemeLayout.check(raw,LayoutScope.ENTRY,null)
        val actual="第一段真实动态日报\nLiteral @{jd_day_title} \"quote\" <b>text</b>"
        val vars=HomeStyle().bindings()+mapOf("jd_entry_time" to "14:35","jd_entry_text" to actual,
            "jd_entry_status" to "未同步","jd_entry_source" to "STAGING","jd_is_continuation" to false)
        val card=ThemeLayout.makeData(layout,vars,"actual-render-test",null)
        val errors=ConcurrentLinkedQueue<String>()
        compose.setContent{
            val base=LocalContext.current
            val div=remember(base){DivContext(base,divConfiguration{reporter=object:DivReporter(){
                override fun reportError(message:String){errors.add(message)}
                override fun reportError(e:Exception){errors.add(e.javaClass.name)}
            }})}
            CompositionLocalProvider(LocalContext provides div){DivView(card,Modifier.fillMaxWidth())}
        }
        compose.onNodeWithText("第一段真实动态日报",substring=true,useUnmergedTree=true).assertExists()
        compose.onNodeWithText("@{jd_day_title}",substring=true,useUnmergedTree=true).assertExists()
        compose.onNodeWithText("14:35",substring=true,useUnmergedTree=true).assertExists()
        compose.waitForIdle()
        assertTrue("No DivKit render errors",errors.isEmpty())
    }
}
