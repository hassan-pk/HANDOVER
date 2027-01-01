import { useEffect, useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import type { HqApi } from '../../desk/api';
import { HQ_DEMO_NOW, hqApi, isDemo } from '../../desk/hqApi';
import { buttonLook } from '../../desk/ui/buttonLook';
import { FullPageError, FullPageSpinner } from '../../components/FullPage';
import { friendly } from '../../lib/errors';
import NotFoundPage from '../NotFoundPage';
import { Account } from './Account';
import { accountsFor, headline, type Filter } from './accounts';
import { Customers } from './Customers';
import { EarlyAccess } from './EarlyAccess';
import { Payments } from './Payments';

/**
 * Handover HQ: the product owner's view of all accounts, in counts. Anyone else gets the ordinary
 * "not found" page, which does not tell that there is a console.
 */
export default function HqPage({
  api = hqApi,
  demo = isDemo,
  now: fixedNow,
}: {
  api?: HqApi;
  demo?: boolean;
  now?: number;
}) {
  const admin = useQuery({ queryKey: ['hq', 'admin'], queryFn: () => api.isAdmin() });
  const data = useQuery({
    queryKey: ['hq', 'data'],
    queryFn: () => api.load(),
    enabled: admin.data === true,
  });
  const [now] = useState(() => fixedNow ?? (demo ? HQ_DEMO_NOW : Date.now()));
  const [filter, setFilter] = useState<Filter>('all');
  const [picked, setPicked] = useState<string | null>(null);

  const allowed = admin.data === true;
  useEffect(() => {
    if (!allowed) return;
    const before = document.title;
    document.title = 'Handover HQ';
    return () => {
      document.title = before;
    };
  }, [allowed]);

  if (admin.isPending) return <FullPageSpinner />;
  if (admin.isError) {
    return <FullPageError error={admin.error} onRetry={() => void admin.refetch()} />;
  }
  if (!allowed) {
    return (
      <main className="grid min-h-screen place-items-center">
        <NotFoundPage />
      </main>
    );
  }
  if (data.isPending) return <FullPageSpinner label="Loading the accounts" />;
  if (!data.data) {
    return <FullPageError error={data.error} onRetry={() => void data.refetch()} />;
  }

  const hq = data.data;
  const rows = accountsFor(hq, filter, now);
  const account = rows.find((a) => a.organizationId === picked) ?? rows[0] ?? null;
  const today = new Intl.DateTimeFormat('en-GB', {
    weekday: 'long',
    day: 'numeric',
    month: 'long',
    ...(demo ? { timeZone: 'Europe/Berlin' } : {}),
  }).format(now);

  return (
    <div className="min-h-screen bg-white text-ink">
      <header className="on-orange bg-orange px-[clamp(20px,3vw,44px)] pt-[18px] text-on-orange">
        <div className="flex flex-wrap items-center justify-between gap-x-7 gap-y-3">
          <span className="flex items-center gap-3 text-xl font-bold">
            <svg viewBox="24 24 60 52" className="h-[34px] w-[34px]" aria-hidden="true">
              <path fill="#FFFFFF" d="M34,38h32v-6l12,10l-12,10v-6h-32z" />
              <path fill="#0C1633" d="M74,62h-32v-6l-12,10l12,10v-6h32z" />
            </svg>
            Handover HQ
          </span>
          <nav
            aria-label="Sections"
            className="-mx-2 flex [scrollbar-width:none] overflow-x-auto p-1 font-semibold sm:gap-1"
          >
            {[
              ['#customers', 'Customers'],
              ['#early', 'Early access'],
              ['#payments', 'Payments'],
              ['#support', 'Support'],
            ].map(([href, label]) => (
              <a
                key={href}
                href={href}
                className="flex min-h-11 shrink-0 items-center rounded-[14px] px-1.5 text-[15px] hover:bg-night sm:px-4 sm:text-base hover:text-white"
              >
                {label}
              </a>
            ))}
          </nav>
        </div>
        <div className="flex flex-wrap items-end justify-between gap-5 pt-11 pb-8">
          <h1 className="max-w-[800px] text-[clamp(38px,4.6vw,64px)] leading-none font-extrabold tracking-[-0.03em] text-balance">
            {headline(hq, now)}
          </h1>
          <span className="font-semibold">
            {today}.{demo && ' Sample data.'}
          </span>
        </div>
      </header>
      <div className="flex items-center gap-3.5 bg-night px-[clamp(20px,3vw,44px)] py-4 text-white">
        <svg
          viewBox="0 0 24 24"
          className="size-[26px] shrink-0"
          fill="none"
          stroke="currentColor"
          strokeWidth="2"
          strokeLinecap="round"
          strokeLinejoin="round"
          aria-hidden="true"
        >
          <rect x="5" y="11" width="14" height="9" rx="2" />
          <path d="M8 11V8a4 4 0 0 1 8 0v3" />
        </svg>
        <p>
          <strong className="font-bold">Customers’ records stay private.</strong> You see counts
          here, never items, people, photos or signatures.
        </p>
      </div>

      {data.isError && (
        <div
          role="alert"
          className="flex flex-wrap items-center justify-between gap-4 bg-yellow-100 px-[clamp(20px,3vw,44px)] py-3"
        >
          <p>
            <strong className="font-semibold">These numbers are not the newest.</strong>{' '}
            {friendly(data.error).title}
          </p>
          <button
            type="button"
            className={buttonLook('dark', 'sm')}
            onClick={() => void data.refetch()}
          >
            Try again
          </button>
        </div>
      )}

      <main>
        <div id="customers" className="scroll-mt-4 lg:flex lg:items-stretch">
          <Customers
            data={hq}
            now={now}
            filter={filter}
            onFilter={setFilter}
            picked={account?.organizationId ?? null}
            onPick={setPicked}
          />
          <Account account={account} now={now} />
        </div>
        <div className="grid md:grid-cols-2 xl:grid-cols-3">
          <EarlyAccess
            requests={hq.requests}
            setStatus={(id, status) => api.setRequestStatus(id, status)}
          />
          <Payments accounts={hq.accounts} />
          <section
            id="support"
            aria-labelledby="hq-support"
            className="bg-green-100 px-[clamp(20px,3vw,44px)] pt-8 pb-10 md:max-xl:col-span-2"
          >
            <h2 id="hq-support" className="mb-3.5 text-[22px] leading-tight font-bold">
              Support
            </h2>
            <p className="border-t border-[#6db9a0] pt-3 text-pretty">
              No inbox is connected yet, so questions from customers don’t appear here.
            </p>
          </section>
        </div>
      </main>
    </div>
  );
}
