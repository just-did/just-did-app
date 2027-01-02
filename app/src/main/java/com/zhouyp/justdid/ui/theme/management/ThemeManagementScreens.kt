package com.zhouyp.justdid.ui.theme.management

import android.net.Uri
import android.app.Activity
import android.content.Intent
import android.provider.DocumentsContract
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import com.zhouyp.justdid.ui.settings.ManagementFrame
import com.zhouyp.justdid.ui.settings.ManagementCard
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.zhouyp.justdid.data.theme.PreparedThemeBatch
import com.zhouyp.justdid.data.theme.BatchThemeItem
import com.zhouyp.justdid.data.theme.BatchThemeStatus
import com.zhouyp.justdid.data.theme.validThemeUri
import com.zhouyp.justdid.data.theme.ThemeManager
import com.zhouyp.justdid.domain.theme.AppearanceMode
import com.zhouyp.justdid.domain.theme.ThemeKey
import com.zhouyp.justdid.domain.theme.ThemeRuntimeState
import com.zhouyp.justdid.domain.theme.ThemeCatalogStatus
import com.zhouyp.justdid.domain.theme.ThemeVerification
import com.zhouyp.justdid.ui.theme.justDidTokens
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

@HiltViewModel
class ThemeManagementViewModel @Inject constructor(private val manager:ThemeManager):ViewModel(){
    val state=manager.state
    var busy by mutableStateOf(false)
        private set
    var prepared by mutableStateOf<PreparedThemeBatch?>(null)
        private set
    var notice by mutableStateOf<String?>(null)
        private set
    init{loadInstalledCatalog()}
    fun loadInstalledCatalog(){
        viewModelScope.launch{manager.ensureInstalledCatalog()}
    }
    private fun runAction(block:suspend ()->Unit){
        if(busy)return
        busy=true;notice=null
        viewModelScope.launch{
            try{block()}catch(e:CancellationException){throw e}catch(e:Exception){
                notice=when(e){is IllegalArgumentException,is IllegalStateException->e.message?.take(140);else->null} ?: "操作失败，请检查主题文件"
            }finally{busy=false}
        }
    }
    private var ownedToken:String?=null
    private var preparationJob:Job?=null
    var reading by mutableStateOf(false)
        private set
    var results by mutableStateOf<List<BatchThemeItem>>(emptyList())
        private set
    fun pickerIntent():Intent=Intent(Intent.ACTION_OPEN_DOCUMENT).apply{
        addCategory(Intent.CATEGORY_OPENABLE);type="*/*";putExtra(Intent.EXTRA_ALLOW_MULTIPLE,true)
        manager.lastThemeDocument()?.let{putExtra(DocumentsContract.EXTRA_INITIAL_URI,it)}
    }
    fun prepare(uris:List<Uri>){
        if(busy||!state.value.installedCatalogReady||prepared!=null||uris.isEmpty())return
        val token=java.util.UUID.randomUUID().toString()
        ownedToken=token;busy=true;reading=true;notice=null;results=emptyList()
        // Preparation is the only cancellable operation. Its job owns its token and
        // must not publish results or change the busy state of a later operation.
        preparationJob=viewModelScope.launch(start=CoroutineStart.LAZY){
            try{
                uris.lastOrNull{validThemeUri(it)}?.let(manager::rememberThemeDocument)
                val batch=manager.prepareBatch(token,uris)
                if(ownedToken==token&&isActive)prepared=batch
                else withContext(NonCancellable){manager.cancelBatch(token)}
            }catch(e:CancellationException){
                withContext(NonCancellable){manager.cancelBatch(token)}
                throw e
            }catch(e:Exception){
                withContext(NonCancellable){manager.cancelBatch(token)}
                if(ownedToken==token){
                    notice=when(e){is IllegalArgumentException,is IllegalStateException->e.message?.take(140);else->null} ?: "操作失败，请重新检查文件"
                }
            }finally{
                if(ownedToken==token){
                    reading=false;busy=false;preparationJob=null
                    if(prepared==null)ownedToken=null
                }
            }
        }
        preparationJob?.start()
    }
    fun cancelPreparation(){
        if(!reading)return
        val token=ownedToken?:return
        val job=preparationJob
        // Detach immediately; cancellation must not block the native screen on a
        // nonresponsive document provider. Manager keeps the old worker guarded.
        ownedToken=null;preparationJob=null;prepared=null;reading=false;busy=false
        notice="已取消读取主题文件"
        job?.cancel()
        viewModelScope.launch{manager.cancelBatch(token)}
    }
    fun confirm(permittedIndices:Set<Int>)=runAction{prepared?.let{pending->
        val eligible=pending.items.filter{it.status==BatchThemeStatus.READY&&it.verification==ThemeVerification.UNVERIFIED}.map{it.index}.toSet()
        try{results=manager.commitBatch(pending.token,permittedIndices.intersect(eligible));notice="安装处理完成，主题尚未应用"}
        finally{prepared=null;ownedToken=null}
    }}
    fun cancel(after:()->Unit={})=runAction{ownedToken?.let{manager.cancelBatch(it)};ownedToken=null;prepared=null;after()}
    override fun onCleared(){
        val token=ownedToken
        if(token!=null)CoroutineScope(Dispatchers.IO).launch{manager.cancelBatch(token)}
        super.onCleared()
    }
    fun switch(key:ThemeKey)=runAction{manager.select(key)}
    fun remove(key:ThemeKey)=runAction{manager.remove(key)}
    fun mode(mode:AppearanceMode)=runAction{manager.setAppearanceMode(mode)}
}

@Composable
private fun ThemePage(title:String,onBack:()->Unit,content:@Composable ColumnScope.()->Unit){
    ManagementFrame(title,onBack,content)
}

@Composable
fun ThemeManagementScreen(onBack:()->Unit,viewModel:ThemeManagementViewModel=hiltViewModel()){
    val state by viewModel.state.collectAsState()
    val launcher=rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()){result->if(result.resultCode==Activity.RESULT_OK)viewModel.prepare(selectedThemeUris(result.data))}
    val leave={if(!viewModel.busy) viewModel.cancel(onBack)}
    ThemeManagementContent(state,viewModel.busy,viewModel.prepared,viewModel.notice,leave,
        {launcher.launch(viewModel.pickerIntent())},viewModel::confirm,{viewModel.cancel()},
        viewModel::switch,viewModel::remove,viewModel::mode,viewModel.results,
        reading=viewModel.reading,onCancelPreparation=viewModel::cancelPreparation,onRetryCatalog=viewModel::loadInstalledCatalog)
}

@Composable
internal fun ThemeManagementContent(
    state:ThemeRuntimeState,busy:Boolean,prepared:PreparedThemeBatch?,notice:String?,
    onBack:()->Unit,onChooseFile:()->Unit,onConfirm:(Set<Int>)->Unit,onCancel:()->Unit,
    onSwitch:(ThemeKey)->Unit,onRemove:(ThemeKey)->Unit,onMode:(AppearanceMode)->Unit,results:List<BatchThemeItem> = emptyList(),
    reading:Boolean=false,onCancelPreparation:()->Unit={},onRetryCatalog:()->Unit={}
){
    var removal by remember{mutableStateOf<ThemeKey?>(null)}
    val allow=!busy&&state.initialized&&state.installedCatalogReady&&prepared==null&&removal==null
    BackHandler(enabled=true){if(!busy){
        if(removal!=null)removal=null else if(prepared!=null)onCancel() else onBack()
    }}
    ThemePage("主题管理",{if(!busy&&prepared==null&&removal==null)onBack()}){
        ManagementCard {
            Text("导入安装",style=MaterialTheme.typography.titleMedium)
            Text("选择一个或多个本地 .jdtheme 文件（最多16个），逐个校验。安装不会自动应用。")
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.End){
                ThemeCompactAction("选择主题文件",onChooseFile,Modifier.testTag("theme-import-action"),
                    enabled=allow,kind=ThemeActionKind.PRIMARY,visualTag="theme-import-visual")
            }
            if(busy||!state.initialized||state.installedCatalogStatus==ThemeCatalogStatus.LOADING)LinearProgressIndicator(Modifier.fillMaxWidth())
            if(reading){
                Text("正在读取并校验主题文件…",style=MaterialTheme.typography.bodySmall)
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.End){
                    ThemeCompactAction("取消读取",onCancelPreparation,Modifier.testTag("theme-cancel-prepare"),
                        enabled=true,kind=ThemeActionKind.OUTLINED,visualTag="theme-cancel-prepare-visual")
                }
            }
            notice?.let{Text(it,color=MaterialTheme.colorScheme.primary)}
            state.message?.takeIf{it!=notice}?.let{Text(it,color=MaterialTheme.colorScheme.primary)}
            if(results.isNotEmpty()){
                Text(batchResultSummary(results),style=MaterialTheme.typography.bodySmall,
                    modifier=Modifier.testTag("theme-batch-result-summary"))
                results.forEach{item->
                    Text(batchItemText(item),style=MaterialTheme.typography.bodySmall,
                        color=if(item.status==BatchThemeStatus.ERROR)MaterialTheme.colorScheme.error
                        else verificationColor(item.verification),modifier=Modifier.testTag("theme-batch-result-${item.index}"))
                }
            }
        }
        ManagementCard {
            Text("已安装主题",style=MaterialTheme.typography.titleMedium)
            Text("外观模式",style=MaterialTheme.typography.titleSmall)
            val chips:@Composable ()->Unit={
                listOf(AppearanceMode.SYSTEM to "跟随系统",AppearanceMode.LIGHT to "浅色",AppearanceMode.DARK to "深色").forEach{(mode,label)->
                    ThemeCompactAction(label,{onMode(mode)},Modifier.testTag("theme-mode-${mode.name}"),enabled=allow,kind=ThemeActionKind.CHOICE,isSelected=state.appearanceMode==mode,visualTag="theme-mode-${mode.name}-visual")
                }
            }
            if(LocalDensity.current.fontScale>1.3f)Column{chips()}
            else Row(horizontalArrangement=Arrangement.spacedBy(4.dp)){chips()}
        }
        if(state.pendingKey!=null)Text("已选中的主题会在手动返回首页后完成确认。",
            style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant,
            modifier=Modifier.testTag("theme-pending-hint"))
        if(!state.installedCatalogReady){
            ManagementCard{
                if(state.installedCatalogStatus==ThemeCatalogStatus.FAILED){
                    Text("主题列表加载失败，请重试。",modifier=Modifier.testTag("theme-catalog-failed"))
                    ThemeCompactAction("重新加载",onRetryCatalog,Modifier.testTag("theme-catalog-retry"),
                        enabled=!busy,kind=ThemeActionKind.OUTLINED,visualTag="theme-catalog-retry-visual")
                }else{
                    Text("正在加载已安装主题…",modifier=Modifier.testTag("theme-catalog-loading"))
                }
            }
        }else{
        ThemeVersionCompactRow("内置默认主题","V1 · 不可卸载",state.selectedKey==ThemeKey.Builtin,
            allow,{onSwitch(ThemeKey.Builtin)},null,pending=state.pendingKey==ThemeKey.Builtin)
        state.installed.forEach{item->
            ThemeVersionCompactRow(item.name,item.displayVersion+(item.reason?.let{" · $it"}?:"")+(if(!item.compatible&&item.verification==null)" · 签名状态不可用" else ""),state.selectedKey==item.key,
                allow&&item.compatible,{onSwitch(item.key)},
                if(allow&&state.activeKey!=item.key&&state.pendingKey!=item.key)({removal=item.key})else null,pending=state.pendingKey==item.key,verification=item.verification)
        }
        if(state.installed.isEmpty())Text("还没有安装的独立主题。")
        }
    }
    prepared?.let{batch->
        // Recreating the dialog must not silently restore any prior risk permission.
        var permitted by remember(batch.token){mutableStateOf(emptySet<Int>())}
        val ready=batch.items.filter{it.status==BatchThemeStatus.READY}
        val unverified=ready.filter{it.verification==ThemeVerification.UNVERIFIED}
        val eligibleIndices=unverified.map{it.index}.toSet()
        val normal=ready.count{it.verification==ThemeVerification.VERIFIED_OFFICIAL||it.verification==ThemeVerification.VERIFIED_TEST}
        val selected=permitted.intersect(eligibleIndices)
        AlertDialog(onDismissRequest={if(!busy)onCancel()},
            title={Text("确认安装主题")},
            text={
                Column(Modifier.heightIn(max=360.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
                    Text("已验证可安装 $normal 项，已许可未验证安装 ${selected.size} 项。安装后需手动应用。",
                        modifier=Modifier.testTag("theme-batch-confirm-summary"))
                    if(unverified.isNotEmpty()){
                        Text("来源未经官方验证，不代表已通过官方审核；应用仍执行安全/完整性验证。",
                            color=justDidTokens().warningForeground,style=MaterialTheme.typography.bodySmall,
                            modifier=Modifier.testTag("theme-unverified-risk"))
                        Text("只有逐项主动确认的未验证主题才会安装；未确认项目不会安装，其他有效主题不受影响。",
                            style=MaterialTheme.typography.bodySmall)
                    }
                    batch.items.forEach{item->
                        Column(verticalArrangement=Arrangement.spacedBy(2.dp)){
                            Text(batchItemText(item),color=if(item.status==BatchThemeStatus.ERROR)MaterialTheme.colorScheme.error
                                else verificationColor(item.verification),modifier=Modifier.testTag("theme-batch-item-${item.index}"))
                            if(item.index in eligibleIndices){
                                val description=item.manifest?.let{"${it.name} ${it.displayVersion}"}?:item.displayName?:("文件 "+(item.index+1))
                                Row(Modifier.fillMaxWidth().heightIn(min=48.dp).testTag("theme-batch-permit-${item.index}")
                                    .toggleable(value=item.index in selected,enabled=!busy,role=Role.Checkbox,
                                        onValueChange={checked->permitted=if(checked)permitted+item.index else permitted-item.index})
                                    .semantics{contentDescription="允许安装未验证主题：$description"},
                                    verticalAlignment=Alignment.CenterVertically){
                                    Checkbox(checked=item.index in selected,onCheckedChange=null,enabled=!busy)
                                    Text("我了解风险，允许安装此未验证主题",style=MaterialTheme.typography.bodySmall,
                                        color=justDidTokens().warningForeground,modifier=Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }
            },
            confirmButton={TextButton(onClick={onConfirm(selected)},enabled=!busy&&(normal>0||selected.isNotEmpty()||batch.items.any{it.status==BatchThemeStatus.ALREADY_INSTALLED||it.status==BatchThemeStatus.DUPLICATE})){
                Text("安装")
            }},
            dismissButton={TextButton(onClick=onCancel,enabled=!busy){Text("取消")}})
    }
    removal?.let{key->
        val removable=!busy&&state.activeKey!=key&&state.pendingKey!=key&&key!=ThemeKey.Builtin&&state.installed.any{it.key==key}
        AlertDialog(onDismissRequest={if(!busy)removal=null},title={Text("卸载这个主题版本？")},text={Text("只删除本机安装的主题，不删除原主题包及任何日报。")},
            confirmButton={TextButton(onClick={removal=null;onRemove(key)},enabled=removable){Text("卸载",color=MaterialTheme.colorScheme.error)}},
            dismissButton={TextButton(onClick={removal=null},enabled=!busy){Text("取消")}})
    }
}

internal fun selectedThemeUris(data:Intent?):List<Uri>{
    if(data==null)return emptyList()
    val selected=linkedSetOf<Uri>()
    data.data?.let{selected+=it}
    data.clipData?.let{clip->for(i in 0 until clip.itemCount)clip.getItemAt(i).uri?.let{selected+=it}}
    return selected.toList()
}
internal fun verificationLabel(verification:ThemeVerification?):String?=when(verification){
    ThemeVerification.VERIFIED_OFFICIAL->"已验证官方"
    ThemeVerification.VERIFIED_TEST->"测试签名"
    ThemeVerification.UNVERIFIED->"未验证来源"
    null->null
}

@Composable
internal fun verificationColor(verification:ThemeVerification?)=when(verification){
    ThemeVerification.VERIFIED_OFFICIAL->justDidTokens().successForeground
    ThemeVerification.VERIFIED_TEST,ThemeVerification.UNVERIFIED->justDidTokens().warningForeground
    null->MaterialTheme.colorScheme.onSurfaceVariant
}

private fun batchResultSummary(items:List<BatchThemeItem>):String{
    val installed=items.filter{it.status==BatchThemeStatus.INSTALLED}
    return "已安装 ${installed.size} 项（官方 ${installed.count{it.verification==ThemeVerification.VERIFIED_OFFICIAL}}、测试 ${installed.count{it.verification==ThemeVerification.VERIFIED_TEST}}、未验证 ${installed.count{it.verification==ThemeVerification.UNVERIFIED}}），已存在 ${items.count{it.status==BatchThemeStatus.ALREADY_INSTALLED}} 项，重复 ${items.count{it.status==BatchThemeStatus.DUPLICATE}} 项，失败 ${items.count{it.status==BatchThemeStatus.ERROR}} 项。"
}
private fun batchItemText(item:BatchThemeItem):String{
    val title=item.manifest?.let{"${it.name} · ${it.displayVersion}"}?:item.displayName?:"文件 ${item.index+1}"
    val status=when(item.status){
        BatchThemeStatus.READY->when(item.verification){
            ThemeVerification.UNVERIFIED->"可安装（需逐项许可）"
            null->"签名状态不可用"
            else->"可安装"
        }
        BatchThemeStatus.ALREADY_INSTALLED->"相同版本已安装"
        BatchThemeStatus.DUPLICATE->"重复选择"
        BatchThemeStatus.ERROR->"失败"
        BatchThemeStatus.INSTALLED->"已安装"
    }
    return "$title：$status"+(verificationLabel(item.verification)?.let{" · $it"}?:"")+(item.message?.let{" · $it"}?:"")
}
