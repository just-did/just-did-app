package com.zhouyp.justdid.ui.theme

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.compose.ui.graphics.toArgb
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ThemeAppearancePreparationIntegrationTest {
    private val context get()=InstrumentationRegistry.getInstrumentation().targetContext
    @Test fun actualPreparationReusesStrictDocumentsAcrossAppearancesWhileFullAuditChecksBoth(){
        val snapshot=BuiltInTheme.load(context)
        val documents=snapshot.documents
        val resolver=DtcgResolver()
        val validator=ThemeRuntimeValidator(resolver,context)
        validator.validate(snapshot)
        val light=prepareCurrentTheme(snapshot,false,resolver,context)
        val dark=prepareCurrentTheme(snapshot,true,resolver,context)
        assertSame(documents,snapshot.documents)
        assertSame(documents.home,light.home.document)
        assertSame(documents.home,dark.home.document)
        assertSame(documents.dayHeader,light.day.document)
        assertSame(documents.dayHeader,dark.day.document)
        assertSame(documents.entry,light.entry.document)
        assertSame(documents.entry,dark.entry.document)
        assertEquals(light.home.refs,dark.home.refs)
        assertEquals(light.entry.refs,dark.entry.refs)
        assertNotEquals(light.resolved.colors.background.toArgb(),dark.resolved.colors.background.toArgb())
        assertTrue(dark.dark);assertFalse(light.dark)

        // The rejected variant is structurally valid JSON, but lacks a mandatory palette role.
        // Current-mode assembly of an already authenticated light mode does not construct dark.
        // The complete install/selection audit still rejects this exact package, as does
        // actual dark-mode preparation. No prior receipt is manufactured from this fixture.
        val altered=documents.global.copyRoot().asJsonObject
        altered.getAsJsonObject("color").getAsJsonObject("dark").remove("onBackground")
        val invalid=snapshot.copy(globalJson=altered.toString())
        assertNotSame(documents,invalid.documents)
        assertEquals(light.resolved.colors.background.toArgb(),prepareCurrentTheme(invalid,false,resolver,context).resolved.colors.background.toArgb())
        assertTrue(runCatching{prepareCurrentTheme(invalid,true,resolver,context)}.isFailure)
        assertTrue(runCatching{validator.validate(invalid)}.isFailure)
        assertEquals(dark.resolved.colors.background.toArgb(),prepareCurrentTheme(snapshot,true,resolver,context).resolved.colors.background.toArgb())
    }
}
