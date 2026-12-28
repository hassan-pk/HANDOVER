package com.handover.core.data

import app.cash.turbine.test
import com.handover.core.common.result.AppError
import com.handover.core.common.result.Outcome
import com.handover.core.data.auth.DefaultAuthRepository
import com.handover.core.data.auth.LocalDataOwner
import com.handover.core.data.auth.SessionState
import com.handover.core.data.auth.SignUpResult
import com.handover.core.data.handover.UnfinishedHandovers
import com.handover.core.database.outbox.UnsentRecords
import com.handover.core.network.NetworkConfig
import com.handover.core.network.remote.RemoteSession
import com.handover.core.testing.FakeClock
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DefaultAuthRepositoryTest {

    private val remote = FakeAuthRemote()
    private val local = FakeLocalSessionData()
    private val outbox = FakeOutboxDao().apply { unsentRecords = flowOf(UnsentRecords(waiting = 0, refused = 0)) }
    private val owner = LocalDataOwner(FakeLocalOwnerStore(), { emptySet() }, outbox, UnfinishedHandovers(FakeHandoverDao(), Json, FakeClock()), { local })
    private fun repository(googleClientId: String = "web-id") =
        DefaultAuthRepository(remote, owner, NetworkConfig("https://x.supabase.co", "anon", googleClientId))

    @Test
    fun `session states are mapped and deduplicated`() = runTest {
        repository().sessionState.test {
            assertEquals(SessionState.Loading, awaitItem())
            remote.session.value = RemoteSession.SignedIn("u1", "a@b.co")
            assertEquals(SessionState.SignedIn("u1", "a@b.co"), awaitItem())
            remote.session.value = RemoteSession.SignedOut
            assertEquals(SessionState.SignedOut, awaitItem())
        }
    }

    @Test
    fun `sign up reports whether email confirmation is required`() = runTest {
        val repo = repository()
        remote.signUpResult = Outcome.Success(false)
        assertEquals(Outcome.Success(SignUpResult.ConfirmationRequired), repo.signUp(" Sam Lee ", " sam@example.com ", "password1"))
        remote.signUpResult = Outcome.Success(true)
        assertEquals(Outcome.Success(SignUpResult.SignedIn), repo.signUp("Sam", "sam@example.com", "password1"))
        assertEquals(Triple("Sam Lee", "sam@example.com", "password1"), remote.signUpCalls.first())
    }

    @Test
    fun `the confirmation is asked for again with a clean address`() = runTest {
        repository().resendConfirmation(" sam@example.com ")
        assertEquals(listOf("sam@example.com"), remote.resendCalls)
    }

    @Test
    fun `sign out clears local data even when the server call fails`() = runTest {
        remote.signOutResult = Outcome.Failure(AppError.Network)
        repository().signOut()
        assertEquals(1, remote.signOutCount)
        assertEquals(1, local.clearCount)
    }

    @Test
    fun `blank google client id disables google sign in`() {
        assertNull(repository(googleClientId = " ").googleServerClientId)
        assertEquals("web-id", repository().googleServerClientId)
    }
}
