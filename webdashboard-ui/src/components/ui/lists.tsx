import type { CSSProperties, HTMLAttributes, ReactNode } from 'react';

/** List between hairlines (replaces stacks of cards). Children are <Row>s. */
export function Rows({
  as: Tag = 'ul',
  className = '',
  children,
  ...rest
}: { as?: 'ul' | 'ol' | 'div'; className?: string; children?: ReactNode } & HTMLAttributes<HTMLElement>) {
  return (
    <Tag className={`rows ${className}`} {...rest}>
      {children}
    </Tag>
  );
}

/**
 * One row: min 56px, 12px 16px padding, bottom rule. It is display:grid with no columns, so
 * give it a layout with utilities (`flex items-center gap-3` or `grid-cols-[...]`).
 * - `status` (a data-status key such as "online", "banned", "pending") draws the 3px status bar.
 * - `current` marks the selected row with the accent bar (aria-current).
 * - Put className="row-link" on the row's main <a>/<button> to make the whole row clickable,
 *   and className="row-aside" on any other control inside it so it stays clickable.
 * - Rows containing a link or button get the hover state (--panel-2 + accent bar) for free.
 */
export function Row({
  as: Tag = 'li',
  status,
  current = false,
  className = '',
  children,
  ...rest
}: {
  as?: 'li' | 'div';
  status?: string;
  current?: boolean;
  className?: string;
  children?: ReactNode;
} & HTMLAttributes<HTMLElement>) {
  return (
    <Tag
      className={`row${status ? ' row--status' : ''} ${className}`}
      data-status={status}
      aria-current={current ? 'true' : undefined}
      {...rest}
    >
      {children}
    </Tag>
  );
}

/** Mono arrow for clickable rows; turns accent and nudges 3px on hover. */
export const RowArrow = () => (
  <span className="row-arrow" aria-hidden="true">
    →
  </span>
);

/**
 * Table ("board"). Children are <thead>/<tbody>. Status bar: <tr data-status="banned">.
 * Numeric columns: className="num" on th/td. Scrolls inside .board-scroll unless `stack`
 * (stacked 3-line rows on phones; mark cells .cell-id / .cell-phase / .cell-title / .cell-meta).
 */
export function Board({
  caption,
  dense = false,
  stack = false,
  ruled = false,
  density,
  minWidth,
  className = '',
  children,
}: {
  /** Machine caption, written uppercase: "TBL 1 · ONLINE PLAYERS". */
  caption?: string;
  dense?: boolean;
  stack?: boolean;
  ruled?: boolean;
  density?: 'compact' | 'default' | 'comfortable';
  /** Min width of the table inside the scroller, e.g. 720. */
  minWidth?: number | string;
  className?: string;
  children?: ReactNode;
}) {
  const cls = [
    'board',
    dense ? 'board--dense' : '',
    stack ? 'board--stack' : '',
    ruled ? 'board--ruled' : '',
    className,
  ]
    .filter(Boolean)
    .join(' ');
  const style: CSSProperties | undefined = minWidth && !stack ? { minWidth } : undefined;
  const table = (
    <table className={cls} data-density={density} style={style}>
      {caption && (
        <caption className="board-caption">
          <span>{caption}</span>
        </caption>
      )}
      {children}
    </table>
  );
  return stack ? table : <div className="board-scroll">{table}</div>;
}

/**
 * Empty state on a flat dot screen: a mono code chip plus one plain line.
 * Defaults read "NO SIGNAL" / "Nothing on this frequency". Children (e.g. a button) go under it.
 */
export function EmptyState({
  code = 'NO SIGNAL',
  title = 'Nothing on this frequency',
  className = '',
  children,
}: {
  code?: string;
  title?: ReactNode;
  className?: string;
  children?: ReactNode;
}) {
  return (
    <div className={`empty-state screen ${className}`}>
      <span className="screen-chip code-micro">{code}</span>
      <p className="screen-chip empty-state-title">{title}</p>
      {children && <div className="empty-state-body">{children}</div>}
    </div>
  );
}

/** Loading placeholder: flat skeleton blocks plus "Acquiring signal…". No shimmer. */
export function Acquiring({ className = '', lines = 3 }: { className?: string; lines?: number }) {
  const widths = ['w-2/3', 'w-full', 'w-5/6', 'w-3/4', 'w-1/2'];
  return (
    <div className={`flex flex-col gap-3 ${className}`} aria-busy="true">
      <span className="sr-only">Loading</span>
      {Array.from({ length: lines }, (_, i) => (
        <div key={i} className={`skeleton ${i === 0 ? 'h-9' : 'h-4'} ${widths[i % widths.length]}`} />
      ))}
      <p className="acquiring" aria-hidden="true">
        Acquiring signal…
      </p>
    </div>
  );
}
