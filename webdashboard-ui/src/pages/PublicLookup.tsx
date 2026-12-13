import { useEffect, useState, type FormEvent, type ReactNode } from 'react';
import { Link, useSearchParams } from 'react-router-dom';
import { useAuth } from '../lib/auth';
import * as mcApi from '../lib/mcApi';
import PlayerRender from '../components/PlayerRender';
import PlayerManagementPanel from '../components/PlayerManagementPanel';
import PublicLayout from '../layouts/PublicLayout';
import { shortUuid } from '../lib/stationCodes';
import { ChartBand, EmptyState, Notice, Panel, Phase, Row, Rows, SubmitButton, SwitchBank, Callsign } from '../components/ui';
import type { IPBanEntry, MuteEntry as IpMuteEntry } from '../types';

/**
 * Ported from the external dashboard's Pages/PublicLookup.tsx: this page needs no login on
 * either side (the mod's /api/public/moderation/* routes are registered without the
 * Bearer-token check), so it isn't wrapped in <RequireAuth> in App.tsx, and mcApi.publicLookup/
 * publicRecent() use plain fetch() rather than the session-carrying mcFetch(). The Inertia
 * `query`/`result`/`recent` props (set once per page load) became a client-side search + fetch.
 *
 * The former standalone /players/player/:username page (PlayerProfile.tsx) has since been
 * merged in here as PlayerManagementPanel, mounted below when a signed-in dashboard user
 * looks up a player; see the external dashboard's equivalent PublicLookup.tsx change for the
 * same restructuring. Gated on `token` (any signed-in role), matching the gate the standalone
 * page itself previously had (RequireAuth, no finer-grained per-permission check existed on
 * either side of this before or after the merge).
 */

interface PunishmentBase {
  id: string | number;
  reason: string | null;
  active: boolean;
  permanent: boolean;
}

interface BanRecord extends PunishmentBase {
  playerName: string;
  playerId: string;
  bannedBy: string;
  banTime: number;
  expireTime: number;
  unbannedBy: string | null;
  unbannedAt: number;
}

interface MuteRecord extends PunishmentBase {
  target: string;
  mutedBy: string;
  muteTime: number;
  expireTime: number;
  unmutedBy: string | null;
  unmutedAt: number;
}

interface KickRecord {
  id: string | number;
  playerName: string;
  reason: string | null;
  kickedBy: string;
  kickTime: number;
}

interface WarnRecord {
  id: string | number;
  targetName: string;
  warnedBy: string;
  reason: string | null;
  timestamp: number;
}

interface LookupResult {
  success: boolean;
  playerName: string;
  playerId: string | null;
  bans: BanRecord[];
  mutes: MuteRecord[];
  kicks: KickRecord[];
  warns: WarnRecord[];
}

type RecentEntry = (BanRecord & { type: 'ban' }) | (MuteRecord & { type: 'mute' });

function formatDate(ms: number) {
  return ms ? new Date(ms).toLocaleString() : '··';
}

/** Punishment state as a phase chip: active ban/mute (with "permanent"), or lifted. */
function PunishmentPhase({ kind, active, permanent }: { kind: 'banned' | 'muted'; active: boolean; permanent: boolean }) {
  if (!active) return <Phase status="expired" label="Lifted" />;
  return <Phase status={kind} label={permanent ? 'Active · permanent' : 'Active'} />;
}

type Tab = 'moderation' | 'recent' | 'ipbans';

const TABS: { value: Tab; label: string }[] = [
  { value: 'moderation', label: 'Moderation' },
  { value: 'recent', label: 'Recent activity' },
  { value: 'ipbans', label: 'IP bans' },
];

function RecordSection({ title, count, children }: { title: string; count: number; children: ReactNode }) {
  return (
    <Panel title={title} meta={`${count} RECORDS`} flush>
      {count === 0 ? <EmptyState code="CLEAR" title="No records." /> : <Rows>{children}</Rows>}
    </Panel>
  );
}

export default function PublicLookup() {
  const { token, isAdmin, can } = useAuth();
  const [searchParams] = useSearchParams();
  const [name, setName] = useState(() => searchParams.get('player') ?? '');
  const [query, setQuery] = useState<string | null>(null);
  const [result, setResult] = useState<LookupResult | null>(null);
  const [recent, setRecent] = useState<RecentEntry[]>([]);
  const [ipBans, setIpBans] = useState<IPBanEntry[]>([]);
  const [ipMutes, setIpMutes] = useState<IpMuteEntry[]>([]);
  const [activeTab, setActiveTab] = useState<Tab>('moderation');

  const runLookup = async (playerName: string) => {
    const q = playerName.trim();
    if (!q) return;
    setQuery(q);
    try {
      setResult(await mcApi.publicLookup<LookupResult>(q));
    } catch {
      setResult(null);
    }
  };

  useEffect(() => {
    mcApi.publicRecent<RecentEntry>().then(setRecent);
    mcApi.publicIpBans().then(setIpBans);
    mcApi.publicIpMutes().then(setIpMutes);
    // Deep-linked from in-game (e.g. the chat "view profile" click) as /lookup?player=<name>:
    // run the lookup immediately instead of requiring the player to re-type the name.
    const initial = searchParams.get('player');
    if (initial && initial.trim()) runLookup(initial);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  const submit = (e: FormEvent) => {
    e.preventDefault();
    runLookup(name);
  };

  return (
    <PublicLayout
      nav={
        <Link className="nav-link" to={token ? '/' : '/login'}>
          {token ? 'Dashboard' : 'Staff log in'}
        </Link>
      }
    >
      <ChartBand
        title="Player lookup"
        kicker="NEOESSENTIALS · LKP"
        subtitle="Search any player to see their public moderation record: bans, mutes, kicks, and warnings, with full history."
      >
        <form onSubmit={submit} className="mt-6 flex max-w-[640px] gap-2" role="search">
          <label htmlFor="lookup-player" className="sr-only">
            Player name
          </label>
          <input
            id="lookup-player"
            type="text"
            value={name}
            onChange={(e) => setName(e.target.value)}
            placeholder="Player name"
            className="field mono min-w-0 flex-1"
            autoComplete="off"
            spellCheck={false}
          />
          <SubmitButton>Search</SubmitButton>
        </form>
      </ChartBand>

      <div className="flex flex-col gap-12 pb-12">
        {query && !result && (
          <Notice tone="err" className="max-w-[720px]">
            Couldn't reach the moderation lookup service. Try again shortly.
          </Notice>
        )}

        {result && (
          <div className="flex flex-col gap-8">
            <div className="flex flex-wrap items-end gap-5">
              <PlayerRender uuid={result.playerId} size={160} />
              <div className="flex flex-col gap-1">
                <p className="mono text-sm font-semibold text-ink-2">PLAYER{result.playerId ? ` · ${shortUuid(result.playerId).toUpperCase()}` : ''}</p>
                <h2 className="page-title page-title--sm">
                  <Callsign className="font-display">{result.playerName}</Callsign>
                </h2>
              </div>
            </div>

            {token && (isAdmin || can('moderation')) && <PlayerManagementPanel username={result.playerName} />}
          </div>
        )}

        <div className="flex flex-col gap-8">
          <SwitchBank label="Lookup section" value={activeTab} onChange={setActiveTab} options={TABS} scroll />

          {activeTab === 'moderation' &&
            (!result ? (
              <EmptyState code="STANDBY" title="Search for a player above to see their moderation record." />
            ) : (
              <div className="flex flex-col gap-12">
                <RecordSection title="Bans" count={result.bans.length}>
                  {result.bans.map((b) => (
                    <Row key={b.id} status={b.active ? 'banned' : 'expired'} className="gap-1">
                      <div className="flex flex-wrap items-center justify-between gap-2">
                        <span className="text-[14px]">{b.reason || 'No reason given'}</span>
                        <PunishmentPhase kind="banned" active={b.active} permanent={b.permanent} />
                      </div>
                      <p className="readout text-ink-2">
                        Banned by {b.bannedBy} · {formatDate(b.banTime)}
                        {b.active && !b.permanent && <> · Expires {formatDate(b.expireTime)}</>}
                        {!b.active && b.unbannedBy && <> · Unbanned by {b.unbannedBy}</>}
                      </p>
                    </Row>
                  ))}
                </RecordSection>

                <RecordSection title="Mutes" count={result.mutes.length}>
                  {result.mutes.map((m) => (
                    <Row key={m.id} status={m.active ? 'muted' : 'expired'} className="gap-1">
                      <div className="flex flex-wrap items-center justify-between gap-2">
                        <span className="text-[14px]">{m.reason || 'No reason given'}</span>
                        <PunishmentPhase kind="muted" active={m.active} permanent={m.permanent} />
                      </div>
                      <p className="readout text-ink-2">
                        Muted by {m.mutedBy} · {formatDate(m.muteTime)}
                        {m.active && !m.permanent && <> · Expires {formatDate(m.expireTime)}</>}
                        {!m.active && m.unmutedBy && <> · Unmuted by {m.unmutedBy}</>}
                      </p>
                    </Row>
                  ))}
                </RecordSection>

                <RecordSection title="Kicks" count={result.kicks.length}>
                  {result.kicks.map((k) => (
                    <Row key={k.id} status="kicked" className="gap-1">
                      <span className="text-[14px]">{k.reason || 'No reason given'}</span>
                      <p className="readout text-ink-2">
                        Kicked by {k.kickedBy} · {formatDate(k.kickTime)}
                      </p>
                    </Row>
                  ))}
                </RecordSection>

                <RecordSection title="Warnings" count={result.warns.length}>
                  {result.warns.map((w) => (
                    <Row key={w.id} status="warned" className="gap-1">
                      <span className="text-[14px]">{w.reason || 'No reason given'}</span>
                      <p className="readout text-ink-2">
                        Warned by {w.warnedBy} · {formatDate(w.timestamp)}
                      </p>
                    </Row>
                  ))}
                </RecordSection>
              </div>
            ))}

          {activeTab === 'recent' && (
            <Panel title="Recent activity" meta={`${recent.length} ENTRIES`} flush>
              {recent.length === 0 ? (
                <EmptyState code="QUIET" title="Nothing recent." />
              ) : (
                <Rows>
                  {recent.map((entry) => (
                    <Row
                      key={`${entry.type}-${entry.id}`}
                      status={entry.type === 'ban' ? 'banned' : 'muted'}
                      className="flex flex-wrap items-center gap-x-3 gap-y-1"
                    >
                      <Phase status={entry.type === 'ban' ? 'banned' : 'muted'} compact />
                      <button
                        type="button"
                        onClick={() => runLookup(entry.type === 'ban' ? entry.playerName : entry.target)}
                        className="row-link callsign text-left"
                      >
                        {entry.type === 'ban' ? entry.playerName : entry.target}
                      </button>
                      <span className="min-w-0 text-[14px] text-ink-2">{entry.reason || 'No reason given'}</span>
                      <span className="readout ml-auto shrink-0 text-ink-2">
                        {formatDate(entry.type === 'ban' ? entry.banTime : entry.muteTime)}
                      </span>
                    </Row>
                  ))}
                </Rows>
              )}
            </Panel>
          )}

          {activeTab === 'ipbans' && (
            <div className="grid grid-cols-1 gap-12 lg:grid-cols-2">
              <Panel title="IP bans" meta={`${ipBans.length} ACTIVE`} flush>
                {ipBans.length === 0 ? (
                  <EmptyState code="CLEAR" title="No active IP bans." />
                ) : (
                  <Rows>
                    {ipBans.map((b) => (
                      <Row key={b.id} status="banned" className="flex flex-wrap items-center gap-x-3 gap-y-1">
                        <Callsign>{b.ipAddress}</Callsign>
                        <span className="min-w-0 text-[14px] text-ink-2">{b.reason || 'No reason given'}</span>
                        <span className="readout ml-auto shrink-0 text-ink-2">{formatDate(b.banTime)}</span>
                      </Row>
                    ))}
                  </Rows>
                )}
              </Panel>

              <Panel title="IP mutes" meta={`${ipMutes.length} ACTIVE`} flush>
                {ipMutes.length === 0 ? (
                  <EmptyState code="CLEAR" title="No active IP mutes." />
                ) : (
                  <Rows>
                    {ipMutes.map((m) => (
                      <Row key={m.id} status="muted" className="flex flex-wrap items-center gap-x-3 gap-y-1">
                        <Callsign>{m.target}</Callsign>
                        <span className="min-w-0 text-[14px] text-ink-2">{m.reason || 'No reason given'}</span>
                        <span className="readout ml-auto shrink-0 text-ink-2">{formatDate(m.muteTime)}</span>
                      </Row>
                    ))}
                  </Rows>
                )}
              </Panel>
            </div>
          )}
        </div>
      </div>
    </PublicLayout>
  );
}
