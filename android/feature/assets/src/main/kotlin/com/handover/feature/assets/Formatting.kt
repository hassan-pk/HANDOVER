package com.handover.feature.assets

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

private val DateTimeFormat: DateTimeFormatter = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)

/** A date and time in the device's time zone and locale, e.g. "18 Dec 2026, 14:05". */
internal fun formatDateTime(instant: Instant): String = DateTimeFormat.format(instant.atZone(ZoneId.systemDefault()))

private val DateFormat: DateTimeFormatter = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)

/** A date in the device's time zone and locale, e.g. "18 Dec 2026". */
internal fun formatDate(instant: Instant): String = DateFormat.format(instant.atZone(ZoneId.systemDefault()))
