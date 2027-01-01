import { useEffect, useMemo, useState } from 'react';
import { Link, useSearchParams } from 'react-router';
import { useOrg } from '../../org/OrgContext';
import { useAssetsByIds } from '../../data/assets';
import { loadLabelSelection } from '../../lib/labelSelection';
import { A4_3X8, computeSheetLayout, paginateLabels, qrSizeFor } from '../../lib/labels';
import { assetQrPayload, qrSvgDataUrl } from '../../lib/qr';
import type { AssetRow } from '../../lib/database.types';
import { PageHeader, EmptyState } from '../../components/Card';
import { Alert, ErrorAlert } from '../../components/Alert';
import { Button } from '../../components/Button';
import { buttonClasses } from '../../components/buttonStyles';
import { InlineSelect } from '../../components/Field';
import { Icon } from '../../components/Icon';
import { Spinner } from '../../components/Spinner';

const LAYOUT = computeSheetLayout(A4_3X8);
const QR_MM = qrSizeFor(LAYOUT.labelWidth, LAYOUT.labelHeight);

export default function LabelsPage() {
  const { current } = useOrg();
  const orgId = current.organization.id;
  const [params] = useSearchParams();
  const ids = useMemo(() => {
    const fromUrl = (params.get('ids') ?? '').split(',').filter(Boolean);
    return fromUrl.length > 0 ? fromUrl : loadLabelSelection(orgId);
  }, [params, orgId]);
  const assets = useAssetsByIds(orgId, ids);
  const [skip, setSkip] = useState(0);
  const [qrUrls, setQrUrls] = useState<Map<string, string>>(() => new Map());

  const rows = useMemo(() => assets.data ?? [], [assets.data]);

  useEffect(() => {
    let active = true;
    void Promise.all(
      rows.map(async (a) => [a.id, await qrSvgDataUrl(assetQrPayload(a.qr_token))] as const),
    ).then((entries) => {
      if (active) setQrUrls(new Map(entries));
    });
    return () => {
      active = false;
    };
  }, [rows]);

  const pages = paginateLabels(rows, LAYOUT.perPage, skip);
  const ready = rows.length > 0 && rows.every((a) => qrUrls.has(a.id));
  const missing = ids.length - rows.length;

  if (ids.length === 0) {
    return (
      <>
        <PageHeader title="Print labels" />
        <EmptyState
          title="No items selected"
          action={
            <Link to="/items" className={buttonClasses('primary')}>
              Choose items
            </Link>
          }
        >
          Tick the items you want labels for in the item list, then choose “Print labels”.
        </EmptyState>
      </>
    );
  }

  return (
    <>
      <div className="print:hidden">
        <PageHeader
          back={
            <Link
              to="/items"
              className="-ml-1 inline-flex min-h-11 items-center gap-1 font-semibold text-blue hover:text-blue-deep"
            >
              <Icon name="chevronLeft" className="size-4" />
              Items
            </Link>
          }
          title="Print labels"
          description={`A4 sheet, ${A4_3X8.columns} × ${A4_3X8.rows} labels of ${LAYOUT.labelWidth} × ${LAYOUT.labelHeight} mm.`}
          actions={
            <Button variant="main" onClick={() => window.print()} disabled={!ready}>
              <Icon name="printer" className="size-4" />
              Print {rows.length} label{rows.length === 1 ? '' : 's'}
            </Button>
          }
        />
        <div className="mb-6 space-y-3">
          <Alert tone="info" title="Print at 100% scale">
            In the print dialog choose A4 paper, set margins to “None” and scale to 100% (turn off
            “Fit to page”) so the labels line up with the sheet.
          </Alert>
          {missing > 0 && !assets.isPending && (
            <Alert tone="warning">
              {missing} selected item{missing === 1 ? ' was' : 's were'} not found and will not be
              printed.
            </Alert>
          )}
          {assets.isError && <ErrorAlert error={assets.error} />}
          <div className="flex flex-wrap items-center gap-3 text-[15px] text-ink">
            <span id="skip-label">Start at label</span>
            <InlineSelect
              label="Start at label position"
              aria-describedby="skip-help"
              value={String(skip)}
              onChange={(e) => setSkip(Number(e.target.value))}
            >
              {LAYOUT.boxes.map((b) => (
                <option key={b.index} value={b.index}>
                  {b.index + 1} (row {b.row + 1}, column {b.column + 1})
                </option>
              ))}
            </InlineSelect>
            <span id="skip-help" className="text-ink-muted">
              Skip labels already used on a partly printed sheet.
            </span>
          </div>
        </div>
      </div>

      {assets.isPending ? (
        <div className="flex justify-center py-16 text-brand-600">
          <Spinner size="lg" label="Preparing labels" />
        </div>
      ) : (
        <div className="label-sheets flex flex-col items-center gap-8 overflow-x-auto pb-8 print:block print:gap-0 print:overflow-visible print:p-0">
          {pages.map((page, pageIndex) => (
            <Sheet
              key={pageIndex}
              slots={page}
              qrUrls={qrUrls}
              orgName={current.organization.name}
              pageNumber={pageIndex + 1}
              pageCount={pages.length}
            />
          ))}
        </div>
      )}
    </>
  );
}

function Sheet({
  slots,
  qrUrls,
  orgName,
  pageNumber,
  pageCount,
}: {
  slots: (AssetRow | null)[];
  qrUrls: Map<string, string>;
  orgName: string;
  pageNumber: number;
  pageCount: number;
}) {
  return (
    <section
      aria-label={`Sheet ${pageNumber} of ${pageCount}`}
      className="relative shrink-0 bg-white shadow-md ring-1 ring-outline-variant print:shadow-none print:ring-0 print:break-after-page"
      style={{ width: `${A4_3X8.pageWidth}mm`, height: `${A4_3X8.pageHeight}mm` }}
    >
      {LAYOUT.boxes.map((box) => {
        const asset = slots[box.index] ?? null;
        return (
          <div
            key={box.index}
            className="absolute flex items-center overflow-hidden outline outline-dashed outline-outline-variant print:outline-none"
            style={{
              left: `${box.x}mm`,
              top: `${box.y}mm`,
              width: `${box.width}mm`,
              height: `${box.height}mm`,
              padding: '3mm',
              gap: '3mm',
            }}
          >
            {asset && (
              <>
                {qrUrls.get(asset.id) ? (
                  <img
                    src={qrUrls.get(asset.id)}
                    alt={`QR code for ${asset.name}`}
                    style={{ width: `${QR_MM}mm`, height: `${QR_MM}mm` }}
                    className="shrink-0"
                  />
                ) : (
                  <div
                    style={{ width: `${QR_MM}mm`, height: `${QR_MM}mm` }}
                    className="shrink-0 bg-surface-variant"
                  />
                )}
                <div className="flex min-w-0 flex-1 flex-col justify-between self-stretch py-[0.5mm] text-black">
                  <p className="line-clamp-2 text-[9pt] leading-tight font-semibold break-words">
                    {asset.name}
                  </p>
                  <p className="truncate font-mono text-[9pt] font-bold">{asset.asset_tag}</p>
                  <p className="truncate text-[6.5pt] text-[#444]">{orgName}</p>
                </div>
              </>
            )}
          </div>
        );
      })}
    </section>
  );
}
