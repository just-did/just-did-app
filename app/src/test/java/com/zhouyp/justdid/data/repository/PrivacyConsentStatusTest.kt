package com.zhouyp.justdid.data.repository

import com.zhouyp.justdid.domain.model.PrivacyConsentStatus
import com.zhouyp.justdid.domain.model.PrivacyPolicyConfig
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Test

class PrivacyConsentStatusTest {

    @Test
    fun `隐私政策使用标准日期版本与固定网址`() {
        assertEquals(LocalDate.parse(PrivacyPolicyConfig.VERSION).toString(), PrivacyPolicyConfig.VERSION)
        assertEquals("https://just-did.zhouyp.top/privacy.html", PrivacyPolicyConfig.URL)
    }

    @Test
    fun `未保存版本时需要用户同意`() {
        assertEquals(PrivacyConsentStatus.REQUIRED, resolvePrivacyConsentStatus(null))
    }

    @Test
    fun `保存版本与当前版本一致时视为已同意`() {
        assertEquals(
            PrivacyConsentStatus.ACCEPTED,
            resolvePrivacyConsentStatus(PrivacyPolicyConfig.VERSION)
        )
    }

    @Test
    fun `保存版本过期时需要重新同意`() {
        assertEquals(
            PrivacyConsentStatus.REQUIRED,
            resolvePrivacyConsentStatus(LocalDate.parse(PrivacyPolicyConfig.VERSION).minusDays(1).toString())
        )
    }
}
