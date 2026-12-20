package com.zerog.neoessentials.shop;

import com.zerog.neoessentials.storage.FailingStore;
import com.zerog.neoessentials.storage.JsonFileDataStore;
import com.zerog.neoessentials.storage.StoreReadException;
import com.zerog.neoessentials.util.Place;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The first start of the new shops on a server that used the old ones. The samples in
 * {@code shop-samples/} are in the exact format the old ShopManager and ShopEntityManager wrote;
 * the first three sign records and the RTP NPC shop are copied from a real test server.
 */
class ShopImportTest {
    static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-17T12:00:00Z"), ZoneOffset.UTC);
    static final UUID TESTER = UUID.fromString("9c4a1e30-2d46-3cfa-a56b-8978f297d3c2");
    static final UUID BOB = UUID.fromString("ec9241e2-5d64-3e78-a7a8-7cf43ac66ce9");

    @TempDir Path dir;

    Path store() { return dir.resolve("neoessentials/store"); }
    Path records() { return dir.resolve("neoessentials/shops/records"); }
    ShopImport.LegacyFiles legacy() { return ShopImport.LegacyFiles.in(dir.resolve("neoessentials"), dir.resolve("config")); }

    void sample(String name, Path to) throws IOException {
        Files.createDirectories(to.getParent());
        try (InputStream in = getClass().getResourceAsStream("/shop-samples/" + name)) {
            Files.write(to, in.readAllBytes());
        }
    }

    Map<Path, String> snapshot(Path folder, String... names) throws IOException {
        Map<Path, String> files = new HashMap<>();
        for (String n : names) {
            Path f = folder.resolve(n);
            if (Files.exists(f)) files.put(f, Files.readString(f));
        }
        return files;
    }

    /** One server start: import, then load what the shops would use. */
    Shops.Loaded start() throws IOException {
        JsonFileDataStore store = new JsonFileDataStore(store().toFile());
        ShopRecords shopRecords = new ShopRecords(records(), CLOCK);
        try {
            ShopImport.run(store, legacy(), shopRecords);
            return Shops.read(store);
        } finally {
            shopRecords.close();
            store.close();
        }
    }

    String reports() throws IOException {
        StringBuilder all = new StringBuilder();
        Path imports = records().resolve("imports");
        if (!Files.exists(imports)) return "";
        try (Stream<Path> files = Files.list(imports)) {
            for (Path f : files.sorted().toList()) all.append(Files.readString(f));
        }
        return all.toString();
    }

    @Test void bringsOverTheOldStoreCollectionsOnceAndLeavesThemAlone() throws IOException {
        sample("chest_shops.json", store().resolve("chest_shops.json"));
        sample("npc_shops.json", store().resolve("npc_shops.json"));
        Map<Path, String> before = snapshot(store(), "chest_shops.json", "npc_shops.json");

        Shops.Loaded first = start();

        assertEquals(before, snapshot(store(), "chest_shops.json", "npc_shops.json"), "old records are only read");
        assertEquals(6, first.signs().size(), "six of seven sign records; one has a broken owner id");
        assertEquals(2, first.npcs().size());
        assertTrue(first.problems().isEmpty());

        SignShop admin = first.signs().get("minecraft:overworld@-1,153,5");
        assertTrue(admin.admin());
        assertEquals(SignShop.ADMIN_NAME, admin.ownerName());
        assertEquals(new BigDecimal("10"), admin.buy());
        assertEquals(new BigDecimal("5"), admin.sell());
        assertEquals("minecraft:netherite_sword", admin.item());
        assertTrue(admin.components().contains("\"minecraft:sharpness\":15"), "item data comes over untouched");
        assertNull(admin.chest());
        assertEquals(1, admin.sales().count());
        assertEquals(1792279692579L, admin.sales().last());

        SignShop player = first.signs().get("minecraft:overworld@-1,154,7");
        assertEquals(TESTER, player.owner());
        assertEquals("TesterPlayer", player.ownerName());
        assertEquals(16, player.quantity());
        assertEquals(new BigDecimal("25"), player.buy());
        assertEquals(new BigDecimal("10"), player.sell());
        assertEquals("minecraft:diamond", player.item());
        assertNull(player.components());
        assertEquals(new Place("minecraft:overworld", -1, 153, 7), player.chest());
        assertEquals(new SignShop.Hologram(true, 1.0, 1.0, 1.0), player.hologram());
        assertEquals(50, player.sales().count());
        assertEquals(0, player.sales().revenue().signum());

        SignShop command = first.signs().get("minecraft:the_nether@10,70,-3");
        assertTrue(command.commandShop());
        assertEquals(List.of("lp user {player} parent add vip", "say {player} is now VIP"), command.commands().commands());
        assertEquals("shop.vip", command.commands().permission());
        assertEquals("VIP rank", command.commands().label());
        assertFalse(command.commands().runAsPlayer());
        assertEquals(new BigDecimal("750.00"), command.sales().revenue(), "revenue in cents becomes an amount");
        assertNull(command.sell());

        SignShop pending = first.signs().get("minecraft:overworld@5,64,5");
        assertTrue(pending.pending());
        assertEquals(BOB, pending.owner());
        assertNull(pending.buy());
        assertEquals(new BigDecimal("1.5"), pending.sell());
        assertEquals(8, pending.lowStockAt());

        SignShop adminWithChest = first.signs().get("minecraft:overworld@7,64,7");
        assertNull(adminWithChest.chest(), "admin shops have unlimited stock and no chest");

        NpcShop rtp = first.npcs().get(UUID.fromString("98fea77f-dbb0-4547-a8bd-807a69580b68"));
        assertEquals("RTP", rtp.name());
        assertEquals(UUID.fromString("db15ee45-1c38-44cf-831e-e9e02b82ea2b"), rtp.entity());
        assertEquals(UUID.fromString("380df991-f603-344c-a090-369bad2a924a"), rtp.owner());
        assertEquals(new NpcShop.Spot("minecraft:overworld", 3917.708021478029, 64.0, -6984.120875280119), rtp.spawn());
        assertNull(rtp.entityType());
        assertFalse(rtp.ai());
        assertTrue(rtp.listings().isEmpty());

        NpcShop smith = first.npcs().get(UUID.fromString("4b1d0c55-2a7e-4f0e-9c1a-6c2f1b9d8e01"));
        assertEquals("minecraft:villager", smith.entityType());
        assertTrue(smith.ai());
        assertEquals(12, smith.sales().count());
        assertEquals(new BigDecimal("1234.56"), smith.sales().revenue());
        assertEquals(4, smith.listings().size(), "the listing without an item stays behind, the rest come over");
        NpcShop.Listing iron = smith.listings().get(0);
        assertEquals(NpcShop.Listing.item("minecraft:iron_ingot", null, new BigDecimal("5"), new BigDecimal("2.5"), 8), iron);
        NpcShop.Listing sword = smith.listings().get(1);
        assertEquals("&6Godslayer", sword.displayName());
        assertTrue(sword.components().contains("minecraft:sharpness"));
        assertNull(sword.sell());
        NpcShop.Listing fly = smith.listings().get(2);
        assertTrue(fly.commandListing());
        assertEquals(List.of("fly {player} 3600"), fly.commands());
        assertEquals("shop.fly", fly.permission());
        NpcShop.Listing apple = smith.listings().get(3);
        assertEquals(1, apple.quantity(), "quantity 0 becomes 1");
        assertFalse(apple.bought(), "a sell price of -1 means the shop does not buy");

        String report = reports();
        assertTrue(report.contains("minecraft:overworld@9,64,9"), "the broken record is reported with its content");
        assertTrue(report.contains("not-a-uuid"));
        assertTrue(report.contains("slot 4"), "the listing without an item is reported");
        assertTrue(report.contains("no longer linked"), "the change to the admin shop with a chest is reported");
        assertTrue(Files.readString(records().resolve("changes/2026-12.log")).contains("Imported sign shops"));

        // A second start changes nothing and imports nothing again.
        String reportsBefore = reports();
        Shops.Loaded second = start();
        assertEquals(first.signs(), second.signs());
        assertEquals(first.npcs(), second.npcs());
        assertEquals(reportsBefore, reports(), "no second import report");
        assertEquals(before, snapshot(store(), "chest_shops.json", "npc_shops.json"));
    }

    @Test void aShopAlreadyInTheNewCollectionIsNotOverwritten() throws IOException {
        sample("chest_shops.json", store().resolve("chest_shops.json"));
        JsonFileDataStore store = new JsonFileDataStore(store().toFile());
        SignShop newer = OldShops.sign(store.getAll(OldShops.OLD_SIGNS).get("minecraft:overworld@-1,154,7"), new java.util.ArrayList<>())
            .withPrices(new BigDecimal("30"), null);
        store.put(Shops.SIGNS, newer.key(), ShopJson.write(newer));
        store.close();

        Shops.Loaded loaded = start();
        assertEquals(new BigDecimal("30"), loaded.signs().get(newer.key()).buy(), "a crash after part of the import keeps the newer record");
        assertNull(loaded.signs().get(newer.key()).sell());
    }

    @Test void readsTheFileFromBeforeTheDataStoreWhenTheCollectionIsEmpty() throws IOException {
        sample("legacy_shops.json", dir.resolve("neoessentials/shops.json"));
        Map<Path, String> before = snapshot(dir.resolve("neoessentials"), "shops.json");

        Shops.Loaded loaded = start();

        assertEquals(before, snapshot(dir.resolve("neoessentials"), "shops.json"));
        SignShop shop = loaded.signs().get("minecraft:overworld@-1,154,7");
        assertEquals(TESTER, shop.owner());
        assertEquals(0, new BigDecimal("25").compareTo(shop.buy()), "prices written as JSON numbers");
        assertEquals(1, loaded.signs().size());
        String report = reports();
        assertTrue(report.contains("shops.json #2"), "the entry that is not a record is reported");
    }

    @Test void nothingToImportStillMarksTheImportDone() throws IOException {
        Shops.Loaded loaded = start();
        assertTrue(loaded.signs().isEmpty());
        JsonFileDataStore store = new JsonFileDataStore(store().toFile());
        assertNotNull(store.get(ShopImport.MARKERS, "chest_shops"));
        assertNotNull(store.get(ShopImport.MARKERS, "npc_shops"));
        store.close();
    }

    /** A read error is not "no shops": nothing is marked done and the older file is not used instead. */
    @Test void aFailedReadStopsTheImportAndTheShops() throws IOException {
        sample("chest_shops.json", store().resolve("chest_shops.json"));
        sample("legacy_shops.json", dir.resolve("neoessentials/shops.json"));
        FailingStore failing = new FailingStore(new JsonFileDataStore(store().toFile()), OldShops.OLD_SIGNS);
        ShopRecords shopRecords = new ShopRecords(records(), CLOCK);
        try {
            assertThrows(StoreReadException.class, () -> ShopImport.run(failing, legacy(), shopRecords));
            assertNull(failing.get(ShopImport.MARKERS, "chest_shops"));
            assertTrue(failing.getAll(Shops.SIGNS).isEmpty(), "the stale older file was not imported instead");
        } finally {
            shopRecords.close();
            failing.close();
        }

        Shops.Loaded loaded = start();
        assertEquals(6, loaded.signs().size(), "the next start imports the collection");
    }

    @Test void aCorruptOldFileIsNotNoShops() throws IOException {
        Files.createDirectories(dir.resolve("neoessentials"));
        Files.writeString(dir.resolve("neoessentials/shops.json"), "[ { \"signX\": 1 ");
        IOException e = assertThrows(IOException.class, this::start);
        assertTrue(e.getMessage().contains("shops.json"), e.getMessage());
        JsonFileDataStore store = new JsonFileDataStore(store().toFile());
        try {
            assertNull(store.get(ShopImport.MARKERS, "chest_shops"));
        } finally {
            store.close();
        }
    }

    @Test void shopsThatCanNotBeReadAreNotEmpty() {
        FailingStore failing = new FailingStore(new JsonFileDataStore(store().toFile()), Shops.NPCS);
        try {
            assertThrows(StoreReadException.class, () -> Shops.read(failing), "a reload keeps the shops in use instead of none");
        } finally {
            failing.close();
        }
    }
}
