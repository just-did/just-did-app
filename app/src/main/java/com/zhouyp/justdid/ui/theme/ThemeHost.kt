package com.zhouyp.justdid.ui.theme

import android.content.Context
import android.view.Window
import kotlin.math.pow
import android.widget.Toast
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import com.zhouyp.justdid.data.theme.ThemeManager
import com.zhouyp.justdid.domain.theme.*
import com.zhouyp.justdid.data.theme.StrictJson
import com.zhouyp.justdid.ui.home.HomeStyle
import com.zhouyp.justdid.ui.home.HomeVisualStyle
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal object BuiltInTheme{
    // Optional templates of legacy external packages must keep their original
    // v1 fallback; a newer built-in home may use local palette and v2 fields.
    fun legacyDay(context:Context)=context.assets.open("themes/legacy-v1/diary/day-header.json").bufferedReader().use{it.readText()}
    fun legacyEntry(context:Context)=context.assets.open("themes/legacy-v1/diary/entry.json").bufferedReader().use{it.readText()}
    fun load(context:Context):ThemeSnapshot{
        fun read(name:String)=context.assets.open("themes/builtin-v1/"+name).bufferedReader().use{it.readText()}
        val manifest=ThemeManifest(1,1,"DTCG-2025.10","builtin.v1","优化版 V1","JustDid",1,"1.0.0",7,2,setOf("diary.dynamic.v1","layout.visual.v2"),"global.json","home.json",DiaryTemplates("diary/day-header.json","diary/entry.json"),null,"builtin",emptyList())
        return ThemeSnapshot(ThemeKey.Builtin,manifest,read("global.json"),read("home.json"),read("diary/day-header.json"),read("diary/entry.json"),null)
    }
}
internal data class PreparedTheme(
    val snapshot:ThemeSnapshot,val resolved:ResolvedTheme,val home:CheckedLayout,
    val day:CheckedLayout,val entry:CheckedLayout,val visualStyle:HomeVisualStyle?=null,val localColors:Map<String,Any> = emptyMap(),val dark:Boolean=false
)
internal fun resolvedHomeStyle(t:ResolvedTheme):HomeStyle{
    val c=t.colors
    val fonts=t.typography
    fun hex(value:Color)="#%08X".format(value.toArgb())
    fun sp(value:Float,fallback:Int)=if(value.isFinite()&&value>0f)value.toInt().coerceAtLeast(1) else fallback
    return HomeStyle(surface=hex(c.surface),onSurface=hex(c.onSurface),statusColor=hex(t.tokens.pending),
        bodyFontSp=sp(fonts.bodyMedium.fontSize.value,16),titleSmallSp=sp(fonts.titleSmall.fontSize.value,14),labelSp=sp(fonts.labelMedium.fontSize.value,12),
        primary=hex(c.primary),onPrimary=hex(c.onPrimary),background=hex(c.background),onBackground=hex(c.onBackground),
        surfaceVariant=hex(c.surfaceVariant),onSurfaceVariant=hex(c.onSurfaceVariant),outline=hex(c.outline),
        secondary=hex(c.secondary),onSecondary=hex(c.onSecondary),pending=hex(t.tokens.pending))
}
internal data class ThemePreparation(val key:ThemeKey,val dark:Boolean,val revision:Long,val result:Result<PreparedTheme>)
internal class ThemeSession(
    val prepared:PreparedTheme,
    val revision:Long,
    val pending:Boolean,
    val beginRender:suspend ()->Boolean,
    val healthy:suspend ()->Unit,
    val failed:suspend (String)->Unit
)
internal val LocalThemeSession=staticCompositionLocalOf<ThemeSession?>{null}

/** Light appearance means dark system icons. Choose the stronger contrast
 * against the actual opaque surface behind the transparent edge-to-edge bars,
 * not against the user's OS setting or a theme name. */
internal fun prefersDarkSystemBarIcons(backgroundArgb:Int):Boolean {
    fun channel(shift:Int):Double {
        val value=((backgroundArgb shr shift) and 255)/255.0
        return if(value<=0.04045)value/12.92 else ((value+0.055)/1.055).pow(2.4)
    }
    val luminance=.2126*channel(16)+.7152*channel(8)+.0722*channel(0)
    return (luminance+.05)/.05 >= 1.05/(luminance+.05)
}

internal fun effectiveDarkAppearance(mode:AppearanceMode,systemDark:Boolean):Boolean=when(mode) {
    AppearanceMode.SYSTEM->systemDark
    AppearanceMode.DARK->true
    AppearanceMode.LIGHT->false
}

/** Theme preferences are presentation only: the NavHost and business state are not recreated. */
@Composable fun AndroidThemeHost(manager:ThemeManager,systemBarsWindow:Window?=null,content:@Composable ()->Unit){
    val context=LocalContext.current
    val builtin=remember(context.applicationContext){runCatching{BuiltInTheme.load(context.applicationContext)}.getOrNull()}
    val resolver=remember{DtcgResolver()}
    val state by manager.state.collectAsState()
    LaunchedEffect(manager){manager.initialize()}
    val message=state.message
    LaunchedEffect(message){if(message!=null){Toast.makeText(context,message,Toast.LENGTH_LONG).show();manager.dismissMessage(message)}}
    val systemDark=isSystemInDarkTheme()
    val dark=effectiveDarkAppearance(state.appearanceMode,systemDark)
    val snapshot=if(state.pendingKey!=null)state.pendingSnapshot?:builtin else state.activeSnapshot?:builtin
    val revision=state.activationRevision
    val preparation by produceState<ThemePreparation?>(null,snapshot,dark,revision){
        val target=snapshot
        if(target==null){value=null;return@produceState}
        val result=withContext(Dispatchers.Default){runCatching{
            val v2="layout.visual.v2" in target.manifest.requiredCapabilities
            val resolved=resolver.resolve(target.globalJson,dark)
            val style=resolvedHomeStyle(resolved).bindings()
            val localColors=ThemeLayout.localColors(target.homeJson,dark)
            val home=ThemeLayout.check(target.homeJson,LayoutScope.HOME,target.assetDir,v2,localColors.keys)
            val day=ThemeLayout.check(target.dayHeaderJson?:BuiltInTheme.legacyDay(context),
                LayoutScope.DAY,target.assetDir,v2&&target.dayHeaderJson!=null,localColors.keys)
            val entry=ThemeLayout.check(target.entryJson?:BuiltInTheme.legacyEntry(context),
                LayoutScope.ENTRY,target.assetDir,v2&&target.entryJson!=null,localColors.keys)
            val visual=HomeVisualStyle.parse(StrictJson.parse(target.homeJson).asJsonObject,dark,style,target.assetDir)
            require(visual==null||v2){"Visual slot styles require the renderer v2 capability"}
            PreparedTheme(target,resolved,home,day,entry,visual,localColors,dark)
        }}
        value=ThemePreparation(target.key,dark,revision,result)
    }
    val matched=preparation?.takeIf{it.key==snapshot?.key&&it.dark==dark&&it.revision==revision}
    val prepared=matched?.result?.getOrNull()
    val error=matched?.result?.exceptionOrNull()
    LaunchedEffect(error,snapshot?.key,revision){if(error!=null&&snapshot!=null)
        manager.markRenderFailed(snapshot.key,revision,"主题布局校验失败，已恢复默认")}
    val pending=state.pendingKey!=null
    val session=remember(prepared,manager,revision,pending){prepared?.let{p->ThemeSession(p,revision,pending,
        beginRender={manager.beginRender(p.snapshot.key,revision)},
        healthy={manager.markHealthy(p.snapshot.key,revision)},
        failed={reason->manager.markRenderFailed(p.snapshot.key,revision,reason)})}}
    // SAME composition location for the content even during pending/failed theme loads.
    // Changing a theme cannot replace the NavHost, privacy gate or existing HomeViewModel.
    val shown=prepared?.resolved?:preparation?.takeIf{matched==null&&it.dark==dark}?.result?.getOrNull()?.resolved
    val colors=shown?.colors?:if(dark)DarkJournal else LightJournal
    val chrome=remember{SystemBarChromeState()}
    val palette=chrome.palette?:solidBarPalette(colors.background)
    MaterialTheme(colorScheme=colors,typography=shown?.typography?:Typography,
        shapes=shown?.shapes?:androidx.compose.material3.Shapes()){
        CompositionLocalProvider(LocalThemeSession provides session,LocalSystemBarChrome provides chrome,LocalJustDidTokens provides (shown?.tokens?:resolveJustDidTokens(colors))){
            SystemBarBackdrop(systemBarsWindow,colors.background,palette,content)
        }
    }
}
