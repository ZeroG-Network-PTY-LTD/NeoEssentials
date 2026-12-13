import { useState, type ReactNode } from 'react';
import { blockCoord, dimensionCode, shortUuid, tpsTone, TONE_WORD } from '../../lib/stationCodes';
import { Lamp } from './status';

const VALUE_UNIT = /^([-+]?[\d.,]+)(\s?)([a-zA-Z%µ]+)$/;

/** "38 ms" -> 38 + smaller mono "ms". Text content is unchanged for screen readers. */
export function UnitValue({ children }: { children: string | number }) {
  const m = VALUE_UNIT.exec(String(children));
  if (!m) return <>{children}</>;
  return (
    <>
      {m[1]}
      {m[2]}
      <span className="unit">{m[3]}</span>
    </>
  );
}

/** Big mono number with a plain label under it. Use inside <ReadoutStrip>. */
export function Stat({
  label,
  value,
  hint,
  className = '',
}: {
  label: ReactNode;
  value: ReactNode;
  /** Small mono line under the label, e.g. "OF 20 SLOTS". */
  hint?: ReactNode;
  className?: string;
}) {
  return (
    <div className={className}>
      <div className="readout-big">
        {typeof value === 'string' || typeof value === 'number' ? <UnitValue>{value}</UnitValue> : value}
      </div>
      <div className="mt-1 text-[13px] text-ink-2">{label}</div>
      {hint && <div className="readout mt-0.5 text-ink-2">{hint}</div>}
    </div>
  );
}

/** Row of Stats between rules, with hairline dividers. Wraps on narrow screens. */
export function ReadoutStrip({ className = '', children }: { className?: string; children?: ReactNode }) {
  return <div className={`readout-strip border-y border-rule py-3 ${className}`}>{children}</div>;
}

/** Metadata grid: small-caps labels over mono values; 2 columns, 3 when the box is wide. */
export function Telemetry({
  items,
  className = '',
}: {
  items: { label: ReactNode; value: ReactNode; wide?: boolean; key?: string }[];
  className?: string;
}) {
  return (
    <div className={`telemetry-box ${className}`}>
      <dl className="telemetry">
        {items.map((it, i) => (
          <div key={it.key ?? (typeof it.label === 'string' ? it.label : i)} className={it.wide ? 'telemetry-wide' : undefined}>
            <dt>{it.label}</dt>
            <dd>{it.value}</dd>
          </div>
        ))}
      </dl>
    </div>
  );
}

/** Mono call-sign: names, IDs, versions, IPs, warp names. */
export function Callsign({ children, className = '', title }: { children: ReactNode; className?: string; title?: string }) {
  return (
    <span className={`callsign ${className}`} title={title}>
      {children}
    </span>
  );
}

/** UUID as a mono call-sign; `short` shows the first 8 hex digits with the full id as a tooltip. */
export function Uuid({ uuid, short = false, className = '' }: { uuid: string; short?: boolean; className?: string }) {
  return (
    <span className={`callsign ${className}`} title={uuid}>
      {short ? shortUuid(uuid) : uuid}
    </span>
  );
}

/** Block coordinates "X 120 · Y 64 · Z -301 · OVW" in tabular mono. Values are floored. */
export function Coords({
  x,
  y,
  z,
  dimension,
  className = '',
}: {
  x: number;
  y: number;
  z: number;
  dimension?: string | null;
  className?: string;
}) {
  return (
    <span className={`readout coords ${className}`}>
      <span className="coords-axis">X</span> {blockCoord(x)} · <span className="coords-axis">Y</span> {blockCoord(y)} ·{' '}
      <span className="coords-axis">Z</span> {blockCoord(z)}
      {dimension && (
        <>
          {' · '}
          <span aria-hidden="true" title={dimension}>
            {dimensionCode(dimension)}
          </span>
          <span className="sr-only">{dimension}</span>
        </>
      )}
    </span>
  );
}

/** Server TPS: lamp (OK / LAG / LOW) + mono value. */
export function TpsReadout({ tps, className = '' }: { tps: number | null | undefined; className?: string }) {
  const tone = tpsTone(tps);
  return (
    <span className={`inline-flex items-center gap-2 ${className}`}>
      <Lamp tone={tone} />
      <span className="readout">{tps == null ? '··' : tps.toFixed(1)} TPS</span>
      <span className="code-micro text-ink-2">{TONE_WORD[tone]}</span>
    </span>
  );
}

/**
 * Framed square player head (mc-heads.net avatar, pixelated). Never round. Falls back to the
 * first letter of `name` in a framed box when there is no UUID, or when the avatar fails to
 * load (offline-mode UUIDs, mc-heads.net down, no internet on the server's network).
 */
export function PlayerHead({
  uuid,
  name,
  size = 24,
  className = '',
}: {
  uuid: string | null | undefined;
  name?: string | null;
  size?: number;
  className?: string;
}) {
  // Remember which UUID failed, so a row that gets reused for a different player tries again.
  const [failedUuid, setFailedUuid] = useState<string | null>(null);
  if (!uuid || failedUuid === uuid) {
    return (
      <span
        className={`skin-frame skin-frame--empty ${className}`}
        style={{ width: size + 6, height: size + 6, fontSize: Math.max(10, Math.round(size * 0.5)) }}
        aria-hidden="true"
      >
        {(name ?? '?').slice(0, 1).toUpperCase()}
      </span>
    );
  }
  return (
    <span className={`skin-frame ${className}`}>
      <img
        src={`https://mc-heads.net/avatar/${uuid}/${Math.max(8, size * 2)}`}
        alt=""
        width={size}
        height={size}
        onError={() => setFailedUuid(uuid)}
      />
    </span>
  );
}
