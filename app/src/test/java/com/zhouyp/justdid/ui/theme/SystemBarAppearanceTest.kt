package com.zhouyp.justdid.ui.theme

import androidx.compose.ui.graphics.toArgb
import com.zhouyp.justdid.domain.theme.AppearanceMode
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SystemBarAppearanceTest {
    @Test fun effectiveAppearanceTracksSystemAndExplicitOverrides() {
        assertFalse(effectiveDarkAppearance(AppearanceMode.SYSTEM,false))
        assertTrue(effectiveDarkAppearance(AppearanceMode.SYSTEM,true))
        assertFalse(effectiveDarkAppearance(AppearanceMode.LIGHT,true))
        assertTrue(effectiveDarkAppearance(AppearanceMode.DARK,false))
    }

    @Test fun actualResolvedAndFallbackBackgroundsChooseReadableIcons() {
        assertTrue(prefersDarkSystemBarIcons(LightJournal.background.toArgb()))
        assertFalse(prefersDarkSystemBarIcons(DarkJournal.background.toArgb()))
        // Actual background contrast wins even for custom modes with different hues.
        assertTrue(prefersDarkSystemBarIcons(0xFFF6F6F6.toInt()))
        assertFalse(prefersDarkSystemBarIcons(0xFF172637.toInt()))
        assertTrue(prefersDarkSystemBarIcons(0xFFFFFFFF.toInt()))
        assertFalse(prefersDarkSystemBarIcons(0xFF000000.toInt()))
    }
}
