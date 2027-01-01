import { useState, type SubmitEvent } from 'react';
import { useOrg } from '../../org/OrgContext';
import {
  useCreateNamed,
  useDepartments,
  useLocations,
  useRenameNamed,
} from '../../data/organization';
import { useArchiveNamed, useNamedAll } from '../../data/team';
import { Card } from '../../components/Card';
import { Badge } from '../../components/Badge';
import { CheckboxField } from '../../components/Field';
import { ConfirmDialog } from '../../components/ConfirmDialog';
import { TextField } from '../../components/Field';
import { Button } from '../../components/Button';
import { ErrorAlert } from '../../components/Alert';
import { Spinner } from '../../components/Spinner';
import { ADDRESS_MAX, NAME_MAX, validateName } from '../../lib/validation';

type Kind = 'departments' | 'locations';
type Item = { id: string; name: string; address?: string | null; archived_at?: string | null };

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
  const [showArchived, setShowArchived] = useState(false);
  const all = useNamedAll(orgId, kind, showArchived);
  const active = kind === 'departments' ? departments : locations;
  const query = showArchived ? all : active;
  const items: Item[] = query.data ?? [];
  const activeItems: Item[] = active.data ?? [];
  const archive = useArchiveNamed(orgId, kind);
  const [archiveTarget, setArchiveTarget] = useState<Item | null>(null);
  const create = useCreateNamed(orgId, kind);
  const [name, setName] = useState('');
  const [address, setAddress] = useState('');
  const [error, setError] = useState<string | undefined>();
  const [editingId, setEditingId] = useState<string | null>(null);
  const singular = kind === 'departments' ? 'department' : 'location';

  function add(event: SubmitEvent) {
    event.preventDefault();
    const found = validateName(name, activeItems);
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
    <Card
      title={title}
      description={description}
      padded={false}
      actions={
        <CheckboxField
          label="Show archived"
          checked={showArchived}
          onChange={(e) => setShowArchived(e.target.checked)}
        />
      }
    >
      {archive.isError && (
        <div className="px-5 pt-3 sm:px-7">
          <ErrorAlert error={archive.error} />
        </div>
      )}
      {query.isPending ? (
        <div className="flex justify-center py-10 text-brand-600">
          <Spinner label={`Loading ${kind}`} />
        </div>
      ) : query.isError ? (
        <div className="p-5 sm:px-7">
          <ErrorAlert error={query.error} />
        </div>
      ) : items.length === 0 ? (
        <p className="px-5 py-5 sm:px-7 text-[15px] text-ink-muted">No {kind} yet.</p>
      ) : (
        <ul className="divide-y divide-outline-variant">
          {items.map((item) =>
            editingId === item.id ? (
              <li key={item.id} className="px-5 py-3 sm:px-7">
                <RenameRow
                  kind={kind}
                  item={item}
                  items={activeItems}
                  onDone={() => setEditingId(null)}
                />
              </li>
            ) : (
              <li key={item.id} className="flex items-center gap-3 px-5 py-3 sm:px-7">
                <div className="min-w-0 flex-1">
                  <p className="truncate text-[15px] font-medium text-ink">
                    {item.name}
                    {item.archived_at && (
                      <span className="ml-2">
                        <Badge>Archived</Badge>
                      </span>
                    )}
                  </p>
                  {item.address && (
                    <p className="truncate text-sm text-ink-muted">{item.address}</p>
                  )}
                </div>
                {canEdit && !item.archived_at && (
                  <>
                    <Button
                      size="sm"
                      variant="ghost"
                      onClick={() => setEditingId(item.id)}
                      aria-label={`Rename ${item.name}`}
                    >
                      Rename
                    </Button>
                    <Button
                      size="sm"
                      variant="ghost"
                      onClick={() => setArchiveTarget(item)}
                      aria-label={`Archive ${item.name}`}
                    >
                      Archive
                    </Button>
                  </>
                )}
                {canEdit && item.archived_at && (
                  <Button
                    size="sm"
                    variant="ghost"
                    loading={archive.isPending && archive.variables.id === item.id}
                    onClick={() => archive.mutate({ id: item.id, archived: false })}
                    aria-label={`Restore ${item.name}`}
                  >
                    Restore
                  </Button>
                )}
              </li>
            ),
          )}
        </ul>
      )}
      {canEdit && (
        <form
          noValidate
          onSubmit={add}
          className="space-y-3 border-t border-outline-variant p-5 sm:px-7"
        >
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
      <ConfirmDialog
        open={archiveTarget !== null}
        title={`Archive ${archiveTarget?.name ?? ''}?`}
        confirmLabel="Archive"
        tone="danger"
        busy={archive.isPending}
        onClose={() => setArchiveTarget(null)}
        onConfirm={() => {
          if (archiveTarget)
            archive.mutate(
              { id: archiveTarget.id, archived: true },
              { onSettled: () => setArchiveTarget(null) },
            );
        }}
      >
        {kind === 'departments' ? (
          <p>
            Members and pending invitations in this department will have no department. Reports keep
            its history. You can restore it later.
          </p>
        ) : (
          <p>
            It can’t be chosen for new items or handovers. Items already there keep it. You can
            restore it later.
          </p>
        )}
      </ConfirmDialog>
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
