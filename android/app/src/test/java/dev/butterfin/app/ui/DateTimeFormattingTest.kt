package dev.butterfin.app.ui

import android.content.Context
import android.provider.Settings
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.annotation.OptIn
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.media3.common.util.UnstableApi
import androidx.test.core.app.ApplicationProvider
import dev.butterfin.app.R
import dev.butterfin.app.state.AppEvent
import dev.butterfin.app.state.DEFAULT_APP_SETTINGS
import dev.butterfin.app.testSession
import dev.butterfin.app.ui.player.PLAYER_ENDS_AT_TEST_TAG
import dev.butterfin.app.ui.player.PlaybackSpeed
import dev.butterfin.app.ui.player.PlayerEndsAtLabel
import dev.butterfin.app.ui.player.PlayerTimelineHolder
import dev.butterfin.app.ui.player.resolveStabilizedEndsAtMinuteEpochMs
import dev.butterfin.app.ui.shared.ButterfinTheme
import dev.butterfin.app.ui.shared.computePlaybackEndsAtEpochMs
import dev.butterfin.app.ui.shared.formatCalendarDate
import dev.butterfin.app.ui.shared.formatClockTime
import dev.butterfin.app.ui.shared.formatCrashLogForDisplay
import dev.butterfin.app.ui.tv.IDLE_CLOCK_TEST_TAG
import dev.butterfin.app.ui.tv.IDLE_DATE_TEST_TAG
import dev.butterfin.app.ui.tv.OPTION_PICKER_OVERLAY_TEST_TAG
import dev.butterfin.app.ui.tv.TvIdleScreen
import dev.butterfin.app.ui.tv.TvSettingsScreen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import uniffi.butterfin_core.BitrateOption
import uniffi.butterfin_core.DateFormatPreference
import uniffi.butterfin_core.IdleTimeoutOption
import uniffi.butterfin_core.TimeFormatPreference
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.Locale

@OptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "en-rUS-w960dp-h540dp-land-television-xhdpi")
class DateTimeFormattingTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun formatClockTimeAndCalendarDateHonorPreferencesSystemSettingLocalesAndTimeZones() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val utc = ZoneId.of("UTC")
        val afternoon = Instant.parse("2026-12-07T14:07:00Z").toEpochMilli()
        val midnight = Instant.parse("2026-12-07T00:05:00Z").toEpochMilli()
        val noon = Instant.parse("2026-12-07T12:30:00Z").toEpochMilli()
        val morning = Instant.parse("2026-12-07T09:03:00Z").toEpochMilli()

        assertEquals("14:07", formatClockTime(context, afternoon, TimeFormatPreference.HOUR24, utc, Locale.US))
        assertEquals("00:05", formatClockTime(context, midnight, TimeFormatPreference.HOUR24, utc, Locale.US))
        assertEquals("12:30", formatClockTime(context, noon, TimeFormatPreference.HOUR24, utc, Locale.US))
        assertEquals("09:03", formatClockTime(context, morning, TimeFormatPreference.HOUR24, utc, Locale.US))

        assertEquals("2:07 PM", formatClockTime(context, afternoon, TimeFormatPreference.HOUR12, utc, Locale.US))
        assertEquals("12:05 AM", formatClockTime(context, midnight, TimeFormatPreference.HOUR12, utc, Locale.US))
        assertEquals("12:30 PM", formatClockTime(context, noon, TimeFormatPreference.HOUR12, utc, Locale.US))
        assertEquals("9:03 AM", formatClockTime(context, morning, TimeFormatPreference.HOUR12, utc, Locale.US))

        assertEquals("19:37", formatClockTime(context, afternoon, TimeFormatPreference.HOUR24, ZoneId.of("Asia/Kolkata"), Locale.US))
        assertEquals("16:07", formatClockTime(context, afternoon, TimeFormatPreference.HOUR24, ZoneOffset.ofHours(2), Locale.US))

        val previousSystemSetting = Settings.System.getString(context.contentResolver, Settings.System.TIME_12_24)
        try {
            Settings.System.putString(context.contentResolver, Settings.System.TIME_12_24, "24")
            val system24 = formatClockTime(context, afternoon, TimeFormatPreference.SYSTEM, utc, Locale.US)
            assertTrue(system24.contains("14:07"))

            Settings.System.putString(context.contentResolver, Settings.System.TIME_12_24, "12")
            val system12 = formatClockTime(context, afternoon, TimeFormatPreference.SYSTEM, utc, Locale.US)
            assertTrue(system12.contains("2:07"))
            assertNotEquals(system24, system12)
        } finally {
            Settings.System.putString(context.contentResolver, Settings.System.TIME_12_24, previousSystemSetting)
        }

        val sampleDate = LocalDate.of(2026, 12, 7)
        assertEquals("07.12.2026", formatCalendarDate(sampleDate, DateFormatPreference.DAY_MONTH_YEAR, Locale.US))
        assertEquals("12/07/2026", formatCalendarDate(sampleDate, DateFormatPreference.MONTH_DAY_YEAR, Locale.US))
        assertEquals("2026-12-07", formatCalendarDate(sampleDate, DateFormatPreference.ISO8601, Locale.US))

        val usSystem = formatCalendarDate(sampleDate, DateFormatPreference.SYSTEM, Locale.US)
        val deSystem = formatCalendarDate(sampleDate, DateFormatPreference.SYSTEM, Locale.GERMANY)
        assertTrue(usSystem.contains("2026"))
        assertTrue(deSystem.contains("2026"))
        assertNotEquals(usSystem, deSystem)

        val lateUtc = Instant.parse("2026-12-07T23:30:00Z").toEpochMilli()
        assertEquals("2026-12-07", formatCalendarDate(lateUtc, DateFormatPreference.ISO8601, utc, Locale.US))
        assertEquals("2026-12-08", formatCalendarDate(lateUtc, DateFormatPreference.ISO8601, ZoneId.of("Asia/Tokyo"), Locale.US))
    }

    @Test
    fun computePlaybackEndsAtHandlesSpeedsClampingAndUnknownDuration() {
        val nowMs = Instant.parse("2026-12-07T21:00:00Z").toEpochMilli()
        val oneHourMs = 3_600_000L

        assertNull(computePlaybackEndsAtEpochMs(nowMs, 0L, 0L, 1.0f))
        assertNull(computePlaybackEndsAtEpochMs(nowMs, 0L, -500L, 1.0f))

        assertEquals(nowMs + 2_700_000L, computePlaybackEndsAtEpochMs(nowMs, 900_000L, oneHourMs, 1.0f))
        assertEquals(nowMs + 7_200_000L, computePlaybackEndsAtEpochMs(nowMs, 0L, oneHourMs, 0.5f))
        assertEquals(nowMs + 2_400_000L, computePlaybackEndsAtEpochMs(nowMs, 0L, oneHourMs, 1.5f))
        assertEquals(nowMs + 1_800_000L, computePlaybackEndsAtEpochMs(nowMs, 0L, oneHourMs, 2.0f))

        assertEquals(nowMs + oneHourMs, computePlaybackEndsAtEpochMs(nowMs, -10_000L, oneHourMs, 1.0f))
        assertEquals(nowMs, computePlaybackEndsAtEpochMs(nowMs, oneHourMs + 5_000L, oneHourMs, 1.0f))
        assertEquals(nowMs + oneHourMs, computePlaybackEndsAtEpochMs(nowMs, 0L, oneHourMs, 0f))
        assertEquals(nowMs + oneHourMs, computePlaybackEndsAtEpochMs(nowMs, 0L, oneHourMs, Float.NaN))
    }

    @Test
    fun formatCrashLogForDisplayFormatsTimestampAndPreservesInvalidInputs() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val utc = ZoneId.of("UTC")
        val rawReport =
            "Time: 2026-12-06T19:45:00Z\nVersion: 0.1.0\nDevice: Test TV\n\nIllegalStateException: synthetic crash"

        assertEquals(
            "Time: 06.12.2026 19:45\nVersion: 0.1.0\nDevice: Test TV\n\nIllegalStateException: synthetic crash",
            formatCrashLogForDisplay(
                rawCrashLog = rawReport,
                context = context,
                timeFormat = TimeFormatPreference.HOUR24,
                dateFormat = DateFormatPreference.DAY_MONTH_YEAR,
                zoneId = utc,
                locale = Locale.US,
            ),
        )

        val invalidInputs =
            listOf(
                "Time: not-a-timestamp\nVersion: 0.1.0",
                "RuntimeException: boom",
                "Time: +1000000000-01-01T00:00:00Z\nVersion: 0.1.0",
            )
        for (input in invalidInputs) {
            assertEquals(
                input,
                formatCrashLogForDisplay(
                    rawCrashLog = input,
                    context = context,
                    timeFormat = TimeFormatPreference.HOUR24,
                    dateFormat = DateFormatPreference.ISO8601,
                    zoneId = utc,
                    locale = Locale.US,
                ),
            )
        }
    }

    @Test
    fun tvIdleScreenRollsOverClockAndDateAtMidnightAndReactsToPreferenceChanges() {
        var fakeNowMs =
            LocalDateTime
                .of(2026, 12, 7, 23, 59, 30)
                .atZone(ZoneId.systemDefault())
                .toInstant()
                .toEpochMilli()
        val nowProvider: () -> Long = { fakeNowMs }
        var timeFormat by mutableStateOf(TimeFormatPreference.HOUR24)
        var dateFormat by mutableStateOf(DateFormatPreference.ISO8601)

        composeRule.mainClock.autoAdvance = false
        try {
            composeRule.setContent {
                ButterfinTheme {
                    TvIdleScreen(
                        homeRails = emptyList(),
                        loadIdleBackdrops = { emptyList() },
                        timeFormat = timeFormat,
                        dateFormat = dateFormat,
                        nowMsProvider = nowProvider,
                    )
                }
            }
            composeRule.mainClock.advanceTimeByFrame()
            composeRule.waitForIdle()

            composeRule.onNodeWithTag(IDLE_CLOCK_TEST_TAG).assertIsDisplayed().assertTextEquals("23:59")
            composeRule.onNodeWithTag(IDLE_DATE_TEST_TAG).assertIsDisplayed().assertTextEquals("2026-12-07")

            fakeNowMs += 30_000L
            composeRule.mainClock.advanceTimeBy(30_100L)
            composeRule.waitForIdle()

            composeRule.onNodeWithTag(IDLE_CLOCK_TEST_TAG).assertIsDisplayed().assertTextEquals("00:00")
            composeRule.onNodeWithTag(IDLE_DATE_TEST_TAG).assertIsDisplayed().assertTextEquals("2026-12-08")

            composeRule.runOnIdle {
                timeFormat = TimeFormatPreference.HOUR12
                dateFormat = DateFormatPreference.DAY_MONTH_YEAR
                Snapshot.sendApplyNotifications()
            }
            composeRule.mainClock.advanceTimeByFrame()
            composeRule.waitForIdle()

            composeRule.onNodeWithTag(IDLE_CLOCK_TEST_TAG).assertIsDisplayed().assertTextEquals("12:00 AM")
            composeRule.onNodeWithTag(IDLE_DATE_TEST_TAG).assertIsDisplayed().assertTextEquals("08.12.2026")
        } finally {
            composeRule.mainClock.autoAdvance = true
        }
    }

    @Test
    fun playerEndsAtStabilizesHysteresisAndUpdatesForScrubSpeedFormatAndZeroDuration() {
        val baseMinuteMs =
            LocalDateTime
                .of(2026, 12, 7, 21, 15, 0)
                .atZone(ZoneId.systemDefault())
                .toInstant()
                .toEpochMilli()
        val endMinuteMs = baseMinuteMs + 3_600_000L
        assertEquals(
            endMinuteMs,
            resolveStabilizedEndsAtMinuteEpochMs(endMinuteMs - 15L, endMinuteMs, applyHysteresis = true),
        )
        assertEquals(
            endMinuteMs,
            resolveStabilizedEndsAtMinuteEpochMs(endMinuteMs - 2_000L, endMinuteMs, applyHysteresis = true),
        )
        assertEquals(
            endMinuteMs - 60_000L,
            resolveStabilizedEndsAtMinuteEpochMs(endMinuteMs - 2_001L, endMinuteMs, applyHysteresis = true),
        )
        assertEquals(
            endMinuteMs,
            resolveStabilizedEndsAtMinuteEpochMs(endMinuteMs + 61_999L, endMinuteMs, applyHysteresis = true),
        )
        assertEquals(
            endMinuteMs + 60_000L,
            resolveStabilizedEndsAtMinuteEpochMs(endMinuteMs + 62_000L, endMinuteMs, applyHysteresis = true),
        )
        assertEquals(
            endMinuteMs - 60_000L,
            resolveStabilizedEndsAtMinuteEpochMs(endMinuteMs - 15L, endMinuteMs, applyHysteresis = false),
        )

        val timeline =
            PlayerTimelineHolder(
                initialPositionMs = 0L,
                initialDurationMs = 3_600_000L,
            )
        var speed by mutableStateOf(PlaybackSpeed.X1_0)
        var timeFormat by mutableStateOf(TimeFormatPreference.HOUR24)
        val nowProvider: () -> Long = { baseMinuteMs + 5L }

        composeRule.setContent {
            ButterfinTheme {
                PlayerEndsAtLabel(
                    timeline = timeline,
                    playbackSpeed = speed.multiplier,
                    isPlaying = true,
                    timeFormat = timeFormat,
                    style = TextStyle.Default,
                    color = Color.White,
                    nowMsProvider = nowProvider,
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(PLAYER_ENDS_AT_TEST_TAG).assertIsDisplayed().assertTextEquals("Ends at 22:15")

        composeRule.runOnIdle {
            timeline.scrubPreviewMs = 1_200_000L
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(PLAYER_ENDS_AT_TEST_TAG).assertIsDisplayed().assertTextEquals("Ends at 21:55")

        composeRule.runOnIdle {
            timeline.scrubPreviewMs = null
            speed = PlaybackSpeed.X2_0
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(PLAYER_ENDS_AT_TEST_TAG).assertIsDisplayed().assertTextEquals("Ends at 21:45")

        composeRule.runOnIdle {
            timeFormat = TimeFormatPreference.HOUR12
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(PLAYER_ENDS_AT_TEST_TAG).assertIsDisplayed().assertTextEquals("Ends at 9:45 PM")

        composeRule.runOnIdle {
            timeline.durationMs = 0L
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(PLAYER_ENDS_AT_TEST_TAG).assertDoesNotExist()
    }

    @Test
    fun playerEndsAtPausedTimerAlignsToEndsAtBoundarySeeksStopsWhenInactiveAndHandlesBackwardClock() {
        var fakeNowMs =
            LocalDateTime
                .of(2026, 12, 7, 21, 0, 0)
                .atZone(ZoneId.systemDefault())
                .toInstant()
                .toEpochMilli()
        val timeline =
            PlayerTimelineHolder(
                initialPositionMs = 0L,
                initialDurationMs = 640_000L,
            )
        var isActive by mutableStateOf(true)
        val nowProvider: () -> Long = { fakeNowMs }

        composeRule.mainClock.autoAdvance = false
        try {
            composeRule.setContent {
                ButterfinTheme {
                    PlayerEndsAtLabel(
                        timeline = timeline,
                        playbackSpeed = PlaybackSpeed.X1_0.multiplier,
                        isPlaying = false,
                        timeFormat = TimeFormatPreference.HOUR24,
                        style = TextStyle.Default,
                        color = Color.White,
                        isActive = isActive,
                        nowMsProvider = nowProvider,
                    )
                }
            }
            composeRule.mainClock.advanceTimeByFrame()
            composeRule.waitForIdle()

            composeRule
                .onNodeWithTag(PLAYER_ENDS_AT_TEST_TAG)
                .assertIsDisplayed()
                .assertTextEquals("Ends at 21:10")

            fakeNowMs += 20_000L
            composeRule.mainClock.advanceTimeBy(20_100L)
            composeRule.waitForIdle()

            composeRule
                .onNodeWithTag(PLAYER_ENDS_AT_TEST_TAG)
                .assertIsDisplayed()
                .assertTextEquals("Ends at 21:11")

            composeRule.runOnIdle {
                timeline.positionMs = 15_000L
                Snapshot.sendApplyNotifications()
            }
            composeRule.mainClock.advanceTimeBy(32L)
            composeRule.waitForIdle()

            composeRule
                .onNodeWithTag(PLAYER_ENDS_AT_TEST_TAG)
                .assertIsDisplayed()
                .assertTextEquals("Ends at 21:10")

            fakeNowMs += 15_000L
            composeRule.mainClock.advanceTimeBy(15_100L)
            composeRule.waitForIdle()

            composeRule
                .onNodeWithTag(PLAYER_ENDS_AT_TEST_TAG)
                .assertIsDisplayed()
                .assertTextEquals("Ends at 21:11")

            composeRule.runOnIdle {
                isActive = false
                Snapshot.sendApplyNotifications()
            }
            composeRule.mainClock.advanceTimeBy(32L)
            composeRule.waitForIdle()

            fakeNowMs += 120_000L
            composeRule.mainClock.advanceTimeBy(120_100L)
            composeRule.waitForIdle()

            composeRule
                .onNodeWithTag(PLAYER_ENDS_AT_TEST_TAG)
                .assertIsDisplayed()
                .assertTextEquals("Ends at 21:11")

            composeRule.runOnIdle {
                isActive = true
                Snapshot.sendApplyNotifications()
            }
            composeRule.mainClock.advanceTimeBy(32L)
            composeRule.waitForIdle()

            composeRule
                .onNodeWithTag(PLAYER_ENDS_AT_TEST_TAG)
                .assertIsDisplayed()
                .assertTextEquals("Ends at 21:13")

            fakeNowMs -= 180_000L
            composeRule.mainClock.advanceTimeBy(60_100L)
            composeRule.waitForIdle()

            composeRule
                .onNodeWithTag(PLAYER_ENDS_AT_TEST_TAG)
                .assertIsDisplayed()
                .assertTextEquals("Ends at 21:10")
        } finally {
            composeRule.mainClock.autoAdvance = true
        }
    }

    @Test
    fun tvSettingsAppearanceDateTimePickerDispatchesAndRestoresFocus() {
        val events = mutableListOf<AppEvent>()
        var settings by mutableStateOf(DEFAULT_APP_SETTINGS)
        val appearanceCategory = composeRule.activity.getString(R.string.settings_category_appearance)
        val dateTimeGroup = composeRule.activity.getString(R.string.settings_group_date_time)
        val timeFormatLabel = composeRule.activity.getString(R.string.settings_time_format_label)
        val hour24Option = composeRule.activity.getString(R.string.settings_time_format_24h, "14:07")
        val hour12Option = composeRule.activity.getString(R.string.settings_time_format_12h, "2:07 PM")

        composeRule.setContent {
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
                        session = testSession(),
                        settings = settings,
                        bitrateOptions = listOf(BitrateOption(null)),
                        seekIntervalOptions = listOf(10u),
                        idleTimeoutOptions = listOf(IdleTimeoutOption(minutes = 5u)),
                        dispatch = { event ->
                            events.add(event)
                            when (event) {
                                is AppEvent.SetTimeFormat -> {
                                    settings = settings.copy(timeFormat = event.format)
                                }

                                else -> Unit
                            }
                        },
                        railFocus = railFocus,
                        initialFocus = initialFocus,
                    )
                }
            }
        }
        composeRule.waitForIdle()

        repeat(2) {
            sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
            composeRule.waitForIdle()
        }
        composeRule.onNodeWithText(appearanceCategory).assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_RIGHT)
        composeRule.waitForIdle()
        repeat(3) {
            sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
            composeRule.waitForIdle()
        }

        composeRule.onNodeWithText(dateTimeGroup).assertIsDisplayed()
        val timeRow = composeRule.onNodeWithText(timeFormatLabel)
        timeRow.assertIsDisplayed().assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()
        val inOverlay = hasAnyAncestor(hasTestTag(OPTION_PICKER_OVERLAY_TEST_TAG))
        composeRule.onNodeWithTag(OPTION_PICKER_OVERLAY_TEST_TAG).assertIsDisplayed()
        composeRule.onNode(hasText(hour24Option) and inOverlay).assertIsDisplayed()
        composeRule.onNode(hasText(hour12Option) and inOverlay).assertIsDisplayed()

        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        composeRule.onNode(hasText(hour24Option) and inOverlay).assertIsFocused()
        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(OPTION_PICKER_OVERLAY_TEST_TAG).assertDoesNotExist()
        timeRow.assertIsFocused()
        composeRule.onNodeWithText(hour24Option).assertIsDisplayed()
        assertEquals(listOf<AppEvent>(AppEvent.SetTimeFormat(TimeFormatPreference.HOUR24)), events)
    }

    private fun sendKey(keyCode: Int) {
        composeRule.runOnUiThread {
            val activity = composeRule.activity
            activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
            activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
        }
    }
}
