import { Avatar, ItemArt, Tag } from '../ui';
import type { DeskData, Item } from '../types';
import { whereText } from './loanText';
import type { PickOption } from './PickList';

/** Items as choices, with where they are. */
export function itemOptions(data: DeskData, items: readonly Item[]): PickOption[] {
  return items.map((item) => ({
    id: item.id,
    title: item.name,
    sub: [item.tag, whereText(data, item)].filter(Boolean).join(', '),
    words: item.category,
    face: (
      <span className="grid h-11 w-12 shrink-0 place-items-center">
        <ItemArt category={item.category} name={item.name} className="max-h-9 w-full" />
      </span>
    ),
  }));
}

const MEMBER = 'member:';
const CONTACT = 'contact:';

/** Colleagues and outside contacts in one list. The ids carry which of the two it is. */
export function borrowerOptions(data: DeskData): PickOption[] {
  return [
    ...data.staff.map((s) => ({
      id: MEMBER + s.memberId,
      title: s.name,
      sub: s.title ?? s.department ?? 'Colleague',
      words: 'colleague staff',
      face: <Avatar name={s.name} size={40} me={s.memberId === data.me.memberId} />,
    })),
    ...data.contacts
      .filter((c) => !data.companies.find((o) => o.id === c.companyId)?.archivedAt)
      .map((c) => {
        const company = data.companies.find((o) => o.id === c.companyId);
        return {
          id: CONTACT + c.id,
          title: c.name,
          sub: company?.name ?? c.title ?? 'Outside your organization',
          words: company?.kind ?? '',
          face: <Avatar name={company?.name ?? c.name} size={40} />,
          tag: <Tag>Outside</Tag>,
        };
      }),
  ];
}

export function borrowerKey(b: { memberId?: string | null; contactId?: string | null }) {
  if (b.memberId) return MEMBER + b.memberId;
  return b.contactId ? CONTACT + b.contactId : null;
}

export function borrowerFrom(key: string) {
  return key.startsWith(MEMBER)
    ? { memberId: key.slice(MEMBER.length), contactId: null }
    : { memberId: null, contactId: key.slice(CONTACT.length) };
}
