package com.handover.feature.profile

import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import app.cash.turbine.test
import com.handover.core.common.result.AppError
import com.handover.core.common.result.Outcome
import com.handover.core.data.auth.SessionState
import com.handover.core.data.preferences.Appearance
import com.handover.core.data.sync.UnsentWork
import com.handover.core.model.HandoverDetails
import com.handover.core.model.HandoverStatus
import com.handover.core.model.MemberRole
import com.handover.core.model.UserProfile
import com.handover.core.testing.MainDispatcherRule
import com.handover.core.testing.data.FakeAppearanceStore
import com.handover.core.testing.data.FakeAuthRepository
import com.handover.core.testing.data.FakeHandoverRepository
import com.handover.core.testing.data.FakeOrganizationRepository
import com.handover.core.testing.data.FakeUnsentWorkRepository
import com.handover.core.testing.data.asset
import com.handover.core.testing.data.handover
import com.handover.core.testing.data.handoverSettings
import com.handover.core.testing.data.membership
import java.time.Instant
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class ProfileViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val auth = FakeAuthRepository(SessionState.SignedIn("user-1", "sam@example.com"))
    private val organizations = FakeOrganizationRepository()
    private val handovers = FakeHandoverRepository()
    private val appearance = FakeAppearanceStore()
    private val unsent = FakeUnsentWorkRepository()

    @Test
    fun `shows the account, active organization and others to switch to`() = runTest {
        val acme = membership("org-1", "Acme", MemberRole.Admin, Instant.parse("2026-06-01T00:00:00Z"))
        val beta = membership("org-2", "Beta", MemberRole.Member, Instant.parse("2026-01-01T00:00:00Z"))
        organizations.memberships.value = listOf(acme, beta)
        organizations.profile.value = UserProfile("user-1", "Sam Lee", "sam@example.com")
        val vm = ProfileViewModel(auth, organizations, handovers, appearance, unsent)
        vm.uiState.test {
            var state = expectMostRecentItem()
            assertEquals("Sam Lee", state.fullName)
            assertEquals(acme, state.active)
            assertEquals(listOf(beta), state.otherOrganizations)
            assertTrue(state.canInvite)

            vm.switchOrganization("org-2")
            state = awaitItem()
            assertEquals(beta, state.active)
            assertFalse(state.canInvite)
        }
        assertEquals(1, organizations.refreshCount)
    }

    @Test
    fun `sign out is delegated once`() {
        val vm = ProfileViewModel(auth, organizations, handovers, appearance, unsent)
        vm.signOut()
        vm.signOut()
        assertEquals(1, auth.signOutCount)
    }

    @Test
    fun `totals count what is held and the completed handovers on each side`() = runTest {
        val me = "member-org-1"
        handovers.settings.value = handoverSettings()
        handovers.myAssets.value = listOf(asset("a1"), asset("a2"))
        handovers.handovers.value = listOf(
            handover("h1", status = HandoverStatus.Completed, receiver = me),
            handover("h2", status = HandoverStatus.Completed, receiver = me),
            handover("h3", status = HandoverStatus.Completed, sender = me, receiver = "someone"),
            handover("h4", status = HandoverStatus.Rejected, receiver = me),
        ).map { HandoverDetails(it, emptyList(), emptyList(), emptyList(), emptyList()) }
        ProfileViewModel(auth, organizations, handovers, appearance, unsent).uiState.test {
            assertEquals(ProfileTotals(withYou = 2, received = 2, handedOn = 1), expectMostRecentItem().totals)
        }
    }

    @Test
    fun `the chosen appearance is kept and shown`() = runTest {
        val vm = ProfileViewModel(auth, organizations, handovers, appearance, unsent)
        vm.uiState.test {
            assertEquals(Appearance.System, expectMostRecentItem().appearance)
            vm.setAppearance(Appearance.Dark)
            assertEquals(Appearance.Dark, awaitItem().appearance)
        }
        assertEquals(Appearance.Dark, appearance.appearance.value)
    }

    @Test
    fun `records that signing out would delete are counted`() = runTest {
        val vm = ProfileViewModel(auth, organizations, handovers, appearance, unsent)
        vm.uiState.test {
            assertTrue(expectMostRecentItem().unsent.isEmpty)
            unsent.work.value = UnsentWork(waiting = 2, refused = 1)
            assertEquals(UnsentWork(2, 1), awaitItem().unsent)
        }
    }

    @Test
    fun `the name can be changed`() = runTest {
        organizations.profile.value = UserProfile("user-1", "Sam Le", "sam@example.com")
        val vm = ProfileViewModel(auth, organizations, handovers, appearance, unsent)
        vm.uiState.test {
            expectMostRecentItem()
            vm.editName()
            assertEquals("Sam Le", vm.name.text.toString())

            vm.name.setTextAndPlaceCursorAtEnd(" ")
            vm.saveName()
            assertEquals(NameError.Required, vm.nameEdit.value?.nameError)

            vm.name.setTextAndPlaceCursorAtEnd(" Sam   Lee ")
            vm.saveName()
            assertEquals(listOf("Sam Lee"), organizations.updateNameCalls)
            assertNull(vm.nameEdit.value)
            assertEquals("Sam Lee", expectMostRecentItem().fullName)
        }
    }

    @Test
    fun `a name that could not be saved stays in the dialog`() {
        organizations.updateNameResult = Outcome.Failure(AppError.Network)
        val vm = ProfileViewModel(auth, organizations, handovers, appearance, unsent)
        vm.editName()
        vm.name.setTextAndPlaceCursorAtEnd("Sam Lee")
        vm.saveName()
        assertEquals(NameEditState(error = AppError.Network), vm.nameEdit.value)
        assertEquals("Sam Lee", vm.name.text.toString())
    }
}
