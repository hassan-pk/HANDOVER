// In-memory fakes of the Db and Storage interfaces for unit tests. Not used at runtime.

import { migrationSchema, type Schema } from "./schema_testing.ts";
import type { Db, Filter, Row, Storage, UploadResult } from "./supabase.ts";

export type RpcHandler = (args: Row, db: FakeDb) => unknown;

/**
 * In-memory tables checked against the real schema (`supabase/migrations`): an unknown table or
 * column in a fixture row, a select list, a filter or an update fails, as it would in PostgREST.
 */
export class FakeDb implements Db {
  readonly updates: { table: string; values: Row; filter: Filter }[] = [];
  readonly deletes: { table: string; filter: Filter }[] = [];
  readonly rpcCalls: { fn: string; args: Row }[] = [];
  readonly queries: string[] = [];
  /** Set to make every call throw (simulates an outage). */
  failWith: Error | null = null;

  constructor(
    readonly tables: Record<string, Row[]>,
    readonly rpcs: Record<string, RpcHandler> = {},
    readonly schema: Schema = migrationSchema(),
  ) {
    for (const [table, rows] of Object.entries(tables)) {
      this.checkColumns(table, []);
      for (const row of rows) this.checkColumns(table, Object.keys(row));
    }
  }

  one(table: string, columns: string, filter: Filter): Promise<Row | null> {
    const rows = this.select(table, columns, filter);
    if (rows.length > 1) return Promise.reject(new Error(`${table}: more than one row`));
    return Promise.resolve(rows[0] ?? null);
  }

  many(
    table: string,
    columns: string,
    filter: Filter,
    order: { column: string; ascending?: boolean }[] = [],
  ): Promise<Row[]> {
    const rows = this.select(table, columns, filter);
    this.checkColumns(table, order.map((o) => o.column));
    rows.sort((a, b) => {
      for (const o of order) {
        const av = String(a[o.column] ?? "");
        const bv = String(b[o.column] ?? "");
        if (av !== bv) return (av < bv ? -1 : 1) * (o.ascending === false ? -1 : 1);
      }
      return 0;
    });
    return Promise.resolve(rows);
  }

  update(table: string, values: Row, filter: Filter): Promise<number> {
    try {
      if (this.failWith) throw this.failWith;
      this.checkColumns(table, [...Object.keys(values), ...filterColumns(filter)]);
    } catch (e) {
      return Promise.reject(e);
    }
    this.updates.push({ table, values, filter });
    const rows = (this.tables[table] ?? []).filter((r) => matches(r, filter));
    for (const r of rows) Object.assign(r, values);
    return Promise.resolve(rows.length);
  }

  delete(table: string, filter: Filter): Promise<number> {
    try {
      if (this.failWith) throw this.failWith;
      this.checkColumns(table, filterColumns(filter));
    } catch (e) {
      return Promise.reject(e);
    }
    this.deletes.push({ table, filter });
    const all = this.tables[table] ?? [];
    const kept = all.filter((r) => !matches(r, filter));
    this.tables[table] = kept;
    return Promise.resolve(all.length - kept.length);
  }

  async rpc(fn: string, args: Row): Promise<unknown> {
    if (this.failWith) throw this.failWith;
    this.rpcCalls.push({ fn, args });
    const handler = this.rpcs[fn];
    if (!handler) throw new Error(`function ${fn} does not exist`);
    return await handler(args, this);
  }

  private select(table: string, columns: string, filter: Filter): Row[] {
    if (this.failWith) throw this.failWith;
    this.queries.push(table);
    const wanted = columns.split(",").map((c) => c.trim());
    this.checkColumns(table, [...wanted, ...filterColumns(filter)]);
    return (this.tables[table] ?? []).filter((r) => matches(r, filter)).map((r) => {
      const out: Row = {};
      for (const c of wanted) {
        // The schema has the column but the fixture row does not: a fixture bug, not a null.
        if (!(c in r)) throw new Error(`fixture row of ${table} has no ${c}`);
        out[c] = r[c];
      }
      return out;
    });
  }

  private checkColumns(table: string, columns: string[]): void {
    const known = this.schema.get(table);
    if (!known) throw new Error(`relation public.${table} does not exist`);
    for (const c of columns) {
      if (!known.has(c)) throw new Error(`column ${table}.${c} does not exist`);
    }
  }
}

function filterColumns(f: Filter): string[] {
  return [...Object.keys(f.eq ?? {}), ...(f.in ? [f.in.column] : []), ...(f.isNull ?? [])];
}

function matches(r: Row, f: Filter): boolean {
  for (const [k, v] of Object.entries(f.eq ?? {})) if (r[k] !== v) return false;
  if (f.in && !f.in.values.includes(String(r[f.in.column]))) return false;
  for (const k of f.isNull ?? []) if (r[k] !== null && r[k] !== undefined) return false;
  return true;
}

export class FakeStorage implements Storage {
  readonly objects = new Map<string, Uint8Array>();
  readonly uploads: { bucket: string; path: string; contentType: string }[] = [];
  readonly downloads: string[] = [];

  constructor(initial: Record<string, Uint8Array> = {}) {
    for (const [k, v] of Object.entries(initial)) this.objects.set(k, v);
  }

  download(bucket: string, path: string): Promise<Uint8Array | null> {
    this.downloads.push(`${bucket}/${path}`);
    return Promise.resolve(this.objects.get(`${bucket}/${path}`) ?? null);
  }

  upload(
    bucket: string,
    path: string,
    bytes: Uint8Array,
    contentType: string,
  ): Promise<UploadResult> {
    this.uploads.push({ bucket, path, contentType });
    const key = `${bucket}/${path}`;
    if (this.objects.has(key)) return Promise.resolve("exists");
    this.objects.set(key, bytes);
    return Promise.resolve("created");
  }
}
