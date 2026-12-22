package com.zerog.neoessentials.api.economy.event;

import com.zerog.neoessentials.api.economy.ItemPriceSource;
import com.zerog.neoessentials.api.economy.crate.CrateRewardType;
import com.zerog.neoessentials.api.economy.shop.ShopEconomy;
import net.neoforged.bus.api.Event;

/**
 * Register crate reward types, item price sources and shop economies here. Fired on {@code NeoForge.EVENT_BUS}
 * at {@code ServerAboutToStartEvent}, on every server start, into a fresh registry; register again
 * each time. Registering after the event has ended throws {@link IllegalStateException}.
 *
 * <p>Ids are {@code modid:name}, lowercase. The namespace {@code neoessentials} is reserved, and
 * an id can be registered once. A bad, reserved or repeated id is logged as an error and left
 * out; it does not throw, so other mods' listeners still run. Don't throw from your listener
 * either: NeoForge's bus would skip every listener after yours.
 */
public class RegisterEconomyExtensionsEvent extends Event {
    /** Where registrations go. Implemented by NeoEssentials; mods don't use it. */
    public interface Registrar {
        void registerCrateRewardType(String id, CrateRewardType type);
        void registerPriceSource(String id, int priority, ItemPriceSource source);
        void registerShopEconomy(String id, int priority, ShopEconomy economy);
    }

    private final Registrar registrar;

    /** Made by NeoEssentials. */
    public RegisterEconomyExtensionsEvent(Registrar registrar) {
        this.registrar = registrar;
    }

    /**
     * A reward type that crates.json can use as {@code {"type": "<id>", ...}} in a reward's
     * {@code "custom"} list. A bad, reserved or repeated id is logged and left out.
     */
    public void registerCrateRewardType(String id, CrateRewardType type) {
        registrar.registerCrateRewardType(id, type);
    }

    /**
     * A price source for {@code /sell} and {@code /worth}.
     *
     * @param priority higher is asked first; the {@code /setworth} table has 0 and answers before
     *                 other sources with 0. A bad, reserved or repeated id is logged and left out.
     */
    public void registerPriceSource(String id, int priority, ItemPriceSource source) {
        registrar.registerPriceSource(id, priority, source);
    }

    /**
     * Another mod's money for the sign and NPC shops. The one with the highest priority pays for
     * every shop trade until the next server start; with equal priorities, the first registered.
     * Without one, the shops use the NeoEssentials bank (or the highest-priority Vault economy).
     *
     * @param priority higher wins. A bad, reserved or repeated id is logged and left out.
     */
    public void registerShopEconomy(String id, int priority, ShopEconomy economy) {
        registrar.registerShopEconomy(id, priority, economy);
    }
}
