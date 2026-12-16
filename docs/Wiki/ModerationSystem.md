# Moderation System

> **Version:** 1.0.7 · **Config:** `config.json` → `moderation` / `storage` sections

---

## Overview

Comprehensive player moderation: ban, temp-ban, IP ban, kick, mute (with IP mutes), jail (timed), freeze, vanish, warnings, staff notes, and player reports. Everything has persistent storage, full history/audit trails, permission integration, and event enforcement.

Bans, mutes, kicks, warnings, notes, and reports are backed by a single canonical store per feature (see [Storage Backend](#data-files--storage-backend) below). There is exactly one code path that enforces each punishment, and the [Web Dashboard](WebDashboard)'s moderation API reads and writes through the same managers, so in-game commands and dashboard actions always agree.

---

## Bans

### Commands

| Command | Syntax | Permission | Description |
|---|---|---|---|
| `/ban` | `/ban <player> [reason]` | `neoessentials.moderation.ban` | Permanently ban a player |
| `/tempban` | `/tempban <player> <duration> [reason]` | `neoessentials.moderation.tempban` | Temporarily ban (e.g. `30m`, `2h`, `1d`) |
| `/unban` | `/unban <player>` | `neoessentials.moderation.unban` | Unban a player |
| `/banip` | `/banip <ip> [reason]` | `neoessentials.moderation.banip` | Ban an IP address (takes the IP directly, not a player name) |
| `/tempbanip` | `/tempbanip <ip> <duration> [reason]` | `neoessentials.moderation.tempbanip` | Temporarily ban an IP |
| `/unbanip` | `/unbanip <ip>` | `neoessentials.moderation.unbanip` | Unban an IP |
| `/banlist` | `/banlist [players\|ips]` | `neoessentials.moderation.banlist` | View active bans (defaults to `players`) |

**Duration format:** `30s` · `5m` · `2h` · `1d` · `1w`

### History & Audit Trail

Every ban (player and IP) is stored with a unique ID, an `active` flag, optional `evidence`, and, once lifted, who unbanned it and when (`unbannedBy` / `unbannedAt`). Expired temp-bans are archived the same way (auto-marked inactive, with no "unbanned by" staff member). Unbanning and re-banning a player never destroys their prior ban records. They remain queryable as history via the dashboard's `/api/moderation/bans/{uuid}` and `/api/moderation/ipbans` routes (see [Web Dashboard](WebDashboard)).

### Moderation History

| Command | Syntax | Permission | Description |
|---|---|---|---|
| `/modhistory` | `/modhistory <player>` | `neoessentials.moderation.history` | View a player's full moderation history (bans, mutes, kicks, and warns) in one summary |
| `/history` | alias for `/modhistory` | same | Alias |

---

## Kicks

| Command | Syntax | Permission | Description |
|---|---|---|---|
| `/kick` | `/kick <player> [reason]` | `neoessentials.moderation.kick` | Kick a player |
| `/kickall` | `/kickall [reason]` | `neoessentials.moderation.kickall` | Kick all players |

Every kick (including dashboard-initiated kicks) is recorded with a timestamp, reason, and issuing staff member. It's queryable as history via the dashboard's `/api/moderation/kicks` / `/api/moderation/kicks/{name}` routes. There is no in-game command to view kick history.

---

## Mutes

| Command | Syntax | Permission | Description |
|---|---|---|---|
| `/mute` | `/mute <player> [reason]` | `neoessentials.chat.mute` | Mute a player (indefinite) |
| `/silence` | alias for `/mute` | same | Alias |
| `/unmute` | `/unmute <player>` | `neoessentials.chat.mute` | Unmute a player |
| `/mutelist` | `/mutelist` | `neoessentials.chat.mute` | List muted players |

A muted player can't chat or send private messages (`/msg`, `/reply`). Chat messages that start with a command listed in `chat.muteCommands` are blocked too. `/mail` **is** blocked by a mute in the current code (see `MailCommand.sendMail()`'s mute check), so a muted player cannot send mail, consistent with every other messaging command.

The mute system is implemented in the **chat** module (`com.zerog.neoessentials.chat`), not the moderation module. All three commands share the single `neoessentials.chat.mute` permission (there's no separate exempt/list/unmute node), plus `neoessentials.chat.mute.exempt` to make a player un-mutable.

> ⚠️ Unlike every other moderation command, `/mute`/`/unmute`/`/mutelist` have **no root
> permission gate at registration**. `neoessentials.chat.mute` is only checked deep inside the
> command body, not at the point Brigadier registers the command. This means all three are
> visible to every player in `/help` and can be *attempted* by anyone, though the body-level
> check should still reject an unauthorized caller. Worth verifying directly if you rely on
> this restriction, rather than assuming registration-time enforcement like most other commands.

Like bans, every mute tracks reason, issuing staff member, an `active` flag, and, once lifted, `unmutedBy` / `unmutedAt`, with full history preserved. **IP mutes** are also supported (mute an IP directly rather than a player name). They're currently exposed via the dashboard's `/api/moderation/ipmute` / `/api/moderation/ipmutes` routes rather than an in-game command.

---

## Jail

Jail teleports the player to a set jail location and blocks movement, interaction, combat, and block changes until released.

### Commands

| Command | Syntax | Permission | Description |
|---|---|---|---|
| `/jail` | `/jail <player> <jail> [reason]` | `neoessentials.moderation.jail` | Jail a player indefinitely |
| `/jailfor` | `/jailfor <player> <jail> <duration> [reason]` | `neoessentials.moderation.jail` | Jail for a set duration (same permission as `/jail`) |
| `/unjail` | `/unjail <player>` | `neoessentials.moderation.unjail` | Release a player from jail |
| `/setjail` | `/setjail <name>` (auto-detect shape) · `/setjail <name> sphere <radius>` · `/setjail <name> cuboid` | `neoessentials.moderation.setjail` | Create a jail location. See [Jail Region Shapes](#jail-region-shapes) below |
| `/deljail` | `/deljail <name>` | `neoessentials.moderation.setjail` | Delete a jail location (same permission as `/setjail`) |
| `/jailwand` | `/jailwand` | `neoessentials.jail.wand` | Give yourself the jail-region selection wand |
| `/jaillist` | `/jaillist` | `neoessentials.moderation.jaillist` | List all jail locations |
| `/jailinfo` | `/jailinfo [name]` | `neoessentials.moderation.jailinfo` | Show info for one jail, or all jails if no name given |
| `/jails` | alias for `/jaillist` | same | Alias |
| `/togglejail` | `/togglejail <player>` | `neoessentials.moderation.jail` | Toggle jail on/off for a player |

### Jail Region Shapes

A jail location can be either a **sphere** (radius around a point) or a **cuboid** (two-corner box):

- `/setjail <name>` auto-detects. It uses a wand or WorldEdit cuboid selection if one is active, otherwise it falls back to a sphere at your current position using `moderation.jailSettings.defaultSphereRadius`.
- `/setjail <name> sphere <radius>` makes an explicit sphere at your current position.
- `/setjail <name> cuboid` makes a cuboid from the current wand/WorldEdit selection.
- `/jailwand` gives an item (configurable via `moderation.jailSettings.wandItem`). Right-click sets corner 1, left-click sets corner 2, then run `/setjail <name> cuboid`.
  - Set `moderation.jailSettings.wandEnabled` to `false` to turn the wand off, so the item behaves normally again. A blank `wandItem`, `"none"`, or disabling the `jailwand` command does the same.

### Jail Enforcement

While jailed, the following are blocked:
- Movement outside the jail region. The player is pushed back inside.
- Teleports. A jailed player who is teleported is sent back to the jail.
- Breaking/placing blocks (unless `neoessentials.jail.allow-break` / `neoessentials.jail.allow-place` is granted)
- Interactions (unless `neoessentials.jail.allow-interact` is granted)
- Attacking entities (unless `neoessentials.jail.allow-attack` is granted)

The `allow-*` nodes all default to `false`.

Separately, `moderation.jailSettings.preventJailEscape` (default `true`) makes the teleport commands
`/spawn`, `/home`, `/warp` and `/pwarp` refuse to run while the player is jailed.

Timed jails auto-release when the duration expires. The check runs about once a second and on login.

### Jail Escalation

Repeat offenders are escalated automatically. The count is tracked per player.

- At `maxJailsBeforeTempBan` (default `3`) jailings, the player gets a temp-ban lasting
  `tempBanDurationMinutes` (default `1440`, i.e. 24 hours).
- At `maxJailsBeforePermBan` (default `6`) jailings, the player is permanently banned.
- `maxJailsBeforePermBan` must stay higher than `maxJailsBeforeTempBan`. The permanent-ban check
  runs first, so if the two are set equal or reversed the temp-ban tier never triggers.

---

## Freeze

| Command | Syntax | Permission | Description |
|---|---|---|---|
| `/freeze` | `/freeze <player> [reason]` | `neoessentials.moderation.freeze` | Freeze a player in place |
| `/unfreeze` | `/unfreeze <player>` | `neoessentials.moderation.unfreeze` | Unfreeze a player |
| `/freezeall` | `/freezeall` | `neoessentials.moderation.freezeall` | Freeze all online players |
| `/unfreezeall` | `/unfreezeall` | `neoessentials.moderation.unfreezeall` | Unfreeze all players |
| `/freezelist` | `/freezelist` | `neoessentials.moderation.freezelist` | List frozen players |

---

## Vanish

| Command | Syntax | Permission | Description |
|---|---|---|---|
| `/vanish` | `/vanish [player]` | `neoessentials.moderation.vanish` (self) + `neoessentials.moderation.vanish.others` (targeting another player) | Toggle vanish for yourself or another |
| `/v` | alias | same | Alias |
| `/unvanish` | `/unvanish [player]` | same as above | Force-disable vanish |
| `/vanishlist` | `/vanishlist` | `neoessentials.moderation.vanishlist` | List vanished players |

Broadcasting vanish toggles to staff/everyone and console logging are all config-driven (`moderation.vanishSettings.broadcastToStaffVanish`, etc., see below).

---

## Warnings

| Command | Syntax | Permission | Description |
|---|---|---|---|
| `/warn` | `/warn <player> [reason]` | `neoessentials.moderation.warn` | Issue a warning to a player |
| `/warnings` | `/warnings <player>` | `neoessentials.moderation.warnings` | View a player's warnings and total count. Shows the first 5, then how many more there are |
| `/clearwarnings` | `/clearwarnings <player>` | `neoessentials.moderation.warn` | Clear all warnings for a player |
| `/removewarn` | `/removewarn <player> <warnId>` | `neoessentials.moderation.warn` | Remove a single warning by its ID (accepts the short 8-char ID prefix) |

Warnings persist for offline players and are shown with a truncated ID, timestamp, reason, and issuing staff member.

---

## Staff Notes

Freeform notes staff can leave on a player's record, for context that isn't a punishment (e.g. "watch this player, borderline behavior last week").

| Command | Syntax | Permission | Description |
|---|---|---|---|
| `/note` | `/note <player> <text>` | `neoessentials.moderation.note` | Add a note to a player's record |
| `/notes` | `/notes <player>` | `neoessentials.moderation.notes` | View a player's notes. Shows the first 5 with a count of the rest |
| `/removenote` | `/removenote <player> <noteId>` | `neoessentials.moderation.note` | Remove a note by ID (accepts the short 8-char prefix) |

Notes persist for offline players and record author, timestamp, and text. They're also available via the dashboard's `/api/moderation/notes/{name}` and `/api/moderation/note` routes.

---

## Player Reports

Lets players flag misbehavior even while no staff are online. Reports persist and show up in the review queue whenever staff next check.

| Command | Syntax | Permission | Description |
|---|---|---|---|
| `/report` | `/report <player> <reason>` | `neoessentials.moderation.report` | Report a player (default: **granted to everyone**) |
| `/reports` | `/reports` | `neoessentials.moderation.reports` | Staff: view the pending review queue. Shows the first 8 and a count of the rest |
| `/reviewreport` | `/reviewreport <id> <accept\|dismiss> [notes]` | `neoessentials.moderation.reports` | Staff: resolve a report, optionally with review notes |

Submitting a report also immediately notifies any online staff with `neoessentials.moderation.reports`, in addition to persisting for later review. Reports track reporter, target, reason, timestamp, and status (`PENDING` / `REVIEWED` / `DISMISSED`) plus who reviewed it and when. They're also available via the dashboard's `/api/moderation/reports`, `/api/moderation/reports/all`, `/api/moderation/reports/{id}`, and `/api/moderation/reports/{id}/review` routes.

---

## Data Files & Storage Backend

Bans, mutes (including IP mutes), kicks, warnings, notes, and reports are persisted through a pluggable **DataStore** abstraction rather than bespoke JSON files. It's configured under `config.json` → `storage`:

```json
"storage": {
  "type": "json",
  "autoMigrate": true,
  "mysql": { "host": "localhost", "port": 3306, "database": "neoessentials", "username": "neoessentials", "password": "", "useSSL": false, "poolSize": 10 }
}
```

| Key | Default | Description |
|---|---|---|
| `type` | `"json"` | Backend to use: `json`, `yaml`, or `mysql`. Restart required after changing it |
| `autoMigrate` | `true` | On first boot with an empty store, import each manager's existing legacy JSON data automatically |
| `mysql.*` | `host` `"localhost"`, `useSSL` `false`, `poolSize` `10` | Connection details for a shared MySQL database. Point every server in a network at the same database to share bans/mutes/etc. in real time |

Each punishment type is one **collection** (a schema-less table of JSON documents keyed by ID):

| Collection | Contents |
|---|---|
| `player_bans` | Player bans, active and historical, with unban audit trail |
| `ip_bans` | IP bans, active and historical, with unban audit trail |
| `mutes` | Player mutes, active and historical, with unmute audit trail |
| `ip_mutes` | IP mutes, active and historical |
| `kicks` | Kick history |
| `warns` | Warnings |
| `notes` | Staff notes |
| `reports` | Player reports |
| `jails` / `jail_locations` | Active jail state / named jail locations |
| `freezes` / `vanishes` | Frozen player state / vanish state |

With the default `json` backend, each collection is a file at `neoessentials/store/<collection>.json`. With `mysql`, all collections live as tables in the configured database. The `yaml` backend stores the same collections in YAML files.

> As of this release, `storage.type` covers the **entire mod**, not just moderation. Economy, homes/warps/spawn, kits, chat (AFK/ignore/chat-format), holograms, shops, permissions (including group inheritance), the dashboard's own accounts, and the Auction House are all backed by the same DataStore system now. See [Storage Backend](Storage) for the complete collection list and per-system breakdown.

---

## Config (`config.json` → `moderation`)

Settings are nested under per-feature sub-objects, not flat keys directly under `moderation`. Defaults below are the values in the shipped `config.json`.

### `moderation.banSettings`

| Key | Default | Description |
|---|---|---|
| `enablePermanentBans` | `true` | Enable/disable permanent (non-timed) bans |
| `enableTempBans` | `true` | Enable/disable temp bans |
| `enableIPBans` | `true` | Enable/disable IP bans |
| `maxBanReason` | `500` | Max reason length |
| `defaultBanReason` | `"Banned by an operator"` | Reason used when none is given |
| `autoExpireTempBans` | `true` | Automatically lift temp bans when they expire |
| `checkExpiredBansInterval` | `300` | How often (seconds) to check for expired temp bans. `0` disables the check |
| `logBanActions` | `true` | Log ban / unban details to console |
| `broadcastBans` | `false` | Announce bans to all players |
| `banMessageFormat` | *(see config)* | Disconnect screen for permanent bans. Placeholders include `{reason}`, `{bannedBy}`, `{duration}` |
| `tempBanMessageFormat` | *(see config)* | Disconnect screen for temp bans. Placeholders include `{reason}`, `{bannedBy}`, `{expiry}` |
| `ipBanMessageFormat` | *(see config)* | Disconnect screen for IP bans. Placeholders include `{reason}`, `{bannedBy}` |

### `moderation.kickSettings`

| Key | Default | Description |
|---|---|---|
| `enableKickSystem` | `true` | Enable/disable the kick system |
| `broadcastKicks` | `false` | Announce kicks to all players |
| `logKickActions` | `true` | Log kick details to console |
| `notifyStaffOnKick` | `true` | Notify staff (players with `neoessentials.moderation.notifications`) on kick, independent of `broadcastKicks` |
| `kickMessage` | `"You have been kicked from the server.\nReason: {reason}\nKicked by: {kicker}"` | Default kick screen message |
| `kickAllMessage` | `"Server maintenance in progress. Please reconnect in a few minutes."` | `/kickall` screen message |
| `defaultKickReason` | `"Kicked by an operator"` | Reason used when none is given |
| `maxKickReason` | `500` | Max reason length |

### `moderation.freezeSettings`

| Key | Default | Description |
|---|---|---|
| `enableFreezeSystem` | `true` | Enable/disable the freeze system |
| `defaultFreezeReason` | `"Frozen by an operator"` | Reason used when none is given |
| `maxFreezeReason` | `500` | Max reason length |
| `freezeMessage` | *(see config)* | Message sent to the frozen player. Placeholders: `{freezer}`, `{reason}` |
| `unfreezeMessage` | `"You have been unfrozen by {unfreezer}"` | Message sent to the unfrozen player. Placeholder: `{unfreezer}` |
| `freezeReminder` | `"You are currently frozen. Contact staff if you need assistance."` | Periodic reminder message shown while frozen |
| `freezeReminderInterval` | `30` | Seconds between freeze reminders. `0` disables them |
| `preventCommands` | `true` | Block command use while frozen |
| `allowedCommands` | `["help", "rules", "appeal"]` | Commands still allowed while frozen |
| `freezeOnLogin` | `true` | Re-apply freeze if a frozen player logs back in |
| `logFreezeActions` | `true` | Log freeze/unfreeze to console |

### `moderation.vanishSettings`

| Key | Default | Description |
|---|---|---|
| `enableVanishSystem` | `true` | Enable/disable the vanish system |
| `preventInteraction` | `true` | Block interactions while vanished |
| `broadcastToStaffVanish` | `false` | Announce vanish toggles to staff |
| `BroadcastToAllVanish` | `false` | Announce vanish toggles to all players as a fake join/quit message (note the config's mixed-case key) |
| `hideFromTabList` | `true` | Hide vanished players from the tab list |
| `vanishOnJoin` | `false` | Auto-vanish a player when they join. Used for staff |
| `logVanishActions` | `true` | Log vanish/unvanish to console |

### `moderation.jailSettings`

| Key | Default | Description |
|---|---|---|
| `enableJailSystem` | `true` | Enable/disable the jail system |
| `requireJailLocation` | `true` | Require a jail location to be set before jailing players |
| `jailTeleportOnLogin` | `true` | Teleport jailed players back to jail when they reconnect |
| `maxJailReason` | `500` | Max reason length |
| `defaultJailReason` | `"Jailed by an operator"` | Reason used for `/jail` when none is given |
| `jailMessageFormat` | `"You have been jailed.\nReason: {reason}\nJailed by: {jailedBy}\nJail: {jail}"` | Message template shown to the jailed player |
| `preventJailEscape` | `true` | Make `/spawn`, `/home`, `/warp` and `/pwarp` refuse to run while jailed |
| `logJailActions` | `true` | Log jail/unjail to console |
| `wandItem` | `"minecraft:stick"` | Item ID used as the jail-region selection wand (given by `/jailwand`) |
| `defaultSphereRadius` | `10.0` | Radius used by `/setjail <name>` auto-detect and `/setjail <name> sphere` when no explicit radius is given |
| `maxJailsBeforeTempBan` | `3` | Number of jailings before an automatic temp-ban |
| `maxJailsBeforePermBan` | `6` | Number of jailings before an automatic permanent ban. Must be higher than `maxJailsBeforeTempBan` |
| `tempBanDurationMinutes` | `1440` | Length of the automatic temp-ban, in minutes |

### `moderation.generalSettings`

| Key | Default | Description |
|---|---|---|
| `staffNotificationPermission` | `"neoessentials.moderation.notify"` | Permission node the config exposes for staff notifications. Note that the kick, ban, freeze, jail and vanish notices check `neoessentials.moderation.notifications` directly in code |

---

## Notes & Reports Permissions

| Node | Default | Description |
|---|---|---|
| `neoessentials.moderation.note` | 🔒 | Add/remove staff notes (`/note`, `/removenote`) |
| `neoessentials.moderation.notes` | 🔒 | View a player's staff notes (`/notes`) |
| `neoessentials.moderation.report` | ✅ granted | Submit a player report (`/report`) |
| `neoessentials.moderation.reports` | 🔒 | View and review the report queue (`/reports`, `/reviewreport`) |

---

*Back to [Wiki Home](Home)*
