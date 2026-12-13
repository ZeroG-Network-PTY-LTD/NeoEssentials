import { PropsWithChildren, ReactNode } from 'react';
import { Link } from 'react-router-dom';
import { ThemeToggle } from '../components/ui/chrome';

/**
 * Ground Station shell for the signed-out pages (Login, PublicLookup): sticky solid header with
 * brand frame, wordmark and the NIGHT|DAY switch, main#main.wrap, ruler footer. The full star
 * chart shows here (no compact density). Start the page with a <ChartBand> or, for a sign-in
 * form, an offset <Instrument> (max-w-[440px] sm:ml-[max(0px,calc(50%_-_400px))]).
 *
 * `nav` renders at the right of the header before the theme switch, e.g.
 * <Link className="nav-link" to="/login">Sign in</Link>.
 */
export default function PublicLayout({ children, nav }: PropsWithChildren<{ nav?: ReactNode }>) {
  return (
    <>
      <a href="#main" className="skip-link btn btn-primary">
        Skip to content
      </a>
      <header className="site-header">
        <div className="site-header-inner">
          <Link to="/" className="brand" aria-label="NeoEssentials dashboard home">
            <span className="brand-frame">
              <img src="/logo.png" alt="" width={24} height={24} className="h-6 w-6 object-contain" />
            </span>
            <span className="wordmark" aria-hidden="true">
              <b>ZeroG</b> <span>NeoEssentials</span>
            </span>
          </Link>
          <div className="ml-auto flex items-center gap-3">
            {nav}
            <ThemeToggle />
          </div>
        </div>
      </header>
      <main id="main" className="wrap flex-1 pt-8">
        {children}
      </main>
      <footer className="ruler-footer">
        <div className="ruler-strip" aria-hidden="true" />
        <div className="wrap ruler-footer-inner">
          <p className="mono text-xs text-ink-2">ZEROG NETWORK · NEOESSENTIALS GROUND STATION</p>
          <p className="text-[13px] text-ink-2">Served by the NeoEssentials mod</p>
        </div>
      </footer>
    </>
  );
}
