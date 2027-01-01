// The Auth admin calls of accept-invitation-signup on top of supabase-js, with error
// classification kept in a pure function so it can be unit-tested.

import type { SupabaseClient } from "@supabase/supabase-js";
import type { AuthAdmin, CreateUserResult, SignUpResult } from "./handler.ts";

/** Where the confirmation email's link leads: the app (also in supabase/config.toml). */
export const AUTH_REDIRECT = "handover://auth-callback";

interface AuthErrorLike {
  code?: unknown;
  status?: unknown;
  message?: unknown;
}

export function classifyAuthError(error: AuthErrorLike): CreateUserResult {
  const code = typeof error.code === "string" ? error.code : "";
  const message = typeof error.message === "string" ? error.message : "";
  if (
    code === "email_exists" || code === "user_already_exists" ||
    /already (been )?registered|already exists/i.test(message)
  ) {
    return { ok: false, reason: "exists" };
  }
  if (code === "weak_password" || /password/i.test(message) && Number(error.status) === 422) {
    return { ok: false, reason: "weak_password", message: message || undefined };
  }
  return { ok: false, reason: "other", message: code || message || "unknown" };
}

export function supabaseAuthAdmin(
  client: SupabaseClient,
  publicClient: () => SupabaseClient,
): AuthAdmin {
  return {
    async createUser(email, password, fullName) {
      const { data, error } = await client.auth.admin.createUser({
        email,
        password,
        email_confirm: true,
        user_metadata: { full_name: fullName },
      });
      if (error || !data?.user) return classifyAuthError(error ?? { message: "no user returned" });
      return { ok: true, id: data.user.id };
    },
    async getUser(id) {
      const { data, error } = await client.auth.admin.getUserById(id);
      if (error || !data?.user) return null;
      return {
        id: data.user.id,
        confirmed: Boolean(data.user.email_confirmed_at),
        hasSignedIn: Boolean(data.user.last_sign_in_at),
      };
    },
    async confirmWithPassword(id, password, fullName) {
      const { data, error } = await client.auth.admin.updateUserById(id, {
        password,
        email_confirm: true,
        user_metadata: { full_name: fullName },
      });
      if (error || !data?.user) return classifyAuthError(error ?? { message: "no user returned" });
      return { ok: true, id: data.user.id };
    },
    async signUp(email, password, fullName): Promise<SignUpResult> {
      const { data, error } = await publicClient().auth.signUp({
        email,
        password,
        options: { data: { full_name: fullName }, emailRedirectTo: AUTH_REDIRECT },
      });
      if (error) {
        if (error.status === 429) return { ok: false, reason: "rate_limited" };
        const problem = classifyAuthError(error);
        return problem.ok ? { ok: true, confirmed: false } : problem;
      }
      return { ok: true, confirmed: Boolean(data.session) };
    },
  };
}
