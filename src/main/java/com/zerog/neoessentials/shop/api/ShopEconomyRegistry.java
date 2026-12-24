package com.zerog.neoessentials.shop.api;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import com.zerog.neoessentials.logging.LogCategory;
import com.zerog.neoessentials.logging.NeoLog;

import java.util.concurrent.atomic.AtomicReference;

/**
 * The old single slot for the shops' economy adapter. NeoEssentials puts its Vault bridge here at
 * server start, so the highest-priority Vault economy pays for shop trades.
 *
 * <p>Mods: use {@code RegisterEconomyExtensionsEvent.registerShopEconomy} with a
 * {@link com.zerog.neoessentials.api.economy.shop.ShopEconomy} instead. It is in the API jar, it
 * survives restarts and it always wins over this slot. An adapter set here still works as before,
 * until NeoEssentials sets its Vault bridge again at the next server start.
 */
public class ShopEconomyRegistry {

    private static final Logger LOGGER = LoggerFactory.getLogger(ShopEconomyRegistry.class);

    private static final ShopEconomyRegistry INSTANCE = new ShopEconomyRegistry();
    public static ShopEconomyRegistry getInstance() { return INSTANCE; }

    private final AtomicReference<ShopEconomyAdapter> adapter =
            new AtomicReference<>(new NeoEssentialsShopEconomy());

    private ShopEconomyRegistry() {}

    /**
     * Replaces the active economy adapter.
     *
     * @deprecated for mods: register a {@link com.zerog.neoessentials.api.economy.shop.ShopEconomy}
     * in {@code RegisterEconomyExtensionsEvent}. Keeps working.
     */
    @Deprecated(since = "economy API 1.0.0")
    public void register(ShopEconomyAdapter newAdapter) {
        ShopEconomyAdapter old = adapter.getAndSet(newAdapter);
        NeoLog.info(LOGGER, LogCategory.GENERAL, "[ChestShop] Economy adapter changed: '{}' → '{}'",
                old.getProviderName(), newAdapter.getProviderName());
    }

    /** @return the active economy adapter, never null. */
    public ShopEconomyAdapter getAdapter() {
        return adapter.get();
    }
}

