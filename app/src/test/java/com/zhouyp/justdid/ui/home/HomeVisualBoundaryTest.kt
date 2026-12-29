package com.zhouyp.justdid.ui.home

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class HomeVisualBoundaryTest {
    @Test fun yearBadgeOnlyForHistoricalShortTemplate(){
        val today=LocalDate.of(2026,12,29)
        val older=today.minusYears(1)
        assertTrue(needsHostYearBadge(older,today,setOf("jd_day_short_slash","jd_day_relative_weekday")))
        assertTrue(needsHostYearBadge(older,today,setOf("jd_day_number","jd_day_month_zh")))
        assertFalse(needsHostYearBadge(today.minusDays(3),today,setOf("jd_day_short")))
        assertFalse(needsHostYearBadge(older,today,setOf("jd_day_title")))
        assertFalse(needsHostYearBadge(older,today,setOf("jd_day_date")))
    }

    @Test fun weekArrowsOnlySelectActualReportedDateAndKeepEmptyWeek(){
        val today=LocalDate.of(2026,12,29)
        val active=today.minusDays(2)
        val prior=today.minusDays(8)
        val other=today.minusDays(13)
        val chosen=weekNavigationTarget(today,active,-1,today,setOf(prior,other))
        assertEquals(today.minusDays(7) to prior,chosen)
        assertNull(weekNavigationTarget(today,active,-1,today,setOf(today.minusDays(30))))
        assertNull(weekNavigationTarget(today,active,1,today,setOf(today)))
        val next=weekNavigationTarget(today.minusDays(7),prior,1,today,setOf(active))
        assertEquals(today to active,next)
    }

    @Test fun nativeAssetDecodeIsBoundedAndSmallImagesNotResampled(){
        assertEquals(1,themeImageSample(80,80,128,128))
        val sample=themeImageSample(2800,2800,100,100)
        assertTrue(sample>=8 && (sample and (sample-1))==0)
        val bannerSample=themeImageSample(8000,1000,1080,180)
        assertTrue((8000/bannerSample).toLong()*(1000/bannerSample)<=2_000_000L)
        assertTrue(bannerSample>=2)
    }
}