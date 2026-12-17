package com.zerog.neoessentials.api.economy.event;

import com.zerog.neoessentials.api.economy.ItemPriceSource;
import com.zerog.neoessentials.api.economy.crate.CrateRewardType;
import net.neoforged.bus.api.Event;

/**
 * Register crate reward types and item price sources here. Fired on {@code NeoForge.EVENT_BUS}
 * at {@code ServerAboutToStartEvent}, on every server start, into a fresh registry; register again
 * each time. Registering after the event has ended throws {@link IllegalStateException}.
 *
 * <p>Ids are {@code modid:name}, lowercase. The namespace {@code neoessentials} is reserved, and
 * an id can be registered once.
 */
public class RegisterEconomyExtensionsEvent extends Event {
    /** Where registrations go. Implemented by NeoEssentials; mods don't use it. */
    public interface Registrar {
        void registerCrateRewardType(String id, CrateRewardType type);
        void registerPriceSource(String id, int priority, ItemPriceSource source);
    }

    private final Registrar registrar;

    /** Made by NeoEssentials. */
    public RegisterEconomyExtensionsEvent(Registrar registrar) {
        this.registrar = registrar;
    }

    /**
     * A reward type that crates.json can use as {@code {"type": "<id>", ...}} in a reward's
     * {@code "custom"} list.
     *
     * @throws IllegalArgumentException for a bad, reserved or repeated id
     */
    public void registerCrateRewardType(String id, CrateRewardType type) {
        registrar.registerCrateRewardType(id, type);
    }

    /**
     * A price source for {@code /sell} and {@code /worth}.
     *
     * @param priority higher is asked first; the {@code /setworth} table has 0 and answers before
     *                 other sources with 0
     * @throws IllegalArgumentException for a bad, reserved or repeated id
     */
    public void registerPriceSource(String id, int priority, ItemPriceSource source) {
        registrar.registerPriceSource(id, priority, source);
    }
}
