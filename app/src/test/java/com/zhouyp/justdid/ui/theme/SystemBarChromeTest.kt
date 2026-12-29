package com.zhouyp.justdid.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import com.zhouyp.justdid.ui.home.HomeSlotVisual
import org.junit.Assert.*
import org.junit.Test

class SystemBarChromeTest {
    private fun slot(background:Int?=null,gradient:List<Int> = emptyList(),angle:Int=0)=
        HomeSlotVisual(background?.let{mapOf("background" to it)}?:emptyMap(),
            mapOf("gradient_angle" to angle),emptyMap(),emptyMap(),gradient,emptyList(),null,null,null)

    @Test fun matchingSolidAndHorizontalGradientPreserveEdgeColors(){
        val dark=Color(0xff173d35)
        val light=Color(0xfff4ead6)
        assertEquals(listOf(dark),slotBarSamples(slot(dark.toArgb()),light,390f,56f,true))
        assertEquals(listOf(light),slotBarSamples(slot(),light,390f,56f,false))
        val start=Color(0xff214b76);val middle=Color(0xff30588a);val end=Color(0xff386b9a)
        val samples=slotBarSamples(slot(gradient=listOf(start.toArgb(),middle.toArgb(),end.toArgb())),
            light,390f,56f,true)
        assertEquals(start.toArgb(),samples.first().toArgb())
        assertEquals(middle.toArgb(),samples[4].toArgb())
        assertEquals(end.toArgb(),samples.last().toArgb())
    }

    @Test fun gradientEdgesFollowVerticalDirectionAndSeparateIconRoles(){
        val dark=Color(0xff102840);val light=Color(0xfff1f5f7)
        val style=slot(gradient=listOf(dark.toArgb(),light.toArgb()),angle=90)
        val top=protectedBarEdge(slotBarSamples(style,Color.Gray,390f,56f,true))
        val bottom=protectedBarEdge(slotBarSamples(style,Color.Gray,390f,68f,false))
        assertEquals(dark.toArgb(),top.colors[4].toArgb())
        assertEquals(light.toArgb(),bottom.colors[4].toArgb())
        assertFalse(top.darkIcons);assertTrue(bottom.darkIcons)
        val native=resolveSystemBarPalette(null,light,dark,390f)
        assertEquals(native.top,native.bottom)
        assertTrue(native.top.darkIcons)
    }

    @Test fun extremeGradientGetsOpaqueProtectionForAllIconColors(){
        val edge=protectedBarEdge(listOf(Color.Black,Color(0xff808080),Color.White))
        val icon=if(edge.darkIcons)Color.Black else Color.White
        val l=icon.luminance()
        assertTrue(edge.colors.all{
            val b=it.luminance()
            it.alpha==1f && (maxOf(l,b)+.05f)/(minOf(l,b)+.05f)>=4.5f
        })
    }
}