import { assert, assertFalse } from "@std/assert";
import { constantTimeEqual, isInternalRequest } from "./auth.ts";

Deno.test("constantTimeEqual", async () => {
  assert(await constantTimeEqual("abc", "abc"));
  assertFalse(await constantTimeEqual("abc", "abd"));
  assertFalse(await constantTimeEqual("abc", "abcd"));
  assert(await constantTimeEqual("", ""));
});

Deno.test("isInternalRequest ignores short configured secrets", async () => {
  const r = new Request("http://x/", { headers: { "x-webhook-secret": "short" } });
  assertFalse(await isInternalRequest(r, { serviceRoleKey: undefined, webhookSecret: "short" }));
});
