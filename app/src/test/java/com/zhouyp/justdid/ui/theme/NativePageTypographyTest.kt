package com.zhouyp.justdid.ui.theme

import androidx.compose.material3.Typography as MaterialTypography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import org.junit.Assert.*
import org.junit.Test

class NativePageTypographyTest {
    private fun roles(t:MaterialTypography)=listOf(t.titleLarge,t.titleMedium,t.titleSmall,
        t.bodyLarge,t.bodyMedium,t.bodySmall,t.labelLarge,t.labelMedium,t.labelSmall)

    private val metrics=listOf(22 to 28,16 to 24,16 to 24,16 to 24,16 to 24,
        12 to 16,14 to 20,12 to 16,11 to 16)

    private fun source(family:FontFamily,weight:FontWeight,size:Int):MaterialTypography {
        fun style(offset:Int)=TextStyle(fontFamily=family,fontWeight=weight,fontSize=(size+offset).sp,
            lineHeight=((size+offset)*2).sp,letterSpacing=(0.2f+offset*0.1f).sp)
        return MaterialTypography(titleLarge=style(0),titleMedium=style(1),titleSmall=style(2),
            bodyLarge=style(3),bodyMedium=style(4),bodySmall=style(5),labelLarge=style(6),
            labelMedium=style(7),labelSmall=style(8),headlineSmall=style(9),displaySmall=style(10))
    }

    @Test fun allNineRolesHaveIdenticalMetricsAcrossDifferentThemesButKeepOriginalStyles(){
        val themes=listOf(source(FontFamily.Serif,FontWeight.Bold,10),
            source(FontFamily.Monospace,FontWeight.Light,18),
            source(FontFamily.SansSerif,FontWeight.Medium,15),Typography)
        for(theme in themes){
            val normalized=nativePageTypography(theme)
            for((index,original) in roles(theme).withIndex()){
                val fixed=roles(normalized)[index]
                val size=metrics[index]
                assertEquals(size.first.sp,fixed.fontSize)
                assertEquals(size.second.sp,fixed.lineHeight)
                assertEquals(original.copy(fontSize=fixed.fontSize,lineHeight=fixed.lineHeight),fixed)
            }
            assertEquals(theme.headlineSmall.copy(fontSize=22.sp,lineHeight=28.sp),normalized.headlineSmall)
            assertEquals(theme.displaySmall,normalized.displaySmall)
        }
    }

    @Test fun normalizationIsIdempotentAndDoesNotMutateSourceHomeTypography(){
        val theme=source(FontFamily.Serif,FontWeight.Bold,20)
        val before=roles(theme)
        val fixed=nativePageTypography(theme)
        assertEquals(fixed,nativePageTypography(fixed))
        assertEquals(before,roles(theme))
        assertEquals(22.sp,theme.titleSmall.fontSize)
        assertEquals(24.sp,theme.bodyMedium.fontSize)
        assertNotEquals(theme.titleSmall.fontSize,fixed.titleSmall.fontSize)
        assertNotEquals(theme.bodyMedium.fontSize,fixed.bodyMedium.fontSize)
    }
}
