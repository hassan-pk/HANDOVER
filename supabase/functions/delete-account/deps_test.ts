import { assert, assertEquals, assertFalse, assertInstanceOf, assertRejects } from "@std/assert";
import type { SupabaseClient } from "@supabase/supabase-js";
import { memoryLogger } from "../_shared/log.ts";
import { BackendError } from "../_shared/supabase.ts";
import {
  AVATAR_BUCKET,
  avatarObjects,
  createDeps,
  isMissingBucket,
  isMissingTable,
  isUserNotFound,
  rpcError,
} from "./deps.ts";
import { RuleError } from "./handler.ts";

const USER = "00000000-0000-0000-0000-000000001101";
const OTHER = "00000000-0000-0000-0000-000000009999";

Deno.test("avatarObjects keeps to the user's own folder", () => {
  assertEquals(avatarObjects(USER, ["a.jpg", "b.png"], `${USER}/a.jpg`), [
    `${USER}/a.jpg`,
    `${USER}/b.png`,
  ]);
  assertEquals(avatarObjects(USER, [], `${USER}/old.jpg`), [`${USER}/old.jpg`]);
  // avatar_path is user-editable: never follow it outside the folder.
  assertEquals(avatarObjects(USER, [], `${OTHER}/a.jpg`), []);
  assertEquals(avatarObjects(USER, [], `${USER}/../${OTHER}/a.jpg`), []);
  assertEquals(avatarObjects(USER, [], null), []);
});

Deno.test("error classification", () => {
  assert(isMissingTable({ code: "PGRST205", message: "Could not find the table" }));
  assert(isMissingTable({ code: "42P01", message: 'relation "device_tokens" does not exist' }));
  assertFalse(isMissingTable({ code: "42501", message: "permission denied" }));
  assert(isMissingBucket({ message: "Bucket not found" }));
  assertFalse(isMissingBucket({ message: "Object not found" }));
  assert(isUserNotFound({ status: 404, message: "User not found" }));
  assert(isUserNotFound({ code: "user_not_found" }));
  assertFalse(isUserNotFound({ status: 500, message: "Database error" }));

  const rule = rpcError("f", {
    code: "P0001",
    message: "OWNER_MUST_TRANSFER",
    details: "Transfer.",
  });
  assertInstanceOf(rule, RuleError);
  assertEquals((rule as RuleError).code, "OWNER_MUST_TRANSFER");
  assertEquals((rule as RuleError).detail, "Transfer.");
  assertInstanceOf(rpcError("f", { code: "57014", message: "timeout" }), BackendError);
});

/** Just enough of a supabase-js client for createDeps. */
function fakeClient(opts: {
  listPages?: { id: string | null; name: string }[][];
  listError?: { message: string };
  tokensError?: { code: string; message: string };
  rpc?: { data?: unknown; error?: { code: string; message: string; details?: string } };
  deleteUserError?: { status: number; message: string };
}) {
  const calls: unknown[][] = [];
  let page = 0;
  const client = {
    auth: {
      getUser: (jwt: string) =>
        Promise.resolve(
          jwt === "good"
            ? { data: { user: { id: USER } }, error: null }
            : { data: { user: null }, error: { message: "invalid JWT" } },
        ),
      admin: {
        deleteUser: (id: string, soft: boolean) => {
          calls.push(["deleteUser", id, soft]);
          return Promise.resolve({ data: null, error: opts.deleteUserError ?? null });
        },
      },
    },
    rpc: (fn: string, args: unknown) => {
      calls.push(["rpc", fn, args]);
      return Promise.resolve({ data: opts.rpc?.data ?? null, error: opts.rpc?.error ?? null });
    },
    from: (table: string) => ({
      delete: () => ({
        eq: (col: string, val: string) => ({
          select: () => {
            calls.push(["delete", table, col, val]);
            return Promise.resolve(
              opts.tokensError
                ? { data: null, error: opts.tokensError }
                : { data: [{ id: 1 }], error: null },
            );
          },
        }),
      }),
    }),
    storage: {
      from: (bucket: string) => ({
        list: (prefix: string, o: { limit: number; offset: number }) => {
          calls.push(["list", bucket, prefix, o.offset]);
          if (opts.listError) return Promise.resolve({ data: null, error: opts.listError });
          return Promise.resolve({ data: opts.listPages?.[page++] ?? [], error: null });
        },
        remove: (names: string[]) => {
          calls.push(["remove", bucket, names]);
          return Promise.resolve({ data: [], error: null });
        },
      }),
    },
  };
  return { client: client as unknown as SupabaseClient, calls };
}

function deps(c: SupabaseClient) {
  return createDeps(c, "http://localhost:54321", "anon-key", memoryLogger());
}

Deno.test("getUserId verifies the token with Auth", async () => {
  const { client } = fakeClient({});
  assertEquals(await deps(client).getUserId("good"), USER);
  assertEquals(await deps(client).getUserId("bad"), null);
});

Deno.test("deleteAccountData calls the service-role RPC and maps rule errors", async () => {
  const ok = fakeClient({
    rpc: { data: { deleted: true, already_deleted: false, avatar_path: null } },
  });
  assertEquals((await deps(ok.client).deleteAccountData(USER)).deleted, true);
  assertEquals(ok.calls, [["rpc", "process_account_deletion", { p_user_id: USER }]]);

  const blocked = fakeClient({
    rpc: { error: { code: "P0001", message: "MEMBER_HOLDS_ASSETS", details: "Return it." } },
  });
  const e = await assertRejects(() => deps(blocked.client).deleteAccountData(USER), RuleError);
  assertEquals(e.code, "MEMBER_HOLDS_ASSETS");
});

Deno.test("deleteDeviceTokens deletes the user's rows, or skips without the table", async () => {
  const ok = fakeClient({});
  assertEquals(await deps(ok.client).deleteDeviceTokens(USER), 1);
  assertEquals(ok.calls, [["delete", "device_tokens", "user_id", USER]]);

  const missing = fakeClient({
    tokensError: { code: "PGRST205", message: "Could not find the table" },
  });
  assertEquals(await deps(missing.client).deleteDeviceTokens(USER), "skipped");

  const denied = fakeClient({ tokensError: { code: "42501", message: "permission denied" } });
  await assertRejects(() => deps(denied.client).deleteDeviceTokens(USER), BackendError);
});

Deno.test("removeAvatars pages through the folder and removes files only", async () => {
  const first = Array.from({ length: 100 }, (_, i) => ({ id: `f${i}`, name: `p${i}.jpg` }));
  const { client, calls } = fakeClient({
    listPages: [first, [{ id: "x", name: "last.jpg" }, { id: null, name: "folder" }]],
  });
  assertEquals(await deps(client).removeAvatars(USER, null), 101);
  assertEquals(calls.filter((c) => c[0] === "list").map((c) => c[3]), [0, 100]);
  const removed = calls.find((c) => c[0] === "remove")!;
  assertEquals(removed[1], AVATAR_BUCKET);
  assertEquals((removed[2] as string[]).length, 101);
  assert((removed[2] as string[]).every((n) => n.startsWith(`${USER}/`)));
});

Deno.test("removeAvatars is a no-op without the bucket or without files", async () => {
  const noBucket = fakeClient({ listError: { message: "Bucket not found" } });
  assertEquals(await deps(noBucket.client).removeAvatars(USER, `${USER}/a.jpg`), 0);
  const empty = fakeClient({ listPages: [[]] });
  assertEquals(await deps(empty.client).removeAvatars(USER, null), 0);
  assertEquals(empty.calls.some((c) => c[0] === "remove"), false);
  const broken = fakeClient({ listError: { message: "Internal error" } });
  await assertRejects(() => deps(broken.client).removeAvatars(USER, null), BackendError);
});

Deno.test("softDeleteAuthUser soft-deletes, treating a missing user as done", async () => {
  const ok = fakeClient({});
  await deps(ok.client).softDeleteAuthUser(USER);
  assertEquals(ok.calls, [["deleteUser", USER, true]]);

  const gone = fakeClient({ deleteUserError: { status: 404, message: "User not found" } });
  await deps(gone.client).softDeleteAuthUser(USER);

  const down = fakeClient({ deleteUserError: { status: 500, message: "Database error" } });
  await assertRejects(() => deps(down.client).softDeleteAuthUser(USER), BackendError);
});
