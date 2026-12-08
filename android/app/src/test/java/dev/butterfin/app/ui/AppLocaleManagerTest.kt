package dev.butterfin.app.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import android.os.Build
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
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import dev.butterfin.app.R
import dev.butterfin.app.state.DEFAULT_APP_SETTINGS
import dev.butterfin.app.ui.mobile.MobileSettingsScreen
import dev.butterfin.app.ui.shared.AppLanguageChoice
import dev.butterfin.app.ui.shared.AppLocaleManager
import dev.butterfin.app.ui.shared.ButterfinTheme
import dev.butterfin.app.ui.shared.SUPPORTED_APP_LOCALES
import dev.butterfin.app.ui.shared.appLocaleDisplaySubtitle
import dev.butterfin.app.ui.shared.contextPrimaryLocale
import dev.butterfin.app.ui.shared.formatCalendarDate
import dev.butterfin.app.ui.shared.formatDateTime
import dev.butterfin.app.ui.shared.resolveAppLanguageChoice
import dev.butterfin.app.ui.shared.resolveSupportedAppLocale
import dev.butterfin.app.ui.tv.OPTION_PICKER_OVERLAY_TEST_TAG
import dev.butterfin.app.ui.tv.TV_SETTINGS_CATEGORY_DEBOUNCE_MS
import dev.butterfin.app.ui.tv.TvSettingsScreen
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import uniffi.butterfin_core.BitrateOption
import uniffi.butterfin_core.DateFormatPreference
import uniffi.butterfin_core.ServerEndpointKind
import uniffi.butterfin_core.SessionSummary
import uniffi.butterfin_core.TimeFormatPreference
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "en-rUS-w960dp-h540dp-land-television-xhdpi")
class AppLocaleManagerTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private lateinit var previousDefaultLocale: Locale

    @Before
    fun setUp() {
        previousDefaultLocale = Locale.getDefault()
        val appContext = ApplicationProvider.getApplicationContext<Context>()
        AppLocaleManager.writeStoredLanguageTag(appContext, null)
        AppLocaleManager.setAppLanguage(appContext, null)
    }

    @After
    fun tearDown() {
        val appContext = ApplicationProvider.getApplicationContext<Context>()
        AppLocaleManager.writeStoredLanguageTag(appContext, null)
        AppLocaleManager.setAppLanguage(appContext, null)
        Locale.setDefault(previousDefaultLocale)
    }

    @Test
    fun resolveSupportedAppLocaleMatchesExactRegionalScriptAndRejectsUnsupported() {
        assertEquals(
            listOf("en-US", "cs", "de", "es", "fr", "it", "pt", "nl", "pl", "ja", "zh-CN", "ko"),
            SUPPORTED_APP_LOCALES.map { it.languageTag },
        )

        for (supported in SUPPORTED_APP_LOCALES) {
            assertEquals(supported, resolveSupportedAppLocale(supported.languageTag))
            assertEquals(supported, resolveSupportedAppLocale(supported.languageTag.uppercase(Locale.ROOT)))
        }

        assertEquals("en-US", resolveSupportedAppLocale("en")?.languageTag)
        assertEquals("en-US", resolveSupportedAppLocale("en-GB")?.languageTag)
        assertEquals("en-US", resolveSupportedAppLocale("en_AU")?.languageTag)
        assertEquals("zh-CN", resolveSupportedAppLocale("zh")?.languageTag)
        assertEquals("zh-CN", resolveSupportedAppLocale("zh-Hans")?.languageTag)
        assertEquals("zh-CN", resolveSupportedAppLocale("zh-Hans-CN")?.languageTag)
        assertEquals("zh-CN", resolveSupportedAppLocale("zh-Hans-SG")?.languageTag)
        assertEquals("zh-CN", resolveSupportedAppLocale("zh_CN")?.languageTag)
        assertEquals("cs", resolveSupportedAppLocale("cs-CZ")?.languageTag)
        assertEquals("de", resolveSupportedAppLocale("de-AT")?.languageTag)
        assertEquals("es", resolveSupportedAppLocale("es-MX")?.languageTag)
        assertEquals("fr", resolveSupportedAppLocale("fr-CA")?.languageTag)
        assertEquals("it", resolveSupportedAppLocale("it-CH")?.languageTag)
        assertEquals("pt", resolveSupportedAppLocale("pt-BR")?.languageTag)
        assertEquals("pt", resolveSupportedAppLocale("pt-PT")?.languageTag)
        assertEquals("nl", resolveSupportedAppLocale("nl-BE")?.languageTag)
        assertEquals("pl", resolveSupportedAppLocale("pl-PL")?.languageTag)
        assertEquals("ja", resolveSupportedAppLocale("ja-JP")?.languageTag)
        assertEquals("ko", resolveSupportedAppLocale("ko-KR")?.languageTag)

        assertNull(resolveSupportedAppLocale("zh-TW"))
        assertNull(resolveSupportedAppLocale("zh-HK"))
        assertNull(resolveSupportedAppLocale("zh-MO"))
        assertNull(resolveSupportedAppLocale("zh-Hant"))
        assertNull(resolveSupportedAppLocale("zh-Hant-TW"))
        assertNull(resolveSupportedAppLocale("zh-Hant-HK"))
        assertNull(resolveSupportedAppLocale("ru"))
        assertNull(resolveSupportedAppLocale("uk"))
        assertNull(resolveSupportedAppLocale("sv"))
        assertNull(resolveSupportedAppLocale("ar"))
        assertNull(resolveSupportedAppLocale("und"))
        assertNull(resolveSupportedAppLocale(null))
        assertNull(resolveSupportedAppLocale(""))
        assertNull(resolveSupportedAppLocale("   "))

        assertEquals(AppLanguageChoice.SystemDefault, resolveAppLanguageChoice(null))
        assertEquals(AppLanguageChoice.SystemDefault, resolveAppLanguageChoice("   "))
        assertEquals(
            AppLanguageChoice.Supported(resolveSupportedAppLocale("de")!!),
            resolveAppLanguageChoice("de-AT"),
        )
        assertNull(resolveAppLanguageChoice("ru"))
        assertNull(resolveAppLanguageChoice("zh-TW"))
    }

    @Test
    fun appLocaleDisplaySubtitleSuppressesMatchingLocaleAndCapitalizesLocalizedNames() {
        val en = resolveSupportedAppLocale("en-US")!!
        val cs = resolveSupportedAppLocale("cs")!!
        val de = resolveSupportedAppLocale("de")!!
        val ja = resolveSupportedAppLocale("ja")!!
        val zh = resolveSupportedAppLocale("zh-CN")!!
        val ko = resolveSupportedAppLocale("ko")!!

        assertNull(appLocaleDisplaySubtitle(en, Locale.US))
        assertNull(appLocaleDisplaySubtitle(en, Locale.UK))
        assertNull(appLocaleDisplaySubtitle(de, Locale.GERMAN))
        assertNull(appLocaleDisplaySubtitle(de, Locale.GERMANY))
        assertNull(appLocaleDisplaySubtitle(cs, Locale.forLanguageTag("cs")))
        assertNull(appLocaleDisplaySubtitle(ja, Locale.JAPANESE))
        assertNull(appLocaleDisplaySubtitle(zh, Locale.SIMPLIFIED_CHINESE))
        assertNull(appLocaleDisplaySubtitle(ko, Locale.KOREAN))

        assertEquals("German", appLocaleDisplaySubtitle(de, Locale.US))
        assertEquals("Czech", appLocaleDisplaySubtitle(cs, Locale.US))
        assertEquals("Japanese", appLocaleDisplaySubtitle(ja, Locale.US))

        val zhInEnglish = appLocaleDisplaySubtitle(zh, Locale.US)
        assertNotNull(zhInEnglish)
        assertNotEquals(zh.nativeName, zhInEnglish)
        assertFalse(zhInEnglish!!.first().isLowerCase())

        val deInCzech = appLocaleDisplaySubtitle(de, Locale.forLanguageTag("cs"))
        assertNotNull(deInCzech)
        assertNotEquals(de.nativeName, deInCzech)
        assertFalse(deInCzech!!.first().isLowerCase())

        val csInGerman = appLocaleDisplaySubtitle(cs, Locale.GERMAN)
        assertNotNull(csInGerman)
        assertNotEquals(cs.nativeName, csInGerman)
        assertFalse(csInGerman!!.first().isLowerCase())
    }

    @Test
    fun storedLanguageTagRoundTripAndWrapContextResolvesLocaleResourcesAndDates() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertNull(AppLocaleManager.readStoredLanguageTag(context))

        AppLocaleManager.writeStoredLanguageTag(context, "de-DE")
        assertEquals("de", AppLocaleManager.readStoredLanguageTag(context))

        AppLocaleManager.writeStoredLanguageTag(context, "zh-Hans-CN")
        assertEquals("zh-CN", AppLocaleManager.readStoredLanguageTag(context))

        AppLocaleManager.writeStoredLanguageTag(context, "   ")
        assertNull(AppLocaleManager.readStoredLanguageTag(context))

        val englishTitle = context.getString(R.string.settings_title)
        val wrappedDe = AppLocaleManager.wrapContextForLocaleTag(context, "de")
        val wrappedCs = AppLocaleManager.wrapContextForLocaleTag(context, "cs")
        val wrappedJa = AppLocaleManager.wrapContextForLocaleTag(context, "ja")

        assertEquals("de", contextPrimaryLocale(wrappedDe).language)
        assertEquals("cs", contextPrimaryLocale(wrappedCs).language)
        assertEquals("ja", contextPrimaryLocale(wrappedJa).language)

        val deTitle = wrappedDe.getString(R.string.settings_title)
        val csTitle = wrappedCs.getString(R.string.settings_title)
        val jaTitle = wrappedJa.getString(R.string.settings_title)

        assertTrue(deTitle.isNotBlank())
        assertTrue(csTitle.isNotBlank())
        assertTrue(jaTitle.isNotBlank())
        assertNotEquals(englishTitle, deTitle)
        assertNotEquals(englishTitle, csTitle)
        assertNotEquals(englishTitle, jaTitle)
        assertNotEquals(deTitle, csTitle)
        assertNotEquals(deTitle, jaTitle)

        val restoredSystem = AppLocaleManager.wrapContextForLocaleTag(wrappedDe, null)
        assertEquals(englishTitle, restoredSystem.getString(R.string.settings_title))

        val utc = ZoneId.of("UTC")
        val sampleDate = LocalDate.of(2026, 12, 7)
        val sampleEpochMs = Instant.parse("2026-12-07T14:07:00Z").toEpochMilli()
        val expectedDeDate =
            DateTimeFormatter
                .ofLocalizedDate(FormatStyle.MEDIUM)
                .withLocale(Locale.forLanguageTag("de"))
                .format(sampleDate)
        val expectedUsDate =
            DateTimeFormatter
                .ofLocalizedDate(FormatStyle.MEDIUM)
                .withLocale(Locale.US)
                .format(sampleDate)

        assertEquals(
            expectedDeDate,
            formatCalendarDate(sampleDate, DateFormatPreference.SYSTEM, contextPrimaryLocale(wrappedDe)),
        )
        assertEquals(
            "$expectedDeDate 14:07",
            formatDateTime(wrappedDe, sampleEpochMs, TimeFormatPreference.HOUR24, DateFormatPreference.SYSTEM, utc),
        )
        assertEquals(
            "$expectedUsDate 14:07",
            formatDateTime(context, sampleEpochMs, TimeFormatPreference.HOUR24, DateFormatPreference.SYSTEM, utc),
        )
    }

    @Test
    fun api26To32AndApi33LocaleManagerPersistWrapAndRestoreLocalizedContext() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val englishTitle = context.getString(R.string.settings_title)
        val legacySdk = Build.VERSION_CODES.S_V2

        assertNull(AppLocaleManager.currentAppLanguageTag(context, sdkInt = legacySdk))

        AppLocaleManager.setAppLanguage(context, "de-AT", sdkInt = legacySdk)
        assertEquals("de", AppLocaleManager.currentAppLanguageTag(context, sdkInt = legacySdk))
        assertEquals("de", Locale.getDefault().language)

        val wrappedBase = AppLocaleManager.wrapBaseContext(context, sdkInt = legacySdk)
        val deTitle = wrappedBase.getString(R.string.settings_title)
        assertNotEquals(englishTitle, deTitle)
        assertEquals(
            deTitle,
            AppLocaleManager.localizedContext(context, sdkInt = legacySdk).getString(R.string.settings_title),
        )

        Locale.setDefault(Locale.US)
        AppLocaleManager.onApplicationConfigurationChanged(context, sdkInt = legacySdk)
        assertEquals("de", Locale.getDefault().language)

        AppLocaleManager.setAppLanguage(context, null, sdkInt = legacySdk)
        assertNull(AppLocaleManager.currentAppLanguageTag(context, sdkInt = legacySdk))
        assertEquals("en", Locale.getDefault().language)
        assertEquals(
            englishTitle,
            AppLocaleManager.localizedContext(wrappedBase, sdkInt = legacySdk).getString(R.string.settings_title),
        )

        assertNull(AppLocaleManager.currentAppLanguageTag(context))
        AppLocaleManager.setAppLanguage(context, "cs-CZ")
        assertEquals("cs", AppLocaleManager.currentAppLanguageTag(context))
        AppLocaleManager.setAppLanguage(context, null)
        assertNull(AppLocaleManager.currentAppLanguageTag(context))
    }

    @Test
    fun api26To32WrapUsesSparseLocaleOverrideAndRecreatesOnlyOnChangeThroughContextWrapper() {
        val baseContext = ApplicationProvider.getApplicationContext<Context>()
        val legacySdk = Build.VERSION_CODES.S_V2
        var capturedOverrideConfig: Configuration? = null
        val recordingBase =
            object : ContextWrapper(baseContext) {
                override fun createConfigurationContext(overrideConfiguration: Configuration): Context {
                    capturedOverrideConfig = Configuration(overrideConfiguration)
                    return super.createConfigurationContext(overrideConfiguration)
                }
            }

        val wrapped = AppLocaleManager.wrapContextForLocaleTag(recordingBase, "de")
        assertEquals("de", contextPrimaryLocale(wrapped).language)
        val overrideConfig = capturedOverrideConfig
        assertNotNull(overrideConfig)
        assertEquals(0f, overrideConfig!!.fontScale, 0f)
        assertEquals(Configuration.ORIENTATION_UNDEFINED, overrideConfig.orientation)
        assertEquals(Configuration.SCREEN_WIDTH_DP_UNDEFINED, overrideConfig.screenWidthDp)
        assertEquals(Configuration.SCREEN_HEIGHT_DP_UNDEFINED, overrideConfig.screenHeightDp)
        assertEquals(Configuration.UI_MODE_TYPE_UNDEFINED, overrideConfig.uiMode and Configuration.UI_MODE_TYPE_MASK)

        var recreateCount = 0
        val fakeActivity =
            object : Activity() {
                init {
                    attachBaseContext(baseContext)
                }

                override fun recreate() {
                    recreateCount += 1
                }
            }
        val nestedContext = ContextWrapper(ContextWrapper(fakeActivity))

        AppLocaleManager.setAppLanguage(nestedContext, "fr", sdkInt = legacySdk)
        assertEquals(1, recreateCount)
        assertEquals("fr", AppLocaleManager.currentAppLanguageTag(baseContext, sdkInt = legacySdk))

        AppLocaleManager.setAppLanguage(nestedContext, "fr-CA", sdkInt = legacySdk)
        assertEquals(1, recreateCount)

        AppLocaleManager.setAppLanguage(nestedContext, null, sdkInt = legacySdk)
        assertEquals(2, recreateCount)
        assertNull(AppLocaleManager.currentAppLanguageTag(baseContext, sdkInt = legacySdk))
    }

    @Test
    @Config(sdk = [35], qualifiers = "en-rUS-w411dp-h915dp-port-xhdpi")
    fun mobileSettingsScreenDefaultAppLanguageHandlerUpdatesSystemAndEnglishInPlace() {
        val appearanceCategory = composeRule.activity.getString(R.string.settings_category_appearance)
        val appLanguageLabel = composeRule.activity.getString(R.string.settings_app_language_label)
        val systemDefaultLabel = composeRule.activity.getString(R.string.settings_app_language_system)
        val backLabel = composeRule.activity.getString(R.string.action_back)

        composeRule.setContent {
            ButterfinTheme {
                MobileSettingsScreen(
                    session = sampleSession(),
                    settings = DEFAULT_APP_SETTINGS,
                    bitrateOptions = listOf(BitrateOption(null)),
                    seekIntervalOptions = listOf(10u),
                    dispatch = {},
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText(appearanceCategory).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText(systemDefaultLabel).assertIsDisplayed()
        composeRule.onNodeWithText(appLanguageLabel).performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("English").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText("English").assertIsDisplayed()
        assertEquals("en-US", AppLocaleManager.currentAppLanguageTag(composeRule.activity))
        composeRule.onNodeWithContentDescription(backLabel).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Lavender · English").assertIsDisplayed()

        composeRule.onNodeWithText(appearanceCategory).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText(appLanguageLabel).performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText(systemDefaultLabel).performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText(systemDefaultLabel).assertIsDisplayed()
        assertNull(AppLocaleManager.currentAppLanguageTag(composeRule.activity))
    }

    @Test
    fun tvSettingsScreenRestoresAppearanceCategoryAcrossRecreationAndSelectsAppLanguage() {
        val selectedTags = mutableListOf<String?>()
        var currentLanguageTag by mutableStateOf<String?>(null)
        val appearanceCategory = composeRule.activity.getString(R.string.settings_category_appearance)
        val languageGroup = composeRule.activity.getString(R.string.settings_group_language)
        val appLanguageLabel = composeRule.activity.getString(R.string.settings_app_language_label)
        val systemDefaultLabel = composeRule.activity.getString(R.string.settings_app_language_system)
        val restorationTester = StateRestorationTester(composeRule)

        restorationTester.setContent {
            ButterfinTheme {
                val railFocus = remember { FocusRequester() }
                val initialFocus = remember { FocusRequester() }
                Row {
                    Box(
                        modifier =
                            Modifier
                                .size(48.dp)
                                .focusRequester(railFocus)
                                .focusable()
                                .semantics { contentDescription = "Rail" },
                    )
                    TvSettingsScreen(
                        session = sampleSession(),
                        settings = DEFAULT_APP_SETTINGS,
                        bitrateOptions = listOf(BitrateOption(null)),
                        seekIntervalOptions = listOf(10u),
                        dispatch = {},
                        railFocus = railFocus,
                        initialFocus = initialFocus,
                        currentAppLanguageTag = currentLanguageTag,
                        onSelectAppLanguage = { tag ->
                            selectedTags.add(tag)
                            currentLanguageTag = tag
                        },
                    )
                }
            }
        }
        composeRule.waitForIdle()

        repeat(2) {
            sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
            composeRule.waitForIdle()
        }
        composeRule.onNodeWithText(appearanceCategory).assertIsFocused().assertIsSelected()
        composeRule.mainClock.advanceTimeBy(TV_SETTINGS_CATEGORY_DEBOUNCE_MS + 20L)
        composeRule.waitForIdle()

        composeRule.onNodeWithText(languageGroup).assertIsDisplayed()
        composeRule.onNodeWithText(systemDefaultLabel).assertIsDisplayed()

        sendKey(KeyEvent.KEYCODE_DPAD_RIGHT)
        composeRule.waitForIdle()
        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()

        val languageRow = composeRule.onNodeWithText(appLanguageLabel)
        languageRow.assertIsDisplayed().assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()

        val inOverlay = hasAnyAncestor(hasTestTag(OPTION_PICKER_OVERLAY_TEST_TAG))
        composeRule.onNodeWithTag(OPTION_PICKER_OVERLAY_TEST_TAG).assertIsDisplayed()
        composeRule.onNode(hasText(systemDefaultLabel) and inOverlay).assertIsFocused().assertIsSelected()
        composeRule.onNode(hasText("Deutsch") and inOverlay).assertIsDisplayed()
        composeRule.onNode(hasText("German") and inOverlay).assertIsDisplayed()

        repeat(3) {
            sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
            composeRule.waitForIdle()
        }
        composeRule.onNode(hasText("Deutsch") and inOverlay).assertIsFocused()
        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(OPTION_PICKER_OVERLAY_TEST_TAG).assertDoesNotExist()
        languageRow.assertIsFocused()
        composeRule.onNodeWithText("Deutsch").assertIsDisplayed()
        assertEquals(listOf("de"), selectedTags)

        restorationTester.emulateSavedInstanceStateRestore()
        composeRule.waitForIdle()

        composeRule.onNodeWithText(appearanceCategory).assertIsFocused().assertIsSelected()
        composeRule.onNodeWithText(languageGroup).assertIsDisplayed()
        composeRule.onNodeWithText(appLanguageLabel).assertIsDisplayed()
        composeRule.onNodeWithText("Deutsch").assertIsDisplayed()
    }

    @Test
    @Config(sdk = [35], qualifiers = "en-rUS-w411dp-h915dp-port-xhdpi")
    fun mobileSettingsScreenSelectsAppLanguageAndUpdatesAppearanceHubSummary() {
        val selectedTags = mutableListOf<String?>()
        var currentLanguageTag by mutableStateOf<String?>(null)
        val appearanceCategory = composeRule.activity.getString(R.string.settings_category_appearance)
        val languageGroup = composeRule.activity.getString(R.string.settings_group_language)
        val appLanguageLabel = composeRule.activity.getString(R.string.settings_app_language_label)
        val systemDefaultLabel = composeRule.activity.getString(R.string.settings_app_language_system)
        val backLabel = composeRule.activity.getString(R.string.action_back)

        composeRule.setContent {
            ButterfinTheme {
                MobileSettingsScreen(
                    session = sampleSession(),
                    settings = DEFAULT_APP_SETTINGS,
                    bitrateOptions = listOf(BitrateOption(null)),
                    seekIntervalOptions = listOf(10u),
                    dispatch = {},
                    currentAppLanguageTag = currentLanguageTag,
                    onSelectAppLanguage = { tag ->
                        selectedTags.add(tag)
                        currentLanguageTag = tag
                    },
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Lavender").assertIsDisplayed()
        composeRule.onNodeWithText(appearanceCategory).performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText(languageGroup).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText(systemDefaultLabel).assertIsDisplayed()
        composeRule.onNodeWithText(appLanguageLabel).performScrollTo().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText("German").assertIsDisplayed()
        composeRule.onNodeWithText("Deutsch").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Deutsch").assertIsDisplayed()
        composeRule.onNodeWithContentDescription(backLabel).performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Lavender · Deutsch").assertIsDisplayed()

        composeRule.onNodeWithText(appearanceCategory).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText(appLanguageLabel).performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText(systemDefaultLabel).performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText(systemDefaultLabel).assertIsDisplayed()
        composeRule.onNodeWithContentDescription(backLabel).performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Lavender").assertIsDisplayed()
        assertEquals(listOf("de", null), selectedTags)
    }

    private fun sendKey(keyCode: Int) {
        composeRule.runOnUiThread {
            val activity = composeRule.activity
            activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
            activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
        }
    }

    private fun sampleSession(): SessionSummary =
        SessionSummary(
            accountId = "srv-1:usr-1",
            serverId = "srv-1",
            serverUrl = "https://jf.local",
            localUrl = "https://jf.local",
            remoteUrl = null,
            activeEndpointKind = ServerEndpointKind.LOCAL,
            serverName = "Jellyfin",
            userId = "usr-1",
            username = "alice",
            avatarUrl = null,
            hasPin = false,
        )
}
