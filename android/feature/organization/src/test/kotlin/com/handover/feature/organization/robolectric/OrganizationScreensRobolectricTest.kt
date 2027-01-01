package com.handover.feature.organization.robolectric

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.handover.core.common.result.AppError
import com.handover.core.model.CreatedInvitation
import com.handover.core.model.Department
import com.handover.core.model.InvitationEmailStatus
import com.handover.core.model.InvitationPreview
import com.handover.core.model.MemberRole
import com.handover.core.model.PendingInvitation
import com.handover.core.model.PublicInvitation
import com.handover.core.testing.ui.ScreenTest
import com.handover.feature.organization.create.CreateOrganizationScreen
import com.handover.feature.organization.create.CreateOrganizationUiState
import com.handover.feature.organization.invite.InviteMembersScreen
import com.handover.feature.organization.invite.InviteMembersUiState
import com.handover.feature.organization.invite.PendingInvitationItem
import com.handover.feature.organization.invite.SentInvitation
import com.handover.feature.organization.join.JoinOrganizationScreen
import com.handover.feature.organization.join.JoinOrganizationUiState
import com.handover.feature.organization.setup.OrganizationChoiceScreen
import com.handover.feature.organization.setup.OrganizationCreatedScreen
import com.handover.feature.organization.signup.InviteSignupScreen
import com.handover.feature.organization.signup.InviteSignupUiState
import com.handover.feature.organization.signup.SignupFieldError
import java.time.Instant
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Creating, joining and inviting into an organization. See [ScreenTest]. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w412dp-h1000dp-xhdpi")
class OrganizationScreensRobolectricTest : ScreenTest() {

    private val later = Instant.parse("2027-01-05T00:00:00Z")

    @Test fun choice() = draw("org-choice") { OrganizationChoiceScreen("Omar Said", {}, {}, {}) }
    @Test fun created() = draw("org-created") { OrganizationCreatedScreen("Nordbau GmbH", false, null, {}, {}) }

    @Test
    fun create() = draw("org-create") {
        CreateOrganizationScreen(
            CreateOrganizationUiState(departments = listOf("IT", "Site team")), TextFieldState("Nordbau GmbH"), TextFieldState("Europe/Berlin"), TextFieldState(), {}, {}, {}, {},
        )
    }

    @Test
    fun invite() = draw("org-invite") {
        InviteMembersScreen(
            InviteMembersUiState(
                organizationName = "Nordbau GmbH", departments = listOf(Department("d1", "o", "IT")), isRefreshing = false,
                pending = listOf(
                    PendingInvitationItem(
                        PendingInvitation("i1", "o", "daniel@nordbau.example", MemberRole.Manager, "d1", later, Instant.EPOCH),
                        departmentName = "IT", isExpired = false, isRevoking = false,
                    ),
                ),
            ),
            TextFieldState(), {}, {}, {}, {}, {}, {}, {}, {}, {}, {},
        )
    }

    @Test
    fun join() = draw("org-join") {
        JoinOrganizationScreen(
            JoinOrganizationUiState(token = "t", preview = InvitationPreview("Nordbau GmbH", MemberRole.Manager, "Sara Haddad", "omar@nordbau.example", later), userName = "Omar Said"),
            TextFieldState(), {}, {}, {}, {}, {},
        )
    }

    @Test
    fun signup() = draw("invite-signup") {
        InviteSignupScreen(
            InviteSignupUiState(token = "t", isLoading = false, invitation = PublicInvitation.Pending("Nordbau GmbH", MemberRole.Member, "Sara Haddad", "o•••@nordbau.example", later)),
            TextFieldState(), TextFieldState("Omar Said"), TextFieldState("kiosk-tree"), {}, {}, {}, {}, {},
        )
    }

    @Test
    fun joinWithAnotherAddress() = draw("org-join-other-address") {
        JoinOrganizationScreen(
            JoinOrganizationUiState(
                token = "t", isForDifferentEmail = true, userName = "Omar Said",
                preview = InvitationPreview("Nordbau GmbH", MemberRole.Admin, "Sara Haddad", "daniel@nordbau.example", later),
            ),
            TextFieldState(), {}, {}, {}, {}, {},
        )
    }

    @Test
    fun joinOffline() = draw("org-join-offline") {
        JoinOrganizationScreen(JoinOrganizationUiState(error = AppError.Network, userName = "Omar Said"), TextFieldState("AbCdEfGhIjKlMnOpQrStUvWxYz012345"), {}, {}, {}, {}, {})
    }

    @Test
    fun signupEmpty() = draw("invite-signup-empty") {
        InviteSignupScreen(
            InviteSignupUiState(token = "t", isLoading = false, invitation = PublicInvitation.Pending("Nordbau GmbH", MemberRole.Member, "Sara Haddad", "o•••@nordbau.example", later)),
            TextFieldState(), TextFieldState(), TextFieldState(), {}, {}, {}, {}, {},
        )
    }

    @Test
    fun signupSharedLink() = draw("invite-signup-shared-link") {
        InviteSignupScreen(
            InviteSignupUiState(
                token = "t", isLoading = false, emailError = SignupFieldError.EmailNotInvited,
                invitation = PublicInvitation.Pending("Nordbau GmbH", MemberRole.Member, "Sara Haddad", "o•••@nordbau.example", later, needsEmailConfirmation = true),
            ),
            TextFieldState("omar@example.com"), TextFieldState("Omar Said"), TextFieldState("kiosk-tree"), {}, {}, {}, {}, {},
        )
    }

    private fun sent(status: InvitationEmailStatus) = InviteMembersUiState(
        organizationName = "Nordbau GmbH", isRefreshing = false,
        sent = SentInvitation(CreatedInvitation("i1", "token", "daniel@nordbau.example", MemberRole.Member, later, status), isResend = false),
        pending = listOf(
            PendingInvitationItem(
                PendingInvitation("i1", "o", "daniel@nordbau.example", MemberRole.Member, null, later, Instant.EPOCH, emailStatus = status),
                departmentName = null, isExpired = false, isRevoking = false,
            ),
        ),
    )

    @Composable
    private fun Invite(state: InviteMembersUiState) = InviteMembersScreen(state, TextFieldState(), {}, {}, {}, {}, {}, {}, {}, {}, {}, {})

    @Test fun inviteSent() = draw("org-invite-sent") { Invite(sent(InvitationEmailStatus.Queued)) }

    @Test
    fun inviteNotEmailed() {
        draw("org-invite-not-emailed") { Invite(sent(InvitationEmailStatus.NotConfigured)) }
        // A screen reader says it once the card has been there for a moment.
        compose.mainClock.advanceTimeBy(500)
        val spoken = "Couldn’t email daniel@nordbau.example. Invitation emails aren’t set up yet. Share the link yourself."
        compose.onNodeWithContentDescription(spoken).assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
    }

    @Test
    fun loadingHasAName() {
        draw("org-join-loading") { JoinOrganizationScreen(JoinOrganizationUiState(isLoadingPreview = true), TextFieldState(), {}, {}, {}, {}, {}) }
        compose.onNodeWithContentDescription("Loading").assertExists()
    }
}
