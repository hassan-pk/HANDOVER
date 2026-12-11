import { assert, assertEquals, assertFalse, assertRejects } from "@std/assert";
import { fakeFetch, playPurchase } from "./billing_testing.ts";
import {
  googlePlayClient,
  isAcknowledgeable,
  isKnownState,
  lineItemFor,
  parsePurchase,
  PLAY_STATUS,
  PlayApiError,
  redact,
} from "./play.ts";

const tokens = { getAccessToken: () => Promise.resolve("ya29.access") };
const PURCHASE_V2 = {
  kind: "androidpublisher#subscriptionPurchaseV2",
  regionCode: "PK",
  startTime: "2026-12-11T10:00:00.000Z",
  subscriptionState: "SUBSCRIPTION_STATE_ACTIVE",
  latestOrderId: "GPA.3333-4444-5555-66666",
  linkedPurchaseToken: "old-token",
  acknowledgementState: "ACKNOWLEDGEMENT_STATE_PENDING",
  externalAccountIdentifiers: { obfuscatedExternalAccountId: "abc123" },
  testPurchase: {},
  lineItems: [{
    productId: "handover_pro_monthly",
    expiryTime: "2027-01-11T10:00:00.000Z",
    autoRenewingPlan: { autoRenewEnabled: true },
    offerDetails: { basePlanId: "monthly" },
  }],
};

Deno.test("state mapping mirrors private.play_state_status", () => {
  assertEquals(PLAY_STATUS, {
    SUBSCRIPTION_STATE_ACTIVE: "active",
    SUBSCRIPTION_STATE_IN_GRACE_PERIOD: "grace_period",
    SUBSCRIPTION_STATE_ON_HOLD: "on_hold",
    SUBSCRIPTION_STATE_PAUSED: "paused",
    SUBSCRIPTION_STATE_CANCELED: "canceled",
    SUBSCRIPTION_STATE_EXPIRED: "expired",
    SUBSCRIPTION_STATE_PENDING: null,
    SUBSCRIPTION_STATE_PENDING_PURCHASE_CANCELED: null,
  });
  assertFalse(isKnownState("SUBSCRIPTION_STATE_UNSPECIFIED"));
  assertFalse(isKnownState("toString"), "prototype keys are not states");
  assert(isAcknowledgeable("SUBSCRIPTION_STATE_ACTIVE"));
  assert(isAcknowledgeable("SUBSCRIPTION_STATE_IN_GRACE_PERIOD"));
  assertFalse(isAcknowledgeable("SUBSCRIPTION_STATE_PENDING"));
  assertFalse(isAcknowledgeable("SUBSCRIPTION_STATE_EXPIRED"));
});

Deno.test("parsePurchase normalizes SubscriptionPurchaseV2 and redacts tokens", () => {
  const p = parsePurchase(PURCHASE_V2);
  assertEquals(p.subscriptionState, "SUBSCRIPTION_STATE_ACTIVE");
  assertEquals(p.acknowledgementState, "ACKNOWLEDGEMENT_STATE_PENDING");
  assertEquals(p.obfuscatedAccountId, "abc123");
  assertEquals(p.linkedPurchaseToken, "old-token");
  assertEquals(p.lineItems, [{
    productId: "handover_pro_monthly",
    expiryTime: "2027-01-11T10:00:00.000Z",
  }]);
  assert(p.testPurchase);
  assertFalse("linkedPurchaseToken" in p.redacted);
  assertEquals((p.redacted.lineItems as unknown[]).length, 1);

  const empty = parsePurchase({});
  assertEquals(empty.subscriptionState, "SUBSCRIPTION_STATE_UNSPECIFIED");
  assertEquals(empty.obfuscatedAccountId, null);
  assertEquals(empty.lineItems, []);
  assertFalse(empty.testPurchase);
});

Deno.test("redact removes token fields at any depth", () => {
  assertEquals(
    redact({
      purchaseToken: "a",
      nested: { linkedPurchaseToken: "b", keep: 1, list: [{ PURCHASE_TOKEN: "c", ok: true }] },
    }),
    { nested: { keep: 1, list: [{ ok: true }] } },
  );
});

Deno.test("lineItemFor picks the product's line item with the latest expiry", () => {
  const p = playPurchase({
    lineItems: [
      { productId: "handover_pro_monthly", expiryTime: "2027-01-01T00:00:00Z" },
      { productId: "handover_pro_monthly", expiryTime: "2027-02-01T00:00:00Z" },
      { productId: "other", expiryTime: "2028-01-01T00:00:00Z" },
    ],
  });
  assertEquals(lineItemFor(p, "handover_pro_monthly")?.expiryTime, "2027-02-01T00:00:00Z");
  assertEquals(lineItemFor(p, "missing"), null);
});

Deno.test("googlePlayClient calls subscriptionsv2.get and acknowledge with a bearer token", async () => {
  const { fetch, calls } = fakeFetch((url) =>
    url.endsWith(":acknowledge") ? new Response("{}") : Response.json(PURCHASE_V2)
  );
  const play = googlePlayClient({ packageName: "com.handover.app", tokens, fetch });

  const p = await play.getSubscription("tok/with+chars");
  assertEquals(p.obfuscatedAccountId, "abc123");
  assertEquals(
    calls[0].url,
    "https://androidpublisher.googleapis.com/androidpublisher/v3/applications/com.handover.app" +
      "/purchases/subscriptionsv2/tokens/tok%2Fwith%2Bchars",
  );
  assertEquals(calls[0].init.method, "GET");
  assertEquals(
    (calls[0].init.headers as Record<string, string>).authorization,
    "Bearer ya29.access",
  );

  await play.acknowledge("handover_pro_monthly", "tok-1");
  assertEquals(
    calls[1].url,
    "https://androidpublisher.googleapis.com/androidpublisher/v3/applications/com.handover.app" +
      "/purchases/subscriptions/handover_pro_monthly/tokens/tok-1:acknowledge",
  );
  assertEquals(calls[1].init.method, "POST");
});

Deno.test("googlePlayClient classifies errors", async () => {
  for (
    const [status, invalid] of [[404, true], [410, true], [400, true], [401, false], [
      503,
      false,
    ]] as const
  ) {
    const { fetch } = fakeFetch(() => new Response('{"error":{"code":1}}', { status }));
    const play = googlePlayClient({ packageName: "com.handover.app", tokens, fetch });
    const err = await assertRejects(() => play.getSubscription("t"), PlayApiError);
    assertEquals(err.status, status);
    assertEquals(err.invalidToken, invalid, String(status));
  }
  const failing = (() => Promise.reject(new TypeError("connection reset"))) as typeof fetch;
  const play = googlePlayClient({ packageName: "p", tokens, fetch: failing });
  const err = await assertRejects(() => play.getSubscription("t"), PlayApiError);
  assertEquals(err.status, 0);
  assertFalse(err.invalidToken);
});
