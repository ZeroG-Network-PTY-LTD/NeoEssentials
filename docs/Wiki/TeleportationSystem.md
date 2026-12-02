# Teleportation System

> **Version:** 1.0.6+build.70 · **Config:** `teleportation.json` in split config mode, or the `teleportation` section of `config.json` (see [Split Config System](SplitConfigs))

---

## Overview

Full teleportation suite: homes, warps, player warps, spawn, TPA requests, random teleport, direct TP commands, and utility teleports. All with safe-location detection, delay/warmup, and `/back` support.

---

## Safe Location Detection

Destinations are checked for safety before a player is moved there (when the feature's safety toggle is on, see [Disabling safety checks](#disabling-safety-checks)):
- **Ground block** (the block directly below the feet) must be solid, meaning it has a non-empty collision shape and is not air
- **Feet and head blocks** must be passable (air or another non-solid block)
- **Dangerous blocks** are rejected at the ground and feet positions: lava, water, fire, soul fire, magma, cactus, sweet berry bush, wither rose, nether portal, campfire, soul campfire, powder snow
- A same-column scan first tries a ±16-block vertical window around the stored Y, then a top-down column scan, then an expanding XZ radius search (up to 16 blocks, ±8 Y each) as a final fallback
- Safety can be disabled per feature in config

---

## Chunk Loading & Safety Interaction

Before a teleport fires, NeoEssentials **force-loads the destination chunks** so the target is fully in memory. The chunks are loaded when the teleport is requested and again just before it fires.

### How it works

1. The destination chunk is loaded synchronously and given a region ticket (`TicketType.PORTAL`, radius argument `3`). Each use refreshes the ticket's 300-tick expiry, so there is no explicit release step. Normal chunk unloading resumes once the ticket expires.
2. When the safety search runs, a **3×3 grid of chunks** centred on the destination is loaded, so the neighbouring chunks the search reads are already present.
3. Safety validation (if enabled) runs **after** chunk loading, so the safety scanner always has valid block data to work with.

Random teleport (`/tpr`) already verifies its own landing spot, so it only force-loads the single chunk it lands in.

### Disabling safety checks

Setting `enableHomeTeleportSafety`, `enableWarpSafety`, or `enableSpawnSafety` to `false` in config **skips the block-level safe-location search**. The player is teleported to the stored coordinates without a safe-location search. Only the destination chunk is preloaded in this case, not the 3×3 grid.

> **Warning:** Disabling safety can land players inside blocks or above the void if the destination has changed since the location was saved.

### When teleport fails due to unloaded chunks

If chunk loading itself fails (e.g., the target dimension is unavailable or the world is being unloaded), the teleport is cancelled with an error message. The message is meant to name the world and coordinates of the failed destination.

### Configuration quick-reference

| Config key | Section | Effect on chunk loading |
|---|---|---|
| `enableHomeTeleportSafety` | `homeSettings` | Skips the safe-location search (only the destination chunk is preloaded) |
| `enableWarpSafety` | `warpSettings` | Skips the safe-location search (only the destination chunk is preloaded) |
| `enableSpawnSafety` | `spawnSettings` | Skips the safe-location search (only the destination chunk is preloaded) |
| `teleportDelay` (`generalSettings`) | `generalSettings` | Chunks are loaded when the teleport is requested and again when it fires |

---

## Combat Lock

Setting `teleportation.generalSettings.allowTeleportInCombat` to `false` (the default) blocks teleports while a player is "in combat", the classic anti-combat-log measure. This applies to `/home`, `/warp`, `/spawn`, `/tpa`, `/tpahere`, `/tpaccept`, `/back`, and `/tpr`. `/top`, `/jump`, and `/jumpto` teleport instantly via a direct engine call and bypass the combat lock, warmup, and cooldown entirely. The player sees the remaining combat time in the failure message.

`CombatTracker` marks a player in combat for **5 seconds** after either **attacking** any living entity or **taking damage** from one. Environmental damage (fall, fire, drowning, hunger) never counts, because it has no attacking entity.

### `combatLockPvpOnly`: when PvE combat shouldn't count

By default, combat with a **mob** locks teleportation exactly like combat with another **player**. This is deliberate, so a player can't `/home` away from a losing fight against a real hostile mob either. The trade-off: some automation mods that farm mobs (e.g. Mob Grinding Utils' Mob Masher) attribute their kills to the owning player, for loot/XP/looting-enchant purposes. That attribution is indistinguishable from the player manually attacking the mob, so it locks their teleport too, with no actual combat happening. **Any mod that routes automated kills through the same attack/damage attribution path will trip this same false lock**, not just Mob Grinding Utils specifically.

Set `combatLockPvpOnly: true` (default `false`) to restrict the lock to real player-vs-player hits only, meaning a hit where the other party is another player. With this enabled, no PvE combat of any kind (real fights included) locks teleportation, only actual PvP does. See the [PvP System](PvpSystem) for how PvP itself is handled.

| Key | Default | Description |
|---|---|---|
| `allowTeleportInCombat` | `false` | Allow teleporting while in combat. `true` disables the combat lock entirely |
| `combatLockPvpOnly` | `false` | When the lock is active, restrict it to real player-vs-player hits only (see above) |

---

## Homes

### Commands

| Command | Syntax | Permission | Description |
|---|---|---|---|
| `/home` | `/home [name]` | `neoessentials.teleport.home` | Teleport to a home |
| `/sethome` | `/sethome [name]` | `neoessentials.teleport.home.set` | Set home at current location |
| `/delhome` | `/delhome [name]` | `neoessentials.teleport.home.delete` | Delete a home |
| `/deletehome` | alias | same | Alias |
| `/homes` | `/homes` | `neoessentials.teleport.home.list` | List all homes |
| `/renamehome` | `/renamehome <old> <new>` | `neoessentials.renamehome` | Rename a home |
| `/renamehome` (another player) | `/renamehome <player>:<old> <new>` | `neoessentials.renamehome.others` | Rename another player's home |

> Aliases: `/h` for `/home` · `/createhome` for `/sethome` · `/deletehome`, `/removehome`, `/rhome` for `/delhome` · `/homelist`/`/listhomes` for `/homes`. `/h`, `/createhome`, `/removehome`, `/rhome` are skipped automatically if a conflicting mod (FTB Essentials, Essentials) is detected. `/deletehome` is only skipped if another mod already owns that command name.
>
> Overwriting an existing home with `/sethome <name>` requires confirmation, same as `/delhome`. You'll be prompted with clickable `/sethome confirm` / `/sethome deny` buttons.

### Config (`teleportation.homeSettings`)

| Key | Type | Default | Description |
|---|---|---|---|
| `maxHomes` | int | `5` | Max homes per player (`-1` = unlimited) |
| `allowCrossDimensionHomes` | boolean | `true` | Allow homes in other dimensions |
| `homeSetCooldown` | int | `30` | Seconds between `/sethome` uses (0 = disabled) |
| `homeTeleportCooldown` | int | `5` | Seconds a player must wait between `/home` uses (0 = disabled) |
| `homeDeleteCooldown` | int | `10` | Seconds between `/delhome` uses (0 = disabled) |
| `requireConfirmationForDelete` | boolean | `true` | Require a confirmation dialog before deleting a home |
| `enableHomeTeleportSafety` | boolean | `true` | Run the safe-location search on home teleport |
| `logHomeActions` | boolean | `true` | Log home set/delete/teleport actions |

> `teleportDelay` (warmup before the teleport fires) and `cancelOnMovement` (cancel if the player moves during warm-up) are **global** settings under `generalSettings`, not per-feature. See the table below.

---

## Warmup & Cooldown Behaviour

| Setting | Config key | Default | Description |
|---|---|---|---|
| Warmup delay | `generalSettings.teleportDelay` | `3` | Seconds to wait before any teleport completes. `0` = instant. |
| Warmup countdown | `generalSettings.enableTeleportWarmup` | `true` | Show a countdown message to the player during the warmup. |
| Cancel on move | `generalSettings.cancelOnMovement` | `true` | Cancel teleport if the player moves more than 1.5 blocks during warmup (applies to all teleport types). |
| Cancel on damage | `generalSettings.cancelOnDamage` | `false` | Cancel teleport if the player takes damage during warmup. |
| Max distance | `generalSettings.maxTeleportDistance` | `-1` | Maximum teleport distance in blocks, enforced on the shared teleport path (`-1` = unlimited). |
| Home cooldown | `teleportation.homeSettings.homeTeleportCooldown` | `5` | Seconds between successive `/home` uses. `0` = no cooldown. |
| Warp cooldown | `teleportation.warpSettings.warpCooldown` | `10` | Seconds between successive `/warp` uses. `0` = no cooldown. |
| Spawn cooldown | `teleportation.spawnSettings.spawnCooldown` | `5` | Seconds between successive `/spawn` uses. `0` = no cooldown. |

> Warmup and cancel settings are shared by every teleport type. A teleport that is cancelled reports why (moved, took damage, frozen, and so on) in its failure message.

---

## Warps

### Commands

| Command | Syntax | Permission | Description |
|---|---|---|---|
| `/warp` | `/warp [name] [player]` | `neoessentials.teleport.warp` | Teleport to a warp |
| `/warp` (another player) | `/warp <name> <player>` | `neoessentials.teleport.warp.others` | Warp another player to a warp |
| `/setwarp` | `/setwarp <name> [pos]` | `neoessentials.teleport.warp.create` | Create a warp (at your position, or at `pos` if given) |
| `/delwarp` | `/delwarp <name>` | `neoessentials.teleport.warp.delete` | Delete a warp |
| `/warps` | `/warps [page]` | `neoessentials.teleport.warp.list` | List all warps (paginated) |
| `/warpinfo` | `/warpinfo <name>` | `neoessentials.warpinfo` | Show warp coordinates and world |
| `/pwarp` | `/pwarp [name]` | `neoessentials.teleport.pwarp` | Teleport to your player warp |
| `/setpwarp` | `/setpwarp <name>` | `neoessentials.teleport.pwarp.create` | Create a player warp |
| `/delpwarp` | `/delpwarp <name>` | `neoessentials.teleport.pwarp.delete` | Delete a player warp |
| `/pwarps` | `/pwarps` | `neoessentials.teleport.pwarp.list` | List your player warps |

> Aliases: `/createwarp`/`/addwarp` for `/setwarp` · `/deletewarp`, `/removewarp`, `/rwarp` for `/delwarp` · `/warplist`/`/listwarps` for `/warps`.

Set `perWarpPermission: true` in config to require `neoessentials.warps.<name>` per warp.

> **Warp cooldown** is configured via `teleportation.warpSettings.warpCooldown` in `config.json` (seconds; `0` = no cooldown).
>
> **Warp creation cooldown** is configured via `teleportation.warpSettings.warpSetCooldown` (seconds, shipped default `60`, `0` = no cooldown). It applies to warp creation, so a player must wait this long between `/setwarp` or `/setpwarp` uses.
>
> **Server-wide warp limit** defaults to 50 total warps and is tracked in the warp data store's own internal record. The dashboard's Teleportation settings page shows and edits a `warpSettings.maxWarps` value, but changing it in `config.json` has no effect on the enforced limit.
>
> **Player warp limit** (`/setpwarp`) is configured via `teleportation.warpSettings.maxPlayerWarps` (default `3`, `-1` = unlimited). Players can be granted a higher cap with `neoessentials.warp.limit.<amount>` (or `neoessentials.warp.limit.unlimited`). Player warps can be turned off entirely with `teleportation.warpSettings.allowPlayerWarps` (default `true`).
>
> **Per-player global warp limit** (separate from the server-wide total above) is configured via `teleportation.warpSettings.maxGlobalWarpsPerPlayer` in `config.json` (`-1` = unlimited, the default). This caps how many of the total warps any single player may personally create with `/setwarp`, and applies to every group unless overridden. See [Global warp limit](PermissionSystem.md#global-warp-limit-per-player-cap-on-setwarp) for how to exempt specific groups with a permission node.

### Other `warpSettings` keys

| Key | Type | Default | Description |
|---|---|---|---|
| `allowCrossDimensionWarps` | boolean | `true` | Allow warps in other dimensions |
| `enableWarpSafety` | boolean | `true` | Run the safe-location search on warp teleport |
| `logWarpActions` | boolean | `true` | Log warp creation, deletion and usage |
| `perWarpPermission` | boolean | `false` | Require `neoessentials.warps.<name>` for each warp |

---

## Spawn

| Command | Syntax | Permission | Description |
|---|---|---|---|
| `/spawn` | `/spawn` | `neoessentials.teleport.spawn` | Teleport to server spawn |
| `/setspawn` | `/setspawn [x y z]` | `neoessentials.teleport.spawn.set` | Set spawn at your current location, or at the given block position |
| `/spawninfo` | `/spawninfo` | `neoessentials.teleport.spawn.info` | Show the current spawn location |

> **Spawn cooldown** is configured via `teleportation.spawnSettings.spawnCooldown` in `config.json` (seconds; `0` = no cooldown).
>
> **Warmup** is controlled globally by `generalSettings.teleportDelay` + `generalSettings.enableTeleportWarmup`.

### `spawnSettings` keys

| Key | Type | Default | Description |
|---|---|---|---|
| `spawnOnJoin` | boolean | `true` | Teleport players to spawn on their first join |
| `spawnOnDeath` | boolean | `false` | Teleport players to spawn on death (overrides bed spawn) |
| `allowSpawnSet` | boolean | `true` | Allow `/setspawn` |
| `enableSpawnSafety` | boolean | `true` | Run the safe-location search on spawn teleport |
| `logSpawnActions` | boolean | `true` | Log spawn teleports and spawn point changes |

---

## Teleport Requests (TPA)

| Command | Syntax | Permission | Description |
|---|---|---|---|
| `/tpa` | `/tpa <player>` | `neoessentials.teleport.request.tpa` | Request to TP to a player |
| `/tpahere` | `/tpahere <player>` | `neoessentials.teleport.request.tpahere` | Request player TP to you |
| `/tpaccept` | `/tpaccept` | `neoessentials.teleport.request.accept` | Accept incoming request |
| `/tpdeny` | `/tpdeny` | `neoessentials.teleport.request.deny` | Deny incoming request |
| `/tpcancel` | `/tpcancel` | `neoessentials.teleport.request.cancel` | Cancel your outgoing request |
| `/tptoggle` | `/tptoggle [on\|off]` | `neoessentials.tptoggle` | Toggle accepting TP requests |
| `/tptoggle` (another player) | `/tptoggle <player> [on\|off]` | `neoessentials.tptoggle.others` | Toggle TP requests for another player |
| `/tpauto` | `/tpauto [on\|off]` | `neoessentials.tpauto` | Auto-accept all incoming TPA requests |
| `/tpauto` (another player) | `/tpauto <player> [on\|off]` | `neoessentials.tpauto.others` | Toggle auto-accept for another player |
| `/tpaall` | `/tpaall [player]` | `neoessentials.tpaall` | Send TPA-here to all online players |
| `/tpaall` (on behalf of another player) | `/tpaall <player>` | `neoessentials.tpaall.others` | Send TPA-here to all online players on behalf of another player |

### `teleportRequestSettings`

| Key | Type | Default | Description |
|---|---|---|---|
| `requestTimeout` | int | `60` | Seconds before a TPA request expires |
| `maxPendingRequests` | int | `5` | Maximum pending requests a player can have at once |
| `cooldownBetweenRequests` | int | `10` | Seconds between sending TPA requests |
| `allowMultipleRequests` | boolean | `false` | Allow multiple TPA requests to the same player |
| `enableRequestNotifications` | boolean | `true` | Send chat notifications for incoming TPA requests |
| `enableTeleportSafety` | boolean | `true` | Run the safe-location search on TPA teleports |
| `logTeleportRequests` | boolean | `true` | Log TPA request actions |
| `autoAcceptFromFriends` | boolean | `false` | Auto-accept requests from friends. The friends check is an in-memory stub, so leave this `false` |

---

## Random Teleport

| Command | Syntax | Permission | Description |
|---|---|---|---|
| `/tpr` | `/tpr [location]` | `neoessentials.teleport.tpr` | Teleport to a random location |
| `/rtp` | alias | same | Alias |
| `/randomtp` | alias | same | Alias |
| `/randomteleport` | alias | same | Alias |
| `/settpr` | `/settpr <name>` | `neoessentials.teleport.settpr` | Set a named RTP centre point |

### Config (`teleportation.randomTeleportSettings`)

| Key | Type | Default | Description |
|---|---|---|---|
| `defaultLocation` | string | `"{world}"` | Named location used when `/tpr` is run with no argument. `{world}` is replaced with the player's current world name |
| `defaultMinRange` | int | `0` | Minimum distance from centre (global default) |
| `defaultMaxRange` | int | `5000` | Maximum distance from centre (`-1` = half the world border). See [Performance](#performance-why-rtp-could-lag-or-crash-a-server) below before raising this much on a server without pre-generated terrain |
| `findAttempts` | int | `6` | Attempts to find a safe spot before giving up |
| `cooldown` | int | `60` | Seconds between uses per player (`0` = disabled) |
| `cacheThreshold` | int | `5` | Pre-computed location cache size to maintain per named location |
| `prewarmBatchSize` | int | `2` | Max NEW cache slots one `/tpr` use may force-generate in the background right after teleporting. See [Performance](#performance-why-rtp-could-lag-or-crash-a-server) |
| `excludedBiomes` | array | `[]` | Biomes excluded globally (empty by default) |
| `mode` | string | `"command"` | `"command"`: `/tpr` teleports instantly. `"gui"`: bare `/tpr` (no location argument) opens a chest-GUI biome picker instead. See below |
| `biomeSearchRadius` | int | `6400` | GUI-only. Search radius in blocks for a biome-targeted teleport, same engine `/locate biome` uses |
| `biomeSearchStep` | int | `32` | GUI-only. Horizontal search step. Larger is faster but coarser |
| `biomeMenuItems` | array | `[]` | GUI-only. Pin specific biomes to fixed slots and/or override their icon, see below |
| `locations` | object | `default` entry | Named RTP locations, each with `center`, `minRange`, `maxRange` and `excludedBiomes`. Update a centre in-game with `/settpr <name>` |

> The built-in `"default"` named location under `randomTeleportSettings.locations` additionally excludes all ocean variants and `minecraft:the_void`. Configure per-location via `/settpr <name>`.

### Biome-Select GUI (`mode: "gui"`)

When enabled, bare `/tpr`/`/rtp` opens a paginated chest GUI instead of teleporting instantly:

- **One slot per biome** the current dimension can actually generate. This is read live from the dimension's own generator (`BiomeSource.possibleBiomes()`), so **modded biomes appear automatically** with no configuration needed. 45 biomes per page, with prev/close/next nav buttons.
- **A dedicated "Any Biome" button** (bottom-right, label from the `commands.neoessentials.teleport.misc.rtp_gui_any_biome` translation key) behaves exactly like plain `/tpr`. There is no biome constraint, and it uses the normal cached random-teleport path.
- Clicking a specific biome closes the GUI and searches for that biome using the same engine `/locate biome` uses (`ServerLevel.findClosestBiome3d`) from a jittered centre within the configured range, then finds a safe Y the same way plain RTP does. If no match turns up within `biomeSearchRadius` blocks **or** the match falls outside the world border, the player gets a clear "could not find that biome within the server border" error instead of being teleported somewhere unexpected.
- `/tpr <locationName>` (an explicit location argument) always bypasses the GUI, even in `"gui"` mode. The GUI only intercepts the bare, no-argument form.
- Same `neoessentials.teleport.tpr` permission gates both the plain command and the GUI. There is no separate permission node.

#### Biome icons

Every biome gets a default icon. A wooded biome shows its own sapling/propagule/fungus (the "growable" item, not the log), and biomes with no tree of their own show a block unique to that biome (sand for desert, water bucket for ocean, netherrack for nether wastes, etc.). Anything not in that built-in table (every biome from a mod that isn't specifically supported) falls back to a generic `minecraft:grass_block` icon.

#### `biomeMenuItems`: pinning and icon overrides

```jsonc
"biomeMenuItems": [
  // Pin to a fixed slot (0 = top-left box, 1 = next box, ... 44 = last box on page 1),
  // keep the default icon (spruce_sapling, from the built-in table):
  { "slot": 0, "biome": "minecraft:taiga" },

  // Pin to a slot AND override the icon:
  { "slot": 1, "biome": "minecraft:desert", "item": "minecraft:cactus" },

  // Icon-only override, no slot. Stays auto-positioned like any other biome,
  // just with a custom icon (this is also how to support a biome mod's own
  // saplings, since this mod can't auto-detect a modded biome's tree species):
  { "biome": "biomesoplenty:redwood_forest", "item": "biomesoplenty:redwood_sapling" }
]
```

Both `slot` and `item` are independently optional. A pin only reserves its slot **on page 1**. Pinned biomes are removed from the auto-listed pool (shown once, at their pinned position), and every other biome, including unrecognised or modded ones, still fills the remaining slots automatically in alphabetical order, continuing onto later pages exactly as if no pins existed. A pin referencing a biome that doesn't exist in the current dimension, or a `slot` outside 0-44, is silently skipped, so it can't break the GUI.

### Cancelling an in-progress `/tpr`

`/tpr` runs through the same warmup as `/home`/`/warp`/`/tpa` (`teleportation.generalSettings.teleportDelay`, 3 seconds by default). **Just move and it cancels**, same as any other teleport (`generalSettings.cancelOnMovement`, on by default). When the warmup starts, the player is told the teleport is pending and that moving will cancel it (the message reads "Teleporting in N second(s)" followed by a "move to cancel" hint), so the delay is never a silent wait. There's no separate `/tpr cancel` command. Moving during the warmup already is the cancel.

### Performance: why RTP could lag or crash a server

Every teleport into terrain that hasn't been visited or generated before forces a **real, main-thread-blocking** chunk generation. There's no way around this for a genuinely random destination. A naive implementation can force far more of these per `/tpr` than is necessary, so the current behaviour is designed to avoid that:

- The safety-preload step only force-generates the chunks it needs. RTP verifies its own landing spot and only force-loads the one chunk it actually lands in, not the 3×3 grid used by the other teleport types.
- Refilling the background location cache after a successful teleport is capped by `prewarmBatchSize` (default `2`). Only a couple of new slots are force-generated per use, and the cache tops back up gradually across several `/tpr` calls instead of all at once.
- The shipped defaults are deliberately modest (`defaultMaxRange` `5000`, `findAttempts` `6`, `cacheThreshold` `5`). Smaller ranges and fewer attempts mean less chance of repeatedly pushing into brand-new, ungenerated territory on a server that hasn't pre-generated terrain around itself.

**If `/tpr` is still causing lag/crashes:** pre-generate terrain out to your players' expected roaming radius (a chunk pre-generator mod, or just having players explore normally, both work). Subsequent `/tpr` uses landing in already-generated terrain are cheap. Lowering `defaultMaxRange` further, or `findAttempts`, reduces worst-case cost at the expense of a higher "no safe location found" retry rate.

---

## Admin Teleport Commands

| Command | Syntax | Permission | Description |
|---|---|---|---|
| `/tp` | `/tp <player>` or `/tp <x> <y> <z>` | `neoessentials.teleport.tp` | Teleport self to player or coords |
| `/tp` (forcing another player) | `/tp <player> <target>` | `neoessentials.teleport.tp` + `neoessentials.teleport.tp.others` | Forcibly move another player to a target. Needs both nodes |
| `/tphere` | `/tphere <player>` | `neoessentials.teleport.tphere` | Bring player to you |
| `/tpall` | `/tpall` | `neoessentials.teleport.admin.tpall` | Bring all players to you |
| `/tppos` | `/tppos <x> <y> <z>` | `neoessentials.teleport.tppos` | Teleport to exact coordinates |
| `/tpo` | `/tpo <player>` | `neoessentials.teleport.tpo` | Teleport to a player, bypassing their tptoggle |
| `/tpohere` | `/tpohere <player>` | `neoessentials.teleport.tpohere` | Bring a player to you, bypassing their tptoggle |
| `/tpoffline` | `/tpoffline <player>` | `neoessentials.teleport.tpoffline` | Teleport to an offline player's last position |
| `/world` | `/world [dimension] [player]` | `neoessentials.world` | Teleport to a world/dimension. With no arguments, lists the available dimensions |
| `/world` (another player) | `/world <dimension> <player>` | `neoessentials.world.others` | Teleport another player to a dimension |

---

## Utility Teleports

| Command | Syntax | Permission | Description |
|---|---|---|---|
| `/back` | `/back` | `neoessentials.teleport.back` | Return to previous location |
| `/top` | `/top` | `neoessentials.teleport.top` | Teleport to highest block above you |
| `/jump` | `/jump` | `neoessentials.teleport.jump` | Jump through walls (short-range teleport in the direction you're facing) |
| `/jumpto` | `/jumpto` | `neoessentials.teleport.jumpto` | Teleport to the block you're looking at |
| `/bottom` | `/bottom` | `neoessentials.bottom` | Teleport to bottom of world at your X/Z |

### `backSettings`

| Key | Type | Default | Description |
|---|---|---|---|
| `enableDeathBack` | boolean | `true` | Save the death location so `/back` returns the player to where they died |
| `enableTeleportBack` | boolean | `true` | Save the pre-teleport location for `/back` (home, warp, spawn, TPA) |
| `enableBackSafety` | boolean | `true` | Check destination safety before a `/back` teleport |
| `teleportDelay` | int | `3` | Warm-up delay for `/back` in seconds. Overrides `generalSettings.teleportDelay` for `/back` only |
| `backCooldown` | int | `0` | Cooldown between `/back` uses in seconds (`0` = disabled) |
| `maxBackHistory` | int | `10` | Size of the `/back` undo stack. Each teleport or death adds an entry, and `/back` steps back through them. History is in-memory only and is not kept across a disconnect or restart |

---

## Data Files

All teleportation data is persisted through the pluggable **DataStore** backend (JSON by default, see [Storage Backend](Storage)), not dedicated bespoke files:

| Collection | Contents |
|---|---|
| `playerdata_homes` | Per-player named home locations (one record per player, id = UUID) |
| `warps` | Server warp locations |
| `player_warps` | Player-created warp locations |
| `spawn` | Spawn location (coordinates & world) |

> `/back` history is intentionally in-memory only and is never persisted to the DataStore. It is not kept across a disconnect or restart.

> **Legacy files:** `neoessentials/playerdata/homes/<uuid>.json`, `neoessentials/homes.json`, `neoessentials/warps.json`, `playerwarps.json`, and `neoessentials/spawn.json` are the pre-DataStore on-disk formats. They are only read once, automatically, to migrate their contents into the DataStore collections above. They are never written to again afterward.

---

*Back to [Wiki Home](Home)*
