package com.example.neoessentialsexample;

import com.mojang.logging.LogUtils;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.Mod;
import org.slf4j.Logger;

/**
 * The mod class. It never names a NeoEssentials class itself: everything that does is behind
 * {@link NeoEssentialsCompat}, which is only loaded when NeoEssentials is installed.
 */
@Mod(ExampleAddon.MOD_ID)
public final class ExampleAddon {
    public static final String MOD_ID = "neoessentials_example";
    static final Logger LOGGER = LogUtils.getLogger();

    public ExampleAddon() {
        if (ModList.get().isLoaded("neoessentials")) {
            NeoEssentialsCompat.register();
        } else {
            LOGGER.info("NeoEssentials is not installed; the example add-on does nothing.");
        }
    }
}
