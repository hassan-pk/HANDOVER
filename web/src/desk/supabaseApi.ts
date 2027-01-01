/** The real DeskApi: one RPC per method (docs/desk.md lists them). */
import { getSupabase } from '../lib/supabase';
import { AppError } from '../lib/errors';
import { text, toPayload } from '../lib/decode';
import type { DeskFunctions } from '../lib/database.types';
import type { DeskApi } from './api';
import { deskData, guestLink } from './decoders';

/** Calls an RPC and hands back whatever it answered, or throws an AppError with a friendly text. */
export async function callRpc<Name extends keyof DeskFunctions>(
  name: Name,
  args: DeskFunctions[Name]['Args'],
): Promise<unknown> {
  const { data, error } = await getSupabase().rpc(name, args as never);
  if (error) throw new AppError(error);
  return data;
}

export const supabaseApi: DeskApi = {
  async load(organizationId) {
    return deskData(await callRpc('desk_data', { p_organization_id: organizationId }), '');
  },

  async saveCompany(organizationId, company) {
    const p = toPayload({ ...company, organizationId });
    return text(await callRpc('save_company', { p }), 'save_company');
  },
  async saveContact(organizationId, contact) {
    const p = toPayload({ ...contact, organizationId });
    return text(await callRpc('save_contact', { p }), 'save_contact');
  },
  async eraseContact(contactId: string) {
    await callRpc('erase_contact', { p_contact_id: contactId });
  },
  async addEntry(organizationId, entry) {
    const p = toPayload({ ...entry, organizationId });
    return text(await callRpc('add_contact_entry', { p }), 'add_contact_entry');
  },

  async askForLoan(organizationId, loan) {
    const p = toPayload({ ...loan, organizationId });
    return text(await callRpc('ask_for_loan', { p }), 'ask_for_loan');
  },
  async moveLoan(loanId, to, details = {}) {
    await callRpc('move_loan', { p_loan_id: loanId, p_to: to, p: toPayload(details) });
  },
  async extendLoan(loanId, dueOn) {
    await callRpc('extend_loan', { p_loan_id: loanId, p_due_on: dueOn });
  },
  async createGuestLink(loanId, kind) {
    return guestLink(
      await callRpc('create_loan_link', { p_loan_id: loanId, p_kind: kind }),
      'create_loan_link',
    );
  },

  async saveJourney(organizationId, journey) {
    const p = toPayload({ ...journey, organizationId });
    return text(await callRpc('save_journey', { p }), 'save_journey');
  },
  async saveKitItem(journeyId, item) {
    const p = toPayload({ ...item, journeyId });
    return text(await callRpc('save_journey_item', { p }), 'save_journey_item');
  },
  async removeKitItem(kitItemId) {
    await callRpc('remove_journey_item', { p_id: kitItemId });
  },
  async finishJourney(journeyId) {
    await callRpc('finish_journey', { p_id: journeyId });
  },
  async takeBack(assetId, details) {
    await callRpc('take_back_asset', { p_asset_id: assetId, p: toPayload(details) });
  },

  async openCase(organizationId, details) {
    const p = toPayload({ ...details, organizationId });
    return text(await callRpc('open_case', { p }), 'open_case');
  },
  async decideCase(caseId, details) {
    await callRpc('decide_case', { p_case_id: caseId, p: toPayload(details) });
  },
  async closeCase(caseId, condition) {
    await callRpc('close_case', { p_case_id: caseId, p_condition: condition });
  },
};
