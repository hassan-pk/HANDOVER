import type {
  AckDecision,
  DiscrepancyType,
  HandoverAcknowledgementRow,
  HandoverRow,
  HandoverStatus,
  HandoverType,
  MemberRole,
} from './database.types';
import type { Tone } from '../components/tones';
import { hasRoleAtLeast } from './roles';

export const HANDOVER_TYPE_LABEL: Record<HandoverType, string> = {
  issue: 'Issue',
  transfer: 'Transfer',
  return: 'Return',
};

export const HANDOVER_STATUS_LABEL: Record<HandoverStatus, string> = {
  pending: 'Pending',
  completed: 'Completed',
  rejected: 'Rejected',
  cancelled: 'Cancelled',
  expired: 'Expired',
};

export const HANDOVER_STATUS_TONE: Record<HandoverStatus, Tone> = {
  pending: 'warning',
  completed: 'success',
  rejected: 'error',
  cancelled: 'neutral',
  expired: 'neutral',
};

export const DECISION_LABEL: Record<AckDecision, string> = {
  confirmed: 'Confirmed',
  accepted_with_discrepancies: 'Accepted with discrepancies',
  rejected: 'Rejected',
};

export const DISCREPANCY_TYPE_LABEL: Record<DiscrepancyType, string> = {
  damage: 'Damage',
  missing_accessory: 'Missing accessory',
  wrong_item: 'Wrong item',
  serial_mismatch: 'Serial number mismatch',
  other: 'Other',
};

export const HANDOVER_EVENT_LABEL: Record<string, string> = {
  handover_requested: 'Handover requested',
  handover_completed: 'Handover completed',
  returned: 'Returned',
  handover_rejected: 'Handover rejected',
  handover_cancelled: 'Handover cancelled',
  handover_expired: 'Handover expired',
};

/**
 * A rejected handover without a receiver acknowledgement was rejected by the system because the
 * receiver's account was deleted (account-deletion.md §Automatic rejection).
 */
export function isRejectedBySystem(
  handover: Pick<HandoverRow, 'status'>,
  acknowledgements: readonly Pick<HandoverAcknowledgementRow, 'party'>[],
): boolean {
  return handover.status === 'rejected' && !acknowledgements.some((a) => a.party === 'receiver');
}

/** cancel_handover: the initiator or a Manager+ of the organization, while pending. */
export function canCancelHandover(
  handover: Pick<HandoverRow, 'status' | 'initiated_by' | 'expires_at'>,
  me: { memberId: string; role: MemberRole },
  now: Date = new Date(),
): boolean {
  if (handover.status !== 'pending') return false;
  if (new Date(handover.expires_at).getTime() <= now.getTime()) return false;
  return handover.initiated_by === me.memberId || hasRoleAtLeast(me.role, 'manager');
}

export type ReceiptState =
  /** Pending, cancelled or expired: no receipt is ever produced (or not yet). */
  | { kind: 'none'; reason: string }
  /** Final, waiting for the generator to attach the PDF. */
  | { kind: 'generating' }
  | { kind: 'ready'; path: string; sha256: string | null };

export function receiptState(
  h: Pick<HandoverRow, 'status' | 'receipt_path' | 'receipt_sha256'>,
): ReceiptState {
  if (h.status === 'completed' || h.status === 'rejected') {
    return h.receipt_path
      ? { kind: 'ready', path: h.receipt_path, sha256: h.receipt_sha256 }
      : { kind: 'generating' };
  }
  if (h.status === 'pending') {
    return {
      kind: 'none',
      reason: 'A receipt is created when the receiver accepts or rejects the handover.',
    };
  }
  return {
    kind: 'none',
    reason: `No receipt: the handover was ${h.status} before anyone responded.`,
  };
}

/** A finalised handover whose receipt still hasn't appeared 10 minutes after its last change. */
export function receiptOverdue(
  h: Pick<HandoverRow, 'updated_at'>,
  now: Date = new Date(),
): boolean {
  return now.getTime() - new Date(h.updated_at).getTime() > 10 * 60 * 1000;
}

/** Hex SHA-256 of some bytes (Web Crypto; secure contexts only). */
export async function sha256Hex(data: ArrayBuffer): Promise<string> {
  const digest = await crypto.subtle.digest('SHA-256', data);
  return [...new Uint8Array(digest)].map((b) => b.toString(16).padStart(2, '0')).join('');
}

export function receiptFileName(h: Pick<HandoverRow, 'receipt_number' | 'id'>): string {
  return `${h.receipt_number ?? `handover-${h.id.slice(0, 8)}`}.pdf`;
}

/** Minutes to a short human duration: "14 min", "3 h 2 min", "2 d 4 h". */
export function formatMinutes(minutes: number | null | undefined): string {
  if (minutes === null || minutes === undefined || !Number.isFinite(minutes)) return '—';
  const m = Math.round(minutes);
  if (m < 60) return `${m} min`;
  const h = Math.floor(m / 60);
  if (h < 24) return m % 60 ? `${h} h ${m % 60} min` : `${h} h`;
  const d = Math.floor(h / 24);
  return h % 24 ? `${d} d ${h % 24} h` : `${d} d`;
}

export const MOBILE_ONLY_NOTE =
  'New handovers are recorded in the Handover app, because both people inspect the item, take photos and sign on the spot.';

export const RESOLUTION_MAX = 1000;

/** Resolution notes are 1–1000 characters after trimming (resolve_discrepancy). */
export function validateResolutionNote(note: string): string | undefined {
  const trimmed = note.trim();
  if (!trimmed) return 'Describe how it was resolved.';
  if (trimmed.length > RESOLUTION_MAX) return `Use at most ${RESOLUTION_MAX} characters.`;
  return undefined;
}
