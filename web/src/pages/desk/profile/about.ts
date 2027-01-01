import type { DirectoryRow } from '../../../desk/derive';
import { firstName } from '../../../desk/people';
import type { Message } from '../../../desk/scheduleMessages';
import type { DeskData } from '../../../desk/types';
import type { MessageAbout } from '../../../desk/ui/MessageDialog';

/** Which timeline a note about this row belongs to. */
export function aboutRow(row: Pick<DirectoryRow, 'kind' | 'id'>): MessageAbout {
  if (row.kind === 'company') return { companyId: row.id };
  return row.kind === 'contact' ? { contactId: row.id } : { memberId: row.id };
}

/** An empty letter with the greeting and the name already there. */
export function plainMessage(data: DeskData, person: string, email: string | null): Message {
  return {
    to: email,
    subject: data.organizationName,
    body: `Hello ${firstName(person)},\n\n\n\nThank you,\n${firstName(data.me.name)}\n${data.organizationName}`,
  };
}
