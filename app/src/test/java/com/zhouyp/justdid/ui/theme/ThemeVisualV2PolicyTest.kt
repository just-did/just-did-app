package com.zhouyp.justdid.ui.theme

import com.zhouyp.justdid.domain.theme.ThemeCompatibility
import com.zhouyp.justdid.domain.theme.ThemeManifest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeVisualV2PolicyTest {
    private fun layout(div:String)="""{"card":{"log_id":"test","states":[{"state_id":0,"div":$div}]}}"""
    private fun entry(body:String)=layout("""{"type":"container","orientation":"vertical","width":{"type":"match_parent"},"height":{"type":"wrap_content"},"items":[$body,
        {"type":"text","text":"@{jd_entry_time}","text_color":"#121212","font_size":12,"height":{"type":"wrap_content"}},
        {"type":"text","text":"@{jd_entry_status}","text_color":"#121212","font_size":12,"height":{"type":"wrap_content"}}]}""")
    private fun body(extra:String="")="""{"type":"text","text":"@{jd_entry_text}","text_color":"#121212","font_size":16,"width":{"type":"match_parent"},"height":{"type":"wrap_content"}$extra}"""
    private fun rejected(block:()->Unit){assertTrue("unsafe layout accepted",runCatching(block).isFailure)}
    @Test fun oldTemplateStillAccepted(){
        ThemeLayout.check(entry(body()),LayoutScope.ENTRY,null)
    }
    @Test fun gradientV2AcceptedButNotLegacy(){
        val raw=entry(body(""","background":[{"type":"gradient","angle":120,"colors":["#FFFFFF","#F2F4F6"]}],"border":{"corners_radius":{"top-left":12,"bottom-right":4}}"""))
        rejected{ThemeLayout.check(raw,LayoutScope.ENTRY,null)}
        val checked=ThemeLayout.check(raw,LayoutScope.ENTRY,null,true)
        ThemeLayout.checkContrast(checked,emptyMap(),0xffffffff.toInt(),DtcgResolver()::contrast)
    }
    @Test fun rejectForegroundCrossingGradient(){
        val raw=entry(body(""","background":[{"type":"gradient","angle":120,"colors":["#FFFFFF","#000000"]}]"""))
        val checked=ThemeLayout.check(raw,LayoutScope.ENTRY,null,true)
        rejected{ThemeLayout.checkContrast(checked,emptyMap(),0xffffffff.toInt(),DtcgResolver()::contrast)}
    }
    @Test fun cannotHideMandatoryBody(){
        rejected{ThemeLayout.check(entry(body(",\"visibility\":\"@{jd_status_visibility}\"")),LayoutScope.ENTRY,null,true)}
    }
    @Test fun invalidShadowOrSpacingRejected(){
        rejected{ThemeLayout.check(entry(body(""","border":{"has_shadow":true,"shadow":{"color":"#000000","alpha":0.9,"blur":4,"offset":{"x":0,"y":1}}}""")),LayoutScope.ENTRY,null,true)}
        rejected{ThemeLayout.check(entry(body(""","paddings":{"left":999}""")),LayoutScope.ENTRY,null,true)}
    }
    @Test fun externalOrTraversalBackgroundRejected(){
        for(url in listOf("https://example.test/x.png","file:///data/user/0/x.png","jdtheme://local/assets/../secret.png")){
            val raw=entry(body(""","background":[{"type":"image","image_url":"$url"}]"""))
            rejected{ThemeLayout.check(raw,LayoutScope.ENTRY,null,true)}
        }
    }
    @Test fun localColorMustBeDeclared(){
        val raw=entry(body().replace("#121212","@{jd_local_ink}"))
        rejected{ThemeLayout.check(raw,LayoutScope.ENTRY,null,true)}
        val checked=ThemeLayout.check(raw,LayoutScope.ENTRY,null,true,setOf("jd_local_ink"))
        assertTrue("jd_local_ink" in checked.refs)
    }
    @Test fun splitDayAndRootAction(){
        val raw=layout("""{"type":"container","orientation":"horizontal","height":{"type":"wrap_content"},"actions":[{"log_id":"open_day","typed":{"type":"custom"}}],"items":[
        {"type":"text","text":"@{jd_day_number}","text_color":"#121212","font_size":16,"height":{"type":"wrap_content"}},
        {"type":"text","text":"@{jd_day_month}","text_color":"#121212","font_size":12,"height":{"type":"wrap_content"}}]}""")
        assertTrue("jd_day_number" in ThemeLayout.check(raw,LayoutScope.DAY,null,true).refs)
        rejected{ThemeLayout.check(raw.replace("jd_day_month","jd_day_relative"),LayoutScope.DAY,null,true)}
        rejected{ThemeLayout.check(raw,LayoutScope.DAY,null)}
    }
    @Test fun reservedLocalDayAndEntryPairsMustBeCompleteAndReadable(){
        val half="""{"jd_style":{"colors":{"jd_local_day_today_bg":{"light":"#FFFFFF","dark":"#000000"}}}}"""
        rejected{ThemeLayout.localColors(half,false)}
        val both="""{"jd_style":{"colors":{"jd_local_entry_pending_bg":{"light":"#FFFFFF","dark":"#000000"},"jd_local_entry_pending_fg":{"light":"#121212","dark":"#FFFFFF"}}}}"""
        assertEquals(2,ThemeLayout.localColors(both,false).size)
        assertEquals(2,ThemeLayout.localColors(both,true).size)
        val unreadable=both.replace("#121212","#FFFFFF")
        rejected{ThemeLayout.localColors(unreadable,false)}
    }
    @Test fun entryBubbleIsEntryOnly(){
        val raw=entry(body().replace("#121212","@{jd_entry_bubble_fg}"))
        assertTrue("jd_entry_bubble_fg" in ThemeLayout.check(raw,LayoutScope.ENTRY,null,true).refs)
        val day=layout("""{"type":"text","text":"@{jd_day_title}","text_color":"@{jd_entry_bubble_fg}","font_size":16,"height":{"type":"wrap_content"}}""")
        rejected{ThemeLayout.check(day,LayoutScope.DAY,null,true)}
    }
    @Test fun onlyEntrySeparatorCanUseDayGroupVisibility(){
        val entryWithSeparator=entry(body()).replace("\"items\":[","\"items\":[{\"type\":\"separator\",\"visibility\":\"@{jd_day_separator_visibility}\"},")
        assertTrue("jd_day_separator_visibility" in ThemeLayout.check(entryWithSeparator,LayoutScope.ENTRY,null,true).refs)
        val day=layout("""{"type":"container","orientation":"vertical","height":{"type":"wrap_content"},"items":[{"type":"separator","visibility":"@{jd_day_separator_visibility}"},{"type":"text","text":"@{jd_day_title}","text_color":"#121212","font_size":16,"height":{"type":"wrap_content"}}]}""")
        rejected{ThemeLayout.check(day,LayoutScope.DAY,null,true)}
    }
    @Test fun actualFeedFillNotUnrelatedGlobalSurface(){
        val day=layout("""{"type":"container","orientation":"horizontal","height":{"type":"wrap_content"},"items":[
            {"type":"text","text":"@{jd_day_title}","text_color":"#172637","font_size":16,"height":{"type":"wrap_content"}},
            {"type":"text","text":"@{jd_day_detail}","text_color":"#64748B","font_size":12,"height":{"type":"wrap_content"}}]}""")
        val checked=ThemeLayout.check(day,LayoutScope.DAY,null,true)
        val contrast=DtcgResolver()::contrast
        rejected{ThemeLayout.checkContrast(checked,emptyMap(),0xfff1f5fa.toInt(),contrast)}
        ThemeLayout.checkContrast(checked,emptyMap(),listOf(0xffffffff.toInt()),contrast)
        rejected{ThemeLayout.checkContrast(checked,emptyMap(),ThemeLayout.opaqueGradientCandidates(listOf(0xffffffff.toInt(),0xfff1f5fa.toInt())),contrast)}
    }
    @Test fun imageAncestorStillRequiresOpaqueTextSurface(){
        val checked=ThemeLayout.check(entry(body()),LayoutScope.ENTRY,null,true)
        rejected{ThemeLayout.checkContrast(checked,emptyMap(),null,DtcgResolver()::contrast)}
    }
    @Test fun chineseMonthIsValidButCannotBeHidden(){
        val raw=layout("""{"type":"container","orientation":"horizontal","height":{"type":"wrap_content"},"items":[
            {"type":"text","text":"@{jd_day_number}","text_color":"#172637","font_size":16,"height":{"type":"wrap_content"}},
            {"type":"text","text":"@{jd_day_month_zh}","text_color":"#172637","font_size":12,"height":{"type":"wrap_content"}}]}""")
        assertTrue("jd_day_month_zh" in ThemeLayout.check(raw,LayoutScope.DAY,null,true).refs)
        val hidden=raw.replace("\"font_size\":12","\"visibility\":\"@{jd_history_visibility}\",\"font_size\":12")
        rejected{ThemeLayout.check(hidden,LayoutScope.DAY,null,true)}
    }
    @Test fun artVisibilityCannotHideHomeTextOrNativeSlot(){
        val text=layout("""{"type":"text","text":"decor","text_color":"#172637","font_size":12,"height":{"type":"fixed","value":20},"visibility":"@{jd_dark_art_visibility}"}""")
        rejected{ThemeLayout.check(text,LayoutScope.HOME,null,true)}
        val slot=layout("""{"type":"custom","custom_type":"justdid.topbar","width":{"type":"match_parent"},"height":{"type":"wrap_content"},"visibility":"@{jd_light_art_visibility}"}""")
        rejected{ThemeLayout.check(slot,LayoutScope.HOME,null,true)}
    }
    @Test fun dayGradientEndRequiresReadablePairAndDayScope(){
        val lone="""{"jd_style":{"colors":{"jd_local_day_today_bg_end":{"light":"#F1F5FA","dark":"#101827"}}}}"""
        rejected{ThemeLayout.localColors(lone,false)}
        val both="""{"jd_style":{"colors":{"jd_local_day_today_bg":{"light":"#FFFFFF","dark":"#101827"},"jd_local_day_today_fg":{"light":"#172637","dark":"#FFFFFF"},"jd_local_day_today_bg_end":{"light":"#F1F5FA","dark":"#202030"}}}}"""
        assertEquals(3,ThemeLayout.localColors(both,false).size)
        assertEquals(3,ThemeLayout.localColors(both,true).size)
        rejected{ThemeLayout.localColors(both.replace("#F1F5FA","#172637"),false)}
        val day=layout("""{"type":"text","text":"@{jd_day_title}","text_color":"@{jd_day_chip_fg}","font_size":16,"height":{"type":"wrap_content"},"background":[{"type":"gradient","angle":120,"colors":["@{jd_day_chip_bg}","@{jd_day_chip_bg_end}"]}]}""")
        assertTrue("jd_day_chip_bg_end" in ThemeLayout.check(day,LayoutScope.DAY,null,true).refs)
        val badEntry=entry(body().replace("#121212","@{jd_day_chip_bg_end}"))
        rejected{ThemeLayout.check(badEntry,LayoutScope.ENTRY,null,true)}
    }
    @Test fun emptyDayVisibilityOnlyTargetsRealEmptyText(){
        val good=layout("""{"type":"container","orientation":"vertical","height":{"type":"wrap_content"},"items":[
            {"type":"text","text":"@{jd_day_title}","text_color":"#172637","font_size":16,"height":{"type":"wrap_content"}},
            {"type":"text","text":"@{jd_day_record_count_label}","text_color":"#172637","font_size":12,"height":{"type":"wrap_content"}},
            {"type":"text","text":"@{jd_day_empty_text}","visibility":"@{jd_day_empty_visibility}","text_color":"#172637","font_size":12,"height":{"type":"wrap_content"}}]}""")
        assertTrue("jd_day_empty_visibility" in ThemeLayout.check(good,LayoutScope.DAY,null,true).refs)
        rejected{ThemeLayout.check(good.replace("jd_day_empty_text","jd_weekday_label"),LayoutScope.DAY,null,true)}
        rejected{ThemeLayout.check(good.replace("jd_day_empty_visibility","jd_history_visibility"),LayoutScope.DAY,null,true)}
    }
    @Test fun entryCornerBindingsAreScopedAndDirectional(){
        val raw=entry(body(""","border":{"corners_radius":{"top-left":"@{jd_entry_day_top_radius}","bottom-right":"@{jd_entry_day_bottom_radius}"}}"""))
        val checked=ThemeLayout.check(raw,LayoutScope.ENTRY,null,true)
        assertTrue("jd_entry_day_top_radius" in checked.refs&&"jd_entry_day_bottom_radius" in checked.refs)
        rejected{ThemeLayout.check(raw.replace("jd_entry_day_top_radius","jd_entry_day_bottom_radius"),LayoutScope.ENTRY,null,true)}
        rejected{ThemeLayout.check(raw.replace("jd_entry_day_top_radius","jd_body_font_sp"),LayoutScope.ENTRY,null,true)}
        rejected{ThemeLayout.check(raw,LayoutScope.ENTRY,null)}
        val day=layout("""{"type":"text","text":"@{jd_day_title}","text_color":"#172637","font_size":16,"height":{"type":"wrap_content"},"border":{"corners_radius":{"top-left":"@{jd_entry_day_top_radius}"}}}""")
        rejected{ThemeLayout.check(day,LayoutScope.DAY,null,true)}
    }
    @Test fun mandatoryGroupFooterRequiresExactPairAndHostVisibility(){
        val raw=layout("""{"type":"container","orientation":"vertical","height":{"type":"wrap_content"},"items":[
            {"type":"text","text":"@{jd_entry_text}","text_color":"#172637","font_size":16,"height":{"type":"wrap_content"}},
            {"type":"text","text":"@{jd_entry_group_time}","visibility":"@{jd_entry_group_footer_visibility}","text_color":"#172637","font_size":12,"height":{"type":"wrap_content"}},
            {"type":"text","text":"@{jd_entry_group_sync_label}","visibility":"@{jd_entry_group_footer_visibility}","text_color":"#172637","font_size":12,"height":{"type":"wrap_content"}}]}""")
        assertTrue("jd_entry_group_footer_visibility" in ThemeLayout.check(raw,LayoutScope.ENTRY,null,true).refs)
        rejected{ThemeLayout.check(raw,LayoutScope.ENTRY,null)}
        rejected{ThemeLayout.check(raw.replace("jd_entry_group_sync_label","jd_entry_status"),LayoutScope.ENTRY,null,true)}
        rejected{ThemeLayout.check(raw.replace("jd_entry_group_footer_visibility","jd_time_visibility"),LayoutScope.ENTRY,null,true)}
        rejected{ThemeLayout.check(raw.replaceFirst("\"visibility\":\"@{jd_entry_group_footer_visibility}\",",""),LayoutScope.ENTRY,null,true)}
    }
    @Test fun outerContourProtectsActualBodyAndMarkerGutter(){
        val e=entry(body()).replaceFirst("\"items\":[","\"paddings\":{\"top\":9,\"right\":12,\"bottom\":9,\"left\":12},\"items\":[")
        val day=layout("""{"type":"container","orientation":"vertical","width":{"type":"match_parent"},"height":{"type":"wrap_content"},"items":[
            {"type":"container","orientation":"horizontal","width":{"type":"match_parent"},"height":{"type":"wrap_content"},"paddings":{"top":9,"right":9},"items":[
                {"type":"text","text":"@{jd_day_title}","text_color":"#172637","font_size":16,"height":{"type":"wrap_content"}}]}]}""")
        val d=ThemeLayout.check(day,LayoutScope.DAY,null,true)
        val safe=ThemeLayout.check(e,LayoutScope.ENTRY,null,true)
        ThemeLayout.checkOuterFrame(d,safe,9,9,12,0,true,8,5,13,9)
        val noPadding=ThemeLayout.check(entry(body()),LayoutScope.ENTRY,null,true)
        rejected{ThemeLayout.checkOuterFrame(d,noPadding,9,9,12,0,true,8,5,13,9)}
        rejected{ThemeLayout.checkOuterFrame(d,safe,9,9,10,0,true,8,5,13,9)}
        rejected{ThemeLayout.checkOuterFrame(d,safe,9,9,12,0,true,8,5,40,9)}
        val unsafeDay=ThemeLayout.check(day.replace("\"top\":9","\"top\":8"),LayoutScope.DAY,null,true)
        rejected{ThemeLayout.checkOuterFrame(unsafeDay,safe,9,9,12,0,true,8,5,13,9)}
    }
    @Test fun nativeAssetVariantRequiresExplicitCapabilityAndCompletePair(){
        val root=com.google.gson.JsonParser.parseString("""{"jd_style":{"week":{"month_background_asset":{"light":"a.png","dark":"b.webp"}}}}""").asJsonObject
        val v2=setOf(ThemeCompatibility.VISUAL_V2,"assets.local.v1")
        rejected{com.zhouyp.justdid.ui.home.HomeVisualStyle.validateAssetVariantCapability(root,v2)}
        val declared=v2+ThemeCompatibility.ASSET_VARIANT
        com.zhouyp.justdid.ui.home.HomeVisualStyle.validateAssetVariantCapability(root,declared)
        assertTrue(!v2.containsAll(declared)) // a previously compiled renderer-v2 client must reject the new required capability
        val manifest=ThemeManifest(1,1,"DTCG-2025.10","example.safe","safe","author",1,"1",8,2,declared,"global.json","home.json",null,null,"test-1",emptyList())
        ThemeCompatibility.validate(manifest,8)
        rejected{ThemeCompatibility.validate(manifest.copy(requiredCapabilities=setOf(ThemeCompatibility.VISUAL_V2,ThemeCompatibility.ASSET_VARIANT)),8)}
    }
    @Test fun nativeAssetVariantAlwaysValidatesUnselectedFileAndStrictNames(){
        fun element(s:String)=com.google.gson.JsonParser.parseString(s)
        val both=element("""{"light":"a.png","dark":"b.webp"}""")
        val seen=mutableListOf<String>()
        fun resolve(name:String):java.io.File {seen+=name;return java.io.File(name)}
        val light=com.zhouyp.justdid.ui.home.HomeVisualStyle.resolveLocalAsset(both,false,::resolve)
        assertEquals("a.png",light.name);assertEquals(listOf("a.png","b.webp"),seen)
        seen.clear()
        val dark=com.zhouyp.justdid.ui.home.HomeVisualStyle.resolveLocalAsset(both,true,::resolve)
        assertEquals("b.webp",dark.name);assertEquals(listOf("a.png","b.webp"),seen)
        seen.clear()
        val legacy=com.zhouyp.justdid.ui.home.HomeVisualStyle.resolveLocalAsset(element("\"a.png\""),true,::resolve)
        assertEquals("a.png",legacy.name);assertEquals(listOf("a.png"),seen)
        rejected{com.zhouyp.justdid.ui.home.HomeVisualStyle.resolveLocalAsset(element("""{"light":"a.png"}"""),false,::resolve)}
        rejected{com.zhouyp.justdid.ui.home.HomeVisualStyle.resolveLocalAsset(element("""{"light":"a.png","dark":"../b.png"}"""),false,::resolve)}
        rejected{com.zhouyp.justdid.ui.home.HomeVisualStyle.resolveLocalAsset(element("""{"light":"a.png","dark":"https://b.png"}"""),false,::resolve)}
        rejected{com.zhouyp.justdid.ui.home.HomeVisualStyle.resolveLocalAsset(both,false){name->if(name=="b.webp")error("missing dark asset") else java.io.File(name)}}
        rejected{com.zhouyp.justdid.ui.home.HomeVisualStyle.resolveLocalAsset(both,true){name->if(name=="a.png")error("missing light asset") else java.io.File(name)}}
    }
    @Test fun capabilityAndRendererMustAgree(){
        val old=ThemeManifest(1,1,"DTCG-2025.10","example.safe","safe","author",1,"1",7,1,setOf("diary.dynamic.v1"),"global.json","home.json",null,null,"test-1",emptyList())
        ThemeCompatibility.validate(old,8)
        rejected{ThemeCompatibility.validate(old.copy(minRendererVersion=2),8)}
        rejected{ThemeCompatibility.validate(old.copy(requiredCapabilities=setOf(ThemeCompatibility.VISUAL_V2)),8)}
        ThemeCompatibility.validate(old.copy(minRendererVersion=2,requiredCapabilities=setOf(ThemeCompatibility.VISUAL_V2)),8)
        assertEquals(2,ThemeCompatibility.RENDERER_VERSION)
    }
}
