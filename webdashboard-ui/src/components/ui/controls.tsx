import { forwardRef, type ButtonHTMLAttributes, type ReactNode } from 'react';

export type ButtonVariant = 'primary' | 'secondary' | 'ghost' | 'danger' | 'ok';
export type ButtonSize = 'sm' | 'md' | 'lg';

const VARIANT_CLASS: Record<ButtonVariant, string> = {
  primary: 'btn-primary',
  secondary: 'btn-secondary',
  ghost: 'btn-ghost',
  danger: 'btn-danger',
  ok: 'btn-ok',
};
const SIZE_CLASS: Record<ButtonSize, string> = { sm: 'btn-sm', md: '', lg: 'btn-lg' };

/** Class string for a button-looking element (use on <Link> / <a>): btnClass('secondary', 'sm'). */
export const btnClass = (variant: ButtonVariant = 'secondary', size: ButtonSize = 'md', block = false) =>
  ['btn', VARIANT_CLASS[variant], SIZE_CLASS[size], block ? 'btn-block' : ''].filter(Boolean).join(' ');

/** "Sending" + stepped dots. */
export function PendingLabel({ children = 'Working' }: { children?: ReactNode }) {
  return (
    <span className="pending-label">
      {children}
      <span className="pending-dots" aria-hidden="true" />
    </span>
  );
}

const stripDots = (s: string) => s.replace(/(\.{3}|…)\s*$/, '');

export type ButtonProps = ButtonHTMLAttributes<HTMLButtonElement> & {
  variant?: ButtonVariant;
  size?: ButtonSize;
  block?: boolean;
  /** Disables the button and swaps the label for "<pendingLabel>" + stepped dots. */
  pending?: boolean;
  pendingLabel?: string;
};

/**
 * .btn with a variant: primary (one per view, the key action), secondary (default), ghost
 * (tertiary, underline on hover), danger (destructive: ban, delete, kick), ok (confirming a
 * good state: unban, enable). type defaults to "button".
 */
export const Button = forwardRef<HTMLButtonElement, ButtonProps>(function Button(
  { variant = 'secondary', size = 'md', block = false, pending = false, pendingLabel, className = '', type = 'button', disabled, children, ...rest },
  ref,
) {
  return (
    <button
      ref={ref}
      type={type}
      disabled={pending || disabled}
      aria-busy={pending || undefined}
      className={`${btnClass(variant, size, block)} ${className}`}
      {...rest}
    >
      {pending ? <PendingLabel>{stripDots(pendingLabel ?? 'Working')}</PendingLabel> : children}
    </button>
  );
});

/** Submit button for a form: primary by default. */
export function SubmitButton({
  children,
  pending = false,
  pendingLabel = 'Sending',
  variant = 'primary',
  size = 'md',
  block = false,
  disabled,
  className = '',
}: {
  children: ReactNode;
  pending?: boolean;
  pendingLabel?: string;
  variant?: ButtonVariant;
  size?: ButtonSize;
  block?: boolean;
  disabled?: boolean;
  className?: string;
}) {
  return (
    <Button
      type="submit"
      variant={variant}
      size={size}
      block={block}
      pending={pending}
      pendingLabel={pendingLabel}
      disabled={disabled}
      className={className}
    >
      {children}
    </Button>
  );
}

/** Label row: label left; mono field id and accent REQ marker right. */
export function FieldHead({
  htmlFor,
  label,
  fieldId,
  required = false,
  labelId,
}: {
  htmlFor?: string;
  label: ReactNode;
  fieldId?: string;
  required?: boolean;
  labelId?: string;
}) {
  const L = htmlFor ? 'label' : 'span';
  return (
    <div className="field-head">
      <L className="field-label" htmlFor={htmlFor} id={labelId}>
        {label}
        {required && <span className="sr-only"> (required)</span>}
      </L>
      {(fieldId || required) && (
        <span className="field-meta" aria-hidden="true">
          {fieldId && <span className="field-id">{fieldId}</span>}
          {required && <span className="req">REQ</span>}
        </span>
      )}
    </div>
  );
}

/**
 * Label + control + help/error. The control itself is a plain element with className="field"
 * (input, select, textarea) passed as children; add aria-invalid and aria-describedby yourself
 * when there is an error (use `${htmlFor}-error` / `${htmlFor}-help` as ids).
 */
export function FormField({
  label,
  htmlFor,
  fieldId,
  required = false,
  help,
  error,
  className = '',
  children,
}: {
  label: ReactNode;
  htmlFor?: string;
  fieldId?: string;
  required?: boolean;
  help?: ReactNode;
  error?: ReactNode;
  className?: string;
  children: ReactNode;
}) {
  return (
    <div className={className}>
      <FieldHead htmlFor={htmlFor} label={label} fieldId={fieldId} required={required} />
      {children}
      {error ? (
        <p className="field-error" id={htmlFor ? `${htmlFor}-error` : undefined}>
          {error}
        </p>
      ) : help ? (
        <p className="field-help" id={htmlFor ? `${htmlFor}-help` : undefined}>
          {help}
        </p>
      ) : null}
    </div>
  );
}

export type SwitchOption<T extends string> = { value: T; label: ReactNode; title?: string };

/**
 * Segmented hardware switches (filters, tabs, gamemode pickers). The selected segment inverts.
 * Labels are uppercased by CSS. `scroll` lets a long bank scroll with an edge fade below 1024px.
 */
export function SwitchBank<T extends string>({
  options,
  value,
  onChange,
  label,
  scroll = false,
  small = false,
  className = '',
}: {
  options: SwitchOption<T>[];
  value: T;
  onChange: (value: T) => void;
  /** Accessible group name, e.g. "Report status". */
  label: string;
  scroll?: boolean;
  small?: boolean;
  className?: string;
}) {
  return (
    <div
      className={`switchbank${scroll ? ' switchbank--scroll' : ''}${small ? ' switchbank--sm' : ''} ${className}`}
      role="group"
      aria-label={label}
    >
      {options.map((o) => (
        <button key={o.value} type="button" title={o.title} aria-pressed={o.value === value} onClick={() => onChange(o.value)}>
          {o.label}
        </button>
      ))}
    </div>
  );
}

/** Alias of SwitchBank for tab-style toggles (e.g. Reports' Pending / All). */
export const SegmentedTabs = SwitchBank;
