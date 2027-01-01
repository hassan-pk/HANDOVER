import type { Condition } from '../../desk/types';
import { SCALE } from '../../desk/ui/condition';

/** The same descriptions as the app (core/ui strings.xml). */
export const CONDITION_TEXT: Record<Condition, string> = {
  new: 'Unused, no marks',
  good: 'Works, light signs of use',
  fair: 'Works, clearly worn',
  poor: 'Works with problems',
  damaged: 'Broken in part, needs repair',
  unusable: 'Does not work',
};

export function isWorse(now: Condition, before: Condition): boolean {
  return SCALE.indexOf(now) < SCALE.indexOf(before);
}

/** "Friday 8 January", with the year when it is not this one. `date` is YYYY-MM-DD. */
export function longDay(date: string, now: Date = new Date()): string {
  const day = new Date(`${date}T00:00:00Z`);
  return new Intl.DateTimeFormat('en-GB', {
    weekday: 'long',
    day: 'numeric',
    month: 'long',
    timeZone: 'UTC',
    ...(day.getUTCFullYear() === now.getFullYear() ? {} : { year: 'numeric' }),
  }).format(day);
}

/** "4 January 2027 at 09:12" in the phone's own time zone. */
export function moment(iso: string): string {
  return new Intl.DateTimeFormat('en-GB', { dateStyle: 'long', timeStyle: 'short' }).format(
    new Date(iso),
  );
}

export function initials(name: string): string {
  const parts = name.trim().split(/\s+/).filter(Boolean);
  const first = parts[0]?.[0] ?? '?';
  const last = parts.length > 1 ? (parts[parts.length - 1]?.[0] ?? '') : '';
  return (first + last).toUpperCase();
}
