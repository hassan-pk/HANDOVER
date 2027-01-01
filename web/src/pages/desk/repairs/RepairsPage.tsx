import { useState } from 'react';
import { useSearchParams } from 'react-router';
import { useDesk } from '../../../desk/deskContext';
import { itemOf } from '../../../desk/loans';
import type { Case } from '../../../desk/types';
import { Button, EmptyState, PageTitle, Panel, cx } from '../../../desk/ui';
import { CaseView } from './CaseView';
import { caseState } from './evidence';
import { ProblemDialog } from './ProblemDialog';

const ORDER: Record<Case['status'], number> = { open: 0, decided: 1, closed: 2 };
/** Waiting for a decision first, then by what is expected next, then the newest closed ones. */
function inOrder(a: Case, b: Case): number {
  return (
    ORDER[a.status] - ORDER[b.status] ||
    (a.status === 'closed'
      ? (b.closedAt ?? '').localeCompare(a.closedAt ?? '')
      : (a.dueOn ?? '9').localeCompare(b.dueOn ?? '9') || a.openedAt.localeCompare(b.openedAt))
  );
}

export default function RepairsPage() {
  const { data } = useDesk();
  const [params, setParams] = useSearchParams();
  const [withClosed, setWithClosed] = useState(false);
  const all = [...data.cases].sort(inOrder);
  const open = all.filter((c) => c.status !== 'closed');
  const closed = all.length - open.length;
  const wanted = all.find((c) => c.id === params.get('case'));
  const showClosed = withClosed || wanted?.status === 'closed' || open.length === 0;
  const shown = showClosed ? all : open;
  const current = wanted ?? shown[0];
  const waiting = open.filter((c) => c.status === 'open').length;
  const inRepair = data.items.filter((i) => i.status === 'maintenance').length;

  function setParam(changes: Record<string, string | null>) {
    setParams(
      (old) => {
        const next = new URLSearchParams(old);
        for (const [name, value] of Object.entries(changes)) {
          if (value === null) next.delete(name);
          else next.set(name, value);
        }
        return next;
      },
      { replace: true },
    );
  }

  return (
    <>
      <PageTitle
        title={
          waiting === 0
            ? 'Nothing is waiting for a decision'
            : waiting === 1
              ? '1 thing needs a decision'
              : `${waiting} things need a decision`
        }
        tab="Repairs and problems"
        sub={
          inRepair === 0
            ? 'No item is in repair.'
            : `${inRepair === 1 ? '1 item is' : `${inRepair} items are`} in repair.`
        }
      >
        {current && (
          <Button className="max-sm:w-full" onClick={() => setParam({ new: '1' })}>
            Report a problem
          </Button>
        )}
      </PageTitle>

      {!current ? (
        <Panel bare>
          <EmptyState
            art="Tool"
            title="No repairs and no problems"
            action={<Button onClick={() => setParam({ new: '1' })}>Report a problem</Button>}
          >
            When something breaks or a part is missing, write it down here. The decision and the
            cost stay with the item.
          </EmptyState>
        </Panel>
      ) : (
        <>
          <div
            role="group"
            aria-label="Cases"
            className="-mx-4 flex [scrollbar-width:none] gap-2 overflow-x-auto px-4 py-1 sm:mx-0 sm:grid sm:grid-cols-[repeat(auto-fill,minmax(186px,1fr))] sm:px-0"
          >
            {shown.map((c) => {
              const on = c.id === current.id;
              return (
                <button
                  key={c.id}
                  type="button"
                  aria-pressed={on}
                  onClick={() => setParam({ case: c.id })}
                  className={cx(
                    'min-h-[66px] min-w-[170px] rounded-[18px] px-4 py-3 text-left leading-[1.3] max-sm:max-w-[240px] max-sm:shrink-0',
                    on
                      ? 'bg-night text-white'
                      : c.status === 'open'
                        ? 'bg-orange-100 hover:bg-orange-50'
                        : c.status === 'closed'
                          ? 'bg-green-100 hover:bg-white'
                          : 'bg-white hover:bg-blue-50',
                  )}
                >
                  <strong className="line-clamp-2 break-words">
                    {itemOf(data, c.assetId)?.name ?? 'Item no longer listed'}
                  </strong>
                  <span className="text-[15px]">{caseState(c, data.today)}</span>
                </button>
              );
            })}
            {closed > 0 && open.length > 0 && wanted?.status !== 'closed' && (
              <button
                type="button"
                aria-pressed={withClosed}
                onClick={() => setWithClosed(!withClosed)}
                className="min-h-[66px] shrink-0 rounded-[18px] px-4 font-semibold text-ink-soft hover:bg-mist"
              >
                {withClosed ? 'Hide closed' : `Show closed (${closed})`}
              </button>
            )}
          </div>
          <CaseView
            key={current.id}
            item={current}
            onDecided={() => setParam({ case: current.id })}
          />
        </>
      )}

      {params.get('new') === '1' && (
        <ProblemDialog
          assetId={params.get('asset')}
          onClose={() => setParam({ new: null, asset: null })}
          onOpened={(id) => setParam({ case: id, new: null, asset: null })}
        />
      )}
    </>
  );
}
