import { useEffect, useState, type FormEvent } from 'react';
import { Link } from 'react-router-dom';
import DashboardLayout from '../layouts/DashboardLayout';
import PageHeading from '../components/Dashboard/PageHeading';
import {
  Acquiring,
  Board,
  Button,
  Callsign,
  Coords,
  EmptyState,
  FormField,
  Instrument,
  Modal,
  Notice,
  Panel,
  Phase,
  PlayerHead,
  Presence,
  Row,
  Rows,
  SubmitButton,
  Telemetry,
  Uuid,
  btnClass,
} from '../components/ui';
import { gamemodeCode, gamemodeLabel } from '../lib/stationCodes';
import { useToast } from '../lib/toast';
import * as mcApi from '../lib/mcApi';
import type { Home, McPlayer, OfflinePlayer, PermissionGroup, PlayerLookupResult } from '../types';
import type { Gamemode } from '../lib/mcApi';

/**
 * Ported from the external dashboard's Pages/Dashboard/Players.tsx. Inertia's
 * router.get/post()/preserveState partial-reload machinery became plain mcApi calls +
 * useState; the Laravel-side UUID→username resolution (PlayerController::resolveUsername(),
 * needed there because the route only carries a UUID) isn't needed here: this component
 * already holds the full McPlayer objects in memory, so action calls just use p.username
 * directly. Laravel's redirect-carried flash messages became useToast() calls fired from
 * each mutation's own response.
 */

/** Server rank -> role phase key (the chip still shows the rank word itself). */
const RANK_STATUS: Record<string, string> = {
  owner: 'admin',
  op: 'operator',
  mod: 'moderator',
  vip: 'custom',
  player: 'viewer',
};

const GAMEMODES: Gamemode[] = ['survival', 'creative', 'adventure', 'spectator'];

const PAGE_SUBTITLE = 'Online players and remote moderation actions.';

type ActionType = 'kick' | 'ban' | 'mute';

interface PendingAction {
  type: ActionType;
  player: McPlayer;
}

const ACTION_LABEL: Record<ActionType, string> = {
  kick: 'Kick',
  ban: 'Ban',
  mute: 'Mute',
};

export default function Players() {
  const { showToast } = useToast();
  const [players, setPlayers] = useState<McPlayer[]>([]);
  const [offlinePlayers, setOfflinePlayers] = useState<OfflinePlayer[]>([]);
  const [loading, setLoading] = useState(true);

  const [selected, setSelected] = useState<McPlayer | null>(null);
  const [pending, setPending] = useState<PendingAction | null>(null);
  const [reason, setReason] = useState('');
  const [duration, setDuration] = useState('');
  const [submitting, setSubmitting] = useState(false);
  const [homesFor, setHomesFor] = useState<McPlayer | null>(null);
  const [homes, setHomes] = useState<Home[] | null>(null);
  const [homesError, setHomesError] = useState<string | null>(null);
  const [lookupInput, setLookupInput] = useState('');
  const [lookupQuery, setLookupQuery] = useState<string | null>(null);
  const [lookupResult, setLookupResult] = useState<PlayerLookupResult | null>(null);
  const [lookupExtra, setLookupExtra] = useState<{ balance?: string; group?: string; live?: McPlayer } | null>(null);

  const [groups, setGroups] = useState<PermissionGroup[]>([]);
  const [currentGroup, setCurrentGroup] = useState<string | null>(null);
  const [groupSaving, setGroupSaving] = useState(false);
  const [gamemodeSaving, setGamemodeSaving] = useState(false);

  const refresh = () => {
    Promise.all([mcApi.players(), mcApi.offlinePlayers()])
      .then(([p, op]) => {
        setPlayers(p);
        setOfflinePlayers(op);
      })
      .finally(() => setLoading(false));
  };

  useEffect(refresh, []);

  const runLookup = async (e: FormEvent) => {
    e.preventDefault();
    const q = lookupInput.trim();
    if (!q) return;
    setLookupQuery(q);
    setLookupExtra(null);
    let result: PlayerLookupResult;
    try {
      result = await mcApi.lookupPlayer(q);
    } catch (err) {
      result = { success: false, message: err instanceof Error ? err.message : 'Lookup failed.' };
    }
    setLookupResult(result);
    if (!result.success || !result.username) return;

    const live = players.find((p) => p.uuid === result.uuid);
    const [balanceRes, groupRes] = await Promise.allSettled([
      mcApi.getBalance(result.username),
      mcApi.permissionUserLookup(result.username),
    ]);
    setLookupExtra({
      balance: balanceRes.status === 'fulfilled' ? balanceRes.value.balance : undefined,
      group: groupRes.status === 'fulfilled' && groupRes.value.success ? groupRes.value.group : undefined,
      live,
    });
  };

  const openMore = (player: McPlayer) => {
    setSelected(player);
    setCurrentGroup(null);
    if (groups.length === 0) {
      mcApi.permissionGroups().then(setGroups).catch(() => {});
    }
    mcApi.permissionUserLookup(player.username)
      .then((r) => setCurrentGroup(r.success ? r.group ?? null : null))
      .catch(() => setCurrentGroup(null));
  };

  const changeGroup = async (player: McPlayer, group: string) => {
    setGroupSaving(true);
    try {
      await mcApi.setUserGroup(player.username, group);
      setCurrentGroup(group);
      showToast(`${player.username} is now in group '${group}'.`);
    } catch (err) {
      showToast(err instanceof Error ? err.message : 'Failed to change group.', true);
    } finally {
      setGroupSaving(false);
    }
  };

  const changeGamemode = async (player: McPlayer, gamemode: Gamemode) => {
    setGamemodeSaving(true);
    try {
      await mcApi.setGamemode(player.username, gamemode);
      showToast(`${player.username}'s game mode is now ${gamemode}.`);
    } catch (err) {
      showToast(err instanceof Error ? err.message : 'Failed to change game mode.', true);
    } finally {
      setGamemodeSaving(false);
    }
  };

  const heal = async (username: string) => {
    try {
      await mcApi.healPlayer(username);
      showToast(`Healed ${username}.`);
      refresh();
    } catch (err) {
      showToast(err instanceof Error ? err.message : 'Heal failed.', true);
    }
  };

  const viewHomes = async (player: McPlayer) => {
    setSelected(null);
    setHomesFor(player);
    setHomes(null);
    setHomesError(null);
    try {
      setHomes(await mcApi.homes(player.username));
    } catch (e) {
      setHomesError(e instanceof Error ? e.message : 'Failed to load homes.');
    }
  };

  const openConfirm = (type: ActionType, player: McPlayer) => {
    setSelected(null);
    setReason('');
    setDuration('');
    setPending({ type, player });
  };

  const closeConfirm = () => {
    if (submitting) return;
    setPending(null);
  };

  const submitConfirm = async () => {
    if (!pending) return;
    if ((pending.type === 'kick' || pending.type === 'ban') && !reason.trim()) return;

    setSubmitting(true);
    try {
      const username = pending.player.username;
      if (pending.type === 'kick') {
        await mcApi.kickPlayer(username, reason.trim());
      } else if (pending.type === 'ban') {
        await mcApi.banPlayer(username, reason.trim(), duration.trim() || undefined);
      } else {
        await mcApi.mutePlayer(username, duration.trim() || undefined);
      }
      showToast(`${ACTION_LABEL[pending.type]}ed ${username}.`);
      refresh();
    } catch (err) {
      showToast(err instanceof Error ? err.message : `${ACTION_LABEL[pending.type]} failed.`, true);
    } finally {
      setSubmitting(false);
      setPending(null);
    }
  };

  if (loading) {
    return (
      <DashboardLayout>
        <PageHeading title="Players" subtitle={PAGE_SUBTITLE} />
        <Acquiring lines={4} className="max-w-[720px]" />
      </DashboardLayout>
    );
  }

  const needsReason = pending ? pending.type === 'kick' || pending.type === 'ban' : false;

  return (
    <DashboardLayout>
      <PageHeading title="Players" count={players.length} countLabel="ONLINE" subtitle={PAGE_SUBTITLE} />

      <div className="flex flex-col gap-12">
        <Panel title="Online now" meta={`${players.length} ONLINE`} flush>
          {players.length === 0 ? (
            <EmptyState code="NO PLAYERS" title="Nobody's online right now." />
          ) : (
            <Board caption="TBL 1 · ONLINE PLAYERS" minWidth={720}>
              <thead>
                <tr>
                  <th scope="col">Player</th>
                  <th scope="col">Rank</th>
                  <th scope="col" className="num">
                    Health
                  </th>
                  <th scope="col">Position</th>
                  <th scope="col">
                    <span className="sr-only">Actions</span>
                  </th>
                </tr>
              </thead>
              <tbody>
                {players.map((p) => (
                  <tr key={p.uuid} data-status="online">
                    <td>
                      <div className="flex items-center gap-3">
                        <PlayerHead uuid={p.uuid} name={p.username} size={24} />
                        <Callsign>{p.username}</Callsign>
                        <Presence online compact />
                      </div>
                    </td>
                    <td>
                      <Phase status={RANK_STATUS[p.rank] ?? 'custom'} label={p.rank} />
                    </td>
                    <td className="num">
                      <span className="readout">
                        {p.health.toFixed(0)}/{p.maxHealth.toFixed(0)} <span className="unit">HP</span>
                      </span>
                    </td>
                    <td>
                      <Coords x={p.x} y={p.y} z={p.z} dimension={p.dimension} className="text-ink-2" />
                    </td>
                    <td>
                      <div className="flex justify-end gap-2">
                        <Button size="sm" variant="ok" onClick={() => heal(p.username)}>
                          Heal
                        </Button>
                        <Button size="sm" onClick={() => openMore(p)}>
                          More
                        </Button>
                      </div>
                    </td>
                  </tr>
                ))}
              </tbody>
            </Board>
          )}
        </Panel>

        <div className="grid gap-12 lg:grid-cols-[minmax(0,1fr)_340px]">
          <Instrument label="PLAYER LOOKUP" className="h-fit lg:col-start-2 lg:row-start-1">
            <form onSubmit={runLookup} className="flex flex-col gap-5">
              <FormField label="Username" htmlFor="players-lookup" help="Online, offline, or never joined.">
                <div className="flex gap-2">
                  <input
                    id="players-lookup"
                    value={lookupInput}
                    onChange={(e) => setLookupInput(e.target.value)}
                    placeholder="Username"
                    aria-describedby="players-lookup-help"
                    className="field mono min-w-0 flex-1"
                    autoComplete="off"
                    spellCheck={false}
                  />
                  <SubmitButton variant="secondary">Look up</SubmitButton>
                </div>
              </FormField>
            </form>
            {lookupQuery && (
              <div className="mt-5 flex flex-col gap-4 border-t border-rule pt-5">
                {!lookupResult?.success ? (
                  <Notice tone="err">{lookupResult?.message ?? `Could not find a player named '${lookupQuery}'.`}</Notice>
                ) : (
                  <>
                    <div className="flex flex-wrap items-center gap-3">
                      <PlayerHead uuid={lookupResult.uuid} name={lookupResult.username} size={24} />
                      <Callsign>{lookupResult.username}</Callsign>
                      <Presence online={!!lookupResult.online} />
                    </div>
                    {!lookupResult.online && lookupResult.lastSeen && (
                      <p className="readout text-ink-2">LAST SEEN {lookupResult.lastSeen}</p>
                    )}

                    <Telemetry
                      items={[
                        {
                          label: 'UUID',
                          value: lookupResult.uuid ? <Uuid uuid={lookupResult.uuid} short /> : '··',
                        },
                        { label: 'Balance', value: lookupExtra?.balance !== undefined ? `$${lookupExtra.balance}` : '··' },
                        { label: 'Group', value: lookupExtra?.group ?? '··' },
                        ...(lookupResult.online && lookupExtra?.live
                          ? [
                              {
                                label: 'Health',
                                value: `${lookupExtra.live.health.toFixed(0)}/${lookupExtra.live.maxHealth.toFixed(0)}`,
                              },
                              { label: 'Playtime', value: `${lookupExtra.live.playtimeMinutes} min` },
                              {
                                label: 'Position',
                                wide: true,
                                value: (
                                  <Coords
                                    x={lookupExtra.live.x}
                                    y={lookupExtra.live.y}
                                    z={lookupExtra.live.z}
                                    dimension={lookupExtra.live.dimension}
                                  />
                                ),
                              },
                            ]
                          : []),
                      ]}
                    />

                    <Link
                      to={`/lookup?player=${encodeURIComponent(lookupResult.username ?? lookupQuery ?? '')}`}
                      className="link self-start text-[13px]"
                    >
                      Full profile <span aria-hidden="true">→</span>
                    </Link>
                  </>
                )}
              </div>
            )}
          </Instrument>

          <Panel
            title="Recently offline"
            meta={`${offlinePlayers.length} ON FILE`}
            flush
            className="min-w-0 lg:col-start-1 lg:row-start-1"
          >
            {offlinePlayers.length === 0 ? (
              <EmptyState code="NO RECORDS" title="No recently-active offline players on file." />
            ) : (
              <Rows>
                {offlinePlayers.map((p) => (
                  <Row key={p.uuid} status="offline" className="flex flex-wrap items-center gap-3">
                    <PlayerHead uuid={p.uuid} name={p.username} size={20} />
                    <Callsign className="min-w-0 flex-1 truncate">{p.username}</Callsign>
                    <Presence online={false} compact />
                    <span className="readout text-ink-2">LAST SEEN {p.lastSeen}</span>
                  </Row>
                ))}
              </Rows>
            )}
          </Panel>
        </div>
      </div>

      {selected && (
        <Modal
          open
          onClose={() => setSelected(null)}
          label={`PLAYER · ${selected.username}`}
          title={
            <span className="flex items-center gap-3">
              <PlayerHead uuid={selected.uuid} name={selected.username} size={28} />
              <Callsign className="font-display">{selected.username}</Callsign>
            </span>
          }
          footer={
            <Link to={`/lookup?player=${encodeURIComponent(selected.username)}`} className={btnClass('primary')}>
              Full profile
            </Link>
          }
        >
          <div className="flex flex-col gap-5">
            <div className="flex flex-col gap-2">
              <Button
                variant="ok"
                block
                onClick={() => {
                  heal(selected.username);
                  setSelected(null);
                }}
              >
                Heal and feed
              </Button>
              <Button block onClick={() => viewHomes(selected)}>
                View homes
              </Button>
              <Button block onClick={() => openConfirm('mute', selected)}>
                Mute
              </Button>
            </div>

            <div className="border-t border-rule pt-4">
              <p className="field-label mb-2">Game mode</p>
              <div className="grid grid-cols-2 gap-2">
                {GAMEMODES.map((gm) => (
                  <Button key={gm} size="sm" disabled={gamemodeSaving} onClick={() => changeGamemode(selected, gm)} title={gamemodeLabel(gm)}>
                    <span className="mono" aria-hidden="true">
                      {gamemodeCode(gm)}
                    </span>{' '}
                    {gamemodeLabel(gm)}
                  </Button>
                ))}
              </div>
            </div>

            <div className="border-t border-rule pt-4">
              <FormField label="Permission group" htmlFor="players-group">
                <select
                  id="players-group"
                  value={currentGroup ?? ''}
                  disabled={groupSaving || groups.length === 0}
                  onChange={(e) => changeGroup(selected, e.target.value)}
                  className="field"
                >
                  <option value="" disabled>
                    {groups.length === 0 ? 'Loading groups…' : currentGroup === null ? 'Unknown' : 'Select group'}
                  </option>
                  {groups.map((g) => (
                    <option key={g.name} value={g.name}>
                      {g.name}
                    </option>
                  ))}
                </select>
              </FormField>
            </div>

            <div className="flex flex-col gap-2 border-t border-rule pt-4">
              <Button variant="danger" block onClick={() => openConfirm('kick', selected)}>
                Kick
              </Button>
              <Button variant="danger" block onClick={() => openConfirm('ban', selected)}>
                Ban
              </Button>
            </div>
          </div>
        </Modal>
      )}

      {pending && (
        <Modal
          open
          onClose={closeConfirm}
          label={`CONFIRM · ${pending.type}`}
          title={`${ACTION_LABEL[pending.type]} ${pending.player.username}?`}
          footer={
            <>
              <Button variant="ghost" onClick={closeConfirm} disabled={submitting}>
                Cancel
              </Button>
              <Button
                variant="danger"
                onClick={submitConfirm}
                disabled={needsReason && !reason.trim()}
                pending={submitting}
                pendingLabel="Working"
              >
                {`Confirm ${ACTION_LABEL[pending.type]}`}
              </Button>
            </>
          }
        >
          <div className="flex flex-col gap-5">
            <p className="text-[14px] text-ink-2">
              {pending.type === 'ban'
                ? 'This immediately removes the player and prevents them from rejoining.'
                : pending.type === 'kick'
                ? 'This disconnects the player; they can rejoin immediately.'
                : 'This prevents the player from sending chat messages.'}
            </p>

            {needsReason && (
              <FormField label="Reason" htmlFor="players-action-reason" required>
                <input
                  id="players-action-reason"
                  type="text"
                  autoFocus
                  value={reason}
                  onChange={(e) => setReason(e.target.value)}
                  maxLength={255}
                  className="field"
                  placeholder="e.g. Griefing spawn area"
                />
              </FormField>
            )}

            {(pending.type === 'ban' || pending.type === 'mute') && (
              <FormField
                label="Duration"
                htmlFor="players-action-duration"
                help={`Optional: blank = ${pending.type === 'ban' ? 'permanent' : 'indefinite'}.`}
              >
                <input
                  id="players-action-duration"
                  type="text"
                  value={duration}
                  onChange={(e) => setDuration(e.target.value)}
                  aria-describedby="players-action-duration-help"
                  className="field mono"
                  placeholder="e.g. 1d, 7d, 30m"
                />
              </FormField>
            )}
          </div>
        </Modal>
      )}

      {homesFor && (
        <Modal open onClose={() => setHomesFor(null)} label={`HOMES · ${homesFor.username}`} title={`${homesFor.username}'s homes`}>
          {homesError && <Notice tone="err">{homesError}</Notice>}
          {!homesError && homes === null && <Acquiring lines={2} />}
          {homes !== null && homes.length === 0 && <EmptyState code="NO HOMES" title="No homes set." />}
          {homes && homes.length > 0 && (
            <Rows>
              {homes.map((h) => (
                <Row key={h.name} className="flex flex-col items-start gap-1">
                  <Callsign>{h.name}</Callsign>
                  <Coords x={h.x} y={h.y} z={h.z} dimension={h.dimension} className="text-ink-2" />
                </Row>
              ))}
            </Rows>
          )}
        </Modal>
      )}
    </DashboardLayout>
  );
}
