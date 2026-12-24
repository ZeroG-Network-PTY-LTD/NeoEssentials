# Events

All events are posted on `NeoForge.EVENT_BUS` (the game bus, not your mod bus). Register a class
with static `@SubscribeEvent` methods after checking that NeoEssentials is there; see
[README.md](README.md).

There are two kinds:

- **Before-events** can be cancelled. If one is cancelled, nothing has changed: no money moved, no
  item moved, no key was spent. A listener that throws counts as a cancel.
- **After-events** tell you what happened. They can't be cancelled and can't undo anything. A
  listener that throws is logged, the change stands and the feature still hands over its goods.
  To make up for something, make a new payment the other way.

NeoForge's bus stops posting an event at a listener that throws (an exception or an error such as
`NoClassDefFoundError`): the listeners after it don't get that one event. That is how every
NeoForge event works. So catch your own exceptions, or another mod's listener misses the event.

Package names below are short for `com.zerog.neoessentials.api.economy.*`.

## Every event

| Event | When it fires | Thread | Cancellable | What cancelling does |
| --- | --- | --- | --- | --- |
| `event.PaymentAttemptEvent` | Before every payment, from any thread: NeoEssentials' own (also `/bank undo`), every API payment, Vault and the old APIs | Server | Yes | The payment is refused with `CANCELLED`. Nothing changes. The refusal is recorded with your message. |
| `event.AccountOpeningEvent` | Before a player's account opens: first join, `/balance`, `/eco`, Vault, the old APIs, or a payment that opens it | Server | Yes | No account opens. For a payment, the payment is refused with `CANCELLED`. |
| `event.TransactionCommittedEvent` | After every committed transaction, once, in ledger order. Also transactions of other servers on a shared MySQL ledger. | Server | No | |
| `event.EconomyStateEvent.Started` | The economy started: at server start, or at `/neoe reload` if it was off | Server | No | |
| `event.EconomyStateEvent.Stopping` | The economy is about to stop, after shops and the auction house stopped. It still works during the event. | Server | No | |
| `event.RegisterEconomyExtensionsEvent` | At every server start (`ServerAboutToStartEvent`), before the economy starts | Server | No | |
| `shop.ShopTradeEvent.Pre` | A sign, admin or NPC shop trade is checked and confirmed, before money or goods move | Server | Yes | The trade doesn't happen. The player sees your message, or a general one. |
| `shop.ShopTradeEvent.Post` | After the money and the goods moved and were saved | Server | No | |
| `auction.AuctionEvent.Listing` | A player is about to list the item in their hand, after the checks, before the fee and saving | Server | Yes | Nothing is listed, no fee is taken, the item stays in the hand. The player sees your message, or a general one. |
| `auction.AuctionEvent.Listed` | The lot is saved, the fee paid, the item gone from the hand | Server | No | |
| `auction.AuctionEvent.Buying` | A player is about to buy, after the lot, item and money were checked, before the lot is reserved and paid | Server | Yes | Nothing is bought or paid. The player sees your message, or a general one. |
| `auction.AuctionEvent.Sold` | A lot was paid for | Server | No | |
| `auction.AuctionEvent.Cancelling` | The seller is about to take a listing back, after the lot was checked | Server | Yes | The lot stays for sale. The player sees your message, or a general one. |
| `auction.AuctionEvent.Cancelled` | The seller took the listing back | Server | No | |
| `auction.AuctionEvent.Expired` | The listing ran out and the item is in the seller's collection box. Listings that ran out while the server was off fire at the next start. | Server | No | |
| `crate.CrateEvent.Open` | A player is about to open a crate, before a key is spent | Server | Yes | No key is spent, a key item stays as it is. The player sees your message, or a general one. |
| `crate.CrateEvent.KeyUsed` | A key was spent and the reward picked. The opening screen comes next. | Server | No | |
| `crate.CrateEvent.RewardGiven` | A reward was handed over: item, money, custom parts and commands | Server | No | |
| `sell.SellEvent.Pre` | `/sell` counted and priced the items, before they are taken | Server | Yes | Nothing is taken or paid. The player sees your message, or a general one. |
| `sell.SellEvent.Post` | `/sell` took the items and the payment went through | Server | No | |

The old events still fire. They are deprecated; see [migrating.md](migrating.md).

| Old event | When it fires | Thread | Cancellable | What cancelling does |
| --- | --- | --- | --- | --- |
| `com.zerog.neoessentials.api.event.EconomyDepositEvent` | Before a payment, once per player who receives money, per currency, right after `PaymentAttemptEvent`. Not for refunds, account openings or `/bank undo`. | Server | Yes | The payment is refused with `CANCELLED`. Nothing changes. |
| `com.zerog.neoessentials.api.event.EconomyWithdrawEvent` | The same, per player who pays | Server | Yes | The same |
| `com.zerog.neoessentials.economy.events.EconomyTransactionEvent` | After a `/pay`, with the amount the recipient got | Server | No | |
| `com.zerog.neoessentials.shop.events.ShopTransactionEvent` | After a shop trade, just before `ShopTradeEvent.Post` | Server | No | |

The old events are not part of the API jar. To listen to them you need the NeoEssentials mod jar
on your compile classpath.

## Payments

### PaymentAttemptEvent

Fired before every payment. That covers NeoEssentials' own payments (`/pay`, `/sell`, shops, the
auction house, crates, kits, `/eco`, `/bank undo`, the dashboard), every payment of this API, and
payments through Vault, `EconomyService` and `EconomyAPI`.

It always fires on the server thread. A payment asked for on another thread (Vault and the old
APIs may be called from anywhere, the dashboard answers web requests on its own threads) moves to
the server thread, and the caller waits for it. If the server thread has not taken it within 10
seconds, because it is frozen or stopping, the payment is refused with `CANCELLED`, nothing
changes, and it can't happen later. So never make the server thread wait for a thread that pays
through Vault or the old APIs: that payment would wait the full 10 seconds and then be refused.

`/bank undo` fires it with the reason `neoessentials:reversal`, and `reverses()` is the number of
the transaction being undone. For every other payment `reverses()` is 0.

It is **not** fired for:

- account openings: they have their own `AccountOpeningEvent` (below);
- refunds NeoEssentials makes when it can't hand over what was paid for: kit costs, shop trades
  whose goods were gone, command sales whose commands all failed, and auction listing fees. Their
  reasons are `kit.refund`, `shop.refund` and `auction.list_refund`. No mod can stop them, so a
  player is never left charged for nothing. See [money.md](money.md#refunds-made-by-neoessentials);
- the one-time import of old balances;
- transactions of other servers on a shared database (they were checked on the server that made
  them);
- payments the bank refuses for their shape alone (an unknown currency, an amount of zero or less).
  They go straight to the bank, which refuses them.

What you can read:

| Method | What |
| --- | --- |
| `reason()` | With namespace, such as `neoessentials:shop.buy` |
| `causedBy()` | A player's UUID, a mod id, or a word such as `console` |
| `note()` | Free text, may be empty |
| `moves()` | Every move, with the currency always filled in |
| `changes()` | What the payment would change: one entry per account and currency |
| `involves(uuid)` | Whether this player pays or receives |
| `reverses()` | For `/bank undo`, the transaction being undone; otherwise 0 |

Cancel with `cancel(message)`. A mod that paid through this API gets `Refusal.CANCELLED` with your
message in `Refused.message()`. NeoEssentials' own commands and features (`/pay`, shops, the
auction house) show players a general "cancelled" message instead. Your message is always written
to the bank's refused records.

The event is read only. Making a payment inside the listener throws `IllegalStateException`.

The bank may still refuse the payment after this event, for example for missing funds. Only
`TransactionCommittedEvent` says what really happened.

Example: no money leaves a frozen account.

```java
@SubscribeEvent
public static void onPaymentAttempt(PaymentAttemptEvent event) {
    for (BalanceChange change : event.changes()) {
        if (change.account() instanceof AccountRef.Player p && change.change().signum() < 0 && FrozenAccounts.isFrozen(p.uuid())) {
            event.cancel("This account is frozen.");
            return;
        }
    }
}
```

`FrozenAccounts` is your own code. `BalanceChange` is `TransactionRecord.BalanceChange`.

### AccountOpeningEvent

Fired before a player's account opens with the starting balance from `bank.json`: at the first
join, through `/balance` and `/eco`, through Vault and the old APIs, and when a payment opens a
missing account (`PaymentRequest.give`, `openMissingAccounts()`, shop and auction sales to a
player who has none). Like `PaymentAttemptEvent`, it always fires on the server thread; an
opening asked for on another thread waits for it.

Not fired for the one-time import of old balances, or for accounts other servers on a shared
database opened.

| Method | What |
| --- | --- |
| `player()` | Whose account |
| `currency()` | The main currency's id |
| `startingBalance()` | What the account starts with |
| `causedBy()` | A player's UUID, a mod id, or a word such as `console` |
| `forPayment()` | True when the account opens as part of a payment |

Cancel with `cancel(message)`. Then no account opens, and the player can't pay or be paid until
one does. A player refused at their first join is asked about again at their next join. When the
opening is part of a payment, it fires before that payment's `PaymentAttemptEvent`, and cancelling
it refuses the whole payment with `CANCELLED` and your message. If the bank later refuses the
payment, the account is not opened either.

The event is read only. Making a payment inside the listener throws `IllegalStateException`.

### TransactionCommittedEvent

Fired once per transaction, in ledger order, for everything committed while the economy runs:
payments, account openings, `/bank undo`, refunds, a payment that was unconfirmed and turned out
saved, and transactions of other servers sharing the database. Not for the one-time import of old balances.

- `transaction()` is the `TransactionRecord`, the same as `history()` returns.
- `origin()` is `THIS_SERVER` or `OTHER_SERVER`.

When it fires:

- For a payment made on the server thread: right after the payment, before the feature that paid
  hands over its goods. Keep your listener quick, and don't move the goods of that trade (such as
  the items being sold); the feature takes or hands them over itself.
- For anything else (payments from other threads, other servers): at the start of the next server
  tick.
- What is still waiting when the economy stops is posted before it closes.

A payment you make inside a listener is told in its own event, after the current one. It is never
told in the middle of another.

Example: count what players receive through `/pay`.

```java
@SubscribeEvent
public static void onCommitted(TransactionCommittedEvent event) {
    TransactionRecord tx = event.transaction();
    if (!tx.reason().equals("neoessentials:pay")) return;
    for (TransactionRecord.BalanceChange change : tx.changes()) {
        if (change.account() instanceof AccountRef.Player p && change.change().signum() > 0) {
            PayStats.addReceived(p.uuid(), change.change());
        }
    }
}
```

The `/pay` tax goes to the tax account, so the positive player change is what the recipient got.

### EconomyStateEvent

- `Started` fires when the economy runs from now on: at server start, or at `/neoe reload` if it
  was off. If the economy is off by config or a broken `bank.json`, it never fires.
- `Stopping` fires when the server stops, after the shops and the auction house stopped. The
  economy still works during this event. Right after it, payments are refused and open futures
  complete.
- `reason()` says why, for logs, such as `server start` or `reload`.

## Shops

`ShopTradeEvent.Pre` and `ShopTradeEvent.Post` fire for trades at player sign shops, admin sign
shops and shop NPCs. The order of a trade:

1. The goods are checked and the player confirmed.
2. `ShopTradeEvent.Pre`.
3. The payment, with its `PaymentAttemptEvent` and `TransactionCommittedEvent`.
4. The goods move and are saved.
5. The old `ShopTransactionEvent`.
6. `ShopTradeEvent.Post`.

| Method | What |
| --- | --- |
| `player()` | The customer |
| `kind()` | `PLAYER_SIGN`, `ADMIN_SIGN` or `NPC` |
| `side()` | From the customer's view: `BUY` means the player gets the item and pays, `SELL` the other way |
| `shopId()` | The sign's position key, or the NPC shop's id and slot |
| `owner()` | The owner of a player shop; empty for admin and NPC shops |
| `location()` | The sign, or where the NPC stands |
| `item()` | A copy of the item with the traded count; empty for shops that sell commands |
| `quantity()` | How many |
| `price()` | What the whole trade costs, in the main currency |
| `Post.transaction()` | The bank transaction, or 0 for a free trade or one paid through another mod's economy |

If another mod's economy has taken over the shops, both events still fire, with transaction 0.

Example: enchanted items can't be sold to shops.

```java
@SubscribeEvent
public static void onShopTrade(ShopTradeEvent.Pre event) {
    if (event.side() == ShopTradeEvent.Side.SELL && event.item().isEnchanted()) {
        event.cancel("Enchanted items can't be sold to shops.");
    }
}
```

## Auction house

Every `AuctionEvent` has `lot()`, an `AuctionLotView`: `lotId()` (0 in `Listing`, before it has
one), `seller()`, `sellerName()`, `item()`, `itemId()`, `count()`, `price()`, `currency()`,
`listed()` and `ends()`.

- `Listing` has `seller()`, the player. `Buying` has `buyer()`, the player.
- `Sold` has `buyer()` (a UUID), `buyerName()`, `tax()`, `transaction()` and `itemState()`:
  `HANDED_OVER` (in the buyer's inventory) or `IN_BOX` (in the buyer's collection box,
  `/ah expired`).
- `Cancelling` has `seller()`, the player, and `toBox()`: true if the item would go to the
  seller's collection box because the inventory is full. It fires only for a lot that can be
  cancelled: the seller's own, still for sale.
- `Cancelled` has `toBox()`: true if the item went to the seller's collection box because the
  inventory was full.

`Sold` fires at most once per sale. A sale whose saving failed right after the payment is reported
when it is settled from the bank's ledger, about ten minutes later, as `IN_BOX`. Rare storage
failures (a crash right after saving, a database that saved without answering) can leave a sale
unreported. For a count you can rely on, use `TransactionCommittedEvent` with reason
`neoessentials:auction.buy`.

With servers sharing a MySQL database, each auction event fires only on the server whose change
was saved, so once across the servers.

Example:

```java
@SubscribeEvent
public static void onSold(AuctionEvent.Sold event) {
    AuctionLotView lot = event.lot();
    SalesLog.record(lot.lotId(), lot.itemId(), lot.count(), lot.price(), event.buyer());
}
```

## Crates

Every `CrateEvent` has `player()` and `crateId()` (lowercase).

- `Open` has `keyKind()`: `VIRTUAL` or `ITEM`.
- `KeyUsed` has `keyKind()`, `openingId()` and `rewardId()`, the reward that was won.
- `RewardGiven` has `openingId()`, `rewardId()`, `outcome()` (what each part did, as written to
  the crate journal) and `late()`.

Parts that can't be given right away (money while the economy is off, a custom part that asked for
later) are owed. They come at a later join, in a `RewardGiven` of their own with `late()` true.

Example: a crate that needs level 10.

```java
@SubscribeEvent
public static void onCrateOpen(CrateEvent.Open event) {
    if (event.crateId().equals("legendary") && event.player().experienceLevel < 10) {
        event.cancel("You need level 10 to open this crate.");
    }
}
```

## Selling

`SellEvent.Pre` and `SellEvent.Post` fire for `/sell` (hand, an item, or the whole inventory). The
order of a sale:

1. The items are counted and priced.
2. `SellEvent.Pre`.
3. The items are taken from the inventory.
4. The payment, reason `neoessentials:sell`, with its `PaymentAttemptEvent` and
   `TransactionCommittedEvent`. If it is refused, the items go back and nothing else fires.
5. `SellEvent.Post`.

| Method | What |
| --- | --- |
| `player()` | Who sells |
| `items()` | Copies of what is sold, one per inventory slot, each with the count taken from it |
| `count()` | How many items in total |
| `price()` | What the server pays for all of them, after the seller's sell multiplier |
| `Post.transaction()` | The bank transaction |

Don't move the items yourself in `Pre`; `/sell` takes them right after. `Post` is not fired when the
database did not confirm the payment. The server keeps the items then, and
`TransactionCommittedEvent` tells you once the payment is known to be saved.

Example: no selling in the nether.

```java
@SubscribeEvent
public static void onSell(SellEvent.Pre event) {
    if (event.player().level().dimension() == Level.NETHER) {
        event.cancel("You can't sell items in the nether.");
    }
}
```

## RegisterEconomyExtensionsEvent

Where you register item price sources, crate reward types and shop economies. See
[registries.md](registries.md).
