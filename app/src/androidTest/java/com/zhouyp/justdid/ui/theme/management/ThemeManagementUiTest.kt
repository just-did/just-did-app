package com.zhouyp.justdid.ui.theme.management

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.zhouyp.justdid.data.theme.PreparedThemeBatch
import com.zhouyp.justdid.data.theme.BatchThemeItem
import com.zhouyp.justdid.data.theme.BatchThemeStatus
import com.zhouyp.justdid.domain.theme.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** UI callback contract using an injected presentation fixture. No signature or storage bypass. */
@RunWith(AndroidJUnit4::class)
class ThemeManagementUiTest {
    @get:Rule val compose=createComposeRule()
    @Test fun pickerDeduplicatesSingleAndClipDataWithoutOpeningUris(){
        val a=android.net.Uri.parse("content://test.documents/document/a")
        val b=android.net.Uri.parse("content://test.documents/document/b")
        val invalid=android.net.Uri.parse("file:///invalid")
        val result=android.content.Intent().apply{
            data=a
            clipData=android.content.ClipData.newRawUri("test",a).apply{
                addItem(android.content.ClipData.Item(b));addItem(android.content.ClipData.Item(a))
                addItem(android.content.ClipData.Item(invalid))
            }
        }
        assertEquals(listOf(a,b,invalid),selectedThemeUris(result))
        assertTrue(com.zhouyp.justdid.data.theme.validThemeUri(a))
        assertFalse(com.zhouyp.justdid.data.theme.validThemeUri(invalid))
        assertTrue(selectedThemeUris(null).isEmpty())
    }
    @Test fun onePageInstallCancelApplyAndRemoveCallbacks(){
        val key=ThemeKey("example.demo",1)
        val state=mutableStateOf(ThemeRuntimeState(initialized=true))
        val prepared=mutableStateOf<PreparedThemeBatch?>(null)
        val notice=mutableStateOf<String?>(null)
        val manifest=ThemeManifest(1,1,"DTCG-2025.10",key.id,"测试主题","作者",1,"1.0.0",8,1,
            setOf("diary.dynamic.v1"),"global.json","home.json",null,null,"test-1",emptyList())
        val item=PreparedThemeBatch("synthetic-ui-token",listOf(BatchThemeItem(0,manifest,BatchThemeStatus.READY,verification=ThemeVerification.VERIFIED_TEST),BatchThemeItem(1,manifest,BatchThemeStatus.DUPLICATE,verification=ThemeVerification.VERIFIED_TEST),BatchThemeItem(2,null,BatchThemeStatus.ERROR,"invalid signature","broken.jdtheme")))
        var back=0;var chosen=0;var cancelled=0;var switched:ThemeKey?=null;var removed:ThemeKey?=null
        compose.setContent { MaterialTheme {
            ThemeManagementContent(state.value,false,prepared.value,notice.value,{back++},{
                chosen++;prepared.value=item
            },{
                prepared.value=null;notice.value="安装完成，主题尚未应用"
                state.value=state.value.copy(installed=listOf(InstalledTheme(key,"测试主题","1.0.0",true)))
            },{cancelled++;prepared.value=null},{switched=it},{removed=it},{})
        }}
        compose.onNodeWithText("主题管理").assertIsDisplayed()
        compose.onNodeWithText("选择主题文件").performClick()
        compose.onNodeWithText("确认安装主题").assertIsDisplayed()
        compose.onNodeWithText("broken.jdtheme",substring=true).assertExists()
        compose.onNodeWithText("invalid signature",substring=true).assertExists()
        compose.onNodeWithText("取消").performClick()
        compose.runOnIdle{assertEquals(1,cancelled);assertNull(switched)}
        compose.onNodeWithText("选择主题文件").performClick()
        compose.onNodeWithText("安装").performClick()
        compose.onNodeWithText("安装完成，主题尚未应用").assertIsDisplayed()
        compose.onNodeWithText("测试主题").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("应用").performScrollTo().performClick()
        compose.runOnIdle{assertEquals(key,switched);assertEquals(2,chosen)}
        compose.onNodeWithText("卸载").performScrollTo().performClick()
        compose.onNodeWithText("卸载这个主题版本？").assertIsDisplayed()
        compose.onNodeWithText("取消").performClick()
        compose.runOnIdle{assertNull(removed)}
        compose.onNodeWithText("卸载").performScrollTo().performClick()
        // The confirmation dialog overlays the list; target its confirm control.
        compose.onAllNodesWithText("卸载").onLast().performClick()
        compose.runOnIdle{assertEquals(key,removed)}
        compose.onNodeWithContentDescription("返回").performClick()
        compose.runOnIdle{assertEquals(1,back)}
    }

    @Test fun compactImportAndAppearancePreserveVisualAndTouchSizes(){
        val state=mutableStateOf(ThemeRuntimeState(initialized=true))
        val narrow=mutableStateOf(false)
        val enlarged=mutableStateOf(false)
        var chosen=0
        var densityPx=1f
        compose.setContent{
            val density=LocalDensity.current
            densityPx=density.density
            CompositionLocalProvider(LocalDensity provides Density(density.density,if(enlarged.value)2f else 1f)){
                MaterialTheme(colorScheme=if(enlarged.value)darkColorScheme()else lightColorScheme()){
                    Box(Modifier.width(if(narrow.value)320.dp else 390.dp)){
                        ThemeManagementContent(state.value,false,null,null,{}, {chosen++}, {}, {}, {}, {},
                            {mode->state.value=state.value.copy(appearanceMode=mode)})
                    }
                }
            }
        }
        fun bounds(tag:String,unmerged:Boolean=false)=compose.onNodeWithTag(tag,useUnmergedTree=unmerged)
            .assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val hit=bounds("theme-import-action")
        val visual=bounds("theme-import-visual",true)
        assertTrue("Import hit box is >=48dp",hit.height/densityPx>=47.9f&&hit.width/densityPx>=47.9f)
        assertTrue("Import uses compact natural width",visual.width/densityPx<200f)
        assertTrue("Import visual is compact",visual.height/densityPx in 31.9f..36.1f)
        compose.onNodeWithTag("theme-import-action").performClick()
        assertEquals(1,chosen)
        compose.onNodeWithTag("theme-mode-SYSTEM").assertIsSelected()
        val system=bounds("theme-mode-SYSTEM")
        val light=bounds("theme-mode-LIGHT")
        val dark=bounds("theme-mode-DARK")
        assertTrue(listOf(system,light,dark).all{it.height/densityPx>=47.9f&&it.width/densityPx>=47.9f})
        assertTrue(system.right<=light.left&&light.right<=dark.left)
        compose.onNodeWithTag("theme-mode-DARK").performClick().assertIsSelected()
        compose.onNodeWithTag("theme-mode-SYSTEM").assertIsNotSelected()
        compose.runOnIdle{narrow.value=true;enlarged.value=true}
        compose.onNodeWithTag("theme-import-action").performScrollTo().assertIsDisplayed().assertHasClickAction()
        compose.onNodeWithTag("theme-mode-SYSTEM").performScrollTo().assertIsDisplayed().assertHasClickAction()
        compose.onNodeWithTag("theme-mode-DARK").performScrollTo().assertIsDisplayed().assertIsSelected()
        compose.onNodeWithTag("theme-mode-LIGHT").performScrollTo().performClick().assertIsSelected()
        assertEquals(AppearanceMode.LIGHT,state.value.appearanceMode)
    }

    @Test fun pendingSelectionStaysOnManagementAndOtherSafeActionsRemainAvailable(){
        val a=ThemeKey("example.active",1);val b=ThemeKey("example.trial",1);val c=ThemeKey("example.other",1)
        fun manifest(k:ThemeKey,name:String)=ThemeManifest(1,1,"DTCG-2025.10",k.id,name,"test",1,"1.0.0",8,1,
            setOf("diary.dynamic.v1"),"global.json","home.json",null,null,"test-1",emptyList())
        // Pure presentation fixture; no package installation, trust bypass, or fake activation.
        val active=ThemeSnapshot(a,manifest(a,"已确认主题"),"","",null,null,null)
        val trial=ThemeSnapshot(b,manifest(b,"待验主题"),"","",null,null,null)
        val state=mutableStateOf(ThemeRuntimeState(activeSnapshot=active,pendingSnapshot=trial,pendingKey=b,
            initialized=true,installed=listOf(InstalledTheme(a,"已确认主题","1.0.0",true),
            InstalledTheme(b,"待验主题","1.0.0",true),InstalledTheme(c,"其他主题","1.0.0",true))))
        var back=0;var picked=0;var switched:ThemeKey?=null;var removed:ThemeKey?=null
        compose.setContent{MaterialTheme{
            ThemeManagementContent(state.value,false,null,null,{back++},{picked++},{},{},
                {key->switched=key},{key->removed=key},{mode->state.value=state.value.copy(appearanceMode=mode)})
        }}
        compose.onNodeWithTag("theme-pending-hint").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("theme-version-pending").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("待首页确认").assertExists()
        // Only the unrelated installed theme has a remove action.
        assertEquals(1,compose.onAllNodesWithText("卸载").fetchSemanticsNodes().size)
        compose.onNodeWithText("卸载").performScrollTo().performClick()
        compose.onNodeWithText("卸载这个主题版本？").assertExists()
        compose.onNodeWithText("取消").performClick()
        assertNull(removed)
        compose.onNodeWithTag("theme-import-action").performScrollTo().performClick()
        assertEquals(1,picked)
        compose.onNodeWithTag("theme-mode-DARK").performScrollTo().performClick().assertIsSelected()
        // The previous confirmed version can be chosen to cancel the trial.
        val rowMatcher=hasTestTag("theme-version-row") and hasAnyDescendant(hasText("已确认主题"))
        compose.onNode(rowMatcher).performScrollTo()
        compose.onNode(hasTestTag("theme-version-apply") and hasAnyAncestor(rowMatcher)).performClick()
        assertEquals(a,switched)
        compose.onNodeWithText("主题管理").assertIsDisplayed()
        assertEquals(0,back)
        compose.onNodeWithContentDescription("返回").performClick()
        assertEquals(1,back)
    }
    @Test fun mixedBatchOnlyExplicitlyPermittedUnverifiedIndexIsCommittedAndHardErrorsHaveNoControl(){
        val state=mutableStateOf(ThemeRuntimeState(initialized=true))
        fun manifest(name:String,id:String)=ThemeManifest(1,1,"DTCG-2025.10",id,name,"test",1,"1.0.0",8,1,
            setOf("diary.dynamic.v1"),"global.json","home.json",null,null,"test-1",emptyList())
        val batch=PreparedThemeBatch("mixed-risk",listOf(
            BatchThemeItem(0,manifest("官方包","example.official"),BatchThemeStatus.READY,verification=ThemeVerification.VERIFIED_OFFICIAL),
            BatchThemeItem(1,manifest("未验证甲","example.unverifiedA"),BatchThemeStatus.READY,verification=ThemeVerification.UNVERIFIED),
            BatchThemeItem(2,manifest("未验证乙","example.unverifiedB"),BatchThemeStatus.READY,verification=ThemeVerification.UNVERIFIED),
            BatchThemeItem(3,null,BatchThemeStatus.ERROR,"文件哈希错误","bad.jdtheme"),
            BatchThemeItem(4,manifest("测试包","example.test"),BatchThemeStatus.READY,verification=ThemeVerification.VERIFIED_TEST)))
        val prepared=mutableStateOf<PreparedThemeBatch?>(batch)
        var committed:Set<Int>?=null;var cancelled=0
        compose.setContent{MaterialTheme{
            ThemeManagementContent(state.value,false,prepared.value,null,{},{},
                {indices->committed=indices;prepared.value=null},{cancelled++;prepared.value=null},{},{},{})
        }}
        compose.onNodeWithTag("theme-unverified-risk").assertExists()
        compose.onNodeWithTag("theme-batch-permit-0").assertDoesNotExist()
        compose.onNodeWithTag("theme-batch-permit-3").assertDoesNotExist()
        compose.onNodeWithTag("theme-batch-permit-4").assertDoesNotExist()
        compose.onNodeWithTag("theme-batch-permit-1").performScrollTo().assertIsOff()
        compose.onNodeWithTag("theme-batch-permit-2").performScrollTo().assertIsOff().performClick().assertIsOn()
        compose.onNodeWithText("安装").assertIsEnabled().performClick()
        compose.runOnIdle{assertEquals(setOf(2),committed);assertEquals(0,cancelled)}
    }

    @Test fun unverifiedOnlyRequiresExplicitConsentAndCancellationDoesNotCarryPermission(){
        val key=ThemeKey("example.unverified",1)
        val state=mutableStateOf(ThemeRuntimeState(initialized=true))
        val manifest=ThemeManifest(1,1,"DTCG-2025.10",key.id,"未验证主题","test",1,"1.0.0",8,1,
            setOf("diary.dynamic.v1"),"global.json","home.json",null,null,"test-1",emptyList())
        val batch=PreparedThemeBatch("risk-only",listOf(
            BatchThemeItem(0,manifest,BatchThemeStatus.READY,verification=ThemeVerification.UNVERIFIED)))
        val prepared=mutableStateOf<PreparedThemeBatch?>(batch)
        var committed:Set<Int>?=null;var cancels=0
        compose.setContent{MaterialTheme{
            ThemeManagementContent(state.value,false,prepared.value,null,{},{prepared.value=batch},
                {indices->committed=indices;prepared.value=null
                    state.value=state.value.copy(installed=listOf(InstalledTheme(key,"未验证主题","1.0.0",true,verification=ThemeVerification.UNVERIFIED)))},
                {cancels++;prepared.value=null},{},{},{})
        }}
        compose.onNodeWithText("安装").assertIsNotEnabled()
        compose.onNodeWithTag("theme-batch-permit-0").performScrollTo().assertIsOff().performClick().assertIsOn()
        compose.onNodeWithText("安装").assertIsEnabled()
        compose.onNodeWithText("取消").performClick()
        compose.runOnIdle{assertNull(committed);assertEquals(1,cancels)}
        compose.onNodeWithTag("theme-import-action").performClick()
        compose.onNodeWithTag("theme-batch-permit-0").performScrollTo().assertIsOff()
        compose.onNodeWithText("安装").assertIsNotEnabled()
        compose.onNodeWithTag("theme-batch-permit-0").performClick()
        compose.onNodeWithText("安装").performClick()
        compose.runOnIdle{assertEquals(setOf(0),committed)}
        compose.onNodeWithText("1.0.0 · 未验证来源").performScrollTo().assertIsDisplayed()
    }

    @Test fun onlyReadingHasAvailableCancellationAction(){
        val reading=mutableStateOf(true)
        val busy=mutableStateOf(true)
        var cancelled=0
        compose.setContent{MaterialTheme{
            ThemeManagementContent(ThemeRuntimeState(initialized=true),busy.value,null,null,
                {},{},{},{},{},{},{},reading=reading.value,onCancelPreparation={cancelled++;reading.value=false;busy.value=false})
        }}
        compose.onNodeWithTag("theme-import-action").assertIsNotEnabled()
        compose.onNodeWithTag("theme-cancel-prepare").performScrollTo().assertIsEnabled().performClick()
        compose.runOnIdle{assertEquals(1,cancelled);busy.value=true}
        // Commits have the same busy indicator, but no cancellable provider read.
        compose.onNodeWithTag("theme-cancel-prepare").assertDoesNotExist()
        compose.onNodeWithTag("theme-import-action").assertIsNotEnabled()
    }

    @Test fun batchResultsAndInstalledSelectedRowsKeepDistinctVerificationLabels(){
        val official=ThemeKey("example.official",1)
        val testing=ThemeKey("example.testing",1)
        val unverified=ThemeKey("example.unverified",1)
        fun manifest(k:ThemeKey,name:String)=ThemeManifest(1,1,"DTCG-2025.10",k.id,name,"test",1,"1.0.0",8,1,
            setOf("diary.dynamic.v1"),"global.json","home.json",null,null,"test-1",emptyList())
        val o=manifest(official,"官方主题")
        val t=manifest(testing,"测试主题")
        val u=manifest(unverified,"未验证主题")
        val active=ThemeSnapshot(unverified,u,"","",null,null,null,verification=ThemeVerification.UNVERIFIED)
        val state=ThemeRuntimeState(activeSnapshot=active,initialized=true,installed=listOf(
            InstalledTheme(official,o.name,o.displayVersion,true,verification=ThemeVerification.VERIFIED_OFFICIAL),
            InstalledTheme(testing,t.name,t.displayVersion,true,verification=ThemeVerification.VERIFIED_TEST),
            InstalledTheme(unverified,u.name,u.displayVersion,true,verification=ThemeVerification.UNVERIFIED)))
        val results=listOf(
            BatchThemeItem(0,o,BatchThemeStatus.INSTALLED,verification=ThemeVerification.VERIFIED_OFFICIAL),
            BatchThemeItem(1,t,BatchThemeStatus.INSTALLED,verification=ThemeVerification.VERIFIED_TEST),
            BatchThemeItem(2,u,BatchThemeStatus.INSTALLED,verification=ThemeVerification.UNVERIFIED),
            BatchThemeItem(3,null,BatchThemeStatus.ERROR,"未授权安装未验证主题","denied.jdtheme"))
        compose.setContent{MaterialTheme{
            ThemeManagementContent(state,false,null,null,{},{},{},{},{},{},{},results)
        }}
        compose.onNodeWithTag("theme-batch-result-summary").assertTextContains("已安装 3 项",substring=true)
        compose.onNodeWithTag("theme-batch-result-0").assertTextContains("已验证官方",substring=true)
        compose.onNodeWithTag("theme-batch-result-1").assertTextContains("测试签名",substring=true)
        compose.onNodeWithTag("theme-batch-result-2").assertTextContains("未验证来源",substring=true)
        compose.onNodeWithTag("theme-batch-result-3").assertTextContains("未授权安装未验证主题",substring=true)
        val selectedRow=hasTestTag("theme-version-row") and hasAnyDescendant(hasText("未验证主题"))
        compose.onNode(selectedRow).performScrollTo().assertIsDisplayed()
        compose.onNode(hasTestTag("theme-version-detail") and hasAnyAncestor(selectedRow))
            .assertTextContains("未验证来源",substring=true)
        compose.onNode(hasTestTag("theme-version-current") and hasAnyAncestor(selectedRow)).assertExists()
    }


    @Test fun lazyCatalogNeverShowsUnverifiedEmptyListOrEnablesOperationsUntilReady(){
        val state=mutableStateOf(ThemeRuntimeState(initialized=true,
            installedCatalogStatus=ThemeCatalogStatus.NOT_LOADED))
        var chosen=0;var switched=0;var removed=0;var mode=0;var retried=0;var back=0
        compose.setContent { MaterialTheme {
            ThemeManagementContent(state.value,false,null,null,{back++},{chosen++},{},{},
                {switched++},{removed++},{mode++},onRetryCatalog={retried++})
        }}
        compose.onNodeWithTag("theme-catalog-loading").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("还没有安装的独立主题。").assertDoesNotExist()
        compose.onNodeWithTag("theme-import-action").performScrollTo().assertIsNotEnabled()
        compose.onNodeWithTag("theme-mode-DARK").performScrollTo().assertIsNotEnabled()
        compose.onNodeWithText("内置默认主题").assertDoesNotExist()
        compose.onNodeWithContentDescription("返回").performClick()
        compose.runOnIdle{
            assertEquals(1,back)
            assertEquals(0,chosen+switched+removed+mode)
            state.value=state.value.copy(installedCatalogStatus=ThemeCatalogStatus.LOADING)
        }
        compose.onNodeWithTag("theme-catalog-loading").assertExists()
        compose.onNodeWithText("还没有安装的独立主题。").assertDoesNotExist()
        compose.runOnIdle{state.value=state.value.copy(installedCatalogStatus=ThemeCatalogStatus.FAILED)}
        compose.onNodeWithTag("theme-catalog-failed").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("theme-catalog-retry").performScrollTo().performClick()
        compose.runOnIdle{assertEquals(1,retried);state.value=state.value.copy(installedCatalogStatus=ThemeCatalogStatus.READY)}
        compose.onNodeWithText("还没有安装的独立主题。").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("theme-import-action").performScrollTo().assertIsEnabled().performClick()
        compose.runOnIdle{assertEquals(1,chosen)}
    }
}
