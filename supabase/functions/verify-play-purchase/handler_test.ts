import { assert, assertEquals, assertFalse } from "@std/assert";
import { FakeBillingStore, FakePlay, playPurchase } from "../_shared/billing_testing.ts";
import { memoryLogger } from "../_shared/log.ts";
import { PlayApiError } from "../_shared/play.ts";
import { type Deps, handle, parseBody } from "./handler.ts";

const ORG = "0a000000-0000-4000-8000-000000000001";
const OTHER_ORG = "0b000000-0000-4000-8000-000000000002";
const OWNER = "00000000-0000-4000-8000-0000000000a1";
const ADMIN = "00000000-0000-4000-8000-0000000000a2";
const TOKEN = "play.purchase-token_1";
const PRODUCT = "handover_pro_monthly";

async function setup() {
  const store = new FakeBillingStore();
  store.owners.set(ORG, OWNER);
  store.owners.set(OTHER_ORG, ADMIN);
  const play = new FakePlay();
  play.purchases.set(
    TOKEN,
    playPurchase({ productId: PRODUCT, obfuscatedAccountId: await store.accountId(ORG) }),
  );
  const log = memoryLogger();
  const users: Record<string, string> = { "jwt-owner": OWNER, "jwt-admin": ADMIN };
  const deps: Deps = {
    authenticate: (jwt) => Promise.resolve(users[jwt] ?? null),
    store,
    play,
    log,
  };
  return { store, play, deps, log };
}

function req(
  body: unknown = { organization_id: ORG, product_id: PRODUCT, purchase_token: TOKEN },
  jwt: string | null = "jwt-owner",
) {
  return new Request("http://localhost/verify-play-purchase", {
    method: "POST",
    headers: {
      "content-type": "application/json",
      ...(jwt ? { authorization: `Bearer ${jwt}` } : {}),
    },
    body: typeof body === "string" ? body : JSON.stringify(body),
  });
}

async function call(deps: Deps, r = req()) {
  const res = await handle(r, deps);
  return { status: res.status, body: await res.json() };
}

Deno.test("requires a signed-in user", async () => {
  const { deps, play } = await setup();
  for (const jwt of [null, "jwt-unknown"]) {
    const { status, body } = await call(deps, req(undefined, jwt));
    assertEquals(status, 401);
    assertEquals(body.error.code, "UNAUTHORIZED");
  }
  assertEquals(play.fetched.length, 0);
});

Deno.test("only POST is allowed; OPTIONS is a CORS preflight", async () => {
  const { deps } = await setup();
  const get = await handle(new Request("http://localhost/", { method: "GET" }), deps);
  assertEquals(get.status, 405);
  await get.body?.cancel();
  const opt = await handle(new Request("http://localhost/", { method: "OPTIONS" }), deps);
  assertEquals(opt.status, 204);
});

Deno.test("validates the body", async () => {
  const { deps } = await setup();
  assertEquals((await call(deps, req("{nope"))).status, 400);
  for (
    const body of [
      {},
      { organization_id: "x", product_id: PRODUCT, purchase_token: TOKEN },
      { organization_id: ORG, product_id: "Bad Product", purchase_token: TOKEN },
      { organization_id: ORG, product_id: PRODUCT, purchase_token: "" },
      { organization_id: ORG, product_id: PRODUCT, purchase_token: "has spaces" },
    ]
  ) {
    const { status, body: b } = await call(deps, req(body));
    assertEquals(status, 400, JSON.stringify(body));
    assertEquals(b.error.code, "VALIDATION_FAILED");
  }
  assertEquals(
    parseBody({ organization_id: ORG.toUpperCase(), product_id: PRODUCT, purchase_token: TOKEN })
      ?.organizationId,
    ORG,
  );
});

Deno.test("only the organization owner may verify a purchase", async () => {
  const { deps, play, store } = await setup();
  const { status, body } = await call(deps, req(undefined, "jwt-admin"));
  assertEquals(status, 403);
  assertEquals(body.error.code, "NOT_AUTHORIZED");
  assertEquals(play.fetched.length, 0, "Play is not called for non-owners");
  assertEquals(store.applied.length, 0);
});

Deno.test("verifies, applies and acknowledges an active purchase", async () => {
  const { deps, play, store } = await setup();
  const { status, body } = await call(deps);
  assertEquals(status, 200);
  assertEquals(body, {
    result: "applied",
    tier: "pro",
    effective_tier: "pro",
    status: "active",
    current_period_end: "2027-01-11T10:00:00.000Z",
    acknowledged: true,
  });
  assertEquals(play.fetched, [TOKEN]);
  assertEquals(play.acknowledged, [{ productId: PRODUCT, token: TOKEN }]);
  assertEquals(store.applied[0], {
    organizationId: ORG,
    productId: PRODUCT,
    purchaseToken: TOKEN,
    playState: "SUBSCRIPTION_STATE_ACTIVE",
    expiry: "2027-01-11T10:00:00.000Z",
    purchasedBy: OWNER,
    source: "verify",
    eventType: "verify",
    payload: { lineItems: [{ productId: PRODUCT }] },
  });
  assertEquals(store.subscriptions.get(ORG)?.purchasedBy, OWNER);

  // Calling again (e.g. the app restarts mid-flow) is idempotent and does not re-acknowledge.
  const again = await call(deps);
  assertEquals(again.status, 200);
  assertEquals(again.body.acknowledged, true);
  assertEquals(play.acknowledged.length, 1);
});

Deno.test("does not acknowledge purchases that are already acknowledged or pending payment", async () => {
  const { deps, play } = await setup();
  const p = play.purchases.get(TOKEN)!;
  p.acknowledgementState = "ACKNOWLEDGEMENT_STATE_ACKNOWLEDGED";
  assertEquals((await call(deps)).body.acknowledged, true);
  p.acknowledgementState = "ACKNOWLEDGEMENT_STATE_PENDING";
  p.subscriptionState = "SUBSCRIPTION_STATE_PENDING";
  const { status, body } = await call(deps);
  assertEquals(status, 200);
  assertEquals(body.result, "pending");
  assertEquals(body.acknowledged, false);
  assertEquals(play.acknowledged.length, 0);
});

Deno.test("an acknowledge failure does not fail the verification", async () => {
  const { deps, play, store, log } = await setup();
  play.ackError = new PlayApiError("Play API returned 503", 503);
  const { status, body } = await call(deps);
  assertEquals(status, 200);
  assertEquals(body.acknowledged, false);
  assertEquals(store.subscriptions.get(ORG)?.status, "active");
  assert(log.lines.some((l) => l.level === "error" && l.msg === "acknowledge failed"));
});

Deno.test("rejects a purchase made for another organization (obfuscated id mismatch)", async () => {
  const { deps, play, store } = await setup();
  // The admin of OTHER_ORG is its owner in this fixture; replay ORG's token there.
  const { status, body } = await call(
    deps,
    req({ organization_id: OTHER_ORG, product_id: PRODUCT, purchase_token: TOKEN }, "jwt-admin"),
  );
  assertEquals(status, 403);
  assertEquals(body.error.code, "ACCOUNT_MISMATCH");
  assertEquals(store.applied.length, 0);
  assertEquals(play.acknowledged.length, 0);

  play.purchases.get(TOKEN)!.obfuscatedAccountId = null;
  assertEquals(
    (await call(deps)).body.error.code,
    "ACCOUNT_MISMATCH",
    "a missing id is a mismatch",
  );
});

Deno.test("rejects inactive or unknown products and purchases of a different product", async () => {
  const { deps, store, play } = await setup();
  store.products.get(PRODUCT)!.active = false;
  let r = await call(deps);
  assertEquals([r.status, r.body.error.code], [400, "PRODUCT_NOT_AVAILABLE"]);
  assertEquals(play.fetched.length, 0);

  r = await call(
    deps,
    req({ organization_id: ORG, product_id: "handover_gold", purchase_token: TOKEN }),
  );
  assertEquals([r.status, r.body.error.code], [400, "PRODUCT_NOT_AVAILABLE"]);

  r = await call(
    deps,
    req({ organization_id: ORG, product_id: "handover_business_monthly", purchase_token: TOKEN }),
  );
  assertEquals([r.status, r.body.error.code], [400, "PRODUCT_MISMATCH"]);
  assertEquals(store.applied.length, 0);
});

Deno.test("maps Play API failures", async () => {
  const { deps, play } = await setup();
  let r = await call(
    deps,
    req({ organization_id: ORG, product_id: PRODUCT, purchase_token: "unknown-token" }),
  );
  assertEquals([r.status, r.body.error.code], [400, "INVALID_PURCHASE_TOKEN"]);
  play.getError = new PlayApiError("Play API returned 503", 503);
  r = await call(deps);
  assertEquals([r.status, r.body.error.code], [502, "PLAY_UNAVAILABLE"]);
  play.getError = null;
  play.purchases.get(TOKEN)!.subscriptionState = "SUBSCRIPTION_STATE_UNSPECIFIED";
  r = await call(deps);
  assertEquals(r.status, 502);
});

Deno.test("a token already linked to another organization is a conflict", async () => {
  const { deps, store, play } = await setup();
  store.subscriptions.set(OTHER_ORG, {
    tier: "pro",
    status: "active",
    provider: "google_play",
    productId: PRODUCT,
    purchaseToken: TOKEN,
    purchasedBy: null,
    currentPeriodEnd: null,
  });
  const r = await call(deps);
  assertEquals([r.status, r.body.error.code], [409, "PURCHASE_TOKEN_IN_USE"]);
  assertEquals(play.acknowledged.length, 0, "never acknowledge what was not granted");
});

Deno.test("sales-managed plans cannot be overwritten by an in-app purchase", async () => {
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
  const r = await call(deps);
  assertEquals([r.status, r.body.error.code], [409, "SUBSCRIPTION_MANAGED_MANUALLY"]);
  assertEquals(play.acknowledged.length, 0);
});

Deno.test("an expired purchase is recorded and falls back to free", async () => {
  const { deps, play, store } = await setup();
  const p = play.purchases.get(TOKEN)!;
  p.subscriptionState = "SUBSCRIPTION_STATE_EXPIRED";
  p.acknowledgementState = "ACKNOWLEDGEMENT_STATE_ACKNOWLEDGED";
  p.lineItems[0].expiryTime = "2026-01-01T00:00:00.000Z";
  const { status, body } = await call(deps);
  assertEquals(status, 200);
  assertEquals([body.tier, body.status, body.effective_tier], ["pro", "expired", "free"]);
  assertEquals(store.events.at(-1)?.result, "applied");
});

Deno.test("database outages are 500s without details", async () => {
  const { deps, store, log } = await setup();
  store.failWith = new Error("connection refused at 10.0.0.1");
  const r = await call(deps);
  assertEquals([r.status, r.body.error.code], [500, "INTERNAL"]);
  assertFalse(JSON.stringify(r.body).includes("10.0.0.1"));
  assert(log.lines.some((l) => l.level === "error"));
});
