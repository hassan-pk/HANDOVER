// play-rtdn as a plain function of (request, deps), so it can be tested without a network.
// `index.ts` wires the real dependencies.
//
// Google Play publishes Real-time Developer Notifications to a Pub/Sub topic; a push subscription
// POSTs each message here with an OIDC token. Flow: verify the token → decode the
// DeveloperNotification → skip message ids already processed → re-fetch the purchase from the Play
// Developer API (the notification is only a hint) → map it to an organization by its obfuscated
// account id → acknowledge if still pending → apply the state and record the message id.
//
// Status codes drive Pub/Sub: 2xx acknowledges the message; anything else is redelivered with
// backoff. So: 200 once handled (including messages we deliberately ignore or that can never
// succeed), 401 for bad credentials, 400 for a body that is not a Pub/Sub push, 5xx for transient
// failures (database, Play API, Google keys) so that the message is retried.

import { BillingRuleError, type BillingStore, type EventInput } from "../_shared/billing.ts";
import { OidcError } from "../_shared/google.ts";
import { errorResponse, json } from "../_shared/http.ts";
import { errorMessage, type Logger } from "../_shared/log.ts";
import {
  isAcknowledgeable,
  isKnownState,
  NOTIFICATION_TYPES,
  PlayApiError,
  type PlayClient,
  type PlayPurchase,
  redact,
} from "../_shared/play.ts";
import { decodeBase64 } from "@std/encoding/base64";

export interface Deps {
  /** Verifies the push subscription's OIDC token; throws OidcError when it is not acceptable. */
  verifier: { verify(token: string): Promise<unknown> };
  packageName: string;
  store: BillingStore;
  play: PlayClient;
  log: Logger;
}

/** voidedPurchaseNotification.productType for subscriptions. */
const PRODUCT_TYPE_SUBSCRIPTION = 1;

export interface PushMessage {
  messageId: string;
  data: string;
}

export function parseEnvelope(body: unknown): PushMessage | null {
  if (!body || typeof body !== "object") return null;
  const m = (body as Record<string, unknown>).message;
  if (!m || typeof m !== "object") return null;
  const msg = m as Record<string, unknown>;
  const messageId = msg.messageId ?? msg.message_id;
  if (typeof messageId !== "string" || !messageId || messageId.length > 200) return null;
  return { messageId, data: typeof msg.data === "string" ? msg.data : "" };
}

/** The DeveloperNotification JSON inside a Pub/Sub message, or null if it is not one. */
export function decodeNotification(data: string): Record<string, unknown> | null {
  try {
    const value = JSON.parse(new TextDecoder().decode(decodeBase64(data)));
    return value && typeof value === "object" && !Array.isArray(value) ? value : null;
  } catch {
    return null;
  }
}

interface SubscriptionEvent {
  token: string;
  eventType: string;
  subscriptionId: string | null;
}

/** The purchase token and event name of a subscription-related notification, or null. */
export function subscriptionEvent(n: Record<string, unknown>): SubscriptionEvent | null {
  const sub = n.subscriptionNotification as Record<string, unknown> | undefined;
  if (
    sub && typeof sub === "object" && typeof sub.purchaseToken === "string" && sub.purchaseToken
  ) {
    const type = typeof sub.notificationType === "number" ? sub.notificationType : 0;
    return {
      token: sub.purchaseToken,
      eventType: NOTIFICATION_TYPES[type] ?? `SUBSCRIPTION_NOTIFICATION_${type}`,
      subscriptionId: typeof sub.subscriptionId === "string" ? sub.subscriptionId : null,
    };
  }
  const voided = n.voidedPurchaseNotification as Record<string, unknown> | undefined;
  if (
    voided && typeof voided === "object" && voided.productType === PRODUCT_TYPE_SUBSCRIPTION &&
    typeof voided.purchaseToken === "string" && voided.purchaseToken
  ) {
    return { token: voided.purchaseToken, eventType: "VOIDED_PURCHASE", subscriptionId: null };
  }
  return null;
}

export async function handle(req: Request, deps: Deps): Promise<Response> {
  if (req.method !== "POST") return errorResponse(405, "METHOD_NOT_ALLOWED", "Use POST.");

  const auth = /^Bearer\s+(.+)$/i.exec((req.headers.get("authorization") ?? "").trim());
  if (!auth) return errorResponse(401, "UNAUTHORIZED", "Missing credentials.");
  try {
    await deps.verifier.verify(auth[1].trim());
  } catch (e) {
    if (e instanceof OidcError) {
      deps.log("warn", "rejected push token", { reason: e.message });
      return errorResponse(401, "UNAUTHORIZED", "Invalid credentials.");
    }
    deps.log("error", "could not verify push token", { error: errorMessage(e) });
    return errorResponse(503, "UNAVAILABLE", "Try again later.");
  }

  let body: unknown;
  try {
    body = await req.json();
  } catch {
    return errorResponse(400, "INVALID_JSON", "Body must be JSON.");
  }
  const msg = parseEnvelope(body);
  if (!msg) return errorResponse(400, "INVALID_MESSAGE", "Not a Pub/Sub push message.");

  const log: Logger = (level, text, fields) =>
    deps.log(level, text, { message_id: msg.messageId, ...fields });

  try {
    return await process(msg, deps, log);
  } catch (e) {
    log("error", "notification processing failed", { error: errorMessage(e) });
    return errorResponse(500, "INTERNAL", "Processing failed; the message will be retried.");
  }
}

async function process(msg: PushMessage, deps: Deps, log: Logger): Promise<Response> {
  if (await deps.store.messageSeen(msg.messageId)) {
    log("info", "duplicate message");
    return json({ result: "duplicate" });
  }

  const ignore = async (
    result: string,
    event: Omit<EventInput, "source" | "result" | "messageId">,
  ) => {
    const recorded = await deps.store.recordEvent({
      ...event,
      source: "play_rtdn",
      result,
      messageId: msg.messageId,
    });
    log("info", "notification not applied", { result, event_type: event.eventType });
    return json({ result: recorded ? result : "duplicate" });
  };

  const n = decodeNotification(msg.data);
  if (!n) return ignore("invalid_notification", { organizationId: null, eventType: "UNKNOWN" });
  const notification = redact(n) as Record<string, unknown>;

  if (n.packageName !== deps.packageName) {
    return ignore("other_package", {
      organizationId: null,
      eventType: "UNKNOWN",
      payload: { notification },
    });
  }
  if (n.testNotification) {
    return ignore("test", {
      organizationId: null,
      eventType: "TEST_NOTIFICATION",
      payload: { notification },
    });
  }
  const ev = subscriptionEvent(n);
  if (!ev) {
    return ignore("not_a_subscription", {
      organizationId: null,
      eventType: n.oneTimeProductNotification ? "ONE_TIME_PRODUCT" : "UNKNOWN",
      payload: { notification },
    });
  }
  const base = { eventType: ev.eventType, purchaseToken: ev.token };

  let purchase: PlayPurchase;
  try {
    purchase = await deps.play.getSubscription(ev.token);
  } catch (e) {
    if (e instanceof PlayApiError && e.invalidToken) {
      return ignore("purchase_not_found", {
        ...base,
        organizationId: null,
        payload: { notification },
      });
    }
    throw e; // transient: let Pub/Sub retry
  }
  const payload = { notification, purchase: purchase.redacted };

  const org = await resolveOrganization(deps.store, purchase, ev.token);
  if (!org) {
    return ignore("unmatched_account", { ...base, organizationId: null, payload });
  }

  const productId = await knownProduct(deps.store, purchase, ev.subscriptionId);
  if (!productId) {
    return ignore("unknown_product", { ...base, organizationId: org, payload });
  }
  const item = purchase.lineItems.filter((i) => i.productId === productId)
    .sort((a, b) => (b.expiryTime ?? "").localeCompare(a.expiryTime ?? ""))[0];

  if (!isKnownState(purchase.subscriptionState)) {
    return ignore("unsupported_state", {
      ...base,
      organizationId: org,
      productId,
      playState: purchase.subscriptionState,
      payload,
    });
  }

  // Acknowledge before recording the message: if acknowledging fails, the 5xx makes Pub/Sub
  // redeliver, and the redelivery is not mistaken for a duplicate.
  if (
    purchase.acknowledgementState === "ACKNOWLEDGEMENT_STATE_PENDING" &&
    isAcknowledgeable(purchase.subscriptionState)
  ) {
    await deps.play.acknowledge(productId, ev.token);
    log("info", "purchase acknowledged", { organization_id: org });
  }

  try {
    const state = await deps.store.apply({
      organizationId: org,
      productId,
      purchaseToken: ev.token,
      playState: purchase.subscriptionState,
      expiry: item.expiryTime,
      purchasedBy: null,
      source: "play_rtdn",
      eventType: ev.eventType,
      messageId: msg.messageId,
      payload,
    });
    log("info", "notification applied", {
      organization_id: org,
      event_type: ev.eventType,
      state: purchase.subscriptionState,
      result: state.result,
      status: state.status,
    });
    return json({ result: state.result, status: state.status, tier: state.tier });
  } catch (e) {
    if (e instanceof BillingRuleError) {
      // Permanent: retrying the message cannot succeed. Record it for investigation.
      log("error", "notification rejected by a billing rule", {
        code: e.code,
        organization_id: org,
      });
      return ignore(`rejected:${e.code}`, {
        ...base,
        organizationId: org,
        productId,
        playState: purchase.subscriptionState,
        payload,
      });
    }
    throw e;
  }
}

/**
 * The organization a purchase belongs to: by the obfuscated account id set at purchase time, else
 * by the token (or the token it replaced) already stored on a subscription.
 */
async function resolveOrganization(
  store: BillingStore,
  purchase: PlayPurchase,
  token: string,
): Promise<string | null> {
  if (purchase.obfuscatedAccountId) {
    const org = await store.organizationForAccount(purchase.obfuscatedAccountId);
    if (org) return org;
  }
  const byToken = await store.organizationForToken(token);
  if (byToken) return byToken;
  if (purchase.linkedPurchaseToken) {
    return await store.organizationForToken(purchase.linkedPurchaseToken);
  }
  return null;
}

/** The purchase's line item product that is in billing_products, preferring the notified one. */
async function knownProduct(
  store: BillingStore,
  purchase: PlayPurchase,
  preferred: string | null,
): Promise<string | null> {
  const ids = [...new Set(purchase.lineItems.map((i) => i.productId))];
  if (preferred && ids.includes(preferred)) ids.unshift(preferred);
  for (const id of ids) {
    if (await store.product(id)) return id;
  }
  return null;
}
