package com.handover.core.data.handover

import com.handover.core.common.result.Outcome
import com.handover.core.model.Asset
import com.handover.core.model.Handover
import com.handover.core.model.HandoverDetails
import com.handover.core.model.HandoverDraft
import com.handover.core.model.HandoverEligibility
import com.handover.core.model.HandoverIntent
import com.handover.core.model.HandoverResponse
import com.handover.core.model.HandoverSegment
import com.handover.core.model.HandoverSettings
import com.handover.core.model.HandoverSubmission
import com.handover.core.model.HandoverType
import com.handover.core.model.LastInspection
import com.handover.core.model.ResponseDraft
import com.handover.core.model.TeamMember
import java.io.File
import kotlinx.coroutines.flow.Flow

/**
 * Handovers of the active organization (docs/api/handovers.md).
 *
 * Offline-first like assets: screens observe Room only. [submit], [respond] and [cancel] write
 * the optimistic local rows (marked pending: "Saved on this device — not yet recorded") and
 * queue outbox entries: evidence files first, then the RPC that references them. The server's
 * answer replaces the local rows; only then is a handover "Recorded". A refusal marks it failed
 * with the server's rule code, and the user chooses [prepareResubmission] or [discard].
 */
interface HandoverRepository {

    /** The signed-in member's role and the organization's handover policy. Null without one. */
    fun observeSettings(): Flow<HandoverSettings?>

    /** Handovers in [segment] for the signed-in member, newest first. */
    fun observeHandovers(segment: HandoverSegment): Flow<List<Handover>>

    /** How many handovers each segment holds (tab badges). */
    fun observeSegmentCounts(): Flow<Map<HandoverSegment, Int>>

    /** A handover by local key or server id, with its children; null when unknown. */
    fun observeDetails(key: String): Flow<HandoverDetails?>

    /** Whether the signed-in member may start [intent] on an asset (local key or server id), and which type. */
    fun observeEligibility(assetKey: String, intent: HandoverIntent): Flow<HandoverEligibility?>

    /** Members who may receive a handover of [type], the people the user handed to most recently first. */
    fun observeReceivers(type: HandoverType): Flow<List<TeamMember>>

    /** Assets the signed-in member holds now (for "Return"). */
    fun observeMyAssets(): Flow<List<Asset>>

    /** The asset's last inspection, to prefill the wizard. [assetId] is the server id. */
    suspend fun lastInspection(assetId: String): LastInspection

    /** Pulls the active organization's changes now (pull-to-refresh). */
    suspend fun refresh(): Outcome<Unit>

    /** Fetches one handover from the server (a link opened before the pull has it). */
    suspend fun refreshHandover(handoverId: String): Outcome<Unit>

    // ── Drafts ───────────────────────────────────────────────────────────────

    suspend fun loadDraft(draftId: String): HandoverDraft?

    suspend fun saveDraft(draft: HandoverDraft)

    /** The newest unfinished handover in the active organization other than [exceptDraftId], once an asset was chosen. */
    suspend fun latestDraft(exceptDraftId: String): HandoverDraft? = null

    /** Removes a draft and its photos. */
    suspend fun deleteDraft(draftId: String)

    suspend fun loadResponseDraft(handoverKey: String): ResponseDraft?

    suspend fun saveResponseDraft(draft: ResponseDraft)

    suspend fun deleteResponseDraft(handoverKey: String)

    /** Keeps a processed photo (in the cache) for a draft. Returns the kept file's path. */
    suspend fun keepPhoto(draftFolder: String, photo: File): String

    suspend fun deletePhoto(path: String)

    // ── Commands ─────────────────────────────────────────────────────────────

    /** Queues a new handover. Returns its key. The draft is consumed. */
    suspend fun submit(submission: HandoverSubmission): Outcome<String>

    /** Queues the receiver's answer. */
    suspend fun respond(response: HandoverResponse): Outcome<Unit>

    /** Cancels a pending handover (initiator or Manager+). One that never reached the server is discarded. */
    suspend fun cancel(key: String, reason: String?): Outcome<Unit>

    /** Sends a failed command again unchanged (e.g. after a missing file was a transient problem). */
    suspend fun retry(key: String)

    /**
     * Drops the failed or queued local changes of a handover: a submission that never reached
     * the server disappears; a refused response or cancellation goes back to the server's version.
     */
    suspend fun discard(key: String): Outcome<Unit>

    /**
     * "Edit and resubmit": turns a refused submission back into a draft with new client ids and
     * removes the refused copy. Returns the draft's id.
     */
    suspend fun prepareResubmission(key: String): Outcome<String>

    // ── Evidence and receipts ───────────────────────────────────────────────

    /**
     * Downloads the handover's photos and signatures that are not on this device yet (through
     * short-lived signed URLs) and keeps them for offline viewing. Returns local files by storage
     * path; evidence that cannot be downloaded now is left out.
     */
    suspend fun downloadEvidence(details: HandoverDetails): Map<String, String>

    /** Downloads the receipt PDF into the shareable cache. Fails while the receipt is being generated. */
    suspend fun downloadReceipt(key: String): Outcome<File>
}
