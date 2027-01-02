package com.zhouyp.justdid.ui.theme

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography as MaterialTypography
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.sp
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NativePageTypographyScopeTest {
    @get:Rule val compose=createComposeRule()
    private fun textLayout(tag:String):TextLayoutResult {
        val layouts=mutableListOf<TextLayoutResult>()
        compose.onNodeWithTag(tag).assertIsDisplayed()
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult){assertTrue(it(layouts))}
        return layouts.single()
    }

    @Test fun materialDialogTitleUsesNativePageTitleMetrics(){
        compose.setContent {
            MaterialTheme(typography=MaterialTypography(headlineSmall=TextStyle(
                fontSize=30.sp,lineHeight=40.sp,fontFamily=FontFamily.Monospace))){
                NativePageTypographyScope {
                    AlertDialog(onDismissRequest={},confirmButton={},title={
                        Text("Dialog",Modifier.testTag("dialog-title"))
                    })
                }
            }
        }
        val actual=textLayout("dialog-title").layoutInput.style
        assertEquals(22.sp,actual.fontSize)
        assertEquals(28.sp,actual.lineHeight)
        assertEquals(FontFamily.Monospace,actual.fontFamily)
    }

    @Test fun actualNativeTextUsesFixedMetricsAndPreservesThemeAndHomeAtLargeSystemFontScale(){
        var dark by mutableStateOf(false)
        var scale by mutableStateOf(1f)
        var inheritedColors:androidx.compose.material3.ColorScheme?=null
        val shapes=Shapes()
        var nativeColors:androidx.compose.material3.ColorScheme?=null
        var nativeShapes:Shapes?=null
        var expectedTokens:ResolvedJustDidTokens?=null
        var nativeTokens:ResolvedJustDidTokens?=null
        compose.setContent {
            val density=LocalDensity.current
            val family=if(dark)FontFamily.Monospace else FontFamily.Serif
            val size=if(dark)19.sp else 12.sp
            val theme=MaterialTypography(titleSmall=TextStyle(fontSize=size,lineHeight=(size.value*2).sp,
                fontFamily=family,fontWeight=FontWeight.Bold,letterSpacing=.2f.sp),
                bodyLarge=TextStyle(fontSize=size,lineHeight=(size.value*2).sp,fontFamily=family,letterSpacing=.4f.sp))
            val colors=if(dark)darkColorScheme(primary=Color(0xFFAAEEFF))else lightColorScheme(primary=Color(0xFF125588))
            val customSuccess=if(dark)0xffe6c45f.toInt() else 0xff226688.toInt()
            val customOnSuccess=if(dark)0xff000000.toInt() else 0xffffffff.toInt()
            val tokens=remember(colors,customSuccess,customOnSuccess){resolveJustDidTokens(colors,
                mapOf("success" to customSuccess,"onSuccess" to customOnSuccess))}
            CompositionLocalProvider(LocalDensity provides Density(density.density,scale),LocalJustDidTokens provides tokens){
                MaterialTheme(colorScheme=colors,typography=theme,shapes=shapes){
                    // Two siblings emulate the route boundary: leaving the native scope
                    // must retain the original theme typography, including home labels.
                    Column {
                        Text("Home",Modifier.testTag("home-title"),style=MaterialTheme.typography.titleSmall)
                        NativePageTypographyScope {
                            val currentColors=MaterialTheme.colorScheme
                            val currentShapes=MaterialTheme.shapes
                            val currentTokens=LocalJustDidTokens.current
                            SideEffect{
                                nativeColors=currentColors
                                nativeShapes=currentShapes
                                nativeTokens=currentTokens
                            }
                            Text("Native",Modifier.testTag("native-title"),style=MaterialTheme.typography.titleSmall)
                            Text("Body",Modifier.testTag("native-body"))
                        }
                        Text("Home again",Modifier.testTag("home-after"),style=MaterialTheme.typography.titleSmall)
                    }
                    // Ordinary variable assignment avoids modifying any theme state.
                    SideEffect{inheritedColors=colors;expectedTokens=tokens}
                }
            }
        }
        // Theme switch and accessibility text scaling are both presentation-only;
        // the fontScale is injected into this isolated Compose fixture, not device settings.
        for(mode in listOf(false,true))for(fontScale in listOf(1f,2f)){
            compose.runOnIdle{dark=mode;scale=fontScale}
            compose.waitForIdle()
            val home=textLayout("home-title").layoutInput
            val homeAfter=textLayout("home-after").layoutInput
            val native=textLayout("native-title").layoutInput
            val body=textLayout("native-body").layoutInput
            assertEquals(if(mode)19.sp else 12.sp,home.style.fontSize)
            assertEquals(home.style.fontSize,homeAfter.style.fontSize)
            assertEquals(16.sp,native.style.fontSize)
            assertEquals(24.sp,native.style.lineHeight)
            assertEquals(home.style.fontFamily,native.style.fontFamily)
            assertEquals(home.style.fontWeight,native.style.fontWeight)
            assertEquals(home.style.letterSpacing,native.style.letterSpacing)
            assertEquals(16.sp,body.style.fontSize)
            assertEquals(fontScale,native.density.fontScale,0.001f)
            assertEquals(inheritedColors?.primary,nativeColors?.primary)
            assertEquals(inheritedColors?.background,nativeColors?.background)
            assertEquals(inheritedColors?.surface,nativeColors?.surface)
            assertEquals(inheritedColors?.onSurface,nativeColors?.onSurface)
            assertEquals(shapes,nativeShapes)
            assertNotNull(nativeTokens)
            assertEquals(expectedTokens,nativeTokens)
            assertEquals(if(mode)Color(0xFFE6C45F) else Color(0xFF226688),nativeTokens?.success)
            assertEquals(if(mode)Color.Black else Color.White,nativeTokens?.onSuccess)
        }
    }
}
