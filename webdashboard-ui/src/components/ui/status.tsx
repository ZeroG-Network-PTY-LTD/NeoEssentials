import type { ReactNode, Ref } from 'react';
import {
  CHECK_STATES,
  gamemodeCode,
  gamemodeLabel,
  statusCode,
  statusKey,
  statusLabel,
  type LampTone,
} from '../../lib/stationCodes';

/**
 * Phase chip: square lamp + UPPERCASE state word, or (compact) the 3-letter code with an
 * sr-only word. `status` is any API value; it is normalised with statusKey(), so "PENDING",
 * "pending" and "Pending" all map to data-status="pending".
 */
export function Phase({
  status,
  compact = false,
  label,
  code,
  className = '',
}: {
  status: string;
  compact?: boolean;
  /** Override the word (defaults to STATUS_LABEL). */
  label?: ReactNode;
  /** Override the 3-letter code shown when compact. */
  code?: string;
  className?: string;
}) {
  const key = statusKey(status);
  const text = label ?? statusLabel(key);
  return (
    <span data-status={key} className={`phase${compact ? ' phase--compact' : ''} ${className}`}>
      {CHECK_STATES.has(key) ? (
        <span className="lamp lamp--check" aria-hidden="true">
          ✓
        </span>
      ) : (
        <span className="lamp" aria-hidden="true" />
      )}
      {compact ? (
        <>
          <span aria-hidden="true">{code ?? statusCode(key)}</span>
          <span className="sr-only">{text}</span>
        </>
      ) : (
        text
      )}
    </span>
  );
}

const LAMP_TONE_CLASS: Record<LampTone, string> = {
  ok: 'lamp--ok',
  warn: 'lamp--warn',
  down: 'lamp--down',
  off: 'lamp--off',
};

/** Square status light. Always pair it with a word or code: <Lamp tone="ok" /> Operational */
export function Lamp({ tone, small = false, className = '' }: { tone: LampTone; small?: boolean; className?: string }) {
  return <span className={`lamp ${small ? '' : 'lamp--lg'} ${LAMP_TONE_CLASS[tone]} ${className}`} aria-hidden="true" />;
}

/** Lamp + mono word for any tone: <ToneWord tone="warn" word="LAG" sr="Server is lagging" /> */
export function ToneWord({ tone, word, sr, className = '' }: { tone: LampTone; word: string; sr?: string; className?: string }) {
  return (
    <span className={`inline-flex items-center gap-2 ${className}`}>
      <Lamp tone={tone} />
      <span className="code-micro" aria-hidden={sr ? true : undefined}>
        {word}
      </span>
      {sr && <span className="sr-only">{sr}</span>}
    </span>
  );
}

/** Player presence: lamp + ONLINE / OFFLINE (compact: ONL / OFF with an sr-only word). */
export function Presence({ online, compact = false, className = '' }: { online: boolean; compact?: boolean; className?: string }) {
  const key = online ? 'online' : 'offline';
  return (
    <span data-status={key} className={`presence ${className}`}>
      <span className="lamp" aria-hidden="true" />
      {compact ? (
        <>
          <span className="code-micro" aria-hidden="true">
            {online ? 'ONL' : 'OFF'}
          </span>
          <span className="sr-only">{online ? 'Online' : 'Offline'}</span>
        </>
      ) : (
        <span className="code-micro">{online ? 'ONLINE' : 'OFFLINE'}</span>
      )}
    </span>
  );
}

/** Gamemode as a boxed mono code: SRV / CRE / ADV / SPC, with the full name for screen readers. */
export function GameMode({ mode, className = '' }: { mode: string; className?: string }) {
  const label = gamemodeLabel(mode);
  return (
    <span className={`slug ${className}`} title={label}>
      <span aria-hidden="true">{gamemodeCode(mode)}</span>
      <span className="sr-only">{label}</span>
    </span>
  );
}

const NOTICE_CODE = { err: 'ERR', hold: 'HOLD', ok: 'OK', note: 'NOTE' } as const;
export type NoticeTone = keyof typeof NOTICE_CODE;

/**
 * Replaces callouts, alert boxes and emoji. err gets role="alert". Wrap an ok notice that
 * confirms an action in role="status" (or pass role). Pass focusRef to move focus to a
 * form-level error after failed validation.
 */
export function Notice({
  tone = 'note',
  code,
  className = '',
  children,
  focusRef,
  role,
}: {
  tone?: NoticeTone;
  code?: string;
  className?: string;
  children: ReactNode;
  focusRef?: Ref<HTMLDivElement>;
  role?: string;
}) {
  return (
    <div
      ref={focusRef}
      tabIndex={focusRef ? -1 : undefined}
      className={`notice ${className}`}
      data-tone={tone}
      role={role ?? (tone === 'err' ? 'alert' : undefined)}
    >
      <span className="notice-code">{code ?? NOTICE_CODE[tone]}</span>
      {children}
    </div>
  );
}
