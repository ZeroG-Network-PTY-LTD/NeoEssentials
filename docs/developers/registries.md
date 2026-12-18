# Registries: item prices and crate rewards

Your mod can add two things to the NeoEssentials economy:

- **Item price sources:** what `/sell` pays and what `/worth` shows.
- **Crate reward types:** a new kind of reward that server owners can use in `crates.json`.

## Registering

Both are registered in `RegisterEconomyExtensionsEvent`, on `NeoForge.EVENT_BUS`.

- It fires at every server start (`ServerAboutToStartEvent`), into a fresh registry. Register again
  each time; the same listener does that for you.
- Registering after the event has ended throws `IllegalStateException`.
- Ids look like `modid:name`, all lowercase. The namespace is a lowercase letter followed by 1 to 63
  lowercase letters, digits or `_`. The name may use lowercase letters, digits, `_`, `.`, `/` and
  `-`.
- The namespace `neoessentials` is reserved.
- Each id can be registered once per start. A bad, reserved or repeated id is logged as an error
  and left out. It doesn't throw, so the rest of your listener and other mods' listeners still run.

If a listener throws on its own (a bug, a bad config), the server still starts and the error is in
the log. What was registered before the exception stays. Everything after it is missing, also
other mods' registrations whose listeners had not run yet, because NeoForge's bus stops posting at
the listener that threw. So catch your own exceptions in your listener.

```java
package com.example.mymod;

import com.zerog.neoessentials.api.economy.event.RegisterEconomyExtensionsEvent;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.SubscribeEvent;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;

public final class NeoEssentialsExtensions {
    private NeoEssentialsExtensions() {}

    @SubscribeEvent
    public static void register(RegisterEconomyExtensionsEvent event) {
        event.registerPriceSource("mymod:market", 10, NeoEssentialsExtensions::marketPrice);
        event.registerCrateRewardType("mymod:xp_levels", new XpLevelsReward());
    }

    private static Optional<BigDecimal> marketPrice(ItemStack one, UUID seller) {
        return Optional.ofNullable(MyMarket.lastPrice(one.getItem()));
    }
}
```

Register the class after the presence check from [README.md](README.md):
`NeoForge.EVENT_BUS.register(NeoEssentialsExtensions.class)`. `MyMarket` is your own code.

## Item price sources

`ItemPriceSource` has one method:

```java
Optional<BigDecimal> price(ItemStack one, UUID seller);
```

- `one` is a copy of the item with a count of 1.
- `seller` is who sells, or null when nobody does (the console asking `/worth`).
- Return the price of **one** item in the main currency, before the seller's sell multiplier.
- Return empty to let the next source answer.

How the price is found:

1. Sources are asked from the highest priority down.
2. The `/setworth` table is a source with priority 0. It is asked before mod sources that also
   have priority 0.
3. Sources with the same priority are asked in the order they were registered.
4. The first answer above zero wins. Empty, zero or less counts as no answer.
5. A source that throws is logged and skipped.

So:

- Priority above 0: your prices win over the `/setworth` table.
- Priority 0 or below: your prices only fill the items the table has no price for.

Your source is called on the server thread, and often. Don't read files, a database or the network
inside it. Keep the prices in memory.

`EconomyApi.sellPrice(stack, seller)` gives the result for a whole stack, after the seller's
multiplier. See [money.md](money.md).

## Crate reward types

### In crates.json

A reward's `"custom"` list holds parts of reward types that mods registered. Each part is an object
with a `"type"` and whatever else your type reads:

```json
"rewards": [
  { "id": "xp", "weight": 10, "custom": [ { "type": "mymod:xp_levels", "levels": 5 } ] },
  { "id": "diamonds", "weight": 5, "item": { "item": "minecraft:diamond", "count": 3 }, "money": 100,
    "custom": [ { "type": "mymod:xp_levels", "levels": 1 } ] }
]
```

A reward may have an item, money, custom parts and commands together. They are handed over in that
order: item, money, custom parts, commands.

### The interface

```java
package com.example.mymod;

import com.google.gson.JsonObject;
import com.zerog.neoessentials.api.economy.crate.CrateRewardType;
import com.zerog.neoessentials.api.economy.crate.GiveResult;
import com.zerog.neoessentials.api.economy.crate.RewardContext;
import net.minecraft.core.HolderLookup;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

public final class XpLevelsReward implements CrateRewardType {
    @Override
    public void validate(JsonObject config) {
        if (!config.has("levels") || !config.get("levels").isJsonPrimitive() || config.get("levels").getAsInt() < 1) {
            throw new IllegalArgumentException("\"levels\" must be a number of 1 or more");
        }
    }

    @Override
    public GiveResult give(ServerPlayer player, JsonObject config, RewardContext context) {
        int levels = config.get("levels").getAsInt();
        player.giveExperienceLevels(levels);
        return new GiveResult.Given(levels + " levels");
    }

    @Override
    public String describe(JsonObject config) {
        return config.get("levels").getAsInt() + " levels";
    }

    @Override
    public ItemStack icon(JsonObject config, HolderLookup.Provider registries) {
        return new ItemStack(Items.EXPERIENCE_BOTTLE);
    }
}
```

The whole part object, `"type"` included, is the `config` handed to every method. You get a copy,
so changing it changes nothing. All methods run on the server thread.

| Method | When | What to do |
| --- | --- | --- |
| `validate(config)` | When `crates.json` is read | Throw `IllegalArgumentException` saying what is wrong. Optional. |
| `give(player, config, context)` | At the hand-over | Give the reward and say what happened. Required. |
| `describe(config)` | When the crate journal is written | A few words, such as `5 levels`. Empty shows only the type id. Optional. |
| `icon(config, registries)` | In the crate screens, for a reward with no item and no money | The item to show. Empty shows paper. Optional. |

### When crates.json is read

A crate is left out (not loaded) when one of its rewards has a custom part that:

- names a type that is not registered (for example, your mod was removed), or
- fails your `validate`.

The reason is in the log with the other crate problems. The other crates load normally.

### What give returns

| Result | Meaning | What NeoEssentials does |
| --- | --- | --- |
| `new GiveResult.Given(what)` | Given. `what` is a few words for the journal. | Writes it to the crate journal. |
| `new GiveResult.Failed(why)` | Can't be given and never will be. | Writes it to the crate journal. Never tries again. |
| `new GiveResult.Later(why)` | Can't be given now. | Records the part as owed and calls `give` again at the player's next join. |

An exception from `give` counts as `Failed`. If your type is not registered any more at the
hand-over, the part is owed, as with `Later`.

`Later` waits for the next join. It is not retried while the player stays online.

Example: wait when the inventory is full.

```java
@Override
public GiveResult give(ServerPlayer player, JsonObject config, RewardContext context) {
    if (player.getInventory().getFreeSlot() < 0) return new GiveResult.Later("inventory full");
    player.getInventory().add(new ItemStack(Items.TOTEM_OF_UNDYING));
    return new GiveResult.Given("a totem");
}
```

### RewardContext

| Accessor | What |
| --- | --- |
| `openingId()` | The number of this hand-over in the crate journal. For a part owed earlier, the journal entry that recorded it as owed. |
| `crateId()` | The crate's id, lowercase |
| `rewardId()` | The reward's id in `crates.json` |
| `late()` | True when given at a later join, not right after the opening |

### Given at most once

NeoEssentials writes the hand-over to the crate journal before it calls `give`. So a part is never
given twice, also not after a crash. The other side: if the server dies between that line and your
`give`, the part is not given.

The `CrateEvent.RewardGiven` event lists what every part did, custom parts included. See
[events.md](events.md).
