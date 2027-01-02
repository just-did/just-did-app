package com.zhouyp.justdid.data.theme

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.gson.Gson
import com.zhouyp.justdid.domain.theme.ThemeVerification
import com.zhouyp.justdid.ui.theme.BuiltInTheme
import com.zhouyp.justdid.ui.theme.DtcgResolver
import com.zhouyp.justdid.ui.theme.ThemeRuntimeValidator
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.nio.file.Files
import java.security.MessageDigest

/** Actual Android storage canonicalization, real built-in layouts used as an
 * external unsigned test theme, real runtime validator. No production settings
 * or installed theme directories are read or written.
 */
@RunWith(AndroidJUnit4::class)
class ThemeValidationReceiptIntegrationTest {
    @Test fun receiptSkipsOnlyRuntimeAndNeverSubstitutesForIndependentGrant() {
        val ctx=InstrumentationRegistry.getInstrumentation().targetContext
        val base=Files.createTempDirectory(ctx.noBackupFilesDir.canonicalFile.toPath(),"receipt-integration-").toFile()
        try {
            val store=ThemeLocalStore(base)
            val builtIn=BuiltInTheme.load(ctx)
            val stage=store.createStaging()
            val payload=File(stage,"payload").apply{check(mkdir())}
            val content=linkedMapOf("global.json" to builtIn.globalJson,"home.json" to builtIn.homeJson,
                "diary/day-header.json" to requireNotNull(builtIn.dayHeaderJson),
                "diary/entry.json" to requireNotNull(builtIn.entryJson))
            val members=content.map { (name,text)->
                val file=File(payload,name)
                file.parentFile?.mkdirs()
                val bytes=text.toByteArray(Charsets.UTF_8)
                file.writeBytes(bytes)
                mapOf("path" to name,"bytes" to bytes.size,"sha256" to digest(bytes))
            }
            File(payload,"manifest.json").writeText(Gson().toJson(linkedMapOf(
                "schemaVersion" to 1,"homeContractVersion" to 1,"globalFormat" to "DTCG-2025.10",
                "id" to "example.receipt.integration","name" to "Receipt fixture","author" to "Test",
                "version" to 1,"displayVersion" to "1.0.0","minAppVersionCode" to 7,
                "minRendererVersion" to 2,"requiredCapabilities" to listOf("diary.dynamic.v1","layout.visual.v2"),
                "global" to "global.json","home" to "home.json","diaryTemplates" to mapOf(
                    "dayHeader" to "diary/day-header.json","entry" to "diary/entry.json"),
                "keyId" to "unsigned-personal","files" to members)),Charsets.UTF_8)
            @Suppress("DEPRECATION")
            val packageInfo=ctx.packageManager.getPackageInfo(ctx.packageName,0)
            @Suppress("DEPRECATION")
            val code=packageInfo.versionCode
            val context=ThemeValidationContext(code,packageInfo.lastUpdateTime,
                trustProfile="debug",officialKeySha256=null,testKeySha256=null)
            var actualRuntimeCalls=0
            val runtimeValidator=ThemeRuntimeValidator(DtcgResolver(),ctx)
            val verifier=ThemePackageVerifier(ThemeTrust{null},code) {
                actualRuntimeCalls++
                runtimeValidator.validate(it)
            }
            val snapshot=verifier.verifyInstalled(payload,allowUnverified=true)
            assertEquals(ThemeVerification.UNVERIFIED,snapshot.verification)
            assertEquals(1,actualRuntimeCalls)
            assertTrue(runCatching{store.commitVerified(payload,snapshot,false)}.isFailure)
            val installed=store.commitVerified(payload,snapshot,true)
            var metrics:ThemeVerificationMetrics?=null
            // A full check of the actual installed bytes produces the private receipt.
            store.verifyInstalled(snapshot.key,verifier,context,allowFast=false,recordFull=true){metrics=it}
            assertEquals("full",metrics?.path)
            assertEquals(2,actualRuntimeCalls)
            store.verifyInstalled(snapshot.key,verifier,context,allowFast=true){metrics=it}
            assertEquals("fast",metrics?.path)
            assertEquals(0,metrics?.runtimeCalls)
            assertEquals(2,actualRuntimeCalls)

            // Same-size replacement is not accepted even with a matching receipt/context.
            val body=File(installed,"global.json")
            val original=body.readBytes()
            val altered=original.copyOf().apply{this[0]=(this[0].toInt() xor 1).toByte()}
            body.writeBytes(altered)
            assertTrue(runCatching{store.verifyInstalled(snapshot.key,verifier,context,allowFast=true)}.isFailure)
            body.writeBytes(original)
            store.verifyInstalled(snapshot.key,verifier,context,allowFast=true,recordFull=true){metrics=it}
            assertEquals("full",metrics?.path) // tampering invalidated the old receipt
            assertEquals(3,actualRuntimeCalls)
            store.verifyInstalled(snapshot.key,verifier,context,allowFast=true){metrics=it}
            assertEquals("fast",metrics?.path)

            // The grant is independent of the validation receipt and unique to this fixture.
            val grant=File(base,"theme-authorizations/${snapshot.key.id}/${snapshot.key.version}")
            assertTrue(grant.isFile)
            assertTrue(grant.delete())
            assertTrue(runCatching{store.verifyInstalled(snapshot.key,verifier,context,allowFast=true)}.isFailure)
        } finally {
            assertTrue(base.deleteRecursively())
        }
    }

    private fun digest(bytes:ByteArray)=MessageDigest.getInstance("SHA-256").digest(bytes)
        .joinToString(""){"%02x".format(it.toInt() and 255)}
}
