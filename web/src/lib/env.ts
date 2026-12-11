export type SupabaseConfig =
  { ok: true; url: string; anonKey: string } | { ok: false; missing: string[]; invalid: string[] };

/** Validates the two public build-time settings. Pure, so it can be unit-tested. */
export function readSupabaseConfig(env: Record<string, unknown>): SupabaseConfig {
  const rawUrl = typeof env.VITE_SUPABASE_URL === 'string' ? env.VITE_SUPABASE_URL.trim() : '';
  const rawKey =
    typeof env.VITE_SUPABASE_ANON_KEY === 'string' ? env.VITE_SUPABASE_ANON_KEY.trim() : '';
  const missing: string[] = [];
  const invalid: string[] = [];

  if (!rawUrl) missing.push('VITE_SUPABASE_URL');
  else if (!isHttpUrl(rawUrl)) invalid.push('VITE_SUPABASE_URL');

  if (!rawKey) missing.push('VITE_SUPABASE_ANON_KEY');
  else if (looksLikeServiceRoleKey(rawKey)) invalid.push('VITE_SUPABASE_ANON_KEY');

  if (missing.length || invalid.length) return { ok: false, missing, invalid };
  return { ok: true, url: rawUrl.replace(/\/+$/, ''), anonKey: rawKey };
}

function isHttpUrl(value: string): boolean {
  try {
    const url = new URL(value);
    return url.protocol === 'https:' || url.protocol === 'http:';
  } catch {
    return false;
  }
}

/**
 * Refuses a service-role key: it bypasses row-level security and must never reach a browser.
 * Legacy keys are JWTs whose payload carries `"role":"service_role"`; new-style secret keys start
 * with `sb_secret_`.
 */
export function looksLikeServiceRoleKey(key: string): boolean {
  if (key.startsWith('sb_secret_')) return true;
  const parts = key.split('.');
  if (parts.length !== 3 || !parts[1]) return false;
  try {
    const json = atob(parts[1].replace(/-/g, '+').replace(/_/g, '/'));
    const payload = JSON.parse(json) as { role?: unknown };
    return payload.role === 'service_role';
  } catch {
    return false;
  }
}

export const supabaseConfig = readSupabaseConfig(import.meta.env);
