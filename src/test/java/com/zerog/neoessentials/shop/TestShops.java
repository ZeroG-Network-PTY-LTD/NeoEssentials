package com.zerog.neoessentials.shop;

import com.zerog.neoessentials.storage.JsonFileDataStore;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Shops for tests in other packages, which can't reach the package-private constructor. */
public final class TestShops {
    private TestShops() {}

    /** Shops kept in a JSON store in {@code dir}, holding these sign shops. Close them after the test. */
    public static Shops with(Path dir, SignShop... signs) {
        Map<String, SignShop> byKey = new LinkedHashMap<>();
        for (SignShop s : signs) byKey.put(s.key(), s);
        return new Shops(new JsonFileDataStore(dir.toFile()), new Shops.Loaded(byKey, Map.of(), List.of()));
    }

    /** Alice's diamond shop: 16 for 25 to buy, 10 to sell. */
    public static SignShop playerShop() { return ShopDataTest.playerShop(); }

    /** The same shop with other prices. */
    public static SignShop withPrices(SignShop shop, BigDecimal buy, BigDecimal sell) { return shop.withPrices(buy, sell); }
}
