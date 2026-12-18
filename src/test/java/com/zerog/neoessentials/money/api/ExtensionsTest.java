package com.zerog.neoessentials.money.api;

import com.zerog.neoessentials.api.economy.ItemPriceSource;
import com.zerog.neoessentials.api.economy.crate.CrateRewardType;
import com.zerog.neoessentials.api.economy.crate.GiveResult;
import com.zerog.neoessentials.api.economy.event.RegisterEconomyExtensionsEvent;
import net.neoforged.bus.api.BusBuilder;
import net.neoforged.bus.api.IEventBus;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.*;

/** RegisterEconomyExtensionsEvent's registry. Item stacks are never looked at here, so they are null. */
class ExtensionsTest {
    static final CrateRewardType XP = (player, config, ctx) -> new GiveResult.Given("xp");
    static final ItemPriceSource NONE = (one, seller) -> Optional.empty();

    static ItemPriceSource fixed(String price, List<String> asked, String name) {
        return (one, seller) -> {
            asked.add(name);
            return Optional.of(new BigDecimal(price));
        };
    }

    @Test void badOrRepeatedIdsAreLeftOutWithoutThrowing() {
        Extensions e = new Extensions();
        CrateRewardType other = (player, config, ctx) -> new GiveResult.Given("other");
        e.registerCrateRewardType("mymod:xp_levels", XP);
        assertDoesNotThrow(() -> e.registerCrateRewardType("mymod:xp_levels", other), "repeated");
        assertDoesNotThrow(() -> e.registerCrateRewardType("neoessentials:xp", XP), "reserved");
        assertDoesNotThrow(() -> e.registerCrateRewardType("xp_levels", XP), "no namespace");
        assertDoesNotThrow(() -> e.registerCrateRewardType("MyMod:XP", XP), "not lowercase");
        assertDoesNotThrow(() -> e.registerCrateRewardType("mymod:nothing", null), "null");
        e.registerPriceSource("mymod:market", 10, NONE);
        assertDoesNotThrow(() -> e.registerPriceSource("mymod:market", 5, NONE));
        assertDoesNotThrow(() -> e.registerPriceSource("neoessentials:worth", 5, NONE));
        assertSame(XP, e.crateRewardType("mymod:xp_levels").orElseThrow(), "the first registration stays");
        assertTrue(e.crateRewardType("neoessentials:xp").isEmpty());
        assertTrue(e.crateRewardType("xp_levels").isEmpty());
        assertTrue(e.crateRewardType("MyMod:XP").isEmpty());
        assertTrue(e.crateRewardType("mymod:nothing").isEmpty());
        assertTrue(e.crateRewardType("othermod:xp").isEmpty());
    }

    /** One mod's repeated id must not keep a later mod's listener from registering. */
    @Test void aModsBadRegistrationDoesNotStopTheNextMod() {
        Extensions e = new Extensions();
        IEventBus bus = BusBuilder.builder().build();
        bus.addListener(RegisterEconomyExtensionsEvent.class, event -> {
            event.registerPriceSource("moda:prices", 1, NONE);
            event.registerPriceSource("moda:prices", 1, NONE);
        });
        bus.addListener(RegisterEconomyExtensionsEvent.class, event -> event.registerCrateRewardType("modb:xp", XP));
        bus.post(new RegisterEconomyExtensionsEvent(e));
        e.freeze();
        assertTrue(e.crateRewardType("modb:xp").isPresent());
    }

    @Test void nothingCanBeRegisteredAfterTheEvent() {
        Extensions e = new Extensions();
        e.freeze();
        assertThrows(IllegalStateException.class, () -> e.registerCrateRewardType("mymod:xp", XP));
        assertThrows(IllegalStateException.class, () -> e.registerPriceSource("mymod:market", 1, NONE));
        assertThrows(IllegalStateException.class, () -> Extensions.current().registerCrateRewardType("mymod:xp", XP),
            "the registry before the first server start is frozen too");
    }

    @Test void sourcesAreAskedHighestPriorityFirstWithTheWorthTableAtZero() {
        List<String> asked = new CopyOnWriteArrayList<>();
        Extensions e = new Extensions();
        e.registerPriceSource("mymod:low", -5, fixed("1", asked, "low"));
        e.registerPriceSource("mymod:zero", 0, fixed("2", asked, "zero"));
        e.registerPriceSource("mymod:high", 50, (one, seller) -> {
            asked.add("high");
            return Optional.empty();
        });
        ItemPriceSource worth = fixed("3", asked, "worth");
        assertEquals(Optional.of(new BigDecimal("3")), e.price(worth, null, null));
        assertEquals(List.of("high", "worth"), asked, "the worth table answers before other sources at 0");

        asked.clear();
        assertEquals(Optional.of(new BigDecimal("2")), e.price(NONE, null, null));
        assertEquals(List.of("high", "zero"), asked);
    }

    @Test void aSourceThatFailsOrAnswersNothingUsefulIsSkipped() {
        Extensions e = new Extensions();
        e.registerPriceSource("mymod:broken", 20, (one, seller) -> { throw new IllegalStateException("bug"); });
        e.registerPriceSource("mymod:free", 10, (one, seller) -> Optional.of(BigDecimal.ZERO));
        e.registerPriceSource("mymod:null", 5, (one, seller) -> null);
        assertEquals(Optional.of(new BigDecimal("4.20")), e.price((one, seller) -> Optional.of(new BigDecimal("4.20")), null, null));
        assertEquals(Optional.empty(), e.price(NONE, null, null));
    }
}
