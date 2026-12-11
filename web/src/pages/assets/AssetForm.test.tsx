import { describe, expect, it, vi } from 'vitest';
import { render, screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { AssetForm, type AssetFormProps } from './AssetForm';
import { EMPTY_ASSET_FORM, type AssetFormValues } from '../../lib/assetForm';

function setup(overrides: Partial<AssetFormProps> = {}) {
  const onSubmit = vi.fn<(v: AssetFormValues) => Promise<void>>(() => Promise.resolve());
  render(
    <AssetForm
      mode="create"
      initial={EMPTY_ASSET_FORM}
      categories={['Laptop', 'Phone']}
      locations={[{ id: 'loc-1', name: 'HQ' }]}
      departments={[{ id: 'dep-1', name: 'Sales' }]}
      onSubmit={onSubmit}
      onCancel={vi.fn()}
      {...overrides}
    />,
  );
  return { onSubmit, user: userEvent.setup() };
}

describe('AssetForm', () => {
  it('requires a name and a category', async () => {
    const { onSubmit, user } = setup();
    await user.click(screen.getByRole('button', { name: 'Add asset' }));
    expect(screen.getByText('Enter a name.')).toBeInTheDocument();
    expect(screen.getByText('Enter a category, e.g. Laptop.')).toBeInTheDocument();
    expect(screen.getByRole('textbox', { name: /Name/ })).toHaveFocus();
    expect(onSubmit).not.toHaveBeenCalled();
  });

  it('clears a field error as soon as the field is edited', async () => {
    const { user } = setup();
    await user.click(screen.getByRole('button', { name: 'Add asset' }));
    await user.type(screen.getByRole('textbox', { name: /Name/ }), 'D');
    expect(screen.queryByText('Enter a name.')).not.toBeInTheDocument();
    expect(screen.getByText('Enter a category, e.g. Laptop.')).toBeInTheDocument();
  });

  it('submits the entered values', async () => {
    const { onSubmit, user } = setup();
    await user.type(screen.getByRole('textbox', { name: /Name/ }), 'Dell XPS 13');
    await user.type(screen.getByRole('combobox', { name: /Category/ }), 'Laptop');
    await user.type(screen.getByRole('textbox', { name: /Serial number/ }), 'SN-1');
    await user.selectOptions(screen.getByRole('combobox', { name: 'Location' }), 'loc-1');
    await user.click(screen.getByRole('button', { name: 'Add asset' }));
    expect(onSubmit).toHaveBeenCalledTimes(1);
    expect(onSubmit.mock.calls[0]![0]).toMatchObject({
      name: 'Dell XPS 13',
      category: 'Laptop',
      serial_number: 'SN-1',
      location_id: 'loc-1',
      asset_tag: '',
    });
  });

  it('shows the server error when saving fails', async () => {
    const { user } = setup({
      onSubmit: () =>
        Promise.reject(
          Object.assign(new Error('ASSET_TAG_TAKEN'), {
            code: 'P0001',
            details: 'Asset tag AST-1 is already used.',
          }),
        ),
    });
    await user.type(screen.getByRole('textbox', { name: /Name/ }), 'Phone');
    await user.type(screen.getByRole('combobox', { name: /Category/ }), 'Phone');
    await user.click(screen.getByRole('button', { name: 'Add asset' }));
    const alert = await screen.findByRole('alert');
    expect(within(alert).getByText('That asset tag is already in use.')).toBeInTheDocument();
    expect(within(alert).getByText('Asset tag AST-1 is already used.')).toBeInTheDocument();
  });

  it('requires a tag when editing and locks the assigned status', async () => {
    const { onSubmit, user } = setup({
      mode: 'edit',
      initial: {
        ...EMPTY_ASSET_FORM,
        name: 'Laptop',
        category: 'IT',
        status: 'assigned',
        asset_tag: 'AST-1',
      },
    });
    expect(screen.getByRole('combobox', { name: /Status/ })).toBeDisabled();
    await user.clear(screen.getByRole('textbox', { name: /Asset tag/ }));
    await user.click(screen.getByRole('button', { name: 'Save changes' }));
    expect(screen.getByText('The asset tag can’t be blank.')).toBeInTheDocument();
    expect(onSubmit).not.toHaveBeenCalled();
  });
});
