package dev.butterfin.app.ui

import android.content.Context
import android.provider.Settings
import android.text.format.DateFormat
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.annotation.OptIn
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.SideEffect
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
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.media3.common.util.UnstableApi
import androidx.test.core.app.ApplicationProvider
import dev.butterfin.app.R
import dev.butterfin.app.state.AppEvent
import dev.butterfin.app.state.DEFAULT_APP_SETTINGS
import dev.butterfin.app.ui.mobile.MobileSettingsScreen
import dev.butterfin.app.ui.player.PLAYER_ENDS_AT_TEST_TAG
import dev.butterfin.app.ui.player.PlaybackSpeed
import dev.butterfin.app.ui.player.PlayerController
import dev.butterfin.app.ui.player.PlayerEndsAtLabel
import dev.butterfin.app.ui.player.PlayerScreenContent
import dev.butterfin.app.ui.player.PlayerTimelineHolder
import dev.butterfin.app.ui.player.rememberPlayerController
import dev.butterfin.app.ui.player.resolveStabilizedEndsAtMinuteEpochMs
import dev.butterfin.app.ui.shared.ButterfinTheme
import dev.butterfin.app.ui.shared.computePlaybackEndsAtEpochMs
import dev.butterfin.app.ui.shared.formatCalendarDate
import dev.butterfin.app.ui.shared.formatClockTime
import dev.butterfin.app.ui.shared.formatCrashLogForDisplay
import dev.butterfin.app.ui.shared.formatDateTime
import dev.butterfin.app.ui.tv.IDLE_CLOCK_TEST_TAG
import dev.butterfin.app.ui.tv.IDLE_DATE_TEST_TAG
import dev.butterfin.app.ui.tv.OPTION_PICKER_OVERLAY_TEST_TAG
import dev.butterfin.app.ui.tv.TV_SETTINGS_CATEGORY_DEBOUNCE_MS
import dev.butterfin.app.ui.tv.TvIdleScreen
import dev.butterfin.app.ui.tv.TvSettingsScreen
import org.junit.Assert.assertEquals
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
import uniffi.butterfin_core.ItemSubtitle
import uniffi.butterfin_core.MediaStreamInfo
import uniffi.butterfin_core.PlayMethod
import uniffi.butterfin_core.PlaybackPlan
import uniffi.butterfin_core.ServerEndpointKind
import uniffi.butterfin_core.SessionSummary
import uniffi.butterfin_core.SubtitleSelection
import uniffi.butterfin_core.TimeFormatPreference
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Date
import java.util.Locale
import java.util.TimeZone

@OptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "en-rUS-w960dp-h540dp-land-television-xhdpi")
class DateTimeFormattingTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun formatClockTimeHonorsAllPreferencesSystemSettingAndTimeZones() {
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

        val kolkata = ZoneId.of("Asia/Kolkata")
        assertEquals("19:37", formatClockTime(context, afternoon, TimeFormatPreference.HOUR24, kolkata, Locale.US))
        val plusTwo = ZoneOffset.ofHours(2)
        assertEquals("16:07", formatClockTime(context, afternoon, TimeFormatPreference.HOUR24, plusTwo, Locale.US))

        val previousSystemSetting = Settings.System.getString(context.contentResolver, Settings.System.TIME_12_24)
        try {
            Settings.System.putString(context.contentResolver, Settings.System.TIME_12_24, "24")
            val systemFormat24 = DateFormat.getTimeFormat(context)
            systemFormat24.timeZone = TimeZone.getTimeZone(utc)
            val expected24 = systemFormat24.format(Date(afternoon))
            assertTrue(DateFormat.is24HourFormat(context))
            assertEquals(expected24, formatClockTime(context, afternoon, TimeFormatPreference.SYSTEM, utc, Locale.US))

            Settings.System.putString(context.contentResolver, Settings.System.TIME_12_24, "12")
            val systemFormat12 = DateFormat.getTimeFormat(context)
            systemFormat12.timeZone = TimeZone.getTimeZone(utc)
            val expected12 = systemFormat12.format(Date(afternoon))
            assertEquals(expected12, formatClockTime(context, afternoon, TimeFormatPreference.SYSTEM, utc, Locale.US))
        } finally {
            Settings.System.putString(context.contentResolver, Settings.System.TIME_12_24, previousSystemSetting)
        }
    }

    @Test
    fun formatCalendarDateHonorsAllPreferencesLocalesAndTimeZoneRollover() {
        val sampleDate = LocalDate.of(2026, 12, 7)

        assertEquals("07.12.2026", formatCalendarDate(sampleDate, DateFormatPreference.DAY_MONTH_YEAR, Locale.US))
        assertEquals("12/07/2026", formatCalendarDate(sampleDate, DateFormatPreference.MONTH_DAY_YEAR, Locale.US))
        assertEquals("2026-12-07", formatCalendarDate(sampleDate, DateFormatPreference.ISO8601, Locale.US))

        val expectedUs = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(Locale.US).format(sampleDate)
        val expectedDe = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(Locale.GERMANY).format(sampleDate)
        assertEquals(expectedUs, formatCalendarDate(sampleDate, DateFormatPreference.SYSTEM, Locale.US))
        assertEquals(expectedDe, formatCalendarDate(sampleDate, DateFormatPreference.SYSTEM, Locale.GERMANY))

        val lateUtc = Instant.parse("2026-12-07T23:30:00Z").toEpochMilli()
        assertEquals(
            "2026-12-07",
            formatCalendarDate(lateUtc, DateFormatPreference.ISO8601, ZoneId.of("UTC"), Locale.US),
        )
        assertEquals(
            "2026-12-08",
            formatCalendarDate(lateUtc, DateFormatPreference.ISO8601, ZoneId.of("Asia/Tokyo"), Locale.US),
        )
    }

    @Test
    fun computePlaybackEndsAtHandlesSpeedsClampingUnknownDurationAndMidnightRollover() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val utc = ZoneId.of("UTC")
        val nowMs = Instant.parse("2026-12-07T21:00:00Z").toEpochMilli()
        val oneHourMs = 3_600_000L

        assertNull(computePlaybackEndsAtEpochMs(nowMs, 0L, 0L, 1.0f))
        assertNull(computePlaybackEndsAtEpochMs(nowMs, 0L, -500L, 1.0f))

        assertEquals(
            nowMs + 2_700_000L,
            computePlaybackEndsAtEpochMs(nowMs, 900_000L, oneHourMs, 1.0f),
        )
        assertEquals(
            nowMs + 7_200_000L,
            computePlaybackEndsAtEpochMs(nowMs, 0L, oneHourMs, 0.5f),
        )
        assertEquals(
            nowMs + 2_400_000L,
            computePlaybackEndsAtEpochMs(nowMs, 0L, oneHourMs, 1.5f),
        )
        assertEquals(
            nowMs + 1_800_000L,
            computePlaybackEndsAtEpochMs(nowMs, 0L, oneHourMs, 2.0f),
        )

        assertEquals(
            nowMs + oneHourMs,
            computePlaybackEndsAtEpochMs(nowMs, -10_000L, oneHourMs, 1.0f),
        )
        assertEquals(
            nowMs,
            computePlaybackEndsAtEpochMs(nowMs, oneHourMs + 5_000L, oneHourMs, 1.0f),
        )
        assertEquals(
            nowMs + oneHourMs,
            computePlaybackEndsAtEpochMs(nowMs, 0L, oneHourMs, 0f),
        )
        assertEquals(
            nowMs + oneHourMs,
            computePlaybackEndsAtEpochMs(nowMs, 0L, oneHourMs, Float.NaN),
        )

        val lateNowMs = Instant.parse("2026-12-07T23:30:00Z").toEpochMilli()
        val rolledEndsAt = computePlaybackEndsAtEpochMs(lateNowMs, 0L, oneHourMs, 1.0f)!!
        assertEquals("00:30", formatClockTime(context, rolledEndsAt, TimeFormatPreference.HOUR24, utc, Locale.US))
        assertEquals("12:30 AM", formatClockTime(context, rolledEndsAt, TimeFormatPreference.HOUR12, utc, Locale.US))

        val newYork = ZoneId.of("America/New_York")
        val springForwardNowMs =
            ZonedDateTime.of(2026, 3, 8, 1, 30, 0, 0, newYork).toInstant().toEpochMilli()
        val springForwardEndsAt = computePlaybackEndsAtEpochMs(springForwardNowMs, 0L, oneHourMs, 1.0f)!!
        assertEquals("03:30", formatClockTime(context, springForwardEndsAt, TimeFormatPreference.HOUR24, newYork, Locale.US))
        assertEquals("3:30 AM", formatClockTime(context, springForwardEndsAt, TimeFormatPreference.HOUR12, newYork, Locale.US))

        val fallBackNowMs =
            ZonedDateTime.of(2026, 11, 1, 1, 30, 0, 0, newYork).toInstant().toEpochMilli()
        val fallBackEndsAt = computePlaybackEndsAtEpochMs(fallBackNowMs, 0L, oneHourMs, 1.0f)!!
        assertEquals("01:30", formatClockTime(context, fallBackEndsAt, TimeFormatPreference.HOUR24, newYork, Locale.US))
        assertEquals("1:30 AM", formatClockTime(context, fallBackEndsAt, TimeFormatPreference.HOUR12, newYork, Locale.US))
    }

    @Test
    fun formatCrashLogForDisplayFormatsTimestampWithoutMutatingRawReportAndPreservesInvalidInputs() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val utc = ZoneId.of("UTC")
        val rawReport =
            "Time: 2026-12-06T19:45:00Z\nVersion: 0.1.0\nDevice: Test TV\n\nIllegalStateException: synthetic crash"

        val formattedDmy24 =
            formatCrashLogForDisplay(
                rawCrashLog = rawReport,
                context = context,
                timeFormat = TimeFormatPreference.HOUR24,
                dateFormat = DateFormatPreference.DAY_MONTH_YEAR,
                zoneId = utc,
                locale = Locale.US,
            )
        assertEquals(
            "Time: 06.12.2026 19:45\nVersion: 0.1.0\nDevice: Test TV\n\nIllegalStateException: synthetic crash",
            formattedDmy24,
        )
        assertTrue(rawReport.startsWith("Time: 2026-12-06T19:45:00Z"))

        val formattedIso12 =
            formatCrashLogForDisplay(
                rawCrashLog = rawReport,
                context = context,
                timeFormat = TimeFormatPreference.HOUR12,
                dateFormat = DateFormatPreference.ISO8601,
                zoneId = utc,
                locale = Locale.US,
            )
        assertEquals(
            "Time: 2026-12-06 7:45 PM\nVersion: 0.1.0\nDevice: Test TV\n\nIllegalStateException: synthetic crash",
            formattedIso12,
        )
        assertEquals(
            "2026-12-06 7:45 PM",
            formatDateTime(
                context = context,
                epochMs = Instant.parse("2026-12-06T19:45:00Z").toEpochMilli(),
                timeFormat = TimeFormatPreference.HOUR12,
                dateFormat = DateFormatPreference.ISO8601,
                zoneId = utc,
                locale = Locale.US,
            ),
        )

        val unparsed = "Time: not-a-timestamp\nVersion: 0.1.0"
        assertEquals(
            unparsed,
            formatCrashLogForDisplay(
                rawCrashLog = unparsed,
                context = context,
                timeFormat = TimeFormatPreference.HOUR24,
                dateFormat = DateFormatPreference.ISO8601,
                zoneId = utc,
                locale = Locale.US,
            ),
        )
        val noHeader = "RuntimeException: boom"
        assertEquals(
            noHeader,
            formatCrashLogForDisplay(
                rawCrashLog = noHeader,
                context = context,
                timeFormat = TimeFormatPreference.HOUR24,
                dateFormat = DateFormatPreference.ISO8601,
                zoneId = utc,
                locale = Locale.US,
            ),
        )
        val outOfRangeTimestamp = "Time: +1000000000-01-01T00:00:00Z\nVersion: 0.1.0"
        assertEquals(
            outOfRangeTimestamp,
            formatCrashLogForDisplay(
                rawCrashLog = outOfRangeTimestamp,
                context = context,
                timeFormat = TimeFormatPreference.HOUR24,
                dateFormat = DateFormatPreference.ISO8601,
                zoneId = utc,
                locale = Locale.US,
            ),
        )
    }

    @Test
    fun tvIdleScreenFormatsClockAndDateAndReactsToPreferenceChanges() {
        val fixedNowMs =
            LocalDateTime
                .of(2026, 12, 7, 21, 5)
                .atZone(ZoneId.systemDefault())
                .toInstant()
                .toEpochMilli()
        var timeFormat by mutableStateOf(TimeFormatPreference.HOUR24)
        var dateFormat by mutableStateOf(DateFormatPreference.DAY_MONTH_YEAR)

        composeRule.setContent {
            ButterfinTheme {
                TvIdleScreen(
                    homeRails = emptyList(),
                    loadIdleBackdrops = { emptyList() },
                    timeFormat = timeFormat,
                    dateFormat = dateFormat,
                    nowMsProvider = { fixedNowMs },
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(IDLE_CLOCK_TEST_TAG).assertIsDisplayed().assertTextEquals("21:05")
        composeRule.onNodeWithTag(IDLE_DATE_TEST_TAG).assertIsDisplayed().assertTextEquals("07.12.2026")

        composeRule.runOnIdle {
            timeFormat = TimeFormatPreference.HOUR12
            dateFormat = DateFormatPreference.ISO8601
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(IDLE_CLOCK_TEST_TAG).assertIsDisplayed().assertTextEquals("9:05 PM")
        composeRule.onNodeWithTag(IDLE_DATE_TEST_TAG).assertIsDisplayed().assertTextEquals("2026-12-07")
    }

    @Test
    fun tvIdleScreenRollsOverClockAndDateAtMidnight() {
        var fakeNowMs =
            LocalDateTime
                .of(2026, 12, 7, 23, 59, 30)
                .atZone(ZoneId.systemDefault())
                .toInstant()
                .toEpochMilli()
        val nowProvider: () -> Long = { fakeNowMs }

        composeRule.mainClock.autoAdvance = false
        try {
            composeRule.setContent {
                ButterfinTheme {
                    TvIdleScreen(
                        homeRails = emptyList(),
                        loadIdleBackdrops = { emptyList() },
                        timeFormat = TimeFormatPreference.HOUR24,
                        dateFormat = DateFormatPreference.ISO8601,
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
        } finally {
            composeRule.mainClock.autoAdvance = true
        }
    }

    @Test
    fun playerEndsAtUpdatesForFormatSpeedScrubAndIsolatesParentFromHalfSecondTicks() {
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

        var fakeNowMs = baseMinuteMs + 5L
        val timeline =
            PlayerTimelineHolder(
                initialPositionMs = 0L,
                initialDurationMs = 3_600_000L,
            )
        var speed by mutableStateOf(PlaybackSpeed.X1_0)
        var timeFormat by mutableStateOf(TimeFormatPreference.HOUR24)
        var parentRecompositions = 0
        val nowProvider: () -> Long = { fakeNowMs }

        composeRule.setContent {
            ButterfinTheme {
                SideEffect { parentRecompositions += 1 }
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

        assertEquals(1, parentRecompositions)
        composeRule
            .onNodeWithTag(PLAYER_ENDS_AT_TEST_TAG)
            .assertIsDisplayed()
            .assertTextEquals("Ends at 22:15")

        repeat(10) { tick ->
            composeRule.runOnIdle {
                fakeNowMs += if (tick % 2 == 0) 485L else 515L
                timeline.positionMs += 500L
            }
            composeRule.waitForIdle()
            composeRule
                .onNodeWithTag(PLAYER_ENDS_AT_TEST_TAG)
                .assertIsDisplayed()
                .assertTextEquals("Ends at 22:15")
        }
        assertEquals(1, parentRecompositions)

        composeRule.runOnIdle {
            timeline.scrubPreviewMs = 1_200_000L
        }
        composeRule.waitForIdle()
        assertEquals(1, parentRecompositions)
        composeRule
            .onNodeWithTag(PLAYER_ENDS_AT_TEST_TAG)
            .assertIsDisplayed()
            .assertTextEquals("Ends at 21:55")

        composeRule.runOnIdle {
            timeline.scrubPreviewMs = null
            speed = PlaybackSpeed.X2_0
        }
        composeRule.waitForIdle()
        composeRule
            .onNodeWithTag(PLAYER_ENDS_AT_TEST_TAG)
            .assertIsDisplayed()
            .assertTextEquals("Ends at 21:45")

        composeRule.runOnIdle {
            timeFormat = TimeFormatPreference.HOUR12
        }
        composeRule.waitForIdle()
        composeRule
            .onNodeWithTag(PLAYER_ENDS_AT_TEST_TAG)
            .assertIsDisplayed()
            .assertTextEquals("Ends at 9:45 PM")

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
    fun playerScreenShowsEndsAtInHudOnTvAndMobileAndRespondsToSpeedChanges() {
        val fixedNowMs =
            LocalDateTime
                .of(2026, 12, 7, 21, 0, 0)
                .atZone(ZoneId.systemDefault())
                .toInstant()
                .toEpochMilli()
        var isTv by mutableStateOf(true)
        var timeFormat by mutableStateOf(TimeFormatPreference.HOUR24)
        var controllerRef: PlayerController? = null
        val nowProvider: () -> Long = { fixedNowMs }

        composeRule.setContent {
            ButterfinTheme {
                val plan = samplePlayerPlan(durationMs = 3_600_000UL)
                val controller =
                    rememberPlayerController(
                        plan = plan,
                        isReloading = false,
                        dispatch = {},
                        isTv = isTv,
                    )
                controllerRef = controller
                PlayerScreenContent(
                    plan = plan,
                    controller = controller,
                    isReloading = false,
                    reloadError = null,
                    isTv = isTv,
                    timeFormat = timeFormat,
                    nowMsProvider = nowProvider,
                )
            }
        }
        composeRule.waitForIdle()

        composeRule
            .onNodeWithTag(PLAYER_ENDS_AT_TEST_TAG)
            .assertIsDisplayed()
            .assertTextEquals("Ends at 22:00")

        composeRule.runOnIdle {
            controllerRef?.selectPlaybackSpeed(PlaybackSpeed.X1_5)
        }
        composeRule.waitForIdle()
        composeRule
            .onNodeWithTag(PLAYER_ENDS_AT_TEST_TAG)
            .assertIsDisplayed()
            .assertTextEquals("Ends at 21:40")

        composeRule.runOnIdle {
            isTv = false
            timeFormat = TimeFormatPreference.HOUR12
        }
        composeRule.waitForIdle()
        composeRule
            .onNodeWithTag(PLAYER_ENDS_AT_TEST_TAG)
            .assertIsDisplayed()
            .assertTextEquals("Ends at 9:40 PM")

        composeRule.runOnIdle {
            controllerRef?.setSpeedHoldBoost(true)
        }
        composeRule.waitForIdle()
        composeRule
            .onNodeWithTag(PLAYER_ENDS_AT_TEST_TAG)
            .assertIsDisplayed()
            .assertTextEquals("Ends at 9:30 PM")

        composeRule.runOnIdle {
            controllerRef?.setSpeedHoldBoost(false)
        }
        composeRule.waitForIdle()
        composeRule
            .onNodeWithTag(PLAYER_ENDS_AT_TEST_TAG)
            .assertIsDisplayed()
            .assertTextEquals("Ends at 9:40 PM")
    }

    @Test
    fun tvSettingsAppearanceDateTimePickersDispatchRestoreFocusAndFormatCrashLog() {
        val events = mutableListOf<AppEvent>()
        var settings by mutableStateOf(DEFAULT_APP_SETTINGS)
        val appearanceCategory = composeRule.activity.getString(R.string.settings_category_appearance)
        val aboutCategory = composeRule.activity.getString(R.string.settings_about_section)
        val dateTimeGroup = composeRule.activity.getString(R.string.settings_group_date_time)
        val timeFormatLabel = composeRule.activity.getString(R.string.settings_time_format_label)
        val dateFormatLabel = composeRule.activity.getString(R.string.settings_date_format_label)
        val hour24Option = composeRule.activity.getString(R.string.settings_time_format_24h, "14:07")
        val hour12Option = composeRule.activity.getString(R.string.settings_time_format_12h, "2:07 PM")
        val dmyOption = composeRule.activity.getString(R.string.settings_date_format_dmy, "07.12.2026")
        val isoOption = composeRule.activity.getString(R.string.settings_date_format_iso, "2026-12-07")
        val crashInstant =
            LocalDateTime
                .of(2026, 12, 6, 19, 45)
                .atZone(ZoneId.systemDefault())
                .toInstant()
        val rawCrashLog = "Time: $crashInstant\nIllegalStateException: synthetic crash"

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
                        session = sampleSession(),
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

                                is AppEvent.SetDateFormat -> {
                                    settings = settings.copy(dateFormat = event.format)
                                }

                                else -> Unit
                            }
                        },
                        railFocus = railFocus,
                        initialFocus = initialFocus,
                        lastCrashLog = rawCrashLog,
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
        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()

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

        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        val dateRow = composeRule.onNodeWithText(dateFormatLabel)
        dateRow.assertIsDisplayed().assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()
        composeRule.onNode(hasText(dmyOption) and inOverlay).assertIsDisplayed()
        composeRule.onNode(hasText(isoOption) and inOverlay).assertIsDisplayed()

        repeat(3) {
            sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
            composeRule.waitForIdle()
        }
        composeRule.onNode(hasText(isoOption) and inOverlay).assertIsFocused()
        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(OPTION_PICKER_OVERLAY_TEST_TAG).assertDoesNotExist()
        dateRow.assertIsFocused()
        composeRule.onNodeWithText(isoOption).assertIsDisplayed()

        assertEquals(
            listOf<AppEvent>(
                AppEvent.SetTimeFormat(TimeFormatPreference.HOUR24),
                AppEvent.SetDateFormat(DateFormatPreference.ISO8601),
            ),
            events,
        )

        sendKey(KeyEvent.KEYCODE_DPAD_LEFT)
        composeRule.waitForIdle()
        repeat(2) {
            sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
            composeRule.waitForIdle()
        }
        composeRule.onNodeWithText(aboutCategory).assertIsFocused().assertIsSelected()
        composeRule.mainClock.advanceTimeBy(TV_SETTINGS_CATEGORY_DEBOUNCE_MS + 20L)
        composeRule.waitForIdle()

        composeRule
            .onNodeWithText("Time: 2026-12-06 19:45\nIllegalStateException: synthetic crash")
            .assertIsDisplayed()
    }

    @Test
    fun mobileSettingsAppearanceUpdatesHubSummaryAndDispatchesDateTimeEvents() {
        val events = mutableListOf<AppEvent>()
        var settings by mutableStateOf(DEFAULT_APP_SETTINGS)
        val appearanceCategory = composeRule.activity.getString(R.string.settings_category_appearance)
        val dateTimeGroup = composeRule.activity.getString(R.string.settings_group_date_time)
        val timeFormatLabel = composeRule.activity.getString(R.string.settings_time_format_label)
        val dateFormatLabel = composeRule.activity.getString(R.string.settings_date_format_label)
        val hour24Option = composeRule.activity.getString(R.string.settings_time_format_24h, "14:07")
        val hour24Short = composeRule.activity.getString(R.string.settings_time_format_short_24h)
        val dmyOption = composeRule.activity.getString(R.string.settings_date_format_dmy, "07.12.2026")
        val dmyShort = composeRule.activity.getString(R.string.settings_date_format_short_dmy)
        val backLabel = composeRule.activity.getString(R.string.action_back)

        composeRule.setContent {
            ButterfinTheme {
                MobileSettingsScreen(
                    session = sampleSession(),
                    settings = settings,
                    bitrateOptions = listOf(BitrateOption(null)),
                    seekIntervalOptions = listOf(10u),
                    dispatch = { event ->
                        events.add(event)
                        when (event) {
                            is AppEvent.SetTimeFormat -> {
                                settings = settings.copy(timeFormat = event.format)
                            }

                            is AppEvent.SetDateFormat -> {
                                settings = settings.copy(dateFormat = event.format)
                            }

                            else -> Unit
                        }
                    },
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Lavender").assertIsDisplayed()
        composeRule.onNodeWithText(appearanceCategory).performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText(dateTimeGroup).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText(timeFormatLabel).performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText(hour24Option).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText(hour24Short).assertIsDisplayed()
        composeRule.onNodeWithText("14:07").assertIsDisplayed()

        composeRule.onNodeWithText(dateFormatLabel).performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText(dmyOption).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText(dmyShort).assertIsDisplayed()
        composeRule.onNodeWithText("07.12.2026").assertIsDisplayed()

        composeRule.onNodeWithContentDescription(backLabel).performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Lavender · 24-hour · DD.MM.YYYY").assertIsDisplayed()
        assertEquals(
            listOf<AppEvent>(
                AppEvent.SetTimeFormat(TimeFormatPreference.HOUR24),
                AppEvent.SetDateFormat(DateFormatPreference.DAY_MONTH_YEAR),
            ),
            events,
        )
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

    private fun samplePlayerPlan(durationMs: ULong?): PlaybackPlan =
        PlaybackPlan(
            itemId = "mov-1",
            mediaSourceId = "src-1",
            playSessionId = "session-1",
            title = "Dune",
            subtitle = ItemSubtitle.Year(year = 2021u),
            streamUrl = "http://127.0.0.1:1/dune.mkv",
            authHeader = "MediaBrowser Token=\"test\"",
            playMethod = PlayMethod.DIRECT_PLAY,
            isHls = false,
            resumePositionMs = 0UL,
            durationMs = durationMs,
            audioTracks = emptyList(),
            subtitleTracks = emptyList(),
            previousEpisode = null,
            nextEpisode = null,
            selectedAudioIndex = null,
            selectedSubtitle = SubtitleSelection.Off,
            maxBitrateBps = null,
            bitrateOptions = emptyList(),
            mediaVersions = emptyList(),
            mediaInfo =
                MediaStreamInfo(
                    container = "MKV",
                    sourceBitrateBps = 8_000_000u,
                    videoCodec = "H264",
                    videoWidth = 1920u,
                    videoHeight = 1080u,
                    videoFps = 24f,
                    videoRange = null,
                    audioCodec = "AAC",
                    audioChannels = 2u,
                    audioLanguage = "ENG",
                ),
            trickplay = null,
            chapters = emptyList(),
            segments = emptyList(),
        )
}
