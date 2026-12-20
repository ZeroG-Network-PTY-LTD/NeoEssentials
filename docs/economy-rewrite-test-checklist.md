# Economy rewrite: test checklist

Tick each box as you go (`[ ]` to `[x]`). Write what went wrong under any item that fails, so it can
be fixed. Everything here runs on the `experimental/economy-rewrite` build. Your live server and its
data are not touched.

## What is already running

| Window | What it is |
| --- | --- |
| **NeoEssentials test SERVER** | The test server (`run/`, port 25667). Type server console commands here. |
| **NeoEssentials test BOTS** | Three bots online: `TestBuyer`, `TestSeller`, `TestFriend`. Shows what the server tells them. |
| **NeoEssentials test CLIENT** | Your game, joined as `MrWhiteFlamesYT` (op). |

If something isn't running, double-click the start file in
`D:\ADrive_minecraft\Minecraft Mod Development\NeoEssentials-Rewrite\testing\`:

- `start-server.bat`: the server. Wait for "Done" before the next two.
- `start-bots.bat`: the three bots.
- `start-client.bat`: your game, joins `localhost:25667` as MrWhiteFlamesYT by itself.

### Making a bot do something

From the same folder, in any terminal:

```
python testing/bots/say.py TestBuyer "/pay MrWhiteFlamesYT 25"
python testing/bots/say.py TestBuyer "use X Y Z"      (right-click a block: buy from a shop sign, open a crate)
python testing/bots/say.py TestBuyer "hit X Y Z"      (left-click a block: sell to a shop sign)
python testing/bots/say.py TestBuyer "click 10"       (click slot 10 in the menu the bot has open)
python testing/bots/say.py TestBuyer "close"          (close that menu)
```

What the bot sees is in the BOTS window and in `testing/bots/logs/<name>.log`. Chat shows there as
raw text with some odd characters; the words are readable. Press F3 in game to
read a block's X Y Z (look at it, "Targeted Block").

### Where to look

- Readable records: `run/neoessentials/bank/records/` (see the last section).
- Import reports: `run/neoessentials/bank/records/imports/`, `run/neoessentials/crates/imports/`,
  shop and auction `imports/` folders.
- Server log: `run/logs/latest.log`.
- Owner notes with every deliberate difference: `docs/economy-rewrite.md`.

### Known issues

None open. Fixed on 2026-12-20 and checked on the test server:

- Stopping the server while players are online no longer hangs (stopped in 4 seconds with the 3
  bots online). You can type `stop` without quitting first.
- Messages that name a config file now say the right one: `main.json` (modules, economy, storage)
  or `items.json` (shop).
- The crate "won" line lists every part: item with its count, money, and parts added by other
  mods, joined with " + ". Command rewards stay hidden, as they can name ranks.
- Chat shows money like the records do, `$1,234.50`; `/worth` and `/setworth` show `$72.50`, and
  keep extra decimals only when the price has them (`$0.125`).
- `/bank statement tax` and `/bank statement server` show the server's own accounts.
- `/crate key take` says when the player has no keys, or had fewer than asked.

## 1. First start and import of your real data

The server was started for the first time with a copy of your dev server's data.

- [x] The server reached "Done" with no red ERROR lines about economy, bank, shop, auction or crates.
      > Checked by Claude: no ERROR lines at all in latest.log.
- [x] `config/neoessentials/bank.json` exists, and its symbol, names, starting balance, maximum,
      tax, pay limit and pay toggle default match your old `economy.json`.
      > Checked by Claude: all values match economy.json (startingBalance was not in it, so the old default 100 was used).
- [x] `run/neoessentials/bank/records/imports/` has an import report you can read.
      > Checked by Claude: reports for balances, history, prices, pay toggles, last activity, plus shop, auction and crate reports.
- [x] Your 3 old sign shops still work: the two Admin Shop netherite swords at (-1,153,5) and
      (1,153,4), and TesterPlayer's diamond shop at (-1,154,7). The signs look right.
      > Checked by Claude: you bought from all 3; a bot bought and sold too. "The signs look right" is yours to judge.
- [x] Your old NPC shop "RTP" is still there and opens.
      > Checked by you: you removed and remade RTP; right-click did not open it (armor stand click event), fixed 2026-12-20, then opened.
- [x] `/crate keys` shows your old keys: 3 vote and 1 common.
      > Checked by Claude: Vote 3, Common 1.
- [x] `/eco history MrWhiteFlamesYT` (or `/bank statement MrWhiteFlamesYT`) shows your old history
      ("Admin gave you ...") marked as old history.
      > Checked by Claude: shows the new transactions, then "Older history, from before the bank".
- [x] Restart the server (see Known issues). The second start imports nothing again and balances
      are the same.
      > Checked by Claude: restarted 2026-12-20, no new import reports, TestBuyer still $20,052.00.

## 2. Balances, /pay and /paytoggle

- [x] `/balance` shows your balance with the right symbol. `/balance TestBuyer` shows a bot's balance.
      > Checked by Claude: works from the console. As a guest, a bot gets "unknown argument" for `/balance TestSeller` (no permission to see others). Amounts showed as `100.00$` in chat: fixed, now `$100.00` everywhere.
- [x] `/pay TestBuyer 10` works. Both balances change by the right amount. With tax set in
      `bank.json`, the tax part goes to the tax account (`/bank statement` shows it).
      > Checked by Claude: with 2.5% tax set, 100 paid gave 97.50 and 2.50 to the tax account (tx #16). `/bank statement tax` now works too (fixed).
- [x] `/pay` more than you have is refused, and nothing changes.
      > Checked by Claude: "You do not have enough money".
- [x] `/pay` more than the pay limit is refused.
      > Checked by Claude: "exceeds the maximum transfer limit of 10000.00$".
- [x] `/pay 0`, `/pay -5` and `/pay 1.234` are refused.
      > Checked by Claude: 0 and -5 are rejected by the command itself, 1.234 says at most 2 decimals.
- [x] Paying yourself is refused.
- [x] Bot pays you: `say.py TestBuyer "/pay MrWhiteFlamesYT 25"`. You get it and a message.
      > Checked by Claude: TestBuyer paid you $25 at the time of checking; check the message reached you.
- [x] `say.py TestFriend "/paytoggle"`, then `/pay TestFriend 5` is refused. Toggle back and it works.
- [x] `/baltop` first says it is building, then shows the list. Ops and admins are hidden from it.
      > Checked by Claude: ops are hidden (you are not in the list).
- [x] `/eco give TestSeller 100`, `/eco take TestSeller 50`, `/eco set TestSeller 500` all work.
- [x] `/eco take` more than they have is refused.
- [x] `/money` and `/bal` show your own balance like `/balance`. `/p TestBuyer 1` works like `/pay`.

## 3. Bank records and undo

- [x] `/bank tx <number>` shows a transaction (numbers are in the chat messages and records).
- [x] `/bank statement TestBuyer` lists their transactions, newest first.
- [x] `/bank undo <number>` on a /pay gives the money back once. A second undo says already reversed.
      > Checked by Claude: undo of #15 worked; second undo says already reversed; #99999 says no such transaction.
- [x] Undo of a payment whose money was already spent is refused.
      > Checked by Claude: "insufficient funds (TestSeller)".
- [ ] Open `run/neoessentials/bank/records/` in Notepad: the files are readable, times and amounts
      are right, and each line shows the balance before and after.

## 4. Selling and item prices

- [x] `/worth` on an item in your hand shows its price (or says it has none).
      > Checked by Claude: `/worth` showed `$72.5`: fixed, now `$72.50`.
- [x] `/setworth` changes a price, and `/worth` shows the new one.
- [x] `/sell hand` sells and pays the right amount. The items are gone.
- [x] `/sell all` sells everything that has a price and leaves the rest.
      > Checked by Claude: sold the shards, left the dirt.
- [x] Selling while you are near the maximum balance is refused and you keep the items.
      > Checked by Claude: refused, all 10 shards kept.

## 5. Sign and chest shops

- [x] Buy from an Admin Shop sign (right-click). One click buys exactly once, even when you click fast.
      > Checked by Claude: bot bought; two clicks in the same instant bought once (one transaction, chest down 16).
- [x] Sell to an Admin Shop sign (left-click) with the item in your inventory.
      > Checked by you: you sold a netherite sword, paid $5 (#46).
- [x] Make your own shop: a chest with items, a sign on it with line 1 blank, line 2 `1`, line 3
      `B 10:S 5`, line 4 `?`, then right-click it with the item. The sign is set up neatly.
      > Checked by you: you made one (amethyst shard, B 10:S 5).
- [x] A bot buys from your shop: `say.py TestBuyer "use X Y Z"` with the sign's position. The
      chest loses the items, the bot pays you.
      > Checked by Claude: tested on TesterPlayer's shop: chest down 16, money to the owner.
- [x] A bot sells to your shop with `hit X Y Z` (give it the item first with `/give TestBuyer ...`).
      > Checked by Claude: tested on TesterPlayer's shop: chest up 16, owner paid the bot.
- [x] Buying when the chest is empty is refused. Buying with a full inventory is refused.
      > Checked by Claude: "not enough stock" and "Your inventory is full"; the chest was restored after.
- [x] A bot can't open your shop chest or break your sign.
      > Checked by Claude: "This chest stocks someone else's shop". You checked breaking it from your second account.
- [x] An explosion (TNT) next to a shop leaves the shop standing.
      > Checked by you: you tested it.
- [x] Breaking your own shop sign removes the shop.
      > Checked by you: removed at 08:06:42, in the shop change log.
- [x] `/chestshop list` and `/chestshop info` work. `/chestshop export` works.
      > Checked by Claude: list and export (3 shops to shop_prices.csv) work.
- [ ] `/chestshop import` reads the exported file back: change one price in `shop_prices.csv`,
      import it, and the shop shows the new price. Not run yet.
- [x] Shop holograms (if enabled) show and update after trades.
      > Checked by you: you checked them.
- [x] `run/neoessentials/shops/records/trades/` shows each trade with its bank transaction number.

## 6. NPC shops

- [x] `/npcshop list` shows RTP. Right-click the NPC: the menu opens.
      > Checked by you: works after the click fix.
- [x] Buy and sell through the NPC menu. Money and items are right.
      > Checked by you: bought a boat for $10 (#36), sold it for $5 (#37).
- [x] Walk more than 12 blocks away with the menu open: it closes.
      > Checked by you: you checked it.
- [x] `/npcshop create` makes a new NPC shop; `/npcshop delete` removes it.
      > Checked by you: you created and removed shops.
      > Command items: a plain `rtp` run as the console charged and did nothing; fixed 2026-12-20
      > (runs for the buyer, refunds if no command works). You confirmed the RTP grass block works,
      > and the "Random teleport" compass (`rtp menu {player}`) opens the biome menu.

## 7. Auction house

- [x] `/ah` opens the auction house.
- [x] List an item in your hand (`/ah sell <price>`). It shows in `/ah`.
- [x] A bot buys it: `say.py TestBuyer "/ah"`, then `click <slot>` (and the confirm slot if asked).
      You get paid, the bot gets the item once.
      > Checked by Claude: tested bot to bot: seller paid $50, buyer got the item once (tx #30).
- [x] Buy a bot's listing: give a bot an item, `say.py TestSeller "/ah sell 50"` while it holds it,
      then buy it in `/ah`. Double-clicking charges once.
      > Checked by you: tested between your two accounts: Mace for $150 each way (#47, #48), charged once each. You asked for a sign of money going up or down: added a line above the hotbar for every balance change.
- [x] Cancel one of your listings with room in your inventory: the item comes straight back.
      > Checked by Claude: cancel handed the items straight back to the inventory (there was room), not to the box.
- [ ] Cancel a listing with a full inventory: the item goes to `/ah expired`. Collect it from
      there once you have room. The collection box path has not been used yet.
- [x] An enchanted, renamed or damaged item keeps all of that through listing and buying.
      > Checked by Claude: "Test Blade", sharpness 3, damage 100 all kept.
- [x] Buying with no money is refused, and the listing stays.
      > Checked by Claude: "Not enough money".

## 8. Crates

- [x] `/crate list` shows your crates. `/crate preview <crate>` shows the rewards.
      > Checked by Claude: list shows vote and common. You checked the preview menu: works.
- [x] Open a crate with a virtual key (`/crate open vote` or right-click a crate block).
      One key is used, the reward arrives.
      > Checked by Claude: tested with a bot's virtual key: key used, 5 gold ingots given.
- [ ] Open a crate with an old key item made by the old version (imported, not given by the new
      code). One key is used and the reward arrives. Not tested yet.
- [x] Close the opening screen early: you still get the reward, once.
      > Checked by Claude: reward given once.
- [x] `/crate key give TestBuyer vote 1` gives a key. `/crate keys TestBuyer` shows it.
- [x] `/crate key take TestBuyer vote 5` takes what they have and says how many.
      > Checked by Claude: with 0 keys it said "Took 0x": fixed, it now says they have none.
- [ ] A crate with a money reward pays it through the bank (it shows in the records).
- [x] `run/neoessentials/crates/journal/` lists keys given, used and rewards handed over.
      > Checked by Claude: open, deliver and given lines for each opening.

## 9. Restart and crash safety

- [x] Do some payments and a shop trade, then restart normally. Balances, shops, listings and keys
      are all still right.
      > Checked by Claude: 2026-12-20, stopped in 6s with bots online; every balance, last transaction #54, shops, the open auction listing #5 and crate keys came back the same.
- [x] Crash test: do a `/sell` and a shop buy, then close the SERVER window with the X (a hard
      kill). Start it again with `testing\start-server.bat`. Your items and money match: nothing doubled,
      nothing lost.
      > Checked by Claude: two hard kills right after a /sell (#55) and an Admin Shop buy (#56). After each restart the seller had no shards and the money, the buyer had the sword and paid once. Nothing doubled or lost, no errors on start.
- [x] After the restart, `run/neoessentials/bank/records/` has no gaps and no repeated lines.
      > Checked by Claude: transactions #1 to #57, no gaps, no repeats, in order; no repeats in any account file; crate journal #1 to #13 without gaps.

## 10. Reload and settings

- [x] Change `startingBalance` or `taxPercent` in `bank.json`, run `/neoe reload`, and the new value
      is used.
      > Checked by Claude: taxPercent 2.5 took effect after reload, and was set back to 0.
- [x] Break `bank.json` (delete a comma), `/neoe reload`: the server says plainly what is wrong.
      Fix it and reload again.
      > Checked by Claude: old settings stay in use, the error names the file and line.

## 11. Vault and the dashboard

- [x] `/vault info` shows NeoEssentials as the economy.
- [ ] Dashboard: `/dashboard start`, open `http://127.0.0.1:25690`, log in, and check the economy
      page shows balances and lets you give or take money.
      > Login redone and tested 2026-12-20 (see docs/dashboard-login.md): `/dashboard` link,
      > website login confirmed in game, Deny, and password login all work. Economy page still to check.
- [ ] The external Laravel dashboard (if you connect it) still reads balances. It reads no shop
      data, so there is nothing to check for shops.

## 12. Developer API (optional)

These need the example add-on. Build it with `gradlew publishApiPublicationToMavenLocal`, then
`gradlew build` in `examples/neoessentials-example-addon`, and copy its jar from `build/libs` into
`run/mods` (make the folder). Then restart the server.

- [x] The log says the example add-on found the economy API.
      > Checked by Claude: "NeoEssentials economy API 1.0.0 found (compiled against 1.0.0)".
- [x] `/examplepay <payer> <payee> <amount> <note>` pays, and the records file it under `reasons/mod-neoessentials_example/`.
      > Checked by Claude: #57 paid, filed in reasons/mod-neoessentials_example/.
- [x] A payment with the note `blocked-by-example` is refused by the add-on.
      > Checked by Claude: "Refused (CANCELLED): The example add-on blocks payments marked blocked-by-example."
- [ ] Read `docs/developers/README.md`: is it clear enough for another developer?

## 13. MySQL (optional, needs a database)

- [ ] Set `storage.type` to `mysql` in `config/neoessentials/main.json` with a test database, start
      the server: the import runs into MySQL and balances match.
- [ ] Stop the database while the server runs, try `/pay`: it is refused with a clear message, and
      nothing is lost when the database comes back.
- [ ] Stop the database while the server runs, then `/sell hand`. If the bank says the payment is
      not confirmed, the items stay taken, and `bank/records/admin/` has an `UNCONFIRMED /sell #...`
      line with the items. When the database is back, the admin log says whether that number was
      saved. If it was not, give the items back by hand.

## 14. Money paths changed on 2026-12-20

The unit tests cover the money side of these. What is left needs the game.

- [ ] Hopper guard: put a hopper under the chest of a player shop with items in it. The hopper takes
      nothing. A hopper pointing into the chest puts nothing in. You can still open the chest, and a
      bot can still buy from the sign.
- [ ] A hopper minecart under the shop chest, and a dropper facing into it, move nothing either.
- [ ] If a chest mod is installed: a shop on one of its chests is guarded too, if that chest is
      built on the vanilla chest block. A chest that is not built on it is not guarded.
- [ ] Set `"protectChestsFromAutomation": false` in the `shop` section of the config, run
      `/neoe reload` and `/chestshop reload`: now the hopper drains the chest. Set it back to `true`
      the same way and it stops.
- [ ] Kit cost with decimals: set the `kit` cost to `2.50` in the config and claim a kit. You pay
      exactly $2.50. With less money, the message says `$2.50`.
- [ ] `/createkit` with a bad name (such as `bad-name`) and a cost set charges nothing.
- [ ] Crate money that is too small: give a test crate reward `"money": 0.001` and open it. The player
      is told it was too small, and nothing shows in `reasons/crate/`.
- [ ] Dashboard give to a player who has no account yet (use their UUID if the name is unknown), with
      an amount above the maximum balance: refused, and `/bank statement` shows no account was opened.
- [ ] Optional: a refund in the records. Make a command shop whose only command fails when it runs,
      and buy from it. The buyer gets the money back, and `/bank tx <number>` of the refund shows
      `shop.refund` and "undoes #...". This is hard to set up; skip it if no command fails that way.

## 15. Developer API hooks and the dashboard, changed on 2026-12-20

The unit tests cover the bank and request side of these. What is left needs the game, a client or
the dashboard. The example add-on (`examples/neoessentials-example-addon`) logs the new events, so
put its jar in `run/mods/` for the event items.

Can be done without you (a bot, RCON and the REST API with a key):

- [ ] Dashboard give with too many decimals: `POST /api/economy/<player>` with
      `{"action":"give","amount":0.005}` answers 400 "'amount' has more than 2 decimals", and nothing
      shows in `reasons/admin/`.
- [ ] Dashboard give of `12.5`: answers 200 with `newBalance` and a `transaction` number. `/bank tx
      <number>` shows `by dashboard:apikey:<label>` (or your login name), not just `dashboard`.
- [ ] Dashboard take of more than the player has: answers 400 "the player does not have enough money".
- [ ] Dashboard set to `0` and to the current balance: both answer 200; the second makes no transaction.
- [ ] Shop price change: `PUT /api/shops/price` with `{"signKey":"<key>","buyPrice":"30"}` answers 200
      with the new prices, and the sign shows them. An unknown `signKey` answers 404.
- [ ] Shop CSV import: export with `GET /api/shops/csv/export`, change one price, and send it back with
      `POST /api/shops/csv/import`. The answer counts one update, and `shops/records/changes/` names
      the dashboard login.
- [ ] `/bank undo <number>` with the example add-on: the log shows `[example] payment
      neoessentials:reversal undoes #<number>` before the undo.
- [ ] A bot that joins for the first time: the log shows `[example] opening an account for ...` once.
      A second join shows nothing.
- [ ] `/sell hand` as a bot with the example add-on: the log shows `[example] sold ...` with the items,
      the price and the transaction number.
- [ ] Vault from another thread: `/examplepay` is on the server thread, so this one needs a mod that
      pays through Vault from its own thread. If you have none, skip it; the unit tests cover it.

Needs you (a real client or your judgment):

- [ ] Auction cancel with the example add-on: list an item, then take it back in `/ah`. The log shows
      `[example] auction lot <id> is being taken back`, and the item comes back.
- [ ] The built-in dashboard's economy page: give, take and set from the page itself. Each shows the
      new balance with the currency's decimals, and a refused one shows the reason.
- [ ] The external Laravel dashboard: a balance change from there still works. It sends the amount as
      a number, which is read exactly; an amount typed with more than 2 decimals is now refused.
- [ ] Read `docs/developers/events.md` and `registries.md`: are the new events and shop economies clear?

## 16. Wiki, shipped config and language files, changed on 2026-12-20

The wiki pages for the economy were rewritten from the code: `docs/Wiki/EconomySystem.md`, and the
economy parts of `Storage.md`, `CommandsReference.md`, `TablistSystem.md`, `neoecrates.md` and
`PermissionSystem.md`. The shipped `commands.txt`, `permissions_nodes.txt` and `config.json` now
list `/bank` and its nodes, and `/pt` is only the powertool. 9 unused
`commands.neoessentials.transaction.*` keys were removed from the language files.

Can be done without you (a bot, RCON and a fresh config folder):

- [ ] Start once with an empty `config/neoessentials/`: the new `config.json` has `"bank": true` in
      `commands`, and the comment above `sellMultiplier` points at `bank.json` and the wiki, not at a
      Java file.
- [ ] Set `"bank": false`, restart: `/bank` is an unknown command and `/eco` still works. Set it back.
- [ ] `/pay` between two bots still shows its message, and the old `EconomyTransactionEvent` still
      gets its description (`commands.neoessentials.transaction.pay_description` is the one key kept).
- [ ] The log at start has no warning about a missing translation key for the economy.

Needs you (your judgment):

- [ ] Read `docs/Wiki/EconomySystem.md` once. Is it clear for a server owner? Anything missing?
- [ ] Read the economy part of `permissions_nodes.txt` and `commands.txt`. The moderator group
      example now lists `neoessentials.economy.bank.lookup` instead of `neoessentials.economy.admin`,
      which nothing checks. Is that what you want staff to have?
- [ ] Decide whether `/eco` should accept target selectors (`@p`) for command blocks and quest
      rewards. Neither the old nor the new code reads them today. The wiki says so.

## Done

- [ ] Everything above is ticked or has a note. Send the notes back and they will be fixed.
