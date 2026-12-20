import { useEffect, useRef, useState, type FormEvent } from 'react';
import { useNavigate, useLocation } from 'react-router-dom';
import { useAuth } from '../lib/auth';
import { confirmStart, confirmStatus, loginOptions, type ConfirmStarted } from '../lib/loginApi';
import PublicLayout from '../layouts/PublicLayout';
import { Button, FormField, Instrument, Notice, SubmitButton } from '../components/ui';

/** How often the page asks the mod whether the player clicked Confirm. */
const POLL_MS = 2000;

type Waiting = ConfirmStarted & { method: 'minecraft' | 'discord'; expiresAt: number };

/**
 * Sign in. Main way: enter the Minecraft name, the game shows Confirm/Deny with the same code
 * that this page shows, and clicking Confirm in game logs the browser in. Below that, the
 * optional password login (only works for accounts that set a password in Settings). A Discord
 * button appears only when the server has Discord login turned on. Players can also skip all of
 * this with /dashboard in game, which opens the dashboard through a one-time link.
 */
export default function Login() {
  const { login, adoptSession } = useAuth();
  const navigate = useNavigate();
  const location = useLocation();
  const from = (location.state as { from?: string } | null)?.from ?? '/';

  // --- Minecraft (confirm in game) ---
  const [mcName, setMcName] = useState('');
  const [starting, setStarting] = useState(false);
  const [mcError, setMcError] = useState<string | null>(null);
  const [waiting, setWaiting] = useState<Waiting | null>(null);
  const [secondsLeft, setSecondsLeft] = useState(0);
  const [discordLogin, setDiscordLogin] = useState(false);
  // Stops a late poll answer from acting after the user cancelled or left the page.
  const activeRequest = useRef<string | null>(null);

  useEffect(() => {
    loginOptions().then((o) => setDiscordLogin(o.discordLogin));
    return () => {
      activeRequest.current = null;
    };
  }, []);

  const start = async (method: 'minecraft' | 'discord') => {
    const name = mcName.trim();
    if (!name) {
      setMcError('Enter your Minecraft name.');
      return;
    }
    setStarting(true);
    setMcError(null);
    try {
      const started = await confirmStart(name, method);
      activeRequest.current = started.requestId;
      setWaiting({ ...started, method, expiresAt: Date.now() + started.expiresIn * 1000 });
    } catch (err) {
      setMcError(err instanceof Error ? err.message : 'Could not start the login.');
    } finally {
      setStarting(false);
    }
  };

  const cancel = () => {
    activeRequest.current = null;
    setWaiting(null);
  };

  // Poll while a request is waiting; also tick the countdown.
  useEffect(() => {
    if (!waiting) return;
    const requestId = waiting.requestId;
    const poll = window.setInterval(async () => {
      try {
        const answer = await confirmStatus(requestId);
        if (activeRequest.current !== requestId) return;
        if (answer.status === 'confirmed') {
          activeRequest.current = null;
          adoptSession(answer.sessionId, answer.user);
          navigate(from, { replace: true });
        } else if (answer.status === 'denied') {
          activeRequest.current = null;
          setWaiting(null);
          setMcError('You denied the login in game, so nobody was logged in.');
        } else if (answer.status === 'expired') {
          activeRequest.current = null;
          setWaiting(null);
          setMcError('The login request expired. Start again.');
        }
      } catch (err) {
        if (activeRequest.current !== requestId) return;
        activeRequest.current = null;
        setWaiting(null);
        setMcError(err instanceof Error ? err.message : 'The login failed.');
      }
    }, POLL_MS);
    const tick = window.setInterval(
      () => setSecondsLeft(Math.max(0, Math.ceil((waiting.expiresAt - Date.now()) / 1000))),
      500,
    );
    setSecondsLeft(Math.max(0, Math.ceil((waiting.expiresAt - Date.now()) / 1000)));
    return () => {
      window.clearInterval(poll);
      window.clearInterval(tick);
    };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [waiting]);

  const submitMinecraft = (e: FormEvent) => {
    e.preventDefault();
    void start('minecraft');
  };

  // --- Password ---
  const [username, setUsername] = useState('');
  const [password, setPassword] = useState('');
  const [error, setError] = useState<string | null>(null);
  const [submitting, setSubmitting] = useState(false);

  const submitPassword = async (e: FormEvent) => {
    e.preventDefault();
    setSubmitting(true);
    setError(null);
    const result = await login(username, password);
    setSubmitting(false);
    if (!result.success) {
      setError(result.message ?? 'Login failed.');
      return;
    }
    navigate(from, { replace: true });
  };

  return (
    <PublicLayout>
      <div className="flex max-w-[440px] flex-col gap-10 pb-12 sm:ml-[max(0px,calc(50%_-_400px))]">
        <Instrument label="SIGN IN · MINECRAFT">
          <p className="mono mb-2 text-sm font-semibold text-ink-2">NEOESSENTIALS · AUTH</p>
          <h1 className="page-title page-title--sm">Log in with Minecraft</h1>

          {waiting ? (
            <div className="mt-5 flex flex-col gap-4" role="status">
              <p className="page-subtitle">
                {waiting.method === 'discord' ? 'Discord login: ' : ''}
                Check the chat in Minecraft and click <b>Confirm</b>. The code there must be:
              </p>
              <p
                className="mono text-center text-[40px] font-semibold tracking-[0.3em] text-accent"
                aria-label={`Match code ${waiting.matchCode.split('').join(' ')}`}
              >
                {waiting.matchCode}
              </p>
              <p className="acquiring">Waiting for you to confirm in game ({secondsLeft}s left)</p>
              <p className="text-[14px] text-ink-2">If the code does not match, click Deny in game.</p>
              <div>
                <Button onClick={cancel}>Cancel</Button>
              </div>
            </div>
          ) : (
            <>
              <p className="page-subtitle">
                Enter your Minecraft name while you are on the server. You confirm in game, nothing to type here. You can
                also run <span className="mono">/dashboard</span> in game for a login link.
              </p>
              {mcError && (
                <Notice tone="err" className="mt-5">
                  {mcError}
                </Notice>
              )}
              <form onSubmit={submitMinecraft} className="mt-6 flex flex-col gap-5">
                <FormField label="Minecraft name" htmlFor="mc-name">
                  <input
                    id="mc-name"
                    type="text"
                    autoFocus
                    autoComplete="off"
                    spellCheck={false}
                    maxLength={16}
                    value={mcName}
                    onChange={(e) => setMcName(e.target.value)}
                    className="field"
                  />
                </FormField>
                <div className="flex flex-wrap items-center justify-end gap-3">
                  {discordLogin && (
                    <Button onClick={() => void start('discord')} disabled={starting}>
                      Log in with Discord
                    </Button>
                  )}
                  <SubmitButton pending={starting} pendingLabel="Asking the server">
                    Log in with Minecraft
                  </SubmitButton>
                </div>
              </form>
            </>
          )}
        </Instrument>

        <Instrument label="SIGN IN · PASSWORD">
          <h2 className="page-title page-title--sm">Log in with a password</h2>
          <p className="page-subtitle">
            Only for accounts that set a password in Settings. Use it when you are not in the game.
          </p>

          {error && (
            <Notice tone="err" className="mt-5">
              {error}
            </Notice>
          )}

          <form onSubmit={submitPassword} className="mt-6 flex flex-col gap-5">
            <FormField label="Minecraft name or username" htmlFor="username">
              <input
                id="username"
                type="text"
                autoComplete="username"
                value={username}
                onChange={(e) => setUsername(e.target.value)}
                className="field"
              />
            </FormField>

            <FormField label="Password" htmlFor="password">
              <input
                id="password"
                type="password"
                autoComplete="current-password"
                value={password}
                onChange={(e) => setPassword(e.target.value)}
                className="field"
              />
            </FormField>

            <div className="flex items-center justify-end">
              <SubmitButton pending={submitting} pendingLabel="Logging in" variant="secondary">
                Log in
              </SubmitButton>
            </div>
          </form>
        </Instrument>
      </div>
    </PublicLayout>
  );
}
