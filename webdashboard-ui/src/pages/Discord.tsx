import { useEffect, useState, type FormEvent } from 'react';
import DashboardLayout from '../layouts/DashboardLayout';
import PageHeading from '../components/Dashboard/PageHeading';
import {
  Acquiring,
  Button,
  Callsign,
  EmptyState,
  FormField,
  Instrument,
  Notice,
  Panel,
  Phase,
  Row,
  Rows,
  SubmitButton,
  ToneWord,
} from '../components/ui';
import type { LampTone } from '../lib/stationCodes';
import { useAuth } from '../lib/auth';
import { useToast } from '../lib/toast';
import * as mcApi from '../lib/mcApi';
import type { DiscordAuthConfig, DiscordEvent, DiscordStatus, ModUserRole } from '../types';

/** Ported from the external dashboard's Pages/Dashboard/Discord.tsx: usePage().props.auth
 * became useAuth().isAdmin; the two useForm() instances became plain useState. This is the
 * mod's OWN Discord integration status/config (account-linking via a companion mod like
 * Simple Discord Link), not the external Laravel app's separate OAuth-login-client config,
 * which has no equivalent here. */

const PAGE_SUBTITLE = 'Bridge status, account-linking config, and recent bridge activity.';

/** Adapter state: connected (ready), installed but not connected (enabled), or not installed. */
function adapterState(a: { ready: boolean; enabled: boolean }): { tone: LampTone; word: string } {
  if (a.ready) return { tone: 'ok', word: 'CONNECTED' };
  if (a.enabled) return { tone: 'warn', word: 'NOT CONNECTED' };
  return { tone: 'off', word: 'NOT INSTALLED' };
}

const ADAPTER_SR: Record<string, string> = {
  CONNECTED: 'connected',
  'NOT CONNECTED': 'installed, not connected',
  'NOT INSTALLED': 'not installed',
};

export default function Discord() {
  const { isAdmin, can } = useAuth();
  const { showToast } = useToast();
  const [status, setStatus] = useState<DiscordStatus | null>(null);
  const [events, setEvents] = useState<DiscordEvent[]>([]);
  const [authConfig, setAuthConfig] = useState<DiscordAuthConfig | null>(null);
  const [loading, setLoading] = useState(true);

  const [testChannel, setTestChannel] = useState('');
  const [testMessage, setTestMessage] = useState('');
  const [sendingTest, setSendingTest] = useState(false);

  const [configEnabled, setConfigEnabled] = useState(false);
  const [configRequireLinked, setConfigRequireLinked] = useState(false);
  const [configAutoRegister, setConfigAutoRegister] = useState(false);
  const [configDefaultRole, setConfigDefaultRole] = useState<ModUserRole>('VIEWER');
  const [savingConfig, setSavingConfig] = useState(false);

  const refresh = () => {
    const promises: [Promise<DiscordStatus>, Promise<DiscordEvent[]>, Promise<DiscordAuthConfig | null>] = [
      mcApi.discordStatus(),
      mcApi.discordEvents(),
      isAdmin || can('discord', true) ? mcApi.discordAuthConfig() : Promise.resolve(null),
    ];
    Promise.all(promises)
      .then(([s, e, cfg]) => {
        setStatus(s);
        setEvents(e);
        setAuthConfig(cfg);
        if (cfg) {
          setConfigEnabled(cfg.enabled);
          setConfigRequireLinked(cfg.requireLinkedAccount);
          setConfigAutoRegister(cfg.allowAutoRegistration);
          setConfigDefaultRole(cfg.defaultRole);
        }
      })
      .finally(() => setLoading(false));
  };

  useEffect(refresh, []);

  const sendTest = async (e: FormEvent) => {
    e.preventDefault();
    setSendingTest(true);
    try {
      await mcApi.sendDiscordTestMessage(testChannel, testMessage);
      showToast('Test message sent.');
    } catch (err) {
      showToast(err instanceof Error ? err.message : 'Send failed.', true);
    } finally {
      setSendingTest(false);
    }
  };

  const saveConfig = async (e: FormEvent) => {
    e.preventDefault();
    setSavingConfig(true);
    try {
      await mcApi.updateDiscordAuthConfig({
        enabled: configEnabled,
        requireLinkedAccount: configRequireLinked,
        allowAutoRegistration: configAutoRegister,
        defaultRole: configDefaultRole,
      });
      showToast('Saved Discord config.');
      refresh();
    } catch (err) {
      showToast(err instanceof Error ? err.message : 'Save failed.', true);
    } finally {
      setSavingConfig(false);
    }
  };

  const clearEvents = async () => {
    if (!confirm('Clear the Discord event log?')) return;
    try {
      await mcApi.clearDiscordEvents();
      showToast('Cleared event log.');
      refresh();
    } catch (err) {
      showToast(err instanceof Error ? err.message : 'Clear failed.', true);
    }
  };

  if (loading || !status) {
    return (
      <DashboardLayout>
        <PageHeading title="Discord" subtitle={PAGE_SUBTITLE} />
        <Acquiring lines={4} className="max-w-[720px]" />
      </DashboardLayout>
    );
  }

  const canManage = isAdmin || can('discord', true);
  const adapters = status.adapters ?? [];

  return (
    <DashboardLayout>
      <PageHeading
        title="Discord"
        subtitle={PAGE_SUBTITLE}
        action={<Phase status={status.anyActive ? 'enabled' : 'disabled'} label={status.anyActive ? 'Active' : 'Inactive'} />}
      />

      <div className="grid gap-12 lg:grid-cols-[minmax(0,1fr)_340px]">
        <div className="flex min-w-0 flex-col gap-12">
          <Panel
            title="Bridge status"
            meta={`${status.adapterCount} ADAPTERS · ${status.eventCount} EVENTS`}
            flush
          >
            {adapters.length === 0 ? (
              <EmptyState code="NO ADAPTERS" title="No Discord companion mod adapters detected." />
            ) : (
              <Rows>
                {adapters.map((a) => {
                  const st = adapterState(a);
                  return (
                    <Row key={a.name} status={a.ready ? 'linked' : 'unlinked'} className="flex flex-wrap items-center gap-3">
                      <Callsign className="min-w-0 flex-1 truncate">{a.name}</Callsign>
                      <ToneWord tone={st.tone} word={st.word} sr={ADAPTER_SR[st.word]} />
                    </Row>
                  );
                })}
              </Rows>
            )}
          </Panel>

          <Panel
            title="Recent events"
            meta={`${events.length} EVENTS`}
            flush
            action={
              canManage && (
                <Button variant="danger" size="sm" onClick={clearEvents}>
                  Clear
                </Button>
              )
            }
          >
            {events.length === 0 ? (
              <EmptyState code="NO EVENTS" title="No events yet." />
            ) : (
              <Rows>
                {events.map((e, i) => (
                  <Row key={i} className="flex flex-wrap items-center gap-x-3 gap-y-1 text-[14px]">
                    <span className="readout w-44 shrink-0 text-ink-2">{new Date(e.timestamp).toLocaleString()}</span>
                    <span className="slug">{e.type}</span>
                    {e.actor && (
                      <span className="text-ink-2">
                        by <Callsign>{e.actor}</Callsign>
                      </span>
                    )}
                    {e.message && <span className="min-w-0 truncate text-ink-2">{e.message}</span>}
                  </Row>
                ))}
              </Rows>
            )}
          </Panel>
        </div>

        <div className="flex min-w-0 flex-col gap-12">
          {canManage && (
            <Instrument label="SEND TEST MESSAGE">
              <form onSubmit={sendTest} className="flex flex-col gap-5">
                <FormField
                  label="Channel ID"
                  htmlFor="discord-test-channel"
                  required
                  help="Right-click the channel in Discord (Developer Mode on) → Copy Channel ID."
                >
                  <input
                    id="discord-test-channel"
                    value={testChannel}
                    onChange={(e) => setTestChannel(e.target.value)}
                    placeholder="e.g. 123456789012345678"
                    pattern="\d{15,25}"
                    title="The channel's numeric Discord ID, not its name"
                    required
                    aria-describedby="discord-test-channel-help"
                    className="field mono"
                    inputMode="numeric"
                    autoComplete="off"
                  />
                </FormField>
                <FormField label="Message" htmlFor="discord-test-message">
                  <input
                    id="discord-test-message"
                    value={testMessage}
                    onChange={(e) => setTestMessage(e.target.value)}
                    className="field"
                  />
                </FormField>
                <SubmitButton variant="secondary" pending={sendingTest} pendingLabel="Sending" block>
                  Send
                </SubmitButton>
              </form>
            </Instrument>
          )}

          {canManage && authConfig && (
            <Instrument label="ACCOUNT LINKING">
              <form onSubmit={saveConfig} className="flex flex-col gap-5">
                <h2 className="section-title">Account-linking config</h2>
                <p className="text-[14px] text-ink-2">
                  Players link their Discord account in-game via Simple Discord Link, Mc2Discord, or DCIntegration's own commands.
                  NeoEssentials never contacts Discord directly: it only reads the link once one of those mods reports it.
                </p>
                {!authConfig.linkAdapterAvailable && (
                  <Notice tone="hold">No Discord companion mod is currently installed/connected.</Notice>
                )}

                <div className="option-well">
                  <label>
                    <input type="checkbox" checked={configEnabled} onChange={(e) => setConfigEnabled(e.target.checked)} />{' '}
                    <span className="mono">enabled</span>
                  </label>
                  <label>
                    <input type="checkbox" checked={configRequireLinked} onChange={(e) => setConfigRequireLinked(e.target.checked)} />{' '}
                    <span className="mono">requireLinkedAccount</span>
                  </label>
                  <label>
                    <input type="checkbox" checked={configAutoRegister} onChange={(e) => setConfigAutoRegister(e.target.checked)} />{' '}
                    <span className="mono">allowAutoRegistration</span>
                  </label>
                </div>

                <FormField label="Default role" htmlFor="discord-default-role">
                  <select
                    id="discord-default-role"
                    value={configDefaultRole}
                    onChange={(e) => setConfigDefaultRole(e.target.value as ModUserRole)}
                    className="field mono"
                  >
                    <option value="VIEWER">VIEWER</option>
                    <option value="MODERATOR">MODERATOR</option>
                    <option value="OPERATOR">OPERATOR</option>
                    <option value="ADMIN">ADMIN</option>
                  </select>
                </FormField>

                <SubmitButton pending={savingConfig} pendingLabel="Saving" block>
                  Save
                </SubmitButton>
              </form>
            </Instrument>
          )}
        </div>
      </div>
    </DashboardLayout>
  );
}
