import { describe, expect, it } from 'vitest';
import {
  assetPhotoPath,
  contrastWithWhite,
  fitWithin,
  logoPath,
  parseBrandColor,
  validateLogoFile,
  validatePhotoFile,
} from './uploads';
import { canCancelHandover, isRejectedBySystem, receiptState } from './handovers';
import { describeHistoryEvent } from './format';

describe('branding uploads', () => {
  it('accepts PNG, JPEG and WebP up to 1 MB', () => {
    expect(validateLogoFile({ type: 'image/png', size: 1024 * 1024 })).toBeUndefined();
    expect(validateLogoFile({ type: 'image/png', size: 1024 * 1024 + 1 })).toMatch(/1 MB/);
    expect(validateLogoFile({ type: 'image/svg+xml', size: 10 })).toMatch(/SVG/);
  });
  it('names logos by extension', () => {
    expect(logoPath('org', 'image/jpeg')).toBe('org/logo.jpg');
    expect(logoPath('org', 'image/webp')).toBe('org/logo.webp');
  });
  it('normalises brand colours', () => {
    expect(parseBrandColor('1a73e8')).toEqual({ ok: true, value: '#1A73E8' });
    expect(parseBrandColor('  ')).toEqual({ ok: true, value: null });
    expect(parseBrandColor('#12345').ok).toBe(false);
    expect(parseBrandColor('red').ok).toBe(false);
  });
  it('computes contrast with white', () => {
    expect(contrastWithWhite('#000000')).toBeCloseTo(21, 0);
    expect(contrastWithWhite('#FFFFFF')).toBeCloseTo(1, 1);
  });
});

describe('asset photos', () => {
  it('enforces the 10-photo limit and image types', () => {
    expect(validatePhotoFile({ type: 'image/jpeg', size: 100 }, 9)).toBeUndefined();
    expect(validatePhotoFile({ type: 'image/jpeg', size: 100 }, 10)).toMatch(/10 photos/);
    expect(validatePhotoFile({ type: 'image/gif', size: 100 }, 0)).toMatch(/JPEG/);
  });
  it('builds the storage path and resizes within 1600 px', () => {
    expect(assetPhotoPath('o', 'a', 'id')).toBe('o/a/id.jpg');
    expect(fitWithin(4000, 3000, 1600)).toEqual({ width: 1600, height: 1200 });
    expect(fitWithin(800, 600, 1600)).toEqual({ width: 800, height: 600 });
  });
});

describe('handover rules', () => {
  const pending = {
    status: 'pending' as const,
    initiated_by: 'me',
    expires_at: '2099-01-01T00:00:00Z',
  };
  it('lets the initiator or a manager cancel a pending handover', () => {
    expect(canCancelHandover(pending, { memberId: 'me', role: 'member' })).toBe(true);
    expect(canCancelHandover(pending, { memberId: 'x', role: 'manager' })).toBe(true);
    expect(canCancelHandover(pending, { memberId: 'x', role: 'member' })).toBe(false);
    expect(
      canCancelHandover({ ...pending, status: 'completed' }, { memberId: 'me', role: 'owner' }),
    ).toBe(false);
    expect(
      canCancelHandover(
        { ...pending, expires_at: '2000-01-01T00:00:00Z' },
        { memberId: 'me', role: 'owner' },
      ),
    ).toBe(false);
  });
  it('detects system rejections (no receiver acknowledgement)', () => {
    expect(isRejectedBySystem({ status: 'rejected' }, [{ party: 'sender' }])).toBe(true);
    expect(
      isRejectedBySystem({ status: 'rejected' }, [{ party: 'sender' }, { party: 'receiver' }]),
    ).toBe(false);
    expect(isRejectedBySystem({ status: 'cancelled' }, [])).toBe(false);
  });
  it('derives the receipt state', () => {
    expect(
      receiptState({ status: 'completed', receipt_path: null, receipt_sha256: null }).kind,
    ).toBe('generating');
    expect(
      receiptState({ status: 'rejected', receipt_path: 'o/h.pdf', receipt_sha256: 'ab' }),
    ).toEqual({
      kind: 'ready',
      path: 'o/h.pdf',
      sha256: 'ab',
    });
    expect(receiptState({ status: 'expired', receipt_path: null, receipt_sha256: null }).kind).toBe(
      'none',
    );
  });
  it('describes handover history events', () => {
    expect(describeHistoryEvent('handover_completed', { receipt_number: 'HO-2026-000001' })).toBe(
      'Handover completed · HO-2026-000001',
    );
    expect(describeHistoryEvent('handover_rejected', { system: true })).toMatch(/automatically/);
    expect(describeHistoryEvent('handover_cancelled', { reason: 'Wrong person' })).toBe(
      'Handover cancelled: Wrong person',
    );
  });
});

describe('receipt polling', () => {
  it('treats receipts missing for over 10 minutes as overdue', async () => {
    const { receiptOverdue } = await import('./handovers');
    const now = new Date('2026-12-11T12:00:00Z');
    expect(receiptOverdue({ updated_at: '2026-12-11T11:55:00Z' }, now)).toBe(false);
    expect(receiptOverdue({ updated_at: '2026-12-11T11:45:00Z' }, now)).toBe(true);
  });
});
