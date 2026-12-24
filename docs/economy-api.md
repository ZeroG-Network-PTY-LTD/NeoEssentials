# NeoEssentials economy API

A short overview. The full developer guide is in [developers/](developers/README.md): the
dependency, threads, every event, registries and migrating from the old API.

For mods that read balances, take or give money, react to trades, or add item prices and crate
rewards. Version 1.0.0, in the package `com.zerog.neoessentials.api.economy`. The Javadoc of that
package has the same guide; every class has its own Javadoc.

## Getting the jar

The API has its own jar, `com.zerog.neoessentials:neoessentials-api`, with its own version (1.0.0).
It is not on a public Maven repository yet. Build it from this repository:

```
./gradlew publishApiPublicationToMavenLocal
```

and use it from your mod's `build.gradle`:

```groovy
repositories { mavenLocal() }
dependencies {
    compileOnly "com.zerog.neoessentials:neoessentials-api:1.0.0"
}
```

`compileOnly`: the classes come with the NeoEssentials mod jar at run time. Sources and Javadoc jars
are published next to it.

The jar built on this branch is for Minecraft 26.3. The 1.21.x branch publishes a jar with the same
name and version, built for Minecraft 1.21.1, so build from the branch for your Minecraft version.

In `neoforge.mods.toml`, make NeoEssentials optional:

```toml
[[dependencies.mymod]]
    modId = "neoessentials"
    type = "optional"
    versionRange = "[1.0.9,)"
    ordering = "AFTER"
    side = "BOTH"
```

Keep every use of the API in one class of your own (for example `NeoEssentialsCompat`) and only call
it after checking that the API is there. `ModList.get().isLoaded("neoessentials")` alone is not
enough: NeoEssentials builds from before the API match `[1.0.9,)` too and don't have it, so your
mod would crash while loading. Also check the class, as
[developers/README.md](developers/README.md#keeping-neoessentials-optional) shows:

```java
if (ModList.get().isLoaded("neoessentials")) {
    try {
        Class.forName("com.zerog.neoessentials.api.economy.NeoEssentialsEconomy", false, MyMod.class.getClassLoader());
        NeoEssentialsCompat.register();
    } catch (ClassNotFoundException tooOld) {
        // NeoEssentials without the economy API
    }
}
```

The example add-on in [examples/neoessentials-example-addon](../examples/neoessentials-example-addon/)
does this.

## Versions

`NeoEssentialsEconomy.API_VERSION` is the version you compiled against; `runtimeApiVersion()` is the
installed one. Minor versions only add things. Before using something added after 1.0, check
`NeoEssentialsEconomy.isAtLeast(1, minor)`. A new major version may break things and will be
announced.

## Reading

```java
EconomyApi economy = NeoEssentialsEconomy.api();   // never null, the same object for the whole game
if (!economy.isAvailable()) { /* economy.unavailableReason() says why */ }
Optional<BigDecimal> balance = economy.balance(player.getUUID());   // empty without an account
String text = economy.format(new BigDecimal("12.5"));               // "$12.50"
```

Balances and currencies are read from memory and work on any thread. Reading never opens an
account. `history(uuid, limit)` and `transaction(number)` read storage on a NeoEssentials thread and
return a `CompletableFuture`; come back to the server thread with `thenAcceptAsync(x, server)`.

## Paying

```java
PaymentReason reward = PaymentReason.of("mymod", "quest.reward");
PaymentResult result = economy.payNow(PaymentRequest.give(reward, player.getUUID(), new BigDecimal("25")));
switch (result) {
    case PaymentResult.Completed done -> giveTheQuestItem();
    case PaymentResult.Refused no -> player.sendSystemMessage(Component.literal(no.message()));
    case PaymentResult.Unconfirmed unsure -> { }   // hand over nothing; the bank sorts it out
    default -> { }                                  // a kind of result added in a later version
}
```

- `payNow` is for the server thread. `pay` works from any thread and completes on the server thread.
- `give` pays from the server account and opens the player's account if needed. `charge` pays to
  the server account. `transfer` pays between players. `PaymentRequest.builder` makes a payment of
  up to 32 moves, such as a price with tax: all moves happen or none.
- An account opened for a payment (`give`, `openMissingAccounts()`) is only opened if the payment
  then goes through.
- Moves can use any currency of `bank.json`. A player's holding in a currency other than the main
  one opens with that currency's starting balance at their first payment in it.
- The reason is `yourmodid:some.path`. The namespace `neoessentials` is NeoEssentials' own. The
  reason shows in the readable records, which file your payments under `reasons/mod-yourmodid/`.
- `causedBy(uuid)` records the player who caused the payment; without it, your mod id is recorded.
- Amounts are never rounded. Too many decimals is refused with `INVALID_AMOUNT`.
- A refused payment changed nothing. `Refused.refusal()` says why (`INSUFFICIENT_FUNDS`,
  `NO_ACCOUNT`, `ABOVE_MAXIMUM`, `CANCELLED`, `ECONOMY_OFF`, ...), `account()` which account if
  one is to blame, and `message()` is text you may show.
- While the economy is off, `payNow` and the future of `pay` give `Refused` with `ECONOMY_OFF`;
  they don't throw or fail.
- Order for a sale: check your goods, pay, and only after `Completed` hand them over. To undo,
  pay the other way with a note.
- Don't pay from inside a `PaymentAttemptEvent` listener: that throws.

## Events

All on `NeoForge.EVENT_BUS`, on the server thread.

| Event | When | Can cancel |
| --- | --- | --- |
| `event.PaymentAttemptEvent` | Before every payment, `/bank undo` included (`reverses()`) | Yes; nothing changes, the refusal is recorded |
| `event.AccountOpeningEvent` | Before a player's account opens, also as part of a payment (`forPayment()`) | Yes; no account, and such a payment is refused |
| `event.TransactionCommittedEvent` | After every transaction, once, in ledger order, also from other servers on a shared MySQL ledger (`origin()`) | No |
| `event.EconomyStateEvent.Started` / `.Stopping` | The economy started or reloaded / is stopping | No |
| `event.RegisterEconomyExtensionsEvent` | Once per server start | No |
| `shop.ShopTradeEvent.Pre` / `.Post` | Before / after a sign shop, admin shop or NPC trade | `Pre` |
| `auction.AuctionEvent.Listing` / `.Listed` | Before / after a lot is listed | `Listing` |
| `auction.AuctionEvent.Buying` / `.Sold` | Before / after a lot is bought | `Buying` |
| `auction.AuctionEvent.Cancelling` / `.Cancelled` | Before / after the seller takes a lot back | `Cancelling` |
| `auction.AuctionEvent.Expired` | A lot ran out | No |
| `crate.CrateEvent.Open` / `.KeyUsed` / `.RewardGiven` | Before opening / key spent / reward handed over | `Open` |
| `sell.SellEvent.Pre` / `.Post` | Before / after `/sell`, with the items and the price | `Pre` |

A listener that throws in a cancellable event cancels it. A listener that throws in an after-event
is logged; the change stands and the feature still hands over. NeoForge's bus stops posting an
event at a listener that throws, so the listeners after it miss that one event: catch your own
exceptions. After-events never undo anything: to make up for something, make a new payment. A
payment inside a `TransactionCommittedEvent` listener is told after the current one, not in the
middle of it.

When you cancel a `PaymentAttemptEvent`, your message reaches a mod that paid through this API and
the refused records. NeoEssentials' own features (pay, shops, auction, crates) show the player
their general "cancelled" text; send your reason to the player yourself.

Payments asked for on another thread (Vault, the old API, the dashboard) move to the server thread
and wait for it, so they fire `PaymentAttemptEvent` there too. If the server thread does not take
one within 10 seconds, it is refused and nothing changes. Refunds NeoEssentials makes when it can't
hand over what was paid for fire no before-event at all, so no mod can leave a player charged for
nothing.

## Item prices, crate rewards and shop economies

```java
@SubscribeEvent
static void register(RegisterEconomyExtensionsEvent event) {
    event.registerPriceSource("mymod:market", 10, (one, seller) -> Optional.ofNullable(market.price(one)));
    event.registerCrateRewardType("mymod:xp_levels", (player, config, context) -> {
        player.giveExperienceLevels(config.get("levels").getAsInt());
        return new GiveResult.Given(config.get("levels").getAsInt() + " levels");
    });
}
```

- Price sources are asked from the highest priority down; the first price above zero wins. The worth
  table is at priority 0 and comes before other sources at 0. A source that throws is skipped.
- A bad, reserved or repeated id is logged and left out; registering doesn't throw.
- A crate reward type is used in `crates.json` as `"custom": [ { "type": "mymod:xp_levels", "levels": 5 } ]`.
  Crates with an unknown type or a part `validate` refuses are left out at load, with the reason in
  the log. `Later` is owed and given at the next join; `Failed` is not tried again and shows in the
  crate journal.
- `event.registerShopEconomy("mymod:coins", 10, economy)` makes the sign and NPC shops pay with your
  mod's money (`shop.ShopEconomy`). The highest priority wins.

## From the old API

The old classes keep working and are deprecated. [developers/migrating.md](developers/migrating.md)
has every method:

| Old | New |
| --- | --- |
| `EconomyAPI.getBalance(uuid)`, `EconomyService.getBalance` | `api().balance(uuid)` |
| `EconomyAPI.deposit`, `EconomyService.deposit` | `payNow(PaymentRequest.give(...))` |
| `EconomyAPI.withdraw`, `EconomyService.withdraw` | `payNow(PaymentRequest.charge(...))` |
| `EconomyAPI.payPlayer` | `payNow(PaymentRequest.transfer(...))`, or the builder with a move to `AccountRef.tax()` for a tax |
| `EconomyAPI.getTransactionHistory` | `history(uuid, limit)` |
| `setBalance`, `resetBalance`, `deleteAccount` | none: features don't set balances |
| `EconomyDepositEvent`, `EconomyWithdrawEvent` | `PaymentAttemptEvent` |
| `EconomyTransactionEvent` | `TransactionCommittedEvent` with reason `neoessentials:pay` |
| `ShopTransactionEvent` | `ShopTradeEvent.Post` |

The old API's payments are recorded with the reasons `api.*` as before. The Vault-style API
(`vault-api`) is unchanged. The old shop economy adapters (`ShopEconomyRegistry`) keep working;
new code registers a `ShopEconomy` instead.
