package com.example.neoessentialsexample;

import com.zerog.neoessentials.api.economy.NeoEssentialsEconomy;
import com.zerog.neoessentials.api.economy.event.EconomyStateEvent;
import com.zerog.neoessentials.api.economy.event.RegisterEconomyExtensionsEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

/**
 * Everything that touches the NeoEssentials API starts here. Only called once {@link ExampleAddon}
 * found the API, so without it the JVM never loads this class or the API classes it names.
 */
final class NeoEssentialsCompat {
    /** The reward type id for crates.json: {@code {"type": "neoessentials_example:xp_levels", "levels": 5}}. */
    static final String XP_LEVELS = ExampleAddon.MOD_ID + ":xp_levels";
    static final String PRICES = ExampleAddon.MOD_ID + ":fixed_prices";

    private NeoEssentialsCompat() {}

    static void register() {
        // Compiled against 1.0; a newer major version may have changed what this add-on uses.
        if (!NeoEssentialsEconomy.isAtLeast(1, 0)) {
            ExampleAddon.LOGGER.warn("NeoEssentials economy API {} is not 1.x; the example add-on stays off.",
                NeoEssentialsEconomy.runtimeApiVersion());
            return;
        }
        ExampleAddon.LOGGER.info("NeoEssentials economy API {} found (compiled against {}).",
            NeoEssentialsEconomy.runtimeApiVersion(), NeoEssentialsEconomy.API_VERSION);

        NeoForge.EVENT_BUS.addListener(PaymentListeners::logTransaction);
        NeoForge.EVENT_BUS.addListener(PaymentListeners::blockMarkedPayments);
        NeoForge.EVENT_BUS.addListener(PaymentListeners::logAccountOpening);
        NeoForge.EVENT_BUS.addListener(PaymentListeners::logAuctionCancel);
        NeoForge.EVENT_BUS.addListener(PaymentListeners::logSale);
        NeoForge.EVENT_BUS.addListener(NeoEssentialsCompat::registerExtensions);
        NeoForge.EVENT_BUS.addListener(NeoEssentialsCompat::economyStarted);
        NeoForge.EVENT_BUS.addListener((RegisterCommandsEvent event) -> ExamplePayCommand.register(event.getDispatcher()));
    }

    /** Fired at every server start into a fresh registry, so this registers again each time. */
    private static void registerExtensions(RegisterEconomyExtensionsEvent event) {
        event.registerCrateRewardType(XP_LEVELS, new XpLevelsReward());
        event.registerPriceSource(PRICES, 10, new FixedPrices());
    }

    private static void economyStarted(EconomyStateEvent.Started event) {
        ExampleAddon.LOGGER.info("[example] economy started ({})", event.reason());
    }
}
