import { PropsWithChildren, useEffect, useRef, useState } from 'react';
import { Link, useLocation, useNavigate } from 'react-router-dom';
import { useAuth } from '../lib/auth';
import * as mcApi from '../lib/mcApi';
import { NAV_CODES } from '../lib/stationCodes';
import { NavIcon } from '../lib/navIcons';
import { ThemeToggle, UtcClock } from '../components/ui/chrome';
import { Lamp } from '../components/ui/status';
import { PlayerHead } from '../components/ui/readouts';

/**
 * Ground Station console shell for every signed-in page: sticky solid header (brand frame,
 * wordmark, UTC clock, API link lamp, account, NIGHT|DAY switch, Menu on small screens), a
 * left nav rail at >=1024px with the 3px accent bar on the current page, main#main, and the
 * ruler footer.
 *
 * Originally ported from the external Laravel dashboard's DashboardLayout.tsx: `route()`/
 * `<Link href>` (Ziggy/Inertia) became react-router's `<Link to>`; `usePage().props.auth.user`
 * became `useAuth()`; the server-injected `apiReachable` Inertia prop became a local check
 * against the mod's own /api/server/status. No real-time wiring in this layout.
 *
 * `density` (default "compact") sets data-density on the content wrapper: a quieter sky and a
 * 1280px content width, as for staff tool pages. Pass "default" for a roomier page.
 */
type NavGroup = 'Server' | 'Admin' | 'Moderation' | 'Accounts';
type NavItem = { label: string; href: string; group: NavGroup };

const GROUP_ORDER: NavGroup[] = ['Server', 'Admin', 'Moderation', 'Accounts'];

export default function DashboardLayout({ children, density = 'compact' }: PropsWithChildren<{ density?: 'compact' | 'default' }>) {
  const location = useLocation();
  const navigate = useNavigate();
  const { user, isAdmin, logout, can } = useAuth();
  const [mobileNavOpen, setMobileNavOpen] = useState(false);
  const [reachable, setReachable] = useState(true);
  const [serverProfile, setServerProfile] = useState<{ serverName: string | null; minecraftVersion: string | null } | null>(null);
  const menuButtonRef = useRef<HTMLButtonElement>(null);

  useEffect(() => setMobileNavOpen(false), [location.pathname]);

  // Menu sheet: Escape closes it and returns focus to the Menu button.
  useEffect(() => {
    if (!mobileNavOpen) return;
    const onKey = (e: KeyboardEvent) => {
      if (e.key === 'Escape') {
        setMobileNavOpen(false);
        menuButtonRef.current?.focus();
      }
    };
    document.addEventListener('keydown', onKey);
    return () => document.removeEventListener('keydown', onKey);
  }, [mobileNavOpen]);

  useEffect(() => {
    let cancelled = false;
    mcApi
      .status()
      .then(() => !cancelled && setReachable(true))
      .catch(() => !cancelled && setReachable(false));
    return () => {
      cancelled = true;
    };
  }, [location.pathname]);

  // Only changes on server restart/mod update, so one fetch on mount is enough - no need to
  // re-poll per route change like status() above.
  useEffect(() => {
    let cancelled = false;
    mcApi
      .serverProfile()
      .then((p) => !cancelled && setServerProfile(p))
      .catch(() => !cancelled && setServerProfile(null));
    return () => {
      cancelled = true;
    };
  }, []);

  // CUSTOM-role users (see webDashboard.groupPermissions) only see a nav item if can() says
  // their granted tab permissions cover it. isAdmin/the other 3 fixed roles are unaffected:
  // can() returns false for them by design (see auth.tsx) so `||` below falls through to
  // exactly the same boolean these items already used before CUSTOM existed.
  const nav: NavItem[] = [
    { label: 'Overview', href: '/', group: 'Server' },
    ...(isAdmin || can('players') ? [{ label: 'Players', href: '/players', group: 'Server' as const }] : []),
    ...(isAdmin || can('economy') ? [{ label: 'Economy', href: '/economy', group: 'Server' as const }] : []),
    ...(isAdmin || can('warps') ? [{ label: 'Warps', href: '/warps', group: 'Server' as const }] : []),
    ...(isAdmin || can('kits') ? [{ label: 'Kits', href: '/kits', group: 'Server' as const }] : []),
    ...(isAdmin || can('holograms') ? [{ label: 'Holograms', href: '/holograms', group: 'Server' as const }] : []),
    ...(isAdmin || can('discord') ? [{ label: 'Discord', href: '/discord', group: 'Server' as const }] : []),
    ...(isAdmin || can('permissions') ? [{ label: 'Permissions', href: '/permissions', group: 'Admin' as const }] : []),
    ...(isAdmin || can('backups') ? [{ label: 'Backups', href: '/backups', group: 'Admin' as const }] : []),
    ...(isAdmin || can('commands') ? [{ label: 'Commands', href: '/commands', group: 'Admin' as const }] : []),
    ...(isAdmin || can('logging') ? [{ label: 'Logs', href: '/logs', group: 'Admin' as const }] : []),
    // Filing a report is open to everyone (matches the in-game /report command, whose
    // permission node is granted to every player by default). Reviewing the queue is
    // staff-only, same as /reports and /reviewreport in-game: separate nav item below.
    { label: 'Report', href: '/report', group: 'Moderation' },
    ...(isAdmin || can('moderation') ? [{ label: 'Reports', href: '/reports', group: 'Moderation' as const }] : []),
    // IP-level bans/mutes are admin-only: a broader, more severe action than per-player
    // moderation (affects anyone sharing that IP), same gate as Reports.
    ...(isAdmin || can('moderation') ? [{ label: 'IP Bans', href: '/ip-bans', group: 'Moderation' as const }] : []),
    // Jail cell management (create/remove by coordinates): admin-only, matching the
    // in-game /setjail permission node. Jailing/unjailing a specific PLAYER into an
    // existing cell stays on the Players page, not here.
    ...(isAdmin || can('moderation') ? [{ label: 'Jails', href: '/jails', group: 'Moderation' as const }] : []),
    // Mod dashboard account management is admin-only, same gate as the external
    // dashboard's copy of this page.
    ...(isAdmin || can('users') ? [{ label: 'Users', href: '/users', group: 'Accounts' as const }] : []),
  ];

  // Always-available station links, under the main groups.
  const stationLinks: { label: string; href: string }[] = [
    { label: 'Player lookup', href: '/lookup' },
    { label: 'Settings', href: '/settings' },
  ];

  const groups = GROUP_ORDER.map((g) => ({ group: g, items: nav.filter((n) => n.group === g) })).filter((g) => g.items.length > 0);

  const serverLine =
    serverProfile?.serverName || serverProfile?.minecraftVersion
      ? [serverProfile.serverName, serverProfile.minecraftVersion].filter(Boolean).join(' · ')
      : 'internal dashboard';

  const handleLogout = () => {
    logout();
    navigate('/login');
  };

  const isCurrent = (href: string) => location.pathname === href;

  const linkState = (
    <span className="link-state" title={reachable ? 'API connected' : 'API unreachable'}>
      <Lamp tone={reachable ? 'ok' : 'down'} />
      <span className={`code-micro ${reachable ? 'text-ink-2' : 'text-danger'}`} aria-hidden="true">
        {reachable ? 'API LINK' : 'API LOST'}
      </span>
      <span className="sr-only">{reachable ? 'API connected' : 'API unreachable'}</span>
    </span>
  );

  return (
    <>
      <a href="#main" className="skip-link btn btn-primary">
        Skip to content
      </a>

      <header className="site-header">
        <div className="site-header-inner site-header-inner--wide">
          <Link to="/" className="brand" aria-label="NeoEssentials dashboard home">
            <span className="brand-frame">
              <img src="/logo.png" alt="" width={24} height={24} className="h-6 w-6 object-contain" />
            </span>
            <span className="wordmark" aria-hidden="true">
              <b>ZeroG</b> <span>NeoEssentials</span>
            </span>
          </Link>
          <UtcClock />

          <div className="ml-auto flex min-w-0 items-center gap-3">
            <span className="hidden sm:inline-flex">{linkState}</span>
            <span className="nav-sep hidden lg:block" aria-hidden="true" />
            <Link
              to="/settings"
              className="user-chip hidden lg:inline-flex"
              title="Account settings"
              aria-current={isCurrent('/settings') ? 'page' : undefined}
            >
              <PlayerHead uuid={user?.mcUuid} name={user?.username} size={20} />
              <span className="user-chip-name">{user?.username}</span>
              {user?.role && <span className="code-micro text-ink-2">{user.role}</span>}
            </Link>
            <button type="button" onClick={handleLogout} className="btn btn-ghost btn-sm hidden lg:inline-flex">
              Log out
            </button>
            <ThemeToggle />
            <button
              ref={menuButtonRef}
              type="button"
              className="menu-button lg:hidden"
              aria-expanded={mobileNavOpen}
              aria-controls="station-menu"
              onClick={() => setMobileNavOpen((o) => !o)}
            >
              {mobileNavOpen ? 'Close' : 'Menu'}
            </button>
          </div>
        </div>
      </header>

      {mobileNavOpen && (
        <nav id="station-menu" className="menu-sheet lg:hidden" aria-label="Dashboard">
          <div className="flex flex-wrap items-center justify-between gap-x-4 gap-y-2 px-4 py-3">
            <span className="header-readout">{serverLine}</span>
            {linkState}
          </div>
          {groups.map(({ group, items }) => (
            <div key={group}>
              <p className="navrail-label">{group}</p>
              {items.map(({ label, href }) => (
                <Link
                  key={label}
                  to={href}
                  className="row grid-cols-[16px_40px_minmax(0,1fr)] gap-x-3"
                  aria-current={isCurrent(href) ? 'page' : undefined}
                >
                  <NavIcon href={href} />
                  <span className="navrail-code">{NAV_CODES[href]}</span>
                  {label}
                </Link>
              ))}
            </div>
          ))}
          <p className="navrail-label">Station</p>
          {stationLinks.map(({ label, href }) => (
            <Link
              key={href}
              to={href}
              className="row grid-cols-[16px_40px_minmax(0,1fr)] gap-x-3"
              aria-current={isCurrent(href) ? 'page' : undefined}
            >
              <NavIcon href={href} />
                  <span className="navrail-code">{NAV_CODES[href]}</span>
              {label}
            </Link>
          ))}
          <div className="flex items-center justify-between gap-3 border-t border-rule px-4 py-3">
            <span className="inline-flex min-w-0 items-center gap-3">
              <PlayerHead uuid={user?.mcUuid} name={user?.username} size={20} />
              <span className="user-chip-name">{user?.username}</span>
              {user?.role && <span className="code-micro text-ink-2">{user.role}</span>}
            </span>
            <button type="button" onClick={handleLogout} className="btn btn-secondary btn-sm">
              Log out
            </button>
          </div>
        </nav>
      )}

      <div className="console">
        <nav className="console-rail" aria-label="Dashboard">
          <div className="console-rail-head">
            <p className="code-micro text-ink-2">NODE</p>
            <p className="header-readout mt-1 block text-ink" title={serverLine}>
              {serverLine}
            </p>
          </div>
          {groups.map(({ group, items }) => (
            <div key={group} className="navrail-group">
              <p className="navrail-label">{group}</p>
              <ul>
                {items.map(({ label, href }) => (
                  <li key={label}>
                    <Link to={href} className="navrail-link" aria-current={isCurrent(href) ? 'page' : undefined}>
                      <NavIcon href={href} />
                  <span className="navrail-code">{NAV_CODES[href]}</span>
                      {label}
                    </Link>
                  </li>
                ))}
              </ul>
            </div>
          ))}
          <div className="navrail-group mt-4 border-t border-rule pt-4">
            <ul>
              {stationLinks.map(({ label, href }) => (
                <li key={href}>
                  <Link to={href} className="navrail-link" aria-current={isCurrent(href) ? 'page' : undefined}>
                    <NavIcon href={href} />
                  <span className="navrail-code">{NAV_CODES[href]}</span>
                    {label}
                  </Link>
                </li>
              ))}
            </ul>
          </div>
        </nav>

        <main id="main" className="wrap console-main pt-8">
          <div data-density={density === 'compact' ? 'compact' : undefined}>{children}</div>
        </main>
      </div>

      <footer className="ruler-footer">
        <div className="ruler-strip" aria-hidden="true" />
        <div className="wrap ruler-footer-inner max-w-[1440px]">
          <p className="mono text-xs text-ink-2">ZEROG NETWORK · NEOESSENTIALS GROUND STATION</p>
          <p className="text-[13px] text-ink-2">Served by the NeoEssentials mod · {serverLine}</p>
        </div>
      </footer>
    </>
  );
}
