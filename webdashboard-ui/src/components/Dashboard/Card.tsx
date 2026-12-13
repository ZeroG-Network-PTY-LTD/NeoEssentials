import { LucideIcon } from 'lucide-react';
import { PropsWithChildren, ReactNode } from 'react';
import { Instrument, Panel, Well } from '../ui/panels';

export type CardVariant = 'panel' | 'instrument' | 'well';

/**
 * Legacy container, now rendered with Ground Station patterns (no card box, no icon tile):
 *
 * - variant="panel" (default): a titled section between rules. Title left as a
 *   section-title, `meta` readout + `action` right. `padded` = 12px gap under the head;
 *   without it the body is flush, for Rows / Boards / edge-to-edge lists.
 * - variant="instrument": an operated panel (forms, quick actions, consoles). The title (or
 *   `label`) becomes the mono label cut into the border. Always padded.
 * - variant="well": a plain --bg-deep box with an optional section-title.
 *
 * `icon`, `accent` and `interactive` are accepted for compatibility and ignored: Ground Station
 * has no decorative icons, and row hover comes from .row.
 */
export default function Card(
    props: PropsWithChildren<{
        title?: ReactNode;
        /** @deprecated ignored: no decorative icons. */
        icon?: LucideIcon;
        /** @deprecated ignored. */
        accent?: 'cyan' | 'purple' | 'moss' | 'ember';
        action?: ReactNode;
        padded?: boolean;
        /** @deprecated ignored: use Rows/Row for hoverable lists. */
        interactive?: boolean;
        className?: string;
        variant?: CardVariant;
        /** Instrument border label override (defaults to the title when it is a string). */
        label?: string;
        /** Mono readout shown right of the title (panel variant), e.g. "12 ONLINE". */
        meta?: ReactNode;
    }>,
) {
    const { title, action, padded = false, className = '', variant = 'panel', label, meta, children } = props;

    if (variant === 'instrument') {
        const borderLabel = label ?? (typeof title === 'string' ? title : 'PANEL');
        return (
            <Instrument
                label={borderLabel}
                title={label && title ? title : undefined}
                action={action}
                className={className}
            >
                {children}
            </Instrument>
        );
    }

    if (variant === 'well') {
        return (
            <Well className={className}>
                {(title || action) && (
                    <div className="instrument-head">
                        {title ? <h2 className="section-title">{title}</h2> : <span />}
                        {action}
                    </div>
                )}
                {children}
            </Well>
        );
    }

    return (
        <Panel title={title} meta={meta} action={action} flush={!padded} className={className}>
            {children}
        </Panel>
    );
}
