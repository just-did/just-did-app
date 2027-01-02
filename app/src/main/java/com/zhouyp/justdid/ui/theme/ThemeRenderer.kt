package com.zhouyp.justdid.ui.theme

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.navigation.NavController
import androidx.navigation.NavBackStackEntry
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.lifecycle.Lifecycle
import com.zhouyp.justdid.ui.home.*
import com.yandex.div.compose.DivContext
import com.yandex.div.compose.DivView
import com.yandex.div.compose.DivReporter
import com.yandex.div.compose.divConfiguration
import com.yandex.div.compose.actions.DivActionSource
import com.yandex.div.compose.actions.DivActionData
import com.yandex.div.compose.actions.DivActionHandlingContext
import com.yandex.div.compose.actions.DivCustomActionData
import com.yandex.div.compose.actions.DivExternalActionHandler
import com.yandex.div.compose.custom.DivCustomEnvironment
import com.yandex.div.compose.custom.DivCustomViewFactory
import com.yandex.div.core.network.DivNetworkClient
import com.yandex.div.compose.font.DivFontSource
import com.yandex.div.compose.font.DivFontSourceProvider
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import kotlinx.coroutines.delay

private val ThemeFonts=object:DivFontSourceProvider{
    override fun getFontSource(fontFamilyName:String?,weight:FontWeight):DivFontSource=
        DivFontSource.FontFamily(when(fontFamilyName){"serif"->FontFamily.Serif;"monospace"->FontFamily.Monospace;else->FontFamily.SansSerif})
}
private fun fontRoles(theme:PreparedTheme):Map<String,String>{
    fun family(f:FontFamily?)=when(f){FontFamily.Serif->"serif";FontFamily.Monospace->"monospace";else->"sans-serif"}
    val t=theme.resolved.typography
    return mapOf("jd_body_font_sp" to family(t.bodyMedium.fontFamily),"jd_title_small_sp" to family(t.titleSmall.fontFamily),"jd_label_sp" to family(t.labelMedium.fontFamily))
}
private class HostSlotFactory(private val body:@Composable (Modifier)->Unit):DivCustomViewFactory{
    @Composable override fun Content(modifier:Modifier,environment:DivCustomEnvironment){body(modifier)}
}

@Composable fun ThemedHomeScreen(navController:NavController,homeEntry:NavBackStackEntry){
    val session=LocalThemeSession.current
    val currentEntry by navController.currentBackStackEntryAsState()
    val lifecycle by homeEntry.lifecycle.currentStateFlow.collectAsState()
    val foreground=currentEntry?.id==homeEntry.id&&lifecycle==Lifecycle.State.RESUMED
    fun foregroundNow()=navController.currentBackStackEntry?.id==homeEntry.id&&homeEntry.lifecycle.currentState==Lifecycle.State.RESUMED
    val renderSession=rememberAdmittedTheme(session,foreground,::foregroundNow)
    // Keep the route mounted so it can reach RESUMED, but never expose the
    // default native home while its first pending-theme admission is waiting.
    val readiness=LocalThemeStartupReadiness.current
    val showHome=rememberInitialContentAdmission(renderSession!=null||readiness==ThemeStartupReadiness.NATIVE_FALLBACK)
    if(!showHome){
        ThemeStartupScreen(session?.prepared?.dark?:isSystemInDarkTheme())
        return
    }
    val renderer:(@Composable (HomeRenderScope)->Unit)?=renderSession?.let{shown->
        {scope->key(shown.prepared.snapshot.key,shown.revision){
            DynamicHome(scope,shown,foreground,::foregroundNow)
        }}
    }
    HomeScreen(navController=navController,singleDateMode=renderSession?.prepared?.home?.week==true,
        collapseTimeHeaders=renderSession!=null,renderer=renderer,visualStyle=renderSession?.prepared?.visualStyle)
}

/** Shared actual foreground gate; an unconfirmed trial never composes DivKit until
 * the persisted render marker is acknowledged. Preserve admission when healthy
 * flips pending to active for the same revision, without resetting the Home VM. */
@Composable
internal fun rememberAdmittedTheme(session:ThemeSession?,foreground:Boolean,foregroundNow:()->Boolean):ThemeSession?{
    var admitted by remember(session?.prepared?.snapshot?.key,session?.revision){mutableStateOf(false)}
    LaunchedEffect(session?.prepared?.snapshot?.key,session?.revision,session?.pending,foreground){
        if(session?.pending==true&&foreground&&foregroundNow())admitted=session.beginRender()
    }
    return session?.takeIf{!it.pending||(foreground&&admitted&&foregroundNow())}
}
@Composable internal fun DynamicHome(scope:HomeRenderScope,session:ThemeSession,foreground:Boolean,foregroundNow:()->Boolean){
    val prepared=session.prepared
    val latest=rememberUpdatedState(scope)
    val context=LocalContext.current
    val handler=remember{Handler(Looper.getMainLooper())}
    val key=prepared.snapshot.key
    val renderStarted=remember(key,session.revision){SystemClock.elapsedRealtime()}
    var readyLogged by remember(key,session.revision){mutableStateOf(false)}
    var failed by remember(key){mutableStateOf(false)}
    var rowsFailed by remember(key){mutableStateOf(false)}
    val seen=remember(key){mutableStateListOf<HomeSlot>()}
    val reportRoot=remember(key){object:DivReporter(){
        override fun reportError(message:String){handler.post{failed=true}}
        override fun reportError(e:Exception){handler.post{failed=true}}
    }}
    val reportRows=remember(key){object:DivReporter(){
        override fun reportError(message:String){handler.post{rowsFailed=true}}
        override fun reportError(e:Exception){handler.post{rowsFailed=true}}
    }}
    val actionHandler=remember(key){object:DivExternalActionHandler{
        override fun handle(context:DivActionHandlingContext,action:DivActionData){ /* external actions never forwarded */ }
        override fun handleCustomAction(context:DivActionHandlingContext,action:DivCustomActionData){
            if(action.source!=DivActionSource.TAP||action.id!="open_day")return
            val payload=action.payload?:return
            val bound=payload.optString("key");val date=payload.optString("date")
            if(bound.isBlank()||date.isBlank())return
            latest.value.dispatchTemplate("open_day",bound,date)
        }
    }}
    val roleFamilies=remember(prepared.resolved.typography){fontRoles(prepared)}
    val roleStyles=remember(prepared.resolved.typography){themeTextRoleStyles(prepared.resolved)}
    val entryBase=remember(prepared.entry,prepared.snapshot.key,roleFamilies,roleStyles){runCatching{ThemeLayout.preparseEntry(prepared.entry,prepared.snapshot.assetDir,roleFamilies,roleStyles)}.getOrNull()}
    // Slot factories outlive a recomposition of the same theme, so use the current resolved props.
    val currentPrepared=rememberUpdatedState(prepared)
    val currentEntryBase=rememberUpdatedState(entryBase)
    val currentRoleFamilies=rememberUpdatedState(roleFamilies)
    val currentRoleStyles=rememberUpdatedState(roleStyles)
    val rowContext=remember(context,key){DivContext(context,divConfiguration{
        this.actionHandler=actionHandler
        reporter=reportRows
        networkClient=DivNetworkClient{error("Theme network disabled")}
        imageLoaderConfiguration=LocalThemeImages(prepared.snapshot.assetDir)
        fontSourceProvider=ThemeFonts
    })}
    val mainContext=remember(context,key){DivContext(context,divConfiguration{
        this.actionHandler=actionHandler
        reporter=reportRoot
        networkClient=DivNetworkClient{error("Theme network disabled")}
        imageLoaderConfiguration=LocalThemeImages(prepared.snapshot.assetDir)
        fontSourceProvider=ThemeFonts
        customViewFactories=HomeSlot.entries.associate{slot->slot.id to HostSlotFactory{mod->
            val current=latest.value
            val observed=mod.onGloballyPositioned{coordinates->
                if(coordinates.size.width>0&&coordinates.size.height>0&&!seen.contains(slot))seen.add(slot)
            }
            if(slot==HomeSlot.FEED){
                val active=currentPrepared.value
                val base=currentEntryBase.value
                val roles=currentRoleFamilies.value
                val textRoles=currentRoleStyles.value
                val styleBindings=remember(current.presentation.style,active.localColors){current.presentation.style.bindings()+active.localColors}
                current.registry.render(slot,observed,rowRenderer={row,onDay->
                    // Host excludes projected time-header rows that already appear in actual entry text.
                    // Standalone time-header/placeholder rows retain native fallback.
                    if(rowsFailed)RenderNativeProjectedRow(row,onDay)
                    else DynamicRow(row,styleBindings,active,rowContext,base,roles,textRoles,onDay){rowsFailed=true}
                },singleDate=active.home.week)
            }else current.registry.render(slot,observed)
        }}
    })}
    val bindings=scope.presentation.bindings()+scope.presentation.style.bindings()+prepared.localColors+mapOf(
        "jd_light_art_visibility" to if(prepared.dark)"gone" else "visible",
        "jd_dark_art_visibility" to if(prepared.dark)"visible" else "gone")
    val homeVisibleBindings=prepared.home.refs.associateWith{bindings.getValue(it)}
    val card=remember(prepared.home,homeVisibleBindings,key){runCatching{
        ThemeLayout.makeData(prepared.home,homeVisibleBindings,"home:"+key.id+":"+key.version+":"+homeVisibleBindings.hashCode(),prepared.snapshot.assetDir,roleFamilies=roleFamilies,roleStyles=roleStyles)
    }.getOrNull()}
    val ready=HomeSlot.entries.filter{it.required}.all{it in seen}
    LaunchedEffect(key,session.revision,session.pending,foreground,ready,failed,rowsFailed,card==null){
        if(!foreground||!foregroundNow())return@LaunchedEffect
        if(failed||card==null){session.failed("主题首页渲染失败，已恢复默认")}
        else if(rowsFailed){session.failed("主题日报渲染失败，已恢复默认")}
        else if(ready){
            if(!readyLogged){
                val finished=SystemClock.elapsedRealtime()
                themeStartupLog(context,"phase=required_slots_positioned durationMs=${finished-renderStarted} elapsedMs=$finished pending=${session.pending}")
                readyLogged=true
            }
            if(session.pending){withFrameNanos{};withFrameNanos{};if(!failed&&!rowsFailed&&foregroundNow())session.healthy()}
        }
        else{delay(5000);if(foregroundNow()&&!HomeSlot.entries.filter{it.required}.all{it in seen}){failed=true;session.failed("主题核心组件未加载，已恢复默认")}}
    }
    if(card==null||failed){
        Column(Modifier.fillMaxSize()){scope.registry.render(HomeSlot.TOPBAR);scope.registry.render(HomeSlot.FEED,Modifier.weight(1f));scope.registry.render(HomeSlot.COMPOSER)}
    }else{
        CompositionLocalProvider(LocalContext provides mainContext){
            DisposableEffect(mainContext,card){onDispose{mainContext.clearViewContext(card)}}
            DivView(card,Modifier.fillMaxSize())
        }
    }
}

/** Current day accent uses the resolved paired semantic roles, not a theme-controlled expression. */
internal fun dayStyleBindings(style:Map<String,Any>,isToday:Boolean):Map<String,Any> {
    val state=if(isToday)"today" else "history"
    fun local(suffix:String,standard:String)=style["jd_local_day_"+state+"_"+suffix]?:style.getValue(standard)
    val bg=local("bg",if(isToday)"jd_primary" else "jd_surface_variant")
    return mapOf(
        "jd_day_accent" to local("accent",if(isToday)"jd_primary" else "jd_on_surface_variant"),
        "jd_day_chip_bg" to bg,
        "jd_day_chip_bg_end" to (style["jd_local_day_"+state+"_bg_end"]?:bg),
        "jd_day_chip_fg" to local("fg",if(isToday)"jd_on_primary" else "jd_on_surface_variant"))
}
/** An optional, paired local display palette selected by the real diary source. */
internal fun entryStyleBindings(style:Map<String,Any>,source:String):Map<String,Any>{
    val pending=source=="STAGING"
    val state=if(pending)"pending" else "synced"
    fun local(suffix:String,standard:String)=style["jd_local_entry_"+state+"_"+suffix]?:style.getValue(standard)
    return mapOf(
        "jd_entry_bubble_bg" to local("bg",if(pending)"jd_primary" else "jd_surface_variant"),
        "jd_entry_bubble_fg" to local("fg",if(pending)"jd_on_primary" else "jd_on_surface_variant"))
}
/** Only the actual first/last entry in a day receives the authored group-corner size. */
internal fun entryDayCornersBindings(first:Boolean,last:Boolean,radius:Int):Map<String,Any>{
    val amount=radius.coerceIn(0,32)
    return mapOf("jd_entry_day_top_radius" to if(first)amount else 0,
        "jd_entry_day_bottom_radius" to if(last)amount else 0)
}
/** Generic, bounded native contour for the outer dynamic card only.
 * The DivKit view remains the real editable/theme-described content layout.
 * This replaces unsupported arbitrary CSS clip polygons with audited cuts,
 * and static marker geometry uses only the real source/time of a host row.
 */
@Composable private fun FramedDivRow(row:HomeRowProjection,style:HomeSlotVisual?,content:@Composable (Modifier)->Unit){
    if(style==null){content(Modifier.fillMaxWidth());return}
    if(row.kind==HomeRowKind.DAY_HEADER){
        val cut=style.number("day_cut_top_right",0)
        if(cut>0)content(Modifier.fillMaxWidth().clip(CutCornerShape(topStart=0.dp,topEnd=cut.dp,bottomEnd=0.dp,bottomStart=0.dp)))
        else content(Modifier.fillMaxWidth())
        return
    }
    val topRight=style.number("entry_cut_top_right",0)
    val bottomLeft=style.number("entry_cut_bottom_left",0)
    val inset=style.number("entry_frame_inset_left",0)
    val gap=style.number("entry_frame_gap_bottom",0)
    val width=style.number("entry_frame_border_width",0)
    val marker=style.option("entry_marker_shape","none")=="diamond"&&row.time.isNotBlank()&&!row.continuation
    if(topRight==0&&bottomLeft==0&&inset==0&&gap==0&&width==0&&!marker){
        content(Modifier.fillMaxWidth());return
    }
    val shape=CutCornerShape(topStart=0.dp,topEnd=topRight.dp,bottomEnd=0.dp,bottomStart=bottomLeft.dp)
    val palette=MaterialTheme.colorScheme
    val edge=style.color("entry_frame_border_color",palette.outlineVariant)
    val pending=row.source=="STAGING"
    val markerColor=if(pending)style.color("entry_marker_pending_color",palette.tertiary)
        else style.color("entry_marker_color",palette.primary)
    val markerOutline=style.color("entry_marker_outline_color",edge)
    val outer=Modifier.fillMaxWidth().then(if(marker)Modifier.drawBehind{
        val half=style.number("entry_marker_size",9).dp.toPx()/2f
        val center=Offset(style.number("entry_rail_offset",5).dp.toPx(),style.number("entry_rail_anchor",13).dp.toPx())
        val path=Path().apply{
            moveTo(center.x,center.y-half);lineTo(center.x+half,center.y)
            lineTo(center.x,center.y+half);lineTo(center.x-half,center.y);close()
        }
        drawPath(path,markerColor)
        if(pending)drawPath(path,markerOutline,style=Stroke(1.dp.toPx()))
    }else Modifier)
    Box(outer){
        Box(Modifier.fillMaxWidth().padding(start=inset.dp,bottom=gap.dp)){
            content(Modifier.fillMaxWidth().clip(shape).then(if(width>0)Modifier.border(width.dp,edge,shape)else Modifier))
        }
    }
}
@Composable private fun DynamicRow(row:HomeRowProjection,styleBindings:Map<String,Any>,prepared:PreparedTheme,context:DivContext,entryBase:com.yandex.div2.DivData?,roleFamilies:Map<String,String>,roleStyles:Map<String,ThemeTextRoleStyle>,onDay:()->Unit,onInvalid:()->Unit){
    if(row.kind==HomeRowKind.PLACEHOLDER||row.kind==HomeRowKind.TIME_HEADER){RenderNativeProjectedRow(row,onDay);return}
    val day=row.kind==HomeRowKind.DAY_HEADER
    val layout=if(day)prepared.day else prepared.entry
    // Materialize only the declared typed references, and reuse them for unchanged visible rows.
    val groupRadius=prepared.visualStyle?.feed?.number("day_group_radius",0)?:0
    val used=remember(row,styleBindings,layout,groupRadius){
        val rowBindings=row.bindings()+(if(day)dayStyleBindings(styleBindings,row.isToday)else entryStyleBindings(styleBindings,row.source)+entryDayCornersBindings(row.firstInDay,row.lastInDay,groupRadius))
        layout.refs.associateWith{rowBindings[it]?:styleBindings.getValue(it)}
    }
    val card=remember(layout,used,row.key,prepared.snapshot.key,roleFamilies,entryBase,roleStyles){runCatching{
        ThemeLayout.makeData(layout,used,prepared.snapshot.key.id+":"+row.key+":"+used.hashCode(),prepared.snapshot.assetDir,
            if(day)row.key else null,if(day)row.date.toString() else null,roleFamilies,if(day)null else entryBase,roleStyles)
    }.getOrNull()}
    if(card==null){
        LaunchedEffect(layout,row.key){onInvalid()}
        RenderNativeProjectedRow(row,onDay)
    }
    else {
        val rendered:@Composable ()->Unit={
            CompositionLocalProvider(LocalContext provides context){
                DisposableEffect(context,card){onDispose{context.clearViewContext(card)}}
                FramedDivRow(row,prepared.visualStyle?.feed){modifier->DivView(card,modifier)}
            }
        }
        // Compatible packages may not declare the new empty-day label. Keep the
        // real empty state accessible without replacing their dynamic date template.
        if(day&&row.isToday&&!row.hasReport&&"jd_day_empty_text" !in layout.refs){
            Column(Modifier.fillMaxWidth()){
                rendered()
                Text("今天还没有记录",style=MaterialTheme.typography.bodyMedium,
                    color=MaterialTheme.colorScheme.onSurfaceVariant,modifier=Modifier.padding(horizontal=12.dp,vertical=8.dp))
            }
        }else rendered()
    }
}