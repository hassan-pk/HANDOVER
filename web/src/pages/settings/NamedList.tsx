import { useState, type SubmitEvent } from 'react';
import { useOrg } from '../../org/OrgContext';
import {
  useCreateNamed,
  useDepartments,
  useLocations,
  useRenameNamed,
} from '../../data/organization';
import { Card } from '../../components/Card';
import { TextField } from '../../components/Field';
import { Button } from '../../components/Button';
import { ErrorAlert } from '../../components/Alert';
import { Spinner } from '../../components/Spinner';
import { ADDRESS_MAX, NAME_MAX, validateName } from '../../lib/validation';

type Kind = 'departments' | 'locations';
type Item = { id: string; name: string; address?: string | null };

export function NamedList({
  kind,
  title,
  description,
  canEdit,
}: {
  kind: Kind;
  title: string;
  description: string;
  canEdit: boolean;
}) {
  const { current } = useOrg();
  const orgId = current.organization.id;
  const departments = useDepartments(orgId);
  const locations = useLocations(orgId);
  const query = kind === 'departments' ? departments : locations;
  const items: Item[] = query.data ?? [];
  const create = useCreateNamed(orgId, kind);
  const [name, setName] = useState('');
  const [address, setAddress] = useState('');
  const [error, setError] = useState<string | undefined>();
  const [editingId, setEditingId] = useState<string | null>(null);
  const singular = kind === 'departments' ? 'department' : 'location';

  function add(event: SubmitEvent) {
    event.preventDefault();
    const found = validateName(name, items);
    setError(found);
    if (found) return;
    create.mutate(
      { name, address: kind === 'locations' ? address : null },
      {
        onSuccess: () => {
          setName('');
          setAddress('');
        },
      },
    );
  }

  return (
    <Card title={title} description={description} padded={false}>
      {query.isPending ? (
        <div className="flex justify-center py-10 text-brand-600">
          <Spinner label={`Loading ${kind}`} />
        </div>
      ) : query.isError ? (
        <div className="p-5">
          <ErrorAlert error={query.error} />
        </div>
      ) : items.length === 0 ? (
        <p className="px-5 py-5 text-sm text-ink-muted">No {kind} yet.</p>
      ) : (
        <ul className="divide-y divide-outline-variant">
          {items.map((item) =>
            editingId === item.id ? (
              <li key={item.id} className="px-5 py-3">
                <RenameRow
                  kind={kind}
                  item={item}
                  items={items}
                  onDone={() => setEditingId(null)}
                />
              </li>
            ) : (
              <li key={item.id} className="flex items-center gap-3 px-5 py-3">
                <div className="min-w-0 flex-1">
                  <p className="truncate text-sm font-medium text-ink">{item.name}</p>
                  {item.address && (
                    <p className="truncate text-xs text-ink-muted">{item.address}</p>
                  )}
                </div>
                {canEdit && (
                  <Button
                    size="sm"
                    variant="ghost"
                    onClick={() => setEditingId(item.id)}
                    aria-label={`Rename ${item.name}`}
                  >
                    Rename
                  </Button>
                )}
              </li>
            ),
          )}
        </ul>
      )}
      {canEdit && (
        <form noValidate onSubmit={add} className="space-y-3 border-t border-outline-variant p-5">
          {create.isError && <ErrorAlert error={create.error} />}
          <div className="flex flex-wrap items-start gap-2">
            <TextField
              label={`New ${singular}`}
              value={name}
              maxLength={NAME_MAX}
              onChange={(e) => {
                setName(e.target.value);
                setError(undefined);
              }}
              error={error}
              containerClassName="min-w-[12rem] flex-1"
            />
            {kind === 'locations' && (
              <TextField
                label="Address (optional)"
                value={address}
                maxLength={ADDRESS_MAX}
                onChange={(e) => setAddress(e.target.value)}
                containerClassName="min-w-[12rem] flex-1"
              />
            )}
            <Button type="submit" variant="secondary" loading={create.isPending} className="mt-7">
              Add
            </Button>
          </div>
        </form>
      )}
    </Card>
  );
}

function RenameRow({
  kind,
  item,
  items,
  onDone,
}: {
  kind: Kind;
  item: Item;
  items: readonly Item[];
  onDone: () => void;
}) {
  const { current } = useOrg();
  const rename = useRenameNamed(current.organization.id, kind);
  const [name, setName] = useState(item.name);
  const [address, setAddress] = useState(item.address ?? '');
  const [error, setError] = useState<string | undefined>();

  function submit(event: SubmitEvent) {
    event.preventDefault();
    const found = validateName(name, items, item.id);
    setError(found);
    if (found) return;
    rename.mutate(
      { id: item.id, name, address: kind === 'locations' ? address : null },
      { onSuccess: onDone },
    );
  }

  return (
    <form noValidate onSubmit={submit} className="space-y-3">
      {rename.isError && <ErrorAlert error={rename.error} />}
      <div className="flex flex-wrap items-start gap-2">
        <TextField
          label="Name"
          value={name}
          maxLength={NAME_MAX}
          onChange={(e) => setName(e.target.value)}
          error={error}
          autoFocus
          containerClassName="min-w-[12rem] flex-1"
        />
        {kind === 'locations' && (
          <TextField
            label="Address"
            value={address}
            maxLength={ADDRESS_MAX}
            onChange={(e) => setAddress(e.target.value)}
            containerClassName="min-w-[12rem] flex-1"
          />
        )}
        <div className="mt-7 flex gap-2">
          <Button type="submit" size="md" loading={rename.isPending}>
            Save
          </Button>
          <Button variant="ghost" onClick={onDone} disabled={rename.isPending}>
            Cancel
          </Button>
        </div>
      </div>
    </form>
  );
}
