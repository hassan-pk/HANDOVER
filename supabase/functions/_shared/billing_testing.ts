// In-memory fakes of BillingStore and PlayClient for unit tests. Not used at runtime. The fake
// store follows the rules of private.apply_play_subscription closely enough for handler tests;
// the SQL itself is covered by supabase/tests/database/10_billing.test.sql.

import { encodeBase64 } from "@std/encoding/base64";
import {
  type ApplyInput,
  type BillingProduct,
  BillingRuleError,
  type BillingState,
  type BillingStore,
  type EventInput,
} from "./billing.ts";
import { PLAY_STATUS, PlayApiError, type PlayClient, type PlayPurchase, redact } from "./play.ts";

export interface FakeSubscription {
  tier: string;
  status: string;
  provider: string;
  productId: string | null;
  purchaseToken: string | null;
  purchasedBy: string | null;
  currentPeriodEnd: string | null;
}

export interface FakeEvent extends EventInput {
  result: string;
}

const ENTITLED = new Set(["active", "grace_period"]);

function entitled(s: { status: string; currentPeriodEnd: string | null }, now: number): boolean {
  return ENTITLED.has(s.status) ||
    (s.status === "canceled" && !!s.currentPeriodEnd && Date.parse(s.currentPeriodEnd) > now);
}

export class FakeBillingStore implements BillingStore {
  readonly products = new Map<string, BillingProduct>();
  /** organization id → user id of its active owner. */
  readonly owners = new Map<string, string>();
  readonly accounts = new Map<string, string>();
  readonly subscriptions = new Map<string, FakeSubscription>();
  readonly events: FakeEvent[] = [];
  readonly applied: ApplyInput[] = [];
  /** Set to make every call throw (simulates an outage). */
  failWith: Error | null = null;
  now = () => Date.now();

  constructor() {
    for (
      const [productId, tier, period] of [
        ["handover_pro_monthly", "pro", "monthly"],
        ["handover_pro_yearly", "pro", "yearly"],
        ["handover_business_monthly", "business", "monthly"],
        ["handover_business_yearly", "business", "yearly"],
      ]
    ) this.products.set(productId, { productId, tier, period, active: true });
  }

  private check() {
    if (this.failWith) throw this.failWith;
  }

  isOwner(organizationId: string, userId: string) {
    this.check();
    return Promise.resolve(this.owners.get(organizationId) === userId);
  }

  product(productId: string) {
    this.check();
    return Promise.resolve(this.products.get(productId) ?? null);
  }

  accountId(organizationId: string) {
    this.check();
    let id = this.accounts.get(organizationId);
    if (!id) {
      id = `acct-${organizationId.replaceAll("-", "").split("").reverse().join("")}`;
      this.accounts.set(organizationId, id);
    }
    return Promise.resolve(id);
  }

  organizationForAccount(obfuscatedAccountId: string) {
    this.check();
    for (const [org, id] of this.accounts) {
      if (id === obfuscatedAccountId) return Promise.resolve(org);
    }
    return Promise.resolve(null);
  }

  organizationForToken(purchaseToken: string) {
    this.check();
    for (const [org, s] of this.subscriptions) {
      if (s.purchaseToken === purchaseToken) return Promise.resolve(org);
    }
    return Promise.resolve(null);
  }

  messageSeen(messageId: string) {
    this.check();
    return Promise.resolve(this.events.some((e) => e.messageId === messageId));
  }

  state(org: string, result: BillingState["result"]): BillingState {
    const s = this.subscriptions.get(org);
    return {
      result,
      organization_id: org,
      tier: s?.tier ?? "free",
      status: s?.status ?? "active",
      current_period_end: s?.currentPeriodEnd ?? null,
      effective_tier: s && entitled(s, this.now()) ? s.tier : "free",
    };
  }

  apply(i: ApplyInput): Promise<BillingState> {
    this.check();
    this.applied.push(i);
    if (i.messageId && this.events.some((e) => e.messageId === i.messageId)) {
      return Promise.resolve(this.state(i.organizationId, "duplicate"));
    }
    const product = this.products.get(i.productId);
    if (!product) return Promise.reject(new BillingRuleError("UNKNOWN_PRODUCT"));
    if (i.source === "verify" && !product.active) {
      return Promise.reject(new BillingRuleError("PRODUCT_NOT_AVAILABLE"));
    }
    if (!Object.hasOwn(PLAY_STATUS, i.playState)) {
      return Promise.reject(new BillingRuleError("INVALID_PLAY_STATE"));
    }
    for (const [org, s] of this.subscriptions) {
      if (org !== i.organizationId && s.purchaseToken === i.purchaseToken) {
        return Promise.reject(new BillingRuleError("PURCHASE_TOKEN_IN_USE"));
      }
    }
    const status = PLAY_STATUS[i.playState];
    const sub = this.subscriptions.get(i.organizationId);
    let result: BillingState["result"] = "applied";
    if (status === null) {
      result = "pending";
    } else {
      if (
        sub && (sub.provider === "manual" || sub.tier === "enterprise") && entitled(sub, this.now())
      ) {
        return Promise.reject(new BillingRuleError("SUBSCRIPTION_MANAGED_MANUALLY"));
      }
      const incoming = { status, currentPeriodEnd: i.expiry };
      if (
        sub?.purchaseToken && sub.purchaseToken !== i.purchaseToken &&
        !entitled(incoming, this.now()) && entitled(sub, this.now())
      ) {
        result = "ignored_stale_token";
      } else {
        this.subscriptions.set(i.organizationId, {
          tier: product.tier,
          status,
          provider: "google_play",
          productId: product.productId,
          purchaseToken: i.purchaseToken,
          purchasedBy: i.purchasedBy ??
            (sub?.purchaseToken === i.purchaseToken ? sub.purchasedBy : null),
          currentPeriodEnd: i.expiry,
        });
      }
    }
    this.events.push({
      organizationId: i.organizationId,
      source: i.source,
      eventType: i.eventType,
      result,
      messageId: i.messageId ?? null,
      purchaseToken: i.purchaseToken,
      productId: i.productId,
      playState: i.playState,
      payload: redact(i.payload ?? {}) as Record<string, unknown>,
    });
    return Promise.resolve(this.state(i.organizationId, result));
  }

  recordEvent(i: EventInput): Promise<boolean> {
    this.check();
    if (i.messageId && this.events.some((e) => e.messageId === i.messageId)) {
      return Promise.resolve(false);
    }
    this.events.push({ ...i, payload: redact(i.payload ?? {}) as Record<string, unknown> });
    return Promise.resolve(true);
  }
}

export class FakePlay implements PlayClient {
  readonly purchases = new Map<string, PlayPurchase>();
  readonly acknowledged: { productId: string; token: string }[] = [];
  readonly fetched: string[] = [];
  getError: PlayApiError | null = null;
  ackError: PlayApiError | null = null;

  getSubscription(token: string): Promise<PlayPurchase> {
    this.fetched.push(token);
    if (this.getError) return Promise.reject(this.getError);
    const p = this.purchases.get(token);
    if (!p) return Promise.reject(new PlayApiError("Play API returned 404", 404));
    return Promise.resolve(structuredClone(p));
  }

  acknowledge(productId: string, token: string): Promise<void> {
    if (this.ackError) return Promise.reject(this.ackError);
    this.acknowledged.push({ productId, token });
    const p = this.purchases.get(token);
    if (p) p.acknowledgementState = "ACKNOWLEDGEMENT_STATE_ACKNOWLEDGED";
    return Promise.resolve();
  }
}

/** A Play purchase as subscriptionsv2.get would describe it. */
export function playPurchase(
  over: Partial<PlayPurchase> & { productId?: string } = {},
): PlayPurchase {
  const { productId = "handover_pro_monthly", ...rest } = over;
  return {
    subscriptionState: "SUBSCRIPTION_STATE_ACTIVE",
    acknowledgementState: "ACKNOWLEDGEMENT_STATE_PENDING",
    obfuscatedAccountId: null,
    linkedPurchaseToken: null,
    lineItems: [{ productId, expiryTime: "2027-01-11T10:00:00.000Z" }],
    testPurchase: false,
    latestOrderId: "GPA.0000-0000-0000-00000",
    redacted: { lineItems: [{ productId }] },
    ...rest,
  };
}

/** A fresh RS256 key pair, with the private key as PKCS#8 PEM and the public key as a JWK. */
export async function generateRsaKeys(kid = "test-key") {
  const pair = await crypto.subtle.generateKey(
    {
      name: "RSASSA-PKCS1-v1_5",
      modulusLength: 2048,
      publicExponent: new Uint8Array([1, 0, 1]),
      hash: "SHA-256",
    },
    true,
    ["sign", "verify"],
  );
  const pkcs8 = new Uint8Array(await crypto.subtle.exportKey("pkcs8", pair.privateKey));
  const b64 = encodeBase64(pkcs8).replace(/(.{64})/g, "$1\n");
  const pem = `-----BEGIN PRIVATE KEY-----\n${b64}\n-----END PRIVATE KEY-----\n`;
  const jwk = await crypto.subtle.exportKey("jwk", pair.publicKey);
  return {
    privateKey: pair.privateKey,
    publicKey: pair.publicKey,
    pem,
    jwk: { kty: jwk.kty, n: jwk.n, e: jwk.e, alg: "RS256", use: "sig", kid },
  };
}

/** A fetch that answers from a route table and records every request. */
export function fakeFetch(
  route: (url: string, init: RequestInit) => Response | Promise<Response>,
) {
  const calls: { url: string; init: RequestInit }[] = [];
  const f = ((input: string | URL | Request, init: RequestInit = {}) => {
    const url = typeof input === "string" ? input : input instanceof URL ? input.href : input.url;
    calls.push({ url, init });
    return Promise.resolve(route(url, init));
  }) as typeof fetch;
  return { fetch: f, calls };
}
