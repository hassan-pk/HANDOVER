// FCM HTTP v1: message building and sending one message to one registration token.
// https://firebase.google.com/docs/reference/fcm/rest/v1/projects.messages

/** OAuth scope for `messages:send`. */
export const FCM_SCOPE = "https://www.googleapis.com/auth/firebase.messaging";

export type Platform = "android" | "web";

/** A notification row, as send-push re-loads it from the database. */
export interface PushNotification {
  id: string;
  organizationId: string;
  type: string;
  title: string;
  body: string;
  /** `notifications.data`: `{handover_id, asset_id[, receipt_number]}`. */
  data: Record<string, unknown>;
}

/**
 * Android notification channels. The app creates both at start-up (see docs/api/push.md):
 * requests wait for the user's action; updates report what happened to their handovers.
 */
export const CHANNELS = {
  requests: "handover_requests",
  updates: "handover_updates",
} as const;

const REQUEST_TYPES = new Set(["handover_request", "return_request"]);

export function channelFor(type: string): string {
  return REQUEST_TYPES.has(type) ? CHANNELS.requests : CHANNELS.updates;
}

const MAX_TITLE = 100;
const MAX_BODY = 1000;
const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

function truncate(text: string, max: number): string {
  const chars = [...text];
  return chars.length <= max ? text : chars.slice(0, max - 1).join("") + "…";
}

/** The `data` payload: string values only (FCM requirement). Ids are passed through only if UUIDs. */
export function dataPayload(n: PushNotification): Record<string, string> {
  const data: Record<string, string> = {
    notification_id: n.id,
    type: n.type,
    organization_id: n.organizationId,
  };
  for (const key of ["handover_id", "asset_id"] as const) {
    const v = n.data[key];
    if (typeof v === "string" && UUID.test(v)) data[key] = v;
  }
  return data;
}

/** The `message` object for `messages:send`. */
export function buildMessage(
  n: PushNotification,
  token: string,
  platform: Platform,
): Record<string, unknown> {
  const title = truncate(n.title, MAX_TITLE);
  const body = truncate(n.body, MAX_BODY);
  const message: Record<string, unknown> = {
    token,
    notification: { title, body },
    data: dataPayload(n),
  };
  if (platform === "android") {
    message.android = {
      priority: "high",
      notification: {
        channel_id: channelFor(n.type),
        // A repeated delivery of the same notification replaces the first one on the device.
        tag: n.id,
      },
    };
  } else {
    message.webpush = {
      headers: { Urgency: "high" },
      notification: { title, body, tag: n.id },
    };
  }
  return message;
}

export function sendUrl(projectId: string): string {
  return `https://fcm.googleapis.com/v1/projects/${encodeURIComponent(projectId)}/messages:send`;
}

/**
 * - `sent`: accepted by FCM.
 * - `dead`: the token will never work again (UNREGISTERED, or INVALID_ARGUMENT about the token);
 *   delete it.
 * - `unauthorized`: our access token was refused (401); refresh it and try once more.
 * - `failed`: anything else (quota, outage, a rejected message); keep the token.
 */
export type SendOutcome =
  | { kind: "sent"; messageId: string }
  | { kind: "dead"; reason: string }
  | { kind: "unauthorized" }
  | { kind: "failed"; status: number; reason: string };

interface FcmErrorBody {
  error?: {
    status?: string;
    message?: string;
    details?: { "@type"?: string; errorCode?: string }[];
  };
}

export function classifyResponse(status: number, body: unknown): SendOutcome {
  if (status >= 200 && status < 300) {
    const name = (body as { name?: unknown } | null)?.name;
    return { kind: "sent", messageId: typeof name === "string" ? name : "" };
  }
  const err = (body as FcmErrorBody | null)?.error ?? {};
  const fcmCode = err.details?.find((d) => d["@type"]?.endsWith("FcmError"))?.errorCode;
  const code = fcmCode ?? err.status ?? `HTTP_${status}`;
  // Only FCM's own error code proves the token is dead: a bare 404 can also mean a wrong project id,
  // and deleting every token on a misconfiguration would silently stop all pushes.
  if (code === "UNREGISTERED") return { kind: "dead", reason: "UNREGISTERED" };
  if (
    code === "INVALID_ARGUMENT" && /registration[ -]?token/i.test(err.message ?? "")
  ) {
    return { kind: "dead", reason: "INVALID_ARGUMENT" };
  }
  if (status === 401) return { kind: "unauthorized" };
  return { kind: "failed", status, reason: code };
}

export async function sendMessage(
  fetchFn: typeof fetch,
  projectId: string,
  accessToken: string,
  message: Record<string, unknown>,
): Promise<SendOutcome> {
  let res: Response;
  try {
    res = await fetchFn(sendUrl(projectId), {
      method: "POST",
      headers: {
        authorization: `Bearer ${accessToken}`,
        "content-type": "application/json; charset=utf-8",
      },
      body: JSON.stringify({ message }),
    });
  } catch {
    return { kind: "failed", status: 0, reason: "NETWORK" };
  }
  const body = await res.json().catch(() => null);
  return classifyResponse(res.status, body);
}
