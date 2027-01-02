package com.zhouyp.justdid.data.theme

import com.google.gson.JsonObject
import com.zhouyp.justdid.domain.theme.*
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** Only application-private records generated after full validation are trusted.
 * This is not permission to load an unsigned theme: the separate grant must
 * still be checked, including on the fast path. Version these policy inputs
 * whenever validation semantics or trust rules change. */
data class ThemeValidationContext(
    val appVersionCode:Int,val packageLastUpdateTime:Long,
    val rendererVersion:Int=ThemeCompatibility.RENDERER_VERSION,
    val contractVersion:Int=ThemeCompatibility.HOME_CONTRACT_VERSION,
    // Bump when manifest, signature/trust or runtime validation semantics change.
    val validatorRevision:Int=1,val trustProfile:String,
    val officialKeySha256:String?,val testKeySha256:String?
)
data class ThemeValidationReceipt(
    val key:ThemeKey,val fingerprint:ThemeFingerprint,val verification:ThemeVerification,
    val context:ThemeValidationContext,val invalidated:Boolean=false
)
data class ThemeVerificationMetrics(val path:String,val ecdsaCalls:Int,val runtimeCalls:Int,val elapsedMs:Long,
    val manifestMs:Long=0,val signatureMs:Long=0,val payloadMs:Long=0,val runtimeMs:Long=0,
    val payloadJsonParses:Int=0,val manifestJsonParses:Int=0)

internal class ThemeValidationStore(base:File) {
    private val root=File(base.canonicalFile,"theme-validation")
    private val hash=Regex("[0-9a-f]{64}")
    private fun path(key:ThemeKey):File {
        require(ThemePackageVerifier.ID.matches(key.id)&&!key.id.startsWith("builtin.")&&key.version>0)
        val parent=File(root,key.id)
        val result=File(parent,key.version.toString()+".json")
        require(root.canonicalFile==root.absoluteFile&&parent.canonicalFile==parent.absoluteFile&&result.canonicalFile==result.absoluteFile)
        return result
    }
    fun read(key:ThemeKey):ThemeValidationReceipt?=runCatching {
        val file=path(key)
        if(!file.isFile||file.length() !in 1..4096L)return null
        val obj=StrictJson.parse(file.readBytes()).asJsonObject
        require(obj.keySet()==setOf("schema","id","version","manifestSha256","signatureSha256","verification","context","invalidated"))
        fun JsonObject.string(n:String)=get(n).let{require(it.isJsonPrimitive&&it.asJsonPrimitive.isString);it.asString}
        fun JsonObject.number(n:String)=get(n).let{require(it.isJsonPrimitive&&it.asJsonPrimitive.isNumber);it.asBigDecimal.longValueExact()}
        fun JsonObject.int(n:String)=number(n).also{require(it in 1..Int.MAX_VALUE.toLong())}.toInt()
        fun JsonObject.digest(n:String)=get(n).let{if(it.isJsonNull)null else string(n).also{require(hash.matches(it))}}
        require(obj.int("schema")==1&&obj.string("id")==key.id&&obj.int("version")==key.version)
        val c=obj.getAsJsonObject("context")
        require(c.keySet()==setOf("appVersionCode","packageLastUpdateTime","rendererVersion","contractVersion","validatorRevision","trustProfile","officialKeySha256","testKeySha256"))
        val context=ThemeValidationContext(c.int("appVersionCode"),c.number("packageLastUpdateTime").also{require(it>=0)},
            c.int("rendererVersion"),c.int("contractVersion"),c.int("validatorRevision"),c.string("trustProfile").also{require(it in setOf("release","debug"))},
            c.digest("officialKeySha256"),c.digest("testKeySha256"))
        val verification=ThemeVerification.valueOf(obj.string("verification"))
        val fingerprint=ThemeFingerprint(requireNotNull(obj.digest("manifestSha256")),obj.digest("signatureSha256"))
        require(when(verification){
            ThemeVerification.VERIFIED_OFFICIAL->fingerprint.signatureSha256!=null&&context.officialKeySha256!=null
            ThemeVerification.VERIFIED_TEST->fingerprint.signatureSha256!=null&&context.testKeySha256!=null&&context.trustProfile=="debug"
            ThemeVerification.UNVERIFIED->true
        })
        val invalid=obj.get("invalidated");require(invalid.isJsonPrimitive&&invalid.asJsonPrimitive.isBoolean)
        ThemeValidationReceipt(key,fingerprint,verification,context,invalid.asBoolean)
    }.getOrNull()
    fun write(receipt:ThemeValidationReceipt) {
        val f=path(receipt.key)
        val parent=requireNotNull(f.parentFile)
        require(parent.mkdirs()||parent.isDirectory)
        require(parent.canonicalFile==parent.absoluteFile)
        val c=receipt.context
        val obj=linkedMapOf("schema" to 1,"id" to receipt.key.id,"version" to receipt.key.version,
            "manifestSha256" to receipt.fingerprint.manifestSha256,"signatureSha256" to receipt.fingerprint.signatureSha256,
            "verification" to receipt.verification.name,"context" to linkedMapOf(
                "appVersionCode" to c.appVersionCode,"packageLastUpdateTime" to c.packageLastUpdateTime,
                "rendererVersion" to c.rendererVersion,"contractVersion" to c.contractVersion,"validatorRevision" to c.validatorRevision,
                "trustProfile" to c.trustProfile,"officialKeySha256" to c.officialKeySha256,"testKeySha256" to c.testKeySha256),
            "invalidated" to receipt.invalidated)
        val raw=com.google.gson.GsonBuilder().serializeNulls().create().toJson(obj).toByteArray(Charsets.UTF_8)
        require(raw.size<=4096)
        val t=File.createTempFile("validation-",".tmp",parent)
        try{
            t.outputStream().use{it.write(raw);it.fd.sync()}
            Files.move(t.toPath(),f.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING)
        }finally{if(t.exists())t.delete()}
    }
    fun invalidate(receipt:ThemeValidationReceipt){if(!receipt.invalidated)write(receipt.copy(invalidated=true))}
    fun remove(key:ThemeKey){val f=path(key);if(f.exists())require(f.delete())}
}
