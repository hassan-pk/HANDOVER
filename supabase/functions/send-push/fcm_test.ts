import { assertEquals } from "@std/assert";
import {
  buildMessage,
  channelFor,
  CHANNELS,
  classifyResponse,
  dataPayload,
  type PushNotification,
  sendMessage,
  sendUrl,
} from "./fcm.ts";

const HANDOVER = "22222222-2222-4222-8222-222222222222";
const ASSET = "33333333-3333-4333-8333-333333333333";

function notification(type: string, extra: Partial<PushNotification> = {}): PushNotification {
  return {
    id: "aaaaaaaa-0000-4000-8000-000000000001",
    organizationId: "11111111-1111-4111-8111-111111111111",
    type,
    title: "Handover to confirm",
    body: "Sam is handing you Laptop (LAP-1). Inspect it and confirm.",
    data: { handover_id: HANDOVER, asset_id: ASSET },
    ...extra,
  };
}

Deno.test("channels: requests vs updates", () => {
  const expected: Record<string, string> = {
    handover_request: CHANNELS.requests,
    return_request: CHANNELS.requests,
    handover_completed: CHANNELS.updates,
    handover_rejected: CHANNELS.updates,
    handover_cancelled: CHANNELS.updates,
    handover_expired: CHANNELS.updates,
    receipt_ready: CHANNELS.updates,
    something_new: CHANNELS.updates,
  };
  for (const [type, channel] of Object.entries(expected)) {
    assertEquals(channelFor(type), channel, type);
  }
  assertEquals(CHANNELS, { requests: "handover_requests", updates: "handover_updates" });
});

Deno.test("buildMessage for Android: notification, data, high priority, channel and tag", () => {
  const n = notification("handover_request");
  assertEquals(buildMessage(n, "tok-1", "android"), {
    token: "tok-1",
    notification: { title: n.title, body: n.body },
    data: {
      notification_id: n.id,
      type: "handover_request",
      organization_id: n.organizationId,
      handover_id: HANDOVER,
      asset_id: ASSET,
    },
    android: {
      priority: "high",
      notification: { channel_id: "handover_requests", tag: n.id },
    },
  });
});

Deno.test("buildMessage per type picks the channel", () => {
  for (
    const [type, channel] of [
      ["return_request", "handover_requests"],
      ["handover_completed", "handover_updates"],
      ["handover_rejected", "handover_updates"],
      ["handover_cancelled", "handover_updates"],
      ["handover_expired", "handover_updates"],
      ["receipt_ready", "handover_updates"],
    ]
  ) {
    const m = buildMessage(notification(type), "t", "android") as {
      android: { notification: { channel_id: string } };
      data: Record<string, string>;
    };
    assertEquals(m.android.notification.channel_id, channel, type);
    assertEquals(m.data.type, type);
  }
});

Deno.test("buildMessage for the web uses webpush instead of android", () => {
  const n = notification("handover_completed");
  const m = buildMessage(n, "tok-web", "web");
  assertEquals(m.android, undefined);
  assertEquals(m.webpush, {
    headers: { Urgency: "high" },
    notification: { title: n.title, body: n.body, tag: n.id },
  });
});

Deno.test("data payload: strings only, ids only when they are UUIDs, nothing else leaks", () => {
  const data = dataPayload(notification("receipt_ready", {
    data: { handover_id: "not-a-uuid", asset_id: 42, receipt_number: "HO-2026-000001", x: "y" },
  }));
  assertEquals(data, {
    notification_id: "aaaaaaaa-0000-4000-8000-000000000001",
    type: "receipt_ready",
    organization_id: "11111111-1111-4111-8111-111111111111",
  });
  for (const v of Object.values(dataPayload(notification("x")))) assertEquals(typeof v, "string");
});

Deno.test("long titles and bodies are truncated", () => {
  const m = buildMessage(
    notification("handover_request", { title: "t".repeat(300), body: "b".repeat(5000) }),
    "t",
    "android",
  ) as { notification: { title: string; body: string } };
  assertEquals([...m.notification.title].length, 100);
  assertEquals([...m.notification.body].length, 1000);
  assertEquals(m.notification.body.endsWith("…"), true);
});

Deno.test("classifyResponse", () => {
  const fcmError = (status: string, errorCode: string | null, message = "") => ({
    error: {
      status,
      message,
      details: errorCode
        ? [{ "@type": "type.googleapis.com/google.firebase.fcm.v1.FcmError", errorCode }]
        : [],
    },
  });
  assertEquals(classifyResponse(200, { name: "projects/p/messages/1" }), {
    kind: "sent",
    messageId: "projects/p/messages/1",
  });
  assertEquals(classifyResponse(404, fcmError("NOT_FOUND", "UNREGISTERED")), {
    kind: "dead",
    reason: "UNREGISTERED",
  });
  assertEquals(
    classifyResponse(
      400,
      fcmError(
        "INVALID_ARGUMENT",
        "INVALID_ARGUMENT",
        "The registration token is not a valid FCM registration token",
      ),
    ),
    { kind: "dead", reason: "INVALID_ARGUMENT" },
  );
  // An invalid message (our bug) must not delete the user's token.
  assertEquals(
    classifyResponse(400, fcmError("INVALID_ARGUMENT", "INVALID_ARGUMENT", "Invalid JSON payload")),
    { kind: "failed", status: 400, reason: "INVALID_ARGUMENT" },
  );
  // A 404 without FCM's UNREGISTERED code (e.g. a wrong project id) keeps the token.
  assertEquals(classifyResponse(404, { error: { status: "NOT_FOUND" } }), {
    kind: "failed",
    status: 404,
    reason: "NOT_FOUND",
  });
  assertEquals(classifyResponse(403, fcmError("PERMISSION_DENIED", "SENDER_ID_MISMATCH")), {
    kind: "failed",
    status: 403,
    reason: "SENDER_ID_MISMATCH",
  });
  assertEquals(classifyResponse(401, fcmError("UNAUTHENTICATED", null)), { kind: "unauthorized" });
  assertEquals(classifyResponse(503, null), { kind: "failed", status: 503, reason: "HTTP_503" });
});

Deno.test("sendMessage posts to the v1 endpoint with the bearer token", async () => {
  let seen: { url: string; init: RequestInit } | null = null;
  const fetchFn = ((url: string, init: RequestInit) => {
    seen = { url, init };
    return Promise.resolve(new Response(JSON.stringify({ name: "projects/p/messages/9" })));
  }) as unknown as typeof fetch;
  const outcome = await sendMessage(fetchFn, "my-project", "ya29.abc", { token: "t" });
  assertEquals(outcome, { kind: "sent", messageId: "projects/p/messages/9" });
  assertEquals(seen!.url, "https://fcm.googleapis.com/v1/projects/my-project/messages:send");
  assertEquals(sendUrl("a/b"), "https://fcm.googleapis.com/v1/projects/a%2Fb/messages:send");
  assertEquals((seen!.init.headers as Record<string, string>).authorization, "Bearer ya29.abc");
  assertEquals(JSON.parse(String(seen!.init.body)), { message: { token: "t" } });

  const offline = (() => Promise.reject(new TypeError("dns"))) as unknown as typeof fetch;
  assertEquals(await sendMessage(offline, "p", "x", {}), {
    kind: "failed",
    status: 0,
    reason: "NETWORK",
  });
});
