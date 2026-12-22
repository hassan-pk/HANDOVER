package com.handover.feature.handover.robolectric

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.handover.core.designsystem.theme.HandoverTheme
import com.handover.core.model.HandoverDetails
import com.handover.core.model.HandoverStatus
import com.handover.core.testing.data.handover
import com.handover.feature.handover.details.DetailsActions
import com.handover.feature.handover.details.HandoverDetailsScreen
import com.handover.feature.handover.details.HandoverDetailsUiState
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The stamp on a record comes down, felt as one tap in the hand, only when the user sees the handover end. */
@RunWith(AndroidJUnit4::class)
class RecordStampRobolectricTest {

    @get:Rule
    val compose = createComposeRule()

    private val pending = handover("h1", status = HandoverStatus.Pending)
    private val completed = pending.copy(status = HandoverStatus.Completed, completedAt = Instant.now())
    private var shown by mutableStateOf(pending)
    private var thuds = 0

    private fun open() {
        val haptics = object : HapticFeedback {
            override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) {
                thuds++
            }
        }
        compose.setContent {
            CompositionLocalProvider(LocalHapticFeedback provides haptics) {
                HandoverTheme(reduceMotion = false) {
                    val details = HandoverDetails(shown, emptyList(), emptyList(), emptyList(), emptyList())
                    HandoverDetailsScreen(HandoverDetailsUiState(isLoading = false, details = details), DetailsActions())
                }
            }
        }
        compose.waitForIdle()
    }

    @Test
    fun aRecordThatHadEndedIsStampedAlready() {
        shown = completed
        open()
        assertEquals(0, thuds)
    }

    @Test
    fun aHandoverThatEndsOnTheOpenPageIsStampedOnce() {
        open()
        assertEquals(0, thuds)
        shown = completed
        compose.waitForIdle()
        assertEquals(1, thuds)
        shown = completed.copy(receiptNumber = "HO-2026-000214")
        compose.waitForIdle()
        assertEquals(1, thuds)
    }
}
