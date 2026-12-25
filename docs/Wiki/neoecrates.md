# Crates

> **Config file:** `config/neoessentials/crates.json`
> **Module toggle:** `modules.cratesEnabled` (config.json, default `true`)
> **Introduced:** v1.0.6 · **Last verified:** 2026-11-29

---

## Overview

Keys, weighted reward pools, and an animated GUI reveal (like the Spigot plugin
ExcellentCrates), openable either virtually (`/crate open`) or by right-clicking a physical
crate block placed in the world.

[Votifier](votifier) can be configured to grant crate keys as a vote reward, the common "vote
crate" server setup. The two systems work fully independently too.

---

## Keys: two independent wallets

A player can hold crate keys two ways, fully independently of each other:

- **Virtual balance** (`/crate key give\|take`): a non-transferable per-player count, kept in
  the crate journal (see [Where crate data is kept](#where-crate-data-is-kept)). Can't be given
  away, dropped, or stolen. It's only ever spent by that specific player. `/crate key take` takes
  as many as the player has, up to the amount, and says how many.
- **Physical key item** (`/crate key giveitem`): a real, giveable `ItemStack` tagged to one
  crate. Holding a valid one is by itself enough to open that crate (right-clicking a crate
  block, or holding it when using `/crate open`). It doesn't touch or require any virtual
  balance. Consuming the item (shrinking the stack by one) is what prevents reuse, so it's safe
  to give, drop, or trade between players like any other item. Whoever ends up holding it can
  redeem it. New key items carry a serial, and a batch opens at most as many crates as it had
  keys, so a copied key item opens nothing. Old key items still work.

`/crate admin setkey <crate>` sets the key item to *whatever you're holding*: any vanilla or
modded item, with its full NBT/components (enchantments, custom model data, existing lore, etc.)
preserved, the same way crate rewards support modded items. There's no restriction to a fixed
item list.

### Display names: `displayName` vs `chatDisplayName` vs `crateKeyDisplayName`

A crate has three separate display-name concepts, because each is shown through a different
channel with different animation capabilities:

- **`displayName`**: the crate's visual identity, shown in its hologram line (via
  `/crate admin setblock`'s auto-created hologram) and its GUI titles (open/preview menus). These
  can genuinely re-render, so `{animation:NAME}`/`<gradient:...>`/`<rainbow>` here actually
  animate/refresh live, same as any other hologram text.
- **`chatDisplayName`** *(optional, `/crate admin setchatname <crate> <name>`)*: used in every
  chat/command-feedback message (no keys, no rewards, reward-added, keys given/taken, block set,
  the "won a rare reward" broadcast, etc.). A chat message is one line appended to an append-only
  log, delivered once and never touched again. There's no packet channel to "animate" it
  afterward the way a hologram/tablist/scoreboard line can be continuously re-sent. If
  `displayName` uses `{animation:NAME}`, reusing it here would resolve a *different* random
  snapshot frame in every single message, which reads as inconsistent/flickery rather than
  animated. Falls back to `displayName` if not set (existing crates keep working unchanged). Set
  this explicitly to a plain colored string whenever `displayName` is animated.
- **`crateKeyDisplayName`** *(optional, `/crate admin setkeyname <crate> <name>`)*: the physical
  key item's name. Same one-shot-snapshot limitation as chat: an item sitting in someone's
  inventory can't be repainted, so an animated name here is a snapshot of whichever frame was
  current the moment that specific key was minted, not something that animates while held. Give
  out a batch of keys over time and each one can show a different frame. Falls back to
  `"&6" + displayName + " Key"` if not set.

Right-clicking a crate block uses the key item in your main hand if it is one for that crate,
and otherwise a virtual key. A key item for that crate that can't be used (a copy, or one already
used up) is refused; it does not fall back to virtual keys.

---

## Config (`crates.json`)

Crates are primarily authored as config (like `leaderboard.json` boards). In-game admin
commands are convenience helpers on top, not a full editor.

```jsonc
"crates": {
  "common": {
    "displayName": "&7Common Crate",
    // "chatDisplayName": "&7Common Crate",     // optional, see Display names above
    // "crateKeyDisplayName": "&7Common Key",   // optional, see Display names above
    "block": "minecraft:chest",          // cosmetic only
    "animation": "scroll",                // "scroll" | "sequential" | "instant"
    "keyItem": { "item": "minecraft:tripwire_hook", "count": 1 },
    "rewards": [
      { "id": "diamonds", "weight": 30, "item": { "item": "minecraft:diamond", "count": 3 } },
      { "id": "emerald_block", "weight": 5, "item": { "item": "minecraft:emerald_block", "count": 1 },
        "broadcastRare": true, "broadcastMessage": "&6{player} received an Emerald Block!",
        "commands": ["give {player} minecraft:emerald 5"] }
    ]
  }
}
```

| Key | Type | Default | Description |
|---|---|---|---|
| `displayName` | string | (required) | Crate name shown in holograms and GUI titles |
| `chatDisplayName` | string | falls back to `displayName` | Plain name used in chat messages |
| `crateKeyDisplayName` | string | `"&6" + displayName + " Key"` | Name of the physical key item |
| `block` | string | `minecraft:chest` | Block ID used for the look of physical crate blocks. Cosmetic only. |
| `animation` | string | `sequential` | Opening animation: `scroll`, `sequential`, or `instant` (`roulette` is the old name for `scroll`) |
| `keyItem` | item | (none) | The physical key item (`item`, `count`, optional `components`). Set in game with `/crate admin setkey`. |
| `rewards` | list | empty | The reward pool. Each entry is described below. |
| `rewards[].id` | string | from its position (`reward1`, `reward2`, ...) | Reward ID, used in logs and by `/crate admin addreward` |
| `rewards[].weight` | number | `1.0` | Relative weight. Doesn't need to add up to 100. A weight of 0 is never drawn and is not shown in the preview. |
| `rewards[].money` | number | (none) | Money paid through the bank when this reward is drawn. An amount that rounds to less than the currency's smallest unit is not paid, and the player is told. Money the bank refuses is owed and paid at the next join. |
| `rewards[].item` | item | (none) | The item given to the winner, with full data (`item`, `count`, `components`) |
| `rewards[].commands` | list of strings | empty | Commands run when this reward is drawn. They run from the server console, and `{player}` is replaced with the player's name. A leading `/` is optional. |
| `rewards[].broadcastRare` | boolean | `false` | Announce server-wide when this reward is drawn |
| `rewards[].broadcastMessage` | string | `"&6{player} &7received a rare reward from &6<crate>&7!"` | Message for the broadcast. `{player}` is replaced with the player's name. |

Reward items support full item data (enchantments, custom names, etc., the same `{item, count, components}`
serialization used by kits). `broadcastRare` announces server-wide when that specific reward is drawn.

Per-crate permission gating is switched on in `config.json` (`crateSettings.permission-based-crate-open`,
default `false`). See [Restricting specific crates to specific ranks](#restricting-specific-crates-to-specific-ranks) below.

---

## Odds and wording

- Every player can see each reward's drop rate, in `/crate preview` or by left-clicking a crate
  block. `neoessentials.crate.preview` is granted to everyone by default; deny it with
  `-neoessentials.crate.preview` only if you have a reason to. Rates are shown with two
  decimals, and very rare rewards show as `<0.01%`, never `0.00%`. Rewards with weight 0 can
  never be drawn and are not shown.
- Messages say a player "received" a reward, not "won" it. Keep your own crate names, reward
  names and broadcast messages free of gambling words such as loot box, jackpot, casino,
  roulette or bet. Mojang's Marketplace rules (MCR-200) ban them in titles and descriptions.
- The mod never sells keys. If your server sells keys or in-game money for real money (for
  example through a web store that runs `/crate key give`), Mojang's usage guidelines and your
  local laws on paid random rewards apply to you.

---

## Opening animations

- **`scroll`**: a horizontal strip of rewards scrolls and slows down until it stops on the
  reward. The old name `roulette` still works and means `scroll`.
- **`sequential`**: a handful of slots flicker random rewards a few times before settling.
  Lighter than scroll.
- **`instant`**: no animation. The reward is granted and announced immediately.

The reward is always resolved **before** the animation starts. The animation only reveals an
already-determined outcome, it never influences it.

---

## Physical crate blocks

`/crate admin setblock <crate>` while looking directly at a block registers that exact world
position as a live instance of the crate:
- **Right-click** it (with a key, physical or virtual) to open it.
- **Left-click** it to show the reward-odds preview at no cost, same as `/crate preview`.
  Shift+left-click bypasses the preview and falls through as a normal break attempt.

`/crate admin removeblock` unregisters. This is a position mapping (like a ChestShop sign), not
a new custom block type. Any vanilla block works, and it's purely cosmetic.

`setblock` also auto-creates a floating [Hologram](HologramSystem) above the block (default:
the crate's display name + "Right-click to open!"). It requires `modules.hologramEnabled`.
It's a completely ordinary hologram, using the same registry and `/hologram` commands. It's just given a
predictable id based on the crate's own name (`crate_<crateId>`, e.g. `crate_common`) so it's
actually findable in `/hologram` tab-completion, not an opaque coordinate string. If that crate
already has another physical block's hologram using the base name, later ones get a numeric
suffix (`crate_common_2`, `crate_common_3`, ...). The block-to-hologram link is tracked
internally, so this stays correct even if you move the hologram elsewhere with
`/hologram moveto`/`movehere`. Customize it with any `/hologram` subcommand:
`/hologram setline crate_common 2 &6Rare loot inside!`, plus scale, spin, background color,
hover animation, or anything else `/hologram` supports. `removeblock` removes it again.
`/crate admin reload`, `/neoe reload` and `/crate admin delete` sweep away any hologram left over
a block whose crate no longer exists.

---

## Commands

| Command | Permission | Description |
|---|---|---|
| `/crate list` | any crate permission | List defined crates |
| `/crate open <crate>` | `neoessentials.crate.open` (every player by default) | Open virtually (consumes a virtual key) |
| `/crate preview <crate>` | `neoessentials.crate.preview` (every player by default) | Show the rewards and each one's drop rate, no key cost |
| `/crate keys [player]` | any crate permission | Show key balances |
| `/crate key give\|take <player> <crate> <amount>` | `neoessentials.crate.admin` | Adjust a player's virtual key balance |
| `/crate key giveitem <player> <crate> <amount>` | `neoessentials.crate.admin` | Give real, tradeable physical key item(s) |
| `/crate admin create <id> <displayName>` | `neoessentials.crate.admin` | Define a new crate |
| `/crate admin delete <crate>` | `neoessentials.crate.admin` | Delete a crate |
| `/crate admin addreward <crate> <weight>` | `neoessentials.crate.admin` | Add your held item as a reward |
| `/crate admin setkey <crate>` | `neoessentials.crate.admin` | Set the crate's key item to your held item |
| `/crate admin setchatname <crate> <name>` | `neoessentials.crate.admin` | Set the plain chat-message display name |
| `/crate admin setkeyname <crate> <name>` | `neoessentials.crate.admin` | Set the key item's display name |
| `/crate admin setanimation <crate> <type>` | `neoessentials.crate.admin` | `scroll`\|`sequential`\|`instant` |
| `/crate admin setblock <crate>` / `removeblock` | `neoessentials.crate.admin` | Physical block placement (see above) |
| `/crate admin reload` | `neoessentials.crate.admin` | Reload `crates.json`. `/neoe reload` reloads it too. |

### Restricting specific crates to specific ranks

A key alone is normally enough to open any crate: `neoessentials.crate.open` is granted to every
player by default, and keys only come from admins. Deny it with `-neoessentials.crate.open` to
stop a group opening crates at all. It doesn't distinguish *which* crate. To additionally gate individual crates (e.g. keep a "legendary"
crate VIP-only even if a lower rank somehow gets a key for it), set
`crateSettings.permission-based-crate-open: true` in `config.json`, then grant
`neoessentials.crate.open.<crateId>` per rank (e.g. `neoessentials.crate.open.legendary`).
This is off by default, so turning it on is required before any per-crate node has any effect.

### Reward items respect the item-spawn blacklist

A crate reward's item is still subject to `items.item-spawn-blacklist` and
`items.permission-based-item-spawn` (see [Permission Nodes, Per-item (spawnitem)
nodes](PermissionSystem.md#per-item-spawnitem-nodes)), the same gate `/item` and `/give`
respect. If a player wins a blacklisted or permission-gated item, that item is withheld with a
chat notice and the attempt is logged. Any reward commands or the rare-reward broadcast still
run normally.

## Where crate data is kept

- Crate definitions: `config/neoessentials/crates.json`.
- Keys, rewards still to hand over and crate blocks: the journal `neoessentials/crates/journal/`,
  one text line per key given, taken or used, per reward won and handed over, and per crate block
  set or removed. This is local to each server, also with MySQL.
- A reward is written as won when the crate opens and as handed over before it is given. A crash
  or disconnect in between leaves it waiting, and it is handed over at the next join. Closing the
  opening screen early hands it over at once.
- At the first start the old `crate_keys`, `crate_blocks`, `crate_block_holograms` and
  `crate_history` records are imported once and only read. Reports are in
  `neoessentials/crates/imports/`. On servers sharing MySQL only one server imports the old keys.
  See [Economy System](EconomySystem#first-start-import-of-the-old-data).

## Placeholders

`{crate_keys:<crateId>}`: the viewing player's own key balance for that crate.

---

*Back to [Wiki Home](Home) · See also [Votifier](votifier)*
