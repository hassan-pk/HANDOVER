import type {
  Borrower,
  Case,
  CaseDecision,
  Company,
  Condition,
  Contact,
  DeskData,
  EarlyAccessRequest,
  Entry,
  GuestView,
  HqData,
  Journey,
  Loan,
  LoanStatus,
  TakeBackReason,
} from './types';

/** Implemented twice: `supabaseApi.ts` (real) and `demoApi.ts` (in memory, for VITE_DEMO=1 and tests). */
export interface DeskApi {
  load(organizationId: string): Promise<DeskData>;

  saveCompany(
    organizationId: string,
    company: Partial<Company> & Pick<Company, 'name' | 'kind'>,
  ): Promise<string>;
  saveContact(
    organizationId: string,
    contact: Partial<Contact> & Pick<Contact, 'name'>,
  ): Promise<string>;
  /**
   * Removes an outside contact's personal details, signatures and entries for good; loans stay as
   * "Former contact". CONTACT_HOLDS_ITEMS while they still have something.
   */
  eraseContact(contactId: string): Promise<void>;
  addEntry(
    organizationId: string,
    entry: Pick<Entry, 'kind' | 'title'> &
      Partial<Pick<Entry, 'body' | 'companyId' | 'contactId' | 'memberId' | 'validUntil'>>,
  ): Promise<string>;

  /** Creates it as `asked`, or as `approved` with `book: true` (managers). Clashes raise LOAN_CONFLICT. */
  askForLoan(
    organizationId: string,
    loan: Borrower &
      Pick<Loan, 'assetId' | 'startsOn' | 'dueOn'> & { purpose?: string; book?: boolean },
  ): Promise<string>;
  /** `assetId` swaps the item, e.g. to offer a free one instead. */
  moveLoan(
    loanId: string,
    to: LoanStatus,
    details?: { note?: string; assetId?: string; condition?: Condition },
  ): Promise<void>;
  extendLoan(loanId: string, dueOn: string): Promise<void>;
  /** A link the guest can sign without an account. Valid 14 days; a new link ends the previous one. */
  createGuestLink(
    loanId: string,
    kind: 'out' | 'back',
  ): Promise<{ token: string; expiresAt: string }>;

  saveJourney(
    organizationId: string,
    journey: Partial<Omit<Journey, 'kit'>> & Pick<Journey, 'kind' | 'personName' | 'onDate'>,
  ): Promise<string>;
  saveKitItem(
    journeyId: string,
    item: { id?: string; label: string; assetId: string | null },
  ): Promise<string>;
  removeKitItem(kitItemId: string): Promise<void>;
  finishJourney(journeyId: string): Promise<void>;
  /** Ends a member's custody without them. Manager or above; recorded for good. */
  takeBack(
    assetId: string,
    details: { reason: TakeBackReason; note: string; condition: Condition | null },
  ): Promise<void>;

  openCase(
    organizationId: string,
    details: Pick<Case, 'assetId' | 'title'> &
      Partial<Pick<Case, 'story' | 'discrepancyId' | 'conditionAfter'>>,
  ): Promise<string>;
  decideCase(
    caseId: string,
    details: {
      decision: CaseDecision;
      note?: string;
      costCents?: number | null;
      /** ISO 4217 code of the cost; unchanged when left out. */
      currency?: string;
      supplierId?: string | null;
      dueOn?: string | null;
    },
  ): Promise<void>;
  closeCase(caseId: string, condition: Condition): Promise<void>;
}

/** Used without signing in. */
export interface GuestApi {
  view(token: string): Promise<GuestView>;
  sign(
    token: string,
    details: { name: string; signature: string | null; condition: Condition; note?: string },
  ): Promise<void>;
}

/** Only for rows in `platform_admins`. */
export interface HqApi {
  isAdmin(): Promise<boolean>;
  load(): Promise<HqData>;
  setRequestStatus(id: string, status: EarlyAccessRequest['status']): Promise<void>;
}
