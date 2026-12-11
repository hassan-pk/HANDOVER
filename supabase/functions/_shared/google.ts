// Google credentials for the billing functions:
//  * ServiceAccountTokenSource: OAuth access tokens for a service account (JWT-bearer grant,
//    RFC 7523), cached in memory until shortly before they expire.
//  * GoogleOidcVerifier: verifies the OIDC identity token that Pub/Sub push subscriptions send,
//    against Google's published keys (JWKS, cached).
// Both take `fetch` and `now` so tests never reach Google.

import { importPkcs8Pem, JwtError, parseJwt, RS256, signJwt, verifySignature } from "./jwt.ts";

export type Fetch = typeof fetch;
/** Milliseconds since the epoch. */
export type Clock = () => number;

export const GOOGLE_TOKEN_URI = "https://oauth2.googleapis.com/token";
export const GOOGLE_JWKS_URI = "https://www.googleapis.com/oauth2/v3/certs";
export const ANDROID_PUBLISHER_SCOPE = "https://www.googleapis.com/auth/androidpublisher";

export interface ServiceAccount {
  clientEmail: string;
  privateKey: string;
  privateKeyId?: string;
  tokenUri: string;
}

/** Reads the JSON key file of a service account (the GOOGLE_SERVICE_ACCOUNT_JSON secret). */
export function parseServiceAccount(json: string): ServiceAccount {
  let raw: Record<string, unknown>;
  try {
    raw = JSON.parse(json);
  } catch {
    throw new Error("service account JSON is not valid JSON");
  }
  const email = raw.client_email;
  const key = raw.private_key;
  if (typeof email !== "string" || !email || typeof key !== "string" || !key) {
    throw new Error("service account JSON lacks client_email or private_key");
  }
  const tokenUri = typeof raw.token_uri === "string" && raw.token_uri.startsWith("https://")
    ? raw.token_uri
    : GOOGLE_TOKEN_URI;
  return {
    clientEmail: email,
    privateKey: key,
    privateKeyId: typeof raw.private_key_id === "string" ? raw.private_key_id : undefined,
    tokenUri,
  };
}

export interface AccessTokenSource {
  getAccessToken(): Promise<string>;
}

export class GoogleAuthError extends Error {
  constructor(message: string, readonly status = 0) {
    super(message);
    this.name = "GoogleAuthError";
  }
}

/** Seconds before expiry at which a cached token is considered stale. */
const REFRESH_MARGIN_S = 300;

export class ServiceAccountTokenSource implements AccessTokenSource {
  private key: Promise<CryptoKey> | null = null;
  private cached: { token: string; expiresAt: number } | null = null;
  private inflight: Promise<string> | null = null;

  constructor(
    private readonly account: ServiceAccount,
    private readonly opts: { scope?: string; fetch?: Fetch; now?: Clock } = {},
  ) {}

  /** The signed assertion sent to the token endpoint. Exposed for tests. */
  async assertion(nowMs = this.now()): Promise<string> {
    this.key ??= importPkcs8Pem(this.account.privateKey);
    const iat = Math.floor(nowMs / 1000);
    return signJwt(
      {
        iss: this.account.clientEmail,
        scope: this.opts.scope ?? ANDROID_PUBLISHER_SCOPE,
        aud: this.account.tokenUri,
        iat,
        exp: iat + 3600,
      },
      await this.key,
      this.account.privateKeyId ? { kid: this.account.privateKeyId } : {},
    );
  }

  /** Forgets the cached token, e.g. after an API answered 401 to it. */
  invalidate(): void {
    this.cached = null;
  }

  getAccessToken(): Promise<string> {
    const now = this.now();
    if (this.cached && this.cached.expiresAt - REFRESH_MARGIN_S * 1000 > now) {
      return Promise.resolve(this.cached.token);
    }
    this.inflight ??= this.fetchToken(now).finally(() => {
      this.inflight = null;
    });
    return this.inflight;
  }

  private now(): number {
    return (this.opts.now ?? Date.now)();
  }

  private async fetchToken(now: number): Promise<string> {
    const body = new URLSearchParams({
      grant_type: "urn:ietf:params:oauth:grant-type:jwt-bearer",
      assertion: await this.assertion(now),
    });
    const res = await (this.opts.fetch ?? fetch)(this.account.tokenUri, {
      method: "POST",
      headers: { "content-type": "application/x-www-form-urlencoded" },
      body,
    });
    const text = await res.text();
    if (!res.ok) {
      // The error body is an OAuth error code/description; it contains no secrets.
      throw new GoogleAuthError(
        `token endpoint returned ${res.status}: ${text.slice(0, 200)}`,
        res.status,
      );
    }
    let data: { access_token?: unknown; expires_in?: unknown };
    try {
      data = JSON.parse(text);
    } catch {
      throw new GoogleAuthError("token endpoint returned invalid JSON", res.status);
    }
    if (typeof data.access_token !== "string" || !data.access_token) {
      throw new GoogleAuthError("token endpoint returned no access_token", res.status);
    }
    const expiresIn = typeof data.expires_in === "number" ? data.expires_in : 3600;
    this.cached = { token: data.access_token, expiresAt: now + expiresIn * 1000 };
    return data.access_token;
  }
}

// ── OIDC verification ─────────────────────────────────────────────────────────

export class OidcError extends Error {
  constructor(message: string) {
    super(message);
    this.name = "OidcError";
  }
}

export interface OidcConfig {
  /** Expected `aud`: the audience configured on the Pub/Sub push subscription. */
  audience: string;
  /** Expected `email`: the service account the push subscription authenticates as. */
  email: string;
  fetch?: Fetch;
  now?: Clock;
  jwksUri?: string;
}

interface Jwk extends JsonWebKey {
  kid?: string;
}

const ISSUERS = new Set(["accounts.google.com", "https://accounts.google.com"]);
const CLOCK_SKEW_S = 60;
const DEFAULT_JWKS_TTL_MS = 60 * 60 * 1000;
/** An unknown `kid` triggers a refetch at most this often (keys rotate rarely). */
const MIN_REFETCH_MS = 60 * 1000;

export class GoogleOidcVerifier {
  private keys = new Map<string, CryptoKey>();
  private expiresAt = 0;
  private fetchedAt = -Infinity;
  private inflight: Promise<void> | null = null;

  constructor(private readonly cfg: OidcConfig) {
    if (!cfg.audience || !cfg.email) throw new Error("OIDC audience and email must be configured");
  }

  /** Returns the verified claims, or throws OidcError with a reason safe to log. */
  async verify(token: string): Promise<Record<string, unknown>> {
    let jwt;
    try {
      jwt = parseJwt(token);
    } catch (e) {
      throw new OidcError(e instanceof JwtError ? e.message : "malformed token");
    }
    if (jwt.header.alg !== "RS256") throw new OidcError("unsupported alg");
    const kid = jwt.header.kid;
    if (typeof kid !== "string" || !kid) throw new OidcError("missing kid");

    const key = await this.key(kid);
    if (!key) throw new OidcError("unknown signing key");
    if (!(await verifySignature(jwt, key))) throw new OidcError("bad signature");

    const c = jwt.payload;
    const now = Math.floor(this.now() / 1000);
    if (typeof c.iss !== "string" || !ISSUERS.has(c.iss)) throw new OidcError("wrong issuer");
    const aud = Array.isArray(c.aud) ? c.aud : [c.aud];
    if (!aud.includes(this.cfg.audience)) throw new OidcError("wrong audience");
    if (typeof c.exp !== "number" || c.exp + CLOCK_SKEW_S < now) throw new OidcError("expired");
    if (typeof c.iat === "number" && c.iat - CLOCK_SKEW_S > now) {
      throw new OidcError("issued in the future");
    }
    if (c.email !== this.cfg.email) throw new OidcError("wrong email");
    if (c.email_verified !== true && c.email_verified !== "true") {
      throw new OidcError("email not verified");
    }
    return c;
  }

  private now(): number {
    return (this.cfg.now ?? Date.now)();
  }

  private async key(kid: string): Promise<CryptoKey | null> {
    const now = this.now();
    if (now >= this.expiresAt) {
      await this.refresh();
    } else if (!this.keys.has(kid) && now - this.fetchedAt >= MIN_REFETCH_MS) {
      await this.refresh();
    }
    return this.keys.get(kid) ?? null;
  }

  private refresh(): Promise<void> {
    this.inflight ??= this.load().finally(() => {
      this.inflight = null;
    });
    return this.inflight;
  }

  private async load(): Promise<void> {
    const res = await (this.cfg.fetch ?? fetch)(this.cfg.jwksUri ?? GOOGLE_JWKS_URI);
    if (!res.ok) {
      await res.body?.cancel();
      throw new GoogleAuthError(`JWKS endpoint returned ${res.status}`, res.status);
    }
    const data = await res.json() as { keys?: Jwk[] };
    const keys = new Map<string, CryptoKey>();
    for (const jwk of data.keys ?? []) {
      if (!jwk.kid || jwk.kty !== "RSA" || (jwk.alg && jwk.alg !== "RS256")) continue;
      try {
        const { kty, n, e } = jwk;
        keys.set(
          jwk.kid,
          await crypto.subtle.importKey("jwk", { kty, n, e }, RS256, false, ["verify"]),
        );
      } catch {
        // Skip keys that cannot be imported.
      }
    }
    const now = this.now();
    const maxAge = /max-age=(\d+)/.exec(res.headers.get("cache-control") ?? "");
    this.keys = keys;
    this.fetchedAt = now;
    this.expiresAt = now + (maxAge ? Number(maxAge[1]) * 1000 : DEFAULT_JWKS_TTL_MS);
  }
}
