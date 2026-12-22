package com.handover.core.data.activity

import com.handover.core.common.result.Outcome
import com.handover.core.common.time.Clock
import com.handover.core.database.handover.HandoverDao
import com.handover.core.database.handover.RemoteSnapshotEntity
import com.handover.core.network.model.DashboardSummaryDto
import com.handover.core.network.remote.HandoverRemoteDataSource
import javax.inject.Inject
import kotlinx.serialization.json.Json

/** Fetches the dashboard summary of an organization and keeps it. Shared by Home and the pull. */
internal class DashboardSnapshot @Inject constructor(
    private val remote: HandoverRemoteDataSource,
    private val dao: HandoverDao,
    private val clock: Clock,
    private val json: Json,
) {
    suspend fun refresh(organizationId: String): Outcome<Unit> = when (val result = remote.dashboardSummary(organizationId)) {
        is Outcome.Failure -> result
        is Outcome.Success -> {
            val text = json.encodeToString(DashboardSummaryDto.serializer(), result.value)
            dao.upsertSnapshot(RemoteSnapshotEntity(NAME, organizationId, text, clock.now().toEpochMilli()))
            Outcome.Success(Unit)
        }
    }

    companion object {
        const val NAME = "dashboard_summary"
    }
}
