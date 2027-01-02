package com.zhouyp.justdid.ui.theme

import android.content.Context
import android.content.pm.ApplicationInfo
import android.os.SystemClock
import android.util.Log
import android.view.Window
import kotlin.math.pow
import android.widget.Toast
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import kotlinx.coroutines.CancellationException
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import com.zhouyp.justdid.data.theme.ThemeManager
import com.zhouyp.justdid.domain.theme.*
import com.zhouyp.justdid.data.theme.ThemeJsonDocument
import com.zhouyp.justdid.ui.home.HomeStyle
import com.zhouyp.justdid.ui.home.HomeVisualStyle
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Debug-only timings: report fixed phase names and elapsed time, not diary or package contents. */
internal fun themeStartupDebug(context:Context)=context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE!=0
internal fun themeStartupLog(context:Context,message:String){
    if(themeStartupDebug(context))Log.d("ThemeStartupPerf",message)
}

internal object BuiltInTheme{
    // Optional templates of legacy external packages must keep their original
    // v1 fallback; a newer built-in home may use local palette and v2 fields.
    fun legacyDay(context:Context)=context.assets.open("themes/legacy-v1/diary/day-header.json").bufferedReader().use{it.readText()}
    fun legacyEntry(context:Context)=context.assets.open("themes/legacy-v1/diary/entry.json").bufferedReader().use{it.readText()}
    // Two immutable bundled documents; no user-supplied state in this process-only cache.
    private var legacyDayParsed:ThemeJsonDocument?=null
    private var legacyEntryParsed:ThemeJsonDocument?=null
    @Synchronized fun legacyDayDocument(context:Context):ThemeJsonDocument=
        legacyDayParsed?:ThemeJsonDocument.parse(legacyDay(context)).also{legacyDayParsed=it}
    @Synchronized fun legacyEntryDocument(context:Context):ThemeJsonDocument=
        legacyEntryParsed?:ThemeJsonDocument.parse(legacyEntry(context)).also{legacyEntryParsed=it}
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
/** Real UI preparation for the requested appearance only. The package verifier has
 * already strictly parsed/authenticated external documents and the full-audit path
 * has validated both palettes. Checked layouts retain the same pinned documents. */
internal fun prepareCurrentTheme(target:ThemeSnapshot,dark:Boolean,resolver:DtcgResolver,context:Context):PreparedTheme{
    val docs=target.documents
    val v2=ThemeCompatibility.VISUAL_V2 in target.manifest.requiredCapabilities
    val resolved=resolver.resolveCurrent(docs.global,dark)
    val style=resolvedHomeStyle(resolved).bindings()
    val localColors=ThemeLayout.localColors(docs.home,dark,auditBothValues=false)
    val home=ThemeLayout.check(docs.home,LayoutScope.HOME,target.assetDir,v2,localColors.keys,auditBothLocalColors=false)
    val day=ThemeLayout.check(docs.dayHeader?:BuiltInTheme.legacyDayDocument(context),
        LayoutScope.DAY,target.assetDir,v2&&docs.dayHeader!=null,localColors.keys,auditBothLocalColors=false)
    val entry=ThemeLayout.check(docs.entry?:BuiltInTheme.legacyEntryDocument(context),
        LayoutScope.ENTRY,target.assetDir,v2&&docs.entry!=null,localColors.keys,auditBothLocalColors=false)
    val visual=HomeVisualStyle.parse(docs.home.copyRoot().asJsonObject,dark,style,target.assetDir,auditBothVariants=false)
    require(visual==null||v2){"Visual slot styles require the renderer v2 capability"}
    return PreparedTheme(target,resolved,home,day,entry,visual,localColors,dark)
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

// A null session is ambiguous: before preferences/validation complete it is
// loading, while a genuine built-in failure may use the safe native home.
internal enum class ThemeStartupReadiness { LOADING, PREPARED, NATIVE_FALLBACK }
internal val LocalThemeStartupReadiness=staticCompositionLocalOf{ThemeStartupReadiness.NATIVE_FALLBACK}

internal fun themeStartupReadiness(initialized:Boolean, selectedKey:ThemeKey?, pending:Boolean,
    prepared:Boolean, preparationFailed:Boolean):ThemeStartupReadiness=when {
    !initialized -> ThemeStartupReadiness.LOADING
    prepared -> ThemeStartupReadiness.PREPARED
    selectedKey==ThemeKey.Builtin&&!pending&&preparationFailed -> ThemeStartupReadiness.NATIVE_FALLBACK
    else -> ThemeStartupReadiness.LOADING
}

internal fun matchingPreparation(preparation:ThemePreparation?,selectedKey:ThemeKey?,dark:Boolean,revision:Long)=
    preparation?.takeIf{it.key==selectedKey&&it.dark==dark&&it.revision==revision}

/** Once initial content is visible, later theme switches must keep the same
 * composition location, NavHost, HomeViewModel, drafts and scroll state. */
@Composable internal fun rememberInitialContentAdmission(ready:Boolean):Boolean {
    var admitted by remember{mutableStateOf(false)}
    SideEffect{if(ready)admitted=true}
    return admitted||ready
}

internal fun startupBackground(dark:Boolean)=if(dark)Color(0xFF17191C)else Color(0xFFF7F7F7)
@Composable internal fun ThemeStartupScreen(dark:Boolean) {
    Box(Modifier.fillMaxSize().background(startupBackground(dark)).testTag("theme.startup.loading"),
        contentAlignment=Alignment.Center) {
        CircularProgressIndicator(color=if(dark)Color(0xFFB6BCC4)else Color(0xFF616870))
    }
}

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
    // Do not read the bundled default templates when an external theme is selected.
    val builtin=remember(context.applicationContext){lazy{runCatching{BuiltInTheme.load(context.applicationContext)}}}
    LaunchedEffect(Unit){themeStartupLog(context,"phase=host_start elapsedMs=${SystemClock.elapsedRealtime()}")}
    val resolver=remember{DtcgResolver()}
    val state by manager.state.collectAsState()
    LaunchedEffect(manager){manager.initialize()}
    val message=state.message
    LaunchedEffect(message){if(message!=null){Toast.makeText(context,message,Toast.LENGTH_LONG).show();manager.dismissMessage(message)}}
    val systemDark=isSystemInDarkTheme()
    val dark=effectiveDarkAppearance(state.appearanceMode,systemDark)
    val selectedKey=state.selectedKey.takeIf{state.initialized}
    val snapshot=when {
        selectedKey==null -> null
        selectedKey==ThemeKey.Builtin -> builtin.value.getOrNull()
        state.pendingKey!=null -> state.pendingSnapshot
        else -> state.activeSnapshot
    }
    val revision=state.activationRevision
    val preparation by produceState<ThemePreparation?>(null,snapshot,dark,revision){
        val target=snapshot
        if(target==null){value=null;return@produceState}
        val started=SystemClock.elapsedRealtime()
        val result=withContext(Dispatchers.Default){try{Result.success(prepareCurrentTheme(target,dark,resolver,context))}
        catch(t:CancellationException){throw t}catch(t:Exception){Result.failure(t)}}
        val finished=SystemClock.elapsedRealtime()
        themeStartupLog(context,"phase=host_prepare durationMs=${finished-started} elapsedMs=$finished ok=${result.isSuccess} dark=$dark modes=1")
        value=ThemePreparation(target.key,dark,revision,result)
    }
    val matched=matchingPreparation(preparation,selectedKey,dark,revision)
    val prepared=matched?.result?.getOrNull()
    val missingSnapshotError=remember(selectedKey,snapshot,builtin){
        when {
            selectedKey==null||snapshot!=null -> null
            selectedKey==ThemeKey.Builtin -> builtin.value.exceptionOrNull()
            else -> IllegalStateException("Selected theme snapshot missing")
        }
    }
    val error=matched?.result?.exceptionOrNull()?:missingSnapshotError
    LaunchedEffect(error,selectedKey,dark,revision){if(error!=null&&selectedKey!=null)
        manager.markRenderFailed(selectedKey,revision,"主题布局校验失败，已恢复默认")}
    val pending=state.pendingKey!=null
    val readiness=themeStartupReadiness(state.initialized,selectedKey,pending,prepared!=null,error!=null)
    val showContent=rememberInitialContentAdmission(readiness!=ThemeStartupReadiness.LOADING)
    val session=remember(prepared,manager,revision,pending){prepared?.let{p->ThemeSession(p,revision,pending,
        beginRender={manager.beginRender(p.snapshot.key,revision)},
        healthy={manager.markHealthy(p.snapshot.key,revision)},
        failed={reason->manager.markRenderFailed(p.snapshot.key,revision,reason)})}}
    // SAME composition location for the content even during pending/failed theme loads.
    // Changing a theme cannot replace the NavHost, privacy gate or existing HomeViewModel.
    val shown=prepared?.resolved?:preparation?.takeIf{matched==null&&it.dark==dark}?.result?.getOrNull()?.resolved
    val colors=shown?.colors?:if(dark)DarkJournal else LightJournal
    val chrome=remember{SystemBarChromeState()}
    val background=if(showContent)colors.background else startupBackground(dark)
    val palette=if(showContent)chrome.palette?:solidBarPalette(background) else solidBarPalette(background)
    MaterialTheme(colorScheme=colors,typography=shown?.typography?:Typography,
        shapes=shown?.shapes?:androidx.compose.material3.Shapes()){
        CompositionLocalProvider(LocalThemeSession provides session,
            LocalThemeStartupReadiness provides readiness,
            LocalSystemBarChrome provides chrome,LocalJustDidTokens provides (shown?.tokens?:resolveJustDidTokens(colors))){
            SystemBarBackdrop(systemBarsWindow,background,palette){
                if(showContent)content() else ThemeStartupScreen(dark)
            }
        }
    }
}
