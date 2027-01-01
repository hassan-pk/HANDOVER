import { cx } from './cx';

/**
 * main: the one orange action of a page. white / deep: on a blue surface. dark: on orange or pale
 * surfaces. soft and quiet: everything else. outline: cancel on a coloured surface.
 */
export type ButtonLook =
  'main' | 'blue' | 'white' | 'deep' | 'dark' | 'soft' | 'quiet' | 'outline' | 'danger';
export type ButtonSize = 'sm' | 'md' | 'lg';

const LOOK: Record<ButtonLook, string> = {
  main: 'bg-orange text-on-orange font-bold hover:bg-orange-hover',
  blue: 'bg-blue text-white font-bold hover:bg-blue-deep',
  white: 'bg-white text-blue-deep font-bold hover:bg-blue-50',
  deep: 'bg-blue-deep text-white font-semibold hover:bg-[#15309f]',
  dark: 'bg-night text-white font-bold hover:bg-night-soft',
  soft: 'bg-blue-50 text-blue-deep font-bold hover:bg-blue-100',
  quiet: 'bg-mist text-ink font-semibold hover:bg-[#d9dfee]',
  outline: 'border border-current font-semibold hover:bg-ink/5',
  danger: 'bg-error-700 text-white font-bold hover:bg-[#971f18]',
};

const SIZE: Record<ButtonSize, string> = {
  sm: 'min-h-11 px-4 py-2 rounded-[14px] gap-2 text-[15px]',
  md: 'min-h-12 px-[22px] py-2 rounded-control gap-2.5',
  lg: 'min-h-[62px] px-6 py-2 rounded-[20px] gap-2.5 text-lg',
};

export function buttonLook(look: ButtonLook = 'main', size: ButtonSize = 'md', extra = ''): string {
  return cx(
    'inline-flex items-center justify-center text-center leading-tight transition-colors',
    'disabled:cursor-not-allowed disabled:opacity-60',
    LOOK[look],
    SIZE[size],
    extra,
  );
}
