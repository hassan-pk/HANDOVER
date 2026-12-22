package com.handover.core.database

import com.handover.core.common.dispatchers.IoDispatcher
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

/** The accounts whose own rows (memberships, profile) are stored on this device. */
fun interface StoredAccounts {
    suspend fun userIds(): Set<String>
}

class RoomStoredAccounts @Inject constructor(
    private val db: HandoverDatabase,
    @param:IoDispatcher private val ioDispatcher: CoroutineDispatcher,
) : StoredAccounts {
    override suspend fun userIds(): Set<String> = withContext(ioDispatcher) {
        db.query("SELECT user_id FROM memberships UNION SELECT id FROM profiles", null).use { rows ->
            buildSet { while (rows.moveToNext()) add(rows.getString(0)) }
        }
    }
}
