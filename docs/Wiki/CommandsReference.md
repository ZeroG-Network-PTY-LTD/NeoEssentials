# NeoEssentials Complete Commands Reference

> **Last Updated:** 2026-11-29 · **Version:** 1.0.8
> All commands are prefixed with `/`. Permission nodes generally follow a `neoessentials.<node>`
> pattern, but **not always**. As of build.16, `/help <command>` in-game shows each command's
> real permission node, which is the authoritative source if this table and `/help` disagree.
> `🔒` = op-only by default · `✅` = available to all players by default
> Square brackets `[x]` = optional · Angle brackets `<x>` = required · `|` = or
>
> ⚠️ **Verification status:** command names, aliases and the root-level permission checks were
> cross-checked against the source on 2026-11-29. Subcommand-level permission nodes and the
> default columns were **not** fully re-audited, so treat them as a guide. `/help <command>`
> in-game is the reliable source.

---

## 📋 Table of Contents

1. [Economy](#economy)
2. [Teleportation](#teleportation)
3. [Homes](#homes)
4. [Warps](#warps)
5. [Spawn](#spawn)
6. [Player State & Admin Tools](#player-state--admin-tools)
7. [Server Admin](#server-admin)
8. [Moderation](#moderation)
9. [Chat & Messaging](#chat--messaging)
10. [Kits](#kits)
11. [Items](#items)
12. [Worth & Sell](#worth--sell)
13. [Utility](#utility)
14. [AFK](#afk)
15. [Web Dashboard](#web-dashboard)
16. [Permissions Management](#permissions-management)
17. [Mod Root Commands](#mod-root-commands)
18. [Miscellaneous](#miscellaneous)

---

## Economy

| Command | Syntax | Permission | Default | Description |
|---|---|---|---|---|
| `/balance` | `/balance [player]` | `neoessentials.economy.balance` (own), `neoessentials.economy.balance.others` (others) | ✅ | Check own or another player's balance |
| `/bal`, `/money` | `/bal` | `neoessentials.economy.balance` | ✅ | Own balance only |
| `/pay` | `/pay <player> <amount>` | `neoessentials.economy.pay` | ✅ | Send money (offline players need `neoessentials.economy.pay.offline`) |
| `/p` | alias for `/pay` | same | ✅ | Alias |
| `/paytoggle` | `/paytoggle` | `neoessentials.economy.pay.toggle` or `neoessentials.economy.paytoggle` | ✅ | Toggle receiving payments |
| `/baltop` | `/baltop [page]` | `neoessentials.economy.baltop` | ✅ | View top player balances |
| `/balancetop` | alias for `/baltop` | same | ✅ | Alias |
| `/btop` | alias for `/baltop` | same | ✅ | Alias |
| `/eco` | `/eco give\|take\|set <player> <amount>`, `/eco reset <player>`, `/eco history [player]` | `neoessentials.economy.eco` | 🔒 | Admin economy management. `<player>` is a name (online or offline) or a selector such as `@p` or `@a` (OP 2, command blocks, console) |
| `/economy` | alias for `/eco` | same | 🔒 | Alias |
| `/bank` | `/bank tx <number>`, `/bank statement <player> [count]` | `neoessentials.economy.bank.lookup` | 🔒 | Look up bank transactions and statements |
| `/bank undo` | `/bank undo <number>` | `neoessentials.economy.bank.lookup` + `neoessentials.economy.bank.undo` | 🔒 | Pay a transaction back |
| `/payconfirmtoggle` | `/payconfirmtoggle` | `neoessentials.payconfirmtoggle` | ✅ | Toggle a confirmation prompt before sending a payment: with it on, repeat the same `/pay` within 30 seconds to send it. Off by default, kept over restarts |

> Sign shops (`/chestshop`), NPC shops (`/npcshop`), the auction house (`/ah`) and `/vault` are
> listed with their permissions on the [Economy System](EconomySystem) page.

> **v1.0.6+:** `/baltop` now sits alongside a generalized `/leaderboard` (alias `/lb`) command
> covering money, kills, mob kills, playtime, any vanilla-tracked stat, and custom
> admin-defined boards. See [Leaderboard System](LeaderboardSystem) for the full command table.
> The sidebar scoreboard (`/scoreboard`) is documented separately
> at [Scoreboard System](ScoreboardSystem).

---

## Teleportation

### Player Teleport
| Command | Syntax | Permission | Default | Description |
|---|---|---|---|---|
| `/tp` | `/tp <player>` or `/tp <x> <y> <z>` | `neoessentials.teleport.tp` | 🔒 | Teleport self to a player or coordinates |
| `/tp` (others) | `/tp <player> <target>` | `neoessentials.teleport.tp` + `.others` | 🔒 | Forcibly move another player, needs both nodes |
| `/tphere` | `/tphere <player>` | `neoessentials.teleport.tphere` | 🔒 | Teleport a player to you |
| `/tpall` | `/tpall` | `neoessentials.teleport.admin.tpall` | 🔒 | Teleport all players to you |
| `/tppos` | `/tppos <x> <y> <z>` | `neoessentials.teleport.tppos` | 🔒 | Teleport to exact coordinates |
| `/tpo` | `/tpo <player>` | `neoessentials.teleport.admin.tpo` | 🔒 | Teleport to player, bypassing their tptoggle |
| `/tpohere` | `/tpohere <player>` | `neoessentials.teleport.tpohere` | 🔒 | Bring player here, bypassing tptoggle |
| `/tpoffline` | `/tpoffline <player>` | `neoessentials.teleport.tpoffline` | 🔒 | Teleport to an offline player's last position |
| `/back` | `/back` | `neoessentials.teleport.back` | ✅ | Return to previous location |
| `/top` | `/top` | `neoessentials.teleport.top` | 🔒 | Teleport to the highest block above you |
| `/jump` | `/jump` | `neoessentials.teleport.jump` | 🔒 | Teleport to the block you are looking at |
| `/jumpto` | alias for `/jump` | same | 🔒 | Alias |

### Teleport Requests
| Command | Syntax | Permission | Default | Description |
|---|---|---|---|---|
| `/tpa` | `/tpa <player>` | `neoessentials.teleport.request.tpa` | ✅ | Request to teleport to a player |
| `/tpahere` | `/tpahere <player>` | `neoessentials.teleport.request.tpahere` | ✅ | Request a player teleport to you |
| `/tpaccept` | `/tpaccept` | `neoessentials.teleport.request.accept` | ✅ | Accept a pending teleport request |
| `/tpdeny` | `/tpdeny` | `neoessentials.teleport.request.deny` | ✅ | Deny a pending teleport request |
| `/tpcancel` | `/tpcancel` | `neoessentials.teleport.request.cancel` | ✅ | Cancel your outgoing teleport request |

### Random Teleport
| Command | Syntax | Permission | Default | Description |
|---|---|---|---|---|
| `/tpr` | `/tpr [location]` | `neoessentials.teleport.tpr` | ✅ | Teleport to a random location |
| `/rtp` | alias for `/tpr` | same | ✅ | Alias |
| `/randomtp` | alias for `/tpr` | same | ✅ | Alias |
| `/randomteleport` | alias for `/tpr` | same | ✅ | Alias |
| `/settpr` | `/settpr <name>` | `neoessentials.teleport.settpr` | 🔒 | Admin: set the random-teleport centre for a named slot at your location |

---

## Homes

| Command | Syntax | Permission | Default | Description |
|---|---|---|---|---|
| `/home` | `/home [name]` | `neoessentials.teleport.home` | ✅ | Teleport to your home (or named home) |
| `/sethome` | `/sethome [name]` | `neoessentials.teleport.home.set` | ✅ | Set your home at current location |
| `/delhome` | `/delhome [name]` | `neoessentials.teleport.home.delete` | ✅ | Delete a home |
| `/deletehome` | alias for `/delhome` | same | ✅ | Alias |
| `/homes` | `/homes` | `neoessentials.teleport.home.list` | ✅ | List all your homes |

---

## Warps

### Server Warps
| Command | Syntax | Permission | Default | Description |
|---|---|---|---|---|
| `/warp` | `/warp <name>` | `neoessentials.teleport.warp` | ✅ | Teleport to a named warp |
| `/setwarp` | `/setwarp <name>` | `neoessentials.teleport.warp.create` | 🔒 | Create a warp at current location |
| `/delwarp` | `/delwarp <name>` | `neoessentials.teleport.warp.delete` | 🔒 | Delete a warp |
| `/warps` | `/warps [page]` | `neoessentials.teleport.warp.list` | ✅ | List all available warps |
| `/warpinfo` | `/warpinfo <name>` | `neoessentials.warpinfo` | 🔒 | Show warp coordinates and world |

### Player Warps
| Command | Syntax | Permission | Default | Description |
|---|---|---|---|---|
| `/pwarp` | `/pwarp <name>` | `neoessentials.teleport.pwarp` | ✅ | Teleport to a player warp |
| `/setpwarp` | `/setpwarp <name>` | `neoessentials.teleport.pwarp.create` | ✅ | Create your own player warp |
| `/delpwarp` | `/delpwarp <name>` | `neoessentials.teleport.pwarp.delete` | ✅ | Delete one of your player warps |
| `/pwarps` | `/pwarps` | `neoessentials.teleport.pwarp.list` | ✅ | List your player warps |

---

## Spawn

| Command | Syntax | Permission | Default | Description |
|---|---|---|---|---|
| `/spawn` | `/spawn` | `neoessentials.teleport.spawn` | ✅ | Teleport to server spawn |
| `/setspawn` | `/setspawn` | `neoessentials.teleport.spawn.set` | 🔒 | Set the server spawn at your location |

---

## Player State & Admin Tools

| Command | Syntax | Permission | Default | Description |
|---|---|---|---|---|
| `/fly` | `/fly [on\|off]` or `/fly <player> [on\|off]` | `neoessentials.fly` / `.fly.others` | 🔒 | Toggle flight mode |
| `/god` | `/god [on\|off]` or `/god <player> [on\|off]` | `neoessentials.god` / `.god.others` | 🔒 | Toggle invincibility (god mode) |
| `/heal` | `/heal [player]` | `neoessentials.heal` / `.heal.others` | 🔒 | Restore full health, hunger, saturation, clear effects |
| `/feed` | `/feed [player]` | `neoessentials.feed` / `.feed.others` | 🔒 | Restore full hunger and saturation |
| `/speed` | `/speed [walk\|fly] <0-10> [player]` | `neoessentials.speed` / `.speed.others` | 🔒 | Set walk or fly speed (0-10 scale) |
| `/ext` | `/ext [player]` | `neoessentials.ext` / `.ext.others` | ✅ (self) 🔒 (others) | Extinguish fire on a player |
| `/extinguish` | alias for `/ext` | same | ✅ | Alias |
| `/burn` | `/burn <player> [seconds]` | `neoessentials.burn` | 🔒 | Set a player on fire (default 10s) |
| `/give` | `/give <player> <item> [amount]` | `neoessentials.give` (+ `.others`) | 🔒 | Give items to a player |
| `/more` | `/more [amount]` | `neoessentials.more` | 🔒 | Fill held item stack to max (or set amount) |
| `/hat` | `/hat` | `neoessentials.hat` | 🔒 | Wear held item as helmet |
| `/exp` | `/exp [show\|set\|give] [amount] [player]` | `neoessentials.exp` + sub-nodes | ✅ (show) 🔒 (set/give) | Manage player experience |
| `/xp` | alias for `/exp` | same | ✅ | Alias |
| `/sudo` | `/sudo <player> <command>` | `neoessentials.sudo` | 🔒 | Execute a command as another player |
| `/playtime` | `/playtime [player]` | `neoessentials.playtime` / `.playtime.others` | ✅ | View how long a player has played |

---

## Server Admin

| Command | Syntax | Permission | Default | Description |
|---|---|---|---|---|
| `/broadcast` | `/broadcast <message>` | `neoessentials.broadcast` | 🔒 | Broadcast a coloured message to all players |
| `/bc` | alias for `/broadcast` | same | 🔒 | Alias |
| `/announce` | alias for `/broadcast` | same | 🔒 | Alias |
| `/time` | `/time [set\|add] <value>` | `neoessentials.time` / `.time.set` | 🔒 | Get or set world time (names: day/noon/night/midnight etc.) |
| `/day` | `/day` | `neoessentials.time.set` | 🔒 | Set time to day (1000 ticks) |
| `/night` | `/night` | `neoessentials.time.set` | 🔒 | Set time to night (13000 ticks) |
| `/weather` | `/weather <sun\|clear\|storm\|rain\|thunder> [seconds]` | `neoessentials.weather` | 🔒 | Set world weather (clear is an alias of sun, rain is an alias of storm) |
| `/sun` | `/sun` | `neoessentials.weather` | 🔒 | Set weather to clear |
| `/storm` | `/storm` | `neoessentials.weather` | 🔒 | Set weather to rain/storm |
| `/thunder` | `/thunder` | `neoessentials.weather` | 🔒 | Set weather to thunderstorm |
| `/kill` | `/kill <player>` | `neoessentials.kill` | 🔒 | Kill a player (respects `neoessentials.kill.exempt`) |
| `/gamemode` | `/gamemode <survival\|creative\|adventure\|spectator\|0-3> [player]` | `neoessentials.gamemode` / `.gamemode.others` | 🔒 | Change player gamemode |
| `/gms` | `/gms [player]` | `neoessentials.gamemode` | 🔒 | Switch to Survival mode |
| `/gmc` | `/gmc [player]` | `neoessentials.gamemode` | 🔒 | Switch to Creative mode |
| `/gma` | `/gma [player]` | `neoessentials.gamemode` | 🔒 | Switch to Adventure mode |
| `/gmsp` | `/gmsp [player]` | `neoessentials.gamemode` | 🔒 | Switch to Spectator mode |
| `/backup` | `/backup` | `neoessentials.backup` | 🔒 | Trigger a server backup |
| `/nuke` | `/nuke [player...]` | `neoessentials.nuke` | 🔒 | Rain TNT down on the named player(s), or on all online players if no target is given |

---

## Moderation

### Banning
| Command | Syntax | Permission | Default | Description |
|---|---|---|---|---|
| `/ban` | `/ban <player> [reason]` | `neoessentials.moderation.ban` | 🔒 | Permanently ban a player |
| `/tempban` | `/tempban <player> <duration> [reason]` | `neoessentials.moderation.tempban` | 🔒 | Temporarily ban a player (e.g. `1h`, `7d`) |
| `/unban` | `/unban <player>` | `neoessentials.moderation.unban` | 🔒 | Unban a player |
| `/banip` | `/banip <player\|ip>` | `neoessentials.moderation.banip` | 🔒 | Ban a player's IP address |
| `/unbanip` | `/unbanip <ip>` | `neoessentials.moderation.unbanip` | 🔒 | Unban an IP address |
| `/banlist` | `/banlist [page]` | `neoessentials.moderation.banlist` | 🔒 | View all banned players |
| `/tempbanip` | `/tempbanip <ip> <duration> [reason]` | `neoessentials.moderation.tempbanip` | 🔒 | Temporarily ban an IP address |

### Kicking & Muting
| Command | Syntax | Permission | Default | Description |
|---|---|---|---|---|
| `/kick` | `/kick <player> [reason]` | `neoessentials.moderation.kick` | 🔒 | Kick a player from the server |
| `/kickall` | `/kickall [reason]` | `neoessentials.moderation.kickall` | 🔒 | Kick all online players |
| `/mute` | `/mute <player> [duration] [reason]` | `neoessentials.chat.mute` (checked inside the command) | 🔒 | Mute a player |
| `/unmute` | `/unmute <player>` | `neoessentials.chat.mute` (checked inside the command) | 🔒 | Unmute a player |
| `/mutelist` | `/mutelist` | `neoessentials.chat.mute` (checked inside the command) | 🔒 | List all muted players |

> ⚠️ Unlike the other moderation commands, `/mute`, `/unmute` and `/mutelist` have **no root
> permission gate**. Anyone can see and run them in `/help`. The `neoessentials.chat.mute` check
> happens inside each command body, so unauthorized players are refused at run time. Do not rely
> on `/help` to hide them.

### Jail
| Command | Syntax | Permission | Default | Description |
|---|---|---|---|---|
| `/jail` | `/jail <player> [jail] [reason]` | `neoessentials.moderation.jail` | 🔒 | Jail a player indefinitely |
| `/jailfor` | `/jailfor <player> <duration> [jail] [reason]` | `neoessentials.moderation.jail` | 🔒 | Jail a player for a duration |
| `/unjail` | `/unjail <player>` | `neoessentials.moderation.unjail` | 🔒 | Release a player from jail |
| `/setjail` | `/setjail <name>` | `neoessentials.moderation.setjail` | 🔒 | Create a jail at current location |
| `/deljail` | `/deljail <name>` | `neoessentials.moderation.setjail` | 🔒 | Delete a jail location (shares `setjail`'s node, not a separate `.deljail`) |
| `/jaillist` | `/jaillist` | `neoessentials.moderation.jaillist` | 🔒 | List all jail locations and jailed players |
| `/jails` | alias for `/jaillist` | same | 🔒 | Alias |
| `/jailinfo` | `/jailinfo <name>` | `neoessentials.moderation.jailinfo` | 🔒 | Show info about a specific jail |
| `/togglejail` | `/togglejail <player>` | `neoessentials.moderation.jail` | 🔒 | Toggle a player's jailed state |

### Freeze & Vanish
| Command | Syntax | Permission | Default | Description |
|---|---|---|---|---|
| `/freeze` | `/freeze <player>` | `neoessentials.moderation.freeze` | 🔒 | Freeze a player in place |
| `/unfreeze` | `/unfreeze <player>` | `neoessentials.moderation.unfreeze` | 🔒 | Unfreeze a player |
| `/freezeall` | `/freezeall` | `neoessentials.moderation.freezeall` | 🔒 | Freeze all online players |
| `/unfreezeall` | `/unfreezeall` | `neoessentials.moderation.unfreezeall` | 🔒 | Unfreeze all players |
| `/freezelist` | `/freezelist` | `neoessentials.moderation.freezelist` | 🔒 | List all frozen players |
| `/vanish` | `/vanish [on\|off]` | `neoessentials.moderation.vanish` | 🔒 | Toggle vanish mode (invisible to other players) |
| `/v` | alias for `/vanish` | same | 🔒 | Alias |
| `/unvanish` | `/unvanish` | `neoessentials.moderation.vanish` | 🔒 | Disable vanish mode |
| `/vanishlist` | `/vanishlist` | `neoessentials.moderation.vanishlist` | 🔒 | List all vanished players |

### Warnings, Notes & Reports
| Command | Syntax | Permission | Default | Description |
|---|---|---|---|---|
| `/warn` | `/warn <player> [reason]` | `neoessentials.moderation.warn` | 🔒 | Issue a warning to a player |
| `/warnings` | `/warnings <player>` | `neoessentials.moderation.warnings` | 🔒 | View a player's warnings |
| `/clearwarnings` | `/clearwarnings <player>` | `neoessentials.moderation.warn` | 🔒 | Clear all warnings for a player |
| `/removewarn` | `/removewarn <player> <warnId>` | `neoessentials.moderation.warn` | 🔒 | Remove a single warning by ID |
| `/note` | `/note <player> <text>` | `neoessentials.moderation.note` | 🔒 | Add a staff note to a player's record |
| `/notes` | `/notes <player>` | `neoessentials.moderation.notes` | 🔒 | View a player's staff notes |
| `/removenote` | `/removenote <player> <noteId>` | `neoessentials.moderation.note` | 🔒 | Remove a staff note by ID |
| `/report` | `/report <player> <reason>` | `neoessentials.moderation.report` | ✅ | Report a player, even while staff are offline |
| `/reports` | `/reports` | `neoessentials.moderation.reports` | 🔒 | View the pending report queue |
| `/reviewreport` | `/reviewreport <id> <accept\|dismiss> [notes]` | `neoessentials.moderation.reports` | 🔒 | Accept or dismiss a report |
| `/modhistory` | `/modhistory <player>` | `neoessentials.moderation.history` | 🔒 | View a player's full moderation history (bans, mutes, kicks, warns) |
| `/history` | alias for `/modhistory` | same | 🔒 | Alias |

See [Moderation System](ModerationSystem) for full details on history/audit trails and the pluggable storage backend (`storage.type` in `config.json`, or `main.json` in split mode).

---

## Chat & Messaging

| Command | Syntax | Permission | Default | Description |
|---|---|---|---|---|
| `/msg` | `/msg <player> <message>` | `neoessentials.chat.msg` (checked inside the command) | ✅ | Send a private message to a player |
| `/tell` | alias for `/msg` | same | ✅ | Alias |
| `/whisper` | alias for `/msg` | same | ✅ | Alias |
| `/message` | alias for `/msg` | same | ✅ | Alias |
| `/w` | alias for `/msg` | same | ✅ | Alias |
| `/reply` | `/reply <message>` | `neoessentials.chat.reply` (checked inside the command) | ✅ | Reply to the last private message received |
| `/r` | alias for `/reply` | same | ✅ | Alias |
| `/msgtoggle` | `/msgtoggle [on\|off] [player]` | `neoessentials.chat.msgtoggle` (checked inside the command) | ✅ | Toggle receiving private messages |
| `/socialspy` | `/socialspy [on\|off]` | `neoessentials.chat.socialspy` (checked inside the command) | 🔒 | See all private messages between players |
| `/ignore` | `/ignore <player>` | `neoessentials.chat.ignore` (checked inside the command) | ✅ | Ignore a player's messages |
| `/unignore` | `/unignore <player>` | `neoessentials.chat.ignore` (checked inside the command) | ✅ | Stop ignoring a player |
| `/mail` | `/mail read [page]\|send <player> <msg>\|sendtemp <player> <duration> <msg>\|sendall <msg>\|sendtempall <duration> <msg>\|delete <id>\|clear [index\|player [index]]\|clearall` | `neoessentials.mail` (send/sendtemp need `.mail.send`/`.mail.sendtemp`; sendall/sendtempall need `.mail.sendall`/`.mail.sendtempall`; clear-others needs `.mail.clear.others`; clearall needs `.mail.clearall`) | ✅ (own mailbox) 🔒 (sendall/sendtempall/clearall/clear-others) | In-game mail system |
| `/helpop` | `/helpop <message>` | `neoessentials.helpop` | ✅ | Send a help request to all online staff |
| `/ac` | alias for `/helpop` | same | ✅ | Alias |
| `/amsg` | alias for `/helpop` | same | ✅ | Alias |

> ⚠️ `/msg`, `/reply`, `/msgtoggle`, `/socialspy`, `/ignore`, `/unignore` and their aliases have
> **no root permission gate**, so every player can see and run them. Their `neoessentials.chat.*`
> nodes are checked inside the command body and refuse unauthorized players at run time. The
> "🔒" markers above describe the intended default, not a guarantee enforced by `/help`.
> `/mail` and `/helpop` do have a real root permission.

---

## Kits

| Command | Syntax | Permission | Default | Description |
|---|---|---|---|---|
| `/kit` | `/kit [name] [player]` | `neoessentials.kits.use` | ✅ | Claim a kit (respects cooldown) |
| `/kits` | `/kits [page]` | `neoessentials.kits.list` | ✅ | List all available kits |
| `/listkits` | alias for `/kits` | same | ✅ | Alias |
| `/createkit` | `/createkit <name> [cooldown]` | `neoessentials.kits.create` | 🔒 | Create a kit from current inventory |
| `/delkit` | `/delkit <name>` | `neoessentials.kits.delete` | 🔒 | Delete a kit |
| `/kitreset` | `/kitreset <kit> [player]` | `neoessentials.kitreset` | 🔒 | Reset a player's kit cooldown |
| `/showkit` | `/showkit <name>` | `neoessentials.showkit` | ✅ | Preview a kit's contents without claiming it |

---

## Items

| Command | Syntax | Permission | Default | Description |
|---|---|---|---|---|
| `/repair` | `/repair [all]` | `neoessentials.item.repair` | 🔒 | Repair held item (or all items with `all`) |
| `/fix` | alias for `/repair` | same | 🔒 | Alias |
| `/enchant` | `/enchant <enchantment> [level]` | `neoessentials.item.enchant` | 🔒 | Enchant held item |
| `/dispose` | `/dispose` | `neoessentials.item.dispose` | ✅ | Open an item disposal chest |
| `/trash` | alias for `/dispose` | same | ✅ | Alias |
| `/clearinventory` | `/clearinventory [player]` | `neoessentials.item.clearinventory` | 🔒 | Clear a player's inventory |
| `/ci` | alias for `/clearinventory` | same | 🔒 | Alias |
| `/clearinventoryconfirmtoggle` | `/clearinventoryconfirmtoggle` | `neoessentials.ciconfirmtoggle` | ✅ | Toggle a confirmation prompt before `/ci` runs |
| `/ciconfirmtoggle` | alias for `/clearinventoryconfirmtoggle` | same | ✅ | Alias |
| `/customtext` | `/customtext <page>` | `neoessentials.customtext` | ✅ | Display a custom server text page |
| `/ctext` | alias for `/customtext` | same | ✅ | Alias |
| `/item` | `/item <id> [amount]` | `neoessentials.item` | 🔒 | Give yourself an item by registry ID |
| `/i` | alias for `/item` | same | 🔒 | Alias |
| `/potion` | `/potion add <effect> [duration] [amp]`, `/potion clear` | `neoessentials.potion` | 🔒 | Edit potion effects on held potion (no "remove" subcommand exists, only add/clear) |
| `/powertool` | `/powertool <command>` or `/powertool clear` | `neoessentials.item.powertool` | 🔒 | Bind a command to held item |
| `/ptool` | alias for `/powertool` | same | 🔒 | Alias (only registered when `commands.ptool` is enabled) |
| `/pt` | `/pt <command>`, `/pt list`, `/pt remove` | `neoessentials.item.powertool` | 🔒 | Short form of `/powertool` (only registered when `commands.pt` is enabled). `/pt` is no longer an alias of `/paytoggle`. |
| `/powertooltoggle` | `/powertooltoggle` | none (player only) | ✅ | Turn all of your powertools on or off |
| `/ptt` | alias for `/powertooltoggle` | none (player only) | ✅ | Alias |
| `/powertoollist` | `/powertoollist` | `neoessentials.powertoollist` | 🔒 | List all your active powertool bindings |
| `/ptlist` | alias for `/powertoollist` | same | 🔒 | Alias |

> **⚠️ Powertool command filter**: by default, commands containing relative coordinates (`~`), `@` selectors, `{...}` NBT, or shell-like characters are blocked.
> Set `allowUnsafeCommands: true` in `security.json` (or `config.json` → `security`) and run `/neoe reload` to unlock all patterns.
> See [Security Configuration](SplitConfigs#security-configuration-securityjson) for the full list of blocked patterns and examples.

### Inventory & Ender Chest
| Command | Syntax | Permission | Default | Description |
|---|---|---|---|---|
| `/invsee` | `/invsee <player>` | `neoessentials.invsee` | 🔒 | View another player's inventory (read-only) |
| `/inv` | alias for `/invsee` | same | 🔒 | Alias |
| `/invseeedit` | `/invseeedit <player>` | `neoessentials.invsee.edit` | 🔒 | View and edit another player's inventory |
| `/enderchest` | `/enderchest <player>` | `neoessentials.enderchest` | 🔒 | View another player's ender chest |
| `/ec` | alias for `/enderchest` | same | 🔒 | Alias |
| `/enderchestedit` | `/enderchestedit <player>` | `neoessentials.enderchest.edit` | 🔒 | View and edit another player's ender chest |
| `/ecedit` | alias for `/enderchestedit` | same | 🔒 | Alias |

> **⚠️ Security note (build.40)**: `/inv` and `/ec` now require explicit permission. Prior to build.40 these aliases
> bypassed permission checks due to a Brigadier redirect registration issue.
> `neoessentials.invsee` and `neoessentials.enderchest` are granted to the **moderator** group by default.
> `neoessentials.invsee.edit` and `neoessentials.enderchest.edit` are **admin-only** (not granted by default).

### Portable Workstations
| Command | Syntax | Permission | Default | Description |
|---|---|---|---|---|
| `/anvil` | `/anvil` | `neoessentials.anvil` | 🔒 | Open portable anvil |
| `/workbench` | `/workbench` | `neoessentials.crafting` | 🔒 | Open portable crafting table |
| `/crafting` | alias for `/workbench` | same | 🔒 | Alias |
| `/craft` | alias for `/workbench` | same | 🔒 | Alias |
| `/grindstone` | `/grindstone` | `neoessentials.grindstone` | 🔒 | Open portable grindstone |
| `/smithing` | `/smithing` | `neoessentials.smithing` | 🔒 | Open portable smithing table |
| `/stonecutting` | `/stonecutting` | `neoessentials.stonecutting` | 🔒 | Open portable stonecutter |
| `/stonecutter` | alias for `/stonecutting` | same | 🔒 | Alias |
| `/loom` | `/loom` | `neoessentials.loom` | 🔒 | Open portable loom |
| `/cartography` | `/cartography` | `neoessentials.cartography` | 🔒 | Open portable cartography table |
| `/cartographytable` | alias for `/cartography` | same | 🔒 | Alias |

---

## Worth & Sell

| Command | Syntax | Permission | Default | Description |
|---|---|---|---|---|
| `/worth` | `/worth [hand\|<item>] [amount]` | `neoessentials.worth` | ✅ | Check the sell value of an item |
| `/sell` | `/sell [hand\|inventory\|all\|<item>] [amount]` | `neoessentials.sell` (+ `neoessentials.sell.hand` or `neoessentials.sell.bulk`) | ✅ | Sell items for money |
| `/setworth` | `/setworth <item id> <price\|remove>` | `neoessentials.setworth` | 🔒 | Set or remove an item's sell price |

---

## Utility

### Per-Player Time & Weather
| Command | Syntax | Permission | Default | Description |
|---|---|---|---|---|
| `/ptime` | `/ptime [reset\|day\|noon\|night\|midnight\|<ticks>] [player]` | `neoessentials.ptime` / `.ptime.others` | 🔒 | Set a client-side time override for a player |
| `/pweather` | `/pweather [reset\|sun\|clear\|storm\|rain] [player]` | `neoessentials.pweather` / `.pweather.others` | 🔒 | Set a client-side weather override for a player |

### Effects & Entities
| Command | Syntax | Permission | Default | Description |
|---|---|---|---|---|
| `/effect` | `/effect <player> <effect\|clear> [duration] [amplifier]` | `neoessentials.effect` | 🔒 | Apply or clear potion effects on a player |
| `/spawnmob` | `/spawnmob <mob> [amount] [player]` | `neoessentials.spawnmob` / `.spawnmob.others` | 🔒 | Spawn entities at a player's location |
| `/mob` | alias for `/spawnmob` | same | 🔒 | Alias |

### Item Utilities
| Command | Syntax | Permission | Default | Description |
|---|---|---|---|---|
| `/unlimited` | `/unlimited [list\|clear\|<item\|hand>] [player]` | `neoessentials.unlimited` / `.unlimited.others` | 🔒 | Toggle infinite item use for a player |
| `/condense` | `/condense [item]` | `neoessentials.condense` | 🔒 | Compress loose items into storage blocks |

---

## Item Customisation & Miscellaneous Commands

| Command | Syntax | Permission | Default | Description |
|---|---|---|---|---|
| `/me` | `/me <action>` | `neoessentials.me` | ✅ | Broadcast an action message to all players |
| `/tptoggle` | `/tptoggle [on\|off] [player]` | `neoessentials.tptoggle` / `.tptoggle.others` | ✅ | Toggle teleport request acceptance |
| `/gc` | `/gc` | `neoessentials.gc` | 🔒 | Show server TPS, memory, uptime, loaded chunks |
| `/mem` | alias for `/gc` | same | 🔒 | Alias |
| `/lightning` | `/lightning [player]` | `neoessentials.lightning` / `.lightning.others` | 🔒 | Strike lightning at look target or player |
| `/smite` | alias for `/lightning` | same | 🔒 | Alias |
| `/skull` | `/skull [player]` | `neoessentials.skull` | 🔒 | Get a player head item |
| `/itemname` | `/itemname [name\|-]` | `neoessentials.itemname` | 🔒 | Rename held item (omit or use `-` to clear) |
| `/rename` | alias for `/itemname` | same | 🔒 | Alias |
| `/itemlore` | `/itemlore add\|set\|remove\|clear [args]` | `neoessentials.itemlore` | 🔒 | Add/set/remove/clear held item lore lines |
| `/remove` | `/remove <type> [radius]` | `neoessentials.remove` | 🔒 | Remove entities in radius (types: all, items, mobs, animals, monsters, arrows, xp, boats, minecarts, tnt, paintings) |
| `/itemdb` | `/itemdb [item]` | `neoessentials.itemdb` | 🔒 | Show registry info for held or named item |

---

## Player Info & Admin Tools

| Command | Syntax | Permission | Default | Description |
|---|---|---|---|---|
| `/seen` | `/seen <player>` | `neoessentials.seen` | ✅ | Show if a player is online with location/ping, or offline |
| `/near` | `/near [radius]` | `neoessentials.near` | ✅ | List players within radius (default 100 blocks, max 500) with distance |
| `/ping` | `/ping [player]` | `neoessentials.ping` / `.ping.others` | ✅ | Show network latency in ms. Green <80ms, yellow <200ms, red otherwise |
| `/playtime` | `/playtime [player]` | `neoessentials.playtime` / `.playtime.others` | ✅ | Show total server play time (hours/minutes/seconds) from vanilla stats |
| `/whois` | `/whois <player>` | `neoessentials.whois` | 🔒 | Show UUID, world, coordinates, gamemode, ping, health and food level |
| `/realname` | `/realname <nickname>` | `neoessentials.realname` | ✅ | Find the real username of a player by their display name/nickname |
| `/sudo` | `/sudo <player> <command>` | `neoessentials.sudo` | 🔒 | Force a player to run a command. Prefix `c:` to send chat. Respects `neoessentials.sudo.exempt` |
| `/suicide` | `/suicide` | `neoessentials.suicide` | ✅ | Kill yourself. Broadcasts death message to all online players |
| `/msgtoggle` | `/msgtoggle [on\|off] [player]` | `neoessentials.msgtoggle` / `.msgtoggle.others` (see the [Chat & Messaging](#chat--messaging) note) | ✅ | Block or allow incoming private messages |
| `/rtoggle` | `/rtoggle [on\|off] [player]` | `neoessentials.rtoggle` / `.rtoggle.others` | ✅ | Toggle whether `/r` replies to the last sender (default on) |
| `/motd` | `/motd` | `neoessentials.motd` (checked inside the command, default true for all players) | ✅ | Show the active message of the day |
| `/motd set` | `/motd set <message>` | `neoessentials.motd.set` | 🔒 | Set the active profile's MOTD text |
| `/motd clear` | `/motd clear` | `neoessentials.motd.set` | 🔒 | Clear the active profile's MOTD |
| `/motd reload` | `/motd reload` | `neoessentials.motd.reload` | 🔒 | Reload all profiles from disk |
| `/motd broadcast` | `/motd broadcast` | `neoessentials.motd.broadcast` | 🔒 | Broadcast active MOTD to all online players |
| `/motd profile list` | `/motd profile list` | `neoessentials.motd.profile` | 🔒 | List all profiles |
| `/motd profile create` | `/motd profile create <name> <message>` | `neoessentials.motd.profile` | 🔒 | Create or overwrite a profile |
| `/motd profile delete` | `/motd profile delete <name>` | `neoessentials.motd.profile` | 🔒 | Delete a profile |
| `/motd profile switch` | `/motd profile switch <name>` | `neoessentials.motd.profile` | 🔒 | Switch the active profile |
| `/motd profile info` | `/motd profile info [name]` | `neoessentials.motd.profile` | 🔒 | Show profile details |
| `/motd rotation enable` | `/motd rotation enable <minutes>` | `neoessentials.motd.rotation` | 🔒 | Enable auto-rotation |
| `/motd rotation disable` | `/motd rotation disable` | `neoessentials.motd.rotation` | 🔒 | Disable auto-rotation |
| `/motd rotation next` | `/motd rotation next` | `neoessentials.motd.rotation` | 🔒 | Rotate to next profile immediately |
| `/rules` | `/rules` | `neoessentials.rules` | ✅ | Show server rules (stored in `config/neoessentials/rules_data.json`) |

> The base `/motd` command has no root permission gate. The `/motd set|clear|reload|broadcast|profile|rotation`
> subcommand permissions above were **not** re-verified in the 2026-11-29 pass, so check them in-game with
> `/help` before relying on them.

---

## World Interaction & Fun Commands

| Command | Syntax | Permission | Default | Description |
|---|---|---|---|---|
| `/fireball` | `/fireball [type] [speed] [ride]` | `neoessentials.fireball.<type>` | 🔒 | Shoot a projectile. Types: fireball, small, large, arrow, skull, egg, snowball, expbottle, dragon, trident, windcharge |
| `/tree` | `/tree <type>` | `neoessentials.tree` | 🔒 | Grow a tree at look target. Types: oak, birch, spruce, jungle, acacia, darkoak, mangrove, cherry, azalea, bigoak, mega_spruce, mega_jungle |
| `/bigtree` | `/bigtree` | `neoessentials.tree` | 🔒 | Grow a large oak tree (alias for `/tree bigoak`) |
| `/break` | `/break` | `neoessentials.break` | 🔒 | Instantly break the looked-at block (no drops). Bedrock requires `neoessentials.break.bedrock` |
| `/ice` | `/ice [player]` | `neoessentials.ice` / `.ice.others` | 🔒 | Freeze a player solid using powder snow freeze ticks |
| `/bottom` | `/bottom` | `neoessentials.bottom` | 🔒 | Teleport to the lowest safe position at your current XZ coordinates |
| `/tpaall` | `/tpaall [player]` | `neoessentials.tpaall` / `.tpaall.others` | 🔒 | Send a tpa-here request to every online player (respects tptoggle) |
| `/broadcastworld` | `/broadcastworld <message>` | `neoessentials.broadcastworld` | 🔒 | Broadcast a coloured message to all players in the sender's current world |
| `/bcastworld` | alias for `/broadcastworld` | same | 🔒 | Alias |
| `/firework` | `/firework clear\|power <0-127>\|fire [amount]\|color <hex[,hex]> [fade:<hex>] [shape:<shape>] [effect:<effect>]` | `neoessentials.firework` (`fire` also needs `neoessentials.firework.fire`) | 🔒 | Edit and launch the firework rocket you are holding |
| `/antioch` | `/antioch` | `neoessentials.antioch` | 🔒 | Spawn a lit TNT at the block you are looking at (any argument also triggers an easter-egg broadcast) |
| `/kittycannon` | `/kittycannon` | `neoessentials.kittycannon` | 🔒 | Launch a kitten |
| `/beezooka` | `/beezooka` | `neoessentials.beezooka` | 🔒 | Launch bees |
| `/rest` | `/rest [player]` | `neoessentials.rest` / `neoessentials.rest.others` | ✅ | Reset your (or another player's) sleep timer, preventing phantom spawns, does not affect world time |

---

## AFK

| Command | Syntax | Permission | Default | Description |
|---|---|---|---|---|
| `/afk` | `/afk [message]` | `neoessentials.afk` | ✅ | Toggle AFK status with optional message |
| `/away` | alias for `/afk` | same | ✅ | Alias |

---

## Web Dashboard

| Command | Syntax | Permission | Default | Description |
|---|---|---|---|---|
| `/dashboard` | `/dashboard` (also `/dashboard link`, `/dashboard login`) | `neoessentials.dashboard.access` | 🔒 | Get a one-time dashboard login link (valid 5 minutes, single use). Your account is made on first login. |
| `/dashboard` (admin) | `/dashboard start\|stop\|restart\|status\|url\|pair "<url>" <code>\|unpair` | `neoessentials.admin.dashboard` (pair/unpair additionally require `neoessentials.dashboard.pair`) | 🔒 | Manage the web dashboard's REST API/WebSocket server and external pairing |
| `/dashboardregister` | (none) | none | ✅ | Removed. Only shows a message pointing to `/dashboard`. Will be removed in a later version. |
| `/apikey` | `/apikey create <label> [role]\|list\|revoke <id>` | `neoessentials.dashboard.apikeys` | 🔒 | Manage long-lived API keys for external dashboard integrations |

See [Web Dashboard](WebDashboard) for the full picture of these four command trees, including
`webDashboard.roleSync` (automatic dashboard-role sync from real in-game permissions) and Minecraft
account linking from the dashboard's own Settings page.

---

## Permissions Management

| Command | Syntax | Permission | Default | Description |
|---|---|---|---|---|
| `/permissions` | `/permissions <user\|group> <action> [args]` | none at the root, each subcommand checks its own permission internally (see below, not re-verified this pass) | 🔒 (by convention) | Manage user and group permissions |
| `/pex` | alias for `/permissions` | same | 🔒 | Alias |
| `/permissions debug` | `/permissions debug <player>` | `neoessentials.permissions.debug` | 🔒 | Full permission resolution trace for a player (see below) |
| `/permissions group … setpriority` | `/permissions group <name> setpriority <value>` | `neoessentials.permissions.group.modify` | 🔒 | Set group priority (−999 to 999; higher = checked first in inheritance) |
| `/permissions group … getpriority` | `/permissions group <name> getpriority` | `neoessentials.permissions.info.group` | 🔒 | Read the current priority of a group |
| `/permissions user … addtemp` | `/permissions user <player> addtemp <node> <duration>` | `neoessentials.permissions.user.temp` | 🔒 | Grant a time-limited permission to a player (e.g. `1d`, `12h`, `30m`) |
| `/permissions user … removetemp` | `/permissions user <player> removetemp <node>` | `neoessentials.permissions.user.temp` | 🔒 | Revoke a temporary permission before it expires |
| `/permissions user … listtemp` | `/permissions user <player> listtemp` | `neoessentials.permissions.info.user` | 🔒 | List all active temporary permissions with time remaining |
| `/permissions group … addtemp` | `/permissions group <name> addtemp <node> <duration>` | `neoessentials.permissions.group.temp` | 🔒 | Grant a time-limited permission to a group |
| `/permissions group … removetemp` | `/permissions group <name> removetemp <node>` | `neoessentials.permissions.group.temp` | 🔒 | Revoke a temporary group permission early |
| `/permissions group … listtemp` | `/permissions group <name> listtemp` | `neoessentials.permissions.info.group` | 🔒 | List all active group temp permissions with time remaining |
| `/permissions user … context add` | `/permissions user <player> context add <contextKey> <node> allow\|deny` | `neoessentials.permissions.user.context` | 🔒 | Grant or deny a permission node in a specific context (world / time / gamemode) |
| `/permissions user … context remove` | `/permissions user <player> context remove <contextKey> <node>` | `neoessentials.permissions.user.context` | 🔒 | Remove a contextual override |
| `/permissions user … context list` | `/permissions user <player> context list` | `neoessentials.permissions.user.context` | 🔒 | List all contextual overrides for a player |
| `/permissions group … context add` | `/permissions group <name> context add <contextKey> <node> allow\|deny` | `neoessentials.permissions.group.context` | 🔒 | Grant or deny a permission node in a specific context for a group |
| `/permissions group … context remove` | `/permissions group <name> context remove <contextKey> <node>` | `neoessentials.permissions.group.context` | 🔒 | Remove a contextual group override |
| `/permissions group … context list` | `/permissions group <name> context list` | `neoessentials.permissions.group.context` | 🔒 | List all contextual overrides for a group |

> The subcommand-level permission nodes in the table above (`.debug`, `.group.modify`,
> `.info.group`, `.user.temp`, `.group.context`, etc.) were **not** re-verified in the 2026-11-29 pass.
> Treat them as unverified until checked individually.

> **`/permissions debug <player>`**
> Prints a complete in-game diagnostic for the named player without requiring debug logging:
> - System mode (Internal · External adapter · EMERGENCY)
> - Adapter health, detected version, consecutive failures
> - `opsBypassPermissions` and `vanillaOpFallback` on/off
> - OP status (works for offline players via profile cache)
> - Assigned group, direct user permission nodes
> - Group inheritance chain (recursive, indented)
> - Numbered resolution summary, showing which step would **GRANT** or **continue** for this player based on current config
>
> Useful when players report "I have the group but still can't use the command". You can diagnose everything from in-game chat.

---

## Miscellaneous

### Information
| Command | Syntax | Permission | Default | Description |
|---|---|---|---|---|
| `/whois` | `/whois <player>` | `neoessentials.whois` | 🔒 | View detailed info about a player |
| `/info` | `/info` | `neoessentials.info` | ✅ | Show server and NeoEssentials mod info (this is its own command, not an alias of `/whois`) |
| `/seen` | `/seen <player>` | `neoessentials.seen` | ✅ | Check when a player was last online |
| `/list` | `/list` | `neoessentials.list` | ✅ | List all online players |
| `/who` | alias for `/list` | same | ✅ | Alias |
| `/online` | alias for `/list` | same | ✅ | Alias |
| `/near` | `/near [radius]` | `neoessentials.near` | ✅ | Show nearby players |
| `/nearby` | alias for `/near` | same | ✅ | Alias |
| `/ping` | `/ping [player]` | `neoessentials.ping` | ✅ | Check your ping (or another player's) |
| `/playtime` | `/playtime [player]` | `neoessentials.playtime` | ✅ | Check a player's total play time |
| `/getpos` | `/getpos [player]` | `neoessentials.getpos` | ✅ | Show your current coordinates |
| `/coords` | alias for `/getpos` | same | ✅ | Alias |
| `/whereami` | alias for `/getpos` | same | ✅ | Alias |
| `/compass` | `/compass` | `neoessentials.compass` | ✅ | Show your current facing direction |
| `/direction` | alias for `/compass` | same | ✅ | Alias |
| `/depth` | `/depth [player]` | `neoessentials.depth` (`.depth.others` for `[player]`) | ✅ | Show your current depth (Y level relative to sea level) |
| `/motd` | `/motd [set\|clear\|reload\|broadcast\|profile\|rotation]` | `neoessentials.motd` (checked inside the command, default true for all players; subcommands: see [Player Info & Admin Tools](#player-info--admin-tools)) | ✅ | View / manage the server message of the day |
| `/rules` | `/rules` | `neoessentials.rules` | ✅ | View the server rules |

> ⚠️ `/pong` (previously listed as an alias for `/ping`) is **not registered** anywhere in the
> current codebase. It does not work and should not be used.

### Player Actions
| Command | Syntax | Permission | Default | Description |
|---|---|---|---|---|
| `/nick` | `/nick [<name>\|reset\|off]` | `neoessentials.nick` | ✅ | Set / clear / show your display nickname |
| `/nickname` | Brigadier redirect to `/nick` | same | ✅ | Functional alias for `/nick` |
| `/setnick` | `/setnick <player> <name\|reset>` | `neoessentials.nick.others` | 🔒 | Set or clear another player's nickname (admin) |
| `/realname` | `/realname <nickname>` | `neoessentials.realname` | ✅ | Find a player's real name from their nickname |
| `/suicide` | `/suicide` | `neoessentials.suicide` | ✅ | Kill yourself (requires `/suicide confirm` within 10 seconds) |
| `/killme` | alias for `/suicide` | same | ✅ | Alias |
| `/sign` | `/sign <line> <text>` | `neoessentials.sign` | 🔒 | Edit sign text |
| `/book` | `/book` | `neoessentials.book` | 🔒 | Edit or unsign a written book |
| `/language` | `/language [code]` | vanilla OP level 4 (not a `neoessentials.*` permission node at all) | 🔒 | View or switch the server language |
| `/world` | `/world [name] [player]` | `neoessentials.world` / `.world.others` | 🔒 | Teleport to a world/dimension (lists worlds if no arg) |
| `/spawner` | `/spawner <mob>` | `neoessentials.spawner` + `neoessentials.spawner.<mob>` (or `neoessentials.spawner.*` wildcard), both required, both default false | 🔒 | Change the looked-at mob spawner type |
| `/recipe` | `/recipe [item]` | `neoessentials.recipe` | ✅ | Unlock and show crafting recipe for held or named item |
| `/tpauto` | `/tpauto [on\|off] [player]` | `neoessentials.tpauto` / `.tpauto.others` | ✅ | Auto-accept all incoming teleport requests |

---

## 📊 Command Count Summary

> Counts were **not** recounted in the 2026-11-29 pass. Treat the table below as approximate until the next full audit.

| System | Commands (incl. aliases) |
|---|---|
| Economy | 10 |
| Teleportation | 22 |
| Homes | 5 |
| Warps | 9 |
| Spawn | 2 |
| Player State & Admin Tools | 15 |
| Server Admin | 17 |
| Moderation | 42 |
| Chat & Messaging | 15 |
| Kits | 7 |
| Items (incl. workstations and inventory) | 43 |
| Worth & Sell | 3 |
| Utility | 7 |
| Item Customisation & Miscellaneous Commands | 12 |
| Player Info & Admin Tools | 24 |
| World Interaction & Fun Commands | 15 |
| AFK | 2 |
| Web Dashboard | 4 |
| Permissions Management | 17 |
| Miscellaneous | 31 |

---

## ⚙️ Configuration

All commands can be individually enabled or disabled under the `commands` section. In split config mode this lives in `commands.json`. Otherwise it is the `commands` section of `config.json`:

```json
{
  "commands": {
    "fly": true,
    "god": true,
    "heal": true,
    "sell": true
  }
}
```

Economy-related settings (currency symbol, sell multiplier, etc.) are under the `economy` section.
Teleportation settings (delays, safe teleport, random teleport) are under `teleportation`.
Web dashboard settings are under `webDashboard`.

---

## Mod Root Commands

Commands for managing NeoEssentials itself: reload, split config management, and routing.

| Command | Syntax | Permission | Default | Description |
|---|---|---|---|---|
| `/neoe` | `/neoe` | `neoessentials.use` | ✅ | Show list of available NeoEssentials commands |
| `/neoe reload` | `/neoe reload` | `neoessentials.admin.reload` | 🔒 | Reload all configs and live systems (chat, kits, homes, tablist, etc.). Does not add or remove commands, a restart is required for that |
| `/neoe config split` | `/neoe config split` | `neoessentials.admin.reload` | 🔒 | Migrate monolithic config.json to split files |
| `/neoe config status` | `/neoe config status` | `neoessentials.admin.reload` | 🔒 | Show ✔/✘ status of every split config file |
| `/neoe config validate` | `/neoe config validate` | `neoessentials.admin.reload` | 🔒 | Check all split config files for problems |
| `/neoe config repair` | `/neoe config repair` | `neoessentials.admin.reload` | 🔒 | Auto-regenerate missing/incomplete split config files |
| `/neoessentials` | alias | same | ✅ | Alias for `/neoe` |

> See [Split Config System](SplitConfigs.md) for the full split config documentation.

---

*See [PermissionSystem.md](PermissionSystem.md) for the full permissions reference.*
*See [EconomySystem.md](EconomySystem.md), [TeleportationSystem.md](TeleportationSystem.md), etc. for system-specific documentation.*
