# Economy rewrite: owner notes

Pull request branch `feat/economy-rewrite-1.21.x` (the work was done on `experimental/economy-rewrite`). The economy, `/pay`, `/sell`, worth, Vault, sign, chest and NPC
shops, the auction house and crates are rebuilt on one new bank. Commands, permission nodes,
translation keys, placeholders and dashboard routes stay the same, apart from the differences listed
below.

## The one rule

Only the bank changes balances. Every trade (price, tax, fee) is one payment, so it happens completely
or not at all. Goods move only after the payment went through.

## Where things are

| What | Where |
| --- | --- |
| Bank core | `src/main/java/com/zerog/neoessentials/bank` |
| Economy for the game, commands, import of old data | `.../money` |
| Shops | `.../shop` |
| Auction house | `.../auctionhouse` |
| Crates | `.../crates` |
| Bank settings | `config/neoessentials/bank.json` |
| Auction settings | `config/neoessentials/auction.json` |
| Crate definitions (unchanged) | `config/neoessentials/crates.json` |

Each package has a `package-info.java` that explains how to use it from code. The server-owner
guide is the wiki page [docs/Wiki/EconomySystem.md](Wiki/EconomySystem.md): every command,
permission, `bank.json` and `auction.json` setting, record file and import step.

### Where the money is kept

`storage.type` in `config/neoessentials/main.json` decides:

- `json` (default): the ledger is `neoessentials/bank/ledger/ledger-*.jsonl`, auction lots are in
  `neoessentials/auction/lots/journal.jsonl`.
- `mysql`: the tables `ne_bank_transactions`, `ne_bank_postings` and `ne_bank_turn`, and
  `ne_auction_lots`. Several servers can share them.

Crate keys, rewards and crate blocks are always in the local journal `neoessentials/crates/journal/`,
also with MySQL. Prices, pay toggles, last activity and shops are DataStore collections
(`bank_item_prices`, `bank_pay_toggles`, `bank_pay_confirm`, `bank_last_active`, `shop_signs`, `shop_npcs`).

### If the database stops

Tested live on 2026-12-20 (task list, Parts A6 and B5):

- `/pay`, `/sell` and every other payment is refused with "The bank could not save this payment,
  so nothing changed. Tell an admin." No money moves, and `/sell` gives the items back.
- The refusal is fast. Once the bank knows the database can't be reached, it refuses at once,
  without waiting for the database each time, so the server does not lag. At most the one payment
  that finds out waits for the connection timeout (3 seconds), and usually not even that, because
  the bank's sync thread notices first. Live: about 50 ms per refusal, where it was about 3 seconds.
- When the database is back, payments work again by themselves, without a restart. The sync thread
  reads the ledger about once a second, off the server thread; the first read that works lets
  payments through. Live: 2.3 seconds after the database answered. The admin log says when the
  storage stopped answering and when it answered again.
- Ignore lists and mutes are read at server start, off the server thread. Chat, `/msg` and `/pay`
  never wait for the database. If the read fails, the log says so and it is tried again every 30
  seconds; a failed read is never taken as "no ignore lists" or "no mutes". Until then only changes
  made since the start count, and they are kept and saved on top of the stored lists once they are
  read. Before, the first `/pay` or chat line after a start could hold the server 10 to 20 seconds
  and then run that session with empty lists.
- A setting changed meanwhile (a pay toggle, a price, AFK data) is kept in memory and saved within
  10 seconds of the database coming back. If the server stops first, the log lists every change
  that could not be saved.
- If the database takes a payment's commit but the answer is lost, the bank asks the database
  again. If it gets an answer, the payment simply completes or is refused. If the database stays
  unreachable for 15 seconds, the payment is "not confirmed": no further payments until the bank
  knows. `/sell` then keeps the items taken and writes an admin notice with the transaction number
  and the items, such as `UNCONFIRMED /sell #9 for Steve (...): 4x minecraft:iron_ingot for $30.00`.
  When the database is back, the admin log says whether it was saved; if it was, the player gets
  the money then. If it was not, give the items back by hand. That one payment does hold the server
  thread while the bank asks, up to about 15 seconds. Tested live with a proxy that dropped the
  answer: 16.6 seconds, items kept, notice written, saved after all, paid once.

### After a crash

The ledger and the trade records are written the moment a trade happens. The world is normally only
saved by the autosave, so right after items move (`/sell`, sign and NPC shop trades, auction
hand-overs, crate rewards and key items) the player's file is saved at once, and for a player shop
also the chunk of its chest (both halves of a double chest). Saving a single chunk uses an optional
mixin (`neoessentials.optional.mixins.json`); on a Minecraft version without that method the game
still starts and the chest is saved by the autosave only, with one warning in the log. Chunks are not
saved while saving is off (`/save-off`, for a backup). Items dropped on the ground because an
inventory or chest was full are not covered.

## bank.json

Made at the first start from the old `economy.json`, which is left as it was.

- `mainCurrency`: the currency used by commands, shops and Vault.
- `currencies`: per currency `id`, `symbol`, `name`, `namePlural`, `decimals` (0 to 6, fixed once
  money exists), `startingBalance`, `maximumBalance`, `allowNegative`.
- `pay.taxPercent`: the part of a `/pay` that goes to the tax account.
- `pay.maximumAmount`: the most one `/pay` may send.
- `pay.acceptByDefault`: whether players accept payments before using `/paytoggle`.
- `pay.confirm`: whether `/pay` asks before it pays. `byDefault` (off) is for players who never used
  `/payconfirmtoggle`, `fromAmount` (0, every payment) is the smallest payment that asks, and
  `seconds` (30) is how long the question stays open. Older files get this section written in.
- `inactiveAccounts.remove` and `afterDays`: close accounts of players who have not joined for that
  long. The money goes back to the server account. First check 5 minutes after start, then hourly.
  Each check first reads `bank_last_active` again and counts players online on this server as active,
  so on servers sharing MySQL a player who plays on another server is not closed here.
- `notices.balanceChanges` (default `true`): players see a line above the hotbar whenever their
  balance changes, for any reason, such as `+$10.00 shop sale · Balance $110.00` (green in, red
  out). Several changes in the same tick show as one total. Set it to `false` to turn it off. An
  older bank.json without a `notices` section gets it written in, as `true`, at the next start.

`/neoe reload` reads it again. A different currency needs a restart. If the file is broken, the
economy stays off and commands say why.

A `bank.json` or `auction.json` from an older version gets every setting it lacks written in at the
next start or reload, with the value the server already used without it, so nothing changes and
the owner can see every setting. Values and unknown keys in the file stay as they are. The file is
written to a temporary file and moved over the old one in one step, and only when something is
missing. A file that can't be used is never written. A file with `//` comments is not rewritten,
because that would lose the comments; the log then lists what it lacks.

## The text records

Plain text, made to be opened in any editor. The ledger is the truth; these are written from it.

- `neoessentials/bank/records/`
  - `transactions/<day>.log`: every transaction, with balances before and after.
  - `accounts/player-<uuid>.log`: a statement per account. Old history from the old economy is at the
    top as `#` lines.
  - `reasons/<kind>/<month>.log`: transactions by kind (`pay`, `shop`, `auction`, `admin`, ...).
  - `refused/<day>.log`: refused payments and why.
  - `balances/<day>.txt`: every balance and the money in circulation, once a day.
  - `imports/`: one report per import of old data, with every record that could not be read.
  - `admin/<month>.log`: imports, catch-ups, storage errors, money owed.
  - `written.txt`: how far the logs got. Delete it to rebuild the transaction logs from the ledger.
  - The reason column is 30 characters wide. A longer reason is cut there and written in full at
    the end of the line. Logs written before 2026-12-20 used 18 characters, so a log that spans
    the update has both widths.
- `neoessentials/shops/records/`: `trades/`, `changes/`, `imports/`. Each trade names its bank
  transaction number.
- `neoessentials/auction/records/`: `days/`, `players/`, `imports/`.
- `neoessentials/crates/journal/`: every key given, taken or used, every reward won and handed over.
  `neoessentials/crates/imports/` has the import reports.

Useful commands: `/bank tx <number>`, `/bank statement <player>`, `/bank undo <number>`,
`/eco history <player>`.

## First start: import of the old data

At the first start each part brings its old data over once: balances, old history, pay toggles,
worth prices, last activity, sign and NPC shops, auction listings and expired items, crate keys,
crate blocks, holograms and crate history. The old files and records are only read. They stay where
they were as the backup. Records that can't be read are listed in the import reports. A second start
imports nothing again.

A read that fails is never taken for "no old data". That covers a database error after connecting,
a store file that is not valid JSON or YAML, and an old file such as `balances.json` that can't be
parsed. Then that part writes no done-marker and runs again at the next start:

- Balances: the economy stays off. The reason is shown by the economy commands, in the log and in
  `bank/records/admin/`.
  Nobody can pay before the balances are in, so they can still be imported.
- Old history, last activity, pay toggles, worth prices: the economy starts without that part. The
  admin log says `Economy import of ... FAILED and runs again at the next start`.
- Shops: the shop module stays off until the next start.
- Crates: the crate module stays off until the next start.
- Auction house: it stays off until the next start.
- The economy also stays off if its own settings (`bank_pay_toggles`, `bank_pay_confirm`,
  `bank_item_prices`, `bank_last_active`) can't be read. Player names are only for display: they are skipped with an error.

Only when a store collection was read and really is empty does the import fall back to the older
single files. A done-marker is written only after the part's data is saved to disk or the database.
A store file that can't be read is copied aside as `<name>.corrupt-<time>`. Fix or replace it, then restart.
If the server saved over that file before it was fixed, it leaves a note `<name>.unreadable` next to
it, and the imports that need that file stay off at every start until the note is gone. Check the
`.corrupt-` copy, restore what is missing, then delete the note.

Switching `storage.type` from `json` to `mysql` does not move the new data between them; set the
storage type before the first start.

## Going back to the old version

1. Stop the server and put the old NeoEssentials jar back (a build of `1.21.x`).
2. The old version reads its old files and collections, which were never changed.

What happened while the new version ran is not in the old data: balance changes, trades, new shops,
items listed in the auction house, keys given and crates opened. Before going back, let players take
their auction items out (`/ah`, `/ah expired`), or note what is there, because the old version won't
see them. The text records above show everything that happened.

The new files can stay or be deleted: `config/neoessentials/bank.json`, `auction.json`, the folders
`neoessentials/bank`, `neoessentials/shops`, `neoessentials/auction`, `neoessentials/crates`, and the
collections `bank_*`, `shop_signs`, `shop_npcs`, `shop_imports`, `crate_imports` (with MySQL also
`ne_bank_*`, `ne_auction_lots`, `ne_auction_imports`).

## Testing it by hand

Use a copy of a server's data, never the live folder. Put the mod jar (or `./gradlew runServer`) on
the copy, with `online-mode` off for test clients. The first start runs the import; to see it again,
take a fresh copy.

- The import reports are in `neoessentials/bank/records/imports`, `neoessentials/shops/records/imports`,
  `neoessentials/auction/records/imports` and `neoessentials/crates/imports`.
- `/bank tx 1` shows the import transaction with every imported balance.
- `testing/` has start files and the Mineflayer bots; `docs/economy-rewrite-test-checklist.md` and
  Part B of the task list say what to check by hand.

## Deliberate differences

### Economy and /pay

- Reading a balance never opens an account. Accounts open at first join, through `/eco` (as part
  of its payment, so a refused `/eco` opens nothing) and `ensureAccount`. `/pay` to someone without an account is refused, and `EconomyAPI.getBalance` gives
  0 for them.
- Money paid to a player without an account (Vault, `EconomyService`, `EconomyAPI`, the dashboard's
  give, take and set, crate money, shop and auction sales) opens the account as part of the payment.
  A refused payment leaves no new account behind. Before, the account was opened first.
- Refunds can't be cancelled by other mods: kit costs, shop trades whose goods were gone, command
  sales whose commands all failed, and auction listing fees. Each refund undoes the charge exactly
  and names it, so `/bank undo` can't pay it back a second time. A refund the bank refuses (the money
  was spent since) is written to `bank/records/admin/` as money owed.
- Kit costs (`/kit`, `/createkit`, `/delkit`, `/listkits`) are charged exactly, decimals included.
  Before, 2.99 charged 2 and 0.5 was free. `/listkits` checks the page number first: a page that
  does not exist, or an empty list, costs nothing. A price that is not a number or too large is refused,
  not charged. `/createkit` and `/delkit` now charge only after the name, the items and the kit are
  checked, and give the cost back if the kit can't be saved or deleted.
- Inactive accounts are paid back to the server and left at 0. Before, the account was deleted, so a
  returning player got the starting balance again.
- Going above the maximum balance is refused (before, it was cut off). Tax is rounded half up to whole
  cents. Commands, the new economy API and the dashboard refuse amounts with more decimals than the
  currency has. The old ways in for other mods (`EconomyAPI`, `EconomyService`, Vault and the shop
  economy adapters) still round half up to the currency's decimals, as before, so mods built for
  them keep working.
- Removed: pay cooldown, `transactionHistoryLimit`, `logTransactions`, cache settings,
  `transactions.log`, and registering an external `EconomyModifierProvider`.
- `worth.json` is imported once. After that, prices change with `/setworth`, not by editing the file.
- `/vault convert` adds each balance to the target economy. Before, it set the target to the source.
  If the target refuses a deposit and putting the money back is refused too, the amount is logged
  and written to the admin notices, and the command says how many balances need paying by hand.
- `/bank undo` and history lookups read the ledger off the server thread for players. Payments go on
  while undo reads the ledger. The undo itself then runs on the server thread, after
  `PaymentAttemptEvent`, so another mod can stop it like any payment. From the console and RCON they
  read on the server thread, so the answer can be shown; the game waits for that read. Undo moves
  only money.
- `EconomyAPI.getTransactionHistory` keeps its signature but now reads the ledger instead of a list in
  memory, and can read all of it for a player with few transactions. Mods should call it off the
  server thread (its javadoc shows how). It returns up to 50 transactions, then the old history.
- `EconomyService` and Vault refuse an amount that is not a number or too large for the bank (false,
  or a failure response) and change nothing. `EconomyAPI` with a `BigDecimal` did this already.
- `/baltop` builds its list off the server thread, as before. While it is being built for the first
  time it says so; after that it shows the last list with its age and makes a new one in the
  background.
- `/pt` is only the powertool command now. Both used it before; `/paytoggle` stays.
- `/paytoggle` accepts `neoessentials.economy.pay.toggle` (the node the default groups have) as well
  as `neoessentials.economy.paytoggle`. Before, ordinary players got "unknown command".
- 34 translation keys that nothing used any more were removed from the language files. The last
  9 were the `commands.neoessentials.transaction.*` keys; only `pay_description` is still used.
- `/bank` has its own toggle, `"bank"`, in the `commands` section of the shipped config. A
  config without it keeps `/bank` on, like any missing toggle.
- `/eco` takes a player name, online or offline, or a vanilla target selector (`@p`, `@a`, `@s`,
  `@r`, `@e[type=player,...]` with any arguments), so command blocks and quest mods can pay players.
  The selector is the game's own, so only sources with OP level 2 (command blocks, the console,
  RCON, operators) may use one. A selector changes every player it matches, one payment each, and
  the reply gives the count and the total; one that matches nobody says so and changes nothing.
  The old code had code for selectors, but its `word` argument could not read `@`, so they never
  worked before.
- `/eco give`, `take`, `set` and `reset` open a missing account as part of the payment. Before, the
  account was opened first, so a refused change (too much, cancelled by a mod) left an empty
  account behind.
- `/payconfirmtoggle` works now. Before, it changed a flag nothing read. A player who gets asked
  sees the amount, the fee and what the other player gets, with Confirm and Cancel buttons
  (`/pay confirm`, `/pay cancel`); the same `/pay` again also confirms. The server's default, the
  smallest amount that asks and the time limit are in `bank.json` under `pay.confirm`. A player's
  own choice is saved as `bank_pay_confirm` and wins over the default.
- The `neoessentials.economy.admin`, `.admin.give`, `.admin.take` and `.admin.set` nodes are gone.
  Nothing ever checked them, in the old code or the new; `/eco` checks `neoessentials.economy.eco`.
  Removing them keeps every server's access as it was; checking them now would have given `/eco` to
  every group that lists them, such as the shipped `mod` group.

### Shops

- A player shop's owner name is always the real name of the player who placed it.
- Time and bulk discounts apply to buys only, as the config describes. Prices are rounded once.
- A player shop can use any storage block next to its sign, not only a vanilla chest. That is any
  block whose block entity offers an item handler (the way pipes and hoppers reach items) or is a
  vanilla container: chests, trapped chests, barrels, shulker boxes, and other mods' chests and
  barrels, such as Sophisticated Storage's. The block the sign hangs on or stands on is picked
  first, if it holds items, so a sign on your own barrel never picks a neighbour's chest beside it.
  Otherwise a vanilla chest next to the sign is picked, then the first other storage block, looking
  below, above, north, south, east, west. The old code took only vanilla chests. Old saved shops
  load unchanged.
- The sign's maker must be allowed to open the storage block. The shop asks land-claim and other
  protection mods with the same event a right-click fires (with the off hand, so menus, crates and
  powertools don't react). Before, a sign placed from outside a claim against a block inside it
  made a shop that sold the claim owner's items. The new message key is `storage_not_yours`.
- Blocks that hold items but can't stock a shop are refused with their own message: hoppers (they
  pass items on), dispensers and droppers (anyone can power them), furnaces, brewing stands and
  crafters (they use items up), decorated pots (any arrow breaks one, with no break event),
  jukeboxes, blocks with no slots a shop can reach, and blocks in the block tag
  `neoessentials:shop_storage_deny`. The mod ships that tag with Sophisticated Storage's controller,
  storage link, storage I/O, input and output, which hand out a whole row of storage. Server owners
  add more in a data pack. A sign with no storage
  block at all says "No storage block found next to this sign". This is a new key, `no_storage`,
  so servers with their own language file get the new text too; `no_chest` is gone.
- Every trade goes through one storage layer. It counts stock and room with dry runs first, money
  moves next, then the items. If the storage hands over fewer items than its dry run promised, they
  go back and the money is paid back, as before. Room is asked one ordinary stack at a time, since
  some mods never expect a bigger stack. Storage whose slots share one space (a storage network
  seen through one block) can say yes for every slot and then take less. Such a sale is undone:
  what went in is taken out again, the seller gets every item back and the money is paid back.
  Before, the rest dropped on the ground beside the storage, where anyone could take it. A storage
  that hands out more than asked has the extra put back. Only a storage that breaks these rules
  still leaves items beside it, and they go in the trade log. Storage with oversized slots (storage
  upgrades) works: a slot can give more than one stack.
- New protections: only the owner or `neoessentials.shop.admin.remove` can open a shop's storage
  block, with either hand; a new sign can't link to another player's shop storage; breaking the
  block a sign hangs on counts as breaking the sign; explosions leave shop blocks standing; one half
  of a double chest keeps the shop going. Pistons can't push, pull or break shop blocks (a shulker
  box shop would pop off with its stock inside), and the wither, the ender dragon and other mobs
  that break blocks leave them standing. All of this works for any storage block.
- Others can't place another mod's block that has a block entity (a pipe, a storage controller)
  right against a shop's storage block, nor a chest that would join a shop's chest into a double
  chest. Minecraft's own blocks, such as another player's chest, barrel or hopper in a market row,
  may still go there. Owners and admins may place anything. Reason: in the live test a
  Sophisticated Storage controller placed against a shop chest handed the chest's items to a hopper
  under the controller, without asking for the chest's item handler.
- Shops are removed only after other mods (land claims) had their chance to cancel the break.
- Hoppers, hopper minecarts, droppers and other mods' pipes can't take items out of a player
  shop's storage block. They may put the shop's own item in (anyone's hopper may add stock, which
  only gives the owner items), but nothing else, so nobody can fill a shop with junk. This covers
  every block with a block entity, vanilla and modded, and both halves of a double chest. The
  shop's own trades still reach the items. The old code let anyone drain a shop with a hopper. Until
  2026-12-22 nothing could go in either; the owner found that in the hand test and asked for a
  safe way to stock a shop with automation, which is the linked blocks below. Owners who want any
  automation to reach their shops can set `shop.protectChestsFromAutomation` to `false` in the
  config (items.json, `shop` section) and run `/neoe reload` (or `/chestshop reload`). Tested live
  both ways on 2026-12-22.
- Linked blocks: a block with a block entity (a hopper, a dropper, a pipe or machine of another
  mod) that the shop's owner places right against the storage block after making the shop is
  recorded with the shop. The owner can link it: in the owner window (bottom row), with
  `/chestshop link` while looking at it, or by sneak-right-clicking it with both hands empty (that
  click does not open the block's own window). A linked block gets the real item handler, so it
  may take items out too, for example a hopper under the shop that feeds the owner's sorting
  system. Linking again unlinks; shop admins (`neoessentials.shop.admin.remove`) may unlink.
  Blocks placed by anyone else, or placed before the shop existed (that can't be proven), can't be
  linked: the owner is told to break the block and place it again. Breaking or replacing a block
  drops its record and link. The record keeps the block id, and linking writes a small mark into
  the block's own saved data (`neoessentials_shop_link` in its NeoForge data), so a block swapped
  in some other way (a command, a structure, a machine), even the same kind of block, is not
  trusted. Others can't break a linked block, open its window, or place a block with a block
  entity or a rail against it (a hopper under a linked hopper would drain the shop through it).
  Explosions and block-breaking mobs leave linked blocks standing, as they do shop blocks.
  Records saved before links existed load with none. Every placement, link and unlink is in
  `shops/records/changes`.
- How the guard tells a linked block apart: NeoForge asks for a block's item handler from a side,
  and hoppers, droppers and pipes ask from the side they touch. The guard gives the real handler
  only when it is asked from the side of a linked block. Limits: a mod that asks from a side it is
  not on (a wireless or remote link, an "interface" that reaches several blocks away) is taken for
  the block on that side; one that asks with no side gets the stock-only view. What a linked block
  does with the items is up to the owner: a linked hopper passes them on to whatever is under it,
  so keep the chain inside your own build; the link message says so. Linking a pipe of a network
  (AE2 or Refined Storage storage buses, Mekanism or Pipez networks) opens the shop to everything
  on that network, including anyone else who joins it. On Minecraft 26.1 a vanilla hopper tries the
  block's vanilla container first, which has no side; that path stays closed for shop storage, so
  the hopper asks for the item handler and gets the guard's answer.
- The owner window: the owner's right-click on their own shop sign (not sneaking) opens a chest
  window instead of printing the shop's details. It shows the item with quantity, prices, owner,
  sales, stock and free room, and has buttons for: info in chat (the old details), opening the
  storage block (land claims are asked first, as for a click), the hologram, removing the shop
  (a second click within 5 seconds confirms), the buy and sell price and the quantity (typed into
  chat; the answer is not shown to anyone and `cancel` keeps things as they are; `none` stops
  buying or selling, and a shop keeps at least one price), the item (click the button with the new
  item on the cursor) and the linked blocks. Each button uses the same checks as the command that
  does the same (`/chestshop setprice` and its permissions, `/chestshop remove`, the hologram
  commands, the shift-right-click item rule). Changes are logged like the commands'. Others still
  trade with a right-click. Shop admins with `neoessentials.shop.admin.remove` (or OP 3) open it
  for any player shop with `/chestshop menu` while looking at the sign; managers of admin shops
  open it the same way. The owner's left-click still shows the details in chat, as does
  `/chestshop info`. Sneak-right-click with an item still sets the item. No new permission node.
- Storage tier upgrades: Sophisticated Storage's tier upgrade (basic to iron to netherite, or a
  vanilla chest or barrel to a Sophisticated one) takes the storage block out and puts the new
  block in, moving the contents itself, with no break event. A sign hanging on or standing on that
  block fell off in between and dropped as an item, so the shop lost its sign; that was the break
  the owner saw. Now, when a shop sign that no player broke falls because the shop's own storage
  block holding it up was just taken away, its drop is held back, and at the end of the tick the
  sign is put back with its text. If it can't hang there any more (the storage really is gone), it
  drops after all and the shop is removed, with a line in the records. Any other shop sign removed
  with no player (an admin's `/setblock ... destroy`, a block breaker of another mod with no fake
  player) drops as normal and the shop ends at the end of the tick. A sign can also vanish with no
  drop at all, so every 10 seconds the shops in loaded chunks are checked, and one whose sign was
  missing at two checks in a row is removed with a line in the records. The shop's
  record still points at the same block, so nothing else changes. Only the owner and shop admins
  can right-click a shop's storage block, so nobody else can start an upgrade on it. Tested live
  with Sophisticated Storage 1.5.85 by swapping the blocks in one tick with commands (vanilla
  chest to Sophisticated chest to netherite chest); the real upgrade item needs a client, see B1.
- A sign that hangs on a block that can't stock a shop (a hopper) but also touches a storage
  block is made into a shop on that storage block, as before, and now says so: "The Hopper this
  sign hangs on can't stock a shop, so this shop uses the Chest at x, y, z instead." That explains
  the owner's hopper sign without a refusal. A sign on a hopper alone is refused with
  `storage_unsupported`, checked live.
- What the guard can't stop: anything a modded block does inside itself, or that reaches the items
  without asking for the item handler. For Sophisticated Storage that is its own upgrades (hopper,
  feeding, magnet, void, compacting and so on: only the owner can fit them, since only the owner can
  open the block) and its storage controller and storage links. A controller connects to every
  storage block touching a chain of storage, so an owner who puts their own barrel next to their
  shop chest lets a controller placed against that barrel reach the shop chest too. The same goes
  for other mods with networks that read block entities directly. Mods that pick up whole blocks
  with their contents fire the normal break checks only if they use the break event, and blocks
  broken some other way without a break event (by a mod's machine, say) are not stopped.
- The rule about blocks placed against a shop's storage only runs when a player places a block.
  Blocks set by machines (Create's schematicannon, building gadgets) or by commands skip it, and so
  do modded blocks that were already there when the shop was made.
- The guard is registered for every block with a block entity, so NeoForge's
  `isBlockRegistered` says yes for all of them afterwards. NeoForge itself does not ask it. A mod
  that adds an item handler only to blocks that have none yet, and checks that way later in the
  same event, would skip them. No such mod is known.
- Old admin shops that had a chest lose the chest link (admin shops have unlimited stock). The
  import report lists them.
- NPC shop windows close when the player is more than 12 blocks away.
- `/chestshop export` and `import` read and write the file off the server thread.
- If another mod's economy has taken over the shops, a trade is a withdraw and a deposit through
  that mod, as before.

### Dashboard

- The economy page's give, take and set (`POST /api/economy/<player>`) take the amount exactly, as a
  JSON number or a string. More decimals than the currency has is refused with 400, never rounded.
  Before, 0.005 was paid as 0.01, and 0.004 gave a misleading "insufficient funds".
- Balances (`GET` and the answer to `POST`) have the currency's own decimals. Before, always 2.
- The bank records the logged-in dashboard user as who acted, as `dashboard:<login>` (an API key
  shows as `dashboard:apikey:<label>`). Before, every change said `dashboard`.
- A refused change says why (not enough money, above the maximum, stopped by a mod, not saved), and
  a done one gives its transaction number.
- The player is found by name the same way `/eco` finds them. On an offline-mode server, a name
  that has not joined yet gets the UUID that player will have when they join with exactly that
  name. Before, the dashboard used a lower-case guess, so `NewPlayer`'s money went to an account
  the real player never gets. Found in the live test of 2026-12-20.
- The shop price change (`PUT /api/shops/price`) and CSV import (`POST /api/shops/csv/import`) wait
  for the change on the server thread and answer with what it did: the new prices, 404 if the shop
  is gone, 503 if the server did not take it within 30 seconds (then it never runs later). Before,
  the price change answered "success" before it ran. Both record the logged-in user, not the IP
  address.

### Auction house

- Listings expire in real time, also while the server is off.
- The collection box (`/ah expired`) also holds cancelled items and bought items that didn't fit.
  Items are never dropped at the player's feet.
- New settings in `auction.json`: listing fee, fee percent, sales tax, minimum and maximum price.
  All off by default. The old `config/auctionhouse.json` is only read once.
- Old lot ids are kept; new ids continue above them.
- Listing and buying need the economy to be on.
- A bought lot is always recorded in the buyer's collection box first and then taken out for the
  buyer if it fits: two saves instead of one. If the database does not answer the first, the item
  still ends up in the box. If it does not answer the second, nothing is handed over and the auction
  log says what an admin should check.
- A claim cut off by a crash is settled once the server has seen it for 10 minutes by its own clock,
  and the ledger is searched by transaction number, not by time, so servers with clocks that differ
  can't settle it wrong.

### Crates

- Keys and crate blocks are in the local journal. On servers sharing MySQL, keys are per server, and
  only one server imports the old keys. It claims them first by creating `crate_imports/keys` in one
  step, so two servers starting at once can't both import them. Its claim token is in
  `crates/import-claim-keys.txt` until the import is done, so after a crash it finishes the import
  itself. A server that finds the keys claimed but not done skips them and checks again at its next
  start. If the claiming server is gone for good, delete that record and restart. Every server imports the old crate blocks, holograms
  and history into its own journal, as the old code read those from the shared store on every server.
- New key items carry a serial, so copied key items open nothing. Old key items still work.
- `/crate key take` takes as many as the player has, up to the amount, and says how many.
- `crateSettings.permission-based-crate-open` also applies to right-clicking a crate block.
- Vote keys for a crate missing from `crates.json` are skipped with a warning.
- A reward without an id gets one from its position (`reward1`, ...).
- A key item that can't be used is refused; it does not fall back to virtual keys.
- Closing the opening screen early hands the reward over at once.
- New: an optional `money` field on rewards, paid through the bank. Money that rounds to less than
  the currency's smallest unit is not paid, and the player is told.

### API for other mods

- New: a public economy API in `com.zerog.neoessentials.api.economy` with its own jar
  (`./gradlew publishApiPublicationToMavenLocal`), events before and after payments, shop, auction
  and crate events, item price sources and crate reward types. The developer guide is
  [developers/README.md](developers/README.md); a short overview is in `docs/economy-api.md`. The
  API is still version 1.0.0: it has never been released, so the hooks added on 2026-12-20 are part
  of 1.0 and not a 1.1. Bump `economy_api_version` and `NeoEssentialsEconomy.API_VERSION` together
  for the first change after a release.
- The old `EconomyAPI`, `EconomyService` and economy and shop events still work and are deprecated.
- A mod's payment reason is `modid:path`; the records file it under `reasons/mod-<modid>/`.
- A cancelled payment (by the new or an old event) is written to the records as refused, with the
  listener's message in the note.
- The leaderboard refresh after a payment now runs after the payment on the server thread instead of
  inside it.
- A listener of the old deposit or withdraw event that throws now refuses the payment (`CANCELLED`,
  logged), as one of the new `PaymentAttemptEvent` does. Before, the exception went up to whoever
  paid. Listeners that throw after a payment (new or old events) are logged and never stop the
  feature from handing over.
- `/sell` takes the items before paying and puts them back if the payment is refused, so a mod
  reacting to the payment can't change which items are taken. After `SellEvent.Pre` it checks that
  every slot still holds what was priced, and refuses the sale if a mod moved anything, so it never
  pays for items it did not take. If the database does not confirm the
  payment, the items stay taken and an admin notice names the transaction and the items. Before,
  they went back, so a payment that was saved after all paid for items the player still had.
- A `/sell` worth more than one payment can hold is refused with a message. `/setworth` takes prices
  up to 1,000,000,000.
- Refunds by NeoEssentials fire no `PaymentAttemptEvent` and no old deposit or withdraw event, so no
  mod can stop them. They do fire `TransactionCommittedEvent`. See
  [developers/money.md](developers/money.md#refunds-made-by-neoessentials).
- Payments asked for on another thread (Vault, `EconomyService`, `EconomyAPI`, the dashboard) now
  move to the server thread and wait for it, so `PaymentAttemptEvent` and the old deposit and
  withdraw events fire there for every payment. Before, `PaymentAttemptEvent` was skipped for them
  and the old events fired on the calling thread. If the server thread does not take such a payment
  within 10 seconds (frozen or stopping), it is refused with nothing changed, and it can't run later.
  A mod that makes the server thread wait for its own thread while that thread pays through Vault
  now gets that payment refused after 10 seconds.
- New before-events, each cancellable with nothing changed:
  - `AccountOpeningEvent` before any account opens: at the first join, `/balance`, `/eco`, Vault,
    the old APIs, and when a payment opens a missing account (then cancelling refuses the payment).
    A player refused at the first join is asked about again at the next join.
  - `/bank undo` fires `PaymentAttemptEvent` (reason `neoessentials:reversal`, `reverses()` set).
  - `AuctionEvent.Cancelling` before a seller takes a listing back.
  - `SellEvent.Pre` before `/sell` takes the items, and `SellEvent.Post` after it was paid. Both
    carry copies of the items and the price.
- Deliberately left without a before-event, because there is nothing a mod could safely stop:
  - refunds NeoEssentials makes (see above): stopping one leaves a player charged for nothing;
  - the one-time imports of old data: they bring over what players already had;
  - other servers' transactions on a shared database: they were checked on the server that made them;
  - an auction lot running out: it is time-based, and stopping it would leave a lot on sale past its end;
  - taking an item out of the auction collection box: it is the player's own item, and no money moves;
  - settling an auction sale from the ledger after a crash: the buyer has already paid.
- New: `registerShopEconomy` in `RegisterEconomyExtensionsEvent`, with `ShopEconomy` in the API jar,
  lets another mod's money pay for sign and NPC shop trades. It wins over the Vault economy and the
  old `ShopEconomyRegistry`, which keeps working and is deprecated for mods. Before, the only way was
  that internal single slot, which NeoEssentials refills with its Vault bridge at every start.
- Accounts opened for a payment (`openMissingAccounts`, `PaymentRequest.give`) are opened by the
  bank only if the payment then goes through. A player's holding in a currency other than the main
  one opens at their first payment in it, with that currency's starting balance.
- An auction sale whose saving failed after the payment is reported to other mods once, when it is
  settled from the ledger, instead of at once and again at settling.
- A bad or repeated id in `RegisterEconomyExtensionsEvent` is logged and left out instead of
  throwing, so it can't keep other mods' registrations from running.
- New translation keys for trades cancelled by another mod: `commands.neoessentials.shop.trade_cancelled`,
  `commands.neoessentials.ah.cancelled_by_mod`, `commands.neoessentials.crate.open_cancelled`.

### Languages

New translation keys are only in `en_us.json`. Other languages show the English text for them.
Some shop texts now say "storage block" instead of "chest" (`chest_protected`, `chest_taken`,
`sell_fail_space`, `no_linked_chest`, `info_chest`). A server with its own copy of a language file
in `neoessentials/languages` keeps its old wording for those until the owner updates the copy.

## Minecraft 26.1.x

This branch carries the same rewrite as 1.21.x. Commands, permissions, messages, files and
behaviour are the same. Where Minecraft 26.1.2 or NeoForge 26.1.2.76 changed an API, the code was
adapted the way the rest of 26.1.x already is (the `util/*Compat` helpers). The differences that
the platform forced:

- Items in other mods' storage: NeoForge 26.1 replaced the item handler (`IItemHandler`,
  `Capabilities.ItemHandler.BLOCK`) with the transfer API (`ResourceHandler<ItemResource>`,
  `Capabilities.Item.BLOCK`). The shop guard (`ShopChestGuard`) now answers with a
  `ResourceHandler`: the same stock-only view, items of the shop's own kind go in, nothing comes
  out, linked sides get the real handler. The shop's own trades (`ShopStorage`) read the storage
  through NeoForge's `IItemHandler.of` bridge, so the moves are unchanged.
- Hoppers: on 26.1 a vanilla hopper looks for the block's vanilla container first and asks for
  the item handler only when there is none (1.21.1 asks for the item handler first).
  `HopperContainerGuard` hides the vanilla container of a shop's storage, so the hopper then asks
  for the item handler and gets the guard. The result is the same as on 1.21.x. Checked live: a
  hopper under a shop chest took nothing, a hopper above it put in the shop's item and kept the
  dirt.
- Copper golems (new in 26.1) carry items from copper chests to chests. They move items straight
  in and out of the vanilla container, past both the hopper look-up and the item handler, so a
  shop stocked from a copper chest could be emptied by anyone's golem. `CopperGolemTargetGuard`
  makes a protected shop's storage no target for a golem, to take from or to put into, and
  `CopperGolemTransportGuard` makes a golem drop a target that became a shop's storage after it
  picked it. Copper chests still work as shop storage. With
  `shop.protectChestsFromAutomation` set to false, golems reach shops like any other chest.
  Checked live on 2026-12-24: a golem carried all 32 dirt from a plain copper chest to a chest and
  left the 128 cobblestone in a shop's copper chest next to it, and a hopper under that shop took
  nothing.
- A break that a handler cancels on the server sends the client only the block on 26.1, not its
  block entity, so a refused shop sign could come back blank for that player. `SignEvents` sends
  the refused block and the shop's sign and storage block back with their block entity data.
  Checked live: a player sneak-breaking someone else's shop sign got the sign back with its text.
- Breaking blocks: `BlockEvent.BreakEvent` is `BreakBlockEvent` on 26.1. Same meaning; it now
  also fires on the client, and the shop handlers only act on the server.
- Smaller renames with no change in behaviour: `ResourceLocation` is `Identifier`, click types
  are `ContainerInput`, OP level checks go through `PermissionLevelCompat`, the profile cache is
  `nameToIdCache()`, the hotbar notice uses `sendOverlayMessage`, a sign's contents are put back
  with `TagValueInput`, and the direction from a storage block to its sign uses
  `Direction.getApproximateNearest` (the same calculation as 1.21.1's `getNearest`).
- The example add-on in `examples/neoessentials-example-addon` targets Minecraft 26.1.2, NeoForge
  26.1.2.76 and Java 25 on this branch.
- The `clientOwner` run uses its own folder, `run-26.1-clientOwner`, like the other 26.1 runs.

## Not tested

- MySQL was tested on 2026-12-20 with a throwaway MySQL 8.4 database (task list, Parts A5 and A6).
  The 29 MySQL unit tests ran and passed (`MySqlLedgerTest`, `MySqlLotStoreTest`,
  `MySqlDataStoreTest`; they skip unless `NE_BANK_TEST_MYSQL_URL`, `NE_AUCTION_TEST_MYSQL_URL` and
  `NE_STORE_TEST_MYSQL_URL` are set). The import into MySQL, the database stopping while the server
  runs, two servers sharing the database, and a payment whose commit answer was lost (through a
  fault proxy, task list B5) were run live. Still not tested on MySQL:
  - two servers claiming the crate keys in the same instant in a running game. In the live run the
    second server got there 17 seconds later and skipped them; the same-instant race is unit tested
    on the real database;
  - MariaDB, and a database on another machine.
- Importing real balances, worth prices and pay toggles. The dev copy in `run/` had none
  (`economy_balances` was empty). On 2026-12-20 the import ran on seeded old data instead (7
  balances with decimals, 5 prices, 3 pay toggles) and every balance matched the report; a corrupt
  balances file and a corrupt worth file both kept that part off as planned. On 2026-12-22 the
  merged pull request branch ran the import again on a copy of the dev server's data with seeded old
  balances, worth prices, pay toggles and auction listings: every balance, shop, lot and crate key
  came over, the old files were unchanged byte for byte, and no imported account was closed as
  inactive. Real data from the live server has still never been imported. Before merging, run the
  import once on a copy of the live server's data and compare balances with the import report.
- Saving a chest's chunk after a trade on Minecraft versions other than 1.21.1.
- Settling a reserved auction lot after a real crash between reserving and paying (unit tests only).
- Modded items in shops, auctions and crates; shift-click, drag and number keys in the menus with a
  real client.
- A trade at a shop on a modded storage block. Test bots can't join with Sophisticated Storage
  installed, so the hopper guard, the switch, the open and explosion protections and the sign
  messages were tested live, and trades on modded storage are unit tested only (task list, B1).
  Sophisticated Storage double chests could not be made with commands and are not tested.
- The owner window, linked blocks and the sign kept on a block swap ran live with Mineflayer bots
  and RCON on 2026-12-22 (39 checks, notes in `build/owner-check/notes.md` of
  the `NeoEssentials-Rewrite-owner` worktree), and the swap and link again with Sophisticated Storage installed,
  over RCON only. Not tested: Sophisticated Storage's real tier upgrade item (needs a real client,
  task list B1), a linked pipe of another mod (only vanilla hoppers were linked), the "open
  storage" button on a Sophisticated block, and the owner window with a real client (the bots
  clicked it with the vanilla protocol).
- The economy API events in a running game: they are unit tested on a separate event bus, not with
  real players, shops, lots or crates. Only the payment events have run in game (task list,
  Part A14). The new hooks (`AccountOpeningEvent`, the `/bank undo` check, `AuctionEvent.Cancelling`,
  `SellEvent`) and payments from other threads waiting for the server thread are unit tested only;
  `SellEvent` and `AuctionEvent.Cancelling` are wired in game code that has no unit test.
- A shop economy registered by a real mod (`registerShopEconomy`): the choice of economy and its
  failure handling are unit tested, a real trade is not.
- The dashboard's economy and shop changes from the built-in page and the external Laravel app. The
  request handling is unit tested.

## Left before merge

- The pull request from `feat/economy-rewrite-1.21.x` into `1.21.x` is a draft until the hand checks
  pass.
- It is built for 1.21.x only. The ports to 26.1.x, 26.2.x and 26.3.x follow as separate pull
  requests once 1.21.x is merged and settled, one branch at a time, with the same task list.
- The changelog entries are in the pull request. The 26.x ports add theirs to the CurseForge and
  Modrinth files of each branch.
- The open items in Part B of [economy-rewrite-task-list.md](economy-rewrite-task-list.md),
  including the import on a copy of the live server's real data and an old crate key item made by
  the old build.
