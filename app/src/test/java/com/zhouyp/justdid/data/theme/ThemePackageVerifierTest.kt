package com.zhouyp.justdid.data.theme

import com.google.gson.Gson
import com.zhouyp.justdid.domain.theme.ThemeKey
import com.zhouyp.justdid.domain.theme.ThemeVerification
import java.io.File
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ThemePackageVerifierTest {
    @get:Rule val tmp=TemporaryFolder()
    private val pair=KeyPairGenerator.getInstance("EC").apply{initialize(ECGenParameterSpec("secp256r1"))}.generateKeyPair()
    private val verifier=ThemePackageVerifier(ThemeTrust{if(it=="test-1")pair.public else null},7){}
    private fun sha(bytes:ByteArray)=MessageDigest.getInstance("SHA-256").digest(bytes).joinToString(""){"%02x".format(it.toInt() and 255)}
    private fun payload()=linkedMapOf("global.json" to "{}".toByteArray(),"home.json" to "{}".toByteArray())
    private fun manifest(data:Map<String,ByteArray>,caps:List<String> = emptyList(),id:String="justdid.sample",version:Int=1,keyId:String="test-1"):ByteArray {
        return Gson().toJson(linkedMapOf(
            "schemaVersion" to 1,"homeContractVersion" to 1,"globalFormat" to "DTCG-2025.10",
            "id" to id,"name" to "Fixture","author" to "Tester","version" to version,"displayVersion" to "1.0",
            "minAppVersionCode" to 7,"minRendererVersion" to 1,"requiredCapabilities" to caps,
            "global" to "global.json","home" to "home.json","keyId" to keyId,
            "files" to data.map{(path,bytes)->mapOf("path" to path,"bytes" to bytes.size,"sha256" to sha(bytes))}
        )).toByteArray()
    }
    private fun sign(bytes:ByteArray)=Signature.getInstance("SHA256withECDSA").run{initSign(pair.private);update(bytes);sign()}
    private fun zip(data:Map<String,ByteArray>,manifest:ByteArray,signature:ByteArray?=sign(manifest)):File{
        val archive=tmp.newFile()
        ZipOutputStream(archive.outputStream()).use{out->
            (data+mapOf("manifest.json" to manifest)+(signature?.let{mapOf("manifest.sig" to it)}?:emptyMap())).forEach{(name,bytes)->out.putNextEntry(ZipEntry(name));out.write(bytes);out.closeEntry()}
        }
        return archive
    }
    private fun reject(block:()->Unit){try{block();fail("expected rejection")}catch(e:Exception){}}
    @Test fun validAndTamperedInstalled(){
        val data=payload();val dest=tmp.newFolder()
        val snap=verifier.verifyAndExtract(zip(data,manifest(data)),dest)
        assertEquals(ThemeKey("justdid.sample",1),snap.key)
        assertEquals("{}",snap.homeJson)
        assertEquals(snap.manifest,verifier.verifyInstalled(dest).manifest)
        File(dest,"home.json").writeText("{ }")
        reject{verifier.verifyInstalled(dest)}
    }
    @Test fun invalidSignatureRejected(){val data=payload();reject{verifier.verifyAndExtract(zip(data,manifest(data),ByteArray(70)),tmp.newFolder())}}
    @Test fun changedPayloadRejected(){val data=payload();val m=manifest(data);data["home.json"]="changed".toByteArray();reject{verifier.verifyAndExtract(zip(data,m),tmp.newFolder())}}
    @Test fun traversalRejected(){val data=payload();data["../escaped.png"]=byteArrayOf(1);reject{verifier.verifyAndExtract(zip(data,manifest(data)),tmp.newFolder())}}
    @Test fun caseCollisionRejected(){val data=payload();data["Home.json"]=byteArrayOf(1);reject{verifier.verifyAndExtract(zip(data,manifest(data)),tmp.newFolder())}}
    @Test fun parentCaseCollisionRejected(){val data=payload();data["assets/Foo/a.png"]=byteArrayOf(1);data["assets/foo/b.png"]=byteArrayOf(2);reject{verifier.verifyAndExtract(zip(data,manifest(data)),tmp.newFolder())}}
    @Test fun fileDirectoryCollisionRejected(){val data=payload();data["assets/a.png"]=byteArrayOf(1);data["assets/a.png/b.png"]=byteArrayOf(2);reject{verifier.verifyAndExtract(zip(data,manifest(data)),tmp.newFolder())}}
    @Test fun unknownCapabilityRejected(){val data=payload();reject{verifier.verifyAndExtract(zip(data,manifest(data,listOf("unknown.feature.v1"))),tmp.newFolder())}}
    @Test fun reservedIdRejected(){val data=payload();reject{verifier.verifyAndExtract(zip(data,manifest(data,id="builtin.v1")),tmp.newFolder())}}
    @Test fun duplicateJsonRejected(){reject{StrictJson.parse("{\"a\":1,\"a\":2}")}}
    @Test fun malformedUtf8Rejected(){reject{StrictJson.parse(byteArrayOf(0xc3.toByte(),0x28))}}
    @Test fun undeclaredPayloadRejected(){val data=payload();val m=manifest(data);data["assets/extra.png"]=byteArrayOf(1);reject{verifier.verifyAndExtract(zip(data,m),tmp.newFolder())}}
    @Test fun unsupportedTrustRejected(){val data=payload();val other=ThemePackageVerifier(ThemeTrust{null},7){};reject{other.verifyAndExtract(zip(data,manifest(data)),tmp.newFolder())}}
    @Test fun centralLinkRejected(){
        val data=payload();val arc=zip(data,manifest(data));val b=arc.readBytes()
        val p=(0..b.size-46).first { b[it]==0x50.toByte()&&b[it+1]==0x4b.toByte()&&b[it+2]==1.toByte()&&b[it+3]==2.toByte() }
        b[p+40]=0xff.toByte();b[p+41]=0xa1.toByte();arc.writeBytes(b)
        reject{verifier.verifyAndExtract(arc,tmp.newFolder())}
    }
    @Test fun sameVersionAtomicStorage(){
        val store=ThemeLocalStore(tmp.newFolder());val stage=store.createStaging();val pay=File(stage,"payload");assertTrue(pay.mkdir())
        val data=payload();val snap=verifier.verifyAndExtract(zip(data,manifest(data)),pay)
        val target=store.commit(pay,snap.key);assertTrue(target.isDirectory);assertEquals(listOf(snap.key),store.allKeys())
        assertEquals(snap.key,verifier.verifyInstalled(target).key)
        store.clean(stage);store.remove(snap.key);assertTrue(store.allKeys().isEmpty())
    }

    @Test fun unverifiedOnlyAfterFullValidation(){
        val data=payload();val m=manifest(data,keyId="unsigned-personal")
        for(sig in listOf(null,ByteArray(0),ByteArray(70),sign(m))){
            val arc=zip(data,m,sig)
            reject{verifier.verifyAndExtract(arc,tmp.newFolder())}
            val snap=verifier.verifyAndExtract(arc,tmp.newFolder(),allowUnverified=true)
            assertEquals(ThemeVerification.UNVERIFIED,snap.verification)
            assertEquals(sig?.let(::sha),snap.fingerprint!!.signatureSha256)
        }
        val bad=payload();bad["home.json"]="changed".toByteArray()
        reject{verifier.verifyAndExtract(zip(bad,m,null),tmp.newFolder(),true)}
        reject{verifier.verifyAndExtract(zip(data,manifest(data,listOf("unknown.feature.v1")),null),tmp.newFolder(),true)}
        val rejectRuntime=ThemePackageVerifier(ThemeTrust{null},7){error("unsafe template")}
        reject{rejectRuntime.verifyAndExtract(zip(data,m,null),tmp.newFolder(),true)}
    }
    @Test fun authorizationBindsExactBytesAndDoesNotTravelWithDirectory(){
        val store=ThemeLocalStore(tmp.newFolder())
        val data=payload();val m=manifest(data,keyId="unsigned-personal")
        val stage=store.createStaging();val pay=File(stage,"payload").apply{mkdir()}
        val snap=verifier.verifyAndExtract(zip(data,m,null),pay,true)
        reject{store.commitVerified(pay,snap,false)}
        assertFalse(store.version(snap.key).exists())
        val target=store.commitVerified(pay,snap,true)
        assertEquals(snap.fingerprint,store.verifyInstalled(snap.key,verifier).fingerprint)
        val reopened=ThemeLocalStore(store.root.parentFile!!)
        assertEquals(snap.fingerprint,reopened.verifyInstalled(snap.key,verifier).fingerprint)
        val other=ThemeLocalStore(tmp.newFolder())
        val otherStage=other.createStaging();val copy=File(otherStage,"payload")
        target.copyRecursively(copy)
        other.commit(copy,snap.key)
        reject{other.verifyInstalled(snap.key,verifier)}
        val duplicateStage=store.createStaging();val duplicate=File(duplicateStage,"payload").apply{mkdir()}
        val same=verifier.verifyAndExtract(zip(data,m,null),duplicate,true)
        assertEquals(snap.fingerprint,same.fingerprint)
        reject{store.commitVerified(duplicate,same,true)}
        File(target,"manifest.sig").writeBytes(byteArrayOf(1))
        reject{store.verifyInstalled(snap.key,verifier)}
        File(target,"manifest.sig").delete()
        File(target,"manifest.json").writeBytes(m+" ".toByteArray())
        reject{store.verifyInstalled(snap.key,verifier)}
        File(target,"manifest.json").writeBytes(m)
        File(target,"home.json").writeText("{ }")
        reject{store.verifyInstalled(snap.key,verifier)}
        File(target,"home.json").writeBytes(data.getValue("home.json"))
        store.remove(snap.key)
        store.commit(duplicate,snap.key)
        reject{store.verifyInstalled(snap.key,verifier)}
    }
    @Test fun validTestSignatureClassifiedSeparately(){
        val data=payload();val m=manifest(data)
        val arc=zip(data,m)
        assertEquals(ThemeVerification.VERIFIED_TEST,verifier.verifyAndExtract(arc,tmp.newFolder()).verification)
        val release=ThemePackageVerifier(ThemeTrust{null},7){}
        assertEquals(ThemeVerification.UNVERIFIED,release.verifyAndExtract(arc,tmp.newFolder(),true).verification)
    }

    @Test fun coldValidationReceiptSkipsOnlySignatureAndRuntimeAndRevalidatesOnContextChange(){
        var runtimeCalls=0
        val officialVerifier=ThemePackageVerifier(ThemeTrust{if(it=="official-1")pair.public else null},7){runtimeCalls++}
        val base=tmp.newFolder();val store=ThemeLocalStore(base)
        val context=ThemeValidationContext(7,1000,trustProfile="release",officialKeySha256=sha(pair.public.encoded),testKeySha256=null)
        val stage=store.createStaging();val pay=File(stage,"payload").apply{mkdir()}
        val data=payload();val m=manifest(data,keyId="official-1")
        val snap=officialVerifier.verifyAndExtract(zip(data,m),pay)
        store.commitVerified(pay,snap,false)
        var metric:ThemeVerificationMetrics?=null
        val before=runtimeCalls
        store.verifyInstalled(snap.key,officialVerifier,context,allowFast=true,recordFull=true){metric=it}
        assertEquals("full",metric?.path);assertEquals(1,metric?.ecdsaCalls);assertEquals(1,metric?.runtimeCalls)
        assertEquals(before+1,runtimeCalls)
        store.verifyInstalled(snap.key,officialVerifier,context,allowFast=true){metric=it}
        assertEquals("fast",metric?.path);assertEquals(0,metric?.ecdsaCalls);assertEquals(0,metric?.runtimeCalls)
        assertEquals(before+1,runtimeCalls)
        // Each environment mismatch forces full verification; selection and pending
        // also pass allowFast=false even when a current matching receipt exists.
        val variants=listOf(context.copy(packageLastUpdateTime=1001),context.copy(appVersionCode=8),
            context.copy(rendererVersion=3),context.copy(contractVersion=2),context.copy(validatorRevision=2),
            context.copy(trustProfile="debug"),context.copy(officialKeySha256="a".repeat(64)))
        for(changed in variants){
            store.verifyInstalled(snap.key,officialVerifier,changed,allowFast=true){metric=it}
            assertEquals("full",metric?.path);assertEquals(1,metric?.ecdsaCalls);assertEquals(1,metric?.runtimeCalls)
        }
        store.verifyInstalled(snap.key,officialVerifier,context,allowFast=false){metric=it}
        assertEquals("full",metric?.path)
        val receipt=File(base,"theme-validation/${snap.key.id}/${snap.key.version}.json")
        receipt.writeText("broken")
        store.verifyInstalled(snap.key,officialVerifier,context,allowFast=true,recordFull=true){metric=it}
        assertEquals("full",metric?.path)
        store.verifyInstalled(snap.key,officialVerifier,context,allowFast=true){metric=it}
        assertEquals("fast",metric?.path)
        store.remove(snap.key);assertFalse(receipt.exists())
    }
    @Test fun receiptStillRejectsFileClosureAndPinsManifestAndSignatureAcrossUpgrade(){
        val base=tmp.newFolder();val store=ThemeLocalStore(base)
        val context=ThemeValidationContext(7,1000,trustProfile="debug",officialKeySha256=null,testKeySha256=sha(pair.public.encoded))
        val data=payload();val m=manifest(data);val sig=sign(m)
        val stage=store.createStaging();val pay=File(stage,"payload").apply{mkdir()}
        val snap=verifier.verifyAndExtract(zip(data,m,sig),pay)
        val target=store.commitVerified(pay,snap,false)
        store.verifyInstalled(snap.key,verifier,context,false,true)
        var metric:ThemeVerificationMetrics?=null
        File(target,"home.json").writeText("[]") // equal length, different bytes
        reject{store.verifyInstalled(snap.key,verifier,context,true)}
        File(target,"home.json").writeBytes(data.getValue("home.json"))
        store.verifyInstalled(snap.key,verifier,context,true,true){metric=it}
        assertEquals("full",metric?.path)
        File(target,"extra.json").writeText("{}")
        reject{store.verifyInstalled(snap.key,verifier,context,true)}
        File(target,"extra.json").delete()
        File(target,"home.json").delete()
        reject{store.verifyInstalled(snap.key,verifier,context,true)}
        File(target,"home.json").writeBytes(data.getValue("home.json"))
        val changed=m+" ".toByteArray()
        File(target,"manifest.json").writeBytes(changed)
        File(target,"manifest.sig").writeBytes(sign(changed))
        reject{store.verifyInstalled(snap.key,verifier,context.copy(packageLastUpdateTime=2000),true,true)}
        File(target,"manifest.json").writeBytes(m)
        File(target,"manifest.sig").writeBytes(sign(m)) // different valid ECDSA signature, same manifest
        reject{store.verifyInstalled(snap.key,verifier,context,false,true)}
        File(target,"manifest.sig").writeBytes(sig)
        store.verifyInstalled(snap.key,verifier,context,true,true){metric=it}
        assertEquals("full",metric?.path)
    }
    @Test fun unsignedReceiptNeverReplacesAuthorizationAndImpossibleClassificationIsNotTrusted(){
        val base=tmp.newFolder();val store=ThemeLocalStore(base)
        val context=ThemeValidationContext(7,1000,trustProfile="release",officialKeySha256=sha(pair.public.encoded),testKeySha256=null)
        val data=payload();val m=manifest(data,keyId="unsigned-personal")
        val stage=store.createStaging();val pay=File(stage,"payload").apply{mkdir()}
        val snap=verifier.verifyAndExtract(zip(data,m,null),pay,true)
        val target=store.commitVerified(pay,snap,true)
        store.verifyInstalled(snap.key,verifier,context,false,true)
        var metric:ThemeVerificationMetrics?=null
        store.verifyInstalled(snap.key,verifier,context,true){metric=it}
        assertEquals("fast",metric?.path);assertEquals(0,metric?.runtimeCalls)
        val grant=File(base,"theme-authorizations/${snap.key.id}/${snap.key.version}");assertTrue(grant.delete())
        reject{store.verifyInstalled(snap.key,verifier,context,true)}
        val records=ThemeValidationStore(base)
        // Even a structurally impossible private record cannot supply a missing grant.
        records.write(ThemeValidationReceipt(snap.key,requireNotNull(snap.fingerprint),ThemeVerification.VERIFIED_OFFICIAL,context))
        assertNull(records.read(snap.key))
        reject{store.verifyInstalled(snap.key,verifier,context,true)}
        File(target,"receipt.json").writeText("{}")
        reject{store.verifyInstalled(snap.key,verifier,context,true)}
    }

    @Test fun parsedDocumentCopiesCannotMutateRetainedTreeAndSnapshotCopyUsesNewRaw(){
        val document=ThemeJsonDocument.parse("""{"outer":{"items":[{"x":1}]}}""")
        val edited=document.copyRoot().asJsonObject
        edited.getAsJsonObject("outer").getAsJsonArray("items")[0].asJsonObject.addProperty("x",9)
        assertEquals(1,document.copyRoot().asJsonObject.getAsJsonObject("outer")
            .getAsJsonArray("items")[0].asJsonObject.get("x").asInt)
        reject{ThemeJsonDocument.parse("""{"x":1,"x":2}""")}
        val data=payload();val m=manifest(data)
        val snap=verifier.verifyAndExtract(zip(data,m),tmp.newFolder())
        val first=snap.documents
        assertSame(first,snap.documents)
        assertSame(first.global,snap.documents.global)
        assertEquals(2,first.parsedCount)
        val copied=snap.copy(homeJson="""{"new":true}""")
        assertNotSame(first,copied.documents)
        assertTrue(copied.documents.home.copyRoot().asJsonObject.get("new").asBoolean)
        assertFalse(snap.documents.home.copyRoot().asJsonObject.has("new"))
        // State-only callers may copy placeholder raw strings without parsing
        // eagerly, but an actual consumer still cannot bypass strict parsing.
        val placeholder=snap.copy(globalJson="")
        assertEquals("",placeholder.globalJson)
        reject{placeholder.documents}
    }

    @Test fun verifierStrictlyParsesAllPayloadDocumentsEvenWhenReceiptAllowsFastRead(){
        val base=tmp.newFolder();val store=ThemeLocalStore(base)
        val context=ThemeValidationContext(7,1000,trustProfile="debug",officialKeySha256=null,testKeySha256=sha(pair.public.encoded))
        val data=payload()
        val stage=store.createStaging();val pay=File(stage,"payload").apply{mkdir()}
        val snap=verifier.verifyAndExtract(zip(data,manifest(data)),pay)
        store.commitVerified(pay,snap,false)
        store.verifyInstalled(snap.key,verifier,context,false,true)
        var metric:ThemeVerificationMetrics?=null
        val fast=store.verifyInstalled(snap.key,verifier,context,true){metric=it}
        assertEquals("fast",metric?.path)
        assertEquals(2,fast.documents.parsedCount)
        assertEquals(2,metric?.payloadJsonParses);assertEquals(1,metric?.manifestJsonParses)
        assertSame(fast.documents,fast.documents)
        fast.documents.home.copyRoot().asJsonObject.addProperty("altered",true)
        assertFalse(fast.documents.home.copyRoot().asJsonObject.has("altered"))
        // The archive can have a valid signature and hashes, but duplicate
        // payload object members must never survive the initial verifier parse.
        val malformed=payload().apply{put("home.json","""{"x":1,"x":2}""".toByteArray())}
        reject{verifier.verifyAndExtract(zip(malformed,manifest(malformed,id="justdid.malformed")),tmp.newFolder())}
    }
}
