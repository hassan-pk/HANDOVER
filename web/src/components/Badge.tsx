import type { ReactNode } from 'react';
import type { AssetStatus, HandoverStatus, MemberRole } from '../lib/database.types';
import { HANDOVER_STATUS_LABEL, HANDOVER_STATUS_TONE } from '../lib/handovers';
import { STATUS_LABEL } from '../lib/format';
import { ROLE_LABEL } from '../lib/roles';
import { STATUS_TONE, type Tone } from './tones';

const TONES: Record<Tone, string> = {
  neutral: 'bg-surface-variant text-ink-muted ring-outline-variant',
  info: 'bg-brand-50 text-brand-700 ring-brand-300/50',
  success: 'bg-success-50 text-success-700 ring-success-700/20',
  warning: 'bg-warning-50 text-warning-700 ring-warning-700/20',
  error: 'bg-error-50 text-error-700 ring-error-700/20',
  navy: 'bg-navy-100 text-navy-900 ring-navy-900/10',
};

const DOT: Record<Tone, string> = {
  neutral: 'bg-ink-muted',
  info: 'bg-brand-600',
  success: 'bg-success-700',
  warning: 'bg-warning-700',
  error: 'bg-error-700',
  navy: 'bg-navy-900',
};

export function Badge({
  tone = 'neutral',
  dot = false,
  children,
}: {
  tone?: Tone;
  dot?: boolean;
  children: ReactNode;
}) {
  return (
    <span
      className={`inline-flex items-center gap-1.5 rounded-full px-2 py-0.5 text-xs font-medium whitespace-nowrap ring-1 ring-inset ${TONES[tone]}`}
    >
      {dot && <span className={`size-1.5 rounded-full ${DOT[tone]}`} aria-hidden="true" />}
      {children}
    </span>
  );
}

/** Status always shows text with a colour chip, never colour alone (§5.4). */
export function StatusBadge({ status }: { status: AssetStatus }) {
  return (
    <Badge tone={STATUS_TONE[status]} dot>
      {STATUS_LABEL[status]}
    </Badge>
  );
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
  return (
    <Badge tone={HANDOVER_STATUS_TONE[status]} dot>
      {HANDOVER_STATUS_LABEL[status]}
    </Badge>
  );
}
