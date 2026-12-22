package com.handover.core.data.handover

import com.handover.core.data.asset.toModel
import com.handover.core.data.organization.parseTimestamp
import com.handover.core.database.asset.OrgMemberEntity
import com.handover.core.database.asset.RowSyncState
import com.handover.core.database.handover.AssetAssignmentEntity
import com.handover.core.database.handover.HandoverAccessoryEntity
import com.handover.core.database.handover.HandoverAcknowledgementEntity
import com.handover.core.database.handover.HandoverDiscrepancyEntity
import com.handover.core.database.handover.HandoverEntity
import com.handover.core.database.handover.HandoverPhotoEntity
import com.handover.core.database.handover.HandoverWithNames
import com.handover.core.database.handover.MemberWithRecency
import com.handover.core.database.handover.NotificationEntity
import com.handover.core.model.AckDecision
import com.handover.core.model.ActivityItem
import com.handover.core.model.AppNotification
import com.handover.core.model.AssetCondition
import com.handover.core.model.DashboardEvent
import com.handover.core.model.DashboardSummary
import com.handover.core.model.DiscrepancyType
import com.handover.core.model.Handover
import com.handover.core.model.HandoverAccessory
import com.handover.core.model.HandoverAcknowledgement
import com.handover.core.model.HandoverDiscrepancy
import com.handover.core.model.HandoverEvent
import com.handover.core.model.HandoverPhoto
import com.handover.core.model.HandoverStatus
import com.handover.core.model.HandoverType
import com.handover.core.model.MemberRole
import com.handover.core.model.NotificationType
import com.handover.core.model.PartyRole
import com.handover.core.model.TeamMember
import com.handover.core.model.WireEnum
import com.handover.core.network.model.ActivityEventDto
import com.handover.core.network.model.AssetAssignmentDto
import com.handover.core.network.model.DashboardSummaryDto
import com.handover.core.network.model.HandoverAccessoryDto
import com.handover.core.network.model.HandoverAcknowledgementDto
import com.handover.core.network.model.HandoverDiscrepancyDto
import com.handover.core.network.model.HandoverDto
import com.handover.core.network.model.HandoverPhotoDto
import com.handover.core.network.model.NotificationDto
import com.handover.core.network.model.TeamMemberDto
import java.time.Instant

private fun millis(value: String): Long = parseTimestamp(value).toEpochMilli()

private inline fun <reified E> wire(value: String?): E? where E : Enum<E>, E : WireEnum =
    value?.let { v -> enumValues<E>().firstOrNull { it.wireValue == v } }

internal fun TeamMemberDto.toEntity(organizationId: String) = OrgMemberEntity(
    id = memberId,
    organizationId = organizationId,
    fullName = fullName,
    status = status,
    role = role,
    departmentName = departmentName,
    jobTitle = jobTitle,
)

internal fun HandoverDto.toEntity() = HandoverEntity(
    clientId = clientId,
    id = id,
    organizationId = organizationId,
    receiptNumber = receiptNumber,
    type = type,
    status = status,
    assetId = assetId,
    senderMemberId = senderMemberId,
    receiverMemberId = receiverMemberId,
    locationId = locationId,
    notes = notes,
    initiatedBy = initiatedBy,
    expiresAt = millis(expiresAt),
    completedAt = completedAt?.let(::millis),
    cancelledAt = cancelledAt?.let(::millis),
    cancelReason = cancelReason,
    receiptPath = receiptPath,
    createdAt = millis(createdAt),
    updatedAt = millis(updatedAt),
    syncState = RowSyncState.Recorded,
    syncError = null,
)

internal fun HandoverAccessoryDto.toEntity(handoverClientId: String) = HandoverAccessoryEntity(
    id = id,
    handoverClientId = handoverClientId,
    name = name,
    quantity = quantity,
    presentAtSend = presentAtSend,
    presentAtReceipt = presentAtReceipt,
    position = position,
)

internal fun HandoverAcknowledgementDto.toEntity(handoverClientId: String) = HandoverAcknowledgementEntity(
    clientId = clientId,
    id = id,
    handoverClientId = handoverClientId,
    party = party,
    memberId = memberId,
    decision = decision,
    condition = condition,
    notes = notes,
    signaturePath = signaturePath,
    acknowledgedAt = millis(acknowledgedAt),
)

internal fun HandoverPhotoDto.toEntity(handoverClientId: String) = HandoverPhotoEntity(
    storagePath = storagePath,
    handoverClientId = handoverClientId,
    party = party,
    caption = caption,
    localPath = null,
    createdAt = millis(createdAt),
)

internal fun HandoverDiscrepancyDto.toEntity(handoverClientId: String) = HandoverDiscrepancyEntity(
    id = id,
    handoverClientId = handoverClientId,
    type = type,
    description = description,
    accessoryId = accessoryId,
    reportedBy = reportedBy,
    createdAt = millis(createdAt),
    resolvedAt = resolvedAt?.let(::millis),
    resolutionNote = resolutionNote,
)

internal fun AssetAssignmentDto.toEntity() = AssetAssignmentEntity(
    id = id,
    organizationId = organizationId,
    assetId = assetId,
    memberId = memberId,
    startHandoverId = startHandoverId,
    endHandoverId = endHandoverId,
    startedAt = millis(startedAt),
    endedAt = endedAt?.let(::millis),
)

internal fun NotificationDto.toEntity() = NotificationEntity(
    id = id,
    organizationId = organizationId,
    recipientMemberId = recipientMemberId,
    type = type,
    title = title,
    body = body,
    handoverId = data.handoverId,
    assetId = data.assetId,
    receiptNumber = data.receiptNumber,
    readAt = readAt?.let(::millis),
    createdAt = millis(createdAt),
)

internal fun HandoverWithNames.toModel(): Handover = with(handover) {
    Handover(
        key = clientId,
        id = id,
        organizationId = organizationId,
        type = wire<HandoverType>(type) ?: HandoverType.Transfer,
        status = wire<HandoverStatus>(status) ?: HandoverStatus.Pending,
        assetId = assetId,
        assetKey = assetClientId,
        assetName = assetName,
        assetTag = assetTag,
        senderMemberId = senderMemberId,
        senderName = senderName,
        receiverMemberId = receiverMemberId,
        receiverName = receiverName,
        initiatedBy = initiatedBy,
        locationName = locationName,
        notes = notes,
        receiptNumber = receiptNumber,
        receiptPath = receiptPath,
        createdAt = Instant.ofEpochMilli(createdAt),
        updatedAt = Instant.ofEpochMilli(updatedAt),
        expiresAt = expiresAt?.let(Instant::ofEpochMilli),
        completedAt = completedAt?.let(Instant::ofEpochMilli),
        cancelledAt = cancelledAt?.let(Instant::ofEpochMilli),
        cancelReason = cancelReason,
        syncState = syncState.toModel(),
        syncErrorCode = syncError,
        assetCategory = assetCategory,
        assetSerialNumber = assetSerialNumber,
        problemCount = problemCount,
        openProblemCount = openProblemCount,
    )
}

internal fun HandoverAccessoryEntity.toModel() = HandoverAccessory(id, name, quantity, presentAtSend, presentAtReceipt)

internal fun HandoverAcknowledgementEntity.toModel(memberName: String?) = HandoverAcknowledgement(
    party = wire<PartyRole>(party) ?: PartyRole.Sender,
    memberId = memberId,
    memberName = memberName,
    decision = wire<AckDecision>(decision) ?: AckDecision.Confirmed,
    condition = wire<AssetCondition>(condition) ?: AssetCondition.Good,
    notes = notes,
    signaturePath = signaturePath,
    acknowledgedAt = acknowledgedAt?.let(Instant::ofEpochMilli),
)

internal fun HandoverPhotoEntity.toModel() = HandoverPhoto(storagePath, wire<PartyRole>(party) ?: PartyRole.Sender, localPath)

internal fun HandoverDiscrepancyEntity.toModel(accessoryName: String?, reporterName: String?) = HandoverDiscrepancy(
    id = id,
    type = wire<DiscrepancyType>(type) ?: DiscrepancyType.Other,
    description = description,
    accessoryName = accessoryName,
    reportedByName = reporterName,
    resolvedAt = resolvedAt?.let(Instant::ofEpochMilli),
    resolutionNote = resolutionNote,
)

internal fun MemberWithRecency.toModel() = TeamMember(
    memberId = id,
    fullName = fullName,
    role = wire<MemberRole>(role) ?: MemberRole.Member,
    departmentName = departmentName,
    jobTitle = jobTitle,
    lastHandoverAt = lastHandoverAt?.let(Instant::ofEpochMilli),
)

internal fun NotificationEntity.toModel() = AppNotification(
    id = id,
    type = NotificationType.fromWire(type),
    title = title,
    body = body,
    handoverId = handoverId,
    createdAt = Instant.ofEpochMilli(createdAt),
    isRead = readAt != null,
)

internal fun DashboardSummaryDto.toModel(fetchedAt: Instant) = DashboardSummary(
    totalAssets = totalAssets,
    available = available,
    assigned = assigned,
    maintenance = maintenance,
    retired = retired,
    lost = lost,
    pendingHandovers = pendingHandovers,
    myPendingActions = myPendingActions,
    myAssets = myAssets,
    recent = recent.map { event ->
        DashboardEvent(
            id = event.id,
            assetId = event.assetId,
            assetName = event.assetName,
            assetTag = event.assetTag,
            event = HandoverEvent.fromWire(event.event),
            handoverId = event.handoverId,
            occurredAt = parseTimestamp(event.occurredAt),
        )
    },
    fetchedAt = fetchedAt,
)

internal fun ActivityEventDto.toModel() = ActivityItem(
    eventId = eventId,
    occurredAt = parseTimestamp(occurredAt),
    event = HandoverEvent.fromWire(event),
    assetId = assetId,
    assetName = assetName,
    assetTag = assetTag,
    actorName = actorName,
    handoverId = handoverId,
    handoverType = wire<HandoverType>(handoverType),
    receiptNumber = receiptNumber,
    myRole = wire<PartyRole>(myRole),
    counterpartyName = counterpartyName,
)
