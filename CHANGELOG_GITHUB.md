# Changelog — NeoEssentials

> **This is the UNIVERSAL changelog** — one shared history covering all four dev
> branches (`1.21.x`, `26.1.x`, `26.2.x`, `26.3.x`), since GitHub releases bundle every
> branch's jar into a single shared release. Write entries here ONCE, describing the
> change itself — not duplicated per branch, and not restated in branch-specific terms
> unless a fix genuinely only applies to one version. This file should read identically
> across all four branches at any given point in time.
>
> `CHANGELOG_CURSEFORGE.md`/`CHANGELOG_MODRINTH.md` stay branch-specific (those platforms
> require separate uploads per Minecraft version), so keep writing those per-branch.

All notable changes to NeoEssentials are documented here, starting from
**v1.0.6** — earlier history (v1.0.5.x and before) is not carried over.  
Format: `[version+build] — date`  
Compatibility: **Minecraft 1.21.1 – 1.21.11 (`1.21.x`) · Minecraft 26.1–26.1.2 (`26.1.x`) · Minecraft 26.2 (`26.2.x`) · Minecraft 26.3 (`26.3.x`)**

> The build counter was reset alongside the v1.0.8 bump (and again, before it, for
> v1.0.7 and v1.0.6), so build numbers here start back at 0/1, and the shared CI build
> number was reset to match — no more offset between branches.

---

## [1.0.9] — 2026-12-01

### Added
- **2026-12-24** ([`865ee75a0`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/865ee75a0)): `/eco give`, `take`, `set`, `reset` and `history` accept target selectors such as `@p`, `@a` or `@a[distance=..10]` as well as player names, so command blocks, RCON and quest mods can pay players. Every matched player gets one payment of their own, and the reply gives the number of players and the total. Selectors follow the game's own rules: command blocks, the console, RCON and OP level 2 may use them. A selector that matches nobody says so and changes nothing. `/eco history` with a selector shows each player's name above their own history.
- **2026-12-22** ([`3bf6727b3`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/3bf6727b3)): The economy and trade area is rebuilt on one new bank: balances, `/pay`, `/sell`, worth, sign, chest and NPC shops, the auction house, crate money and the Vault bridge. Every trade (price, tax, fee) is one payment that happens completely or not at all, and items only move after the payment went through. Each Minecraft line (1.21.x, 26.1.x, 26.2.x, 26.3.x) gets it in its own pull request.
- **2026-12-22** ([`5867dce3e`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/5867dce3e)): Your old data comes over by itself at the first start: balances, old transaction history, pay toggles, worth prices, sign and NPC shops, auction listings and expired items, crate keys, crate blocks, holograms and crate history. The old files and database collections are only read and stay untouched as your backup, and each part is imported once.
- **2026-12-22** ([`591b66f71`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/591b66f71)): If the old balances can't be read, the economy stays off and says why (in the log, `/balance` and `bank/records/admin/`), so nobody can pay before their money is in. Fix the file and restart. Records that can't be read are listed in the import reports.
- **2026-12-22** ([`d24c394b8`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/d24c394b8)): Every transaction is written to plain text records in `neoessentials/bank/records`, with a statement per player. New admin commands `/bank tx <number>`, `/bank statement <player>` and `/bank undo <number>`, with the new permission nodes `neoessentials.economy.bank.lookup` and `neoessentials.economy.bank.undo` and the `commands.bank` toggle.
- **2026-12-22** ([`3bf6727b3`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/3bf6727b3)): New settings file `config/neoessentials/bank.json` for the currency, starting balance, balance and pay limits, pay tax and inactive accounts. It is made from your old `economy.json` at the first start.
- **2026-12-22** ([`d338cf67b`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/d338cf67b)): New settings file `config/neoessentials/auction.json`, made from the old `config/auctionhouse.json`. It adds an optional listing fee, fee percent, sales tax and minimum and maximum price, all off by default.
- **2026-12-22** ([`19dcfcbb1`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/19dcfcbb1)): `bank.json` and `auction.json` get any setting they lack written in at start or `/neoe reload`, with the value the server already used.
- **2026-12-22** ([`fbbea20f8`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/fbbea20f8)): Player shops can use any storage block next to the sign: chests, barrels, shulker boxes and other mods' storage such as Sophisticated Storage. Hoppers, dispensers, droppers, furnaces and similar blocks are refused, and owners can refuse more blocks with the block tag `neoessentials:shop_storage_deny`.
- **2026-12-22** ([`fbbea20f8`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/fbbea20f8)): Hoppers, hopper minecarts, droppers and other mods' pipes can no longer take items out of or put items into a player shop's storage. Set the new `shop.protectChestsFromAutomation` to `false` if you feed shops with hoppers on purpose.
- **2026-12-22** ([`25361cf57`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/25361cf57)): Shops are better protected. The sign's maker must be allowed to open the storage block (land claim mods are asked), only the owner or admins can open a shop's storage, and pistons, explosions and mobs leave shop blocks standing. Other players can't place modded blocks such as pipes or storage controllers against a shop's storage.
- **2026-12-22** ([`6d121ed00`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/6d121ed00)): Auction house: listings run out in real time, also while the server is off. Cancelled items and bought items that don't fit wait in the collection box (`/ah expired`) and are never dropped on the ground.
- **2026-12-22** ([`56f40469b`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/56f40469b)): Crates: new key items carry a serial number, so copied keys open nothing. Old key items still work. Rewards can pay money through the bank with a new optional `money` field in `crates.json`.
- **2026-12-22** ([`f4817da1f`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/f4817da1f)): Players see a short line above the hotbar when their balance changes, such as `+$10.00 shop sale`. Turn it off with `notices.balanceChanges` in `bank.json`.
- **2026-12-22** ([`ddcd14bff`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/ddcd14bff)): With `storage.type` set to `mysql`, several servers can share one bank and one auction house. If the database stops, payments are refused at once instead of hanging.
- **2026-12-22** ([`fd04de112`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/fd04de112)): A public economy API for other mods in `com.zerog.neoessentials.api.economy`, with its own `neoessentials-api` jar: events before and after payments, shop, auction, crate and sell events, item price sources and crate reward types. Mods can pay for shop trades with their own money through `registerShopEconomy`. The old `EconomyAPI`, `EconomyService` and economy events still work and are deprecated.
- **2026-12-22** ([`5360b3e17`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/5360b3e17)): `/rtp menu [player]` opens the RTP biome menu in any teleport mode, for example from an NPC shop command item. Opening it for someone else needs `neoessentials.teleport.tpr.menu.others`.
- **2026-12-22** ([`613210386`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/613210386)): Switching `storage.type` to `mysql` while the file ledger has transactions and the MySQL bank is empty now keeps the economy off with a message, instead of starting everyone again at the starting balance. Set the storage type before the first start.
- **2026-12-22** ([`4baaadbe4`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/4baaadbe4)): Shop owners get a management window: right-click your own shop sign (not sneaking) to see the item, quantity, prices, sales, stock and free room, with buttons to show the details in chat, open the storage, change the buy and sell price and the items per trade (typed in chat, hidden from others), change the item, switch the hologram and remove the shop (with a second click). Shop admins open any shop's window with `/chestshop menu`. Other players still trade with a right-click, and left-click and `/chestshop info` still show the details.
- **2026-12-22** ([`27f26461c`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/27f26461c)): Linked blocks: a hopper, dropper or pipe that a shop's owner places against the shop's storage after making the shop can be linked by sneak-right-clicking it with empty hands, with `/chestshop link`, or from the owner window. A linked block may take items out, for example to feed your sorting system. Other players can't link, break or open a linked block, or build hoppers, pipes or rails against it.

### Changed
- **2026-12-22** ([`3bf6727b3`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/3bf6727b3)): Reading a balance never opens an account. Accounts open when a player first joins or receives money. `/pay` to a player who has no account yet is refused.
- **2026-12-22** ([`3bf6727b3`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/3bf6727b3)): Going above a player's maximum balance is refused instead of cut off. Amounts with more decimals than the currency has are refused, never rounded. Kit costs are charged exactly, decimals included.
- **2026-12-22** ([`3bf6727b3`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/3bf6727b3)): Inactive accounts are paid back to the server and left at 0 instead of deleted, so a returning player does not get the starting balance again. Each closing is a normal transaction that `/bank undo` can reverse.
- **2026-12-22** ([`613210386`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/613210386)): Accounts brought over from the old version count as active from the time of the import, so none is closed as inactive before `inactiveAccounts.afterDays` have passed.
- **2026-12-22** ([`3bf6727b3`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/3bf6727b3)): `worth.json` is imported once. After that, change prices with `/setworth`. `/vault convert` now adds each balance to the target economy instead of overwriting it.
- **2026-12-22** ([`3bf6727b3`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/3bf6727b3)): `/eco` takes a player name, online or offline. Target selectors such as `@p` are not accepted (they never worked there).
- **2026-12-22** ([`1496a96bf`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/1496a96bf)): `/sell` takes the items before paying and puts them back if the payment is refused. Refunds for kits, shop trades, command sales and auction listing fees can no longer be blocked by other mods.
- **2026-12-22** ([`c28c2e1bb`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/c28c2e1bb)): Shop command items that need a player (a plain `rtp` or `spawn`) now run for the buyer. If none of a sale's commands work, the buyer gets the money back.
- **2026-12-22** ([`1d2db5e06`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/1d2db5e06)): NPC shop menus open when you right-click the armor stand. NPC shop windows close when you walk more than 12 blocks away.
- **2026-12-22** ([`031f746e9`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/031f746e9)): Dashboard economy page: give, take and set use the exact amount, show the currency's own decimals, say why a change was refused and record which dashboard user made it.
- **2026-12-22** ([`5754c9989`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/5754c9989)): Ignore lists and mutes are read in the background at server start, so a slow or stopped MySQL database no longer holds up the server. A failed read is retried every 30 seconds and never taken for empty.
- **2026-12-22** ([`d42076f28`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/d42076f28)): `config.json` is now version 63, so `commands.bank` and `shop.protectChestsFromAutomation` are added to existing config files automatically.
- **2026-12-22** ([`3bf6727b3`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/3bf6727b3)): Old admin shops that had a chest lose the chest link (admin shops have unlimited stock); the import report lists them. Some shop messages now say "storage block" instead of "chest".
- **2026-12-22** ([`4baaadbe4`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/4baaadbe4)): Hoppers and pipes can now put a shop's own item into its storage, which only adds stock for the owner. Nothing else goes in, and nothing comes out except through the owner's linked blocks.
- **2026-12-22** ([`1c8d83823`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/1c8d83823)): Prices on a shop sign or typed into the owner window take plain numbers only: up to 12 whole digits and 4 decimals, then K or M, or FREE.
- **2026-12-22** ([`1c8d83823`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/1c8d83823)): The second click of a costly shop buy now confirms only the same price and item. If the owner changes either in between, you are asked again.
- **2026-12-20** ([`be1c890b7`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/be1c890b7)): Dashboard login is now one command: `/dashboard` gives a one-time link, and the website's "Log in with Minecraft" asks you to click [Confirm] in chat. Accounts are made automatically, a password is optional, and existing accounts carry over with their hand-set roles. `/linkaccount` and `/dashboardlogin` are removed, and `/dashboardregister` only points to `/dashboard`.
- **2026-12-20** ([`2efcd4c49`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/2efcd4c49)): `/dashboard link` and `/dashboard login` now work the same as `/dashboard`.
- **2026-12-12** ([`7b17c0367`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/7b17c0367)): The built-in web dashboard has a new look, the ZeroG "Ground Station" theme shared with the rest of the ZeroG sites, with a Night (dark) and Day (light) theme switch in the header that is remembered per browser. Player state, game modes, bans, mutes and jails now show as square status lamps and short codes next to a word, numbers such as balances, coordinates and UUIDs use a fixed-width font, the sidebar shows an icon next to each page name, player heads that can't load (offline-mode servers, no internet) show the player's initial instead of an empty frame, and every page starts with the same header band. Nothing about what the dashboard does changed: every page, button, form and permission check works as before. Coordinates in the dashboard now show the block the player is standing in (rounded down) instead of the nearest whole number.

### Removed
- **2026-12-24** ([`b9854c17b`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/b9854c17b)): The `neoessentials.economy.admin`, `.admin.give`, `.admin.take` and `.admin.set` permission nodes, which nothing ever checked. `/eco` still uses `neoessentials.economy.eco`, so nobody loses or gains access; a group that still lists the old nodes only gets a startup warning that they are not registered.
- **2026-12-22** ([`3bf6727b3`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/3bf6727b3)): `economy.json` is replaced by `bank.json` and `config/auctionhouse.json` by `auction.json`. Both new files are made from the old ones, which are left in place.
- **2026-12-22** ([`1e4fe85e0`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/1e4fe85e0)): The pay cooldown and its permission node `neoessentials.economy.nopaycooldown` are gone, as are the settings `transactionHistoryLimit`, `logTransactions` and the economy cache settings, and the `transactions.log` file. The bank records replace it.
- **2026-12-22** ([`3bf6727b3`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/3bf6727b3)): `/pt` is no longer an alias of `/paytoggle`; it is only the powertool command now. `/paytoggle` stays.
- **2026-12-22** ([`3bf6727b3`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/3bf6727b3)): 34 unused translation keys are removed, and the shop key `no_chest` is replaced by `no_storage`.

### Fixed
- **2026-12-24** ([`56b3e176e`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/56b3e176e)): On Minecraft 26.2, a copper golem could carry a player shop's stock out of its copper chest into anyone's chest nearby, and drop any item into a shop's plain chest. Copper golems now leave shop storage alone. Setting `shop.protectChestsFromAutomation` to `false` lets them in again, as it does for hoppers.
- **2026-12-24** ([`865ee75a0`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/865ee75a0)): A refused `/eco give`, `take` or `set` (above the maximum balance, not enough money to take, cancelled by another mod) could leave a new empty account behind. The account now opens only when the change goes through.
- **2026-12-24** ([`c95271494`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/c95271494)): `/listkits` charged its command cost before checking the page number, so `/listkits 99` cost money and showed nothing. A page that does not exist, or an empty kit list, now costs nothing.
- **2026-12-24** ([`786438775`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/786438775)): `/payconfirmtoggle` changed a setting that `/pay` never read. With it on, `/pay` now asks first, and the same `/pay` again within 30 seconds (or a click on the question) sends the money. It is off until a player turns it on, and it is kept over restarts.
- **2026-12-24** ([`b547c299d`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/b547c299d)): The economy-off message read "because The storage collection ..." with a capital letter in the middle of the sentence. It now reads "because the storage collection ...". Names written in capitals, such as MySQL, stay as they are.
- **2026-12-22** ([`3bf6727b3`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/3bf6727b3)): Anyone could empty a player shop with a hopper under its chest. Shop storage is now closed to hoppers and pipes.
- **2026-12-22** ([`3bf6727b3`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/3bf6727b3)): A shop sign placed from outside a land claim against a chest inside it made a shop that sold the claim owner's items. The sign's maker must now be allowed to open the storage.
- **2026-12-22** ([`3bf6727b3`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/3bf6727b3)): Kit costs with decimals were cut: 2.99 charged 2 and 0.5 was free. They are now charged exactly.
- **2026-12-22** ([`3bf6727b3`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/3bf6727b3)): `/paytoggle` was an unknown command for ordinary players, because the default groups have `neoessentials.economy.pay.toggle`. Both nodes now work.
- **2026-12-22** ([`48d14b018`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/48d14b018)): On offline-mode servers, the dashboard's economy page could pay money for a player who had not joined yet into an account that player never gets. It now finds players by exact name, as `/eco` does.
- **2026-12-22** ([`667759c43`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/667759c43)): If the economy was off at start and turned on later with `/neoe reload`, the old auction listings were never imported. They are now imported as soon as the economy starts.
- **2026-12-22** ([`4baaadbe4`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/4baaadbe4)): Upgrading a Sophisticated Storage block under a shop sign with a tier upgrade knocked the sign off as an item and broke the shop. The sign is now put back up with its text, and the shop and its stock are kept. Only the owner and shop admins can upgrade a shop's storage.
- **2026-12-22** ([`4baaadbe4`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/4baaadbe4)): A shop sign placed on a hopper made a shop on a storage block that also touched the sign, without a word. It now says which block stocks the shop. A sign on a lone hopper is still refused with a message.
- **2026-12-22** ([`1c8d83823`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/1c8d83823)): A price such as `1E999999999` typed into the owner window could freeze the server. It is refused at once.
- **2026-12-22** ([`1c8d83823`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/1c8d83823)): A shop whose sign was removed without a player breaking it (`/setblock`, another mod's machine, a block swap) stayed behind with no sign. The shop now ends, with a line in the shop records.
- **2026-12-20** ([`2efcd4c49`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/2efcd4c49)): The built-in dashboard's login link page showed a blank page. It now opens the dashboard, logged in.
- **2026-12-20** ([`be1c890b7`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/be1c890b7)): When a player had several Discord roles mapped to dashboard roles, the lowest one was picked. The highest one is now used.
- **2026-12-20** ([`be1c890b7`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/be1c890b7)): Dashboard accounts made through Discord login had no way to log in again. They can now log in with Minecraft.
- **2026-12-20** ([`be1c890b7`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/be1c890b7)): Messages to players pointed to `/dashboard url`, which only admins can run. They now point to `/dashboard`.
- **2026-12-15** ([`346b6bb1a`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/346b6bb1a)): Animated, spinning or hovering holograms kept adding copies of themselves, over 1,000 entities on some servers (issue #121). The text entities were saved into the world, and Minecraft loads saved entities after their chunk already counts as loaded, so the hologram looked missing on every chunk reload and server start and was spawned again, with each copy saved too. Holograms are no longer saved into the world at all, only in the mod's own storage, and leftover copies from older versions are removed automatically as their chunks load. Starting up and editing holograms also no longer force-loads their chunks.
- **2026-12-15** ([`346b6bb1a`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/346b6bb1a)): The jail wand stick could not be turned off (issue #121): disabling the `jailwand` command only removed the command, and a blank `wandItem` fell back to the stick. New setting `moderation.jailSettings.wandEnabled` (default `true`, added to existing configs automatically); a blank or `"none"` `wandItem`, or disabling the `jailwand` command, the jail system or the moderation module, now turns the stick off too. A left-click with the wand no longer sets corner 2 twice, and players without `neoessentials.jail.wand` no longer get a "no permission" message every time they click a block with a stick.
- **2026-12-15** ([`346b6bb1a`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/346b6bb1a)): Holograms spinning around the X or Y axis were invisible for half of every turn, because Minecraft only draws floating text from the front. They now have text on both sides.
- **2026-12-15** ([`346b6bb1a`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/346b6bb1a)): The default `Rainbow` animation in `animations.json` dropped letters and showed a stray `&w`. It now spells "Rainbow" with colors moving through it. Existing servers keep their current `animations.json`; copy the new frames over if you use it.
- **2026-12-13** ([`39227947a`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/39227947a)): Looking up a player's balance created an economy account for them. Both the dashboard's balance lookup (`GET /api/economy/<name>`) and `/balance <player>` read the balance in a way that saved a new starting-balance account for anyone it hadn't seen, so every lookup, including a mistyped name that happened to match some real Minecraft account, added a fake account to the economy totals and the balance leaderboard. Lookups are now read-only: they show the player's balance, or the starting balance if they have no account yet, without creating one. The API response also includes `hasAccount`. Accounts are still created as before when a player actually receives, pays or is given money.
- **2026-12-12** ([`1611a8fde`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/1611a8fde)): Players showed `[AFK]` after their name in join/leave messages, command output such as `/give`, and the server console, even when nobody was AFK and the AFK system was turned off (issue #100). Two bugs combined. `afk.enabled` in config.json was never actually read, so automatic AFK detection kept running with it set to false. And when AFK was triggered, the `[AFK]` suffix was written onto a tablist scoreboard team even with the tablist module off, where nothing ever removed it. Minecraft saves scoreboard teams with the world, so the tag survived restarts. `afk.enabled: false` now fully turns the AFK system off (no auto-AFK, `/afk` refused), AFK changes only touch scoreboard teams when the tablist module is on, and leftover NeoEssentials tablist teams are cleared at every server start, so existing worlds lose the stuck tag on the next restart.
- **2026-12-07** ([`f928105ec`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/f928105ec)): `/rtp` showed an em dash in its teleport countdown message and on the RTP biome picker's "Random: Any Biome" button. The same character appeared in about 70 other in-game messages across all 9 language files (teleport safety warnings, leaderboards, `/npcshop` help, `/tablist help`, PvP blocks and more). Each one now uses a comma, colon or full stop in sentences, or a plain hyphen as a column separator. Existing servers pick the new text up automatically on their next start: the server's own copy of the language file is updated once, and only for messages still matching the original shipped text, so any message an admin customized is left untouched.
- **2026-12-05** ([`d245afbf8`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/d245afbf8)): The `/api/logging/*` fix claimed in the 2026-12-03 entry below was not actually included in that commit, it only got as far as the audit report; this is the real fix. `LoggingDataCollector`'s request/error/performance recording methods existed and worked, but nothing in the HTTP request pipeline ever called them, so the endpoints always returned empty results. Wired into the dashboard's auth middleware, the one choke point every request passes through, so `/api/logging/requests`, `/errors`, and `/performance` now actually reflect real dashboard traffic.
- **2026-12-05** ([`f3ef108c8`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/f3ef108c8)): Cleaned up the dashboard audit's remaining low-severity backlog. Removed the dead `roleHierarchy` Discord config field (never read anywhere), the unreachable legacy `AuthHandler` login path (its token store was permanently empty since nothing ever registered it with the HTTP server), and a duplicate, never-called set of `/api/auth/users`/`/api/auth/sessions`/`/api/auth/session` routes superseded by `UserManagementEndpoint`. Documented the already-known API-key cross-username trust boundary in `resolveOwnerKey` with a code comment. The internal dashboard UI gained three features the backend already fully supported but no frontend ever consumed: a real server name/version in the sidebar header (previously a hardcoded label), a player's actual report history on the player-lookup panel, and teleport-to-raw-coordinates alongside the existing teleport-to-player form (also added to the external dashboard, which was missing it too).
- **2026-12-03** ([`7fa78637e`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/7fa78637e)): A cross-app audit covering the dashboard REST API, the bundled internal dashboard UI, and the separate external web dashboard found and fixed 14 bugs, several security-relevant. **Security**: `GET /api/auth/sessions` (admin-only) was serializing every active session's real session id, which doubles as a live Bearer token, letting an admin harvest and replay another user's session with no password; it now exposes a non-secret reference instead. `HologramEndpoint`'s spawn/despawn/visibility-toggle routes could be triggered by a plain GET request that skipped the admin check entirely (the check only fired for non-GET methods, but those three actions were matched by URL alone with no method check); they're now admin-gated regardless of method. The dashboard's backup restore extracted every file to a directory named after its internal target key ("configs") instead of mapping back to the real server path (`config/neoessentials`), so a restore always reported success while silently leaving the real config/world/playerdata completely untouched; restore now writes to the real paths. CUSTOM-role dashboard accounts granted a read-only `permissions`, `files`, or `commands` tab were unconditionally 403'd anyway regardless of grant; those three now work as intended, and the "users" tab option (which could never have worked, since dashboard-account management is always full-admin by design) was removed rather than left silently inert. Also fixed: the `/api/logging/*` feature was entirely dead (nothing ever wrote to its queues); a chat-log parsing bug doubled player names in the Activity log on both dashboards (`"Steve:: Steve: hi there"`); a Discord config field (`defaultRole: OPERATOR`) was silently dropped on save; in-game permission-group sync for a player with multiple mapped Discord roles was non-deterministic; warp creation read live world/chunk state off the main server thread instead of on it; several admin-only pages in the internal dashboard UI (Jails, IP Bans, Reports, Users, Permissions, and the public player-lookup staff panel) had no route-level permission guard, only a hidden nav link; the internal dashboard's Economy page rendered blank player names in its leaderboard; and the Heal/Kick/Gamemode buttons stayed clickable (with no indication they'd fail) on offline players.
- **2026-12-02** ([`846e70c75`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/846e70c75)): A documentation audit of the wiki and REST API docs found and fixed 36 stale/incorrect claims (wrong command syntax, wrong or missing permission nodes, incorrect `docs/API.md` auth tiers on several routes), and surfaced a real bug along the way: `/language override` admin overrides were only ever read by the dashboard's translation API, never by in-game chat/command messages, so setting one had no visible effect in-game. The in-game message pipeline now checks the override store too.
- **2026-12-02** ([`98e4b57f1`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/98e4b57f1)): **Security**: `GET /api/economy/{username}` had no auth check at all, letting any dashboard session read any player's balance; now admin-gated like the POST handler. A permission-adapter fallback path collapsed an internal explicit deny into "no opinion," letting the registry default re-grant a permission an admin had explicitly revoked (same bug class previously fixed on the pure-internal path). A sixth audit pass also fixed: sign-shop and NPC-shop lifetime revenue/sales counters resetting to 0 on every restart; `/powertool` bindings wiped on every restart; the MySQL storage backend returning stale or deleted data immediately after its own write; `/permissions group rename`/`clone` silently dropping priority, temp grants, contextual permissions, conditions and meta; the resourcepacks dashboard endpoint 403'ing a tab-granted read-only user on every GET; resourcepack assignment doing a full rewrite instead of a single write; case-sensitive item/mob spawn blacklists silently ignoring casing/whitespace mismatches; book-type detection in `/enchant` that could never match; `PlayerDataStore.delete()` always returning true regardless of outcome; and an unused, unsalted password hash removed from the dashboard registration system. Also reconciled several stale docs/config entries: removed 3 never-implemented AFK permission nodes and fixed a stale AFK node name, registered the previously-documented-but-missing `{neoessentials_tps}` placeholder, fixed a stale `/hologram refreshinterval` comment (real command is `/hologram setrefresh`), and corrected comments describing `permissions.useExternalPermissions`'s normal state to match its actual shipped default.
- **2026-12-01** ([`2e3dd87a`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/2e3dd87a)): **Security**: fixed a Zip Slip vulnerability in the dashboard's backup restore, where a crafted backup archive could write files outside the intended backup directories. Cloud-storage (Google Drive/Dropbox/OneDrive) OAuth tokens are now encrypted at rest instead of stored as plaintext JSON. `/api/auth` (login and related endpoints) is no longer exempt from the dashboard's per-IP rate limiter.
- **2026-12-01** ([`2e3dd87a`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/2e3dd87a)): Fixed several race conditions in the dashboard's analytics, leaderboard, and Discord-events endpoints that could throw errors or corrupt data under concurrent dashboard requests (plain collections that needed to be thread-safe weren't).
- **2026-12-01** ([`2e3dd87a`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/2e3dd87a)): The JSON storage backend no longer rewrites its entire collection file synchronously on every single save, fixing a per-second, per-listing main-thread write under the Auction House and reducing scheduled-task main-thread blocking the same way.
- **2026-12-01** ([`2e3dd87a`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/2e3dd87a)): Several per-player caches (PvP notification throttling, chat anti-spam tracking, shop-sign click cooldowns) are now cleaned up on logout instead of growing for the life of the server process.
- **2026-12-01** ([`2e3dd87a`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/2e3dd87a)): Corrected several documentation/config mismatches: `economy.json` now documents the `startingBalance` key it already supported, the dashboard's custom-group tab permission list was missing 4 valid tab ids, and `permissions_nodes.txt` listed chat anti-spam permission nodes and two dashboard nodes that didn't match what the mod actually checks.
- **2026-12-01** ([`2e3dd87a`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/2e3dd87a)): Removed several unused legacy code paths found during a full-codebase audit: a non-functional duplicate resource-pack system, an unused authentication bridge, a never-registered permissions command tree and its fake-PEX-command siblings, and a few already-deprecated config shim classes. In-app help text describing the already-removed database browser feature has been removed.
- **2026-12-01** ([`2e3dd87a`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/2e3dd87a)): Display/log-only coordinate text in a few commands and placeholders used truncation instead of floor for negative coordinates (cosmetic only; actual teleport destinations were already correct).
- **2026-12-01** ([`4bdc7335`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/4bdc7335)): Removed a dead PermissionsEX integration that never actually worked (PermissionsEX is a Bukkit/Spigot plugin, not a NeoForge mod, so it could never run alongside this mod) along with its unused tab-completion helper and leftover translation strings.
- **2026-12-01** ([`33f7d546`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/33f7d546)): A second audit pass found and fixed more issues. The dashboard's teleport-cancel-on-move/damage settings and server-wide warp cap were silently write-only, both edited the wrong storage location and never actually took effect; both now work. Split-config mode was silently dropping the `pvp`, spawn-mob, and crate-permission config sections. The MySQL storage backend now backgrounds its writes instead of blocking the main thread on every database-backed command. Fixed a thread-safety issue in hologram animation timing, two dashboard endpoints (moderation notes, cloud-storage file listings) that weren't admin-gated like their sibling routes, and several more unbounded per-player caches (home/warp/spawn/back/teleport-request cooldowns, a pending shop confirmation map) that now clean up on logout. The dashboard's server log viewer no longer reads the entire log file from disk on every poll. Removed more confirmed-dead code (an orphaned above-head tag system, a no-op command shim, an empty file) and fixed the dashboard's translation API to respect admin language overrides like the in-game system already does. Corrected docs that incorrectly claimed the bundled dashboard UI no longer exists.
- **2026-12-01** ([`ceb4e760`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/ceb4e760)): **Security**: a dashboard user granted only the "tasks" tab could escalate to full console command execution through the task scheduler; that endpoint is now correctly restricted to true admins. `/warn` and its related commands were missing the staff-protection check every other moderation command already has, letting lower staff warn or wipe the warning history of an exempt-protected player; fixed to match. A third audit pass also fixed a reload bug that silently emptied all kits until a server restart, a thread-safety issue in the scoreboard system, and wired up the dashboard whitelist feature, which previously had no real effect on who could join. Fixed two more dashboard handlers that misattributed actions to the wrong (or a hardcoded) username, a full-rewrite-on-every-mutation performance issue in the jail system, several more unbounded per-player caches that now clean up on logout, more confirmed-dead code, a permission gap letting any player check another player's crate key count, an inconsistent auth check on the dashboard's WebSocket unsubscribe path, a raw-command blocklist typo that let IP bans slip through, and two more documentation mismatches.
- **2026-12-01** ([`30c6d05e`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/30c6d05e)): **Security**: a fourth audit pass, specifically re-checking every dashboard endpoint against the same vulnerability class as the previously-fixed task-scheduler issue, found three more. A tab-write grant for routine player actions could reach the sudo endpoint to run a command at an online operator's permission level; a tab-write grant for the admin tab could stop, restart, or reload the entire server; and a tab-write grant for the permissions tab could grant an account admin-equivalent permissions. All three are now correctly restricted to true admins, along with a related gap that let a tab-write grant read or delete other players' private warps. Also fixed `/vault convert` duplicating a player's balance into both the source and destination economy instead of actually transferring it, and a CSV shop-import bug where multiple newly created admin shops collapsed onto the same identifier so only the last one survived. Fixed permission conditions silently ignoring `OR` and defaulting to granted on anything unparseable; conditions now parse correctly and fail closed instead of open, and a malformed condition is rejected when loaded instead of silently accepted. The permission system's background save no longer blocks the main thread on synchronous database calls. Several smaller correctness, performance, and documentation fixes are included as well.
- **2026-12-01** ([`ae524f1d`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/ae524f1d)): Fixed the Discord role sync feature silently demoting a manually-set permission group (e.g. an admin-assigned owner group) back down to a lower one on its next sync sweep, which directly contradicted its own documented never-demotes guarantee; it now checks the player's current group's priority first. A dashboard account with only read access to the players tab could view private per-player data (home locations, health, stats, playtime, weather) that the admin-only allowlist was supposed to cover but missed. The YAML storage backend no longer blocks the calling thread on a full file rewrite on every single save, matching an async fix already applied to the other storage backends. A public API other mods register economy/permission/chat providers into is now thread-safe against concurrent registration. Several smaller correctness, performance, and documentation fixes are included as well.
- **2026-12-01** ([`e297e54e`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/e297e54e)): Found and fixed 4 issues during live dashboard/in-game dynamic testing. `GET /api/player/homes/{name}` returned a 500 instead of a 404 for an unknown or offline player. `GET /api/files/browse` (and its read/download/delete/listBackups siblings) returned a generic 403 instead of a 400 when the required `path` query parameter was missing. `/jail`'s "no locations set" enforcement message had a formatting bug (missing period, double space) from passing a raw sentence where a translation key was expected. A permission or economy balance granted by player name before that player's first-ever join could silently resolve to the wrong UUID and never apply once they actually connected, due to an offline-mode UUID inconsistency in the shared name-to-UUID lookup used by the permissions and economy commands; that lookup now computes the same UUID the real login path would assign.

---

## [1.0.8] — 2026-11-05

### Added
- **2026-11-18** ([`b29ea684`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/b29ea684)) — Global (`/setwarp`) warps can now be capped per-player, not just by the existing server-wide total. New `teleportation.warpSettings.maxGlobalWarpsPerPlayer` config option (`-1` = unlimited, the default) limits how many global warps any one player may personally create; `neoessentials.warp.limit.global.<amount>` and `neoessentials.warp.limit.global.unlimited` permission nodes can raise that cap for a specific group, so a restrictive default can apply to the base rank while staff/VIP are exempted — mirrors the existing per-player-warp limit system.
- **2026-11-19** ([`1b4a8357`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/1b4a8357)) — `customJoinMessage`/`customQuitMessage` in `chat.json` can now be a per-group object instead of a single string, e.g. `{"default": "...", "group:vip": "...", "group:admin": "..."}`, falling back to `default` for any group with no override. Mirrors the existing per-group `chat-format` option.

### Fixed
- **2026-11-17** ([`e38e90ed`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/e38e90ed)) — **Chat → Discord relay could go completely silent, with no error or warning anywhere** — two independent causes. First, disabling the chat channels system (`chat.channels.enabled: false`) left nothing for the per-channel `discord.enabled` check to read, so the relay silently stayed off; it now defaults to on when there's no per-channel config to say otherwise. Second, Mc2Discord's and Simple Discord Link's own native chat relay (`chat.playerMessages` et al.) was being trusted to cover the message instead of NeoEssentials sending it — but by the time that check ran, NeoEssentials had already canceled the underlying chat event for its own formatting (the default), which also prevents the bridge mod's native relay from ever seeing that same message. NeoEssentials now always sends chat itself in that case, since there was never a real risk of double-posting there to begin with. Fixes #78.
- **2026-11-17** ([`5ca173c2`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/5ca173c2)) — `docs/API.md` documented the dashboard REST/WebSocket API's default ports as 8090/8091 and cited `config.json` as the source — but the mod's own shipped `config.json` actually defaults `webDashboard.port`/`websocketPort` to 8080/8081. The docs now match the real default. Found while cross-referencing the mod's documented API surface against NeoEssentials-Dashboard's actual HTTP client.
- **2026-11-19** ([`bf515e4b`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/bf515e4b)) — Chat → Discord relay could still go silent via Mc2Discord even after the previous #78 fix: its own `sendChatMessage` API only delivers to a channel in `mc2discord.toml` subscribed to `"chat"`/`"minecraft"`, and silently sends to nobody if none are. NeoEssentials now detects this at startup and logs a warning (also shown on the dashboard's Discord status panel) pointing at the fix — add that subscription in `mc2discord.toml`, or set an explicit `discord.channelId` in NeoEssentials' own channel config to bypass Mc2Discord's routing entirely. Relates to #78.
- **2026-11-19** ([`1b4a8357`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/1b4a8357)) — `/vanish` (including auto-vanish-on-join) only hid the player themselves; vanilla's "X joined/left the game" broadcast, NeoEssentials' own custom join/quit message, and its Discord relay call all still fired regardless. All three are now suppressed for a vanished player. Note: a mc2discord channel subscribed to `player_connect`/`player_disconnect` still relays natively on its own, independent of this mod, since that's not a broadcast NeoEssentials can cancel.
- **2026-11-20** ([`b940e3a0`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/b940e3a0)) — **The real remaining cause of "mc2discord incompatible" reports on #78, after the previous two fixes above**: NeoEssentials cancels the vanilla chat event for every message once chat formatting is on (the default), which also blocks a Discord bridge mod's own native relay for every message, not just global/staff — making NeoEssentials' own per-channel `discord.enabled` setting the only remaining path for chat to reach Discord. `local` (the default channel plain, unprefixed chat lands in) shipped with `discord.enabled: false`, so admins with an otherwise fully correct bridge-mod setup still saw no chat reach Discord unless players used the `!` (global) prefix. `local.discord.enabled` now defaults to `true` for new installs, and existing configs are migrated forward (`chat.json` v3 → v4) unless already customized. Set it back to `false` if you want local/proximity chat kept out of Discord.
- **2026-11-20** ([`629fc6c0`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/629fc6c0)) — **Security**: typing a chat channel's configured prefix directly (e.g. `@message` for the default staff channel) bypassed that channel's permission check entirely, unlike the explicit `/staff`-style switch-channel command — any player could post into permission-gated channels, including the private staff Discord relay, with no permission at all. Also closed a gap where staff holding ban/jail/freeze/kick permissions could target other staff or admins with no immunity check (the staff-immunity logic already existed but had never been wired into any command) — a staff member now needs the matching `.override` permission to act on a target holding `.exempt`. Ban/tempban/banip/tempbanip reasons are now sanitized the same way kick/jail/freeze reasons always were (previously only length-checked).
- **2026-11-20** ([`2e5fdcd9`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/2e5fdcd9)) — **Security**: an NPC shop sale could leave a player with both the sale price and the un-sold items if a failed item-removal's compensating rollback was itself rejected — reordered so items are removed and confirmed before any money changes hands. A similar gap in the chest-shop buy-refund path could leave a buyer who paid with neither the item nor a refund; both refund paths now use the same guaranteed-settlement fallback the seller-payout path already had. Also fixed a race between the dashboard's shop-price CSV import and live shop trading on the main thread.
- **2026-11-20** ([`02080170`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/02080170)) — `/neoessentials-permissions` and `/neoe-perms` now check the registered `neoessentials.permissions.list` permission instead of raw vanilla op status, matching every other permission-admin command. `/spawn`, `/setspawn`, `/setspawnhere` and `/spawninfo` no longer throw an error when run from the server console. The permission API's internal backend setters are now guarded against being silently replaced by another mod after NeoEssentials has already initialized.
- **2026-11-20** ([`b3bb3e3e`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/b3bb3e3e)) — **Security**: the bundled dashboard's player-data endpoints (live location, inventory, health, profile, and the online-players list) only required a logged-in session, not an admin one — any self-registered viewer-role dashboard account could read any player's exact live location, inventory and health, including vanished staff. Those endpoints now require admin, and vanished players are masked from the online list, the join/leave events feed, and per-player lookups for any non-admin session.
- **2026-11-20** ([`e9ef032c`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/e9ef032c)) — A delayed teleport (home/warp/spawn/tpa — anything with a warmup) no longer completes if the destination becomes unsafe, or the player gets frozen/jailed, during the warmup; previously both were only checked once, before the delay started. Fixed a race between the dashboard's rules editor and in-game `/rules` edits on the same list. Loosened an overly broad reason filter that rejected any ban/kick/jail/freeze reason containing a plain `%` character. Several per-player caches (home/back data, `/reply` targets, a couple of toggle states) are now cleaned up when a player disconnects instead of growing unbounded over server uptime.
- **2026-11-20** ([`837fbc1a`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/837fbc1a)) — `/kit` no longer charges you before confirming the kit is actually available (cooldown, max-uses, eligibility) — a failed claim previously still took your money with no refund. `/pvp toggle` now has a short combat-tag cooldown (`pvp.toggleCombatTagSeconds`, default 15s) so you can't opt out mid-fight to dodge a loss, and a PvP-blocked hit no longer applies knockback or on-hit enchant effects (Fire Aspect, Thorns) even though it already dealt no damage. Votifier vote rewards are now deduplicated so a replayed or re-sent vote can't be used to farm rewards repeatedly.
- **2026-11-20** ([`c0f7a949`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/c0f7a949)) — The dashboard's external resource-pack registration now validates the URL (must be `http(s)://`) and hash (must be a valid 40-character SHA-1 digest) before pushing the pack to players, instead of accepting whatever was typed into the form.
- **2026-11-24** ([`4673ac89`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/4673ac89)) — **Denying a permission node could be silently ignored** if that node defaults to allowed when nothing is configured (true for most nodes, e.g. `neoessentials.anvil`, `.ext`, `.crafting`, `.grindstone`, `.smithing`, `.stonecutting`, `.nick`, `.teleport.top`/`.jump`/`.jumpto`) — a `-node` entry on a user or group, with no matching positive entry anywhere in the permission chain, was indistinguishable from "nothing configured" internally, so the permission system's registry-default fallback silently re-granted it anyway. Only nodes that default to denied (e.g. `neoessentials.item.powertool`) were actually being blocked by a negation before this fix. Fixes #79.
- **2026-11-30** ([`f865d68f`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/f865d68f)): **Security**: the mod downloaded and loaded database driver JARs from external sources at runtime, and ran external commands on the user's machine, both flagged by CurseForge. Built-in SQLite storage support has been dropped entirely (its driver needed a native library that could not be safely bundled); `storage.type` now supports only `json` (default), `yaml`, or `mysql`. The MySQL driver is now bundled directly in the mod jar instead of being downloaded on first use. The dashboard's admin-only database browser, which was built entirely on the removed SQLite driver, has been removed, along with the one-time legacy `auctionhouse.db` import path. `/backup` no longer runs an admin-configured external shell command; it still runs `save-all` across all loaded levels. The Cloudflare Tunnel feature (which launched an externally installed `cloudflared` binary) has been removed entirely.

---

## [1.0.7] — 2026-10-16

### Added
- **2026-10-17** — Build 5 ([`c73d350d`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/c73d350d4f870af1526567ec1645645f2e877091)) — `/chestshop hologram move` now also accepts zero arguments, moving the hologram to wherever you're currently standing (relative to the sign) instead of requiring an exact offset. Added `/chestshop hologram movepos <signX> <signY> <signZ>` to do the same move-to-your-position without needing to look at the sign — the coordinates come from `/chestshop list`. Also raised the hologram's max offset from the sign from ±4.5 (9×9×9) to ±16 (32×32×32), so it can be placed on a decorative structure away from the actual sign/chest.
- **2026-10-24** — Build 14 ([`28d8ec7a`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/28d8ec7a2728f2f2726ee65a2a9c13ac52f17d79)) — `/dashboardregister`'s help and `start` now show a clickable link to the paired external dashboard's own `/register` page when one is configured, instead of only the in-game token flow — registering through the website doesn't need a temp password shown in chat at all. Internal-only servers (no external dashboard paired) are unaffected. Relates to #75.
- **2026-10-30** — Build 15 ([`349cf605`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/349cf6059a7b6f6fda4968c0c1fd21fb3e5bbf36)) — The mod can now run the internal (bundled) dashboard behind its own Cloudflare Tunnel, mirroring the external dashboard's existing Docker-based setup. New `/dashboard tunnel enable <token>|disable|status` commands and `webDashboard.tunnel.*` config launch and supervise an already-installed `cloudflared` connector (the mod never downloads/installs the binary itself) as a subprocess tied to the dashboard's own start/stop lifecycle.
- **2026-11-02** — Build 16 ([`c9cde4e3`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/c9cde4e33d1b00b547efb81fe0649210cec74318)) — **Per-group dashboard permissions** — an in-game permission group can now be given granular dashboard access instead of only the 4 fixed roles (Admin/Operator/Moderator/Viewer). A new `webDashboard.groupPermissions` config maps a group name to a list of `{tab, access}` grants (read or write, per dashboard tab); a player's role syncs to this automatically based on their primary in-game group, the same way the existing admin-group sync already works. Supported on both the internal (bundled) and external (Laravel) dashboards.

### Fixed
- **2026-10-17** — Build 5 ([`c73d350d`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/c73d350d4f870af1526567ec1645645f2e877091)) — **`/tp` silently required real vanilla op status instead of any NeoEssentials permission** — even a full `neoessentials.*` wildcard admin got "Unknown or incomplete command". `/tp` shared its name with vanilla's own command (a redirect to `/teleport`), and Brigadier's node-merge on same-named commands keeps the first-registered node's permission check/redirect, silently discarding ours. Fixed by removing vanilla's `/tp` before registering ours, the same pattern already used for `/msg`/`/ban`/etc.
- **2026-10-18** — Build 10 ([`81c7a57a`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/81c7a57a3226783c4b3da7e385c638a5284d9851)) — Reduced per-hologram scheduler overhead with no behavior change: the dimension→level lookup is now cached once per refresh/animation cycle instead of re-scanned for every single hologram, and a hologram whose dimension isn't loaded now skips the main-thread round trip entirely. A static (non-animated) hologram line now short-circuits its `{animation:NAME}` placeholder check on a reference comparison instead of re-running `toLowerCase().contains(...)` on every animation tick (default every 50ms) for its entire lifetime.
- **2026-10-20** — Build 11 ([`76d1901f`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/76d1901f7b451af60aa3549ff2d5997fc52fb88f)) — The dashboard's "Reset password" action always showed a generic "Password reset for X." toast instead of the actual generated temporary password — the backend returns it under `tempPassword`, but the UI was reading `password`. Fixes #75.
- **2026-10-24** — Build 12 ([`efdf37cf`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/efdf37cf3d86496e5aba3addd538e8a5b4cc5666)) — `/dashboardregister complete <username> <password>` leaked the typed password into the server console log, same as any command does. It now only takes a username; the mod generates a one-time temp password server-side and shows it in chat, requiring a password change on first login. Fixes #75.
- **2026-10-30** — Build 15 ([`a9ec4ae1`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/a9ec4ae1727db20f4f30baae92dd87adde3c7a51)) — Polished the internal (bundled) dashboard's login page to match the external dashboard's existing design pass — the login card now uses the shared `dash-card` panel styling and `hover-lift` interaction instead of a plain bordered box.
- **2026-10-30** — Build 15 ([`c15a5ad9`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/c15a5ad988dbbcc55a01c89cd4b11601a04dd4e4)) — The "config splitting available" notice could repeat in a joining admin's chat on every server restart instead of showing once — its "already shown" marker only persisted after a 2-second post-join delay actually completed, so a quick join/leave (or any failed write) made it queue again next boot. It's now console-only (the unconditional console log lines already covered the same information every boot, without that fragility).
- **2026-11-02** — Build 16 ([`6dfe3743`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/6dfe374384b8ba7ddfe5b31d6984b0ef00604a19)) — `/rtp` and the misc teleport commands could still land you in an unloaded chunk right at a chunk border — the same raw `(int)` cast on destination coordinates already fixed in `/spawn`/`/home`/`/tpa` (issue #72) was still present at 6 call sites in `RandomTeleportManager`/`MiscTeleportManager`. Switched to `Math.floor()`, matching the existing fix.
- **2026-11-02** — Build 16 ([`9d62fcfc`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/9d62fcfc9f01195173c09a1f11b68bbb3218bb57)) — Kit loading threw an error on every server start — `loadKits()` ran during command registration, before vanilla's own item-component system is ready to build an `ItemStack`, which is what actually threw (not any of NeoEssentials' own code, despite the error pointing that way). It now only loads after the server has fully started, which already existed for exactly this purpose but wasn't being used as the sole loader.
- **2026-11-02** — Build 16 ([`77ea8b33`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/77ea8b33385f3232ab12cb3cfc2c40afa6bfb9ca)) — Mute/AFK/advancement messages sent to Discord could skip mention-sanitization and the character-limit truncation that chat messages already got, since each bridge adapter (SDLink/Mc2Discord/DCIntegration/Webhook) built its own message string independently and this kept getting missed when a new event type was added. These now go through shared, always-sanitized formatting helpers instead.
- **2026-11-03** — Build 19 ([`d7db9ef1`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/d7db9ef1221e4c76a2d739495a0fdef542ff80a4)) — **Security: dashboard account impersonation** — `GET /api/auth/discord?username=<name>` and the legacy `POST /api/auth/login {"type":"minecraft"}` flow both minted a real dashboard session from a bare, unauthenticated username string — anyone who knew (or guessed) a staff member's Minecraft username could log in *as* them, up to full Admin, with no password and no real Discord OAuth2 exchange despite the route's name. Both replaced with a challenge-response flow: the browser starts a login attempt for a claimed username, the real player confirms it in-game with the new `/dashboardlogin <code>` command, and only then does a session get minted — using the in-game-verified identity, never the originally-claimed one. Neither bundled dashboard frontend ever called the vulnerable routes directly, so nothing else needed updating.
- **2026-11-03** — Build 19 ([`8fdcf646`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/8fdcf6469632d3ddab2a465a49232ee1b8595d5b)) — Editing a hologram's lines/frames (`/hologram addframes`/`addline`/`removeline`/etc.) while it was visible could throw an `IndexOutOfBoundsException` or briefly show garbage text — the backing lists were plain `ArrayList`s, mutated from the command thread and iterated by the animation scheduler roughly every 50ms with no synchronization. Switched to `CopyOnWriteArrayList`.
- **2026-11-03** — Build 19 ([`132bb8c5`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/132bb8c5f3687bb56abbf6b214328d9c7d732af3)) — ~16 manager singletons used an unsynchronized `if (instance == null) instance = new X();` pattern unsafe against the dashboard's own HTTP handler threads calling the same singleton concurrently with the main server thread — in the worst case, two separate instances could silently exist at once (e.g. an API key created via the dashboard not recognized by in-game commands). All now synchronize their `getInstance()`.
- **2026-11-03** — Build 19 ([`28d80368`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/28d803680d6356fa4ac310557c649b6f56f2ee57)) — A failed database/file write (disk full, locked database, dropped connection) during a ban, mute, balance change, or permission edit was silently swallowed — the admin action still reported success, and the change existed only in memory until the next restart reverted it with no warning to anyone. Every persistence call across the mod now checks and surfaces the actual result instead of assuming it always succeeded.
- **2026-11-03** — Build 20 ([`2cce5f8c`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/2cce5f8cbea07b38f96ca0d831222c63f07e8ecd)) — **Security: CUSTOM-role privilege escalation to full Admin** — a CUSTOM-role dashboard user granted write access to the "users" or "apikeys" tab could fall through a stale admin-only path list and mint a brand-new Admin account, promote themselves directly, or create a durable non-expiring API key — turning an intentionally scoped tab grant into unrestricted, permanent dashboard control. Both paths are now always admin-gated regardless of tab grants. Also stops a created API key from defaulting to Admin when its role field is omitted.
- **2026-11-03** — Build 20 ([`50f2acff`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/50f2acffe374eb3c9a86f36a2f9373d0d81cd201)) — The dashboard's "run command" endpoint and its periodic stats sampler/player-statistics endpoint read and mutated live entity/chunk/world state straight off dashboard HTTP threads, racing the main tick loop — both now correctly marshal onto the main server thread. Also fixed the dashboard's directory delete-with-backup silently doing no backup at all for directories (claimed success with nothing written) and a `TeleportLocation.equals()`/`hashCode()` contract violation that could break any future use in a hash-based collection.
- **2026-11-03** — Build 20 ([`7caecb9a`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/7caecb9a4c52146c6a8378f58217036ab09cb12a)) — Config saves (crates, leaderboard boards, scoreboard, teleport/warp settings, cloud storage credentials) silently swallowed write failures the same way `DataStore.put()` did before the Build 19 fix — a disk issue made "saved"/"updated" dashboard and command responses lie while the change only existed in memory. Every save path that reports success to a user now checks the actual result. Also fixed an unguarded crate-reward command dispatch, a backup snapshot's reported file count not reflecting files it actually failed to read, and a virtual crate key being treated as spent even when the balance decrement failed to persist.
- **2026-11-03** (Build 21, [`74f327a9`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/74f327a9)): Three more dashboard handlers were still reading/mutating live `MinecraftServer`/`ServerPlayer`/Brigadier-dispatcher state straight off the dashboard's own HTTP threads, racing the main tick loop, the same hazard already fixed for their sibling handlers in the same files back in Build 20: freeze/unfreeze (next to the already-fixed vanish/jail), command autocomplete suggestions (next to the already-fixed command execute), and the server-statistics endpoint (next to the already-fixed player-statistics endpoint). All three now correctly marshal onto the main thread.
- **2026-11-04** (Build 25, [`610b4bfb`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/610b4bfb)): `/effect <player> <effect> <duration>` built its potion effect with an unregistered holder, which the game's own NBT-save codec rejects, silently aborting that player's entire data save on every autosave or logout until the effect was cleared, rolling back any progress made in between. Now uses the real registered holder for the effect instead. Also fixed `/effect` ignoring its own `commands.effect` config toggle. Fixes #76.
- **2026-11-04** ([`e3ea3d51`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/e3ea3d51)): `/ptime`, `/pweather`, `/spawnmob`, and `/unlimited` each had their own enable/disable toggle in `config.json` but were registered regardless of it, same bug class as `/effect` above. All four now actually respect their config toggle.
- **2026-11-04** ([`d2eb1b63`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/d2eb1b63)): 24 more commands had the same unused-toggle bug as `/effect`/`/ptime` above: `/fireball`, `/tree`, `/break`, `/ice`, `/bottom`, `/tpaall`, `/broadcastworld`, `/firework`, `/nuke`, `/antioch`, `/kittycannon`, `/beezooka`, `/itemdb`, `/potion`, `/info`, `/rest`, `/backup`, `/broadcast`, `/time`, `/weather`, `/kill`, `/gamemode`, `/tpo`, `/tpoffline`, `/condense`, `/showkit`, `/powertoollist`, `/customtext`, `/payconfirmtoggle`, `/ciconfirmtoggle`, `/item`, `/rtoggle`, `/me`, `/tptoggle`, `/gc`, `/lightning`, `/skull`, `/itemname`, `/itemlore`, `/remove`, `/loom`, and `/cartography` each had their own `config.json` toggle that was never checked. All now actually respect it.
- **2026-11-04** ([`8990b634`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/8990b634)): `/world`, `/spawner`, and `/recipe` had the same unused-toggle bug as above. `/warpinfo` had it worse: it's registered directly from the mod's bootstrap instead of through `/warp`'s own registration path, so it bypassed both its own toggle and the teleportation module's on/off switch entirely. All four now respect their config toggle (and `/warpinfo` the module switch too).
- **2026-11-04** ([`fcf4f24b`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/fcf4f24b), `1.21.x` only): `/potion add` and the dashboard's player-effect endpoint had the same unregistered-holder bug as `/effect` did before the Build 25 fix - the former silently aborted the held item's own NBT save once it entered a serialized inventory slot, the latter was never touched by that fix since it's reached through the dashboard's REST API instead of the command. Both now use the real registered holder.
- **2026-11-04** ([`d76d6782`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/d76d6782)): **Security** - the dashboard's database-browser REST API (list/browse/export plugin databases, including a raw-SQL `/query` endpoint) existed in the codebase with no authentication at all and was never actually wired up to the dashboard's HTTP server, so it was unreachable - but if it had ever been registered without that gap being caught, anyone could have run arbitrary SQL against every plugin database (economy, auction house, permissions) with no login required. Added the same admin-only check every other dashboard endpoint uses, closed a table-name SQL-injection path in the schema/export endpoints, rejected stacked SQL statements in `/query`, and registered it through the dashboard's normal auth middleware so it's now an actually-secured feature instead of a live landmine.
- **2026-11-04** ([`e08de38b`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/e08de38b)): **Security** - five more dashboard REST handlers had the identical bug as the database browser above: no auth check, never registered. Between them they covered full resource-pack upload/delete, scheduled-task CRUD and manual execution, server log tailing/search/download, and a full raw NBT dump of every player's `.dat` file (inventory, position, health, ender chest) with wide-open CORS. All five now have the same auth checks every other dashboard endpoint uses and are registered through the dashboard's normal auth middleware. Also found and resolved an architecture issue this surfaced: a dead `ModerationHandler` duplicated ban/appeal management already correctly handled by the live `ModerationEndpoint` against the same store, which would have meant two divergent parallel ban systems if both were ever live at the same path. Split out its one genuinely unique piece (whitelist management, which nothing else covered) into its own `WhitelistHandler` at `/api/whitelist`, and fixed that code's session lookup, which never read the real logged-in username at all - it recorded the literal string "admin" for every whitelist change regardless of who actually made it.
- **2026-11-04** ([`8e550dca`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/8e550dca)): 17 more manager singletons (including `ModerationManager` and `DatabaseManager`, both touched by the fixes above) had the same unsynchronized `getInstance()` race already fixed for ~16 others back in Build 19 - the dashboard's HTTP threads and the main server thread could both see an uninitialized singleton at once and each construct their own separate copy, so a change made through one (e.g. a ban) could be invisible to code holding the other. All now synchronize their `getInstance()`.
- **2026-11-04** ([`cdeac9b4`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/cdeac9b4)): **Security** - Votifier V2's vote-signature check compared the HMAC with a plain string comparison, which stops at the first mismatched byte and leaks a timing side-channel an attacker could use to brute-force the signature one byte at a time instead of needing the real shared token. Switched to a constant-time comparison.
- **2026-11-04** ([`3bd89034`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/3bd89034)): `/effect`'s target is mandatory, so it never got the self-vs-others permission split every other admin-targetable command has - any player with the base permission could apply or clear effects on anyone, not just themselves. Added `neoessentials.effect.others`. Also documented `ptime`/`pweather`/`spawnmob`/`unlimited`'s existing `.others` tiers, which were missing from the permission reference despite it claiming to list every node in the mod.
- **2026-11-04** ([`b3b490f1`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/b3b490f1)): The dashboard's CUSTOM-role tab-permission system had no tab mapped for any of the 6 handlers secured earlier in this changelog, so a server admin could never grant a staff member access to them short of making them full Admin. Added tabs for resource packs, server logs, scheduled tasks, and whitelist management. The database browser and raw player-data dump stay deliberately unmapped (and so full-admin-only), matching how user/API-key management already works.
- **2026-11-04** ([`a99a19bd`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/a99a19bd)): `/spawnmob` had no way to restrict which entity types a player could spawn - anyone with the base permission could spawn a Wither as freely as a cow. Added `spawnmobSettings.mob-spawn-blacklist` (blocks specific entities outright) and an opt-in `spawnmobSettings.permission-based-mob-spawn` mode with a per-entity `neoessentials.spawnmob.spawn.<namespace>.<entity>` permission, mirroring `/item`'s existing `permission-based-item-spawn`. Both default to off, so this changes nothing for servers not using them.
- **2026-11-04** ([`ff33e702`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/ff33e702)): A crate key alone was always enough to open any crate, with no way to restrict a specific one (e.g. a "legendary" crate) to a specific rank. Added an opt-in `crateSettings.permission-based-crate-open` mode with a per-crate `neoessentials.crate.open.<crateId>` permission. Also registered and documented the previously-unregistered base `neoessentials.crate.open`/`.preview`/`.admin` permissions, which the reference had no entries for at all. Off by default, so nothing changes unless a server enables it.
- **2026-11-04** ([`3055fe80`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/3055fe80)): `/enchant` had no way to restrict which specific enchantments a player could apply - the base permission let anyone enchant with Mending or Unbreaking III as freely as Sharpness. Added an opt-in `items.permission-based-enchant-type` mode with a per-enchantment `neoessentials.item.enchant.with.<namespace>.<enchantment>` permission. Off by default, so nothing changes unless a server enables it.
- **2026-11-04** ([`a71ec7a6`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/a71ec7a6)): `items.item-spawn-blacklist` and `permission-based-item-spawn` are documented as blocking dangerous items (bedrock, command blocks, barriers) from being spawned by any command, but the actual check was only ever wired into kit-definition validation - `/item` (the command the feature's own config comment describes) and `/give` both silently never enforced it, so a player with either base permission could spawn blacklisted items freely. Both commands now enforce it. `/give` also gained `neoessentials.give.others`, since its target is mandatory and any player with the base permission could give items to anyone, not just themselves.
- **2026-11-04** ([`0c2913be`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/0c2913be)): Crate rewards had the same item-spawn-blacklist bypass just fixed for `/item` and `/give` above — `CrateManager.grantReward()` handed out a reward's item unconditionally, never checking `items.item-spawn-blacklist`/`permission-based-item-spawn`. A blocked reward item is now withheld (chat notice + log warning) instead of handed out; reward commands and the rare-reward broadcast are unaffected.
- **2026-11-04** ([`6dcb7eab`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/6dcb7eab)): The dashboard's "Give item" player action (`PlayerEndpoint.handleGive`) had the same item-spawn-blacklist bypass as `/item`/`/give`/crate rewards above — a second, separate give-item code path that never checked the blacklist/permission system. It now returns an error response instead of silently handing out a blocked item.
- **2026-11-04** ([`77a81816`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/77a81816)): The dashboard's "Spawn mob" player action (`PlayerEndpoint.handleSpawnMob`) had the same bug against `spawnmobSettings.mob-spawn-blacklist`/`permission-based-mob-spawn` that `/spawnmob` already enforces — a separate spawn-mob code path that bypassed it entirely. It now returns an error response instead of silently spawning a blocked entity type.
- **2026-11-04** ([`8dae3a68`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/8dae3a68)): `/tp <player> <target>` (forcibly teleporting another player) was gated by the same base `neoessentials.teleport.tp` permission as teleporting yourself — the same self-vs-others gap already fixed for `/effect`/`/give`. Added `neoessentials.teleport.tp.others`. Also corrected a stale wiki entry that wrongly attributed `/tp`'s real permission check to `neoessentials.teleport.admin.tp` (that node is only used internally by `/helpop`), and documented `/tp`/`/tphere`/`/tppos`/`/top`/`/tpr`, which the permission reference was missing entirely.
- **2026-11-04** ([`d5591d75`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/d5591d75)): Added an opt-in per-effect-type permission for `/potion add` (`items.permission-based-potion-effect`, off by default), mirroring `/enchant`'s existing per-enchantment-type permission — `neoessentials.potion.with.<namespace>.<effect>` (or a `<namespace>.*` wildcard) lets admins reserve specific mob effects like Instant Damage for a rank. Also documents `/potion` in the permission reference, which was missing it entirely.
- **2026-11-05** ([`926b97c1`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/926b97c1)): Added the same opt-in per-effect-type permission for `/effect` (`items.permission-based-effect-type`, off by default) — `neoessentials.effect.with.<namespace>.<effect>` (or a `<namespace>.*` wildcard) lets admins reserve specific status effects for a rank on top of the existing self-vs-others split.
- **2026-11-05** ([`c704200a`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/c704200a)): The dashboard's "Apply effect" player action had the same bypass as the dashboard's give-item/spawn-mob actions before their fixes above — a separate apply-effect code path that never checked `neoessentials.effect.with.<namespace>.<effect>`. Checked against the target player, since the dashboard has no in-game sender to check against.
- **2026-11-05** ([`d26cae1b`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/d26cae1b)): `/unlimited <item>` could make any item on `items.item-spawn-blacklist` (bedrock, TNT, etc.) permanently infinite with no check at all — `ItemSpawnHelper.isBlacklisted()` existed for exactly this but was dead code, never actually called anywhere in the mod. Now wired in.
- **2026-11-05** ([`590246fa`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/590246fa)): **Security: path traversal** — the dashboard's per-player NBT dump endpoint (`GET /api/playerdata/{uuid}`) concatenated the raw URL path segment directly into a file path with no validation that it was a real UUID, letting an admin-gated caller escape the playerdata directory and read arbitrary `.dat` files elsewhere on disk. Now rejects anything that isn't a valid UUID with a 400 before it's ever used to build a path.
- **2026-11-05** ([`13c33bd6`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/13c33bd6)): `/nick` rejected valid nicknames using `&#RRGGBB` hex color codes with "Invalid nickname format" — the validation regex capped the raw input string (markup included) at 32 characters instead of the actual 3–16 visible-character limit, which is already enforced separately after stripping color codes. A short nickname with each character individually hex-colored could easily exceed 32 raw characters and get rejected before that real check ever ran. Fixes #77.
- **2026-11-05** ([`c21cf049`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/c21cf049)): Follow-up to #77 — a hex-colored nickname set successfully but rendered as nothing in chat (worked fine in the tab list). Every consumer of the stored nickname except the tab-list override packet pre-converted `&` to `§` before the string reached `ChatComponentUtil.parseColorCodes()`, whose hex matcher only recognizes `&#RRGGBB` while the `&` is still literal — once converted, the entire colored portion silently dropped. Removed that premature conversion everywhere else a nickname feeds into color parsing: chat's clickable displayname, the `{displayname}` placeholder, the tablist header/footer, `/nick`'s own confirmation messages, and `/realname`'s listings.

---

## [1.0.6] — 2026-08-27

### Added
- **2026-10-09** — Build 87 ([`786492e9`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/786492e93cd10a24ac9d4ab0444d62b10e4d0008)) — **Live balance in the NPC shop window** — the balance was only shown in the window title, which can't change while the window is open, so players had to close and reopen the shop to see it update after a purchase. Now shown on a gold ingot in the bottom-right slot instead (when no listing already uses that slot), refreshed after every buy/sell click.
- **2026-10-09** — Build 86 ([`d82acad1`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/d82acad1c93bd92b9e91ea20a69a2749b19ca151)) — Fixed `/npcshop additem` and NPC shop listings treating any modded item with no `worth.yml` entry (e.g. `mekanism:osmium_ingot`) as unknown — `ShopTransaction.resolveItem` only ever asked `WorthManager`; it now goes through `ShopParser`'s lookup, which falls back to the item registry.
- **2026-10-09** — Build 85 ([`a7208a94`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/a7208a94fe1830740627b461d85e325c2cbaf451)) — Modded ids now work in `/npcshop additem`, `addcommand` and `entitytype` (e.g. `mekanism:osmium_ingot`, `adorablehamsterpets:hamster`) — those arguments previously stopped at the `:`. They tab-complete from the item/entity registry, and `entitytype`'s `<ai>` is now optional (left out = keep the current setting).
- **2026-10-08** — Build 84 ([`6a3dc7be`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/6a3dc7be7e8be88a7b9e738507ff043c85f32abb)) — **Easier shops** — `/npcshop` commands accept the shop's name or `this` (the shop NPC you're next to) instead of its id; new `/npcshop additemhand <shop> <buy> <sell>` sells the held item with its data and stack size; `/npcshop editlisting <shop> <slot> price <buy> <sell>`; slots now start at 1. In the NPC shop window, shift-click buys/sells up to a stack and the title shows your balance. Purchases above the new `shop.confirmAbove` config (default 1000, 0 = off) need a second click to confirm, for NPC and sign shops. `/chestshop info` on a `[Command]` sign also shows its commands to whoever can manage it.
- **2026-10-07** — Build 83 ([`4ab8fcaa`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/4ab8fcaafb4a911f7a8e6f178e1282a333a8ffe9)) — **Command shops** — shops can now sell commands instead of items: `/npcshop addcommand <shop> <icon> <price> <command>` (configure with `/npcshop editlisting`), or an Admin Shop sign with `[Command]` on line 2 and a label on line 4 (configure with `/chestshop command add|clear|list|runas|permission`). Commands run from the console by default or as the buyer, support `{player}`/`{uuid}`, and can require a permission node. Every command is checked before the buyer is charged, so a broken or unpermitted command refuses the purchase instead of taking the money.
- **2026-10-06** — Build 82 ([`814b32ea`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/814b32ea6d2a3eb405b6083a84b7343c68610bce)) — **Configurable message prefix** — the `[NE]` tag in front of command feedback and admin notices is now `general.messagePrefix` in config.json (`&` colors and `&#RRGGBB` supported, `""` removes it).
- **2026-09-16** — Build 77 ([`1c4cc11c`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/1c4cc11caf760ddaefb9ca2dfe3e14f4b59f440f)) — **Valued permission nodes, used for FTB Chunks claim-limit perks** — NeoEssentials groups could only store plain granted/denied permission strings; some third-party mods (FTB Chunks' `ftbchunks.max_claimed`/`ftbchunks.max_force_loaded`) expect a *number* instead, queried through NeoForge's typed `PermissionNode<Integer>`/`PermissionNode<String>` API — previously NeoEssentials only ever answered `BOOLEAN` nodes and fell through to the default (OP-only) resolver for anything else. Added a per-group `"meta"` map in `permissions.json` (node → value), resolved through the same closest-group-wins inheritance chain regular permissions already use, and wired into NeoForge's Permission API for `INTEGER`/`STRING` node types. The rank ladder below now grants progressively higher FTB Chunks claim limits per tier as an example — only takes effect if a mod actually queries limits through NeoForge's Permission API rather than its own separate config (e.g. FTB Ranks' own `ranks.json`).
- **2026-09-16** — Build 76 ([`6233db30`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/6233db30f89fabfb28f37af0ab85ce82d9ca2e18)) — **Rank ladder with playtime auto-promotion, and `permissions.json` is now a live config** — added a `guest → member → vip → vip+ → mod → admin → owner` group ladder to the default seed, each tier inheriting the one below with progressively higher `/home` slot limits through vip+; `guest` auto-promotes to `member` after a configurable `/playtime` threshold (default 24h, `permissionsAutoPromote` in `config.json`), checked every 5 minutes for online players — vip/vip+/mod/admin/owner stay manually assigned. `permissions.json` itself stopped being a one-time first-boot seed: every group it defines is now re-applied on every server start and `/permissions reload`/`/neoe reload` — config always wins over in-game group edits for a group listed there, so editing the file and reloading actually takes effect instead of silently doing nothing.
- **2026-09-16** — Build 75 ([`6f9a1e6e`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/6f9a1e6e1a9c7b020308fa9fd223ff49d926538f)) — **Third-party command permission gate** — NeoEssentials could only require its own permission nodes on its own commands; a new `command_permissions.json` now lets an admin map an arbitrary command path — including a specific subcommand — added by another mod (or a vanilla command) to a NeoEssentials permission node. A `RegisterCommandsEvent` listener running after every other mod's registration reflectively wraps each targeted command node's executor with a live permission check (deepest configured path wins when both a command and one of its subcommands are mapped), sending the same denial message NeoEssentials' own commands use. Re-reads the mapping on every invocation, so `/neoe reload` picks up a changed permission node with no restart.
- **2026-09-16** — Build 74 ([`1b1dda8f`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/1b1dda8fdcf2764b976ba3a3674729eba0b78876)) — **`/back` is now a bounded undo-stack** — previously remembered only the single most-recent death or teleport-origin location (picked via timestamp comparison); it now pushes every teleport origin and death location onto one per-player LIFO stack (`teleportation.backSettings.maxBackHistory`, default 10), so chaining `/tpa`, `/spawn`, `/home` lets `/back` walk back through each hop in turn. Purely in-memory — cleared on disconnect and server shutdown, so a stale history never resurfaces on rejoin or restart (previous disk-backed persistence was dropped entirely).
- **2026-09-15** — Build 70 ([`059dc153`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/059dc1534146b3f6a6ff12f4694164e43049064a)) — **Fixed /spawn and /home instability near chunk borders, added a PvP system** — Teleport preloading computed the chunk to force-load via a raw `(int)` cast on the destination coordinates, which truncates toward zero instead of flooring; right at a chunk border on the negative side this silently loaded the wrong (neighbouring) chunk, leaving the real destination unloaded and causing a false "unsafe location" — switched to `Math.floor()`, matching how the safety check itself already computed the block position (issue #72). Also added `/pvp on|off|toggle`: a server-wide PvP switch plus a mutual per-player opt-out, temporary newbie-protection immunity for new players, and safe-zone integration reusing the same YAWP region list teleportation already uses to block teleports — a blocked hit cancels cleanly and messages both players instead of just going through.
- **2026-09-09** — Build 69 ([`3d3f059a`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/3d3f059ad1bdf769b64a0938384afe19627dcfda)) — **NPC shops can now use any registered entity type, with an AI on/off toggle** — `/npcshop create` still defaults to the classic ArmorStand, but `/npcshop entitytype <id> <type> <ai>` lets an admin switch an existing shop to any already-registered entity type (vanilla or from another installed mod, e.g. `minecraft:villager`), converting it in place. AI-enabled Mobs keep their normal goals/animations but are leashed back to their spawn point so they can't wander off; AI-disabled Mobs are frozen in place exactly like the old ArmorStand behavior. Still never registers a custom EntityType itself, so non-NeoEssentials clients can't be disconnected by an unknown registry key.
- **2026-09-08** — Build 68 ([`9e8ec571`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/9e8ec57143651437df86479a9b812dbfa6b05b8d)) — **Fixed doubled rank prefixes in Discord** — a bridge mod's own native relay (e.g. SDLink's `chat.playerMessages`) reads `Player.getDisplayName()` (which carries whatever prefix NeoEssentials wrote onto the vanilla scoreboard team for the nametag/tab-list) and separately re-resolves the same rank prefix itself, stacking both. NeoEssentials' own Discord messages (chat, join, leave, mute, AFK, advancement, private messages — across SDLink/Mc2Discord/DCIntegration) now resolve the prefix independently, straight from the permission system, so they can never double regardless of what the nametag/tab-list shows. Combined with disabling a bridge mod's own native relay (see the existing conflict-detection warnings), Discord now shows a single correct prefix with zero compromise to in-game nametag/tab-list display. Verified live against a real connected Discord server.
- **2026-09-07** — Build 67 ([`9ef44cb0`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/9ef44cb00aa1cc860dafed32712737c19917ea89)) — **Wider Discord event coverage for Mc2Discord and DCIntegration** — Mc2Discord now relays AFK status changes and private messages (previously silent no-ops), plus its chat/join/leave/advancement avatar now reads `discordEmbedTemplate.authorIconUrl` instead of a hardcoded URL. DCIntegration now relays advancement/mute/AFK events when routed to an explicit Discord channel (previously silent no-ops) — advancement specifically was confirmed via bytecode to already post natively for linked players, so this is additive-only, exactly like DCIntegration's existing join/leave override support.
- **2026-09-07** — Build 66 ([`4282e36a`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/4282e36a5b4860ec472387129788c688e6ee7cdb)) — SDLink/Mc2Discord's native-relay conflict warnings (previously console-only) are now also exposed via `GET /api/discord/status`'s per-adapter `nativeRelayWarnings` array, so the web dashboard's Discord status panel can surface them to an admin configuring integration through it.
- **2026-09-07** — Build 65 ([`c7cc2bd2`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/c7cc2bd22e025a3408004d565efa7d952ac8e33c)) — **Rich Discord embeds for join/leave/mute/AFK/advancement (SDLink)** — these events, when routed to an explicit `discordEventChannels.<event>.channelId`, previously sent a bare text line even though chat messages routed the same way already get a full styled embed via `discordEmbedTemplate`. Each event now has its own nested `discordEmbedTemplate.<event>` override with sensible built-in defaults (its own color, `{player}`/`{message}` placeholders, optional timestamp) — set an event's `enabled` to `false` to keep the old plain-text line for just that event.
- **2026-09-07** — Build 64 ([`7f95b97d`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/7f95b97d710e709438b93e65913d11a451e57c8d)) — SDLink's native-relay conflict detection now parses `simple-discord-link.toml` with a real TOML parser instead of a best-effort text scan, so a comment or unusual formatting in that file can no longer silently defeat detection. Also: any player-suppliable text sent to Discord (chat messages, private messages, mute/AFK reasons, advancement names) is now truncated before sending across all three bridge-mod adapters, so a message over Discord's ~2000-character cap can no longer fail silently or throw.
- **2026-09-07** — Build 63 ([`4e920427`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/4e9204274fc358ea72ede6a3908e1f46fe5a180b)) — **Discord role → permission group sync** — a new `discordrolesync.json` maps Discord role IDs to NeoEssentials permission groups. Implemented via DCIntegration for now (its JDA client is directly reachable for a member's role list; SDLink's role lookup has no public API for this, Mc2Discord isn't wired up yet). A linked player holding a mapped role is set to the matching group (highest-priority group wins if they hold more than one); re-checked periodically and immediately on join. Only ever grants/upgrades a group, never demotes — and only applies when NeoEssentials' own internal permission manager is active, not an external adapter like LuckPerms/FTB Ranks.
- **2026-09-07** — Build 62 ([`d1ccffca`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/d1ccffca71a30a06d1aa95c4c14b953d387a4520)) — **Mc2Discord native relay conflict detection** — NeoEssentials now reads `config/mc2discord.toml` on startup and checks whether Mc2Discord's own channel subscriptions already relay chat/`player_connect`/`player_disconnect`/`player_advancement` events natively. When they do, NeoEssentials' own default-route send for that event type is suppressed to avoid posting it twice. Explicit per-channel Discord overrides (`discordEventChannels`/`chat.channels.*.discord.channelId`) always still send, since those are assumed to target a channel Mc2Discord's native relay doesn't touch. A warning is logged naming which subscription keyword triggered the suppression, so an admin can remove it from `mc2discord.toml` if they'd rather NeoEssentials format the message instead.
- **2026-09-07** — Build 61 ([`8ccf84d9`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/8ccf84d91f95ce87d97deb1414f74bfed7e5f879)) — **Generic Discord webhook relay** — a new `webhookUrl` field alongside `channelId` in every `chat.channels.*.discord` block and `discordEventChannels.*` entry lets NeoEssentials post chat/join/leave/mute/AFK/advancement/private-message events straight to a Discord webhook URL over plain HTTPS, with **no bridge mod (SDLink/Mc2Discord/DCIntegration) installed at all** — no bot token, no gateway connection. Chat/advancement messages impersonate the sending player via Discord's per-message username/avatar override. A webhook added or changed via `/neoe reload` takes effect immediately, unlike installing a new bridge mod.
- **2026-09-07** — Build 60 ([`e7a908bc`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/e7a908bc77afcd69e0f9aeb2df46336b6b26a6ff)) — **Per-event Discord channel routing** for join/leave/mute/AFK/advancement/private-message events, via a new `discordEventChannels` config section — previously only chat messages could be routed to a specific Discord channel (`chat.channels.<name>.discord.channelId`); every other event type was locked to whichever single channel each bridge mod's own native config pointed at. Lets you, for example, send joins/leaves to a `#server-log` channel while keeping mutes in a private `#mod-log` channel. Supported by SDLink and Mc2Discord for all six event types; DCIntegration additionally gained join/leave routing (previously unavailable there at all, to avoid duplicating its native mixin-driven relay — the new routing is additive-only, so it doesn't touch that native relay).
- **Sidebar scoreboard system** — `/scoreboard toggle|reload|enable|disable|info|preview|
  board list|set title|set line|player ...|group ...`. Config-driven named boards with
  priority-ordered conditions (`perm:`, `world:`, placeholder comparisons), per-line
  animation, per-group/per-player title/line overrides, a persisted per-player toggle, and
  a dashboard endpoint (`/api/scoreboard`) for reading/editing boards. Renders entirely via
  direct per-connection packets (not the shared server scoreboard), so different players can
  see different boards or values at the same time with no cross-player interference.
- **General leaderboard system** — `/leaderboard` (alias `/lb`) generalizes `/baltop`
  (still works unchanged) into a registry any stat can plug into. Ships with four boards:
  `money`, `kills`, `mob_kills`, `playtime` — the last three read Minecraft's own per-player
  stat tracking directly (online players live, offline players from their stats file), no
  new event tracking needed. Exposes `{leaderboard_<board>:<rank>:name|value}` placeholders
  (usable in the new scoreboard's line config) and a read-only dashboard endpoint
  (`/api/leaderboard`).
- **Leaderboard boards are now config-driven** (`leaderboard.json`), not hardcoded — admins
  can register any vanilla-tracked per-player stat (blocks mined by type, mobs killed by
  type, distance traveled, deaths, ...) as a board just by adding an entry, using the same
  criteria-string format vanilla's own `/scoreboard objectives add` accepts. Also adds
  "custom" boards — point totals nothing in Minecraft tracks, settable via
  `/leaderboard admin set|add|reset|create|delete`, the dashboard, or another mod (see
  `LeaderboardAPI`, a one-line integration surface for external mods to register their own
  boards, mirroring `PlaceholderAPI`).
- **`/leaderboard hologram create <board> <id> [lines]`** — generates a hologram with ranked
  leaderboard lines in one command instead of typing each line by hand. Holograms already
  resolve `{placeholder}` tokens live on a refresh timer, so the generated
  `{leaderboard_<board>:<rank>:name|value}` lines keep updating on their own — no new
  rendering mechanism, just a convenience generator on top of the existing hologram system.
- **Leaderboards can now rank things other than players.** Every board previously assumed its
  entries were real Minecraft players (a UUID resolved to a name via a Mojang profile
  lookup) — there was no way to build a "top shops by sales" board at all. Generalized the
  entry/provider contract (new `NamedStatProvider` interface) so a board can be keyed by any
  stable id with its own display name, and added a `shop_sales` board built on it, ranking
  sign/chest and NPC shops by total revenue (a field that didn't exist before — shops only
  tracked a sale count, not money moved, and NPC shops tracked nothing at all).
- **Per-board refresh interval** — `leaderboard.json` boards can now set `refreshInterval`
  (seconds a cached ranking is served before rebuilding), instead of every board sharing one
  hardcoded 60s window. Applies to boards registered by external mods via `LeaderboardAPI`
  too.
- **Leaderboard styling** — three opt-in additions, all backward-compatible (a board with none
  of these set looks exactly as before): automatic per-rank medal/color placeholders
  (`{leaderboard_<board>:<rank>:medal|rankcolor}`, usable anywhere placeholders resolve —
  holograms, scoreboard, tablist); per-board `entryFormat`/`headerFormat` line templates for
  `/leaderboard`'s own chat output (same `&`/hex/gradient support as tablist/scoreboard
  lines); and a new paginated chest-GUI viewer (`/leaderboard <board> gui`) with real player
  heads for player entries and a configurable icon for non-player entries.
- **`/tpr`/`/rtp` can now open a biome-select GUI instead of teleporting instantly** — opt-in
  via `teleportation.randomTeleportSettings.mode: "gui"` (default `"command"` is unchanged
  today's behavior). The GUI lists every biome the current dimension can generate — read live
  from the dimension's own generator, so modded biomes show up automatically with zero
  config — plus a "Random — Any Biome" button. Picking a biome searches for it using the same
  engine `/locate biome` uses, then finds a safe spot the same way plain RTP does; if it can't
  find that biome within the configured search radius or the world border, the player gets a
  clear error instead of a bad teleport. Biome icons default to that biome's own
  sapling/propagule/fungus (or a dedicated block for biomes with no tree), and admins can pin
  specific biomes to fixed GUI slots and/or override their icon via a new
  `biomeMenuItems` config list — everything not pinned still auto-fills the remaining slots,
  including biomes this mod doesn't specifically recognize.
- **Votifier vote listener** — a TCP listener on its own port, compatible with both Votifier
  protocol versions (V1/RSA and V2/NuVotifier-compatible, auto-detected per connection so vote
  sites using either just work). Per-vote-site reward config (console commands, crate keys),
  offline votes are queued and delivered on next login, a vote-party threshold bonus, and
  `/vote`/`/votes`/`/togglevotebroadcast`/`/voteparty` player commands plus admin reload/
  testvote/genkeys. Wire protocol verified byte-for-byte against a real reference
  implementation and round-trip tested live (RSA-encrypted V1 vote and HMAC-signed V2 vote
  both received, decrypted/verified, and rewarded correctly) rather than only unit-tested.
- **Crates system** — weighted reward-pool crates opened with a key (a virtual per-player
  balance, not just an item, so a duplicated key item alone can never grant an extra open),
  either virtually (`/crate open`) or by right-clicking a physical crate block placed in the
  world. Three opening animations (a CS:GO-style spinning-roulette reveal, a lighter sequential
  flicker, or instant), full reward items (enchantments/custom names/etc., same serialization
  `kits.json` already uses), rare-reward server broadcasts, a no-cost `/crate preview` odds
  viewer, and admin commands to define crates/rewards/key items/animation/physical blocks
  entirely in-game. Votifier can grant crate keys as a per-site vote reward — the common "vote
  crate" server setup — but both systems work fully independently too.
- **`/crate admin setblock` now auto-creates a floating hologram above the crate block**
  (display name + a "Right-click to open!" hint by default). It's a completely ordinary
  hologram — same registry, same `/hologram` commands — just given a predictable id based on
  the crate's own name (`crate_<crateId>`, e.g. `crate_common`, disambiguated with a numeric
  suffix if that crate has more than one physical block), so it's actually findable in
  `/hologram` tab-completion and immediately customizable with any existing `/hologram`
  subcommand (text, scale, spin, background color, hover animation, etc.) instead of needing
  separate crate-specific appearance config. The block ↔ hologram link is tracked internally, so
  it stays correct even after moving the hologram with `/hologram moveto`/`movehere`.
  `removeblock` deletes it again; `reload`/`delete` sweep away any hologram left over a block
  whose crate no longer exists.
- **Left-clicking a physical crate block now opens the no-cost reward-odds preview** (same as
  `/crate preview`), matching the right-click-to-act/left-click-to-look pattern shop signs
  already use. Shift+left-click still falls through as a normal break attempt.
- **`/crate key giveitem <player> <crate> <amount>`** — gives real, physical crate key items.
  Holding a valid one is enough on its own to open that crate (right-click a crate block, or
  hold it when using `/crate open`) with no virtual balance required, so keys can now genuinely
  be given away, dropped, or traded between players.
- Tablist `header`/`footer` frames can now be written as their own JSON array of lines (joined
  with `\n` automatically) instead of hand-escaping `\n` inside one long string — e.g.
  `["Line 1", "Line 2"]` as one element of the outer frames array. A flat array of plain strings
  keeps meaning what it always has (multiple single-line frames); the existing `{newline}`
  placeholder still works too.
- Crate key item names now support `{animation:NAME}`/`<gradient:...>`/`<rainbow>`, not just
  `&`-codes — matching what already worked in the crate's hologram text. A held item can't be
  live-repainted the way a hologram/tablist/scoreboard can, so an animated name is a snapshot of
  whichever frame was current the moment that specific key item was minted, not something that
  visibly animates while held.
- **Crates now support separate display names for chat and the key item** —
  `chatDisplayName`/`crateKeyDisplayName` (`crates.json`), each falling back to `displayName` if
  not set, plus `/crate admin setchatname`/`setkeyname` to edit them in-game. Previously every
  chat/command-feedback message (no keys, reward added, etc.) reused the same `displayName` as
  the hologram — fine for a plain name, but an animated `{animation:NAME}` `displayName` meant
  every chat message resolved a different random snapshot frame, reading as inconsistent flicker
  rather than animation with no way to opt chat out of it specifically.
- `/crate keys [player]` now lists every registered crate on its own line, including any crate
  the player has zero keys for — previously it comma-joined only the crates they actually held
  keys for onto one line, so a crate you had none of didn't show up at all, making it unclear
  whether it existed. Also now uses each crate's chat display name for consistency.
- Servers using an external permission adapter with no prefix/suffix concept (FTB Ranks) had
  the console permanently flooded with `PermissionAPI.getPrefix/getSuffix: PermissionManager is
  null` WARN lines — one pair per player on every tablist/placeholder refresh, for the entire
  life of the server. That's the expected, documented state when an external adapter is active
  (the internal permission manager is deliberately never loaded in that mode), not a failure —
  the warning now only fires when there's genuinely no permission system backing the call at all.
- Holograms' placeholder-refresh and animation/spin/hover tick rates were hardcoded (1s / 50ms)
  — now configurable via `hologram.refreshInterval`/`animationInterval` in `config.json` (in
  server ticks, same convention as tablist/scoreboard's `refreshInterval`), defaulting to `20`/
  `1` to match the previous hardcoded behavior exactly. Applies with `/neoe reload`.
- New per-board `refreshMultiplier` (`scoreboard.json`, default `1`) lets one scoreboard board
  cycle its own title/line animation frames slower than every other board (e.g. `3` = a third as
  often) without touching the global `refreshInterval` that still governs everything else — the
  same per-item override precedent `animations.json`'s per-animation `frameDuration` and
  `leaderboard.json`'s per-board `refreshInterval` already set. Holograms already had an
  equivalent per-hologram `refreshInterval`/`refreshinterval` command and per-line
  `animFrameIntervalTicks` (`/hologram addframes`) — nothing new needed there.
- Default `refreshInterval` for tablist/scoreboard/hologram tightened from 20 ticks (1/sec) to 10
  ticks (2/sec) — noticeably smoother out of the box, still cheap. Only affects fresh installs;
  an existing config keeps whatever value it already has, same as any other config default.

### Fixed
- **2026-10-07** — Build 83 ([`c91589b2`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/c91589b2ba047a62201c61db50a7a53e79947465)) — Config upgrade backups no longer pile up next to the configs: they're kept in `config/neoessentials/backups/`, only the newest 5 per file, and old ones are moved there automatically on startup.
- **2026-10-06** — Build 80 ([`d541d052`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/d541d052a255cd1648f372ead6d6683606fb6889)) — **Custom join/quit messages now replace vanilla's instead of adding to it** — with `chat.customJoinMessage`/`customQuitMessage` set, players saw vanilla's yellow "X joined/left the game" line *and* the custom message. Vanilla's broadcast is now suppressed whenever the matching custom message is configured; leaving it at `"none"` keeps the vanilla message as before.
- **2026-10-05** — Build 78 ([`6f8a2a85`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/6f8a2a857ab7b277370a5455bb535a7a7165e1c8)) — **Fixed a stale [AFK] tag surviving logout/login** (issue #73) — AFK state now resets on login, so vanilla's join broadcast no longer shows a returning player as [AFK], and names resolved through `@s` (e.g. `/tellraw`) no longer keep a stale [AFK] tag after AFK clears. (`26.1.x` first shipped this in Build 79.)
- **2026-10-05** — Build 78 ([`5e8f8bf4`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/5e8f8bf458e88b4c7a182f9572993d6eaaca5d0e)) — **Holograms no longer force-load chunks nobody is near** (`26.1.x`/`26.2.x` since Build 81) — animated/refreshing holograms in an unloaded chunk were force-loading that chunk and re-creating their entities on every scheduler tick, causing heavy lag; they now wait for a nearby player to load the chunk again.
- **2026-09-06** — ([`e0b60fb9`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/e0b60fb95f3b916a046b3925cf2d519fd35272ed), docs only, no build bump) — Documented `tablist.json`'s existing `nametagSettings.enabled: false` as the fix for Discord chat-bridge mods (e.g. SimpleDiscordLink reading a synced FTB Ranks/LuckPerms rank prefix) showing the rank prefix twice — vanilla folds the scoreboard-team prefix into `Player.getDisplayName()`, which some bridges then re-decorate with the same prefix a second time. In-game chat's own prefix (from `chat.json`) is unaffected either way; no code change was needed, this setting already existed.
- **2026-09-06** — Build 59 ([`ffaa874f`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/ffaa874f416187d0ec7b9845bbf42d80d9fa3f09)) — Fixed a player's name showing as literal `HNAME<name>/HNAME` in chat instead of a clean clickable name when a chat-format template wrapped `{neoessentials_username}` in `<gradient:...>`/`<rainbow>` (the common way to give an FTB Ranks/LuckPerms rank a colored name) — the internal clickable-name marker was getting shredded character-by-character by the gradient/rainbow colorer, which didn't know to skip over it as one atomic unit the way it already did for `&`-format codes. Fixes #70.
- **The startup admin-notice chat block (bug-report links, config split available, etc.) is now
  gated by a dedicated `neoessentials.admin.notice` permission node** instead of a hardcoded
  OP-level-4/wildcard check — a group can be granted (or denied) visibility into these without
  needing full admin-wildcard access. All pending notices for a boot also now render as one
  combined block instead of a separate bordered section per notice. Also removed the "LEGACY
  DATA FILE(S) NO LONGER READ" notice entirely.
- **FTB Ranks servers can now use `"group:<rank>"` chat-format keys and the
  `{ftbranks_prefix}`/`{ftbranks_suffix}`/`{ftbranks_rank}`/`{ftbranks_group}` placeholders** —
  the FTB Ranks adapter never actually implemented a primary-group/prefix/suffix lookup (always
  returned "no opinion"), so these silently never matched on FTB Ranks despite matching fine on
  LuckPerms. Group is now resolved from the player's highest-power rank; prefix/suffix are read
  from that rank's `ftbranks.name_format` permission value and split on the `{name}` token —
  reusing whatever the server already configured there, no new setting needed. Also fixed
  `"group:<name>"` keys being case-sensitive against the resolved group name (which is always
  lowercased) — a key written with any uppercase, e.g. `"group:SeasonedExplorer"`, could never
  match on any permission backend, not just FTB Ranks.
- `/permissions group <group> setprefix|setsuffix` no longer surfaces a raw, unhelpful
  "unexpected error" when the internal permission manager isn't initialized (e.g. an
  external permissions plugin like LuckPerms is active) — it now explains why instead of
  crashing into a generic error, matching the error handling every other group-editing
  subcommand already had.
- `{luckperms_group}`/`{luckperms_primary_group}`/`{ftbranks_rank}`/`{ftbranks_group}`
  placeholders no longer silently resolve to an empty string when an external permissions
  plugin (LuckPerms/FTB Ranks) is actually active — they went straight to the internal-only
  permission manager instead of checking the active external adapter first, exactly the
  scenario these placeholders exist for. `{luckperms_prefix}`/`{suffix}`/`{displayname}` and
  the `{ftbranks_}` equivalents were unaffected.
- **Nicknamed players (`/nick`) now keep their permission-group prefix/suffix in the tab
  list.** Vanilla's tab-list rendering only wraps a row with the scoreboard team's prefix/
  suffix when there's no display-name override — a nickname was sent as a bare display-name
  override, so it was shown completely verbatim with the prefix/suffix silently dropped the
  instant a nickname was set (reported as "the nickname overrides it and only shows the
  nickname in tab", and appeared group-dependent purely because whichever test player
  happened to be nicknamed lost their prefix). The override now always contains prefix +
  nickname + suffix, and stays in sync automatically if the prefix/suffix changes later
  (promotion, AFK toggle, config reload) without needing to re-run `/nick`.
- **`PermissionAPI.getPrefix()`/`getSuffix()` now fall back to the internal permission system
  when the active external adapter (LuckPerms/FTB Ranks) has no opinion**, matching the
  fall-through contract `getGroupWeight()`/`getPrimaryGroup()` already correctly had. Two
  concrete effects: FTB Ranks servers previously got no prefix/suffix through this mod at
  all, ever (`FtbRanksAdapter` never implemented them, and the old code refused to fall back
  once any external adapter was active) — now they correctly fall back to NeoEssentials' own
  `permissions.json` prefix/suffix. And on LuckPerms, a group with no `prefix`/`suffix` meta
  node set now also falls back to an internal prefix for that same group name if one's
  configured, instead of silently showing nothing — this was very likely the cause of an
  earlier "one group shows a prefix, another doesn't" report.
- **Five more places had the identical "goes straight to the internal-only permission manager"
  bug** as the fixes above, found by auditing every remaining call site: the public
  `NeoEssentialsAPI.getPermissionsService().getGroup()` contract, the `{group}`/
  `{neoessentials_group}` placeholder (the most widely-used group token — chat, MOTD,
  holograms), `TablistLayout`'s BTLP-style per-group column bucketing, chat badge group
  gating, and player tags — all silently returned `""`/`"default"` for every player whenever
  LuckPerms/FTB Ranks was active. All five now correctly check the active external adapter
  first. Also hardened Discord-role permission sync to fail with a clear message instead of a
  generic error when an external adapter is active (it writes to the internal group directly,
  which has no external-adapter equivalent to redirect to).
- **Config-version upgrades (the mechanism that merges new default keys/boards into an
  existing config file on update) were silently failing on Windows.** The merge held a file
  reader open on the config file while trying to rename a new version over it — Windows
  blocks that rename while the file's still open for reading (POSIX allows it, which is why
  this never surfaced before). Every config using version-tracked upgrades was affected, not
  just leaderboards.
- **A new default board (like the `shop_sales` board above) never actually reached an
  existing install even after that fix** — the generic config-merge logic only adds a key
  that's missing entirely; it doesn't know how to merge a new entry into a JSON array that
  already exists on disk (`leaderboard.json`'s `boards` list). Added a dedicated merge step
  that appends new default boards by id without touching or duplicating any board an admin
  already has, including ones they've customized.
- **`/tpr`/`/rtp` could lag or watchdog-crash a server, especially one without pre-generated
  terrain.** Reported as "every time I rtp it lags out the whole server, and then crash" — root
  cause was excessive main-thread-blocking chunk generation per teleport: the safety-preload
  step force-generated a 3×3 grid (9 chunks) around every destination unconditionally, even
  for RTP, which already verifies its own exact landing spot and never reads the 8 neighbour
  chunks — that's now skipped for RTP specifically. Refilling the background location cache
  after a successful teleport also used to fire the entire gap up to `cacheThreshold` (up to
  10 forced generations) as one burst immediately after teleporting, stacking a second lag
  spike right on top of the first — now capped via a new `prewarmBatchSize` config (default 2),
  spreading the refill across several `/tpr` uses instead of bursting it all at once. Also
  lowered `defaultMaxRange`/`findAttempts`/`cacheThreshold` shipped defaults (10000→5000,
  10→6, 10→5) for new installs, and `/tpr` now actually announces its warmup delay
  ("Teleporting in 3 second(s) — move to cancel.") — the move-to-cancel behavior already
  existed (same warmup every teleport command shares) but was never visible, reported as
  "no way of escaping it."
- **Splitting your config (`/neoe config split`) silently dropped web dashboard settings and
  your storage backend choice entirely** — reported as "settings reverted to default, can't
  find them in any config file" after splitting. Root cause: `webDashboard` and `storage` were
  never registered in `ConfigSplitter`'s section list at all, so neither was ever written to
  any split file — every dashboard/storage getter just silently fell back to its hard-coded
  default forever after (dashboard port/auth/UI settings back to defaults; storage backend
  reverting to `"json"` regardless of a configured SQLite/MySQL setup). `webDashboard` now gets
  its own dedicated `dashboard.json`; `storage` now lives in `main.json`. Existing split
  installs get both auto-created/repaired on next startup (with default values, since neither
  ever existed in a split file to recover real values from) — your original customized values
  are still recoverable from `config.json.backup` (created automatically by every
  `/neoe config split`), see the Split Config wiki page for the exact recovery steps.
- **Right-clicking a physical crate block ran the whole open flow twice per click** —
  `PlayerInteractEvent.RightClickBlock` fires once per hand for a single right-click, and the
  handler wasn't filtering to the main hand, so every interaction was processed twice: most
  visibly a duplicated "you don't have a key" error message, but it could also consume two keys
  and open two reward GUIs from one click. Now guarded the same way `ShopInteractHandler`
  already guards against the identical issue.
- **A crate with no rewards configured yet silently ate a key and reported the misleading "no
  keys" error.** Reported as "I gave myself a key but it still asks me to have a key" right
  after creating a new crate — `/crate admin create` makes an empty crate (no rewards until
  `/crate admin addreward` is used), and the open flow decremented the key balance *before*
  picking a reward, so the empty pool's `null` result got reported as if the key had never
  existed at all. Reordered to resolve the reward first — a key is now never spent unless a
  reward actually exists — and added a distinct "no rewards configured yet" message so this no
  longer looks identical to actually being out of keys.
- **Tab-completion was silently missing on ~25 command arguments across 16 files** — anywhere
  an argument required typing an exact name from a known set (crate id, hologram id/world/
  billboard mode/spin axis, home name, scoreboard/tablist group or board, Vault economy
  provider, API key id/role, leaderboard admin player, item id, MOTD profile, mail/nick/note
  target player, shop price type, NPC shop id, sellable item) with no `.suggests(...)`, so
  pressing Tab did nothing and the value had to be typed from memory. Full audit found and fixed
  every instance of the class of bug just found in `/crate admin setanimation`. Also removed a
  dead duplicate `/condense` command registration that could never have taken effect anyway
  (Brigadier merges same-named nodes but keeps the first-registered suggestions provider).
- **A crate's `&`-coded display name (e.g. `"&7Common Crate"`) showed up as the literal text
  `&7Common Crate` in chat, GUI titles, and the key item's name** instead of being colored.
  Root cause: `MessageUtil.success()`/`error()`/`warning()`/`info()`/`component()` — used for
  essentially every command reply in the mod — built their message via a plain
  `Component.literal(...)`, which never translates `&`-codes; any config-supplied display name
  with its own color code (crate names being the first real-world case to actually hit it) just
  showed the raw code. All five now route through the same `&`-code parser
  (`ChatComponentUtil.parseColorCodes`) chat/tablist/hologram text already uses, so this is fixed
  everywhere those methods are called, not just crates — plus three crate-specific spots that
  built a raw `Component.literal(...)` directly instead (the key item's name, and the two crate
  GUI titles) got the same fix.
- **`{server_name}` no longer means "MOTD," and there's a new `{server_motd}` for when you
  actually want that.** `{server_name}` (scoreboard, tablist, and the
  `{neoessentials_server_name}` placeholder used everywhere else) used to hardcode vanilla
  `server.getMotd()` — a real `server.properties` MOTD is typically multi-line and heavily
  §-formatted for the server list, which breaks when dropped into a single scoreboard/tablist
  row. `{server_name}` is now a plain, independently-configurable string (`general.serverName`
  in `config.json`/`main.json`) with no MOTD involvement at all. A new `{server_motd}`
  placeholder covers the old behavior for anyone who actually wants the configured MOTD
  somewhere — NeoEssentials' own `/motd` profile if one is set, otherwise the vanilla
  `server.properties` value.
- **`/neoe reload` silently did nothing for the scoreboard system.** Reported as "changed
  scoreboard.json, `/neoe reload` did nothing." `ConfigManager.loadAll()` only clears the JSON
  cache — it never told `ScoreboardManager`'s own in-memory board list to actually re-parse
  `scoreboard.json`, so edited boards/titles/lines stayed stale until an explicit
  `/scoreboard reload` or a full restart. Tablist had this exact same gap once (already fixed,
  visible in the code as a "was missing" comment) but the identical fix was never applied to
  scoreboard — it now reloads and pushes to all online players the same way.
- **An inventory-utility client mod's "pull items out of the current chest/storage GUI" button
  could steal items straight out of `/crate preview` and the crate-opening reveal GUI**,
  duplicating them from nothing — those slots were only ever meant to be look-at-only reward
  icons. The existing protections (`Slot#mayPickup` returning false, an overridden
  `quickMoveStack()`, a no-op `clicked()`) only cover the normal click-packet path, and an initial
  fix that also refused `Container#removeItem`/`removeItemNoUpdate` still wasn't enough — the mod
  was actually reading a slot's item and then blanking it via `Container#setItem`, the same path
  `Slot#set()` uses, which neither of those covers. Both crate GUIs' backing container is now a
  `ReadOnlyContainer` whose `removeItem`/`removeItemNoUpdate`/`setItem` all refuse from the
  outside — the owning menu redraws through a separate `forceSetItem` the container exposes only
  to itself — closing every mutation path a container has, regardless of which mod or mechanism
  is doing the pulling. Confirmed (via Quark's own item-pull feature) that even this wasn't the
  full story: it doesn't call any `Container` mutation method at all, it just reads a slot's item
  and copies it straight into the player's real inventory — a path no container-level defense can
  close without also breaking the ability to render the preview in the first place. Every
  displayed reward stack in both crate GUIs is now tagged with a hidden marker, and both GUIs
  sweep the viewer's real inventory for marked stacks on a short timer while open plus once more
  on close, deleting any that made it out — mod-agnostic by design, since it doesn't matter which
  mod or mechanism did the copying. The close/prev/next buttons and filler panes in
  `/crate preview` (built separately from the reward icons) were missed by the first pass of
  this marking and were just as stealable — now marked too.
- Physical crate key items were effectively non-functional — `CrateManager.buildKeyItem` had no
  command that ever called it, so there was no way to actually get one into a player's
  inventory, and even a key item obtained some other way still silently required virtual
  balance to redeem — a traded or gifted key wouldn't have worked for whoever received it. Both
  fixed: see `/crate key giveitem` above.
- **A malformed config file (e.g. a stray/unterminated brace from a manual edit) could crash the
  entire server**, repeatedly, on the very next tick — `ConfigManager.getConfig()` only caught
  `IOException` around the JSON parse, but Gson throws `JsonSyntaxException` (a
  `JsonParseException`, not an `IOException`) for invalid JSON, which went uncaught all the way
  up through whatever caller happened to read that config. For a config read every tick (the
  scoreboard module-enabled check), that meant an unrecoverable crash loop. It now falls back to
  an empty config for whatever that file drives and logs a clear, actionable error instead of
  bringing the server down.
- **A nicknamed player still showed their real IGN in tab to anyone who joined the server after
  the nickname was set** (or after their last prefix/suffix change) — the tab-list override
  packet was only ever broadcast to whoever was already connected at that moment, and a
  player's own `onPlayerJoin` handler only restored *their own* nickname, never re-sent everyone
  *else's* already-active overrides to them. Every join now re-broadcasts every currently
  nicknamed player's override (a harmless no-op for clients already in sync), the same sweep
  already used on server start.
- **`/neoe reload` (and `/scoreboard reload`) could kick every player currently seeing the
  sidebar scoreboard with a fatal "Network Protocol Error"** — reload cleared the server-side
  tracking of which clients already had the "ne_sidebar" objective registered, along with the
  content caches, so the very next update thought those clients needed the objective added for
  the first time and sent a duplicate `METHOD_ADD` — vanilla's client throws on that and
  disconnects. The tracking now survives reload; only the content caches are cleared, so a
  reload correctly refreshes what's displayed without re-adding anything.
- **The permission system had no way to recover from a failed boot initialization without a
  full server restart.** If `PermissionSystem.initialize()` failed partway through at boot (e.g.
  a config that couldn't be parsed yet), the internal manager stayed permanently `null` with no
  external adapter either — every prefix/suffix/permission check kept silently failing all
  session (logged repeatedly as `PermissionManager is null`), and `/neoe reload`'s call into
  `PermissionAPI.reload()` could never fix it, since that only re-reads data into an
  *already-initialized* manager. `/neoe reload` now falls back to a full re-initialization
  (re-running the same detection `initialize()` does at boot) specifically when there's nothing
  to reload into yet.
- The "config splitting available" and "legacy data file(s) no longer read" admin startup
  notices were queued unconditionally on every single boot for as long as the underlying
  condition held — for a server that hasn't acted on either yet, that's the same multi-line chat
  block on every restart forever. Each is now persisted once actually shown to an admin
  (`neoessentials/admin_notices_shown.json`) and never queued again after that; the underlying
  state is still checkable anytime via the relevant status command.
- **Closing the crate GUI immediately after using a pull-mod extraction button could still win
  the race and keep the item.** The ghost-item sweep from the previous fix stops the instant the
  GUI closes, and the single sweep that ran at close time assumed the extraction was already
  fully processed server-side by then — pressing E/Esc right after clicking a pull button could
  land the copy a tick or two *after* that close-triggered sweep, with no menu left open for the
  periodic sweep to ever catch it. Closing now runs a few extra sweeps over the following ~4
  seconds instead of just one, closing the window regardless of how fast the close follows the
  extraction.
- `/crate admin create` didn't say where the new crate's definition actually went — it's saved
  to `config/neoessentials/crates.json` (a standalone file, unaffected by split-config mode),
  separate from the runtime data (keys/blocks/history) under `neoessentials/store/`. The success
  message now says so.
- `/scoreboard reload` (and the scoreboard-only block inside `/neoe reload`) never refreshed
  `animations.json` — only `/tablist reload` did, since that's the only place that happened to
  call `AnimationManager.loadConfig()`. Editing an animation's frames and reloading specifically
  via the scoreboard command left the old frames in memory (showing the raw `<gradient:...>` /
  `{animation:...}` text unformatted) until a `/tablist reload` also happened to run. Holograms
  needed no separate fix — they already read `AnimationManager` live with no caching of their
  own, so they pick this up automatically too.
- **`/eco give|set|take` and `/pay` never invalidated the generalized leaderboard system's
  "money" board** — only `/baltop`'s own dedicated cache — so a balance change updated `/baltop`
  immediately but left any `{leaderboard_money:...}` placeholder (e.g. a scoreboard "richest
  player" line) showing stale data for up to that board's own 60s refresh interval. Reported as
  "the scoreboard shows the wrong richest player." Centralized the fix so every existing (and
  future) balance-changing command gets it for free.
- **`/baltop` and `/leaderboard <board>` both reported "no data"/"no entries" on the very first
  call ever**, even with real balances/stats present — both kick off an async cache rebuild when
  the cache is empty, then immediately read the still-empty cache and report it as genuinely
  empty rather than "still building." Both now distinguish the two cases.
- **`EconomyManager` had no way to recover if it never finished initializing at boot** (same
  class of bug already fixed for `PermissionSystem` earlier — audited for economy on request).
  If `modules.economyEnabled` happened to read as disabled at the exact moment the lazy
  singleton was first touched (e.g. `config.json` not finished parsing yet during a rocky boot),
  balances kept working perfectly *in memory* for the rest of that session, with no error of any
  kind — they just silently never persisted, reverting every account to its starting balance on
  the next restart. `/neoe reload` now retries initialization if it never completed, alongside
  the existing permission self-heal.
- **`/pay` and `/eco give|take` crashed with a `ClassCastException` on every single use whenever
  `security.enableInputValidation` was turned off in config.** The bypass path in
  `InputValidator.validateEconomyAmount()` returned the raw input as a `Double`, but every
  caller unconditionally reads it back as a `BigDecimal` — found while auditing the rest of the
  economy system for bugs/gaps after the fixes above. Still guards against `NaN`/infinite input
  (which `BigDecimal.valueOf()` itself throws on) either way; only the actual min/max/positivity
  checks are skipped when validation is disabled, which is what "disabled" is supposed to mean.
- Deleted two dead economy classes (`EconomyCache`, `EconomyLeaderboard`) found during the same
  audit — early prototypes with zero references anywhere, both fully superseded before ever
  being wired up (by `EconomyManager`'s own balance cache, and by `BaltopCommand`'s async
  cached/paginated leaderboard, respectively). No behavior change.
- **`{animation:NAME}`/`<gradient:...>`/`<rainbow>` tags never resolved in chat** — every command
  reply (`/pay`, `/crate open`, etc.) built its message through a color-code-only parser that had
  no idea those tags existed, so they showed up in chat as raw literal text instead of animating.
  Reported specifically for a crate's `displayName` (set to `{animation:animation}`) showing
  unresolved when a crate was opened. Fixed at the shared message-building foundation used by
  nearly every command in the mod, so this is fixed mod-wide, not just for crates — each message
  now resolves to whichever animation frame is current at the exact moment it's sent. Chat has no
  live-update channel (unlike tablist/scoreboard/holograms, which get continuously re-sent), so a
  sent message is a permanent snapshot of that instant, not a continuously-animating one — there's
  no `intervalMs`/`refreshInterval` equivalent for chat, and there can't be.
- Crate GUI titles (preview and opening screens) and a crate key item's lore/hover text now also
  resolve `{animation:NAME}`/gradients, matching the key item's name (fixed earlier). Same
  one-time-snapshot caveat as above applies — the title/lore is fixed to whatever frame was
  current the moment the GUI opened or the key was minted.
- Confirmed (not a bug, documented for clarity): `/crate admin setkey` already supports any
  vanilla **or modded** item as a crate's key — it copies the exact `ItemStack` you're holding,
  full NBT/data components included, via the same serializer crate rewards use. No restriction to
  a fixed item list.
- **An animation frame's `<gradient:...>`/`<rainbow>` syntax was silently stripped in chat** unless
  `chat.richText.enabled` was separately turned on (off by default) — that config exists to gate a
  *player* typing raw tag syntax directly into their own message, but was also blocking
  admin-authored `animations.json` content, which tablist/hologram have always rendered
  unconditionally. An animation using gradients would render correctly in the tablist/hologram it
  was also used in, but show up flattened/stripped the moment the same `{animation:NAME}` was used
  in chat. Fixed — animation-frame gradients/rainbow now always render in chat, matching
  tablist/hologram; the config still gates a player's own raw `<gradient:...>` typed directly.
- **`/neoe reload` never actually reloaded `leaderboard.json`** — every sibling system's refresh
  interval/config was already live-reloadable via `/neoe reload` (tablist, scoreboard, hologram),
  but leaderboard boards only picked up config edits via the separate `/leaderboard reload`
  command. Editing a board's `refreshInterval` (or anything else in `leaderboard.json`) and
  running `/neoe reload` silently did nothing until `/leaderboard reload` was run specifically.
  Fixed — `/neoe reload` now reloads leaderboard config too.
- **`{animation:NAME}` froze on its first frame forever, mod-wide (holograms, scoreboard, chat,
  crate keys), on any server with `modules.tablistEnabled: false`.** The single clock driving
  every animation's frame timing was only ever advanced from inside the tablist system's own
  per-tick handler — which itself never ran at all once the tablist *module* was disabled, a
  perfectly reasonable choice for a server that only wants holograms/scoreboard, not custom
  tablist. No `refreshInterval`/`animationInterval` setting on any other system could ever fix
  this, since the underlying frame clock itself was never advancing in the first place — lowering
  a hologram's poll rate just polled a permanently frozen state faster. Fixed — the animation
  clock now advances every server tick unconditionally, independent of the tablist module.
- **Renamed `hologram.refreshInterval` (`config.json`) to `hologram.pollIntervalTicks`** — the
  old name was too easy to confuse with each hologram's own, unrelated, seconds-based
  `refreshInterval` (`/hologram setrefresh`), which is the one that actually gates
  placeholder refresh; this key only controls how often the scheduler polls to check that gate.
  Lowering it below the per-hologram value did nothing visible, reported as "reducing the tick
  doesn't do proper animation." Existing custom values are carried over automatically to the new
  key name on upgrade.
- **Hologram animations advanced in visible bursts ("jumpy"/slow) no matter how low the
  animation's own `frameDuration` was set** — reported after lowering an animation from 100ms to
  50ms fixed it instantly in the tablist and scoreboard but not in holograms. Root cause:
  hologram placeholder-refresh and animation-tick both ran on the *same* single background
  thread; any refresh cycle that took a non-trivial amount of time (external placeholder
  providers, gradient/rainbow parsing) delayed the next animation tick behind it, since a
  fixed-rate schedule on one thread runs a late task immediately after the one blocking it
  rather than in parallel. The animation clock itself was always ticking correctly — delivery to
  the hologram entity was what stalled and caught up in bursts. Fixed — refresh and animation now
  run on two independent threads. Also promoted a silently-swallowed per-cycle error log to a
  visible warning, so any further hologram render failure shows up without enabling debug logging.
- **Crate rewards/keys with saved item components (custom name, lore, enchantments, etc.) could
  silently lose that data on server start**, throwing "[AuctionHouse] Server not set on
  ComponentSerializer" once per affected reward in the log. Crate loading and the line that binds
  the registry access needed to deserialize those components were two separate
  `ServerStartedEvent` listeners racing each other — whichever fired first won, and
  `event.getServer().execute(...)` doesn't actually defer past sibling listeners the way it
  looks like it should (it runs inline when already on the server thread, not on a later tick).
  Fixed by running crate loading after the registry binding, unconditionally, regardless of
  listener registration order.
- **Hologram animations could still advance in visible bursts under load, even after the
  refresh/animation thread split above.** The scheduler used `scheduleAtFixedRate`, which
  anchors to its original schedule and fires back-to-back to catch up once a cycle is delayed
  (a slow refresh pass, a main-thread hiccup) — exactly what a visible "jump" looks like. Now
  uses `scheduleWithFixedDelay`, which waits the full delay from when the previous cycle actually
  finished instead, so a delay can never build into a backlog to burst through.
- **A color-only `{animation:NAME}` — a gradient cycling through hex stops over the same
  literal words, the single most common animation shape — could freeze on its first frame
  forever in holograms specifically**, even with the fixes above and every interval already at
  its fastest setting. The hologram's frame-change detection compared each frame's plain-text
  content to decide whether to re-render, but a color-only change resolves to the exact same
  plain text on every frame, so the comparison never saw anything change — the shared animation
  clock kept advancing correctly the entire time, tablist/scoreboard never had this bug (they
  don't do this comparison at all), only holograms' extra "did it actually change" check did.
  Fixed to compare the pre-color-stripped resolved text instead.

---
