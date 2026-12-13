import type { ReactNode } from 'react';

/**
 * Graticule page header. One per page, as the first child of main (DashboardLayout's main
 * already has the 32px top padding the band cancels). The kicker is mono machine data only
 * ("NEOESSENTIALS · PLR", "PLAYER · 069A79F4"), never a category word.
 */
export function ChartBand({
  title,
  titleClass = 'page-title page-title--sm',
  kicker,
  subtitle,
  aside,
  children,
  tall = false,
  className = '',
}: {
  title: ReactNode;
  titleClass?: string;
  kicker?: ReactNode;
  subtitle?: ReactNode;
  aside?: ReactNode;
  children?: ReactNode;
  tall?: boolean;
  className?: string;
}) {
  return (
    <header className={`chart-band${tall ? ' chart-band--tall' : ''} ${className}`}>
      <div className="chart-band-row">
        <div className="min-w-0">
          {kicker && <p className="mono mb-2 text-sm font-semibold text-ink-2">{kicker}</p>}
          <h1 className={titleClass}>{title}</h1>
          {subtitle && <p className="page-subtitle">{subtitle}</p>}
        </div>
        {aside && <div className="flex flex-wrap items-center gap-3">{aside}</div>}
      </div>
      {children}
    </header>
  );
}

/**
 * Operated panel (a form, a console, quick actions, telemetry): --panel fill, registration
 * ticks, mono label cut into the top border. Not a generic card: lists and read-only content
 * go in a Panel instead.
 */
export function Instrument({
  label,
  labelId,
  title,
  action,
  chart = false,
  as: Tag = 'section',
  className = '',
  children,
}: {
  /** Machine label on the border, e.g. "BAN PLAYER", "CONSOLE". Uppercased by CSS. */
  label: string;
  /** Set to use the label as the panel's accessible name. */
  labelId?: string;
  /** Optional sentence-case h2 inside the panel. */
  title?: ReactNode;
  /** Optional control at the top right (inside the panel). */
  action?: ReactNode;
  chart?: boolean;
  as?: 'section' | 'div' | 'aside';
  className?: string;
  children?: ReactNode;
}) {
  return (
    <Tag
      className={`instrument${chart ? ' instrument--chart' : ''} ${className}`}
      aria-labelledby={labelId}
      aria-label={labelId ? undefined : label}
    >
      <span className="instrument-label" id={labelId} aria-hidden={labelId ? undefined : true}>
        {label}
      </span>
      {(title || action) && (
        <div className="instrument-head">
          {title ? <h2 className="section-title">{title}</h2> : <span />}
          {action}
        </div>
      )}
      {children}
    </Tag>
  );
}

/**
 * A titled section between rules: section-title left, readout meta + actions right, a
 * --rule-strong line under the head. This is the default container for lists, boards and
 * read-only content (replaces the old Card).
 */
export function Panel({
  title,
  meta,
  action,
  flush = false,
  as: Tag = 'section',
  className = '',
  bodyClassName = '',
  children,
}: {
  title?: ReactNode;
  /** Mono readout on the right, e.g. "12 ONLINE". */
  meta?: ReactNode;
  action?: ReactNode;
  /** No top padding on the body: use when the body starts with Rows or a Board. */
  flush?: boolean;
  as?: 'section' | 'div';
  className?: string;
  bodyClassName?: string;
  children?: ReactNode;
}) {
  const hasHead = Boolean(title || meta || action);
  return (
    <Tag className={className}>
      {hasHead && (
        <div className="panel-head">
          {title ? <h2 className="section-title">{title}</h2> : <span />}
          {(meta || action) && (
            <div className="panel-head-aside">
              {meta && <span className="readout text-ink-2">{meta}</span>}
              {action}
            </div>
          )}
        </div>
      )}
      <div className={`${hasHead ? (flush ? 'panel-body panel-body--flush' : 'panel-body') : ''} ${bodyClassName}`}>{children}</div>
    </Tag>
  );
}

/** Plain --bg-deep edit box, no ticks: secondary edit forms inside a Panel. */
export function Well({ className = '', children }: { className?: string; children?: ReactNode }) {
  return <div className={`well ${className}`}>{children}</div>;
}
