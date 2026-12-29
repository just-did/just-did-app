package com.zhouyp.justdid.ui.theme

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.zhouyp.justdid.ui.home.HomeStyle
import com.yandex.div2.DivVariable
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@OptIn(com.yandex.div.data.DivModelInternalApi::class)
@RunWith(AndroidJUnit4::class)
class ThemeRuntimeBindingTest {
    private val context get()=InstrumentationRegistry.getInstrumentation().targetContext
    private fun asset(name:String)=context.assets.open((if(name.startsWith("diary/"))"themes/legacy-v1/" else "themes/builtin-v1/")+name).bufferedReader().use{it.readText()}
    private val binding=mapOf("jd_entry_time" to "13:45","jd_entry_text" to "第一段\n@{jd_day_title} 不是表达式；\"引号\" <b>普通内容</b>\nsecond line","jd_entry_status" to "未同步","jd_entry_source" to "STAGING","jd_is_continuation" to false)
    @Test fun typedConstantPreservesLiteralTextAndIsolatesCards(){
        val layout=ThemeLayout.check(asset("diary/entry.json"),LayoutScope.ENTRY,null)
        val base=ThemeLayout.preparseEntry(layout,null)
        val first=ThemeLayout.makeData(layout,HomeStyle().bindings()+binding,"row1",null,entryBase=base)
        val second=ThemeLayout.makeData(layout,HomeStyle().bindings()+binding+("jd_entry_text" to "another row"),"row2",null,entryBase=base)
        fun body(d:com.yandex.div2.DivData)=d.variables!!.filterIsInstance<DivVariable.Str>().single{it.value.name=="jd_entry_text"}.value.value.rawValue
        assertEquals(binding["jd_entry_text"],body(first))
        assertEquals("another row",body(second))
        assertNotEquals(first.logId,second.logId)
        assertEquals("jd_33b8a4c2584fc9f1b6dbf8da314e807cbc29efeb5b73376d1d4196f9cb25dffe",first.logId)
        assertEquals("jd_83f5ad7834a9f5c5fb86daa9d68e9bcd0f457148d19a7a958d608a28c4c214f0",second.logId)
        assertTrue(first.parsingErrors.isNullOrEmpty())
        assertTrue(second.parsingErrors.isNullOrEmpty())
    }
    @Test fun rejectsCrossScopeAndArbitraryExpression(){
        val json=asset("diary/entry.json")
        for(replacement in listOf("@{jd_day_title}","@{getStringFromDict(secret)}","prefix @{jd_entry_text}")) {
            val attempt=runCatching{ThemeLayout.check(json.replace("@{jd_entry_text}",replacement),LayoutScope.ENTRY,null)}
            assertTrue("must reject by layout validation "+replacement,attempt.exceptionOrNull() is IllegalArgumentException)
        }
    }
    @Test fun rejectsThemeDeclaredVariablesAndExternalActions(){
        val json=asset("diary/day-header.json")
        assertTrue(runCatching{ThemeLayout.check(json.replace("\"typed\":","\"url\":\"https://example.com\", \"typed\":"),LayoutScope.DAY,null)}.exceptionOrNull() is IllegalArgumentException)
        val home=asset("home.json")
        val bad=home.replace("\"states\":","\"variables\": [], \"states\":")
        assertTrue(runCatching{ThemeLayout.check(bad,LayoutScope.HOME,null,true,ThemeLayout.localColors(home,false).keys)}.exceptionOrNull() is IllegalArgumentException)
        assertTrue(runCatching{ThemeLayout.check(home.replace("justdid.composer","justdid.feed"),LayoutScope.HOME,null,true,ThemeLayout.localColors(home,false).keys)}.exceptionOrNull() is IllegalArgumentException)
    }
}
