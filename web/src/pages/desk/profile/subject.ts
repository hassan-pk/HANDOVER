import { plural, type DirectoryRow } from '../../../desk/derive';
import { partyOf } from '../../../desk/people';
import { bookingAtRisk, daysLate, longDay, weekday } from '../../../desk/schedule';
import type { Company, Contact, DeskData, Staff } from '../../../desk/types';

/** Whose page it is, with the ids of everyone whose loans belong to it. */
export type Subject = { ids: string[] } & (
  | { kind: 'company'; company: Company; people: Contact[] }
  | { kind: 'contact'; contact: Contact; company: Company | null }
  | { kind: 'staff'; staff: Staff }
);

export function findSubject(data: DeskData, kind?: string, id?: string): Subject | null {
  if (kind === 'company') {
    const company = data.companies.find((c) => c.id === id);
    if (!company) return null;
    const people = data.contacts.filter((c) => c.companyId === company.id);
    return { kind, company, people, ids: people.map((p) => p.id) };
  }
  if (kind === 'contact') {
    const contact = data.contacts.find((c) => c.id === id);
    if (!contact) return null;
    const company = data.companies.find((c) => c.id === contact.companyId) ?? null;
    return { kind, contact, company, ids: [contact.id] };
  }
  const staff = kind === 'staff' ? data.staff.find((s) => s.memberId === id) : undefined;
  return staff ? { kind: 'staff', staff, ids: [staff.memberId] } : null;
}

const month = (day: string) =>
  new Intl.DateTimeFormat('en-GB', { month: 'long', year: 'numeric', timeZone: 'UTC' }).format(
    new Date(`${day}T00:00:00Z`),
  );

const COMPANY = { contractor: 'Contractor', client: 'Client', supplier: 'Supplier' } as const;

/** The line under the name. */
export function introOf(subject: Subject): string {
  switch (subject.kind) {
    case 'company': {
      const { kind, since, about } = subject.company;
      const first = since ? `${COMPANY[kind]} since ${month(since)}.` : `${COMPANY[kind]}.`;
      return [first, about && `${about.replace(/\.$/, '')}.`].filter(Boolean).join(' ');
    }
    case 'contact':
      return [subject.contact.title, subject.company && `at ${subject.company.name}`]
        .filter(Boolean)
        .join(' ');
    case 'staff':
      return [subject.staff.title, subject.staff.department].filter(Boolean).join(', ');
  }
}

/** The sentence next to the actions: what is late and who waits for it, or how things stand. */
export function headlineOf(data: DeskData, row: Pick<DirectoryRow, 'holding' | 'note'>): string {
  const late = row.holding.filter((h) => h.late);
  const [first] = late;
  if (!first?.loan) return row.note;
  if (late.length > 1)
    return `${late.length} items are late, the oldest since ${longDay(first.loan.dueOn)}.`;
  const next = bookingAtRisk(data.loans, first.loan, data.today);
  const days = plural(daysLate(first.loan, data.today), 'day');
  const need = !next
    ? ''
    : next.startsOn <= data.today
      ? `, and ${partyOf(data, next).name} is waiting for it`
      : `, and ${partyOf(data, next).name} needs it on ${weekday(next.startsOn)}`;
  return `The ${first.item.name} is ${days} late${need}.`;
}
