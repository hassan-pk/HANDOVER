package com.handover.core.data.handover

import com.handover.core.network.model.RespondToHandoverRequest
import com.handover.core.network.model.SubmitHandoverRequest
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

// Outbox payloads of the handover commands. Their schema is private to this package: the queue
// only stores the JSON. Keep fields additive so that entries queued by an older app version parse.

/** Upload of one evidence file (photo or signature) to its deterministic path. */
@Serializable
internal data class HandoverFilePayload(
    @SerialName("bucket") val bucket: String,
    @SerialName("path") val path: String,
    @SerialName("local_path") val localPath: String,
    @SerialName("content_type") val contentType: String,
    @SerialName("handover_key") val handoverKey: String,
)

/** `submit_handover(p)`; [request] carries both client ids, generated once per draft. */
@Serializable
internal data class SubmitHandoverPayload(
    @SerialName("handover_key") val handoverKey: String,
    @SerialName("request") val request: SubmitHandoverRequest,
)

/** `respond_to_handover(p)`; [request] carries the acknowledgement's client id. */
@Serializable
internal data class RespondToHandoverPayload(
    @SerialName("handover_key") val handoverKey: String,
    @SerialName("request") val request: RespondToHandoverRequest,
)

@Serializable
internal data class CancelHandoverPayload(
    @SerialName("handover_key") val handoverKey: String,
    @SerialName("reason") val reason: String? = null,
)

@Serializable
internal data class MarkNotificationsReadPayload(
    @SerialName("ids") val ids: List<String>,
)

internal object HandoverFiles {
    const val JPEG = "image/jpeg"
    const val PNG = "image/png"

    /** The JSON key only handover file uploads have; asset photo uploads share the entry type. */
    const val BUCKET_KEY = "bucket"
}
