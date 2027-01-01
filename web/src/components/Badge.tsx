import type { ReactNode } from 'react';
import type { AssetStatus, HandoverStatus, MemberRole } from '../lib/database.types';
import { HANDOVER_STATUS_LABEL, HANDOVER_STATUS_TONE } from '../lib/handovers';
import { STATUS_LABEL } from '../lib/format';
import { ROLE_LABEL } from '../lib/roles';
import { STATUS_TONE, type Tone } from './tones';

const TONES: Record<Tone, string> = {
  neutral: 'bg-surface-variant text-ink-muted',
  info: 'bg-brand-50 text-brand-700',
  success: 'bg-success-50 text-success-700',
  warning: 'bg-warning-50 text-warning-700',
  error: 'bg-error-50 text-error-700',
  navy: 'bg-navy-100 text-navy-900',
};

export function Badge({ tone = 'neutral', children }: { tone?: Tone; children: ReactNode }) {
  return (
    <span
      className={`inline-flex items-center gap-1.5 rounded-[10px] px-[11px] py-[5px] text-sm leading-tight font-semibold whitespace-nowrap ${TONES[tone]}`}
    >
      {children}
    </span>
  );
}

/** Status always shows text with a colour chip, never colour alone (§5.4). */
export function StatusBadge({ status }: { status: AssetStatus }) {
  return <Badge tone={STATUS_TONE[status]}>{STATUS_LABEL[status]}</Badge>;
}

export function RoleBadge({ role }: { role: MemberRole }) {
  const tone: Tone =
    role === 'owner'
      ? 'navy'
      : role === 'admin'
        ? 'info'
        : role === 'manager'
          ? 'success'
          : 'neutral';
  return <Badge tone={tone}>{ROLE_LABEL[role]}</Badge>;
}

export function HandoverStatusBadge({ status }: { status: HandoverStatus }) {
  return <Badge tone={HANDOVER_STATUS_TONE[status]}>{HANDOVER_STATUS_LABEL[status]}</Badge>;
}
