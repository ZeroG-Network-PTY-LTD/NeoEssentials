# Item Management

> **Version:** 1.0.7 · **Last verified:** 2026-11-29

---

## Overview

Item management commands for repair, disposal, enchanting, inventory management, powertool bindings, and item utilities.

---

## Commands

### Repair & Disposal

| Command | Syntax | Permission | Description |
|---|---|---|---|
| `/repair` | `/repair` | `neoessentials.item.repair` | Repair the item currently held in the main hand (no arguments; no option to repair the whole inventory) |
| `/fix` | alias | same | Alias |
| `/dispose` | `/dispose` | `neoessentials.item.dispose` | Open a disposal chest (items placed are destroyed) |
| `/dispose confirm` · `/dispose cancel` | `/dispose confirm` / `/dispose cancel` | same | Confirm or cancel a pending disposal |
| `/trash` | alias | same | Alias |

### Inventory

| Command | Syntax | Permission | Description |
|---|---|---|---|
| `/clearinventory` | `/clearinventory` | `neoessentials.item.clearinventory` | Clear your own inventory (main, armor, and offhand slots); there is no argument to target another player |
| `/ci` | alias | same | Alias |
| `/clearinv` | alias | same | Alias |
| `/ciconfirmtoggle` | `/ciconfirmtoggle` | `neoessentials.ciconfirmtoggle` | Toggle confirmation prompt for `/ci` (own dedicated node, distinct from `neoessentials.item.clearinventory`) |
| `/clearinventoryconfirmtoggle` | alias | same | Alias |
| `/invsee` | `/invsee <player>` | `neoessentials.invsee` | View a player's inventory (read-only) |
| `/inv` | alias | same | Alias |
| `/invseeedit` | `/invseeedit <player>` | `neoessentials.invsee.edit` | View and **edit** a player's inventory |
| `/enderchest` | `/enderchest [player]` | `neoessentials.enderchest` | View a player's ender chest (read-only) |
| `/ec` | alias | same | Alias |
| `/enderchestedit` | `/enderchestedit <player>` | `neoessentials.enderchest.edit` | View and **edit** a player's ender chest |
| `/ecedit` | alias | same | Alias |
| `/condense` | `/condense [item]` | `neoessentials.condense` | Compact loose items to storage blocks |

> **Security fix (build.40):** Prior to build.40, `/inv` and `/ec` were registered as Brigadier `redirect()` nodes with no `requires()` predicate, which meant any player could bypass permission checks and open another player's inventory or ender chest. This has been fixed. Each alias now carries its own permission check.
>
> `neoessentials.invsee` and `neoessentials.enderchest` are granted to the default **mod** group by default.

### Item Customisation

| Command | Syntax | Permission | Description |
|---|---|---|---|
| `/itemname` | `/itemname [name\|-]` | `neoessentials.itemname` | Rename held item (omit or `-` to clear) |
| `/rename` | alias | same | Alias |
| `/itemlore` | `/itemlore add <text>` · `/itemlore set <line> <text>` · `/itemlore remove <line>` · `/itemlore clear` | `neoessentials.itemlore` | Edit the lore lines of the held item. `add` appends a line, `set` replaces a numbered line, `remove` deletes a numbered line, and `clear` removes all lore. |
| `/more` | `/more [amount]` | `neoessentials.more` | Fill held stack to max |
| `/hat` | `/hat` | `neoessentials.hat` | Wear held item as helmet |
| `/item` | `/item <id> [amount]` | `neoessentials.item` | Give yourself an item by registry ID |
| `/i` | alias | same | Alias |
| `/skull` | `/skull [player]` | `neoessentials.skull` | Get a player head item |

`/item` respects `items.item-spawn-blacklist` (items that can never be spawned this way, even
with permission. The default list includes `minecraft:bedrock` and `minecraft:barrier`) and the
opt-in `items.permission-based-item-spawn` mode, which additionally requires a per-item
`neoessentials.item.spawn.<namespace>.<item>` permission (or a `<namespace>.*` wildcard).
`/give` enforces the same two checks. See [Permission System](PermissionSystem#dynamic-nodes).

### Enchanting

| Command | Syntax | Permission | Description |
|---|---|---|---|
| `/enchant` | `/enchant <enchantment> [level]` | `neoessentials.item.enchant` | Enchant held item (overrides vanilla `/enchant`) |
| `/enchant <player> <enchantment> [level]` | `/enchant <player> <enchantment> [level]` | `neoessentials.item.enchant.others` | Enchant another player's held item |
| `/ench` | alias for `/enchant` | same | Alias |
| `/enchanthand` | `/enchanthand <enchantment> [level]` | `neoessentials.item.enchant` | Hand-only enchant command, gated independently of `/enchant` (its own command toggle, `enchanthand`, in `config.json`) |
| `/potion` | `/potion add <effect> [duration] [amplifier]` · `/potion clear` | `neoessentials.potion` | Edit potion effects on held potion. Duration is `1` to `1000000` and amplifier is `0` to `255`. There is no `remove` subcommand, so use `clear` to remove all effects. |

`neoessentials.item.enchant.unsafe` allows enchant levels/combinations beyond vanilla limits. `neoessentials.item.enchant.any` allows enchanting item types the enchantment wouldn't normally apply to. Both are checked internally by `/enchant`. They aren't separate commands.

Set `items.permission-based-enchant-type: true` in `config.json` to additionally require a per-enchantment `neoessentials.item.enchant.with.<namespace>.<enchantment>` permission (or a `<namespace>.*` wildcard). For example, reserve `neoessentials.item.enchant.with.minecraft.mending` for a VIP rank while everyone keeps the base permission for ordinary enchants. Off by default.

Set `items.permission-based-potion-effect: true` in `config.json` for the same customization on `/potion add`. This adds a per-effect `neoessentials.potion.with.<namespace>.<effect>` permission (or a `<namespace>.*` wildcard) that gates which mob effects a rank can bottle, e.g. reserving `neoessentials.potion.with.minecraft.instant_damage` for staff. Off by default.

### Item Config (`config.json` → `items`)

| Key | Type | Default | Description |
|---|---|---|---|
| `items.permission-based-item-spawn` | boolean | `false` | Require `neoessentials.item.spawn.<namespace>.<item>` (or a wildcard) to spawn items with `/item` and `/give` |
| `items.item-spawn-blacklist` | list of item IDs | includes `minecraft:bedrock`, `minecraft:barrier` | Items that can never be spawned with `/item` or `/give`, even with permission |
| `items.unsafe-enchantments` | boolean | `true` | Allow enchant levels beyond vanilla limits |
| `items.max-unsafe-enchantment-level` | integer | `32767` | Highest level allowed when `unsafe-enchantments` is `true` |
| `items.permission-based-enchant-type` | boolean | `false` | Require a per-enchantment `neoessentials.item.enchant.with.<namespace>.<enchantment>` permission |
| `items.permission-based-potion-effect` | boolean | `false` | Require a per-effect `neoessentials.potion.with.<namespace>.<effect>` permission for `/potion add` |
| `items.permission-based-effect-type` | boolean | `false` | Require a per-effect `neoessentials.effect.with.<namespace>.<effect>` permission for `/effect` |
| `items.oversized-stacksize` | integer | `64` | Maximum stack size for oversized stacks |
| `items.default-stack-size` | integer | `-1` | Default stack size for all items. `-1` uses vanilla behaviour. |

### Powertool

| Command | Syntax | Permission | Description |
|---|---|---|---|
| `/powertool` | `/powertool <command>` | `neoessentials.item.powertool` | Bind a command to held item type |
| `/powertool remove` | `/powertool remove` | same | Remove powertool from held item |
| `/powertool list` | `/powertool list` | same | List all your powertool bindings |
| `/ptool` | alias | same | Alias (full command tree, not just an alias name) |
| `/powertooltoggle` | `/powertooltoggle` | *(none, open to any player)* | Toggle all powertools on/off |
| `/ptt` | alias | same | Alias |
| `/powertoollist` | `/powertoollist` | `neoessentials.powertoollist` | List active powertool bindings |
| `/ptlist` | alias | same | Alias |

> **Note:** `/powertooltoggle` and `/ptt` have no dedicated permission node. Any player who can run commands can toggle their own powertools on/off. `/powertoollist`/`/ptlist` use a separate `neoessentials.powertoollist` node, distinct from `neoessentials.item.powertool` (which gates binding/removing/listing via the `/powertool` command itself).

**How powertools work:**
- Bindings are stored by **item type** (not slot). The command travels with the item regardless of which inventory slot it's in.
- Right-clicking with the item (on a block, mob, or in air) executes the bound command as you.
- `/powertooltoggle` globally enables/disables all your powertools without removing bindings.
- Use `@p <command>` syntax to execute the command on all other online players.

**Command Safety Filter**

Before a command is accepted by `/powertool`, NeoEssentials runs it through a safety check.
If the command is rejected you will see:

```
Command contains potentially dangerous operations. Enable 'allowUnsafeCommands' in config to use this command.
```
or
```
Command contains unsafe characters. Enable 'allowUnsafeCommands' in config to use special characters.
```

**Commands that work without any config change** (common examples):

| Command | Notes |
|---|---|
| `/give @s minecraft:diamond 1` | Standard item give |
| `/effect give @s minecraft:speed 30 1` | Potion effect |
| `/gamemode creative` | Mode switch |
| `/say Hello` | Chat message |
| `/neoe heal` | NeoEssentials shortcut |

**Commands blocked when `allowUnsafeCommands` is `false`:**

| Command | Blocked because |
|---|---|
| `/tp ~ 100 ~` | Contains `~` (relative coords) |
| `/tp ~0 ~10 ~0` | Contains `~` |
| `/execute as @a run ...` | Contains `@` |
| `/tellraw @a {"text":"hi"}` | Contains `@` and `{` |
| `/give @s shulker_box{Items:[]}` | Contains `@` and `{` |

> **`allowUnsafeCommands` ships `true` by default.** The patterns above are **not** blocked out
> of the box. Set it to `false` if you want powertool bindings restricted to the simpler patterns
> in the "works without any config change" table above. Leave it `true` (the default) to allow
> the full range of commands, including relative coordinates and selectors, in a powertool
> binding.
>
> - **Split config mode:** `config/neoessentials/security.json` → `security.allowUnsafeCommands`
> - **Monolithic mode:** `config/neoessentials/config.json` → `security.allowUnsafeCommands`

Then run `/neoe reload`. No restart needed.

> ℹ️ Full details, all blocked patterns, and security advice are in [SplitConfigs, Security Configuration](SplitConfigs#security-configuration-securityjson).

### Portable Workstations

| Command | Permission | Description |
|---|---|---|
| `/anvil` | `neoessentials.anvil` | Open portable anvil |
| `/workbench` / `/crafting` / `/craft` | `neoessentials.crafting` | Open portable crafting table |
| `/grindstone` | `neoessentials.grindstone` | Open portable grindstone |
| `/smithing` | `neoessentials.smithing` | Open portable smithing table |
| `/stonecutting` / `/stonecutter` | `neoessentials.stonecutting` | Open portable stonecutter |
| `/loom` | `neoessentials.loom` | Open portable loom |
| `/cartography` | `neoessentials.cartography` | Open portable cartography table |

---

*Back to [Wiki Home](Home)*
