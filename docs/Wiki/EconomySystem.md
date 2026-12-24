# Economy System

> **Version:** 1.0.9 (economy rewrite) · **Last verified:** 2026-12-20 · **Config files:** `config/neoessentials/bank.json`, `config/neoessentials/auction.json`, `config.json` → `economy` and `shop` sections

---

## Overview

NeoEssentials has a full server economy: player balances, `/pay`, `/sell` and item worth, sign
shops, NPC shops, an auction house, crate money rewards, kit costs, a Vault bridge and an API for
other mods.

Everything that moves money goes through one **bank**. The one rule: only the bank changes
balances. Every trade (price, tax, fee) is one payment, so it happens completely or not at all.
Goods only move after the payment went through.

The bank keeps every transaction in a **ledger**. Balances are what the ledger adds up to. Next to
the ledger it writes plain-text **records** that you can open in any editor (see
[The text records](#the-text-records)).

`modules.economyEnabled` in `config.json` is the master switch. When it is `false`, the economy
commands are not registered at all. When it is `true` but the economy could not start (for example
a broken `bank.json`, or old balances that could not be read), the commands are still there and
tell you why the economy is off. The reason is also in the server log.

---

## bank.json

`config/neoessentials/bank.json` holds the currency, the limits and the pay tax. It is made at the
first start from the old `economy.json`, which is left as it was.

```json
{
  "version": 1,
  "mainCurrency": "coins",
  "currencies": [
    {
      "id": "coins",
      "symbol": "$",
      "name": "coins",
      "namePlural": "coins",
      "decimals": 2,
      "startingBalance": 100,
      "maximumBalance": 999999999.99,
      "allowNegative": false
    }
  ],
  "pay": {
    "taxPercent": 0.0, "maximumAmount": 10000, "acceptByDefault": true,
    "confirm": { "byDefault": false, "fromAmount": 0, "seconds": 30 }
  },
  "inactiveAccounts": { "remove": true, "afterDays": 30 },
  "notices": { "balanceChanges": true }
}
```

| Key | Description |
|---|---|
| `mainCurrency` | The id of the currency used by commands, shops and Vault. |
| `currencies[].id` | The currency's id. |
| `currencies[].symbol` | Shown in front of amounts, such as `$`. |
| `currencies[].name`, `namePlural` | The currency's name. |
| `currencies[].decimals` | 0 to 6. Fixed once money exists. With 2, money is counted in cents. |
| `currencies[].startingBalance` | What a new account gets. |
| `currencies[].maximumBalance` | The most one player may hold. A payment that would go above it is refused. |
| `currencies[].allowNegative` | Whether balances may go below zero. |
| `pay.taxPercent` | The part of a `/pay` that goes to the tax account, in percent (`5` = 5%). Rounded half up to the smallest unit. |
| `pay.maximumAmount` | The most one `/pay` may send. |
| `pay.acceptByDefault` | Whether players accept payments before they use `/paytoggle`. |
| `pay.confirm.byDefault` | Whether `/pay` asks before it pays, for players who never used `/payconfirmtoggle`. Off by default. A player's own `/payconfirmtoggle` choice always wins. |
| `pay.confirm.fromAmount` | Only payments of at least this much ask. 0 (the default) means every payment. |
| `pay.confirm.seconds` | How long the question stays open. Default 30. |
| `inactiveAccounts.remove` | Close accounts of players who have not joined for `afterDays` days. |
| `inactiveAccounts.afterDays` | How long a player must be away before the account is closed. |
| `notices.balanceChanges` | Players see a line above the hotbar whenever their balance changes, such as `+$10.00 shop sale · Balance $110.00`. Set it to `false` to turn the line off. |

Notes:

- A closed inactive account is paid back to the server account and left at 0. A returning player
  does not get the starting balance again. The first check runs 5 minutes after start, then every
  hour. Players online on this server count as active, and on servers sharing MySQL a player who
  plays on another server is not closed here.
- After the first start with this version, imported accounts count as active from the time of the
  import, so none is closed before `afterDays` have passed. The old version only noted activity when
  a balance changed, so its dates can be long ago for players who still play.
- `/neoe reload` reads `bank.json` again. A different main currency needs a restart.
- A `bank.json` from an older version gets every setting it lacks written in at the next start or
  reload, with the value the server already used without it, so you can see every setting. Your
  values and any keys of your own stay as they are. A file with `//` comments is not rewritten,
  because that would lose the comments; the log then lists the missing settings and their values.
- If the file is broken at start, the economy stays off and the economy commands say why. Fix the
  file and run `/neoe reload`. If it is broken at a reload, the old settings stay in use and the
  error names the file.

### Settings in config.json

`config.json` → `economy` (in `main.json` with [split configs](SplitConfigs)):

| Key | Default | Description |
|---|---|---|
| `sellMultiplier` | `1.0` | Multiplier for all `/sell` prices. |
| `allowSellNamedItems` | `false` | Allow selling renamed items. |
| `useExternalEconomy` | `false` | With SG Economy API installed, that mod's balances take over the Vault economy (and so the shops). NeoEssentials' own commands always use the bank. |

`/baltop` shows 10 players per page and builds its list again after a transaction, or after a
minute. These are fixed.

---

## Commands

"OP 2" means operators at level 2 may use the command without the node. The console may always.

### Player commands

| Command | Syntax | Permission | Description |
|---|---|---|---|
| `/balance` | `/balance [player]` | `neoessentials.economy.balance` (own), `neoessentials.economy.balance.others` or OP 2 (other players) | Show a balance. |
| `/bal`, `/money` | `/bal` | `neoessentials.economy.balance` | Show your own balance. |
| `/pay` | `/pay <player> <amount>` | `neoessentials.economy.pay` or OP 2 | Send money. See the rules below. |
| `/p` | alias | same | Alias of `/pay`. |
| `/paytoggle` | `/paytoggle` | `neoessentials.economy.pay.toggle` or `neoessentials.economy.paytoggle`, or OP 2 | Turn receiving payments on or off. |
| `/baltop` | `/baltop [page]` | `neoessentials.economy.baltop` or OP 2 | The richest players. Players with `neoessentials.economy.baltop.exempt` are left out. |
| `/balancetop`, `/btop` | alias | same | Aliases of `/baltop`. |
| `/worth` | `/worth`, `/worth hand [amount]`, `/worth <item> [amount]` | `neoessentials.worth` or OP 2 | The sell value of the held item or a named item. |
| `/sell` | `/sell`, `/sell hand [amount]`, `/sell inventory`, `/sell all`, `/sell <item> [amount]` | `neoessentials.sell` or OP 2, plus `neoessentials.sell.hand` (bare `/sell` and `hand`) or `neoessentials.sell.bulk` (`inventory`, `all`, `invent`) | Sell items to the server. |

`/pay` rules:

- The amount must be at least 0.01 and may not have more decimals than the currency.
- The recipient must be online, unless you have `neoessentials.economy.pay.offline`.
- The recipient must have an account (they joined at least once with the economy on).
- The recipient must accept payments (`/paytoggle`) and must not be ignoring you. Both look the
  same to the sender.
- The amount may not be above `pay.maximumAmount`, unless you have
  `neoessentials.economy.pay.bypass.limit` or a higher limit (see
  [Per-player limits](#per-player-limits)).
- The tax goes to the tax account. Players with `neoessentials.economy.taxexempt` pay none.
- There is no cooldown.

`/sell` takes the items first, then pays. If the payment is refused, the items go back. If the
database (MySQL) does not confirm the payment, the items stay taken and an admin notice names the
transaction and the items, because the payment may have been saved. A sale worth more than one
payment can hold is refused with a message.

With payment confirmation on, `/pay` first shows the amount, the fee and what the other player
gets, with a **[Confirm]** and a **[Cancel]** button. Confirm (or `/pay confirm`) pays; Cancel (or
`/pay cancel`) drops it. Sending the same `/pay` again also pays. The question stays open for
`pay.confirm.seconds`. Every check (balance, limit, the other player's paytoggle) runs again when
you confirm. Whether players are asked by default, and from which amount, is set in `bank.json`
under `pay.confirm`.

`/payconfirmtoggle` (permission `neoessentials.payconfirmtoggle`) turns payment confirmation on or
off for yourself, over the server's default. The setting is kept over restarts. The command has
its own toggle in the `commands` section.

### Admin commands

| Command | Syntax | Permission | Description |
|---|---|---|---|
| `/eco give` | `/eco give <player> <amount>` | `neoessentials.economy.eco` or OP 2 | Give money (from the server account). |
| `/eco take` | `/eco take <player> <amount>` | same | Take money (to the server account). |
| `/eco set` | `/eco set <player> <amount>` | same | Set a balance. |
| `/eco reset` | `/eco reset <player>` | same | Set a balance back to the starting balance. |
| `/eco history` | `/eco history [player]` | same; `[player]` also needs OP 2 | The newest 20 bank transactions, then the history kept from the old economy. A selector shows each matched player's history, with the player's name above it. |
| `/economy` | alias | same | Alias of `/eco`. |
| `/bank tx` | `/bank tx <number>` | `neoessentials.economy.bank.lookup` or OP 2 | Show one transaction with every balance change. |
| `/bank statement` | `/bank statement <player> [count]` | same | A player's newest transactions (10 by default, up to 100). `server` and `tax` name the server's own accounts; `"system:<name>"` in quotes any other. |
| `/bank undo` | `/bank undo <number>` | `neoessentials.economy.bank.lookup` and `neoessentials.economy.bank.undo`, or OP 2 | Pay a transaction back as a new transaction. A transaction can be undone once. Only money moves back, not items. |
| `/setworth` | `/setworth <item id> <price>` or `/setworth <item id> remove` | `neoessentials.setworth` or OP 2 | Set or remove an item's sell price. Prices go up to 1,000,000,000. |

Notes:

- `<player>` is a player name, online or offline, or a target selector such as `@p`, `@a`, `@s`,
  `@r` or `@a[distance=..10]` (`@e` only with `type=player`). Selectors follow the game's own
  rules: command blocks, the console, RCON and OP level 2 may use them. UUIDs are not accepted.
- A selector changes every player it matches, with one payment each. The reply sums up, for
  example `Gave $5.00 each to 3 players, $15.00 in total.`; a player whose change is refused is
  named with the reason, and the others still get theirs. A selector that matches nobody says so
  and changes nothing. A command block's output signal is the number of players changed.
- A player without an account gets one as part of the payment, with the starting balance. A
  refused change (above the maximum balance, not enough to take, cancelled by a mod) opens
  nothing. Each change is one payment to or from the server account, so it is in the records with
  the admin (or `@` for a command block) who did it.
- `/eco give`, `take` and `set` refuse amounts with more decimals than the currency has.
- `/bank undo` and history lookups read the ledger off the server thread when a player runs them.
  From the console and RCON they read right away, so the answer can be shown.
- The `bank` toggle in the `commands` section turns `/bank` off, like any other command.

### Per-player limits

These nodes and LuckPerms meta keys change limits for one player. The highest tier a player has
wins. OPs only get the graded tiers when `permissions.opsBypassEconomyModifierPermissions` is on.

| Node | LuckPerms meta | Effect |
|---|---|---|
| `neoessentials.economy.maxbalance.<500000\|1000000\|5000000\|10000000\|50000000\|100000000>` | `neoessentials.max-balance` | A higher maximum balance than `maximumBalance`. |
| `neoessentials.economy.paylimit.<25000\|50000\|100000\|500000\|1000000>` | `neoessentials.pay-limit` | A higher `/pay` limit than `pay.maximumAmount`. |
| `neoessentials.economy.taxexempt` | `neoessentials.tax-exempt true`, or `neoessentials.tax-rate 0` | No `/pay` tax. |
| (none) | `neoessentials.tax-rate` | This player's own tax rate, 0 to 100. |
| `neoessentials.economy.sellmultiplier.<125\|150\|175\|200\|250\|300>` | `neoessentials.sell-multiplier` | A higher `/sell` multiplier (`150` = 1.5x). |
| `neoessentials.economy.pay.offline` | | Pay players who are offline. |
| `neoessentials.economy.pay.bypass.limit` | | Ignore the `/pay` limit. |

---

## Accounts

- A player's account opens with the starting balance when they first join.
- Reading a balance never opens an account. `/balance` for a player who never joined says they
  have no account.
- Money paid to a player without an account by Vault, the old APIs, the dashboard, a crate, or a
  shop or auction sale opens the account as part of the payment. A refused payment leaves no new
  account behind.
- The bank also has its own accounts: `server` (where admin gifts come from and admin takes go to)
  and `tax` (pay tax, shop and auction tax).

---

## The text records

Plain text, made to be opened in any editor. The ledger is the truth; these are written from it.

| Path | Contents |
|---|---|
| `neoessentials/bank/records/transactions/<day>.log` | Every transaction, with balances before and after. |
| `neoessentials/bank/records/accounts/player-<uuid>.log` | A statement per account. History from the old economy is at the top as `#` lines. |
| `neoessentials/bank/records/reasons/<kind>/<month>.log` | Transactions by the first part of their reason (`pay`, `shop`, `auction`, `admin`, `crate`, ...). Other mods' payments are under `mod-<modid>`. |
| `neoessentials/bank/records/refused/<day>.log` | Refused and cancelled payments, and why. |
| `neoessentials/bank/records/balances/<day>.txt` | Every balance and the money in circulation, once a day, with player names. |
| `neoessentials/bank/records/imports/` | One report per import of old data, listing every record that could not be read. |
| `neoessentials/bank/records/admin/<month>.log` | Imports, catch-ups, storage errors, and money owed that an admin should look at. |
| `neoessentials/bank/records/written.txt` | How far the logs got. Delete it to write the transaction logs again from the ledger. |
| `neoessentials/shops/records/` | `trades/`, `changes/`, `imports/`. Each trade names its bank transaction number. |
| `neoessentials/auction/records/` | `days/`, `players/`, `imports/`. |
| `neoessentials/crates/journal/` | Every crate key given, taken or used, and every reward won and handed over. |
| `neoessentials/crates/imports/` | Crate import reports. |

Useful commands: `/bank tx <number>`, `/bank statement <player>`, `/bank undo <number>`,
`/eco history <player>`.

---

## Data storage

`storage.type` in `config.json` (`main.json` with split configs) decides where the money is kept.
Set it before the first start: switching later does not move the bank's data between them.
Switching to `mysql` while the file ledger has transactions and the MySQL bank is empty keeps the
economy off, with a message that says so, instead of starting everyone again at the starting balance.

| `storage.type` | Ledger | Auction lots |
|---|---|---|
| `json` (default) | `neoessentials/bank/ledger/ledger-*.jsonl` | `neoessentials/auction/lots/journal.jsonl` |
| `mysql` | tables `ne_bank_transactions`, `ne_bank_postings`, `ne_bank_turn` | table `ne_auction_lots` |

With MySQL several servers can share one bank and one auction house.

If the database stops while the server runs, every payment is refused with "The bank could not
save this payment, so nothing changed." No money moves, and `/sell` gives the items back. Once
the bank knows the database is down, it refuses at once instead of waiting for the database each
time, so the server does not lag. It checks about every second, off the server thread, and
payments work again by themselves when the database is back. No restart is needed.

Other economy data is kept in [storage backend](Storage) collections:

| Collection | Contents |
|---|---|
| `bank_pay_toggles` | Players who changed `/paytoggle` |
| `bank_pay_confirm` | Players who changed `/payconfirmtoggle` |
| `bank_item_prices` | Item prices set with `/setworth` |
| `bank_last_active` | When each player was last seen, for inactive accounts |
| `bank_names` | Player names for the records |
| `bank_imports` | Which parts of the old data were imported |
| `shop_signs`, `shop_npcs` | Sign shops and NPC shops |
| `shop_imports` | Which parts of the old shop data were imported |
| `crate_imports` | Which parts of the old crate data were imported |

Crate keys, rewards still to hand over and crate blocks are always in the local journal
`neoessentials/crates/journal/`, also with MySQL. On servers sharing MySQL, crate keys are per
server.

### After a crash

The ledger and the trade records are written the moment a trade happens. Right after items move
(`/sell`, shop trades, auction hand-overs, crate rewards and key items) the player's file is saved
at once, and for a player shop also the chunk of its chest. Chunks are not saved while saving is
off (`/save-off`). Items dropped on the ground because an inventory or chest was full are not
covered.

---

## First start: import of the old data

At the first start each part brings its old data over once:

| Part | Read from |
|---|---|
| Balances and last activity | collection `economy_balances`, or the older files `neoessentials/balances.json` and `balances_activity.json` |
| Old history | collection `transaction_history`, or `neoessentials/transaction_history.json` |
| Pay toggles | collection `pay_toggles`, or `neoessentials/paytoggles.json` |
| Worth prices | collection `item_worth`, or `config/neoessentials/worth.json` |
| Sign and NPC shops | collections `chest_shops` and `npc_shops`, or the older `shops.json` and `npc_shops.json` |
| Auction listings and expired items | collections `auction_listings` and `auction_expired` (needs the economy to be on) |
| Crate keys, blocks, holograms and history | collections `crate_keys`, `crate_blocks`, `crate_block_holograms`, `crate_history` |
| Settings | `economy.json` becomes `bank.json`, `config/auctionhouse.json` becomes `auction.json` |

The old files and collections are only read. They stay where they were as the backup. Records that
can't be read are listed in the import reports. A second start imports nothing again. The older
single files are only used when the collection was read and really is empty.

A read that fails is never taken for "no old data". That covers a database error, a store file that
is not valid JSON or YAML, and an old file that can't be parsed. That part then writes no
done-marker and runs again at the next start:

- **Balances:** the economy stays off, so nobody pays before the balances are in. The reason is
  shown by the economy commands, in the log and in `bank/records/admin/`.
- **Old history, last activity, pay toggles, worth prices:** the economy starts without that part.
  The admin log says `Economy import of ... FAILED and runs again at the next start`.
- **Shops, crates, auction house:** that module stays off until the next start.
- The economy also stays off if its own collections (`bank_pay_toggles`, `bank_pay_confirm`,
  `bank_item_prices`, `bank_last_active`) can't be read.

A store file that can't be read is copied aside as `<name>.corrupt-<time>`. Fix or replace it, then
restart.
If the server saved over that file before it was fixed, it leaves a note `<name>.unreadable` next
to it, and the imports that need that file stay off at every start until the note is gone. Check the
`.corrupt-` copy, restore what is missing, then delete the note.

After the import, prices change with `/setworth`, not by editing `worth.json`.

---

## Sign shops (ChestShop)

Sign-based shops that connect a storage block to a sign for buying and selling.

### Setup

1. Place a storage block: a chest, barrel, shulker box, or another mod's chest or barrel (for
   example Sophisticated Storage). Double chests work: both halves share the full inventory.
2. Place a sign on the storage block, or right next to it. The block the sign hangs on or stands
   on is used first. If that is not a storage block, a vanilla chest next to the sign is used,
   then the first other storage block, looking below, above, north, south, east, west. You must be
   allowed to open the storage block: a block inside a land claim you can't use is refused.
3. Write the sign like this:

```
Line 1:                              ← blank or [Shop] for your own shop
Line 2: 5                            ← items per trade (1 to 3456)
Line 3: B 10:S 5                     ← buy price : sell price (B only, S only, or both)
Line 4: diamond                      ← item name, or ? to set it by right-clicking with the item
```

> An item name on line 4 can only name a plain item id. It can't carry enchantments, custom names
> or modded data. Use `?` (or shift+right-click later, see [Item data](#item-data-modded-items)
> below) to set the item by holding the exact stack.

**Price shortcuts:** `B FREE` = free to buy · `S FREE` = free to sell · `1K` = 1000 · `1.5M` = 1500000

Every trade is one bank payment. Time and bulk discounts from the pricing settings apply to buys
only. With `shop.confirmAbove` set (default 1000), a trade above that price needs a second click
within 5 seconds.

### The owner window

Right-click your own shop sign (not sneaking) to open its owner window:

| Button | What it does |
|---|---|
| The item (top left) | Item, items per trade, prices, owner, trades so far, stock and free room |
| Info in chat | The shop's details in chat, as before |
| Open storage | Opens the storage block, as if you clicked it |
| Hologram | Turns the price hologram on or off |
| Remove shop | Click, then click again within 5 seconds. The sign and the stock stay |
| Buy price, Sell price, Items per trade | Click, then type the new value in chat: `10`, `2.5`, `3K`, `FREE`, or `none` to stop selling or buying. A shop keeps at least one price. Type `cancel` to keep it. Nobody else sees what you type |
| Item | Pick up the new item and click this button with it. The item stays on your cursor |
| Bottom row | The hoppers, pipes and other blocks touching the storage block, to link or unlink (see [Linked blocks](#linked-blocks)) |

Each button needs the same permission as the command that does the same thing, for example
`neoessentials.shop.setprice` for prices. Other players still buy with a right-click. Shop admins
(`neoessentials.shop.admin.remove` or OP 3) open the window of any shop with `/chestshop menu`
while looking at its sign, and so do managers of admin shops. Left-click your own sign, or use
`/chestshop info`, for the details in chat.

### Linked blocks

Hoppers and pipes may put the shop's own item into a shop's storage block, but they can't take
anything out, and they can't put other items in. To let your own automation take items out (for
example a hopper under the shop that feeds your sorting system):

1. Make the shop first, then place the hopper, dropper or pipe right against the storage block
   yourself.
2. Link it: sneak-right-click it with both hands empty, or look at it and type `/chestshop link`,
   or click it in the bottom row of the owner window. Do the same again to unlink.

Only blocks you placed after making the shop can be linked. A block someone else placed, or one
that was there before the shop, is refused: break it and place it again. Breaking or replacing a
linked block unlinks it. Other players can't break it, open it, or place a hopper, pipe or rail
against it. What a linked block does with the items is up to you: a linked hopper passes them on to
whatever is under it, so keep the chain inside your own build. A mod that reaches a block from far
away (a wireless link) is not told apart from the block on that side, and linking a pipe of a
network (AE2, Refined Storage, Mekanism, Pipez and the like) opens the shop to everything on that
network.

### Admin shops

Write `Admin Shop` on line 1. Creating one needs `neoessentials.shop.create.admin`. Admin shops
have unlimited stock and no chest. On an admin shop, line 2 can be `[Command]` to sell commands
instead of items.

### Item data (modded items)

To make a shop trade an item **with its data**, set it by holding the exact item:

| Gesture | When | Effect |
|---|---|---|
| Right-click the sign or hologram holding the item | Line 4 is `?` (shop is waiting for an item) | Sets the item with its data and starts the shop. |
| **Shift+right-click** the sign or hologram holding the item | The shop already has an item | Sets the item again, with its data. |

Only the owner (or, for admin shops, a player with `neoessentials.shop.create.admin`) can do
either. If a shop says **"out of stock"** while the chest has the item, the shop probably never got
the item's data. Shift+right-click it with the right item.

### Protection

- Only the owner, or a player with `neoessentials.shop.admin.remove`, can open a shop's storage
  block.
- A new sign can't link to another player's shop storage, or to a storage block its maker can't
  open (land-claim mods are asked, as for a right-click).
- Breaking the block a sign hangs on counts as breaking the sign. Explosions, pistons, the wither
  and the ender dragon leave shop blocks standing. Land-claim mods get their chance to cancel a
  break before the shop is removed.
- Hoppers, hopper minecarts, droppers and other mods' pipes can't take items out of a player
  shop's storage block, and can only put the shop's own item in. Blocks you link can take items
  out ([Linked blocks](#linked-blocks)). This covers vanilla and modded storage. Copper golems
  neither take items from nor put items into a shop's storage, also when it is a copper chest. To
  let any automation in and out, set `shop.protectChestsFromAutomation` to `false`, then run `/neoe reload`
  (or `/chestshop reload`).
- Upgrading the storage block with a Sophisticated Storage tier upgrade keeps the shop: the sign
  falls off for a moment while the block is swapped and is put back up at once with its text.
- A shop whose sign is removed some other way than a player breaking it (`/setblock`, a machine)
  is ended, with a line in the records.
- Other players can't place another mod's block with a block entity (a pipe, a storage controller)
  right against a shop's storage block, or a chest that would join a shop's chest into a double
  chest. Minecraft's own blocks, such as a neighbour's chest or barrel, are fine.
- If a storage block says it has room for a sale and then can't take it all (a storage network
  seen through one block can do that), the sale is undone: the seller gets their items and the
  owner their money back.
- What can't be guarded: things a modded block does inside itself. For example a Sophisticated
  Storage hopper or feeding upgrade fitted in your own shop chest, or a storage controller that
  reaches your shop chest through your own storage blocks next to it, moves items past the guard.
  The rule about blocks placed against a shop's storage only covers players placing blocks. Blocks
  set by machines (a schematic printer, a building gadget) or by commands, and modded blocks that
  were already there when the shop was made, are not checked. Mods that break blocks without a
  break event can still break shop blocks.

### Blocks that can't stock a shop

Hoppers, dispensers, droppers, furnaces, brewing stands and crafters hold items, but they move or
use them up, so a sign next to only those says it can't stock a shop. Decorated pots are refused
too, since any arrow breaks one and spills it, and so are jukeboxes. A sign with no storage block
next to it says "No storage block found next to this sign". A sign that hangs on a hopper but also
touches a chest or barrel makes a shop on that chest or barrel, and says so.

Server owners can refuse more blocks with the block tag `neoessentials:shop_storage_deny` in a
data pack. The mod puts Sophisticated Storage's controller, storage link, storage I/O, input and
output in it. They hand out the items of a whole row of storage, and the shop can only protect
the one block. A shop that already uses a block added to the tag stops trading.

### Removing a shop

Left-click a shop sign to sell to it. **Sneak + left-click** breaks the sign instead, which removes
the shop if you are the owner or an admin.

### Commands

`/chestshop` (alias `/cshop`) with no arguments shows help.

| Command | Permission | Description |
|---|---|---|
| `/chestshop list [player]` | none (own), `neoessentials.shop.list.others` or OP 3 (other player) | List shops |
| `/chestshop info` | none | Info about the shop sign you look at |
| `/chestshop menu` | shop owner, `neoessentials.shop.admin.remove` or OP 3; for admin shops `neoessentials.shop.create.admin` | Open the owner window of the shop sign you look at |
| `/chestshop link` | shop owner (link), owner or `neoessentials.shop.admin.remove` (unlink) | Link or unlink the block you look at to your shop, see [Linked blocks](#linked-blocks) |
| `/chestshop convert` | `neoessentials.shop.create` | Make the sign you look at into a shop |
| `/chestshop setprice <buy\|sell\|both> <price>` | `neoessentials.shop.setprice` (own shops), `neoessentials.shop.admin.setprice` or OP 3 (any shop) | Change the prices of the shop you look at |
| `/chestshop command add <command>` | shop owner or OP 3 | Add a command that runs each time someone buys from the shop |
| `/chestshop command clear` | shop owner or OP 3 | Remove every command from the shop |
| `/chestshop command list` | shop owner or OP 3 | List the shop's commands |
| `/chestshop command runas <console\|player>` | shop owner or OP 3 | Run the commands as the console or as the buyer |
| `/chestshop command permission <node\|none>` | shop owner or OP 3 | Require a permission to buy, or `none` to clear it |
| `/chestshop stats` | none | Your shops, sales and top seller |
| `/chestshop limit` | none | Your shops against `shop.maxShopsPerPlayer` |
| `/chestshop pricing` | none | Whether dynamic pricing is on and how many rules it has |
| `/chestshop hologram enable` / `disable` | shop owner, or `neoessentials.shop.create.admin` for admin shops | Turn the price hologram of the shop you look at on or off |
| `/chestshop hologram enablepos <x> <y> <z>` | same | Turn on the hologram of the shop whose sign is at these coordinates |
| `/chestshop hologram move` | same | Move the hologram to where you stand |
| `/chestshop hologram move <x> <y> <z>` | same | Move the hologram to an offset from the sign (each axis -16 to 16) |
| `/chestshop hologram movepos <x> <y> <z>` | same | Move the hologram of the shop whose sign is at these coordinates to where you stand |
| `/chestshop export` | `neoessentials.shop.admin.csv.export` or OP 3 | Export all shops to a CSV file |
| `/chestshop import [create]` | `neoessentials.shop.admin.csv.import` or OP 3 | Import prices from CSV (`create` also makes new shops). The file is `shop.csvImportPath`, by default `config/neoessentials/shop_prices.csv`. |
| `/chestshop remove` | shop owner, `neoessentials.shop.admin.remove` or OP 3 | Remove the shop you look at (sign or chest) |
| `/chestshop remove <x> <y> <z>` | `neoessentials.shop.admin.remove` or OP 3 | Remove the shop at these coordinates |
| `/chestshop reload` | `neoessentials.shop.admin.reload` or OP 3 | Read the shops and the shop settings again |

`/chestshop export` and `import` read and write the file off the server thread.

### Shop settings

`config.json` → `shop` (in `items.json` with split configs): `confirmAbove` (default 1000, 0 never
asks), `maxShopsPerPlayer` (default 10, below 0 unlimited), `stockLowThreshold` (default 5),
`csvImportPath`, `protectChestsFromAutomation` (default `true`) and `pricing` (dynamic pricing,
off by default). See [Split Configs](SplitConfigs).

### Shop permissions

| Node | Description |
|---|---|
| `neoessentials.shop.use` | Buy and sell at shops |
| `neoessentials.shop.create` | Create player shops, `/chestshop convert` |
| `neoessentials.shop.create.admin` | Create and manage admin shops |
| `neoessentials.shop.setprice` | Change prices on your own shops |
| `neoessentials.shop.list.others` | `/chestshop list <player>` |
| `neoessentials.shop.admin.setprice` | Change prices on any shop |
| `neoessentials.shop.admin.remove` | Remove any shop, open any shop's chest, open any shop's owner window (`/chestshop menu`) and unlink blocks from it |
| `neoessentials.shop.admin.reload` | `/chestshop reload` |
| `neoessentials.shop.admin.csv.export` | `/chestshop export` |
| `neoessentials.shop.admin.csv.import` | `/chestshop import` |

---

## NPC shops

An NPC (an invulnerable armor stand by default) that opens a chest-style menu of offers. NPC shops
have no chest: items are made and taken away like an admin shop with unlimited stock.

### Setup

1. Stand where you want the NPC and run `/npcshop create <name>`.
2. Add offers with `/npcshop additem <shopId> <item> <buyPrice> <sellPrice> <quantity>`. Use `-1`
   for a price to turn that side off. For the item you hold, use
   `/npcshop additemhand <shopId> <buyPrice> <sellPrice>`.
3. Right-click the NPC to open the menu.

In the menu, **right-click** an offer to buy and **left-click** to sell. This needs
`neoessentials.shop.use`. The menu closes when you are more than 12 blocks from the NPC.

### Commands

`/npcshop` with no arguments shows help. Every subcommand needs `neoessentials.shop.npc.manage`
or OP 3. `<index>` starts at 1 (see `/npcshop info`).

| Command | Description |
|---|---|
| `/npcshop create <name>` | Make a new NPC shop where you stand |
| `/npcshop remove` | Remove the nearest NPC shop within 5 blocks |
| `/npcshop additem <shopId> <item> <buyPrice> <sellPrice> <quantity>` | Add an offer (`-1` turns a side off) |
| `/npcshop additemhand <shopId> <buyPrice> <sellPrice>` | Add an offer for the item you hold |
| `/npcshop addcommand <shopId> <icon> <price> <command>` | Add a paid command offer. `icon` is the item shown in the menu. |
| `/npcshop editlisting <shopId> <index> addcommand <command>` | Add another command to a command offer |
| `/npcshop editlisting <shopId> <index> clearcommands` | Remove every command from an offer |
| `/npcshop editlisting <shopId> <index> runas <player\|console>` | Run an offer's commands as the buyer or the console |
| `/npcshop editlisting <shopId> <index> name <text>` | Rename an offer |
| `/npcshop editlisting <shopId> <index> price <buyPrice> <sellPrice>` | Change an offer's prices |
| `/npcshop editlisting <shopId> <index> permission <node\|none>` | Require a permission to buy this offer, or `none` |
| `/npcshop removeitem <shopId> <index>` | Remove an offer |
| `/npcshop entitytype <shopId> <entityType> [ai]` | Change the NPC's entity type, and optionally whether it has AI |
| `/npcshop list` | List all NPC shops |
| `/npcshop info <shopId>` | A shop's name, id, position and offers |
| `/npcshop reload` | Read the NPC shops from storage again |
| `/npcshop respawn <shopId>` | Bring back a shop's NPC if it was lost, keeping its offers |

`shopId` is the full UUID or a prefix that matches one shop (as shown by `/npcshop list`).

---

## Auction house

Players list the stack in their hand for a price. Others buy it from a chest menu. What isn't sold
comes back.

### Commands

`/ah` (alias `/auctionhouse`) needs no permission node. The economy must be on to list or buy.

| Command | Description |
|---|---|
| `/ah` | Browse the listings |
| `/ah sell <price>` | List the stack in your hand |
| `/ah selling` | Your own listings. Open one to cancel it and take it back. |
| `/ah expired` | Your collection box: expired and cancelled items, and bought items that didn't fit |
| `/ah reload` | Read `auction.json` again, or start the auction house if it was off (OP 2) |
| `/ah help` | Help |

- Listings expire in real time, also while the server is off.
- Items are never dropped at your feet. What doesn't fit waits in the collection box.
- A purchase is one bank payment: the price less the sales tax to the seller, the tax to the tax
  account.

### auction.json

`config/neoessentials/auction.json` is made at the first start from the old
`config/auctionhouse.json`, which is only read.

| Key | Default | Description |
|---|---|---|
| `maxItemsPerPlayer` | `10` | How many lots a player may have for sale at once |
| `auctionSecondsDuration` | `604800` (7 days) | How long a listing stays for sale, in real seconds |
| `maxPages` | `50` | How many pages of listings the menus show |
| `minimumPrice` | `0.01` | The lowest price a listing may ask |
| `maximumPrice` | `1000000000` | The highest price a listing may ask |
| `listingFee` | `0` | A fixed amount the seller pays to list, not paid back |
| `listingFeePercent` | `0` | A part of the asking price the seller pays to list, in percent |
| `salesTaxPercent` | `0` | A part of the price that goes to the tax account instead of the seller, in percent |

If the file is broken at start, the auction house stays off and says why; fix it and run
`/ah reload`. If it is broken at a reload, the old settings stay in use. Like `bank.json`, a file
from an older version gets the settings it lacks written in, with the values already in use.

---

## Crates and kits

- **Crate money rewards:** a crate reward can have a `money` field. It is paid through the bank.
  Money that rounds to less than the currency's smallest unit is not paid, and the player is told.
  Money the bank refuses is owed and paid at the next join. See [Crates](neoecrates).
- **Kit costs** (`/kit`, `/createkit`, `/delkit`, `/listkits`) are charged through the bank,
  decimals included. `/createkit` and `/delkit` charge only after their checks pass and give the
  cost back if the kit can't be saved or deleted. `/listkits` checks the page number first, so a
  page that does not exist costs nothing. See [Kit Management](KitManagement).

---

## Vault

NeoEssentials registers itself as a Vault economy, chat and permission provider. Mods that use
Vault use NeoEssentials automatically.

| Provider | Class | Notes |
|---|---|---|
| Economy | `NeoEssentialsEconomy` | Pays through the bank. Amounts are rounded half up to the currency's decimals, as before. |
| Chat | `NeoEssentialsChat` | Prefix and suffix from LuckPerms, FTB Ranks or the internal permissions |
| Permission | `NeoEssentialsPermission` | `playerHas()` uses `PermissionAPI.hasPermission()` |

A mod that registers its own economy at a higher priority takes over, also for the shops.

| Command | Permission | Description |
|---|---|---|
| `/vault` or `/vault info` | `neoessentials.vault.admin` or OP 3 | List the registered providers |
| `/vault convert <from> <to>` | same | Move the balances of online players from one Vault economy to another |

`/vault convert` adds each player's balance to the target economy. If the target refuses a deposit,
the money goes back. If putting it back fails too, the amount is logged and written to the admin
notices, and the command says how many balances need paying by hand.

---

## Web dashboard

The dashboard's economy page uses these API routes (see [Web Dashboard](WebDashboard)):

| Route | Description |
|---|---|
| `GET /api/economy/<player>` | A player's balance. Never opens an account. |
| `POST /api/economy/<player>` | `{"action": "give"\|"take"\|"set", "amount": ...}`. The amount is a JSON number or a string. More decimals than the currency has is refused with 400, never rounded. |
| `GET /api/stats/economy` | Top balances, total money and the number of accounts |
| `PUT /api/shops/price` | Change a shop's prices |
| `POST /api/shops/csv/import` | Import shop prices from CSV |

Changes made on the dashboard are recorded as `dashboard:<login>` (an API key shows as
`dashboard:apikey:<label>`). A refused change says why, and a done change returns its transaction
number. The shop routes wait for the change on the server thread and answer 503 if the server did
not take it within 30 seconds.

---

## For mod developers

NeoEssentials has a public economy API in `com.zerog.neoessentials.api.economy`, with its own jar.
It has events before and after payments, account openings, shop trades, auction and crate events,
`/sell`, item price sources, crate reward types and shop economies. The old `EconomyAPI`,
`EconomyService` and economy events still work and are deprecated. See the developer guide in
`docs/developers/README.md` in the source.

---

## Going back to the old version

1. Stop the server and put the old NeoEssentials jar back.
2. The old version reads its old files and collections, which were never changed.

What happened while the new version ran is not in the old data: balance changes, trades, new shops,
auction listings, keys given and crates opened. Before going back, let players take their auction
items out (`/ah`, `/ah expired`). The text records show everything that happened.

---

*Back to [Wiki Home](Home)*
