// The receipt pipeline as a plain function of (request, deps), so it can be tested without a
// network. `index.ts` wires the real dependencies.
//
// Flow: authenticate → read handover id → re-load from the database (never trust the payload) →
// skip unless completed/rejected → skip if already generated → load data and images → render →
// hash → upload (no overwrite) → set receipt_path/receipt_sha256 only where still null → tell the
// parties (`notify_receipt_ready`, idempotent, so it also runs when the receipt already exists).

import { encodeHex } from "@std/encoding/hex";
import { isInternalRequest } from "../_shared/auth.ts";
import { preflight } from "../_shared/cors.ts";
import { errorResponse, json } from "../_shared/http.ts";
import { errorMessage, type Logger } from "../_shared/log.ts";
import type { Db, Storage } from "../_shared/supabase.ts";
import { loadHandoverState, loadReceiptData, NotFoundError } from "./load.ts";
import { MAX_PHOTOS, type PartyRole, type ReceiptData, type ReceiptImages } from "./model.ts";
import { render } from "./render.ts";

export const BUCKETS = {
  receipts: "receipts",
  branding: "org-branding",
  photos: "handover-photos",
  signatures: "signatures",
} as const;

export interface Deps {
  serviceRoleKey: string | undefined;
  webhookSecret: string | undefined;
  db: Db;
  storage: Storage;
  log: Logger;
  /** Overridable for tests; defaults to `render`. */
  render?: typeof render;
}

/** Database function that inserts `receipt_ready` notifications for the parties (service role). */
export const NOTIFY_RPC = "notify_receipt_ready";

const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
const FINAL = new Set(["completed", "rejected"]);

export function receiptPath(organizationId: string, handoverId: string): string {
  return `${organizationId}/${handoverId}.pdf`;
}

export async function sha256Hex(bytes: Uint8Array): Promise<string> {
  return encodeHex(new Uint8Array(await crypto.subtle.digest("SHA-256", new Uint8Array(bytes))));
}

/** `{handover_id}` (manual) or a Database Webhook payload `{type, table, record, old_record}`. */
export function extractHandoverId(body: unknown): string | null {
  if (!body || typeof body !== "object") return null;
  const b = body as Record<string, unknown>;
  if (typeof b.handover_id === "string") return b.handover_id;
  if (b.table === "handovers" && b.record && typeof b.record === "object") {
    const id = (b.record as Record<string, unknown>).id;
    if (typeof id === "string") return id;
  }
  return null;
}

export async function handle(req: Request, deps: Deps): Promise<Response> {
  const pre = preflight(req);
  if (pre) return pre;
  if (req.method !== "POST") return errorResponse(405, "METHOD_NOT_ALLOWED", "Use POST.");

  if (
    !(await isInternalRequest(req, {
      serviceRoleKey: deps.serviceRoleKey,
      webhookSecret: deps.webhookSecret,
    }))
  ) {
    deps.log("warn", "unauthorized request");
    return errorResponse(401, "UNAUTHORIZED", "Missing or invalid credentials.");
  }

  let body: unknown;
  try {
    body = await req.json();
  } catch {
    return errorResponse(400, "INVALID_JSON", "Body must be JSON.");
  }
  const handoverId = extractHandoverId(body);
  if (!handoverId || !UUID.test(handoverId)) {
    return errorResponse(400, "INVALID_HANDOVER_ID", "Provide handover_id or a handovers record.");
  }
  const log: Logger = (level, msg, fields) =>
    deps.log(level, msg, { handover_id: handoverId, ...fields });

  try {
    const state = await loadHandoverState(deps.db, handoverId);
    if (!state) return errorResponse(404, "HANDOVER_NOT_FOUND", "Handover not found.");
    if (!FINAL.has(state.status)) {
      log("info", "skipped: not final", { status: state.status });
      return json({ result: "skipped", reason: "status_not_final", status: state.status });
    }
    if (state.receiptPath) {
      log("info", "skipped: already generated");
      return json({
        result: "already_generated",
        receipt_path: state.receiptPath,
        receipt_sha256: state.receiptSha256,
        notified: await notifyParties(deps.db, handoverId, log),
      });
    }

    const data = await loadReceiptData(deps.db, handoverId);
    const images = await fetchImages(deps.storage, data, log);
    const pdf = await (deps.render ?? render)(data, images);
    const sha = await sha256Hex(pdf);
    const path = receiptPath(state.organizationId, handoverId);

    const uploaded = await deps.storage.upload(BUCKETS.receipts, path, pdf, "application/pdf");
    if (uploaded === "exists") {
      // A previous attempt may have uploaded and then failed before recording the hash. Accept the
      // stored object only if it is byte-for-byte what we would produce now.
      const existing = await deps.storage.download(BUCKETS.receipts, path);
      const existingSha = existing ? await sha256Hex(existing) : null;
      if (existingSha !== sha) {
        log("error", "stored receipt differs from rendered receipt", {
          path,
          sha256: sha,
          stored_sha256: existingSha,
        });
        return errorResponse(
          409,
          "RECEIPT_CONFLICT",
          "A different receipt is already stored for this handover.",
        );
      }
      log("info", "receipt object already stored with matching hash", { path });
    }

    const updated = await deps.db.update(
      "handovers",
      { receipt_path: path, receipt_sha256: sha },
      { eq: { id: handoverId }, isNull: ["receipt_path"] },
    );
    if (updated === 0) {
      // Lost a race with a concurrent invocation: fine only if it recorded the same document.
      const now = await loadHandoverState(deps.db, handoverId);
      if (now?.receiptPath === path && now.receiptSha256 === sha) {
        log("info", "receipt recorded concurrently", { path });
        return json({
          result: "already_generated",
          receipt_path: path,
          receipt_sha256: sha,
          notified: await notifyParties(deps.db, handoverId, log),
        });
      }
      log("error", "receipt columns could not be set", { path });
      return errorResponse(
        409,
        "RECEIPT_CONFLICT",
        "The handover already has a different receipt.",
      );
    }

    log("info", "receipt generated", { path, sha256: sha, bytes: pdf.length });
    return json({
      result: "generated",
      receipt_path: path,
      receipt_sha256: sha,
      notified: await notifyParties(deps.db, handoverId, log),
    });
  } catch (e) {
    if (e instanceof NotFoundError) {
      log("error", "receipt data incomplete", { error: errorMessage(e) });
      return errorResponse(404, "NOT_FOUND", "Data for this handover could not be found.");
    }
    log("error", "receipt generation failed", { error: errorMessage(e) });
    return errorResponse(500, "INTERNAL", "Receipt generation failed.");
  }
}

/**
 * Creates the `receipt_ready` notifications (once per party; repeated calls create none). Returns
 * how many were created, or null if the call failed: the receipt itself is stored and recorded by
 * then, so a failure is logged and the next invocation for this handover retries it.
 */
export async function notifyParties(
  db: Db,
  handoverId: string,
  log: Logger,
): Promise<number | null> {
  try {
    const created = Number(await db.rpc(NOTIFY_RPC, { p_handover_id: handoverId }));
    if (created > 0) log("info", "parties notified", { notifications: created });
    return Number.isFinite(created) ? created : null;
  } catch (e) {
    log("error", "receipt_ready notification failed", { error: errorMessage(e) });
    return null;
  }
}

/** Logo, up to six photos and the drawn signatures. Missing or unreadable files are skipped. */
export async function fetchImages(
  storage: Storage,
  data: ReceiptData,
  log: Logger,
): Promise<ReceiptImages> {
  const get = async (bucket: string, path: string | null): Promise<Uint8Array | null> => {
    if (!path) return null;
    try {
      const bytes = await storage.download(bucket, path);
      if (!bytes) log("warn", "image not found", { bucket, path });
      return bytes;
    } catch (e) {
      log("warn", "image download failed", { bucket, path, error: errorMessage(e) });
      return null;
    }
  };

  const photoList = data.photos.slice(0, MAX_PHOTOS);
  const [logo, photoBytes, signatureBytes] = await Promise.all([
    get(BUCKETS.branding, data.organization.logoPath),
    Promise.all(photoList.map((p) => get(BUCKETS.photos, p.storagePath))),
    Promise.all(
      (["sender", "receiver"] as PartyRole[]).map((party) =>
        get(
          BUCKETS.signatures,
          data.acknowledgements.find((a) => a.party === party)?.signaturePath ?? null,
        )
      ),
    ),
  ]);

  const photos = new Map<string, Uint8Array>();
  photoList.forEach((p, i) => {
    const b = photoBytes[i];
    if (b) photos.set(p.storagePath, b);
  });
  const signatures: Partial<Record<PartyRole, Uint8Array>> = {};
  if (signatureBytes[0]) signatures.sender = signatureBytes[0];
  if (signatureBytes[1]) signatures.receiver = signatureBytes[1];
  return { logo, photos, signatures };
}
