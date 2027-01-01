import { useState } from 'react';
import { Link } from 'react-router';
import { useDesk } from '../../../desk/deskContext';
import { dayWord, holdingsOf, numberWord } from '../../../desk/derive';
import { longDay, rangeText } from '../../../desk/schedule';
import type { Loan } from '../../../desk/types';
import {
  Button,
  ButtonLink,
  EmptyState,
  ItemArt,
  PageTitle,
  Panel,
  Tag,
  type TagTone,
} from '../../../desk/ui';
import { CONDITION_LABEL } from '../../../lib/format';

const STATE: Record<Loan['status'], { text: string; tone: TagTone }> = {
  asked: { text: 'Waiting for an answer', tone: 'calm' },
  approved: { text: 'Approved', tone: 'ok' },
  ready: { text: 'Ready to collect', tone: 'ok' },
  out: { text: 'With you', tone: 'soon' },
  back: { text: 'Returned', tone: 'calm' },
  declined: { text: 'Declined', tone: 'late' },
  cancelled: { text: 'Withdrawn', tone: 'calm' },
};

/** For members: what they have, what they asked for, and nothing about anyone else. */
export function MemberToday() {
  const { data, api, run } = useDesk();
  const [busy, setBusy] = useState<string | null>(null);
  const me = data.me.memberId;
  const mine = holdingsOf(data, [me]);
  const requests = data.loans
    .filter(
      (l) =>
        l.memberId === me &&
        (['asked', 'approved', 'ready'].includes(l.status) ||
          // A "no" stays visible until the days it was about are over.
          (l.status === 'declined' && l.dueOn >= data.today)),
    )
    .sort((a, b) => a.startsOn.localeCompare(b.startsOn));
  const title =
    mine.length === 0
      ? 'You have no items right now'
      : `You have ${numberWord(mine.length).toLowerCase()} ${mine.length === 1 ? 'item' : 'items'}`;

  async function withdraw(loan: Loan) {
    setBusy(loan.id);
    await run(() => api.moveLoan(loan.id, 'cancelled'), { done: 'Request withdrawn' });
    setBusy(null);
  }

  return (
    <>
      <div className="max-lg:-mx-(--page-pad) max-lg:-mt-3 max-lg:rounded-b-[32px] max-lg:bg-blue max-lg:px-(--page-pad) max-lg:pt-3 max-lg:pb-5 max-lg:text-white">
        <PageTitle
          tab="Today"
          title={title}
          sub={<span className="max-lg:text-white">{longDay(data.today)}</span>}
        >
          <ButtonLink to="/requests?new=1">Ask for an item</ButtonLink>
        </PageTitle>
      </div>
      <div className="grid items-start gap-5 xl:grid-cols-2">
        <Panel title="With you">
          {mine.length === 0 ? (
            <p className="text-ink-soft">
              When someone hands you an item and you accept it in the Handover app, it shows here.
            </p>
          ) : (
            <ul className="-mb-3 divide-y divide-line">
              {mine.map(({ item, back, late }) => (
                <li key={item.id}>
                  <Link
                    to={`/items/${item.id}`}
                    className="-mx-3 flex min-h-[76px] items-center gap-4 rounded-[20px] px-3 py-3 text-ink hover:bg-canvas"
                  >
                    <ItemArt category={item.category} name={item.name} />
                    <span className="min-w-0 flex-1">
                      <strong className="block text-[17px] leading-tight font-semibold break-words">
                        {item.name}
                      </strong>
                      <span className="text-[15px] text-ink-soft">
                        {[item.tag, CONDITION_LABEL[item.condition].toLowerCase()]
                          .filter(Boolean)
                          .join(', ')}
                      </span>
                    </span>
                    <Tag tone={late ? 'late' : back === 'No end date' ? 'plain' : 'soon'}>
                      {back}
                    </Tag>
                  </Link>
                </li>
              ))}
            </ul>
          )}
          {mine.length > 0 && (
            <p className="rounded-control bg-canvas px-4 py-3 text-[15px] text-ink-soft">
              To give something back or pass it on, scan its label with the Handover app.
            </p>
          )}
        </Panel>
        <Panel title="Your requests">
          {requests.length === 0 ? (
            <EmptyState title="Nothing asked for" art="camera">
              Need a camera, a drill or a key for some days? Ask, and your manager answers.
            </EmptyState>
          ) : (
            <ul className="divide-y divide-line">
              {requests.map((loan) => {
                const item = data.items.find((i) => i.id === loan.assetId);
                const state = STATE[loan.status];
                return (
                  <li key={loan.id} className="flex flex-wrap items-center gap-x-4 gap-y-2 py-3.5">
                    <ItemArt category={item?.category ?? ''} name={item?.name} />
                    <span className="min-w-0 flex-[1_1_160px]">
                      <strong className="block text-[17px] leading-tight font-semibold break-words">
                        {item?.name ?? 'Item'}
                      </strong>
                      <span className="block text-[15px] text-ink-soft">
                        {loan.startsOn === loan.dueOn
                          ? dayWord(loan.startsOn, data.today)
                          : rangeText(loan.startsOn, loan.dueOn)}
                        {loan.note && `. ${loan.note}`}
                      </span>
                      <Tag tone={state.tone} className="mt-1.5">
                        {state.text}
                      </Tag>
                    </span>
                    {loan.status === 'asked' && (
                      <Button
                        look="quiet"
                        size="sm"
                        busy={busy === loan.id}
                        aria-label={`Withdraw the request for ${item?.name ?? 'the item'}`}
                        onClick={() => void withdraw(loan)}
                      >
                        Withdraw
                      </Button>
                    )}
                  </li>
                );
              })}
            </ul>
          )}
        </Panel>
      </div>
    </>
  );
}
