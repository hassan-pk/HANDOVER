package com.handover.core.data

import com.handover.core.data.asset.PhotoFileStore
import com.handover.core.data.handover.HandoverFileStore
import com.handover.core.data.preferences.ActiveOrganizationStore
import com.handover.core.data.sync.OutboxProcessor
import com.handover.core.data.sync.PullSyncer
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
    private val outboxProcessor: OutboxProcessor,
    private val pullSyncer: PullSyncer,
    private val photoFiles: PhotoFileStore,
    private val handoverFiles: HandoverFileStore,
) : LocalSessionData {
    override suspend fun clear() {
        // Stop background sync first so nothing writes the old user's data back.
        syncScheduler.cancelAll()
        // What still runs holds rows and entries in memory: it finishes before the next person begins.
        outboxProcessor.whileIdle {
            pullSyncer.whileIdle {
                activeOrganizationStore.setActiveOrganizationId(null)
                databaseCleaner.clearAll()
                photoFiles.clearAll()
                handoverFiles.clearAll()
            }
        }
    }
}
