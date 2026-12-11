/**
 * CSV writing (reports and asset export) and asset-import parsing.
 *
 * Writing: UTF-8 with a byte-order mark (so Excel detects the encoding), comma, CRLF, RFC 4180
 * quoting. Text that starts with `=`, `+`, `-`, `@`, tab or carriage return is prefixed with `'`
 * so spreadsheet apps never evaluate it as a formula (CSV injection). Numbers are written as-is.
 *
 * Import parsing lives in csvImport.ts so pages that only write CSV don't load papaparse.
 */

export type CsvValue = string | number | boolean | null | undefined;
export type CsvColumn<Row> = { key: string; header?: string; value?: (row: Row) => CsvValue };

const FORMULA_START = /^[=+\-@\t\r]/;

export function csvCell(value: CsvValue): string {
  if (value === null || value === undefined) return '';
  if (typeof value === 'number' || typeof value === 'boolean') return String(value);
  const text = FORMULA_START.test(value) ? `'${value}` : value;
  return /[",\r\n]/.test(text) ? `"${text.replace(/"/g, '""')}"` : text;
}

export function toCsv<Row>(rows: readonly Row[], columns: readonly CsvColumn<Row>[]): string {
  const lines = [columns.map((c) => csvCell(c.header ?? c.key)).join(',')];
  for (const row of rows) {
    lines.push(
      columns
        .map((c) =>
          csvCell(c.value ? c.value(row) : ((row as Record<string, CsvValue>)[c.key] ?? null)),
        )
        .join(','),
    );
  }
  return `${lines.join('\r\n')}\r\n`;
}

export function csvBlob(csv: string): Blob {
  return new Blob(['\uFEFF', csv], { type: 'text/csv;charset=utf-8' });
}

/** `handover-assets-2026-12-11.csv` */
export function csvFileName(kind: string, date: Date = new Date()): string {
  return `handover-${kind}-${date.toISOString().slice(0, 10)}.csv`;
}
