package com.handover.core.data.sync

import com.handover.core.data.organization.OrganizationRepository
import com.handover.core.database.outbox.OutboxDao
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

@OptIn(ExperimentalCoroutinesApi::class)
internal class DefaultUnsentWorkRepository @Inject constructor(
    private val organizationRepository: OrganizationRepository,
    private val outboxDao: OutboxDao,
) : UnsentWorkRepository {

    override fun observe(): Flow<UnsentWork> = organizationRepository.observeActiveMembership()
        .map { it?.organizationId }
        .distinctUntilChanged()
        .flatMapLatest { organizationId -> if (organizationId == null) flowOf(UnsentWork()) else counts(organizationId) }

    override fun observeAll(): Flow<UnsentWork> = counts(organizationId = null)

    private fun counts(organizationId: String?): Flow<UnsentWork> =
        outboxDao.observeUnsentRecords(organizationId).map { UnsentWork(it.waiting, it.refused, it.unexplained) }.distinctUntilChanged()
}
