import { PropsWithChildren } from 'react';
import { Phase } from '../ui/status';

/** Legacy colour names mapped onto Ground Station tones (see .phase[data-tone] in theme.css). */
const VARIANT_TONE = {
    cyan: 'info',
    purple: 'violet',
    moss: 'ok',
    ember: 'danger',
    neutral: 'neutral',
} as const;

/**
 * Phase chip. Two ways to use it:
 *
 * - Preferred: `<Badge status="pending" />` (any data-status key or API value such as
 *   "PENDING", "ADMIN", "online"). Renders <Phase>: lamp + state word, or with `compact` the
 *   3-letter code (PND, ADM, ONL) plus an sr-only word. Children, if given, replace the word.
 * - Legacy: `<Badge variant="moss" dot>configured</Badge>`. Same square chip, colour from the
 *   tone; `dot` adds a square lamp. Text is uppercased mono by CSS, so keep it short.
 */
export default function Badge({
    variant = 'neutral',
    dot = false,
    status,
    compact = false,
    code,
    className = '',
    children,
}: PropsWithChildren<{
    variant?: keyof typeof VARIANT_TONE;
    dot?: boolean;
    status?: string;
    compact?: boolean;
    code?: string;
    className?: string;
}>) {
    if (status) {
        return (
            <Phase
                status={status}
                compact={compact}
                code={code}
                label={children ?? undefined}
                className={className}
            />
        );
    }
    return (
        <span className={`phase phase--compact ${className}`} data-tone={VARIANT_TONE[variant]}>
            {dot && <span className="lamp" aria-hidden="true" />}
            {children}
        </span>
    );
}
