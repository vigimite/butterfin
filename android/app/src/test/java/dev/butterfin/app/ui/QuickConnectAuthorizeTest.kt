package dev.butterfin.app.ui

import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasScrollToKeyAction
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import dev.butterfin.app.R
import dev.butterfin.app.state.AppEvent
import dev.butterfin.app.state.DEFAULT_APP_SETTINGS
import dev.butterfin.app.state.QuickConnectAuthorizeState
import dev.butterfin.app.state.ReadyState
import dev.butterfin.app.state.normalizedForSuspend
import dev.butterfin.app.state.resolveQuickConnectAuthorizeState
import dev.butterfin.app.ui.mobile.MobileSettingsScreen
import dev.butterfin.app.ui.shared.ButterfinTheme
import dev.butterfin.app.ui.shared.QUICK_CONNECT_AUTHORIZED_CARD_TEST_TAG
import dev.butterfin.app.ui.shared.QUICK_CONNECT_AUTHORIZE_BUTTON_TEST_TAG
import dev.butterfin.app.ui.shared.QUICK_CONNECT_CODE_FIELD_TEST_TAG
import dev.butterfin.app.ui.shared.SettingsCategory
import dev.butterfin.app.ui.shared.TV_QUICK_CONNECT_CODE_SLOTS_TEST_TAG
import dev.butterfin.app.ui.shared.extractQuickConnectDigits
import dev.butterfin.app.ui.shared.filterQuickConnectCodeInput
import dev.butterfin.app.ui.tv.TV_SETTINGS_CATEGORY_DEBOUNCE_MS
import dev.butterfin.app.ui.tv.TvSettingsScreen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import uniffi.butterfin_core.BitrateOption
import uniffi.butterfin_core.QuickConnectAuthorizeOutcome
import uniffi.butterfin_core.ServerEndpointKind
import uniffi.butterfin_core.SessionSummary

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "en-rUS-w960dp-h540dp-land-television-xhdpi")
class QuickConnectAuthorizeTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun outcomeMappingAndCodeInputFilterHandleAllQuickConnectCases() {
        val authorized =
            resolveQuickConnectAuthorizeState(
                outcome = QuickConnectAuthorizeOutcome.AUTHORIZED,
                invalidCodeMessage = "invalid",
                disabledMessage = "disabled",
            )
        assertTrue(authorized.isAuthorized)
        assertFalse(authorized.isSubmitting)
        assertNull(authorized.error)

        val invalid =
            resolveQuickConnectAuthorizeState(
                outcome = QuickConnectAuthorizeOutcome.INVALID_OR_EXPIRED_CODE,
                invalidCodeMessage = "invalid",
                disabledMessage = "disabled",
            )
        assertFalse(invalid.isAuthorized)
        assertEquals("invalid", invalid.error)

        val disabled =
            resolveQuickConnectAuthorizeState(
                outcome = QuickConnectAuthorizeOutcome.DISABLED_ON_SERVER,
                invalidCodeMessage = "invalid",
                disabledMessage = "disabled",
            )
        assertFalse(disabled.isAuthorized)
        assertEquals("disabled", disabled.error)

        assertEquals("123 456", filterQuickConnectCodeInput("123 456"))
        assertEquals("123 456", filterQuickConnectCodeInput("123   ---  456"))
        assertEquals("123-456", filterQuickConnectCodeInput("123-456789"))
        assertEquals("123456", filterQuickConnectCodeInput("abc123def456!"))
        assertEquals("", filterQuickConnectCodeInput("  ---"))
        assertEquals("123456", extractQuickConnectDigits("123 456"))

        val defaultReady = ReadyState(session = testSession())
        assertTrue(defaultReady.normalizedForSuspend() === defaultReady)

        val submittingReady =
            defaultReady.copy(
                quickConnectAuthorize = QuickConnectAuthorizeState(isSubmitting = true),
            )
        assertEquals(
            QuickConnectAuthorizeState(),
            submittingReady.normalizedForSuspend().quickConnectAuthorize,
        )
    }

    @Test
    fun mobileSettingsQuickConnectTopLevelCategorySubmitsDisplaysStatesAndResets() {
        val events = mutableListOf<AppEvent>()
        var qcState by mutableStateOf(QuickConnectAuthorizeState())

        composeRule.setContent {
            ButterfinTheme {
                MobileSettingsScreen(
                    session = testSession(),
                    settings = DEFAULT_APP_SETTINGS,
                    bitrateOptions = listOf(BitrateOption(null)),
                    seekIntervalOptions = listOf(10u, 30u),
                    quickConnectAuthorize = qcState,
                    dispatch = { event ->
                        events.add(event)
                        if (event == AppEvent.ResetQuickConnectAuthorize) {
                            qcState = QuickConnectAuthorizeState()
                        }
                    },
                )
            }
        }
        composeRule.waitForIdle()

        val accountLabel = composeRule.activity.getString(R.string.settings_category_account)
        val serversLabel = composeRule.activity.getString(R.string.settings_category_servers)
        val quickConnectLabel = composeRule.activity.getString(R.string.sign_in_quick_connect)
        val aboutLabel = composeRule.activity.getString(R.string.settings_about_section)
        val summaryLabel = composeRule.activity.getString(R.string.settings_summary_quick_connect)

        composeRule.onNode(hasScrollToKeyAction()).performScrollToKey(SettingsCategory.About.name)
        composeRule.waitForIdle()
        val accountBounds = composeRule.onNodeWithText(accountLabel).getUnclippedBoundsInRoot()
        val serversBounds = composeRule.onNodeWithText(serversLabel).getUnclippedBoundsInRoot()
        val qcBounds = composeRule.onNodeWithText(quickConnectLabel).getUnclippedBoundsInRoot()
        val aboutBounds = composeRule.onNodeWithText(aboutLabel).getUnclippedBoundsInRoot()
        assertTrue(accountBounds.top < serversBounds.top)
        assertTrue(serversBounds.top < qcBounds.top)
        assertTrue(qcBounds.top < aboutBounds.top)
        composeRule.onNodeWithText(summaryLabel).assertIsDisplayed()

        composeRule.onNodeWithText(quickConnectLabel).performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Alice").assertIsDisplayed()
        composeRule.onNodeWithTag(QUICK_CONNECT_CODE_FIELD_TEST_TAG).assertIsDisplayed()
        composeRule.onNodeWithTag(QUICK_CONNECT_AUTHORIZE_BUTTON_TEST_TAG).assertIsNotEnabled()

        composeRule.onNodeWithTag(QUICK_CONNECT_CODE_FIELD_TEST_TAG).performTextInput("123 456")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(QUICK_CONNECT_AUTHORIZE_BUTTON_TEST_TAG).assertIsEnabled()

        composeRule.onNodeWithTag(QUICK_CONNECT_CODE_FIELD_TEST_TAG).performImeAction()
        composeRule.waitForIdle()
        assertEquals(listOf(AppEvent.AuthorizeQuickConnect("123 456")), events)

        val invalidMessage = composeRule.activity.getString(R.string.settings_quick_connect_error_invalid)
        composeRule.runOnIdle {
            qcState = QuickConnectAuthorizeState(error = invalidMessage)
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText(invalidMessage).assertIsDisplayed()

        composeRule.runOnIdle {
            qcState = QuickConnectAuthorizeState(isAuthorized = true)
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(QUICK_CONNECT_AUTHORIZED_CARD_TEST_TAG).assertIsDisplayed()
        composeRule
            .onNodeWithText(composeRule.activity.getString(R.string.settings_quick_connect_authorized_title))
            .assertIsDisplayed()

        composeRule
            .onNodeWithText(composeRule.activity.getString(R.string.settings_quick_connect_authorize_another))
            .performClick()
        composeRule.waitForIdle()
        assertTrue(events.contains(AppEvent.ResetQuickConnectAuthorize))
        composeRule.onNodeWithTag(QUICK_CONNECT_CODE_FIELD_TEST_TAG).assertIsDisplayed()

        composeRule.runOnIdle {
            qcState = QuickConnectAuthorizeState(error = invalidMessage)
        }
        composeRule.waitForIdle()
        events.clear()
        composeRule
            .onNodeWithContentDescription(composeRule.activity.getString(R.string.action_back))
            .performClick()
        composeRule.waitForIdle()
        assertEquals(listOf(AppEvent.ResetQuickConnectAuthorize), events)
    }

    @Test
    fun tvSettingsQuickConnectTopLevelCategorySupportsKeypadHardwareKeysAndLeftReturn() {
        val events = mutableListOf<AppEvent>()
        var qcState by mutableStateOf(QuickConnectAuthorizeState())

        composeRule.setContent {
            ButterfinTheme {
                val railFocus = remember { FocusRequester() }
                val initialFocus = remember { FocusRequester() }
                Row {
                    Box(
                        modifier =
                            Modifier
                                .size(12.dp)
                                .semantics { contentDescription = "Rail Target" }
                                .focusRequester(railFocus)
                                .focusable(),
                    )
                    TvSettingsScreen(
                        session = testSession(),
                        settings = DEFAULT_APP_SETTINGS,
                        bitrateOptions = listOf(BitrateOption(null)),
                        seekIntervalOptions = listOf(10u, 30u),
                        quickConnectAuthorize = qcState,
                        dispatch = { event ->
                            events.add(event)
                            if (event == AppEvent.ResetQuickConnectAuthorize) {
                                qcState = QuickConnectAuthorizeState()
                            }
                        },
                        railFocus = railFocus,
                        initialFocus = initialFocus,
                    )
                }
            }
        }
        composeRule.waitForIdle()

        val accountLabel = composeRule.activity.getString(R.string.settings_category_account)
        val serversLabel = composeRule.activity.getString(R.string.settings_category_servers)
        val quickConnectLabel = composeRule.activity.getString(R.string.sign_in_quick_connect)
        val aboutLabel = composeRule.activity.getString(R.string.settings_about_section)

        val accountBounds = composeRule.onNodeWithText(accountLabel).getUnclippedBoundsInRoot()
        val serversBounds = composeRule.onNodeWithText(serversLabel).getUnclippedBoundsInRoot()
        val qcBounds = composeRule.onNodeWithText(quickConnectLabel).getUnclippedBoundsInRoot()
        val aboutBounds = composeRule.onNodeWithText(aboutLabel).getUnclippedBoundsInRoot()
        assertTrue(accountBounds.top < serversBounds.top)
        assertTrue(serversBounds.top < qcBounds.top)
        assertTrue(qcBounds.top < aboutBounds.top)

        repeat(5) {
            sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        }
        composeRule.onNodeWithText(quickConnectLabel).assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_RIGHT)
        composeRule.mainClock.advanceTimeBy(TV_SETTINGS_CATEGORY_DEBOUNCE_MS + 50L)
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(TV_QUICK_CONNECT_CODE_SLOTS_TEST_TAG).assertIsDisplayed()
        composeRule.onNodeWithText("1").assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_LEFT)
        composeRule.onNodeWithText(quickConnectLabel).assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_RIGHT)
        composeRule.onNodeWithText("1").assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        sendKey(KeyEvent.KEYCODE_2)
        sendKey(KeyEvent.KEYCODE_3)
        sendKey(KeyEvent.KEYCODE_9)
        sendKey(KeyEvent.KEYCODE_DEL)
        sendKey(KeyEvent.KEYCODE_4)
        sendKey(KeyEvent.KEYCODE_5)
        sendKey(KeyEvent.KEYCODE_6)

        val sixEntered =
            composeRule.activity.getString(R.string.settings_quick_connect_code_slots_description, 6)
        composeRule.onNodeWithContentDescription(sixEntered).assertIsDisplayed()

        repeat(4) {
            sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        }
        composeRule.onNodeWithTag(QUICK_CONNECT_AUTHORIZE_BUTTON_TEST_TAG).assertIsFocused()
        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals(listOf(AppEvent.AuthorizeQuickConnect("123456")), events)

        composeRule.runOnIdle {
            qcState = QuickConnectAuthorizeState(isAuthorized = true)
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(QUICK_CONNECT_AUTHORIZED_CARD_TEST_TAG).assertIsDisplayed()
        val authorizeAnotherLabel =
            composeRule.activity.getString(R.string.settings_quick_connect_authorize_another)
        composeRule.onNodeWithText(authorizeAnotherLabel).assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.onNodeWithText("1").assertIsFocused()

        composeRule.runOnIdle {
            qcState = QuickConnectAuthorizeState(isSubmitting = true)
        }
        composeRule.waitForIdle()
        sendKey(KeyEvent.KEYCODE_DPAD_LEFT)
        composeRule.onNodeWithText(quickConnectLabel).assertIsFocused()

        composeRule.runOnIdle {
            qcState = QuickConnectAuthorizeState(isAuthorized = true)
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(QUICK_CONNECT_AUTHORIZED_CARD_TEST_TAG).assertIsDisplayed()
        composeRule.onNodeWithText(quickConnectLabel).assertIsFocused()

        events.clear()
        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.mainClock.advanceTimeBy(TV_SETTINGS_CATEGORY_DEBOUNCE_MS + 50L)
        composeRule.waitForIdle()
        assertEquals(listOf(AppEvent.ResetQuickConnectAuthorize), events)
    }

    private fun sendKey(keyCode: Int) {
        composeRule.runOnIdle {
            composeRule.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
            composeRule.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
        }
        composeRule.waitForIdle()
    }

    private fun testSession(): SessionSummary =
        SessionSummary(
            accountId = "srv-1:usr-1",
            serverName = "Home Jellyfin",
            serverId = "srv-1",
            serverUrl = "https://jf.local",
            localUrl = "https://jf.local",
            remoteUrl = null,
            activeEndpointKind = ServerEndpointKind.LOCAL,
            userId = "usr-1",
            username = "Alice",
            avatarUrl = null,
            hasPin = false,
        )
}
