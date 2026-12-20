package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.example.ui.screens.RecoveryCodeDisplayScreen
import com.example.ui.screens.WelcomeSetupScreen
import com.example.ui.theme.VaultLockTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w412dp-h915dp-xxhdpi")
class VaultUiFlowTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun welcomeScreen_allowsSelectingPinLengthAndStartingSetup() {
        var selectedLen = 4
        var started = false

        composeRule.setContent {
            VaultLockTheme {
                WelcomeSetupScreen(
                    selectedPinLength = selectedLen,
                    onSelectPinLength = { selectedLen = it },
                    onGetStarted = { started = true }
                )
            }
        }

        composeRule.onNodeWithTag("select_pin_6_button").performScrollTo().performClick()
        composeRule.onNodeWithTag("setup_get_started_button").performScrollTo().performClick()
        composeRule.waitForIdle()

        assertEquals(6, selectedLen)
        assertTrue(started)
    }

    @Test
    fun recoveryScreen_requiresConfirmationBeforeOpeningVault() {
        var continued = false

        composeRule.setContent {
            VaultLockTheme {
                RecoveryCodeDisplayScreen(
                    code = "ABCD-2345",
                    isRegenerated = false,
                    onContinue = { continued = true }
                )
            }
        }

        composeRule.onNodeWithTag("recovery_code_value").assertIsDisplayed()
        composeRule.onNodeWithTag("recovery_continue_button").assertIsNotEnabled()

        composeRule.onNodeWithTag("recovery_confirm_row").performScrollTo().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("recovery_continue_button").assertIsEnabled()
        composeRule.onNodeWithTag("recovery_continue_button").performScrollTo().performClick()
        composeRule.waitForIdle()

        assertTrue(continued)
    }
}
