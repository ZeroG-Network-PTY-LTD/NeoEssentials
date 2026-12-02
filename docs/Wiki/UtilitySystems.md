# Utility Systems

> **Version:** 1.0.8 · Last checked against the source 2026-11-29

---

## Table of Contents

1. [Player Info Commands](#player-info-commands)
2. [Nicknames](#nicknames)
3. [MOTD System](#motd-system)
4. [Rules System](#rules-system)
5. [Helpop](#helpop)
6. [Suicide](#suicide)
7. [Depth](#depth)
8. [Player State Commands](#player-state-commands)
9. [Per-Player Time & Weather](#per-player-time--weather)
10. [Server Admin Commands](#server-admin-commands)
11. [World Interaction](#world-interaction)
12. [Fun Commands](#fun-commands)
13. [Mail](#mail)

---

## Overview

Miscellaneous quality-of-life commands covering player info, server admin tools, world/environment manipulation, fun commands, and player state management.

---

## Player Info Commands

| Command | Aliases | Permission | Description |
|---|---|---|---|
| `/seen <player>` | none | `neoessentials.seen` | Show online/offline status with location or last-seen time |
| `/near [radius]` | `/nearby` | `neoessentials.near` | List nearby players and their distance (default 100 blocks, max 500) |
| `/ping [player]` | none | `neoessentials.ping` | Show own latency (colour-coded). Checking others requires `neoessentials.ping.others` |
| `/playtime [player]` | none | `neoessentials.playtime` | Show total play time in h/m/s. Others requires `neoessentials.playtime.others` |
| `/whois <player>` | none | `neoessentials.whois` | Show UUID, dimension, coords, gamemode, ping, health, food. Detailed view requires `neoessentials.whois.detailed` |
| `/realname <nick>` | none | `neoessentials.realname` | Look up real username from nickname |
| `/list` | `/who`, `/online` | `neoessentials.list` | List online players with count |
| `/motd` | none | `neoessentials.motd` | Display the active server MOTD |

> **Permissions note:** `neoessentials.whois` is an **admin-only** node (`default: false`). Use `neoessentials.whois.detailed` for detailed diagnostics (IPs, internal flags). `neoessentials.ping.others` is granted to all players by default.

---

## Nicknames

### Commands

| Command | Permission | Description |
|---|---|---|
| `/nick` | `neoessentials.nick` | Show your current nickname |
| `/nick <name>` | `neoessentials.nick` | Set your nickname |
| `/nick reset` | `neoessentials.nick` | Remove your nickname |
| `/nick off` | `neoessentials.nick` | Alias for `/nick reset` |
| `/nickname <name>` | `neoessentials.nick` | Full alias that redirects to `/nick` |
| `/setnick <player> <name>` | `neoessentials.nick.others` | Set another player's nickname (admin) |
| `/setnick <player> reset` | `neoessentials.nick.others` | Remove another player's nickname (admin) |

### Permission nodes

| Node | Default | Description |
|---|---|---|
| `neoessentials.nick` | `true` | Set / clear own nickname |
| `neoessentials.nick.color` | `false` | Use `&`-colour codes in nickname |
| `neoessentials.nick.others` | `false` | Set / clear another player's nickname |

### Nickname rules

- **Length:** 3 to 16 visible characters (colour codes are not counted).
- **Characters:** `a-z A-Z 0-9 _ & # §` only, plus colour markup.
- **Uniqueness:** case-insensitive. Two players cannot share the same plain-text nick.
- **Colour codes:** `&0-9`, `&a-f`, `&k-r`, and hex `&#RRGGBB` are supported when the player has `neoessentials.nick.color`.

### Storage

Nicknames are persisted in `config/neoessentials/nickname_data.json` (UUID → raw nick string with `&` codes). They are loaded on server start and re-applied to all online players.

---

## MOTD System

The MOTD (Message of the Day) system supports **multiple named profiles**, **auto-rotation**, and **web-dashboard management**.

### Commands

| Command | Permission | Description |
|---|---|---|
| `/motd` | `neoessentials.motd` | Show the active MOTD |
| `/motd set <message>` | `neoessentials.motd.set` | Set the active profile's MOTD text |
| `/motd clear` | `neoessentials.motd.set` | Clear the active profile's MOTD |
| `/motd reload` | `neoessentials.motd.reload` | Reload all profiles from disk |
| `/motd broadcast` | `neoessentials.motd.broadcast` | Broadcast active MOTD to all online players |
| `/motd profile list` | `neoessentials.motd.profile` | List all profiles and the active one |
| `/motd profile create <name> <message>` | `neoessentials.motd.profile` | Create or overwrite a named profile |
| `/motd profile delete <name>` | `neoessentials.motd.profile` | Delete a profile (at least one must remain) |
| `/motd profile switch <name>` | `neoessentials.motd.profile` | Switch the active profile |
| `/motd profile info [name]` | `neoessentials.motd.profile` | Show details for a profile (defaults to active) |
| `/motd rotation enable <minutes>` | `neoessentials.motd.rotation` | Enable auto-rotation every N minutes |
| `/motd rotation disable` | `neoessentials.motd.rotation` | Disable auto-rotation |
| `/motd rotation next` | `neoessentials.motd.rotation` | Rotate to the next profile immediately |

### Color codes

Use `&` color codes in MOTD messages (e.g. `&aGreen text &cRed text`). They are converted to `§` automatically.

### Profiles

Profiles are persisted through the pluggable **DataStore** backend (JSON by default, see
[Storage Backend](Storage)), across two collections:

- `motd_profiles`: one record per profile, keyed by profile name, holding `motd`/`author`/`timestamp`
- `motd_meta`: a single `"settings"` record holding `activeProfile`, `rotationEnabled`,
  `rotationIntervalMinutes`, and `rotationCurrentIndex`

> **Legacy file:** `config/neoessentials/motd_data.json` (both the multi-profile layout and
> the older single-MOTD-at-root layout) is only read once, automatically, to migrate its
> contents into the DataStore collections above the first time the profile collection is
> empty. It is never written to again afterward.

### Dashboard API

The dashboard exposes `/api/motd` for full profile management:

| Method | Path | Description |
|---|---|---|
| `GET` | `/api/motd` | Get all profiles + rotation settings |
| `GET` | `/api/motd/active` | Get the active profile only |
| `POST` | `/api/motd/profiles` | Create/update a profile `{name, motd, author?}` |
| `DELETE` | `/api/motd/profiles/{name}` | Delete a profile |
| `PUT` | `/api/motd/active` | Switch active profile `{name}` |
| `PUT` | `/api/motd/rotation` | Update rotation `{enabled, intervalMinutes}` |
| `POST` | `/api/motd/rotation/next` | Rotate to next profile immediately |
| `POST` | `/api/motd/broadcast` | Broadcast active MOTD to online players |

---

## Rules System

The Rules system stores server rules in `config/neoessentials/rules_data.json`.
Rules are **auto-generated with sensible defaults** on first startup if no file exists.

### Commands

| Command | Permission | Description |
|---|---|---|
| `/rules` | `neoessentials.rules` | Display rules (page 1) |
| `/rules <page>` | `neoessentials.rules` | Show a specific page |
| `/rules add <text>` | `neoessentials.rules.admin` | Append a new rule |
| `/rules remove <n>` | `neoessentials.rules.admin` | Remove rule number *n* |
| `/rules edit <n> <text>` | `neoessentials.rules.admin` | Replace rule number *n* |
| `/rules insert <n> <text>` | `neoessentials.rules.admin` | Insert rule before position *n* |
| `/rules clear` | `neoessentials.rules.admin` | Remove all rules |
| `/rules reload` | `neoessentials.rules.admin` | Reload rules from disk without a server restart |

Each rule is limited to **200 characters**. Longer text is rejected.

### Color codes

Use `&` color codes in rule text (e.g. `&cNo griefing`). They are converted to `§` automatically when displayed.

### Data file

Rules are stored in `config/neoessentials/rules_data.json`:

```json
{
  "rules": [
    "&6Be respectful to all players and staff members",
    "&cNo griefing, stealing, or destroying other players' builds",
    "&eNo spamming in chat or using excessive caps"
  ]
}
```

**Location:** `config/neoessentials/rules_data.json`
**Generated automatically:** Yes. Default rules are written on first start if the file is absent.
**Edit in-game:** Use `/rules add`, `/rules edit`, `/rules remove`.
**Edit on disk:** Modify `rules_data.json` directly, then run `/rules reload` in-game.

> **Legacy migration:** Servers upgrading from NeoEssentials <1.0.2.6 may have `rules.json`.
> NeoEssentials automatically detects and migrates it to `rules_data.json` on first load. No manual action is needed.

### Console feedback

NeoEssentials logs detailed guidance to the console when rules fail to load:

```
╔══════════════════════════════════════════════════════╗
║  RULES LOAD ERROR: rules_data.json is corrupt JSON  ║
║  File: config/neoessentials/rules_data.json         ║
║  Error: Unexpected character ...                    ║
║  Fix:  Delete the file and run /rules reload to     ║
║        regenerate defaults, then re-add your rules. ║
╚══════════════════════════════════════════════════════╝
```

If the file is simply missing, NeoEssentials creates it automatically and logs its absolute path along with quick-start edit instructions.

### Dashboard API

The dashboard exposes `/api/rules` for full rule management:

| Method | Path | Description |
|---|---|---|
| `GET` | `/api/rules` | List all rules with 1-based index |
| `POST` | `/api/rules` | Replace all rules `{"rules": ["...", ...]}` |
| `POST` | `/api/rules/add` | Append a rule `{"rule": "..."}` |
| `PUT` | `/api/rules/{n}` | Edit rule at position *n* `{"rule": "..."}` |
| `DELETE` | `/api/rules/{n}` | Delete rule at position *n* |
| `POST` | `/api/rules/reload` | Reload rules from disk |

All `/api/rules` endpoints require Bearer-token authentication (same as every other dashboard endpoint).

---

## Helpop

The `/helpop` command lets players send requests to online staff. Staff receive them if they have the `neoessentials.helpop.receive` permission.

### Commands

| Command | Aliases | Permission | Description |
|---|---|---|---|
| `/helpop <message>` | `/ac`, `/amsg` | `neoessentials.helpop` | Send a help request to all online staff |

### Permission nodes

| Node | Default | Description |
|---|---|---|
| `neoessentials.helpop` | `true` | Send a help request |
| `neoessentials.helpop.receive` | `false` | Receive help requests (staff) |

### Behaviour

- Messages are broadcast to all online players who have `neoessentials.helpop.receive`.
- The sender's name is prefixed in the staff notification (e.g. `[HelpOp] PlayerName: message`).

---

## Suicide

### Commands

| Command | Aliases | Permission | Description |
|---|---|---|---|
| `/suicide` | `/killme` | `neoessentials.suicide` | Kill yourself (requires confirmation) |
| `/suicide confirm` | `/killme confirm` | `neoessentials.suicide` | Confirm the suicide within 10 seconds |

### Behaviour

1. `/suicide` displays a confirmation prompt. Players have **10 seconds** to type `/suicide confirm`.
2. If the confirmation window expires, the prompt is silently cancelled.
3. After a successful suicide, a **30-second cooldown** prevents spamming.
4. `/suicide` is blocked in **Creative** and **Spectator** modes.
5. Death uses `DamageTypes.GENERIC_KILL` (does not count as PvP; no attacker credited).

> **Note:** `/kill` is the vanilla admin command (can target entities). NeoEssentials' `/suicide` is strictly self-only and is intentionally not aliased to `/kill`.

---

## Depth

Shows Y-coordinate information including depth below sea level and height above bedrock.

### Commands

| Command | Permission | Description |
|---|---|---|
| `/depth` | `neoessentials.depth` | Show own depth/elevation info |
| `/depth <player>` | `neoessentials.depth.others` | Show another player's depth info |

### Output

- Current Y level
- Depth below / height above sea level (Y=63)
- Height above bedrock (Y=-64)
- Layer description (e.g. *Deepslate Region*, *Nether*, *Diamond Level*)

---

## Player State Commands

| Command | Syntax | Permission | Description |
|---|---|---|---|
| `/fly` | `/fly [on\|off] [player]` | `neoessentials.fly` (+ `.others` for `[player]`) | Toggle flight |
| `/god` | `/god [on\|off] [player]` | `neoessentials.god` (+ `.others` for `[player]`) | Toggle god mode |
| `/heal` | `/heal [player]` | `neoessentials.heal` (+ `.others`) | Full health, hunger, and saturation |
| `/feed` | `/feed [player]` | `neoessentials.feed` (+ `.others`) | Full hunger and saturation |
| `/speed` | `/speed [walk\|fly] <0-10> [player]` | `neoessentials.speed` (+ `.others`) | Set walk or fly speed |
| `/ext` | `/ext [player]` | `neoessentials.ext` (+ `.others`) | Extinguish fire |
| `/extinguish` | `/extinguish [player]` | same | Alias |
| `/burn` | `/burn <player> [seconds]` | `neoessentials.burn` | Set fire ticks on a player |
| `/give` | `/give <player> <item> [amount]` | `neoessentials.give` (+ `.others` to target another player) | Give items to a player |
| `/more` | `/more [amount]` | `neoessentials.more` | Fill held stack to max |
| `/hat` | `/hat` | `neoessentials.hat` | Wear held item as helmet |
| `/exp` | `/exp [show\|set\|give] [amount] [player]` | `neoessentials.exp` (+ `.set` / `.give`, and `.others` variants) | Show, set, or give XP |
| `/xp` | `/xp ...` | same | Alias for `/exp` |
| `/gamemode` | `/gamemode <mode\|0-3> [player]` | `neoessentials.gamemode` (+ `.others`) | Change gamemode |
| `/gms`, `/gmc`, `/gma`, `/gmsp` | `/gms [player]` etc. | same | Gamemode shortcuts |

`/give` respects `items.item-spawn-blacklist` and the opt-in `items.permission-based-item-spawn`
mode (per-item `neoessentials.item.spawn.<namespace>.<item>` permission) the same way `/item`
does. See [Permission System](PermissionSystem#dynamic-nodes).

---

## Per-Player Time & Weather

| Command | Syntax | Permission | Description |
|---|---|---|---|
| `/ptime` | `/ptime [reset\|day\|noon\|night\|<ticks>] [player]` | `neoessentials.ptime` (+ `.others`) | Set client-side time (server time unaffected) |
| `/pweather` | `/pweather [reset\|sun\|storm\|clear\|rain] [player]` | `neoessentials.pweather` (+ `.others`) | Set client-side weather |

---

## Server Admin Commands

| Command | Syntax | Permission | Description |
|---|---|---|---|
| `/broadcast` | `/broadcast <message>` | `neoessentials.broadcast` | Server-wide announcement |
| `/bc`, `/announce` | aliases | same | Aliases |
| `/broadcastworld` | `/broadcastworld <message>` | `neoessentials.broadcastworld` | Broadcast to current world only |
| `/bcastworld` | alias | same | Alias |
| `/time` | `/time [set\|add] <value\|day\|night…>` | `neoessentials.time` (view) / `neoessentials.time.set` (set/add) | Get/set server time |
| `/day`, `/night` | shortcuts | `neoessentials.time.set` | Shortcuts (use the set-time permission, not `neoessentials.time`) |
| `/weather` | `/weather <sun\|clear\|storm\|rain\|thunder> [dur]` | `neoessentials.weather` | Set server weather (clear is an alias of sun, rain is an alias of storm) |
| `/sun`, `/storm`, `/thunder` | shortcuts | same | Shortcuts |
| `/sudo` | `/sudo <player> <command>` | `neoessentials.sudo` | Run a command as another player (`c:` prefix sends chat). Respects `neoessentials.sudo.exempt` |
| `/gc` | `/gc` | `neoessentials.gc` | Show TPS, memory, uptime, chunks |
| `/mem` | alias | same | Alias |
| `/backup` | `/backup` | `neoessentials.backup` | Trigger a server backup |
| `/kill` | `/kill <player>` | `neoessentials.kill` | Kill a player (`neoessentials.kill.exempt` protects a target) |
| `/spawner` | `/spawner <mob>` | `neoessentials.spawner` + `neoessentials.spawner.<mob>` (or `.*` wildcard), both required | Set spawner type at looked block |
| `/spawnmob` | `/spawnmob <mob> [amount] [player]` | `neoessentials.spawnmob` (+ `.others` for `[player]`) | Spawn entities at a player |
| `/mob` | alias | same | Alias |
| `/effect` | `/effect <player> <effect\|clear> [dur] [amp]` | `neoessentials.effect` (+ `.others` to target another player) | Apply/clear potion effects |
| `/unlimited` | `/unlimited [list\|clear\|<item\|hand>] [player]` | `neoessentials.unlimited` (+ `.others` for `[player]`) | Unlimited item mode (never depleted) |
| `/recipe` | `/recipe [item]` | `neoessentials.recipe` | Unlock crafting recipes for an item |

`/spawnmob` also supports an opt-in per-entity-type restriction
(`spawnmobSettings.permission-based-mob-spawn` + `neoessentials.spawnmob.spawn.<namespace>.<entity>`)
and a blacklist (`spawnmobSettings.mob-spawn-blacklist`). See [Permission System](PermissionSystem#dynamic-nodes).
Both are off by default.

`/effect` similarly supports an opt-in per-effect-type restriction
(`items.permission-based-effect-type` + `neoessentials.effect.with.<namespace>.<effect>`).
It is off by default, and lets admins reserve specific status effects for a rank even if everyone
has the base `/effect` permission.

`/unlimited` rejects any item listed in `items.item-spawn-blacklist` outright, regardless of
permissions. This is the same blacklist `/item`, `/give`, and crate rewards respect, since making a
blacklisted item (bedrock, TNT, etc.) infinite is just as much a bypass as spawning one.

---

## World Interaction

| Command | Syntax | Permission | Description |
|---|---|---|---|
| `/fireball` | `/fireball [type] [speed] [ride]` | `neoessentials.fireball.<type>` | Shoot a projectile in your look direction (11 types) |
| `/tree` | `/tree <type>` | `neoessentials.tree` | Grow a tree at the block you are looking at |
| `/bigtree` | `/bigtree` | `neoessentials.tree` | Grow a large oak tree at the block you are looking at |
| `/break` | `/break` | `neoessentials.break` | Instantly break the looked-at block (bedrock needs `neoessentials.break.bedrock`) |
| `/ice` | `/ice [player]` | `neoessentials.ice` (+ `.others`) | Fully freeze a player (powder snow mechanic) |
| `/lightning` | `/lightning [player]` | `neoessentials.lightning` (+ `.others`) | Strike lightning at the look target or a player |
| `/smite` | alias | same | Alias |
| `/remove` | `/remove <type> [radius]` | `neoessentials.remove` | Remove entities by type in radius |
| `/tptoggle` | `/tptoggle [on\|off]` | `neoessentials.tptoggle` | Toggle receiving TP requests |
| `/msgtoggle` | `/msgtoggle [on\|off]` | `neoessentials.msgtoggle` | Toggle receiving private messages |
| `/rtoggle` | `/rtoggle [on\|off]` | `neoessentials.rtoggle` | Toggle receiving `/reply` messages |

> `/nuke` is listed under [Fun Commands](#fun-commands).

---

## Fun Commands

| Command | Syntax | Permission | Description |
|---|---|---|---|
| `/me` | `/me <action>` | `neoessentials.me` | Broadcast a third-person action message |
| `/firework` | `/firework clear\|power <0-127>\|fire [amount]\|color <hex[,hex]> [fade:<hex>] [shape:<shape>] [effect:<effect>]` | `neoessentials.firework` (`fire` additionally needs `neoessentials.firework.fire`) | Edit and launch the firework rocket you're holding. There's no bare `/firework` with no subcommand |
| `/antioch` | `/antioch` | `neoessentials.antioch` | Spawn a lit TNT at the block you are looking at. Passing any argument triggers an easter-egg broadcast |
| `/nuke` | `/nuke [player...]` | `neoessentials.nuke` | Rain TNT down on the named player(s), or on all online players if no target is given |
| `/kittycannon` | `/kittycannon` | `neoessentials.kittycannon` | Launch a kitten |
| `/beezooka` | `/beezooka` | `neoessentials.beezooka` | Launch bees |
| `/rest` | `/rest` | `neoessentials.rest` | Reset your sleep timer to prevent phantom spawns |
| `/info` | `/info` | `neoessentials.info` | Show server/mod info |
| `/itemdb` | `/itemdb [item]` | `neoessentials.itemdb` | Show registry info for held/named item |

---

## Mail

| Command | Syntax | Permission | Description |
|---|---|---|---|
| `/mail read` | `/mail read [page]` | `neoessentials.mail` | Read your mail |
| `/mail send` | `/mail send <player> <message>` | `neoessentials.mail.send` | Send mail |
| `/mail sendtemp` | `/mail sendtemp <player> <duration> <message>` | `neoessentials.mail.sendtemp` | Send expiring mail (duration like `30s`/`5m`/`2h`/`1d`/`1w`) |
| `/mail sendall` | `/mail sendall <message>` | `neoessentials.mail.sendall` | Broadcast mail to all players (admin) |
| `/mail sendtempall` | `/mail sendtempall <duration> <message>` | `neoessentials.mail.sendtempall` | Broadcast expiring mail to all players (admin) |
| `/mail delete` | `/mail delete <id>` | `neoessentials.mail` | Delete a single message by its short ID |
| `/mail clear` | `/mail clear [index]` | `neoessentials.mail.clear` | Clear your mailbox or a specific message |
| `/mail clear` | `/mail clear <player> [index]` | `neoessentials.mail.clear.others` | Clear another player's mailbox (admin) |
| `/mail clearall` | `/mail clearall` | `neoessentials.mail.clearall` | Wipe every player's mailbox (admin) |

---

*Back to [Wiki Home](Home)*
