package com.zhouyp.justdid.ui.theme

import android.graphics.BitmapFactory
import android.net.Uri
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.zhouyp.justdid.data.theme.ThemeJsonDocument
import com.zhouyp.justdid.ui.home.HomeSlot
import com.yandex.div.data.DivParsingEnvironment
import com.yandex.div.json.ParsingErrorLogger
import com.yandex.div.json.expressions.Expression
import com.yandex.div2.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import kotlin.math.roundToInt

internal enum class LayoutScope { HOME, DAY, ENTRY }
internal data class CheckedLayout(val document:ThemeJsonDocument,val scope:LayoutScope,val week:Boolean,val refs:Set<String>,val visualV2:Boolean=false)
internal data class ThemeTextRoleStyle(val fontFamily:String,val fontWeight:Int,val lineHeight:Int,val letterSpacing:Double)
internal fun themeTextRoleStyles(resolved:ResolvedTheme):Map<String,ThemeTextRoleStyle>{
    fun role(style:androidx.compose.ui.text.TextStyle):ThemeTextRoleStyle {
        val family=when(style.fontFamily){
            androidx.compose.ui.text.font.FontFamily.Serif->"serif"
            androidx.compose.ui.text.font.FontFamily.Monospace->"monospace"
            else->"sans-serif"
        }
        val size=style.fontSize.value.takeIf{it.isFinite()}?:16f
        val line=(style.lineHeight.value.takeIf{it.isFinite()}?:size*1.5f).roundToInt().coerceIn(10,72)
        val spacing=(style.letterSpacing.value.takeIf{it.isFinite()}?:0f).toDouble().coerceIn(0.0,2.0)
        return ThemeTextRoleStyle(family,style.fontWeight?.weight?.coerceIn(100,900)?:400,line,spacing)
    }
    val t=resolved.typography
    return mapOf("jd_body_font_sp" to role(t.bodyMedium),"jd_title_small_sp" to role(t.titleSmall),"jd_label_sp" to role(t.labelMedium))
}

/** Audited DivKit subset; author JSON never declares variables, executable actions or arbitrary image URIs. */
internal object ThemeLayout {
    val colorKeys=setOf("jd_surface","jd_on_surface","jd_status_color","jd_primary","jd_on_primary","jd_background","jd_on_background","jd_surface_variant","jd_on_surface_variant","jd_outline","jd_secondary","jd_on_secondary","jd_pending")
    val sizeKeys=setOf("jd_body_font_sp","jd_title_small_sp","jd_label_sp")
    private val homeKeys=setOf("jd_home_date","jd_selected_date","jd_connected","jd_pushing","jd_can_record","jd_can_push","jd_loading","jd_empty")
    private val dayKeys=setOf("jd_day_date","jd_day_title","jd_weekday","jd_is_today","jd_has_report")
    private val entryKeys=setOf("jd_entry_time","jd_entry_text","jd_entry_status","jd_entry_source","jd_is_continuation")
    private val visualDayColorKeys=setOf("jd_day_accent","jd_day_chip_bg","jd_day_chip_bg_end","jd_day_chip_fg")
    private val visualEntryColorKeys=setOf("jd_entry_bubble_bg","jd_entry_bubble_fg")
    private val localColorName=Regex("^jd_local_[a-z0-9_]{1,48}$")
    private val dayVisualText=setOf("jd_day_number","jd_day_month","jd_day_short","jd_day_relative","jd_weekday_short","jd_day_detail","jd_day_month_zh","jd_weekday_label","jd_day_record_count_label","jd_day_empty_text","jd_day_short_slash","jd_day_relative_weekday")
    private val entryVisualText=setOf("jd_entry_sync_label","jd_entry_group_time","jd_entry_group_sync_label")
    private val visibilityKeys=setOf("jd_status_visibility","jd_time_visibility","jd_relative_visibility","jd_today_visibility","jd_history_visibility","jd_synced_visibility","jd_day_separator_visibility","jd_light_art_visibility","jd_dark_art_visibility","jd_entry_group_footer_visibility","jd_entry_group_pending_visibility","jd_entry_group_synced_visibility")
    private val requiredDayFields=setOf("jd_day_title","jd_day_short","jd_day_short_slash","jd_day_number","jd_day_month","jd_day_month_zh")
    private val requiredEntryFields=setOf("jd_entry_text","jd_entry_time","jd_entry_status","jd_entry_sync_label","jd_entry_group_time","jd_entry_group_sync_label")
    private val protectedContentFields=requiredDayFields+requiredEntryFields+setOf("jd_day_record_count_label","jd_day_empty_text")
    private val entryRadiusKeys=setOf("jd_entry_day_top_radius","jd_entry_day_bottom_radius")
    internal fun localColors(homeJson:String,dark:Boolean):Map<String,Any> =
        localColors(ThemeJsonDocument.parse(homeJson),dark)

    internal fun declaredLocalColorKeys(document:ThemeJsonDocument):Set<String> =
        localColorPairs(obj(document.copyRoot())).keys

    /** Validate declaration shape regardless of appearance. Resolving a single
     * approved mode need not examine the other mode's color values or contrast. */
    private fun localColorPairs(root:JsonObject):Map<String,Pair<String,String>> {
        val style=root.get("jd_style")?.let{obj(it)} ?: return emptyMap()
        keys(style,setOf("colors","topbar","feed","composer","week"))
        val colors=style.get("colors")?.let{obj(it)}?:return emptyMap()
        require(colors.size()<=32){"Too many theme-local colors"}
        val pairs=colors.entrySet().associate{(name,value)->
            require(localColorName.matches(name)){"Invalid theme-local color name"}
            val pair=obj(value);keys(pair,setOf("light","dark"))
            name to (str(pair.get("light")) to str(pair.get("dark")))
        }
        for(prefix in listOf("jd_local_day_today","jd_local_day_history","jd_local_entry_pending","jd_local_entry_synced")){
            val bg=pairs.containsKey(prefix+"_bg")
            val fg=pairs.containsKey(prefix+"_fg")
            require(bg==fg){"Local day/entry foreground and background must be paired: "+prefix}
            if(prefix.startsWith("jd_local_day_")&&pairs.containsKey(prefix+"_bg_end"))
                require(bg&&fg){"Gradient end requires paired day background and foreground: "+prefix}
        }
        return pairs
    }

    internal fun localColors(document:ThemeJsonDocument,dark:Boolean,auditBothValues:Boolean=true):Map<String,Any> =
        resolveLocalColors(localColorPairs(obj(document.copyRoot())),dark,auditBothValues)

    private fun resolveLocalColors(pairs:Map<String,Pair<String,String>>,dark:Boolean,auditBothValues:Boolean):Map<String,Any> {
        val resolved=pairs.mapValues{(_,pair)->
            if(auditBothValues){fixedColor(pair.first);fixedColor(pair.second)}
            else fixedColor(if(dark)pair.second else pair.first)
            if(dark)pair.second else pair.first
        }
        val resolver=DtcgResolver()
        for(prefix in listOf("jd_local_day_today","jd_local_day_history","jd_local_entry_pending","jd_local_entry_synced")){
            val bg=resolved[prefix+"_bg"]
            val fg=resolved[prefix+"_fg"]
            if(bg!=null&&fg!=null)require(resolver.contrast(fixedColor(bg),fixedColor(fg))>=4.5){"Local day/entry pair contrast is too low: "+prefix}
            if(prefix.startsWith("jd_local_day_"))resolved[prefix+"_bg_end"]?.let{end->
                require(bg!=null&&fg!=null){"Gradient end requires paired day background and foreground: "+prefix}
                require(resolver.contrast(fixedColor(end),fixedColor(fg))>=4.5){"Local day gradient end contrast is too low: "+prefix}
            }
        }
        return resolved
    }
    private val horizontal=setOf("left","center","right","start","end")
    private val vertical=setOf("top","center","bottom")
    private val arrangements=setOf("space-around","space-between","space-evenly")
    private val identifier = Regex("[a-z_0-9]+")
    private val opaqueColorPattern=Regex("^#[0-9a-fA-F]{6}([0-9a-fA-F]{2})?$")
    private val HEX="0123456789abcdef"
    private val assetPattern=Regex("^jdtheme://local/assets/([a-zA-Z0-9_-][a-zA-Z0-9_.-]{0,75}\\.(?:png|webp))$")
    private val common=setOf("type","width","height","paddings","margins","background","border","alignment_horizontal","alignment_vertical")
    private fun obj(e:JsonElement?):JsonObject {require(e!=null&&e.isJsonObject){"布局必须为对象"};return e.asJsonObject}
    private fun str(e:JsonElement?):String {require(e!=null&&e.isJsonPrimitive&&e.asJsonPrimitive.isString){"布局必须为字符串"};return e.asString}
    private fun keys(o:JsonObject,allowed:Set<String>){require(allowed.containsAll(o.keySet())){"不支持的布局属性："+(o.keySet()-allowed)}}
    private fun num(e:JsonElement?,min:Int,max:Int):Int {
        require(e!=null&&e.isJsonPrimitive&&e.asJsonPrimitive.isNumber){"布局数值错误"}
        val n=e.asDouble;require(n.isFinite()&&n==n.toInt().toDouble()&&n in min.toDouble()..max.toDouble()){"布局尺寸超限"};return n.toInt()
    }
    private fun real(e:JsonElement?,min:Double,max:Double):Double {
        require(e!=null&&e.isJsonPrimitive&&e.asJsonPrimitive.isNumber)
        return e.asDouble.also{require(it.isFinite()&&it in min..max){"Layout number out of range"}}
    }
    private fun dim(e:JsonElement?,max:Int=480,visualV2:Boolean=false,flex:Boolean=false):String {
        val o=obj(e);val t=str(o.get("type"))
        when(t){
            "fixed"->{keys(o,setOf("type","value"));num(o.get("value"),1,max)}
            "match_parent"->{keys(o,if(visualV2&&flex)setOf("type","weight") else setOf("type"));o.get("weight")?.let{num(it,1,8)}}
            "wrap_content"->{keys(o,if(visualV2&&flex)setOf("type","constrained") else setOf("type"));o.get("constrained")?.let{require(it.isJsonPrimitive&&it.asJsonPrimitive.isBoolean)}}
            else->error("Unsupported layout dimension")
        }
        return t
    }
    private fun spaces(e:JsonElement,max:Int){val o=obj(e);keys(o,setOf("top","bottom","left","right"));o.entrySet().forEach{num(it.value,0,max)}}
    internal fun fixedColor(s:String):Int{
        require(opaqueColorPattern.matches(s)){"非法颜色"}
        val bits=s.substring(1).toLong(16);val argb=if(s.length==7)bits or 0xff000000 else bits
        require(argb ushr 24==255L){"颜色必须不透明"};return argb.toInt()
    }
    private fun variable(s:String):String? = if(s.length >= 4 && s.startsWith("@{") && s.endsWith("}")) s.substring(2,s.length-1).takeIf{it.length <= 64 && identifier.matches(it)} else null
    internal fun safeAsset(dir:File?,name:String):File{
        require(dir!=null&&!name.contains("..")){"缺少主题本地素材"}
        val root=dir.canonicalFile;val file=File(root,name).canonicalFile
        require(file.parentFile==root&&file.isFile&&file.length() in 1..(10L*1024*1024)){"主题素材不可用"}
        val opts=BitmapFactory.Options().apply{inJustDecodeBounds=true};BitmapFactory.decodeFile(file.path,opts)
        require(opts.outWidth>0&&opts.outHeight>0&&opts.outWidth.toLong()*opts.outHeight<=8_000_000L){"主题图片尺寸超限"}
        require(opts.outMimeType=="image/png"||opts.outMimeType=="image/webp"){"主题图片格式不支持"}
        return file
    }
    fun check(raw:String,scope:LayoutScope,assetDir:File?,visualV2:Boolean=false,localColorKeys:Set<String> = emptySet(),
              auditBothLocalColors:Boolean=true):CheckedLayout =
        check(ThemeJsonDocument.parse(raw),scope,assetDir,visualV2,localColorKeys,auditBothLocalColors)

    fun check(document:ThemeJsonDocument,scope:LayoutScope,assetDir:File?,visualV2:Boolean=false,
              localColorKeys:Set<String> = emptySet(),auditBothLocalColors:Boolean=true):CheckedLayout {
        val root=obj(document.copyRoot())
        keys(root,if(visualV2&&scope==LayoutScope.HOME)setOf("card","jd_style") else setOf("card"))
        require(localColorKeys.all(localColorName::matches)&&localColorKeys.size<=32)
        if(root.has("jd_style")){
            require(visualV2&&scope==LayoutScope.HOME)
            val pairs=localColorPairs(root)
            require(pairs.keys==localColorKeys)
            if(auditBothLocalColors){
                resolveLocalColors(pairs,false,true)
                resolveLocalColors(pairs,true,true)
            }
        }
        val card=obj(root.get("card"));keys(card,setOf("log_id","states"))
        require(str(card.get("log_id")).matches(Regex("[a-zA-Z0-9_.-]{1,80}")))
        val states=card.getAsJsonArray("states");require(states.size()==1)
        val state=obj(states[0]);keys(state,setOf("state_id","div"));num(state.get("state_id"),0,0)
        val div=obj(state.get("div"));val refs=linkedSetOf<String>();val used=mutableMapOf<String,Int>();val slots=mutableListOf<String>();var count=0
        val allowedText=when(scope){
            LayoutScope.HOME->setOf("jd_home_date","jd_selected_date")
            LayoutScope.DAY->setOf("jd_day_date","jd_day_title","jd_weekday")+(if(visualV2)dayVisualText else emptySet())
            LayoutScope.ENTRY->setOf("jd_entry_time","jd_entry_text","jd_entry_status","jd_entry_source")+(if(visualV2)entryVisualText else emptySet())
        }
        val allowedColors=colorKeys+(if(visualV2)(when(scope){LayoutScope.DAY->visualDayColorKeys;LayoutScope.ENTRY->visualEntryColorKeys;LayoutScope.HOME->emptySet()})+localColorKeys else emptySet())
        fun ref(s:String,allowed:Set<String>,literal:()->Unit){val n=variable(s);if(n!=null){require(n in allowed){"Unsupported binding: "+n};refs+=n;used[n]=(used[n]?:0)+1}else{require(!s.contains("@{")){"Only direct references are permitted"};literal()}}
        fun color(e:JsonElement){val s=str(e);ref(s,allowedColors){fixedColor(s)}}
        fun location(e:JsonElement?){val name=assetPattern.matchEntire(str(e))?.groupValues?.get(1)?:error("Image must be a signed local theme asset");safeAsset(assetDir,name)}
        fun sizeList(e:JsonElement?):com.google.gson.JsonArray {require(e!=null&&e.isJsonArray&&e.asJsonArray.size() in 2..6);return e.asJsonArray}
        fun background(e:JsonElement){
            require(e.isJsonArray&&e.asJsonArray.size() in 1..(if(visualV2)2 else 1))
            var photos=0
            e.asJsonArray.forEach{
                val b=obj(it)
                when(str(b.get("type"))){
                    "solid"->{keys(b,setOf("type","color"));color(b.get("color"))}
                    "gradient"->{
                        require(visualV2);keys(b,setOf("type","angle","colors","color_map"))
                        num(b.get("angle"),0,360);require(b.has("colors") xor b.has("color_map"))
                        if(b.has("colors"))sizeList(b.get("colors")).forEach(::color)
                        else {var previous=-1.0;sizeList(b.get("color_map")).forEach{point->
                            val p=obj(point);keys(p,setOf("color","position"))
                            val pos=real(p.get("position"),0.0,1.0);require(pos>previous);previous=pos;color(p.get("color"))
                        }}
                    }
                    "image"->{
                        require(visualV2&&++photos<=1)
                        keys(b,setOf("type","image_url","scale","alpha","content_alignment_horizontal","content_alignment_vertical"))
                        location(b.get("image_url"));b.get("scale")?.let{require(str(it) in setOf("stretch","fit","fill","no_scale"))}
                        b.get("alpha")?.let{real(it,0.0,1.0)}
                        b.get("content_alignment_horizontal")?.let{require(str(it) in horizontal)}
                        b.get("content_alignment_vertical")?.let{require(str(it) in vertical)}
                    }
                    else->error("Unsupported background")
                }
            }
        }
        fun border(e:JsonElement){
            val b=obj(e);keys(b,setOf("corner_radius","stroke")+(if(visualV2)setOf("corners_radius","has_shadow","shadow") else emptySet()))
            b.get("corner_radius")?.let{num(it,0,32)}
            b.get("corners_radius")?.let{
                require(!b.has("corner_radius"));val c=obj(it)
                keys(c,setOf("top-left","top-right","bottom-left","bottom-right"));require(c.size()>0)
                c.entrySet().forEach{(corner,value)->
                    if(value.isJsonPrimitive&&value.asJsonPrimitive.isString){
                        require(visualV2&&scope==LayoutScope.ENTRY){"Dynamic corner radius is entry-only"}
                        val allowed=if(corner.startsWith("top-"))"jd_entry_day_top_radius" else "jd_entry_day_bottom_radius"
                        ref(str(value),setOf(allowed)){error("Corner radius must use the corresponding day-group boundary binding")}
                    }else num(value,0,32)
                }
            }
            b.get("stroke")?.let{val s=obj(it);keys(s,setOf("color","width"));color(s.get("color"));num(s.get("width"),1,4)}
            b.get("has_shadow")?.let{require(it.isJsonPrimitive&&it.asJsonPrimitive.isBoolean&&it.asBoolean&&b.has("shadow"))}
            b.get("shadow")?.let{
                require(b.get("has_shadow")?.asBoolean==true)
                val s=obj(it);keys(s,setOf("color","alpha","blur","offset"));color(s.get("color"))
                real(s.get("alpha"),0.0,0.5);num(s.get("blur"),0,16)
                val offset=obj(s.get("offset"));keys(offset,setOf("x","y"));num(offset.get("x"),-8,8);num(offset.get("y"),-8,8)
            }
        }
        fun action(e:JsonElement,ok:Boolean) {
            require(ok&&e.isJsonArray&&e.asJsonArray.size()==1){"Only host day action permitted"}
            val a=obj(e.asJsonArray[0]);keys(a,setOf("log_id","typed"));require(str(a.get("log_id"))=="open_day")
            val typed=obj(a.get("typed"));keys(typed,setOf("type"));require(str(typed.get("type"))=="custom")
        }
        fun node(o:JsonObject,depth:Int):Set<String>{
            require(++count<=256&&depth<=20){"Layout node limit"}
            val t=str(o.get("type"))
            val visualCommon=if(visualV2)setOf("visibility") else emptySet()
            when(t){
                "container"->keys(o,common+setOf("orientation","items")+(if(visualV2)setOf("content_alignment_horizontal","content_alignment_vertical","item_spacing","actions") else emptySet()))
                "text"->keys(o,common+visualCommon+setOf("text","text_color","font_size","font_size_unit","font_weight","font_family","text_alignment_horizontal","text_alignment_vertical","line_height","letter_spacing","actions")+(if(visualV2)setOf("font_weight_value") else emptySet()))
                "image"->keys(o,common+visualCommon+setOf("image_url","scale")+(if(visualV2)setOf("content_alignment_horizontal","content_alignment_vertical") else emptySet()))
                "separator"->keys(o,common+visualCommon+setOf("delimiter_style"))
                "custom"->keys(o,setOf("type","custom_type","width","height"))
                else->error("Unsupported layout node: "+t)
            }
            val flex=visualV2&&depth>0&&t!="custom"
            o.get("width")?.let{dim(it,400,visualV2,flex)}
            val maxHeight=if(scope==LayoutScope.HOME)240 else if(visualV2)96 else 80
            val height=o.get("height")?.let{dim(it,maxHeight,visualV2,false)}
            if(!visualV2&&scope!=LayoutScope.HOME&&(t=="text"||t=="container")&&height!=null)require(height=="wrap_content")
            o.get("paddings")?.let{spaces(it,24)};o.get("margins")?.let{spaces(it,20)}
            o.get("alignment_horizontal")?.let{require(str(it) in horizontal)}
            o.get("alignment_vertical")?.let{require(str(it) in vertical)}
            o.get("background")?.let(::background);o.get("border")?.let(::border)
            val contained=linkedSetOf<String>()
            when(t){
                "container"->{
                    require(str(o.get("orientation")) in setOf("vertical","horizontal"))
                    o.get("content_alignment_horizontal")?.let{require(str(it) in horizontal+arrangements)}
                    o.get("content_alignment_vertical")?.let{require(str(it) in vertical+arrangements)}
                    o.get("item_spacing")?.let{num(it,0,24)}
                    val children=o.getAsJsonArray("items");require(children.size() in 1..64)
                    children.forEach{contained+=node(obj(it),depth+1)}
                    o.get("actions")?.let{action(it,visualV2&&scope==LayoutScope.DAY&&depth==0)}
                }
                "text"->{
                    val s=str(o.get("text"));val textBinding=variable(s);ref(s,allowedText){require(s.length<=180)}
                    if(textBinding!=null)contained+=textBinding
                    if(textBinding in setOf("jd_entry_group_time","jd_entry_group_sync_label")){
                        require(visualV2&&scope==LayoutScope.ENTRY&&variable(str(o.get("visibility")))=="jd_entry_group_footer_visibility"){"Group footer must use the host's group-end visibility"}
                    }
                    color(o.get("text_color"))
                    val sz=o.get("font_size")?:error("Font size required")
                    if(sz.isJsonPrimitive&&sz.asJsonPrimitive.isString)ref(sz.asString,sizeKeys){error("Invalid font binding")}else num(sz,10,32)
                    o.get("font_size_unit")?.let{require(str(it)=="sp")}
                    o.get("font_weight")?.let{require(str(it) in setOf("light","regular","medium","bold"))}
                    o.get("font_weight_value")?.let{require(!o.has("font_weight"));num(it,100,900)}
                    o.get("font_family")?.let{require(str(it) in setOf("sans-serif","serif","monospace"))}
                    o.get("text_alignment_horizontal")?.let{require(str(it) in horizontal)}
                    o.get("text_alignment_vertical")?.let{require(str(it) in vertical)}
                    o.get("line_height")?.let{num(it,10,64)}
                    o.get("letter_spacing")?.let{real(it,0.0,2.0)}
                    if((visualV2&&textBinding in protectedContentFields)||(!visualV2&&textBinding in setOf("jd_entry_text","jd_day_title")))require(height=="wrap_content"){"Mandatory text cannot be clipped"}
                    o.get("actions")?.let{action(it,scope==LayoutScope.DAY&&(textBinding=="jd_day_title"||visualV2&&textBinding in requiredDayFields))}
                }
                "image"->{
                    location(o.get("image_url"));require(dim(o.get("height"),if(visualV2&&scope==LayoutScope.HOME)144 else if(visualV2)96 else 96)=="fixed")
                    o.get("scale")?.let{require(str(it) in setOf("stretch","fit","fill","no_scale"))}
                    o.get("content_alignment_horizontal")?.let{require(str(it) in horizontal)}
                    o.get("content_alignment_vertical")?.let{require(str(it) in vertical)}
                }
                "separator"->o.get("delimiter_style")?.let{val s=obj(it);keys(s,setOf("color"));color(s.get("color"))}
                "custom"->{
                    require(scope==LayoutScope.HOME&&depth==1);val id=str(o.get("custom_type"));require(HomeSlot.fromId(id)!=null)
                    slots+=id;require(dim(o.get("width"))=="match_parent");require(dim(o.get("height"))==if(id==HomeSlot.FEED.id)"match_parent" else "wrap_content")
                }
            }
            o.get("visibility")?.let{
                require(visualV2&&t in setOf("text","image","separator"))
                val field=if(t=="text")variable(str(o.get("text"))) else null
                val accepted=when(field){
                    "jd_entry_text","jd_day_title","jd_day_short","jd_day_short_slash","jd_day_number","jd_day_month","jd_day_month_zh","jd_day_date","jd_home_date","jd_selected_date","jd_day_record_count_label"->emptySet()
                    "jd_entry_time"->setOf("jd_time_visibility")
                    "jd_entry_status"->setOf("jd_status_visibility")
                    "jd_entry_sync_label"->setOf("jd_status_visibility","jd_time_visibility")
                    "jd_entry_group_time","jd_entry_group_sync_label"->setOf("jd_entry_group_footer_visibility")
                    "jd_day_empty_text"->setOf("jd_day_empty_visibility")
                    "jd_day_relative"->setOf("jd_relative_visibility","jd_today_visibility","jd_history_visibility")
                    "jd_weekday","jd_weekday_short","jd_weekday_label"->setOf("jd_today_visibility","jd_history_visibility")
                    else->visibilityKeys
                }
                val scoped=when(scope){LayoutScope.DAY->setOf("jd_relative_visibility","jd_today_visibility","jd_history_visibility")+(if(field=="jd_day_empty_text")setOf("jd_day_empty_visibility") else emptySet());LayoutScope.ENTRY->setOf("jd_status_visibility","jd_time_visibility","jd_synced_visibility")+(if(t=="separator")setOf("jd_day_separator_visibility") else emptySet())+
                        (if(field in setOf("jd_entry_group_time","jd_entry_group_sync_label"))setOf("jd_entry_group_footer_visibility") else emptySet())+
                        (if((t=="text"&&field==null)||t=="image")setOf("jd_entry_group_pending_visibility","jd_entry_group_synced_visibility") else emptySet());LayoutScope.HOME->if(t=="image"&&depth==1)setOf("jd_light_art_visibility","jd_dark_art_visibility") else emptySet()}
                ref(str(it),accepted.intersect(scoped)){error("Visibility must use a host-provided binding")}
            }
            if(visualV2&&scope!=LayoutScope.HOME&&contained.any{it in protectedContentFields})require(height=="wrap_content"){"Mandatory content and parent containers may not clip"}
            return contained
        }
        node(div,0)
        when(scope){
            LayoutScope.HOME->{
                require(HomeSlot.validate(slots)){"Required slots missing/duplicated"}
                require(str(div.get("type"))=="container"&&str(div.get("orientation"))=="vertical")
                require(dim(div.get("width"))=="match_parent"&&dim(div.get("height"))=="match_parent")
                val items=div.getAsJsonArray("items").map{it.asJsonObject};require(items.first().get("custom_type")?.asString==HomeSlot.TOPBAR.id&&items.last().get("custom_type")?.asString==HomeSlot.COMPOSER.id)
                require(items[items.lastIndex-1].get("custom_type")?.asString==HomeSlot.FEED.id)
                val decor=items.drop(1).dropLast(2).filter{it.get("custom_type")?.asString!=HomeSlot.WEEK.id}
                require(decor.size<=2);decor.forEach{require(dim(it.get("height"),if(visualV2)144 else 96)=="fixed")}
                if(visualV2)require(decor.sumOf{it.getAsJsonObject("height").get("value").asInt}<=192)
                require(!div.has("paddings")&&!div.has("margins")&&!div.has("item_spacing")&&!div.has("content_alignment_horizontal")&&!div.has("content_alignment_vertical")){"Home root cannot squeeze required slots"}
            }
            LayoutScope.DAY->{
                require(dim(div.get("height"),480,visualV2,false)=="wrap_content")
                require(used["jd_day_title"]==1||visualV2&&(used["jd_day_short"]==1||used["jd_day_short_slash"]==1||(used["jd_day_number"]==1&&(used["jd_day_month"]==1||used["jd_day_month_zh"]==1)))){"Required date not visible"}
                require((requiredDayFields+setOf("jd_day_empty_text","jd_day_record_count_label")).all{(used[it]?:0)<=1})
            }
            LayoutScope.ENTRY->{
                require(dim(div.get("height"),480,visualV2,false)=="wrap_content")
                val normal=used["jd_entry_time"]==1&&((used["jd_entry_status"]?:0)+(used["jd_entry_sync_label"]?:0)==1)&&
                    (used["jd_entry_group_time"]?:0)==0&&(used["jd_entry_group_sync_label"]?:0)==0
                val group=visualV2&&used["jd_entry_group_time"]==1&&used["jd_entry_group_sync_label"]==1&&
                    (used["jd_entry_time"]?:0)==0&&(used["jd_entry_status"]?:0)==0&&(used["jd_entry_sync_label"]?:0)==0
                require(used["jd_entry_text"]==1&&(normal||group)){"Diary text and either the normal or group time/status must each appear once"}
            }
        }
        return CheckedLayout(document,scope,HomeSlot.WEEK.id in slots,java.util.Collections.unmodifiableSet(LinkedHashSet(refs)),visualV2).also {
            if(scope!=LayoutScope.HOME) checkContentWidth(it,320)
        }
    }
    /** A bounded 320dp geometry proof for protected day/entry text. This is not a
     * font-measurement engine: text is allowed to wrap, but fixed siblings, nested
     * insets, declared weights and large literal decorations must not exhaust its
     * allocation. Runtime validation repeats the proof with the real feed insets. */
    internal fun checkContentWidth(layout:CheckedLayout,availableDp:Int){
        if(layout.scope==LayoutScope.HOME)return
        require(availableDp in 100..320){"Diary viewport too narrow"}
        val root=layout.document.copyRoot().asJsonObject.getAsJsonObject("card")
            .getAsJsonArray("states")[0].asJsonObject.getAsJsonObject("div")
        fun children(o:JsonObject)=o.getAsJsonArray("items")?.map{it.asJsonObject}.orEmpty()
        fun side(o:JsonObject,key:String)=o.getAsJsonObject(key)?.let{it.get("left")?.asInt.orZero()+it.get("right")?.asInt.orZero()}?:0
        fun widthType(o:JsonObject)=o.getAsJsonObject("width")?.get("type")?.asString?:"wrap_content"
        fun fixed(o:JsonObject)=o.getAsJsonObject("width")?.takeIf{widthType(o)=="fixed"}?.get("value")?.asInt
        fun weight(o:JsonObject)=o.getAsJsonObject("width")?.get("weight")?.asInt?:1
        fun field(o:JsonObject)=o.get("text")?.asString?.let(::variable)
        fun minText(field:String?)=when(field){
            "jd_entry_text"->100
            "jd_day_title","jd_day_short","jd_day_short_slash"->48
            "jd_day_number","jd_day_month","jd_day_month_zh"->24
            "jd_entry_time","jd_entry_group_time","jd_entry_status","jd_entry_sync_label","jd_entry_group_sync_label"->18
            "jd_day_empty_text","jd_day_record_count_label"->32
            else->0
        }
        fun hasProtected(o:JsonObject):Boolean=minText(field(o))>0||children(o).any(::hasProtected)
        fun literalWidth(o:JsonObject):Int{
            val text=o.get("text")?.asString?:return 0
            if(variable(text)!=null)return 0
            val font=o.get("font_size")?.takeIf{it.isJsonPrimitive&&it.asJsonPrimitive.isNumber}?.asInt?:16
            return text.split('\n').maxOfOrNull{line->
                kotlin.math.ceil(line.sumOf{ch->if(ch.code<128)font*0.7 else font.toDouble()}).toInt()
            }?:0
        }
        fun required(o:JsonObject):Int{
            val margins=side(o,"margins"); val padding=side(o,"paddings")
            fixed(o)?.let{return margins+it}
            val items=children(o)
            val inner=if(items.isEmpty())maxOf(minText(field(o)),if(widthType(o)=="wrap_content")literalWidth(o)else 0)
                else if(o.get("orientation")?.asString=="horizontal")items.sumOf(::required)+(items.size-1)*(o.get("item_spacing")?.asInt?:0)
                else items.maxOf(::required)
            return margins+padding+inner
        }
        fun walk(o:JsonObject,budget:Int){
            if(!hasProtected(o))return
            require(budget>=required(o)){"Diary text width budget exceeded"}
            val actual=minOf(budget-side(o,"margins"),fixed(o)?:Int.MAX_VALUE)-side(o,"paddings")
            require(actual>=minText(field(o))){"Mandatory diary text region too narrow"}
            val items=children(o)
            if(items.isEmpty())return
            if(o.get("orientation")?.asString=="horizontal"){
                val room=actual-(items.size-1)*(o.get("item_spacing")?.asInt?:0)
                val flexible=items.filter{widthType(it)=="match_parent"}
                val reserved=items.filter{widthType(it)!="match_parent"}.sumOf(::required)
                val remaining=room-reserved
                require(remaining>=0){"Horizontal diary content exceeds available width"}
                val weightSum=flexible.sumOf(::weight)
                items.forEach{item->
                    val allocation=if(widthType(item)=="match_parent") remaining*weight(item)/weightSum else required(item)
                    walk(item,allocation)
                }
            }else items.forEach{walk(it,actual)}
        }
        walk(root,availableDp)
    }
    private fun Int?.orZero()=this?:0
    /** Native outer clipping is permitted only where the signed row geometry proves
     * mandatory content sits outside the bounded removed triangle.  Marker geometry is
     * outside the card and must fit within its independently reserved leading gutter. */
    internal fun checkOuterFrame(day:CheckedLayout,entry:CheckedLayout,entryCutTopRight:Int,entryCutBottomLeft:Int,
        entryInsetLeft:Int,entryGapBottom:Int,markerDiamond:Boolean,markerSize:Int,markerX:Int,markerY:Int,dayCutTopRight:Int){
        require(entryCutTopRight in 0..12&&entryCutBottomLeft in 0..12&&dayCutTopRight in 0..12)
        require(entryInsetLeft in 0..24&&entryGapBottom in 0..16&&markerSize in 4..12&&markerX in 0..100&&markerY in 4..40)
        fun root(layout:CheckedLayout):JsonObject=layout.document.copyRoot().asJsonObject
            .getAsJsonObject("card").getAsJsonArray("states")[0].asJsonObject.getAsJsonObject("div")
        fun pad(o:JsonObject,side:String):Int=o.getAsJsonObject("paddings")?.get(side)?.asInt?:0
        fun fullCard(o:JsonObject):Boolean=o.get("type")?.asString=="container"&&
            o.getAsJsonObject("width")?.get("type")?.asString=="match_parent"&&
            o.getAsJsonObject("height")?.get("type")?.asString=="wrap_content"
        fun containsDate(o:JsonObject):Boolean{
            val refs=mutableSetOf<String>()
            fun scan(x:JsonObject){
                if(x.get("type")?.asString=="text")variable(x.get("text")?.asString.orEmpty())?.let{refs+=it}
                x.getAsJsonArray("items")?.forEach{scan(it.asJsonObject)}
            }
            scan(o)
            return "jd_day_title" in refs||"jd_day_short" in refs||"jd_day_short_slash" in refs||
                ("jd_day_number" in refs&&("jd_day_month" in refs||"jd_day_month_zh" in refs))
        }
        if(entryCutTopRight>0||entryCutBottomLeft>0||markerDiamond){
            val o=root(entry)
            require(entry.visualV2&&fullCard(o)){"Framed entry requires a full-width wrap-content container"}
            require(pad(o,"top")>=entryCutTopRight&&pad(o,"right")>=entryCutTopRight&&
                pad(o,"bottom")>=entryCutBottomLeft&&pad(o,"left")>=entryCutBottomLeft){"Entry frame padding must protect the cut corners"}
            if(markerDiamond){
                val half=markerSize/2.0
                require(markerX-half>=0.5&&markerY-half>=0.5){"Entry marker cannot cross row top or left"}
                require(entryInsetLeft>=markerX+half+2.0){"Entry marker must fit in its reserved leading gutter"}
                // At least the explicit root padding and gap is guaranteed, even with small text.
                require(markerY+half+0.5<=pad(o,"top")+pad(o,"bottom")+entryGapBottom){"Entry marker may extend beyond row bounds"}
            }
        }
        if(dayCutTopRight>0){
            val o=root(day);require(day.visualV2&&fullCard(o)){"Framed day requires a full-width wrap-content container"}
            val rootProtected=pad(o,"top")>=dayCutTopRight&&pad(o,"right")>=dayCutTopRight
            if(!rootProtected){
                // A vertical full-width root may leave the triangle's safe inset to
                // its first full-width horizontal date band; subsequent children are below it.
                val first=o.getAsJsonArray("items")?.firstOrNull()?.asJsonObject
                require(o.get("orientation")?.asString=="vertical"&&first!=null&&fullCard(first)&&
                    first.get("orientation")?.asString=="horizontal"&&containsDate(first)&&
                    pad(first,"top")>=dayCutTopRight&&pad(first,"right")>=dayCutTopRight){"Day frame padding must protect the actual date header"}
            }
        }
    }

    /** Bounds include each stop plus channel-extrema for adjacent interpolated gradient intervals. */
    internal fun opaqueGradientCandidates(stops:List<Int>):List<Int>{
        require(stops.isNotEmpty())
        fun bounds(a:Int,b:Int):List<Int>{
            fun rgb(lo:Boolean):Int {
                val c=listOf(16,8,0).map{shift->
                    val x=a ushr shift and 255;val y=b ushr shift and 255
                    if(lo)minOf(x,y) else maxOf(x,y)
                }
                return (255 shl 24) or (c[0] shl 16) or (c[1] shl 8) or c[2]
            }
            return listOf(rgb(true),rgb(false))
        }
        return (stops+stops.zipWithNext().flatMap{(a,b)->bounds(a,b)}).distinct()
    }
    private fun contrastColor(e:JsonElement,bindings:Map<String,Any>):Int{
        val s=str(e);return fixedColor(variable(s)?.let{bindings.getValue(it) as String}?:s)
    }
    private fun backgroundCandidates(node:JsonObject,bindings:Map<String,Any>,parent:List<Int>?):List<Int>?{
        val layers=node.getAsJsonArray("background")?:return parent
        // Be conservative about drawing order: check every opaque layer, and require
        // a separate opaque child surface when the current/ancestor image is indeterminate.
        val opaque=mutableListOf<Int>()
        for(item in layers){
            val b=item.asJsonObject
            when(b.get("type").asString){
                "solid"->opaque+=contrastColor(b.get("color"),bindings)
                "gradient"->{
                    val stops=if(b.has("colors"))b.getAsJsonArray("colors").map{contrastColor(it,bindings)}
                        else b.getAsJsonArray("color_map").map{contrastColor(it.asJsonObject.get("color"),bindings)}
                    opaque+=opaqueGradientCandidates(stops)
                }
                "image"->return null
            }
        }
        return if(opaque.isEmpty())parent else opaque.distinct()
    }
    internal fun rootBackgroundCandidates(layout:CheckedLayout,bindings:Map<String,Any>,parent:List<Int>?):List<Int>?{
        val div=layout.document.copyRoot().asJsonObject.getAsJsonObject("card").getAsJsonArray("states")[0].asJsonObject.getAsJsonObject("div")
        return backgroundCandidates(div,bindings,parent)
    }
    fun checkContrast(layout:CheckedLayout,bindings:Map<String,Any>,background:Int,ratio:(Int,Int)->Double)=
        checkContrast(layout,bindings,listOf(background),ratio)
    /** Inherited colors are resolved from the actual host feed, not the global palette. */
    fun checkContrast(layout:CheckedLayout,bindings:Map<String,Any>,inherited:List<Int>?,ratio:(Int,Int)->Double){
        val div=layout.document.copyRoot().asJsonObject.getAsJsonObject("card").getAsJsonArray("states")[0].asJsonObject.getAsJsonObject("div")
        fun walk(o:JsonObject,parent:List<Int>?,narrow:Boolean){
            val backgrounds=backgroundCandidates(o,bindings,parent)
            val width=o.getAsJsonObject("width")
            val isNarrow=narrow||(width?.get("type")?.asString=="fixed"&&(width.get("value")?.asInt?:0)<100)
            if(o.get("type")?.asString=="text"){
                val binding=variable(str(o.get("text")))
                require(!(isNarrow&&binding in setOf("jd_entry_text","jd_day_title","jd_day_short","jd_day_short_slash"))){"Mandatory text region too narrow"}
                val fg=contrastColor(o.get("text_color"),bindings)
                val bg=requireNotNull(backgrounds){"Image-backed text requires opaque child surface"}
                require(bg.all{ratio(fg,it)>=4.5}){"Text must have readable opaque surface: "+(binding?: "literal")+" color="+Integer.toHexString(fg)+" backgrounds="+bg.joinToString{Integer.toHexString(it)}}
                val white=0xffffffff.toInt();val fgWhite=ratio(fg,white)
                require(bg.none{ratio(it,white)<fgWhite}||bg.none{ratio(it,white)>fgWhite}){"Gradient crosses foreground luminance"}
            }
            o.getAsJsonArray("items")?.forEach{walk(it.asJsonObject,backgrounds,isNarrow)}
        }
        walk(div,inherited,false)
    }

    /** Parse immutable entry layout once per active theme; actual diary values are never in this model. */
    fun preparseEntry(layout:CheckedLayout,assetDir:File?,roleFamilies:Map<String,String> = emptyMap(),roleStyles:Map<String,ThemeTextRoleStyle> = emptyMap()):DivData{
        require(layout.scope==LayoutScope.ENTRY)
        return parse(layout,cardId("entry-template"),assetDir,null,null,roleFamilies,roleStyles)
    }
    // Stable SHA-256 identities without a per-byte Formatter allocation on the scrolling path.
    private fun cardId(identity:String):String {
        val hash=MessageDigest.getInstance("SHA-256").digest(identity.toByteArray(Charsets.UTF_8))
        return buildString(67){
            append("jd_")
            for(byte in hash){val value=byte.toInt() and 0xff;append(HEX[value ushr 4]);append(HEX[value and 15])}
        }
    }
    /** Convert the already strict-parsed tree to a fresh Android JSON model.
     * Match JSONObject(raw)'s primitive representation without a second parse.
     * No mutable JsonObject/JSONObject is ever shared across rendered cards. */
    internal fun toDivJson(element:JsonElement):Any = when {
        element.isJsonNull -> JSONObject.NULL
        element.isJsonObject -> JSONObject().also{result->
            element.asJsonObject.entrySet().forEach{(key,value)->result.put(key,toDivJson(value))}
        }
        element.isJsonArray -> JSONArray().also{result->
            element.asJsonArray.forEach{result.put(toDivJson(it))}
        }
        else -> {
            val value=element.asJsonPrimitive
            when {
                value.isString -> value.asString
                value.isBoolean -> value.asBoolean
                else -> {
                    val token=value.asString
                    val integral=if(token.none{it=='.'||it=='e'||it=='E'})token.toLongOrNull()else null
                    if(integral!=null){
                        if(integral in Int.MIN_VALUE.toLong()..Int.MAX_VALUE.toLong())integral.toInt() else integral
                    } else value.asDouble.also{require(it.isFinite()){"Invalid DivKit numeric value"}}
                }
            }
        }
    }
    private fun parse(layout:CheckedLayout,logId:String,assetDir:File?,boundKey:String?,boundDate:String?,roleFamilies:Map<String,String>,roleStyles:Map<String,ThemeTextRoleStyle>):DivData{
        val card=toDivJson(layout.document.copyRoot().asJsonObject.getAsJsonObject("card")) as JSONObject
        card.put("log_id",logId)
        fun rewrite(o:JSONObject){
            if(o.optString("type")=="text"){
                val role=variable(o.optString("font_size"))
                if(!o.has("font_family"))role?.let{roleFamilies[it]}?.let{o.put("font_family",it)}
                if(layout.visualV2)role?.let{roleStyles[it]}?.let{style->
                    if(!o.has("font_family"))o.put("font_family",style.fontFamily)
                    if(!o.has("font_weight")&&!o.has("font_weight_value"))o.put("font_weight_value",style.fontWeight)
                    if(!o.has("line_height"))o.put("line_height",style.lineHeight)
                    if(!o.has("letter_spacing"))o.put("letter_spacing",style.letterSpacing)
                }
            }
            fun rewriteImage(node:JSONObject){if(node.has("image_url")){val name=assetPattern.matchEntire(node.getString("image_url"))?.groupValues?.get(1)?:error("Invalid asset");node.put("image_url",Uri.fromFile(safeAsset(assetDir,name)).toString())}}
            rewriteImage(o)
            o.optJSONArray("background")?.let{for(i in 0 until it.length())rewriteImage(it.getJSONObject(i))}
            if(o.has("actions")){require(boundKey!=null&&boundDate!=null);o.getJSONArray("actions").getJSONObject(0).put("payload",JSONObject().put("key",boundKey).put("date",boundDate))}
            val children=o.optJSONArray("items");if(children!=null)for(i in 0 until children.length())rewrite(children.getJSONObject(i))
        }
        rewrite(card.getJSONArray("states").getJSONObject(0).getJSONObject("div"))
        val data=DivData(DivParsingEnvironment(ParsingErrorLogger.LOG),card)
        require(data.parsingErrors.isNullOrEmpty()){"DivKit 模板解析失败"}
        return data
    }
    /** Bind per-card typed constants, including literal user text; copy retains no other row values. */
    @OptIn(com.yandex.div.data.DivModelInternalApi::class)
    fun makeData(layout:CheckedLayout,bindings:Map<String,Any>,identity:String,assetDir:File?,boundKey:String?=null,boundDate:String?=null,roleFamilies:Map<String,String> = emptyMap(),entryBase:DivData?=null,roleStyles:Map<String,ThemeTextRoleStyle> = emptyMap()):DivData{
        require(bindings.keys.containsAll(layout.refs)){"宿主缺少绑定"}
        require(entryBase==null||layout.scope==LayoutScope.ENTRY)
        val logId=cardId(identity)
        val data=entryBase?:parse(layout,logId,assetDir,boundKey,boundDate,roleFamilies,roleStyles)
        val vars=layout.refs.map{key->val value=bindings.getValue(key);when{
            key in colorKeys||key in visualDayColorKeys||key in visualEntryColorKeys||localColorName.matches(key)->DivVariable.Color(ColorVariable(key,Expression.constant(fixedColor(value as String))))
            key in sizeKeys||key in entryRadiusKeys->DivVariable.Integer(IntegerVariable(key,Expression.constant((value as Number).toLong())))
            value is Boolean->DivVariable.Bool(BoolVariable(key,Expression.constant(value)))
            value is String->DivVariable.Str(StrVariable(key,Expression.constant(value)))
            value is Int->DivVariable.Integer(IntegerVariable(key,Expression.constant(value.toLong())))
            else->error("绑定类型不支持")
        }}
        return data.copy(logId=logId,variables=vars)
    }
}
