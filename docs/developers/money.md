# Money: balances, payments and history

Everything here is on `EconomyApi`, which you get from `NeoEssentialsEconomy.api()`. Read
[README.md](README.md) first for the dependency and the thread rules.

All types are in `com.zerog.neoessentials.api.economy`.

## Amounts and currencies

Amounts are `BigDecimal`, never `double`. A currency has a fixed number of decimals (0 to 6).
NeoEssentials never rounds your amounts: an amount with more decimals than the currency has is
refused with `INVALID_AMOUNT`. Round it yourself first if you need to:

```java
CurrencyInfo main = economy.mainCurrency().orElseThrow();
BigDecimal price = rawPrice.setScale(main.decimals(), RoundingMode.DOWN);
```

The bank can have several currencies. The main one is used by commands, shops and Vault.

```java
Optional<CurrencyInfo> main = economy.mainCurrency();  // empty while the economy is off
List<CurrencyInfo> all = economy.currencies();          // the main one first
String shown = economy.format(new BigDecimal("1250"));   // "$1,250.00" in the main currency
```

`CurrencyInfo` has `id()`, `symbol()`, `name()`, `namePlural()`, `decimals()`, `main()` and its
own `format(amount)`.

## Accounts

`AccountRef` says who holds money:

| Type | Make it with | What it is |
| --- | --- | --- |
| `AccountRef.Player` | `AccountRef.player(uuid)` | A player's account. It opens when the player first joins. |
| `AccountRef.Server` | `AccountRef.server()` | The server's side. Money paid to a player out of nowhere comes from here. Money spent on the server goes here. It may go below zero. |
| `AccountRef.Tax` | `AccountRef.tax()` | Where taxes end up, such as the `/pay` tax and auction sales tax. |
| `AccountRef.Other` | (not for payments) | An account this API has no name for. It only shows up in what you read. A payment with it is refused when it is built. |

## Reading balances

```java
Optional<BigDecimal> balance = economy.balance(player.getUUID());
Optional<BigDecimal> taxes = economy.balance(AccountRef.tax(), "coins");   // "coins" is the default currency id
```

- `balance(uuid)` is the player's balance in the main currency.
- `balance(account, currencyId)` is any account in any currency.
- Both are empty when there is no such account, no such currency, or the economy is off.
- A player's account is their holding in the main currency. Their holding in another currency
  opens with that currency's starting balance (from `bank.json`) at their first payment in it.
  Until then `balance(player, "gems")` is empty.
- Reading never opens an account.
- Both work on any thread.

`acceptsPayments(uuid)` tells whether a player accepts payments from other players
(`/paytoggle`). It is your choice to respect it. The bank doesn't check it for your payments.

## Making a payment

A payment has a **reason**, one or more **moves**, and optional details.

### The reason

```java
PaymentReason reason = PaymentReason.of("mymod", "quest.reward");
```

- The namespace is your mod id: a lowercase letter, then 1 to 63 lowercase letters, digits or `_`.
- The path is dotted words of lowercase letters, digits and `_`, such as `quest.reward`.
- The whole reason has at most 128 characters.
- The namespace `neoessentials` is reserved. `PaymentReason.of` throws for it.
- `PaymentReason.parse("mymod:quest.reward")` reads the text form.

The reason is stored with the transaction. The bank's text records file your payments under
`neoessentials/bank/records/reasons/mod-mymod/`. Server owners see it with `/bank tx <number>`.

### The short forms

```java
PaymentRequest reward = PaymentRequest.give(reason, player.getUUID(), new BigDecimal("25"));
PaymentRequest fee = PaymentRequest.charge(reason, player.getUUID(), new BigDecimal("5"));
PaymentRequest gift = PaymentRequest.transfer(reason, fromUuid, toUuid, new BigDecimal("10"));
```

| Form | From | To | Opens a missing account | Recorded cause |
| --- | --- | --- | --- | --- |
| `give` | server | player | Yes | your mod id |
| `charge` | player | server | No | the player |
| `transfer` | player | player | No | the paying player |

`transfer` takes no tax. Add a tax move with the builder if you want one.

### The builder

Up to 32 moves in one payment. They all happen, or none does.

```java
PaymentRequest sale = PaymentRequest.builder(PaymentReason.of("mymod", "market.sale"))
    .move(AccountRef.player(buyer), AccountRef.player(seller), new BigDecimal("90"))
    .move(AccountRef.player(buyer), AccountRef.tax(), new BigDecimal("10"))
    .note("Market lot 42")
    .causedBy(buyer)
    .build();
```

- `move(from, to, amount)` moves the main currency. `move(from, to, amount, currencyId)` moves
  another currency. A player with an account gets a holding in that currency at their first
  payment in it, with the currency's starting balance.
- `note(text)` is free text for people reading the records, up to 500 characters. Line breaks
  become spaces.
- `causedBy(uuid)` records the player who caused the payment. Without it, your mod id is recorded.
- `openMissingAccounts()` opens the account of every player in the payment who has none, with the
  starting balance. It happens as part of the payment: if the payment is cancelled or refused
  (not enough money, above the maximum), no account is opened.

`build()` throws `IllegalArgumentException` when there are no moves, more than 32 moves, an amount
of zero or less, a move from an account to itself, an `AccountRef.Other` account, a note over 500
characters, or a reason in the `neoessentials` namespace. A built `PaymentRequest` is immutable.

### Paying

```java
PaymentResult result = economy.payNow(request);   // server thread only
```

```java
economy.pay(request).thenAccept(result -> {
    // runs on the server thread
});
```

`payNow` throws `IllegalStateException` off the server thread, and inside a
`PaymentAttemptEvent` or `AccountOpeningEvent` listener. Nothing else makes it throw: another mod's listener that throws
before the payment refuses it with `CANCELLED`, one that throws after it is logged. `pay` works
from any thread. Called on the server thread, its future is already complete. While the economy is
off, both give `Refused` with `ECONOMY_OFF`; the future of `pay` never fails for that.

## The result

`PaymentResult` is one of three types:

| Type | Meaning | What to do |
| --- | --- | --- |
| `PaymentResult.Completed` | The payment happened. `transaction()` is its number in the ledger. | Hand over your goods now. |
| `PaymentResult.Refused` | Nothing changed. `refusal()` says why, `account()` which account was the problem (if one was), `message()` is text you may show. | Tell the player. Hand over nothing. |
| `PaymentResult.Unconfirmed` | The database stopped answering while saving. The payment may or may not have happened. | Hand over nothing and refund nothing. If it turns out saved, a `TransactionCommittedEvent` with this number fires later. |

`result.ok()` is true only for `Completed`.

```java
PaymentResult result = economy.payNow(request);
if (result instanceof PaymentResult.Completed done) {
    handOverTheGoods(player, done.transaction());
} else if (result instanceof PaymentResult.Refused refused) {
    player.sendSystemMessage(Component.literal(refused.message()));
}
// Unconfirmed: hand over nothing, refund nothing.
```

`Unconfirmed` is rare. It only happens with a MySQL ledger. "Hand over nothing" is about goods
you have not handed over yet. If you already took something from the player before paying, keep
it: giving it back could leave the player with both, if the payment turns out saved. Write the
transaction number and what you took where an admin will see it. NeoEssentials' own `/sell` works
this way (see below).

### Why a payment was refused

| `Refusal` | Why |
| --- | --- |
| `ECONOMY_OFF` | The economy is off. `unavailableReason()` says why. |
| `INVALID_AMOUNT` | More decimals than the currency has, or too large for the bank. |
| `UNKNOWN_CURRENCY` | No currency with that id. |
| `NO_ACCOUNT` | A player in the payment has no account, and the request did not ask to open one. `account()` names them. |
| `INSUFFICIENT_FUNDS` | A payer doesn't have enough. `account()` names them. |
| `ABOVE_MAXIMUM` | A player would go above the maximum balance in `bank.json`. |
| `CANCELLED` | A mod cancelled it in `PaymentAttemptEvent`, `AccountOpeningEvent` (for an account the payment would open), or an old deposit or withdraw event, or a listener of those threw. `message()` is that mod's message. |
| `STORAGE_FAILED` | The ledger could not be written. |
| `OTHER` | Anything else. `message()` says what. |

More constants may come in minor versions. A `switch` over `Refusal` needs a `default`.

A payment refused by the bank or cancelled by a mod is written to the bank's refused records
(`neoessentials/bank/records/refused/`), with the reason. Refusals found before the bank is asked
(`ECONOMY_OFF`, an unknown currency, too many decimals) are not.

## Selling items: the right order

Take the money first, then hand over the goods. Do it all on the server thread, in one go, so
nothing can change in between.

1. Check your goods: the item is there, there is room, the stock is left.
2. Make the one payment.
3. Only after `Completed`, hand over the goods.

```java
public static void buyTicket(ServerPlayer player) {
    if (player.getInventory().getFreeSlot() < 0) {
        player.sendSystemMessage(Component.literal("Make room in your inventory first."));
        return;
    }
    PaymentRequest price = PaymentRequest.charge(PaymentReason.of("mymod", "ticket.buy"), player.getUUID(), new BigDecimal("50"));
    PaymentResult result = NeoEssentialsEconomy.api().payNow(price);
    if (result.ok()) {
        player.getInventory().add(new ItemStack(Items.PAPER));
    } else if (result instanceof PaymentResult.Refused refused) {
        player.sendSystemMessage(Component.literal(refused.message()));
    }
}
```

If you can't hand over the goods after a completed payment, pay the money back with a second
payment the other way, with a note saying why. Never try to fix a balance any other way.

### Refunds made by NeoEssentials

NeoEssentials pays some charges back itself when it can't hand over what was paid for:

- a kit, `/createkit` or `/delkit` cost when the kit could not be given, saved or deleted
  (`neoessentials:kit.refund`);
- a shop trade whose goods were gone when they were moved, or a command sale whose commands all
  failed (`neoessentials:shop.refund`);
- an auction listing fee when the listing could not be saved (`neoessentials:auction.list_refund`).

These refunds undo the charge exactly. `reverses()` of the refund is the charge's number.
**Other mods can't cancel them.** They fire no `PaymentAttemptEvent` and no old deposit or
withdraw event, and a listener that throws can't stop them either: otherwise a mod could leave a
player charged for nothing. They still fire `TransactionCommittedEvent` like any transaction. The
bank can still refuse one, for example when a shop owner already spent the money. NeoEssentials
then writes an admin notice to `neoessentials/bank/records/admin/` with the amount owed.

## What /sell pays

```java
Optional<BigDecimal> price = economy.sellPrice(stack, player.getUUID());
```

The price for the whole stack, after the seller's sell multiplier, rounded down to the main
currency's decimals (with two decimals, 7.25 stays 7.25). Empty if the item has no price, the
total is too large for the currency, or the economy is off. Server thread only. Mods
can add prices; see [registries.md](registries.md).

`/sell` itself takes the items first, then pays. A refused payment gives the items back. An
`Unconfirmed` payment keeps them, and an admin notice names the transaction and the items. If the
bank later finds the payment was not saved, an admin gives the items back by hand.

## History and single transactions

```java
economy.history(player.getUUID(), 20).thenAcceptAsync(records -> {
    for (TransactionRecord tx : records) {
        player.sendSystemMessage(Component.literal("#" + tx.number() + " " + tx.reason()));
    }
}, server);
```

- `history(uuid, limit)` returns a player's newest transactions, newest first. `limit` is 1 to
  500; anything else throws `IllegalArgumentException`.
- `transaction(number)` returns one transaction, or empty.
- Both read storage on a NeoEssentials thread, never on your thread, and complete there. Use
  `thenAcceptAsync(..., server)` to come back to the server thread.
- They fail with `EconomyUnavailableException` while the economy is off or once it stops. A storage
  error fails them with the `IOException` as the cause. (Payments don't fail that way: they are
  refused with `ECONOMY_OFF`.)
- History from before the economy rewrite (the old economy's own list) is not included.

A `TransactionRecord` has:

| Accessor | What |
| --- | --- |
| `number()` | Its position in the ledger, from 1 without gaps. |
| `time()` | When the server that made it saved it, by that server's clock. |
| `reason()` | With namespace, such as `neoessentials:shop.buy` or `mymod:quest.reward`. |
| `causedBy()` | A player's UUID, a mod id, or a word such as `console`. |
| `note()` | Free text, may be empty. |
| `reverses()` | The transaction this one undoes (`/bank undo`, or a refund by NeoEssentials), or 0. |
| `changes()` | Every balance change, as `BalanceChange(account, currency, change)`. They add up to zero per currency. |
| `involves(uuid)` | Whether this player's account is one of the changes. |

NeoEssentials' own payments show with the namespace `neoessentials`. For example
`neoessentials:pay` is `/pay`, `neoessentials:sell` is `/sell`, `neoessentials:shop.buy` and
`neoessentials:shop.sell` are shop trades, `neoessentials:auction.buy` is an auction purchase and
`neoessentials:crate.reward` is crate money. `/bank undo` is `neoessentials:reversal`. Payments
through the old API show as `neoessentials:api.*`, and through Vault as `neoessentials:vault.*`.
