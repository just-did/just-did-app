package com.zhouyp.justdid.domain.theme

import java.io.File
import com.zhouyp.justdid.data.theme.ThemeJsonDocument
import com.zhouyp.justdid.data.theme.ThemeParsedDocuments

data class ThemeKey(val id: String, val version: Int) {
    companion object { val Builtin = ThemeKey("builtin.v1", 1) }
}
data class ThemeFile(val path: String, val bytes: Long, val sha256: String)
data class DiaryTemplates(val dayHeader: String?, val entry: String?)
data class ThemeManifest(
    val schemaVersion: Int, val homeContractVersion: Int, val globalFormat: String,
    val id: String, val name: String, val author: String, val version: Int,
    val displayVersion: String, val minAppVersionCode: Int, val minRendererVersion: Int,
    val requiredCapabilities: Set<String>, val global: String, val home: String,
    val diaryTemplates: DiaryTemplates?, val preview: String?, val keyId: String,
    val files: List<ThemeFile>
) { val key get() = ThemeKey(id, version) }
enum class ThemeVerification { VERIFIED_OFFICIAL, VERIFIED_TEST, UNVERIFIED }
data class ThemeFingerprint(val manifestSha256:String,val signatureSha256:String?) {
    val encoded get() = "$manifestSha256:${signatureSha256 ?: "absent"}"
}
data class ThemeSnapshot(
    val key: ThemeKey, val manifest: ThemeManifest, val globalJson: String,
    val homeJson: String, val dayHeaderJson: String?, val entryJson: String?, val assetDir: File?,
    val verification:ThemeVerification=ThemeVerification.VERIFIED_OFFICIAL, val fingerprint:ThemeFingerprint?=null
) {
    // Not a constructor component: data-class copy() always binds a separate
    // synchronized lazy value to its own exact raw strings. Pure state fixtures
    // can still hold placeholder JSON until a consumer asks for documents.
    internal val documents:ThemeParsedDocuments by lazy(LazyThreadSafetyMode.SYNCHRONIZED){
        ThemeParsedDocuments(ThemeJsonDocument.parse(globalJson),ThemeJsonDocument.parse(homeJson),
            dayHeaderJson?.let{ThemeJsonDocument.parse(it)},entryJson?.let{ThemeJsonDocument.parse(it)})
    }
}
enum class AppearanceMode { SYSTEM, LIGHT, DARK }
data class InstalledTheme(val key: ThemeKey, val name: String, val displayVersion: String, val compatible: Boolean, val reason: String? = null, val verification:ThemeVerification?=null)
enum class ThemeSelectionDecision { NO_CHANGE,CANCEL_PENDING,PREPARE }
enum class ThemeCatalogStatus { NOT_LOADED, LOADING, READY, FAILED }
data class ThemeRuntimeState(
    val activeSnapshot: ThemeSnapshot? = null, val pendingSnapshot: ThemeSnapshot? = null,
    val pendingKey: ThemeKey? = null, val installed: List<InstalledTheme> = emptyList(),
    val appearanceMode: AppearanceMode = AppearanceMode.SYSTEM, val message: String? = null,
    val initialized: Boolean = false,
    val activationRevision:Long=0, val pendingRenderStarted:Boolean=false,
    val installedCatalogStatus:ThemeCatalogStatus=if(initialized)ThemeCatalogStatus.READY else ThemeCatalogStatus.NOT_LOADED
) { val activeKey get() = activeSnapshot?.key ?: ThemeKey.Builtin
    val selectedKey get() = pendingKey ?: activeKey
    val installedCatalogReady get() = installedCatalogStatus==ThemeCatalogStatus.READY
    fun selectionDecision(key:ThemeKey)=when(key){selectedKey->ThemeSelectionDecision.NO_CHANGE;activeKey->ThemeSelectionDecision.CANCEL_PENDING;else->ThemeSelectionDecision.PREPARE}
    fun matchesPending(key:ThemeKey,revision:Long)=pendingKey==key&&activationRevision==revision
    fun canCommitPending(key:ThemeKey,revision:Long)=matchesPending(key,revision)&&pendingRenderStarted
    fun canRemove(key:ThemeKey)=key!=ThemeKey.Builtin&&key!=activeKey&&key!=pendingKey
}
object ThemeCompatibility {
    const val SCHEMA_VERSION = 1
    const val HOME_CONTRACT_VERSION = 1
    const val RENDERER_VERSION = 2
    const val VISUAL_V2 = "layout.visual.v2"
    const val ASSET_VARIANT = "assets.variant.v1"
    const val GLOBAL_FORMAT = "DTCG-2025.10"
    val capabilities = setOf("home.week.v1", "diary.dynamic.v1", "assets.local.v1", VISUAL_V2, ASSET_VARIANT)
    fun validate(m: ThemeManifest, appVersionCode: Int) {
        require(m.schemaVersion == SCHEMA_VERSION) { "不支持的主题包协议" }
        require(m.homeContractVersion == HOME_CONTRACT_VERSION) { "不支持的首页接口版本" }
        require(m.globalFormat == GLOBAL_FORMAT) { "不支持的样式格式" }
        require(m.minRendererVersion <= RENDERER_VERSION && m.minAppVersionCode <= appVersionCode) { "主题需要更高版本的 JustDid" }
        require((VISUAL_V2 in m.requiredCapabilities)==(m.minRendererVersion>=2)) { "Visual v2 capability and renderer version must agree" }
        require(ASSET_VARIANT !in m.requiredCapabilities || m.requiredCapabilities.containsAll(setOf(VISUAL_V2,"assets.local.v1"))) {"Asset variant requires visual v2 and local assets"}
        require(capabilities.containsAll(m.requiredCapabilities)) { "主题需要未知能力" }
    }
}
