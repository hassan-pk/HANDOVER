package com.handover.feature.organization

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

private val DateFormatter: DateTimeFormatter = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)

/** A date in the device's time zone and locale, e.g. "18 Dec 2026". */
internal fun formatDate(instant: Instant): String = DateFormatter.format(instant.atZone(ZoneId.systemDefault()))

/** The person who hands something over in the pictures above the forms; the receiver is the user. */
internal const val EXAMPLE_SENDER = "Sara Rehman"
