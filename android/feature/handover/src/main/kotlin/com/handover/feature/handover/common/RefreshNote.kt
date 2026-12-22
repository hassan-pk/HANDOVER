package com.handover.feature.handover.common

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.handover.core.common.result.AppError
import com.handover.core.ui.MessageBanner
import com.handover.feature.handover.R
import java.time.Instant

/**
 * Says that the last refresh failed, so that old data never looks current. [offline] is the text
 * without a connection; [fetchedAt] is when the data on screen was fetched, where that is known.
 */
@Composable
internal fun RefreshNote(error: AppError?, offline: String, modifier: Modifier = Modifier, fetchedAt: Instant? = null) {
    if (error == null) return
    val text = when {
        error == AppError.Network -> if (fetchedAt != null) stringResource(R.string.home_offline_since, formatDateTime(fetchedAt)) else offline
        fetchedAt != null -> stringResource(R.string.refresh_failed_since, formatDateTime(fetchedAt))
        else -> stringResource(R.string.refresh_failed)
    }
    MessageBanner(text, modifier, isError = error != AppError.Network)
}
