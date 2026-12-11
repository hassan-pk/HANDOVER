// Minimal RS256 JSON Web Tokens on WebCrypto: signing (Google service-account assertions) and
// parsing/verification (Google-signed OIDC tokens). No other algorithms are accepted.

import { decodeBase64 } from "@std/encoding/base64";
import { decodeBase64Url, encodeBase64Url } from "@std/encoding/base64url";

export const RS256: RsaHashedImportParams = { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" };

const encoder = new TextEncoder();
const decoder = new TextDecoder();

export class JwtError extends Error {
  constructor(message: string) {
    super(message);
    this.name = "JwtError";
  }
}

export type JsonObject = Record<string, unknown>;

export interface ParsedJwt {
  header: JsonObject;
  payload: JsonObject;
  /** `base64url(header).base64url(payload)`: the bytes the signature covers. */
  signingInput: string;
  signature: Uint8Array;
}

/** Imports a PEM "PRIVATE KEY" (PKCS#8, as in a Google service-account JSON file) for RS256. */
export function importPkcs8Pem(pem: string): Promise<CryptoKey> {
  const body = pem
    .replace(/-----BEGIN PRIVATE KEY-----/, "")
    .replace(/-----END PRIVATE KEY-----/, "")
    .replace(/\\n/g, "")
    .replace(/\s+/g, "");
  if (!body) throw new JwtError("empty private key");
  let der: Uint8Array<ArrayBuffer>;
  try {
    der = new Uint8Array(decodeBase64(body));
  } catch {
    throw new JwtError("private key is not valid base64");
  }
  return crypto.subtle.importKey("pkcs8", der, RS256, false, ["sign"]);
}

export async function signJwt(
  payload: JsonObject,
  key: CryptoKey,
  header: JsonObject = {},
): Promise<string> {
  const h = encodeBase64Url(
    encoder.encode(JSON.stringify({ alg: "RS256", typ: "JWT", ...header })),
  );
  const p = encodeBase64Url(encoder.encode(JSON.stringify(payload)));
  const input = `${h}.${p}`;
  const sig = await crypto.subtle.sign(RS256, key, encoder.encode(input));
  return `${input}.${encodeBase64Url(new Uint8Array(sig))}`;
}

function decodeJson(part: string, what: string): JsonObject {
  try {
    const value = JSON.parse(decoder.decode(decodeBase64Url(part)));
    if (value && typeof value === "object" && !Array.isArray(value)) return value as JsonObject;
  } catch {
    // fall through
  }
  throw new JwtError(`malformed ${what}`);
}

/** Splits and decodes a compact JWT. Does not verify anything. */
export function parseJwt(token: string): ParsedJwt {
  const parts = token.split(".");
  if (parts.length !== 3 || parts.some((p) => p.length === 0)) {
    throw new JwtError("malformed token");
  }
  const header = decodeJson(parts[0], "header");
  const payload = decodeJson(parts[1], "payload");
  let signature: Uint8Array;
  try {
    signature = decodeBase64Url(parts[2]);
  } catch {
    throw new JwtError("malformed signature");
  }
  return { header, payload, signingInput: `${parts[0]}.${parts[1]}`, signature };
}

export async function verifySignature(jwt: ParsedJwt, key: CryptoKey): Promise<boolean> {
  return await crypto.subtle.verify(
    RS256,
    key,
    new Uint8Array(jwt.signature),
    encoder.encode(jwt.signingInput),
  );
}
