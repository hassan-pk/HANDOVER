import { describe, expect, it } from 'vitest';
import { A4_3X8, computeSheetLayout, mmToPx, paginateLabels, qrSizeFor } from './labels';

describe('computeSheetLayout', () => {
  it('lays out A4 3 × 8 labels of 70 × 37 mm inside the page', () => {
    const layout = computeSheetLayout(A4_3X8);
    expect(layout.perPage).toBe(24);
    expect(layout.labelWidth).toBe(70);
    expect(layout.labelHeight).toBe(37);
    expect(layout.boxes[0]).toEqual({
      index: 0,
      row: 0,
      column: 0,
      x: 0,
      y: 0.5,
      width: 70,
      height: 37,
    });
    expect(layout.boxes[2]).toMatchObject({ row: 0, column: 2, x: 140 });
    const last = layout.boxes[23]!;
    expect(last).toMatchObject({ row: 7, column: 2, x: 140, y: 259.5 });
    expect(last.x + last.width).toBeLessThanOrEqual(210);
    expect(last.y + last.height).toBeLessThanOrEqual(297);
  });

  it('derives the label size from margins and gaps when none is given', () => {
    const layout = computeSheetLayout({
      pageWidth: 210,
      pageHeight: 297,
      columns: 2,
      rows: 4,
      marginTop: 10,
      marginLeft: 5,
      gapX: 10,
      gapY: 5,
    });
    expect(layout.labelWidth).toBe(95); // (210 - 10 - 10) / 2
    expect(layout.labelHeight).toBe(65.5); // (297 - 20 - 15) / 4
    expect(layout.boxes[1]).toMatchObject({ x: 110, y: 10 });
    expect(layout.boxes[2]).toMatchObject({ x: 5, y: 80.5 });
  });

  it('rejects impossible sheets', () => {
    expect(() => computeSheetLayout({ ...A4_3X8, columns: 0 })).toThrow();
    expect(() => computeSheetLayout({ ...A4_3X8, labelWidth: 80 })).toThrow(/fit/);
    expect(() => computeSheetLayout({ ...A4_3X8, labelWidth: undefined, marginLeft: 120 })).toThrow(
      /room/,
    );
  });
});

describe('paginateLabels', () => {
  it('fills pages and pads the last one', () => {
    const pages = paginateLabels(['a', 'b', 'c', 'd', 'e'], 2);
    expect(pages).toEqual([
      ['a', 'b'],
      ['c', 'd'],
      ['e', null],
    ]);
  });

  it('skips used positions on the first sheet only', () => {
    const pages = paginateLabels(['a', 'b', 'c'], 3, 2);
    expect(pages).toEqual([
      [null, null, 'a'],
      ['b', 'c', null],
    ]);
  });

  it('clamps skip and handles empty input', () => {
    expect(paginateLabels(['a'], 3, 99)).toEqual([[null, null, 'a']]);
    expect(paginateLabels(['a'], 3, -4)).toEqual([['a', null, null]]);
    expect(paginateLabels([], 24)).toEqual([]);
    expect(() => paginateLabels(['a'], 0)).toThrow();
  });
});

describe('sizes', () => {
  it('sizes the QR to the label height minus padding', () => {
    expect(qrSizeFor(70, 37)).toBe(31);
    expect(qrSizeFor(40, 37)).toBe(18); // capped by width
  });

  it('converts millimetres to pixels', () => {
    expect(mmToPx(25.4, 300)).toBe(300);
    expect(mmToPx(70)).toBe(827);
  });
});
