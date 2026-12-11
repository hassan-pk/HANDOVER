// In-memory fakes of the Db and Storage interfaces for unit tests. Not used at runtime.

import type { Db, Filter, Row, Storage, UploadResult } from "./supabase.ts";

export class FakeDb implements Db {
  readonly updates: { table: string; values: Row; filter: Filter }[] = [];
  readonly queries: string[] = [];
  /** Set to make every call throw (simulates an outage). */
  failWith: Error | null = null;

  constructor(readonly tables: Record<string, Row[]>) {}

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
    if (this.failWith) return Promise.reject(this.failWith);
    this.updates.push({ table, values, filter });
    const rows = (this.tables[table] ?? []).filter((r) => matches(r, filter));
    for (const r of rows) Object.assign(r, values);
    return Promise.resolve(rows.length);
  }

  private select(table: string, columns: string, filter: Filter): Row[] {
    if (this.failWith) throw this.failWith;
    this.queries.push(table);
    const wanted = columns.split(",").map((c) => c.trim());
    return (this.tables[table] ?? []).filter((r) => matches(r, filter)).map((r) => {
      const out: Row = {};
      for (const c of wanted) {
        // A real PostgREST call fails on an unknown column; so does the fake.
        if (!(c in r)) throw new Error(`column ${table}.${c} does not exist`);
        out[c] = r[c];
      }
      return out;
    });
  }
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
