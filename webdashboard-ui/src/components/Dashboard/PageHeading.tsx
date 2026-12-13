import { LucideIcon } from 'lucide-react';
import { ReactNode } from 'react';
import { useLocation } from 'react-router-dom';
import { navCode } from '../../lib/stationCodes';
import { ChartBand } from '../ui/panels';

/**
 * Page header as a Ground Station chart band: graticule band flush under the site header,
 * mono kicker, sentence-case title, optional subtitle, and a right-hand aside for a count
 * readout and actions. Must be the first child inside <DashboardLayout>.
 *
 * The kicker defaults to "NEOESSENTIALS · <route code>" (PLR, ECO, RVW ...; see NAV_CODES).
 * `count` renders as a readout, e.g. "12 TOTAL" (change the word with countLabel).
 * `icon` is accepted for compatibility and ignored.
 */
export default function PageHeading({
    title,
    count,
    countLabel = 'TOTAL',
    subtitle,
    action,
    kicker,
    readout,
    size = 'sm',
    children,
}: {
    title: string;
    /** @deprecated ignored: no decorative icons. */
    icon?: LucideIcon;
    count?: number;
    /** Uppercase machine word after the count: "ONLINE", "OPEN", "TRACKED". */
    countLabel?: string;
    subtitle?: string;
    action?: ReactNode;
    /** Mono machine kicker above the title; overrides the route default. */
    kicker?: ReactNode;
    /** Extra readout in the aside (before the action), e.g. <span className="readout">TPS 19.8</span>. */
    readout?: ReactNode;
    /** "sm" (default, tool pages) or "md" for a larger top-level title. */
    size?: 'sm' | 'md';
    /** Rendered under the title row inside the band (e.g. a SwitchBank of filters). */
    children?: ReactNode;
}) {
    const { pathname } = useLocation();
    const code = navCode(pathname);
    const k = kicker ?? (code ? `NEOESSENTIALS · ${code}` : 'NEOESSENTIALS');
    const hasAside = count !== undefined || readout || action;

    return (
        <ChartBand
            title={title}
            titleClass={size === 'sm' ? 'page-title page-title--sm' : 'page-title'}
            kicker={k}
            subtitle={subtitle}
            aside={
                hasAside ? (
                    <>
                        {count !== undefined && (
                            <p className="readout text-ink-2">
                                <span className="text-ink">{count}</span> {countLabel}
                            </p>
                        )}
                        {readout}
                        {action}
                    </>
                ) : undefined
            }
        >
            {children && <div className="mt-5">{children}</div>}
        </ChartBand>
    );
}
