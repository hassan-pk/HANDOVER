package com.handover.app

import com.handover.app.root.RootPart
import com.handover.app.root.RootState
import com.handover.app.root.rootPart
import org.junit.Assert.assertEquals
import org.junit.Test

class RootPartTest {

    @Test
    fun `signed out shows onboarding once, then sign-in`() {
        assertEquals(RootPart.Onboarding, rootPart(RootState.NeedsOnboarding, hasInvite = false, inviteSignIn = false))
        assertEquals(RootPart.SignIn, rootPart(RootState.SignedOut, hasInvite = false, inviteSignIn = false))
    }

    @Test
    fun `records of another account are settled first, with an invitation too`() {
        listOf(true, false).forEach { hasInvite ->
            assertEquals(RootPart.OtherAccount, rootPart(RootState.OtherAccount(1), hasInvite, inviteSignIn = false))
        }
    }

    @Test
    fun `an invitation goes before onboarding, until the person chooses to sign in`() {
        listOf(RootState.NeedsOnboarding, RootState.SignedOut).forEach { state ->
            assertEquals(RootPart.InviteSignup, rootPart(state, hasInvite = true, inviteSignIn = false))
            assertEquals(RootPart.SignIn, rootPart(state, hasInvite = true, inviteSignIn = true))
        }
    }
}
