// Shared by send-invitation-email and accept-invitation-signup.

import { BackendError } from "./supabase.ts";

/** Invitation tokens: URL-safe base64 from `private.random_token(24)` (the app accepts 16–256). */
export const TOKEN_PATTERN = /^[A-Za-z0-9_-]{16,256}$/;

export const UUID_PATTERN = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

/**
 * The business-rule code of a database error (`raise exception 'CODE' using errcode = 'P0001'`), or
 * null for anything else. `supabaseDb().rpc` reports them as BackendError("rpc fn: CODE", "P0001").
 */
export function ruleCode(e: unknown): string | null {
  if (!(e instanceof BackendError) || e.code !== "P0001") return null;
  const match = /:\s*([A-Z][A-Z0-9_]*)\s*$/.exec(e.message);
  return match ? match[1] : null;
}

export const ROLE_LABEL: Record<string, string> = {
  owner: "Owner",
  admin: "Admin",
  manager: "Manager",
  member: "Member",
};
