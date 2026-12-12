import { assertEquals } from "@std/assert";
import type { SupabaseClient } from "@supabase/supabase-js";
import { supabaseAuthAdmin } from "./auth.ts";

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
  assertEquals(await supabaseAuthAdmin(client).createUser("a@b.co", "pw-123456", "Ann"), {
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
  assertEquals(await supabaseAuthAdmin(client).createUser("a@b.co", "pw-123456", "Ann"), {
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
  assertEquals(await supabaseAuthAdmin(client).getUser("u2"), {
    id: "u2",
    confirmed: false,
    hasSignedIn: true,
  });
  assertEquals(await supabaseAuthAdmin(fakeClient({}).client).getUser("gone"), null);
});

Deno.test("confirmWithPassword sets the password and confirms", async () => {
  const { client, calls } = fakeClient({});
  assertEquals(await supabaseAuthAdmin(client).confirmWithPassword("u3", "pw-123456", "Ann"), {
    ok: true,
    id: "u3",
  });
  assertEquals(calls, [["updateUserById", "u3", {
    password: "pw-123456",
    email_confirm: true,
    user_metadata: { full_name: "Ann" },
  }]]);
});
