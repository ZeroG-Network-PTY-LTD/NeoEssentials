package com.example.neoessentialsexample;

import com.mojang.logging.LogUtils;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.Mod;
import org.slf4j.Logger;

/**
 * The mod class. It never names a NeoEssentials class itself: everything that does is behind
 * {@link NeoEssentialsCompat}, which is only loaded when the economy API is installed.
 */
@Mod(ExampleAddon.MOD_ID)
public final class ExampleAddon {
    public static final String MOD_ID = "neoessentials_example";
    static final Logger LOGGER = LogUtils.getLogger();

    public ExampleAddon() {
        if (!ModList.get().isLoaded("neoessentials")) {
            LOGGER.info("NeoEssentials is not installed; the example add-on does nothing.");
            return;
        }
        // The Vault bridge and the economy API are checked apart: either can be there without the other.
        if (classPresent("com.zerog.neoessentials.vault.api.VaultServiceRegistry")) {
            VaultCompat.register();
        } else {
            LOGGER.info("This NeoEssentials has no Vault API; /examplevault is off.");
        }
        if (!economyApiInstalled()) {
            LOGGER.warn("This NeoEssentials has no economy API (it is older than the API); the rest of the example add-on does nothing.");
        } else {
            NeoEssentialsCompat.register();
        }
    }

    /**
     * NeoEssentials builds from before the API have the same mod id and match the version range,
     * so the mod id alone is not enough: calling into the API there would crash while loading.
     */
    private static boolean economyApiInstalled() {
        return classPresent("com.zerog.neoessentials.api.economy.NeoEssentialsEconomy");
    }

    private static boolean classPresent(String name) {
        try {
            Class.forName(name, false, ExampleAddon.class.getClassLoader());
            return true;
        } catch (ClassNotFoundException e) {
            return false;
        }
    }
}
