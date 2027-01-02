package com.zhouyp.justdid.ui.theme

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import androidx.compose.ui.graphics.toArgb
import com.zhouyp.justdid.domain.theme.ThemeSnapshot
import com.zhouyp.justdid.domain.theme.ThemeCompatibility
import com.zhouyp.justdid.ui.home.HomeVisualStyle
import javax.inject.Inject
import javax.inject.Singleton

@Singleton class ThemeRuntimeValidator @Inject internal constructor(private val tokens:DtcgResolver,@ApplicationContext private val context:Context) {
    fun validate(snapshot:ThemeSnapshot){
        val docs=snapshot.documents
        val (light,dark)=tokens.resolveBoth(docs.global)
        val visualV2=ThemeCompatibility.VISUAL_V2 in snapshot.manifest.requiredCapabilities
        require(!visualV2||snapshot.manifest.minRendererVersion>=2){"Visual v2 requires renderer version 2"}
        val homeRoot=docs.home.copyRoot().asJsonObject
        HomeVisualStyle.validateAssetVariantCapability(homeRoot,snapshot.manifest.requiredCapabilities)
        // Full audit, exactly one resolution per appearance of the same strictly parsed document.
        val localLight=if(visualV2)ThemeLayout.localColors(docs.home,false,auditBothValues=false) else emptyMap()
        val localDark=if(visualV2)ThemeLayout.localColors(docs.home,true,auditBothValues=false) else emptyMap()
        val localKeys=localLight.keys
        require(localDark.keys==localKeys){"Inconsistent local color declaration"}
        snapshot.assetDir?.let{dir->
            require(dir.isDirectory)
            val files=dir.listFiles().orEmpty()
            if(files.isNotEmpty())require("assets.local.v1" in snapshot.manifest.requiredCapabilities){"Missing local assets capability"}
            files.forEach{ThemeLayout.safeAsset(dir,it.name)}
        }
        val home=ThemeLayout.check(docs.home,LayoutScope.HOME,snapshot.assetDir,visualV2,localKeys,auditBothLocalColors=false)
        require(!home.week || "home.week.v1" in snapshot.manifest.requiredCapabilities){"Missing week capability"}
        require((snapshot.dayHeaderJson==null&&snapshot.entryJson==null)||"diary.dynamic.v1" in snapshot.manifest.requiredCapabilities){"Missing diary capability"}
        // A v1 theme may omit one template. Preserve exact legacy bundled layout, never a new design.
        val day=ThemeLayout.check(docs.dayHeader?:BuiltInTheme.legacyDayDocument(context),LayoutScope.DAY,snapshot.assetDir,visualV2&&docs.dayHeader!=null,localKeys,auditBothLocalColors=false)
        val entry=ThemeLayout.check(docs.entry?:BuiltInTheme.legacyEntryDocument(context),LayoutScope.ENTRY,snapshot.assetDir,visualV2&&docs.entry!=null,localKeys,auditBothLocalColors=false)
        val homeData=mapOf("jd_home_date" to "2026-12-28","jd_selected_date" to "2026-12-28","jd_connected" to false,
            "jd_pushing" to false,"jd_can_record" to true,"jd_can_push" to false,"jd_loading" to false,"jd_empty" to false)
        val dayData=mapOf("jd_day_date" to "2026-12-28","jd_day_title" to "今天","jd_weekday" to "星期一","jd_is_today" to true,"jd_has_report" to true,
            "jd_day_number" to "28","jd_day_month" to "12月","jd_day_month_zh" to "十二月","jd_weekday_label" to "周一","jd_day_short" to "12.28","jd_day_short_slash" to "12/28","jd_day_relative_weekday" to "今天 · 周一","jd_day_relative" to "今天","jd_weekday_short" to "一","jd_day_detail" to "12月28日 周一",
            "jd_relative_visibility" to "visible","jd_today_visibility" to "visible","jd_history_visibility" to "gone","jd_day_record_count_label" to "3 条记录","jd_day_empty_text" to "","jd_day_empty_visibility" to "gone")
        val historical=dayData+mapOf("jd_day_date" to "2026-12-12","jd_day_title" to "12月12日","jd_is_today" to false,"jd_day_number" to "12",
            "jd_day_short" to "12.12","jd_day_short_slash" to "12/12","jd_day_relative_weekday" to "周六","jd_day_relative" to "","jd_day_detail" to "周六","jd_weekday_label" to "周六","jd_relative_visibility" to "gone","jd_today_visibility" to "gone","jd_history_visibility" to "visible","jd_day_record_count_label" to "2 条记录")
        val emptyToday=dayData+mapOf("jd_has_report" to false,"jd_day_record_count_label" to "0 条记录","jd_day_empty_text" to "今天还没有记录","jd_day_empty_visibility" to "visible")
        val entryData=mapOf("jd_entry_time" to "14:00","jd_entry_text" to "测试长文\nLiteral @{jd_day_title} \"quote\" <b>样例</b>","jd_entry_status" to "未同步","jd_entry_source" to "STAGING","jd_is_continuation" to false,
            "jd_entry_sync_label" to "未同步","jd_entry_is_first" to true,"jd_entry_is_last" to false,
            "jd_entry_group_time" to "14:00","jd_entry_group_sync_label" to "未同步","jd_entry_group_footer_visibility" to "gone","jd_entry_group_pending_visibility" to "gone","jd_entry_group_synced_visibility" to "gone",
            "jd_status_visibility" to "visible","jd_time_visibility" to "visible","jd_synced_visibility" to "gone","jd_day_separator_visibility" to "visible","jd_entry_is_day_first" to true,"jd_entry_is_day_last" to false)
        val reported=entryData+mapOf("jd_entry_is_day_first" to false,"jd_entry_is_day_last" to false,"jd_entry_source" to "REPORT","jd_entry_status" to "","jd_entry_sync_label" to "已同步","jd_status_visibility" to "gone","jd_synced_visibility" to "visible","jd_entry_is_last" to true,"jd_entry_group_sync_label" to "已同步","jd_entry_group_footer_visibility" to "visible","jd_entry_group_synced_visibility" to "visible")
        val continued=entryData+mapOf("jd_entry_time" to "","jd_entry_status" to "","jd_is_continuation" to true,"jd_entry_is_first" to false,"jd_entry_is_last" to true,"jd_entry_sync_label" to "","jd_entry_group_footer_visibility" to "visible","jd_entry_group_pending_visibility" to "visible",
            "jd_time_visibility" to "gone","jd_status_visibility" to "gone","jd_day_separator_visibility" to "gone","jd_entry_is_day_first" to false,"jd_entry_is_day_last" to true)
        val single=entryData+mapOf("jd_entry_is_day_first" to true,"jd_entry_is_day_last" to true,"jd_day_separator_visibility" to "gone","jd_entry_is_last" to true,"jd_entry_group_footer_visibility" to "visible","jd_entry_group_pending_visibility" to "visible")
        listOf(light,dark).forEachIndexed { i,t ->
            val global=resolvedHomeStyle(t).bindings()
            val roles=themeTextRoleStyles(t)
            val local=if(i==1)localDark else localLight
            // Both selected-mode passes execute here; inactive assets are not re-probed per pass.
            val visual=if(visualV2)HomeVisualStyle.parse(homeRoot,i==1,global,snapshot.assetDir,auditBothVariants=false) else null
            visual?.let {
                require(it.colorBindings.keys==local.keys){"Inconsistent local color declaration"}
                val f=it.feed
                ThemeLayout.checkOuterFrame(day,entry,f.number("entry_cut_top_right",0),f.number("entry_cut_bottom_left",0),
                    f.number("entry_frame_inset_left",0),f.number("entry_frame_gap_bottom",0),f.option("entry_marker_shape","none")=="diamond",
                    f.number("entry_marker_size",9),f.number("entry_rail_offset",5),f.number("entry_rail_anchor",13),f.number("day_cut_top_right",0))
            }
            // The host owns the actual horizontal feed padding and frame inset.
            // Recheck protected text geometry after resolving those native properties.
            val feedPadding=visual?.feed?.number("padding_horizontal",0)?:14
            val frameInset=visual?.feed?.number("entry_frame_inset_left",0)?:0
            ThemeLayout.checkContentWidth(day,320-2*feedPadding)
            ThemeLayout.checkContentWidth(entry,320-2*feedPadding-frameInset)
            val s=global+local
            val globalBackground=t.colors.background.toArgb()
            ThemeLayout.checkContrast(home,s,globalBackground,tokens::contrast)
            // Match HomeScreen.visualFrame: native feed paints its explicit gradient or fill.
            // Thin decorative grid/rail strokes are not the dominant text surface; their
            // placement and separation are independently verified in visual testing.
            val feedColors=if(visualV2) {
                if(visual!=null) ThemeLayout.opaqueGradientCandidates(visual.feed.gradient.ifEmpty{
                    listOf(visual.feed.argb("background")?:globalBackground)
                })
                else ThemeLayout.rootBackgroundCandidates(home,s,listOf(globalBackground))
            } else listOf(globalBackground)
            ThemeLayout.makeData(home,s+homeData+mapOf("jd_light_art_visibility" to if(i==0)"visible" else "gone","jd_dark_art_visibility" to if(i==1)"visible" else "gone"),"test-home-"+i,snapshot.assetDir,roleStyles=roles)
            listOf(dayData,historical,emptyToday).forEachIndexed { d,row->
                val style=s+dayStyleBindings(s,row.getValue("jd_is_today") as Boolean)
                ThemeLayout.checkContrast(day,style,feedColors,tokens::contrast)
                ThemeLayout.makeData(day,style+row,"test-day-$i-$d",snapshot.assetDir,"test-key",row.getValue("jd_day_date") as String,roleStyles=roles)
            }
            val groupRadius=visual?.feed?.number("day_group_radius",0)?:0
            listOf(entryData,reported,continued,single).forEachIndexed { e,row->
                val entryStyle=s+entryStyleBindings(s,row.getValue("jd_entry_source") as String)
                ThemeLayout.checkContrast(entry,entryStyle,feedColors,tokens::contrast)
                for(radius in listOf(0,groupRadius).distinct()){
                    val corners=entryDayCornersBindings(row.getValue("jd_entry_is_day_first") as Boolean,row.getValue("jd_entry_is_day_last") as Boolean,radius)
                    ThemeLayout.makeData(entry,entryStyle+row+corners,"test-entry-$i-$e-$radius",snapshot.assetDir,roleStyles=roles)
                }
            }
        }
        themeStartupLog(context,"phase=runtime_audit modes=2 ok=true")
    }
}
