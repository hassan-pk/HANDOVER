import { firstName, partyOf } from '../../../desk/people';
import { longDay } from '../../../desk/schedule';
import { holdings } from '../../../desk/scheduleJourney';
import { itemTitle, type Message } from '../../../desk/scheduleMessages';
import type { Borrower, DeskData, Journey } from '../../../desk/types';
import type { MessageAbout } from '../../../desk/ui/MessageDialog';

/** The timeline a message about a loan belongs to: the company when there is one. */
export function aboutOf(data: DeskData, borrower: Borrower): MessageAbout | null {
  if (borrower.memberId) return { memberId: borrower.memberId };
  const { company } = partyOf(data, borrower);
  if (company) return { companyId: company.id };
  return borrower.contactId ? { contactId: borrower.contactId } : null;
}

/** Asks someone who leaves to bring everything, with the list of what they have. */
export function leaverMessage(data: DeskData, journey: Journey): Message {
  const items = holdings(data.items, journey.memberId).map((i) => `- ${itemTitle(i)}`);
  const staff = data.staff.find((s) => s.memberId === journey.memberId);
  const place = journey.place ? ` Place: ${journey.place}.` : '';
  return {
    to: staff?.email ?? null,
    subject: 'Your items before you leave',
    body: [
      `Hello ${firstName(journey.personName)},`,
      `your last day is ${longDay(journey.onDate)}. Please bring these items, with their chargers and cases:`,
      items.join('\n'),
      `When would suit you?${place}`,
      `Thank you,\n${firstName(data.me.name)}\n${data.organizationName}`,
    ].join('\n\n'),
  };
}
