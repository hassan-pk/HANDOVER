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
        // Only a search field asks for room of its own. Buttons take what they need, or a long
        // title would push them into a line where they float in the middle.
        <div className="flex flex-[1_1_100%] flex-wrap gap-2.5 lg:ml-auto lg:flex-[0_1_auto] lg:justify-end lg:has-[input]:min-w-[300px] lg:has-[input]:flex-[0_1_560px]">
          {children}
        </div>
      )}
    </div>
  );
}
