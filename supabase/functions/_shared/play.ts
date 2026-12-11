// Google Play Developer API: reading subscription purchases (purchases.subscriptionsv2.get) and
// acknowledging them (purchases.subscriptions.acknowledge), plus the subscription-state rules
// shared by verify-play-purchase and play-rtdn. The database (private.apply_play_subscription)
// holds the authoritative state mapping; PLAY_STATUS mirrors it for validation and responses.

import type { AccessTokenSource, Fetch } from "./google.ts";

export const PLAY_API = "https://androidpublisher.googleapis.com/androidpublisher/v3/applications";

/** SubscriptionPurchaseV2.subscriptionState → subscription_status; null = no change (pending). */
export const PLAY_STATUS: Record<string, string | null> = {
  SUBSCRIPTION_STATE_ACTIVE: "active",
  SUBSCRIPTION_STATE_IN_GRACE_PERIOD: "grace_period",
  SUBSCRIPTION_STATE_ON_HOLD: "on_hold",
  SUBSCRIPTION_STATE_PAUSED: "paused",
  SUBSCRIPTION_STATE_CANCELED: "canceled",
  SUBSCRIPTION_STATE_EXPIRED: "expired",
  SUBSCRIPTION_STATE_PENDING: null,
  SUBSCRIPTION_STATE_PENDING_PURCHASE_CANCELED: null,
};

export function isKnownState(state: string): boolean {
  return Object.hasOwn(PLAY_STATUS, state);
}

/** States in which the buyer has access and Play expects an acknowledgement. */
export function isAcknowledgeable(state: string): boolean {
  return state === "SUBSCRIPTION_STATE_ACTIVE" || state === "SUBSCRIPTION_STATE_IN_GRACE_PERIOD";
}

/** RTDN SubscriptionNotification.notificationType → name (for the event log). */
export const NOTIFICATION_TYPES: Record<number, string> = {
  1: "SUBSCRIPTION_RECOVERED",
  2: "SUBSCRIPTION_RENEWED",
  3: "SUBSCRIPTION_CANCELED",
  4: "SUBSCRIPTION_PURCHASED",
  5: "SUBSCRIPTION_ON_HOLD",
  6: "SUBSCRIPTION_IN_GRACE_PERIOD",
  7: "SUBSCRIPTION_RESTARTED",
  8: "SUBSCRIPTION_PRICE_CHANGE_CONFIRMED",
  9: "SUBSCRIPTION_DEFERRED",
  10: "SUBSCRIPTION_PAUSED",
  11: "SUBSCRIPTION_PAUSE_SCHEDULE_CHANGED",
  12: "SUBSCRIPTION_REVOKED",
  13: "SUBSCRIPTION_EXPIRED",
  17: "SUBSCRIPTION_ITEMS_CHANGED",
  18: "SUBSCRIPTION_CANCELLATION_SCHEDULED",
  19: "SUBSCRIPTION_PRICE_CHANGE_UPDATED",
  20: "SUBSCRIPTION_PENDING_PURCHASE_CANCELED",
  22: "SUBSCRIPTION_PRICE_STEP_UP_CONSENT_UPDATED",
};

export interface PlayLineItem {
  productId: string;
  /** ISO timestamp, or null when Play does not report one (e.g. pending purchases). */
  expiryTime: string | null;
}

/** The fields of SubscriptionPurchaseV2 the billing functions use. */
export interface PlayPurchase {
  subscriptionState: string;
  acknowledgementState: string;
  obfuscatedAccountId: string | null;
  linkedPurchaseToken: string | null;
  lineItems: PlayLineItem[];
  testPurchase: boolean;
  latestOrderId: string | null;
  /** The response with purchase tokens removed, for the event log. */
  redacted: Record<string, unknown>;
}

export interface PlayClient {
  getSubscription(purchaseToken: string): Promise<PlayPurchase>;
  /** `productId` is the subscription id (the line item's productId). */
  acknowledge(productId: string, purchaseToken: string): Promise<void>;
}

export class PlayApiError extends Error {
  constructor(message: string, readonly status: number) {
    super(message);
    this.name = "PlayApiError";
  }
  /** The token is unknown, malformed or too old: retrying will not help. */
  get invalidToken(): boolean {
    return this.status === 400 || this.status === 404 || this.status === 410;
  }
}

/** Removes every property whose name mentions a token, at any depth. */
export function redact(value: unknown): unknown {
  if (Array.isArray(value)) return value.map(redact);
  if (value && typeof value === "object") {
    const out: Record<string, unknown> = {};
    for (const [k, v] of Object.entries(value)) {
      if (/token/i.test(k)) continue;
      out[k] = redact(v);
    }
    return out;
  }
  return value;
}

export function parsePurchase(raw: unknown): PlayPurchase {
  if (!raw || typeof raw !== "object") throw new PlayApiError("purchase is not an object", 502);
  const r = raw as Record<string, unknown>;
  const ids = (r.externalAccountIdentifiers ?? {}) as Record<string, unknown>;
  const items = Array.isArray(r.lineItems) ? r.lineItems : [];
  return {
    subscriptionState: typeof r.subscriptionState === "string"
      ? r.subscriptionState
      : "SUBSCRIPTION_STATE_UNSPECIFIED",
    acknowledgementState: typeof r.acknowledgementState === "string"
      ? r.acknowledgementState
      : "ACKNOWLEDGEMENT_STATE_UNSPECIFIED",
    obfuscatedAccountId: typeof ids.obfuscatedExternalAccountId === "string"
      ? ids.obfuscatedExternalAccountId
      : null,
    linkedPurchaseToken: typeof r.linkedPurchaseToken === "string" ? r.linkedPurchaseToken : null,
    lineItems: items
      .filter((i): i is Record<string, unknown> =>
        !!i && typeof i === "object" && typeof (i as Record<string, unknown>).productId === "string"
      )
      .map((i) => ({
        productId: i.productId as string,
        expiryTime: typeof i.expiryTime === "string" ? i.expiryTime : null,
      })),
    testPurchase: r.testPurchase !== undefined && r.testPurchase !== null,
    latestOrderId: typeof r.latestOrderId === "string" ? r.latestOrderId : null,
    redacted: redact(r) as Record<string, unknown>,
  };
}

/** The line item for `productId` (latest expiry if repeated), or null. */
export function lineItemFor(purchase: PlayPurchase, productId: string): PlayLineItem | null {
  let best: PlayLineItem | null = null;
  for (const item of purchase.lineItems) {
    if (item.productId !== productId) continue;
    if (!best || (item.expiryTime ?? "") > (best.expiryTime ?? "")) best = item;
  }
  return best;
}

export function googlePlayClient(opts: {
  packageName: string;
  tokens: AccessTokenSource;
  fetch?: Fetch;
}): PlayClient {
  const doFetch = opts.fetch ?? fetch;
  const app = `${PLAY_API}/${encodeURIComponent(opts.packageName)}/purchases`;

  async function call(url: string, init: RequestInit): Promise<Response> {
    let res: Response;
    try {
      res = await doFetch(url, {
        ...init,
        headers: {
          ...(init.headers ?? {}),
          authorization: `Bearer ${await opts.tokens.getAccessToken()}`,
        },
      });
    } catch (e) {
      throw new PlayApiError(`Play API request failed: ${e instanceof Error ? e.message : e}`, 0);
    }
    if (!res.ok) {
      // Google error bodies carry a code and message; they never echo the token.
      const text = (await res.text()).slice(0, 300);
      throw new PlayApiError(`Play API returned ${res.status}: ${text}`, res.status);
    }
    return res;
  }

  return {
    async getSubscription(purchaseToken) {
      const res = await call(
        `${app}/subscriptionsv2/tokens/${encodeURIComponent(purchaseToken)}`,
        { method: "GET" },
      );
      return parsePurchase(await res.json());
    },
    async acknowledge(productId, purchaseToken) {
      const res = await call(
        `${app}/subscriptions/${encodeURIComponent(productId)}/tokens/${
          encodeURIComponent(purchaseToken)
        }:acknowledge`,
        { method: "POST", headers: { "content-type": "application/json" }, body: "{}" },
      );
      await res.body?.cancel();
    },
  };
}
