import { assert, assertEquals, assertFalse } from "@std/assert";
import { encodeBase64 } from "@std/encoding/base64";
import {
  FakeBillingStore,
  fakeFetch,
  FakePlay,
  generateRsaKeys,
  playPurchase,
} from "../_shared/billing_testing.ts";
import { GoogleAuthError, GoogleOidcVerifier, OidcError } from "../_shared/google.ts";
import { signJwt } from "../_shared/jwt.ts";
import { memoryLogger } from "../_shared/log.ts";
import { PlayApiError } from "../_shared/play.ts";
import {
  decodeNotification,
  type Deps,
  handle,
  parseEnvelope,
  subscriptionEvent,
} from "./handler.ts";

const PACKAGE = "com.handover.app";
const ORG = "0a000000-0000-4000-8000-000000000001";
const TOKEN = "rtdn.purchase-token_1";
const PRODUCT = "handover_pro_monthly";
const PUSH_TOKEN = "valid-oidc-token";

async function setup() {
  const store = new FakeBillingStore();
  const play = new FakePlay();
  play.purchases.set(
    TOKEN,
    playPurchase({
      productId: PRODUCT,
      obfuscatedAccountId: await store.accountId(ORG),
      acknowledgementState: "ACKNOWLEDGEMENT_STATE_ACKNOWLEDGED",
    }),
  );
  const log = memoryLogger();
  const deps: Deps = {
    verifier: {
      verify: (t) =>
        t === PUSH_TOKEN ? Promise.resolve({}) : Promise.reject(new OidcError("bad signature")),
    },
    packageName: PACKAGE,
    store,
    play,
    log,
  };
  return { store, play, deps, log };
}

function notification(over: Record<string, unknown> = {}) {
  return {
    version: "1.0",
    packageName: PACKAGE,
    eventTimeMillis: "1781179200000",
    subscriptionNotification: {
      version: "1.0",
      notificationType: 2,
      purchaseToken: TOKEN,
      subscriptionId: PRODUCT,
    },
    ...over,
  };
}

function push(n: unknown, messageId = "msg-1", auth: string | null = PUSH_TOKEN) {
  const data = typeof n === "string"
    ? n
    : encodeBase64(new TextEncoder().encode(JSON.stringify(n)));
  return new Request("http://localhost/play-rtdn", {
    method: "POST",
    headers: {
      "content-type": "application/json",
      ...(auth ? { authorization: `Bearer ${auth}` } : {}),
    },
    body: JSON.stringify({
      message: { data, messageId, message_id: messageId, publishTime: "2026-12-11T12:00:00Z" },
      subscription: "projects/handover/subscriptions/play-rtdn-push",
    }),
  });
}

async function call(deps: Deps, r: Request) {
  const res = await handle(r, deps);
  return { status: res.status, body: await res.json() };
}

Deno.test("rejects pushes without a valid OIDC token", async () => {
  const { deps, store, play } = await setup();
  for (const auth of [null, "forged"]) {
    const { status, body } = await call(deps, push(notification(), "m", auth));
    assertEquals(status, 401);
    assertEquals(body.error.code, "UNAUTHORIZED");
  }
  assertEquals(play.fetched.length, 0);
  assertEquals(store.events.length, 0);
  const get = await handle(new Request("http://localhost/", { method: "GET" }), deps);
  assertEquals(get.status, 405);
  await get.body?.cancel();
});

Deno.test("a key-fetch outage during authentication is retried (5xx), not rejected", async () => {
  const { deps } = await setup();
  deps.verifier = {
    verify: () => Promise.reject(new GoogleAuthError("JWKS endpoint returned 503", 503)),
  };
  assertEquals((await call(deps, push(notification()))).status, 503);
});

Deno.test("verifies Google-signed tokens end to end", async () => {
  const keys = await generateRsaKeys("g1");
  const { fetch } = fakeFetch(() => Response.json({ keys: [keys.jwk] }));
  const aud = "https://ref.supabase.co/functions/v1/play-rtdn";
  const email = "rtdn@handover.iam.gserviceaccount.com";
  const { deps, store } = await setup();
  deps.verifier = new GoogleOidcVerifier({ audience: aud, email, fetch });
  const now = Math.floor(Date.now() / 1000);
  const claims = {
    iss: "https://accounts.google.com",
    aud,
    email,
    email_verified: true,
    iat: now,
    exp: now + 3600,
  };
  const good = await signJwt(claims, keys.privateKey, { kid: "g1" });
  assertEquals((await call(deps, push(notification(), "m-good", good))).status, 200);
  const wrongAud = await signJwt({ ...claims, aud: "https://other" }, keys.privateKey, {
    kid: "g1",
  });
  assertEquals((await call(deps, push(notification(), "m-bad", wrongAud))).status, 401);
  assertEquals(store.events.length, 1);
});

Deno.test("rejects bodies that are not Pub/Sub pushes", async () => {
  const { deps } = await setup();
  const bad = new Request("http://localhost/", {
    method: "POST",
    headers: { authorization: `Bearer ${PUSH_TOKEN}` },
    body: JSON.stringify({ hello: "world" }),
  });
  assertEquals((await call(deps, bad)).status, 400);
  assertEquals(parseEnvelope({ message: { data: "e30=" } }), null, "message id is required");
  assertEquals(parseEnvelope({ message: { data: "e30=", messageId: "1" } }), {
    messageId: "1",
    data: "e30=",
  });
});

Deno.test("renewal: re-fetches the purchase, maps the account id to the organization and applies", async () => {
  const { deps, store, play } = await setup();
  const { status, body } = await call(deps, push(notification()));
  assertEquals(status, 200);
  assertEquals(body, { result: "applied", status: "active", tier: "pro" });
  assertEquals(play.fetched, [TOKEN]);
  assertEquals(play.acknowledged.length, 0, "already acknowledged");
  const applied = store.applied[0];
  assertEquals(applied.organizationId, ORG);
  assertEquals(applied.source, "play_rtdn");
  assertEquals(applied.eventType, "SUBSCRIPTION_RENEWED");
  assertEquals(applied.messageId, "msg-1");
  assertEquals(applied.purchasedBy, null);
  assertEquals(applied.expiry, "2027-01-11T10:00:00.000Z");
  assertFalse(JSON.stringify(applied.payload).includes(TOKEN), "payload is redacted");
});

Deno.test("redelivered messages are deduplicated by message id", async () => {
  const { deps, store, play } = await setup();
  assertEquals((await call(deps, push(notification(), "msg-dup"))).body.result, "applied");
  const again = await call(deps, push(notification(), "msg-dup"));
  assertEquals(again.status, 200);
  assertEquals(again.body.result, "duplicate");
  assertEquals(play.fetched.length, 1, "Play is not called again");
  assertEquals(store.events.filter((e) => e.messageId === "msg-dup").length, 1);
});

Deno.test("a new purchase is acknowledged if the app did not do it", async () => {
  const { deps, play, store } = await setup();
  play.purchases.get(TOKEN)!.acknowledgementState = "ACKNOWLEDGEMENT_STATE_PENDING";
  const r = await call(
    deps,
    push(notification({
      subscriptionNotification: {
        version: "1.0",
        notificationType: 4,
        purchaseToken: TOKEN,
        subscriptionId: PRODUCT,
      },
    })),
  );
  assertEquals(r.status, 200);
  assertEquals(play.acknowledged, [{ productId: PRODUCT, token: TOKEN }]);
  assertEquals(store.applied[0].eventType, "SUBSCRIPTION_PURCHASED");
});

Deno.test("an acknowledge failure is retried by Pub/Sub without being recorded as processed", async () => {
  const { deps, play, store } = await setup();
  play.purchases.get(TOKEN)!.acknowledgementState = "ACKNOWLEDGEMENT_STATE_PENDING";
  play.ackError = new PlayApiError("Play API returned 503", 503);
  assertEquals((await call(deps, push(notification(), "msg-ack"))).status, 500);
  assertEquals(store.events.length, 0);
  play.ackError = null;
  const retry = await call(deps, push(notification(), "msg-ack"));
  assertEquals([retry.status, retry.body.result], [200, "applied"]);
  assertEquals(play.acknowledged.length, 1);
});

Deno.test("state changes follow the purchase, and expiry falls back to free", async () => {
  const { deps, play, store } = await setup();
  const p = play.purchases.get(TOKEN)!;
  const cases: [string, number, string, string][] = [
    ["SUBSCRIPTION_STATE_IN_GRACE_PERIOD", 6, "grace_period", "pro"],
    ["SUBSCRIPTION_STATE_ON_HOLD", 5, "on_hold", "free"],
    ["SUBSCRIPTION_STATE_ACTIVE", 1, "active", "pro"],
    ["SUBSCRIPTION_STATE_PAUSED", 10, "paused", "free"],
    ["SUBSCRIPTION_STATE_CANCELED", 3, "canceled", "pro"],
    ["SUBSCRIPTION_STATE_EXPIRED", 13, "expired", "free"],
  ];
  let i = 0;
  for (const [state, type, status, effective] of cases) {
    p.subscriptionState = state;
    p.lineItems[0].expiryTime = status === "expired"
      ? "2026-01-01T00:00:00.000Z"
      : "2099-01-01T00:00:00.000Z";
    const r = await call(
      deps,
      push(
        notification({
          subscriptionNotification: {
            version: "1.0",
            notificationType: type,
            purchaseToken: TOKEN,
            subscriptionId: PRODUCT,
          },
        }),
        `msg-state-${i++}`,
      ),
    );
    assertEquals([r.status, r.body.status], [200, status], state);
    assertEquals(store.state(ORG, "applied").effective_tier, effective, state);
  }
});

Deno.test("pending payments change nothing", async () => {
  const { deps, play, store } = await setup();
  play.purchases.get(TOKEN)!.subscriptionState = "SUBSCRIPTION_STATE_PENDING";
  const r = await call(deps, push(notification()));
  assertEquals(r.body.result, "pending");
  assertFalse(store.subscriptions.has(ORG));
});

Deno.test("test notifications, other packages and one-time products are acknowledged and logged", async () => {
  const { deps, play, store } = await setup();
  let r = await call(
    deps,
    push({ version: "1.0", packageName: PACKAGE, testNotification: { version: "1.0" } }, "t1"),
  );
  assertEquals([r.status, r.body.result], [200, "test"]);
  r = await call(deps, push(notification({ packageName: "com.other.app" }), "t2"));
  assertEquals([r.status, r.body.result], [200, "other_package"]);
  r = await call(
    deps,
    push(
      { packageName: PACKAGE, oneTimeProductNotification: { purchaseToken: "x", sku: "y" } },
      "t3",
    ),
  );
  assertEquals([r.status, r.body.result], [200, "not_a_subscription"]);
  r = await call(deps, push("!!not base64 json!!", "t4"));
  assertEquals([r.status, r.body.result], [200, "invalid_notification"]);
  assertEquals(play.fetched.length, 0);
  assertEquals(store.events.map((e) => e.messageId), ["t1", "t2", "t3", "t4"]);
  assertFalse(JSON.stringify(store.events).includes('"x"'), "tokens are redacted from payloads");
});

Deno.test("voided subscription purchases (refunds) re-fetch the purchase", async () => {
  const { deps, play, store } = await setup();
  play.purchases.get(TOKEN)!.subscriptionState = "SUBSCRIPTION_STATE_EXPIRED";
  const r = await call(
    deps,
    push({
      packageName: PACKAGE,
      voidedPurchaseNotification: {
        purchaseToken: TOKEN,
        orderId: "GPA.1",
        productType: 1,
        refundType: 1,
      },
    }),
  );
  assertEquals([r.status, r.body.status], [200, "expired"]);
  assertEquals(store.applied[0].eventType, "VOIDED_PURCHASE");
});

Deno.test("purchases that match no organization or no product are logged, not retried", async () => {
  const { deps, play, store } = await setup();
  play.purchases.get(TOKEN)!.obfuscatedAccountId = "someone-elses-account";
  let r = await call(deps, push(notification(), "u1"));
  assertEquals([r.status, r.body.result], [200, "unmatched_account"]);

  play.purchases.get(TOKEN)!.obfuscatedAccountId = await store.accountId(ORG);
  play.purchases.get(TOKEN)!.lineItems = [{ productId: "handover_gold", expiryTime: null }];
  r = await call(deps, push(notification(), "u2"));
  assertEquals([r.status, r.body.result], [200, "unknown_product"]);

  r = await call(
    deps,
    push(
      notification({
        subscriptionNotification: {
          notificationType: 2,
          purchaseToken: "gone",
          subscriptionId: PRODUCT,
        },
      }),
      "u3",
    ),
  );
  assertEquals([r.status, r.body.result], [200, "purchase_not_found"]);
  assertEquals(store.applied.length, 0);
  assertEquals(store.events.length, 3);
});

Deno.test("falls back to the stored or linked purchase token to find the organization", async () => {
  const { deps, play, store } = await setup();
  store.subscriptions.set(ORG, {
    tier: "pro",
    status: "active",
    provider: "google_play",
    productId: PRODUCT,
    purchaseToken: "old-token",
    purchasedBy: null,
    currentPeriodEnd: null,
  });
  const p = play.purchases.get(TOKEN)!;
  p.obfuscatedAccountId = null;
  p.linkedPurchaseToken = "old-token";
  const r = await call(deps, push(notification()));
  assertEquals([r.status, r.body.result], [200, "applied"]);
  assertEquals(
    store.subscriptions.get(ORG)?.purchaseToken,
    TOKEN,
    "the upgrade replaced the token",
  );
});

Deno.test("billing-rule rejections are recorded and acknowledged; outages are retried", async () => {
  const { deps, store, play } = await setup();
  store.subscriptions.set(ORG, {
    tier: "enterprise",
    status: "active",
    provider: "manual",
    productId: null,
    purchaseToken: null,
    purchasedBy: null,
    currentPeriodEnd: null,
  });
  let r = await call(deps, push(notification(), "r1"));
  assertEquals([r.status, r.body.result], [200, "rejected:SUBSCRIPTION_MANAGED_MANUALLY"]);

  play.getError = new PlayApiError("Play API returned 503", 503);
  r = await call(deps, push(notification(), "r2"));
  assertEquals(r.status, 500);
  play.getError = null;

  store.failWith = new Error("db down");
  r = await call(deps, push(notification(), "r3"));
  assertEquals(r.status, 500);
  assertEquals(r.body.error.code, "INTERNAL");
});

Deno.test("notification helpers", () => {
  assertEquals(decodeNotification("bm90IGpzb24="), null);
  assertEquals(decodeNotification(encodeBase64(new TextEncoder().encode("[1]"))), null);
  assertEquals(
    subscriptionEvent({ subscriptionNotification: { notificationType: 99, purchaseToken: "t" } }),
    {
      token: "t",
      eventType: "SUBSCRIPTION_NOTIFICATION_99",
      subscriptionId: null,
    },
  );
  assertEquals(
    subscriptionEvent({ voidedPurchaseNotification: { purchaseToken: "t", productType: 2 } }),
    null,
  );
  assert(subscriptionEvent(notification()));
});
