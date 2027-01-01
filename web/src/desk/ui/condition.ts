import type { Condition } from '../types';

/** From worst to best, as the scale is drawn. */
export const SCALE: readonly Condition[] = ['unusable', 'damaged', 'poor', 'fair', 'good', 'new'];

export const CONDITION_COLOR: Record<Condition, string> = {
  unusable: '#D63A33',
  damaged: '#FF6B3D',
  poor: '#F49A2A',
  fair: '#E3BE1D',
  good: '#4FB286',
  new: '#17986D',
};
