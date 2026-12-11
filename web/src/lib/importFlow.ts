import type { ImportReport } from './database.types';
import type { ParsedImport } from './csvImport';

/**
 * States of the CSV import page (import-export.md §Flow):
 * idle → parsed → checking → checked → importing → done, with `error` reachable from the steps
 * that talk to the server. A new file always starts a new import id; re-checking the same file
 * keeps it, so a confirm after a timeout never creates assets twice.
 */
export type ImportState =
  | { step: 'idle'; parseError?: string }
  | { step: 'parsed'; fileName: string; parsed: ParsedImport; importId: string }
  | { step: 'checking'; fileName: string; parsed: ParsedImport; importId: string }
  | {
      step: 'checked';
      fileName: string;
      parsed: ParsedImport;
      importId: string;
      report: ImportReport;
    }
  | {
      step: 'importing';
      fileName: string;
      parsed: ParsedImport;
      importId: string;
      report: ImportReport;
    }
  | { step: 'done'; fileName: string; report: ImportReport }
  | {
      step: 'error';
      fileName: string;
      parsed: ParsedImport;
      importId: string;
      error: unknown;
      report?: ImportReport;
    };

export type ImportAction =
  | { type: 'parseFailed'; error: string }
  | { type: 'parsed'; fileName: string; parsed: ParsedImport; importId: string }
  | { type: 'check' }
  | { type: 'checked'; report: ImportReport }
  | { type: 'confirm' }
  | { type: 'imported'; report: ImportReport }
  | { type: 'failed'; error: unknown }
  | { type: 'reset' };

export const INITIAL_IMPORT_STATE: ImportState = { step: 'idle' };

export function importReducer(state: ImportState, action: ImportAction): ImportState {
  switch (action.type) {
    case 'reset':
      return INITIAL_IMPORT_STATE;
    case 'parseFailed':
      return { step: 'idle', parseError: action.error };
    case 'parsed':
      return {
        step: 'parsed',
        fileName: action.fileName,
        parsed: action.parsed,
        importId: action.importId,
      };
    case 'check':
      if (state.step === 'parsed' || state.step === 'checked' || state.step === 'error') {
        return {
          step: 'checking',
          fileName: state.fileName,
          parsed: state.parsed,
          importId: state.importId,
        };
      }
      return state;
    case 'checked':
      if (state.step !== 'checking') return state;
      return { ...state, step: 'checked', report: action.report };
    case 'confirm':
      if (state.step !== 'checked' || !canConfirm(state.report)) return state;
      return { ...state, step: 'importing' };
    case 'imported':
      if (state.step !== 'importing') return state;
      // An all-or-nothing import that found invalid rows comes back as a report with nothing created.
      if (action.report.summary.invalid > 0) {
        return { ...state, step: 'checked', report: action.report };
      }
      return { step: 'done', fileName: state.fileName, report: action.report };
    case 'failed':
      if (state.step !== 'checking' && state.step !== 'importing') return state;
      return {
        step: 'error',
        fileName: state.fileName,
        parsed: state.parsed,
        importId: state.importId,
        error: action.error,
        ...(state.step === 'importing' ? { report: state.report } : {}),
      };
  }
}

/** Confirm is offered only when every row is valid (or already created) and the plan has room. */
export function canConfirm(report: ImportReport): boolean {
  return (
    report.summary.invalid === 0 && !report.summary.plan_limit_exceeded && report.summary.valid > 0
  );
}
