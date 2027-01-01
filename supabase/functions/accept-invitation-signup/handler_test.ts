import { assertEquals, assertFalse } from "@std/assert";
import type { Logger } from "../_shared/log.ts";
import { BackendError } from "../_shared/supabase.ts";
import { FakeDb } from "../_shared/testing.ts";
import { classifyAuthError } from "./auth.ts";
import {
  type AuthAdmin,
  type CreateUserResult,
  type Deps,
  type ExistingUser,
  handle,
  normalizeName,
  type SignUpResult,
  validatePassword,
} from "./handler.ts";

const TOKEN = "Invite_Token-0123456789abcdefABC";
const PASSWORD = "correct horse battery";
const ORG = "15a00000-0000-0000-0000-000000000000";
const INVITATION = "15a00000-0000-0000-0000-0000000000aa";
const NEW_USER = "00000000-0000-0000-0000-00000000aaaa";
const OLD_USER = "00000000-0000-0000-0000-00000000bbbb";

function capturingLogger(): Logger & { text: () => string } {
  const lines: string[] = [];
  const log = ((level, msg, fields) => {
    lines.push(JSON.stringify({ level, msg, ...fields }));
  }) as Logger & { text: () => string };
  log.text = () => lines.join("\n");
  return log;
}

function rule(fn: string, code: string): BackendError {
  return new BackendError(`rpc ${fn}: ${code}`, "P0001");
}

function setup(opts: {
  check?: "ok" | "INVITATION_INVALID" | "INVITATION_EXPIRED" | "RATE_LIMITED" | "outage";
  existing?: ExistingUser | null | "missing";
  /** What the database says about the token; undefined leaves the field out. */
  provesInbox?: boolean | null;
  signUp?: SignUpResult;
  create?: CreateUserResult;
  accept?: "ok" | "ALREADY_MEMBER" | "PLAN_LIMIT_REACHED" | "outage";
} = {}) {
  const calls: string[] = [];
  const db = new FakeDb({}, {
    invitation_signup_context: (args) => {
      calls.push("check");
      assertEquals(args, { p_token: TOKEN });
      const mode = opts.check ?? "ok";
      if (mode === "outage") {
        throw new BackendError("rpc invitation_signup_context: timeout", "57014");
      }
      if (mode !== "ok") throw rule("invitation_signup_context", mode);
      return {
        invitation_id: INVITATION,
        organization_id: ORG,
        email: "ivy@example.com",
        existing_user_id: opts.existing
          ? (opts.existing === "missing" ? OLD_USER : opts.existing.id)
          : null,
        ...(opts.provesInbox === null ? {} : { proves_inbox: opts.provesInbox ?? true }),
      };
    },
    accept_invitation_for_user: (args) => {
      calls.push(`accept:${args.p_user_id}`);
      assertEquals(args.p_token, TOKEN);
      const mode = opts.accept ?? "ok";
      if (mode === "outage") {
        throw new BackendError("rpc accept_invitation_for_user: boom", "XX000");
      }
      if (mode !== "ok") throw rule("accept_invitation_for_user", mode);
      return { organization_id: ORG, member_id: "m1" };
    },
  });
  const auth: AuthAdmin = {
    createUser: (email, password, fullName) => {
      calls.push(`create:${email}:${fullName}`);
      assertEquals(password, PASSWORD);
      return Promise.resolve(opts.create ?? { ok: true, id: NEW_USER });
    },
    getUser: (id) => {
      calls.push(`get:${id}`);
      return Promise.resolve(opts.existing === "missing" ? null : (opts.existing ?? null));
    },
    confirmWithPassword: (id, password, fullName) => {
      calls.push(`confirm:${id}:${fullName}`);
      assertEquals(password, PASSWORD);
      return Promise.resolve({ ok: true, id });
    },
    signUp: (email, password, fullName) => {
      calls.push(`signup:${email}:${fullName}`);
      assertEquals(password, PASSWORD);
      return Promise.resolve(opts.signUp ?? { ok: true, confirmed: false });
    },
  };
  const log = capturingLogger();
  const deps: Deps = { db, auth, log };
  return { deps, calls, log };
}

function post(body: unknown) {
  return new Request("http://localhost/accept-invitation-signup", {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: typeof body === "string" ? body : JSON.stringify(body),
  });
}

const VALID = { token: TOKEN, password: PASSWORD, full_name: "  Ivy   Invitee " };

Deno.test("new invitee: account created confirmed, invitation accepted, email returned", async () => {
  const { deps, calls, log } = setup();
  const res = await handle(post(VALID), deps);
  assertEquals(res.status, 200);
  assertEquals(await res.json(), {
    status: "joined",
    email: "ivy@example.com",
    organization_id: ORG,
  });
  assertEquals(calls, ["check", "create:ivy@example.com:Ivy Invitee", `accept:${NEW_USER}`]);
  assertFalse(log.text().includes(TOKEN), "the token is never logged");
  assertFalse(log.text().includes(PASSWORD), "the password is never logged");
});

Deno.test("existing confirmed account: ACCOUNT_EXISTS with the address, nothing changed", async () => {
  for (
    const existing of [
      { id: OLD_USER, confirmed: true, hasSignedIn: false },
      { id: OLD_USER, confirmed: false, hasSignedIn: true },
    ]
  ) {
    const { deps, calls } = setup({ existing });
    const res = await handle(post(VALID), deps);
    assertEquals(res.status, 409);
    const body = await res.json();
    assertEquals(body.error.code, "ACCOUNT_EXISTS");
    assertEquals(body.email, "ivy@example.com");
    assertEquals(calls, ["check", `get:${OLD_USER}`]);
  }
});

Deno.test("never-confirmed account: the token confirms it, the password is set, and it joins", async () => {
  const { deps, calls } = setup({
    existing: { id: OLD_USER, confirmed: false, hasSignedIn: false },
  });
  const res = await handle(post(VALID), deps);
  assertEquals(res.status, 200);
  assertEquals(calls, [
    "check",
    `get:${OLD_USER}`,
    `confirm:${OLD_USER}:Ivy Invitee`,
    `accept:${OLD_USER}`,
  ]);
});

Deno.test("copied link: only an ordinary sign-up, never a confirmed account or a membership", async () => {
  // null: an answer without the field (a database without the migration) is not proof either.
  for (const provesInbox of [false, null]) {
    const { deps, calls, log } = setup({ provesInbox });
    const res = await handle(post(VALID), deps);
    assertEquals(res.status, 409);
    assertEquals(await res.json(), {
      error: {
        code: "EMAIL_CONFIRMATION_REQUIRED",
        message: "Confirm your email address first. Open the link we sent you, then sign in.",
      },
      // Older apps go on to sign in, and Supabase Auth tells them the same.
      account_created: true,
      email: "ivy@example.com",
    });
    assertEquals(calls, ["check", "signup:ivy@example.com:Ivy Invitee"]);
    assertFalse(log.text().includes(TOKEN), "the token is never logged");
    assertFalse(log.text().includes(PASSWORD), "the password is never logged");
  }
});

Deno.test("copied link: a never-confirmed account is not taken over", async () => {
  const { deps, calls } = setup({
    provesInbox: false,
    existing: { id: OLD_USER, confirmed: false, hasSignedIn: false },
  });
  const res = await handle(post(VALID), deps);
  assertEquals((await res.json()).error.code, "EMAIL_CONFIRMATION_REQUIRED");
  assertEquals(calls, ["check", `get:${OLD_USER}`, "signup:ivy@example.com:Ivy Invitee"]);
});

Deno.test("copied link: an existing account signs in to accept", async () => {
  const { deps, calls } = setup({
    provesInbox: false,
    existing: { id: OLD_USER, confirmed: true, hasSignedIn: true },
  });
  const res = await handle(post(VALID), deps);
  assertEquals(res.status, 409);
  assertEquals((await res.json()).error.code, "ACCOUNT_EXISTS");
  assertEquals(calls, ["check", `get:${OLD_USER}`]);
});

Deno.test("copied link: what Supabase Auth refuses", async () => {
  for (
    const [signUp, status, code] of [
      [{ ok: false, reason: "exists" }, 409, "ACCOUNT_EXISTS"],
      [{ ok: false, reason: "weak_password" }, 400, "WEAK_PASSWORD"],
      [{ ok: false, reason: "rate_limited" }, 429, "RATE_LIMITED"],
      [{ ok: false, reason: "other", message: "smtp" }, 500, "INTERNAL"],
    ] as [SignUpResult, number, string][]
  ) {
    const { deps } = setup({ provesInbox: false, signUp });
    const res = await handle(post(VALID), deps);
    assertEquals(res.status, status);
    assertEquals((await res.json()).error.code, code);
  }
});

Deno.test("copied link: a project without email confirmation is reported in the log", async () => {
  const { deps, log } = setup({ provesInbox: false, signUp: { ok: true, confirmed: true } });
  await handle(post(VALID), deps);
  assertEquals(log.text().includes("does not confirm email addresses"), true);
});

Deno.test("account row gone between the check and the lookup: a new account is created", async () => {
  const { deps, calls } = setup({ existing: "missing" });
  assertEquals((await handle(post(VALID), deps)).status, 200);
  assertEquals(calls, [
    "check",
    `get:${OLD_USER}`,
    "create:ivy@example.com:Ivy Invitee",
    `accept:${NEW_USER}`,
  ]);
});

Deno.test("account created concurrently: ACCOUNT_EXISTS", async () => {
  const { deps, calls } = setup({ create: { ok: false, reason: "exists" } });
  const res = await handle(post(VALID), deps);
  assertEquals(res.status, 409);
  assertEquals((await res.json()).error.code, "ACCOUNT_EXISTS");
  assertEquals(calls, ["check", "create:ivy@example.com:Ivy Invitee"]);
});

Deno.test("token problems: invalid, expired, rate limited, outage; no account is created", async () => {
  for (
    const [check, status, code] of [
      ["INVITATION_INVALID", 400, "INVITATION_INVALID"],
      ["INVITATION_EXPIRED", 410, "INVITATION_EXPIRED"],
      ["RATE_LIMITED", 429, "RATE_LIMITED"],
      ["outage", 500, "INTERNAL"],
    ] as const
  ) {
    const { deps, calls } = setup({ check });
    const res = await handle(post(VALID), deps);
    assertEquals(res.status, status);
    assertEquals((await res.json()).error.code, code);
    assertEquals(calls, ["check"]);
  }
});

Deno.test("input validation happens before anything else", async () => {
  const cases: [unknown, string][] = [
    ["not json", "INVALID_JSON"],
    [{ ...VALID, token: "x" }, "INVITATION_INVALID"],
    [{ ...VALID, token: undefined }, "INVITATION_INVALID"],
    [{ ...VALID, full_name: "   " }, "VALIDATION_FAILED"],
    [{ ...VALID, full_name: "x".repeat(121) }, "VALIDATION_FAILED"],
    [{ ...VALID, password: "short" }, "WEAK_PASSWORD"],
    [{ ...VALID, password: "ä".repeat(40) }, "WEAK_PASSWORD"],
    [{ ...VALID, password: 12345678 }, "WEAK_PASSWORD"],
  ];
  for (const [body, code] of cases) {
    const { deps, calls } = setup();
    const res = await handle(post(body), deps);
    assertEquals(res.status, 400, code);
    assertEquals((await res.json()).error.code, code);
    assertEquals(calls, [], "no database or Auth call");
  }
  const { deps } = setup();
  assertEquals(
    (await handle(new Request("http://localhost/x", { method: "GET" }), deps)).status,
    405,
  );
});

Deno.test("weak password reported by Auth", async () => {
  const { deps } = setup({
    create: { ok: false, reason: "weak_password", message: "Password is too weak." },
  });
  const res = await handle(post(VALID), deps);
  assertEquals(res.status, 400);
  assertEquals(await res.json(), {
    error: { code: "WEAK_PASSWORD", message: "Password is too weak." },
  });
});

Deno.test("joining fails after the account exists: the code, account_created and email are returned", async () => {
  const { deps } = setup({ accept: "PLAN_LIMIT_REACHED" });
  const res = await handle(post(VALID), deps);
  assertEquals(res.status, 409);
  const body = await res.json();
  assertEquals(body.error.code, "PLAN_LIMIT_REACHED");
  assertEquals(body.account_created, true);
  assertEquals(body.email, "ivy@example.com");

  const outage = setup({ accept: "outage" });
  assertEquals((await handle(post(VALID), outage.deps)).status, 500);
});

Deno.test("ALREADY_MEMBER on accept counts as joined", async () => {
  const { deps } = setup({ accept: "ALREADY_MEMBER" });
  assertEquals((await handle(post(VALID), deps)).status, 200);
});

Deno.test("helpers", () => {
  assertEquals(validatePassword("12345678"), null);
  assertEquals(validatePassword("1234567"), "Use at least 8 characters.");
  assertEquals(normalizeName("  Ann\n  Lee "), "Ann Lee");
  assertEquals(normalizeName(""), null);
  assertEquals(normalizeName(5), null);
  assertEquals(
    classifyAuthError({
      code: "email_exists",
      message: "A user with this email address has already been registered",
    }),
    {
      ok: false,
      reason: "exists",
    },
  );
  assertEquals(
    classifyAuthError({
      message: "A user with this email address has already been registered",
      status: 422,
    }).ok,
    false,
  );
  assertEquals(
    classifyAuthError({
      code: "weak_password",
      message: "Password should be at least 8 characters.",
    }),
    {
      ok: false,
      reason: "weak_password",
      message: "Password should be at least 8 characters.",
    },
  );
  assertEquals(classifyAuthError({ code: "unexpected_failure", message: "Database error" }), {
    ok: false,
    reason: "other",
    message: "unexpected_failure",
  });
});
