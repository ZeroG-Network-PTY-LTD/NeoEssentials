import { useSyncExternalStore } from 'react';

/** Same key as the no-flash script in index.html. */
export const THEME_STORAGE_KEY = 'neoessentials-webui-theme';

type Theme = 'dark' | 'light';

const readTheme = (): Theme => (document.documentElement.dataset.theme === 'light' ? 'light' : 'dark');

function subscribeTheme(onChange: () => void) {
  const o = new MutationObserver(onChange);
  o.observe(document.documentElement, { attributes: true, attributeFilter: ['data-theme'] });
  return () => o.disconnect();
}

/**
 * NIGHT | DAY switch. One button with a fixed name and aria-pressed (pressed = dark), so the
 * announced state never contradicts a changing label. Persists to localStorage.
 */
export function ThemeToggle({ className = '' }: { className?: string }) {
  const theme = useSyncExternalStore<Theme | null>(subscribeTheme, readTheme, () => null);
  const isDark = theme !== 'light';
  function toggle() {
    const next: Theme = readTheme() === 'dark' ? 'light' : 'dark';
    document.documentElement.dataset.theme = next;
    try {
      localStorage.setItem(THEME_STORAGE_KEY, next);
    } catch {
      /* storage blocked: the choice still applies to this view */
    }
  }
  return (
    <button
      type="button"
      onClick={toggle}
      aria-label="Dark theme"
      aria-pressed={theme === null ? undefined : isDark}
      title={isDark ? 'Use light theme' : 'Use dark theme'}
      className={`theme-switch ${className}`}
    >
      <span aria-hidden="true" data-on={theme !== null && isDark ? 'true' : undefined}>
        NIGHT
      </span>
      <span aria-hidden="true" data-on={theme === 'light' ? 'true' : undefined}>
        DAY
      </span>
    </button>
  );
}

/** Fixed, decorative star chart. Static: nothing in the sky moves. Render once per page. */
export function GalaxyBackground() {
  return (
    <div className="galaxy-bg" aria-hidden="true">
      <div className="galaxy-stars" />
      <div className="galaxy-marks" />
      <div className="galaxy-orbit" />
      <div className="galaxy-orbit galaxy-orbit--outer" />
    </div>
  );
}

let now: number | null = null;
const nowSubs = new Set<() => void>();
let nowTimer: ReturnType<typeof setTimeout> | undefined;
function tick() {
  now = Math.floor(Date.now() / 60000) * 60000;
  nowSubs.forEach((f) => f());
  nowTimer = setTimeout(tick, 60000 - (Date.now() % 60000) + 50);
}
function subscribeNow(f: () => void) {
  nowSubs.add(f);
  if (nowSubs.size === 1) tick();
  return () => {
    nowSubs.delete(f);
    if (!nowSubs.size && nowTimer !== undefined) clearTimeout(nowTimer);
  };
}
/** Current time floored to the minute, shared by every subscriber; null until the first tick. */
export const useNow = () => useSyncExternalStore(subscribeNow, () => now, () => null);

/** Header station clock "UTC HH:MM". Decorative (aria-hidden), shown at >=1024px only. */
export function UtcClock() {
  const n = useNow();
  const hhmm = n === null ? '--:--' : new Date(n).toISOString().slice(11, 16);
  return (
    <span className="utc-clock" aria-hidden="true">
      UTC {hhmm}
    </span>
  );
}
