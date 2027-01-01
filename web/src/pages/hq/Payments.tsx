import type { HqAccount } from '../../desk/types';
import { PLAN_LABEL, spell } from './accounts';

/** Who pays and whose payment failed. Amounts and dates are not part of the console's data. */
export function Payments({ accounts }: { accounts: HqAccount[] }) {
  const paying = accounts
    .filter((a) => a.plan !== 'free' || a.paymentProblem)
    .sort(
      (a, b) => Number(b.paymentProblem) - Number(a.paymentProblem) || a.name.localeCompare(b.name),
    );
  const failed = paying.filter((a) => a.paymentProblem).length;
  const head =
    failed > 0
      ? `${spell(failed)} payment${failed === 1 ? '' : 's'} failed`
      : paying.length > 0
        ? 'All payments are fine'
        : 'Nobody pays yet';
  return (
    <section
      id="payments"
      aria-labelledby="hq-payments"
      className="bg-blue-100 px-[clamp(20px,3vw,44px)] pt-8 pb-10"
    >
      <h2 id="hq-payments" className="mb-3.5 text-[22px] leading-tight font-bold">
        {head}
      </h2>
      {paying.length === 0 ? (
        <p className="border-t border-[#7f9be0] pt-3">Paid plans appear here.</p>
      ) : (
        <ul className="max-h-[420px] overflow-y-auto">
          {paying.map((a) => (
            <li
              key={a.organizationId}
              className="flex items-center justify-between gap-3.5 border-t border-[#7f9be0] py-3"
            >
              <strong className="min-w-0 font-semibold break-words">{a.name}</strong>
              <span
                className={`shrink-0 text-[15px] ${a.paymentProblem ? 'rounded-[10px] bg-orange-50 px-2.5 py-1 font-semibold text-orange-ink' : ''}`}
              >
                {PLAN_LABEL[a.plan]}
                {a.paymentProblem && ', payment failed'}
              </span>
            </li>
          ))}
        </ul>
      )}
    </section>
  );
}
