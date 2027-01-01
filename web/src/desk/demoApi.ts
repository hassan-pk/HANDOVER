/**
 * The Desk without a server (`VITE_DEMO=1`) and for tests: the sample company in memory. Changes
 * last until the page is reloaded. It refuses what the database refuses, with the same codes.
 */
import { isValidDate, startOfDayInZone } from '../lib/dates';
import { AppError } from '../lib/errors';
import { hasRoleAtLeast } from '../lib/roles';
import type { DeskApi } from './api';
import { demoData, type DemoScenario } from './demoData';
import { encodeDemoToken } from './guestApi';
import { FORMER_CONTACT, partyOf } from './people';
import { conflictsFor } from './schedule';
import type { Case, Condition, DeskData, Entry, Item, Journey, Loan, LoanStatus } from './types';

/* A method that refuses by throwing must still answer with a promise, as the server's do. */
/* eslint-disable @typescript-eslint/require-await */

/** The steps of docs/desk.md. */
const NEXT: Record<LoanStatus, readonly LoanStatus[]> = {
  asked: ['approved', 'declined', 'cancelled'],
  approved: ['ready', 'asked', 'cancelled'],
  ready: ['approved', 'cancelled'],
  out: ['back'],
  back: [],
  declined: [],
  cancelled: [],
};

const fail = (code: string, details?: string) =>
  new AppError({ code: 'P0001', message: code, ...(details ? { details } : {}) });
const invalid = (details: string) => fail('VALIDATION_FAILED', details);

function found<T>(value: T | undefined): T {
  if (!value) throw new AppError({ code: 'PGRST116', message: 'not found' });
  return value;
}

/** `delay` lets the demo show its loading states; tests pass 0. */
export function createDemoApi(data: DeskData = demoData(), delay = 0): DeskApi {
  let ids = 0;
  let minutes = 0;
  const id = (kind: string) => `demo-${kind}-${(ids += 1)}`;
  /** Half past nine on the sample day, a minute later for each change, so the order is kept. */
  const now = () =>
    new Date(
      Date.parse(startOfDayInZone(data.today, data.timeZone)) + (570 + (minutes += 1)) * 60_000,
    ).toISOString();

  const loanOf = (loanId: string) => found(data.loans.find((l) => l.id === loanId));
  const itemOf = (assetId: string) => found(data.items.find((i) => i.id === assetId));
  const needManager = () => {
    if (!hasRoleAtLeast(data.me.role, 'manager')) throw fail('NOT_AUTHORIZED');
  };

  function checkDays(startsOn: string, dueOn: string) {
    if (!isValidDate(startsOn) || !isValidDate(dueOn)) throw invalid('Choose both days.');
    if (dueOn < startsOn) throw invalid('The last day is before the first.');
  }
  function checkFree(loan: Pick<Loan, 'assetId' | 'startsOn' | 'dueOn'>, ownId?: string) {
    const [clash] = conflictsFor(
      data.loans,
      loan.assetId,
      loan.startsOn,
      loan.dueOn,
      data.today,
      ownId,
    );
    if (clash) throw fail('LOAN_CONFLICT', `${partyOf(data, clash).name} has it on those days.`);
  }
  function release(item: Item, condition: Condition | null) {
    const broken = condition === 'damaged' || condition === 'unusable';
    item.status = broken ? 'maintenance' : 'available';
    item.holderMemberId = null;
    item.holderContactId = null;
    item.heldSince = null;
    if (condition) item.condition = condition;
  }

  const changes: Omit<DeskApi, 'load'> = {
    saveCompany: async (_org, company) => {
      needManager();
      const name = company.name.trim();
      if (!name) throw invalid('Enter a name.');
      const taken = data.companies.some(
        (c) => c.id !== company.id && c.name.toLowerCase() === name.toLowerCase(),
      );
      if (taken) throw new AppError({ code: '23505', message: 'duplicate' });
      const existing = data.companies.find((c) => c.id === company.id);
      if (existing) return Object.assign(existing, company, { name }).id;
      const created = { about: null, since: null, archivedAt: null, ...company, name };
      data.companies.push({ ...created, id: id('company') });
      return data.companies.at(-1)?.id ?? '';
    },

    saveContact: async (_org, contact) => {
      needManager();
      const name = contact.name.trim();
      if (!name) throw invalid('Enter a name.');
      if (contact.email && !/^\S+@\S+\.\S+$/.test(contact.email)) {
        throw invalid('The email address is not complete.');
      }
      const existing = data.contacts.find((c) => c.id === contact.id);
      if (existing) return Object.assign(existing, contact, { name }).id;
      const created = { companyId: null, title: null, email: null, phone: null, ...contact, name };
      data.contacts.push({ ...created, id: id('contact') });
      return data.contacts.at(-1)?.id ?? '';
    },

    eraseContact: async (contactId) => {
      needManager();
      const contact = found(data.contacts.find((c) => c.id === contactId));
      const loans = data.loans.filter((l) => l.contactId === contactId);
      if (loans.some((l) => l.status === 'out')) throw fail('CONTACT_HOLDS_ITEMS');
      Object.assign(contact, { name: FORMER_CONTACT, title: null, email: null, phone: null });
      data.entries = data.entries.filter((e) => e.contactId !== contactId);
      for (const loan of loans) {
        if (['asked', 'approved', 'ready'].includes(loan.status)) loan.status = 'cancelled';
        for (const signature of data.signatures) {
          if (signature.loanId !== loan.id) continue;
          Object.assign(signature, { signedName: FORMER_CONTACT, signature: null, note: null });
        }
      }
    },

    addEntry: async (_org, details) => {
      needManager();
      const owners = [details.companyId, details.contactId, details.memberId].filter(Boolean);
      if (owners.length !== 1) throw invalid('An entry belongs to one person or company.');
      if (!details.title.trim()) throw invalid('Write something first.');
      const entry: Entry = {
        body: null,
        validUntil: null,
        ...details,
        companyId: details.companyId ?? null,
        contactId: details.contactId ?? null,
        memberId: details.memberId ?? null,
        id: id('entry'),
        happenedAt: now(),
        createdByMemberId: data.me.memberId,
      };
      data.entries.unshift(entry);
      return entry.id;
    },

    askForLoan: async (_org, { book = false, purpose, ...wanted }) => {
      const manager = hasRoleAtLeast(data.me.role, 'manager');
      if (!manager && (book || wanted.memberId !== data.me.memberId)) throw fail('NOT_AUTHORIZED');
      if (Boolean(wanted.memberId) === Boolean(wanted.contactId)) {
        throw invalid('Choose who gets the item.');
      }
      checkDays(wanted.startsOn, wanted.dueOn);
      if (wanted.dueOn < data.today) throw invalid('These days are over.');
      if (['retired', 'lost'].includes(itemOf(wanted.assetId).status)) {
        throw fail('ASSET_NOT_AVAILABLE');
      }
      if (book) checkFree(wanted);
      const loan: Loan = {
        ...wanted,
        id: id('loan'),
        status: book ? 'approved' : 'asked',
        purpose: purpose?.trim() || null,
        createdByMemberId: data.me.memberId,
        note: null,
        outAt: null,
        backAt: null,
        conditionOut: null,
        conditionBack: null,
        handoverId: null,
        createdAt: now(),
      };
      data.loans.push(loan);
      return loan.id;
    },

    moveLoan: async (loanId, to, details = {}) => {
      const loan = loanOf(loanId);
      const own =
        loan.memberId === data.me.memberId && loan.status === 'asked' && to === 'cancelled';
      if (!own) needManager();
      if (loan.memberId && (to === 'out' || to === 'back')) throw fail('LOAN_NEEDS_HANDOVER');
      if (to === 'out') {
        throw fail('LOAN_STATE', 'The borrower signs first. Create a signing link for them.');
      }
      // The same step again changes only the item or the note.
      const again = to === loan.status && ['asked', 'approved', 'ready'].includes(to);
      if (!again && !NEXT[loan.status].includes(to)) throw fail('LOAN_STATE');
      const assetId = details.assetId ?? loan.assetId;
      const item = itemOf(assetId);
      if (to === 'approved' || to === 'ready') {
        checkFree({ ...loan, assetId }, loan.id);
      }
      if (to === 'back') {
        release(item, details.condition ?? null);
        loan.backAt = now();
        loan.conditionBack = item.condition;
      }
      loan.assetId = assetId;
      loan.status = to;
      if (details.note?.trim()) loan.note = details.note.trim();
    },

    extendLoan: async (loanId, dueOn) => {
      needManager();
      const loan = loanOf(loanId);
      if (!['approved', 'ready', 'out'].includes(loan.status)) throw fail('LOAN_STATE');
      checkDays(loan.startsOn, dueOn);
      if (dueOn < data.today) throw invalid('Choose today or a later day.');
      // Only the added days are checked: a late loan may be extended up to the next booking.
      checkFree({ ...loan, dueOn }, loan.id);
      loan.dueOn = dueOn;
    },

    createGuestLink: async (loanId, kind) => {
      needManager();
      const loan = loanOf(loanId);
      const expected = kind === 'out' ? ['approved', 'ready'] : ['out'];
      if (!loan.contactId || !expected.includes(loan.status)) throw fail('LOAN_STATE');
      const item = itemOf(loan.assetId);
      return {
        token: encodeDemoToken({
          kind,
          organizationName: data.organizationName,
          itemName: item.name,
          itemTag: item.tag,
          category: item.category,
          condition: item.condition,
          lenderName: data.me.name,
          borrowerName: partyOf(data, loan).person,
          dueOn: loan.dueOn,
          signedAt: null,
        }),
        expiresAt: new Date(Date.parse(now()) + 14 * 86_400_000).toISOString(),
      };
    },

    saveJourney: async (_org, journey) => {
      needManager();
      if (!journey.personName.trim()) throw invalid('Enter a name.');
      if (!isValidDate(journey.onDate)) throw invalid('Choose a day.');
      const existing = data.journeys.find((j) => j.id === journey.id);
      if (existing) return Object.assign(existing, journey).id;
      const created: Journey = {
        memberId: null,
        place: null,
        meetingAt: null,
        doneAt: null,
        ...journey,
        id: id('journey'),
        kit: [],
      };
      data.journeys.push(created);
      return created.id;
    },

    saveKitItem: async (journeyId, { id: kitId, label, assetId }) => {
      needManager();
      const journey = found(data.journeys.find((j) => j.id === journeyId));
      if (!label.trim()) throw invalid('Say what belongs in the kit.');
      const existing = journey.kit.find((k) => k.id === kitId);
      if (existing) return Object.assign(existing, { label, assetId }).id;
      const created = { id: id('kit'), label, assetId };
      journey.kit.push(created);
      return created.id;
    },
    removeKitItem: async (kitItemId) => {
      needManager();
      for (const journey of data.journeys) {
        journey.kit = journey.kit.filter((k) => k.id !== kitItemId);
      }
    },
    finishJourney: async (journeyId) => {
      needManager();
      const journey = found(data.journeys.find((j) => j.id === journeyId));
      if (
        journey.kind === 'leaver' &&
        journey.memberId &&
        data.items.some((i) => i.holderMemberId === journey.memberId)
      ) {
        throw fail('MEMBER_HOLDS_ASSETS');
      }
      journey.doneAt = now();
    },

    takeBack: async (assetId, { reason, note, condition }) => {
      needManager();
      const item = itemOf(assetId);
      const memberId = item.holderMemberId;
      if (!memberId) throw invalid('Nobody on your team holds this item.');
      if (!note.trim()) throw invalid('Write a short note for the record.');
      data.takeBacks.unshift({
        id: id('takeback'),
        assetId,
        memberId,
        reason,
        note: note.trim(),
        condition,
        createdByMemberId: data.me.memberId,
        createdAt: now(),
      });
      release(item, condition);
      if (reason === 'lost') item.status = 'lost';
      for (const loan of data.loans) {
        if (loan.assetId === assetId && loan.status === 'out') {
          loan.status = 'back';
          loan.backAt = now();
          loan.conditionBack = condition;
        }
      }
    },

    openCase: async (_org, details) => {
      needManager();
      if (!details.title.trim()) throw invalid('Say what is wrong.');
      const item = itemOf(details.assetId);
      const created: Case = {
        story: null,
        discrepancyId: null,
        conditionAfter: null,
        ...details,
        id: id('case'),
        conditionBefore: item.condition,
        status: 'open',
        decision: null,
        decisionNote: null,
        costCents: null,
        currency: 'EUR',
        supplierId: null,
        dueOn: null,
        openedAt: now(),
        closedAt: null,
      };
      if (details.conditionAfter) {
        item.condition = details.conditionAfter;
        if (['damaged', 'unusable'].includes(item.condition) && item.status === 'available') {
          item.status = 'maintenance';
        }
      }
      data.cases.unshift(created);
      return created.id;
    },
    decideCase: async (caseId, details) => {
      needManager();
      const open = found(data.cases.find((c) => c.id === caseId));
      if (open.status === 'closed') throw invalid('This case is closed.');
      Object.assign(open, {
        status: 'decided',
        decision: details.decision,
        decisionNote: details.note?.trim() || null,
        costCents: details.costCents ?? null,
        currency: details.currency ?? open.currency,
        supplierId: details.supplierId ?? null,
        dueOn: details.dueOn ?? null,
      });
      const item = itemOf(open.assetId);
      // Nobody can hand out an item that is being repaired; one that is with someone stays there.
      if (['repair', 'claim'].includes(details.decision) && item.status === 'available') {
        item.status = 'maintenance';
      }
    },
    closeCase: async (caseId, condition) => {
      needManager();
      const open = found(data.cases.find((c) => c.id === caseId));
      if (open.status === 'closed') throw invalid('This case is closed.');
      open.status = 'closed';
      open.closedAt = now();
      const item = itemOf(open.assetId);
      item.condition = condition;
      const otherCase = data.cases.some((c) => c.assetId === item.id && c.status !== 'closed');
      if (item.status === 'maintenance' && condition !== 'unusable' && !otherCase) {
        item.status = 'available';
      }
    },
  };

  const wait = () => new Promise<void>((done) => setTimeout(done, delay));
  // Every call answers later, as a server would. A failed one leaves the data as it was.
  const slow = Object.fromEntries(
    Object.entries(changes).map(([name, change]) => [
      name,
      async (...args: unknown[]) => {
        if (delay) await wait();
        return (change as (...a: unknown[]) => unknown)(...args);
      },
    ]),
  ) as unknown as typeof changes;

  return {
    async load() {
      if (delay) await wait();
      // A copy: React Query and the pages must see a new object, and must not change this one.
      return structuredClone(data);
    },
    ...slow,
  };
}

/** The scenario of this tab: `?demo=empty`, `member` or `long`. `?demo=sample` goes back. */
export function demoScenario(): DemoScenario {
  const known: readonly DemoScenario[] = ['sample', 'empty', 'member', 'long'];
  const asked = new URLSearchParams(window.location.search).get('demo');
  const key = 'handover.desk.demo';
  try {
    if (asked) sessionStorage.setItem(key, asked);
    return known.find((s) => s === sessionStorage.getItem(key)) ?? 'sample';
  } catch {
    return known.find((s) => s === asked) ?? 'sample';
  }
}
