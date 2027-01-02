package com.zhouyp.justdid.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.zhouyp.justdid.data.theme.ThemeJsonDocument
import org.junit.Assert.*
import org.junit.Test

class JustDidSemanticTokensTest {
    private val resolver=DtcgResolver()
    private fun token(rgb:Int):JsonObject=JsonObject().apply{
        addProperty("\$type","color")
        add("\$value",JsonObject().apply{
            addProperty("colorSpace","srgb")
            add("components",JsonArray().apply{
                add((rgb shr 16 and 255)/255.0);add((rgb shr 8 and 255)/255.0);add((rgb and 255)/255.0)
            })
        })
    }
    private fun mode(dark:Boolean):JsonObject=JsonObject().apply{
        val fg=if(dark)0xf0f4f8 else 0x172637
        val bg=if(dark)0x101820 else 0xf2f5fa
        val surface=if(dark)0x192635 else 0xffffff
        val primary=if(dark)0xaacfff else 0x24558f
        val onPrimary=if(dark)0x132d47 else 0xffffff
        mapOf("background" to bg,"onBackground" to fg,"surface" to surface,"onSurface" to fg,
            "primary" to primary,"onPrimary" to onPrimary,"error" to if(dark)0xffb4aa else 0xb3261e,
            "onError" to if(dark)0x340001 else 0xffffff).forEach{(k,v)->add(k,token(v))}
    }
    private fun json(light:JsonObject=mode(false),dark:JsonObject=mode(true))=JsonObject().apply{
        add("color",JsonObject().apply{addProperty("\$type","color");add("light",light);add("dark",dark)})
    }.toString()
    private fun ratio(a:Color,b:Color)=resolver.contrast(a.toArgb(),b.toArgb())
    private fun assertReadable(theme:ResolvedTheme){
        val t=theme.tokens
        listOf(t.success to t.onSuccess,t.warning to t.onWarning,t.pending to t.onPending,
            t.successForeground to theme.colors.surface,t.warningForeground to theme.colors.surface,
            t.pendingForeground to theme.colors.surface,t.link to theme.colors.surface).forEach{(a,b)->
                assertTrue("Unsafe semantic pair: $a / $b",ratio(a,b)>=4.5)
            }
        assertTrue(ratio(t.focus,theme.colors.surface)>=3.0)
        assertEquals(theme.colors.tertiary,t.pending)
        assertEquals(theme.colors.scrim,t.scrim)
    }
    @Test fun legacyOnlyPaletteResolvesBothModesWithoutChangingMaterialCore(){
        val light=resolver.resolve(json(),false)
        val dark=resolver.resolve(json(),true)
        assertReadable(light);assertReadable(dark)
        assertEquals(0xff24558f.toInt(),light.colors.primary.toArgb())
        assertEquals(0xffaacfff.toInt(),dark.colors.primary.toArgb())
        assertNotEquals(light.tokens.success.toArgb(),dark.tokens.success.toArgb())
        assertNotEquals(light.tokens.warning.toArgb(),dark.tokens.warning.toArgb())
    }
    @Test fun incompleteOrLowContrastOptionalPairRejectedForEitherMode(){
        val light=mode(false).apply{add("success",token(0x224c34))}
        assertTrue(runCatching{resolver.resolve(json(light),true)}.isFailure)
        light.add("onSuccess",token(0x224c34))
        assertTrue(runCatching{resolver.resolve(json(light),false)}.isFailure)
        val dark=mode(true).apply{add("pending",token(0xffee22))}
        assertTrue(runCatching{resolver.resolve(json(mode(false),dark),false)}.isFailure)
    }
    @Test fun declaredPairIsPreservedButStatusForegroundAndLinksUseActualSurfaceContrast(){
        val theme=resolver.resolve(json(mode(false).apply{
            add("success",token(0xf0f5e8));add("onSuccess",token(0x12351c))
            add("warning",token(0xffcd80));add("onWarning",token(0x342203))
            add("pending",token(0x8c421a));add("onPending",token(0xffffff))
            add("focus",token(0xffffff));add("link",token(0xffffff));add("scrim",token(0x302020))
        }),false)
        assertReadable(theme)
        assertEquals(0xfff0f5e8.toInt(),theme.tokens.success.toArgb())
        assertEquals(0xff12351c.toInt(),theme.tokens.onSuccess.toArgb())
        assertNotEquals(theme.tokens.success,theme.tokens.successForeground)
        assertEquals(0xff8c421a.toInt(),theme.tokens.pending.toArgb())
        assertEquals(0xff302020.toInt(),theme.colors.scrim.toArgb())
        assertNotEquals(Color.White,theme.tokens.focus)
        assertNotEquals(Color.White,theme.tokens.link)
    }
    @Test fun currentAppearanceDoesNotResolveInactivePaletteButFullAuditStillRejectsIt(){
        val valid=ThemeJsonDocument.parse(json())
        val (light,dark)=resolver.resolveBoth(valid)
        fun same(expected:ResolvedTheme,actual:ResolvedTheme){
            assertEquals(expected.colors.background.toArgb(),actual.colors.background.toArgb())
            assertEquals(expected.colors.primary.toArgb(),actual.colors.primary.toArgb())
            assertEquals(expected.tokens,actual.tokens)
            assertEquals(expected.typography.bodyMedium,actual.typography.bodyMedium)
        }
        same(light,resolver.resolveCurrent(valid,false))
        same(dark,resolver.resolveCurrent(valid,true))
        val invalidNight=mode(true).apply{add("pending",token(0xffee22))}
        val doc=ThemeJsonDocument.parse(json(mode(false),invalidNight))
        same(light,resolver.resolveCurrent(doc,false))
        assertTrue(runCatching{resolver.resolveCurrent(doc,true)}.isFailure)
        assertTrue(runCatching{resolver.resolveBoth(doc)}.isFailure)
    }

}