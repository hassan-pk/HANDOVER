import type { AssetCondition, AssetStatus, Json } from './database.types';
import { HANDOVER_EVENT_LABEL } from './handovers';

export const STATUS_LABEL: Record<AssetStatus, string> = {
  available: 'Available',
  assigned: 'Assigned',
  maintenance: 'Maintenance',
  retired: 'Retired',
  lost: 'Lost',
};

export const CONDITION_LABEL: Record<AssetCondition, string> = {
  new: 'New',
  good: 'Good',
  fair: 'Fair',
  poor: 'Poor',
  damaged: 'Damaged',
  unusable: 'Unusable',
};

export const CONDITIONS: readonly AssetCondition[] = [
  'new',
  'good',
  'fair',
  'poor',
  'damaged',
  'unusable',
];

const dateTime = new Intl.DateTimeFormat(undefined, { dateStyle: 'medium', timeStyle: 'short' });
const dateOnly = new Intl.DateTimeFormat(undefined, { dateStyle: 'medium' });

export function formatDateTime(iso: string | null | undefined): string {
  if (!iso) return '—';
  const d = new Date(iso);
  return Number.isNaN(d.getTime()) ? '—' : dateTime.format(d);
}

export function formatDate(iso: string | null | undefined): string {
  if (!iso) return '—';
  const d = new Date(iso);
  return Number.isNaN(d.getTime()) ? '—' : dateOnly.format(d);
}

const rtf = new Intl.RelativeTimeFormat(undefined, { numeric: 'auto' });

export function formatRelative(iso: string, now: Date = new Date()): string {
  const diffSec = Math.round((new Date(iso).getTime() - now.getTime()) / 1000);
  const abs = Math.abs(diffSec);
  if (abs < 60) return rtf.format(diffSec, 'second');
  if (abs < 3600) return rtf.format(Math.round(diffSec / 60), 'minute');
  if (abs < 86400) return rtf.format(Math.round(diffSec / 3600), 'hour');
  if (abs < 86400 * 30) return rtf.format(Math.round(diffSec / 86400), 'day');
  return formatDate(iso);
}

/** Label for a status string that may come from a newer server version. */
export function statusLabel(value: string): string {
  return value in STATUS_LABEL ? STATUS_LABEL[value as AssetStatus] : value.replace(/_/g, ' ');
}

const FIELD_LABEL: Record<string, string> = {
  asset_tag: 'asset tag',
  name: 'name',
  category: 'category',
  brand: 'brand',
  model: 'model',
  serial_number: 'serial number',
  description: 'description',
  condition: 'condition',
  location_id: 'location',
  department_id: 'department',
};

function isRecord(value: Json | undefined): value is { [key: string]: Json | undefined } {
  return typeof value === 'object' && value !== null && !Array.isArray(value);
}

/** One-line description of an asset_history event (docs/api/assets.md). */
export function describeHistoryEvent(event: string, details: Json): string {
  const d = isRecord(details) ? details : {};
  switch (event) {
    case 'created':
      return 'Asset created';
    case 'status_changed': {
      const from = typeof d.from === 'string' ? statusLabel(d.from) : '?';
      const to = typeof d.to === 'string' ? statusLabel(d.to) : '?';
      return `Status changed from ${from} to ${to}`;
    }
    case 'archived':
      return 'Archived';
    case 'restored':
      return 'Restored from archive';
    case 'qr_rotated':
      return 'QR code replaced — older labels no longer work';
    case 'photo_added':
      return 'Photo added';
    case 'photo_removed':
      return 'Photo removed';
    case 'updated': {
      const changes = isRecord(d.changes) ? Object.keys(d.changes) : [];
      if (changes.length === 0) return 'Details updated';
      const names = changes.map((c) => FIELD_LABEL[c] ?? c.replace(/_/g, ' '));
      return `Updated ${names.join(', ')}`;
    }
    case 'handover_completed':
    case 'returned': {
      const label = HANDOVER_EVENT_LABEL[event] ?? event;
      return typeof d.receipt_number === 'string' ? `${label} · ${d.receipt_number}` : label;
    }
    case 'handover_rejected':
      return d.system === true
        ? 'Handover rejected automatically (receiver’s account deleted)'
        : 'Handover rejected';
    case 'handover_cancelled':
      if (d.system === true) return 'Handover cancelled automatically (sender’s account deleted)';
      return typeof d.reason === 'string' && d.reason
        ? `Handover cancelled: ${d.reason}`
        : 'Handover cancelled';
    case 'handover_requested':
    case 'handover_expired':
      return HANDOVER_EVENT_LABEL[event] ?? event;
    default:
      return event.replace(/_/g, ' ').replace(/^./, (c) => c.toUpperCase());
  }
}
