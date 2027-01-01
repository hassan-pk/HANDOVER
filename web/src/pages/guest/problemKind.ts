import { friendly } from '../../lib/errors';

export type ProblemKind = 'invalid' | 'expired' | 'used' | 'busy' | 'offline' | 'failed';

const PROBLEM_OF: Record<string, ProblemKind> = {
  LINK_INVALID: 'invalid',
  VALIDATION_FAILED: 'invalid',
  LINK_EXPIRED: 'expired',
  LINK_USED: 'used',
  RATE_LIMITED: 'busy',
  NETWORK: 'offline',
};

export function problemOf(error: unknown): ProblemKind {
  return PROBLEM_OF[friendly(error).code ?? ''] ?? 'failed';
}
