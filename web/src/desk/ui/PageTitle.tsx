import { useEffect, type ReactNode } from 'react';

/** The large sentence at the top of a page, with the page's actions. Also names the browser tab. */
export function PageTitle({
  title,
  sub,
  tab,
  children,
}: {
  title: string;
  sub?: ReactNode;
  /** The name of the browser tab when it differs from the sentence. */
  tab?: string;
  children?: ReactNode;
}) {
  const name = tab ?? title;
  useEffect(() => {
    const before = document.title;
    document.title = `${name} · Handover Desk`;
    return () => {
      document.title = before;
    };
  }, [name]);
  return (
    <div className="flex flex-wrap items-center justify-between gap-4">
      <div className="min-w-0">
        <h1 className="text-[30px] leading-[1.1] font-extrabold tracking-[-0.025em] text-balance break-words sm:text-[38px]">
          {title}
        </h1>
        {sub && <p className="mt-1.5 text-ink-muted">{sub}</p>}
      </div>
      {children && (
        <div className="flex flex-[1_1_100%] flex-wrap gap-2.5 lg:min-w-[300px] lg:flex-[0_1_560px] lg:justify-end">
          {children}
        </div>
      )}
    </div>
  );
}
