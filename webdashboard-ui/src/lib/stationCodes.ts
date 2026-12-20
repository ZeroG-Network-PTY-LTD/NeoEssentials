/**
 * Ground Station display layer for Minecraft data: 3-letter mono codes, plain labels and tone
 * helpers. Display only: API values, types and request payloads stay exactly as they are; call
 * these when rendering.
 */

/** Rail / kicker code for each dashboard route. */
export const NAV_CODES: Record<string, string> = {
  '/': 'OVR',
  '/players': 'PLR',
  '/economy': 'ECO',
  '/warps': 'WRP',
  '/kits': 'KIT',
  '/holograms': 'HOL',
  '/discord': 'DSC',
  '/permissions': 'PRM',
  '/backups': 'BAK',
  '/commands': 'CMD',
  '/logs': 'LOG',
  '/report': 'RPT',
  '/reports': 'RVW',
  '/ip-bans': 'IPB',
  '/jails': 'JAL',
  '/users': 'USR',
  '/lookup': 'LKP',
  '/settings': 'SET',
  '/login': 'AUTH',
  '/login/link': 'AUTH',
};
export const navCode = (pathname: string): string | undefined => NAV_CODES[pathname];

/**
 * Every data-status key theme.css knows (lowercase). Pass API values through statusKey() first:
 * "PENDING" -> "pending", "ADMIN" -> "admin".
 */
export const STATUS_CODE: Record<string, string> = {
  online: 'ONL',
  offline: 'OFF',
  pending: 'PND',
  reviewed: 'REV',
  dismissed: 'DSM',
  banned: 'BAN',
  muted: 'MUT',
  jailed: 'JAL',
  frozen: 'FRZ',
  vanished: 'VAN',
  warned: 'WRN',
  kicked: 'KCK',
  join: 'JON',
  leave: 'LVE',
  command: 'CMD',
  chat: 'CHT',
  admin: 'ADM',
  operator: 'OPR',
  moderator: 'MOD',
  viewer: 'VWR',
  custom: 'CST',
  enabled: 'ENA',
  disabled: 'DIS',
  expired: 'EXP',
  linked: 'LNK',
  unlinked: 'UNL',
  visible: 'VIS',
  hidden: 'HID',
};

export const STATUS_LABEL: Record<string, string> = {
  online: 'Online',
  offline: 'Offline',
  pending: 'Pending',
  reviewed: 'Reviewed',
  dismissed: 'Dismissed',
  banned: 'Banned',
  muted: 'Muted',
  jailed: 'Jailed',
  frozen: 'Frozen',
  vanished: 'Vanished',
  warned: 'Warned',
  kicked: 'Kicked',
  join: 'Joined',
  leave: 'Left',
  command: 'Command',
  chat: 'Chat',
  admin: 'Admin',
  operator: 'Operator',
  moderator: 'Moderator',
  viewer: 'Viewer',
  custom: 'Custom',
  enabled: 'Enabled',
  disabled: 'Disabled',
  expired: 'Expired',
  linked: 'Linked',
  unlinked: 'Not linked',
  visible: 'Visible',
  hidden: 'Hidden',
};

/** States whose lamp is a check glyph instead of a square (a finished, good outcome). */
export const CHECK_STATES = new Set(['reviewed']);

export const statusKey = (s: string): string => s.trim().toLowerCase().replace(/[\s-]+/g, '_');
export const statusCode = (s: string): string => STATUS_CODE[statusKey(s)] ?? statusKey(s).slice(0, 3).toUpperCase();
export const statusLabel = (s: string): string => STATUS_LABEL[statusKey(s)] ?? s;

/** Gamemode -> mono code. Matches mcApi's Gamemode union ('survival' | 'creative' | ...). */
export const GAMEMODE_CODE: Record<string, string> = {
  survival: 'SRV',
  creative: 'CRE',
  adventure: 'ADV',
  spectator: 'SPC',
};
export const GAMEMODE_LABEL: Record<string, string> = {
  survival: 'Survival',
  creative: 'Creative',
  adventure: 'Adventure',
  spectator: 'Spectator',
};
export const gamemodeCode = (gm: string): string => GAMEMODE_CODE[gm.toLowerCase()] ?? gm.slice(0, 3).toUpperCase();
export const gamemodeLabel = (gm: string): string => GAMEMODE_LABEL[gm.toLowerCase()] ?? gm;

/** Dimension id ("minecraft:the_nether") -> mono code ("NTH"). */
const DIMENSION_CODE: Record<string, string> = { overworld: 'OVW', the_nether: 'NTH', nether: 'NTH', the_end: 'END', end: 'END' };
export function dimensionCode(dim: string | null | undefined): string {
  if (!dim) return '···';
  const id = dim.includes(':') ? dim.slice(dim.indexOf(':') + 1) : dim;
  return DIMENSION_CODE[id.toLowerCase()] ?? id.replace(/^the_/i, '').slice(0, 3).toUpperCase();
}

export type LampTone = 'ok' | 'warn' | 'down' | 'off';

/** TPS health: 19+ is nominal, 15+ is lagging, below that the server is struggling. */
export function tpsTone(tps: number | null | undefined): LampTone {
  if (tps == null || Number.isNaN(tps)) return 'off';
  return tps >= 19 ? 'ok' : tps >= 15 ? 'warn' : 'down';
}
export const TONE_WORD: Record<LampTone, string> = { ok: 'OK', warn: 'LAG', down: 'LOW', off: 'N/A' };

/** Player ping health in ms. */
export function pingTone(ms: number | null | undefined): LampTone {
  if (ms == null || Number.isNaN(ms) || ms < 0) return 'off';
  return ms < 100 ? 'ok' : ms < 250 ? 'warn' : 'down';
}

/** Block coordinate: floor, never truncate (-0.4 is block -1, not 0). */
export const blockCoord = (n: number): number => Math.floor(n);

/** "069a79f4-44e9-4726-a5be-fca90e38aaf5" -> "069a79f4". */
export const shortUuid = (uuid: string): string => uuid.replace(/-/g, '').slice(0, 8);
