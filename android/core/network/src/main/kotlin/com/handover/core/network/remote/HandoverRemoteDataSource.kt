package com.handover.core.network.remote

import com.handover.core.common.result.Outcome
import com.handover.core.network.model.ActivityEventDto
import com.handover.core.network.model.AssetAssignmentDto
import com.handover.core.network.model.DashboardSummaryDto
import com.handover.core.network.model.HandoverAccessoryDto
import com.handover.core.network.model.HandoverAcknowledgementDto
import com.handover.core.network.model.HandoverDiscrepancyDto
import com.handover.core.network.model.HandoverDto
import com.handover.core.network.model.HandoverPhotoDto
import com.handover.core.network.model.NotificationDto
import com.handover.core.network.model.RespondToHandoverRequest
import com.handover.core.network.model.SubmitHandoverRequest
import kotlin.time.Duration

/** The handover children of a set of handovers, read in one round of requests. */
data class HandoverChildrenDto(
    val accessories: List<HandoverAccessoryDto>,
    val acknowledgements: List<HandoverAcknowledgementDto>,
    val photos: List<HandoverPhotoDto>,
    val discrepancies: List<HandoverDiscrepancyDto>,
)

/** Handovers, custody, notifications and the dashboard (docs/api/handovers.md, reports.md). */
interface HandoverRemoteDataSource {

    /** Handovers of [organizationId] the caller may see, changed after [after], oldest change first. */
    suspend fun fetchHandovers(organizationId: String, after: SyncKey?, limit: Int): Outcome<List<HandoverDto>>

    /** One handover with its children; null when it is not visible. */
    suspend fun fetchHandover(handoverId: String): Outcome<HandoverDto?>

    /** One handover by the client id this device submitted it with; null when the server does not have it. */
    suspend fun fetchHandoverByClientId(clientId: String): Outcome<HandoverDto?>

    /** Every child row of the given handovers (server ids). */
    suspend fun fetchChildren(handoverIds: List<String>): Outcome<HandoverChildrenDto>

    /** Discrepancies created or resolved after [since] (ISO-8601), for resolutions. */
    suspend fun fetchDiscrepancyChanges(organizationId: String, since: String?): Outcome<List<HandoverDiscrepancyDto>>

    /** Assignments started or ended after [since] (ISO-8601). */
    suspend fun fetchAssignmentChanges(organizationId: String, since: String?): Outcome<List<AssetAssignmentDto>>

    /** The caller's notifications created after [after], oldest first. */
    suspend fun fetchNotifications(organizationId: String, after: SyncKey?, limit: Int): Outcome<List<NotificationDto>>

    suspend fun submitHandover(request: SubmitHandoverRequest): Outcome<HandoverDto>

    suspend fun respondToHandover(request: RespondToHandoverRequest): Outcome<HandoverDto>

    suspend fun cancelHandover(handoverId: String, reason: String?): Outcome<HandoverDto>

    /** Returns how many notifications the server marked read. */
    suspend fun markNotificationsRead(ids: List<String>): Outcome<Int>

    suspend fun dashboardSummary(organizationId: String): Outcome<DashboardSummaryDto>

    suspend fun myActivity(organizationId: String, limit: Int): Outcome<List<ActivityEventDto>>

    /**
     * Uploads an evidence file without overwriting. An object that already exists counts as
     * success: paths are deterministic and evidence is immutable, so it is this file from an
     * earlier attempt whose response was lost.
     */
    suspend fun uploadFile(bucket: String, path: String, bytes: ByteArray, contentType: String): Outcome<Unit>

    /** Short-lived signed URLs for [paths] in [bucket]; paths the caller may not read are left out. */
    suspend fun signedUrls(bucket: String, paths: List<String>, expiresIn: Duration): Outcome<Map<String, String>>

    suspend fun signedUrl(bucket: String, path: String, expiresIn: Duration): Outcome<String>

    /** Downloads [url] (a signed URL). */
    suspend fun download(url: String): Outcome<ByteArray>
}
