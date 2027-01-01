import { useState } from 'react';
import { addDays, isValidDate } from '../../../lib/dates';
import { downloadBlob } from '../../../lib/qr';
import { useDesk } from '../../../desk/deskContext';
import { firstName } from '../../../desk/people';
import { longDay, shortDay, weekday } from '../../../desk/schedule';
import { itemTitle, localTime, meetingIcs, zonedTime } from '../../../desk/scheduleMessages';
import type { Item, Journey } from '../../../desk/types';
import { Button, MessageDialog, Panel, TextField } from '../../../desk/ui';

interface Slot {
  day: string;
  time: string;
}

/** The afternoon before the last day, and the last morning. Days that are over are left out. */
function slotsFor(journey: Journey, today: string): Slot[] {
  return [
    { day: addDays(journey.onDate, -1), time: '15:00' },
    { day: journey.onDate, time: '10:00' },
    { day: journey.onDate, time: '11:30' },
  ].filter((slot) => slot.day > today);
}

/** One meeting for everything: a time, a file for the calendar and a finished invitation. */
export function MeetingCard({ journey, items }: { journey: Journey; items: readonly Item[] }) {
  const { data, api, organizationId, run } = useDesk();
  const { today, timeZone } = data;
  const first = firstName(journey.personName);
  const slots = slotsFor(journey, today);
  const [slot, setSlot] = useState<Slot | null>(slots[1] ?? slots[0] ?? null);
  const [own, setOwn] = useState<Slot>({
    day: journey.onDate > today ? journey.onDate : today,
    time: '10:00',
  });
  const [changing, setChanging] = useState(journey.meetingAt === null);
  const [busy, setBusy] = useState(false);
  const [writing, setWriting] = useState(false);
  const chosen = slot ?? own;
  const valid = isValidDate(chosen.day) && /^\d\d:\d\d$/.test(chosen.time);

  async function save() {
    if (!valid) return;
    setBusy(true);
    const result = await run(
      () =>
        api.saveJourney(organizationId, {
          id: journey.id,
          kind: journey.kind,
          personName: journey.personName,
          onDate: journey.onDate,
          meetingAt: zonedTime(chosen.day, chosen.time, timeZone),
        }),
      { done: `The meeting is on ${weekday(chosen.day)} at ${chosen.time}` },
    );
    setBusy(false);
    if (result.ok) setChanging(false);
  }

  const bring = items.map((item) => `- ${itemTitle(item)}`).join('\n');
  if (journey.meetingAt && !changing) {
    const at = localTime(journey.meetingAt, timeZone);
    const meetingAt = journey.meetingAt;
    return (
      <Panel className="gap-3.5!" title="One meeting for everything">
        <div className="rounded-[18px] bg-blue px-5 py-4 text-white">
          <span className="text-[15px]">{longDay(at.day, today)}</span>
          <strong className="block text-[28px] leading-tight">{at.time}</strong>
          {journey.place && <span className="text-[15px]">{journey.place}</span>}
        </div>
        <div className="flex flex-wrap gap-2 *:flex-1 *:basis-36">
          <Button onClick={() => setWriting(true)}>Write to {first}</Button>
          <Button
            look="soft"
            onClick={() => {
              const text = meetingIcs({
                uid: journey.id,
                startsAt: meetingAt,
                minutes: 30,
                title: `Return of items: ${journey.personName}`,
                description: `To bring, with chargers and covers:\n${bring}`,
                place: journey.place,
                now: new Date().toISOString(),
              });
              downloadBlob(
                new Blob([text], { type: 'text/calendar;charset=utf-8' }),
                `return-${at.day}.ics`,
              );
            }}
          >
            Add to calendar
          </Button>
        </div>
        <Button look="quiet" size="sm" onClick={() => setChanging(true)}>
          Change the time
        </Button>
        <MessageDialog
          open={writing}
          reminder={false}
          name={journey.personName}
          about={journey.memberId ? { memberId: journey.memberId } : null}
          message={{
            to: data.staff.find((s) => s.memberId === journey.memberId)?.email ?? null,
            subject: `Returning your items on ${shortDay(at.day, today)}`,
            body: `Hello ${first},\n\nlet’s meet on ${longDay(at.day, today)} at ${at.time}${
              journey.place ? `, ${journey.place}` : ''
            }, to check everything in together.\n\nPlease bring, with chargers and covers:\n${bring}\n\nHave the Handover app on your phone, so that we can both sign.\n\nThank you,\n${data.me.name}`,
          }}
          onClose={() => setWriting(false)}
        />
      </Panel>
    );
  }

  return (
    <Panel className="gap-3.5!" title="One meeting for everything">
      <div role="group" aria-label="Meeting time" className="grid grid-cols-3 gap-2">
        {slots.map((s) => (
          <button
            key={s.day + s.time}
            type="button"
            aria-pressed={slot?.day === s.day && slot.time === s.time}
            onClick={() => setSlot(s)}
            className="rounded-[18px] bg-canvas px-1 py-3.5 leading-tight hover:bg-blue-50 aria-pressed:bg-blue aria-pressed:text-white"
          >
            <span className="text-sm">{shortDay(s.day, today).replace(/ \w+( \d+)?$/, '')}</span>
            <strong className="block text-[21px]">{s.time}</strong>
          </button>
        ))}
        <button
          type="button"
          aria-pressed={slot === null}
          onClick={() => setSlot(null)}
          className="col-span-3 min-h-11 rounded-[14px] bg-canvas px-3 font-semibold hover:bg-blue-50 aria-pressed:bg-blue aria-pressed:text-white"
        >
          Another time
        </button>
      </div>
      {slot === null && (
        <div className="grid grid-cols-[1.4fr_1fr] gap-2.5">
          <TextField
            label="Day"
            type="date"
            min={today}
            value={own.day}
            onChange={(day) => setOwn({ ...own, day })}
          />
          <TextField
            label="Time"
            type="time"
            value={own.time}
            onChange={(time) => setOwn({ ...own, time })}
          />
        </div>
      )}
      <p className="text-ink-soft">
        Then you can write to {first} with the list of what to bring, and put it in your calendar.
      </p>
      <div className="flex gap-2">
        <Button className="flex-1" busy={busy} disabled={!valid} onClick={() => void save()}>
          {valid ? `Set ${weekday(chosen.day)} at ${chosen.time}` : 'Choose a day and a time'}
        </Button>
        {journey.meetingAt && (
          <Button look="quiet" disabled={busy} onClick={() => setChanging(false)}>
            Cancel
          </Button>
        )}
      </div>
    </Panel>
  );
}
