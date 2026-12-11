export function LogoMark({
  className = 'size-8',
  inverted = false,
}: {
  className?: string;
  inverted?: boolean;
}) {
  return (
    <svg className={className} viewBox="0 0 32 32" aria-hidden="true">
      {/* On the navy sidebar the tile switches to brand blue so it stays visible. */}
      <rect width="32" height="32" rx="8" fill={inverted ? '#3977D5' : '#172B4D'} />
      <path
        d="M9 16.5l4.5 4.5L23 11.5"
        fill="none"
        stroke="#fff"
        strokeWidth="3"
        strokeLinecap="round"
        strokeLinejoin="round"
      />
    </svg>
  );
}

export function Logo({ inverted = false }: { inverted?: boolean }) {
  return (
    <span className="inline-flex items-center gap-2.5">
      <LogoMark inverted={inverted} />
      <span
        className={`text-lg font-semibold tracking-tight ${inverted ? 'text-white' : 'text-navy-900'}`}
      >
        Handover
      </span>
    </span>
  );
}
