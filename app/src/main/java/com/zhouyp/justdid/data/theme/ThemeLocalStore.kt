package com.zhouyp.justdid.data.theme

import com.zhouyp.justdid.domain.theme.ThemeKey
import com.zhouyp.justdid.domain.theme.ThemeSnapshot
import com.zhouyp.justdid.domain.theme.ThemeVerification
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID

class ThemeLocalStore(base:File) {
    val root=File(base.canonicalFile,"themes")
    private val validation=ThemeValidationStore(base)
    private val authorizations=File(base.canonicalFile,"theme-authorizations")
    private val versions=File(root,"versions")
    private val staging=File(root,"staging")
    private fun ensure(path:File):File {
        require(path.mkdirs()||path.isDirectory){"无法创建主题目录"}
        require(path.canonicalFile==path.absoluteFile){"主题目录非法"}
        return path
    }
    fun createStaging(token:String=UUID.randomUUID().toString()):File {
        require(token.matches(Regex("[0-9a-f-]{36}")))
        ensure(root);ensure(staging)
        val d=File(staging,token)
        require(d.mkdir()){"创建主题暂存失败"}
        return d
    }
    fun version(key:ThemeKey):File {
        require(ThemePackageVerifier.ID.matches(key.id) && !key.id.startsWith("builtin.") && key.version>0)
        return File(File(versions,key.id),key.version.toString())
    }
    fun allKeys():List<ThemeKey> = (if(versions.isDirectory&&versions.canonicalFile==versions.absoluteFile)versions.listFiles().orEmpty() else emptyArray()).filter {
        it.isDirectory && it.canonicalFile==it.absoluteFile && ThemePackageVerifier.ID.matches(it.name) && !it.name.startsWith("builtin.")
    }.flatMap { dir -> dir.listFiles().orEmpty().mapNotNull {
        val version=it.name.toIntOrNull()
        if(it.isDirectory && version!=null&&version>0&&it.name==version.toString())ThemeKey(dir.name,version) else null
    }}.sortedWith(compareBy<ThemeKey>{it.id}.thenByDescending{it.version})
    fun commit(payload:File,key:ThemeKey):File {
        val dest=version(key);ensure(root);ensure(versions);ensure(dest.parentFile!!)
        require(!dest.exists()){"主题版本已存在"}
        require(payload.canonicalFile==payload.absoluteFile&&payload.path.startsWith(staging.path+File.separator))
        Files.move(payload.toPath(),dest.toPath(),StandardCopyOption.ATOMIC_MOVE)
        return dest
    }
    private fun authorization(key:ThemeKey):File {
        version(key) // same strict key validation
        val parent=File(authorizations,key.id)
        require(authorizations.canonicalFile==authorizations.absoluteFile&&parent.canonicalFile==parent.absoluteFile)
        return File(parent,key.version.toString()).also{require(it.canonicalFile==it.absoluteFile)}
    }
    private fun revoke(key:ThemeKey){
        val f=authorization(key)
        if(f.exists())require(f.delete()){"Cannot revoke theme authorization"}
    }
    private fun requireAuthorization(key:ThemeKey,snap:ThemeSnapshot){
        require(snap.key==key){"Theme identity differs from directory"}
        val f=authorization(key)
        val fingerprint=requireNotNull(snap.fingerprint).encoded
        if(f.exists())require(f.isFile&&f.length()<=256&&f.readText(Charsets.UTF_8)==fingerprint){"Installed theme differs from explicitly authorized content"}
        else require(snap.verification!=ThemeVerification.UNVERIFIED){"Unverified theme has not been authorized"}
    }
    fun verifyInstalled(key:ThemeKey,verifier:ThemePackageVerifier,
                        context:ThemeValidationContext?=null,allowFast:Boolean=false,
                        recordFull:Boolean=false,metrics:(ThemeVerificationMetrics)->Unit = {}):ThemeSnapshot {
        val receipt=validation.read(key)
        var measured:ThemeVerificationMetrics?=null
        val snap=try{
            verifier.verifyInstalled(version(key),allowUnverified=true,receipt=receipt,
                fastContext=context.takeIf{allowFast},metrics={measured=it;metrics(it)}).also{
                requireAuthorization(key,it)
            }
        }catch(t:kotlinx.coroutines.CancellationException){throw t}
        catch(t:Exception){
            // Preserve a recognized fingerprint even after invalidation, so
            // subsequent full verification cannot silently re-trust changed bytes.
            if(receipt!=null)runCatching{validation.invalidate(receipt)}
            throw t
        }
        if(context!=null&&recordFull&&measured?.path=="full")runCatching{recordValidation(snap,context)}
        return snap
    }
    fun recordValidation(snapshot:ThemeSnapshot,context:ThemeValidationContext){
        require(version(snapshot.key).isDirectory)
        requireAuthorization(snapshot.key,snapshot)
        val fingerprint=requireNotNull(snapshot.fingerprint)
        val prior=validation.read(snapshot.key)
        require(prior==null||prior.fingerprint==fingerprint){"Theme identity differs from prior validation"}
        validation.write(ThemeValidationReceipt(snapshot.key,fingerprint,snapshot.verification,context))
    }
    fun invalidateValidation(key:ThemeKey){
        validation.read(key)?.let{validation.invalidate(it)}
    }
    // Install the payload first; until the independent authorization is persisted,
    // an unsigned directory cannot load. On failure try to remove that directory.
    fun commitVerified(payload:File,snapshot:ThemeSnapshot,authorized:Boolean):File {
        val unverified=snapshot.verification==ThemeVerification.UNVERIFIED
        val fingerprint=requireNotNull(snapshot.fingerprint).encoded
        require(!unverified||authorized){"未授权安装未验证主题"}
        require(!version(snapshot.key).exists()){"Theme version already exists"}
        revoke(snapshot.key)
        validation.remove(snapshot.key)
        val target=commit(payload,snapshot.key)
        if(unverified)try{
            val f=authorization(snapshot.key);ensure(authorizations);ensure(f.parentFile!!)
            val temp=File.createTempFile("authorization-",".tmp",f.parentFile)
            try {
                temp.outputStream().use{out->out.write(fingerprint.toByteArray(Charsets.UTF_8));out.fd.sync()}
                Files.move(temp.toPath(),f.toPath(),StandardCopyOption.ATOMIC_MOVE)
            }finally{if(temp.exists())temp.delete()}
        }catch(t:Exception){
            runCatching{remove(snapshot.key)}
            throw t
        }
        return target
    }
    fun remove(key:ThemeKey) {
        val dir=version(key);require(dir.isDirectory&&dir.canonicalFile==dir.absoluteFile)
        revoke(key)
        val trash=createStaging()
        try { Files.move(dir.toPath(),File(trash,"removed").toPath(),StandardCopyOption.ATOMIC_MOVE) }
        catch(t:Exception){clean(trash);throw t}
        // The version no longer exists. Remove its receipt only after the rename.
        runCatching{validation.remove(key)}
        // Rename committed; failed trash collection is retried by startup staging cleanup.
        runCatching{clean(trash)}
    }
    fun cleanupStaging(){ if(staging.isDirectory && staging.canonicalFile==staging.absoluteFile) staging.listFiles().orEmpty().forEach(::clean) }
    fun clean(f:File) {
        require(f.absoluteFile.path.startsWith(staging.absoluteFile.path+File.separator))
        if(f.isDirectory && f.canonicalFile==f.absoluteFile) f.listFiles().orEmpty().forEach(::clean)
        if(f.exists()||Files.isSymbolicLink(f.toPath()))require(f.delete()){"无法清理主题暂存"}
    }
}
