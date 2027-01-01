/**
 * Small runtime checks for JSON the server sends. A wrong or missing value stops with the place it
 * was found at, instead of travelling through the pages as `undefined`.
 *
 * `object` also translates names: `companyId` is read from `company_id`.
 */
import { AppError } from './errors';

export type Decoder<T> = (value: unknown, path: string) => T;

/** Shown as "BAD_RESPONSE" (lib/errors); `where` is for the log and for tests. */
export class BadResponse extends AppError {
  readonly where: string;

  constructor(where: string) {
    super({ code: 'BAD_RESPONSE', message: where });
    this.name = 'BadResponse';
    this.where = where;
  }
}

function describe(value: unknown): string {
  if (value === undefined) return 'nothing';
  if (value === null) return 'null';
  if (Array.isArray(value)) return 'a list';
  // The value itself stays out: it may be someone's personal data.
  return typeof value;
}

function fail(path: string, wanted: string, value: unknown): never {
  throw new BadResponse(`${path || 'answer'}: expected ${wanted}, got ${describe(value)}`);
}

export const text: Decoder<string> = (value, path) =>
  typeof value === 'string' ? value : fail(path, 'text', value);

export const count: Decoder<number> = (value, path) =>
  typeof value === 'number' && Number.isFinite(value) ? value : fail(path, 'a number', value);

export const flag: Decoder<boolean> = (value, path) =>
  typeof value === 'boolean' ? value : fail(path, 'true or false', value);

/** YYYY-MM-DD */
export const day: Decoder<string> = (value, path) =>
  typeof value === 'string' && /^\d{4}-\d{2}-\d{2}$/.test(value)
    ? value
    : fail(path, 'a date', value);

export const time: Decoder<string> = (value, path) =>
  typeof value === 'string' && !Number.isNaN(Date.parse(value))
    ? value
    : fail(path, 'a time', value);

/** A PNG data URL. Anything else could make the browser load a picture from elsewhere. */
export const png: Decoder<string> = (value, path) =>
  typeof value === 'string' && /^data:image\/png;base64,[A-Za-z0-9+/=]+$/.test(value)
    ? value
    : fail(path, 'a PNG data URL', value);

export function oneOf<const T extends string>(...allowed: readonly T[]): Decoder<T> {
  return (value, path) =>
    (allowed as readonly unknown[]).includes(value)
      ? (value as T)
      : fail(path, allowed.join(' | '), value);
}

export function nullable<T>(decode: Decoder<T>): Decoder<T | null> {
  return (value, path) => (value === null ? null : decode(value, path));
}

/** For a field the server leaves out on purpose, e.g. because the caller's role may not see it. */
export function optional<T>(decode: Decoder<T>): Decoder<T | undefined> {
  return (value, path) => (value === undefined ? undefined : decode(value, path));
}

export function listOf<T>(decode: Decoder<T>): Decoder<T[]> {
  return (value, path) =>
    Array.isArray(value)
      ? value.map((item, i) => decode(item, `${path}[${i}]`))
      : fail(path, 'a list', value);
}

export function object<T extends object>(fields: {
  [K in keyof T]-?: Decoder<T[K]>;
}): Decoder<T> {
  const entries = Object.entries<Decoder<unknown>>(fields);
  return (value, path) => {
    if (typeof value !== 'object' || value === null || Array.isArray(value)) {
      return fail(path, 'an object', value);
    }
    const source = value as Record<string, unknown>;
    const result: Record<string, unknown> = {};
    for (const [key, decode] of entries) {
      const name = snakeCase(key);
      const decoded = decode(source[name], path ? `${path}.${name}` : name);
      if (decoded !== undefined) result[key] = decoded;
    }
    return result as T;
  };
}

/** `companyId` → `company_id`; digits stay where they are, as in `handovers30d`. */
export function snakeCase(key: string): string {
  return key.replace(/[A-Z]/g, (part) => `_${part.toLowerCase()}`);
}

/** The payload of an RPC: snake_case names; what is undefined is left out, so it stays unchanged. */
export function toPayload(values: object): Record<string, unknown> {
  return Object.fromEntries(
    Object.entries(values)
      .filter(([, value]) => value !== undefined)
      .map(([key, value]) => [snakeCase(key), value]),
  );
}
