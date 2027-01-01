import type { HqAccount } from '../../desk/types';
import { adviceOf, PLAN_LABEL, share } from './accounts';

function Usage({ label, used, limit }: { label: string; used: number; limit: number | null }) {
  const part = share(used, limit);
  return (
    <div>
      <p className="flex items-baseline justify-between gap-3">
        <span>{label}</span>
        <span>
          <strong className="text-[26px] font-bold">{used}</strong>
          {limit === null ? ', no limit' : ` of ${limit}`}
        </span>
      </p>
      {limit !== null && (
        <div aria-hidden="true" className="h-3.5 overflow-hidden rounded-full bg-line">
          <span
            className={`block h-full rounded-full transition-[width] duration-400 ${part >= 0.9 ? 'bg-orange' : 'bg-blue'}`}
            style={{ width: used === 0 ? 0 : `${Math.min(100, Math.max(3, part * 100))}%` }}
          />
        </div>
      )}
    </div>
  );
}

const shortDate = (iso: string) =>
  new Intl.DateTimeFormat('en-GB', { dateStyle: 'medium' }).format(new Date(iso));

export function Account({ account, now }: { account: HqAccount | null; now: number }) {
  return (
    <aside
      aria-live="polite"
      aria-label="Selected company"
      className="flex min-w-0 flex-[1_1_360px] flex-col gap-5 bg-canvas px-[clamp(20px,2.4vw,36px)] py-8"
    >
      {!account ? (
        <p className="m-auto max-w-60 py-10 text-center text-pretty text-ink-soft">
          No company to show here.
        </p>
      ) : (
        <>
          <div>
            <h2 className="text-[30px] leading-[1.1] font-extrabold tracking-[-0.02em] break-words">
              {account.name}
            </h2>
            <p className="mt-1.5 text-ink-soft">
              {PLAN_LABEL[account.plan]} plan, since {shortDate(account.createdAt)}
            </p>
          </div>
          <div className="flex flex-col gap-4">
            <Usage label="People" used={account.members} limit={account.memberLimit} />
            <Usage label="Items" used={account.items} limit={account.itemLimit} />
            <p className="flex items-baseline justify-between gap-3">
              <span>Handovers, last 30 days</span>
              <strong className="text-[26px] font-bold">{account.handovers30d}</strong>
            </p>
            <p className="flex items-baseline justify-between gap-3">
              <span>Last activity</span>
              <strong className="font-semibold">
                {account.lastActivityAt ? shortDate(account.lastActivityAt) : 'None yet'}
              </strong>
            </p>
          </div>
          <p className="text-[17px] text-pretty">{adviceOf(account, now)}</p>
        </>
      )}
    </aside>
  );
}
