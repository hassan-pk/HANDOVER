import { useId, useState } from 'react';
import { Link } from 'react-router';
import { isValidDate } from '../../../lib/dates';
import { useDesk } from '../../../desk/deskContext';
import { DEMO } from '../../../desk/deskClient';
import { itemOf } from '../../../desk/loans';
import { longDay } from '../../../desk/schedule';
import { localTime, money, parseMoney } from '../../../desk/scheduleMessages';
import type { Case, CaseDecision, Condition } from '../../../desk/types';
import {
  Avatar,
  Button,
  ConditionPicker,
  ConditionScale,
  Dialog,
  Glyph,
  ItemArt,
  SelectField,
  TextArea,
  TextField,
} from '../../../desk/ui';
import { CasePhotos } from './CasePhotos';
import { caseState, DECISIONS, evidence, spentText, warrantyText } from './evidence';

/** One case: what happened, what the record shows, and what happens now. */
export function CaseView({
  item,
  onDecide,
}: {
  item: Case;
  /**
   * Before a decision is saved. A decided case moves down the list, and the page has to keep showing
   * it from the moment the fresh data arrives.
   */
  onDecide: () => void;
}) {
  const { data } = useDesk();
  const [changing, setChanging] = useState(false);
  const [closing, setClosing] = useState(false);
  const asset = itemOf(data, item.assetId);
  const supplier = data.companies.find((c) => c.id === item.supplierId);
  const contact = data.contacts.find((c) => c.companyId === item.supplierId && c.phone);
  const decided = DECISIONS.find((d) => d.value === item.decision);
  const form = item.status === 'open' || changing;

  const facts: [string, string][] = [
    ...(!form && supplier
      ? ([['Supplier', [supplier.name, contact?.phone].filter(Boolean).join(', ')]] as [
          string,
          string,
        ][])
      : []),
    ...(!form && item.dueOn && item.status !== 'closed'
      ? ([['Expected', longDay(item.dueOn, data.today)]] as [string, string][])
      : []),
    ['Warranty', warrantyText(asset?.warrantyUntil ?? null, data.today)],
    ['Spent on it so far', spentText(data.cases, item.assetId)],
  ];

  return (
    <article className="overflow-hidden rounded-[32px] bg-white">
      <div className="flex flex-col gap-7 bg-night p-[22px] text-white sm:p-10">
        <div className="flex flex-wrap items-center justify-between gap-x-10 gap-y-6">
          <div className="min-w-0 flex-[1_1_340px]">
            <h2 className="text-[28px] leading-[1.1] font-extrabold tracking-[-0.02em] text-balance break-words sm:text-[34px]">
              {item.title}
            </h2>
            {item.story && (
              <p className="mt-2.5 max-w-[540px] text-lg text-pretty break-words text-night-text">
                {item.story}
              </p>
            )}
            <Link
              to={`/items/${item.assetId}`}
              className="mt-3 inline-flex min-h-11 items-center gap-1.5 font-semibold text-white underline decoration-night-muted underline-offset-4 hover:decoration-white"
            >
              {[asset?.name ?? 'Item no longer listed', asset?.tag].filter(Boolean).join(', ')}
            </Link>
          </div>
          {asset && (
            <div className="grid h-[150px] w-full max-w-[300px] place-items-center rounded-[26px] bg-blue-100 p-6 max-sm:h-[120px]">
              <ItemArt category={asset.category} name={asset.name} className="size-full" />
            </div>
          )}
        </div>
        {(item.conditionBefore ?? item.conditionAfter) && (
          <ConditionScale
            before={item.conditionBefore}
            // The two marks would cover each other when nothing changed.
            after={item.conditionAfter === item.conditionBefore ? null : item.conditionAfter}
            beforeLabel={item.conditionAfter === item.conditionBefore ? 'Before and now' : 'Before'}
            afterLabel="Now"
          />
        )}
      </div>

      <div className="flex flex-wrap gap-x-14 gap-y-8 p-[22px] sm:p-10">
        <section className="flex min-w-0 flex-[1_1_300px] flex-col gap-[18px]">
          <h3 className="text-[21px] font-bold">What the record shows</h3>
          <ol className="list-none">
            {evidence(data, item).map((e) => (
              <li key={e.id} className="flex gap-3.5 pb-[18px]">
                <Avatar
                  name={e.who ?? data.organizationName}
                  size={42}
                  me={e.who === data.me.name}
                />
                <span className="min-w-0 break-words">
                  <strong className="font-semibold">{e.title}</strong>
                  <br />
                  <span className="text-ink-soft">{e.detail}</span>
                </span>
              </li>
            ))}
          </ol>
          {!DEMO && <CasePhotos item={item} />}
          <span className="flex flex-wrap gap-x-5">
            <Link
              to={`/items/${item.assetId}`}
              className="inline-flex min-h-11 items-center font-semibold text-blue hover:underline"
            >
              Full history and photos
            </Link>
            {item.discrepancyId && (
              <Link
                to="/discrepancies"
                className="inline-flex min-h-11 items-center font-semibold text-blue hover:underline"
              >
                The report from the handover
              </Link>
            )}
          </span>
        </section>

        <section className="flex min-w-0 flex-[1.3_1_340px] flex-col gap-[18px]">
          <h3 className="text-[21px] font-bold">
            {item.status === 'closed' ? 'What was decided' : 'What happens now?'}
          </h3>
          {form ? (
            <DecisionForm
              item={item}
              onSave={onDecide}
              onDone={() => setChanging(false)}
              {...(changing ? { onCancel: () => setChanging(false) } : {})}
            />
          ) : (
            <div className="flex items-center justify-between gap-4 rounded-[18px] bg-green-100 px-[18px] py-4">
              <span className="min-w-0">
                <strong className="flex items-center gap-2 text-[17px]">
                  <Glyph name="check" className="size-5" weight={2.4} />
                  {decided?.title ?? 'Closed'}
                </strong>
                {item.decisionNote && (
                  <span className="block pt-0.5 text-[15px] break-words">{item.decisionNote}</span>
                )}
              </span>
              {item.costCents !== null && (
                <strong className="text-[21px] whitespace-nowrap">
                  {money(item.costCents, item.currency)}
                </strong>
              )}
            </div>
          )}
          <dl>
            {facts.map(([label, value]) => (
              <div key={label} className="flex justify-between gap-5 border-t border-line py-3">
                <dt className="shrink-0 text-ink-soft">{label}</dt>
                <dd className="min-w-0 text-right font-semibold break-words">{value}</dd>
              </div>
            ))}
            {item.closedAt && (
              <div className="flex justify-between gap-5 border-t border-line py-3">
                <dt className="text-ink-soft">Closed</dt>
                <dd className="font-semibold">
                  {longDay(localTime(item.closedAt, data.timeZone).day, data.today)}
                </dd>
              </div>
            )}
          </dl>
          {item.status === 'decided' && !changing && (
            <div className="flex flex-wrap items-center gap-2.5">
              <Button onClick={() => setClosing(true)}>Close the case</Button>
              <Button look="quiet" onClick={() => setChanging(true)}>
                Change the decision
              </Button>
              <span className="flex-[1_1_200px] text-[15px] text-ink-soft">
                {asset?.status === 'maintenance'
                  ? 'Nobody can borrow it until you close the case.'
                  : 'Close it when it is settled.'}
              </span>
            </div>
          )}
        </section>
      </div>
      {closing && <CloseDialog item={item} onClose={() => setClosing(false)} />}
    </article>
  );
}

const CURRENCIES = [
  'EUR',
  'USD',
  'GBP',
  'CHF',
  'PLN',
  'CZK',
  'DKK',
  'SEK',
  'NOK',
  'TRY',
  'INR',
  'AED',
  'CAD',
  'AUD',
];

function DecisionForm({
  item,
  onSave,
  onDone,
  onCancel,
}: {
  item: Case;
  onSave: () => void;
  onDone: () => void;
  onCancel?: () => void;
}) {
  const { data, api, run } = useDesk();
  const group = useId();
  const [decision, setDecision] = useState<CaseDecision | null>(item.decision);
  const [cost, setCost] = useState(
    item.costCents === null ? '' : (item.costCents / 100).toFixed(2).replace(/\.00$/, ''),
  );
  const [currency, setCurrency] = useState(item.currency);
  const [supplierId, setSupplierId] = useState(item.supplierId ?? '');
  const [dueOn, setDueOn] = useState(item.dueOn ?? '');
  const [note, setNote] = useState(item.decisionNote ?? '');
  const [tried, setTried] = useState(false);
  const [busy, setBusy] = useState(false);
  const waits = decision === 'repair' || decision === 'claim' || decision === 'replace';
  const cents = cost.trim() ? parseMoney(cost) : null;
  const costError =
    cost.trim() && cents === null ? 'Write an amount such as 640 or 12.50.' : undefined;
  const dayError = waits && dueOn && !isValidDate(dueOn) ? 'Choose a day.' : undefined;
  const suppliers = data.companies.filter(
    (c) => c.id === item.supplierId || (c.kind === 'supplier' && !c.archivedAt),
  );

  async function save() {
    setTried(true);
    if (!decision || costError || dayError) return;
    onSave();
    setBusy(true);
    const result = await run(
      () =>
        api.decideCase(item.id, {
          decision,
          note: note.trim(),
          costCents: cents,
          currency,
          // What no longer applies must not stay behind from an earlier decision.
          supplierId: waits && supplierId ? supplierId : null,
          dueOn: waits && dueOn ? dueOn : null,
        }),
      { done: 'Decided and added to the record' },
    );
    setBusy(false);
    if (result.ok) onDone();
  }

  return (
    <form
      noValidate
      className="flex flex-col gap-4"
      onSubmit={(e) => {
        e.preventDefault();
        void save();
      }}
    >
      <fieldset
        className="relative flex min-w-0 flex-col gap-2"
        aria-describedby={tried && !decision ? `${group}-error` : undefined}
      >
        <legend className="sr-only">Decision</legend>
        {DECISIONS.map((d) => (
          <label
            key={d.value}
            className="flex min-h-[62px] cursor-pointer items-center gap-4 rounded-[18px] bg-canvas px-[18px] py-3 leading-snug hover:bg-blue-50 has-checked:bg-blue has-checked:text-white has-focus-visible:outline-3 has-focus-visible:outline-offset-2 has-focus-visible:outline-orange"
          >
            <input
              type="radio"
              name={group}
              className="sr-only"
              checked={decision === d.value}
              onChange={() => setDecision(d.value)}
            />
            <span>
              <strong className="block text-[17px]">{d.title}</strong>
              <span className="text-[15px]">{d.says}</span>
            </span>
          </label>
        ))}
      </fieldset>
      {tried && !decision && (
        <p id={`${group}-error`} role="alert" className="font-semibold text-error-700">
          Choose what happens now.
        </p>
      )}
      <div className="grid grid-cols-[1fr_auto] gap-2.5">
        <TextField
          label="Cost"
          optional
          inputMode="decimal"
          placeholder="0"
          value={cost}
          onChange={setCost}
          error={costError}
        />
        <SelectField label="Currency" value={currency} onChange={setCurrency}>
          {[...new Set([item.currency, ...CURRENCIES])].map((code) => (
            <option key={code}>{code}</option>
          ))}
        </SelectField>
      </div>
      {waits && (
        <div className="grid gap-4 min-[480px]:grid-cols-2">
          <SelectField
            label="Supplier"
            optional
            value={supplierId}
            onChange={setSupplierId}
            {...(suppliers.length === 0
              ? { hint: 'Add suppliers under People and companies.' }
              : {})}
          >
            <option value="">None</option>
            {suppliers.map((c) => (
              <option key={c.id} value={c.id}>
                {c.name}
              </option>
            ))}
          </SelectField>
          <TextField
            label="Expected"
            optional
            type="date"
            value={dueOn}
            onChange={setDueOn}
            error={dayError}
          />
        </div>
      )}
      <TextArea
        label="Note"
        optional
        rows={2}
        maxLength={500}
        placeholder="What was agreed"
        value={note}
        onChange={setNote}
      />
      <div className="flex flex-wrap items-center gap-x-[18px] gap-y-3">
        <Button type="submit" busy={busy}>
          Decide and record
        </Button>
        {onCancel && (
          <Button look="quiet" disabled={busy} onClick={onCancel}>
            Cancel
          </Button>
        )}
        <span className="flex-[1_1_200px] text-[15px] text-ink-soft">
          You can change it until the case is closed.
        </span>
      </div>
    </form>
  );
}

function CloseDialog({ item, onClose }: { item: Case; onClose: () => void }) {
  const { data, api, run } = useDesk();
  const asset = itemOf(data, item.assetId);
  const [condition, setCondition] = useState<Condition | null>(null);
  const [tried, setTried] = useState(false);
  const [busy, setBusy] = useState(false);

  async function save() {
    setTried(true);
    if (!condition) return;
    setBusy(true);
    const result = await run(() => api.closeCase(item.id, condition), {
      done: 'The case is closed',
    });
    setBusy(false);
    if (result.ok) onClose();
  }

  return (
    <Dialog
      open
      onClose={onClose}
      onSubmit={() => void save()}
      locked={busy}
      title="Close the case?"
      description={`${caseState(item, data.today)}. A closed case stays in the record and can’t be opened again.`}
      footer={
        <>
          <Button type="submit" busy={busy}>
            Close the case
          </Button>
          <Button look="quiet" disabled={busy} onClick={onClose}>
            Not yet
          </Button>
        </>
      }
    >
      <div className="relative">
        <ConditionPicker
          label={`How is the ${asset?.name ?? 'item'} now?`}
          value={condition}
          onChange={setCondition}
        />
        {tried && !condition && (
          <p role="alert" className="mt-1.5 text-[15px] font-semibold text-error-700">
            Choose its condition.
          </p>
        )}
      </div>
      {asset?.status === 'maintenance' && (
        <p className="text-ink-soft">
          {condition === 'unusable'
            ? 'It stays out of stock, because it can’t be used like this.'
            : 'It goes back into stock and can be borrowed again.'}
        </p>
      )}
    </Dialog>
  );
}
