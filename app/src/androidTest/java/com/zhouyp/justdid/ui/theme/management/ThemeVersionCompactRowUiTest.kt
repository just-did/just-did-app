package com.zhouyp.justdid.ui.theme.management

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.atomic.AtomicInteger

@RunWith(AndroidJUnit4::class)
class ThemeVersionCompactRowUiTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun compactControlsAreReadableAndReachableAt390And320WithLargeFont() {
        val narrow = mutableStateOf(false)
        val large = mutableStateOf(false)
        val active = mutableStateOf(false)
        val compatible = mutableStateOf(true)
        val applied = AtomicInteger()
        val removed = AtomicInteger()
        val longName = "很长的已安装主题名称与完整诊断"
        val longDetail = "2026.12.29.123 · 这个主题版本不兼容当前应用，请更新主题"
        var densityPx = 1f
        compose.setContent {
            val density = LocalDensity.current
            densityPx = density.density
            CompositionLocalProvider(LocalDensity provides Density(density.density, if (large.value) 2f else 1f)) {
                MaterialTheme {
                    Box(Modifier.width(if(narrow.value) 320.dp else 390.dp)) {
                        ThemeVersionCompactRow(
                            if(large.value) longName else "纸页风格",
                            if(large.value) longDetail else "1.0.0",
                            active.value, compatible.value, { applied.incrementAndGet() },
                            if(active.value) null else { { removed.incrementAndGet(); Unit } }
                        )
                    }
                }
            }
        }
        fun bounds(tag:String)=compose.onNodeWithTag(tag).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val row = bounds("theme-version-row")
        val name = bounds("theme-version-name")
        val apply = bounds("theme-version-apply")
        val remove = bounds("theme-version-remove")
        assertTrue("Normal short row should be <=70dp",row.height/densityPx<=70f)
        assertTrue("Normal left labels/right actions must not overlap",name.right<=apply.left)
        assertTrue("Both buttons must be at least 48dp tall",apply.height/densityPx>=47.9f&&remove.height/densityPx>=47.9f)
        assertTrue("Both buttons must be at least 48dp wide",apply.width/densityPx>=47.9f&&remove.width/densityPx>=47.9f)
        val applyVisual=compose.onNodeWithTag("theme-version-apply-visual",useUnmergedTree=true).fetchSemanticsNode().boundsInRoot
        val removeVisual=compose.onNodeWithTag("theme-version-remove-visual",useUnmergedTree=true).fetchSemanticsNode().boundsInRoot
        assertTrue("Compact visual button must remain 32-36dp",applyVisual.height/densityPx in 31.9f..36.1f&&removeVisual.height/densityPx in 31.9f..36.1f)
        assertTrue("Click regions must not overlap",apply.right<=remove.left)
        compose.onNodeWithTag("theme-version-apply").performClick()
        compose.onNodeWithTag("theme-version-remove").performClick()
        assertEquals(1,applied.get()); assertEquals(1,removed.get())

        compose.runOnIdle { narrow.value=true; large.value=true; compatible.value=false }
        compose.onNodeWithText(longName).assertIsDisplayed()
        compose.onNodeWithText(longDetail).assertIsDisplayed()
        val bigName=bounds("theme-version-name")
        val bigDetail=bounds("theme-version-detail")
        val bigApply=bounds("theme-version-apply")
        val bigRemove=bounds("theme-version-remove")
        assertTrue(bigName.bottom<=bigDetail.top && bigDetail.bottom<=bigApply.top && bigApply.bottom<=bigRemove.top)
        compose.onNodeWithTag("theme-version-apply").assertIsNotEnabled()
        compose.onNodeWithTag("theme-version-remove").assertHasClickAction().performClick()
        assertEquals(2,removed.get())
        assertEquals(1,applied.get())

        compose.runOnIdle { active.value=true }
        compose.onNodeWithTag("theme-version-current").assertIsDisplayed()
        compose.onNodeWithTag("theme-version-apply").assertDoesNotExist()
        compose.onNodeWithTag("theme-version-remove").assertDoesNotExist()
    }
}