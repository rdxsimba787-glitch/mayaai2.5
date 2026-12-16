package com.mrluma.maya

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MayaAppStartupTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    private fun openFromMenuAndVerify(menuTag: String, expectedText: String) {
        composeRule.onNodeWithTag(menuTag).performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText(expectedText).assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Back").performClick()
        composeRule.waitForIdle()
    }

    @Test
    fun mainActivityBootsAndNavigatesAllCoreFeatures() {
        composeRule.waitForIdle()
        composeRule.onNodeWithText("MAYA AI").assertIsDisplayed()
        composeRule.onNodeWithTag("top_ai_widget").assertIsDisplayed()
        composeRule.onNodeWithTag("home_mic_button").assertIsDisplayed()
        composeRule.onNodeWithTag("home_menu_button").assertIsDisplayed()

        // Navigate to Menu
        composeRule.onNodeWithTag("home_menu_button").performClick()
        composeRule.waitForIdle()

        // Account & Subscription
        openFromMenuAndVerify("menu_profile", "Your name and how MAYA calls things")
        openFromMenuAndVerify("menu_subscription", "Unlock unlimited MAYA AI voice & chat")
        openFromMenuAndVerify("menu_activate", "Log in or Sign up & activate Premium")
        openFromMenuAndVerify("menu_people", "Contacts MAYA can message for you")
        composeRule.onNodeWithTag("menu_admin").performScrollTo().assertIsDisplayed()

        // Assistant & Chat (including opening a new chat backed by Room DB)
        composeRule.onNodeWithTag("menu_chats").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Your conversations with MAYA").assertIsDisplayed()
        composeRule.onNodeWithText("+ New chat").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("Back").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("Back").performClick()
        composeRule.waitForIdle()

        openFromMenuAndVerify("menu_conversation", "Bangla, English & Banglish voice chat")
        openFromMenuAndVerify("menu_reminders", "Never forget anything")
        openFromMenuAndVerify("menu_expenses", "Daily and monthly spending (BDT)")
        openFromMenuAndVerify("menu_messages", "WhatsApp · Messenger · Telegram")
        openFromMenuAndVerify("menu_memory", "What MAYA remembers about you")

        // AI & Voice, Settings & Control
        openFromMenuAndVerify("menu_globalvoice", "Hey MAYA & phone-wide voice assistant")
        openFromMenuAndVerify("menu_aimodel", "Verified model selection & fast streaming")
        openFromMenuAndVerify("menu_apikey", "Encrypted storage on this phone")
        openFromMenuAndVerify("menu_themes", "Neon purple & blue and custom palettes")
        openFromMenuAndVerify("menu_about", "MAYA AI V2.5 · Advanced AI & Smart Voice Update")
        openFromMenuAndVerify("menu_permissions", "Privacy & Android access controls")

        // Developer tools
        openFromMenuAndVerify("menu_termux", "Safe, approval-based bridge")
        openFromMenuAndVerify("menu_code", "Describe it, MAYA writes the whole project")
        openFromMenuAndVerify("menu_website", "HTML, CSS, JavaScript, React, dashboards, logins")
        openFromMenuAndVerify("menu_apk", "Generate a real Android project and build it")
    }
}
