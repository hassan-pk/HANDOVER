package com.handover.core.data

import com.handover.core.data.preferences.ActiveOrganizationStore
import com.handover.core.database.LocalDataCleaner
import javax.inject.Inject

/** Everything stored on the device on behalf of the signed-in user. */
internal interface LocalSessionData {
    suspend fun clear()
}

internal class DefaultLocalSessionData @Inject constructor(
    private val databaseCleaner: LocalDataCleaner,
    private val activeOrganizationStore: ActiveOrganizationStore,
) : LocalSessionData {
    override suspend fun clear() {
        activeOrganizationStore.setActiveOrganizationId(null)
        databaseCleaner.clearAll()
    }
}
