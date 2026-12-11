import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { getSupabase } from '../lib/supabase';
import { AppError, unwrap } from '../lib/errors';
import type {
  AnalyticsBucket,
  ExportAssetRow,
  ImportReport,
  ReportAssetRow,
  ReportDepartmentRow,
  ReportFilters,
  ReportHandoverRow,
  ReportMemberRow,
} from '../lib/database.types';
import type { ReportKind } from '../lib/reportFilters';
import type { ImportRow } from '../lib/csv';

/** PostgREST caps responses (Supabase default: 1000 rows), so table RPCs are read in pages. */
export const RPC_PAGE = 1000;
/** Safety stop for runaway loops; far above any organization's plan limit. */
const MAX_ROWS = 100_000;

type Ranged<T> = {
  range(from: number, to: number): PromiseLike<{ data: T[] | null; error: unknown }>;
};

/** Reads every row of a table-returning RPC, page by page. */
export async function fetchAllPages<T>(call: () => Ranged<T>): Promise<T[]> {
  const rows: T[] = [];
  for (let from = 0; from < MAX_ROWS; from += RPC_PAGE) {
    const { data, error } = await call().range(from, from + RPC_PAGE - 1);
    if (error) throw new AppError(error);
    const page = data ?? [];
    rows.push(...page);
    if (page.length < RPC_PAGE) break;
  }
  return rows;
}

export type ReportRowMap = {
  assets: ReportAssetRow;
  members: ReportMemberRow;
  departments: ReportDepartmentRow;
  handovers: ReportHandoverRow;
};

export function fetchReport<K extends ReportKind>(
  kind: K,
  orgId: string,
  filters: ReportFilters,
): Promise<ReportRowMap[K][]> {
  const supabase = getSupabase();
  const args = { p_organization_id: orgId, p_filters: filters };
  switch (kind) {
    case 'assets':
      return fetchAllPages(() => supabase.rpc('report_assets', args)) as Promise<ReportRowMap[K][]>;
    case 'members':
      return fetchAllPages(() => supabase.rpc('report_members', args)) as Promise<
        ReportRowMap[K][]
      >;
    case 'departments':
      return fetchAllPages(() => supabase.rpc('report_departments', args)) as Promise<
        ReportRowMap[K][]
      >;
    default:
      return fetchAllPages(() => supabase.rpc('report_handovers', args)) as Promise<
        ReportRowMap[K][]
      >;
  }
}

export function useReport<K extends ReportKind>(
  kind: K,
  orgId: string,
  filters: ReportFilters,
  enabled: boolean,
) {
  return useQuery({
    queryKey: ['reports', orgId, kind, filters] as const,
    enabled,
    placeholderData: keepPreviousData,
    queryFn: () => fetchReport(kind, orgId, filters),
  });
}

export function useAnalytics(
  orgId: string,
  range: { from: string; to: string; bucket: AnalyticsBucket },
  enabled = true,
) {
  return useQuery({
    queryKey: ['reports', orgId, 'analytics', range] as const,
    enabled,
    placeholderData: keepPreviousData,
    queryFn: async () =>
      unwrap(
        await getSupabase().rpc('analytics_overview', {
          p_organization_id: orgId,
          p_from: range.from,
          p_to: range.to,
          p_bucket: range.bucket,
        }),
      ),
  });
}

export function fetchAssetExport(
  orgId: string,
  includeArchived: boolean,
): Promise<ExportAssetRow[]> {
  return fetchAllPages(() =>
    getSupabase().rpc('export_assets', {
      p_organization_id: orgId,
      p_include_archived: includeArchived,
    }),
  );
}

export async function runImport(input: {
  orgId: string;
  rows: ImportRow[];
  dryRun: boolean;
  importId: string;
}): Promise<ImportReport> {
  return unwrap(
    await getSupabase().rpc('import_assets', {
      p_organization_id: input.orgId,
      p_rows: input.rows,
      p_dry_run: input.dryRun,
      p_import_id: input.importId,
    }),
  );
}

export function useImportAssets(orgId: string) {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (input: { rows: ImportRow[]; dryRun: boolean; importId: string }) =>
      runImport({ orgId, ...input }),
    onSuccess: (report) => {
      if (!report.dry_run && report.summary.created > 0) {
        void queryClient.invalidateQueries({ queryKey: ['assets', orgId] });
        void queryClient.invalidateQueries({ queryKey: ['handovers', orgId, 'summary'] });
      }
    },
  });
}
