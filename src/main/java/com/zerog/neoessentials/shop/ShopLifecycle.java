package com.zerog.neoessentials.shop;

import com.google.gson.JsonObject;
import com.zerog.neoessentials.config.ConfigManager;
import com.zerog.neoessentials.money.Economy;
import com.zerog.neoessentials.storage.DataStore;
import com.zerog.neoessentials.storage.StorageManager;
import com.zerog.neoessentials.storage.StoreReadException;
import com.zerog.neoessentials.util.ResourceUtil;
import net.minecraft.server.MinecraftServer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Clock;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Starts the shops at server start, after the economy and Vault, and stops them before the
 * economy. At the first start the old shop data is imported ({@link ShopImport}).
 *
 * <p>Files: shops in the DataStore collections {@code shop_signs} and {@code shop_npcs}, readable
 * records in {@code neoessentials/shops/records/}. Settings come from {@code shop} in items.json:
 * {@code confirmAbove} (default 1000, 0 never asks), {@code maxShopsPerPlayer} (default 10, below
 * 0 unlimited), {@code stockLowThreshold} (default 5), {@code csvImportPath} (default
 * {@code config/neoessentials/shop_prices.csv}), {@code protectChestsFromAutomation} (default
 * true, see {@link ShopChestGuard}) and {@code pricing} (see {@link Pricing}).
 */
public final class ShopLifecycle {
    private static final Logger LOGGER = LoggerFactory.getLogger(ShopLifecycle.class);

    private static volatile ShopRecords records;
    private static volatile Pricing pricing = Pricing.OFF;
    /** Read at start and reload, not per hopper: the guard is asked many times a second. */
    private static volatile boolean protectChests = true;
    static final Confirmations CONFIRMATIONS = new Confirmations();

    private ShopLifecycle() {}

    /**
     * Tells the economy the shop owners' names, for owners who have not joined since it started:
     * today's shops, and the old {@code chest_shops} records, which are kept unchanged and still
     * name owners whose shops are gone.
     */
    private static void nameOwners(Shops shops, DataStore store) {
        com.zerog.neoessentials.money.Economy economy = com.zerog.neoessentials.money.Economy.get();
        if (economy == null) return;
        for (SignShop shop : shops.signs()) {
            if (!shop.admin()) economy.nameHint(shop.owner(), shop.ownerName());
        }
        try {
            store.getAll("chest_shops").values().forEach(old -> {
                if (!old.has("ownerUUID") || !old.has("ownerName") || SignShop.ADMIN_NAME.equals(old.get("ownerName").getAsString())) return;
                try {
                    economy.nameHint(java.util.UUID.fromString(old.get("ownerUUID").getAsString()), old.get("ownerName").getAsString());
                } catch (RuntimeException e) {
                    // An old record without a usable owner names nobody.
                }
            });
        } catch (RuntimeException e) {
            LOGGER.debug("Could not read the old shop records for owner names", e);
        }
    }

    /** @return false if the shops could not start; then no shop trades until the next start */
    public static synchronized boolean start(MinecraftServer server) {
        if (Shops.get() != null) return true;
        DataStore store = StorageManager.getInstance().getStore();
        ShopRecords newRecords = new ShopRecords(ResourceUtil.getDataPath("shops").resolve("records"), Clock.systemDefaultZone());
        try {
            ShopImport.run(store, ShopImport.LegacyFiles.in(ResourceUtil.getDataPath(""), ResourceUtil.getConfigPath("")), newRecords);
            Shops.Loaded loaded = Shops.read(store);
            reportUnreadable(loaded, newRecords);
            Shops shops = new Shops(store, loaded);
            records = newRecords;
            pricing = readPricing();
            protectChests = readProtectChests();
            shops.onChestChange(chest -> ShopChestGuard.changed(server, chest));
            Shops.started(shops);
            ShopChestGuard.changedAll(server, shops);
            nameOwners(shops, store);
            newRecords.change("Shops started: " + shops.signCount() + " sign shops, " + shops.npcCount() + " NPC shops");
            LOGGER.info("Shops started: {} sign shops, {} NPC shops, price rules {}", shops.signCount(), shops.npcCount(),
                pricing.enabled() ? pricing.ruleCount() : "off");
            return true;
        } catch (IOException | RuntimeException e) {
            String why = "The shops could not start, so no shop trades until the next start, which tries again: " + e.getMessage();
            newRecords.change("NOTICE " + why);
            newRecords.close();
            LOGGER.error(why, e);
            Economy.adminNotice("Shops: " + why);
            return false;
        }
    }

    /** Saves everything. Call before the economy stops. */
    public static synchronized void stop(MinecraftServer server) {
        Shops shops = Shops.get();
        Shops.stopped();
        if (shops != null) {
            shops.close();
            ShopChestGuard.changedAll(server, shops);
        }
        ShopRecords r = records;
        records = null;
        if (r != null) {
            r.change("Shops stopped");
            r.close();
        }
    }

    /**
     * Reads config again and the shops from storage, off the server thread, then swaps them in on
     * it. If a shop changed meanwhile the read is done again, so no trade is forgotten.
     */
    static void reload(MinecraftServer server, Consumer<String> done) {
        Shops shops = Shops.get();
        if (shops == null) {
            done.accept("The shops are not running");
            return;
        }
        reloadSettings(server);
        Thread reader = new Thread(() -> {
            for (int attempt = 0; attempt < 5; attempt++) {
                shops.flush();
                long before = shops.version();
                Shops.Loaded loaded;
                try {
                    loaded = Shops.read(StorageManager.getInstance().getStore());
                } catch (StoreReadException e) {
                    LOGGER.error("Shop reload: the shops could not be read from storage; the shops in use stay as they are", e);
                    server.execute(() -> done.accept("The shops could not be read from storage, so the ones in use stay as they are: " + e.getMessage()));
                    return;
                }
                java.util.concurrent.CompletableFuture<Boolean> swapped = new java.util.concurrent.CompletableFuture<>();
                server.execute(() -> {
                    if (shops.version() != before) {
                        swapped.complete(false);
                        return;
                    }
                    shops.use(loaded);
                    ShopRecords r = records;
                    if (r != null) reportUnreadable(loaded, r);
                    ShopHolograms.cleanOrphans();
                    done.accept(null);
                    swapped.complete(true);
                });
                if (swapped.join()) return;
            }
            server.execute(() -> done.accept("Shops kept changing while reloading; try again"));
        }, "NeoEssentials-Shop-Reload");
        reader.setDaemon(true);
        reader.start();
    }

    /**
     * Reads the settings that are kept in memory again: {@code pricing} and
     * {@code protectChestsFromAutomation}. The other shop settings are read from items.json each
     * time they are used. For {@code /neoe reload} and {@code /chestshop reload}; server thread,
     * after the config cache was cleared. The shops themselves are not read again.
     *
     * @return a line for the operator
     */
    public static synchronized String reloadSettings(MinecraftServer server) {
        pricing = readPricing();
        boolean protect = readProtectChests();
        if (protect != protectChests) {
            protectChests = protect;
            Shops shops = Shops.get();
            if (shops != null) ShopChestGuard.changedAll(server, shops);
        }
        return "Shop settings reloaded: price rules " + (pricing.enabled() ? pricing.ruleCount() : "off")
            + ", storage protected from automation " + protectChests;
    }

    private static void reportUnreadable(Shops.Loaded loaded, ShopRecords r) {
        for (String problem : loaded.problems()) {
            LOGGER.error("A shop record can't be read and is left in storage as it is: {}", problem);
            r.change("Unreadable shop record, left in storage as it is: " + problem);
        }
    }

    static ShopRecords records() { return records; }
    static Pricing pricing() { return pricing; }

    /** Something an admin should look at: the log, the shop records and the bank's admin log. */
    static void notice(String text) {
        LOGGER.warn(text);
        ShopRecords r = records;
        if (r != null) r.change("NOTICE " + text);
        Economy.adminNotice("Shops: " + text);
    }

    static void trade(String line) {
        ShopRecords r = records;
        if (r != null) r.trade(line);
    }

    static void change(String line) {
        ShopRecords r = records;
        if (r != null) r.change(line);
    }

    public static void onPlayerQuit(UUID player) {
        CONFIRMATIONS.forget(player);
        SignEvents.forget(player);
        ShopPrompts.forget(player);
    }

    // Settings from the shop section of items.json.

    static BigDecimal confirmAbove() {
        JsonObject shop = section();
        try {
            if (shop != null && shop.has("confirmAbove")) return shop.get("confirmAbove").getAsBigDecimal();
        } catch (RuntimeException unusable) {
            LOGGER.warn("shop.confirmAbove in items.json is not a number; using 1000");
        }
        return BigDecimal.valueOf(1000);
    }

    static int maxShopsPerPlayer() { return integer("maxShopsPerPlayer", 10); }

    /** Whether hoppers and pipes are kept away from shop chests ({@link ShopChestGuard}). */
    static boolean protectChests() { return protectChests; }

    private static boolean readProtectChests() {
        JsonObject shop = section();
        try {
            if (shop != null && shop.has("protectChestsFromAutomation")) return shop.get("protectChestsFromAutomation").getAsBoolean();
        } catch (RuntimeException unusable) {
            LOGGER.warn("shop.protectChestsFromAutomation in items.json is not true or false; shop chests stay protected");
        }
        return true;
    }
    static int stockLowThreshold() { return integer("stockLowThreshold", 5); }

    static Path csvPath() {
        JsonObject shop = section();
        if (shop != null && shop.has("csvImportPath")) return Paths.get(shop.get("csvImportPath").getAsString());
        return ResourceUtil.getConfigPath("shop_prices.csv");
    }

    private static Pricing readPricing() {
        JsonObject shop = section();
        try {
            return Pricing.from(shop != null && shop.has("pricing") ? shop.getAsJsonObject("pricing") : null);
        } catch (RuntimeException e) {
            LOGGER.error("shop.pricing in items.json can't be used, so prices are not adjusted: {}", e.getMessage());
            return Pricing.OFF;
        }
    }

    private static int integer(String key, int fallback) {
        JsonObject shop = section();
        try {
            if (shop != null && shop.has(key)) return shop.get(key).getAsInt();
        } catch (RuntimeException unusable) {
            LOGGER.warn("shop.{} in items.json is not a whole number; using {}", key, fallback);
        }
        return fallback;
    }

    private static JsonObject section() {
        try {
            JsonObject config = ConfigManager.getInstance().getConfig(ConfigManager.MAIN_CONFIG);
            return config != null && config.has("shop") ? config.getAsJsonObject("shop") : null;
        } catch (RuntimeException e) {
            return null;
        }
    }
}
