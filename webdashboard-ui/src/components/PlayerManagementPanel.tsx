import { useEffect, useRef, useState, type FormEvent, type ReactNode } from 'react';
import { Acquiring, Button, Callsign, EmptyState, FieldHead, Instrument, Notice, Panel, Phase, Presence, Row, Rows } from './ui';
import { gamemodeCode, gamemodeLabel } from '../lib/stationCodes';
import { useToast } from '../lib/toast';
import * as mcApi from '../lib/mcApi';
import type { Gamemode } from '../lib/mcApi';
import type {
  BanEntry,
  KickEntry,
  MuteEntry,
  NoteEntry,
  PermissionGroup,
  PermissionUserLookupResult,
  PlayerInventory,
  PlayerLookupResult,
  ReportEntry,
  WarnEntry,
} from '../types';

const GAMEMODES: Gamemode[] = ['survival', 'creative', 'adventure', 'spectator'];

/** Labelled control group inside an instrument: field label, then the controls. */
function ControlGroup({ label, htmlFor, children }: { label: ReactNode; htmlFor?: string; children: ReactNode }) {
  return (
    <div className="flex flex-col gap-2">
      <FieldHead htmlFor={htmlFor} label={label} />
      {children}
    </div>
  );
}

interface Props {
  username: string;
}

/**
 * Full single-player staff-tools panel, mounted on the public /lookup page (see
 * PublicLookup.tsx) for any authenticated dashboard user, instead of living on its own
 * page. Ported near-verbatim from the former standalone PlayerProfile.tsx page; self-
 * sufficient (does its own `lookup` call for online-status: the public lookup page's own
 * result has no online/lastSeen field).
 */
export default function PlayerManagementPanel({ username }: Props) {
  const { showToast } = useToast();

  const [lookup, setLookup] = useState<PlayerLookupResult | null>(null);
  const [loading, setLoading] = useState(true);
  const [notFound, setNotFound] = useState(false);

  const [balance, setBalance] = useState<string | null>(null);
  const [permInfo, setPermInfo] = useState<PermissionUserLookupResult | null>(null);
  const [groups, setGroups] = useState<PermissionGroup[]>([]);
  const [inventory, setInventory] = useState<PlayerInventory | null>(null);

  const [bans, setBans] = useState<BanEntry[]>([]);
  const [mutes, setMutes] = useState<MuteEntry[]>([]);
  const [kicks, setKicks] = useState<KickEntry[]>([]);
  const [warns, setWarns] = useState<WarnEntry[]>([]);
  const [notes, setNotes] = useState<NoteEntry[]>([]);
  const [reports, setReports] = useState<ReportEntry[]>([]);

  const [frozen, setFrozen] = useState(false);
  const [vanished, setVanished] = useState(false);
  const [jailed, setJailed] = useState(false);
  const [jails, setJails] = useState<string[]>([]);
  const [jailChoice, setJailChoice] = useState('');

  const [giveItemId, setGiveItemId] = useState('');
  const [giveAmount, setGiveAmount] = useState('1');
  const [burnSeconds, setBurnSeconds] = useState('10');
  const [effectId, setEffectId] = useState('');
  const [effectDuration, setEffectDuration] = useState('30');
  const [effectAmplifier, setEffectAmplifier] = useState('0');
  const [mobId, setMobId] = useState('');
  const [mobAmount, setMobAmount] = useState('1');

  const [sudoCommand, setSudoCommand] = useState('');
  const [sudoIsChat, setSudoIsChat] = useState(false);
  const [ptime, setPtimeState] = useState<number | null>(null);
  const [ptimeInput, setPtimeInput] = useState('6000');
  const [pweather, setPweatherState] = useState<string | null>(null);

  const [newPermission, setNewPermission] = useState('');
  const [newNote, setNewNote] = useState('');
  const [economyAmount, setEconomyAmount] = useState('');
  const [busy, setBusy] = useState(false);

  const [flyEnabled, setFlyEnabled] = useState<boolean | null>(null);
  const [godEnabled, setGodEnabled] = useState<boolean | null>(null);
  const [speedValue, setSpeedValue] = useState('5');
  const [speedType, setSpeedType] = useState<'walk' | 'fly'>('walk');
  const [nicknameInput, setNicknameInput] = useState('');
  const [teleportTarget, setTeleportTarget] = useState('');
  const [teleportX, setTeleportX] = useState('');
  const [teleportY, setTeleportY] = useState('');
  const [teleportZ, setTeleportZ] = useState('');

  // Guards against out-of-order responses: PlayerManagementPanel is reused (not remounted)
  // across searches on the public lookup page, so without this, a slow-resolving load() for
  // a previously-searched player can land after a newer search already started and overwrite
  // that player's data on screen with the old player's, showing staff the wrong player's
  // ban/mute/note history. Each load() bumps this ref and only applies its own results if it's
  // still the most recent call by the time they arrive.
  const requestIdRef = useRef(0);

  const load = () => {
    const requestId = ++requestIdRef.current;
    setLoading(true);
    setNotFound(false);
    mcApi.lookupPlayer(username).then(async (result) => {
      if (requestId !== requestIdRef.current) return;
      setLookup(result);
      if (!result.success || !result.uuid) {
        setNotFound(true);
        setLoading(false);
        return;
      }
      const uuid = result.uuid;
      const [bal, perm, grp, inv, banList, muteList, kickList, warnList, noteList, reportList, freeze, vanish, jail, jailList, ptimeRes, pweatherRes] = await Promise.allSettled([
        mcApi.getBalance(username),
        mcApi.permissionUserLookup(username),
        mcApi.permissionGroups(),
        mcApi.getInventory(username),
        mcApi.banHistory(uuid),
        mcApi.muteHistory(username),
        mcApi.kickHistory(username),
        mcApi.warnsForPlayer(username),
        mcApi.notesForPlayer(username),
        mcApi.reportsForPlayer(username),
        mcApi.freezeStatus(username),
        mcApi.vanishStatus(username),
        mcApi.jailStatus(username),
        mcApi.jailLocations(),
        mcApi.getPtime(username),
        mcApi.getPweather(username),
      ]);
      if (requestId !== requestIdRef.current) return;
      if (bal.status === 'fulfilled') setBalance(bal.value.balance);
      if (perm.status === 'fulfilled') setPermInfo(perm.value);
      if (grp.status === 'fulfilled') setGroups(grp.value);
      if (inv.status === 'fulfilled') setInventory(inv.value);
      if (banList.status === 'fulfilled') setBans(banList.value);
      if (muteList.status === 'fulfilled') setMutes(muteList.value);
      if (kickList.status === 'fulfilled') setKicks(kickList.value);
      if (warnList.status === 'fulfilled') setWarns(warnList.value);
      if (noteList.status === 'fulfilled') setNotes(noteList.value);
      if (reportList.status === 'fulfilled') setReports(reportList.value);
      if (freeze.status === 'fulfilled') setFrozen(freeze.value.frozen);
      if (vanish.status === 'fulfilled') setVanished(vanish.value.vanished);
      if (jail.status === 'fulfilled') setJailed(jail.value.jailed);
      if (jailList.status === 'fulfilled') setJails(jailList.value);
      if (ptimeRes.status === 'fulfilled') setPtimeState(ptimeRes.value.ticks);
      if (pweatherRes.status === 'fulfilled') setPweatherState(pweatherRes.value.type);
      setLoading(false);
    });
  };

  useEffect(load, [username]);

  const runAction = async (label: string, fn: () => Promise<unknown>, after?: () => void) => {
    setBusy(true);
    try {
      await fn();
      showToast(label);
      after?.();
    } catch (err) {
      showToast(err instanceof Error ? err.message : `${label} failed.`, true);
    } finally {
      setBusy(false);
    }
  };

  const changeGroup = (group: string) =>
    runAction(`Group set to '${group}'.`, () => mcApi.setUserGroup(username, group), () =>
      setPermInfo((p) => (p ? { ...p, group } : p)),
    );

  const changeGamemode = (gamemode: Gamemode) =>
    runAction(`Game mode set to ${gamemode}.`, () => mcApi.setGamemode(username, gamemode));

  const toggleFly = (enable: boolean) =>
    runAction(`Flight ${enable ? 'enabled' : 'disabled'}.`, () => mcApi.setFly(username, enable), () => setFlyEnabled(enable));

  const toggleGod = (enable: boolean) =>
    runAction(`God mode ${enable ? 'enabled' : 'disabled'}.`, () => mcApi.setGod(username, enable), () => setGodEnabled(enable));

  const doFeed = () => runAction('Fed.', () => mcApi.feedPlayer(username));

  const doExtinguish = () => runAction('Extinguished.', () => mcApi.extinguishPlayer(username));

  const applySpeed = () => {
    const speed = Number(speedValue);
    if (!Number.isFinite(speed) || speed < 0 || speed > 10) return;
    runAction(`${speedType === 'fly' ? 'Fly' : 'Walk'} speed set to ${speed}.`, () => mcApi.setSpeed(username, speedType, speed));
  };

  const applyNickname = (e: FormEvent) => {
    e.preventDefault();
    runAction('Nickname updated.', () => mcApi.setNickname(username, nicknameInput.trim() || null));
  };

  const clearNickname = () =>
    runAction('Nickname cleared.', () => mcApi.setNickname(username, null), () => setNicknameInput(''));

  const doTeleport = (e: FormEvent) => {
    e.preventDefault();
    const target = teleportTarget.trim();
    if (!target) return;
    runAction(`Teleported to ${target}.`, () => mcApi.teleportToPlayer(username, target), () => setTeleportTarget(''));
  };

  const doTeleportToCoords = (e: FormEvent) => {
    e.preventDefault();
    const x = parseFloat(teleportX);
    const y = parseFloat(teleportY);
    const z = parseFloat(teleportZ);
    if (Number.isNaN(x) || Number.isNaN(y) || Number.isNaN(z)) return;
    runAction(`Teleported to ${x}, ${y}, ${z}.`, () => mcApi.teleportToCoords(username, x, y, z));
  };

  const toggleFreeze = () =>
    frozen
      ? runAction('Unfrozen.', () => mcApi.unfreezePlayer(username), () => setFrozen(false))
      : runAction('Frozen.', () => mcApi.freezePlayer(username), () => setFrozen(true));

  const toggleVanish = () =>
    vanished
      ? runAction('Unvanished.', () => mcApi.unvanishPlayer(username), () => setVanished(false))
      : runAction('Vanished.', () => mcApi.vanishPlayer(username), () => setVanished(true));

  const toggleJail = () => {
    if (jailed) {
      runAction('Unjailed.', () => mcApi.unjailPlayer(username), () => setJailed(false));
    } else {
      if (!jailChoice) return;
      runAction(`Jailed in '${jailChoice}'.`, () => mcApi.jailPlayer(username, jailChoice), () => setJailed(true));
    }
  };

  const doGive = (e: FormEvent) => {
    e.preventDefault();
    const item = giveItemId.trim();
    const amount = Number(giveAmount);
    if (!item || !Number.isFinite(amount) || amount < 1) return;
    runAction(`Gave ${amount}x ${item}.`, () => mcApi.giveItem(username, item, amount), () => setGiveItemId(''));
  };

  const doBurn = () => {
    const seconds = Number(burnSeconds);
    if (!Number.isFinite(seconds) || seconds < 1) return;
    runAction(`Set on fire for ${seconds}s.`, () => mcApi.burnPlayer(username, seconds));
  };

  const doKill = () => runAction('Killed.', () => mcApi.killPlayer(username));

  const doApplyEffect = (e: FormEvent) => {
    e.preventDefault();
    const effect = effectId.trim();
    const duration = Number(effectDuration);
    const amplifier = Number(effectAmplifier);
    if (!effect || !Number.isFinite(duration) || duration < 1 || !Number.isFinite(amplifier) || amplifier < 0) return;
    runAction(`Applied ${effect}.`, () => mcApi.applyEffect(username, effect, duration, amplifier), () => setEffectId(''));
  };

  const doClearEffects = () => runAction('Effects cleared.', () => mcApi.clearEffects(username));

  const doLightning = () => runAction('Lightning struck.', () => mcApi.strikeLightning(username));

  const doSpawnMob = (e: FormEvent) => {
    e.preventDefault();
    const mob = mobId.trim();
    const amount = Number(mobAmount);
    if (!mob || !Number.isFinite(amount) || amount < 1) return;
    runAction(`Spawned ${amount}x ${mob}.`, () => mcApi.spawnMob(username, mob, amount), () => setMobId(''));
  };

  const doSudo = (e: FormEvent) => {
    e.preventDefault();
    const command = sudoCommand.trim();
    if (!command) return;
    runAction(`Ran on ${username}.`, () => mcApi.runSudo(username, command, sudoIsChat), () => setSudoCommand(''));
  };

  const doClearInventory = () => runAction('Inventory cleared.', () => mcApi.clearInventory(username));

  const applyPtime = () => {
    const ticks = Number(ptimeInput);
    if (!Number.isFinite(ticks) || ticks < 0) return;
    runAction(`Ptime set to ${ticks}.`, () => mcApi.setPtime(username, ticks), () => setPtimeState(ticks));
  };

  const resetPtime = () => runAction('Ptime reset.', () => mcApi.setPtime(username, null), () => setPtimeState(null));

  const applyPweather = (type: string) =>
    runAction(`Pweather set to ${type}.`, () => mcApi.setPweather(username, type), () => setPweatherState(type));

  const resetPweather = () => runAction('Pweather reset.', () => mcApi.setPweather(username, null), () => setPweatherState(null));

  const addPermission = (e: FormEvent) => {
    e.preventDefault();
    const perm = newPermission.trim();
    if (!perm) return;
    runAction(`Added permission '${perm}'.`, () => mcApi.addUserPermission(username, perm), () => {
      setNewPermission('');
      setPermInfo((p) => (p ? { ...p, permissions: [...(p.permissions ?? []), perm] } : p));
    });
  };

  const removePermission = (perm: string) =>
    runAction(`Removed permission '${perm}'.`, () => mcApi.removeUserPermission(username, perm), () =>
      setPermInfo((p) => (p ? { ...p, permissions: (p.permissions ?? []).filter((x) => x !== perm) } : p)),
    );

  const adjustBalance = (action: 'give' | 'take' | 'set') => {
    const amount = Number(economyAmount);
    if (!Number.isFinite(amount) || amount < 0) return;
    runAction(`Balance ${action === 'give' ? 'increased' : action === 'take' ? 'decreased' : 'set'}.`,
      () => mcApi.economyAdjust(username, action, amount),
      async () => {
        setEconomyAmount('');
        const bal = await mcApi.getBalance(username);
        setBalance(bal.balance);
      },
    );
  };

  const doUnban = (uuid: string) =>
    runAction('Ban lifted.', () => mcApi.unban(uuid), () =>
      setBans((b) => b.map((x) => (x.playerId === uuid ? { ...x, active: false } : x))),
    );

  const doUnmute = () =>
    runAction('Unmuted.', () => mcApi.unmute(username), () =>
      setMutes((m) => m.map((x) => ({ ...x, active: false }))),
    );

  const doRemoveWarn = (id: string) =>
    runAction('Warning removed.', () => mcApi.removeWarn(id, username), () =>
      setWarns((w) => w.filter((x) => x.id !== id)),
    );

  const addNote = (e: FormEvent) => {
    e.preventDefault();
    const text = newNote.trim();
    if (!text) return;
    runAction('Note added.', () => mcApi.createNote(username, text), () => {
      setNewNote('');
      load();
    });
  };

  const doRemoveNote = (id: string) =>
    runAction('Note removed.', () => mcApi.removeNote(id, username), () =>
      setNotes((n) => n.filter((x) => x.id !== id)),
    );

  if (loading) {
    return <Acquiring lines={3} className="max-w-[720px]" />;
  }

  if (notFound || !lookup) {
    return <Notice tone="err">{lookup?.message ?? `Could not find a player named '${username}'.`}</Notice>;
  }

  const activeBans = bans.filter((b) => b.active);
  const activeMutes = mutes.filter((m) => m.active);
  const inventorySlots = [
    ...(inventory?.main ?? []).filter((i) => i.id),
    ...(inventory?.armor ?? []).filter((i) => i.id),
    ...(inventory?.offhand ?? []).filter((i) => i.id),
  ];
  const historyCount = bans.length + mutes.length + kicks.length + warns.length;
  const offlineNotice = !lookup.online ? (
    <Notice tone="hold" code="OFFLINE" className="mb-5">
      {lookup.username} is offline: these controls only work while online.
    </Notice>
  ) : null;

  return (
    <section aria-labelledby="pmp-title" className="flex flex-col gap-8">
      <div className="panel-head">
        <h2 id="pmp-title" className="section-title">
          Staff tools
        </h2>
        <div className="panel-head-aside flex-wrap">
          <Presence online={!!lookup.online} />
          {activeBans.length > 0 && <Phase status="banned" />}
          {activeMutes.length > 0 && <Phase status="muted" />}
          {frozen && <Phase status="frozen" />}
          {vanished && <Phase status="vanished" />}
          {jailed && <Phase status="jailed" />}
        </div>
      </div>

      <div className="grid grid-cols-1 gap-8 lg:grid-cols-2">
        <Instrument label="QUICK ACTIONS">
          {offlineNotice}
          <div className="flex flex-col gap-5">
            <div className="flex flex-wrap gap-2">
              <Button
                size="sm"
                variant="ok"
                disabled={busy || !lookup.online}
                onClick={() => runAction('Healed and fed.', () => mcApi.healPlayer(username))}
              >
                Heal
              </Button>
              <Button
                size="sm"
                variant="danger"
                disabled={busy || !lookup.online}
                onClick={() => runAction('Kicked.', () => mcApi.kickPlayer(username, 'Kicked from dashboard'), load)}
              >
                Kick
              </Button>
              {activeMutes.length > 0 ? (
                <Button size="sm" variant="ok" disabled={busy} onClick={doUnmute}>
                  Unmute
                </Button>
              ) : (
                <Button size="sm" disabled={busy} onClick={() => runAction('Muted.', () => mcApi.mutePlayer(username), load)}>
                  Mute
                </Button>
              )}
              {activeBans.length === 0 && (
                <Button
                  size="sm"
                  variant="danger"
                  disabled={busy}
                  onClick={() => runAction('Banned.', () => mcApi.banPlayer(username, 'Banned from dashboard'), load)}
                >
                  Ban
                </Button>
              )}
            </div>

            <ControlGroup label="Game mode">
              <div className="grid grid-cols-2 gap-2 sm:grid-cols-4">
                {GAMEMODES.map((gm) => (
                  <Button key={gm} size="sm" disabled={busy || !lookup.online} onClick={() => changeGamemode(gm)} title={gamemodeLabel(gm)}>
                    <span className="mono" aria-hidden="true">
                      {gamemodeCode(gm)}
                    </span>
                    <span className="sr-only">{gamemodeLabel(gm)}</span>
                  </Button>
                ))}
              </div>
            </ControlGroup>

            <ControlGroup label="Permission group" htmlFor="pmp-group">
              <select
                id="pmp-group"
                value={permInfo?.group ?? ''}
                disabled={busy || groups.length === 0}
                onChange={(e) => changeGroup(e.target.value)}
                className="field field--sm"
              >
                <option value="" disabled>
                  {groups.length === 0 ? 'Loading groups…' : 'Select group'}
                </option>
                {groups.map((g) => (
                  <option key={g.name} value={g.name}>
                    {g.name}
                  </option>
                ))}
              </select>
            </ControlGroup>
          </div>
        </Instrument>

        <Instrument label="PLAYER STATE">
          {offlineNotice}
          <div className="flex flex-col gap-5">
            <div className="flex flex-wrap items-center gap-2">
              <Button size="sm" disabled={busy || !lookup.online} onClick={() => toggleFly(true)}>
                Fly on
              </Button>
              <Button size="sm" disabled={busy || !lookup.online} onClick={() => toggleFly(false)}>
                Fly off
              </Button>
              <Button size="sm" disabled={busy || !lookup.online} onClick={() => toggleGod(true)}>
                God on
              </Button>
              <Button size="sm" disabled={busy || !lookup.online} onClick={() => toggleGod(false)}>
                God off
              </Button>
              <Button size="sm" disabled={busy || !lookup.online} onClick={doFeed}>
                Feed
              </Button>
              <Button size="sm" disabled={busy || !lookup.online} onClick={doExtinguish}>
                Extinguish
              </Button>
              {flyEnabled !== null && (
                <Phase status={flyEnabled ? 'enabled' : 'disabled'} label={`Fly ${flyEnabled ? 'on' : 'off'}`} />
              )}
              {godEnabled !== null && (
                <Phase status={godEnabled ? 'enabled' : 'disabled'} label={`God ${godEnabled ? 'on' : 'off'}`} />
              )}
            </div>

            <ControlGroup label="Speed (0-10)" htmlFor="pmp-speed">
              <div className="flex gap-2">
                <select
                  aria-label="Speed type"
                  value={speedType}
                  onChange={(e) => setSpeedType(e.target.value as 'walk' | 'fly')}
                  className="field field--sm w-auto"
                >
                  <option value="walk">Walk</option>
                  <option value="fly">Fly</option>
                </select>
                <input
                  id="pmp-speed"
                  type="number"
                  min="0"
                  max="10"
                  step="0.5"
                  value={speedValue}
                  onChange={(e) => setSpeedValue(e.target.value)}
                  className="field field--sm mono w-24"
                />
                <Button size="sm" disabled={busy || !lookup.online} onClick={applySpeed}>
                  Set
                </Button>
              </div>
            </ControlGroup>

            <ControlGroup label="Nickname" htmlFor="pmp-nickname">
              <form onSubmit={applyNickname} className="flex gap-2">
                <input
                  id="pmp-nickname"
                  value={nicknameInput}
                  onChange={(e) => setNicknameInput(e.target.value)}
                  placeholder="New nickname"
                  className="field field--sm min-w-0 flex-1"
                />
                <Button type="submit" size="sm" disabled={busy}>
                  Set
                </Button>
                <Button size="sm" variant="ghost" disabled={busy} onClick={clearNickname}>
                  Clear
                </Button>
              </form>
            </ControlGroup>

            <ControlGroup label="Teleport to another online player" htmlFor="pmp-tp-target">
              <form onSubmit={doTeleport} className="flex gap-2">
                <input
                  id="pmp-tp-target"
                  value={teleportTarget}
                  onChange={(e) => setTeleportTarget(e.target.value)}
                  placeholder="Target username"
                  className="field field--sm mono min-w-0 flex-1"
                  autoComplete="off"
                  spellCheck={false}
                />
                <Button type="submit" size="sm" disabled={busy || !lookup.online}>
                  Teleport
                </Button>
              </form>
            </ControlGroup>

            <ControlGroup label="Teleport to coordinates">
              <form onSubmit={doTeleportToCoords} className="flex flex-wrap gap-2">
                <input
                  aria-label="X coordinate"
                  value={teleportX}
                  onChange={(e) => setTeleportX(e.target.value)}
                  placeholder="X"
                  inputMode="decimal"
                  className="field field--sm mono w-20"
                />
                <input
                  aria-label="Y coordinate"
                  value={teleportY}
                  onChange={(e) => setTeleportY(e.target.value)}
                  placeholder="Y"
                  inputMode="decimal"
                  className="field field--sm mono w-20"
                />
                <input
                  aria-label="Z coordinate"
                  value={teleportZ}
                  onChange={(e) => setTeleportZ(e.target.value)}
                  placeholder="Z"
                  inputMode="decimal"
                  className="field field--sm mono w-20"
                />
                <Button type="submit" size="sm" className="flex-1" disabled={busy || !lookup.online}>
                  Teleport
                </Button>
              </form>
            </ControlGroup>
          </div>
        </Instrument>

        <Instrument label="FREEZE · VANISH · JAIL">
          <div className="flex flex-col gap-5">
            <div className="flex flex-wrap items-center gap-2">
              <Button size="sm" variant={frozen ? 'ok' : 'secondary'} disabled={busy} onClick={toggleFreeze} aria-pressed={frozen}>
                {frozen ? 'Unfreeze' : 'Freeze'}
              </Button>
              <Button
                size="sm"
                variant={vanished ? 'ok' : 'secondary'}
                disabled={busy || !lookup.online}
                onClick={toggleVanish}
                aria-pressed={vanished}
              >
                {vanished ? 'Unvanish' : 'Vanish'}
              </Button>
              {frozen && <Phase status="frozen" compact />}
              {vanished && <Phase status="vanished" compact />}
              {jailed && <Phase status="jailed" compact />}
            </div>

            <ControlGroup label="Jail" htmlFor={jailed ? undefined : 'pmp-jail'}>
              {jailed ? (
                <div>
                  <Button size="sm" variant="ok" disabled={busy} onClick={toggleJail}>
                    Release from jail
                  </Button>
                </div>
              ) : (
                <div className="flex gap-2">
                  <select
                    id="pmp-jail"
                    value={jailChoice}
                    onChange={(e) => setJailChoice(e.target.value)}
                    className="field field--sm min-w-0 flex-1"
                  >
                    <option value="" disabled>
                      {jails.length === 0 ? 'No jails set up' : 'Select a jail'}
                    </option>
                    {jails.map((j) => (
                      <option key={j} value={j}>
                        {j}
                      </option>
                    ))}
                  </select>
                  <Button size="sm" variant="danger" disabled={busy || !jailChoice} onClick={toggleJail}>
                    Jail
                  </Button>
                </div>
              )}
            </ControlGroup>
          </div>
        </Instrument>

        <Instrument label="ITEMS · EFFECTS · MOBS">
          {offlineNotice}
          <div className="flex flex-col gap-5">
            <ControlGroup label="Give item" htmlFor="pmp-give-item">
              <form onSubmit={doGive} className="flex gap-2">
                <input
                  id="pmp-give-item"
                  value={giveItemId}
                  onChange={(e) => setGiveItemId(e.target.value)}
                  placeholder="minecraft:diamond_sword"
                  className="field field--sm mono min-w-0 flex-1"
                  autoComplete="off"
                  spellCheck={false}
                />
                <input
                  aria-label="Amount"
                  type="number"
                  min="1"
                  max="3456"
                  value={giveAmount}
                  onChange={(e) => setGiveAmount(e.target.value)}
                  className="field field--sm mono w-20"
                />
                <Button type="submit" size="sm" disabled={busy || !lookup.online}>
                  Give
                </Button>
              </form>
            </ControlGroup>

            <ControlGroup label="Potion effect" htmlFor="pmp-effect">
              <form onSubmit={doApplyEffect} className="flex gap-2">
                <input
                  id="pmp-effect"
                  value={effectId}
                  onChange={(e) => setEffectId(e.target.value)}
                  placeholder="speed"
                  className="field field--sm mono min-w-0 flex-1"
                  autoComplete="off"
                  spellCheck={false}
                />
                <input
                  aria-label="Duration in seconds"
                  type="number"
                  min="1"
                  placeholder="sec"
                  value={effectDuration}
                  onChange={(e) => setEffectDuration(e.target.value)}
                  className="field field--sm mono w-20"
                />
                <input
                  aria-label="Amplifier"
                  type="number"
                  min="0"
                  max="255"
                  placeholder="amp"
                  value={effectAmplifier}
                  onChange={(e) => setEffectAmplifier(e.target.value)}
                  className="field field--sm mono w-20"
                />
                <Button type="submit" size="sm" disabled={busy || !lookup.online}>
                  Apply
                </Button>
              </form>
              <div>
                <Button size="sm" variant="ghost" disabled={busy || !lookup.online} onClick={doClearEffects}>
                  Clear all effects
                </Button>
              </div>
            </ControlGroup>

            <ControlGroup label="Spawn mob" htmlFor="pmp-mob">
              <form onSubmit={doSpawnMob} className="flex gap-2">
                <input
                  id="pmp-mob"
                  value={mobId}
                  onChange={(e) => setMobId(e.target.value)}
                  placeholder="zombie"
                  className="field field--sm mono min-w-0 flex-1"
                  autoComplete="off"
                  spellCheck={false}
                />
                <input
                  aria-label="Mob amount"
                  type="number"
                  min="1"
                  max="100"
                  value={mobAmount}
                  onChange={(e) => setMobAmount(e.target.value)}
                  className="field field--sm mono w-20"
                />
                <Button type="submit" size="sm" disabled={busy || !lookup.online}>
                  Spawn
                </Button>
              </form>
            </ControlGroup>

            <ControlGroup label="Burn seconds" htmlFor="pmp-burn">
              <div className="flex flex-wrap gap-2">
                <div className="flex items-center gap-2">
                  <input
                    id="pmp-burn"
                    type="number"
                    min="1"
                    max="600"
                    value={burnSeconds}
                    onChange={(e) => setBurnSeconds(e.target.value)}
                    className="field field--sm mono w-20"
                  />
                  <Button size="sm" disabled={busy || !lookup.online} onClick={doBurn}>
                    Burn (sec)
                  </Button>
                </div>
                <Button size="sm" disabled={busy || !lookup.online} onClick={doLightning}>
                  Lightning
                </Button>
                <Button size="sm" variant="danger" disabled={busy || !lookup.online} onClick={doKill}>
                  Kill
                </Button>
              </div>
            </ControlGroup>
          </div>
        </Instrument>

        <Instrument label="ADMIN TOOLS">
          {offlineNotice}
          <div className="flex flex-col gap-5">
            <ControlGroup label="Sudo (run as player)" htmlFor="pmp-sudo">
              <form onSubmit={doSudo} className="flex gap-2">
                <input
                  id="pmp-sudo"
                  value={sudoCommand}
                  onChange={(e) => setSudoCommand(e.target.value)}
                  placeholder={sudoIsChat ? 'chat message' : 'command (no leading /)'}
                  className="field field--sm field--log min-w-0 flex-1"
                  autoComplete="off"
                  spellCheck={false}
                />
                <Button type="submit" size="sm" disabled={busy || !lookup.online}>
                  Run
                </Button>
              </form>
              <div className="option-well">
                <label>
                  <input type="checkbox" checked={sudoIsChat} onChange={(e) => setSudoIsChat(e.target.checked)} /> Send as chat
                  message instead of a command
                </label>
              </div>
            </ControlGroup>

            <ControlGroup label="Per-player time and weather" htmlFor="pmp-ptime">
              <div className="flex flex-wrap items-center gap-2">
                <input
                  id="pmp-ptime"
                  type="number"
                  min="0"
                  value={ptimeInput}
                  onChange={(e) => setPtimeInput(e.target.value)}
                  className="field field--sm mono w-28"
                />
                <Button size="sm" disabled={busy || !lookup.online} onClick={applyPtime}>
                  Set ptime
                </Button>
                <Button size="sm" variant="ghost" disabled={busy || !lookup.online || ptime === null} onClick={resetPtime}>
                  Reset
                </Button>
                {ptime !== null && <span className="readout text-ink-2">PTIME {ptime}</span>}
              </div>
              <div className="flex flex-wrap items-center gap-2">
                <Button size="sm" disabled={busy || !lookup.online} onClick={() => applyPweather('sun')}>
                  Sun
                </Button>
                <Button size="sm" disabled={busy || !lookup.online} onClick={() => applyPweather('storm')}>
                  Storm
                </Button>
                <Button size="sm" variant="ghost" disabled={busy || !lookup.online || pweather === null} onClick={resetPweather}>
                  Reset
                </Button>
                {pweather !== null && <span className="readout text-ink-2">PWEATHER {pweather.toUpperCase()}</span>}
              </div>
            </ControlGroup>

            <div>
              <Button size="sm" variant="danger" disabled={busy || !lookup.online} onClick={doClearInventory}>
                Clear inventory
              </Button>
            </div>
          </div>
        </Instrument>

        <Instrument label="ECONOMY">
          <div className="flex flex-col gap-5">
            <div>
              <div className="readout-big">{balance !== null ? `$${balance}` : '··'}</div>
              <div className="mt-1 text-[13px] text-ink-2">Balance</div>
            </div>
            <div className="flex flex-wrap gap-2">
              <input
                aria-label="Amount"
                type="number"
                min="0"
                value={economyAmount}
                onChange={(e) => setEconomyAmount(e.target.value)}
                placeholder="Amount"
                className="field field--sm mono min-w-0 flex-1"
              />
              <Button size="sm" disabled={busy} onClick={() => adjustBalance('give')}>
                Give
              </Button>
              <Button size="sm" disabled={busy} onClick={() => adjustBalance('take')}>
                Take
              </Button>
              <Button size="sm" disabled={busy} onClick={() => adjustBalance('set')}>
                Set
              </Button>
            </div>
          </div>
        </Instrument>

        <Instrument label="PERMISSIONS">
          <div className="flex flex-col gap-5">
            <ControlGroup label="Individual permissions" htmlFor="pmp-permission">
              <form onSubmit={addPermission} className="flex gap-2">
                <input
                  id="pmp-permission"
                  value={newPermission}
                  onChange={(e) => setNewPermission(e.target.value)}
                  placeholder="neoessentials.some.permission"
                  className="field field--sm mono min-w-0 flex-1"
                  autoComplete="off"
                  spellCheck={false}
                />
                <Button type="submit" size="sm" disabled={busy}>
                  Add
                </Button>
              </form>
            </ControlGroup>
            {(permInfo?.permissions ?? []).length === 0 ? (
              <p className="text-[14px] text-ink-2">No individual permission overrides: only the group's permissions apply.</p>
            ) : (
              <div className="max-h-48 overflow-y-auto">
                <Rows>
                  {(permInfo?.permissions ?? []).map((perm) => (
                    <Row key={perm} className="flex items-center justify-between gap-3">
                      <span className="mono min-w-0 break-all text-[13px]">{perm}</span>
                      <Button size="sm" variant="ghost" disabled={busy} onClick={() => removePermission(perm)} aria-label={`Remove ${perm}`}>
                        Remove
                      </Button>
                    </Row>
                  ))}
                </Rows>
              </div>
            )}
          </div>
        </Instrument>

        <Instrument label="NOTES">
          <div className="flex flex-col gap-5">
            <form onSubmit={addNote} className="flex gap-2">
              <input
                aria-label="New note"
                value={newNote}
                onChange={(e) => setNewNote(e.target.value)}
                placeholder="Add a private admin note…"
                className="field field--sm min-w-0 flex-1"
              />
              <Button type="submit" size="sm" disabled={busy}>
                Add
              </Button>
            </form>
            {notes.length === 0 ? (
              <p className="text-[14px] text-ink-2">No notes yet.</p>
            ) : (
              <div className="max-h-48 overflow-y-auto">
                <Rows>
                  {notes.map((n) => (
                    <Row key={n.id} className="flex items-start justify-between gap-3">
                      <div className="min-w-0">
                        <p className="break-words text-[14px]">{n.text}</p>
                        <p className="readout mt-0.5 text-ink-2">BY {n.authorName}</p>
                      </div>
                      <Button size="sm" variant="ghost" disabled={busy} onClick={() => doRemoveNote(n.id)} aria-label="Remove note">
                        Remove
                      </Button>
                    </Row>
                  ))}
                </Rows>
              </div>
            )}
          </div>
        </Instrument>

        <Panel title="Inventory" meta={`${inventorySlots.length} STACKS`} flush>
          {inventory?.error && <Notice tone="note">{inventory.error}</Notice>}
          {!inventory?.error && inventorySlots.length === 0 && (
            <EmptyState code="EMPTY" title="No items, or inventory data isn't available for this player." />
          )}
          {inventorySlots.length > 0 && (
            <div className="max-h-72 overflow-y-auto">
              <Rows>
                {inventorySlots.map((item, i) => (
                  <Row key={i} className="flex items-center justify-between gap-3">
                    <Callsign className="min-w-0 truncate">{item.displayName ?? item.id}</Callsign>
                    <span className="readout text-ink-2">×{item.count ?? 1}</span>
                  </Row>
                ))}
              </Rows>
            </div>
          )}
        </Panel>

        <Panel title="Moderation history" meta={`${historyCount} RECORDS`} flush>
          {historyCount === 0 ? (
            <EmptyState code="CLEAR" title="No moderation history on file." />
          ) : (
            <div className="max-h-96 overflow-y-auto">
              <Rows>
                {bans.map((b) => (
                  <Row key={b.id} status={b.active ? 'banned' : 'expired'} className="flex items-center justify-between gap-3">
                    <div className="flex min-w-0 flex-wrap items-center gap-x-3 gap-y-1 text-[14px]">
                      <Phase status={b.active ? 'banned' : 'expired'} compact code="BAN" label={b.active ? 'Banned' : 'Ban (lifted)'} />
                      <span className="min-w-0 break-words">{b.reason}</span>
                      <span className="readout text-ink-2">BY {b.bannedBy}</span>
                    </div>
                    {b.active && (
                      <Button size="sm" variant="ok" disabled={busy} onClick={() => doUnban(b.playerId)}>
                        Unban
                      </Button>
                    )}
                  </Row>
                ))}
                {mutes.map((m) => (
                  <Row key={m.id} status={m.active ? 'muted' : 'expired'} className="flex flex-wrap items-center gap-x-3 gap-y-1 text-[14px]">
                    <Phase status={m.active ? 'muted' : 'expired'} compact code="MUT" label={m.active ? 'Muted' : 'Mute (lifted)'} />
                    {m.reason && <span className="min-w-0 break-words">{m.reason}</span>}
                    <span className="readout text-ink-2">BY {m.mutedBy}</span>
                  </Row>
                ))}
                {kicks.map((k) => (
                  <Row key={k.id} status="kicked" className="flex flex-wrap items-center gap-x-3 gap-y-1 text-[14px]">
                    <Phase status="kicked" compact />
                    <span className="min-w-0 break-words">{k.reason}</span>
                    <span className="readout text-ink-2">BY {k.kickedBy}</span>
                  </Row>
                ))}
                {warns.map((w) => (
                  <Row key={w.id} status="warned" className="flex items-center justify-between gap-3">
                    <div className="flex min-w-0 flex-wrap items-center gap-x-3 gap-y-1 text-[14px]">
                      <Phase status="warned" compact />
                      <span className="min-w-0 break-words">{w.reason}</span>
                      <span className="readout text-ink-2">BY {w.warnedBy}</span>
                    </div>
                    <Button size="sm" variant="ghost" disabled={busy} onClick={() => doRemoveWarn(w.id)}>
                      Remove
                    </Button>
                  </Row>
                ))}
              </Rows>
            </div>
          )}
        </Panel>

        <Panel title="Reports" meta={`${reports.length} FILED`} flush className="lg:col-span-2">
          {reports.length === 0 ? (
            <EmptyState code="NO REPORTS" title="No reports filed against this player." />
          ) : (
            <div className="max-h-96 overflow-y-auto">
              <Rows>
                {reports.map((rep) => (
                  <Row key={rep.id} status={rep.status.toLowerCase()} className="gap-1">
                    <div className="flex flex-wrap items-center justify-between gap-2">
                      <Callsign>{rep.reporterName}</Callsign>
                      <Phase status={rep.status} />
                    </div>
                    <p className="break-words text-[14px] text-ink-2">{rep.reason}</p>
                    <p className="readout text-ink-2">{new Date(rep.timestamp).toLocaleString()}</p>
                  </Row>
                ))}
              </Rows>
            </div>
          )}
        </Panel>
      </div>
    </section>
  );
}
