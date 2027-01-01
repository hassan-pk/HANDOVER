import type { ReactNode } from 'react';

const GLYPHS = {
  today: <path d="M4 11l8-7 8 7v8a1 1 0 0 1-1 1h-4v-6H9v6H5a1 1 0 0 1-1-1z" />,
  people: (
    <>
      <circle cx="9" cy="8" r="3.5" />
      <path d="M3 20c0-3.5 2.7-6 6-6s6 2.5 6 6M16 5a3.5 3.5 0 0 1 0 6.5M18 14.5c1.9.9 3 2.9 3 5.5" />
    </>
  ),
  requests: <path d="M4 5h16v11H9l-5 4zM8 10.5h8" />,
  loans: (
    <>
      <rect x="4" y="5" width="16" height="15" rx="2" />
      <path d="M4 10h16M8 3v4M16 3v4" />
    </>
  ),
  journeys: <path d="M13 4h6v16h-6M4 12h10M10 8l4 4-4 4" />,
  repairs: (
    <>
      <path d="M14.5 6.5a4 4 0 0 0 5 5L11 20a2.5 2.5 0 0 1-3.5-3.5L16 8" />
      <path d="M14.5 6.5A4 4 0 0 1 18 4l-1 3 2 2 2.5-1a4 4 0 0 1-2 3.5" />
    </>
  ),
  items: <path d="M12 3l8 4.5v9L12 21l-8-4.5v-9zM4 7.5l8 4.5 8-4.5M12 12v9" />,
  reports: <path d="M5 20V11M12 20V4M19 20v-6" />,
  handover: <path d="M4 8h13l-3-3M20 16H7l3 3" />,
  mail: <path d="M4 6h16v12H4zM4 7l8 6 8-6" />,
  phone: (
    <path d="M6 4h3l1.5 4.5L8.5 10a11 11 0 0 0 5.5 5.5l1.5-2L20 15v3a2 2 0 0 1-2 2A14 14 0 0 1 4 6a2 2 0 0 1 2-2z" />
  ),
  note: <path d="M6 4h12v12l-4 4H6zM9 9h6M9 13h3" />,
  check: <path d="M5 12.5l4.5 4.5L19 7.5" />,
  search: (
    <>
      <circle cx="11" cy="11" r="6.5" />
      <path d="M16 16l4.5 4.5" />
    </>
  ),
  plus: <path d="M12 5v14M5 12h14" />,
  close: <path d="M6 6l12 12M18 6L6 18" />,
  back: <path d="M14 6l-6 6 6 6" />,
  next: <path d="M10 6l6 6-6 6" />,
  menu: <path d="M4 7h16M4 12h16M4 17h16" />,
  edit: <path d="M4 20h4L19 9l-4-4L4 16zM13.5 6.5l4 4" />,
  settings: (
    <>
      <path d="M4 7h9M17 7h3M4 17h3M11 17h9" />
      <circle cx="15" cy="7" r="2" />
      <circle cx="9" cy="17" r="2" />
    </>
  ),
  team: (
    <>
      <circle cx="12" cy="8" r="3.5" />
      <path d="M5 20c0-3.5 3-6 7-6s7 2.5 7 6" />
    </>
  ),
  account: (
    <>
      <circle cx="12" cy="12" r="8.5" />
      <circle cx="12" cy="10" r="2.7" />
      <path d="M6.5 18.2c.9-2.3 3-3.7 5.5-3.7s4.6 1.4 5.5 3.7" />
    </>
  ),
  label: <path d="M4 4h7l9 9-7 7-9-9zM8 8h.01" />,
  logout: <path d="M11 4H5v16h6M10 12h10M16 8l4 4-4 4" />,
  alert: <path d="M12 4l9 16H3zM12 10v4M12 17h.01" />,
  link: (
    <path d="M10 14a4 4 0 0 0 6 .5l3-3a4 4 0 0 0-5.5-5.5L12 7.5M14 10a4 4 0 0 0-6-.5l-3 3a4 4 0 0 0 5.5 5.5L12 16.5" />
  ),
  offline: (
    <path d="M4 4l16 16M8 16a5 5 0 0 1 7-1M5 12.5a10 10 0 0 1 5-2.5M14 9.5a10 10 0 0 1 5 3M12 19h.01" />
  ),
} satisfies Record<string, ReactNode>;

export type GlyphName = keyof typeof GLYPHS;

/** The line icons of the Desk. All are decorative: the text next to them carries the meaning. */
export function Glyph({
  name,
  className = 'size-[22px]',
  weight = 1.9,
}: {
  name: GlyphName;
  className?: string;
  weight?: number;
}) {
  return (
    <svg
      viewBox="0 0 24 24"
      aria-hidden="true"
      className={`shrink-0 ${className}`}
      fill="none"
      stroke="currentColor"
      strokeWidth={weight}
      strokeLinecap="round"
      strokeLinejoin="round"
    >
      {GLYPHS[name]}
    </svg>
  );
}
