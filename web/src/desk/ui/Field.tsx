import {
  useId,
  type InputHTMLAttributes,
  type ReactNode,
  type Ref,
  type SelectHTMLAttributes,
  type TextareaHTMLAttributes,
} from 'react';
import { cx } from './cx';

type Common = {
  label: ReactNode;
  hint?: ReactNode;
  /** Turns the field red and is read out with it. */
  error?: string | undefined;
  /** Adds "optional" to the label. Everything else is needed. */
  optional?: boolean;
  /** On the wrapper, e.g. a grid span. */
  className?: string;
};

type Control = { id: string; 'aria-invalid'?: true; 'aria-describedby'?: string };

const CONTROL =
  'w-full min-w-0 rounded-[14px] border bg-white px-4 text-ink placeholder:text-ink-muted ' +
  'focus:border-blue focus:outline-none focus:ring-2 focus:ring-blue/30 disabled:bg-canvas disabled:text-ink-muted';

function FieldFrame({
  label,
  hint,
  error,
  optional = false,
  className,
  children,
}: Common & { children: (control: Control, look: string) => ReactNode }) {
  const id = useId();
  const noteId = `${id}-note`;
  const control: Control = {
    id,
    ...(error ? { 'aria-invalid': true } : {}),
    ...(error || hint ? { 'aria-describedby': noteId } : {}),
  };
  return (
    <div className={cx('min-w-0', className)}>
      <label htmlFor={id} className="mb-1.5 block font-semibold">
        {label}
        {optional && <span className="font-normal text-ink-muted"> (optional)</span>}
      </label>
      {children(control, cx(CONTROL, error ? 'border-error-700' : 'border-line-strong'))}
      {(error || hint) && (
        <p
          id={noteId}
          className={cx(
            'mt-1.5 text-[15px]',
            error ? 'font-semibold text-error-700' : 'text-ink-muted',
          )}
        >
          {error ?? hint}
        </p>
      )}
    </div>
  );
}

type Value = { value: string; onChange: (value: string) => void };
type Rest<T> = Omit<T, 'value' | 'onChange' | 'className' | 'id'>;

/** One line of text. `type="date"`, "email" and "tel" work as well. */
export function TextField({
  label,
  hint,
  error,
  optional,
  className,
  value,
  onChange,
  ...rest
}: Common & Value & { ref?: Ref<HTMLInputElement> } & Rest<InputHTMLAttributes<HTMLInputElement>>) {
  return (
    <FieldFrame
      {...{ label, hint, error, optional: optional ?? false, className: className ?? '' }}
    >
      {(control, look) => (
        <input
          {...control}
          value={value}
          onChange={(e) => onChange(e.target.value)}
          className={`${look} h-12`}
          {...rest}
        />
      )}
    </FieldFrame>
  );
}

export function TextArea({
  label,
  hint,
  error,
  optional,
  className,
  value,
  onChange,
  ...rest
}: Common & Value & Rest<TextareaHTMLAttributes<HTMLTextAreaElement>>) {
  return (
    <FieldFrame
      {...{ label, hint, error, optional: optional ?? false, className: className ?? '' }}
    >
      {(control, look) => (
        <textarea
          rows={3}
          {...control}
          value={value}
          onChange={(e) => onChange(e.target.value)}
          className={`${look} block resize-y py-3`}
          {...rest}
        />
      )}
    </FieldFrame>
  );
}

export function SelectField({
  label,
  hint,
  error,
  optional,
  className,
  value,
  onChange,
  children,
  ...rest
}: Common & Value & Rest<SelectHTMLAttributes<HTMLSelectElement>>) {
  return (
    <FieldFrame
      {...{ label, hint, error, optional: optional ?? false, className: className ?? '' }}
    >
      {(control, look) => (
        <select
          {...control}
          value={value}
          onChange={(e) => onChange(e.target.value)}
          className={`${look} h-12`}
          {...rest}
        >
          {children}
        </select>
      )}
    </FieldFrame>
  );
}
