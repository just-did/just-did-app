package com.zhouyp.justdid.ui.home

import androidx.compose.ui.graphics.Color
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.zhouyp.justdid.ui.theme.ThemeLayout
import java.io.File
import kotlin.math.pow

/** Resolved, finite, display-only native slot styling. No action or business data can be declared. */
class HomeSlotVisual internal constructor(
    private val colors: Map<String, Int>,
    private val numbers: Map<String, Int>,
    private val flags: Map<String, Boolean>,
    private val options: Map<String, String>,
    val gradient: List<Int>,
    val buttonGradient: List<Int>,
    val leadingAsset: File?,
    val titleEndAsset: File?,
    val monthBackgroundAsset: File?
) {
    fun color(name: String, fallback: Color): Color = colors[name]?.let{Color(it)} ?: fallback
    internal fun argb(name: String): Int? = colors[name]
    fun number(name: String, fallback: Int): Int = numbers[name] ?: fallback
    fun flag(name: String, fallback: Boolean): Boolean = flags[name] ?: fallback
    fun option(name: String, fallback: String): String = options[name] ?: fallback
    companion object {
        internal val EMPTY = HomeSlotVisual(emptyMap(),emptyMap(),emptyMap(),emptyMap(),emptyList(),emptyList(),null,null,null)
    }
}

class HomeVisualStyle private constructor(
    val colorBindings: Map<String, Any>,
    val topbar: HomeSlotVisual,
    val feed: HomeSlotVisual,
    val composer: HomeSlotVisual,
    val week: HomeSlotVisual
) {
    companion object {
        private val hex = Regex("#(?:[0-9a-fA-F]{6}|[fF]{2}[0-9a-fA-F]{6})")
        private val localName = Regex("jd_local_[a-z0-9_]{1,48}")
        private val ref = Regex("@\\{([a-z0-9_]{1,64})\\}")
        private val assetName = Regex("[a-zA-Z0-9_-][a-zA-Z0-9_.-]{0,75}\\.(?:png|webp)")
        private val commonColors = setOf("background","foreground","border_color")
        private val commonNumbers = mapOf("gradient_angle" to 0..360,"border_width" to 0..4,
            "radius" to 0..32,"padding_horizontal" to 0..24,"padding_vertical" to 0..24)
        private val commonOptions = mapOf("shape" to setOf("rounded","cut"),"border_edge" to setOf("all","top","bottom","none"))
        private fun objectValue(e: JsonElement?): JsonObject {
            require(e!=null&&e.isJsonObject){"Home style requires an object"}
            return e.asJsonObject
        }
        private fun stringValue(e: JsonElement?): String {
            require(e!=null&&e.isJsonPrimitive&&e.asJsonPrimitive.isString){"Home style requires a string"}
            return e.asString
        }
        private fun colorValue(s: String): Int {
            require(hex.matches(s)){"Home style color must be opaque"}
            return if(s.length==7) (s.substring(1).toLong(16) or 0xff000000).toInt()
            else s.substring(1).toLong(16).toInt()
        }
        private fun asHex(c: Int) = "#"+c.toUInt().toString(16).padStart(8,'0').uppercase()
        private fun contrast(a: Int,b: Int): Double {
            fun lum(c: Int): Double {
                fun channel(shift: Int): Double {
                    val x=((c shr shift) and 255)/255.0
                    return if(x<=0.04045)x/12.92 else ((x+0.055)/1.055).pow(2.4)
                }
                return 0.2126*channel(16)+0.7152*channel(8)+0.0722*channel(0)
            }
            val x=lum(a);val y=lum(b)
            return (maxOf(x,y)+0.05)/(minOf(x,y)+0.05)
        }
        /**
         * Resolve one legacy basename or an exact light/dark pair. Full package audits
         * validate both; current-mode preparation of an authenticated package checks only
         * the selected resource path, without probing the inactive image a second time.
         */
        internal fun resolveLocalAsset(value:JsonElement,dark:Boolean,resolve:(String)->File):File =
            resolveLocalAsset(value,dark,true,resolve)
        internal fun resolveLocalAsset(value:JsonElement,dark:Boolean,auditBothVariants:Boolean,resolve:(String)->File):File {
            fun leaf(item:JsonElement?):String=stringValue(item).also{
                require(assetName.matches(it)&&!it.contains("..")){"Invalid local slot asset"}
            }
            if(value.isJsonPrimitive&&value.asJsonPrimitive.isString)return resolve(leaf(value))
            val pair=objectValue(value)
            require(pair.keySet()==setOf("light","dark")){"Both light/dark local assets must be declared"}
            if(!auditBothVariants)return resolve(leaf(pair.get(if(dark)"dark" else "light")))
            val lightName=leaf(pair.get("light"));val darkName=leaf(pair.get("dark"))
            val light=resolve(lightName);val night=resolve(darkName)
            return if(dark)night else light
        }
        internal fun validateAssetVariantCapability(homeRoot:JsonObject,capabilities:Set<String>){
            val style=homeRoot.get("jd_style")?.let(::objectValue)?:return
            val slots=mapOf("topbar" to listOf("leading_asset","title_end_asset"),"week" to listOf("month_background_asset"))
            val paired=slots.any{(slot,keys)->
                val s=style.get(slot)?.let(::objectValue)
                keys.any{k->s?.get(k)?.isJsonObject==true}
            }
            if(paired)require(capabilities.containsAll(setOf("layout.visual.v2","assets.local.v1","assets.variant.v1"))){
                "Light/dark local assets require assets.variant.v1 with visual/local assets capabilities"
            }
        }
        /** Null means legacy package: the native renderer preserves the previous layout. */
        fun parse(homeRootJson: JsonObject, dark: Boolean, styleBindings: Map<String,Any>, assetDir: File?, auditBothVariants:Boolean=true): HomeVisualStyle? {
            if(!homeRootJson.has("jd_style"))return null
            val root=objectValue(homeRootJson.get("jd_style"))
            require(setOf("colors","topbar","feed","composer","week").containsAll(root.keySet())){"Unknown home style field"}
            val resolved=styleBindings.filterValues {it is String && hex.matches(it)}.mapValues {colorValue(it.value as String)}
            val locals=linkedMapOf<String,Int>()
            root.get("colors")?.let { e ->
                val o=objectValue(e);require(o.size()<=48){"Too many local colors"}
                o.entrySet().forEach { (key,pair) ->
                    require(localName.matches(key)&&key !in resolved){"Invalid local color name"}
                    val p=objectValue(pair);require(p.keySet()==setOf("light","dark")){"A local color needs light/dark"}
                    locals[key]=if(auditBothVariants){
                        val light=colorValue(stringValue(p.get("light")));val night=colorValue(stringValue(p.get("dark")))
                        if(dark)night else light
                    }else colorValue(stringValue(p.get(if(dark)"dark" else "light")))
                }
            }
            val palette=resolved+locals
            fun color(e:JsonElement):Int {
                val s=stringValue(e)
                val name=ref.matchEntire(s)?.groupValues?.get(1)
                return if(name!=null)requireNotNull(palette[name]){"Unknown home color role"} else colorValue(s)
            }
            fun slot(name:String,moreColors:Set<String> = emptySet(),moreNumbers:Map<String,IntRange> = emptyMap(),
                     flags:Set<String> = emptySet(),moreOptions:Map<String,Set<String>> = emptyMap(),asset:Boolean=false):HomeSlotVisual {
                val input=root.get(name)?.let(::objectValue)?:return HomeSlotVisual.EMPTY
                val colors=commonColors+moreColors;val nums=commonNumbers+moreNumbers;val opts=commonOptions+moreOptions
                val allowed=colors+nums.keys+flags+opts.keys+setOf("gradient")+(if(asset)setOf("leading_asset","title_end_asset") else emptySet())+(if(name=="composer")setOf("button_gradient")else emptySet())+(if(name=="week")setOf("month_background_asset")else emptySet())
                require(allowed.containsAll(input.keySet())){"Unknown $name style field"}
                val c=colors.filter(input::has).associateWith {color(input.get(it))}
                val n=nums.filterKeys(input::has).mapValues { (k,r) ->
                    val e=input.get(k);require(e.isJsonPrimitive&&e.asJsonPrimitive.isNumber){"Invalid $name.$k"}
                    val d=e.asDouble;require(d.isFinite()&&d==d.toInt().toDouble()&&d.toInt() in r){"Invalid $name.$k"};d.toInt()
                }
                val f=flags.filter(input::has).associateWith { k ->
                    val e=input.get(k);require(e.isJsonPrimitive&&e.asJsonPrimitive.isBoolean){"Invalid $name.$k"};e.asBoolean
                }
                val q=opts.filterKeys(input::has).mapValues { (k,values) -> stringValue(input.get(k)).also{require(it in values){"Invalid $name.$k"}} }
                fun gradient(key:String)=input.get(key)?.let {
                    require(it.isJsonArray&&it.asJsonArray.size() in 2..3){"Invalid gradient"}
                    it.asJsonArray.map(::color)
                }?:emptyList()
                fun localAsset(key:String)=input.get(key)?.let { value->
                    resolveLocalAsset(value,dark,auditBothVariants){leaf->ThemeLayout.safeAsset(assetDir,leaf)}
                }
                return HomeSlotVisual(c,n,f,q,gradient("gradient"),gradient("button_gradient"),localAsset("leading_asset"),localAsset("title_end_asset"),localAsset("month_background_asset"))
            }
            val top=slot("topbar",setOf("title_color","action_background","action_foreground","action_border_color",
                "scan_background","scan_foreground","connected_background","connected_foreground","push_background","push_foreground",
                "calendar_background","calendar_foreground","manage_background","manage_foreground",
                "scan_border_color","connected_border_color","push_border_color","calendar_border_color","manage_border_color",
                "status_foreground","status_dot_color","status_connected_dot_color"),
                mapOf("title_size" to 12..24,"status_size" to 10..16,"icon_size" to 14..26,"icon_stroke" to 1..3,"action_border_width" to 0..3,
                    "action_radius" to 0..24,"leading_size" to 16..54,"title_end_size" to 12..42,
                    "scan_border_width" to 0..3,"connected_border_width" to 0..3,"push_border_width" to 0..3,
                    "calendar_border_width" to 0..3,"manage_border_width" to 0..3),
                setOf("scan_label"),mapOf("title_font" to setOf("sans-serif","serif","monospace"),
                    "scan_style" to setOf("icon-only","label"),"layout" to setOf("single","stacked","split","title_subtitle"),
                    "action_shape" to setOf("rounded","cut")),asset=true)
            val feed=slot("feed",setOf("grid_color","grid_vertical_color","entry_rail_color","entry_grid_color","today_button_background","today_button_foreground","today_button_border_color",
                "entry_frame_border_color","entry_marker_color","entry_marker_pending_color","entry_marker_outline_color"),mapOf("grid_spacing" to 8..96,"entry_spacing" to 0..16,"grid_vertical_offset" to 0..100,"entry_rail_offset" to 0..100,"entry_rail_anchor" to 4..40,"entry_grid_spacing" to 16..64,"entry_grid_offset" to 0..64,"today_button_radius" to 0..32,"today_button_border_width" to 0..4,"day_group_radius" to 0..32,"entry_cut_top_right" to 0..12,"entry_cut_bottom_left" to 0..12,
                "entry_frame_inset_left" to 0..24,"entry_frame_gap_bottom" to 0..16,
                "entry_frame_border_width" to 0..3,"entry_marker_size" to 4..12,"day_cut_top_right" to 0..12),
                setOf("align_short_top"),mapOf("grid_axes" to setOf("x","y","both"),"today_button_align" to setOf("center","end"),"group_content" to setOf("combine","separate"),"entry_rail_end" to setOf("anchor","bottom"),"entry_marker_shape" to setOf("none","diamond")))
            val composer=slot("composer",setOf("input_background","input_foreground","input_border_color","button_background",
                "button_foreground","button_disabled_background","button_disabled_foreground","button_border_color","button_disabled_border_color"),
                mapOf("input_radius" to 0..32,"button_radius" to 0..32,"button_width" to 48..104,"gap" to 0..16,
                    "input_height" to 48..72,"button_gradient_angle" to 0..360,"button_border_width" to 0..4,"button_disabled_border_width" to 0..4),
                moreOptions=mapOf("input_style" to setOf("underline","outline","filled"),"button_style" to setOf("text","send"),"button_icon_style" to setOf("outline","filled"),"placeholder_variant" to setOf("default","today_note"),
                    "leading_icon" to setOf("none","pen"),"input_shape" to setOf("rounded","cut"),"button_shape" to setOf("rounded","cut")))
            val week=slot("week",setOf("selected_background","selected_foreground","indicator_color"),
                mapOf("cell_radius" to 0..24,"month_size" to 12..24,"weekday_size" to 10..16,
                    "month_area_height" to 48..84,"hint_size" to 10..16,"disabled_date_alpha" to 45..100,"cell_height" to 48..72),
                setOf("show_swipe_hint"),mapOf("month_alignment" to setOf("start","center")))
            fun role(name:String,default:Int)=palette[name]?:default
            val bg=role("jd_background",0xfff5f7fa.toInt()); val onBg=role("jd_on_background",0xff18202b.toInt())
            val surface=role("jd_surface",0xffffffff.toInt());val onSurface=role("jd_on_surface",0xff18202b.toInt())
            val primary=role("jd_primary",0xff24558f.toInt());val onPrimary=role("jd_on_primary",0xffffffff.toInt())
            fun check(fg:Int,bgs:List<Int>,ratio:Double=4.5) {
                val candidates=ThemeLayout.opaqueGradientCandidates(bgs)
                require(candidates.all{contrast(fg,it)>=ratio}){"Home slot text/icon contrast too low"}
                val white=0xffffffff.toInt();val fgWhite=contrast(fg,white)
                require(candidates.none{contrast(it,white)<fgWhite}||candidates.none{contrast(it,white)>fgWhite}){"Home slot gradient crosses foreground luminance"}
            }
            fun colorsFor(s:HomeSlotVisual,fallback:Int)=s.gradient.ifEmpty{listOf(s.argb("background")?:fallback)}
            val tb=colorsFor(top,bg);val tf=top.argb("foreground")?:onBg
            check(top.argb("title_color")?:tf,tb)
            for(kind in listOf("scan","connected","push","calendar","manage")) {
                val ac=top.argb("${kind}_background")?:top.argb("action_background")
                check(top.argb("${kind}_foreground")?:top.argb("action_foreground")?:tf,
                    ac?.let(::listOf)?:tb,if(kind=="scan"||kind=="connected")4.5 else 3.0)
            }
            check(feed.argb("today_button_foreground")?:onSurface,listOf(feed.argb("today_button_background")?:surface))
            if(top.option("layout","single") in setOf("split","stacked","title_subtitle")){
                val status=top.argb("status_foreground")?:tf
                val connectedStatus=top.argb("connected_foreground")?:status
                check(status,tb);check(connectedStatus,tb)
                check(top.argb("status_dot_color")?:status,tb,3.0)
                check(top.argb("status_connected_dot_color")?:connectedStatus,tb,3.0)
            }
            val cb=colorsFor(composer,surface);val cf=composer.argb("foreground")?:onSurface
            check(cf,cb)
            check(composer.argb("input_foreground")?:cf,listOf(composer.argb("input_background")?:surface))
            check(composer.argb("button_foreground")?:onPrimary,composer.buttonGradient.ifEmpty{listOf(composer.argb("button_background")?:primary)})
            if(composer.argb("button_disabled_foreground")!=null||composer.argb("button_disabled_background")!=null)
                check(composer.argb("button_disabled_foreground")?:onSurface,listOf(composer.argb("button_disabled_background")?:surface),3.0)
            check(week.argb("foreground")?:onSurface,colorsFor(week,surface))
            check(week.argb("selected_foreground")?:onPrimary,listOf(week.argb("selected_background")?:primary))
            return HomeVisualStyle(locals.mapValues{asHex(it.value)},top,feed,composer,week)
        }
    }
}
