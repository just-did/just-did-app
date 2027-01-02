package com.zhouyp.justdid.ui.theme

import com.google.gson.JsonPrimitive
import com.zhouyp.justdid.data.theme.ThemeJsonDocument
import org.junit.Assert.*
import org.junit.Test

class ThemeLayoutDocumentTest {
    private val colors="""{"jd_local_day_today_bg":{"light":"#FFFFFF","dark":"not-a-color"},"jd_local_day_today_fg":{"light":"#111111","dark":"#FFFFFF"}}"""
    private fun home(palette:String)=ThemeJsonDocument.parse("""{"jd_style":{"colors":$palette},"card":{"log_id":"fixture","states":[{"state_id":0,"div":{"type":"container","orientation":"vertical","width":{"type":"match_parent"},"height":{"type":"match_parent"},"items":[{"type":"custom","custom_type":"justdid.topbar","width":{"type":"match_parent"},"height":{"type":"wrap_content"}},{"type":"custom","custom_type":"justdid.feed","width":{"type":"match_parent"},"height":{"type":"match_parent"}},{"type":"custom","custom_type":"justdid.composer","width":{"type":"match_parent"},"height":{"type":"wrap_content"}}]}}]}}""")

    @Test fun currentModeOnlyStillChecksDeclarationAndFullAuditRejectsInvalidOtherMode(){
        val doc=home(colors)
        val local=ThemeLayout.localColors(doc,false,auditBothValues=false)
        assertEquals("#FFFFFF",local.getValue("jd_local_day_today_bg"))
        assertEquals(local.keys,ThemeLayout.declaredLocalColorKeys(doc))
        val checked=ThemeLayout.check(doc,LayoutScope.HOME,null,true,local.keys,auditBothLocalColors=false)
        assertSame(doc,checked.document)
        assertTrue(runCatching{ThemeLayout.localColors(doc,true,auditBothValues=false)}.isFailure)
        assertTrue(runCatching{ThemeLayout.localColors(doc,false)}.isFailure)
        assertTrue(runCatching{ThemeLayout.check(doc,LayoutScope.HOME,null,true,local.keys)}.isFailure)
    }

    @Test fun currentModeStillRequiresCompletePairsAndRejectsSelectedContrast(){
        val incomplete=home("""{"jd_local_demo":{"light":"#FFFFFF"}}""")
        assertTrue(runCatching{ThemeLayout.declaredLocalColorKeys(incomplete)}.isFailure)
        val missingForeground=home("""{"jd_local_day_today_bg":{"light":"#FFFFFF","dark":"#000000"}}""")
        assertTrue(runCatching{ThemeLayout.localColors(missingForeground,false,false)}.isFailure)
        val low=home(colors.replace("#111111","#FFFFFF"))
        assertTrue(runCatching{ThemeLayout.localColors(low,false,false)}.isFailure)
    }

    @Test fun modifyingACopyCannotChangeCheckedLayoutOrOriginalDocument(){
        val doc=home(colors.replace("not-a-color","#000000"))
        val local=ThemeLayout.localColors(doc,false)
        val checked=ThemeLayout.check(doc,LayoutScope.HOME,null,true,local.keys)
        val modified=doc.copyRoot().asJsonObject
        modified.getAsJsonObject("card").add("log_id",JsonPrimitive("mutated"))
        modified.getAsJsonObject("jd_style").remove("colors")
        assertEquals("fixture",checked.document.copyRoot().asJsonObject.getAsJsonObject("card").get("log_id").asString)
        assertEquals(local,ThemeLayout.localColors(checked.document,false))
    }
}
