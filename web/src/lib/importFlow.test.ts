import { describe, expect, it } from 'vitest';
import { canConfirm, importReducer, INITIAL_IMPORT_STATE, type ImportState } from './importFlow';
import type { ImportReport } from './database.types';
import type { ParsedImport } from './csvImport';

const parsed: ParsedImport = {
  rows: [{ name: 'A', category: 'B' }],
  lines: [2],
  columns: ['name', 'category'],
  ignored: [],
};

function report(overrides: Partial<ImportReport['summary']> = {}, dry = true): ImportReport {
  return {
    dry_run: dry,
    import_id: 'imp-1',
    summary: {
      total: 1,
      valid: 1,
      invalid: 0,
      created: 0,
      skipped_duplicates: 0,
      plan_limit_exceeded: false,
      slots_available: 10,
      ...overrides,
    },
    rows: [{ index: 0, status: 'valid', errors: [] }],
  };
}

function run(...actions: Parameters<typeof importReducer>[1][]): ImportState {
  return actions.reduce(importReducer, INITIAL_IMPORT_STATE);
}

describe('import flow', () => {
  it('goes parsed → checking → checked → importing → done, keeping the import id', () => {
    const checked = run(
      { type: 'parsed', fileName: 'a.csv', parsed, importId: 'imp-1' },
      { type: 'check' },
      { type: 'checked', report: report() },
    );
    expect(checked.step).toBe('checked');
    const importing = importReducer(checked, { type: 'confirm' });
    expect(importing).toMatchObject({ step: 'importing', importId: 'imp-1' });
    const done = importReducer(importing, {
      type: 'imported',
      report: report({ valid: 0, created: 1 }, false),
    });
    expect(done).toMatchObject({ step: 'done', fileName: 'a.csv' });
  });

  it('does not confirm when rows are invalid or the plan is full', () => {
    expect(canConfirm(report({ invalid: 1 }))).toBe(false);
    expect(canConfirm(report({ plan_limit_exceeded: true }))).toBe(false);
    expect(canConfirm(report({ valid: 0, skipped_duplicates: 1 }))).toBe(false);
    const checked = run(
      { type: 'parsed', fileName: 'a.csv', parsed, importId: 'imp-1' },
      { type: 'check' },
      { type: 'checked', report: report({ invalid: 1 }) },
    );
    expect(importReducer(checked, { type: 'confirm' })).toBe(checked);
  });

  it('returns to the report when the real import finds invalid rows', () => {
    const importing = run(
      { type: 'parsed', fileName: 'a.csv', parsed, importId: 'imp-1' },
      { type: 'check' },
      { type: 'checked', report: report() },
      { type: 'confirm' },
    );
    const back = importReducer(importing, {
      type: 'imported',
      report: report({ invalid: 1 }, false),
    });
    expect(back.step).toBe('checked');
  });

  it('keeps the import id after a failure so a retry is idempotent', () => {
    const failed = run(
      { type: 'parsed', fileName: 'a.csv', parsed, importId: 'imp-1' },
      { type: 'check' },
      { type: 'checked', report: report() },
      { type: 'confirm' },
      { type: 'failed', error: new Error('timeout') },
    );
    expect(failed).toMatchObject({ step: 'error', importId: 'imp-1' });
    expect(importReducer(failed, { type: 'check' })).toMatchObject({
      step: 'checking',
      importId: 'imp-1',
    });
  });

  it('shows parse errors and resets', () => {
    const s = run({ type: 'parseFailed', error: 'bad' });
    expect(s).toEqual({ step: 'idle', parseError: 'bad' });
    expect(importReducer(s, { type: 'reset' })).toEqual(INITIAL_IMPORT_STATE);
  });

  it('ignores out-of-order actions', () => {
    expect(importReducer(INITIAL_IMPORT_STATE, { type: 'confirm' })).toBe(INITIAL_IMPORT_STATE);
    expect(importReducer(INITIAL_IMPORT_STATE, { type: 'checked', report: report() })).toBe(
      INITIAL_IMPORT_STATE,
    );
  });
});
