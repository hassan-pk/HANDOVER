import { useRef, useState } from 'react';
import { addDays, isValidDate } from '../../../lib/dates';
import { useDesk } from '../../../desk/deskContext';
import { PickList, type PickOption } from '../../../desk/loans';
import { holdings } from '../../../desk/scheduleJourney';
import type { Journey } from '../../../desk/types';
import { Avatar, Button, Dialog, FilterTabs, TextField } from '../../../desk/ui';

const STARTER = ['Laptop', 'Phone', 'Access card'];

/** Plans a joiner or a leaver, or changes one. */
export function PlanDialog({
  kind: kindFirst,
  journey,
  onClose,
  onSaved,
}: {
  kind: Journey['kind'];
  journey?: Journey | undefined;
  onClose: () => void;
  onSaved: (journeyId: string) => void;
}) {
  const { data, api, organizationId, run } = useDesk();
  const [kind, setKind] = useState(kindFirst);
  const [memberId, setMemberId] = useState(journey?.memberId ?? null);
  const [name, setName] = useState(journey?.personName ?? '');
  const [onDate, setOnDate] = useState(journey?.onDate ?? addDays(data.today, 7));
  const [place, setPlace] = useState(journey?.place ?? '');
  const [kit, setKit] = useState<readonly string[]>(STARTER);
  const [tried, setTried] = useState(false);
  const [busy, setBusy] = useState(false);
  // What an attempt already saved before the connection broke, so the next one does not plan twice.
  const saved = useRef<{ id: string | undefined; kit: string[] }>({ id: journey?.id, kit: [] });
  const leaver = kind === 'leaver';

  const planned = new Set(
    data.journeys
      .filter((j) => j.kind === kind && !j.doneAt && j.id !== journey?.id)
      .map((j) => j.memberId),
  );
  const people: PickOption[] = data.staff
    .filter((s) => !planned.has(s.memberId))
    .map((s) => {
      const count = holdings(data.items, s.memberId).length;
      return {
        id: s.memberId,
        title: s.name,
        sub: leaver
          ? count === 0
            ? 'Has nothing on the record'
            : `Has ${count} ${count === 1 ? 'item' : 'items'}`
          : (s.title ?? s.department ?? 'Colleague'),
        face: <Avatar name={s.name} size={40} me={s.memberId === data.me.memberId} />,
      };
    });
  const person = data.staff.find((s) => s.memberId === memberId);
  const personName = person?.name ?? name.trim();
  const errors = {
    person: leaver && !memberId && !journey ? 'Choose who is leaving.' : undefined,
    name: !leaver && !personName ? 'Enter a name.' : undefined,
    day: isValidDate(onDate) ? undefined : 'Choose a day.',
  };

  async function save() {
    setTried(true);
    if (errors.person || errors.name || errors.day || !personName) return;
    setBusy(true);
    const result = await run(
      async () => {
        const id = await api.saveJourney(organizationId, {
          ...(saved.current.id ? { id: saved.current.id } : {}),
          kind,
          memberId,
          personName,
          onDate,
          place: place.trim() || null,
        });
        saved.current.id = id;
        if (!journey && !leaver) {
          // One after the other, so the kit keeps this order.
          for (const label of kit.filter((k) => !saved.current.kit.includes(k))) {
            await api.saveKitItem(id, { label, assetId: null });
            saved.current.kit.push(label);
          }
        }
        return id;
      },
      { done: journey ? 'Saved' : `${personName} is planned` },
    );
    setBusy(false);
    if (result.ok) onSaved(result.value);
  }

  return (
    <Dialog
      open
      side="right"
      onClose={onClose}
      onSubmit={() => void save()}
      locked={busy}
      title={journey ? `Change ${journey.personName}` : 'Plan a joiner or leaver'}
      footer={
        <>
          <Button type="submit" busy={busy}>
            {journey ? 'Save' : 'Plan it'}
          </Button>
          <Button look="quiet" disabled={busy} onClick={onClose}>
            Cancel
          </Button>
        </>
      }
    >
      {!journey && (
        <FilterTabs
          label="Kind"
          on="white"
          value={kind}
          onChange={(next) => {
            setKind(next);
            setMemberId(null);
            saved.current = { id: undefined, kit: [] };
          }}
          tabs={[
            { value: 'leaver', label: 'Someone leaves' },
            { value: 'joiner', label: 'Someone starts' },
          ]}
        />
      )}
      {!leaver && !memberId && (
        <TextField
          label="Name"
          placeholder="First and last name"
          maxLength={120}
          value={name}
          onChange={setName}
          error={tried ? errors.name : undefined}
        />
      )}
      <PickList
        label={leaver ? 'Who is leaving' : 'Already in your team? (optional)'}
        placeholder="Name"
        options={people}
        value={memberId}
        onChange={setMemberId}
        error={tried ? errors.person : undefined}
        empty="Everyone in your team is planned already."
      />
      <TextField
        label={leaver ? 'Last day' : 'First day'}
        type="date"
        value={onDate}
        onChange={setOnDate}
        error={tried ? errors.day : undefined}
      />
      <TextField
        label="Place"
        optional
        placeholder="Berlin office"
        maxLength={120}
        value={place}
        onChange={setPlace}
      />
      {!journey && !leaver && (
        <fieldset className="min-w-0">
          <legend className="mb-1.5 font-semibold">Starter kit</legend>
          <div className="flex flex-wrap gap-2">
            {[...STARTER, 'Monitor', 'Headset', 'Key'].map((label) => (
              <label
                key={label}
                className="flex min-h-12 cursor-pointer items-center gap-2.5 rounded-[14px] bg-canvas px-4 font-semibold has-checked:bg-night has-checked:text-white has-focus-visible:outline-3 has-focus-visible:outline-offset-2 has-focus-visible:outline-orange"
              >
                <input
                  type="checkbox"
                  className="size-4 accent-orange"
                  checked={kit.includes(label)}
                  onChange={(e) =>
                    setKit(e.target.checked ? [...kit, label] : kit.filter((k) => k !== label))
                  }
                />
                {label}
              </label>
            ))}
          </div>
          <p className="mt-2 text-[15px] text-ink-muted">You choose the exact items next.</p>
        </fieldset>
      )}
    </Dialog>
  );
}
