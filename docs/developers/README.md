# NeoEssentials economy API: start here

This guide is for developers of other NeoForge mods. It shows how your mod can use the
NeoEssentials economy without touching its internals.

Economy API version: **1.0.0**. Minecraft 26.3, NeoForge 26.3, Java 25.

| Page | What it covers |
| --- | --- |
| [README.md](README.md) (this page) | The dependency, getting the economy, threads, versions |
| [money.md](money.md) | Balances, payments, refusals, history |
| [events.md](events.md) | Every event: when it fires, its thread, what cancelling does |
| [registries.md](registries.md) | Your own item prices, crate reward types and shop economies |
| [migrating.md](migrating.md) | From `EconomyAPI`, `EconomyService`, Vault and the old events |

Every class also has Javadoc. It ships as `neoessentials-api-1.0.0-javadoc.jar`.

## What you can build

- **Pay players and charge them.** Quest rewards, fees, a lottery, a bounty. Every payment is
  recorded in the bank's records with your own reason, such as `mymod:quest.reward`.
- **Make several moves at once.** A price with tax, a split between two players. All moves happen,
  or none does.
- **Check payments before they happen.** Refuse payments into a frozen account, for example. When
  you refuse one, nothing changes. Account openings, `/bank undo`, `/sell` and auction cancels can
  be checked the same way.
- **React to money that moved.** Statistics, achievements, Discord messages. You hear about every
  transaction once, in order.
- **React to trades.** Sign and NPC shops, the auction house and crates have their own events, with
  the item and the player.
- **Price items.** Your mod can answer what `/sell` pays and what `/worth` shows.
- **Add crate rewards.** Server owners can use your reward type in `crates.json`.
- **Pay shops with your own money.** Sign and NPC shop trades can use your mod's economy.

## The rules that always hold

- Only the NeoEssentials bank changes balances. Your mod asks for a payment. It never sets a
  balance.
- Every money change through the API is a recorded payment.
- If a "before" event is cancelled, nothing has changed. No money moved and no item moved.
- An "after" event can't undo anything. To make up for something, make a new payment the other way.

## Adding the dependency

The API has its own small jar, `com.zerog.neoessentials:neoessentials-api`, with its own version.
It holds only the package `com.zerog.neoessentials.api.economy` and its subpackages. The classes
themselves come with the NeoEssentials mod jar at run time, so you compile against the API jar
only.

The jar is not on a public Maven repository yet. Build it from the NeoEssentials repository
into your local Maven repository, from the branch for your Minecraft version (`26.3.x` for
Minecraft 26.3, `1.21.x` for Minecraft 1.21.1):

```
./gradlew publishApiPublicationToMavenLocal
```

This also publishes the sources and Javadoc jars.

Every branch publishes the API with the same name and version, `neoessentials-api:1.0.0`, but
each one is compiled against its own Minecraft version. The last one you published is the one in
your local Maven repository. If you build mods for more than one Minecraft version, publish again
from the right branch before you switch.

### Gradle

In your mod's `build.gradle`:

```groovy
repositories {
    mavenLocal()
}

dependencies {
    compileOnly "com.zerog.neoessentials:neoessentials-api:1.0.0"
}
```

Use `compileOnly`. Never bundle or jar-in-jar the API jar: NeoEssentials already brings the
classes, and a second copy would clash.

To try your mod in your development run, put a NeoEssentials jar built from the same branch in
your run's `mods` folder.

### neoforge.mods.toml

Make NeoEssentials an optional dependency, so your mod also loads without it:

```toml
[[dependencies.mymod]]
    modId = "neoessentials"
    type = "optional"
    versionRange = "[1.0.9,)"
    ordering = "AFTER"
    side = "BOTH"
```

Replace `mymod` with your mod id. The economy API is new on the rewrite branch, and older
NeoEssentials builds with a matching version number don't have it. So also check that the API is
there, as shown below. If your mod can't work without NeoEssentials, use `type = "required"`.

## Keeping NeoEssentials optional

Java loads a class the first time code that uses it runs. If NeoEssentials is missing, loading
one of its API classes crashes your mod. So:

1. Put every use of the API in a few classes of your own.
2. Only call into those classes after a check that the API is there.
3. Register your event listeners by hand, after the same check. Don't put
   `@EventBusSubscriber` on a class whose listeners take NeoEssentials events.

The check, in a class that never names an API type:

```java
package com.example.mymod;

import net.neoforged.fml.ModList;

public final class NeoEssentialsPresence {
    private NeoEssentialsPresence() {}

    /** Whether NeoEssentials is loaded and has the economy API. */
    public static boolean apiInstalled() {
        if (!ModList.get().isLoaded("neoessentials")) return false;
        try {
            Class.forName("com.zerog.neoessentials.api.economy.NeoEssentialsEconomy", false,
                NeoEssentialsPresence.class.getClassLoader());
            return true;
        } catch (ClassNotFoundException e) {
            return false;
        }
    }
}
```

Your mod's main class registers the listeners only when the API is there:

```java
package com.example.mymod;

import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;

@Mod("mymod")
public final class MyMod {
    public MyMod() {
        if (NeoEssentialsPresence.apiInstalled()) {
            NeoForge.EVENT_BUS.register(NeoEssentialsListeners.class);
        }
    }
}
```

`NeoEssentialsListeners` holds static `@SubscribeEvent` methods. [events.md](events.md) has
examples.

## Getting the economy

```java
package com.example.mymod;

import com.zerog.neoessentials.api.economy.EconomyApi;
import com.zerog.neoessentials.api.economy.NeoEssentialsEconomy;
import com.zerog.neoessentials.api.economy.PaymentReason;
import com.zerog.neoessentials.api.economy.PaymentRequest;
import com.zerog.neoessentials.api.economy.PaymentResult;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

import java.math.BigDecimal;

public final class NeoEssentialsCompat {
    private static final PaymentReason QUEST_REWARD = PaymentReason.of("mymod", "quest.reward");

    private NeoEssentialsCompat() {}

    /** Pays a quest reward. Call on the server thread. */
    public static boolean rewardQuest(ServerPlayer player) {
        EconomyApi economy = NeoEssentialsEconomy.api();
        PaymentResult result = economy.payNow(PaymentRequest.give(QUEST_REWARD, player.getUUID(), new BigDecimal("25")));
        if (result instanceof PaymentResult.Refused refused) {
            player.sendSystemMessage(Component.literal(refused.message()));
        }
        return result.ok();
    }
}
```

`NeoEssentialsEconomy.api()` is never null and returns the same object for the whole game. You
may keep it in a field.

The economy can be off: turned off in the config, a broken `bank.json`, or the server is starting
or stopping. Then reads return empty, payments are refused with `ECONOMY_OFF` (also the future of
`pay`), and the futures of `history` and `transaction` fail with `EconomyUnavailableException`.
`isAvailable()` tells you right now, and `unavailableReason()` says why.
`EconomyStateEvent.Started` and `.Stopping` tell you when it changes.

## The server-thread rule

Minecraft runs the game on one thread, the server thread. Payments belong there, so they can't
change in the middle of a trade.

| Call | Thread |
| --- | --- |
| `isAvailable`, `unavailableReason`, `mainCurrency`, `currencies`, `balance`, `acceptsPayments`, `format` | Any thread. Answered from memory. |
| `payNow`, `sellPrice` | Server thread only. Elsewhere they throw `IllegalStateException`. |
| `pay` | Any thread. It runs on the server thread, and the future completes there. |
| `history`, `transaction` | Any thread. They read storage on a NeoEssentials thread, and the future completes there. |
| Every event of the new API | Posted on the server thread. Also for payments made through Vault and the old APIs on other threads: those payments move to the server thread and wait for it (see [events.md](events.md#paymentattemptevent)). |

Rules of thumb:

- On the server thread, use `payNow`. Elsewhere, use `pay`.
- Never call `join()` or `get()` on a future while on the server thread. You would stop the game
  until it completes.
- To use a history result in the game, come back to the server thread:
  `future.thenAcceptAsync(records -> ..., server)`. `MinecraftServer` is an `Executor`.
- Don't make a payment inside a `PaymentAttemptEvent` or `AccountOpeningEvent` listener. That
  throws.
- Never make the server thread wait for a thread of yours that pays through Vault or the old
  APIs. That payment waits for the server thread, so after 10 seconds it is refused.

## Versioning

The API has its own version, separate from the mod's version.

- A **minor** version (1.1, 1.2) only adds things. Code built for 1.0 keeps working.
- A **major** version (2.0) may break things. It will be announced.

`NeoEssentialsEconomy.API_VERSION` is the version you compiled against. Java copies the constant
into your classes, so it never changes at run time. `NeoEssentialsEconomy.runtimeApiVersion()`
is the version that is installed. Before you use something added after 1.0, check:

```java
if (NeoEssentialsEconomy.isAtLeast(1, 1)) {
    // use what 1.1 added
}
```

`isAtLeast` is false for a different major version.

So that minor versions can add things, follow these rules:

- Don't implement `EconomyApi`. Only NeoEssentials does.
- Records such as `TransactionRecord` and `AuctionLotView` may get new components. Read them
  through their accessors. Don't use record patterns such as `case Completed(long tx)`.
- Enums such as `Refusal` may get new constants. A `switch` over them needs a `default`.
- Prefer `instanceof` checks on `PaymentResult` and `AccountRef`. If you `switch` over them, add a
  `default` branch.

Classes in other NeoEssentials packages, such as `bank`, `money`, `shop`, `auctionhouse` and
`crates`, are internal. They change without notice. Use only `com.zerog.neoessentials.api.economy`
and its subpackages. The old ways listed in [migrating.md](migrating.md) (`EconomyAPI`,
`EconomyService`, the Vault API, `ShopEconomyAdapter` and `ShopEconomyRegistry`) are the only
exceptions: they keep working as described there, but new code should not use them.
