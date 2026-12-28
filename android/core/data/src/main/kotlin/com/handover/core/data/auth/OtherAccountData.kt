package com.handover.core.data.auth

import com.handover.core.network.remote.AuthRemoteDataSource
import com.handover.core.network.remote.RemoteSession
import javax.inject.Inject
import kotlinx.coroutines.flow.first

/** The two ways on from [SessionState.OtherAccount]. */
interface OtherAccountData {
    /** Signs out the person who just signed in. What the other account left on this device stays. */
    suspend fun keepAndSignOut()

    /** Deletes what the other account left on this device, unsent records and unfinished handovers included. The signed-in person goes on. */
    suspend fun delete()
}

internal class DefaultOtherAccountData @Inject constructor(
    private val remote: AuthRemoteDataSource,
    private val owner: LocalDataOwner,
) : OtherAccountData {
    override suspend fun keepAndSignOut() {
        remote.signOut()
    }

    override suspend fun delete() {
        val session = remote.session.first() as? RemoteSession.SignedIn ?: return
        owner.deleteOthersDataFor(session.userId)
    }
}
