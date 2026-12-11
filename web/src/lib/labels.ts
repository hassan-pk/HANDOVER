/**
 * Label sheet geometry, in millimetres. The default is an A4 sheet of 3 × 8 labels of
 * 70 × 37 mm (a common stock size, e.g. Avery 3474 / L7161-compatible variants), with the
 * vertical slack split evenly between the top and bottom margins.
 */

export type SheetSpec = {
  pageWidth: number;
  pageHeight: number;
  columns: number;
  rows: number;
  marginTop: number;
  marginLeft: number;
  /** Horizontal gap between labels. */
  gapX: number;
  /** Vertical gap between labels. */
  gapY: number;
  /** Optional fixed label size; derived from the page when omitted. */
  labelWidth?: number;
  labelHeight?: number;
};

export const A4_3X8: SheetSpec = {
  pageWidth: 210,
  pageHeight: 297,
  columns: 3,
  rows: 8,
  marginTop: 0.5,
  marginLeft: 0,
  gapX: 0,
  gapY: 0,
  labelWidth: 70,
  labelHeight: 37,
};

export type LabelBox = {
  /** Position within the sheet, 0-based. */
  index: number;
  row: number;
  column: number;
  x: number;
  y: number;
  width: number;
  height: number;
};

export type SheetLayout = {
  labelWidth: number;
  labelHeight: number;
  perPage: number;
  boxes: LabelBox[];
};

const round = (n: number) => Math.round(n * 1000) / 1000;

export function computeSheetLayout(spec: SheetSpec): SheetLayout {
  const { columns, rows } = spec;
  if (columns < 1 || rows < 1) throw new Error('A sheet needs at least one row and one column.');

  const labelWidth =
    spec.labelWidth ?? (spec.pageWidth - 2 * spec.marginLeft - (columns - 1) * spec.gapX) / columns;
  const labelHeight =
    spec.labelHeight ?? (spec.pageHeight - 2 * spec.marginTop - (rows - 1) * spec.gapY) / rows;

  if (labelWidth <= 0 || labelHeight <= 0)
    throw new Error('Margins and gaps leave no room for labels.');

  const usedWidth = spec.marginLeft + columns * labelWidth + (columns - 1) * spec.gapX;
  const usedHeight = spec.marginTop + rows * labelHeight + (rows - 1) * spec.gapY;
  if (usedWidth > spec.pageWidth + 0.01 || usedHeight > spec.pageHeight + 0.01) {
    throw new Error('The labels do not fit on the page.');
  }

  const boxes: LabelBox[] = [];
  for (let row = 0; row < rows; row++) {
    for (let column = 0; column < columns; column++) {
      boxes.push({
        index: row * columns + column,
        row,
        column,
        x: round(spec.marginLeft + column * (labelWidth + spec.gapX)),
        y: round(spec.marginTop + row * (labelHeight + spec.gapY)),
        width: round(labelWidth),
        height: round(labelHeight),
      });
    }
  }
  return {
    labelWidth: round(labelWidth),
    labelHeight: round(labelHeight),
    perPage: rows * columns,
    boxes,
  };
}

/**
 * Splits items into pages of `perPage` slots. `skip` leaves the first slots of the first page
 * empty, so a partly used sheet can be fed through the printer again.
 */
export function paginateLabels<T>(items: readonly T[], perPage: number, skip = 0): (T | null)[][] {
  if (perPage < 1) throw new Error('perPage must be at least 1.');
  const offset = Math.min(Math.max(0, Math.floor(skip)), perPage - 1);
  if (items.length === 0) return [];
  const slots: (T | null)[] = [...Array<null>(offset).fill(null), ...items];
  const pages: (T | null)[][] = [];
  for (let i = 0; i < slots.length; i += perPage) {
    const page = slots.slice(i, i + perPage);
    while (page.length < perPage) page.push(null);
    pages.push(page);
  }
  return pages;
}

/** Side of the square QR code inside a label: the label height minus padding, capped by width. */
export function qrSizeFor(labelWidth: number, labelHeight: number, padding = 3): number {
  return round(Math.max(0, Math.min(labelHeight - 2 * padding, labelWidth * 0.45)));
}

/** Millimetres to pixels at a given resolution (for PNG export). */
export function mmToPx(mm: number, dpi = 300): number {
  return Math.round((mm / 25.4) * dpi);
}
