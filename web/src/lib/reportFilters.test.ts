import { describe, expect, it } from 'vitest';
import {
  buildReportFilters,
  EMPTY_REPORT_FILTERS,
  REPORT_FILTER_KEYS,
  reportFiltersFromSearchParams,
  reportFiltersToSearchParams,
  validateReportFilters,
} from './reportFilters';

const all = {
  from: '2026-11-01',
  to: '2026-11-30',
  department_id: 'd',
  location_id: 'l',
  category: ' Laptop ',
  status: 'completed',
  type: 'issue' as const,
  include_archived: true,
};

describe('report filters', () => {
  it('only sends keys each report supports', () => {
    expect(Object.keys(buildReportFilters('handovers', all)).sort()).toEqual(
      [...REPORT_FILTER_KEYS.handovers].sort(),
    );
    expect(buildReportFilters('departments', all)).toEqual({
      from: '2026-11-01',
      to: '2026-11-30',
      department_id: 'd',
    });
    expect(buildReportFilters('members', { ...all, status: 'active' })).toEqual({
      from: '2026-11-01',
      to: '2026-11-30',
      department_id: 'd',
      status: 'active',
    });
    expect(buildReportFilters('assets', all)).toMatchObject({
      category: 'Laptop',
      include_archived: true,
    });
  });

  it('omits unset values', () => {
    expect(buildReportFilters('assets', EMPTY_REPORT_FILTERS)).toEqual({});
  });

  it('validates ranges, categories and statuses per report', () => {
    expect(validateReportFilters('handovers', all)).toEqual({});
    expect(validateReportFilters('assets', { ...all, status: 'available' })).toEqual({});
    expect(validateReportFilters('assets', { ...all, status: 'completed' }).status).toBeDefined();
    expect(validateReportFilters('members', { ...all, from: '2026-12-01' }).range).toMatch(
      /before/,
    );
    expect(
      validateReportFilters('assets', { ...all, status: '', category: 'x'.repeat(61) }).category,
    ).toBeDefined();
    expect(
      validateReportFilters('assets', { ...all, status: '', from: '2026-02-30' }).range,
    ).toBeDefined();
  });

  it('round-trips through the URL', () => {
    const values = { ...all, category: 'Laptop' };
    expect(reportFiltersFromSearchParams(reportFiltersToSearchParams(values))).toEqual(values);
  });
});

describe('report CSV columns', () => {
  it('matches the documented column order', async () => {
    const { REPORT_COLUMNS, EXPORT_COLUMNS } = await import('./reportFilters');
    expect(REPORT_COLUMNS.departments.join(',')).toBe(
      'department_id,department,archived_at,members,assets_held,handovers_in_range,open_discrepancies',
    );
    expect(REPORT_COLUMNS.handovers[0]).toBe('handover_id');
    expect(REPORT_COLUMNS.assets).toHaveLength(23);
    expect(REPORT_COLUMNS.members).toHaveLength(16);
    expect(EXPORT_COLUMNS.join(',')).toBe(
      'id,asset_tag,name,category,brand,model,serial_number,description,condition,status,location,department,created_at,updated_at,archived_at',
    );
  });
});
