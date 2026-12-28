package com.handover.core.database.handover

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import com.handover.core.database.asset.RowSyncState
import kotlinx.coroutines.flow.Flow

@Dao
abstract class HandoverDao {

    // ── Handovers ───────────────────────────────────────────────────────────

    /** Every handover of an organization stored on this device, newest first. */
    @Query("$SELECT_HANDOVER WHERE h.organization_id = :organizationId ORDER BY h.created_at DESC")
    abstract fun observeHandovers(organizationId: String): Flow<List<HandoverWithNames>>

    /** A handover by its client id or its server id. */
    @Query("$SELECT_HANDOVER WHERE h.client_id = :key OR h.id = :key LIMIT 1")
    abstract fun observeHandover(key: String): Flow<HandoverWithNames?>

    @Query("SELECT * FROM handovers WHERE client_id = :key OR id = :key LIMIT 1")
    abstract suspend fun getHandover(key: String): HandoverEntity?

    @Upsert
    abstract suspend fun upsertHandover(handover: HandoverEntity)

    @Upsert
    protected abstract suspend fun upsertHandovers(handovers: List<HandoverEntity>)

    @Query("SELECT client_id FROM handovers WHERE client_id IN (:clientIds) AND sync_state != 'Recorded'")
    protected abstract suspend fun clientIdsWithLocalChanges(clientIds: List<String>): List<String>

    /**
     * Stores handovers pulled from the server. A handover with a local command still queued keeps
     * the local version: the outbox stores the server's answer when it sends the command.
     * Returns the rows actually stored.
     */
    @Transaction
    open suspend fun mergeServerHandovers(handovers: List<HandoverEntity>): List<HandoverEntity> {
        if (handovers.isEmpty()) return emptyList()
        val local = handovers.map { it.clientId }.chunked(MAX_VARIABLES).flatMap { clientIdsWithLocalChanges(it) }.toSet()
        val stored = handovers.filter { it.clientId !in local }
        upsertHandovers(stored)
        return stored
    }

    @Query("UPDATE handovers SET sync_state = :state, sync_error = :error WHERE client_id = :clientId")
    abstract suspend fun setSyncState(clientId: String, state: RowSyncState, error: String?)

    /** Whether the asset (server id) has a pending handover that has not expired at [now]. */
    @Query(
        """
        SELECT COUNT(*) > 0 FROM handovers
        WHERE asset_id = :assetId AND status = 'pending' AND (expires_at IS NULL OR expires_at > :now)
        """,
    )
    abstract fun observeHasPendingHandover(assetId: String, now: Long): Flow<Boolean>

    /** The current holder of an asset (server id), from the open assignments stored by the pull. */
    @Query("SELECT member_id FROM asset_holders WHERE asset_id = :assetId")
    abstract fun observeHolder(assetId: String): Flow<String?>

    /** The handover policy of an organization (null until its row is stored). */
    @Query("SELECT allow_peer_transfers, require_signature FROM organizations WHERE id = :organizationId")
    abstract fun observeOrganizationPolicy(organizationId: String): Flow<OrganizationPolicyRow?>

    /** The newest handover of an asset with its sender's and receiver's inspection results. */
    @Query(
        """
        SELECT h.client_id AS handover_client_id, h.status AS status,
               s.condition AS sender_condition, r.condition AS receiver_condition
        FROM handovers h
        LEFT JOIN handover_acknowledgements s ON s.handover_client_id = h.client_id AND s.party = 'sender'
        LEFT JOIN handover_acknowledgements r ON r.handover_client_id = h.client_id AND r.party = 'receiver'
        WHERE h.asset_id = :assetId AND h.status IN ('pending', 'completed', 'rejected')
        ORDER BY h.created_at DESC
        LIMIT 1
        """,
    )
    abstract suspend fun lastInspection(assetId: String): LastInspectionRow?

    /** Deletes a handover that never reached the server, with everything stored for it. */
    @Transaction
    open suspend fun deleteHandoverAndChildren(clientId: String) {
        deleteHandover(clientId)
        deleteAccessories(clientId)
        deleteAcknowledgements(clientId)
        deletePhotos(clientId)
        deleteDiscrepancies(clientId)
    }

    @Query("DELETE FROM handovers WHERE client_id = :clientId")
    protected abstract suspend fun deleteHandover(clientId: String)

    // ── Children ────────────────────────────────────────────────────────────

    @Query("SELECT * FROM handover_accessories WHERE handover_client_id = :handoverClientId ORDER BY position, name")
    abstract fun observeAccessories(handoverClientId: String): Flow<List<HandoverAccessoryEntity>>

    @Query("SELECT * FROM handover_accessories WHERE handover_client_id = :handoverClientId ORDER BY position, name")
    abstract suspend fun getAccessories(handoverClientId: String): List<HandoverAccessoryEntity>

    @Query("SELECT * FROM handover_acknowledgements WHERE handover_client_id = :handoverClientId")
    abstract fun observeAcknowledgements(handoverClientId: String): Flow<List<HandoverAcknowledgementEntity>>

    @Query("SELECT * FROM handover_acknowledgements WHERE handover_client_id = :handoverClientId")
    abstract suspend fun getAcknowledgements(handoverClientId: String): List<HandoverAcknowledgementEntity>

    @Query("SELECT * FROM handover_photos WHERE handover_client_id = :handoverClientId ORDER BY party DESC, created_at")
    abstract fun observePhotos(handoverClientId: String): Flow<List<HandoverPhotoEntity>>

    @Query("SELECT * FROM handover_photos WHERE handover_client_id = :handoverClientId")
    abstract suspend fun getPhotos(handoverClientId: String): List<HandoverPhotoEntity>

    @Query("SELECT * FROM handover_discrepancies WHERE handover_client_id = :handoverClientId ORDER BY created_at")
    abstract fun observeDiscrepancies(handoverClientId: String): Flow<List<HandoverDiscrepancyEntity>>

    @Upsert
    abstract suspend fun upsertAccessories(accessories: List<HandoverAccessoryEntity>)

    @Upsert
    abstract suspend fun upsertAcknowledgements(acknowledgements: List<HandoverAcknowledgementEntity>)

    @Upsert
    abstract suspend fun upsertPhotos(photos: List<HandoverPhotoEntity>)

    @Upsert
    abstract suspend fun upsertDiscrepancies(discrepancies: List<HandoverDiscrepancyEntity>)

    @Query("UPDATE handover_photos SET local_path = :localPath WHERE storage_path = :storagePath")
    abstract suspend fun setPhotoLocalPath(storagePath: String, localPath: String?)

    @Query("DELETE FROM handover_acknowledgements WHERE handover_client_id = :handoverClientId AND party = :party")
    abstract suspend fun deleteAcknowledgement(handoverClientId: String, party: String)

    /**
     * Replaces what is stored for a handover with the server's children. Photos keep the file
     * taken on this device, so a photo never has to be downloaded by the person who took it.
     */
    @Transaction
    open suspend fun replaceChildren(
        handoverClientId: String,
        accessories: List<HandoverAccessoryEntity>,
        acknowledgements: List<HandoverAcknowledgementEntity>,
        photos: List<HandoverPhotoEntity>,
        discrepancies: List<HandoverDiscrepancyEntity>,
    ) {
        val localFiles = getPhotos(handoverClientId).associate { it.storagePath to it.localPath }
        deleteAccessories(handoverClientId)
        deleteAcknowledgements(handoverClientId)
        deletePhotos(handoverClientId)
        deleteDiscrepancies(handoverClientId)
        upsertAccessories(accessories)
        upsertAcknowledgements(acknowledgements)
        upsertPhotos(photos.map { photo -> photo.copy(localPath = photo.localPath ?: localFiles[photo.storagePath]) })
        upsertDiscrepancies(discrepancies)
    }

    @Query("DELETE FROM handover_accessories WHERE handover_client_id = :handoverClientId")
    protected abstract suspend fun deleteAccessories(handoverClientId: String)

    @Query("DELETE FROM handover_acknowledgements WHERE handover_client_id = :handoverClientId")
    protected abstract suspend fun deleteAcknowledgements(handoverClientId: String)

    @Query("DELETE FROM handover_photos WHERE handover_client_id = :handoverClientId")
    protected abstract suspend fun deletePhotos(handoverClientId: String)

    @Query("DELETE FROM handover_discrepancies WHERE handover_client_id = :handoverClientId")
    protected abstract suspend fun deleteDiscrepancies(handoverClientId: String)

    /** Applies resolutions pulled on their own (the parent handover is final and does not change). */
    @Query("UPDATE handover_discrepancies SET resolved_at = :resolvedAt, resolution_note = :note WHERE id = :id")
    abstract suspend fun setDiscrepancyResolution(id: String, resolvedAt: Long?, note: String?)

    // ── People and custody ──────────────────────────────────────────────────

    /**
     * Active members of an organization, each with the last time [myMemberId] handed something
     * to them (null when never), for the receiver picker.
     */
    @Query(
        """
        SELECT m.id, m.full_name, m.role, m.department_name, m.job_title,
               (SELECT MAX(h.created_at) FROM handovers h
                WHERE h.receiver_member_id = m.id AND h.sender_member_id = :myMemberId) AS last_handover_at
        FROM org_members m
        WHERE m.organization_id = :organizationId AND m.status = 'active'
        ORDER BY m.full_name COLLATE NOCASE
        """,
    )
    abstract fun observeMembers(organizationId: String, myMemberId: String): Flow<List<MemberWithRecency>>

    /** Names of an organization's members, by member id. */
    @Query("SELECT id, full_name FROM org_members WHERE organization_id = :organizationId")
    abstract fun observeMemberNames(organizationId: String): Flow<List<MemberNameRow>>

    @Upsert
    abstract suspend fun upsertAssignments(assignments: List<AssetAssignmentEntity>)

    /** Server ids of the assets [memberId] holds now. */
    @Query("SELECT asset_id FROM asset_assignments WHERE member_id = :memberId AND ended_at IS NULL")
    abstract fun observeHeldAssetIds(memberId: String): Flow<List<String>>

    // ── Notifications ───────────────────────────────────────────────────────

    @Query("SELECT * FROM notifications WHERE organization_id = :organizationId ORDER BY created_at DESC LIMIT :limit")
    abstract fun observeNotifications(organizationId: String, limit: Int): Flow<List<NotificationEntity>>

    @Query("SELECT COUNT(*) FROM notifications WHERE organization_id = :organizationId AND read_at IS NULL")
    abstract fun observeUnreadCount(organizationId: String): Flow<Int>

    @Query("SELECT id FROM notifications WHERE id IN (:ids) AND read_at IS NOT NULL")
    protected abstract suspend fun readIds(ids: List<String>): List<String>

    @Upsert
    protected abstract suspend fun upsertNotifications(notifications: List<NotificationEntity>)

    /** Stores pulled notifications; one read on this device stays read while the server catches up. */
    @Transaction
    open suspend fun mergeNotifications(notifications: List<NotificationEntity>) {
        if (notifications.isEmpty()) return
        val read = notifications.map { it.id }.chunked(MAX_VARIABLES).flatMap { readIds(it) }.toSet()
        upsertNotifications(notifications.filterNot { it.id in read && it.readAt == null })
    }

    @Query("UPDATE notifications SET read_at = :now WHERE id IN (:ids) AND read_at IS NULL")
    abstract suspend fun markNotificationsRead(ids: List<String>, now: Long): Int

    /** Notifications about one handover that are still unread. */
    @Query("SELECT id FROM notifications WHERE handover_id = :handoverId AND read_at IS NULL")
    abstract suspend fun unreadForHandover(handoverId: String): List<String>

    // ── Drafts and snapshots ────────────────────────────────────────────────

    @Query("SELECT * FROM handover_drafts WHERE draft_id = :draftId")
    abstract suspend fun getDraft(draftId: String): HandoverDraftEntity?

    /** Newest first. */
    @Query("SELECT * FROM handover_drafts WHERE organization_id = :organizationId AND kind = :kind ORDER BY updated_at DESC")
    abstract suspend fun getDrafts(organizationId: String, kind: String): List<HandoverDraftEntity>

    /**
     * The drafts of every organization on this device. An answer comes with the handover it answers;
     * its draft id is [responsePrefix] and that handover's client id or server id.
     */
    @Transaction
    @Query(
        """
        SELECT d.kind, d.state, h.client_id AS handover_client_id, h.status AS handover_status, h.expires_at AS handover_expires_at,
               s.condition AS sender_condition
        FROM handover_drafts d
        LEFT JOIN handovers h ON h.client_id = substr(d.draft_id, length(:responsePrefix) + 1)
            OR h.id = substr(d.draft_id, length(:responsePrefix) + 1)
        LEFT JOIN handover_acknowledgements s ON s.handover_client_id = h.client_id AND s.party = 'sender'
        """,
    )
    abstract fun observeAllDrafts(responsePrefix: String): Flow<List<DraftWithHandover>>

    @Upsert
    abstract suspend fun upsertDraft(draft: HandoverDraftEntity)

    @Query("DELETE FROM handover_drafts WHERE draft_id = :draftId")
    abstract suspend fun deleteDraft(draftId: String)

    @Query("SELECT * FROM remote_snapshots WHERE name = :name AND organization_id = :organizationId")
    abstract fun observeSnapshot(name: String, organizationId: String): Flow<RemoteSnapshotEntity?>

    @Upsert
    abstract suspend fun upsertSnapshot(snapshot: RemoteSnapshotEntity)

    private companion object {
        /** SQLite's default limit on bound variables is 999. */
        const val MAX_VARIABLES = 500

        const val SELECT_HANDOVER = """
            SELECT h.*, a.client_id AS asset_client_id, a.name AS asset_name, a.asset_tag AS asset_tag,
                   s.full_name AS sender_name, r.full_name AS receiver_name, l.name AS location_name,
                   a.category AS asset_category, a.serial_number AS asset_serial_number,
                   (SELECT COUNT(*) FROM handover_discrepancies d WHERE d.handover_client_id = h.client_id) AS problem_count,
                   (SELECT COUNT(*) FROM handover_discrepancies d
                    WHERE d.handover_client_id = h.client_id AND d.resolved_at IS NULL) AS open_problem_count
            FROM handovers h
            LEFT JOIN assets a ON a.id = h.asset_id
            LEFT JOIN org_members s ON s.id = h.sender_member_id
            LEFT JOIN org_members r ON r.id = h.receiver_member_id
            LEFT JOIN locations l ON l.id = h.location_id
        """
    }
}
