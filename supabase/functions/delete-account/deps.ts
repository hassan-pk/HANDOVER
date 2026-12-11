// Real dependencies of the delete-account handler, on top of supabase-js. Error classification is
// kept in small pure functions so it can be unit-tested.

import { createClient, type SupabaseClient } from "@supabase/supabase-js";
import type { Logger } from "../_shared/log.ts";
import { BackendError } from "../_shared/supabase.ts";
import { type DeletionResult, type Deps, type Preflight, RuleError } from "./handler.ts";

/** Avatar objects live at `avatars/{user_id}/{file}`. */
export const AVATAR_BUCKET = "avatars";
const PAGE = 100;

interface ErrorLike {
  code?: unknown;
  message?: unknown;
  details?: unknown;
  status?: unknown;
  statusCode?: unknown;
}

function str(v: unknown): string {
  return typeof v === "string" ? v : v === undefined || v === null ? "" : String(v);
}

/** A PostgREST error for a table that does not exist (device_tokens before push ships). */
export function isMissingTable(error: ErrorLike): boolean {
  const code = str(error.code);
  return code === "PGRST205" || code === "42P01" ||
    /could not find the table|does not exist/i.test(str(error.message));
}

/** A Storage error for a bucket that does not exist (no avatar uploads yet). */
export function isMissingBucket(error: ErrorLike): boolean {
  return /bucket not found/i.test(str(error.message));
}

/** An Auth Admin error for a user that no longer exists. */
export function isUserNotFound(error: ErrorLike): boolean {
  const status = str(error.status ?? error.statusCode);
  return status === "404" || str(error.code) === "user_not_found" ||
    /user not found/i.test(str(error.message));
}

/** Maps an RPC error: business rules (P0001) become RuleError, the rest BackendError. */
export function rpcError(fn: string, error: ErrorLike): Error {
  if (str(error.code) === "P0001") {
    return new RuleError(str(error.message), str(error.details) || null);
  }
  return new BackendError(`rpc ${fn}: ${str(error.message)}`, str(error.code) || undefined);
}

/**
 * Object names to remove: everything directly under `{userId}/`. The stored avatar_path is only
 * honoured inside that folder, because profiles.avatar_path is user-editable and must never let one
 * user delete another person's file.
 */
export function avatarObjects(
  userId: string,
  listed: string[],
  avatarPath: string | null,
): string[] {
  const prefix = `${userId}/`;
  const names = new Set(listed.map((n) => prefix + n));
  if (avatarPath && avatarPath.startsWith(prefix) && !avatarPath.includes("..")) {
    names.add(avatarPath);
  }
  return [...names].sort();
}

export function createDeps(
  admin: SupabaseClient,
  url: string,
  anonKey: string,
  log: Logger,
): Deps {
  return {
    async getUserId(jwt) {
      const { data, error } = await admin.auth.getUser(jwt);
      if (error || !data?.user) return null;
      return data.user.id;
    },

    async preflight(jwt) {
      const asUser = createClient(url, anonKey, {
        auth: { persistSession: false, autoRefreshToken: false, detectSessionInUrl: false },
        global: { headers: { Authorization: `Bearer ${jwt}` } },
      });
      const { data, error } = await asUser.rpc("account_deletion_preflight");
      if (error) throw rpcError("account_deletion_preflight", error);
      return data as Preflight;
    },

    async deleteAccountData(userId) {
      const { data, error } = await admin.rpc("process_account_deletion", { p_user_id: userId });
      if (error) throw rpcError("process_account_deletion", error);
      return data as DeletionResult;
    },

    async deleteDeviceTokens(userId) {
      const { data, error } = await admin.from("device_tokens").delete().eq("user_id", userId)
        .select("id");
      if (error) {
        if (isMissingTable(error)) return "skipped";
        throw new BackendError(`delete device_tokens: ${error.message}`, error.code);
      }
      return (data as unknown[] | null)?.length ?? 0;
    },

    async removeAvatars(userId, avatarPath) {
      const bucket = admin.storage.from(AVATAR_BUCKET);
      const listed: string[] = [];
      for (let offset = 0;; offset += PAGE) {
        const { data, error } = await bucket.list(userId, { limit: PAGE, offset });
        if (error) {
          if (isMissingBucket(error)) return 0;
          throw new BackendError(`list ${AVATAR_BUCKET}: ${error.message}`);
        }
        // Entries without an id are folders; avatars are stored flat.
        for (const o of data ?? []) if (o.id) listed.push(o.name);
        if (!data || data.length < PAGE) break;
      }
      const names = avatarObjects(userId, listed, avatarPath);
      if (names.length === 0) return 0;
      const { error } = await bucket.remove(names);
      if (error) throw new BackendError(`remove ${AVATAR_BUCKET}: ${error.message}`);
      log("info", "avatars removed", { count: names.length });
      return names.length;
    },

    async softDeleteAuthUser(userId) {
      const { error } = await admin.auth.admin.deleteUser(userId, true);
      if (error && !isUserNotFound(error)) {
        throw new BackendError(`auth deleteUser: ${error.message}`);
      }
    },

    log,
  };
}
