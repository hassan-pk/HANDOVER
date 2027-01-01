/**
 * Asset-import CSV parsing (docs/api/import-export.md): the file is read as strict UTF-8, a BOM is
 * stripped, the header row is matched case-insensitively after trimming, unknown columns are
 * dropped and reported, and completely empty lines are skipped. Spreadsheet apps in many countries
 * separate columns with semicolons (the comma is their decimal sign), and some write tabs, so the
 * separator is read from the header row.
 */
import Papa from 'papaparse';

// ── Import ──────────────────────────────────────────────────────────────────

export const IMPORT_COLUMNS = [
  'asset_tag',
  'name',
  'category',
  'brand',
  'model',
  'serial_number',
  'description',
  'condition',
  'location',
  'department',
] as const;
export type ImportColumn = (typeof IMPORT_COLUMNS)[number];
export const REQUIRED_IMPORT_COLUMNS: readonly ImportColumn[] = ['name', 'category'];
export const IMPORT_MAX_ROWS = 1000;
export const IMPORT_MAX_BYTES = 5 * 1024 * 1024;

export type ImportRow = Partial<Record<ImportColumn, string>>;

export type ParsedImport = {
  rows: ImportRow[];
  /** 1-based line number in the file of each row (for messages). */
  lines: number[];
  /** Import columns found in the header, in file order. */
  columns: ImportColumn[];
  /** Header names that are not import columns and were dropped. */
  ignored: string[];
};

export type ParseResult = { ok: true; value: ParsedImport } | { ok: false; error: string };

/** "Serial Number", " serial-number " → "serial_number" */
export function normalizeHeader(header: string): string {
  return header
    .trim()
    .toLowerCase()
    .replace(/[\s-]+/g, '_');
}

/** Decodes bytes as UTF-8, refusing anything else (a Latin-1 file would corrupt names). */
export function decodeUtf8(bytes: ArrayBuffer): string | null {
  try {
    return new TextDecoder('utf-8', { fatal: true }).decode(bytes);
  } catch {
    return null;
  }
}

const DELIMITERS = [',', ';', '\t'] as const;

/** The separator that splits the header row into the most known columns; a comma when in doubt. */
export function detectDelimiter(source: string): (typeof DELIMITERS)[number] {
  const header =
    source.split(/\r\n|\n|\r/).find((line) => line.replace(/[,;\t]/g, '').trim()) ?? '';
  const known = (delimiter: string) =>
    (Papa.parse<string[]>(header, { delimiter }).data[0] ?? []).filter((cell) =>
      (IMPORT_COLUMNS as readonly string[]).includes(normalizeHeader(cell)),
    ).length;
  const scores = DELIMITERS.map(known);
  return DELIMITERS[scores.indexOf(Math.max(...scores))] ?? ',';
}

export function parseImportCsv(text: string): ParseResult {
  const source = text.replace(/^\uFEFF/, '');
  const parsed = Papa.parse<string[]>(source, {
    skipEmptyLines: false,
    delimiter: detectDelimiter(source),
  });
  const fatal = parsed.errors.find((e) => e.type === 'Quotes');
  if (fatal) {
    const line = (fatal.row ?? 0) + 1;
    return {
      ok: false,
      error: `Line ${line}: a quoted value is never closed. Check the quotes in the file.`,
    };
  }
  const data = parsed.data;
  const headerIndex = data.findIndex((r) => r.some((c) => c.trim() !== ''));
  if (headerIndex < 0) return { ok: false, error: 'The file is empty.' };
  const header = data[headerIndex] ?? [];

  const columnAt: (ImportColumn | null)[] = [];
  const columns: ImportColumn[] = [];
  const ignored: string[] = [];
  for (const raw of header) {
    const key = normalizeHeader(raw);
    if ((IMPORT_COLUMNS as readonly string[]).includes(key)) {
      const col = key as ImportColumn;
      if (columns.includes(col)) {
        return { ok: false, error: `The column “${col}” appears more than once in the header.` };
      }
      columns.push(col);
      columnAt.push(col);
    } else {
      columnAt.push(null);
      if (raw.trim()) ignored.push(raw.trim());
    }
  }
  const missing = REQUIRED_IMPORT_COLUMNS.filter((c) => !columns.includes(c));
  if (missing.length > 0) {
    return {
      ok: false,
      error: `The header row needs the column${missing.length > 1 ? 's' : ''} ${missing
        .map((m) => `“${m}”`)
        .join(' and ')}.`,
    };
  }

  const rows: ImportRow[] = [];
  const lines: number[] = [];
  for (let i = headerIndex + 1; i < data.length; i++) {
    const cells = data[i] ?? [];
    if (cells.every((c) => c.trim() === '')) continue; // completely empty line
    const row: ImportRow = {};
    cells.forEach((cell, index) => {
      const col = columnAt[index];
      const value = cell.trim();
      if (col && value) row[col] = value;
    });
    rows.push(row);
    lines.push(i + 1);
  }
  if (rows.length === 0) return { ok: false, error: 'The file has a header row but no data rows.' };
  if (rows.length > IMPORT_MAX_ROWS) {
    return {
      ok: false,
      error: `The file has ${rows.length} rows. Import at most ${IMPORT_MAX_ROWS} at a time — split the file.`,
    };
  }
  return { ok: true, value: { rows, lines, columns, ignored } };
}
