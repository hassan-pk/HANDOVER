import { assertEquals } from "@std/assert";
import type { SupabaseClient } from "@supabase/supabase-js";
import { supabaseAuthAdmin } from "./auth.ts";

const unused = (): SupabaseClient => {
  throw new Error("the public client is for copied links only");
};

/** Just enough of supabase-js' auth.admin for supabaseAuthAdmin. */
function fakeClient(answers: {
  create?: { data: unknown; error: unknown };
  get?: { data: unknown; error: unknown };
  update?: { data: unknown; error: unknown };
}) {
  const calls: unknown[][] = [];
  const client = {
    auth: {
      admin: {
        createUser: (attrs: unknown) => {
          calls.push(["createUser", attrs]);
          return Promise.resolve(answers.create ?? { data: { user: { id: "u1" } }, error: null });
        },
        getUserById: (id: string) => {
          calls.push(["getUserById", id]);
          return Promise.resolve(answers.get ?? { data: { user: null }, error: { status: 404 } });
        },
        updateUserById: (id: string, attrs: unknown) => {
          calls.push(["updateUserById", id, attrs]);
          return Promise.resolve(answers.update ?? { data: { user: { id } }, error: null });
        },
      },
    },
  };
  return { client: client as unknown as SupabaseClient, calls };
}

Deno.test("createUser confirms the address and stores the name", async () => {
  const { client, calls } = fakeClient({});
  assertEquals(await supabaseAuthAdmin(client, unused).createUser("a@b.co", "pw-123456", "Ann"), {
    ok: true,
    id: "u1",
  });
  assertEquals(calls, [["createUser", {
    email: "a@b.co",
    password: "pw-123456",
    email_confirm: true,
    user_metadata: { full_name: "Ann" },
  }]]);
});

Deno.test("createUser maps 'already registered' to exists", async () => {
  const { client } = fakeClient({
    create: {
      data: { user: null },
      error: { code: "email_exists", status: 422, message: "already registered" },
    },
  });
  assertEquals(await supabaseAuthAdmin(client, unused).createUser("a@b.co", "pw-123456", "Ann"), {
    ok: false,
    reason: "exists",
  });
});

Deno.test("getUser reports confirmation and sign-in", async () => {
  const { client } = fakeClient({
    get: {
      data: {
        user: { id: "u2", email_confirmed_at: null, last_sign_in_at: "2026-12-01T00:00:00Z" },
      },
      error: null,
    },
  });
  assertEquals(await supabaseAuthAdmin(client, unused).getUser("u2"), {
    id: "u2",
    confirmed: false,
    hasSignedIn: true,
  });
  assertEquals(await supabaseAuthAdmin(fakeClient({}).client, unused).getUser("gone"), null);
});

Deno.test("confirmWithPassword sets the password and confirms", async () => {
  const { client, calls } = fakeClient({});
  assertEquals(
    await supabaseAuthAdmin(client, unused).confirmWithPassword("u3", "pw-123456", "Ann"),
    {
      ok: true,
      id: "u3",
    },
  );
  assertEquals(calls, [["updateUserById", "u3", {
    password: "pw-123456",
    email_confirm: true,
    user_metadata: { full_name: "Ann" },
  }]]);
});

Deno.test("signUp is the public sign-up, with the app as the way back", async () => {
  const calls: unknown[] = [];
  const publicClient = (answer: unknown) => () =>
    ({
      auth: {
        signUp: (args: unknown) => {
          calls.push(args);
          return Promise.resolve(answer);
        },
      },
    }) as unknown as SupabaseClient;
  const { client, calls: adminCalls } = fakeClient({});
  const signUp = (answer: unknown) =>
    supabaseAuthAdmin(client, publicClient(answer)).signUp("a@b.co", "pw-123456", "Ann");

  const waiting = { data: { user: { id: "u4" }, session: null }, error: null };
  assertEquals(await signUp(waiting), { ok: true, confirmed: false });
  assertEquals(calls, [{
    email: "a@b.co",
    password: "pw-123456",
    options: { data: { full_name: "Ann" }, emailRedirectTo: "handover://auth-callback" },
  }]);
  assertEquals(adminCalls, [], "the admin API is not used");

  const signedIn = { data: { user: { id: "u4" }, session: { access_token: "x" } }, error: null };
  assertEquals(await signUp(signedIn), { ok: true, confirmed: true });
  const refused = (error: unknown) => signUp({ data: { user: null, session: null }, error });
  assertEquals(await refused({ status: 429, code: "over_email_send_rate_limit", message: "" }), {
    ok: false,
    reason: "rate_limited",
  });
  assertEquals((await refused({ status: 422, code: "weak_password", message: "Weak" })).ok, false);
});
