package com.handover.feature.profile.robolectric

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.handover.core.model.DeletionBlocker
import com.handover.core.model.DeletionBlockerCode
import com.handover.core.model.DeletionPreflight
import com.handover.core.model.MemberRole
import com.handover.core.testing.data.membership
import com.handover.core.testing.ui.ScreenTest
import com.handover.core.ui.account.SignOutDialog
import com.handover.feature.profile.NameDialog
import com.handover.feature.profile.NameEditState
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
            {}, { _, _ -> }, {}, {}, {}, {}, {},
        )
    }

    @Test
    fun signOutWithUnsentRecords() = draw("sign-out", dialog = true) { SignOutDialog(waiting = 2, refused = 1, onSignOut = {}, onDismiss = {}) }

    @Test
    fun signOutWithAnUnfinishedHandover() =
        draw("sign-out-unfinished", dialog = true) { SignOutDialog(waiting = 0, refused = 0, unfinished = 1, onSignOut = {}, onDismiss = {}) }

    @Test
    fun signOutWithBoth() =
        draw("sign-out-both", dialog = true) { SignOutDialog(waiting = 2, refused = 1, unfinished = 1, onSignOut = {}, onDismiss = {}) }

    @Test
    fun editName() = draw("edit-name", dialog = true) { NameDialog(NameEditState(), TextFieldState("Omar Said"), onSave = {}, onDismiss = {}) }

    @Test
    fun deleteAccount() = draw("delete-account") {
        DeleteAccountScreen(
            DeleteAccountUiState(isLoading = false, preflight = DeletionPreflight(true, false, emptyList(), listOf("My Solo Org"), 1, 2)),
            TextFieldState(), false, "handover.example", {}, {}, {},
        )
    }

    @Test
    fun deleteAccountBlocked() {
        val blockers = listOf(
            DeletionBlocker(DeletionBlockerCode.MemberHoldsAssets, "org-2", "Fischer Events", "You still hold 2 assets in Fischer Events."),
            DeletionBlocker(DeletionBlockerCode.OwnerMustTransfer, "org-1", "Nordbau GmbH", "You are the owner of Nordbau GmbH."),
        )
        draw("delete-account-blocked") {
            DeleteAccountScreen(
                DeleteAccountUiState(isLoading = false, preflight = DeletionPreflight(false, false, blockers, emptyList(), 0, 0), blockers = blockers),
                TextFieldState(), false, "handover.example", {}, {}, {},
            )
        }
        compose.onNodeWithText("sign in at handover.example", substring = true).assertExists()
    }

    @Test
    fun deleteAccountWithUnsentRecords() {
        draw("delete-account-unsent") {
            DeleteAccountScreen(
                DeleteAccountUiState(isLoading = false, preflight = DeletionPreflight(true, false, emptyList(), emptyList(), 0, 0)),
                TextFieldState(), false, "handover.example", {}, {}, {}, unsentCount = 3,
            )
        }
        compose.onNodeWithText("3 records on this phone never reached the server. They are not kept", substring = true).assertExists()
    }

    @Test
    fun deleteAccountWithUnfinishedHandovers() {
        draw("delete-account-unfinished") {
            DeleteAccountScreen(
                DeleteAccountUiState(isLoading = false, preflight = DeletionPreflight(true, false, emptyList(), emptyList(), 0, 0)),
                TextFieldState(), false, "handover.example", {}, {}, {}, unsentCount = 1, unfinishedCount = 1,
            )
        }
        compose.onNodeWithText("1 record on this phone never reached the server. 1 handover is unfinished. They are not kept", substring = true).assertExists()
    }
}
