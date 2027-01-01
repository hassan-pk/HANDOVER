import { useEffect, useRef, useState } from 'react';
import { buttonLook } from '../../desk/ui/buttonLook';
import { receiptRows, receiptTitle, saveReceipt, type ReceiptData } from './receipt';
import { TopLine } from './Shell';
import { Thread } from './Thread';
import { longDay } from './words';

/** The green finish: it is on record, and here is the receipt. */
export function Signed({
  receipt,
  fresh,
  demo,
}: {
  receipt: ReceiptData;
  /** False when the link had been signed before this visit. */
  fresh: boolean;
  demo: boolean;
}) {
  const { view, own } = receipt;
  const heading = useRef<HTMLHeadingElement>(null);
  const [saving, setSaving] = useState(false);
  const [said, setSaid] = useState('');
  useEffect(() => {
    window.scrollTo(0, 0);
    heading.current?.focus({ preventScroll: true });
  }, []);

  const out = view.kind === 'out';
  const title = !fresh
    ? 'Already signed'
    : out
      ? 'It’s with you, on record'
      : 'It’s back, on record';
  const text = !fresh
    ? 'This handover is on record. There is nothing left to do here.'
    : out
      ? `${view.organizationName} can see that you have it. Bring it back by ${longDay(view.dueOn)}.`
      : `${view.organizationName} can see that you gave it back. You’re done.`;

  async function save() {
    setSaving(true);
    setSaid('');
    try {
      const how = await saveReceipt(receipt);
      if (how === 'downloaded') setSaid('The receipt is in your downloads.');
    } catch {
      setSaid('This browser couldn’t save the picture. Print it, or take a screenshot.');
    } finally {
      setSaving(false);
    }
  }

  return (
    <div className="guest-sheet relative flex min-h-dvh flex-col overflow-hidden bg-green text-white print:min-h-0 print:bg-white print:p-12 print:text-ink">
      <div
        aria-hidden="true"
        className="guest-grow absolute top-[-120px] left-1/2 size-[min(150vw,760px)] -translate-x-1/2 rounded-full bg-[#0f704f] print:hidden"
      />
      <header className="relative px-5 pt-5 lg:px-10 lg:pt-8">
        <TopLine demo={demo} />
      </header>
      <main className="relative mx-auto flex w-full max-w-[480px] flex-1 flex-col px-5 pt-7 pb-6 lg:justify-center lg:pb-16 print:max-w-none print:p-0">
        <div className="mx-auto mb-8 w-full max-w-md print:hidden">
          <Thread view={view} arrived />
        </div>
        <h1
          ref={heading}
          tabIndex={-1}
          className="text-center text-[34px] leading-[1.05] font-extrabold tracking-tight text-balance outline-none print:hidden"
        >
          {title}
        </h1>
        <p className="mt-2 text-center text-[17px] text-pretty print:hidden">{text}</p>

        <div className="mt-8 h-3.5 rounded-full bg-green-ink print:hidden" />
        {/* Clipped at the slot, so the slip appears to come out of it. */}
        <div className="-mt-[7px] overflow-hidden px-4 print:mt-0 print:px-0">
          <div className="guest-print rounded-b-[26px] bg-white px-5 pt-7 pb-6 text-ink print:p-0">
            <div className="flex items-center justify-between gap-3">
              <h2 className="text-lg leading-tight font-bold">
                {receiptTitle(view)}
                <span className="block text-[15px] font-normal text-ink-soft">
                  {view.organizationName}
                </span>
              </h2>
              <svg viewBox="0 0 34 34" className="size-9 shrink-0" aria-hidden="true">
                <circle cx="17" cy="17" r="17" fill="#12805C" />
                <path
                  d="M10 17.5l5 5 9.5-10.5"
                  fill="none"
                  stroke="#fff"
                  strokeWidth="3"
                  strokeLinecap="round"
                  strokeLinejoin="round"
                />
              </svg>
            </div>
            <dl className="mt-4 flex flex-col gap-2.5">
              {receiptRows(receipt).map(([label, value]) => (
                <div key={label} className="flex justify-between gap-5">
                  <dt className="shrink-0 text-ink-muted">{label}</dt>
                  <dd className="min-w-0 text-right font-semibold break-words">{value}</dd>
                </div>
              ))}
            </dl>
            {own &&
              (own.signature ? (
                <img
                  src={own.signature}
                  alt={`Signature of ${own.name}`}
                  className="mt-4 w-full max-w-64"
                />
              ) : (
                <p className="mt-5 truncate text-3xl italic" aria-label={`Signed by ${own.name}`}>
                  {own.name}
                </p>
              ))}
            <p className="mt-4 border-t-2 border-dashed border-line pt-4 text-[15px] text-ink-muted">
              On record with Handover. It can’t be changed afterwards.
            </p>
          </div>
        </div>

        <div className="mt-auto flex gap-3 pt-8 lg:mt-0 print:hidden">
          <button
            type="button"
            onClick={() => window.print()}
            className="min-h-15 flex-1 rounded-[20px] bg-[#0b5c41] text-lg font-semibold text-white hover:bg-green-ink"
          >
            Print
          </button>
          <button
            type="button"
            disabled={saving}
            onClick={() => void save()}
            className={buttonLook('white', 'lg', 'min-h-15! flex-1 text-ink!')}
          >
            {saving ? 'Saving…' : 'Save receipt'}
          </button>
        </div>
        <p role="status" className="min-h-6 pt-3 text-center print:hidden">
          {said}
        </p>
      </main>
    </div>
  );
}
