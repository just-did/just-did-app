package com.zhouyp.justdid.ui.privacy

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.zhouyp.justdid.ui.theme.JustDidTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class PrivacyConsentUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun 隐私提示展示政策与明确选择操作() {
        var action = ""
        composeRule.setContent {
            JustDidTheme {
                PrivacyConsentDialog(
                    onViewPolicy = { action = "policy" },
                    onDecline = { action = "decline" },
                    onAccept = { action = "accept" }
                )
            }
        }

        composeRule.onNodeWithText("欢迎使用 JustDid").assertIsDisplayed()
        composeRule.onNodeWithText("《隐私政策》").performScrollTo().assertIsDisplayed().performClick()
        assertEquals("policy", action)
        composeRule.onNodeWithText("不同意并退出").assertIsDisplayed().performClick()
        assertEquals("decline", action)
    }

    @Test
    fun consentDialogCallsAcceptWhenConfirming() {
        var action = ""
        composeRule.setContent {
            JustDidTheme {
                PrivacyConsentDialog(
                    onViewPolicy = { action = "policy" },
                    onDecline = { action = "decline" },
                    onAccept = { action = "accept" }
                )
            }
        }

        composeRule.onNodeWithText("同意并继续").assertIsDisplayed().performClick()
        assertEquals("accept", action)
    }
}
