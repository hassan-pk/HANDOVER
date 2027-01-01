/** The server's answers (docs/desk.md) as the contract types. Shared by the adapters. */
import {
  count,
  day,
  flag,
  listOf,
  nullable,
  object,
  oneOf,
  optional,
  png,
  text,
  time,
  type Decoder,
} from '../lib/decode';
import type {
  Case,
  Company,
  Contact,
  DeskData,
  Entry,
  GuestSignature,
  GuestView,
  HqData,
  Item,
  Journey,
  Loan,
  Staff,
  TakeBack,
} from './types';

const condition = oneOf('new', 'good', 'fair', 'poor', 'damaged', 'unusable');

const staff: Decoder<Staff> = object({
  memberId: text,
  name: text,
  email: nullable(text),
  role: oneOf('owner', 'admin', 'manager', 'member'),
  title: nullable(text),
  department: nullable(text),
});

const company: Decoder<Company> = object({
  id: text,
  name: text,
  kind: oneOf('contractor', 'client', 'supplier'),
  about: nullable(text),
  since: nullable(day),
  archivedAt: nullable(time),
});

const contact: Decoder<Contact> = object({
  id: text,
  companyId: nullable(text),
  name: text,
  title: nullable(text),
  email: nullable(text),
  phone: nullable(text),
});

const item: Decoder<Item> = object({
  id: text,
  name: text,
  tag: nullable(text),
  category: text,
  status: oneOf('available', 'assigned', 'maintenance', 'retired', 'lost'),
  condition,
  locationName: nullable(text),
  holderMemberId: nullable(text),
  holderContactId: nullable(text),
  heldSince: nullable(time),
  warrantyUntil: nullable(day),
  // Left out for members, who may not print labels.
  qrToken: optional(nullable(text)),
});

const loan: Decoder<Loan> = object({
  id: text,
  assetId: text,
  memberId: nullable(text),
  contactId: nullable(text),
  status: oneOf('asked', 'approved', 'ready', 'out', 'back', 'declined', 'cancelled'),
  startsOn: day,
  dueOn: day,
  purpose: nullable(text),
  createdByMemberId: text,
  note: nullable(text),
  outAt: nullable(time),
  backAt: nullable(time),
  conditionOut: nullable(condition),
  conditionBack: nullable(condition),
  handoverId: nullable(text),
  createdAt: time,
});

const entry: Decoder<Entry> = object({
  id: text,
  companyId: nullable(text),
  contactId: nullable(text),
  memberId: nullable(text),
  kind: oneOf('note', 'message', 'call', 'agreement'),
  title: text,
  body: nullable(text),
  validUntil: nullable(day),
  happenedAt: time,
  createdByMemberId: nullable(text),
});

const journey: Decoder<Journey> = object({
  id: text,
  kind: oneOf('joiner', 'leaver'),
  memberId: nullable(text),
  personName: text,
  onDate: day,
  place: nullable(text),
  meetingAt: nullable(time),
  doneAt: nullable(time),
  kit: listOf(object({ id: text, label: text, assetId: nullable(text) })),
});

const takeBack: Decoder<TakeBack> = object({
  id: text,
  assetId: text,
  memberId: text,
  reason: oneOf('left', 'unreachable', 'refused', 'lost', 'other'),
  note: text,
  condition: nullable(condition),
  createdByMemberId: text,
  createdAt: time,
});

const assetCase: Decoder<Case> = object({
  id: text,
  assetId: text,
  title: text,
  story: nullable(text),
  discrepancyId: nullable(text),
  conditionBefore: nullable(condition),
  conditionAfter: nullable(condition),
  status: oneOf('open', 'decided', 'closed'),
  decision: nullable(oneOf('repair', 'claim', 'keep', 'replace', 'settled')),
  decisionNote: nullable(text),
  costCents: nullable(count),
  currency: text,
  supplierId: nullable(text),
  dueOn: nullable(day),
  openedAt: time,
  closedAt: nullable(time),
});

const signature: Decoder<GuestSignature> = object({
  id: text,
  loanId: text,
  kind: oneOf('out', 'back'),
  signedName: text,
  signature: nullable(png),
  condition,
  note: nullable(text),
  signedAt: time,
});

export const deskData: Decoder<DeskData> = object({
  today: day,
  me: staff,
  organizationName: text,
  timeZone: text,
  staff: listOf(staff),
  formerStaff: optional(listOf(staff)),
  companies: listOf(company),
  contacts: listOf(contact),
  items: listOf(item),
  loans: listOf(loan),
  entries: listOf(entry),
  journeys: listOf(journey),
  cases: listOf(assetCase),
  takeBacks: listOf(takeBack),
  signatures: listOf(signature),
});

export const guestLink: Decoder<{ token: string; expiresAt: string }> = object({
  token: text,
  expiresAt: time,
});

export const guestView: Decoder<GuestView> = object({
  kind: oneOf('out', 'back'),
  organizationName: text,
  itemName: text,
  itemTag: nullable(text),
  category: text,
  condition,
  lenderName: text,
  borrowerName: text,
  dueOn: day,
  signedAt: nullable(time),
});

export const hqData: Decoder<HqData> = object({
  accounts: listOf(
    object({
      organizationId: text,
      name: text,
      plan: oneOf('free', 'pro', 'business', 'enterprise'),
      createdAt: time,
      members: count,
      memberLimit: nullable(count),
      items: count,
      itemLimit: nullable(count),
      handovers: count,
      handovers30d: count,
      paymentProblem: flag,
      lastActivityAt: nullable(time),
    }),
  ),
  requests: listOf(
    object({
      id: text,
      name: text,
      email: text,
      company: text,
      handsOver: listOf(text),
      teamSize: oneOf('1-3', '4-10', '11-250', '250+'),
      status: oneOf('new', 'invited', 'joined', 'declined'),
      createdAt: time,
    }),
  ),
});
