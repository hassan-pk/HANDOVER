import { useId, useMemo, useRef, useState } from 'react';
import { useNavigate } from 'react-router';
import { useDesk } from '../desk/deskContext';
import { directory, matches } from '../desk/derive';
import { holderOf, partyOf } from '../desk/people';
import { Avatar, cx, ItemArt, SearchField } from '../desk/ui';
import type { Item } from '../desk/types';

interface Hit {
  key: string;
  href: string;
  title: string;
  sub: string;
  item?: Item;
}

const MOST = 8;

/** Finds a person, company or item from anywhere: type, arrow keys, Enter. */
export function DeskSearch({
  autoFocus = false,
  onDone,
  className,
  inline = false,
}: {
  autoFocus?: boolean;
  onDone?: () => void;
  className?: string;
  /** Results in the page instead of a floating list, for the dialog on a phone. */
  inline?: boolean;
}) {
  const { data, canManage } = useDesk();
  const navigate = useNavigate();
  const [text, setText] = useState('');
  const [active, setActive] = useState(0);
  const [open, setOpen] = useState(false);
  const listId = useId();
  const rootRef = useRef<HTMLDivElement>(null);

  const people = useMemo(() => (canManage ? directory(data) : []), [data, canManage]);
  const hits = useMemo<Hit[]>(() => {
    if (!text.trim()) return [];
    const found: Hit[] = people
      .filter((row) => matches(`${row.name} ${row.person}`.toLowerCase(), text))
      .map((row) => ({ key: row.key, href: row.href, title: row.name, sub: row.role }));
    for (const item of data.items) {
      const words = `${item.name} ${item.tag ?? ''} ${item.category}`.toLowerCase();
      if (found.length >= MOST) break;
      if (!matches(words, text)) continue;
      const where =
        item.status === 'assigned'
          ? `with ${partyOf(data, holderOf(item)).name}`
          : item.status === 'maintenance'
            ? 'in repair'
            : item.status === 'available'
              ? 'in stock'
              : item.status;
      found.push({
        key: item.id,
        href: `/items/${item.id}`,
        title: item.name,
        sub: [item.tag, where].filter(Boolean).join(', '),
        item,
      });
    }
    return found.slice(0, MOST);
  }, [data, people, text]);

  const showing = open && text.trim() !== '';
  const current = hits[Math.min(active, hits.length - 1)];

  function go(hit: Hit | undefined) {
    if (!hit) return;
    setText('');
    setOpen(false);
    onDone?.();
    void navigate(hit.href);
  }

  return (
    <div
      ref={rootRef}
      className={cx('relative', className)}
      onBlur={(e) => {
        if (!rootRef.current?.contains(e.relatedTarget)) setOpen(false);
      }}
    >
      <SearchField
        label="Find a person, company or item"
        placeholder={canManage ? 'Find a person, company or item' : 'Find an item'}
        value={text}
        {...(autoFocus ? { 'data-autofocus': true } : {})}
        onChange={(value) => {
          setText(value);
          setActive(0);
          setOpen(true);
        }}
        onFocus={() => setOpen(true)}
        role="combobox"
        aria-expanded={showing}
        aria-controls={listId}
        aria-autocomplete="list"
        aria-activedescendant={showing && current ? `${listId}-${current.key}` : undefined}
        onKeyDown={(e) => {
          if (e.key === 'ArrowDown' || e.key === 'ArrowUp') {
            e.preventDefault();
            const step = e.key === 'ArrowDown' ? 1 : -1;
            if (hits.length) setActive((active + step + hits.length) % hits.length);
          } else if (e.key === 'Enter') {
            e.preventDefault();
            go(current);
          } else if (e.key === 'Escape' && text) {
            // The first Escape empties the field; only the next one closes a dialog around it.
            e.preventDefault();
            e.stopPropagation();
            setText('');
          }
        }}
      />
      <div
        id={listId}
        role="listbox"
        aria-label="Results"
        className={cx(
          !showing && 'hidden',
          inline
            ? 'mt-3'
            : 'absolute inset-x-0 top-full z-30 mt-2 max-h-[420px] overflow-y-auto rounded-[20px] bg-white p-2 shadow-[0_18px_40px_-10px_rgba(6,12,40,.35)]',
        )}
      >
        {hits.map((hit, i) => (
          <div
            key={hit.key}
            id={`${listId}-${hit.key}`}
            role="option"
            aria-selected={hit === current}
            // Keeps the focus in the field, so the list is still there when the click arrives.
            onMouseDown={(e) => e.preventDefault()}
            onClick={() => go(hit)}
            onMouseMove={() => setActive(i)}
            className={cx(
              'flex min-h-14 cursor-pointer items-center gap-3 rounded-[14px] px-3 py-2 text-ink',
              hit === current && 'bg-blue-50',
            )}
          >
            {hit.item ? (
              <ItemArt category={hit.item.category} name={hit.item.name} className="h-8 w-[38px]" />
            ) : (
              <Avatar name={hit.title} size={38} />
            )}
            <span className="min-w-0">
              <span className="block leading-tight font-semibold break-words">{hit.title}</span>
              <span className="text-[15px] text-ink-soft">{hit.sub}</span>
            </span>
          </div>
        ))}
        {hits.length === 0 && (
          <p className="px-3 py-3 text-ink-soft">Nothing matches. Try a shorter name or a tag.</p>
        )}
      </div>
      <p role="status" className="sr-only">
        {showing ? `${hits.length} results` : ''}
      </p>
    </div>
  );
}
