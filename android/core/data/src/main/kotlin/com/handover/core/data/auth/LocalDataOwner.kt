package com.handover.core.data.auth

import com.handover.core.data.LocalSessionData
import com.handover.core.data.handover.UnfinishedHandovers
import com.handover.core.data.preferences.LocalOwnerStore
import com.handover.core.database.StoredAccounts
import com.handover.core.database.outbox.OutboxDao
import com.handover.core.network.remote.RemoteSession
import com.handover.core.network.session.SessionOwner
import javax.inject.Inject
import javax.inject.Provider
import javax.inject.Singleton
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Knows whose data is on this device, and lets nobody else use it. A session can end without a
 * sign-out (the server refused it), which keeps the data for its owner; the next person to sign in
 * may be someone else.
 *
 * Everything the app shows or changes hangs on [SessionState.SignedIn], which only the owner gets
 * ([states]), and every request on [isOwner]. So the outbox, the pull and the repositories stand
 * still for anyone else, a worker that starts right after the sign-in included.
 */
@Singleton
internal class LocalDataOwner @Inject constructor(
    private val store: LocalOwnerStore,
    private val accounts: StoredAccounts,
    private val outboxDao: OutboxDao,
    private val unfinishedHandovers: UnfinishedHandovers,
    private val localData: Provider<LocalSessionData>,
) : SessionOwner {

    private val identifying = Mutex()

    /**
     * One change of owner at a time. Not needed for [isOwner]: the outbox asks that while it runs,
     * and a change of owner waits for the outbox.
     */
    private val changing = Mutex()

    @OptIn(ExperimentalCoroutinesApi::class)
    fun states(session: Flow<RemoteSession>): Flow<SessionState> =
        combine(session.distinctUntilChanged(), store.localDataOwner, ::Pair).transformLatest { (session, owner) ->
            when (session) {
                RemoteSession.Initializing -> emit(SessionState.Loading)
                RemoteSession.SignedOut -> {
                    emit(SessionState.SignedOut)
                    // Now, because after the next sign-in nobody could tell any more.
                    identify(signedIn = null)
                }
                is RemoteSession.SignedIn -> if (session.userId == owner) {
                    emit(SessionState.SignedIn(session.userId, session.email))
                } else {
                    emit(SessionState.Loading)
                    // A new owner is stored, which starts this over.
                    if (!moveIn(session.userId)) emitAll(workLeft())
                }
            }
        }.distinctUntilChanged()

    override suspend fun isOwner(userId: String): Boolean = identify(signedIn = userId) == userId

    /** [userId] becomes the owner, unless work of another account is left: unsent records or unfinished handovers. Returns whether that is so. */
    private suspend fun moveIn(userId: String): Boolean = changing.withLock {
        when {
            isOwner(userId) -> true
            hasWorkLeft() -> false
            else -> {
                replaceOwner(userId)
                true
            }
        }
    }

    /** Deletes what another account left here, unsent and unfinished work included. */
    suspend fun deleteOthersDataFor(userId: String) = changing.withLock {
        if (!isOwner(userId)) replaceOwner(userId)
    }

    /** [userId] signed out: their data goes with them. Data of another account stays. */
    suspend fun moveOut(userId: String?) = changing.withLock {
        if (userId == null || isOwner(userId)) replaceOwner(null)
    }

    /** The data goes first: if the app ends in between, it still belongs to the old owner. */
    private suspend fun replaceOwner(userId: String?) {
        localData.get().clear()
        store.setLocalDataOwner(userId)
    }

    /**
     * The owner, found out once for data that an earlier version left without one: the person who is
     * signed in, unless what is stored says otherwise.
     */
    private suspend fun identify(signedIn: String?): String? = identifying.withLock {
        store.localDataOwner.first() ?: run {
            val stored = accounts.userIds()
            val owner = when {
                signedIn in stored -> signedIn
                stored.size == 1 -> stored.single()
                stored.isNotEmpty() || hasWorkLeft() -> UNKNOWN
                else -> signedIn
            }
            owner?.also { store.setLocalDataOwner(it) }
        }
    }

    /** What would be lost with the data on this device. */
    private fun workLeft(): Flow<SessionState.OtherAccount> =
        combine(outboxDao.observeUnsentRecords(organizationId = null), unfinishedHandovers.observeAll()) { records, unfinished ->
            SessionState.OtherAccount(records.waiting + records.refused, unfinished)
        }

    private suspend fun hasWorkLeft(): Boolean = workLeft().first().let { it.unsentRecords > 0 || it.unfinished > 0 }

    private companion object {
        /** Someone, but nobody can say who: nobody's id. */
        const val UNKNOWN = ""
    }
}
