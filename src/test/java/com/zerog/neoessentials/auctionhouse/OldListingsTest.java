package com.zerog.neoessentials.auctionhouse;

import com.zerog.neoessentials.bank.Currency;
import com.zerog.neoessentials.storage.FailingStore;
import com.zerog.neoessentials.storage.JsonFileDataStore;
import com.zerog.neoessentials.storage.StoreReadException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** The first start on a server that used the old auction house. */
class OldListingsTest {
    static final Currency COINS = new Currency("coins", "$", 2);
    static final Instant NOW = Instant.parse("2026-12-17T12:00:00Z");
    static final String ALICE = "66930b52-7e99-350e-a698-19d8238f7911";
    static final String BOB = "ec9241e2-5d64-3e78-a7a8-7cf43ac66ce9";
    /** What the old code saved for an enchanted, damaged sword: all its components, as JSON text. */
    static final String SWORD_NBT = "{\"minecraft:max_stack_size\":1,\"minecraft:max_damage\":1561,\"minecraft:damage\":12,"
        + "\"minecraft:enchantments\":{\"levels\":{\"minecraft:sharpness\":5}},\"minecraft:rarity\":\"common\","
        + "\"minecraft:custom_name\":\"{\\\"text\\\":\\\"Alice's Blade\\\"}\"}";

    /**
     * store/auction_listings.json as the old JsonFileDataStore wrote it (Gson, pretty printed):
     * a good listing with components, a plain one, one whose timer ran out but was never moved,
     * and records it could not have read back.
     */
    static final String OLD_ACTIVE = """
        {
          "3": {
            "playeruuid": "%1$s",
            "owner": "Alice",
            "nbt": %3$s,
            "item": "minecraft:diamond_sword",
            "count": 1,
            "price": 1500.0,
            "secondsLeft": 86400
          },
          "4": {
            "playeruuid": "%2$s",
            "owner": "Bob",
            "nbt": "",
            "item": "minecraft:oak_log",
            "count": 64,
            "price": 12.345,
            "secondsLeft": 30
          },
          "5": {
            "playeruuid": "%2$s",
            "owner": "Bob",
            "nbt": "",
            "item": "minecraft:dirt",
            "count": 1,
            "price": 1.0,
            "secondsLeft": 0
          },
          "6": {
            "playeruuid": "%1$s",
            "owner": "Alice",
            "nbt": "",
            "item": "minecraft:diamond",
            "count": 2,
            "price": 5.0,
            "secondsLeft": 100
          },
          "abc": {
            "playeruuid": "%1$s",
            "owner": "Alice",
            "nbt": "",
            "item": "minecraft:stone",
            "count": 1,
            "price": 1.0,
            "secondsLeft": 100
          },
          "8": {
            "playeruuid": "not-a-uuid",
            "owner": "Eve",
            "nbt": "",
            "item": "minecraft:stone",
            "count": 1,
            "price": 1.0,
            "secondsLeft": 100
          },
          "9": {
            "playeruuid": "%1$s",
            "owner": "Alice",
            "nbt": "",
            "item": "somemod:gone",
            "count": 1,
            "price": 1.0,
            "secondsLeft": 100
          },
          "10": {
            "playeruuid": "%1$s",
            "owner": "Alice",
            "nbt": "",
            "count": 1,
            "price": 1.0,
            "secondsLeft": 100
          },
          "11": {
            "playeruuid": "%1$s",
            "owner": "Alice",
            "nbt": "",
            "item": "minecraft:stone",
            "count": 1,
            "price": 0.0,
            "secondsLeft": 100
          }
        }""".formatted(ALICE, BOB, new com.google.gson.GsonBuilder().disableHtmlEscaping().create().toJson(SWORD_NBT));

    /** store/auction_expired.json: the old code wrote secondsLeft 0 here. Listing 6 is in both. */
    static final String OLD_EXPIRED = """
        {
          "1": {
            "playeruuid": "%1$s",
            "owner": "Alice",
            "nbt": "",
            "item": "minecraft:golden_apple",
            "count": 3,
            "price": 250.0,
            "secondsLeft": 0
          },
          "6": {
            "playeruuid": "%1$s",
            "owner": "Alice",
            "nbt": "",
            "item": "minecraft:diamond",
            "count": 2,
            "price": 5.0,
            "secondsLeft": 0
          }
        }""".formatted(ALICE);

    @TempDir Path dir;
    final List<String> converted = new ArrayList<>();

    Path storeDir() { return dir.resolve("neoessentials/store"); }

    void writeOldFiles() throws IOException {
        Files.createDirectories(storeDir());
        Files.writeString(storeDir().resolve("auction_listings.json"), OLD_ACTIVE);
        Files.writeString(storeDir().resolve("auction_expired.json"), OLD_EXPIRED);
    }

    OldListings.Found read() throws IOException {
        JsonFileDataStore store = new JsonFileDataStore(storeDir().toFile());
        try {
            return OldListings.read(store, COINS, (key, count, nbt) -> {
                if (!key.startsWith("minecraft:")) throw new IllegalArgumentException("unknown item " + key);
                converted.add(key + " " + count + " " + nbt);
                return new OldListings.Converted("{\"id\":\"" + key + "\",\"count\":" + count + "}", key.substring(10));
            }, NOW);
        } finally {
            store.close();
        }
    }

    @Test void aFailedReadIsNotNoListings() throws IOException {
        writeOldFiles();
        FailingStore store = new FailingStore(new JsonFileDataStore(storeDir().toFile()), OldListings.EXPIRED);
        try {
            assertThrows(StoreReadException.class, () -> OldListings.read(store, COINS,
                (key, count, nbt) -> new OldListings.Converted("{}", key), NOW));
        } finally {
            store.close();
        }
    }

    @Test void bringsOverItemsSellersPricesAndEndTimes() throws IOException {
        writeOldFiles();
        OldListings.Found found = read();
        Map<Long, Lot> lots = new java.util.TreeMap<>();
        for (Lot l : found.lots()) lots.put(l.id(), l);
        assertEquals(List.of(1L, 3L, 4L, 5L, 6L), List.copyOf(lots.keySet()));

        Lot sword = lots.get(3L);
        assertEquals(Lot.State.ACTIVE, sword.state());
        assertEquals(UUID.fromString(ALICE), sword.seller());
        assertEquals("Alice", sword.sellerName());
        assertEquals(150_000, sword.price());
        assertEquals("coins", sword.currency());
        assertEquals(NOW.plusSeconds(86400), sword.ends(), "the time that was left, from the import on");
        assertEquals("minecraft:diamond_sword", sword.itemId());
        assertEquals(1, sword.count());
        assertEquals("auction_listings/3", sword.oldKey());
        assertTrue(converted.contains("minecraft:diamond_sword 1 " + SWORD_NBT), "the components reach the item exactly: " + converted);

        assertEquals(1_234, lots.get(4L).price(), "rounded half even to whole cents, like the imported balances");
        assertEquals(64, lots.get(4L).count());

        Lot ranOut = lots.get(5L);
        assertEquals(Lot.State.WAITING, ranOut.state(), "no time left: to the seller's box");
        assertEquals(UUID.fromString(BOB), ranOut.holder());
        assertEquals("expired", ranOut.why());

        Lot expired = lots.get(1L);
        assertEquals(Lot.State.WAITING, expired.state());
        assertEquals(UUID.fromString(ALICE), expired.holder());
        assertEquals("auction_expired/1", expired.oldKey());

        assertEquals("auction_expired/6", lots.get(6L).oldKey(), "in both: brought over once, as expired");
        assertEquals(Lot.State.WAITING, lots.get(6L).state());

        assertEquals(5, found.broughtOver().size());
        List<String> problems = found.problems();
        assertEquals(6, problems.size(), String.join("\n", problems));
        for (String key : List.of("auction_listings/abc", "auction_listings/8", "auction_listings/9", "auction_listings/10",
            "auction_listings/11", "auction_listings/6")) {
            assertTrue(problems.stream().anyMatch(p -> p.startsWith(key + ":")), key + " is reported");
        }
        assertTrue(problems.stream().anyMatch(p -> p.contains("somemod:gone") && p.contains("\"owner\":\"Alice\"")), "with the record itself");
    }

    @Test void importsOnceAndLeavesTheOldFilesAlone() throws IOException {
        writeOldFiles();
        byte[] active = Files.readAllBytes(storeDir().resolve("auction_listings.json"));
        byte[] expired = Files.readAllBytes(storeDir().resolve("auction_expired.json"));
        try (FileLotStore store = new FileLotStore(dir.resolve("neoessentials/auction/lots"))) {
            assertTrue(store.importOnce(OldListings.MARKER, read().lots()));
            assertFalse(store.importOnce(OldListings.MARKER, read().lots()), "the second start imports nothing");
            assertEquals(5, store.loadAll().size());
            assertEquals(7, store.add(FileLotStoreTest.draft(1)).id(), "new ids go above the old ones");
        }
        try (FileLotStore store = new FileLotStore(dir.resolve("neoessentials/auction/lots"))) {
            assertFalse(store.importOnce(OldListings.MARKER, read().lots()));
            assertEquals(6, store.loadAll().size());
        }
        assertArrayEquals(active, Files.readAllBytes(storeDir().resolve("auction_listings.json")));
        assertArrayEquals(expired, Files.readAllBytes(storeDir().resolve("auction_expired.json")));
    }

    @Test void nothingOldMeansAnEmptyImport() throws IOException {
        OldListings.Found found = read();
        assertTrue(found.lots().isEmpty());
        assertTrue(found.problems().isEmpty());
    }
}
