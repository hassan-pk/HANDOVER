// send-invitation-email: emails an invitation link through Resend. Called by the database (pg_net)
// right after create_invitation / resend_invitation with `{invitation_id, token}` and the shared
// secret in `x-webhook-secret`. See docs/api/team.md#invitation-emails and docs/ops/email.md.
//
// Flow: authenticate → validate the payload → load the email's content from the database for this
// invitation AND token (never trust the payload) → not configured? record it → render → send with an
// idempotency key per send → record sent / failed. The token is never logged, stored or returned:
// pg_net keeps this function's response in net._http_response.

import { isInternalRequest } from "../_shared/auth.ts";
import { preflight } from "../_shared/cors.ts";
import { errorResponse, json } from "../_shared/http.ts";
import { ruleCode, TOKEN_PATTERN, UUID_PATTERN } from "../_shared/invitations.ts";
import { errorMessage, type Logger } from "../_shared/log.ts";
import type { Db } from "../_shared/supabase.ts";
import { renderInvitationEmail } from "./email.ts";
import { sendWithResend } from "./resend.ts";

export const DEFAULT_LINK_BASE = "https://handover-web-brown.vercel.app";

export interface EmailConfig {
  /** RESEND_API_KEY */
  resendApiKey: string | undefined;
  /** INVITE_FROM_EMAIL, e.g. `Handover <invites@example.com>` */
  fromEmail: string | undefined;
  /** INVITE_LINK_BASE: the web app that serves /invite/<token>. */
  linkBase: string | undefined;
}

export interface Deps {
  serviceRoleKey: string | undefined;
  /** INVITE_WEBHOOK_SECRET (same value as the Vault secret invite_webhook_secret). */
  webhookSecret: string | undefined;
  config: EmailConfig;
  db: Db;
  fetch: typeof fetch;
  log: Logger;
}

/** `invitation_email_context()`; the fields the email needs. */
export interface EmailContext {
  invitation_id: string;
  email: string;
  organization_name: string;
  invited_by_name: string | null;
  role: string;
  expires_at: string;
  send_count: number;
}

/** The base URL for links, or null when INVITE_LINK_BASE is not a usable https URL. */
export function linkBaseOf(raw: string | undefined): string | null {
  const value = (raw ?? "").trim() || DEFAULT_LINK_BASE;
  try {
    const url = new URL(value);
    const local = url.hostname === "localhost" || url.hostname === "127.0.0.1";
    if (url.protocol !== "https:" && !(local && url.protocol === "http:")) return null;
    if (url.search || url.hash || url.username || url.password) return null;
    return url.toString().replace(/\/+$/, "");
  } catch {
    return null;
  }
}

export function inviteLink(base: string, token: string): string {
  return `${base}/invite/${encodeURIComponent(token)}`;
}

/** A plausible From header: an address, optionally with a display name (`Name <a@b.c>`). */
export function isValidFrom(value: string | undefined): value is string {
  if (!value) return false;
  return /^([^<>\r\n]{1,100} <[^@\s<>]+@[^@\s<>]+\.[^@\s<>]+>|[^@\s<>]+@[^@\s<>]+\.[^@\s<>]+)$/
    .test(value.trim());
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

  let body: Record<string, unknown>;
  try {
    const parsed = await req.json();
    if (!parsed || typeof parsed !== "object") throw new Error("not an object");
    body = parsed as Record<string, unknown>;
  } catch {
    return errorResponse(400, "INVALID_JSON", "Body must be a JSON object.");
  }
  const invitationId = body.invitation_id;
  const token = body.token;
  if (typeof invitationId !== "string" || !UUID_PATTERN.test(invitationId)) {
    return errorResponse(400, "VALIDATION_FAILED", "invitation_id must be a UUID.");
  }
  if (typeof token !== "string" || !TOKEN_PATTERN.test(token)) {
    return errorResponse(400, "VALIDATION_FAILED", "token is missing or malformed.");
  }
  const log: Logger = (level, msg, fields) =>
    deps.log(level, msg, { invitation_id: invitationId, ...fields });

  let ctx: EmailContext;
  try {
    ctx = await deps.db.rpc("invitation_email_context", {
      p_invitation_id: invitationId,
      p_token: token,
    }) as EmailContext;
  } catch (e) {
    const code = ruleCode(e);
    if (code === "INVITATION_INVALID" || code === "INVITATION_EXPIRED") {
      // Revoked, accepted, expired or resent (new token) before this email went out: nothing to send,
      // and the row's status belongs to whichever send is current.
      log("info", "invitation no longer sendable", { code });
      return errorResponse(409, code, "This invitation can no longer be sent.");
    }
    log("error", "loading the invitation failed", { error: errorMessage(e) });
    return errorResponse(500, "INTERNAL", "Could not load the invitation.");
  }

  const record = async (status: "sent" | "failed" | "not_configured", error: string | null) => {
    try {
      await deps.db.rpc("record_invitation_email", {
        p_invitation_id: invitationId,
        p_status: status,
        p_error: error,
        p_send_count: ctx.send_count,
      });
    } catch (e) {
      log("error", "recording the email status failed", { status, error: errorMessage(e) });
    }
  };

  const { resendApiKey, fromEmail } = deps.config;
  const base = linkBaseOf(deps.config.linkBase);
  const missing = !resendApiKey
    ? "RESEND_NOT_CONFIGURED"
    : !isValidFrom(fromEmail)
    ? "INVITE_FROM_NOT_CONFIGURED"
    : !base
    ? "INVITE_LINK_BASE_INVALID"
    : null;
  if (missing || !resendApiKey || !base || !isValidFrom(fromEmail)) {
    log("warn", "invitation email is not configured", { code: missing });
    await record("not_configured", missing);
    return json({ email_status: "not_configured", error: missing });
  }

  const message = renderInvitationEmail({
    organizationName: ctx.organization_name,
    invitedByName: ctx.invited_by_name,
    role: ctx.role,
    email: ctx.email,
    expiresAt: ctx.expires_at,
    link: inviteLink(base, token),
  });
  const result = await sendWithResend(deps.fetch, resendApiKey, {
    from: fromEmail.trim(),
    to: ctx.email,
    ...message,
  }, `invitation-${invitationId}-${ctx.send_count}`);

  if (result.ok) {
    await record("sent", null);
    log("info", "invitation email sent", { provider_id: result.id, send: ctx.send_count });
    return json({ email_status: "sent" });
  }
  await record("failed", result.code);
  log("error", "invitation email failed", { code: result.code, send: ctx.send_count });
  return errorResponse(502, result.code, "The email provider did not accept the email.");
}
