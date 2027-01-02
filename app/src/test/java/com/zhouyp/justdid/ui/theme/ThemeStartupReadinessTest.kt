package com.zhouyp.justdid.ui.theme

import com.zhouyp.justdid.domain.theme.ThemeKey
import org.junit.Assert.*
import org.junit.Test

class ThemeStartupReadinessTest {
    private val external=ThemeKey("justdid.scifi",2)

    @Test fun loadingPreferencesCannotAdmitEvenAnOldPreparedBuiltin() {
        assertEquals(ThemeStartupReadiness.LOADING,
            themeStartupReadiness(false,ThemeKey.Builtin,false,true,false))
    }

    @Test fun realPreparedSelectionAdmitsBothBuiltinAndExternal() {
        for(key in listOf(ThemeKey.Builtin,external)){
            assertEquals(ThemeStartupReadiness.LOADING,themeStartupReadiness(true,key,false,false,false))
            assertEquals(ThemeStartupReadiness.PREPARED,themeStartupReadiness(true,key,false,true,false))
        }
    }

    @Test fun staleResultCannotMatchNewKeyAppearanceOrRevision() {
        val previous=ThemePreparation(ThemeKey.Builtin,false,1,Result.failure(IllegalStateException("fixture")))
        assertNull(matchingPreparation(previous,null,false,1))
        assertNull(matchingPreparation(previous,external,false,1))
        assertNull(matchingPreparation(previous,ThemeKey.Builtin,true,1))
        assertNull(matchingPreparation(previous,ThemeKey.Builtin,false,2))
        assertSame(previous,matchingPreparation(previous,ThemeKey.Builtin,false,1))
    }

    @Test fun externalFailureWaitsForActualManagerFallback() {
        assertEquals(ThemeStartupReadiness.LOADING,themeStartupReadiness(true,external,false,false,true))
        assertEquals(ThemeStartupReadiness.LOADING,themeStartupReadiness(true,ThemeKey.Builtin,false,false,false))
        assertEquals(ThemeStartupReadiness.PREPARED,themeStartupReadiness(true,ThemeKey.Builtin,false,true,false))
    }

    @Test fun confirmedBuiltinFailureIsTerminalButFailedPendingTrialIsNot() {
        assertEquals(ThemeStartupReadiness.LOADING,themeStartupReadiness(true,ThemeKey.Builtin,true,false,true))
        assertEquals(ThemeStartupReadiness.NATIVE_FALLBACK,
            themeStartupReadiness(true,ThemeKey.Builtin,false,false,true))
    }

    @Test fun preparedPendingSelectionMayCreateNavigationButStillNeedsHomeAdmission() {
        assertEquals(ThemeStartupReadiness.PREPARED,themeStartupReadiness(true,external,true,true,false))
    }
}
