# Kit Management

> **Version:** 1.0.7 · **Last verified:** 2026-08-25 · **Config:** `config.json` → `kits` section (kit definitions themselves live in the DataStore, not `kits.json` — see below)

---

## Overview

Create item kits with cooldowns, permission gates, and command execution on claim. Players can preview kits before claiming. Staff can give kits to other players and reset cooldowns.

---

## Commands

| Command | Syntax | Permission | Description |
|---|---|---|---|
| `/kit` | `/kit` | `neoessentials.kits.use` | List kits available to you, with cooldown status |
| `/kit` | `/kit <name> [player]` | per-kit permission (see below) + `neoessentials.kit.others` to target another player | Claim a kit (or give to another player) |
| `/kits`, `/listkits` | `/kits [page]` | `neoessentials.kits.list` | **Admin overview**: paginated list of *all* kits with item counts, cooldowns, permissions, and descriptions — not an alias of `/kit` |
| `/showkit` | `/showkit <name>[,<name2>,...]` | `neoessentials.showkit` | Preview one or more kits' contents without claiming |
| `/createkit` | `/createkit <name> [displayname] [cooldownSeconds] [description]` | `neoessentials.kits.create` | Create/update a kit from your current inventory (main inventory only; armor/offhand excluded) |
| `/makekit`, `/addkit` | alias | same | Aliases |
| `/delkit` | `/delkit <name>` then `/delkit <name> confirm` | `neoessentials.kits.delete` | Delete a kit (two-step confirmation) |
| `/deletekit`, `/removekit`, `/rkit` | alias | same | Aliases |
| `/kitreset` | `/kitreset <kit> [player]` | `neoessentials.kitreset` / `neoessentials.kitreset.others` | Reset a kit cooldown |

Note: `/kit`, `/kits`/`/listkits`, and `/showkit` are three distinct commands with different permissions and purposes — `/kit` is for claiming, `/kits`/`/listkits` is an admin-facing overview of every kit, and `/showkit` previews a specific kit's contents.

### `/createkit` notes

- **Name rules:** letters, digits, and underscores only (`a-z`, `A-Z`, `0-9`, `_`), up to 32 characters. Hyphens are not allowed.
- **Arguments:** `displayName` needs quotes if it has spaces, e.g. `/createkit starter "Starter Kit" 86400 Given to new players`. `cooldownSeconds` is in **seconds** (`0` = no cooldown). `description` is the rest of the line, so don't put quotes around it (they would be saved as part of the text).
- **Permission:** the kit's permission is set to `neoessentials.kits.<name>` when it's created.
- **Overwriting a kit:** running `/createkit` with an existing name replaces the kit. The new kit is unlimited (`maxUses` is reset to `-1`), it's enabled, and any `commands` on the old record are removed. Re-add those by editing the storage record directly if you need them.
- **Cost:** if `commandCosts.createkit` is above `0`, the cost is taken only after the name and inventory checks pass. A bad name or an empty inventory costs nothing. If the kit then can't be saved, the cost is paid back. The cost is optional and `0` by default.
- **Pastebin mode:** when `kits.pastebinCreatekit` is `true`, `/createkit` does **not** save the kit. It only returns a simulated link (it is a placeholder, see the Config section below).

There is no `/kit` command to run server commands. Kits can run console commands on claim only through the `commands` field in the kit record (see Kit Data Format below).

---

## Permissions

| Node | Default | Description |
|---|---|---|
| `neoessentials.kits.use` | ✅ | Use `/kit` to list/claim kits |
| `neoessentials.kits.list` | ✅ | Use `/kits`/`/listkits` (admin overview) |
| `neoessentials.kit.others` | 🔒 | Give a kit to another player via `/kit <name> <player>` |
| `neoessentials.kits.create` | 🔒 | Create kits with `/createkit` |
| `neoessentials.kits.delete` | 🔒 | Delete kits with `/delkit` |
| `neoessentials.kits.override` | 🔒 | Bypass all kit cooldowns/restrictions (requires `allowKitOverride` also enabled) |
| `neoessentials.kits.nocooldown` | 🔒 | Bypass cooldowns only (kept even if `allowKitOverride` is off) |
| `neoessentials.showkit` | ✅ | Preview kit contents with `/showkit` |
| `neoessentials.kitreset` | 🔒 | Reset your own kit cooldown |
| `neoessentials.kitreset.others` | 🔒 | Reset another player's cooldown |
| `neoessentials.kits.<name>` | auto-registered per kit | Default per-kit permission, required to see/claim that kit |
| `neoessentials.kits.<name>.nocooldown` | 🔒 | Bypass cooldown for one specific kit |

---

## Kit Data Format

Kit definitions are persisted through the pluggable **DataStore** backend (JSON by default — see
[Storage Backend](Storage)), one record per kit under the `kits` collection — **not** a single
`kits.json` file anymore. Each record has this shape (shown here as JSON for reference; edit kits
via `/createkit`/`/delkit` rather than hand-editing storage files):

```json
{
  "name": "starter",
  "displayName": "Starter Kit",
  "description": "Given to new players",
  "cooldownMillis": 86400000,
  "permission": "neoessentials.kits.starter",
  "maxUses": -1,
  "enabled": true,
  "items": [
    { "item": "minecraft:stone_sword", "count": 1, "components": {} },
    { "item": "minecraft:bread", "count": 16 }
  ]
}
```

| Field | Description |
|---|---|
| `name` | Kit name (used in `/kit <name>`) |
| `displayName` | Human-readable name shown in messages/previews (defaults to `name`) |
| `description` | Shown by `/showkit` and `/kits` (defaults to empty) |
| `cooldownMillis` | Milliseconds between claims (`0` = no cooldown). A legacy `cooldown` field (in **seconds**) is still read for backward compatibility if `cooldownMillis` is absent |
| `permission` | Permission required to see/claim the kit; defaults to `neoessentials.kits.<name>` if omitted |
| `maxUses` | Max claims per player (`-1` = unlimited); `/listkits`'s `skipUsedOneTimeKitsFromKitList` treats `maxUses == 1` (or a negative legacy value) as "one-time" |
| `enabled` | Whether the kit is currently claimable (defaults to `true`) |
| `items` | List of items — `item` (registry ID), `count`, and either `components` (preferred — the item's full `DataComponentMap`: enchantments, custom name, dyed color, etc.) or a legacy `nbt` string (CUSTOM_DATA only, from kits saved before components support was added) |

There is no `commands` field — kits only grant items, they do not run server commands on claim.

> **Kit items respect the item-spawn blacklist.** A kit's `items` are still subject to
> `items.item-spawn-blacklist` and `items.permission-based-item-spawn` (see [Permission Nodes,
> Per-item (spawnitem) nodes](PermissionSystem.md#per-item-spawnitem-nodes)), the same gate
> `/item`, `/give`, and crate rewards respect. If a kit contains a blacklisted or
> permission-gated item, that item is withheld with a chat notice when the kit is claimed; the
> rest of the kit (and any `commands`) is still given normally.

> **Legacy file:** `config/neoessentials/kits.json` is the pre-DataStore on-disk format. It's
> only read once, automatically, to migrate its contents into the DataStore `kits` collection —
> never written to again afterward. If it still exists alongside DataStore data, editing it has
> no effect; `/neoe` startup logs (and `isLegacyKitsFileNowInert()`) flag this case.

> **Known issue — `starter` kit item fails to deserialize at boot.** On every server start you
> may see `Failed to deserialize item entry in kit 'starter'; item will be missing from the
> kit` with a `NullPointerException: Components not bound yet` in the log (`Kit.java`'s item
> deserialization, around the `components`/`nbt` handling above). This happens when a kit's
> items are loaded before Minecraft's item-component registry has fully bound — the affected
> item is simply skipped (the kit still claims, just missing that one item) rather than
> crashing anything. Not yet fixed; if it affects a kit you rely on, re-save that kit's item
> list via `/createkit` once the server is fully up.

---

## Config (`config.json` → `kits`)

| Key | Default | Description |
|---|---|---|
| `skipUsedOneTimeKitsFromKitList` | `false` | Hide one-time kits from `/listkits` once claimed |
| `kitAutoEquip` | `false` | Auto-equip armour from kits into empty armour slots |
| `maxKitsPerPlayer` | `10` | Max simultaneous active cooldowns (`-1`/any non-positive = unlimited) |
| `allowKitOverride` | `true` | Allow `neoessentials.kits.override` bypass |
| `newPlayerKit.enabled` | `false` | Enable/disable giving a kit automatically on first join (nested under `kits.newPlayerKit`, not a flat key) |
| `newPlayerKit.kitName` | *(none)* | Kit name to auto-give on first join when `newPlayerKit.enabled` is `true` (nested under `kits.newPlayerKit`, not a flat key) |
| `logKitUsage` | `true` | Log kit claims to console |
| `pastebinCreatekit` | `false` | If enabled, `/createkit` uploads the kit JSON instead of saving it locally |
| `commandCosts.<command>` | `0` | Economy cost to run a given kit command (e.g. `createkit`, `kit`, `delkit`, `listkits`). `/listkits` charges only when it shows a page: a page number that does not exist, or an empty list, costs nothing. |

`/showkit` has no dedicated config toggle — it's always available to anyone with `neoessentials.showkit`.

---

## How Cooldowns Work

- Cooldown starts the moment a kit is successfully claimed
- Staff with `neoessentials.kits.override` bypass everything (requires `allowKitOverride: true`); `neoessentials.kits.nocooldown` (or the per-kit `neoessentials.kits.<name>.nocooldown`) bypasses just the cooldown
- `/kitreset <kit>` clears a specific cooldown
- `/kitreset <kit> <player>` requires `neoessentials.kitreset.others`
- A kit becomes permanently unclaimable for a player once `maxUses` is reached (there's no `-1` "cooldown" sentinel — use `maxUses: 1` for one-time kits)

---

*Back to [Wiki Home](Home)*
