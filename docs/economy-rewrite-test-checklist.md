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

### Known issues (already found, not fixed yet)

- **Stopping the server can hang while players are online.** Quit your client and close the BOTS
  window (Ctrl+C) first, then type `stop`.
- If the economy is ever off, its message says `config.json` where it means `main.json`.
- A crate "won" chat line lists only the money, not reward parts added by other mods.

## 1. First start and import of your real data

The server was started for the first time with a copy of your dev server's data.

- [ ] The server reached "Done" with no red ERROR lines about economy, bank, shop, auction or crates.
- [ ] `config/neoessentials/bank.json` exists, and its symbol, names, starting balance, maximum,
      tax, pay limit and pay toggle default match your old `economy.json`.
- [ ] `run/neoessentials/bank/records/imports/` has an import report you can read.
- [ ] Your 3 old sign shops still work: the two Admin Shop netherite swords at (-1,153,5) and
      (1,153,4), and TesterPlayer's diamond shop at (-1,154,7). The signs look right.
- [ ] Your old NPC shop "RTP" is still there and opens.
- [ ] `/crate keys` shows your old keys: 3 vote and 1 common.
- [ ] `/eco history MrWhiteFlamesYT` (or `/bank statement MrWhiteFlamesYT`) shows your old history
      ("Admin gave you ...") marked as old history.
- [ ] Restart the server (see Known issues). The second start imports nothing again and balances
      are the same.

## 2. Balances, /pay and /paytoggle

- [ ] `/balance` shows your balance with the right symbol. `/balance TestBuyer` shows a bot's balance.
- [ ] `/pay TestBuyer 10` works. Both balances change by the right amount. With tax set in
      `bank.json`, the tax part goes to the tax account (`/bank statement` shows it).
- [ ] `/pay` more than you have is refused, and nothing changes.
- [ ] `/pay` more than the pay limit is refused.
- [ ] `/pay 0`, `/pay -5` and `/pay 1.234` are refused.
- [ ] Paying yourself is refused.
- [ ] Bot pays you: `say.py TestBuyer "/pay MrWhiteFlamesYT 25"`. You get it and a message.
- [ ] `say.py TestFriend "/paytoggle"`, then `/pay TestFriend 5` is refused. Toggle back and it works.
- [ ] `/baltop` first says it is building, then shows the list. Ops and admins are hidden from it.
- [ ] `/eco give TestSeller 100`, `/eco take TestSeller 50`, `/eco set TestSeller 500` all work.
- [ ] `/eco take` more than they have is refused.
- [ ] `/money` and `/bal` show your own balance like `/balance`. `/p TestBuyer 1` works like `/pay`.

## 3. Bank records and undo

- [ ] `/bank tx <number>` shows a transaction (numbers are in the chat messages and records).
- [ ] `/bank statement TestBuyer` lists their transactions, newest first.
- [ ] `/bank undo <number>` on a /pay gives the money back once. A second undo says already reversed.
- [ ] Undo of a payment whose money was already spent is refused.
- [ ] Open `run/neoessentials/bank/records/` in Notepad: the files are readable, times and amounts
      are right, and each line shows the balance before and after.

## 4. Selling and item prices

- [ ] `/worth` on an item in your hand shows its price (or says it has none).
- [ ] `/setworth` changes a price, and `/worth` shows the new one.
- [ ] `/sell hand` sells and pays the right amount. The items are gone.
- [ ] `/sell all` sells everything that has a price and leaves the rest.
- [ ] Selling while you are near the maximum balance is refused and you keep the items.

## 5. Sign and chest shops

- [ ] Buy from an Admin Shop sign (right-click). One click buys exactly once, even when you click fast.
- [ ] Sell to an Admin Shop sign (left-click) with the item in your inventory.
- [ ] Make your own shop: a chest with items, a sign on it with line 1 blank, line 2 `1`, line 3
      `B 10:S 5`, line 4 `?`, then right-click it with the item. The sign is set up neatly.
- [ ] A bot buys from your shop: `say.py TestBuyer "use X Y Z"` with the sign's position. The
      chest loses the items, the bot pays you.
- [ ] A bot sells to your shop with `hit X Y Z` (give it the item first with `/give TestBuyer ...`).
- [ ] Buying when the chest is empty is refused. Buying with a full inventory is refused.
- [ ] A bot can't open your shop chest or break your sign.
- [ ] An explosion (TNT) next to a shop leaves the shop standing.
- [ ] Breaking your own shop sign removes the shop.
- [ ] `/chestshop list` and `/chestshop info` work. `/chestshop export` then `/chestshop import` work.
- [ ] Shop holograms (if enabled) show and update after trades.
- [ ] `run/neoessentials/shops/records/trades/` shows each trade with its bank transaction number.

## 6. NPC shops

- [ ] `/npcshop list` shows RTP. Right-click the NPC: the menu opens.
- [ ] Buy and sell through the NPC menu. Money and items are right.
- [ ] Walk more than 12 blocks away with the menu open: it closes.
- [ ] `/npcshop create` makes a new NPC shop; `/npcshop delete` removes it.

## 7. Auction house

- [ ] `/ah` opens the auction house.
- [ ] List an item in your hand (`/ah sell <price>`). It shows in `/ah`.
- [ ] A bot buys it: `say.py TestBuyer "/ah"`, then `click <slot>` (and the confirm slot if asked).
      You get paid, the bot gets the item once.
- [ ] Buy a bot's listing: give a bot an item, `say.py TestSeller "/ah sell 50"` while it holds it,
      then buy it in `/ah`. Double-clicking charges once.
- [ ] Cancel one of your listings: the item goes to `/ah expired`. Collect it from there.
- [ ] An enchanted, renamed or damaged item keeps all of that through listing and buying.
- [ ] Buying with no money is refused, and the listing stays.

## 8. Crates

- [ ] `/crate list` shows your crates. `/crate preview <crate>` shows the rewards.
- [ ] Open a crate with one of your old keys (`/crate open vote` or right-click a crate block).
      One key is used, the reward arrives.
- [ ] Close the opening screen early: you still get the reward, once.
- [ ] `/crate key give TestBuyer vote 1` gives a key. `/crate keys TestBuyer` shows it.
- [ ] `/crate key take TestBuyer vote 5` takes what they have and says how many.
- [ ] A crate with a money reward pays it through the bank (it shows in the records).
- [ ] `run/neoessentials/crates/journal/` lists keys given, used and rewards handed over.

## 9. Restart and crash safety

- [ ] Do some payments and a shop trade, then restart normally. Balances, shops, listings and keys
      are all still right.
- [ ] Crash test: do a `/sell` and a shop buy, then close the SERVER window with the X (a hard
      kill). Start it again with `testing\\start-server.bat`. Your items and money match: nothing doubled,
      nothing lost.
- [ ] After the restart, `run/neoessentials/bank/records/` has no gaps and no repeated lines.

## 10. Reload and settings

- [ ] Change `startingBalance` or `taxPercent` in `bank.json`, run `/neoe reload`, and the new value
      is used.
- [ ] Break `bank.json` (delete a comma), `/neoe reload`: the server says plainly what is wrong.
      Fix it and reload again.

## 11. Vault and the dashboard

- [ ] `/vault info` shows NeoEssentials as the economy.
- [ ] Dashboard: `/dashboard start`, open `http://127.0.0.1:25690`, log in, and check the economy
      page shows balances and lets you give or take money.
- [ ] The external Laravel dashboard (if you connect it) still reads balances and shops.

## 12. Developer API (optional)

These need the example add-on. Build it with `gradlew publishApiPublicationToMavenLocal`, then
`gradlew build` in `examples/neoessentials-example-addon`, and copy its jar from `build/libs` into
`run/mods` (make the folder). Then restart the server.

- [ ] The log says the example add-on found the economy API.
- [ ] `/examplepay <payer> <payee> <amount> <note>` pays, and the records file it under `reasons/mod-neoessentials_example/`.
- [ ] A payment with the note `blocked-by-example` is refused by the add-on.
- [ ] Read `docs/developers/README.md`: is it clear enough for another developer?

## 13. MySQL (optional, needs a database)

- [ ] Set `storage.type` to `mysql` in `config/neoessentials/main.json` with a test database, start
      the server: the import runs into MySQL and balances match.
- [ ] Stop the database while the server runs, try `/pay`: it is refused with a clear message, and
      nothing is lost when the database comes back.

## Done

- [ ] Everything above is ticked or has a note. Send the notes back and they will be fixed.
