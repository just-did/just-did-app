package com.zhouyp.justdid.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.zhouyp.justdid.data.theme.ThemeJsonDocument
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.pow
import kotlin.math.roundToInt

/** Host-owned extra semantic roles. Surface foregrounds are separate from
 * role fills so a valid onRole pair never gets misused as unreadable status text. */
internal data class ResolvedJustDidTokens(
    val success:Color,val onSuccess:Color,val successForeground:Color,
    val warning:Color,val onWarning:Color,val warningForeground:Color,
    val pending:Color,val onPending:Color,val pendingForeground:Color,
    val focus:Color,val link:Color,val scrim:Color
)
internal data class ResolvedTheme(val colors:ColorScheme,val typography:androidx.compose.material3.Typography,
    val shapes:Shapes,val tokens:ResolvedJustDidTokens)

internal val LocalJustDidTokens=staticCompositionLocalOf<ResolvedJustDidTokens?>{null}

private fun roleContrast(a:Int,b:Int):Double {
    fun lum(x:Int):Double {
        fun lin(v:Int):Double {val f=v/255.0;return if(f<=0.04045)f/12.92 else ((f+0.055)/1.055).pow(2.4)}
        return .2126*lin(x ushr 16 and 255)+.7152*lin(x ushr 8 and 255)+.0722*lin(x and 255)
    }
    val x=lum(a);val y=lum(b)
    return (maxOf(x,y)+.05)/(minOf(x,y)+.05)
}

/** Adapt a preferred semantic foreground to its actual opaque surface. */
internal fun semanticForeground(preferred:Color,surface:Color,fallback:Color,minRatio:Double=4.5):Color {
    val bg=surface.toArgb()
    return listOf(preferred,fallback,Color.Black,Color.White).firstOrNull{roleContrast(it.toArgb(),bg)>=minRatio}
        ?: Color.Black
}

/** Source palettes can omit every extension role. No theme identity or OS
 * appearance guess is needed: derive using the actual resolved surface. */
internal fun resolveJustDidTokens(colors:ColorScheme,declared:Map<String,Int> = emptyMap()):ResolvedJustDidTokens {
    val surface=colors.surface
    val background=colors.background
    val darkSurface=roleContrast(surface.toArgb(),Color.White.toArgb())>roleContrast(surface.toArgb(),Color.Black.toArgb())
    fun color(name:String,fallback:Color)=declared[name]?.let{Color(it)}?:fallback
    fun foreground(preferred:Color,minRatio:Double=4.5):Color {
        val choices=listOf(preferred,colors.primary,colors.onSurface,colors.onBackground,Color.Black,Color.White)
        // Prefer a color that works on both common page backgrounds; when
        // palettes differ radically, guarantee the actual status surface.
        return choices.firstOrNull{roleContrast(it.toArgb(),surface.toArgb())>=minRatio&&
            roleContrast(it.toArgb(),background.toArgb())>=minRatio}
            ?:semanticForeground(preferred,surface,colors.onSurface,minRatio)
    }
    fun onRole(name:String,fill:Color)=semanticForeground(color(name,Color.White),fill,Color.Black)
    val success=color("success",if(darkSurface)Color(0xffa5d8b7)else Color(0xff2e6b4f))
    val warning=color("warning",if(darkSurface)Color(0xffffd28a)else Color(0xff805700))
    // The existing pending -> tertiary contract remains the authority,
    // including its validated onPending and legacy derived fallback.
    val pending=colors.tertiary
    return ResolvedJustDidTokens(success,onRole("onSuccess",success),foreground(success),
        warning,onRole("onWarning",warning),foreground(warning),
        pending,semanticForeground(colors.onTertiary,pending,Color.White),foreground(pending),
        foreground(color("focus",colors.primary),3.0),foreground(color("link",colors.primary)),
        color("scrim",colors.scrim))
}
@Composable internal fun justDidTokens():ResolvedJustDidTokens =
    LocalJustDidTokens.current?:resolveJustDidTokens(MaterialTheme.colorScheme)

@Singleton internal class DtcgResolver @Inject constructor(){
    private val core=listOf("background" to "onBackground","surface" to "onSurface","primary" to "onPrimary","error" to "onError")
    private val paired=listOf("surfaceVariant" to "onSurfaceVariant","primaryContainer" to "onPrimaryContainer","secondary" to "onSecondary","secondaryContainer" to "onSecondaryContainer","errorContainer" to "onErrorContainer","success" to "onSuccess","warning" to "onWarning","pending" to "onPending")
    private val extras=setOf("surfaceContainer","surfaceContainerLow","surfaceContainerHigh","surfaceContainerLowest","surfaceContainerHighest","outline","outlineVariant","focus","link","scrim")
    private val typeKey="\$type"
    private val valueKey="\$value"
    private fun obj(e:JsonElement?):JsonObject{require(e!=null&&e.isJsonObject){"样式必须为对象"};return e.asJsonObject}
    private fun text(e:JsonElement?):String{require(e!=null&&e.isJsonPrimitive&&e.asJsonPrimitive.isString);return e.asString}
    private fun number(e:JsonElement?,lo:Double,hi:Double):Double{
        require(e!=null&&e.isJsonPrimitive&&e.asJsonPrimitive.isNumber);val v=e.asDouble;require(v.isFinite()&&v in lo..hi){"样式值越界"};return v
    }
    private fun allowed(o:JsonObject,keys:Set<String>){require(keys.containsAll(o.keySet())){"不支持的样式字段："+(o.keySet()-keys)}}
    private fun value(token:JsonElement?,expected:String):JsonElement{
        val o=obj(token);allowed(o,setOf(typeKey,valueKey));o.get(typeKey)?.let{require(text(it)==expected)}
        return o.get(valueKey)?:error("样式缺少值")
    }
    private fun color(token:JsonElement?):Int{
        val v=obj(value(token,"color"));allowed(v,setOf("colorSpace","components","alpha","hex"));require(text(v.get("colorSpace"))=="srgb")
        val a=v.get("alpha")?.let{number(it,0.0,1.0)}?:1.0;require(a==1.0){"语义颜色需要不透明"}
        val c=v.getAsJsonArray("components");require(c.size()==3);return (255 shl 24) or (number(c[0],0.0,1.0)*255).roundToInt().shl(16) or (number(c[1],0.0,1.0)*255).roundToInt().shl(8) or (number(c[2],0.0,1.0)*255).roundToInt()
    }
    internal fun contrast(a:Int,b:Int):Double=roleContrast(a,b)
    private fun colors(mode:JsonObject,dark:Boolean):Pair<ColorScheme,ResolvedJustDidTokens>{
        allowed(mode,(core+paired).flatMap{listOf(it.first,it.second)}.toSet()+extras+typeKey)
        mode.get(typeKey)?.let{require(text(it)=="color")}
        val m=mode.entrySet().filter{it.key!=typeKey}.associate{it.key to color(it.value)}
        core.forEach{(a,b)->require(m.containsKey(a)&&m.containsKey(b)){"缺少核心色对 "+a};require(contrast(m.getValue(a),m.getValue(b))>=4.5){"核心色对对比度不足 "+a}}
        paired.forEach{(a,b)->require(m.containsKey(a)==m.containsKey(b)){"可选色对必须完整 "+a};if(m.containsKey(a))require(contrast(m.getValue(a),m.getValue(b))>=4.5){"色对对比度不足 "+a}}
        fun c(k:String,f:String=k)=Color(m[k]?:m.getValue(f))
        fun yes(k:String)=m.getValue(k)
        fun surfaceLayer(k:String)=Color(m[k]?.takeIf{contrast(it,yes("onSurface"))>=4.5}?:yes("surface"))
        val pending=m["pending"]?.takeIf{contrast(it,yes("surface"))>=4.5&&contrast(it,yes("background"))>=4.5}
            ?:yes("primary").takeIf{contrast(it,yes("surface"))>=4.5&&contrast(it,yes("background"))>=4.5}?:yes("onSurface")
        val tertiaryOn=m["onPending"]?.takeIf{contrast(it,pending)>=4.5}?:yes("surface").takeIf{contrast(it,pending)>=4.5}?:if(contrast(0xff000000.toInt(),pending)>=4.5)0xff000000.toInt() else 0xffffffff.toInt()
        val base=if(dark)darkColorScheme() else lightColorScheme()
        val scheme=base.copy(primary=c("primary"),onPrimary=c("onPrimary"),primaryContainer=c("primaryContainer","surface"),onPrimaryContainer=c("onPrimaryContainer","onSurface"),
            secondary=c("secondary","primary"),onSecondary=c("onSecondary","onPrimary"),secondaryContainer=c("secondaryContainer","surface"),onSecondaryContainer=c("onSecondaryContainer","onSurface"),
            tertiary=Color(pending),onTertiary=Color(tertiaryOn),tertiaryContainer=c("surfaceVariant","surface"),onTertiaryContainer=c("onSurfaceVariant","onSurface"),
            background=c("background"),onBackground=c("onBackground"),surface=c("surface"),onSurface=c("onSurface"),surfaceVariant=c("surfaceVariant","surface"),
            onSurfaceVariant=c("onSurfaceVariant","onSurface"),surfaceTint=c("primary"),error=c("error"),onError=c("onError"),errorContainer=c("errorContainer","surface"),onErrorContainer=c("onErrorContainer","onSurface"),
            outline=Color(m["outline"]?.takeIf{contrast(it,yes("surface"))>=3.0}?:yes("onSurface")),
            outlineVariant=Color(m["outlineVariant"]?:m["outline"]?:yes("onSurface")),surfaceContainer=surfaceLayer("surfaceContainer"),
            surfaceContainerLow=surfaceLayer("surfaceContainerLow"),surfaceContainerHigh=surfaceLayer("surfaceContainerHigh"),surfaceContainerLowest=surfaceLayer("surfaceContainerLowest"),surfaceContainerHighest=surfaceLayer("surfaceContainerHighest"),scrim=Color(m["scrim"]?:0xff000000.toInt()))
        return scheme to resolveJustDidTokens(scheme,m)
    }
    private fun dimension(e:JsonElement?,lo:Double,hi:Double):Double{
        val o=obj(e);allowed(o,setOf("value","unit"));require(text(o.get("unit"))=="px");return number(o.get("value"),lo,hi)
    }
    private fun typography(o:JsonObject?):androidx.compose.material3.Typography{
        if(o==null)return Typography
        val roles=setOf("titleLarge","titleMedium","titleSmall","bodyLarge","bodyMedium","bodySmall","labelLarge","labelMedium","labelSmall")
        allowed(o,roles+typeKey);o.get(typeKey)?.let{require(text(it)=="typography")}
        fun style(k:String,base:TextStyle):TextStyle{
            if(!o.has(k))return base
            val v=obj(value(o.get(k),"typography"));allowed(v,setOf("fontFamily","fontSize","fontWeight","letterSpacing","lineHeight"))
            val family=when(text(v.get("fontFamily"))){
                "sans-serif"->FontFamily.SansSerif;"serif"->FontFamily.Serif;"monospace"->FontFamily.Monospace;else->error("不支持的字体")
            }
            val size=dimension(v.get("fontSize"),10.0,32.0)
            val weight=number(v.get("fontWeight"),100.0,900.0).toInt()
            val line=number(v.get("lineHeight"),1.0,2.2)
            val spacing=dimension(v.get("letterSpacing"),0.0,2.0)
            return base.copy(fontFamily=family,fontSize=size.sp,fontWeight=FontWeight(weight),lineHeight=(size*line).sp,letterSpacing=spacing.sp)
        }
        val b=Typography
        return b.copy(titleLarge=style("titleLarge",b.titleLarge),titleMedium=style("titleMedium",b.titleMedium),titleSmall=style("titleSmall",b.titleSmall),
            bodyLarge=style("bodyLarge",b.bodyLarge),bodyMedium=style("bodyMedium",b.bodyMedium),bodySmall=style("bodySmall",b.bodySmall),labelLarge=style("labelLarge",b.labelLarge),labelMedium=style("labelMedium",b.labelMedium),labelSmall=style("labelSmall",b.labelSmall))
    }
    private fun shapes(o:JsonObject?):Shapes{
        if(o==null)return Shapes()
        allowed(o,setOf("small","medium","large",typeKey));o.get(typeKey)?.let{require(text(it)=="dimension")}
        fun shape(k:String,def:Int)=RoundedCornerShape((o.get(k)?.let{dimension(value(it,"dimension"),0.0,32.0)}?:def.toDouble()).dp)
        return Shapes(small=shape("small",8),medium=shape("medium",12),large=shape("large",16))
    }
    /** Legacy/raw validation entry retains the full two-mode audit. */
    fun resolve(raw:String,dark:Boolean):ResolvedTheme=resolveBoth(ThemeJsonDocument.parse(raw)).let{if(dark)it.second else it.first}

    /** Compose only the requested mode of an already authenticated theme document.
     * Installation / selection / receipt migration must call resolveBoth instead. */
    fun resolveCurrent(document:ThemeJsonDocument,dark:Boolean):ResolvedTheme=resolveModes(document,listOf(dark)).single()
    fun resolveBoth(document:ThemeJsonDocument):Pair<ResolvedTheme,ResolvedTheme>{
        val modes=resolveModes(document,listOf(false,true));return modes[0] to modes[1]
    }
    private fun resolveModes(document:ThemeJsonDocument,modes:List<Boolean>):List<ResolvedTheme>{
        // Detached tree; no mutable child can escape back into verified content.
        val root=obj(document.copyRoot());allowed(root,setOf("color","typography","shape","spacing","elevation"))
        val all=obj(root.get("color"));allowed(all,setOf(typeKey,"light","dark"));require(text(all.get(typeKey))=="color")
        require(all.has("light")&&all.has("dark")){"Both appearance palettes must be declared"}
        for(key in listOf("spacing","elevation"))root.get(key)?.let{
            val o=obj(it);allowed(o,setOf("small","medium","large",typeKey));o.entrySet().filter{e->e.key!=typeKey}.forEach{e->dimension(value(e.value,"dimension"),0.0,32.0)}
        }
        val typography=typography(root.get("typography")?.let{obj(it)})
        val shapes=shapes(root.get("shape")?.let{obj(it)})
        return modes.map{dark->
            val chosen=colors(obj(all.get(if(dark)"dark" else "light")),dark)
            ResolvedTheme(chosen.first,typography,shapes,chosen.second)
        }
    }
}
