package com.handover.core.testing.data

import com.handover.core.common.result.Outcome
import com.handover.core.data.activity.ActivityRepository
import com.handover.core.data.handover.HandoverRepository
import com.handover.core.model.ActivityFeed
import com.handover.core.model.AppNotification
import com.handover.core.model.Asset
import com.handover.core.model.DashboardSummary
import com.handover.core.model.Handover
import com.handover.core.model.HandoverDetails
import com.handover.core.model.HandoverDraft
import com.handover.core.model.HandoverEligibility
import com.handover.core.model.HandoverIntent
import com.handover.core.model.HandoverResponse
import com.handover.core.model.HandoverSegment
import com.handover.core.model.HandoverSegments
import com.handover.core.model.HandoverSettings
import com.handover.core.model.HandoverStatus
import com.handover.core.model.HandoverSubmission
import com.handover.core.model.HandoverType
import com.handover.core.model.LastInspection
import com.handover.core.model.MemberRole
import com.handover.core.model.ResponseDraft
import com.handover.core.model.SyncState
import com.handover.core.model.TeamMember
import java.io.File
import java.time.Instant
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map

/** An in-memory [HandoverRepository] for ViewModel tests. */
class FakeHandoverRepository : HandoverRepository {

    val settings = MutableStateFlow<HandoverSettings?>(handoverSettings())
    val handovers = MutableStateFlow<List<HandoverDetails>>(emptyList())
    /** Eligibility per asset key and intent; absent means "not stored". */
    val eligibility = MutableStateFlow<Map<Pair<String, HandoverIntent>, HandoverEligibility>>(emptyMap())
    val members = MutableStateFlow<List<TeamMember>>(emptyList())
    val myAssets = MutableStateFlow<List<Asset>>(emptyList())
    val lastInspections = mutableMapOf<String, LastInspection>()
    val drafts = mutableMapOf<String, HandoverDraft>()
    val responseDrafts = mutableMapOf<String, ResponseDraft>()
    var now: Instant = Instant.parse("2026-12-11T10:00:00Z")

    var refreshResult: Outcome<Unit> = Outcome.Success(Unit)
    var submitResult: Outcome<String> = Outcome.Success("handover-1")
    var respondResult: Outcome<Unit> = Outcome.Success(Unit)
    var cancelResult: Outcome<Unit> = Outcome.Success(Unit)
    var discardResult: Outcome<Unit> = Outcome.Success(Unit)
    /** What a discard of a handover without a server id finds there after all. */
    var foundOnServer: HandoverDetails? = null
    var resubmitResult: Outcome<String> = Outcome.Success("draft-2")
    var receiptResult: Outcome<File> = Outcome.Success(File("receipt.pdf"))
    var refreshHandoverResult: Outcome<Unit> = Outcome.Success(Unit)

    val submissions = mutableListOf<HandoverSubmission>()
    val responses = mutableListOf<HandoverResponse>()
    val cancels = mutableListOf<Pair<String, String?>>()
    val retries = mutableListOf<String>()
    val discards = mutableListOf<String>()
    val deletedDrafts = mutableListOf<String>()
    val keptPhotos = mutableListOf<Pair<String, File>>()
    val deletedPhotos = mutableListOf<String>()
    val refreshedHandovers = mutableListOf<String>()
    var refreshCount = 0
        private set

    override fun observeSettings(): Flow<HandoverSettings?> = settings

    override fun observeHandovers(segment: HandoverSegment): Flow<List<Handover>> = combine(handovers, settings) { all, current ->
        all.map { it.handover }.filter { current != null && HandoverSegments.of(it, current.myMemberId, now) == segment }
    }

    override fun observeSegmentCounts(): Flow<Map<HandoverSegment, Int>> = combine(handovers, settings) { all, current ->
        if (current == null) emptyMap() else all.map { it.handover }.groupingBy { HandoverSegments.of(it, current.myMemberId, now) }.eachCount()
    }

    override fun observeDetails(key: String): Flow<HandoverDetails?> =
        handovers.map { all -> all.firstOrNull { it.handover.key == key || it.handover.id == key } }

    override fun observeEligibility(assetKey: String, intent: HandoverIntent): Flow<HandoverEligibility?> =
        eligibility.map { it[assetKey to intent] }

    override fun observeReceivers(type: HandoverType): Flow<List<TeamMember>> = combine(members, settings) { all, current ->
        all.filter { it.memberId != current?.myMemberId && (type != HandoverType.Return || it.role.canManageAssets) }
    }

    override fun observeMyAssets(): Flow<List<Asset>> = myAssets

    override suspend fun lastInspection(assetId: String): LastInspection = lastInspections[assetId] ?: LastInspection(null, emptyList())

    override suspend fun refresh(): Outcome<Unit> {
        refreshCount++
        return refreshResult
    }

    override suspend fun refreshHandover(handoverId: String): Outcome<Unit> {
        refreshedHandovers += handoverId
        return refreshHandoverResult
    }

    override suspend fun loadDraft(draftId: String): HandoverDraft? = drafts[draftId]

    override suspend fun saveDraft(draft: HandoverDraft) {
        drafts[draft.draftId] = draft
    }

    override suspend fun deleteDraft(draftId: String) {
        drafts.remove(draftId)
        deletedDrafts += draftId
    }

    override suspend fun loadResponseDraft(handoverKey: String): ResponseDraft? = responseDrafts[handoverKey]

    override suspend fun saveResponseDraft(draft: ResponseDraft) {
        responseDrafts[draft.handoverKey] = draft
    }

    override suspend fun deleteResponseDraft(handoverKey: String) {
        responseDrafts.remove(handoverKey)
    }

    override suspend fun keepPhoto(draftFolder: String, photo: File): String {
        keptPhotos += draftFolder to photo
        return "/kept/$draftFolder/${photo.name}"
    }

    override suspend fun deletePhoto(path: String) {
        deletedPhotos += path
    }

    override suspend fun submit(submission: HandoverSubmission): Outcome<String> {
        submissions += submission
        if (submitResult is Outcome.Success) drafts.remove(submission.draftId)
        return submitResult
    }

    override suspend fun respond(response: HandoverResponse): Outcome<Unit> {
        responses += response
        return respondResult
    }

    override suspend fun cancel(key: String, reason: String?): Outcome<Unit> {
        cancels += key to reason
        return cancelResult
    }

    override suspend fun retry(key: String) {
        retries += key
    }

    override suspend fun discard(key: String): Outcome<Unit> {
        discards += key
        if (discardResult is Outcome.Success) {
            handovers.value = handovers.value.mapNotNull { if (it.handover.key == key && it.handover.id == null) foundOnServer else it }
        }
        return discardResult
    }

    override suspend fun prepareResubmission(key: String): Outcome<String> = resubmitResult

    override suspend fun downloadEvidence(details: HandoverDetails): Map<String, String> = emptyMap()

    override suspend fun downloadReceipt(key: String): Outcome<File> = receiptResult
}

/** An in-memory [ActivityRepository] for ViewModel tests. */
class FakeActivityRepository : ActivityRepository {
    val dashboard = MutableStateFlow<DashboardSummary?>(null)
    val activity = MutableStateFlow<ActivityFeed?>(null)
    val notifications = MutableStateFlow<List<AppNotification>>(emptyList())
    var dashboardResult: Outcome<Unit> = Outcome.Success(Unit)
    var activityResult: Outcome<Unit> = Outcome.Success(Unit)
    val markedRead = mutableListOf<String>()
    val readHandovers = mutableListOf<String>()

    override fun observeDashboard(): Flow<DashboardSummary?> = dashboard

    override suspend fun refreshDashboard(): Outcome<Unit> = dashboardResult

    override fun observeActivity(): Flow<ActivityFeed?> = activity

    override suspend fun refreshActivity(): Outcome<Unit> = activityResult

    override fun observeNotifications(): Flow<List<AppNotification>> = notifications

    override fun observeUnreadCount(): Flow<Int> = notifications.map { all -> all.count { !it.isRead } }

    override suspend fun markRead(ids: List<String>) {
        markedRead += ids
        notifications.value = notifications.value.map { if (it.id in ids) it.copy(isRead = true) else it }
    }

    override suspend fun markReadForHandover(handoverId: String) {
        readHandovers += handoverId
        markRead(notifications.value.filter { it.handoverId == handoverId && !it.isRead }.map { it.id })
    }
}

fun handoverSettings(
    myMemberId: String = "member-org-1",
    role: MemberRole = MemberRole.Manager,
    requireSignature: Boolean = false,
    allowPeerTransfers: Boolean = false,
) = HandoverSettings(myMemberId, role, "org-1", allowPeerTransfers, requireSignature)

/** A handover with sensible defaults for tests. */
fun handover(
    key: String = "h1",
    id: String? = "server-$key",
    status: HandoverStatus = HandoverStatus.Pending,
    type: HandoverType = HandoverType.Issue,
    sender: String = "member-sender",
    receiver: String = "member-org-1",
    initiatedBy: String = sender,
    syncState: SyncState = SyncState.Recorded,
    syncErrorCode: String? = null,
    receiptPath: String? = null,
    createdAt: Instant = Instant.parse("2026-12-11T09:00:00Z"),
) = Handover(
    key = key,
    id = id,
    organizationId = "org-1",
    type = type,
    status = status,
    assetId = "asset-server-1",
    assetKey = "asset-1",
    assetName = "Laptop",
    assetTag = "LAP-1",
    senderMemberId = sender,
    senderName = "Sam Sender",
    receiverMemberId = receiver,
    receiverName = "Rita Receiver",
    initiatedBy = initiatedBy,
    locationName = null,
    notes = null,
    receiptNumber = null,
    receiptPath = receiptPath,
    createdAt = createdAt,
    updatedAt = createdAt,
    expiresAt = createdAt.plusSeconds(72 * 3600),
    completedAt = null,
    cancelledAt = null,
    cancelReason = null,
    syncState = syncState,
    syncErrorCode = syncErrorCode,
)
