package com.zerog.neoessentials.money.api;

import com.zerog.neoessentials.api.economy.event.RegisterEconomyExtensionsEvent;
import com.zerog.neoessentials.money.Economy;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.server.ServerAboutToStartEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Connects the economy API to the game: registration at each server start, and the after-events every tick. */
@EventBusSubscriber(modid = "neoessentials")
public final class ApiHooks {
    private static final Logger LOGGER = LoggerFactory.getLogger(ApiHooks.class);

    private ApiHooks() {}

    @SubscribeEvent
    public static void aboutToStart(ServerAboutToStartEvent event) {
        Extensions extensions = new Extensions();
        try {
            NeoForge.EVENT_BUS.post(new RegisterEconomyExtensionsEvent(extensions));
        } catch (RuntimeException e) {
            // A mod's mistake (a repeated id) must not stop the server; what was registered before it stays.
            LOGGER.error("A mod failed while registering economy extensions", e);
        }
        extensions.freeze();
        Extensions.use(extensions);
    }

    @SubscribeEvent
    public static void tick(ServerTickEvent.Pre event) {
        Economy economy = Economy.get();
        if (economy != null) economy.afterEvents().drain();
    }
}
