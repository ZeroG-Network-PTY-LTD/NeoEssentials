import { useState, type FormEvent } from 'react';
import { useNavigate, useLocation } from 'react-router-dom';
import { useAuth } from '../lib/auth';
import PublicLayout from '../layouts/PublicLayout';
import { FormField, Instrument, Notice, SubmitButton } from '../components/ui';

/**
 * Not a port of the external dashboard's Auth/Login.tsx: that page is Laravel's own account
 * system (email/password, "remember me", Discord OAuth, password reset), none of which exists
 * on the mod's side. This calls the mod's own POST /api/auth/login directly; the visual shell
 * is the Ground Station PublicLayout with an offset sign-in instrument.
 */
export default function Login() {
  const { login } = useAuth();
  const navigate = useNavigate();
  const location = useLocation();
  const [username, setUsername] = useState('');
  const [password, setPassword] = useState('');
  const [error, setError] = useState<string | null>(null);
  const [submitting, setSubmitting] = useState(false);

  const submit = async (e: FormEvent) => {
    e.preventDefault();
    setSubmitting(true);
    setError(null);
    const result = await login(username, password);
    setSubmitting(false);
    if (!result.success) {
      setError(result.message ?? 'Login failed.');
      return;
    }
    const from = (location.state as { from?: string } | null)?.from ?? '/';
    navigate(from, { replace: true });
  };

  return (
    <PublicLayout>
      <div className="max-w-[440px] pb-12 sm:ml-[max(0px,calc(50%_-_400px))]">
        <Instrument label="SIGN IN">
          <p className="mono mb-2 text-sm font-semibold text-ink-2">NEOESSENTIALS · AUTH</p>
          <h1 className="page-title page-title--sm">Welcome back</h1>
          <p className="page-subtitle">Log in to manage your server.</p>

          {error && (
            <Notice tone="err" className="mt-5">
              {error}
            </Notice>
          )}

          <form onSubmit={submit} className="mt-6 flex flex-col gap-5">
            <FormField label="Username" htmlFor="username">
              <input
                id="username"
                type="text"
                autoFocus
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
              <SubmitButton pending={submitting} pendingLabel="Logging in">
                Log in
              </SubmitButton>
            </div>
          </form>
        </Instrument>
      </div>
    </PublicLayout>
  );
}
