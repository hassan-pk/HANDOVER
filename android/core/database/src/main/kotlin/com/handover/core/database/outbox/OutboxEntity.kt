package com.handover.core.database.outbox

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * A write that must reach the server. Rows are deleted once the server confirms them, so an
 * entry's presence means "not yet recorded".
 *
 * [clientId] is the idempotency key sent to the server: replaying the same entry after a lost
 * response can never create a second record.
 */
@Entity(
    tableName = "outbox",
    indices = [Index("state", "created_at"), Index("depends_on"), Index("entity_key")],
)
data class OutboxEntity(
    @PrimaryKey
    @ColumnInfo(name = "client_id") val clientId: String,
    @ColumnInfo(name = "type") val type: OutboxType,
    /** JSON body for the operation; its schema is owned by the operation's handler. */
    @ColumnInfo(name = "payload") val payload: String,
    /** Another entry that must be confirmed first, e.g. a photo upload before its handover. */
    @ColumnInfo(name = "depends_on") val dependsOn: String? = null,
    @ColumnInfo(name = "state") val state: OutboxState = OutboxState.Pending,
    /**
     * The local record the entry changes (e.g. an asset's client id). Entries for the same record
     * are chained through [dependsOn] so that they reach the server in order.
     */
    @ColumnInfo(name = "entity_key") val entityKey: String? = null,
    @ColumnInfo(name = "attempts") val attempts: Int = 0,
    /** Server rule code (e.g. ASSET_HAS_PENDING_HANDOVER) when [state] is [OutboxState.Failed]. */
    @ColumnInfo(name = "error_code") val errorCode: String? = null,
    @ColumnInfo(name = "error_message") val errorMessage: String? = null,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
)

enum class OutboxType {
    UploadFile,
    CreateAsset,
    UpdateAsset,
    AddAssetPhoto,
    DeleteAssetPhoto,
    SetPrimaryAssetPhoto,
    SubmitHandover,
    RespondToHandover,
    CancelHandover,
    MarkNotificationsRead,
}

enum class OutboxState {
    /** Waiting to be sent. */
    Pending,

    /** Being sent right now. Reset to [Pending] at startup in case the process died mid-send. */
    InFlight,

    /** The server rejected it permanently. Needs a user decision; never retried automatically. */
    Failed,
}
