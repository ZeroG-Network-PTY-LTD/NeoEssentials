import { useEffect, useState, type FormEvent } from 'react';
import DashboardLayout from '../layouts/DashboardLayout';
import PageHeading from '../components/Dashboard/PageHeading';
import PlayerRender from '../components/PlayerRender';
import { Acquiring, Button, Callsign, FormField, Instrument, Panel, Phase, SubmitButton } from '../components/ui';
import { useToast } from '../lib/toast';
import { useAuth } from '../lib/auth';
import * as mcApi from '../lib/mcApi';

/**
 * Your account: an optional password and the Minecraft and Discord status. Logging in works
 * without a password (/dashboard in game, or Confirm in game from the login page); a password
 * is only for logging in while you are not in the game. See docs/dashboard-login.md.
 */
export default function SettingsPage() {
  const { showToast } = useToast();
  const { user, refreshUser } = useAuth();
  const hasPassword = user?.hasPassword === true;

  // --- Password: set, change or remove ---
  const [currentPassword, setCurrentPassword] = useState('');
  const [newPassword, setNewPassword] = useState('');
  const [confirmPassword, setConfirmPassword] = useState('');
  const [savingPassword, setSavingPassword] = useState(false);
  const [removingPassword, setRemovingPassword] = useState(false);

  const clearPasswordFields = () => {
    setCurrentPassword('');
    setNewPassword('');
    setConfirmPassword('');
  };

  const submitPassword = async (e: FormEvent) => {
    e.preventDefault();
    if (newPassword !== confirmPassword) {
      showToast("New password and confirmation don't match.", true);
      return;
    }
    setSavingPassword(true);
    try {
      await mcApi.setPassword(newPassword, hasPassword ? currentPassword : undefined);
      showToast(hasPassword ? 'Password changed.' : 'Password set.');
      clearPasswordFields();
      await refreshUser();
    } catch (err) {
      showToast(err instanceof Error ? err.message : 'Saving the password failed.', true);
    } finally {
      setSavingPassword(false);
    }
  };

  const removePassword = async () => {
    if (!currentPassword) {
      showToast('Enter your current password to remove it.', true);
      return;
    }
    if (!confirm('Remove your password? You can still log in with Minecraft.')) return;
    setRemovingPassword(true);
    try {
      await mcApi.removePassword(currentPassword);
      showToast('Password removed.');
      clearPasswordFields();
      await refreshUser();
    } catch (err) {
      showToast(err instanceof Error ? err.message : 'Removing the password failed.', true);
    } finally {
      setRemovingPassword(false);
    }
  };

  // --- Minecraft account (read only: the account is tied to it by logging in with Minecraft) ---
  const mcUuid = user?.mcUuid ?? null;
  const mcUsername = user?.mcUsername ?? null;

  // --- Discord status (read-only: this mod never performs Discord OAuth2 itself) ---
  const [discordLinked, setDiscordLinked] = useState<boolean | null>(null);
  const [discordUsername, setDiscordUsername] = useState<string | null>(null);

  useEffect(() => {
    if (!mcUuid) {
      setDiscordLinked(false);
      return;
    }
    mcApi.accountDiscordStatus()
      .then((status) => {
        setDiscordLinked(status.linked);
        setDiscordUsername(status.discordUsername ?? null);
      })
      .catch(() => setDiscordLinked(false));
  }, [mcUuid]);

  return (
    <DashboardLayout>
      <PageHeading title="Settings" subtitle="Your password, Minecraft account, and Discord status." />

      <div className="flex max-w-[640px] flex-col gap-12">
        <Instrument label="PASSWORD">
          <p className="mb-5 text-[14px] text-ink-2">
            A password is optional. It is only needed to log in while you are not in the game. In game you can always use{' '}
            <span className="mono">/dashboard</span>.
          </p>
          <form onSubmit={submitPassword} className="flex flex-col gap-5">
            {hasPassword && (
              <FormField label="Current password" htmlFor="settings-current-password" required>
                <input
                  id="settings-current-password"
                  type="password"
                  value={currentPassword}
                  onChange={(e) => setCurrentPassword(e.target.value)}
                  required
                  autoComplete="current-password"
                  className="field"
                />
              </FormField>
            )}
            <FormField label="New password" htmlFor="settings-new-password" required help="At least 8 characters.">
              <input
                id="settings-new-password"
                type="password"
                value={newPassword}
                onChange={(e) => setNewPassword(e.target.value)}
                required
                minLength={8}
                autoComplete="new-password"
                aria-describedby="settings-new-password-help"
                className="field"
              />
            </FormField>
            <FormField label="Confirm new password" htmlFor="settings-confirm-password" required>
              <input
                id="settings-confirm-password"
                type="password"
                value={confirmPassword}
                onChange={(e) => setConfirmPassword(e.target.value)}
                required
                minLength={8}
                autoComplete="new-password"
                className="field"
              />
            </FormField>
            <div className="flex flex-wrap items-center gap-3">
              <SubmitButton pending={savingPassword} pendingLabel="Saving">
                {hasPassword ? 'Change password' : 'Set password'}
              </SubmitButton>
              {hasPassword && user?.mcUuid && (
                <Button variant="danger" onClick={removePassword} pending={removingPassword} pendingLabel="Removing">
                  Remove password
                </Button>
              )}
            </div>
            {hasPassword && user?.mcUuid && (
              <p className="text-[13px] text-ink-2">To remove the password, enter your current password above first.</p>
            )}
          </form>
        </Instrument>

        <Panel title="Minecraft account" meta={mcUuid ? <Phase status="linked" compact /> : <Phase status="unlinked" compact />}>
          {mcUuid ? (
            <div className="flex flex-wrap items-center gap-5">
              <PlayerRender uuid={mcUuid} size={110} />
              <div className="flex min-w-0 flex-1 flex-col items-start gap-2">
                <Callsign>{mcUsername}</Callsign>
                <Phase status="linked" />
                <p className="text-[14px] text-ink-2">
                  This dashboard account belongs to this player. Log in with <span className="mono">/dashboard</span> in game.
                </p>
              </div>
            </div>
          ) : (
            <p className="text-[14px] text-ink-2">
              This account is not tied to a Minecraft player (for example the default admin account). It logs in with its
              password.
            </p>
          )}
        </Panel>

        <Panel title="Discord">
          {!mcUuid ? (
            <p className="text-[14px] text-ink-2">
              Discord status is resolved from your Minecraft account, which this account does not have.
            </p>
          ) : discordLinked === null ? (
            <Acquiring lines={1} className="max-w-[320px]" />
          ) : discordLinked ? (
            <div className="flex items-center gap-3">
              <Phase status="linked" />
              <Callsign>{discordUsername}</Callsign>
            </div>
          ) : (
            <div className="flex flex-col items-start gap-2">
              <Phase status="unlinked" />
              <p className="text-[14px] text-ink-2">
                Not linked. Use the server's Discord bot to link your account in-game or in Discord: it'll show up here
                automatically once linked.
              </p>
            </div>
          )}
        </Panel>
      </div>
    </DashboardLayout>
  );
}
