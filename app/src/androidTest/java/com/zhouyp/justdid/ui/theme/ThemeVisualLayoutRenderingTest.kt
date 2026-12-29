package com.zhouyp.justdid.ui.theme

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.graphics.toPixelMap
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.yandex.div.compose.DivContext
import com.yandex.div.compose.DivReporter
import com.yandex.div.compose.DivView
import com.yandex.div.compose.divConfiguration
import com.zhouyp.justdid.ui.home.HomeStyle
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.ConcurrentLinkedQueue

/** Runtime proof, not just parser success: real Compose DivView from the same audited v2 grammar. */
@RunWith(AndroidJUnit4::class)
class ThemeVisualLayoutRenderingTest {
    @get:Rule val compose=createComposeRule()
    @Test fun gradientAndHorizontalBindingActuallyRender(){
        val raw="""
        {"card":{"log_id":"fidelity_proof","states":[{"state_id":0,"div":{
          "type":"container","orientation":"horizontal",
          "height":{"type":"wrap_content"},"width":{"type":"match_parent"},
          "background":[{"type":"gradient","angle":0,"colors":["#FFFFFF","@{jd_local_end}"]}],
          "border":{"corners_radius":{"top-left":4,"top-right":14,"bottom-left":14,"bottom-right":4},"stroke":{"color":"#8AA2D9","width":1}},
          "paddings":{"left":12,"right":12,"top":12,"bottom":12},
          "item_spacing":8,
          "items":[
            {"type":"text","text":"@{jd_entry_time}","text_color":"#243D78","font_size":14,"font_size_unit":"sp","width":{"type":"fixed","value":54},"height":{"type":"wrap_content"}},
            {"type":"container","orientation":"vertical","width":{"type":"match_parent","weight":1},"height":{"type":"wrap_content"},"items":[
              {"type":"text","text":"@{jd_entry_text}","text_color":"#14233A","font_size":16,"font_size_unit":"sp","width":{"type":"match_parent"},"height":{"type":"wrap_content"},"line_height":25},
              {"type":"text","text":"@{jd_entry_status}","text_color":"#59411D","font_size":12,"font_size_unit":"sp","width":{"type":"match_parent"},"height":{"type":"wrap_content"},"visibility":"@{jd_status_visibility}"}
            ]}
          ]
        }}]}}
        """.trimIndent()
        val layout=ThemeLayout.check(raw,LayoutScope.ENTRY,null,true,setOf("jd_local_end"))
        val text="主题样板的真实内容\nLiteral @{jd_day_title} is text"
        val bindings=HomeStyle().bindings()+mapOf(
            "jd_entry_time" to "09:15","jd_entry_text" to text,
            "jd_entry_status" to "未同步","jd_status_visibility" to "visible",
            "jd_local_end" to "#FFE2EBFF")
        val card=ThemeLayout.makeData(layout,bindings,"visual-gradient-proof",null)
        val errors=ConcurrentLinkedQueue<String>()
        compose.setContent {
            val base=LocalContext.current
            val div=remember(base){DivContext(base,divConfiguration{reporter=object:DivReporter(){
                override fun reportError(message:String){errors.add(message)}
                override fun reportError(e:Exception){errors.add(e.javaClass.name)}
            }})}
            CompositionLocalProvider(LocalContext provides div){DivView(card,Modifier.fillMaxWidth())}
        }
        val time=compose.onNodeWithText("09:15",useUnmergedTree=true)
        val body=compose.onNodeWithText("主题样板的真实内容",substring=true,useUnmergedTree=true)
        val status=compose.onNodeWithText("未同步",useUnmergedTree=true)
        time.assertExists();body.assertExists();status.assertExists()
        compose.waitForIdle()
        assertTrue(body.fetchSemanticsNode().boundsInRoot.left>=time.fetchSemanticsNode().boundsInRoot.right-2)
        assertTrue("No real DivKit reporter errors: $errors",errors.isEmpty())
        // Observe a genuine gradient-painted/card image (not a parser or JSON-only check).
        // Count non-white light-blue pixels sampled across the actual rendered root.
        val image=compose.onRoot().captureToImage().toPixelMap()
        var colored=0
        for(y in 0 until image.height step 3)for(x in 0 until image.width step 5){
            val c=image[x,y]
            if(c.alpha>0.9f&&c.red in 0.80f..0.98f&&c.green>0.85f&&c.blue>0.94f&&c.blue-c.red>0.025f)colored++
        }
        assertTrue("Expected a visible blue/white card gradient, sampled pixels=$colored",colored>20)
    }
}