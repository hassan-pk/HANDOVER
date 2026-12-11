import { assert, assertEquals, assertFalse } from "@std/assert";
import { memoryLogger } from "../_shared/log.ts";
import type { Row } from "../_shared/supabase.ts";
import { FakeDb } from "../_shared/testing.ts";
import { type Deps, extractNotificationId, type FcmTokens, handle } from "./handler.ts";

const SERVICE_KEY = "service-role-key-for-tests";
const SECRET = "push-webhook-secret-0123456789";
const ORG = "11111111-1111-4111-8111-111111111111";
const OTHER_ORG = "99999999-9999-4999-8999-999999999999";
const NOTIFICATION = "aaaaaaaa-0000-4000-8000-000000000001";
const MEMBER = "44444444-4444-4444-8444-444444444444";
const USER = "66666666-6666-4666-8666-666666666666";
const OTHER_USER = "77777777-7777-4777-8777-777777777777";
const HANDOVER = "22222222-2222-4222-8222-222222222222";
const ASSET = "33333333-3333-4333-8333-333333333333";
const NOW = new Date("2026-12-11T12:00:00Z");

function device(n: number, user = USER, platform = "android"): Row {
  return {
    id: `d0000000-0000-4000-8000-00000000000${n}`,
    user_id: user,
    fcm_token: `token-${n}`,
    platform,
    app_version: "1.0.0",
    created_at: "2026-12-01T00:00:00+00:00",
    updated_at: `2026-12-0${n}T00:00:00+00:00`,
  };
}

function tables(): Record<string, Row[]> {
  return {
    notifications: [{
      id: NOTIFICATION,
      organization_id: ORG,
      recipient_member_id: MEMBER,
      type: "handover_request",
      title: "Handover to confirm",
      body: "Sam is handing you Laptop (LAP-1). Inspect it and confirm.",
      data: { handover_id: HANDOVER, asset_id: ASSET },
      read_at: null,
      pushed_at: null,
      created_at: "2026-12-11T11:59:59+00:00",
    }],
    organization_members: [
      { id: MEMBER, organization_id: ORG, user_id: USER, status: "active" },
    ],
    device_tokens: [device(1), device(2, USER, "web"), device(3, OTHER_USER)],
  };
}

type FcmReply = { status: number; body: unknown };
const ok = (n = 1): FcmReply => ({ status: 200, body: { name: `projects/p/messages/${n}` } });
const fcmError = (status: number, code: string, errorCode: string, message = ""): FcmReply => ({
  status,
  body: {
    error: {
      code: status,
      status: code,
      message,
      details: [{ "@type": "type.googleapis.com/google.firebase.fcm.v1.FcmError", errorCode }],
    },
  },
});

/** Fake FCM: replies per device token (default: accepted), records every request. */
function fcm(replies: Record<string, FcmReply[]> = {}) {
  const requests: { url: string; auth: string; message: Record<string, unknown> }[] = [];
  const fetchFn = ((url: string, init: RequestInit) => {
    const message = JSON.parse(String(init.body)).message;
    requests.push({
      url,
      auth: (init.headers as Record<string, string>).authorization,
      message,
    });
    const reply = replies[message.token]?.shift() ?? ok(requests.length);
    return Promise.resolve(new Response(JSON.stringify(reply.body), { status: reply.status }));
  }) as unknown as typeof fetch;
  return { fetchFn, requests };
}

function accessTokens(): FcmTokens & { gets: number; invalidations: number } {
  let generation = 1;
  const source = {
    gets: 0,
    invalidations: 0,
    getAccessToken() {
      source.gets++;
      return Promise.resolve(`ya29.gen-${generation}`);
    },
    invalidate() {
      source.invalidations++;
      generation++;
    },
  };
  return source;
}

function setup(replies: Record<string, FcmReply[]> = {}) {
  const db = new FakeDb(tables());
  const server = fcm(replies);
  const tokens = accessTokens();
  const log = memoryLogger();
  const deps: Deps = {
    serviceRoleKey: SERVICE_KEY,
    webhookSecret: SECRET,
    db,
    log,
    projectId: "handover-test",
    tokens,
    fetch: server.fetchFn,
    now: () => NOW,
  };
  return { db, server, tokens, log, deps };
}

function req(body: unknown, headers: Record<string, string> = { "x-webhook-secret": SECRET }) {
  return new Request("http://localhost/send-push", {
    method: "POST",
    headers: { "content-type": "application/json", ...headers },
    body: JSON.stringify(body),
  });
}

/** What a Dashboard Database Webhook sends. The record is never trusted beyond its id. */
function webhook(record: Row = { id: NOTIFICATION }) {
  return { type: "INSERT", table: "notifications", schema: "public", record, old_record: null };
}

Deno.test("rejects requests without valid credentials", async () => {
  const { deps, db, server } = setup();
  for (
    const headers of [
      {},
      { "x-webhook-secret": "wrong" },
      { "x-webhook-secret": SECRET + "x" },
      { authorization: "Bearer not-the-key" },
      { authorization: SERVICE_KEY },
    ] as Record<string, string>[]
  ) {
    const res = await handle(req(webhook(), headers), deps);
    assertEquals(res.status, 401, JSON.stringify(headers));
    assertEquals((await res.json()).error.code, "UNAUTHORIZED");
  }
  assertEquals(db.queries.length, 0);
  assertEquals(server.requests.length, 0);
});

Deno.test("accepts the service-role key as a bearer token", async () => {
  const { deps } = setup();
  const res = await handle(req(webhook(), { authorization: `Bearer ${SERVICE_KEY}` }), deps);
  assertEquals(res.status, 200);
});

Deno.test("method, JSON and id validation", async () => {
  const { deps } = setup();
  const get = await handle(new Request("http://localhost/", { method: "GET" }), deps);
  assertEquals(get.status, 405);
  await get.body?.cancel();
  assertEquals(
    (await handle(new Request("http://localhost/", { method: "OPTIONS" }), deps)).status,
    204,
  );
  const bad = new Request("http://localhost/", {
    method: "POST",
    headers: { "x-webhook-secret": SECRET },
    body: "{",
  });
  assertEquals((await handle(bad, deps)).status, 400);
  assertEquals((await handle(req({ notification_id: "nope" }), deps)).status, 400);
  assertEquals(extractNotificationId({ table: "handovers", record: { id: NOTIFICATION } }), null);
  assertEquals(extractNotificationId({ notification_id: NOTIFICATION }), NOTIFICATION);
  assertEquals(extractNotificationId(webhook()), NOTIFICATION);
  const missing = await handle(req({ notification_id: crypto.randomUUID() }), deps);
  assertEquals(missing.status, 404);
  assertEquals((await missing.json()).error.code, "NOTIFICATION_NOT_FOUND");
});

Deno.test("sends to every device of the recipient and records pushed_at once", async () => {
  const { deps, db, server } = setup();
  // The payload claims another title and recipient; the database row wins.
  const res = await handle(
    req(webhook({ id: NOTIFICATION, title: "Phishing", recipient_member_id: "x" })),
    deps,
  );
  assertEquals(res.status, 200);
  assertEquals(await res.json(), { result: "sent", sent: 2, removed: 0, failed: 0 });

  assertEquals(server.requests.map((r) => r.message.token).sort(), ["token-1", "token-2"]);
  for (const r of server.requests) {
    assertEquals(r.url, "https://fcm.googleapis.com/v1/projects/handover-test/messages:send");
    assertEquals(r.auth, "Bearer ya29.gen-1");
    assertEquals(r.message.notification, {
      title: "Handover to confirm",
      body: "Sam is handing you Laptop (LAP-1). Inspect it and confirm.",
    });
    assertEquals(r.message.data, {
      notification_id: NOTIFICATION,
      type: "handover_request",
      organization_id: ORG,
      handover_id: HANDOVER,
      asset_id: ASSET,
    });
  }
  const android = server.requests.find((r) => r.message.token === "token-1")!.message;
  assertEquals(android.android, {
    priority: "high",
    notification: { channel_id: "handover_requests", tag: NOTIFICATION },
  });
  assert(server.requests.find((r) => r.message.token === "token-2")!.message.webpush);

  assertEquals(db.tables.notifications[0].pushed_at, NOW.toISOString());
  assertEquals(db.updates, [{
    table: "notifications",
    values: { pushed_at: NOW.toISOString() },
    filter: { eq: { id: NOTIFICATION }, isNull: ["pushed_at"] },
  }]);
});

Deno.test("idempotent: a notification that was already pushed is skipped", async () => {
  const { deps, db, server } = setup();
  await handle(req(webhook()), deps);
  const again = await handle(req(webhook()), deps);
  assertEquals(await again.json(), { result: "skipped", reason: "already_pushed" });
  assertEquals(server.requests.length, 2);
  assertEquals(db.updates.length, 1);
});

Deno.test("removes tokens FCM reports as dead and still records the delivery", async () => {
  const { deps, db } = setup({
    "token-1": [fcmError(404, "NOT_FOUND", "UNREGISTERED")],
  });
  const res = await handle(req(webhook()), deps);
  assertEquals(await res.json(), { result: "sent", sent: 1, removed: 1, failed: 0 });
  assertEquals(db.tables.device_tokens.map((d) => d.fcm_token).sort(), ["token-2", "token-3"]);
  assertEquals(db.tables.notifications[0].pushed_at, NOW.toISOString());
});

Deno.test("invalid registration tokens are removed; if none is left nothing is marked pushed", async () => {
  const invalid = fcmError(
    400,
    "INVALID_ARGUMENT",
    "INVALID_ARGUMENT",
    "The registration token is not a valid FCM registration token",
  );
  const { deps, db } = setup({
    "token-1": [fcmError(404, "NOT_FOUND", "UNREGISTERED")],
    "token-2": [invalid],
  });
  const res = await handle(req(webhook()), deps);
  assertEquals(res.status, 200);
  assertEquals(await res.json(), { result: "no_devices", sent: 0, removed: 2, failed: 0 });
  assertEquals(db.tables.device_tokens.map((d) => d.fcm_token), ["token-3"]);
  assertEquals(db.tables.notifications[0].pushed_at, null);
});

Deno.test("transient failures keep the tokens, leave pushed_at null and answer 502", async () => {
  const { deps, db, log } = setup({
    "token-1": [{ status: 503, body: null }],
    "token-2": [fcmError(429, "RESOURCE_EXHAUSTED", "QUOTA_EXCEEDED")],
  });
  const res = await handle(req(webhook()), deps);
  assertEquals(res.status, 502);
  assertEquals((await res.json()).error.code, "PUSH_FAILED");
  assertEquals(db.tables.device_tokens.length, 3);
  assertEquals(db.tables.notifications[0].pushed_at, null);
  assertEquals(db.deletes.length, 0);
  assert(log.lines.some((l) => l.msg === "FCM send failed"));
});

Deno.test("a message FCM rejects as invalid does not delete the token", async () => {
  const { deps, db } = setup({
    "token-1": [
      fcmError(400, "INVALID_ARGUMENT", "INVALID_ARGUMENT", "Invalid value at 'message'"),
    ],
  });
  const res = await handle(req(webhook()), deps);
  assertEquals(await res.json(), { result: "sent", sent: 1, removed: 0, failed: 1 });
  assertEquals(db.tables.device_tokens.length, 3);
});

Deno.test("a refused access token is refreshed once", async () => {
  const unauthenticated = { status: 401, body: { error: { status: "UNAUTHENTICATED" } } };
  const { deps, tokens, server } = setup({ "token-1": [unauthenticated], "token-2": [] });
  const res = await handle(req(webhook()), deps);
  assertEquals(await res.json(), { result: "sent", sent: 2, removed: 0, failed: 0 });
  assertEquals(tokens.invalidations, 1);
  const retried = server.requests.filter((r) => r.message.token === "token-1");
  assertEquals(retried.map((r) => r.auth), ["Bearer ya29.gen-1", "Bearer ya29.gen-2"]);
});

Deno.test("a user without devices: no FCM call and pushed_at stays null", async () => {
  const { deps, db, server } = setup();
  db.tables.device_tokens = [device(3, OTHER_USER)];
  const res = await handle(req(webhook()), deps);
  assertEquals(await res.json(), { result: "no_devices", sent: 0, removed: 0, failed: 0 });
  assertEquals(server.requests.length, 0);
  assertEquals(db.tables.notifications[0].pushed_at, null);
});

Deno.test("an inactive recipient or a membership of another organization gets no push", async () => {
  for (const change of [{ status: "suspended" }, { organization_id: OTHER_ORG }]) {
    const { deps, db, server } = setup();
    Object.assign(db.tables.organization_members[0], change);
    const res = await handle(req(webhook()), deps);
    assertEquals(await res.json(), { result: "skipped", reason: "recipient_inactive" });
    assertEquals(server.requests.length, 0);
    assertEquals(db.updates.length, 0);
  }
});

Deno.test("500 when FCM is not configured", async () => {
  const { deps, server } = setup();
  deps.tokens = null;
  const res = await handle(req(webhook()), deps);
  assertEquals(res.status, 500);
  assertEquals((await res.json()).error.code, "PUSH_NOT_CONFIGURED");
  assertEquals(server.requests.length, 0);
});

Deno.test("500 with a safe message when the database fails", async () => {
  const { deps, db } = setup();
  db.failWith = new Error("connection refused: password=hunter2");
  const res = await handle(req(webhook()), deps);
  assertEquals(res.status, 500);
  const text = await res.text();
  assertFalse(text.includes("hunter2"));
  assertEquals(JSON.parse(text).error, { code: "INTERNAL", message: "Push delivery failed." });
});
