# Migrating to the economy API

NeoEssentials had several ways into its economy before the new API. They all still work:

| Old way | Status |
| --- | --- |
| `com.zerog.neoessentials.api.EconomyAPI` | Deprecated. Keeps working. |
| `com.zerog.neoessentials.api.economy.EconomyService`, from `NeoEssentialsAPI.getEconomyService()` | Deprecated. Keeps working. |
| `EconomyDepositEvent`, `EconomyWithdrawEvent`, `EconomyTransactionEvent`, `ShopTransactionEvent` | Deprecated. Still fire. |
| The Vault API (`com.zerog.neoessentials.vault.api`) | Not deprecated. Unchanged. |
| `ShopEconomyAdapter` and `ShopEconomyRegistry` (`com.zerog.neoessentials.shop.api`) | Deprecated for mods. Keep working. Use `registerShopEconomy` with a `ShopEconomy`. |

The deprecated classes keep their signatures and are not scheduled for removal. You don't have to
migrate. The new API gives you things the old ones can't:

- your own payment reason in the bank's records (`mymod:quest.reward`), not `api.deposit`;
- why a payment was refused, not just `false`;
- several moves in one payment that all happen or none does;
- `BigDecimal` amounts that are never rounded;
- an event before every payment with its reason, and one after every transaction;
- events for shops, the auction house and crates;
- your own item prices, crate reward types and shop economies.

Watch the name: the API entry point is `com.zerog.neoessentials.api.economy.NeoEssentialsEconomy`.
There is an internal class `com.zerog.neoessentials.vault.impl.NeoEssentialsEconomy` with the same
simple name. Import the API one.

## What changes when you migrate

- **Amounts are `BigDecimal`.** Make them with `new BigDecimal("12.50")` or
  `BigDecimal.valueOf(doubleValue)`, never `new BigDecimal(doubleValue)`.
- **No rounding.** The old classes rounded half up to the currency's decimals. The new API refuses
  an amount with too many decimals (`INVALID_AMOUNT`). Round it yourself with `setScale`.
- **A result, not a boolean.** Check `result.ok()`, or look at `Refused.refusal()`.
- **Threads.** `payNow` is for the server thread only. From other threads use `pay`, which runs the
  payment on the server thread.
- **A reason.** Every payment needs a `PaymentReason` with your mod id.

## From EconomyAPI

| Old | New |
| --- | --- |
| `EconomyAPI.getBalance(uuid)` | `api().balance(uuid).orElse(BigDecimal.ZERO)` |
| `EconomyAPI.deposit(uuid, amount)` | `api().payNow(PaymentRequest.give(reason, uuid, amount))` |
| `EconomyAPI.withdraw(uuid, amount)` | `api().payNow(PaymentRequest.charge(reason, uuid, amount))` |
| `EconomyAPI.payPlayer(from, to, amount)` | `PaymentRequest.transfer(reason, from, to, amount)` takes no tax. For a tax, use the builder (below). |
| `EconomyAPI.payPlayer(from, to, amount, taxRate)` | The builder, with a move to `AccountRef.tax()` |
| `EconomyAPI.getTransactionHistory(uuid)` | `api().history(uuid, 50)`. It returns `TransactionRecord`s, not text, and reads storage off your thread by itself. History from before the economy rewrite is not included. |
| `EconomyAPI.isPayToggled(uuid)` | `api().acceptsPayments(uuid)`. While the economy is off it is false; the old one gave true. |
| `EconomyAPI.setPayToggle(uuid, enabled)` | None. Players choose with `/paytoggle`. |
| `EconomyAPI.setBalance(uuid, amount)` | None. Features don't set balances; they pay. |

`api()` is `NeoEssentialsEconomy.api()`.

Before:

```java
if (EconomyAPI.withdraw(player.getUUID(), new BigDecimal("50"))) {
    giveTicket(player);
}
```

After:

```java
PaymentReason ticket = PaymentReason.of("mymod", "ticket.buy");
PaymentResult result = NeoEssentialsEconomy.api().payNow(PaymentRequest.charge(ticket, player.getUUID(), new BigDecimal("50")));
if (result.ok()) {
    giveTicket(player);
} else if (result instanceof PaymentResult.Refused refused) {
    player.sendSystemMessage(Component.literal(refused.message()));
}
```

A payment between players with 5% tax, as `payPlayer` with a tax rate did. The sender pays the
full amount, the receiver gets it less the tax, and the tax goes to the tax account:

```java
BigDecimal amount = new BigDecimal("100.00");
BigDecimal tax = amount.multiply(new BigDecimal("0.05")).setScale(2, RoundingMode.HALF_UP);
PaymentRequest request = PaymentRequest.builder(PaymentReason.of("mymod", "trade"))
    .move(AccountRef.player(sender), AccountRef.player(receiver), amount.subtract(tax))
    .move(AccountRef.player(sender), AccountRef.tax(), tax)
    .causedBy(sender)
    .build();
```

The `/pay` tax rate from `bank.json` is not available through the API. Use your own rate.

## From EconomyService

| Old | New |
| --- | --- |
| `getBalance(uuid)` | `balance(uuid)`, a `BigDecimal` |
| `getBalanceOptional(uuid)` | `balance(uuid)`. The old one was empty for a balance of zero. The new one is empty only without an account. |
| `deposit(uuid, amount)` | `payNow(PaymentRequest.give(reason, uuid, amount))` |
| `withdraw(uuid, amount)` | `payNow(PaymentRequest.charge(reason, uuid, amount))` |
| `hasAccount(uuid)` | `balance(uuid).isPresent()` |
| `createAccount(uuid)` | None on its own. `PaymentRequest.give` opens a missing account, and so does `openMissingAccounts()` on the builder. Accounts also open when a player first joins. |
| `format(amount)` | `format(BigDecimal)` |
| `getCurrencySymbol()` | `mainCurrency().map(CurrencyInfo::symbol)` |
| `setBalance`, `resetBalance`, `deleteAccount` | None. Features don't set balances. |

`EconomyService` sits in the package `com.zerog.neoessentials.api.economy` for historical reasons
and ships in the API jar, but it is not part of the new API.

## From the Vault API

The Vault API stays. It is for mods that work with **any** economy: NeoEssentials' own, or another
mod's registered at a higher priority. Keep using it if that is what your mod needs.

Use the new API when your mod is built for NeoEssentials and wants what Vault can't give: reasons,
refusal reasons, all-or-nothing payments with several moves, events, item prices and crate
rewards.

How the two differ on a NeoEssentials server:

| | Vault API | New API |
| --- | --- | --- |
| Which economy | The highest-priority provider. That may be another mod's, not the NeoEssentials bank. | Always the NeoEssentials bank |
| Amounts | `double`, rounded half up to the currency | `BigDecimal`, never rounded |
| Reason in the records | `vault.deposit`, `vault.withdraw` | Your own, `modid:path` |
| Result | `EconomyResponse` with a text error | `PaymentResult` with a `Refusal` |
| `PaymentAttemptEvent` | Always. Called on another thread, the payment moves to the server thread and waits for it, up to 10 seconds. | Always (payments always run on the server thread) |

Before:

```java
VaultServiceRegistry.getInstance().getEconomy().ifPresent(eco -> eco.depositPlayer(playerId, 25.0));
```

After:

```java
NeoEssentialsEconomy.api().pay(PaymentRequest.give(PaymentReason.of("mymod", "quest.reward"), playerId, new BigDecimal("25")));
```

`pay` works from any thread. On the server thread you can use `payNow` and get the result at once.

## From ShopEconomyAdapter and ShopEconomyRegistry

The old way to make the shops pay with another economy was to implement
`com.zerog.neoessentials.shop.api.ShopEconomyAdapter` and call
`ShopEconomyRegistry.getInstance().register(...)`. That still works, but it has problems: it is not
in the API jar, it is one slot that NeoEssentials itself fills with its Vault bridge at every server
start, and the last mod to call `register` wins.

The new way is `ShopEconomy`, registered in `RegisterEconomyExtensionsEvent` with a priority. It is
in the API jar, it is registered again at every start, and it always wins over the old slot. See
[registries.md](registries.md#shop-economies).

| `ShopEconomyAdapter` | `ShopEconomy` |
| --- | --- |
| `getProviderName()` | `name()` |
| `getBalance(uuid)` | `balance(uuid)` |
| `hasBalance(uuid, amount)` | `has(uuid, amount)`, optional |
| `debit(uuid, amount)` | `withdraw(uuid, amount)` |
| `credit(uuid, amount)` | `deposit(uuid, amount)` |
| `format(amount)` | `format(amount)` |
| `ShopEconomyRegistry.getInstance().register(adapter)` | `event.registerShopEconomy("mymod:coins", priority, economy)` |

## From the old events

| Old event | New event |
| --- | --- |
| `EconomyDepositEvent`, `EconomyWithdrawEvent` | `PaymentAttemptEvent` |
| `EconomyTransactionEvent` | `TransactionCommittedEvent` with reason `neoessentials:pay` |
| `ShopTransactionEvent` | `ShopTradeEvent.Post` |

### EconomyDepositEvent and EconomyWithdrawEvent

The old events fire once per player and currency, without the reason. `PaymentAttemptEvent` fires
once per payment and has the reason, who caused it, the note and every move.

Differences:

- Both now fire on the server thread for every payment. Before the API, the old events fired on
  whichever thread paid, such as a Vault call from another mod's thread. Now that payment moves to
  the server thread first.
- Both fire for the same payment: first `PaymentAttemptEvent`, then the old ones. If you listen to
  both, you see each payment twice.
- A listener that throws counts as a cancel, for both the new and the old events: the payment is
  refused with `CANCELLED` and nothing changed. Before the API, an exception from an old event
  listener went up to whoever made the payment; now it is logged.

Before:

```java
@SubscribeEvent
public static void onWithdraw(EconomyWithdrawEvent event) {
    if (FrozenAccounts.isFrozen(event.getPlayerId())) event.setCanceled(true);
}
```

After:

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

### EconomyTransactionEvent

The old event fires only after `/pay`, with the sender, the recipient and what the recipient got.
Its `ADMIN_*` types never fire. `TransactionCommittedEvent` fires after every transaction; filter on
the reason.

Before:

```java
@SubscribeEvent
public static void onPay(EconomyTransactionEvent event) {
    PayStats.addReceived(event.getRecipient(), event.getAmount());
}
```

After:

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

### ShopTransactionEvent

`ShopTradeEvent.Post` fires right after it, for the same trades. It has the item, the shop's kind,
its owner and location, and the bank transaction. `ShopTransactionEvent.getShop()` (an internal
`ShopData`) has no equivalent; use `shopId()`, `owner()` and `location()`.

| `ShopTransactionEvent` | `ShopTradeEvent.Post` |
| --- | --- |
| `getActorUUID()` | `player().getUUID()` |
| `getTransactionType()`, `isBuy()`, `isSell()` | `side()` |
| `getFinalPrice()` | `price()` |
| `getQuantity()` | `quantity()` |
| `getShop()` | `shopId()`, `owner()`, `location()`, `kind()` |

To stop a trade before it happens, use `ShopTradeEvent.Pre`. The old event had no way to do that.
