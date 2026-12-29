package com.zhouyp.justdid.ui.theme

import com.zhouyp.justdid.ui.home.HomeVisualStyle
import com.google.gson.JsonParser
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeWidthBudgetTest {
    private fun text(value:String,width:String="""{"type":"wrap_content"}""") =
        """{"type":"text","text":"$value","font_size":16,"text_color":"#121212","height":{"type":"wrap_content"},"width":$width}"""
    private fun container(items:String,orientation:String="vertical",extra:String="")=
        """{"type":"container","orientation":"$orientation","height":{"type":"wrap_content"},"width":{"type":"match_parent"},"items":[$items]$extra}"""
    private fun layout(div:String)="""{"card":{"log_id":"budget-test","states":[{"state_id":0,"div":$div}]}}"""
    private val body=text("@{jd_entry_text}","""{"type":"match_parent","weight":1}""")
    private val time=text("@{jd_entry_time}","""{"type":"fixed","value":48}""")
    private val status=text("@{jd_entry_status}")
    private fun check(div:String)=ThemeLayout.check(layout(div),LayoutScope.ENTRY,null,true)
    private fun rejected(block:()->Unit){assertTrue("unsafe geometry accepted",runCatching(block).isFailure)}

    @Test fun reasonableHorizontalBodyReservesText(){
        ThemeLayout.checkContentWidth(check(container("$time,$body,$status","horizontal")),280)
    }
    @Test fun fixedSiblingCannotConsumeViewport(){
        val large=text("decor","""{"type":"fixed","value":400}""")
        rejected{check(container("$large,$time,$body,$status","horizontal"))}
    }
    @Test fun nativeInsetsMustBeIncluded(){
        val decor=text("decor","""{"type":"fixed","value":140}""")
        val checked=check(container("$decor,$time,$body,$status","horizontal"))
        rejected{ThemeLayout.checkContentWidth(checked,280)}
    }
    @Test fun declaredWeightsCannotHideBody(){
        val other=text("decoration","""{"type":"match_parent","weight":8}""")
        rejected{check(container("$other,$time,$body,$status","horizontal"))}
    }
    @Test fun accumulatedPaddingCannotHideBody(){
        var nested=container("$time,$body,$status","horizontal")
        repeat(5){nested=container(nested,extra=""", "paddings":{"left":24,"right":24}""")}
        rejected{check(nested)}
    }
    @Test fun literalDecorationCannotConsumeBody(){
        val large=text("中".repeat(30))
        rejected{check(container("$large,$time,$body,$status","horizontal"))}
    }
    @Test fun nativeGradientChecksInteriorConservatively(){
        // Both red and green endpoints pass black 4.5:1, interior can be darker.
        val root=JsonParser.parseString("""{"jd_style":{"topbar":{"gradient":["#FF0000","#009000"],"foreground":"#000000","title_color":"#000000"}}}""").asJsonObject
        // The public parser uses a strict native gradient key; check lower-bound candidates directly too.
        val stops=listOf(0xffff0000.toInt(),0xff009000.toInt())
        val ratio=DtcgResolver()::contrast
        assertTrue(stops.all{ratio(0xff000000.toInt(),it)>=4.5})
        assertTrue(ThemeLayout.opaqueGradientCandidates(stops).any{ratio(0xff000000.toInt(),it)<4.5})
        val palette=mapOf("jd_background" to "#FFFFFFFF","jd_on_background" to "#FF000000")
        val control=JsonParser.parseString(root.toString().replace("#FF0000","#FFFFFF").replace("#009000","#F0F0F0")).asJsonObject
        HomeVisualStyle.parse(control,false,palette,null)
        val failure=runCatching{HomeVisualStyle.parse(root,false,palette,null)}.exceptionOrNull()
        assertTrue(failure?.message?.contains("contrast too low")==true)
    }
}
