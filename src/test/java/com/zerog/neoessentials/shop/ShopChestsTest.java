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
