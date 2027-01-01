/**
 * Handover Desk: the shapes shared by the pages, the demo data and the Supabase adapter.
 * docs/desk.md explains the rules; supabase/migrations/20270102*.sql implements them.
 * Dates are ISO days (YYYY-MM-DD) in the organization's time zone; times are ISO timestamps.
 */
export type Condition = 'new' | 'good' | 'fair' | 'poor' | 'damaged' | 'unusable';
export type CompanyKind = 'contractor' | 'client' | 'supplier';

export interface Company {
  id: string;
  name: string;
  kind: CompanyKind;
  about: string | null;
  since: string | null;
  archivedAt: string | null;
}

export interface Contact {
  id: string;
  companyId: string | null;
  name: string;
  title: string | null;
  email: string | null;
  phone: string | null;
}

export interface Staff {
  memberId: string;
  name: string;
  email: string | null;
  role: 'owner' | 'admin' | 'manager' | 'member';
  title: string | null;
  department: string | null;
}

export interface Item {
  id: string;
  name: string;
  tag: string | null;
  category: string;
  status: 'available' | 'assigned' | 'maintenance' | 'retired' | 'lost';
  condition: Condition;
  locationName: string | null;
  /** Staff who hold it on the record. */
  holderMemberId: string | null;
  /** Set while it is lent to someone outside the organization. */
  holderContactId: string | null;
  /** When the present holder got it. */
  heldSince: string | null;
  warrantyUntil: string | null;
  /** The secret in the item's label (`handover://a/<token>`). Opens the item in the app. */
  qrToken?: string | null;
}

/** Someone who can borrow: staff or an outside contact. Exactly one id is set. */
export interface Borrower {
  memberId: string | null;
  contactId: string | null;
}

/** A request, a booking and a loan are one record that moves along this line. */
export type LoanStatus = 'asked' | 'approved' | 'ready' | 'out' | 'back' | 'declined' | 'cancelled';

export interface Loan extends Borrower {
  id: string;
  assetId: string;
  status: LoanStatus;
  startsOn: string;
  dueOn: string;
  purpose: string | null;
  /** The member who asked or lent it. */
  createdByMemberId: string;
  note: string | null;
  outAt: string | null;
  backAt: string | null;
  conditionOut: Condition | null;
  conditionBack: Condition | null;
  handoverId: string | null;
  createdAt: string;
}

export interface GuestSignature {
  id: string;
  loanId: string;
  kind: 'out' | 'back';
  signedName: string;
  /** PNG data URL, at most 60 kB. */
  signature: string | null;
  condition: Condition;
  note: string | null;
  signedAt: string;
}

export type EntryKind = 'note' | 'message' | 'call' | 'agreement';

/** What was said or agreed with a person or company. Exactly one of the three ids is set. */
export interface Entry {
  id: string;
  companyId: string | null;
  contactId: string | null;
  memberId: string | null;
  kind: EntryKind;
  title: string;
  body: string | null;
  validUntil: string | null;
  happenedAt: string;
  createdByMemberId: string | null;
}

export interface KitItem {
  id: string;
  label: string;
  assetId: string | null;
}

export interface Journey {
  id: string;
  kind: 'joiner' | 'leaver';
  memberId: string | null;
  personName: string;
  onDate: string;
  place: string | null;
  meetingAt: string | null;
  doneAt: string | null;
  /** Joiners only; what a leaver must return is what they hold. */
  kit: KitItem[];
}

export type TakeBackReason = 'left' | 'unreachable' | 'refused' | 'lost' | 'other';

/** A manager ended someone's custody without them. Never edited or deleted. */
export interface TakeBack {
  id: string;
  assetId: string;
  memberId: string;
  reason: TakeBackReason;
  note: string;
  condition: Condition | null;
  createdByMemberId: string;
  createdAt: string;
}

export type CaseDecision = 'repair' | 'claim' | 'keep' | 'replace' | 'settled';

export interface Case {
  id: string;
  assetId: string;
  title: string;
  story: string | null;
  discrepancyId: string | null;
  conditionBefore: Condition | null;
  conditionAfter: Condition | null;
  status: 'open' | 'decided' | 'closed';
  decision: CaseDecision | null;
  decisionNote: string | null;
  costCents: number | null;
  currency: string;
  supplierId: string | null;
  dueOn: string | null;
  openedAt: string;
  closedAt: string | null;
}

/** Everything the Desk needs, loaded once per organization and refreshed after a change. */
export interface DeskData {
  today: string;
  me: Staff;
  organizationName: string;
  timeZone: string;
  staff: Staff[];
  /** People who left, so that records can name them. Never offer them as borrowers. */
  formerStaff?: Staff[];
  companies: Company[];
  contacts: Contact[];
  items: Item[];
  loans: Loan[];
  entries: Entry[];
  journeys: Journey[];
  cases: Case[];
  takeBacks: TakeBack[];
  signatures: GuestSignature[];
}

/** What a guest sees behind a signing link. Nothing else about the organization leaks. */
export interface GuestView {
  kind: 'out' | 'back';
  organizationName: string;
  itemName: string;
  itemTag: string | null;
  category: string;
  condition: Condition;
  lenderName: string;
  borrowerName: string;
  dueOn: string;
  signedAt: string | null;
}

export interface EarlyAccessRequest {
  id: string;
  name: string;
  email: string;
  company: string;
  handsOver: string[];
  teamSize: '1-3' | '4-10' | '11-250' | '250+';
  status: 'new' | 'invited' | 'joined' | 'declined';
  createdAt: string;
}

/** Counts only. The console never receives items, names, photos or signatures of a customer. */
export interface HqAccount {
  organizationId: string;
  name: string;
  plan: 'free' | 'pro' | 'business' | 'enterprise';
  createdAt: string;
  members: number;
  memberLimit: number | null;
  items: number;
  itemLimit: number | null;
  handovers: number;
  handovers30d: number;
  paymentProblem: boolean;
  lastActivityAt: string | null;
}

export interface HqData {
  accounts: HqAccount[];
  requests: EarlyAccessRequest[];
}
