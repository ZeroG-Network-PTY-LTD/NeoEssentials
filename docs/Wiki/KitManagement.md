# Kit Management

> **Version:** 1.0.7 · **Last verified:** 2026-11-29 · **Config:** `config.json` → `kits` section (kit definitions themselves live in the DataStore, not `kits.json`, see below)

---

## Overview

Create item kits with cooldowns, permission gates, and optional console commands on claim. Players can preview kits before claiming. Staff can give kits to other players and reset cooldowns.

---

## Commands

| Command | Syntax | Permission | Description |
|---|---|---|---|
| `/kit` | `/kit` | `neoessentials.kits.use` | List kits available to you, with cooldown status |
| `/kit` | `/kit <name> [player]` | per-kit permission (see below) + `neoessentials.kit.others` to target another player | Claim a kit (or give to another player). The `kit` command cost (if any) is paid by the sender. |
| `/kits`, `/listkits` | `/kits [page]` | `neoessentials.kits.list` | **Admin overview**: paginated list of *all* kits with item counts, cooldowns, permissions, and descriptions. Not an alias of `/kit`. |
| `/showkit` | `/showkit <name>[,<name2>,...]` | `neoessentials.showkit` | Preview one or more kits' contents without claiming |
| `/createkit` | `/createkit <name> [displayName] [cooldownSeconds] [description]` | `neoessentials.kits.create` | Create/update a kit from your current inventory (main inventory only; armor/offhand excluded). See the notes below. |
| `/makekit`, `/addkit` | alias | same | Aliases |
| `/delkit` | `/delkit <name>` then `/delkit <name> confirm` | `neoessentials.kits.delete` | Delete a kit (two-step confirmation) |
| `/deletekit`, `/removekit`, `/rkit` | alias | same | Aliases |
| `/kitreset` | `/kitreset <kit> [player]` | `neoessentials.kitreset` / `neoessentials.kitreset.others` | Reset a kit's cooldown **and** its claim count, so the kit can be claimed again right away |

Note: `/kit`, `/kits`/`/listkits`, and `/showkit` are three distinct commands with different permissions and purposes. `/kit` is for claiming, `/kits`/`/listkits` is an admin-facing overview of every kit, and `/showkit` previews a specific kit's contents.

### `/createkit` notes

- **Name rules:** letters, digits, and underscores only (`a-z`, `A-Z`, `0-9`, `_`), up to 32 characters. Hyphens are not allowed.
- **Arguments:** `displayName` needs quotes if it has spaces, e.g. `/createkit starter "Starter Kit" 86400 Given to new players`. `cooldownSeconds` is in **seconds** (`0` = no cooldown). `description` is the rest of the line, so don't put quotes around it (they would be saved as part of the text).
- **Permission:** the kit's permission is set to `neoessentials.kits.<name>` when it's created.
- **Overwriting a kit:** running `/createkit` with an existing name replaces the kit. The new kit is unlimited (`maxUses` is reset to `-1`), it's enabled, and any `commands` on the old record are removed. Re-add those by editing the storage record directly if you need them.
- **Cost:** if `commandCosts.createkit` is above `0`, the cost is taken when the command runs, before the name and inventory checks.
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

Kit definitions are persisted through the pluggable **DataStore** backend (JSON by default, see
[Storage Backend](Storage)), one record per kit under the `kits` collection. This is **not** a single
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
  ],
  "commands": [
    "say {player} just claimed the starter kit"
  ]
}
```

| Field | Type | Default | Description |
|---|---|---|---|
| `name` | string | (required) | Kit name (used in `/kit <name>`). Lowercased, and only `a-z`, `0-9`, and `_` are kept. |
| `displayName` | string | `name` | Human-readable name shown in messages/previews |
| `description` | string | empty | Shown by `/showkit` and `/kits` |
| `cooldownMillis` | integer | `0` | Milliseconds between claims (`0` = no cooldown). A legacy `cooldown` field (in **seconds**) is still read for backward compatibility if `cooldownMillis` is absent. |
| `permission` | string | `neoessentials.kits.<name>` | Permission required to see/claim the kit |
| `maxUses` | integer | `-1` | Max claims per player (`-1` = unlimited). `/kits`'s `skipUsedOneTimeKitsFromKitList` treats `maxUses == 1` (or a negative legacy value) as "one-time". |
| `enabled` | boolean | `true` | Whether the kit is currently claimable |
| `items` | list | empty | List of items: `item` (registry ID), `count`, and either `components` (preferred, the item's full `DataComponentMap`: enchantments, custom name, dyed color, etc.) or a legacy `nbt` string (CUSTOM_DATA only, from kits saved before components support was added) |
| `commands` | list of strings | empty (none) | Console commands run each time the kit is successfully claimed. `{player}` is replaced with the claiming player's name. A leading `/` is optional. Commands run as the server, not as the player. |

> `commands` is only read from the storage record. `/createkit` does not write it, and overwriting a kit with `/createkit` removes it (see the `/createkit` notes above).

> **Kit items respect the item-spawn blacklist.** A kit's `items` are still subject to
> `items.item-spawn-blacklist` and `items.permission-based-item-spawn` (see [Permission Nodes,
> Per-item (spawnitem) nodes](PermissionSystem.md#per-item-spawnitem-nodes)), the same gate
> `/item`, `/give`, and crate rewards respect. If a kit contains a blacklisted or
> permission-gated item, that item is withheld with a chat notice when the kit is claimed; the
> rest of the kit (and any `commands`) is still given normally.

> **Legacy file:** `config/neoessentials/kits.json` is the pre-DataStore on-disk format. It's
> only read once, automatically, to migrate its contents into the DataStore `kits` collection.
> It's never written to again afterward. If it still exists alongside DataStore data, editing it has
> no effect. `/neoe` startup logs (and `isLegacyKitsFileNowInert()`) flag this case.

> **Known issue: `starter` kit item fails to deserialize at boot.** On every server start you
> may see `Failed to deserialize item entry in kit 'starter'; item will be missing from the
> kit` with a `NullPointerException: Components not bound yet` in the log (`Kit.java`'s item
> deserialization, around the `components`/`nbt` handling above). This happens when a kit's
> items are loaded before Minecraft's item-component registry has fully bound. The affected
> item is simply skipped (the kit still claims, just missing that one item) rather than
> crashing anything. Not yet fixed. If it affects a kit you rely on, re-save that kit's item
> list via `/createkit` once the server is fully up.

---

## Config (`config.json` → `kits`)

| Key | Type | Default | Description |
|---|---|---|---|
| `skipUsedOneTimeKitsFromKitList` | boolean | `false` | Hide one-time kits from `/listkits` once claimed |
| `kitAutoEquip` | boolean | `false` | Auto-equip armour from kits into empty armour slots |
| `maxKitsPerPlayer` | integer | `10` | Max simultaneous active cooldowns. `-1` (or any non-positive value) = unlimited. |
| `allowKitOverride` | boolean | `true` | Allow `neoessentials.kits.override` bypass |
| `newPlayerKit.enabled` | boolean | `false` | Enable/disable giving a kit automatically on first join (nested under `kits.newPlayerKit`, not a flat key). Bypasses the kit's cost and permissions. |
| `newPlayerKit.kitName` | string | `""` (none) | Kit name to auto-give on first join when `newPlayerKit.enabled` is `true` (nested under `kits.newPlayerKit`, not a flat key) |
| `logKitUsage` | boolean | `true` | Log kit claims to console |
| `pastebinCreatekit` | boolean | `false` | When `true`, `/createkit` returns a simulated pastebin link instead of saving the kit. This is a placeholder: no real upload happens and the kit is not stored. Leave it `false` for normal use. |
| `commandCosts.<command>` | number | `0` | Economy cost to run a given kit command. Valid keys: `kit`, `createkit`, `delkit`, `listkits`. `/kit <name> <player>` charges the sender. If the claim fails after payment, the sender is refunded. |

`/showkit` has no dedicated config toggle. It's always available to anyone with `neoessentials.showkit`.

---

## How Cooldowns Work

- Cooldown starts the moment a kit is successfully claimed.
- Staff with `neoessentials.kits.override` bypass everything (requires `allowKitOverride: true`). `neoessentials.kits.nocooldown` (or the per-kit `neoessentials.kits.<name>.nocooldown`) bypasses just the cooldown.
- `/kitreset <kit>` clears a specific cooldown and the claim count for that kit.
- `/kitreset <kit> <player>` requires `neoessentials.kitreset.others`.
- A kit with `maxUses` set stays unclaimable for a player once the cap is reached. An admin can lift this with `/kitreset`. Use `maxUses: 1` for one-time kits. Unlimited kits use `-1`.

---

*Back to [Wiki Home](Home)*
