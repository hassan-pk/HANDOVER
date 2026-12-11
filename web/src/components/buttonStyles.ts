export type ButtonVariant = 'primary' | 'secondary' | 'ghost' | 'danger';
export type ButtonSize = 'sm' | 'md';

const VARIANTS: Record<ButtonVariant, string> = {
  // White on brand-600 (#3977D5) is 4.4:1, just under AA for body text, so filled buttons use
  // brand-700 (5.9:1). brand-600 stays the accent for icons, focus rings and highlights.
  primary: 'bg-brand-700 text-white hover:bg-[#22549f] disabled:bg-brand-300 shadow-sm',
  secondary:
    'bg-surface text-ink border border-outline hover:bg-surface-variant disabled:text-ink-muted shadow-sm',
  ghost: 'text-ink hover:bg-surface-variant disabled:text-ink-muted',
  danger: 'bg-error-700 text-white hover:bg-[#a52224] disabled:opacity-60 shadow-sm',
};

const SIZES: Record<ButtonSize, string> = {
  sm: 'h-8 px-3 text-sm gap-1.5',
  md: 'h-10 px-4 text-sm gap-2',
};

export function buttonClasses(
  variant: ButtonVariant = 'primary',
  size: ButtonSize = 'md',
  extra = '',
): string {
  return [
    'inline-flex items-center justify-center rounded-lg font-medium whitespace-nowrap transition-colors',
    'disabled:cursor-not-allowed focus-visible:outline-2 focus-visible:outline-offset-2',
    VARIANTS[variant],
    SIZES[size],
    extra,
  ].join(' ');
}
