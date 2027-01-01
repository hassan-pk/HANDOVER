/** Names, initials and avatar colours. One person looks the same on every page. */
import type { Borrower, Company, Contact, DeskData, Item } from './types';

/** "Jonas Weber" gives JW, "Nordbau" gives NO, "Haus Morgen Immobilien" gives HM. */
export function initials(name: string): string {
  const words = name
    .trim()
    .split(/[\s\-_.,&+/]+/)
    .filter((w) => /[\p{L}\p{N}]/u.test(w));
  const [first, second] = words;
  if (!first) return '?';
  const letters = second
    ? [Array.from(first)[0], Array.from(second)[0]]
    : Array.from(first).slice(0, 2);
  return letters.join('').toLocaleUpperCase();
}

const FACES = ['#C9F0E4', '#FFD9CB', '#FFE9A8', '#CFDDFF', '#E6EAF4'] as const;
/** The signed-in person is always the darker yellow. */
export const MY_FACE = '#E0A100';

/** A flat colour that depends only on the name (FNV hash; the start value is arbitrary). */
export function faceColor(name: string): string {
  let hash = 5678294;
  for (let i = 0; i < name.length; i += 1) {
    hash = Math.imul(hash ^ name.charCodeAt(i), 16777619) >>> 0;
  }
  hash ^= hash >>> 15;
  return FACES[(hash >>> 0) % FACES.length] ?? FACES[0];
}

/** What is left of a contact whose personal details were erased. */
export const FORMER_CONTACT = 'Former contact';
export const isErased = (contact: Pick<Contact, 'name'>) => contact.name === FORMER_CONTACT;

export const firstName = (name: string) => name.trim().split(/\s+/)[0] ?? name;

/** "Jonas’ kit" and "Mia’s kit". */
export const possessive = (name: string) => (/s$/i.test(name) ? `${name}’` : `${name}’s`);

export interface Party {
  /** The company when there is one, otherwise the person. */
  name: string;
  /** The person to talk to. */
  person: string;
  email: string | null;
  company: Company | null;
  /** Their profile page. */
  href: string;
  me: boolean;
}

export const profileHref = (kind: 'staff' | 'contact' | 'company', id: string) =>
  `/people/${kind}/${id}`;

/** Someone on the team, or someone who was. */
export const staffById = (data: DeskData, memberId: string | null) =>
  data.staff.find((s) => s.memberId === memberId) ??
  data.formerStaff?.find((s) => s.memberId === memberId);

/** Who borrowed or holds something, whatever side they are on. */
export function partyOf(data: DeskData, borrower: Borrower): Party {
  if (borrower.memberId) {
    const staff = staffById(data, borrower.memberId);
    const name = staff?.name ?? 'Former colleague';
    return {
      name,
      person: name,
      email: staff?.email ?? null,
      company: null,
      href: profileHref('staff', borrower.memberId),
      me: borrower.memberId === data.me.memberId,
    };
  }
  const contact = data.contacts.find((c) => c.id === borrower.contactId);
  const company = data.companies.find((c) => c.id === contact?.companyId) ?? null;
  const person = contact?.name ?? FORMER_CONTACT;
  return {
    name: company?.name ?? person,
    person,
    email: contact?.email ?? null,
    company,
    href: company
      ? profileHref('company', company.id)
      : borrower.contactId
        ? profileHref('contact', borrower.contactId)
        : '/people',
    me: false,
  };
}

export const holderOf = (item: Item): Borrower => ({
  memberId: item.holderMemberId,
  contactId: item.holderContactId,
});
