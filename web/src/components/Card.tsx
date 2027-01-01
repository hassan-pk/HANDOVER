import { useEffect, type ReactNode } from 'react';
import { ItemArt } from '../desk/ui/ItemArt';

/** A white panel like the ones of the Desk, for the pages that work with lists and forms. */
export function Card({
  title,
  description,
  actions,
  children,
  className = '',
  padded = true,
}: {
  title?: ReactNode;
  description?: ReactNode;
  actions?: ReactNode;
  children?: ReactNode;
  className?: string;
  padded?: boolean;
}) {
  return (
    <section className={`min-w-0 rounded-panel bg-white ${className}`}>
      {(title || actions) && (
        <header
          className={`flex flex-wrap items-start justify-between gap-3 px-5 pt-6 sm:px-7 ${padded ? 'pb-4' : 'pb-3'}`}
        >
          <div className="min-w-0">
            {title && <h2 className="text-[21px] leading-tight font-bold text-ink">{title}</h2>}
            {description && <p className="mt-1 text-[15px] text-ink-soft">{description}</p>}
          </div>
          {actions && <div className="flex flex-wrap gap-2">{actions}</div>}
        </header>
      )}
      <div
        className={
          padded ? `px-5 pb-6 sm:px-7 sm:pb-7 ${title || actions ? '' : 'pt-6 sm:pt-7'}` : ''
        }
      >
        {children}
      </div>
    </section>
  );
}

export function PageHeader({
  title,
  description,
  actions,
  back,
}: {
  title: ReactNode;
  description?: ReactNode;
  actions?: ReactNode;
  back?: ReactNode;
}) {
  const name = typeof title === 'string' ? title : null;
  useEffect(() => {
    if (!name) return;
    const before = document.title;
    document.title = `${name} · Handover Desk`;
    return () => {
      document.title = before;
    };
  }, [name]);
  return (
    <div className="mb-5 flex flex-wrap items-center justify-between gap-4 lg:mb-6">
      <div className="min-w-0">
        {back && <div className="-mt-2">{back}</div>}
        <h1 className="text-[30px] leading-[1.1] font-extrabold tracking-[-0.025em] break-words text-ink sm:text-[38px]">
          {title}
        </h1>
        {description && <p className="mt-1.5 text-ink-muted">{description}</p>}
      </div>
      {actions && (
        // Quiet buttons turn white here, because they stand on the grey of the page.
        <div className="flex flex-wrap gap-2.5 [&_.is-secondary]:bg-white [&_.is-secondary:hover]:bg-blue-50">
          {actions}
        </div>
      )}
    </div>
  );
}

export function EmptyState({
  title,
  children,
  action,
}: {
  title: ReactNode;
  children?: ReactNode;
  action?: ReactNode;
}) {
  return (
    <div className="flex flex-col items-center px-5 py-14 text-center">
      <ItemArt category="box" className="mb-5 h-16" />
      <p className="text-[21px] leading-tight font-bold text-ink">{title}</p>
      {children && <div className="mt-1.5 max-w-[46ch] text-pretty text-ink-soft">{children}</div>}
      {action && <div className="mt-5 flex flex-wrap justify-center gap-2.5">{action}</div>}
    </div>
  );
}
