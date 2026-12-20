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
  Panel,
  Phase,
  Row,
  Rows,
  SubmitButton,
} from '../components/ui';
import { useToast } from '../lib/toast';
import * as mcApi from '../lib/mcApi';
import type { ModUser, ModUserSession, ModUserRole } from '../types';

/** Ported from the external dashboard's Pages/Dashboard/Users.tsx: these are the mod's own
 * dashboard-account store (AuthenticationManager/UserManagementEndpoint), the same one this
 * internal SPA's own login already authenticates against, not a separate account system
 * needing sync, unlike the external Laravel app's copy of this page. */

const ROLES: ModUserRole[] = ['ADMIN', 'OPERATOR', 'MODERATOR', 'VIEWER'];


export default function Users() {
  const { showToast } = useToast();
  const [users, setUsers] = useState<ModUser[]>([]);
  const [sessions, setSessions] = useState<ModUserSession[]>([]);
  const [loading, setLoading] = useState(true);

  const [username, setUsername] = useState('');
  const [password, setPassword] = useState('');
  const [email, setEmail] = useState('');
  const [role, setRoleField] = useState<ModUserRole>('VIEWER');
  const [submitting, setSubmitting] = useState(false);

  const refresh = () => {
    Promise.all([mcApi.modUsers(), mcApi.modUserSessions()])
      .then(([u, s]) => {
        setUsers(u);
        setSessions(s);
      })
      .finally(() => setLoading(false));
  };

  useEffect(refresh, []);

  const submit = async (e: FormEvent) => {
    e.preventDefault();
    if (!username.trim() || !password.trim()) return;
    setSubmitting(true);
    try {
      await mcApi.createModUser(username.trim(), password, email.trim(), role);
      showToast(`Created account '${username.trim()}'.`);
      setUsername('');
      setPassword('');
      setEmail('');
      setRoleField('VIEWER');
      refresh();
    } catch (err) {
      showToast(err instanceof Error ? err.message : 'Create failed.', true);
    } finally {
      setSubmitting(false);
    }
  };

  const setUserRole = async (id: string, newRole: ModUserRole) => {
    try {
      await mcApi.setModUserRole(id, newRole);
      showToast('Role updated.');
      refresh();
    } catch (err) {
      showToast(err instanceof Error ? err.message : 'Role update failed.', true);
    }
  };

  const removePassword = async (id: string, uname: string) => {
    if (!confirm(`Remove the password of '${uname}'? They can still log in with Minecraft.`)) return;
    try {
      await mcApi.removeModUserPassword(id);
      showToast(`Password removed for ${uname}.`);
      refresh();
    } catch (err) {
      showToast(err instanceof Error ? err.message : 'Removing the password failed.', true);
    }
  };

  const toggleEnabled = async (id: string, enabled: boolean) => {
    try {
      if (enabled) {
        await mcApi.disableModUser(id);
      } else {
        await mcApi.enableModUser(id);
      }
      refresh();
    } catch (err) {
      showToast(err instanceof Error ? err.message : 'Update failed.', true);
    }
  };

  const destroy = async (id: string, uname: string) => {
    if (!confirm(`Delete mod dashboard account '${uname}'? This cannot be undone.`)) return;
    try {
      await mcApi.deleteModUser(id);
      showToast(`Deleted account '${uname}'.`);
      refresh();
    } catch (err) {
      showToast(err instanceof Error ? err.message : 'Delete failed.', true);
    }
  };

  const revokeSession = async (sessionId: string) => {
    try {
      await mcApi.revokeModUserSession(sessionId);
      showToast('Session revoked.');
      refresh();
    } catch (err) {
      showToast(err instanceof Error ? err.message : 'Revoke failed.', true);
    }
  };

  if (loading) {
    return (
      <DashboardLayout>
        <PageHeading title="Mod dashboard accounts" />
        <Acquiring lines={3} className="max-w-[720px]" />
      </DashboardLayout>
    );
  }

  return (
    <DashboardLayout>
      <PageHeading
        title="Mod dashboard accounts"
        count={users.length}
        countLabel="ACCOUNTS"
        subtitle="Logins for this dashboard, and for the external Laravel app's service account, if paired."
      />

      <div className="flex flex-col gap-12">
        <div className="grid gap-12 lg:grid-cols-[minmax(0,1fr)_340px]">
          <Panel title="Accounts" meta={`${users.length} ACCOUNT${users.length === 1 ? '' : 'S'}`} flush>
            {users.length === 0 ? (
              <EmptyState code="NO ACCOUNTS" title="No accounts found." />
            ) : (
              <Rows>
                {users.map((u) => (
                  <Row
                    key={u.id}
                    status={u.enabled ? 'enabled' : 'disabled'}
                    className="grid-cols-[auto_minmax(0,1fr)_auto] items-center gap-x-3 gap-y-2"
                  >
                    <Phase status={u.enabled ? 'enabled' : 'disabled'} compact />
                    <div className="min-w-0">
                      <Callsign className="block truncate">{u.username}</Callsign>
                      <p className="readout text-ink-2">
                        {typeof u.lastLoginAt === 'number' && u.lastLoginAt > 0 ? `Last login ${new Date(u.lastLoginAt).toLocaleString()}` : 'Never logged in'}
                      </p>
                    </div>
                    <Phase status={u.role} compact label={u.roleSource === 'manual' ? `${u.role} · PINNED` : undefined} />
                    <div className="col-span-3 flex flex-wrap items-center gap-2">
                      <select
                        value={u.role}
                        onChange={(e) => setUserRole(u.id, e.target.value as ModUserRole)}
                        aria-label={`Role for ${u.username}`}
                        className="field field--sm w-auto font-mono"
                      >
                        {ROLES.map((r) => (
                          <option key={r} value={r}>
                            {r}
                          </option>
                        ))}
                      </select>
                      {u.hasPassword === true && typeof u.mcUuid === 'string' && u.mcUuid !== '' && (
                        <Button size="sm" onClick={() => removePassword(u.id, u.username)}>
                          Remove password
                        </Button>
                      )}
                      <Button variant={u.enabled ? 'secondary' : 'ok'} size="sm" onClick={() => toggleEnabled(u.id, u.enabled)}>
                        {u.enabled ? 'Disable' : 'Enable'}
                      </Button>
                      <Button variant="danger" size="sm" onClick={() => destroy(u.id, u.username)}>
                        Delete
                      </Button>
                    </div>
                  </Row>
                ))}
              </Rows>
            )}
          </Panel>

          <Instrument label="NEW ACCOUNT" title="Create account" className="h-fit">
            <form onSubmit={submit} className="flex flex-col gap-5">
              <FormField label="Username" htmlFor="user-username">
                <input
                  id="user-username"
                  value={username}
                  onChange={(e) => setUsername(e.target.value)}
                  autoComplete="off"
                  className="field font-mono"
                />
              </FormField>

              <FormField label="Password" htmlFor="user-password">
                <input
                  id="user-password"
                  type="password"
                  value={password}
                  onChange={(e) => setPassword(e.target.value)}
                  autoComplete="new-password"
                  className="field font-mono"
                />
              </FormField>

              <FormField label="Email (optional)" htmlFor="user-email">
                <input
                  id="user-email"
                  type="email"
                  value={email}
                  onChange={(e) => setEmail(e.target.value)}
                  className="field font-mono"
                />
              </FormField>

              <FormField label="Role" htmlFor="user-role">
                <select
                  id="user-role"
                  value={role}
                  onChange={(e) => setRoleField(e.target.value as ModUserRole)}
                  className="field font-mono"
                >
                  {ROLES.map((r) => (
                    <option key={r} value={r}>
                      {r}
                    </option>
                  ))}
                </select>
              </FormField>

              <div>
                <SubmitButton pending={submitting} pendingLabel="Creating">
                  Create
                </SubmitButton>
              </div>
            </form>
          </Instrument>
        </div>

        <Panel title="Active sessions" meta={`${sessions.length} LIVE`} flush>
          {sessions.length === 0 ? (
            <EmptyState code="NO SESSIONS" title="No active sessions." />
          ) : (
            <Rows>
              {sessions.map((s) => (
                <Row key={s.sessionId} className="grid-cols-[minmax(0,1fr)_auto] items-center gap-x-4 gap-y-1 md:grid-cols-[minmax(0,1fr)_auto_auto]">
                  <div className="min-w-0">
                    <div className="flex flex-wrap items-center gap-2">
                      <Callsign>{s.username}</Callsign>
                      <Phase status={s.role} compact />
                    </div>
                    <p className="readout mt-1 text-ink-2">last active {new Date(s.lastAccessAt).toLocaleString()}</p>
                  </div>
                  <Callsign className="text-[13px] text-ink-2 max-md:col-start-1 max-md:row-start-2">{s.ipAddress}</Callsign>
                  <Button variant="danger" size="sm" onClick={() => revokeSession(s.sessionId)} className="max-md:col-start-2 max-md:row-start-1">
                    Revoke
                  </Button>
                </Row>
              ))}
            </Rows>
          )}
        </Panel>
      </div>
    </DashboardLayout>
  );
}
