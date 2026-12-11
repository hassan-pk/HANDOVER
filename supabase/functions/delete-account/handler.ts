// The account-deletion flow as a plain function of (request, deps), so it can be tested without a
// network. `index.ts` wires the real dependencies (`deps.ts`). See docs/api/account-deletion.md.
//
// Flow: authenticate the user's JWT → require {confirm: "DELETE"} → preflight (as the user) →
// database step (service role, one transaction, re-checks the blockers) → device tokens → avatar
// files → soft-delete the auth user. The auth user goes last: while it exists the user can sign in
// and retry, and every earlier step is idempotent, so a retry after any failure completes the job.

import { preflight as corsPreflight } from "../_shared/cors.ts";
import { errorResponse, json } from "../_shared/http.ts";
import { errorMessage, type Logger } from "../_shared/log.ts";

export const CONFIRMATION = "DELETE";

/** Business-rule codes the database raises that the caller can fix (answered with 409). */
export const BLOCKER_CODES = new Set(["MEMBER_HOLDS_ASSETS", "OWNER_MUST_TRANSFER"]);

export interface Blocker {
  code: string;
  organization_id: string;
  organization_name: string;
  detail: string;
}

/** `public.account_deletion_preflight()`; only the fields the handler relies on. */
export interface Preflight {
  can_delete: boolean;
  blockers: Blocker[];
  organizations_to_archive?: { organization_id: string; organization_name: string }[];
}

/** `private.delete_account_data()`; only the fields the handler relies on. */
export interface DeletionResult {
  deleted: boolean;
  already_deleted: boolean;
  avatar_path: string | null;
}

/** A business-rule violation raised by the database (`errcode P0001`). */
export class RuleError extends Error {
  constructor(readonly code: string, readonly detail: string | null) {
    super(code);
    this.name = "RuleError";
  }
}

export interface Deps {
  /** The user id of a valid access token, or null if the token is invalid or the user is gone. */
  getUserId(jwt: string): Promise<string | null>;
  /** Runs the preflight RPC with the user's own token. */
  preflight(jwt: string): Promise<Preflight>;
  /** Runs every database effect (service role). Throws RuleError for business-rule violations. */
  deleteAccountData(userId: string): Promise<DeletionResult>;
  /** Deletes push device tokens. "skipped" when the table does not exist yet. */
  deleteDeviceTokens(userId: string): Promise<number | "skipped">;
  /** Removes the user's avatar objects; returns how many were removed. */
  removeAvatars(userId: string, avatarPath: string | null): Promise<number>;
  /** Soft-deletes the Supabase Auth user (anonymised, cannot sign in). */
  softDeleteAuthUser(userId: string): Promise<void>;
  log: Logger;
}

export function bearerToken(req: Request): string | null {
  const match = /^Bearer\s+(\S+)$/i.exec((req.headers.get("authorization") ?? "").trim());
  return match ? match[1] : null;
}

function blockerResponse(code: string, message: string, blockers: Blocker[]): Response {
  return json({ error: { code, message }, blockers }, 409);
}

export async function handle(req: Request, deps: Deps): Promise<Response> {
  const pre = corsPreflight(req);
  if (pre) return pre;
  if (req.method !== "POST") return errorResponse(405, "METHOD_NOT_ALLOWED", "Use POST.");

  const jwt = bearerToken(req);
  let userId: string | null = null;
  if (jwt) {
    try {
      userId = await deps.getUserId(jwt);
    } catch (e) {
      deps.log("error", "token verification failed", { error: errorMessage(e) });
      return errorResponse(500, "INTERNAL", "Could not verify your sign-in. Try again.");
    }
  }
  if (!jwt || !userId) {
    deps.log("warn", "unauthorized request");
    return errorResponse(401, "UNAUTHORIZED", "Sign in to delete your account.");
  }

  let body: unknown;
  try {
    body = await req.json();
  } catch {
    return errorResponse(400, "INVALID_JSON", "Body must be JSON.");
  }
  if (
    !body || typeof body !== "object" ||
    (body as Record<string, unknown>).confirm !== CONFIRMATION
  ) {
    return errorResponse(
      400,
      "CONFIRMATION_REQUIRED",
      `Confirm by sending {"confirm": "${CONFIRMATION}"}.`,
    );
  }

  const log: Logger = (level, msg, fields) => deps.log(level, msg, { user_id: userId, ...fields });

  // ── Preflight: explain blockers before changing anything ──
  let check: Preflight;
  try {
    check = await deps.preflight(jwt);
  } catch (e) {
    log("error", "preflight failed", { error: errorMessage(e) });
    return errorResponse(500, "INTERNAL", "Account deletion failed. Nothing was changed.");
  }
  if (!check.can_delete) {
    const first = check.blockers[0];
    log("info", "deletion blocked", { codes: check.blockers.map((b) => b.code) });
    return blockerResponse(
      first?.code ?? "DELETION_BLOCKED",
      first?.detail ?? "Your account cannot be deleted yet.",
      check.blockers,
    );
  }

  // ── Database (atomic; re-checks the blockers under locks) ──
  let result: DeletionResult;
  try {
    result = await deps.deleteAccountData(userId);
  } catch (e) {
    if (e instanceof RuleError && BLOCKER_CODES.has(e.code)) {
      log("info", "deletion blocked by the database", { code: e.code });
      return blockerResponse(e.code, e.detail ?? "Your account cannot be deleted yet.", []);
    }
    log("error", "database step failed", { error: errorMessage(e) });
    return errorResponse(500, "INTERNAL", "Account deletion failed. Nothing was changed.");
  }

  // ── Files, tokens and the auth user. The database step is done and idempotent: on any failure
  // the user is still signed in and a retry completes the deletion. ──
  try {
    const tokens = await deps.deleteDeviceTokens(userId);
    const avatars = await deps.removeAvatars(userId, result.avatar_path);
    await deps.softDeleteAuthUser(userId);
    log("info", "account deleted", {
      already_deleted: result.already_deleted,
      device_tokens: tokens,
      avatars_removed: avatars,
    });
  } catch (e) {
    log("error", "deletion incomplete", { error: errorMessage(e) });
    return errorResponse(
      500,
      "DELETION_INCOMPLETE",
      "Your account could not be fully deleted. Try again.",
    );
  }

  return json({ deleted: true });
}
