package dev.butterfin.app.ui.shared

import android.content.Context
import android.text.format.DateFormat
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.res.stringResource
import dev.butterfin.app.R
import uniffi.butterfin_core.DateFormatPreference
import uniffi.butterfin_core.TimeFormatPreference
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.time.format.FormatStyle
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.roundToLong

private const val CRASH_LOG_TIME_PREFIX = "Time: "
private val FORMAT_SAMPLE_DATE: LocalDate = LocalDate.of(2026, 12, 7)
private val FORMAT_SAMPLE_TIME: LocalTime = LocalTime.of(14, 7)
private val TIME_FORMATTER_24H: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT)
private val TIME_FORMATTER_12H: DateTimeFormatter = DateTimeFormatter.ofPattern("h:mm a", Locale.US)
private val DATE_FORMATTER_DMY: DateTimeFormatter = DateTimeFormatter.ofPattern("dd.MM.yyyy", Locale.ROOT)
private val DATE_FORMATTER_MDY: DateTimeFormatter = DateTimeFormatter.ofPattern("MM/dd/yyyy", Locale.ROOT)
private val DATE_FORMATTER_ISO: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd", Locale.ROOT)
private val DATE_FORMATTER_SYSTEM: DateTimeFormatter = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)

internal val TIME_FORMAT_PREFERENCES: List<TimeFormatPreference> =
    listOf(
        TimeFormatPreference.SYSTEM,
        TimeFormatPreference.HOUR24,
        TimeFormatPreference.HOUR12,
    )

internal val DATE_FORMAT_PREFERENCES: List<DateFormatPreference> =
    listOf(
        DateFormatPreference.SYSTEM,
        DateFormatPreference.DAY_MONTH_YEAR,
        DateFormatPreference.MONTH_DAY_YEAR,
        DateFormatPreference.ISO8601,
    )

internal fun contextPrimaryLocale(context: Context): Locale {
    val locales = context.resources.configuration.locales
    return if (!locales.isEmpty) locales[0] else Locale.getDefault()
}

@Composable
internal fun currentDisplayLocale(): Locale = LocalLocale.current.platformLocale

internal fun formatClockTime(
    context: Context,
    epochMs: Long,
    preference: TimeFormatPreference,
    zoneId: ZoneId = ZoneId.systemDefault(),
    locale: Locale = contextPrimaryLocale(context),
): String =
    when (preference) {
        TimeFormatPreference.SYSTEM -> {
            val systemFormat = DateFormat.getTimeFormat(context)
            systemFormat.timeZone = TimeZone.getTimeZone(zoneId)
            systemFormat.format(Date(epochMs))
        }

        TimeFormatPreference.HOUR24 -> {
            TIME_FORMATTER_24H.format(Instant.ofEpochMilli(epochMs).atZone(zoneId).toLocalTime())
        }

        TimeFormatPreference.HOUR12 -> {
            TIME_FORMATTER_12H
                .withLocale(locale)
                .format(Instant.ofEpochMilli(epochMs).atZone(zoneId).toLocalTime())
        }
    }

internal fun formatCalendarDate(
    date: LocalDate,
    preference: DateFormatPreference,
    locale: Locale = Locale.getDefault(),
): String =
    when (preference) {
        DateFormatPreference.SYSTEM -> DATE_FORMATTER_SYSTEM.withLocale(locale).format(date)
        DateFormatPreference.DAY_MONTH_YEAR -> DATE_FORMATTER_DMY.format(date)
        DateFormatPreference.MONTH_DAY_YEAR -> DATE_FORMATTER_MDY.format(date)
        DateFormatPreference.ISO8601 -> DATE_FORMATTER_ISO.format(date)
    }

internal fun formatCalendarDate(
    epochMs: Long,
    preference: DateFormatPreference,
    zoneId: ZoneId = ZoneId.systemDefault(),
    locale: Locale = Locale.getDefault(),
): String =
    formatCalendarDate(
        date = Instant.ofEpochMilli(epochMs).atZone(zoneId).toLocalDate(),
        preference = preference,
        locale = locale,
    )

internal fun formatDateTime(
    context: Context,
    epochMs: Long,
    timeFormat: TimeFormatPreference,
    dateFormat: DateFormatPreference,
    zoneId: ZoneId = ZoneId.systemDefault(),
    locale: Locale = contextPrimaryLocale(context),
): String {
    val date = formatCalendarDate(epochMs, dateFormat, zoneId, locale)
    val time = formatClockTime(context, epochMs, timeFormat, zoneId, locale)
    return "$date $time"
}

internal fun formatSampleClockTime(
    context: Context,
    preference: TimeFormatPreference,
    zoneId: ZoneId = ZoneId.systemDefault(),
    locale: Locale = contextPrimaryLocale(context),
): String {
    val sampleEpochMs =
        FORMAT_SAMPLE_DATE
            .atTime(FORMAT_SAMPLE_TIME)
            .atZone(zoneId)
            .toInstant()
            .toEpochMilli()
    return formatClockTime(
        context = context,
        epochMs = sampleEpochMs,
        preference = preference,
        zoneId = zoneId,
        locale = locale,
    )
}

internal fun formatSampleCalendarDate(
    preference: DateFormatPreference,
    locale: Locale = Locale.getDefault(),
): String = formatCalendarDate(FORMAT_SAMPLE_DATE, preference, locale)

internal fun computePlaybackEndsAtEpochMs(
    nowEpochMs: Long,
    displayedMs: Long,
    durationMs: Long,
    playbackSpeed: Float,
): Long? {
    if (durationMs <= 0L) return null
    val effectiveSpeed =
        if (playbackSpeed.isFinite() && playbackSpeed > 0f) {
            playbackSpeed.toDouble()
        } else {
            1.0
        }
    val clampedPositionMs = displayedMs.coerceIn(0L, durationMs)
    val remainingMediaMs = durationMs - clampedPositionMs
    val remainingWallMs = (remainingMediaMs.toDouble() / effectiveSpeed).roundToLong()
    return nowEpochMs + remainingWallMs
}

internal fun formatCrashLogForDisplay(
    rawCrashLog: String,
    context: Context,
    timeFormat: TimeFormatPreference,
    dateFormat: DateFormatPreference,
    zoneId: ZoneId = ZoneId.systemDefault(),
    locale: Locale = contextPrimaryLocale(context),
): String {
    if (!rawCrashLog.startsWith(CRASH_LOG_TIME_PREFIX)) return rawCrashLog
    val firstLineEnd = rawCrashLog.indexOf('\n')
    val rawTimestampSlice =
        if (firstLineEnd >= 0) {
            rawCrashLog.substring(CRASH_LOG_TIME_PREFIX.length, firstLineEnd)
        } else {
            rawCrashLog.substring(CRASH_LOG_TIME_PREFIX.length)
        }
    val rawTimestamp = rawTimestampSlice.trim()
    if (rawTimestamp.isEmpty()) return rawCrashLog
    val epochMs =
        try {
            Instant.parse(rawTimestamp).toEpochMilli()
        } catch (_: DateTimeParseException) {
            return rawCrashLog
        } catch (_: ArithmeticException) {
            return rawCrashLog
        }
    val formattedTimestamp =
        formatDateTime(
            context = context,
            epochMs = epochMs,
            timeFormat = timeFormat,
            dateFormat = dateFormat,
            zoneId = zoneId,
            locale = locale,
        )
    val rest = if (firstLineEnd >= 0) rawCrashLog.substring(firstLineEnd) else ""
    return "$CRASH_LOG_TIME_PREFIX$formattedTimestamp$rest"
}

@Composable
internal fun timeFormatOptionLabel(preference: TimeFormatPreference): String {
    val context = LocalContext.current
    val locale = currentDisplayLocale()
    val sample = formatSampleClockTime(context = context, preference = preference, locale = locale)
    return stringResource(
        when (preference) {
            TimeFormatPreference.SYSTEM -> R.string.settings_time_format_system
            TimeFormatPreference.HOUR24 -> R.string.settings_time_format_24h
            TimeFormatPreference.HOUR12 -> R.string.settings_time_format_12h
        },
        sample,
    )
}

@Composable
internal fun timeFormatShortLabel(preference: TimeFormatPreference): String =
    stringResource(
        when (preference) {
            TimeFormatPreference.SYSTEM -> R.string.settings_time_format_short_system
            TimeFormatPreference.HOUR24 -> R.string.settings_time_format_short_24h
            TimeFormatPreference.HOUR12 -> R.string.settings_time_format_short_12h
        },
    )

@Composable
internal fun dateFormatOptionLabel(preference: DateFormatPreference): String {
    val locale = currentDisplayLocale()
    val sample = formatSampleCalendarDate(preference = preference, locale = locale)
    return stringResource(
        when (preference) {
            DateFormatPreference.SYSTEM -> R.string.settings_date_format_system
            DateFormatPreference.DAY_MONTH_YEAR -> R.string.settings_date_format_dmy
            DateFormatPreference.MONTH_DAY_YEAR -> R.string.settings_date_format_mdy
            DateFormatPreference.ISO8601 -> R.string.settings_date_format_iso
        },
        sample,
    )
}

@Composable
internal fun dateFormatShortLabel(preference: DateFormatPreference): String =
    stringResource(
        when (preference) {
            DateFormatPreference.SYSTEM -> R.string.settings_date_format_short_system
            DateFormatPreference.DAY_MONTH_YEAR -> R.string.settings_date_format_short_dmy
            DateFormatPreference.MONTH_DAY_YEAR -> R.string.settings_date_format_short_mdy
            DateFormatPreference.ISO8601 -> R.string.settings_date_format_short_iso
        },
    )
