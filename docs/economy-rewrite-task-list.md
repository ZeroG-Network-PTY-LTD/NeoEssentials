# Economy rewrite: final task list

Branch `experimental/economy-rewrite`, as of 2026-12-20 (commit `a84368c78` and this file), plus the
open items finished on branch `economy-open-items` the same evening (commits `c24d59d62`, `5754c9989`,
`19dcfcbb1` and this file), branch `economy-modded-storage` (merged on 2026-12-22), and the fixes
from your hand test of 2026-12-20.
This replaces the old test checklist. The old file now only points here.

The list has two parts:

- **Part A, checked by the agents.** A box is ticked only when it was really checked, with the
  evidence next to it. A box that was only partly checked stays open and says what is missing.
- **Part B, you must check by hand.** Every open box from Part A, plus the things only you can do.
  Each item has exact steps and what you should see.

Owner notes with every deliberate difference: `docs/economy-rewrite.md`.
Server-owner guide: `docs/Wiki/EconomySystem.md`.

## Where the evidence is

- Build log: `build/owner-check/build.log`. Test results: `build/test-results/test/`.
- Live test of 2026-12-20 on the test server with bots: `build/live-test/` (not committed).
  - `test2-crate.txt` to `test6-sell-pay.txt`: what was typed and what came back.
  - `run1-*`, `run2-*`: the corrupt-file runs. `run3-main-latest.log`, `run4-retest-latest.log`: server logs.
  - `records-after/`: the bank, shop and crate records of that run, copied before `run/` was restored.
- MySQL test of 2026-12-20 with a throwaway MySQL 8.4 database: `build/mysql-test/` (not committed).
  - `prepare.txt`: what was loaded into the database (old collections, seeded balances, prices, toggles).
  - `check1-import.txt`, `check1b-toggles-and-baseline.txt`: the import, `/balance`, `/worth`, SQL.
  - `check2a` to `check2d`: the database stopped while the server ran, before and after the fix.
  - `check3-two-servers.txt`: two servers on one database.
  - `run1-latest.log` to `run3-serverB-latest.log`: server logs. `records-after/`: bank records and
    crate journals of that run. `restore-check.txt`: `run/` was put back exactly.
- Open items of 2026-12-20, evening, with a second throwaway MySQL 8.4 database behind a fault
  proxy: `build/open-items/` in the `economy-open-items` worktree (not committed).
  - `before-fix.txt`: the old refusal times, from the MySQL run's server log.
  - `live-results.txt`: database stopped, `/pay`, `/msg` and `/sell` timed, then started again.
    Its phases 4 and 5 are not valid (see the note at its end) and were run again in
    `live-results-2.txt`: the unconfirmed `/sell`, and a lost answer that the bank found saved.
  - `proxy-log.txt`, `server-latest.log`, `admin-notices-2026-12.log`, `build-mysql.log`.
  - `item3-settings-live.txt`: an old `bank.json` gaining its missing setting at start.
- Modded storage for shops, 2026-12-22, branch `economy-modded-storage`: `build/storage-test/` in
  the `NeoEssentials-Rewrite-storage` worktree (not committed). `rcon-transcript.txt` has every
  command and answer (the session of 2026-12-22 starts at "SESSION 2026-12-22"; the lines before
  are the first agent's runs of 2026-12-20 and 2026-12-21). `server-console-sophisticated-run.log`
  is the server log of the run with Sophisticated Storage, `server-console.log` the bot run without
  it, `build.log` the full build.
- Your hand test of 2026-12-20, evening, with a few checks by the agents through bots:
  `build/owner-check/hand-check-results.md` (not committed). Marked "your hand test" below.
- Earlier test runs by you and the agents (2026-12-17 to 2026-12-20): the notes in the old
  checklist, kept below as "earlier run". Their records are in `run/neoessentials/bank/records/`.
- Commits: `591b66f71` (safe imports), `1496a96bf` (money paths), `031f746e9` (API and dashboard),
  `011f8742d` (docs and config), `fa9ccc25d` (review fixes), `48d14b018` (dashboard name lookup),
  `02c69e593`, `9a6246f54` and `a84368c78` (MySQL store fixes and its test).

## Build result

- [x] `gradle compileJava test` passes. 416 tests: 0 failed, 0 errors, 0 skipped.
      > On `experimental/economy-rewrite` after merging `economy-modded-storage` and the hand-test
      > fixes, 2026-12-22: `gradlew build` BUILD SUCCESSFUL, 461 tests, 0 failed, 0 errors,
      > 28 skipped (the MySQL tests, no test database set).
      > On branch `economy-modded-storage`, 2026-12-22: `gradlew build` BUILD SUCCESSFUL, 443 tests,
      > 0 failed, 0 errors, 28 skipped (the MySQL tests, no test database set).
      > Run on 2026-12-20 after the open items, with a throwaway database set: BUILD SUCCESSFUL,
      > EXIT 0 (`build/open-items/build-mysql.log`). The 29 MySQL tests (`MySqlLedgerTest` 9,
      > `MySqlLotStoreTest` 6, `MySqlDataStoreTest` 14) ran and passed. New: `BankOutageTest` 7,
      > `IgnoreListsTest` 5, `MuteBookTest` 5, `BackgroundLoadTest` 3, `SettingsFileTest` 9.
      > Earlier the same day, after the MySQL fixes: 387 tests, all passed. Without `NE_BANK_TEST_MYSQL_URL`, `NE_AUCTION_TEST_MYSQL_URL` and
      > `NE_STORE_TEST_MYSQL_URL` they are skipped.

---

# Part A: checked by the agents

## A1. Bank, balances and /pay

- [x] A payment happens completely or not at all; tax goes to the tax account.
      > `BankTest`; earlier run: 2.5% tax on 100 gave 97.50 and 2.50 to tax (tx #16).
- [x] `/pay` works and both balances change by the right amount.
      > Earlier run; live test 6: `/pay TestSeller 10.50` was #11.
- [x] `/pay` refuses: more than you have, above the pay limit, 0, negative, too many decimals, yourself.
      > Earlier run; live test 6: `/pay 0.005` refused by the command.
- [x] `/paytoggle` blocks and unblocks payments.
      > Earlier run; live test 1a: imported toggles refused and accepted as seeded.
- [x] `/balance`, `/money`, `/bal` and `/p` behave like the main commands.
      > Earlier run (section 2 of the old checklist).
- [x] `/baltop` says it is building, then lists; ops are hidden.
      > Earlier run.
- [x] Going above the maximum balance is refused, for any payment.
      > Live test 5: a shop buy that would push the owner over the maximum was refused as a whole;
      > `refused/2026-12-20.log` "why: above maximum (TestSeller)".
- [x] The balance-change line above the hotbar looks right to a player.
      > Your hand test: it works. Its on/off setting was missing from an old `bank.json`; old
      > files now gain it at start (`19dcfcbb1`).

## A2. Admin money commands

- [x] `/eco give`, `take`, `set` work; `take` of more than they have is refused.
      > Earlier run.
- [x] With the economy off, `/eco` says it is off and why.
      > Live test 1b: "the economy is disabled" with the import reason.
- [x] `/eco give` to a player with no account opens the account before paying.
      > Fixed on `feat/eco-decisions` (#139): `/eco give`, `take`, `set` and `reset` now open a
      > missing account inside the payment, like the other ways in, so a refused change opens
      > nothing (`EcoCommandTest`). See B8.

## A3. /bank, undo and refunds

- [x] `/bank tx`, `/bank statement`, `/bank undo` once; a second undo says already reversed.
      > Earlier run (#15); live test 6: `/bank undo 12` gave #13, a second undo was refused.
- [x] Undo of money already spent is refused.
      > Earlier run: "insufficient funds (TestSeller)".
- [x] `/bank undo` fires `PaymentAttemptEvent` with reason `neoessentials:reversal`, and a mod can stop it.
      > `BeforeHooksTest`. In game with the example add-on (your hand test): `/bank undo` logged
      > `payment neoessentials:reversal undoes #73` and `#75`.
- [x] Refunds undo the charge exactly, never twice, and no mod can stop them.
      > `BankRefundTest`, `RefundTest`; live test 5: command shop #19 `shop.command` $5.00, then
      > #20 `shop.refund` $5.00, player told "your money was paid back".
- [x] Kit costs charge exact decimals; NaN, infinite and huge prices are refused.
      > `FeesTest`. Your hand test: a kit cost of `2.50` took exactly $2.50, and `/createkit bad-name`
      > with a cost of 5 was refused and charged nothing.
- [x] `/listkits` charges before it checks the page number.
      > Fixed on `feat/eco-decisions` (#138): the page is checked first, then charged
      > (`ListKitsCommandTest`). See B8.

## A4. Text records

- [x] No gaps and no repeated lines, also after hard kills.
      > Earlier run: transactions #1 to #57, crate journal #1 to #13, no gaps or repeats.
- [x] Every transaction shows balances before and after.
      > `records-after/bank-records/transactions/2026-12-20.log` (24 lines), e.g. #19 and #20.
- [x] Long reasons keep the columns lined up (30 characters, full reason at the end).
      > `RecordsTest`.
- [x] The daily balance list shows player names next to the ids.
      > `records-after/bank-records/balances/2026-12-20.txt`: "WhiteyHyena ... $123,456.79".
- [x] Records retry after a write error; old history is written once.
      > `RecordsTest`.
- [x] Who acted is named, also for the dashboard.
      > `refused/2026-12-20.log`: "by dashboard:apikey:livetest".
- [ ] The files are easy to read in Notepad.
      > Numbers checked by agents; readability is your call. See B2.
- [ ] Other columns (from, to, by) can still run long with odd account names.
      > Known, left as is. Logs from before 2026-12-20 have an 18-character reason column. See B2.

## A5. Imports of old data

- [x] Balances: decimals kept to 2 places, a bad record is listed, totals match.
      > Live test 1a (seeded data): 7 players, 142234.949 became 142234.95 (rounding), `not-a-uuid`
      > listed as not brought over, every `/balance` matched the report.
- [x] Worth prices: brought over; a price of 0 is refused.
      > Live test 1a: 4 brought over, `minecraft:dirt` refused "price 0 is not above zero".
- [x] Pay toggles and last activity.
      > Live test 1a: 3 toggles, 6 last-activity records.
- [x] Old history ("Admin gave you ...") shows as old history.
      > Earlier run; `FirstImportTest`.
- [x] Sign shops and NPC shops.
      > Earlier run: 3 sign shops and NPC shop RTP work; `ShopImportTest`.
- [x] Auction listings and expired items.
      > Earlier run (import report); `OldListingsTest`, `LegacyImportTest`.
- [x] Crate keys (virtual), crate blocks and holograms.
      > Earlier run: Vote 3, Common 1; `CrateImportTest`.
- [ ] An old crate key item made by the old version opens a crate.
      > Not tested. Only virtual keys were used. See B1.
- [x] A second start imports nothing again.
      > Earlier run: no new reports after restart, balances the same.
- [x] Fail-closed, balances: a corrupt file keeps the economy off and writes no marker.
      > Live test 1b; `FirstImportTest`.
- [x] Fail-closed, worth prices: logged as FAILED and imported at the next start once fixed.
      > Live test 1c.
- [x] Fail-closed, shops, crates, auction house, pay toggles, settings.
      > Unit tests only: `ShopImportTest`, `CrateImportTest`, `OldListingsTest`, `FirstImportTest`.
- [x] A marker reaches storage only after its data; a failed save is retried.
      > `FileDataStoreTest`; on MySQL `MySqlDataStoreTest` (data rows written before the marker, no
      > marker when a step fails or its data can't be saved).
- [x] A file saved over after a failed read stays "unreadable" (the `.unreadable` note).
      > `FileDataStoreTest`.
- [x] A crashed crate key claim is finished by the same server; others skip it.
      > `CrateImportTest` (file store).
- [ ] The import on a copy of your live server's real data.
      > Not done. All import evidence is from `run/` and seeded data. See B6.
- [x] Any import into MySQL, and the crate key claim on shared MySQL.
      > MySQL test: `run/` set up as an old server on MySQL (old collections and seeded data in the
      > database). 7 balances (142234.949 became 142234.95), 4 prices (dirt at 0 refused), 3 toggles,
      > 6 last-activity, 5 histories, 3 sign shops, 1 NPC shop, 2 crate keys. Report, `/balance`,
      > `/worth` and the `ne_bank_*` tables all match (`check1-import.txt`). A restart imported
      > nothing again. Two servers on one database: only one imported the crate keys, the other
      > logged "already done by a server sharing the DataStore, skipped" (`check3-two-servers.txt`).

## A6. Crash and restart safety

- [x] Normal restart keeps balances, shops, listings and keys.
      > Earlier run, 2026-12-20: last tx #54, listing #5, keys all came back.
- [x] Hard kill right after a `/sell` and a shop buy: nothing doubled or lost.
      > Earlier run: two hard kills after #55 and #56.
- [x] `/sell` with an unconfirmed payment keeps the items taken and writes an admin notice.
      > `SaleSettlementTest` with a simulated in-doubt ledger, and `MySqlLedgerTest` on the real
      > database with a lost answer. Also live on 2026-12-20, with a fault proxy that dropped the
      > answer to the COMMIT: items kept, admin notice `UNCONFIRMED /sell #9`, the bank found #9
      > saved and paid it once. See B5.
- [x] A MySQL write that failed is kept and retried; one flush can't hide another's failure.
      > `PendingWritesTest`; `MySqlDataStoreTest` on the real database. Found and fixed two bugs:
      > a collection first written during an outage never got its table (`02c69e593`), and a failed
      > write was only retried by a flush, which a running game never calls, so a pay toggle changed
      > during the outage was lost at the next restart (`9a6246f54`). Now retried every 10 seconds;
      > live retest: saved 1 second after the database came back (`check2d-retest-after-fix.txt`).
- [x] The database stops while the server runs.
      > `docker stop` with the bots online, twice. `/pay` and `/sell hand` refused with "The bank could
      > not save this payment, so nothing changed. Tell an admin.", no money moved, the items stayed
      > with the player. After `docker start` payments worked without a restart and every balance
      > was right (ledger #1 to #8, postings add up to 0). `check2a` to `check2d`.
- [x] A database outage no longer holds the server thread.
      > Before: each refused payment waited about 3 seconds for the database, and the first `/pay`
      > after a start that fell in an outage waited 13 seconds, because `IgnoreManager` read its
      > ignore lists then, with 5-second waits (`before-fix.txt`). Fixed on `economy-open-items`
      > (`c24d59d62`, `5754c9989`): the bank refuses at once once it knows the database is down and
      > lets payments through again when a read works; ignore lists and mutes are read at start, off
      > the server thread. Live: the first `/pay`, the first `/msg`, later `/pay` and `/sell` all
      > answered in about 50 ms, RCON answered in 1 ms meanwhile, no "Can't keep up" warning, and the
      > economy recovered 2.3 seconds after the database was back (`live-results.txt`). One wait is
      > left on purpose: a payment whose commit answer is lost still waits up to 15 seconds while the
      > bank asks whether it was saved (16.6 s in B5). That is the in-doubt handling, unchanged.

## A7. Worth and /sell

- [x] `/worth`, `/setworth`, `/sell hand`, `/sell all`; near the maximum it is refused and items kept.
      > Earlier run; live test 6: 10 iron for $75.00 (#9), 3 gold for $37.03 (#10).
- [x] A sale too large is refused; `/setworth` stops at 1,000,000,000.
      > `SaleSettlementTest`.
- [x] A sale is refused if a mod moved the items after `SellEvent.Pre`.
      > `SaleSettlementTest` (the check). Not run in game with a real listener.
- [x] `SellEvent.Pre` and `Post` in game.
      > Your hand test 2026-12-25: a hopper worth $50 sold as WhiteyHyena for $50, and the example
      > add-on logged `[example] sold 1x minecraft:hopper for 50.00, transaction #127`. The add-on
      > does not listen to `Pre`, so `Pre` is covered by `SaleSettlementTest` only.
      > `Post` seen in game: a bot's `/sell hand` made the example add-on log `[example] sold 4x
      > minecraft:amethyst_shard for 29.00, transaction #72` (agent). `Pre` with a real listener
      > is still not run in game.

## A8. Sign shops and chest shops

- [x] Buy and sell at Admin Shop signs; a fast double click buys once.
      > Earlier run.
- [x] Player shops: make one, a bot buys and sells, empty chest and full inventory are refused.
      > Earlier run; live test 5: #17, #18 bought from TestSeller's shop.
- [x] Protections: others can't open the chest or break the sign; TNT leaves the shop.
      > Earlier run (you and the agents).
- [x] Breaking your own sign removes the shop; the change log says so.
      > Earlier run.
- [x] `/chestshop list`, `info`, `export`.
      > Earlier run: 3 shops to `shop_prices.csv`. Your hand test wrote 2 shops while the world
      > had 3. That was right: both exports ran at 20:22 and 20:24, and your amethyst shop at
      > -1,154,7 was made again at 20:28 (the shop change log; it had been broken at 08:06). Every
      > sign shop is exported, command shops and shops still waiting for an item too
      > (`ShopDataTest`). The export and import messages now show the folder,
      > `config/neoessentials/shop_prices.csv`, not only the file name.
- [x] `/chestshop import` reads the file back.
      > Your hand test: the sign showed the new price (change log `CSV import ... Updated=2`).
- [x] Trade records name the bank transaction.
      > `records-after/shop-records/trades/2026-12-20.log`: "bank transaction #17".
- [x] Holograms show, and after a restart there is one per shop.
      > Your hand test after `d426fd61c`: one hologram per shop after a restart; RCON count 4 text
      > displays for 2 shops with 2 lines each. The label shows the owner, the item, the amount and
      > the prices. It has no sales count, so a trade does not change it.

## A9. Hopper guard

- [x] A hopper under a shop chest takes nothing; a hopper feeding in puts nothing in; the sign still sells.
      > Live test 4: 1728 shards stayed, side hopper kept its 5 dirt. Control chest drained in 6 s.
- [x] Shops tell the guard which chests changed.
      > `ShopChestsTest`.
- [x] Hopper minecart and dropper.
      > Your hand test: both blocked, nothing moved.
      > Live test of 2026-12-22 (branch `economy-modded-storage`): a hopper minecart on rails under
      > a Sophisticated Storage barrel shop took nothing (barrel kept 10 diamonds, cart empty). A
      > powered dropper facing a Sophisticated chest shop kept its 3 gold; the chest kept only its
      > 10 diamonds. Evidence: `build/storage-test/rcon-transcript.txt` in that worktree.
- [x] `protectChestsFromAutomation: false` lets hoppers work again.
      > Same live test: with `false`, `/neoe reload` and `/chestshop reload`, all four shops
      > (Sophisticated chest, Sophisticated barrel, vanilla chest, vanilla double chest) drained
      > into the hoppers under them within 12 s. Set back to `true` the same way, freshly stocked
      > shops kept their 10 diamonds and the feeding hoppers kept their 5 iron. Then `/neoe reload`
      > alone did not apply the switch; it does now (hand-test fixes, `ReloadCoverageTest`).
      > Your hand test: `false` drains, `true` stops again. `items.json` is left at `true`.
- [x] Modded storage (any block that holds items).
      > Your decision: shops must work on any block that stores items, with hopper protection.
      > Same live test with Sophisticated Storage 1.5.85 and Sophisticated Core 1.4.86. With the
      > guard on, after 15 s: Sophisticated chest, Sophisticated barrel, vanilla chest and both
      > halves of a vanilla double chest kept their 10 diamonds; hoppers under them were empty;
      > feeding hoppers kept their 5 iron. Control blocks with no shop (a Sophisticated chest and a
      > vanilla chest) drained fully. TNT next to the Sophisticated chest and barrel shops left the
      > blocks and their signs standing; the control Sophisticated chest was blown up.
      > Then, without Sophisticated Storage (bots can't join with it), a bot bought 2 diamonds
      > ($105 to $85, owner +$20) and sold 1 ($85 to $90, owner -$5) at the guarded vanilla double
      > chest shop; the chest went 20 to 18 to 19 and the hoppers beside it did not change. The bot
      > right-clicking either half of that double chest got "This chest stocks someone else's shop."
      > Unit tests: `StorageMovesTest` (16: item handler and vanilla container slots, partial fits,
      > oversized slots, a storage that gives less than it promised), `StorageRulesTest` (9: which
      > neighbour is picked, the guard decision, the neighbour rule), `ShopChestsTest` (guard
      > look-up). A trade at a shop on a modded storage block is unit tested only. See B1.
- [x] Review fixes for modded storage (pistons, pots, the sign's own block, guard and trades).
      > Live test of 2026-12-22, third session (from "SESSION 2026-12-22 (3)" in the transcript),
      > without Sophisticated Storage. A piston pushing into a shulker box shop stayed retracted;
      > the box kept its 10 diamonds and its sign. The control shulker box with no shop popped off
      > as an item holding its 10 diamonds. The hopper guard, run again after the guard change:
      > the vanilla chest shop and both halves of the double chest shop kept 10 diamonds for 15 s,
      > the control chest drained. The bot bought 2 diamonds at the double chest shop ($90 to $70,
      > owner +$20) and sold 1 ($70 to $75, owner -$5); the chest went 20 to 18 to 19 and the
      > hoppers did not change. A sign standing on the bot's barrel, with a chest right beside the
      > sign, made a shop stocked by the barrel (140, 150, 100), not the chest. A sign on a
      > decorated pot was refused with the "can't stock a shop" message naming the Decorated Pot.
      > Unit tests: `StorageMovesTest` (26: room asked one ordinary stack at a time, a storage that
      > gives more than asked, a storage network whose slots share one space and the sale undone),
      > `StorageRulesTest` (12: the sign's own block first, the "may open" rule). Not run live: the
      > land-claim check (no claim mod on the test server), the wither and dragon rule, the deny
      > tag with Sophisticated Storage blocks, and an undone sale (vanilla storage never needs it).

## A10. NPC shops and shop command items

- [x] `/npcshop list`, open, buy, sell, closes past 12 blocks, create and delete.
      > Earlier run (you): boat bought #36 and sold #37.
- [x] Command items run for the buyer; a command that fails is refunded.
      > Earlier run (RTP grass block and compass); live test 5 (refund #20).

## A11. Auction house

- [x] `/ah`, list, a bot buys, buy a bot's listing; a double click charges once.
      > Earlier run: #30, #47, #48.
- [x] Cancel with room: the item comes straight back.
      > Earlier run.
- [x] Enchanted, renamed and damaged items keep their data.
      > Earlier run: "Test Blade".
- [x] No money: refused, the listing stays.
      > Earlier run.
- [x] Expiry, full inventory and crash settling put items in the collection box.
      > `MarketTest` only.
- [x] Cancel with a full inventory, then collect from `/ah expired`.
      > Your hand test: the item went to the collection box and was taken once from `/ah expired`.
- [x] The listing fee is refunded if listing fails, past any mod.
      > Code path uses the same refund as A3 (`RefundTest`). Not run in game.
- [x] `AuctionEvent.Cancelling` in game.
      > Your hand test with the example add-on: `auction lot 6 is being taken back by
      > MrWhiteFlamesYT`.

## A12. Crates

- [x] `/crate list`, preview, open with a virtual key, close early still pays once.
      > Earlier run.
- [x] `/crate key give`, `take`, `keys`.
      > Earlier run; live test 2.
- [x] A money reward is paid through the bank and recorded.
      > Live test 2: `"money": 12.50` paid twice (#2, #3), `reasons/crate/2026-12.log`, journal lines.
- [x] Closing the screen early pays the money reward at once.
      > Live test 2: open and deliver in the same second.
- [x] Money that rounds to 0 tells the player.
      > Your hand test with a test crate `tinymoney` (`"money": 0.001`): you were told, and no crate
      > record folder was made. It needed `/crate admin reload`, because `/neoe reload` did not read
      > `crates.json` then. It does now.
- [ ] Imported old key item. See A5 and B1.

## A13. Vault bridge and the old APIs

- [x] `/vault info` shows NeoEssentials.
      > Earlier run.
- [x] `/vault convert` moves, puts back, and reports money that needs paying by hand.
      > `VaultConvertTest`.
- [x] Payments from other threads move to the server thread and wait up to 10 seconds.
      > `ServerHopTest`, `BeforeHooksTest`.
- [x] Old `EconomyAPI`, `EconomyService` and old events still work.
      > `LegacyEventsTest`, `ApiEconomyTest`.
- [x] A real mod paying through Vault from its own thread.
      > The example add-on's `/examplevault MrWhiteFlamesYT 1` paid from its own thread
      > `example-vault-thread`: deposit 1.00 and withdraw 0.50 both SUCCESS, records #77
      > `vault.deposit` and #78 `vault.withdraw` (your hand test and the server log).

## A14. Developer API, events, registries, example add-on

- [x] API surface and version.
      > `ApiSurfaceTest`, `ApiVersionTest`.
- [x] Before and after events, cancelling, listeners that throw.
      > `PaymentGateTest`, `AfterEventsTest`, `BeforeHooksTest`, `LegacyEventsTest`.
- [x] Registries: price sources, crate reward types, shop economies.
      > `ExtensionsTest`, `CustomRewardTest`, `ShopEconomyTest`.
- [x] The example add-on builds against the API jar.
      > `build/owner-check/addon.bat`: EXIT-API 0, EXIT-ADDON 0 (commit `031f746e9`).
- [x] The example add-on runs: finds the API, pays, blocks a marked payment.
      > Earlier run: #57 under `reasons/mod-neoessentials_example/`.
- [x] `AccountOpeningEvent` at a real first join.
      > A new bot joined: the example add-on logged `[example] opening an account ... 100.00` once
      > (tx #71). A second join of TestNewcomer2 logged nothing (agent).
- [ ] A shop economy from a real mod in a real trade.
      > Unit tested only. Optional, see B7.

## A15. Built-in dashboard (REST)

- [x] Give, take and set with exact amounts; transaction numbers come back.
      > Live test 3: give "10.25" #4, take 0.75 #5, set "1234.56" #6.
- [x] Too many decimals (0.005, 0.004, 1.239) and negatives give 400; not enough money gives 400.
      > Live test 3; `EconomyAdjustmentTest`.
- [x] Players are found by exact name, as `/eco` does.
      > Live test 3 re-test after `48d14b018`; `PlayerLookupTest`.
- [x] Shop price change answers with the new prices; bad price 400; unknown sign 404.
      > Live test 3b: the sign showed "B 12.5:S 6".
- [x] Shop CSV import request handling.
      > `ShopEndpointTest` only.
- [ ] The economy page in a browser, and the CSV import against a live server.
      > Only login was used in a browser. See B3.
- [ ] Give to a player with no account, above the maximum: refused, no account left.
      > `RefundTest` covers the bank side. Not run on the server. See B3.

## A16. External Laravel dashboard

- [x] Code check: it only calls `GET api/economy/{name}`, `POST api/economy/{name or uuid}` and
      `GET api/stats/economy`, and every field it reads exists.
      > Checked again for this list in `NeoEssentials-Dashboard/app/Services/MinecraftApiService.php`.
      > It sends the amount as a PHP float. It allows 0 (`min:0`), which the mod refuses for give
      > and take with a 400; Laravel shows the mod's error text.
- [x] A live connection to a test server.
      > Done 2026-12-25 (B4): a local copy of the Laravel app on 127.0.0.1:8001, SQLite, connected
      > to the test server's dashboard on 127.0.0.1:25690 with a test API key.

## A17. Languages, config toggles, permission nodes

- [x] Every economy command toggle, including `"bank"`, is in the shipped config and on.
      > `ShippedEconomyFilesTest`.
- [x] Every node the economy code checks is in `permissions_nodes.txt`.
      > `ShippedEconomyFilesTest`.
- [x] Unused `transaction.*` keys are gone; `pay_description` stays.
      > `ShippedEconomyFilesTest`.
- [x] No ERROR lines and no missing-translation warnings at start.
      > `build/live-test/run3-main-latest.log` and `run4-retest-latest.log`: 0 ERROR lines.
- [x] `/neoe reload` applies `bank.json`; a broken file keeps the old settings and names the line.
      > Earlier run.
- [x] `/neoe reload` also reads `crates.json` and the shop settings kept in memory.
      > Your hand test found it did not: 18/18 systems, the crate list did not change. Fixed: it
      > now reloads crates (as `/crate admin reload` does) and the shop `pricing` and
      > `protectChestsFromAutomation` settings (as `/chestshop reload` does). The other shop
      > settings and the kit costs were already read from the file each time. `ReloadCoverageTest`.
      > Live on 2026-12-22 (agent, RCON): `/crate list` showed `vote, common, tinymoney`; with
      > `tinymoney` taken out of `crates.json`, `/neoe reload` said 20/20 systems and `/crate list`
      > showed `vote, common`. The log had "Shop settings reloaded: price rules off, storage
      > protected from automation true" and "Crates reloaded: 2 crates, 0 left out". The same run's
      > `/chestshop export` said "Exported 3 shop(s) to config/neoessentials/shop_prices.csv" with
      > the amethyst shop in the file (your edited file was put back afterwards).
- [x] `"bank": false` removes `/bank` in game.
      > Your hand test: `/bank` unknown, `/eco give` works. `bank.json` gained its notices at
      > start (log).
- [x] New keys exist only in `en_us.json`; other languages show English for them.
      > Your decision (B8): translate later, in a separate pull request; English is the fallback.

## A18. Docs

- [x] The wiki pages and owner notes were checked against the code.
      > Commit `011f8742d`; `docs/economy-rewrite.md` updated in `fa9ccc25d` and `48d14b018`.
- [ ] You have read them and they make sense to you.
      > See B7.

---

# Part B: you must check by hand

Tick each box as you go. Write what went wrong under any item that fails, so it can be fixed.

## Setting up the test server

Your live server is never touched. Everything runs in the repo folder of this checkout,
in its own `run/` folder.

- Double-click in `testing\`: `start-server.bat` (wait for "Done"), then `start-bots.bat`
  (TestBuyer, TestSeller, TestFriend), then `start-client.bat` (you, as MrWhiteFlamesYT, op).
- Make a bot do something, from that folder:
  - `python testing/bots/say.py TestBuyer "/pay MrWhiteFlamesYT 25"`
  - `python testing/bots/say.py TestBuyer "use X Y Z"` (right-click a block)
  - `python testing/bots/say.py TestBuyer "hit X Y Z"` (left-click a block)
  - `python testing/bots/say.py TestBuyer "click 10"` and `"close"` (menus)
- What a bot sees: the BOTS window, or `testing/bots/logs/<name>.log`.
- Bots that really play (Mineflayer): `start-minebots.bat` in `testing\`, after the server is up.
  They use the same names, so don't run them together with `start-bots.bat`. They run `/rtp`,
  gather, craft, mine iron and diamonds, then trade. Orders go in
  `testing/minebots/inbox/<name>.txt` (`/any command`, `trade`, `pause`, `quit`; `all.txt` for every
  bot). Logs: `testing/minebots/logs/`. See `testing/minebots/README.md`.
- Bots join vanished, because `vanishOnJoin` is `true` in `run/config/neoessentials/moderation.json`.
  They are not in `/list` and you can't see them. Type `/unvanish <name>` (or RCON `unvanish <name>`)
  to make one visible.
- Press F3 and look at a block to read its X Y Z.
- Records: `run/neoessentials/bank/records/`. Server log: `run/logs/latest.log`.

## B1. In game

- [x] **Balance line above the hotbar.** Type `/pay TestBuyer 1`. You see a red line like
      `-$1.00 payment · Balance $...` above the hotbar for a moment. Then
      `python testing/bots/say.py TestBuyer "/pay MrWhiteFlamesYT 1"`: a green `+$1.00` line. Easy to read?
      > Your hand test: works.
- [ ] **Old crate key item.** You need a key item made by the old 1.21.x build (an old player who
      still holds one, or give one with the old jar on a copy). Right-click a crate block of that
      type while holding it. One key is used, the reward arrives, and
      `run/neoessentials/crates/journal/` has an open and a deliver line.
- [x] **Crate money that is too small.** In `run/config/neoessentials/crates.json`, give a reward of
      a test crate `"money": 0.001`. `/neoe reload` (or `/crate admin reload`),
      `/crate key give MrWhiteFlamesYT <crate> 1`, open it. You are told it was too small, and
      nothing new shows in `run/neoessentials/bank/records/reasons/crate/`.
      > Your hand test: works, no crate record folder made. `/neoe reload` did not read
      > `crates.json` then, only `/crate admin reload` did; fixed since. The test crate
      > `tinymoney` is removed from `run/` again.
- [x] **`/chestshop import`.** `/chestshop export`, open `run/config/neoessentials/shop_prices.csv`
      in Notepad, change one buy price, save, `/chestshop import`. The sign shows the new price.
      > Your hand test: works. The export wrote 2 shops while 3 stood; that was right, the third
      > was made after the export (see A8). The messages now name
      > `config/neoessentials/shop_prices.csv`.
- [x] **Holograms after the fix.** Turn on the hologram of a shop (`/chestshop hologram enable`).
      It shows the owner, the item, the amount and the prices. It has no sales count, so a trade
      does not change it. After a restart there is one hologram per shop, not a pile.
      > Your hand test: one hologram per shop after a restart (RCON: 4 text displays, 2 shops with
      > 2 lines each).
- [x] **Hopper minecart and dropper.** Checked by the agents on 2026-12-22 (A9), and by you in your
      hand test: both blocked, nothing moved. Optional repeat:
      put rails and a hopper minecart under a player shop chest with items, and a dropper facing
      into it (power it with a button). Nothing moves in or out.
- [x] **Hopper switch.** Checked by the agents on 2026-12-22 (A9). Optional repeat: in
      `run/config/neoessentials/items.json`, in the `shop` section, set
      `"protectChestsFromAutomation": false`. `/neoe reload`. A hopper under the shop chest now
      drains it. Set it back to `true` the same way and it stops.
      > Your hand test: `false` drains, `true` stops again (then still with `/chestshop reload`
      > as well). `items.json` is left at `true`, the default.
- [x] **Modded chests, with Sophisticated Storage.** The guard was checked live by the agents
      (A9). What is left needs a real client: making the shop by hand, a trade, and the messages.
      Branch `economy-modded-storage` is merged into `experimental/economy-rewrite` since
      2026-12-22, so the test server in this folder runs it. Your first try, on 2026-12-20 before
      the merge, was refused with "No chest found next to this sign. Place a chest first.": that
      was the old code, which knew only vanilla chests. You also saw the sign editor close when you
      pressed space. NeoEssentials never closes the sign screen (it reads the text only after your
      client sends it), so tell us if that happens again and how.
      Sophisticated Storage 1.5.85 and Sophisticated Core 1.4.86 are in `run/mods` and
      `run-clientOwner/mods` already (see the hand-check notes). Bots can't join with them, so use
      a second account or a friend for the buyer, or check what you can as the owner.
      1. In creative, place a Sophisticated Storage chest (`/give @s sophisticatedstorage:chest`).
         Put 10 diamonds in it.
      2. Place an oak sign on top of it and write: line 1 empty, line 2 `1`, line 3 `B 10:S 5`,
         line 4 `diamond`. You see "Shop created". (Before this branch you saw "No chest found".)
      3. Do the same with a Sophisticated Storage barrel (`sophisticatedstorage:barrel`).
      4. Put a sign on top of a hopper and fill it in the same way. You see "The Hopper next to this
         sign can't stock a shop: ...". A sign with no storage block next to it says "No storage
         block found next to this sign. ...".
      5. Put a hopper under each shop and a hopper with some iron feeding into each from the side.
         Wait 10 seconds. The shops keep their diamonds, the side hoppers keep their iron.
      6. With a second account (or a friend) as the buyer: right-click the sign twice to buy one
         diamond. The buyer pays $10, you get $10, the chest has 9 diamonds. Left-click with a
         diamond in hand to sell one back: the buyer gets $5, the chest has 10 again.
      7. As the buyer, right-click the Sophisticated chest: it does not open, and the buyer is told
         it stocks someone else's shop. As the buyer, try to place a Sophisticated Storage
         controller against your shop chest: it is refused with "You can't place that against the
         storage block of someone else's shop."
      8. Optional: place two Sophisticated chests side by side to make a double chest, put a shop
         sign on one half and a hopper under the other half. Nothing drains. (The agents could not
         make a Sophisticated double chest with commands, so this is untested.)
      9. Known limit, no need to test: a Sophisticated hopper or feeding upgrade inside your own
         shop chest, or a controller connected through your own storage, moves items without the
         guard. See "Shops" in `docs/economy-rewrite.md`.
      Remove the two Sophisticated jars from `run/mods` and `run-clientOwner/mods` after this, so
      the bots can join again.
      > Your hand test 2026-12-22: shops made on a Sophisticated chest and barrel, nothing drained through hoppers in or out, a second account (WhiteyHyena) bought and sold and was refused at your storage. No refusal message seen for the hopper sign (check: did that sign also touch a storage block?). Wishes: the owner clicking the sign should open a management menu instead of chat info, and the owner needs a safe way to stock the shop with automation. Open: upgrading a Sophisticated block from basic to netherite seemed to break the shop on it (being looked at).
      > Follow-up 2026-12-22, all three in the checks below: the hopper sign touched a storage block
      > too, so the shop was made on that block; it now says so. The owner window and linked blocks
      > are built. The tier upgrade knocked the sign off (no break event while the block is
      > swapped); the sign is now put back up.
- [x] **Shop owner window.** Agents' live run with bots on 2026-12-22: all buttons worked (see
      `build/owner-check/notes.md` in the `NeoEssentials-Rewrite-owner` worktree). With your own
      client:
      1. Right-click your own shop sign (not sneaking). A window "Shop of MrWhiteFlamesYT" opens:
         the item with its stock and free room, Info, Open storage, Hologram, Remove, Buy price,
         Sell price, Items per trade, Item, and a bottom row of blocks touching the storage.
      2. Click Buy price, type `12` in chat. The sign shows `B 12`, the window opens again, and the
         second account did not see `12` in chat. Try `none` on the sell price, then on the buy
         price: the second is refused ("A shop needs a buy price or a sell price").
      3. Click Items per trade, type `0`: refused. Type `2`: the sign shows 2.
      4. Pick up another item (say an emerald) and click Item with it. The sign shows the new item,
         the emerald stays on your cursor.
      5. Click Open storage: the chest (or Sophisticated chest) opens. Click Info: the old chat
         details. Click Hologram twice: on, then off.
      6. As the second account, right-click your sign: it buys, no window. `/chestshop menu` while
         looking at it: refused.
      7. Click Remove once (it turns into TNT), then again: "Shop removed". Make the shop again
         for the next checks.
      > Your hand test 2026-12-22: works. The stranger steps first ran with WhiteyHyena still in the
      > `admin` group (admins may open any shop storage, by design); redone in `default`: the sign
      > buys with no window, `/chestshop menu` is refused.
- [x] **Linked hopper.** Agents' live run on 2026-12-22: an unlinked hopper drained nothing, a
      linked one drained, unlinking stopped it, a hopper above put diamonds in and kept cobblestone
      out, the second account could neither link nor break the linked hopper. With your client:
      1. Put diamonds in your shop's storage. Place a hopper under it yourself, with a chest under
         the hopper. Nothing moves.
      2. Sneak-right-click the hopper with both hands empty: "Linked the Hopper". The diamonds now
         flow into the chest under it. The bottom row of the owner window shows the hopper as
         linked (glowing).
      3. `/chestshop link` while looking at it (or click it in the window): "Unlinked", the flow
         stops.
      4. As the second account, place a hopper against your shop's storage and try to link it, and
         try to break your linked hopper: both refused.
      5. With a hopper above the storage holding diamonds and cobblestone: the diamonds go in, the
         cobblestone stays.
      6. Optional: a pipe of another mod (if you have one) placed by you against the storage and
         linked pulls items; unlinked it only puts the shop's item in.
      > Your hand test 2026-12-22: works. As a `default` player, WhiteyHyena could not open the linked
      > hopper or place a hopper against the storage or the linked hopper.
- [x] **Sophisticated tier upgrade.** Agents' run with Sophisticated Storage 1.5.85 installed
      (RCON only, no client): the block swap done in one tick, as the upgrade does it, kept the
      sign, the shop and a linked hopper, from vanilla chest to Sophisticated chest to netherite
      chest, and dropped nothing. The real upgrade item needs your client:
      1. Make a shop on a basic Sophisticated chest with a sign on it, and put 10 diamonds in.
      2. Hold a tier upgrade (for example `sophisticatedstorage:basic_to_netherite_tier_upgrade`)
         and right-click the chest. It becomes a netherite chest. The sign stays (it may flicker
         for a moment), still shows the shop, and no sign item lies on the ground.
      3. Open the chest: still 10 diamonds. The second account buys one: it works.
      4. As the second account, hold a tier upgrade and right-click your shop chest: refused
         ("This storage block stocks someone else's shop"), nothing changes.
      5. Do the same with a Sophisticated barrel, and with a vanilla chest and a
         `basic_tier_upgrade` (vanilla chest to Sophisticated chest).
      6. `run/neoessentials/shops/records/changes/` has a line "Put the sign of ... back up" for
         each upgrade.
      > Your hand test 2026-12-22: the upgrade kept the sign and the shop, nothing dropped. As a
      > `default` player, WhiteyHyena was refused at the storage and could not upgrade it.
- [x] **Auction collection box.** List an item (`/ah sell 10`). Fill your inventory completely.
      Cancel the listing in `/ah`. The item goes to `/ah expired`. Make room, open `/ah expired`
      and take it. You get it once.
      > Your hand test: works.
- [x] **Kit cost with decimals.** In `run/config/neoessentials/main.json`, set
      `kits.commandCosts.kit` to `2.50`. `/neoe reload`, claim a kit. Your balance drops by exactly
      $2.50 (`/bank statement MrWhiteFlamesYT`). With less than $2.50, the message says `$2.50`.
      > Your hand test: exactly 2.50.
- [x] **`/createkit` with a bad name.** Set `kits.commandCosts.createkit` to `5`, then
      `/createkit bad-name`. It is refused and you are charged nothing.
      > Your hand test: refused, no charge.
- [x] **`"bank": false`.** In `run/config/neoessentials/commands.json`, next to `"pay": true`, add
      `"bank": false,` and restart. `/bank` is an unknown command, `/eco` still works. Remove the
      line again (a missing toggle counts as on).
      > Your hand test: `/bank` unknown, `/eco give` works.
- [x] **Example add-on events.** Build a fresh add-on jar first and copy it into `run/mods/`,
      over any older one. The jar that was in `run/mods/` on 2026-12-20 was an old build without
      the newer events, so it logged nothing for them. To build: double-click
      `build/owner-check/addon.bat` (or follow `examples/neoessentials-example-addon/README.md`),
      then copy `examples/neoessentials-example-addon/build/libs/neoessentials_example-1.0.0.jar`.
      Restart. Then check `run/logs/latest.log` for each:
      - `/bank undo <number>` of a `/pay`: `[example] payment neoessentials:reversal undoes #<number>`.
      - A bot that has never joined (add a new name to the bots and start them): `[example] opening an account for ...` once. A second join shows nothing.
      - `python testing/bots/say.py TestBuyer "/sell hand"` while it holds an item with a price:
        `[example] sold ...` with the items, price and transaction number.
      - List an item in `/ah` and take it back: `[example] auction lot <id> is being taken back`,
        and the item comes back.
      > Your hand test and the agents, with a freshly built jar: `/bank undo` gave
      > `payment neoessentials:reversal undoes #73` and `#75`; a new bot gave `opening an account
      > ... 100.00` once (tx #71) and nothing at its second join; a bot's `/sell hand` gave `sold
      > 4x minecraft:amethyst_shard for 29.00, transaction #72`; the take-back gave `auction lot 6
      > is being taken back by MrWhiteFlamesYT`.
- [x] **Vault from another thread (optional).** Only if you have a mod that pays through Vault from
      its own thread. Use it once; the payment shows in the records. Skip it otherwise.
      > Your hand test with the example add-on: `/examplevault MrWhiteFlamesYT 1` gave deposit 1.00
      > and withdraw 0.50 SUCCESS on `example-vault-thread`, records #77 and #78.
- [x] **Real-player feel.** Play for 10 minutes with a second account or a friend: pay, sell,
      buy at a shop, list and buy in `/ah`, open a crate. Do the messages, menus and amounts feel
      right? Write down anything odd.
      > The Mineflayer bots played on 2026-12-22, about 90 minutes (backup of `run/` before:
      > `build/minebots-test/run-backup`; the world now has their tunnels and a sign shop at
      > 2812 76 4490). Each bot ran `/rtp` first and got iron and an iron pickaxe within 10
      > minutes. Diamonds: TestBuyer 47, TestFriend 19, TestSeller 4 (TestBuyer then lost its 47 to
      > a zombie at spawn). Deaths: TestBuyer 4, TestFriend 5, TestSeller 12 (zombies, skeletons,
      > drowning, a creeper, a polar bear). `/back` after a death brought them to their things.
      > Trades, all in the records of 2026-12-22 (#79 to #101, 23 transactions, each one adds up
      > and every balance follows on from the line before):
      > `/sell` of a diamond #83, #84, #88, #93 ($100); `/pay` for items thrown over #79, #80,
      > #85, #89, #90, #95, #97, #98; `/ah` lots bought by another bot #81, #82, #86, #87, #91, #92,
      > #94, #96, #99, #100; sign shop buy #101 (4 cobblestone for $2). `/tpa` + `/tpaccept`,
      > `/top`, `/worth` and `/balance` worked too.
      > Odd things the bots met (for you to judge):
      > - `/back` right after dying: "Teleporting back in 3 second(s)... Do not move." and then
      >   "Failed to teleport back: You cannot teleport while in combat!" The combat tag stays
      >   after death, and the countdown message comes before the refusal.
      > - `/top` on the surface says "No solid block found above you to teleport to."
      > - `/tpaccept <name>` is not accepted ("Incorrect argument"); only `/tpaccept` works.
      > - Only diamond and amethyst shard have a sell price on the test server, so `/worth` says
      >   "No sell price" for cobblestone, coal, iron and logs.
      > - Returning players join where they left (`spawnOnJoin` is first join only), even under water.
      > Still for you, by eye in a real client: how the `/ah` menus, the "Buy Item" screen, the
      > sign shop, its hologram and the balance line look and feel, and a crate opening (the bots
      > did not open crates).

      > Your hand test 2026-12-22 with a second account: pay, sell, shops and /ah all work correctly.
- [x] **`/pay` confirmation.** In `bank.json`, set `pay.confirm.byDefault` to `true` and
      `fromAmount` to `50`, then `/neoessentials reload`. As WhiteyHyena:
      - `/pay <you> 10` pays at once (below 50).
      - `/pay <you> 60` only asks: the amount, the fee and what you get, with **[Confirm]** and
        **[Cancel]**. Click Confirm: paid once. Click Confirm again: "no payment waiting".
      - `/pay <you> 60`, click Cancel: nothing paid.
      - `/pay <you> 60`, wait longer than `seconds` (30), click Confirm: nothing paid.
      - `/payconfirmtoggle` (turns it off for that player only), `/pay <you> 60`: pays at once.
      Set `byDefault` back to `false` afterwards.
      > Your hand test 2026-12-25 as WhiteyHyena: the question, Confirm, Cancel and the
      > `/pay confirm` / `/pay cancel` commands all work.
- [x] **Crate preview for everyone, no gambling words (#156).** As WhiteyHyena (default group),
      `/crate preview common` opens and shows "Drop rate: ...%" on each reward.
      > Your hand test 2026-12-25: works. The test crate still says `"animation": "roulette"`, the
      > old name, and opens with the scroll animation.
      > The same test found that `/crate` itself was closed to default players (it needed
      > `crate.open`, off by default). Fixed in `d8248e669`: `/crate` opens for any crate
      > permission and `crate.open` is on by default. Your retest after a restart: works.
      > `/crate key` and `/crate admin` stay refused for a normal player (your check). Vanish was granted to `guest` in the test
      > server's own permissions.json (left from an earlier test, not the shipped file); removed.
## B2. Notepad on the record files

- [x] **Readable records.** Open `run/neoessentials/bank/records/transactions/` (newest day) in
      Notepad. Each line has the time, the number, the reason, the amount, who paid whom, who
      acted, and balances before and after. Times are your time zone.
      > Your check 2026-12-22: every file in the record folders looks right.
- [x] **Statements.** Open `run/neoessentials/bank/records/accounts/player-<your uuid>.log`. Your
      old history is at the top as `#` lines, then the new transactions.
      > Your check 2026-12-22: every file in the record folders looks right.
- [x] **Balance list.** Open the newest file in `run/neoessentials/bank/records/balances/`. Names
      are next to the ids.
      > Your check 2026-12-22: every file in the record folders looks right.
- [x] **Column widths.** Logs from before 2026-12-20 use an 18-character reason column, newer
      lines 30. A very long account name can still push a line out. Is that fine for you?
      > Your check 2026-12-22: every file in the record folders looks right.
- [x] **Import reports.** Open `run/neoessentials/bank/records/imports/`. Note: the pay-toggle and
      last-activity reports list UUIDs only, the balances report lists names. Is that enough?

      > Your check 2026-12-22: every file in the record folders looks right.
## B3. Built-in dashboard in a browser

- [x] **Economy page.** In game `/dashboard start`, then `/dashboard` and click the link (or open
      `http://127.0.0.1:25690` and log in). On the economy page, give TestSeller `10.25`, take
      `0.75`, set `1234.56`. Each shows the new balance with 2 decimals. `/bank statement
      TestSeller` shows each, `by dashboard:<your login>`.
      > Your check 2026-12-22: works correctly.
- [x] **Refused change on the page.** Give `0.005`: the page shows "'amount' has more than 2
      decimals". Take more than they have: it shows "not enough money".
      > Your check 2026-12-22: works correctly.
- [x] **No account, above the maximum.** Give a name that has never joined (for example
      `NewTestName`) more than the maximum balance in `bank.json`. It is refused, and
      `/bank statement NewTestName` shows no account.
      > Your check 2026-12-22: works correctly.
- [x] **Set to 0 and to the same balance.** Set TestSeller to `0`, then set it to `0` again. Both
      say done; the second makes no new transaction.
      > Your check 2026-12-22: works correctly.
- [x] **Shop CSV import.** If the page has it: export the shop CSV, change one price, import it.
      It says one updated, the sign changes, and `run/neoessentials/shops/records/changes/`
      names your login. If the page has no button for it, skip this one.

      > Your check 2026-12-22: works correctly.
## B4. The Laravel website

- [x] **Connect to the test server.** Point a local copy of the Laravel app at the test server's
      dashboard (127.0.0.1:25690 or 25691) with a test API key. Never the live server.
      > Done 2026-12-25 through the setup wizard. On Windows the wizard broke `.env` when it saved
      > the SQLite path (backslashes); fixed in the Dashboard repo (`WritesEnvFile`).
- [x] **Balances.** A player's profile shows the same balance as `/balance <player>`.
      > Your hand test 2026-12-25: matches.
- [x] **Economy stats.** The economy page shows total wealth, top players and the distribution.
      > Your hand test 2026-12-25: shown.
- [x] **Change a balance.** Give `12.5` from the website. The balance changes, and the website
      says "Balance updated.". Give `0.005`: the website shows the mod's refusal. Give `0`: it
      shows "'amount' must be more than 0", not a crash.
      > Your hand test 2026-12-25: giving `12.5` works. The browser refuses `0.005` before sending
      > (the box takes whole cents only), and `0` shows "must be more than 0".

## B5. MySQL with a throwaway database

Use a new empty database made only for this. Never the live one on port 3306.

The agents did all of these on 2026-12-20 with throwaway MySQL 8.4 databases in Docker.

- [x] **MySQL unit tests.** Set `NE_BANK_TEST_MYSQL_URL`, `NE_AUCTION_TEST_MYSQL_URL` and
      `NE_STORE_TEST_MYSQL_URL` to the throwaway database and run the build. The MySQL tests now
      run and pass.
      > Done by the agents: 29 MySQL tests, 387 in all, 0 skipped. See "Build result".
- [x] **Import into MySQL.** Take a fresh copy of the dev server's `run/`, set `storage.type` to
      `mysql` in `config/neoessentials/main.json` with the throwaway database, and start. The import
      runs and every balance matches `run/neoessentials/bank/records/imports/`.
      > Done by the agents. See A5.
- [x] **Database stops, `/pay`.** Stop the database while the server runs and type `/pay TestBuyer 1`.
      It is refused with a clear message. Start the database: nothing is lost.
      > Done by the agents. See A6. Again after the outage fix: every refusal (`/pay`, `/sell`) and
      > the first `/msg` answered in about 50 ms, and RCON was never held. The economy noticed the
      > database was back 2.3 seconds after it answered, with no restart
      > (`build/open-items/live-results.txt`).
- [x] **Database stops, `/sell hand` (optional).** If the bank says the payment is not confirmed,
      the items stay taken, and `bank/records/admin/` has an `UNCONFIRMED /sell #...` line with the
      items. When the database is back, the admin log says whether it was saved. If not, give the
      items back by hand.
      > Done by the agents with a fault proxy between the server and MySQL. The proxy let the
      > `/sell` COMMIT reach MySQL, dropped the answer, and kept MySQL unreachable for 25 seconds.
      > `/sell hand` (4 iron ingots, $30.00) answered after 16.6 s: "The database did not confirm
      > transaction #9. Your items were taken." The player had no iron left. The admin log had
      > `UNCONFIRMED /sell #9 for TestBuyer (...): 4x minecraft:iron_ingot for $30.00`. MySQL already
      > held #9. The balance stayed $210.50 while in doubt, and a `/pay` then was refused in 51 ms.
      > 8 seconds later the admin log said "Transaction #9 that was in doubt was saved after all",
      > and the balance was $240.50, exactly $30.00 more. A second run where MySQL answered the
      > follow-up question at once: the bank found the commit saved and the sale simply completed,
      > paid once. Ledger 10 transactions, postings sum to 0. See `build/open-items/live-results-2.txt`.
- [x] **Crate key claim on two servers (optional).** Two test servers on the same throwaway
      database, started at the same time. Only one imports the old crate keys.
      > Done by the agents: the second server reached the import 17 seconds after the first and
      > skipped the keys. Payments on either server showed on the other within 3 seconds. See A5.

## B6. A real copy of the live server's data

Not needed for more testing or for review. It is needed once, before this build first starts on
the live server, because the import runs only on the first start and reads the real old files.
The tests cover the old file formats with made-up data only.

- [ ] **Real import.** Copy the live server's `world`, `config` and `neoessentials` folders (with
      the server stopped, or from a backup) into a fresh folder, and start this build there once
      with online-mode on or off as the live server uses. Then:
      - `neoessentials/bank/records/admin/<month>.log` says how many balances were brought over and
        that the totals match (only rounding differences).
      - Spot-check 5 players you know: `/balance <player>` matches their old balance.
      - `/worth` on 3 items matches the old `worth.json`.
      - Every sign shop and NPC shop is there, `/crate keys <player>` shows their old keys, and
        `/ah` shows the old listings.
      - Nothing in the import reports was "not brought over" that should have been.

## B7. Reading the docs

- [ ] **Owner notes.** Read `docs/economy-rewrite.md`, mostly "Deliberate differences". Any you
      don't want?
- [ ] **Wiki.** Read `docs/Wiki/EconomySystem.md`. Clear for a server owner? Anything missing?
- [ ] **Developer guide.** Read `docs/developers/README.md`, `events.md` and `registries.md`. Would
      another developer know how to pay, listen to events and register a shop economy?
- [ ] **Staff permissions.** In `permissions_nodes.txt`, the moderator example now has
      `neoessentials.economy.bank.lookup` instead of `neoessentials.economy.admin` (which nothing
      checks). Is that what you want staff to have?
- [ ] **A shop economy from a real mod (optional).** Only if you have a mod that registers one
      with `registerShopEconomy`. Buy at a shop; the money moves in that mod, not the bank.

## B8. Your decisions

- [x] **`/eco` and target selectors.** Should `/eco give @p 100` work, for command blocks and quest
      rewards? Neither the old nor the new code reads `@` today.
      > Your decision: yes. Done on `feat/eco-decisions`: `/eco give`, `take`, `set`, `reset` and
      > `history` take vanilla selectors (`@p`, `@a`, `@s`, `@r`, `@e[type=player,...]`) as well as
      > names, with the game's own rules (OP 2, command blocks, console, RCON). One payment per
      > matched player, the reply gives the count and the total, and no match changes nothing.
      > `EcoCommand.java`, `EcoCommandTest`; docs in `EconomySystem.md` and `economy-rewrite.md`.
- [x] **Small leftovers in the code.** Say which to fix:
      > Your decision: fix the first four. Done on `feat/eco-decisions`: `/eco` opens the account
      > inside the payment (#139, `EcoCommand.apply`), `/listkits` checks the page first (#138),
      > the `economy.admin` nodes were removed from `PermissionRegistry`, the shipped
      > `permissions.json` and the wiki, because nothing ever checked them and checking them now
      > would hand `/eco` to the `mod` group (#140), and the off reason reads "because the storage
      > collection" (`FirstImport.midSentence`). From #140 as well: `/pay` now honours
      > `/payconfirmtoggle`, saved as `bank_pay_confirm` (`PayConfirmationsTest`, `PayTogglesTest`).
      - `/eco give` opens the account before paying, so a refused give can leave a new account.
      - `/listkits` charges before it checks the page number.
      - `PermissionRegistry` still registers `economy.admin` nodes that nothing checks.
      - The economy-off message says "because The storage collection ..." with a capital T.
      - ~~During a MySQL outage each refused payment holds the server for about 3 seconds, and the
        old chat code (`IgnoreManager`) can add 10 seconds at its first use after a start.~~
        **Fixed** on `economy-open-items`: once the bank knows the database is down it refuses at
        once, and recovers by itself when it is back. Ignore lists and mutes (the same problem,
        20 seconds) are read at start off the server thread and retried until they are read,
        never taken as empty. Live: the first `/pay` after a start went from 13 s to about 50 ms,
        each later refusal from about 3.1 s to about 50 ms. See `build/open-items/`.
      - A mistyped name in the dashboard or `/eco give` on an offline server opens an account for
        that name, as `/eco` always did.
- [x] **`/pay` confirmation default.** `/payconfirmtoggle` now works, but should players be asked
      before they have chosen?
      > Your decision (2026-12-24): make it a setting in the economy config. Done: `bank.json` →
      > `pay.confirm` with `byDefault` (off), `fromAmount` (0, every payment) and `seconds` (30).
      > The question now shows the fee and what the other player gets, with Confirm and Cancel
      > buttons (`/pay confirm`, `/pay cancel`). A player's own `/payconfirmtoggle` wins.
- [x] **Kit command costs.** Your decision (2026-12-20): `kits.commandCosts` (`kit`, `createkit`,
      `delkit`, `listkits`) stay as they are: optional, 0 by default, for owners who build rank
      or permission setups. `docs/Wiki/KitManagement.md` now says `/createkit` charges after its
      checks.
- [x] **Modded storage for shops.** Your decision: shops must work on any block that stores items,
      with hopper protection. Built on `economy-modded-storage`, merged on 2026-12-22 (A9).
- [x] **Translations.** New keys are only in `en_us.json`. Translate them now, or later?
      > Your decision: later, in a separate pull request. Until then other languages show English.
- [x] **26.1.x and 26.2.x.** The rewrite is on 1.21.x only. Decide: port it after 1.21.x is merged
      and settled, one branch at a time with this list, or another plan.
      > Your decision: port now in parallel, one pull request per branch (26.1.x, 26.2.x, 26.3.x).

## B9. Final sign-off

- [ ] Every box above is ticked, or has a note saying why not.
- [ ] Push the branch, open a pull request into 1.21.x, and let the review run.
- [ ] Draft the changelog entries (GitHub, CurseForge, Modrinth) from "Deliberate differences".
- [ ] You agree the economy rewrite is done and can be merged.
