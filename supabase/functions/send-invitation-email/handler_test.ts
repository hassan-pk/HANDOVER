import { assert, assertEquals, assertFalse, assertStringIncludes } from "@std/assert";
import type { Logger } from "../_shared/log.ts";
import { BackendError } from "../_shared/supabase.ts";
import { FakeDb } from "../_shared/testing.ts";
import {
  DEFAULT_LINK_BASE,
  type Deps,
  type EmailConfig,
  handle,
  inviteLink,
  isValidFrom,
  linkBaseOf,
} from "./handler.ts";
import { RESEND_ENDPOINT } from "./resend.ts";

const SECRET = "invite-webhook-secret-0123456789";
const SERVICE_KEY = "service-role-key-for-tests";
const INVITATION = "15a00000-0000-0000-0000-0000000000aa";
const TOKEN = "Tok3n_with-URL-safe_chars0123456";
const CONFIGURED: EmailConfig = {
  resendApiKey: "re_test_key",
  fromEmail: "Handover <invites@example.com>",
  linkBase: "https://invites.example.com/",
};

function capturingLogger(): Logger & { text: () => string } {
  const lines: string[] = [];
  const log = ((level, msg, fields) => {
    lines.push(JSON.stringify({ level, msg, ...fields }));
  }) as Logger & { text: () => string };
  log.text = () => lines.join("\n");
  return log;
}

interface FetchCall {
  url: string;
  init: RequestInit;
}

function setup(opts: {
  config?: EmailConfig;
  context?: "ok" | "invalid" | "expired" | "outage";
  resend?: { status: number; body?: unknown } | "network" | "timeout";
} = {}) {
  const recorded: Record<string, unknown>[] = [];
  const db = new FakeDb({}, {
    invitation_email_context: (args) => {
      const mode = opts.context ?? "ok";
      if (mode === "invalid") {
        throw new BackendError("rpc invitation_email_context: INVITATION_INVALID", "P0001");
      }
      if (mode === "expired") {
        throw new BackendError("rpc invitation_email_context: INVITATION_EXPIRED", "P0001");
      }
      if (mode === "outage") {
        throw new BackendError("rpc invitation_email_context: timeout", "57014");
      }
      assertEquals(args, { p_invitation_id: INVITATION, p_token: TOKEN });
      return {
        invitation_id: INVITATION,
        email: "ivy@example.com",
        organization_name: `Acme <b>"Tools"</b> & Co`,
        invited_by_name: "Ann <script>alert(1)</script>",
        role: "manager",
        expires_at: "2026-12-19T10:30:00+00:00",
        send_count: 3,
      };
    },
    record_invitation_email: (args) => {
      recorded.push(args);
      return null;
    },
  });
  const calls: FetchCall[] = [];
  const fakeFetch = ((input: RequestInfo | URL, init?: RequestInit) => {
    calls.push({ url: String(input), init: init ?? {} });
    const r = opts.resend ?? { status: 200, body: { id: "email_123" } };
    if (r === "network") return Promise.reject(new TypeError("connection refused"));
    if (r === "timeout") return Promise.reject(new DOMException("timed out", "TimeoutError"));
    return Promise.resolve(new Response(JSON.stringify(r.body ?? {}), { status: r.status }));
  }) as typeof fetch;
  const log = capturingLogger();
  const deps: Deps = {
    serviceRoleKey: SERVICE_KEY,
    webhookSecret: SECRET,
    config: opts.config ?? CONFIGURED,
    db,
    fetch: fakeFetch,
    log,
  };
  return { deps, db, calls, recorded, log };
}

function post(body: unknown, headers: Record<string, string> = { "x-webhook-secret": SECRET }) {
  return new Request("http://localhost/send-invitation-email", {
    method: "POST",
    headers: { "Content-Type": "application/json", ...headers },
    body: typeof body === "string" ? body : JSON.stringify(body),
  });
}

const VALID = { invitation_id: INVITATION, token: TOKEN };

Deno.test("refuses callers without the webhook secret or service key", async () => {
  const { deps, calls, db } = setup();
  assertEquals((await handle(post(VALID, {}), deps)).status, 401);
  assertEquals(
    (await handle(post(VALID, { "x-webhook-secret": "wrong-secret-wrong-secret" }), deps)).status,
    401,
  );
  assertEquals(
    (await handle(post(VALID, { authorization: "Bearer not-the-key" }), deps)).status,
    401,
  );
  assertEquals(calls.length, 0);
  assertEquals(db.rpcCalls.length, 0);
  // The service-role key is accepted too (manual re-sends by an operator).
  assertEquals(
    (await handle(post(VALID, { authorization: `Bearer ${SERVICE_KEY}` }), deps)).status,
    200,
  );
});

Deno.test("only POST; OPTIONS answers CORS", async () => {
  const { deps } = setup();
  assertEquals(
    (await handle(new Request("http://localhost/x", { method: "GET" }), deps)).status,
    405,
  );
  assertEquals(
    (await handle(new Request("http://localhost/x", { method: "OPTIONS" }), deps)).status,
    204,
  );
});

Deno.test("validates the payload", async () => {
  const { deps, db } = setup();
  assertEquals((await handle(post("not json"), deps)).status, 400);
  assertEquals((await handle(post({ ...VALID, invitation_id: "nope" }), deps)).status, 400);
  assertEquals((await handle(post({ ...VALID, token: "short" }), deps)).status, 400);
  assertEquals(
    (await handle(post({ ...VALID, token: "has spaces in it 0123456" }), deps)).status,
    400,
  );
  assertEquals(db.rpcCalls.length, 0);
});

Deno.test("sends through Resend and records the delivery", async () => {
  const { deps, calls, recorded, log } = setup();
  const res = await handle(post(VALID), deps);
  assertEquals(res.status, 200);
  const text = await res.text();
  assertEquals(JSON.parse(text), { email_status: "sent" });
  assertFalse(text.includes(TOKEN), "the response (stored by pg_net) must not contain the token");

  assertEquals(calls.length, 1);
  const call = calls[0];
  assertEquals(call.url, RESEND_ENDPOINT);
  assertEquals(call.init.method, "POST");
  const headers = new Headers(call.init.headers);
  assertEquals(headers.get("authorization"), "Bearer re_test_key");
  assertEquals(headers.get("idempotency-key"), `invitation-${INVITATION}-3`);
  const sent = JSON.parse(String(call.init.body));
  assertEquals(sent.from, "Handover <invites@example.com>");
  assertEquals(sent.to, ["ivy@example.com"]);
  assertEquals(
    sent.subject,
    `Ann <script>alert(1)</script> invited you to join Acme <b>"Tools"</b> & Co on Handover`,
  );
  const link = `https://invites.example.com/invite/${TOKEN}`;
  assertStringIncludes(sent.html, `href="${link}"`);
  assertStringIncludes(sent.text, link);
  assertFalse(sent.html.includes("<script>"), "user text is escaped in the HTML");
  assertStringIncludes(sent.html, "Acme &lt;b&gt;&quot;Tools&quot;&lt;/b&gt; &amp; Co");
  assertStringIncludes(sent.html, "19 December 2026, 10:30 UTC");

  assertEquals(recorded, [{
    p_invitation_id: INVITATION,
    p_status: "sent",
    p_error: null,
    p_send_count: 3,
  }]);
  assertFalse(log.text().includes(TOKEN), "logs never contain the token");
  assertFalse(log.text().includes("ivy@example.com"), "logs never contain the address");
});

Deno.test("records not_configured instead of failing when Resend is not set up", async () => {
  for (
    const [config, code] of [
      [{ ...CONFIGURED, resendApiKey: undefined }, "RESEND_NOT_CONFIGURED"],
      [{ ...CONFIGURED, fromEmail: undefined }, "INVITE_FROM_NOT_CONFIGURED"],
      [{ ...CONFIGURED, fromEmail: "not an address" }, "INVITE_FROM_NOT_CONFIGURED"],
      [{ ...CONFIGURED, linkBase: "http://insecure.example.com" }, "INVITE_LINK_BASE_INVALID"],
    ] as const
  ) {
    const { deps, calls, recorded } = setup({ config });
    const res = await handle(post(VALID), deps);
    assertEquals(res.status, 200);
    assertEquals(await res.json(), { email_status: "not_configured", error: code });
    assertEquals(calls.length, 0, "nothing is sent");
    assertEquals(recorded, [{
      p_invitation_id: INVITATION,
      p_status: "not_configured",
      p_error: code,
      p_send_count: 3,
    }]);
  }
});

Deno.test("records provider failures with a code", async () => {
  for (
    const [resend, code] of [
      [
        { status: 422, body: { message: "Invalid `to` field: ivy@example.com" } },
        "RESEND_HTTP_422",
      ],
      [{ status: 429, body: {} }, "RESEND_HTTP_429"],
      ["network", "RESEND_NETWORK"],
      ["timeout", "RESEND_TIMEOUT"],
    ] as const
  ) {
    const { deps, recorded, log } = setup({ resend });
    const res = await handle(post(VALID), deps);
    assertEquals(res.status, 502);
    const body = await res.json();
    assertEquals(body.error.code, code);
    assertEquals(recorded.map((r) => [r.p_status, r.p_error]), [["failed", code]]);
    assertFalse(
      log.text().includes("ivy@example.com"),
      "provider messages (with the address) are not logged",
    );
  }
});

Deno.test("an invitation that can no longer be sent is skipped without touching its status", async () => {
  for (const context of ["invalid", "expired"] as const) {
    const { deps, calls, recorded } = setup({ context });
    const res = await handle(post(VALID), deps);
    assertEquals(res.status, 409);
    assertEquals(calls.length, 0);
    assertEquals(recorded.length, 0);
  }
  const { deps, recorded } = setup({ context: "outage" });
  assertEquals((await handle(post(VALID), deps)).status, 500);
  assertEquals(recorded.length, 0);
});

Deno.test("a failure to record the status does not turn a sent email into an error", async () => {
  const { deps } = setup();
  deps.db = new FakeDb({}, {
    invitation_email_context: () => ({
      invitation_id: INVITATION,
      email: "ivy@example.com",
      organization_name: "Acme",
      invited_by_name: null,
      role: "member",
      expires_at: "2026-12-19T10:30:00Z",
      send_count: 1,
    }),
    record_invitation_email: () => {
      throw new BackendError("rpc record_invitation_email: timeout", "57014");
    },
  });
  assertEquals((await handle(post(VALID), deps)).status, 200);
});

Deno.test("link base and sender validation", () => {
  assertEquals(linkBaseOf(undefined), DEFAULT_LINK_BASE);
  assertEquals(linkBaseOf("  "), DEFAULT_LINK_BASE);
  assertEquals(linkBaseOf("https://example.com/"), "https://example.com");
  assertEquals(linkBaseOf("https://example.com/app/"), "https://example.com/app");
  assertEquals(linkBaseOf("http://localhost:5173"), "http://localhost:5173");
  assertEquals(linkBaseOf("http://example.com"), null);
  assertEquals(linkBaseOf("https://example.com/?x=1"), null);
  assertEquals(linkBaseOf("javascript:alert(1)"), null);
  assertEquals(inviteLink("https://e.com", "a_b-c"), "https://e.com/invite/a_b-c");
  assert(isValidFrom("Handover <invites@example.com>"));
  assert(isValidFrom("invites@example.com"));
  assertFalse(isValidFrom("Handover <invites@example.com>\r\nBcc: x@y.z"));
  assertFalse(isValidFrom("Handover"));
  assertFalse(isValidFrom(undefined));
});
