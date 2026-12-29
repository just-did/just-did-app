package com.zhouyp.justdid.ui.settings

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.material3.ButtonDefaults
import androidx.compose.foundation.border
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckBox
import androidx.compose.material.icons.filled.IndeterminateCheckBox
import androidx.compose.material.icons.outlined.CheckBoxOutlineBlank
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavController
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import com.zhouyp.justdid.ui.navigation.Route
import com.zhouyp.justdid.ui.theme.justDidTokens
import com.zhouyp.justdid.ui.privacy.PrivacyPolicyDialog
import com.zhouyp.justdid.ui.qrcode.CustomScannerActivity
import java.time.LocalDate
import java.time.YearMonth

private sealed interface PendingClear {
    val message: String

    data object SelectedDates : PendingClear {
        override val message = "删除所选日期在这部手机上的日报缓存？电脑上的记录不会删除。"
    }

    data class TimeRange(val label: String, val cutoff: LocalDate) : PendingClear {
        override val message = "删除${label}前的本机日报缓存？电脑上的记录不会删除。"
    }
}

@Composable
fun SettingsScreen(
    navController: NavController,
    viewModel: SettingsViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsState()
    val scanLauncher = rememberLauncherForActivityResult(ScanContract()) { result ->
        result.contents?.takeIf { it.isNotEmpty() }?.let(viewModel::connectToMaster)
    }
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(viewModel) {
        viewModel.settingsUiEvents.collect { event ->
            when (event) {
                is SettingsUiEvent.Toast -> kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main.immediate) {
                    Toast.makeText(context, event.message, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }
    DisposableEffect(viewModel, lifecycleOwner) {
        lifecycleOwner.lifecycle.addObserver(viewModel)
        onDispose { lifecycleOwner.lifecycle.removeObserver(viewModel) }
    }

    var pendingClearDialog by remember { mutableStateOf<PendingClear?>(null) }
    var showWithdrawDialog by remember { mutableStateOf(false) }
    var showPrivacyPolicy by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme

    DataManagementContent(uiState,DataManagementActions(
        back={navController.popBackStack()},
        connect={
            scanLauncher.launch(ScanOptions().apply {
                setCaptureActivity(CustomScannerActivity::class.java)
                setDesiredBarcodeFormats(ScanOptions.QR_CODE)
                setPrompt("扫描电脑端二维码建立连接")
                setBeepEnabled(false)
                setOrientationLocked(true)
            })
        },
        refresh=viewModel::refreshCacheUsage,
        mode=viewModel::toggleMode,
        month=viewModel::navigateMonth,
        currentMonth=viewModel::goToCurrentMonth,
        toggleAll=viewModel::toggleSelectAllInMonth,
        selectDate=viewModel::selectDate,
        clearSelection=viewModel::clearSelection,
        submit={
            if(uiState.mode==CalendarMode.FETCH)viewModel.fetchSelected()
            else if(uiState.selectedDates.isNotEmpty())pendingClearDialog=PendingClear.SelectedDates
        },
        rangeMenu=viewModel::toggleDropdownMenu,
        clearRange={label,cutoff->
            viewModel.toggleDropdownMenu(false)
            pendingClearDialog=PendingClear.TimeRange(label,cutoff)
        },
        migration={navController.navigate(Route.Migration.route)},
        themeManagement={navController.navigate(Route.ThemeManagement.route)},
        privacy={showPrivacyPolicy=true},
        withdraw={showWithdrawDialog=true}
    ))

    pendingClearDialog?.let { pending ->
        AlertDialog(
            onDismissRequest = { pendingClearDialog = null },
            title = { Text("清理本机缓存？") },
            text = { Text(pending.message) },
            confirmButton = {
                TextButton(onClick = {
                    pendingClearDialog = null
                    when (pending) {
                        PendingClear.SelectedDates -> viewModel.clearSelected()
                        is PendingClear.TimeRange -> viewModel.clearBefore(pending.cutoff)
                    }
                }) { Text("确认清理", color = colors.error) }
            },
            dismissButton = { TextButton(onClick = { pendingClearDialog = null }) { Text("取消") } }
        )
    }
    if (showWithdrawDialog) {
        AlertDialog(
            onDismissRequest = { showWithdrawDialog = false },
            title = { Text("撤回隐私同意？") },
            text = { Text("撤回后将停用记录、同步等核心功能。现有记录、缓存日报和电脑连接地址不会自动删除。") },
            confirmButton = {
                TextButton(onClick = {
                    showWithdrawDialog = false
                    viewModel.withdrawPrivacyConsent()
                }) { Text("确认撤回", color = colors.error) }
            },
            dismissButton = { TextButton(onClick = { showWithdrawDialog = false }) { Text("取消") } }
        )
    }
    if (showPrivacyPolicy) PrivacyPolicyDialog(onDismiss = { showPrivacyPolicy = false })
}

/** Presentation-only callbacks. The production screen above still owns actual
 * ViewModel/actions, scanner permission and destructive confirmation dialogs. */
internal data class DataManagementActions(
    val back:()->Unit,val connect:()->Unit,val refresh:()->Unit,
    val mode:(CalendarMode)->Unit,val month:(Int)->Unit,val currentMonth:()->Unit,
    val toggleAll:()->Unit,val selectDate:(LocalDate)->Unit,val clearSelection:()->Unit,
    val submit:()->Unit,val rangeMenu:(Boolean)->Unit,val clearRange:(String,LocalDate)->Unit,
    val migration:()->Unit,val themeManagement:()->Unit,
    val privacy:()->Unit,val withdraw:()->Unit
)

@Composable
internal fun DataManagementContent(state:SettingsUiState,actions:DataManagementActions) {
    val semantic=justDidTokens()
    val colors=MaterialTheme.colorScheme
    val context=LocalContext.current
    ManagementFrame("数据管理",actions.back) {
        ManagementCard(Modifier.testTag("data-connection-card")) {
            Box {
                val enlarged=LocalDensity.current.fontScale>1.3f
                val status:@Composable (Modifier)->Unit={m->
                    Row(m,verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                        ManagementIcon("desktop",colors.primary,21)
                        Column(Modifier.weight(1f)) {
                            Text("电脑连接",style=MaterialTheme.typography.titleSmall,fontWeight=FontWeight.SemiBold,color=colors.onSurface)
                            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(5.dp)) {
                                val statusColor=if(state.isConnected)semantic.successForeground else colors.onSurfaceVariant
                                Box(Modifier.size(6.dp).background(statusColor,CircleShape))
                                Text(if(state.isConnected)"已连接" else "未连接",
                                    style=MaterialTheme.typography.bodySmall,color=statusColor)
                            }
                        }
                    }
                }
                val scan:@Composable (Modifier)->Unit={m->
                    Button(onClick=actions.connect,modifier=m.heightIn(min=48.dp).testTag("data-scan"),
                        shape=MaterialTheme.shapes.small,contentPadding=androidx.compose.foundation.layout.PaddingValues(horizontal=12.dp,vertical=8.dp)) {
                        ManagementIcon("scan",colors.onPrimary,17)
                        Text("扫码连接",Modifier.padding(start=5.dp))
                    }
                }
                if(enlarged&&!state.isConnected)Column(verticalArrangement=Arrangement.spacedBy(4.dp)){
                    status(Modifier.fillMaxWidth());scan(Modifier.fillMaxWidth())
                }else Row(Modifier.fillMaxWidth().heightIn(min=52.dp),verticalAlignment=Alignment.CenterVertically,
                    horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    status(Modifier.weight(1f));if(!state.isConnected)scan(Modifier)
                }
            }
        }
        ManagementCard(Modifier.testTag("data-report-card")) {
            val clearing=state.mode==CalendarMode.CLEAR
            val accent=if(clearing)colors.error else colors.primary
            val onAccent=if(clearing)colors.onError else colors.onPrimary
            val (track,trackForeground)=managementTrackColors()
            val used=android.text.format.Formatter.formatShortFileSize(context,state.cacheUsedBytes)
            val total=android.text.format.Formatter.formatShortFileSize(context,state.cacheTotalBytes)
            val largeReport=LocalDensity.current.fontScale>1.3f
            val reportTitle:@Composable (Modifier)->Unit={m->
                Text("日报管理",m.testTag("data-report-title"),style=MaterialTheme.typography.titleSmall,
                    fontWeight=FontWeight.SemiBold,color=colors.onSurface)
            }
            val cacheRefresh:@Composable (Modifier)->Unit={m->
                TextButton(onClick=actions.refresh,modifier=m.testTag("data-refresh"),
                    contentPadding=androidx.compose.foundation.layout.PaddingValues(horizontal=4.dp,vertical=6.dp)) {
                    Text("缓存 $used / $total",if(largeReport)Modifier.weight(1f)else Modifier,
                        style=MaterialTheme.typography.bodySmall,color=colors.onSurfaceVariant)
                    Box(Modifier.width(5.dp));ManagementIcon("refresh",colors.onSurfaceVariant,16)
                }
            }
            if(largeReport)Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(2.dp)){
                reportTitle(Modifier.fillMaxWidth())
                cacheRefresh(Modifier.fillMaxWidth())
            }else Row(Modifier.fillMaxWidth().heightIn(min=48.dp),verticalAlignment=Alignment.CenterVertically) {
                reportTitle(Modifier.weight(1f))
                cacheRefresh(Modifier)
            }
            val modeSegments:@Composable (Modifier)->Unit={m->
                ModeSegment("获取日报","download",CalendarMode.FETCH,state.mode,accent,actions.mode,m)
                ModeSegment("清理缓存","trash",CalendarMode.CLEAR,state.mode,accent,actions.mode,m)
            }
            val modeTrack=Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(track).padding(3.dp)
            if(largeReport)Column(modeTrack,verticalArrangement=Arrangement.spacedBy(3.dp)){
                modeSegments(Modifier.fillMaxWidth())
            }else Row(modeTrack,verticalAlignment=Alignment.CenterVertically){
                modeSegments(Modifier.weight(1f))
            }
            MonthNavigation(state,accent,actions)
            CalendarGrid(state.currentMonth,state.selectedDates,state.reportStatus,actions.selectDate,state.mode)
            Row(Modifier.fillMaxWidth().heightIn(min=42.dp),horizontalArrangement=Arrangement.spacedBy(10.dp),
                verticalAlignment=Alignment.CenterVertically) {
                Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                    val large=LocalDensity.current.fontScale>1.3f
                    val legend:@Composable ()->Unit={
                        StatusLegend("已缓存",semantic.successForeground,false)
                        StatusLegend("需获取/更新",semantic.pendingForeground,true)
                    }
                    if(large)Column(verticalArrangement=Arrangement.spacedBy(3.dp)){legend()}
                    else Row(horizontalArrangement=Arrangement.spacedBy(10.dp),verticalAlignment=Alignment.CenterVertically){legend()}
                }
                if(state.selectedDates.isNotEmpty())TextButton(onClick=actions.clearSelection,modifier=Modifier.testTag("data-reset-selection")){
                    Text("取消选择",style=MaterialTheme.typography.bodySmall,color=accent)
                }
            }
            val enabled=state.selectedDates.isNotEmpty()&&if(clearing)!state.isClearing else state.isConnected&&!state.isFetching
            val count=if(state.selectedDates.isNotEmpty())"（${state.selectedDates.size} 天）" else ""
            val submitText=when{
                clearing&&state.isClearing->"正在清理..."
                clearing->"清理缓存$count"
                state.isFetching->"正在获取..."
                !state.isConnected->"连接电脑后获取"
                else->"获取日报$count"
            }
            val submit:@Composable (Modifier)->Unit={m->
                Button(onClick=actions.submit,enabled=enabled,modifier=m.heightIn(min=48.dp).testTag("data-submit"),
                    shape=MaterialTheme.shapes.medium,colors=ButtonDefaults.buttonColors(containerColor=accent,contentColor=onAccent,
                        disabledContainerColor=track,disabledContentColor=trackForeground),
                    contentPadding=androidx.compose.foundation.layout.PaddingValues(horizontal=8.dp,vertical=8.dp)){
                    Text(submitText)
                }
            }
            val range:@Composable (Modifier)->Unit={m->
                Box(m){
                    Button(onClick={actions.rangeMenu(true)},enabled=!state.isClearing,
                        modifier=Modifier.fillMaxWidth().heightIn(min=48.dp).testTag("data-clear-range"),
                        shape=MaterialTheme.shapes.medium,colors=ButtonDefaults.buttonColors(containerColor=colors.errorContainer,contentColor=colors.onErrorContainer),
                        contentPadding=androidx.compose.foundation.layout.PaddingValues(horizontal=8.dp,vertical=8.dp)) {
                        Text("按时间清理");ManagementIcon("down",colors.onErrorContainer,16)
                    }
                    DropdownMenu(expanded=state.showDropdownMenu,onDismissRequest={actions.rangeMenu(false)}) {
                        listOf("一周" to LocalDate.now().minusDays(7),"一个月" to LocalDate.now().minusMonths(1),
                            "一年" to LocalDate.now().minusYears(1)).forEach{(label,cutoff)->
                            DropdownMenuItem(text={Text("清理${label}前的缓存")},onClick={actions.clearRange(label,cutoff)})
                        }
                    }
                }
            }
            if(clearing&&LocalDensity.current.fontScale<=1.3f)Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                range(Modifier.weight(.43f));submit(Modifier.weight(.57f))
            }else{
                if(clearing)range(Modifier.fillMaxWidth())
                submit(Modifier.fillMaxWidth())
            }
        }
        ManagementCard(Modifier.testTag("data-migration-card")){
            ManagementLink("数据迁移","旧电脑 → 手机 → 新电脑","transfer",actions.migration,Modifier.testTag("data-migration"))
        }
        ManagementCard(Modifier.testTag("data-theme-card")){
            ManagementLink("主题管理","导入安装、切换主题与外观模式","theme",actions.themeManagement,Modifier.testTag("data-theme-management"))
        }
        ManagementCard(Modifier.testTag("data-privacy-card")){
            val policy:@Composable (Modifier)->Unit={m->
                Row(m.heightIn(min=48.dp).clickable(role=Role.Button,onClick=actions.privacy).testTag("data-policy"),
                    verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                    ManagementIcon("privacy",colors.primary,21)
                    Text("隐私政策",style=MaterialTheme.typography.titleSmall,fontWeight=FontWeight.SemiBold,color=colors.onSurface)
                }
            }
            val withdraw:@Composable ()->Unit={TextButton(onClick=actions.withdraw,modifier=Modifier.testTag("data-withdraw")){
                Text("撤回隐私同意",color=colors.error)
            }}
            if(LocalDensity.current.fontScale>1.3f)Column{policy(Modifier.fillMaxWidth());withdraw()}
            else Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){policy(Modifier.weight(1f));withdraw()}
        }
    }
}
/** The V1 paper-colored recess, even when a theme makes background and card identical. */
@Composable
private fun managementTrackColors():Pair<Color,Color> {
    val c=MaterialTheme.colorScheme
    fun contrast(a:Color,b:Color):Float {
        val x=a.luminance(); val y=b.luminance()
        return (maxOf(x,y)+.05f)/(minOf(x,y)+.05f)
    }
    val track=if(contrast(c.background,c.surface)>=1.08f)c.background
        else if(contrast(c.surfaceVariant,c.surface)>=1.08f)c.surfaceVariant
        else lerp(c.surface,c.onSurface,.12f)
    val foreground=listOf(c.onSurfaceVariant,c.onBackground,c.onSurface)
        .firstOrNull{contrast(it,track)>=4.5f}
        ?:listOf(Color.Black,Color.White).maxBy{contrast(it,track)}
    return track to foreground
}
@Composable
private fun ModeSegment(label:String,icon:String,mode:CalendarMode,current:CalendarMode,accent:Color,
                        onSelect:(CalendarMode)->Unit,modifier:Modifier=Modifier) {
    val colors=MaterialTheme.colorScheme;val chosen=mode==current
    val fg=if(chosen)accent else managementTrackColors().second
    Row(modifier.heightIn(min=48.dp).clip(MaterialTheme.shapes.small)
        .background(if(chosen)colors.surface else Color.Transparent)
        .semantics{selected=chosen}.clickable(role=Role.Tab){onSelect(mode)}
        .testTag(if(mode==CalendarMode.FETCH)"data-mode-fetch" else "data-mode-clear")
        .padding(horizontal=5.dp,vertical=6.dp),
        horizontalArrangement=Arrangement.Center,verticalAlignment=Alignment.CenterVertically) {
        ManagementIcon(icon,fg,17);Text(label,Modifier.padding(start=5.dp),color=fg,
            style=MaterialTheme.typography.bodyMedium,fontWeight=if(chosen)FontWeight.SemiBold else FontWeight.Normal)
    }
}
@Composable
private fun MonthNavigation(state:SettingsUiState,accent:Color,actions:DataManagementActions) {
    val colors=MaterialTheme.colorScheme
    val current=YearMonth.now();val historic=state.currentMonth.isBefore(current)
    val available=(1..state.currentMonth.lengthOfMonth()).map(state.currentMonth::atDay).filter{it<=LocalDate.now()}.toSet()
    val all=available.isNotEmpty()&&available.all{it in state.selectedDates}
    BoxWithConstraints {
        val wrap=LocalDensity.current.fontScale>1.3f||(historic&&maxWidth<300.dp)
        val month:@Composable (Modifier)->Unit={m->
            Row(m,verticalAlignment=Alignment.CenterVertically) {
                IconButton(onClick={actions.month(-1)},modifier=Modifier.size(48.dp).semantics{contentDescription="上个月"}.testTag("data-month-prev")) {
                    ManagementIcon("previous",colors.onSurface,18)
                }
                Text("${state.currentMonth.year}年${state.currentMonth.monthValue}月",modifier=if(LocalDensity.current.fontScale>1.3f)Modifier.weight(1f)else Modifier,style=MaterialTheme.typography.titleSmall,
                    fontWeight=FontWeight.SemiBold,color=colors.onSurface)
                IconButton(onClick={actions.month(1)},enabled=historic,modifier=Modifier.size(48.dp).semantics{contentDescription="下个月"}.testTag("data-month-next")) {
                    ManagementIcon("next",if(historic)colors.onSurface else colors.onSurfaceVariant.copy(alpha=.4f),18)
                }
            }
        }
        val controls:@Composable ()->Unit={
            if(historic)TextButton(onClick=actions.currentMonth,modifier=Modifier.testTag("data-month-today"),
                contentPadding=androidx.compose.foundation.layout.PaddingValues(horizontal=5.dp)){Text("今天",color=accent)}
            TextButton(onClick=actions.toggleAll,enabled=available.isNotEmpty(),modifier=Modifier.testTag("data-all"),
                contentPadding=androidx.compose.foundation.layout.PaddingValues(horizontal=5.dp)){
                Text(if(all)"取消全选" else "全选",color=accent)
            }
        }
        if(wrap)Column{month(Modifier.fillMaxWidth());Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.End){controls()}}
        else Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){month(Modifier.weight(1f));controls()}
    }
}
@Composable
private fun StatusLegend(label:String,color:Color,outlined:Boolean) {
    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp)) {
        Box(Modifier.size(7.dp).clip(CircleShape).then(if(outlined)Modifier.border(1.dp,color,CircleShape)else Modifier.background(color)))
        Text(label,style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
