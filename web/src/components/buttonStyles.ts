export type ButtonVariant = 'main' | 'primary' | 'secondary' | 'ghost' | 'danger';
export type ButtonSize = 'sm' | 'md';

const VARIANTS: Record<ButtonVariant, string> = {
  // The one orange action of a page; `primary` saves or confirms inside it.
  main: 'bg-orange text-on-orange font-bold hover:bg-orange-hover disabled:opacity-60',
  primary: 'bg-blue text-white font-bold hover:bg-blue-deep disabled:opacity-60',
  secondary: 'is-secondary bg-mist text-ink font-semibold hover:bg-[#d9dfee] disabled:opacity-60',
  ghost: 'text-blue-deep font-semibold hover:bg-blue-50 disabled:text-ink-muted',
  danger: 'bg-error-700 text-white font-bold hover:bg-[#971f18] disabled:opacity-60',
};

const SIZES: Record<ButtonSize, string> = {
  sm: 'min-h-11 px-4 rounded-[14px] text-[15px] gap-2',
  md: 'min-h-12 px-[22px] rounded-control gap-2.5',
};

export function buttonClasses(
  variant: ButtonVariant = 'primary',
  size: ButtonSize = 'md',
  extra = '',
): string {
  return [
    'inline-flex items-center justify-center py-2 text-center leading-tight transition-colors',
    'disabled:cursor-not-allowed',
    VARIANTS[variant],
    SIZES[size],
    extra,
  ].join(' ');
}
