// Service-role access to the database and Storage, behind two small interfaces so handlers can be
// tested with in-memory fakes. Only Edge Functions hold the service-role key; it bypasses RLS, so
// callers must scope every query themselves.

import { createClient, type SupabaseClient } from "@supabase/supabase-js";

export type Row = Record<string, unknown>;

export interface Filter {
  /** Equality on each column. */
  eq?: Record<string, string | number | boolean>;
  /** Column value in the list. An empty list matches nothing. */
  in?: { column: string; values: string[] };
  /** Columns that must be null. */
  isNull?: string[];
}

export interface Db {
  /** At most one row; throws on query errors. */
  one(table: string, columns: string, filter: Filter): Promise<Row | null>;
  many(
    table: string,
    columns: string,
    filter: Filter,
    order?: { column: string; ascending?: boolean }[],
  ): Promise<Row[]>;
  /** Updates matching rows and returns how many changed. */
  update(table: string, values: Row, filter: Filter): Promise<number>;
  /** Deletes matching rows and returns how many were deleted. */
  delete(table: string, filter: Filter): Promise<number>;
  /** Calls a database function (`POST /rest/v1/rpc/{fn}`) and returns its result. */
  rpc(fn: string, args: Row): Promise<unknown>;
}

export type UploadResult = "created" | "exists";

export interface Storage {
  /** The object's bytes, or null if it does not exist. Throws on other errors. */
  download(bucket: string, path: string): Promise<Uint8Array | null>;
  /** Uploads without overwriting. */
  upload(
    bucket: string,
    path: string,
    bytes: Uint8Array,
    contentType: string,
  ): Promise<UploadResult>;
}

export function requireEnv(name: string): string {
  const v = Deno.env.get(name);
  if (!v) throw new Error(`Missing environment variable ${name}`);
  return v;
}

export function createAdminClient(
  url = requireEnv("SUPABASE_URL"),
  serviceRoleKey = requireEnv("SUPABASE_SERVICE_ROLE_KEY"),
): SupabaseClient {
  return createClient(url, serviceRoleKey, {
    auth: { persistSession: false, autoRefreshToken: false, detectSessionInUrl: false },
    global: { headers: { "X-Client-Info": "handover-edge-functions" } },
  });
}

/** Raised for database/storage failures; `message` is safe to log but not to return to callers. */
export class BackendError extends Error {
  constructor(message: string, readonly code?: string) {
    super(message);
    this.name = "BackendError";
  }
}

// deno-lint-ignore no-explicit-any
type Query = any;

function applyFilter(q: Query, f: Filter): Query {
  for (const [col, val] of Object.entries(f.eq ?? {})) q = q.eq(col, val);
  if (f.in) q = q.in(f.in.column, f.in.values);
  for (const col of f.isNull ?? []) q = q.is(col, null);
  return q;
}

export function supabaseDb(client: SupabaseClient): Db {
  return {
    async one(table, columns, filter) {
      const { data, error } = await applyFilter(client.from(table).select(columns), filter)
        .maybeSingle();
      if (error) throw new BackendError(`select ${table}: ${error.message}`, error.code);
      return (data as Row | null) ?? null;
    },
    async many(table, columns, filter, order = []) {
      if (filter.in && filter.in.values.length === 0) return [];
      let q = applyFilter(client.from(table).select(columns), filter);
      for (const o of order) q = q.order(o.column, { ascending: o.ascending ?? true });
      const { data, error } = await q;
      if (error) throw new BackendError(`select ${table}: ${error.message}`, error.code);
      return (data as Row[] | null) ?? [];
    },
    async update(table, values, filter) {
      const { data, error } = await applyFilter(client.from(table).update(values), filter)
        .select("id");
      if (error) throw new BackendError(`update ${table}: ${error.message}`, error.code);
      return (data as Row[] | null)?.length ?? 0;
    },
    async delete(table, filter) {
      if (filter.in && filter.in.values.length === 0) return 0;
      const { data, error } = await applyFilter(client.from(table).delete(), filter).select("id");
      if (error) throw new BackendError(`delete ${table}: ${error.message}`, error.code);
      return (data as Row[] | null)?.length ?? 0;
    },
    async rpc(fn, args) {
      const { data, error } = await client.rpc(fn, args);
      if (error) throw new BackendError(`rpc ${fn}: ${error.message}`, error.code);
      return data;
    },
  };
}

export function supabaseStorage(client: SupabaseClient): Storage {
  return {
    async download(bucket, path) {
      const { data, error } = await client.storage.from(bucket).download(path);
      if (error) {
        if (isNotFound(error)) return null;
        throw new BackendError(`download ${bucket}: ${error.message}`);
      }
      return new Uint8Array(await data.arrayBuffer());
    },
    async upload(bucket, path, bytes, contentType) {
      const { error } = await client.storage.from(bucket).upload(path, bytes, {
        contentType,
        upsert: false,
        cacheControl: "31536000",
      });
      if (!error) return "created";
      if (isAlreadyExists(error)) return "exists";
      throw new BackendError(`upload ${bucket}: ${error.message}`);
    },
  };
}

function statusOf(error: unknown): string {
  const e = error as {
    status?: unknown;
    statusCode?: unknown;
    originalError?: { status?: unknown };
  };
  return String(e.statusCode ?? e.status ?? e.originalError?.status ?? "");
}

function isNotFound(error: unknown): boolean {
  const msg = (error as { message?: string }).message ?? "";
  return statusOf(error) === "404" || /not.?found/i.test(msg);
}

function isAlreadyExists(error: unknown): boolean {
  const msg = (error as { message?: string }).message ?? "";
  return statusOf(error) === "409" || /already exists|duplicate/i.test(msg);
}
