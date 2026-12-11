// Authentication for internal functions called by the database or an operator, not by app users.
// A request is accepted when it carries either the service-role key as a bearer token or the shared
// webhook secret in `x-webhook-secret`. Comparisons are constant-time.

export interface InternalAuthConfig {
  serviceRoleKey: string | undefined;
  webhookSecret: string | undefined;
}

const encoder = new TextEncoder();

/**
 * Compares two strings in time independent of where they differ. Both sides are hashed first so
 * the comparison also does not leak the expected length.
 */
export async function constantTimeEqual(a: string, b: string): Promise<boolean> {
  const [ha, hb] = await Promise.all([
    crypto.subtle.digest("SHA-256", encoder.encode(a)),
    crypto.subtle.digest("SHA-256", encoder.encode(b)),
  ]);
  const va = new Uint8Array(ha);
  const vb = new Uint8Array(hb);
  let diff = 0;
  for (let i = 0; i < va.length; i++) diff |= va[i] ^ vb[i];
  return diff === 0;
}

export async function isInternalRequest(req: Request, cfg: InternalAuthConfig): Promise<boolean> {
  const secret = req.headers.get("x-webhook-secret");
  if (secret && cfg.webhookSecret && cfg.webhookSecret.length >= 16) {
    if (await constantTimeEqual(secret, cfg.webhookSecret)) return true;
  }
  const auth = req.headers.get("authorization") ?? "";
  const match = /^Bearer\s+(.+)$/i.exec(auth.trim());
  if (match && cfg.serviceRoleKey) {
    if (await constantTimeEqual(match[1].trim(), cfg.serviceRoleKey)) return true;
  }
  return false;
}
