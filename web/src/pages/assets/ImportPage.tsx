import { useReducer, useRef, useState } from 'react';
import { Link } from 'react-router';
import { useOrg } from '../../org/OrgContext';
import { fetchAssetExport, runImport } from '../../data/reports';
import { useQueryClient } from '@tanstack/react-query';
import { csvBlob, csvFileName, toCsv } from '../../lib/csv';
import {
  decodeUtf8,
  IMPORT_COLUMNS,
  IMPORT_MAX_BYTES,
  IMPORT_MAX_ROWS,
  parseImportCsv,
  type ParsedImport,
} from '../../lib/csvImport';
import { canConfirm, importReducer, INITIAL_IMPORT_STATE } from '../../lib/importFlow';
import { EXPORT_COLUMNS } from '../../lib/reportFilters';
import { downloadBlob } from '../../lib/qr';
import type { ImportReport } from '../../lib/database.types';
import { Card, PageHeader } from '../../components/Card';
import { Alert, ErrorAlert } from '../../components/Alert';
import { Badge } from '../../components/Badge';
import { Button } from '../../components/Button';
import { buttonClasses } from '../../components/buttonStyles';
import { CheckboxField } from '../../components/Field';
import { Icon } from '../../components/Icon';
import { Table, TD, TH } from '../../components/Table';

export default function ImportPage() {
  const { current } = useOrg();
  return <ImportFlow key={current.organization.id} />;
}

const TEMPLATE =
  'asset_tag,name,category,brand,model,serial_number,condition,location,department,description\r\n' +
  'LAP-0001,Dell XPS 13,Laptop,Dell,9340,SN-48213,good,,,"16 GB, 512 GB SSD"\r\n';

function ImportFlow() {
  const { current } = useOrg();
  const orgId = current.organization.id;
  const queryClient = useQueryClient();
  const [state, dispatch] = useReducer(importReducer, INITIAL_IMPORT_STATE);
  const inputRef = useRef<HTMLInputElement>(null);

  async function onFile(file: File) {
    if (file.size > IMPORT_MAX_BYTES) {
      dispatch({
        type: 'parseFailed',
        error: 'The file is larger than 5 MB. Split it into smaller files.',
      });
      return;
    }
    const text = decodeUtf8(await file.arrayBuffer());
    if (text === null) {
      dispatch({
        type: 'parseFailed',
        error: 'The file isn’t UTF-8 text. In your spreadsheet app, save it as “CSV UTF-8”.',
      });
      return;
    }
    const result = parseImportCsv(text);
    if (!result.ok) {
      dispatch({ type: 'parseFailed', error: result.error });
      return;
    }
    // A new file is a new import: a fresh id keeps row indexes from colliding with an earlier run.
    dispatch({
      type: 'parsed',
      fileName: file.name,
      parsed: result.value,
      importId: crypto.randomUUID(),
    });
  }

  async function check(parsed: ParsedImport, importId: string) {
    dispatch({ type: 'check' });
    try {
      const report = await runImport({ orgId, rows: parsed.rows, dryRun: true, importId });
      dispatch({ type: 'checked', report });
    } catch (error) {
      dispatch({ type: 'failed', error });
    }
  }

  async function confirm(parsed: ParsedImport, importId: string) {
    dispatch({ type: 'confirm' });
    try {
      const report = await runImport({ orgId, rows: parsed.rows, dryRun: false, importId });
      dispatch({ type: 'imported', report });
      if (report.summary.created > 0) {
        void queryClient.invalidateQueries({ queryKey: ['assets', orgId] });
        void queryClient.invalidateQueries({ queryKey: ['handovers', orgId, 'summary'] });
      }
    } catch (error) {
      dispatch({ type: 'failed', error });
    }
  }

  function chooseAnother() {
    dispatch({ type: 'reset' });
    if (inputRef.current) inputRef.current.value = '';
  }

  return (
    <>
      <PageHeader
        back={
          <Link
            to="/assets"
            className="inline-flex items-center gap-1 text-sm font-medium text-brand-700 hover:underline"
          >
            <Icon name="chevronLeft" className="size-4" />
            Assets
          </Link>
        }
        title="Import and export assets"
        description="Add many assets at once from a CSV file. Nothing is created until you confirm."
      />
      <div className="grid gap-6 lg:grid-cols-[minmax(0,1fr)_20rem]">
        <div className="min-w-0 space-y-6">
          <Card title="1. Choose a CSV file">
            <div className="space-y-4">
              <input
                ref={inputRef}
                type="file"
                accept=".csv,text/csv"
                aria-label="CSV file"
                disabled={state.step === 'checking' || state.step === 'importing'}
                onChange={(e) => {
                  const file = e.target.files?.[0];
                  if (file) void onFile(file);
                }}
                className="block w-full text-sm text-ink file:mr-3 file:rounded-lg file:border file:border-outline file:bg-surface file:px-3 file:py-2 file:text-sm file:font-medium file:text-ink hover:file:bg-surface-variant"
              />
              {state.step === 'idle' && state.parseError && (
                <Alert tone="error" title="This file can’t be imported">
                  {state.parseError}
                </Alert>
              )}
              {'parsed' in state && (
                <ParsedSummary fileName={state.fileName} parsed={state.parsed} />
              )}
            </div>
          </Card>

          {(state.step === 'parsed' || state.step === 'checking' || state.step === 'error') && (
            <Card title="2. Check the rows">
              <p className="mb-4 text-sm text-ink-muted">
                Handover checks every row — names, tags, locations, departments and your plan’s
                limit — without saving anything.
              </p>
              {state.step === 'error' && (
                <div className="mb-4">
                  <ErrorAlert error={state.error} />
                </div>
              )}
              <Button
                onClick={() => void check(state.parsed, state.importId)}
                loading={state.step === 'checking'}
              >
                {state.step === 'error' ? 'Check again' : 'Check rows'}
              </Button>
            </Card>
          )}

          {(state.step === 'checked' || state.step === 'importing') && (
            <Card
              title="3. Review and import"
              actions={
                <Button variant="ghost" size="sm" onClick={chooseAnother}>
                  Choose another file
                </Button>
              }
            >
              <ReportView report={state.report} parsed={state.parsed} />
              <div className="mt-5 flex flex-wrap gap-2">
                <Button
                  onClick={() => void confirm(state.parsed, state.importId)}
                  loading={state.step === 'importing'}
                  disabled={!canConfirm(state.report)}
                >
                  {canConfirm(state.report)
                    ? `Import ${state.report.summary.valid} asset${state.report.summary.valid === 1 ? '' : 's'}`
                    : 'Import'}
                </Button>
                <Button
                  variant="secondary"
                  disabled={state.step === 'importing'}
                  onClick={() => void check(state.parsed, state.importId)}
                >
                  Check again
                </Button>
              </div>
            </Card>
          )}

          {state.step === 'done' && (
            <Card title="Import complete">
              <Alert tone="success" title={`${state.report.summary.created} assets created`}>
                {state.report.summary.skipped_duplicates > 0 &&
                  `${state.report.summary.skipped_duplicates} rows had already been imported and were skipped. `}
                Each new asset has a “created” entry in its history.
              </Alert>
              <div className="mt-4 flex flex-wrap gap-2">
                <Link to="/assets?sort=created_at&dir=desc" className={buttonClasses('primary')}>
                  View new assets
                </Link>
                <Button variant="secondary" onClick={chooseAnother}>
                  Import another file
                </Button>
              </div>
            </Card>
          )}
        </div>

        <div className="space-y-6">
          <Card title="File format">
            <ul className="list-disc space-y-1.5 pl-5 text-sm text-ink-muted">
              <li>UTF-8 CSV with a header row, comma-separated.</li>
              <li>
                <span className="text-ink">name</span> and{' '}
                <span className="text-ink">category</span> are required.
              </li>
              <li>
                Optional:{' '}
                {IMPORT_COLUMNS.filter((c) => c !== 'name' && c !== 'category').join(', ')}.
              </li>
              <li>Location and department are names that already exist.</li>
              <li>Blank tags are generated (AST-0001, …).</li>
              <li>At most {IMPORT_MAX_ROWS} rows per file. Other columns are ignored.</li>
            </ul>
            <Button
              variant="secondary"
              className="mt-4 w-full"
              onClick={() => downloadBlob(csvBlob(TEMPLATE), 'handover-import-template.csv')}
            >
              <Icon name="download" className="size-4" />
              Download template
            </Button>
          </Card>
          <ExportCard />
        </div>
      </div>
    </>
  );
}

function ParsedSummary({ fileName, parsed }: { fileName: string; parsed: ParsedImport }) {
  return (
    <div className="space-y-3 text-sm">
      <p className="text-ink">
        <span className="font-medium">{fileName}</span>: {parsed.rows.length} row
        {parsed.rows.length === 1 ? '' : 's'} with columns{' '}
        <span className="inline-flex flex-wrap gap-1 align-middle">
          {parsed.columns.map((c) => (
            <Badge key={c} tone="info">
              {c}
            </Badge>
          ))}
        </span>
      </p>
      {parsed.ignored.length > 0 && (
        <Alert tone="warning" title="Some columns will be ignored">
          {parsed.ignored.map((c) => `“${c}”`).join(', ')}{' '}
          {parsed.ignored.length === 1 ? 'isn’t an import column' : 'aren’t import columns'}. Check
          for typos if you expected them to be imported.
        </Alert>
      )}
    </div>
  );
}

function ReportView({ report, parsed }: { report: ImportReport; parsed: ParsedImport }) {
  const s = report.summary;
  const invalid = report.rows.filter((r) => r.status === 'invalid');
  return (
    <div className="space-y-4">
      <dl className="grid grid-cols-2 gap-3 sm:grid-cols-4">
        {[
          ['Rows', s.total],
          ['Ready', s.valid],
          ['With errors', s.invalid],
          ['Already imported', s.skipped_duplicates],
        ].map(([label, value]) => (
          <div key={label} className="rounded-lg bg-surface-variant/60 p-3">
            <dt className="text-xs text-ink-muted">{label}</dt>
            <dd className="text-xl font-semibold text-ink tabular-nums">{value}</dd>
          </div>
        ))}
      </dl>
      {s.plan_limit_exceeded && (
        <Alert tone="error" title="Your plan doesn’t have room for all of these">
          {s.slots_available === null
            ? 'Archive assets you no longer track or upgrade your plan in the app.'
            : `You can add ${s.slots_available} more asset${s.slots_available === 1 ? '' : 's'}. Remove rows, archive assets you no longer track, or upgrade your plan in the app.`}
        </Alert>
      )}
      {s.invalid > 0 ? (
        <Alert tone="error" title="Fix these rows, then choose the file again">
          The import is all-or-nothing: nothing is created while any row has an error.
        </Alert>
      ) : (
        !s.plan_limit_exceeded &&
        s.valid > 0 && (
          <Alert tone="success" title="Every row is ready">
            {s.slots_available !== null && `${s.slots_available} slots available on your plan. `}
            Confirm to create the assets.
          </Alert>
        )
      )}
      {s.valid === 0 && s.invalid === 0 && s.skipped_duplicates > 0 && (
        <Alert tone="info">This file was already imported. Nothing new to create.</Alert>
      )}
      {invalid.length > 0 && (
        <div className="rounded-lg border border-outline-variant">
          <Table
            caption="Rows with errors"
            minWidth="36rem"
            head={
              <>
                <th scope="col" className={TH}>
                  Row
                </th>
                <th scope="col" className={TH}>
                  Asset
                </th>
                <th scope="col" className={TH}>
                  Problems
                </th>
              </>
            }
          >
            {invalid.map((r) => {
              const row = parsed.rows[r.index];
              return (
                <tr key={r.index} className="align-top">
                  <td className={`${TD} tabular-nums text-ink-muted`}>
                    {parsed.lines[r.index] ?? r.index + 2}
                  </td>
                  <td className={TD}>
                    <span className="text-ink">
                      {row?.name ?? <em className="text-ink-muted">no name</em>}
                    </span>
                    {row?.asset_tag && (
                      <p className="font-mono text-xs text-ink-muted">{row.asset_tag}</p>
                    )}
                  </td>
                  <td className={TD}>
                    <ul className="space-y-1">
                      {r.errors.map((e, i) => (
                        <li key={i} className="text-error-700">
                          {e.field && <span className="font-mono text-xs">{e.field}: </span>}
                          {e.message}
                        </li>
                      ))}
                    </ul>
                  </td>
                </tr>
              );
            })}
          </Table>
        </div>
      )}
    </div>
  );
}

function ExportCard() {
  const { current } = useOrg();
  const [includeArchived, setIncludeArchived] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<unknown>(null);

  async function exportCsv() {
    setBusy(true);
    setError(null);
    try {
      const rows = await fetchAssetExport(current.organization.id, includeArchived);
      downloadBlob(
        csvBlob(
          toCsv(
            rows,
            EXPORT_COLUMNS.map((key) => ({ key })),
          ),
        ),
        csvFileName('assets'),
      );
    } catch (e) {
      setError(e);
    } finally {
      setBusy(false);
    }
  }

  return (
    <Card title="Export">
      <p className="mb-3 text-sm text-ink-muted">
        All assets as CSV, with location and department names. QR tokens are never exported.
      </p>
      {error != null && (
        <div className="mb-3">
          <ErrorAlert error={error} />
        </div>
      )}
      <CheckboxField
        label="Include archived assets"
        checked={includeArchived}
        onChange={(e) => setIncludeArchived(e.target.checked)}
      />
      <Button
        variant="secondary"
        className="mt-4 w-full"
        loading={busy}
        onClick={() => void exportCsv()}
      >
        <Icon name="download" className="size-4" />
        Export CSV
      </Button>
    </Card>
  );
}
