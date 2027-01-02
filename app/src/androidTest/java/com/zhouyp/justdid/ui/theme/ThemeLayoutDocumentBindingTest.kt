package com.zhouyp.justdid.ui.theme

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.zhouyp.justdid.data.theme.ThemeJsonDocument
import com.zhouyp.justdid.ui.home.HomeStyle
import com.yandex.div2.DivVariable
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@OptIn(com.yandex.div.data.DivModelInternalApi::class)
@RunWith(AndroidJUnit4::class)
class ThemeLayoutDocumentBindingTest {
    @Test fun androidJsonConversionPreservesPrimitiveTypesAndIndependentTrees(){
        val raw="""{"i":12,"long":2147483648,"decimal":0.25,"exponent":1e2,"literal":"@{jd_entry_text}","flag":true,"nil":null,"nested":[{"text":"first"},null]}"""
        val document=ThemeJsonDocument.parse(raw)
        val old=JSONObject(raw)
        val converted=ThemeLayout.toDivJson(document.copyRoot()) as JSONObject
        for(key in listOf("i","long","decimal","exponent","literal","flag","nil")){
            assertEquals(key,old.get(key),converted.get(key))
        }
        converted.put("literal","rewritten")
        converted.getJSONArray("nested").getJSONObject(0).put("text","modified")
        val second=ThemeLayout.toDivJson(document.copyRoot()) as JSONObject
        assertEquals("@{jd_entry_text}",second.getString("literal"))
        assertEquals("first",second.getJSONArray("nested").getJSONObject(0).getString("text"))
        assertTrue(second.getJSONArray("nested").isNull(1))
    }

    @Test fun sameCheckedDocumentProducesIndependentRealDivKitCardsWithoutEntryCache(){
        val ctx=InstrumentationRegistry.getInstrumentation().targetContext
        val raw=ctx.assets.open("themes/legacy-v1/diary/entry.json").bufferedReader().use{it.readText()}
        val doc=ThemeJsonDocument.parse(raw)
        val layout=ThemeLayout.check(doc,LayoutScope.ENTRY,null)
        val base=HomeStyle().bindings()+mapOf("jd_entry_time" to "13:45","jd_entry_status" to "",
            "jd_entry_source" to "REPORT","jd_is_continuation" to false)
        val first=ThemeLayout.makeData(layout,base+("jd_entry_text" to "Literal @{jd_day_title}"),"one",null)
        val second=ThemeLayout.makeData(layout,base+("jd_entry_text" to "Two"),"two",null)
        fun text(data:com.yandex.div2.DivData)=data.variables!!.filterIsInstance<DivVariable.Str>()
            .single{it.value.name=="jd_entry_text"}.value.value.rawValue
        assertEquals("Literal @{jd_day_title}",text(first))
        assertEquals("Two",text(second))
        assertNotEquals(first.logId,second.logId)
        assertTrue(first.parsingErrors.isNullOrEmpty())
        assertTrue(second.parsingErrors.isNullOrEmpty())
    }
}
