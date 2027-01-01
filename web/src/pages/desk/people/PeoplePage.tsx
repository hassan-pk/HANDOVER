import { useId, useMemo, useState } from 'react';
import { Link, useSearchParams } from 'react-router';
import { useDesk } from '../../../desk/deskContext';
import { directory, isDueSoon, matches, type DirectoryRow, type Group } from '../../../desk/derive';
import { loanMessage } from '../../../desk/scheduleMessages';
import {
  Avatar,
  Button,
  ButtonLink,
  cx,
  Dialog,
  EmptyState,
  FilterTabs,
  Glyph,
  MessageDialog,
  PageTitle,
  Panel,
  SearchField,
  Tag,
  type FilterTab,
  type GlyphName,
} from '../../../desk/ui';
import { aboutRow, plainMessage } from '../profile/about';
import { CompanyDialog, ContactDialog } from './forms';

type Tab = 'all' | 'due' | Group;

const TABS: readonly { value: Tab; label: string }[] = [
  { value: 'all', label: 'Everyone' },
  { value: 'due', label: 'Due this week' },
  { value: 'staff', label: 'Staff' },
  { value: 'contractor', label: 'Contractors' },
  { value: 'client', label: 'Clients' },
  { value: 'supplier', label: 'Suppliers' },
  { value: 'other', label: 'Others' },
];

/** Rows shown at first; the search looks through all of them. */
const PAGE = 50;

const inTab = (row: DirectoryRow, tab: Tab) =>
  tab === 'all' || (tab === 'due' ? isDueSoon(row) : row.group === tab);

const GRID =
  'grid grid-cols-[minmax(0,1fr)_auto] items-center gap-x-5 gap-y-3 xl:grid-cols-[minmax(200px,250px)_minmax(220px,1fr)_124px_160px]';

export default function PeoplePage() {
  const { data } = useDesk();
  const [params, setParams] = useSearchParams();
  const rows = useMemo(() => directory(data), [data]);
  const [open, setOpen] = useState<string | null>(null);
  const [writing, setWriting] = useState<DirectoryRow | null>(null);
  const [count, setCount] = useState(PAGE);

  // In the address, so "Due this week" can be a bookmark and Back works.
  const search = params.get('q') ?? '';
  const tab = TABS.find((t) => t.value === params.get('show'))?.value ?? 'all';
  const adding = params.get('new');
  const set = (changes: Record<string, string | null>) =>
    setParams(
      (old) => {
        const next = new URLSearchParams(old);
        for (const [key, value] of Object.entries(changes)) {
          if (value) next.set(key, value);
          else next.delete(key);
        }
        return next;
      },
      { replace: true },
    );
  const closeAdd = () => set({ new: null });

  const tabs: FilterTab<Tab>[] = TABS.map((t) => ({
    ...t,
    count: rows.filter((r) => inTab(r, t.value)).length,
  })).filter((t) => t.count > 0 || t.value !== 'other');
  const shown = rows.filter((r) => inTab(r, tab) && matches(r.search, search));

  return (
    <>
      <PageTitle
        title="Who has what"
        tab="People and companies"
        sub="Everyone who holds, lends or repairs your items"
      >
        <SearchField
          label="Search people, companies and items"
          placeholder="Name, company or item"
          value={search}
          onChange={(q) => set({ q })}
          className="min-w-[200px] flex-1"
        />
        <Button onClick={() => set({ new: 'choose' })}>
          <span>
            Add<span className="max-sm:sr-only"> someone</span>
          </span>
        </Button>
      </PageTitle>

      <FilterTabs
        label="Show"
        tabs={tabs}
        value={tab}
        onChange={(show) => {
          set({ show: show === 'all' ? null : show });
          setOpen(null);
        }}
      />

      <Panel bare aria-label="Directory" className="px-2 pt-2 pb-2.5 sm:px-2.5">
        {shown.length > 0 && (
          <div
            aria-hidden="true"
            className={cx(
              GRID,
              'px-3 pt-3.5 pb-2.5 text-sm font-medium text-ink-muted sm:px-[18px]',
            )}
          >
            <span>Name</span>
            <span className="max-xl:hidden">Holding now</span>
            <span>Next date</span>
            <span className="max-xl:hidden">Last contact</span>
          </div>
        )}
        <ul>
          {shown.slice(0, count).map((row) => (
            <Row
              key={row.key}
              row={row}
              open={open === row.key}
              onToggle={() => setOpen(open === row.key ? null : row.key)}
              onWrite={() => setWriting(row)}
            />
          ))}
        </ul>
        {shown.length > count && (
          <div className="flex justify-center border-t border-line px-4 pt-4 pb-2">
            <Button look="quiet" onClick={() => setCount(count + PAGE)}>
              Show more ({shown.length - count})
            </Button>
          </div>
        )}
        <p role="status" className="sr-only">
          {search && `${shown.length} found`}
        </p>
        {shown.length === 0 &&
          (search || tab !== 'due' ? (
            search ? (
              <EmptyState
                title="Nobody matches that"
                action={
                  <Button look="soft" onClick={() => set({ q: null, show: null })}>
                    Show everyone
                  </Button>
                }
              >
                Try a shorter name or an item tag such as TL-0007.
              </EmptyState>
            ) : (
              <EmptyState
                title="Nobody here yet"
                action={
                  <Button look="soft" onClick={() => set({ new: 'company' })}>
                    Add a company
                  </Button>
                }
              >
                Add the company once, and every loan, call and agreement is kept in one place.
              </EmptyState>
            )
          ) : (
            <EmptyState
              title="Nothing is due this week"
              action={
                <Button look="soft" onClick={() => set({ show: null })}>
                  Show everyone
                </Button>
              }
            >
              Late returns and everything due in the next seven days shows up here.
            </EmptyState>
          ))}
        {rows.length === 1 && !search && tab === 'all' && (
          <EmptyState
            title="So far it is only you"
            art="key"
            action={
              <>
                <Button look="soft" onClick={() => set({ new: 'company' })}>
                  Add a company
                </Button>
                <ButtonLink look="quiet" to="/team">
                  Invite your team
                </ButtonLink>
              </>
            }
          >
            Add the contractors and clients you lend to, and invite your colleagues.
          </EmptyState>
        )}
      </Panel>

      <ChooseDialog open={adding === 'choose'} onClose={closeAdd} onPick={(v) => set({ new: v })} />
      <CompanyDialog open={adding === 'company'} onClose={closeAdd} />
      <ContactDialog open={adding === 'person'} onClose={closeAdd} />
      <WriteDialog row={writing} onClose={() => setWriting(null)} />
    </>
  );
}

function Row({
  row,
  open,
  onToggle,
  onWrite,
}: {
  row: DirectoryRow;
  open: boolean;
  onToggle: () => void;
  onWrite: () => void;
}) {
  const detailId = useId();
  const late = row.holding.some((h) => h.late);
  const shown = row.holding.slice(0, 4);
  return (
    <li className="border-t border-line first:border-t-0">
      <button
        type="button"
        aria-expanded={open}
        aria-controls={open ? detailId : undefined}
        onClick={onToggle}
        className={cx(
          GRID,
          'min-h-[84px] w-full rounded-[20px] px-3 py-3.5 text-left text-ink transition-colors focus-visible:-outline-offset-3 sm:px-[18px]',
          open ? 'bg-blue-50' : 'hover:bg-canvas',
        )}
      >
        <span className="flex min-w-0 items-center gap-3.5">
          <Avatar name={row.name} me={row.me} />
          <span className="min-w-0">
            <strong className="block text-[17px] leading-tight font-semibold break-words">
              {row.name}
            </strong>
            <span className="text-[15px] break-words text-ink-soft">{row.role}</span>
          </span>
        </span>
        <span className="flex min-h-[46px] min-w-0 items-center max-xl:col-span-full max-xl:row-start-2 max-xl:min-h-0">
          {row.holding.length === 0 ? (
            <span className="text-[15px] text-ink-muted max-xl:hidden">Nothing</span>
          ) : (
            <span className="relative flex min-w-0 flex-wrap gap-x-3.5 gap-y-2">
              {row.holding.length > 1 && (
                <span
                  aria-hidden="true"
                  className={cx(
                    'absolute top-1/2 right-5 left-0 -mt-0.5 h-1 max-xl:hidden',
                    late ? 'bg-orange' : 'bg-blue',
                  )}
                />
              )}
              {shown.map((h) => (
                <span
                  key={h.item.id}
                  className={cx(
                    'relative max-w-full truncate rounded-xl px-[11px] py-2 text-[15px] leading-tight font-semibold',
                    h.late ? 'bg-orange text-on-orange' : open ? 'bg-white' : 'bg-mist',
                  )}
                >
                  {h.item.name}
                </span>
              ))}
              {row.holding.length > shown.length && (
                <span className="relative rounded-xl bg-night px-[11px] py-2 text-[15px] leading-tight font-semibold text-white">
                  +{row.holding.length - shown.length}
                </span>
              )}
            </span>
          )}
        </span>
        <span className="justify-self-start max-xl:col-start-2 max-xl:row-start-1">
          <Tag tone={row.due.tone} className="text-[15px]">
            {row.due.text}
          </Tag>
        </span>
        <span className="text-[15px] text-ink-soft max-xl:hidden">{row.last ?? 'None yet'}</span>
      </button>
      {open && (
        <div
          id={detailId}
          className="mx-1 mt-1 mb-2.5 flex animate-rise flex-wrap items-end justify-between gap-x-10 gap-y-[18px] rounded-[20px] bg-blue px-5 py-5 text-white sm:mx-2 sm:px-6"
        >
          <div className="min-w-0 flex-[1_1_320px]">
            <p className="mb-3 text-[19px] leading-[1.3] font-semibold">{row.note}</p>
            <ul>
              {row.holding.map((h) => (
                <li key={h.item.id} className="border-t border-blue-line">
                  <Link
                    to={`/items/${h.item.id}`}
                    className="flex min-h-11 items-center justify-between gap-4 py-1.5 text-white hover:underline"
                  >
                    <span className="min-w-0 break-words">
                      {[h.item.name, h.item.tag].filter(Boolean).join(', ')}
                    </span>
                    <strong className="shrink-0 font-semibold">{h.back}</strong>
                  </Link>
                </li>
              ))}
            </ul>
          </div>
          <div className="flex flex-wrap gap-2.5">
            <ButtonLink to={row.href} look="white">
              {row.kind === 'company' ? 'Open company' : 'Open profile'}
            </ButtonLink>
            {!row.me && (
              <Button look="deep" onClick={onWrite}>
                {late ? 'Send a reminder' : 'Message'}
              </Button>
            )}
          </div>
        </div>
      )}
    </li>
  );
}

function WriteDialog({ row, onClose }: { row: DirectoryRow | null; onClose: () => void }) {
  const { data } = useDesk();
  const late = row?.holding.find((h) => h.late)?.loan;
  return (
    <MessageDialog
      open={row !== null}
      onClose={onClose}
      name={row?.person ?? ''}
      message={
        late ? loanMessage(data, late) : plainMessage(data, row?.person ?? '', row?.email ?? null)
      }
      about={row ? aboutRow(row) : null}
      reminder={Boolean(late)}
    />
  );
}

const CHOICES: readonly { value: string; icon: GlyphName; title: string; text: string }[] = [
  {
    value: 'company',
    icon: 'people',
    title: 'A company',
    text: 'A contractor, client or supplier, with the person you talk to.',
  },
  {
    value: 'person',
    icon: 'team',
    title: 'A person outside your team',
    text: 'At a company that is already here, or on their own.',
  },
];

function ChooseDialog({
  open,
  onClose,
  onPick,
}: {
  open: boolean;
  onClose: () => void;
  onPick: (value: string) => void;
}) {
  const row =
    'flex min-h-[76px] w-full items-center gap-4 rounded-[20px] bg-canvas px-4 py-3 text-left text-ink hover:bg-blue-50';
  const icon = (name: GlyphName) => (
    <span className="grid size-11 shrink-0 place-items-center rounded-[14px] bg-blue text-white">
      <Glyph name={name} />
    </span>
  );
  return (
    <Dialog open={open} onClose={onClose} title="Who do you want to add?">
      <div className="flex flex-col gap-2">
        {CHOICES.map((c) => (
          <button key={c.value} type="button" onClick={() => onPick(c.value)} className={row}>
            {icon(c.icon)}
            <span>
              <strong className="block font-semibold">{c.title}</strong>
              <span className="text-[15px] text-ink-soft">{c.text}</span>
            </span>
          </button>
        ))}
        <Link to="/team" onClick={onClose} className={row}>
          {icon('mail')}
          <span>
            <strong className="block font-semibold">A colleague</strong>
            <span className="text-[15px] text-ink-soft">
              Invite them under Team. They get their own account.
            </span>
          </span>
        </Link>
      </div>
    </Dialog>
  );
}
