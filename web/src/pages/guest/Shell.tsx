import type { ReactNode } from 'react';

export function Mark({ className = 'h-7 w-8' }: { className?: string }) {
  return (
    <svg viewBox="24 24 60 52" className={className} aria-hidden="true">
      <path fill="currentColor" d="M34,38h32v-6l12,10l-12,10v-6h-32z" />
      <path fill="#FF6B3D" d="M74,62h-32v-6l-12,10l12,10v-6h32z" />
    </svg>
  );
}

/** Product name, and the "Sample data" label of the demo. Takes the colour of its surface. */
export function TopLine({ demo }: { demo: boolean }) {
  return (
    <div className="flex items-center justify-between gap-3 print:hidden">
      <span className="flex items-center gap-2 text-lg font-bold">
        <Mark />
        Handover
      </span>
      {demo && (
        <span className="rounded-[10px] bg-yellow-100 px-3 py-1 text-sm font-semibold text-ink">
          Sample data
        </span>
      )}
    </div>
  );
}

/** The plain white page behind loading and problems. */
export function Shell({ demo, children }: { demo: boolean; children: ReactNode }) {
  return (
    <div className="flex min-h-dvh flex-col bg-white text-blue">
      <header className="px-5 pt-5 lg:px-10 lg:pt-8">
        <TopLine demo={demo} />
      </header>
      <main className="flex flex-1 flex-col text-ink">{children}</main>
    </div>
  );
}
