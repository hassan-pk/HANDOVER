// The push pipeline as a plain function of (request, deps), testable without a network. `index.ts`
// wires the real dependencies.
//
// Flow: authenticate → read the notification id → re-load the notification (never trust the
// payload) → skip if already pushed → find the recipient's user (active membership in the same
// organization) → load their device tokens → send one FCM v1 message per token → delete tokens FCM
// reports as dead → set pushed_at once if at least one message was accepted.

import { isInternalRequest } from "../_shared/auth.ts";
import { preflight } from "../_shared/cors.ts";
import { errorResponse, json } from "../_shared/http.ts";
import { errorMessage, type Logger } from "../_shared/log.ts";
import type { Db, Row } from "../_shared/supabase.ts";
import {
  buildMessage,
  type Platform,
  type PushNotification,
  sendMessage,
  type SendOutcome,
} from "./fcm.ts";
import type { AccessTokenSource } from "../_shared/google.ts";

/** FCM access tokens (`ServiceAccountTokenSource` with the FCM scope). */
export interface FcmTokens extends AccessTokenSource {
  /** Forget the cached token (FCM answered 401). */
  invalidate(): void;
}

export interface Deps {
  serviceRoleKey: string | undefined;
  webhookSecret: string | undefined;
  db: Db;
  log: Logger;
  /** Firebase project id; null when not configured (every push then fails with 500). */
  projectId: string | null;
  /** OAuth2 access tokens for FCM; null when the service account is not configured. */
  tokens: FcmTokens | null;
  /** Overridable for tests. */
  fetch?: typeof fetch;
  now?: () => Date;
}

const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

/** `{notification_id}` (manual, pg_net) or a Database Webhook payload `{type, table, record}`. */
export function extractNotificationId(body: unknown): string | null {
  if (!body || typeof body !== "object") return null;
  const b = body as Record<string, unknown>;
  if (typeof b.notification_id === "string") return b.notification_id;
  if (b.table === "notifications" && b.record && typeof b.record === "object") {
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
  const notificationId = extractNotificationId(body);
  if (!notificationId || !UUID.test(notificationId)) {
    return errorResponse(
      400,
      "INVALID_NOTIFICATION_ID",
      "Provide notification_id or a notifications record.",
    );
  }
  const log: Logger = (level, msg, fields) =>
    deps.log(level, msg, { notification_id: notificationId, ...fields });

  try {
    const row = await deps.db.one(
      "notifications",
      "id,organization_id,recipient_member_id,type,title,body,data,pushed_at",
      { eq: { id: notificationId } },
    );
    if (!row) return errorResponse(404, "NOTIFICATION_NOT_FOUND", "Notification not found.");
    if (row.pushed_at) {
      log("info", "skipped: already pushed");
      return json({ result: "skipped", reason: "already_pushed" });
    }
    const notification = toNotification(row);

    // The recipient must still be an active member of the notification's organization.
    const member = await deps.db.one("organization_members", "id,user_id,status", {
      eq: { id: String(row.recipient_member_id), organization_id: notification.organizationId },
    });
    if (!member || member.status !== "active") {
      log("info", "skipped: recipient is not an active member");
      return json({ result: "skipped", reason: "recipient_inactive" });
    }
    const userId = String(member.user_id);

    const devices = await deps.db.many(
      "device_tokens",
      "id,fcm_token,platform",
      { eq: { user_id: userId } },
      [{ column: "updated_at", ascending: false }],
    );
    if (devices.length === 0) {
      // pushed_at stays null: it means "delivered to FCM", and nothing was.
      log("info", "no devices");
      return json({ result: "no_devices", sent: 0, removed: 0, failed: 0 });
    }

    if (!deps.projectId || !deps.tokens) {
      log("error", "FCM is not configured");
      return errorResponse(500, "PUSH_NOT_CONFIGURED", "Push delivery is not configured.");
    }
    const outcomes = await sendAll(deps, notification, devices, log);

    const dead = devices.filter((_, i) => outcomes[i].kind === "dead").map((d) => String(d.id));
    const sent = outcomes.filter((o) => o.kind === "sent").length;
    const failed = outcomes.length - sent - dead.length;
    let removed = 0;
    if (dead.length > 0) {
      try {
        removed = await deps.db.delete("device_tokens", { in: { column: "id", values: dead } });
        log("info", "removed dead device tokens", { removed });
      } catch (e) {
        log("warn", "could not remove dead device tokens", { error: errorMessage(e) });
      }
    }

    if (sent > 0) {
      const now = (deps.now ?? (() => new Date()))().toISOString();
      await deps.db.update("notifications", { pushed_at: now }, {
        eq: { id: notificationId },
        isNull: ["pushed_at"],
      });
      log("info", "pushed", { sent, removed, failed });
      return json({ result: "sent", sent, removed, failed });
    }
    if (failed === 0) {
      log("info", "every device token was dead", { removed });
      return json({ result: "no_devices", sent: 0, removed, failed: 0 });
    }
    log("error", "push failed for every device", { removed, failed });
    return errorResponse(502, "PUSH_FAILED", "FCM did not accept the message for any device.");
  } catch (e) {
    log("error", "push failed", { error: errorMessage(e) });
    return errorResponse(500, "INTERNAL", "Push delivery failed.");
  }
}

function toNotification(row: Row): PushNotification {
  const data = row.data && typeof row.data === "object" && !Array.isArray(row.data)
    ? row.data as Record<string, unknown>
    : {};
  return {
    id: String(row.id),
    organizationId: String(row.organization_id),
    type: String(row.type),
    title: String(row.title ?? ""),
    body: String(row.body ?? ""),
    data,
  };
}

/** One message per device, in parallel. A 401 refreshes the access token and retries once. */
async function sendAll(
  deps: Deps,
  notification: PushNotification,
  devices: Row[],
  log: Logger,
): Promise<SendOutcome[]> {
  const fetchFn = deps.fetch ?? fetch;
  const tokens = deps.tokens!;
  const projectId = deps.projectId!;
  const sendOne = async (device: Row): Promise<SendOutcome> => {
    const platform: Platform = device.platform === "web" ? "web" : "android";
    const message = buildMessage(notification, String(device.fcm_token), platform);
    let outcome = await sendMessage(fetchFn, projectId, await tokens.getAccessToken(), message);
    if (outcome.kind === "unauthorized") {
      tokens.invalidate();
      outcome = await sendMessage(fetchFn, projectId, await tokens.getAccessToken(), message);
      if (outcome.kind === "unauthorized") {
        outcome = { kind: "failed", status: 401, reason: "UNAUTHENTICATED" };
      }
    }
    if (outcome.kind === "failed") {
      log("warn", "FCM send failed", {
        device_token_id: device.id,
        status: outcome.status,
        reason: outcome.reason,
      });
    }
    return outcome;
  };
  return await Promise.all(devices.map(sendOne));
}
