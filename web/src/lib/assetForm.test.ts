import { describe, expect, it } from 'vitest';
import { EMPTY_ASSET_FORM, toCreatePayload, toUpdatePayload, validateAssetForm } from './assetForm';

const valid = { ...EMPTY_ASSET_FORM, name: ' Laptop ', category: 'IT' };

describe('validateAssetForm', () => {
  it('requires name and category', () => {
    expect(validateAssetForm(EMPTY_ASSET_FORM, 'create')).toEqual({
      name: 'Enter a name.',
      category: 'Enter a category, e.g. Laptop.',
    });
    expect(validateAssetForm(valid, 'create')).toEqual({});
  });

  it('enforces the database length limits', () => {
    const errors = validateAssetForm(
      {
        ...valid,
        name: 'x'.repeat(121),
        asset_tag: 'x'.repeat(33),
        serial_number: 'x'.repeat(121),
        description: 'x'.repeat(2001),
      },
      'create',
    );
    expect(Object.keys(errors).sort()).toEqual([
      'asset_tag',
      'description',
      'name',
      'serial_number',
    ]);
  });

  it('allows a blank tag on create but not on edit', () => {
    expect(validateAssetForm(valid, 'create').asset_tag).toBeUndefined();
    expect(validateAssetForm(valid, 'edit').asset_tag).toBeDefined();
  });
});

describe('payloads', () => {
  it('trims and nulls blanks for create_asset', () => {
    expect(toCreatePayload({ ...valid, brand: '  ', location_id: 'loc' }, 'org', 'cid')).toEqual({
      client_id: 'cid',
      organization_id: 'org',
      name: 'Laptop',
      category: 'IT',
      asset_tag: null,
      brand: null,
      model: null,
      serial_number: null,
      description: null,
      condition: 'good',
      location_id: 'loc',
      department_id: null,
    });
  });

  it('sends only client-writable columns on update', () => {
    const update = toUpdatePayload(
      { ...valid, asset_tag: 'AST-1', status: 'lost' },
      { status: 'available' },
    );
    expect(Object.keys(update).sort()).toEqual(
      [
        'asset_tag',
        'brand',
        'category',
        'condition',
        'department_id',
        'description',
        'location_id',
        'model',
        'name',
        'serial_number',
        'status',
      ].sort(),
    );
    expect(update.status).toBe('lost');
  });

  it('never touches the handover-managed assigned status', () => {
    expect(
      toUpdatePayload({ ...valid, asset_tag: 'A', status: 'assigned' }, { status: 'assigned' }),
    ).not.toHaveProperty('status');
    expect(
      toUpdatePayload({ ...valid, asset_tag: 'A', status: 'assigned' }, { status: 'available' }),
    ).not.toHaveProperty('status');
  });
});
