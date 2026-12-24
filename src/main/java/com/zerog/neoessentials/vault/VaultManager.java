package com.zerog.neoessentials.vault;

import com.zerog.neoessentials.config.ConfigManager;
import com.zerog.neoessentials.shop.api.NeoEssentialsShopEconomy;
import com.zerog.neoessentials.shop.api.ShopEconomyRegistry;
import com.zerog.neoessentials.vault.api.VaultServiceRegistry;
import com.zerog.neoessentials.vault.api.VaultServiceRegistry.ServicePriority;
import com.zerog.neoessentials.vault.impl.NeoEssentialsChat;
import com.zerog.neoessentials.vault.impl.NeoEssentialsEconomy;
import com.zerog.neoessentials.vault.impl.NeoEssentialsPermission;
import com.zerog.neoessentials.vault.impl.SGEconomyAdapter;
import com.zerog.neoessentials.vault.impl.VaultShopEconomyAdapter;
import net.neoforged.fml.ModList;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Registers NeoEssentials' economy, permission and chat providers in the Vault service registry
 * at server start, so other mods can use them without depending on NeoEssentials:
 * {@code VaultServiceRegistry.getInstance().getEconomy().ifPresent(eco -> eco.depositPlayer(id, 100))}.
 * A mod that registers its own economy at a higher priority takes over, also for the shops.
 *
 * <p>With {@code economy.useExternalEconomy} in config.json and SG Economy API installed, that mod's
 * balances take over the Vault economy (and so the shops). NeoEssentials' own commands
 * ({@code /pay}, {@code /balance}) always use the NeoEssentials bank.
 */
public final class VaultManager {
    private static final Logger LOGGER = LoggerFactory.getLogger(VaultManager.class);
    private static boolean registered;

    private VaultManager() {}

    @SuppressWarnings("deprecation") // the old shop slot is NeoEssentials' own place for its Vault bridge
    public static synchronized void initialize() {
        if (registered) return;
        VaultServiceRegistry registry = VaultServiceRegistry.getInstance();
        register("Economy", () -> registry.registerEconomy(new NeoEssentialsEconomy(), ServicePriority.NORMAL, "neoessentials"));
        register("Permission", () -> registry.registerPermission(new NeoEssentialsPermission(), ServicePriority.NORMAL, "neoessentials"));
        register("Chat", () -> registry.registerChat(new NeoEssentialsChat(), ServicePriority.NORMAL, "neoessentials"));
        if (ConfigManager.isUsingExternalEconomy() && ModList.get().isLoaded("sg_economy")) {
            register("SG Economy API", () -> registry.registerEconomy(new SGEconomyAdapter(), ServicePriority.HIGH, "sg_economy"));
        }
        // Shops pay through whichever Vault economy has the highest priority.
        register("Shop bridge", () -> ShopEconomyRegistry.getInstance().register(new VaultShopEconomyAdapter(new NeoEssentialsShopEconomy())));
        registry.logStatus();
        registered = true;
    }

    private static void register(String what, Runnable registration) {
        try {
            registration.run();
        } catch (RuntimeException | LinkageError e) {
            LOGGER.error("[VaultAPI] Could not register the {} provider", what, e);
        }
    }

    public static synchronized void shutdown() {
        VaultServiceRegistry.getInstance().clear();
        registered = false;
    }
}
