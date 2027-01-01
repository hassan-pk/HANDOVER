/** Two arrows that pass each other. On a light surface the upper one is ink, on night white. */
export function LogoMark({
  className = 'h-[30px] w-[34px]',
  inverted = false,
}: {
  className?: string;
  inverted?: boolean;
}) {
  return (
    <svg className={`shrink-0 ${className}`} viewBox="24 24 60 52" aria-hidden="true">
      <path fill={inverted ? '#FFFFFF' : '#0C1633'} d="M34,38h32v-6l12,10l-12,10v-6h-32z" />
      <path fill="#FF6B3D" d="M74,62h-32v-6l-12,10l12,10v-6h32z" />
    </svg>
  );
}

export function Logo({
  inverted = false,
  name = 'Handover',
}: {
  inverted?: boolean;
  /** "Handover Desk" inside the web app, "Handover" on the pages around it. */
  name?: string;
}) {
  return (
    <span
      className={`inline-flex items-center gap-3 text-xl font-bold ${inverted ? 'text-white' : 'text-ink'}`}
    >
      <LogoMark inverted={inverted} />
      {name}
    </span>
  );
}
