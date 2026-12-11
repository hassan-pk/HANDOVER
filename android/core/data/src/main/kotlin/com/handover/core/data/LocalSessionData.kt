package com.handover.core.data

import com.handover.core.data.asset.PhotoFileStore
import com.handover.core.data.handover.HandoverFileStore
import com.handover.core.data.preferences.ActiveOrganizationStore
import com.handover.core.data.sync.SyncScheduler
import com.handover.core.database.LocalDataCleaner
import javax.inject.Inject

/** Everything stored on the device on behalf of the signed-in user. */
internal interface LocalSessionData {
    suspend fun clear()
}

internal class DefaultLocalSessionData @Inject constructor(
    private val databaseCleaner: LocalDataCleaner,
    private val activeOrganizationStore: ActiveOrganizationStore,
    private val syncScheduler: SyncScheduler,
    private val photoFiles: PhotoFileStore,
    private val handoverFiles: HandoverFileStore,
) : LocalSessionData {
    override suspend fun clear() {
        // Stop background sync first so nothing writes the old user's data back.
        syncScheduler.cancelAll()
        activeOrganizationStore.setActiveOrganizationId(null)
        databaseCleaner.clearAll()
        photoFiles.clearAll()
        handoverFiles.clearAll()
    }
}
