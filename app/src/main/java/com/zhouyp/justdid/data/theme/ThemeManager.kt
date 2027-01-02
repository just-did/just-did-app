package com.zhouyp.justdid.data.theme

import android.content.Context
import android.content.pm.ApplicationInfo
import android.net.Uri
import com.zhouyp.justdid.domain.theme.*
import com.zhouyp.justdid.ui.theme.ThemeRuntimeValidator
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.*
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.security.KeyFactory
import java.security.PublicKey
import java.security.spec.X509EncodedKeySpec
import java.util.UUID

enum class BatchThemeStatus { READY, ALREADY_INSTALLED, DUPLICATE, ERROR, INSTALLED }
data class BatchThemeItem(val index:Int,val manifest:ThemeManifest?,val status:BatchThemeStatus,val message:String?=null,val displayName:String?=null,val verification:ThemeVerification?=null)
data class PreparedThemeBatch(val token:String,val items:List<BatchThemeItem>)
internal fun validThemeUri(uri:Uri):Boolean=uri.scheme=="content"&&!uri.authority.isNullOrBlank()&&uri.toString().length<=4096
@Singleton
class ThemeManager @Inject constructor(@ApplicationContext private val context:Context, private val runtimeValidator:ThemeRuntimeValidator) {
    private val store=ThemeLocalStore(context.noBackupFilesDir)
    private val prefs=ThemePreferencesStore(context)
    private val mutex=Mutex()
    private val _state=MutableStateFlow(ThemeRuntimeState())
    val state=_state.asStateFlow()
    private data class Stage(val token:String,val dir:File,val snapshot:ThemeSnapshot,val alreadyInstalled:Boolean)
    private val debugPerf get()=(context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE)!=0
    private val packageInfo by lazy {
        @Suppress("DEPRECATION")
        context.packageManager.getPackageInfo(context.packageName,0)
    }
    private val verifier by lazy {
        @Suppress("DEPRECATION")
        val version=packageInfo.versionCode
        ThemePackageVerifier(ThemeTrust(::trustedKey),version,runtimeValidator::validate)
    }
    private val validationContext by lazy {
        fun fingerprint(id:String)=trustedKey(id)?.encoded?.let{bytes->
            java.security.MessageDigest.getInstance("SHA-256").digest(bytes).joinToString(""){"%02x".format(it.toInt() and 255)}
        }
        @Suppress("DEPRECATION")
        ThemeValidationContext(packageInfo.versionCode,packageInfo.lastUpdateTime,
            validatorRevision=2, // Strict document and explicit two-mode audit semantics.
            trustProfile=if(debugPerf)"debug" else "release",
            officialKeySha256=fingerprint("official-1"),testKeySha256=fingerprint("test-1"))
    }
    private fun perf(message:String){if(debugPerf)android.util.Log.d("ThemeStartupPerf",message)}
    private fun trustedKey(id:String):PublicKey? {
        val name=when(id){"official-1"->"official-1.der";"test-1"->if(ThemeTestTrust.permits(context))"test-1.der"else return null;else->return null}
        return runCatching{context.assets.open("theme-trust/$name").use { KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(it.readBytes())) }}.getOrNull()
    }
    private fun safeMessage(t:Throwable)=when(t){is IllegalArgumentException,is IllegalStateException->t.message?.take(160)?:"主题操作失败";else->"主题操作失败，请检查文件或存储空间"}
    private fun verify(key:ThemeKey,allowFast:Boolean=false,recordFull:Boolean=false,startupPhase:String?=null):ThemeSnapshot? {
        if(key==ThemeKey.Builtin){startupPhase?.let{perf("$it path=builtin")};return null}
        var measured:ThemeVerificationMetrics?=null
        var succeeded=false
        try{
            return store.verifyInstalled(key,verifier,validationContext,allowFast,recordFull){measured=it}
                .also { require(it.key==key){"主题身份不一致"};succeeded=true }
        }finally{
            measured?.let{m->
                if(startupPhase!=null)perf("$startupPhase path=${m.path} elapsedMs=${m.elapsedMs} manifestMs=${m.manifestMs} signatureMs=${m.signatureMs} payloadMs=${m.payloadMs} runtimeMs=${m.runtimeMs} payloadJsonParses=${m.payloadJsonParses} manifestJsonParses=${m.manifestJsonParses} ecdsaCalls=${m.ecdsaCalls} runtimeCalls=${m.runtimeCalls} result=${if(succeeded)"ok" else "rejected"}")
            }
        }
    }
    private fun listInstalled(checkCancelled:()->Unit = {})=store.allKeys().map { key->
        checkCancelled()
        try{val snapshot=verify(key)!!;InstalledTheme(key,snapshot.manifest.name,snapshot.manifest.displayVersion,true,verification=snapshot.verification)}
        catch(t:CancellationException){throw t}
        catch(t:Exception){InstalledTheme(key,key.id,key.version.toString(),false,safeMessage(t))}
    }.also{checkCancelled()}
    private suspend fun doInitialize(){
        if(_state.value.initialized)return
        val started=android.os.SystemClock.elapsedRealtime()
        var message:String?=null
        var mode=AppearanceMode.SYSTEM
        var active:ThemeSnapshot?=null
        var pendingKey:ThemeKey?=null
        var pendingSnapshot:ThemeSnapshot?=null
        try{
            val cleanupStarted=android.os.SystemClock.elapsedRealtime()
            store.cleanupStaging()
            val prefsStarted=android.os.SystemClock.elapsedRealtime()
            val saved=prefs.read();mode=saved.mode
            perf("phase=prefs cleanupMs=${prefsStarted-cleanupStarted} prefsMs=${android.os.SystemClock.elapsedRealtime()-prefsStarted}")
            try{val eligible=saved.active==saved.lastKnownGood
                active=verify(saved.active,allowFast=eligible,recordFull=eligible,startupPhase="active")}catch(t:CancellationException){throw t}catch(t:Exception){
                prefs.fallback();message="已恢复默认主题：${safeMessage(t)}"
            }
            if(message==null&&saved.pending!=null){
                if(saved.pendingRenderStarted){
                    if(saved.pending!=ThemeKey.Builtin)runCatching{store.invalidateValidation(saved.pending)}
                    prefs.fallback();active=null;message="上次首页主题渲染未完成，已恢复默认主题"
                }else if(saved.pending==saved.active){
                    prefs.cancelPending()
                }else try{
                    pendingSnapshot=verify(saved.pending,startupPhase="pending");pendingKey=saved.pending
                }catch(t:CancellationException){throw t}catch(t:Exception){
                    prefs.cancelPending()
                    message="待确认主题无法恢复，已保留原主题：${safeMessage(t)}"
                }
            }
        }catch(t:CancellationException){throw t}catch(t:Exception){
            message="主题设置无法恢复，使用默认主题";active=null;pendingKey=null;pendingSnapshot=null
            runCatching{prefs.fallback()}
        }
        // Startup authenticates only the persisted active/pending targets. The
        // full inventory is deliberately deferred until the management screen opens.
        _state.value=ThemeRuntimeState(activeSnapshot=active,pendingSnapshot=pendingSnapshot,pendingKey=pendingKey,
            appearanceMode=mode,message=message,initialized=true,
            activationRevision=1,pendingRenderStarted=false,installedCatalogStatus=ThemeCatalogStatus.NOT_LOADED)
        perf("initialize elapsedMs=${android.os.SystemClock.elapsedRealtime()-started} result=${if(message==null)"restored" else "fallback-or-recovery"} inventory=deferred")
    }
    suspend fun initialize()=withContext(Dispatchers.IO){mutex.withLock{doInitialize()}}
    /** The management page owns this scan. Never run it in startup or admit a
     * cached inventory as package authorization. All writes remain serialized
     * by the manager mutex; cancellation cannot publish a partial inventory. */
    suspend fun ensureInstalledCatalog()=withContext(Dispatchers.IO){mutex.withLock{
        doInitialize()
        if(_state.value.installedCatalogReady)return@withLock
        val caller=currentCoroutineContext()
        _state.update{it.copy(installedCatalogStatus=ThemeCatalogStatus.LOADING)}
        try{
            val all=listInstalled{caller.ensureActive()}
            _state.update{it.copy(installed=all,installedCatalogStatus=ThemeCatalogStatus.READY)}
        }catch(t:CancellationException){
            _state.update{it.copy(installedCatalogStatus=ThemeCatalogStatus.NOT_LOADED)}
            throw t
        }catch(t:Exception){
            _state.update{it.copy(installedCatalogStatus=ThemeCatalogStatus.FAILED)}
        }
    }}
    private data class BatchStage(val token:String,val items:List<BatchThemeItem>,val stages:Map<Int,Stage>)
    private var batch:BatchStage?=null
    private class Preparation(val token:String,val job:Job) {
        val signal=android.os.CancellationSignal()
        val input=java.util.concurrent.atomic.AtomicReference<java.io.Closeable?>()
    }
    private var preparing:Preparation?=null
    private val cancellationScope=CoroutineScope(SupervisorJob()+Dispatchers.IO)
    private fun stopPreparation(p:Preparation) {
        p.job.cancel(CancellationException("Theme import cancelled"))
        // Provider cancellation/close may itself block; never do either under manager mutex.
        cancellationScope.launch{runCatching{p.signal.cancel()}}
        cancellationScope.launch{runCatching{p.input.getAndSet(null)?.close()}}
    }
    private fun cleanBatch(value:BatchStage){value.stages.values.forEach{runCatching{store.clean(it.dir)}}}
    /** Picker hint only, not a retained permission or a directory scan. */
    fun lastThemeDocument():Uri?=context.getSharedPreferences("theme_picker",Context.MODE_PRIVATE)
        .getString("last_document",null)?.let(Uri::parse)?.takeIf{validThemeUri(it)&&runCatching{android.provider.DocumentsContract.isDocumentUri(context,it)}.getOrDefault(false)}
    fun rememberThemeDocument(uri:Uri){if(validThemeUri(uri)&&runCatching{android.provider.DocumentsContract.isDocumentUri(context,uri)}.getOrDefault(false))context.getSharedPreferences("theme_picker",Context.MODE_PRIVATE)
        .edit().putString("last_document",uri.toString()).apply()}
    private fun selectedDisplayName(uri:Uri,signal:android.os.CancellationSignal):String? {
        if(!validThemeUri(uri))return null
        return runCatching{
            context.contentResolver.query(uri,arrayOf(android.provider.OpenableColumns.DISPLAY_NAME),null,null,null,signal)?.use{cursor->
                if(cursor.moveToFirst())cursor.getString(0)?.filterNot{it.isISOControl()||Character.getType(it)==Character.FORMAT.toInt()||it=='\u2028'||it=='\u2029'}?.trim()?.take(100)?.takeIf{it.isNotBlank()} else null
            }
        }.getOrNull()
    }
    suspend fun prepareBatch(token:String,uris:List<Uri>):PreparedThemeBatch=withContext(Dispatchers.IO){
        val owner=Preparation(token,requireNotNull(currentCoroutineContext()[Job]))
        mutex.withLock{
        doInitialize()
        require(uris.size in 1..16){"每批最多选择16个主题文件"}
        require(uris.distinct().size==uris.size){"重复文件选择"}
        require(batch==null&&preparing==null){"另一批正在处理"}
        preparing=owner
        }
        val timer=cancellationScope.launch{delay(60_000);stopPreparation(owner)}
        val items=mutableListOf<BatchThemeItem>()
        val stages=linkedMapOf<Int,Stage>()
        var compressed=0L;var expanded=0L
        try{
            uris.forEachIndexed{index,uri->
                var dir:File?=null
                val displayName=selectedDisplayName(uri,owner.signal)
                currentCoroutineContext().ensureActive()
                try{
                    require(validThemeUri(uri)){"无效的主题文件来源"}
                    require(expanded+ThemePackageVerifier.MAX_EXPANDED<=128L*1024*1024){"批量解压容量已达上限"}
                    require(compressed<64L*1024*1024){"批量读取容量已达上限"}
                    val id=UUID.randomUUID().toString();val d=store.createStaging(id);dir=d
                    val zip=File(d,"source.jdtheme")
                    context.contentResolver.openAssetFileDescriptor(uri,"r",owner.signal)?.use{descriptor->
                      descriptor.createInputStream().use{input->
                        owner.input.set(input)
                        try{
                        currentCoroutineContext().ensureActive()
                        zip.outputStream().use{out->
                            val buf=ByteArray(8192);var count=0L
                            while(true){
                                kotlinx.coroutines.currentCoroutineContext().ensureActive()
                                val n=input.read(buf);if(n<0)break
                                count+=n;compressed+=n
                                require(count<=ThemePackageVerifier.MAX_ARCHIVE&&compressed<=64L*1024*1024){"主题包或批量读取容量超限"}
                                out.write(buf,0,n)
                            }
                        }
                        }finally{owner.input.compareAndSet(input,null)}
                      }
                    }?:error("无法读取所选文件")
                    val payload=File(d,"payload");require(payload.mkdir())
                    val snap=verifier.verifyAndExtract(zip,payload,allowUnverified=true)
                    val size=payload.walkTopDown().filter{it.isFile}.sumOf{it.length()}
                    require(expanded+size<=128L*1024*1024){"批量解压容量超限"}
                    val existing=mutex.withLock{store.version(snap.key).exists().also{if(it)require(verify(snap.key)?.fingerprint==snap.fingerprint)}}
                    expanded+=size
                    stages[index]=Stage(id,d,snap,existing)
                    items+=BatchThemeItem(index,snap.manifest,if(existing)BatchThemeStatus.ALREADY_INSTALLED else BatchThemeStatus.READY,displayName=displayName,verification=snap.verification)
                    dir=null
                }catch(t:kotlinx.coroutines.CancellationException){throw t}
                catch(t:Exception){items+=BatchThemeItem(index,null,BatchThemeStatus.ERROR,safeMessage(t),displayName)}
                finally{dir?.let{runCatching{store.clean(it)}}}
            }
            // Conflict is symmetric: never pick a winner from differently signed payloads.
            stages.entries.groupBy{it.value.snapshot.key}.values.forEach{group->
                if(group.map{it.value.snapshot.fingerprint}.distinct().size>1){
                    group.forEach{(i,s)->items[i]=items[i].copy(status=BatchThemeStatus.ERROR,message="批内相同主题版本内容冲突");runCatching{store.clean(s.dir)};stages.remove(i)}
                }else group.drop(1).forEach{(i,s)->items[i]=items[i].copy(status=BatchThemeStatus.DUPLICATE,message="重复主题");runCatching{store.clean(s.dir)};stages.remove(i)}
            }
            timer.cancel()
            currentCoroutineContext().ensureActive()
            mutex.withLock {
                currentCoroutineContext().ensureActive()
                require(preparing===owner)
                batch=BatchStage(token,items.toList(),stages.toMap())
            }
            PreparedThemeBatch(token,items.toList())
        }catch(t:Throwable){stages.values.forEach{runCatching{store.clean(it.dir)}};throw t}
        finally {
            timer.cancel()
            withContext(NonCancellable){mutex.withLock{if(preparing===owner)preparing=null}}
        }
    }
    suspend fun commitBatch(token:String,permittedIndices:Set<Int> = emptySet()):List<BatchThemeItem> =withContext(Dispatchers.IO){mutex.withLock{
        val b=batch?.takeIf{it.token==token}?:error("没有待安装批次")
        val results=b.items.toMutableList()
        try{
            b.stages.forEach{(i,s)->
                kotlinx.coroutines.currentCoroutineContext().ensureActive()
                try{
                    val snap=verifier.verifyInstalled(File(s.dir,"payload"),allowUnverified=true)
                    require(snap.fingerprint==s.snapshot.fingerprint&&snap.verification==s.snapshot.verification){"主题内容已变化"}
                    val existing=store.version(snap.key).exists()
                    if(existing)require(verify(snap.key)?.fingerprint==snap.fingerprint){"同一主题版本内容不同"}
                    else {
                        store.commitVerified(File(s.dir,"payload"),snap,i in permittedIndices)
                        // Receipt is optional optimization only; failed write cannot
                        // grant authorization or undo a successful installed payload.
                        runCatching{store.recordValidation(snap,validationContext)}
                    }
                    results[i]=results[i].copy(status=if(existing)BatchThemeStatus.ALREADY_INSTALLED else BatchThemeStatus.INSTALLED)
                }catch(t:kotlinx.coroutines.CancellationException){throw t}
                catch(t:Exception){results[i]=results[i].copy(status=BatchThemeStatus.ERROR,message=safeMessage(t))}
            }
            results.toList()
        }finally{
            batch=null;cleanBatch(b)
            val listed=runCatching{listInstalled()}
            val known=_state.value.installed.toMutableList()
            results.filter{it.status==BatchThemeStatus.INSTALLED}.mapNotNull{it.manifest}.forEach{m->
                if(known.none{it.key==m.key})known+=InstalledTheme(m.key,m.name,m.displayVersion,true,verification=results.firstOrNull{it.manifest?.key==m.key&&it.status==BatchThemeStatus.INSTALLED}?.verification)
            }
            _state.value=_state.value.copy(installed=listed.getOrElse{known},installedCatalogStatus=if(listed.isSuccess)ThemeCatalogStatus.READY else ThemeCatalogStatus.FAILED,message=if(listed.isFailure)"部分列表刷新失败，已保留安装结果，重启应用后可重新检查列表" else _state.value.message)
        }
    }}
    suspend fun cancelBatch(token:String)=withContext(Dispatchers.IO){
        val owner=mutex.withLock{
            batch?.takeIf{it.token==token}?.let{batch=null;cleanBatch(it)}
            preparing?.takeIf{it.token==token}
        }
        owner?.let(::stopPreparation)
    }
    suspend fun select(key:ThemeKey)=withContext(Dispatchers.IO){mutex.withLock{
        doInitialize()
        val old=_state.value
        if(old.selectionDecision(key)==ThemeSelectionDecision.NO_CHANGE)return@withLock
        if(old.selectionDecision(key)==ThemeSelectionDecision.CANCEL_PENDING){
            withContext(NonCancellable){prefs.cancelPending()
            _state.value=old.copy(pendingKey=null,pendingSnapshot=null,pendingRenderStarted=false,activationRevision=old.activationRevision+1,message=null)}
            return@withLock
        }
        val snapshot=try{verify(key)}catch(t:Exception){
            val listed=if(old.installedCatalogReady)runCatching{listInstalled()} else null
            _state.value=old.copy(installed=listed?.getOrElse{old.installed}?:old.installed,
                installedCatalogStatus=if(listed?.isFailure==true)ThemeCatalogStatus.FAILED else old.installedCatalogStatus,
                message="主题预检失败，已保留当前主题")
            throw IllegalStateException("主题预检失败，已保留当前主题：${safeMessage(t)}")
        }
        withContext(NonCancellable){prefs.pending(key)
        _state.value=old.copy(pendingKey=key,pendingSnapshot=snapshot,pendingRenderStarted=false,
            activationRevision=old.activationRevision+1,message=null)}
    }}
    suspend fun beginRender(key:ThemeKey,revision:Long):Boolean=withContext(Dispatchers.IO){mutex.withLock{
        val s=_state.value
        if(!s.matchesPending(key,revision))return@withLock false
        withContext(NonCancellable){try{
            require(prefs.beginPending(key)){"待确认主题已变化"}
            _state.value=s.copy(pendingRenderStarted=true)
            true
        }catch(t:Exception){
            runCatching{prefs.fallback()}
            _state.value=s.copy(activeSnapshot=null,pendingSnapshot=null,pendingKey=null,pendingRenderStarted=false,
                activationRevision=s.activationRevision+1,message="无法保存首页渲染状态，已恢复默认主题")
            false
        }}
    }}
    suspend fun markHealthy(key:ThemeKey,revision:Long)=withContext(Dispatchers.IO){mutex.withLock{
        val state=_state.value
        if(!state.canCommitPending(key,revision))return@withLock
        withContext(NonCancellable){try{prefs.activate(key);_state.value=state.copy(activeSnapshot=state.pendingSnapshot,pendingSnapshot=null,pendingKey=null,pendingRenderStarted=false,message="已切换主题")
            state.pendingSnapshot?.let{runCatching{store.recordValidation(it,validationContext)}}}
        catch(t:Exception){runCatching{prefs.fallback()};_state.value=state.copy(activeSnapshot=null,pendingSnapshot=null,pendingKey=null,pendingRenderStarted=false,
            activationRevision=state.activationRevision+1,message="无法保存主题设置，已恢复默认")}
    }}}
    private var builtinFailureRevision:Long?=null
    suspend fun markRenderFailed(key:ThemeKey,revision:Long,reason:String)=withContext(Dispatchers.IO){mutex.withLock{
        val state=_state.value
        if(state.selectedKey!=key||state.activationRevision!=revision)return@withLock
        // Host-generated failure categories only: never display an arbitrary
        // renderer exception that might include bound diary data.
        val diagnostic=when{
            reason.contains("日报")->"动态日报布局渲染失败"
            reason.contains("首页")->"动态首页布局渲染失败"
            reason.contains("解析")->"主题布局解析失败"
            reason.contains("组件")->"首页核心组件未完整加载"
            else->"主题动态布局未通过运行检查"
        }
        if(state.pendingKey==null&&state.activeKey==ThemeKey.Builtin){
            if(builtinFailureRevision!=revision){
                builtinFailureRevision=revision
                _state.update{current->if(current.activationRevision==revision)current.copy(message="$diagnostic，已使用安全原生界面") else current}
            }
            return@withLock
        }
        withContext(NonCancellable){
        if(key!=ThemeKey.Builtin)runCatching{store.invalidateValidation(key)}
        runCatching{prefs.fallback()}
        _state.value=state.copy(activeSnapshot=null,pendingSnapshot=null,pendingKey=null,pendingRenderStarted=false,activationRevision=state.activationRevision+1,
            installed=state.installed.map { if(it.key==key)it.copy(reason=diagnostic)else it },
            message="$diagnostic，已恢复默认主题")
    }}}
    suspend fun remove(key:ThemeKey)=withContext(Dispatchers.IO){mutex.withLock{
        doInitialize();val state=_state.value
        require(state.canRemove(key)){"先切换到其他主题"}
        withContext(NonCancellable){store.remove(key);prefs.removed(key)
        val listed=runCatching{listInstalled()}
        _state.value=state.copy(installed=listed.getOrElse{state.installed.filterNot{it.key==key}},
            installedCatalogStatus=if(listed.isSuccess)ThemeCatalogStatus.READY else ThemeCatalogStatus.FAILED,
            message=if(listed.isSuccess)"已卸载" else "已卸载，主题列表刷新失败，请重试加载")}
    }}
    suspend fun setAppearanceMode(mode:AppearanceMode)=withContext(Dispatchers.IO){mutex.withLock{
        doInitialize();val old=_state.value
        if(old.appearanceMode!=mode)withContext(NonCancellable){prefs.mode(mode);_state.value=old.copy(appearanceMode=mode,activationRevision=old.activationRevision+1)}
    }}
    fun dismissMessage(expected:String?=null){_state.update{current->if(expected==null||current.message==expected)current.copy(message=null)else current}}
}
