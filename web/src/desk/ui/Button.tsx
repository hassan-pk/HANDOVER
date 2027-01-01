import type { ButtonHTMLAttributes, ReactNode, Ref } from 'react';
import { Link } from 'react-router';
import { Spinner } from '../../components/Spinner';
import { buttonLook, type ButtonLook, type ButtonSize } from './buttonLook';

type Look = { look?: ButtonLook; size?: ButtonSize; className?: string };

export function Button({
  look = 'main',
  size = 'md',
  className,
  busy = false,
  type = 'button',
  disabled,
  children,
  ref,
  ...rest
}: Look &
  ButtonHTMLAttributes<HTMLButtonElement> & {
    /** Shows a spinner and blocks a second press. */
    busy?: boolean;
    ref?: Ref<HTMLButtonElement>;
  }) {
  return (
    <button
      ref={ref}
      type={type}
      className={buttonLook(look, size, className)}
      disabled={disabled || busy}
      aria-busy={busy || undefined}
      {...rest}
    >
      {busy && <Spinner size="sm" />}
      {children}
    </button>
  );
}

/** Looks like a button, goes to a page. `href` is for mailto:, downloads and other sites. */
export function ButtonLink({
  look = 'main',
  size = 'md',
  className,
  to,
  href,
  children,
  onClick,
}: Look & { children: ReactNode; onClick?: () => void } & (
    { to: string; href?: undefined } | { href: string; to?: undefined }
  )) {
  const classes = buttonLook(look, size, className);
  return to !== undefined ? (
    <Link to={to} className={classes} onClick={onClick}>
      {children}
    </Link>
  ) : (
    <a href={href} className={classes} onClick={onClick}>
      {children}
    </a>
  );
}

/** A square button with only an icon. `label` is read out and shown as a tooltip. */
export function IconButton({
  label,
  look = 'quiet',
  className,
  children,
  ...rest
}: { label: string; look?: ButtonLook } & Omit<
  ButtonHTMLAttributes<HTMLButtonElement>,
  'aria-label'
>) {
  return (
    <button
      type="button"
      aria-label={label}
      title={label}
      className={buttonLook(look, 'sm', `w-11 shrink-0 px-0! ${className ?? ''}`)}
      {...rest}
    >
      {children}
    </button>
  );
}
