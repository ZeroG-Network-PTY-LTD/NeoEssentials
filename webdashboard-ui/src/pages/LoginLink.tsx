import { useEffect, useRef, useState } from 'react';
import { Link, useNavigate, useSearchParams } from 'react-router-dom';
import { useAuth } from '../lib/auth';
import { redeemLink } from '../lib/loginApi';
import PublicLayout from '../layouts/PublicLayout';
import { Acquiring, Instrument, Notice, btnClass } from '../components/ui';

/**
 * The page the /dashboard link in game opens: /login/link?token=... The token works once, so it
 * is read, removed from the address bar, and redeemed exactly once (the ref guards React's
 * StrictMode double effect). On success the session is adopted and the Overview opens.
 */
export default function LoginLink() {
  const { adoptSession } = useAuth();
  const navigate = useNavigate();
  const [params] = useSearchParams();
  const [error, setError] = useState<string | null>(null);
  const started = useRef(false);

  useEffect(() => {
    if (started.current) return;
    started.current = true;

    const token = params.get('token');
    // Do not leave the token in the address bar or the history.
    window.history.replaceState(null, '', '/login/link');
    if (!token) {
      setError('This login link is incomplete. Run /dashboard in game to get a new one.');
      return;
    }
    redeemLink(token)
      .then((answer) => {
        adoptSession(answer.sessionId, answer.user);
        navigate('/', { replace: true });
      })
      .catch((err) => setError(err instanceof Error ? err.message : 'Could not log in.'));
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  return (
    <PublicLayout>
      <div className="max-w-[440px] pb-12 sm:ml-[max(0px,calc(50%_-_400px))]">
        <Instrument label="SIGN IN">
          <p className="mono mb-2 text-sm font-semibold text-ink-2">NEOESSENTIALS · AUTH</p>
          <h1 className="page-title page-title--sm">Minecraft login</h1>
          {error ? (
            <>
              <Notice tone="err" className="mt-5">
                {error}
              </Notice>
              <div className="mt-5">
                <Link to="/login" className={btnClass('secondary')}>
                  Back to login
                </Link>
              </div>
            </>
          ) : (
            <>
              <p className="page-subtitle">Checking your link.</p>
              <Acquiring lines={1} className="mt-5 max-w-[320px]" />
            </>
          )}
        </Instrument>
      </div>
    </PublicLayout>
  );
}
