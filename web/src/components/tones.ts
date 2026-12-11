import type { AssetStatus } from '../lib/database.types';

export type Tone = 'neutral' | 'info' | 'success' | 'warning' | 'error' | 'navy';

export const STATUS_TONE: Record<AssetStatus, Tone> = {
  available: 'success',
  assigned: 'info',
  maintenance: 'warning',
  retired: 'neutral',
  lost: 'error',
};
