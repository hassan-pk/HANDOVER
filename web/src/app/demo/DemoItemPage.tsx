import { Link, useParams } from 'react-router';
import { useDesk } from '../../desk/deskContext';
import { holderOf, partyOf } from '../../desk/people';
import { rangeText } from '../../desk/schedule';
import { ButtonLink, EmptyState, ItemArt, PageTitle, Panel } from '../../desk/ui';
import { CONDITION_LABEL } from '../../lib/format';

const STEP = {
  asked: 'Asked for',
  approved: 'Booked',
  ready: 'Ready',
  out: 'Out',
  back: 'Came back',
  declined: 'Declined',
  cancelled: 'Cancelled',
};

/** One item of the sample: who has it and who had it. */
export default function DemoItemPage() {
  const { data } = useDesk();
  const { assetId } = useParams();
  const item = data.items.find((i) => i.id === assetId);
  if (!item) {
    return (
      <EmptyState
        title="This item does not exist"
        action={<ButtonLink to="/items">All items</ButtonLink>}
      />
    );
  }
  const loans = data.loans
    .filter((l) => l.assetId === item.id)
    .sort((a, b) => b.startsOn.localeCompare(a.startsOn));
  const holder = item.status === 'assigned' ? partyOf(data, holderOf(item)) : null;
  return (
    <>
      <PageTitle
        title={item.name}
        sub={[item.tag, item.category, item.locationName].filter(Boolean).join(', ')}
      />
      <div className="grid gap-5 lg:grid-cols-2">
        <Panel tone="blue">
          <ItemArt
            category={item.category}
            name={item.name}
            className="h-28 w-full rounded-[20px] bg-blue-100 p-4"
          />
          <h2 className="text-[28px] leading-tight font-bold tracking-[-0.02em]">
            {holder ? (
              <>
                With{' '}
                <Link to={holder.href} className="text-white underline underline-offset-4">
                  {holder.name}
                </Link>
              </>
            ) : item.status === 'maintenance' ? (
              'In repair'
            ) : (
              'In stock'
            )}
          </h2>
          <p>Condition: {CONDITION_LABEL[item.condition]}</p>
        </Panel>
        <Panel title="Loans and requests">
          {loans.length === 0 ? (
            <p className="text-ink-soft">Nobody has borrowed it yet.</p>
          ) : (
            <ul className="divide-y divide-line">
              {loans.map((loan) => {
                const who = partyOf(data, loan);
                return (
                  <li key={loan.id} className="flex flex-wrap justify-between gap-x-4 py-3">
                    <Link to={who.href} className="font-semibold text-blue-deep hover:underline">
                      {who.name}
                    </Link>
                    <span className="text-ink-soft">
                      {STEP[loan.status]}, {rangeText(loan.startsOn, loan.dueOn)}
                    </span>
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
