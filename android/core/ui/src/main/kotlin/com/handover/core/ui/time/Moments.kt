package com.handover.core.ui.time

import android.text.format.DateFormat
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.handover.core.ui.R
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.temporal.ChronoUnit
import java.util.Locale

/**
 * Dates and times as people say them, in the phone's locale and time zone. Anything that is part
 * of the record (receipts, timelines) keeps the full date and time.
 */
object Moments {
    private fun zoned(instant: Instant, zone: ZoneId) = instant.atZone(zone)

    /** "10:36 AM". */
    fun time(instant: Instant, zone: ZoneId = ZoneId.systemDefault(), locale: Locale = Locale.getDefault()): String =
        DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale).format(zoned(instant, zone))

    /** "2 Dec", or "2 Dec 2025" when it was not in the current year. */
    fun day(instant: Instant, now: Instant = Instant.now(), zone: ZoneId = ZoneId.systemDefault(), locale: Locale = Locale.getDefault()): String {
        val date = zoned(instant, zone)
        val skeleton = if (date.year == zoned(now, zone).year) "dMMM" else "dMMMy"
        return DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, skeleton), locale).format(date)
    }

    /** Whole calendar days between two moments, never negative. */
    fun days(from: Instant, to: Instant, zone: ZoneId = ZoneId.systemDefault()): Int =
        ChronoUnit.DAYS.between(zoned(from, zone).toLocalDate(), zoned(to, zone).toLocalDate()).coerceAtLeast(0).toInt()
}

/** "10:36 AM" today, "Yesterday", otherwise "2 Dec". */
@Composable
fun momentLabel(instant: Instant): String = when (Moments.days(instant, Instant.now())) {
    0 -> Moments.time(instant)
    1 -> stringResource(R.string.ui_yesterday)
    else -> Moments.day(instant)
}
