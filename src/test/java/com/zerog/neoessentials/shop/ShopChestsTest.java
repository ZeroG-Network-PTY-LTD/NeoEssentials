package com.zerog.neoessentials.shop;

import com.zerog.neoessentials.storage.JsonFileDataStore;
import com.zerog.neoessentials.util.Place;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The shops tell the {@link ShopChestGuard} which chests became or stopped being shop chests, so
 * hoppers and pipes are kept away from exactly those.
 */
class ShopChestsTest {
    static final Place CHEST = new Place("minecraft:overworld", -1, 153, 7);
    static final Place OTHER_CHEST = new Place("minecraft:overworld", 5, 64, 5);

    @TempDir Path dir;

    @Test void everyChestThatBecomesOrStopsBeingAShopChestIsTold() {
        Shops shops = new Shops(new JsonFileDataStore(dir.toFile()), new Shops.Loaded(Map.of(), Map.of(), List.of()));
        List<Place> told = new ArrayList<>();
        shops.onChestChange(told::add);
        try {
            SignShop shop = ShopDataTest.playerShop();
            shops.put(shop);
            assertEquals(List.of(CHEST), told, "a new shop chest");
            assertEquals(Set.of(CHEST), shops.chests());

            told.clear();
            shops.put(shop.withPrices(new BigDecimal("30"), new BigDecimal("12")));
            assertEquals(List.of(), told, "a price change does not change the chest");

            told.clear();
            shops.remove(shop.key());
            assertEquals(List.of(CHEST), told, "no longer a shop chest");
            assertEquals(Set.of(), shops.chests());

            told.clear();
            shops.put(shop);
            SignShop other = new SignShop(new Place("minecraft:overworld", 5, 65, 5), ShopDataTest.ALICE, "Alice", 1, BigDecimal.ONE, null,
                "minecraft:stone", null, OTHER_CHEST, null, SignShop.Hologram.OFF, Sales.NONE, 0);
            told.clear();
            shops.use(new Shops.Loaded(Map.of(other.key(), other), Map.of(), List.of()));
            assertEquals(Set.of(CHEST, OTHER_CHEST), Set.copyOf(told), "a reload tells the chests it dropped and the ones it added");
            assertEquals(Set.of(OTHER_CHEST), shops.chests());
        } finally {
            shops.close();
        }
    }

    @Test void theGuardsQuickCheckFollowsEveryChange() {
        Shops shops = new Shops(new JsonFileDataStore(dir.toFile()), new Shops.Loaded(Map.of(), Map.of(), List.of()));
        try {
            assertFalse(shops.mayBeChestAt(CHEST.x(), CHEST.y(), CHEST.z()), "no shops yet");
            SignShop shop = ShopDataTest.playerShop();
            shops.put(shop);
            assertTrue(shops.mayBeChestAt(CHEST.x(), CHEST.y(), CHEST.z()));
            assertFalse(shops.mayBeChestAt(CHEST.x(), CHEST.y() + 1, CHEST.z()), "the block above is not a shop's storage");

            SignShop second = new SignShop(new Place("minecraft:overworld", -1, 154, 8), ShopDataTest.ALICE, "Alice", 1, BigDecimal.ONE, null,
                "minecraft:stone", null, CHEST, null, SignShop.Hologram.OFF, Sales.NONE, 0);
            shops.put(second);
            shops.remove(shop.key());
            assertTrue(shops.mayBeChestAt(CHEST.x(), CHEST.y(), CHEST.z()), "another sign still sells from it");
            shops.remove(second.key());
            assertFalse(shops.mayBeChestAt(CHEST.x(), CHEST.y(), CHEST.z()), "the last sign is gone");

            shops.put(shop);
            SignShop other = new SignShop(new Place("minecraft:overworld", 5, 65, 5), ShopDataTest.ALICE, "Alice", 1, BigDecimal.ONE, null,
                "minecraft:stone", null, OTHER_CHEST, null, SignShop.Hologram.OFF, Sales.NONE, 0);
            shops.use(new Shops.Loaded(Map.of(other.key(), other), Map.of(), List.of()));
            assertFalse(shops.mayBeChestAt(CHEST.x(), CHEST.y(), CHEST.z()), "a reload forgets the old chests");
            assertTrue(shops.mayBeChestAt(OTHER_CHEST.x(), OTHER_CHEST.y(), OTHER_CHEST.z()));
        } finally {
            shops.close();
        }
    }

    @Test void neighbourBlocksAreFoundByPlaceAndForgottenWithTheShop() {
        Shops shops = new Shops(new JsonFileDataStore(dir.toFile()), new Shops.Loaded(Map.of(), Map.of(), List.of()));
        try {
            Place hopper = new Place("minecraft:overworld", -1, 152, 7);
            SignShop shop = ShopDataTest.playerShop();
            shops.put(shop);
            assertTrue(shops.atNeighbour(hopper).isEmpty());
            shops.put(shop.withNeighbours(List.of(new SignShop.Neighbour(hopper, "minecraft:hopper", true))));
            assertEquals(1, shops.atNeighbour(hopper).size());
            shops.put(shops.sign(shop.key()).orElseThrow().withNeighbours(List.of()));
            assertTrue(shops.atNeighbour(hopper).isEmpty(), "an unlinked, forgotten block is no longer found");
            shops.put(shop.withNeighbours(List.of(new SignShop.Neighbour(hopper, "minecraft:hopper", true))));
            shops.remove(shop.key());
            assertTrue(shops.atNeighbour(hopper).isEmpty(), "removing the shop forgets its blocks");
            shops.use(new Shops.Loaded(Map.of(shop.key(), shop.withNeighbours(List.of(new SignShop.Neighbour(hopper, "minecraft:hopper", false)))),
                Map.of(), List.of()));
            assertEquals(1, shops.atNeighbour(hopper).size(), "a reload indexes them again");
        } finally {
            shops.close();
        }
    }

    @Test void nearbyAndNegativeCoordinatesDoNotShareASpot() {
        Set<Long> spots = new java.util.HashSet<>();
        for (int x = -2; x <= 2; x++) for (int y = -64; y <= -62; y++) for (int z = -2; z <= 2; z++) spots.add(Shops.spot(x, y, z));
        spots.add(Shops.spot(30_000_000, 319, -30_000_000));
        spots.add(Shops.spot(-30_000_000, 319, 30_000_000));
        assertEquals(5 * 3 * 5 + 2, spots.size());
    }

    @Test void aListenerThatFailsDoesNotStopTheChange() {
        Shops shops = new Shops(new JsonFileDataStore(dir.toFile()), new Shops.Loaded(Map.of(), Map.of(), List.of()));
        shops.onChestChange(chest -> { throw new IllegalStateException("a broken cache"); });
        try {
            shops.put(ShopDataTest.playerShop());
            assertEquals(Set.of(CHEST), shops.chests());
        } finally {
            shops.close();
        }
    }
}
