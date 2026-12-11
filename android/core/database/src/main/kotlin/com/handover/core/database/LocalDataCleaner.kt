package com.handover.core.database

import com.handover.core.common.dispatchers.IoDispatcher
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

/** Deletes every locally stored row. Used on sign-out so that the next user starts clean. */
class LocalDataCleaner @Inject constructor(
    private val db: HandoverDatabase,
    @param:IoDispatcher private val ioDispatcher: CoroutineDispatcher,
) {
    suspend fun clearAll() = withContext(ioDispatcher) { db.clearAllTables() }
}
