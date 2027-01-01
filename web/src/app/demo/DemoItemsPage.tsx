import { useState } from 'react';
import { Link } from 'react-router';
import { useDesk } from '../../desk/deskContext';
import { holderOf, partyOf } from '../../desk/people';
import {
  Button,
  EmptyState,
  FilterTabs,
  ItemArt,
  PageTitle,
  Panel,
  SearchField,
} from '../../desk/ui';
import { STATUS_LABEL } from '../../lib/format';

type Filter = 'all' | 'available' | 'assigned' | 'maintenance';

/** The items of the sample. With a server this is the page from before the Desk. */
export default function DemoItemsPage() {
  const { data } = useDesk();
  const [search, setSearch] = useState('');
  const [filter, setFilter] = useState<Filter>('all');
  const words = search.toLowerCase().split(/\s+/).filter(Boolean);
  const shown = data.items.filter((item) => {
    const text = `${item.name} ${item.tag ?? ''} ${item.category}`.toLowerCase();
    return (filter === 'all' || item.status === filter) && words.every((w) => text.includes(w));
  });
  const count = (status: Filter) => data.items.filter((i) => i.status === status).length;
  return (
    <>
      <PageTitle
        title={`${data.items.length} ${data.items.length === 1 ? 'item' : 'items'}`}
        tab="Items"
      >
        <SearchField
          label="Search items"
          placeholder="Name, tag or category"
          value={search}
          onChange={setSearch}
          className="flex-1"
        />
      </PageTitle>
      <FilterTabs
        label="Show"
        value={filter}
        onChange={setFilter}
        tabs={[
          { value: 'all', label: 'All', count: data.items.length },
          { value: 'available', label: 'In stock', count: count('available') },
          { value: 'assigned', label: 'With someone', count: count('assigned') },
          { value: 'maintenance', label: 'In repair', count: count('maintenance') },
        ]}
      />
      <Panel bare className="p-2.5" aria-label="Items">
        {shown.length === 0 ? (
          <EmptyState
            title="No item matches that"
            art="box"
            action={
              <Button
                look="soft"
                onClick={() => {
                  setSearch('');
                  setFilter('all');
                }}
              >
                Show all items
              </Button>
            }
          />
        ) : (
          <ul className="grid gap-1 xl:grid-cols-2">
            {shown.map((item) => (
              <li key={item.id}>
                <Link
                  to={`/items/${item.id}`}
                  className="flex min-h-[72px] items-center gap-4 rounded-[20px] px-3 py-2.5 text-ink hover:bg-canvas"
                >
                  <ItemArt category={item.category} name={item.name} />
                  <span className="min-w-0 flex-1">
                    <strong className="block font-semibold break-words">{item.name}</strong>
                    <span className="text-[15px] text-ink-soft">{item.tag}</span>
                  </span>
                  <span className="max-w-[45%] text-right text-[15px] break-words text-ink-soft">
                    {item.status === 'assigned'
                      ? `With ${partyOf(data, holderOf(item)).name}`
                      : item.status === 'maintenance'
                        ? 'In repair'
                        : item.status === 'available'
                          ? item.locationName
                          : STATUS_LABEL[item.status]}
                  </span>
                </Link>
              </li>
            ))}
          </ul>
        )}
      </Panel>
    </>
  );
}
