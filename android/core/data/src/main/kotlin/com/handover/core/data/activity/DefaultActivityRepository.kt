package com.handover.core.data.activity

import com.handover.core.common.result.AppError
import com.handover.core.common.result.Outcome
import com.handover.core.common.time.Clock
import com.handover.core.common.time.IdGenerator
import com.handover.core.data.handover.MarkNotificationsReadPayload
import com.handover.core.data.handover.toModel
import com.handover.core.data.organization.OrganizationRepository
import com.handover.core.data.sync.SyncScheduler
import com.handover.core.database.handover.HandoverDao
import com.handover.core.database.handover.RemoteSnapshotEntity
import com.handover.core.database.outbox.OutboxDao
import com.handover.core.database.outbox.OutboxEntity
import com.handover.core.database.outbox.OutboxType
import com.handover.core.model.ActivityFeed
import com.handover.core.model.AppNotification
import com.handover.core.model.DashboardSummary
import com.handover.core.network.model.ActivityEventDto
import com.handover.core.network.model.DashboardSummaryDto
import com.handover.core.network.remote.HandoverRemoteDataSource
import java.time.Instant
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

@OptIn(ExperimentalCoroutinesApi::class)
internal class DefaultActivityRepository @Inject constructor(
    organizationRepository: OrganizationRepository,
    private val dao: HandoverDao,
    private val outboxDao: OutboxDao,
    private val remote: HandoverRemoteDataSource,
    private val syncScheduler: SyncScheduler,
    private val clock: Clock,
    private val ids: IdGenerator,
    private val json: Json,
) : ActivityRepository {

    private val organizationId: Flow<String?> =
        organizationRepository.observeActiveMembership().map { it?.organizationId }.distinctUntilChanged()

    override fun observeDashboard(): Flow<DashboardSummary?> = snapshot(DASHBOARD) { text, fetchedAt ->
        json.decodeFromString(DashboardSummaryDto.serializer(), text).toModel(fetchedAt)
    }

    override suspend fun refreshDashboard(): Outcome<Unit> {
        val organization = organizationId.first() ?: return Outcome.Failure(AppError.Unauthenticated)
        return when (val result = remote.dashboardSummary(organization)) {
            is Outcome.Failure -> result
            is Outcome.Success -> {
                store(DASHBOARD, organization, json.encodeToString(DashboardSummaryDto.serializer(), result.value))
                Outcome.Success(Unit)
            }
        }
    }

    override fun observeActivity(): Flow<ActivityFeed?> = snapshot(ACTIVITY) { text, fetchedAt ->
        ActivityFeed(json.decodeFromString(ACTIVITY_SERIALIZER, text).map { it.toModel() }, fetchedAt)
    }

    override suspend fun refreshActivity(): Outcome<Unit> {
        val organization = organizationId.first() ?: return Outcome.Failure(AppError.Unauthenticated)
        return when (val result = remote.myActivity(organization, ACTIVITY_LIMIT)) {
            is Outcome.Failure -> result
            is Outcome.Success -> {
                store(ACTIVITY, organization, json.encodeToString(ACTIVITY_SERIALIZER, result.value))
                Outcome.Success(Unit)
            }
        }
    }

    override fun observeNotifications(): Flow<List<AppNotification>> = organizationId.flatMapLatest { organization ->
        if (organization == null) flowOf(emptyList()) else dao.observeNotifications(organization, NOTIFICATION_LIMIT).map { rows -> rows.map { it.toModel() } }
    }

    override fun observeUnreadCount(): Flow<Int> = organizationId.flatMapLatest { organization ->
        if (organization == null) flowOf(0) else dao.observeUnreadCount(organization)
    }

    override suspend fun markRead(ids: List<String>) {
        if (ids.isEmpty()) return
        val now = clock.now().toEpochMilli()
        if (dao.markNotificationsRead(ids, now) == 0) return
        outboxDao.enqueue(
            OutboxEntity(
                clientId = this.ids.newId().toString(),
                type = OutboxType.MarkNotificationsRead,
                payload = json.encodeToString(MarkNotificationsReadPayload.serializer(), MarkNotificationsReadPayload(ids)),
                createdAt = now,
                updatedAt = now,
            ),
        )
        syncScheduler.requestPush()
    }

    override suspend fun markReadForHandover(handoverId: String) = markRead(dao.unreadForHandover(handoverId))

    private fun <T> snapshot(name: String, decode: (String, Instant) -> T): Flow<T?> = organizationId.flatMapLatest { organization ->
        if (organization == null) {
            flowOf(null)
        } else {
            dao.observeSnapshot(name, organization).map { row ->
                row?.let { runCatching { decode(it.json, Instant.ofEpochMilli(it.fetchedAt)) }.getOrNull() }
            }
        }
    }

    private suspend fun store(name: String, organization: String, text: String) {
        dao.upsertSnapshot(RemoteSnapshotEntity(name, organization, text, clock.now().toEpochMilli()))
    }

    private companion object {
        const val DASHBOARD = "dashboard_summary"
        const val ACTIVITY = "my_activity"
        const val ACTIVITY_LIMIT = 50
        const val NOTIFICATION_LIMIT = 100
        val ACTIVITY_SERIALIZER = ListSerializer(ActivityEventDto.serializer())
    }
}
