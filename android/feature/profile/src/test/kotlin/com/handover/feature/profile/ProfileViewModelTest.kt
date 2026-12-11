package com.handover.feature.profile

import app.cash.turbine.test
import com.handover.core.data.auth.SessionState
import com.handover.core.model.MemberRole
import com.handover.core.model.UserProfile
import com.handover.core.testing.MainDispatcherRule
import com.handover.core.testing.data.FakeAuthRepository
import com.handover.core.testing.data.FakeOrganizationRepository
import com.handover.core.testing.data.membership
import java.time.Instant
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class ProfileViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val auth = FakeAuthRepository(SessionState.SignedIn("user-1", "sam@example.com"))
    private val organizations = FakeOrganizationRepository()

    @Test
    fun `shows the account, active organization and others to switch to`() = runTest {
        val acme = membership("org-1", "Acme", MemberRole.Admin, Instant.parse("2026-06-01T00:00:00Z"))
        val beta = membership("org-2", "Beta", MemberRole.Member, Instant.parse("2026-01-01T00:00:00Z"))
        organizations.memberships.value = listOf(acme, beta)
        organizations.profile.value = UserProfile("user-1", "Sam Lee", "sam@example.com")
        val vm = ProfileViewModel(auth, organizations)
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
        val vm = ProfileViewModel(auth, organizations)
        vm.signOut()
        vm.signOut()
        assertEquals(1, auth.signOutCount)
    }

    @Test
    fun `initials use up to two words`() {
        assertEquals("SL", initials("Sam  Lee Jones"))
        assertEquals("S", initials("sam"))
        assertEquals("", initials(" "))
    }
}
