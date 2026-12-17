package com.zerog.neoessentials.shop;

import com.google.gson.JsonObject;
import com.zerog.neoessentials.storage.DataStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * Brings the old shops into the new collections, once per part. A part counts as done when its
 * record in {@code shop_imports} exists, written after the part itself, so a crash in the middle
 * only means the part runs again; a shop that is already in the new collection is then left as
 * it is, so nothing is doubled or overwritten.
 *
 * <p>The old data is only read. The signs, chests and NPC entities in the world need nothing:
 * signs are found by their position, NPCs by the shop id they carry, and both stay the same.
 */
final class ShopImport {
    private static final Logger LOGGER = LoggerFactory.getLogger(ShopImport.class);
    static final String MARKERS = "shop_imports";

    private ShopImport() {}

    /** Where the files from before the DataStore were. */
    record LegacyFiles(Path signs, Path npcs) {
        static LegacyFiles in(Path dataFolder, Path configFolder) {
            return new LegacyFiles(dataFolder.resolve("shops.json"), configFolder.resolve("npc_shops.json"));
        }
    }

    /** Runs the parts that are not done yet. Reads and writes storage directly; for server start. */
    static void run(DataStore store, LegacyFiles legacy, ShopRecords records) {
        if (due(store, "chest_shops")) {
            OldShops.Found<SignShop> found = OldShops.signs(store, legacy.signs());
            List<String> lines = new ArrayList<>();
            int added = 0;
            for (SignShop shop : found.values().values()) {
                boolean fresh = store.get(Shops.SIGNS, shop.key()) == null;
                if (fresh && !store.put(Shops.SIGNS, shop.key(), ShopJson.write(shop))) {
                    LOGGER.error("Shop import: could not save the sign shop at {}; the import runs again at the next start", shop.key());
                    return;
                }
                if (fresh) added++;
                lines.add(shop.key() + "  " + (shop.admin() ? SignShop.ADMIN_NAME : shop.ownerName() + " (" + shop.owner() + ")")
                    + "  " + describe(shop) + (fresh ? "" : "  (already there, left as it was)"));
            }
            records.importReport("sign shops", found.source(), lines, found.notes(), found.problems());
            LOGGER.info("Shop import of sign shops from {}: {} read, {} new, {} could not be read", found.source(),
                found.values().size(), added, found.problems().size());
            done(store, "chest_shops", added);
        }
        if (due(store, "npc_shops")) {
            OldShops.Found<NpcShop> found = OldShops.npcs(store, legacy.npcs());
            List<String> lines = new ArrayList<>();
            int added = 0;
            for (NpcShop shop : found.values().values()) {
                boolean fresh = store.get(Shops.NPCS, shop.id().toString()) == null;
                if (fresh && !store.put(Shops.NPCS, shop.id().toString(), ShopJson.write(shop))) {
                    LOGGER.error("Shop import: could not save NPC shop {}; the import runs again at the next start", shop.id());
                    return;
                }
                if (fresh) added++;
                lines.add(shop.id() + "  " + shop.name() + "  " + shop.listings().size() + " listings at " + shop.spawn().dimension()
                    + " " + Math.round(shop.spawn().x()) + ", " + Math.round(shop.spawn().y()) + ", " + Math.round(shop.spawn().z())
                    + (fresh ? "" : "  (already there, left as it was)"));
            }
            records.importReport("npc shops", found.source(), lines, found.notes(), found.problems());
            LOGGER.info("Shop import of NPC shops from {}: {} read, {} new, {} could not be read", found.source(),
                found.values().size(), added, found.problems().size());
            done(store, "npc_shops", added);
        }
    }

    private static String describe(SignShop s) {
        String what = s.commandShop() ? "[Command] " + s.commands().label() : s.pending() ? "item not picked yet" : s.quantity() + "x " + s.item();
        return what + "  buy " + (s.buy() == null ? "-" : s.buy().toPlainString()) + "  sell " + (s.sell() == null ? "-" : s.sell().toPlainString())
            + (s.chest() == null ? "" : "  chest " + s.chest().key()) + "  " + s.sales().count() + " trades";
    }

    private static boolean due(DataStore store, String part) { return store.get(MARKERS, part) == null; }

    private static void done(DataStore store, String part, int count) {
        JsonObject marker = new JsonObject();
        marker.addProperty("time", Instant.now().toString());
        marker.addProperty("records", count);
        if (!store.put(MARKERS, part, marker)) LOGGER.error("Could not note that the {} import is done; it will run again at the next start", part);
    }
}
