// FCM access tokens come from the shared ServiceAccountTokenSource (_shared/google.ts) with the FCM
// scope. These tests sign with a freshly generated RSA key and never reach Google.

import { assert, assertEquals } from "@std/assert";
import { encodeBase64 } from "@std/encoding/base64";
import { parseServiceAccount, ServiceAccountTokenSource } from "../_shared/google.ts";
import { parseJwt, verifySignature } from "../_shared/jwt.ts";
import { projectIdOf } from "./config.ts";
import { FCM_SCOPE } from "./fcm.ts";

const pair = await crypto.subtle.generateKey(
  {
    name: "RSASSA-PKCS1-v1_5",
    modulusLength: 2048,
    publicExponent: new Uint8Array([1, 0, 1]),
    hash: "SHA-256",
  },
  true,
  ["sign", "verify"],
);
const der = new Uint8Array(await crypto.subtle.exportKey("pkcs8", pair.privateKey));
const pem = `-----BEGIN PRIVATE KEY-----\n${
  encodeBase64(der).match(/.{1,64}/g)!.join("\n")
}\n-----END PRIVATE KEY-----\n`;

const accountJson = JSON.stringify({
  type: "service_account",
  project_id: "handover-push-test",
  client_email: "firebase-adminsdk@handover-push-test.iam.gserviceaccount.com",
  private_key: pem,
  token_uri: "https://oauth2.googleapis.com/token",
});

function tokenServer() {
  const forms: URLSearchParams[] = [];
  const fetchFn = ((_url: string, init: RequestInit) => {
    forms.push(new URLSearchParams(String(init.body)));
    return Promise.resolve(
      new Response(JSON.stringify({ access_token: `ya29.t${forms.length}`, expires_in: 3600 })),
    );
  }) as unknown as typeof fetch;
  return { fetchFn, forms };
}

Deno.test("the FCM assertion is an RS256 JWT with the messaging scope, verifiable with the key", async () => {
  const server = tokenServer();
  const now = 1_800_000_000_000;
  const tokens = new ServiceAccountTokenSource(parseServiceAccount(accountJson), {
    scope: FCM_SCOPE,
    fetch: server.fetchFn,
    now: () => now,
  });
  assertEquals(await tokens.getAccessToken(), "ya29.t1");
  assertEquals(server.forms[0].get("grant_type"), "urn:ietf:params:oauth:grant-type:jwt-bearer");
  const jwt = parseJwt(server.forms[0].get("assertion")!);
  assertEquals(jwt.header.alg, "RS256");
  assertEquals(jwt.payload, {
    iss: "firebase-adminsdk@handover-push-test.iam.gserviceaccount.com",
    scope: "https://www.googleapis.com/auth/firebase.messaging",
    aud: "https://oauth2.googleapis.com/token",
    iat: 1_800_000_000,
    exp: 1_800_003_600,
  });
  assert(await verifySignature(jwt, pair.publicKey));
});

Deno.test("access tokens are cached in memory and invalidate() forces a new one", async () => {
  const server = tokenServer();
  const tokens = new ServiceAccountTokenSource(parseServiceAccount(accountJson), {
    scope: FCM_SCOPE,
    fetch: server.fetchFn,
    now: () => 1_800_000_000_000,
  });
  const [a, b] = await Promise.all([tokens.getAccessToken(), tokens.getAccessToken()]);
  assertEquals([a, b, await tokens.getAccessToken()], ["ya29.t1", "ya29.t1", "ya29.t1"]);
  assertEquals(server.forms.length, 1);
  tokens.invalidate();
  assertEquals(await tokens.getAccessToken(), "ya29.t2");
});

Deno.test("projectIdOf", () => {
  assertEquals(projectIdOf(accountJson), "handover-push-test");
  assertEquals(projectIdOf(""), null);
  assertEquals(projectIdOf("{bad"), null);
  assertEquals(projectIdOf("{}"), null);
});
