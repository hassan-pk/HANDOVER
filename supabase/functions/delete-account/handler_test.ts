import { assertEquals } from "@std/assert";
import { memoryLogger } from "../_shared/log.ts";
import {
  bearerToken,
  type Blocker,
  type DeletionResult,
  type Deps,
  handle,
  type Preflight,
  RuleError,
} from "./handler.ts";

const USER = "00000000-0000-0000-0000-000000001101";
const JWT = "user-access-token";

const HOLDS: Blocker = {
  code: "MEMBER_HOLDS_ASSETS",
  organization_id: "11a00000-0000-0000-0000-000000000000",
  organization_name: "Acme",
  detail: "You still hold 1 asset in Acme. Return or transfer it first.",
};

/** In-memory account: records each step, and each step can be made to fail. */
class FakeAccount {
  calls: string[] = [];
  preflightResult: Preflight = { can_delete: true, blockers: [], organizations_to_archive: [] };
  dbError: Error | null = null;
  fail: Partial<Record<"tokens" | "avatars" | "auth" | "preflight" | "getUser", Error>> = {};
  tokensTable = true;
  dbDone = false;
  authDeleted = false;
  avatars = new Set([`${USER}/me.jpg`]);
  avatarPath: string | null = `${USER}/me.jpg`;
  log = memoryLogger();

  deps(): Deps {
    return {
      getUserId: (jwt) => {
        this.calls.push("getUser");
        if (this.fail.getUser) return Promise.reject(this.fail.getUser);
        return Promise.resolve(jwt === JWT && !this.authDeleted ? USER : null);
      },
      preflight: (jwt) => {
        this.calls.push(`preflight:${jwt}`);
        if (this.fail.preflight) return Promise.reject(this.fail.preflight);
        return Promise.resolve(this.preflightResult);
      },
      deleteAccountData: (userId) => {
        this.calls.push(`db:${userId}`);
        if (this.dbError) return Promise.reject(this.dbError);
        const result: DeletionResult = {
          deleted: true,
          already_deleted: this.dbDone,
          avatar_path: this.dbDone ? null : this.avatarPath,
        };
        this.dbDone = true;
        return Promise.resolve(result);
      },
      deleteDeviceTokens: (userId) => {
        this.calls.push(`tokens:${userId}`);
        if (this.fail.tokens) return Promise.reject(this.fail.tokens);
        return Promise.resolve(this.tokensTable ? 2 : "skipped");
      },
      removeAvatars: (userId) => {
        this.calls.push(`avatars:${userId}`);
        if (this.fail.avatars) return Promise.reject(this.fail.avatars);
        const n = this.avatars.size;
        this.avatars.clear();
        return Promise.resolve(n);
      },
      softDeleteAuthUser: (userId) => {
        this.calls.push(`auth:${userId}`);
        if (this.fail.auth) return Promise.reject(this.fail.auth);
        this.authDeleted = true;
        return Promise.resolve();
      },
      log: this.log,
    };
  }
}

function req(
  body: unknown,
  headers: Record<string, string> = { authorization: `Bearer ${JWT}` },
  method = "POST",
): Request {
  return new Request("http://localhost/delete-account", {
    method,
    headers: { "content-type": "application/json", ...headers },
    body: method === "POST" ? (typeof body === "string" ? body : JSON.stringify(body)) : undefined,
  });
}

const CONFIRM = { confirm: "DELETE" };

Deno.test("deletes the account: database, tokens, avatars, then the auth user", async () => {
  const a = new FakeAccount();
  const res = await handle(req(CONFIRM), a.deps());
  assertEquals(res.status, 200);
  assertEquals(await res.json(), { deleted: true });
  assertEquals(a.calls, [
    "getUser",
    `preflight:${JWT}`,
    `db:${USER}`,
    `tokens:${USER}`,
    `avatars:${USER}`,
    `auth:${USER}`,
  ]);
  assertEquals(a.avatars.size, 0);
  assertEquals(a.authDeleted, true);
});

Deno.test("answers CORS preflight and refuses other methods", async () => {
  const a = new FakeAccount();
  assertEquals((await handle(req(null, {}, "OPTIONS"), a.deps())).status, 204);
  const res = await handle(req(null, {}, "GET"), a.deps());
  assertEquals(res.status, 405);
  assertEquals(a.calls, []);
});

Deno.test("requires a valid user token", async () => {
  const cases: Record<string, string>[] = [{}, { authorization: "Bearer wrong" }, {
    authorization: "Basic x",
  }];
  for (const headers of cases) {
    const a = new FakeAccount();
    const res = await handle(req(CONFIRM, headers), a.deps());
    assertEquals(res.status, 401);
    assertEquals((await res.json()).error.code, "UNAUTHORIZED");
    assertEquals(a.dbDone, false);
  }
});

Deno.test("an Auth outage while verifying the token is a 500, not a 401", async () => {
  const a = new FakeAccount();
  a.fail.getUser = new Error("auth down");
  const res = await handle(req(CONFIRM), a.deps());
  assertEquals(res.status, 500);
  assertEquals(a.dbDone, false);
});

Deno.test("requires the typed confirmation", async () => {
  for (const body of [{}, { confirm: "delete" }, { confirm: true }, [], "null"]) {
    const a = new FakeAccount();
    const res = await handle(req(body), a.deps());
    assertEquals(res.status, 400);
    assertEquals((await res.json()).error.code, "CONFIRMATION_REQUIRED");
    assertEquals(a.calls, ["getUser"]);
  }
  const a = new FakeAccount();
  const res = await handle(req("{not json"), a.deps());
  assertEquals(res.status, 400);
  assertEquals((await res.json()).error.code, "INVALID_JSON");
});

Deno.test("returns the preflight blockers without changing anything", async () => {
  const a = new FakeAccount();
  a.preflightResult = { can_delete: false, blockers: [HOLDS], organizations_to_archive: [] };
  const res = await handle(req(CONFIRM), a.deps());
  assertEquals(res.status, 409);
  assertEquals(await res.json(), {
    error: { code: "MEMBER_HOLDS_ASSETS", message: HOLDS.detail },
    blockers: [HOLDS],
  });
  assertEquals(a.dbDone, false);
  assertEquals(a.authDeleted, false);
});

Deno.test("a blocker raised by the database (race) is a 409 and stops the deletion", async () => {
  const a = new FakeAccount();
  a.dbError = new RuleError("OWNER_MUST_TRANSFER", "Transfer ownership first.");
  const res = await handle(req(CONFIRM), a.deps());
  assertEquals(res.status, 409);
  assertEquals((await res.json()).error, {
    code: "OWNER_MUST_TRANSFER",
    message: "Transfer ownership first.",
  });
  assertEquals(a.calls.some((c) => c.startsWith("auth:")), false);
});

Deno.test("other database failures are a 500 and never reach Auth", async () => {
  for (const err of [new Error("connection reset"), new RuleError("ACCOUNT_NOT_FOUND", null)]) {
    const a = new FakeAccount();
    a.dbError = err;
    const res = await handle(req(CONFIRM), a.deps());
    assertEquals(res.status, 500);
    assertEquals((await res.json()).error.code, "INTERNAL");
    assertEquals(a.authDeleted, false);
    // The raw driver message is logged, never returned.
    assertEquals(a.log.lines.some((l) => l.level === "error"), true);
  }
});

Deno.test("a preflight failure is a 500 and changes nothing", async () => {
  const a = new FakeAccount();
  a.fail.preflight = new Error("boom");
  const res = await handle(req(CONFIRM), a.deps());
  assertEquals(res.status, 500);
  assertEquals(a.dbDone, false);
});

Deno.test("an Auth failure after the database step is a 500; a retry completes", async () => {
  const a = new FakeAccount();
  a.fail.auth = new Error("auth admin unavailable");
  const first = await handle(req(CONFIRM), a.deps());
  assertEquals(first.status, 500);
  assertEquals((await first.json()).error.code, "DELETION_INCOMPLETE");
  assertEquals(a.dbDone, true);
  assertEquals(a.authDeleted, false);

  delete a.fail.auth;
  const retry = await handle(req(CONFIRM), a.deps());
  assertEquals(retry.status, 200);
  assertEquals(await retry.json(), { deleted: true });
  assertEquals(a.authDeleted, true);
  assertEquals(a.calls.filter((c) => c.startsWith("db:")).length, 2);
});

Deno.test("a storage or token failure stops before Auth, and a retry completes", async () => {
  for (const step of ["tokens", "avatars"] as const) {
    const a = new FakeAccount();
    a.fail[step] = new Error(`${step} failed`);
    assertEquals((await handle(req(CONFIRM), a.deps())).status, 500);
    assertEquals(a.authDeleted, false);
    delete a.fail[step];
    assertEquals((await handle(req(CONFIRM), a.deps())).status, 200);
    assertEquals(a.authDeleted, true);
    assertEquals(a.avatars.size, 0);
  }
});

Deno.test("works before push ships (no device_tokens table)", async () => {
  const a = new FakeAccount();
  a.tokensTable = false;
  assertEquals((await handle(req(CONFIRM), a.deps())).status, 200);
});

Deno.test("after a completed deletion the old token no longer works", async () => {
  const a = new FakeAccount();
  assertEquals((await handle(req(CONFIRM), a.deps())).status, 200);
  assertEquals((await handle(req(CONFIRM), a.deps())).status, 401);
});

Deno.test("bearerToken", () => {
  const r = (v?: string) =>
    new Request("http://x/", { headers: v === undefined ? {} : { authorization: v } });
  assertEquals(bearerToken(r("Bearer abc")), "abc");
  assertEquals(bearerToken(r("bearer  abc ")), "abc");
  assertEquals(bearerToken(r("Basic abc")), null);
  assertEquals(bearerToken(r()), null);
});
