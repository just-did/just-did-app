package com.zhouyp.justdid.ui.home

import com.google.gson.JsonParser
import org.junit.Assert.*
import org.junit.Test

class HomeVisualStyleTest {
    private val globals=HomeStyle().bindings()
    private fun parse(text:String,dark:Boolean=false) =
        HomeVisualStyle.parse(JsonParser.parseString(text).asJsonObject,dark,globals,null)

    @Test fun legacyHasNoVisualOverride() { assertNull(parse("""{"card":{}}""")) }

    @Test fun pairedLocalColorsAndSlotsResolveBothModes() {
        val json="""{"card":{},"jd_style":{
          "colors":{"jd_local_ink":{"light":"#FFFFFF","dark":"#000000"},
                    "jd_local_band":{"light":"#162B3A","dark":"#EEFFFF"}},
          "topbar":{"background":"@{jd_local_band}","foreground":"@{jd_local_ink}",
                    "scan_label":true,"title_size":17,"action_radius":0},
          "feed":{"background":"#FFFFFF","grid_color":"#EEEEEE","grid_axes":"x",
                  "grid_vertical_offset":40,"grid_vertical_color":"#DADADA","entry_rail_color":"#C0C0C0","entry_rail_offset":48,"entry_rail_anchor":12,"today_button_radius":16,"today_button_align":"end","day_group_radius":12,"group_content":"separate","entry_rail_end":"bottom","entry_cut_top_right":9,"entry_cut_bottom_left":6,
                  "entry_frame_inset_left":12,"entry_frame_gap_bottom":8,"entry_frame_border_color":"#AAAAAA","entry_frame_border_width":1,
                  "entry_marker_shape":"diamond","entry_marker_size":8,"entry_marker_color":"#222222",
                  "entry_marker_pending_color":"#AA2222","entry_marker_outline_color":"#FFFFFF","day_cut_top_right":10,"align_short_top":true},
          "composer":{"button_style":"send","button_icon_style":"outline","placeholder_variant":"today_note","input_style":"underline","button_radius":23},
          "week":{"cell_radius":10,"month_area_height":64,"month_alignment":"start","show_swipe_hint":true,"hint_size":12,"disabled_date_alpha":75,"cell_height":66}
        }}"""
        val light=requireNotNull(parse(json));val dark=requireNotNull(parse(json,true))
        assertEquals("#FF162B3A",light.colorBindings["jd_local_band"])
        assertEquals("#FFEEFFFF",dark.colorBindings["jd_local_band"])
        assertTrue(light.topbar.flag("scan_label",false))
        assertEquals(40,light.feed.number("grid_vertical_offset",0))
        assertEquals(48,light.feed.number("entry_rail_offset",0))
        assertEquals(12,light.feed.number("entry_rail_anchor",0))
        assertEquals("end",light.feed.option("today_button_align","center"))
        assertEquals(12,light.feed.number("day_group_radius",0))
        assertEquals("separate",light.feed.option("group_content","combine"))
        assertEquals("outline",light.composer.option("button_icon_style","filled"))
        assertEquals("bottom",light.feed.option("entry_rail_end","anchor"))
        assertEquals(9,light.feed.number("entry_cut_top_right",0))
        assertEquals(6,light.feed.number("entry_cut_bottom_left",0))
        assertEquals(12,light.feed.number("entry_frame_inset_left",0))
        assertEquals(8,light.feed.number("entry_frame_gap_bottom",0))
        assertEquals(1,light.feed.number("entry_frame_border_width",0))
        assertEquals("diamond",light.feed.option("entry_marker_shape","none"))
        assertEquals(8,light.feed.number("entry_marker_size",4))
        assertEquals(10,light.feed.number("day_cut_top_right",0))
        assertEquals("today_note",light.composer.option("placeholder_variant","default"))
        assertEquals(64,light.week.number("month_area_height",48))
        assertEquals("start",light.week.option("month_alignment","center"))
        assertTrue(light.week.flag("show_swipe_hint",false))
        assertEquals(75,light.week.number("disabled_date_alpha",45))
        assertEquals("send",light.composer.option("button_style","text"))
    }

    @Test fun forgedFieldsExcessiveDimensionsAndLowContrastFailClosed() {
        listOf(
            """{"jd_style":{"topbar":{"action":"network"}}}""",
            """{"jd_style":{"composer":{"button_width":200}}}""",
            """{"jd_style":{"feed":{"background":"@{jd_entry_text}"}}}""",
            """{"jd_style":{"colors":{"jd_local_bad":{"light":"#FFFFFF"}}}}""",
            """{"jd_style":{"colors":{"jd_local_bad":{"light":"#00112233","dark":"#FFFFFF"}}}}""",
            """{"jd_style":{"topbar":{"background":"#FFFFFF","foreground":"#FFFFFF"}}}""",
            """{"jd_style":{"topbar":{"leading_asset":"../../bad.png"}}}""",
            """{"jd_style":{"feed":{"grid_spacing":0}}}""",
            """{"jd_style":{"feed":{"entry_rail_anchor":41}}}""",
            """{"jd_style":{"feed":{"entry_cut_top_right":13}}}""",
            """{"jd_style":{"feed":{"entry_marker_shape":"star"}}}""",
            """{"jd_style":{"feed":{"entry_marker_pending_color":"#00112233"}}}"""
        ).forEach { text -> assertTrue("Should reject: $text",runCatching{parse(text)}.isFailure) }
    }
    @Test fun currentNativeAppearanceOnlyProbesSelectedVariantAndPreservesLegacyFullAudit(){
        val asset=JsonParser.parseString("""{"light":"day.png","dark":"night.webp"}""")
        val probed=mutableListOf<String>()
        fun read(name:String):java.io.File{probed+=name;return java.io.File(name)}
        assertEquals("day.png",HomeVisualStyle.resolveLocalAsset(asset,false,false,::read).name)
        assertEquals(listOf("day.png"),probed)
        probed.clear()
        assertEquals("night.webp",HomeVisualStyle.resolveLocalAsset(asset,true,false,::read).name)
        assertEquals(listOf("night.webp"),probed)
        probed.clear()
        HomeVisualStyle.resolveLocalAsset(asset,false,::read)
        assertEquals(listOf("day.png","night.webp"),probed)
        val invalid=JsonParser.parseString("""{"jd_style":{"colors":{"jd_local_test":{"light":"#FFFFFF","dark":"bad"}}}}""").asJsonObject
        assertNotNull(HomeVisualStyle.parse(invalid,false,globals,null,auditBothVariants=false))
        assertTrue(runCatching{HomeVisualStyle.parse(invalid,true,globals,null,auditBothVariants=false)}.isFailure)
        assertTrue(runCatching{HomeVisualStyle.parse(invalid,false,globals,null)}.isFailure)
    }

}
