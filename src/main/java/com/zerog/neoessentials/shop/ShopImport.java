package com.zerog.neoessentials.shop;

import com.google.gson.JsonObject;
import com.zerog.neoessentials.storage.DataStore;
import com.zerog.neoessentials.storage.ImportMarkers;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Brings the old shops into the new collections, once per part, with the rules of
 * {@link ImportMarkers}: a part counts as done when its record in {@code shop_imports} exists,
 * written after the shops themselves are saved. A part that fails (old data that could not be
 * read, a shop that could not be saved) throws and writes no marker, and the shops stay off until
 * the next start, which runs it again. A shop that is already in the new collection is then left
 * as it is, so nothing is doubled or overwritten.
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

    /**
     * Runs the parts that are not done yet. Reads and writes storage directly; for server start.
     *
     * @throws IOException if a part could not be finished; the shops must then stay off
     */
    static void run(DataStore store, LegacyFiles legacy, ShopRecords records) throws IOException {
        ImportMarkers markers = new ImportMarkers(store, MARKERS, Clock.systemUTC());
        markers.runOnce("chest_shops", () -> {
            OldShops.Found<SignShop> found = OldShops.signs(store, legacy.signs());
            Map<String, JsonObject> existing = store.readAll(Shops.SIGNS);
            List<String> lines = new ArrayList<>();
            int added = 0;
            for (SignShop shop : found.values().values()) {
                boolean fresh = !existing.containsKey(shop.key());
                if (fresh) save(store, Shops.SIGNS, shop.key(), ShopJson.write(shop));
                if (fresh) added++;
                lines.add(shop.key() + "  " + (shop.admin() ? SignShop.ADMIN_NAME : shop.ownerName() + " (" + shop.owner() + ")")
                    + "  " + describe(shop) + (fresh ? "" : "  (already there, left as it was)"));
            }
            store.flush();
            records.importReport("sign shops", found.source(), lines, found.notes(), found.problems());
            LOGGER.info("Shop import of sign shops from {}: {} read, {} new, {} could not be read", found.source(),
                found.values().size(), added, found.problems().size());
            return added;
        });
        markers.runOnce("npc_shops", () -> {
            OldShops.Found<NpcShop> found = OldShops.npcs(store, legacy.npcs());
            Map<String, JsonObject> existing = store.readAll(Shops.NPCS);
            List<String> lines = new ArrayList<>();
            int added = 0;
            for (NpcShop shop : found.values().values()) {
                boolean fresh = !existing.containsKey(shop.id().toString());
                if (fresh) save(store, Shops.NPCS, shop.id().toString(), ShopJson.write(shop));
                if (fresh) added++;
                lines.add(shop.id() + "  " + shop.name() + "  " + shop.listings().size() + " listings at " + shop.spawn().dimension()
                    + " " + Math.round(shop.spawn().x()) + ", " + Math.round(shop.spawn().y()) + ", " + Math.round(shop.spawn().z())
                    + (fresh ? "" : "  (already there, left as it was)"));
            }
            store.flush();
            records.importReport("npc shops", found.source(), lines, found.notes(), found.problems());
            LOGGER.info("Shop import of NPC shops from {}: {} read, {} new, {} could not be read", found.source(),
                found.values().size(), added, found.problems().size());
            return added;
        });
    }

    private static void save(DataStore store, String collection, String id, JsonObject record) throws IOException {
        if (!store.put(collection, id, record)) {
            throw new IOException("could not save " + collection + "/" + id + "; the shop import runs again at the next start");
        }
    }

    private static String describe(SignShop s) {
        String what = s.commandShop() ? "[Command] " + s.commands().label() : s.pending() ? "item not picked yet" : s.quantity() + "x " + s.item();
        return what + "  buy " + (s.buy() == null ? "-" : s.buy().toPlainString()) + "  sell " + (s.sell() == null ? "-" : s.sell().toPlainString())
            + (s.chest() == null ? "" : "  chest " + s.chest().key()) + "  " + s.sales().count() + " trades";
    }
}
