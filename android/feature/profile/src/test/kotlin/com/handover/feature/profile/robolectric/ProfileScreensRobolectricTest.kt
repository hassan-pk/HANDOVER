package com.handover.feature.profile.robolectric

import androidx.compose.foundation.text.input.TextFieldState
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.handover.core.model.DeletionPreflight
import com.handover.core.model.MemberRole
import com.handover.core.testing.data.membership
import com.handover.core.testing.ui.ScreenTest
import com.handover.feature.profile.ProfileScreen
import com.handover.feature.profile.ProfileTotals
import com.handover.feature.profile.ProfileUiState
import com.handover.feature.profile.delete.DeleteAccountScreen
import com.handover.feature.profile.delete.DeleteAccountUiState
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Profile and account deletion, drawn with realistic content. See [ScreenTest]. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w412dp-h1000dp-xhdpi")
class ProfileScreensRobolectricTest : ScreenTest() {

    private val nordbau = membership("org-1", "Nordbau GmbH", MemberRole.Owner)

    @Test
    fun profile() = draw("profile") {
        ProfileScreen(
            ProfileUiState(
                isLoading = false, fullName = "Omar Said", email = "omar@nordbau.example", active = nordbau, totals = ProfileTotals(2, 17, 9),
                otherOrganizations = listOf(membership("org-2", "Fischer Events", MemberRole.Member)),
            ),
            { _, _ -> }, {}, {}, {}, {}, {},
        )
    }

    @Test
    fun deleteAccount() = draw("delete-account") {
        DeleteAccountScreen(
            DeleteAccountUiState(isLoading = false, preflight = DeletionPreflight(true, false, emptyList(), listOf("My Solo Org"), 1, 2)),
            TextFieldState(), false, {}, {}, {},
        )
    }
}
