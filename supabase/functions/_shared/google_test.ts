import { assert, assertEquals, assertFalse, assertRejects, assertThrows } from "@std/assert";
import { fakeFetch, generateRsaKeys } from "./billing_testing.ts";
import {
  ANDROID_PUBLISHER_SCOPE,
  GOOGLE_JWKS_URI,
  GOOGLE_TOKEN_URI,
  GoogleAuthError,
  GoogleOidcVerifier,
  OidcError,
  parseServiceAccount,
  ServiceAccountTokenSource,
} from "./google.ts";
import { parseJwt, signJwt, verifySignature } from "./jwt.ts";

const EMAIL = "play-billing@handover-test.iam.gserviceaccount.com";
const T0 = Date.UTC(2026, 11, 11, 12, 0, 0);

function serviceAccountJson(pem: string, extra: Record<string, unknown> = {}) {
  return JSON.stringify({
    type: "service_account",
    client_email: EMAIL,
    private_key: pem,
    private_key_id: "kid-sa-1",
    token_uri: GOOGLE_TOKEN_URI,
    ...extra,
  });
}

Deno.test("parseServiceAccount reads the key file and rejects incomplete ones", () => {
  const sa = parseServiceAccount(serviceAccountJson("PEM", { token_uri: "http://evil" }));
  assertEquals(sa.clientEmail, EMAIL);
  assertEquals(sa.privateKeyId, "kid-sa-1");
  assertEquals(sa.tokenUri, GOOGLE_TOKEN_URI, "non-https token_uri falls back to Google's");
  assertThrows(() => parseServiceAccount("{"), Error, "not valid JSON");
  assertThrows(() => parseServiceAccount(JSON.stringify({ client_email: EMAIL })), Error, "lacks");
});

Deno.test("service-account assertion is an RS256 JWT verifiable with the public key", async () => {
  const keys = await generateRsaKeys();
  const src = new ServiceAccountTokenSource(parseServiceAccount(serviceAccountJson(keys.pem)));
  const jwt = parseJwt(await src.assertion(T0));
  assertEquals(jwt.header, { alg: "RS256", typ: "JWT", kid: "kid-sa-1" });
  assertEquals(jwt.payload, {
    iss: EMAIL,
    scope: ANDROID_PUBLISHER_SCOPE,
    aud: GOOGLE_TOKEN_URI,
    iat: T0 / 1000,
    exp: T0 / 1000 + 3600,
  });
  assert(await verifySignature(jwt, keys.publicKey));
  const other = await generateRsaKeys();
  assertFalse(await verifySignature(jwt, other.publicKey), "another key does not verify it");
});

Deno.test("a private key with escaped newlines (as pasted into a secret) is accepted", async () => {
  const keys = await generateRsaKeys();
  const escaped = keys.pem.replaceAll("\n", "\\n");
  const src = new ServiceAccountTokenSource(parseServiceAccount(serviceAccountJson(escaped)));
  assert(await verifySignature(parseJwt(await src.assertion(T0)), keys.publicKey));
});

Deno.test("access tokens are fetched with the JWT-bearer grant and cached", async () => {
  const keys = await generateRsaKeys();
  let now = T0;
  let issued = 0;
  const { fetch, calls } = fakeFetch(async (url, init) => {
    assertEquals(url, GOOGLE_TOKEN_URI);
    assertEquals(init.method, "POST");
    const form = new URLSearchParams(String(init.body));
    assertEquals(form.get("grant_type"), "urn:ietf:params:oauth:grant-type:jwt-bearer");
    assert(await verifySignature(parseJwt(form.get("assertion")!), keys.publicKey));
    issued++;
    return Response.json({ access_token: `ya29.token-${issued}`, expires_in: 3599 });
  });
  const src = new ServiceAccountTokenSource(parseServiceAccount(serviceAccountJson(keys.pem)), {
    fetch,
    now: () => now,
  });

  const [a, b] = await Promise.all([src.getAccessToken(), src.getAccessToken()]);
  assertEquals([a, b], ["ya29.token-1", "ya29.token-1"], "concurrent callers share one request");
  now += 30 * 60 * 1000;
  assertEquals(await src.getAccessToken(), "ya29.token-1", "cached while fresh");
  assertEquals(calls.length, 1);
  now += 26 * 60 * 1000; // within five minutes of expiry
  assertEquals(await src.getAccessToken(), "ya29.token-2", "refreshed before it expires");
  assertEquals(calls.length, 2);
});

Deno.test("token endpoint errors surface as GoogleAuthError", async () => {
  const keys = await generateRsaKeys();
  const { fetch } = fakeFetch(() =>
    new Response(JSON.stringify({ error: "invalid_grant" }), { status: 400 })
  );
  const src = new ServiceAccountTokenSource(parseServiceAccount(serviceAccountJson(keys.pem)), {
    fetch,
  });
  const err = await assertRejects(() => src.getAccessToken(), GoogleAuthError, "invalid_grant");
  assertEquals(err.status, 400);
});

// ── OIDC ──────────────────────────────────────────────────────────────────────

const AUD = "https://example.supabase.co/functions/v1/play-rtdn";
const PUSH_EMAIL = "rtdn-push@handover-test.iam.gserviceaccount.com";

async function oidcSetup() {
  const keys = await generateRsaKeys("google-kid-1");
  let now = T0;
  let jwks: unknown = { keys: [keys.jwk] };
  let jwksStatus = 200;
  const { fetch, calls } = fakeFetch((url) => {
    assertEquals(url, GOOGLE_JWKS_URI);
    return new Response(JSON.stringify(jwks), {
      status: jwksStatus,
      headers: { "cache-control": "public, max-age=3600" },
    });
  });
  const verifier = new GoogleOidcVerifier({
    audience: AUD,
    email: PUSH_EMAIL,
    fetch,
    now: () => now,
  });
  const claims = (over: Record<string, unknown> = {}) => ({
    iss: "https://accounts.google.com",
    aud: AUD,
    email: PUSH_EMAIL,
    email_verified: true,
    sub: "1234567890",
    iat: now / 1000 - 10,
    exp: now / 1000 + 3590,
    ...over,
  });
  const token = (over: Record<string, unknown> = {}, key = keys.privateKey, kid = "google-kid-1") =>
    signJwt(claims(over), key, { kid });
  return {
    keys,
    verifier,
    token,
    calls,
    advance: (ms: number) => (now += ms),
    setJwks: (v: unknown, status = 200) => {
      jwks = v;
      jwksStatus = status;
    },
  };
}

Deno.test("OIDC: a valid Pub/Sub token is accepted and the JWKS is cached", async () => {
  const s = await oidcSetup();
  const c = await s.verifier.verify(await s.token());
  assertEquals(c.email, PUSH_EMAIL);
  await s.verifier.verify(await s.token({ iss: "accounts.google.com" }));
  assertEquals(s.calls.length, 1, "keys fetched once");
  s.advance(3601 * 1000);
  await s.verifier.verify(await s.token());
  assertEquals(s.calls.length, 2, "keys refetched after max-age");
});

Deno.test("OIDC: wrong claims are rejected", async () => {
  const s = await oidcSetup();
  const cases: [Record<string, unknown>, string][] = [
    [{ aud: "https://other.example/fn" }, "wrong audience"],
    [{ iss: "https://evil.example" }, "wrong issuer"],
    [{ email: "someone@else.iam.gserviceaccount.com" }, "wrong email"],
    [{ email_verified: false }, "email not verified"],
    [{ exp: T0 / 1000 - 120 }, "expired"],
    [{ iat: T0 / 1000 + 600 }, "issued in the future"],
  ];
  for (const [over, reason] of cases) {
    await assertRejects(async () => s.verifier.verify(await s.token(over)), OidcError, reason);
  }
});

Deno.test("OIDC: signatures from other keys, other algorithms and garbage are rejected", async () => {
  const s = await oidcSetup();
  const attacker = await generateRsaKeys("google-kid-1");
  await assertRejects(
    async () => s.verifier.verify(await s.token({}, attacker.privateKey)),
    OidcError,
    "bad signature",
  );

  const good = await s.token();
  const [, payload, sig] = good.split(".");
  const b64 = (o: unknown) =>
    btoa(JSON.stringify(o)).replaceAll("+", "-").replaceAll("/", "_").replaceAll("=", "");
  await assertRejects(
    () => s.verifier.verify(`${b64({ alg: "none", kid: "google-kid-1" })}.${payload}.`),
    OidcError,
  );
  await assertRejects(
    () => s.verifier.verify(`${b64({ alg: "HS256", kid: "google-kid-1" })}.${payload}.${sig}`),
    OidcError,
    "unsupported alg",
  );
  // Tampered payload, original signature.
  const forged = b64({ ...parseJwt(good).payload, email: "attacker@example.com" });
  await assertRejects(
    () => s.verifier.verify(`${good.split(".")[0]}.${forged}.${sig}`),
    OidcError,
    "bad signature",
  );
  await assertRejects(() => s.verifier.verify("not.a-jwt"), OidcError, "malformed");
  await assertRejects(() => s.verifier.verify("a.b.c"), OidcError, "malformed");
});

Deno.test("OIDC: unknown key ids refetch the JWKS at most once a minute", async () => {
  const s = await oidcSetup();
  const rotated = await generateRsaKeys("google-kid-2");
  const t = await s.token({}, rotated.privateKey, "google-kid-2");
  await assertRejects(() => s.verifier.verify(t), OidcError, "unknown signing key");
  assertEquals(s.calls.length, 1);
  s.setJwks({ keys: [s.keys.jwk, rotated.jwk] });
  await assertRejects(() => s.verifier.verify(t), OidcError, "unknown signing key");
  assertEquals(s.calls.length, 1, "no refetch within a minute");
  s.advance(61 * 1000);
  await s.verifier.verify(await s.token({}, rotated.privateKey, "google-kid-2"));
  assertEquals(s.calls.length, 2, "rotated key picked up");
});

Deno.test("OIDC: a JWKS outage is not an authentication failure", async () => {
  const s = await oidcSetup();
  s.setJwks({}, 503);
  const err = await assertRejects(async () => s.verifier.verify(await s.token()));
  assert(err instanceof GoogleAuthError, "transient, so the caller can answer 5xx");
  assertFalse(err instanceof OidcError);
});
