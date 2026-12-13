import { useEffect, useId, useRef, type ReactNode } from 'react';

/**
 * Modal dialog: an opaque instrument panel on a solid --bg scrim (native <dialog>, so focus is
 * trapped, the page behind is inert and Escape works). No blur, no translucency.
 *
 * Controlled: render it always and toggle `open`, or mount it with open={true}; either works.
 * Escape, the Close button and a click on the scrim all call onClose. Children render only
 * while open.
 */
export function Modal({
  open,
  onClose,
  title,
  label = 'DIALOG',
  footer,
  wide = false,
  children,
}: {
  open: boolean;
  onClose: () => void;
  /** Sentence-case heading, also the dialog's accessible name. */
  title: ReactNode;
  /** Machine label on the panel border, e.g. "CONFIRM", "HOMES · STEVE". */
  label?: string;
  /** Actions row under a hairline, right-aligned (put the primary or danger action last). */
  footer?: ReactNode;
  wide?: boolean;
  children?: ReactNode;
}) {
  const ref = useRef<HTMLDialogElement>(null);
  const titleId = useId();

  useEffect(() => {
    const d = ref.current;
    if (!d) return;
    if (open && !d.open) d.showModal();
    else if (!open && d.open) d.close();
  }, [open]);

  useEffect(() => {
    const d = ref.current;
    return () => {
      if (d?.open) d.close();
    };
  }, []);

  return (
    <dialog
      ref={ref}
      className={`modal${wide ? ' modal--wide' : ''}`}
      aria-labelledby={titleId}
      onCancel={(e) => {
        e.preventDefault();
        onClose();
      }}
      onClick={(e) => {
        if (e.target === e.currentTarget) onClose();
      }}
    >
      {open && (
        <div className="instrument">
          <span className="instrument-label" aria-hidden="true">
            {label}
          </span>
          <div className="modal-head">
            <h2 id={titleId} className="section-title">
              {title}
            </h2>
            <button type="button" className="btn btn-ghost btn-sm" onClick={onClose}>
              Close
            </button>
          </div>
          <div className="modal-body">{children}</div>
          {footer && <div className="modal-foot">{footer}</div>}
        </div>
      )}
    </dialog>
  );
}
