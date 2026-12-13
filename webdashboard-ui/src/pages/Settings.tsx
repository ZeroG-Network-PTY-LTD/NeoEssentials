import { useEffect, useRef, useState, type FormEvent } from 'react';
import DashboardLayout from '../layouts/DashboardLayout';
import PageHeading from '../components/Dashboard/PageHeading';
import PlayerRender from '../components/PlayerRender';
import { Acquiring, Button, Callsign, FormField, Instrument, Panel, Phase, SubmitButton } from '../components/ui';
import { useToast } from '../lib/toast';
import { useAuth } from '../lib/auth';
import * as mcApi from '../lib/mcApi';

/** New this pass: no direct external-dashboard equivalent to port line-for-line; mirrors its
 * Profile/Edit.tsx conceptually (password + account-linking sections) but built against this
 * repo's own mcApi/auth plumbing. See MinecraftLinkForm.tsx on the external side for the same
 * code+poll UX. */
export default function SettingsPage() {
  const { showToast } = useToast();
  const { user } = useAuth();

  // --- Change password ---
  const [oldPassword, setOldPassword] = useState('');
  const [newPassword, setNewPassword] = useState('');
  const [confirmPassword, setConfirmPassword] = useState('');
  const [changingPassword, setChangingPassword] = useState(false);

  const submitPasswordChange = async (e: FormEvent) => {
    e.preventDefault();
    if (newPassword !== confirmPassword) {
      showToast("New password and confirmation don't match.", true);
      return;
    }
    setChangingPassword(true);
    try {
      await mcApi.changePassword(oldPassword, newPassword);
      showToast('Password changed. Please log in again.');
      setOldPassword('');
      setNewPassword('');
      setConfirmPassword('');
    } catch (err) {
      showToast(err instanceof Error ? err.message : 'Password change failed.', true);
    } finally {
      setChangingPassword(false);
    }
  };

  // --- Link Minecraft account ---
  const [mcUuid, setMcUuid] = useState<string | null>(user?.mcUuid ?? null);
  const [mcUsername, setMcUsername] = useState<string | null>(user?.mcUsername ?? null);
  const [linkCode, setLinkCode] = useState<string | null>(null);
  const [linking, setLinking] = useState(false);
  const pollRef = useRef<ReturnType<typeof setInterval> | null>(null);

  useEffect(() => () => { if (pollRef.current) clearInterval(pollRef.current); }, []);

  const startMinecraftLink = async () => {
    setLinking(true);
    try {
      const result = await mcApi.linkMinecraftStart();
      setLinkCode(result.code);
      pollRef.current = setInterval(async () => {
        const status = await mcApi.linkMinecraftStatus();
        if (status.linked) {
          if (pollRef.current) clearInterval(pollRef.current);
          setLinkCode(null);
          setMcUuid(status.mcUuid ?? null);
          setMcUsername(status.mcUsername ?? null);
          showToast('Minecraft account linked!');
        }
      }, 3000);
    } catch (err) {
      showToast(err instanceof Error ? err.message : 'Could not start linking.', true);
    } finally {
      setLinking(false);
    }
  };

  const unlinkMinecraftAccount = async () => {
    if (!confirm('Unlink this Minecraft account from your dashboard account?')) return;
    try {
      await mcApi.unlinkMinecraft();
      setMcUuid(null);
      setMcUsername(null);
      showToast('Minecraft account unlinked.');
    } catch (err) {
      showToast(err instanceof Error ? err.message : 'Unlink failed.', true);
    }
  };

  const copyCode = () => {
    if (linkCode) {
      navigator.clipboard.writeText(linkCode).catch(() => {});
      showToast('Code copied.');
    }
  };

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
      <PageHeading title="Settings" subtitle="Your account, linked Minecraft account, and Discord status." />

      <div className="flex max-w-[640px] flex-col gap-12">
        <Instrument label="CHANGE PASSWORD">
          <form onSubmit={submitPasswordChange} className="flex flex-col gap-5">
            <FormField label="Current password" htmlFor="settings-old-password" required>
              <input
                id="settings-old-password"
                type="password"
                value={oldPassword}
                onChange={(e) => setOldPassword(e.target.value)}
                required
                autoComplete="current-password"
                className="field"
              />
            </FormField>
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
            <div>
              <SubmitButton pending={changingPassword} pendingLabel="Saving">
                Change password
              </SubmitButton>
            </div>
          </form>
        </Instrument>

        <Panel title="Minecraft account" meta={mcUuid ? <Phase status="linked" compact /> : <Phase status="unlinked" compact />}>
          {mcUuid ? (
            <div className="flex flex-wrap items-center gap-5">
              <PlayerRender uuid={mcUuid} size={110} />
              <div className="flex min-w-0 flex-1 flex-col items-start gap-2">
                <Callsign>{mcUsername}</Callsign>
                <Phase status="linked" />
              </div>
              <Button variant="danger" size="sm" onClick={unlinkMinecraftAccount}>
                Unlink
              </Button>
            </div>
          ) : linkCode ? (
            <div className="flex flex-col gap-3">
              <p className="text-[14px] text-ink-2">Run this command in-game to finish linking (expires in 5 minutes):</p>
              <div className="flex items-center gap-2">
                <code className="field field--log flex flex-1 items-center justify-center text-[15px] text-accent">
                  /linkaccount {linkCode}
                </code>
                <Button onClick={copyCode} title="Copy code">
                  Copy
                </Button>
              </div>
              <p className="acquiring" role="status">
                Waiting for you to run the command…
              </p>
            </div>
          ) : (
            <div className="flex flex-wrap items-center justify-between gap-3">
              <p className="text-[14px] text-ink-2">No Minecraft account linked yet.</p>
              <Button variant="primary" onClick={startMinecraftLink} pending={linking} pendingLabel="Starting" className="shrink-0">
                Link Minecraft account
              </Button>
            </div>
          )}
        </Panel>

        <Panel title="Discord">
          {!mcUuid ? (
            <p className="text-[14px] text-ink-2">
              Link your Minecraft account above first: Discord status is resolved from there.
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
